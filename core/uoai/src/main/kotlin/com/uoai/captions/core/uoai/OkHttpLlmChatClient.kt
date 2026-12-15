package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.UoaiConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback OkHttp client for `/v1/chat/completions` using SSE streaming (`stream = true`) so:
 *  - `X-Request-Id` is received immediately on response headers before generation completes,
 *  - [TransportCancelRegistrar] aborts the in-flight socket immediately on coroutine/user cancel,
 *  - Idle socket stalls or slow on-device generation fail cleanly instead of hanging 5 minutes,
 *  - Clients without `streaming` permission gracefully fall back to cancellable non-streaming HTTP.
 */
class OkHttpLlmChatClient(
    credentialStore: CredentialStore,
    private val baseUrl: String = UoaiConstants.BASE_URL,
    readTimeoutSec: Long = STREAM_IDLE_READ_TIMEOUT_SEC,
    callTimeoutSec: Long = WINDOW_CALL_TIMEOUT_SEC,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient = OkHttpAsrDataSource.buildLoopbackClient(
        credentialStore = credentialStore,
        readTimeoutSec = readTimeoutSec,
        callTimeoutSec = callTimeoutSec,
    )

    suspend fun chatCompletion(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        maxTokens: Int,
        onRequestIdAssigned: (String) -> Unit = {},
        cancelRegistrar: TransportCancelRegistrar = TransportCancelRegistrar {},
    ): ChatCompletionOutput = withContext(Dispatchers.IO) {
        val trimmedBase = baseUrl.trimEnd('/')
        val resolvedModel = model.ifBlank { "auto" }
        try {
            executeChatRequest(
                url = "$trimmedBase/chat/completions",
                model = resolvedModel,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                stream = true,
                onRequestIdAssigned = onRequestIdAssigned,
                cancelRegistrar = cancelRegistrar,
            )
        } catch (err: UoaiHttpException) {
            val streamingForbidden = err.httpStatus == 403 &&
                (err.errorCode == "permission_denied" || "streaming" in err.message.lowercase())
            if (!streamingForbidden) throw err
            executeChatRequest(
                url = "$trimmedBase/chat/completions",
                model = resolvedModel,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                stream = false,
                onRequestIdAssigned = onRequestIdAssigned,
                cancelRegistrar = cancelRegistrar,
            )
        }
    }

    private suspend fun executeChatRequest(
        url: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        maxTokens: Int,
        stream: Boolean,
        onRequestIdAssigned: (String) -> Unit,
        cancelRegistrar: TransportCancelRegistrar,
    ): ChatCompletionOutput {
        val payload = buildJsonObject {
            put("model", JsonPrimitive(model))
            put(
                "messages",
                buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("role", JsonPrimitive("system"))
                                put("content", JsonPrimitive(systemPrompt))
                            },
                        )
                    }
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("user"))
                            put("content", JsonPrimitive(userPrompt))
                        },
                    )
                },
            )
            put("temperature", JsonPrimitive(temperature.toDouble()))
            put("max_tokens", JsonPrimitive(maxTokens.coerceAtLeast(1)))
            put("stream", JsonPrimitive(stream))
        }.toString()

        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = client.newCall(request)
        val explicitlyCancelled = AtomicBoolean(false)
        val cancelAction = Runnable {
            explicitlyCancelled.set(true)
            call.cancel()
        }
        cancelRegistrar.setCancelAction(cancelAction)
        val jobHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                explicitlyCancelled.set(true)
                call.cancel()
            }
        }

        return try {
            val response = awaitLoopbackCall(call)
            response.use { resp ->
                var resolvedReqId = resp.header("X-Request-Id")?.takeIf { it.isNotBlank() }
                if (resolvedReqId != null) {
                    onRequestIdAssigned(resolvedReqId)
                }

                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw parseUoaiHttpError(json, resp.code, errBody)
                }

                val isSse = stream || resp.header("Content-Type")?.contains("text/event-stream", ignoreCase = true) == true
                if (!isSse) {
                    val bodyStr = resp.body?.string().orEmpty()
                    val root = runCatching { json.parseToJsonElement(bodyStr).jsonObject }.getOrNull()
                    if (resolvedReqId == null) {
                        root?.get("id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                            resolvedReqId = it
                            onRequestIdAssigned(it)
                        }
                    }
                    val content = extractChoiceText(root)
                    return@use ChatCompletionOutput(content = content, requestId = resolvedReqId)
                }

                val source = resp.body?.source()
                    ?: throw IOException("Empty SSE body from /v1/chat/completions")
                val assembled = StringBuilder()

                while (!source.exhausted()) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break

                    val chunkObj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull()
                        ?: continue
                    if (resolvedReqId == null) {
                        chunkObj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                            resolvedReqId = it
                            onRequestIdAssigned(it)
                        }
                    }
                    chunkObj["error"]?.let { errEl ->
                        throw parseUoaiHttpError(json, 500, """{"error":$errEl}""")
                    }
                    val choice = (chunkObj["choices"] as? JsonArray)
                        ?.firstOrNull() as? JsonObject
                    val deltaObj = choice?.get("delta") as? JsonObject
                    val messageObj = choice?.get("message") as? JsonObject
                    val piece = deltaObj?.get("content")?.jsonPrimitive?.contentOrNull
                        ?: messageObj?.get("content")?.jsonPrimitive?.contentOrNull
                    if (!piece.isNullOrEmpty()) {
                        assembled.append(piece)
                    }
                    if (choice?.get("finish_reason")?.jsonPrimitive?.contentOrNull == "cancelled") {
                        throw UoaiHttpException(409, "request_cancelled", "LLM generation was cancelled.")
                    }
                }

                currentCoroutineContext().ensureActive()
                ChatCompletionOutput(content = assembled.toString(), requestId = resolvedReqId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (explicitlyCancelled.get()) {
                throw CancellationException("LLM HTTP call cancelled", e)
            }
            if (e is SocketTimeoutException || e is InterruptedIOException || call.isCanceled()) {
                throw UoaiHttpException(
                    httpStatus = 504,
                    errorCode = "request_timeout",
                    message = "Gemma 4 timed out waiting for output. Try cancelling and retrying or reloading Gemma 4 in UOAI.",
                    cause = e,
                )
            }
            throw e
        } finally {
            jobHandle?.dispose()
            cancelRegistrar.setCancelAction(null)
        }
    }

    private fun extractChoiceText(root: JsonObject?): String {
        val firstChoice = root?.get("choices")?.jsonArray?.firstOrNull() as? JsonObject ?: return ""
        val message = firstChoice["message"] as? JsonObject
        val contentEl = message?.get("content")
        return when (contentEl) {
            is JsonPrimitive -> contentEl.contentOrNull.orEmpty()
            is JsonArray -> contentEl.mapNotNull { part ->
                (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            }.joinToString("")
            else -> ""
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val STREAM_IDLE_READ_TIMEOUT_SEC = 75L
        private const val WINDOW_CALL_TIMEOUT_SEC = 120L
    }

    suspend fun cancelRequest(requestId: String): Boolean = withContext(Dispatchers.IO) {
        if (requestId.isBlank()) return@withContext false
        val url = "${baseUrl.trimEnd('/')}/cancel"
        val body = buildJsonObject {
            put("request_id", JsonPrimitive(requestId))
        }.toString().toRequestBody(JSON_MEDIA_TYPE)
        val req = Request.Builder().url(url).post(body).build()
        runCatching {
            val call = client.newCall(req)
            awaitLoopbackCall(call).use { resp ->
                if (!resp.isSuccessful) return@use false
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["cancelled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
            }
        }.getOrDefault(false)
    }
}
