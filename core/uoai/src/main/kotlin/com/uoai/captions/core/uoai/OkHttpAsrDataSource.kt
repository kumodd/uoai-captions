package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.AsrRequestConfig
import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.TimestampGranularity
import com.uoai.captions.core.model.UoaiAudioModelInfo
import com.uoai.captions.core.model.UoaiAudioProviderInfo
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import com.uoai.captions.core.model.UoaiConstants
import com.uoai.captions.core.model.WordToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToLong

/**
 * Loopback-only OkHttp client implementing the verified UOAI v1 audio contracts
 * from AUDIO_API_DOCUMENTATION.md (Path B of the hybrid client architecture).
 */
class OkHttpAsrDataSource(
    private val credentialStore: CredentialStore,
    private val baseUrl: String = UoaiConstants.BASE_URL,
    customClient: OkHttpClient? = null,
) : AsrDataSource {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient = customClient ?: buildLoopbackClient(credentialStore)

    override suspend fun getAudioStatus(): UoaiAudioStatusInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/audio/status")
            .get()
            .build()
        val (body, _) = executeRequest(request)
        val dto = json.decodeFromString(AudioStatusDto.serializer(), body)
        UoaiAudioStatusInfo(
            state = dto.state,
            modelLoaded = dto.modelLoaded,
            activeModelId = dto.activeModelId,
            activeProfile = dto.activeProfile,
            autoLoadEnabled = dto.autoLoadEnabled,
            defaultLanguage = dto.defaultLanguage,
            queueDepth = dto.queueDepth,
            runningRequestId = dto.runningRequestId,
            error = dto.error,
            maxUploadBytes = dto.maxUploadBytes,
            maxAudioDurationSec = dto.maxAudioDurationSec,
            supportedFormats = dto.supportedFormats,
            gemma4AudioReady = dto.gemma4AudioReady,
            preferredProvider = dto.preferredProvider,
            externalProvidersCount = dto.externalProvidersCount,
        )
    }

    override suspend fun getAudioModels(): List<UoaiAudioModelInfo> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/audio/models")
            .get()
            .build()
        val (body, _) = executeRequest(request)
        val listDto = json.decodeFromString(AudioModelListDto.serializer(), body)
        listDto.data.map { dto ->
            UoaiAudioModelInfo(
                id = dto.id,
                profile = dto.profile,
                name = dto.name,
                format = dto.format,
                quantization = dto.quantization,
                multilingual = dto.multilingual,
                sizeBytes = dto.sizeBytes,
                approxRamMb = dto.approxRamMb,
                installed = dto.installed,
                selected = dto.selected,
                loaded = dto.loaded,
                recommended = dto.recommended,
                provider = dto.provider,
                engineType = dto.engineType,
            )
        }
    }

    override suspend fun getAudioProviders(): List<UoaiAudioProviderInfo> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/audio/providers")
            .get()
            .build()
        val (body, _) = executeRequest(request)
        val listDto = json.decodeFromString(AudioProviderListDto.serializer(), body)
        listDto.data.map { dto ->
            UoaiAudioProviderInfo(
                id = dto.id,
                name = dto.name,
                kind = dto.kind,
                builtin = dto.builtin,
                enabled = dto.enabled,
                ready = dto.ready,
                recommended = dto.recommended,
                baseUrl = dto.baseUrl,
                defaultModel = dto.defaultModel,
                models = dto.models,
                supportsStreaming = dto.supportsStreaming,
                note = dto.note,
            )
        }
    }

    override suspend fun loadAudioModel(model: String?): AudioModelActionResult = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            model?.takeIf { it.isNotBlank() }?.let { put("model", it) }
        }.toString()
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/audio/models/load")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val (body, _) = executeRequest(request)
        val dto = json.decodeFromString(AudioModelLoadDto.serializer(), body)
        AudioModelActionResult(
            success = dto.loaded,
            state = dto.state,
            modelId = dto.modelId,
            loadTimeMs = dto.loadTimeMs,
        )
    }

    override suspend fun unloadAudioModel(force: Boolean): AudioModelActionResult = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("force", force) }.toString()
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/audio/models/unload")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val (body, _) = executeRequest(request)
        val dto = json.decodeFromString(AudioModelUnloadDto.serializer(), body)
        AudioModelActionResult(
            success = dto.unloaded,
            state = dto.state,
        )
    }

    override suspend fun transcribeChunk(
        chunk: AudioChunkDescriptor,
        config: AsrRequestConfig,
        onRequestIdAssigned: (String) -> Unit,
        cancelRegistrar: TransportCancelRegistrar,
    ): RawAsrChunkResult = withContext(Dispatchers.IO) {
        val audioFile = File(chunk.filePath)
        require(audioFile.exists() && audioFile.length() > 0L) {
            "Extracted audio chunk is missing or empty: ${chunk.filePath}"
        }

        val endpoint = if (config.useStreaming) "/audio/stream" else "/audio/transcriptions"
        val acceptHeader = if (config.useStreaming) "text/event-stream" else "application/json"
        val mime = inferMimeType(audioFile.name).toMediaType()
        val requestUrl = buildAudioRequestUrl(endpoint, audioFile.name, config)

        val request = Request.Builder()
            .url(requestUrl)
            .header("Accept", acceptHeader)
            .post(audioFile.asRequestBody(mime))
            .build()

        if (config.useStreaming) {
            executeStreamingTranscription(request, chunk, config, onRequestIdAssigned, cancelRegistrar)
        } else {
            val (body, requestId) = executeRequest(request, onRequestIdAssigned, cancelRegistrar)
            parseTranscriptionResponse(body, requestId, chunk.durationMs)
        }
    }

    /**
     * Uses the documented raw binary audio upload fast path (`Content-Type: audio/wav` + query parameters)
     * which streams directly through UOAI's bounded 25 MiB channel and avoids Ktor's 64 KB multipart formFieldLimit.
     */
    private fun buildAudioRequestUrl(endpoint: String, fileName: String, config: AsrRequestConfig) =
        "${baseUrl.trimEnd('/')}$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("model", config.modelId.ifBlank { "auto" })
            .addQueryParameter("filename", fileName)
            .addQueryParameter("response_format", if (config.timestamps) "verbose_json" else "json")
            .addQueryParameter("temperature", config.temperature.toString())
            .addQueryParameter("timestamps", config.timestamps.toString())
            .apply {
                config.providerId?.takeIf { it.isNotBlank() && it != "auto" }?.let {
                    addQueryParameter("provider", it)
                }
                config.language?.takeIf { it.isNotBlank() && it != "auto" }?.let {
                    addQueryParameter("language", it)
                }
                config.prompt?.takeIf { it.isNotBlank() }?.let {
                    addQueryParameter("prompt", it)
                }
                config.script?.takeIf { it.isNotBlank() }?.let {
                    addQueryParameter("script", it)
                }
            }
            .build()

    private suspend fun executeStreamingTranscription(
        request: Request,
        chunk: AudioChunkDescriptor,
        config: AsrRequestConfig,
        onRequestIdAssigned: (String) -> Unit,
        cancelRegistrar: TransportCancelRegistrar,
    ): RawAsrChunkResult {
        val call = client.newCall(request)
        cancelRegistrar.setCancelAction(Runnable { call.cancel() })
        return try {
            val response = awaitCall(call)
            response.use { resp ->
                val headerReqId = resp.header("X-Request-Id")
                if (!headerReqId.isNullOrBlank()) {
                    onRequestIdAssigned(headerReqId)
                }
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw mapHttpError(resp.code, errBody)
                }
                val source = resp.body?.source()
                    ?: throw IOException("Empty SSE body from /v1/audio/stream")
                val segments = mutableListOf<AsrSegment>()
                var resolvedModel = config.modelId
                var resolvedLang = config.language ?: "auto"
                var resolvedProvider = config.providerId
                var resolvedText = ""
                var resolvedDurationMs: Long? = chunk.durationMs
                var resolvedReqId = headerReqId

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val obj = json.parseToJsonElement(data).jsonObject
                    obj["error"]?.let { errEl ->
                        throw mapHttpError(500, """{"error":$errEl}""")
                    }
                    obj["id"]?.jsonPrimitive?.contentOrNull?.let { id ->
                        if (resolvedReqId == null) {
                            resolvedReqId = id
                            onRequestIdAssigned(id)
                        }
                    }
                    when (obj["object"]?.jsonPrimitive?.contentOrNull) {
                        "audio.transcription.start" -> {
                            resolvedModel = obj["model"]?.jsonPrimitive?.contentOrNull ?: resolvedModel
                            resolvedLang = obj["language"]?.jsonPrimitive?.contentOrNull ?: resolvedLang
                            resolvedProvider = obj["provider"]?.jsonPrimitive?.contentOrNull ?: resolvedProvider
                        }
                        "audio.transcription.segment" -> {
                            val idx = obj["index"]?.jsonPrimitive?.intOrNull ?: segments.size
                            val startMs = ((obj["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).roundToLong().coerceAtLeast(0L)
                            val endMs = ((obj["end"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).roundToLong().coerceAtLeast(startMs)
                            val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                            if (text.isNotEmpty()) {
                                segments += AsrSegment(id = idx, startMs = startMs, endMs = endMs, text = text)
                            }
                        }
                        "audio.transcription.done" -> {
                            if (obj["finish_reason"]?.jsonPrimitive?.contentOrNull == "cancelled") {
                                throw UoaiHttpException(409, "request_cancelled", "ASR stream was cancelled")
                            }
                            resolvedText = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            resolvedDurationMs = obj["duration"]?.jsonPrimitive?.doubleOrNull?.let { (it * 1000.0).roundToLong() }
                                ?: resolvedDurationMs
                            resolvedProvider = obj["provider"]?.jsonPrimitive?.contentOrNull ?: resolvedProvider
                        }
                    }
                }

                val finalText = resolvedText.ifBlank { segments.joinToString(" ") { it.text } }
                val finalSegments = if (segments.isNotEmpty()) {
                    segments
                } else if (finalText.isNotBlank()) {
                    listOf(AsrSegment(0, 0L, (resolvedDurationMs ?: chunk.durationMs).coerceAtLeast(1L), finalText))
                } else {
                    emptyList()
                }
                RawAsrChunkResult(
                    requestId = resolvedReqId,
                    provider = resolvedProvider,
                    model = resolvedModel,
                    language = resolvedLang,
                    durationMs = resolvedDurationMs,
                    text = finalText,
                    segments = finalSegments,
                    granularity = if (segments.isNotEmpty()) TimestampGranularity.SEGMENT else TimestampGranularity.TEXT_ONLY,
                )
            }
        } catch (e: IOException) {
            if (call.isCanceled()) throw CancellationException("ASR HTTP call cancelled", e)
            throw e
        } finally {
            cancelRegistrar.setCancelAction(null)
        }
    }

    internal fun parseTranscriptionResponse(
        body: String,
        headerRequestId: String?,
        fallbackDurationMs: Long,
    ): RawAsrChunkResult {
        val dto = json.decodeFromString(TranscriptionResponseDto.serializer(), body)
        val durationMs = dto.duration?.let { (it * 1000.0).roundToLong() } ?: fallbackDurationMs
        val hasWordTimings = dto.segments.any { it.words.isNotEmpty() }
        val parsedSegments = dto.segments.mapIndexedNotNull { idx, seg ->
            val trimmed = seg.text.trim()
            if (trimmed.isEmpty()) return@mapIndexedNotNull null
            val startMs = (seg.start * 1000.0).roundToLong().coerceAtLeast(0L)
            val endMs = (seg.end * 1000.0).roundToLong().coerceAtLeast(startMs + 1L)
            AsrSegment(
                id = seg.id ?: idx,
                startMs = startMs,
                endMs = endMs,
                text = trimmed,
                words = seg.words.map { w ->
                    val ws = (w.start * 1000.0).roundToLong().coerceAtLeast(startMs)
                    val we = (w.end * 1000.0).roundToLong().coerceAtLeast(ws + 1L)
                    WordToken(text = w.word.trim(), startMs = ws, endMs = we, confidence = w.probability)
                }.filter { it.text.isNotEmpty() },
                noSpeechProb = seg.noSpeechProb,
            )
        }

        val cleanFullText = dto.text.trim()
        val finalSegments = when {
            parsedSegments.isNotEmpty() -> parsedSegments
            cleanFullText.isNotEmpty() -> listOf(
                AsrSegment(
                    id = 0,
                    startMs = 0L,
                    endMs = durationMs.coerceAtLeast(1L),
                    text = cleanFullText,
                ),
            )
            else -> emptyList()
        }

        val granularity = when {
            hasWordTimings -> TimestampGranularity.WORD
            parsedSegments.isNotEmpty() -> TimestampGranularity.SEGMENT
            else -> TimestampGranularity.TEXT_ONLY
        }

        return RawAsrChunkResult(
            requestId = headerRequestId ?: dto.id,
            provider = dto.provider,
            model = dto.model,
            language = dto.language,
            durationMs = durationMs,
            text = cleanFullText,
            segments = finalSegments,
            granularity = granularity,
            romanHinglish = dto.romanHinglish,
            devanagariHinglish = dto.devanagariHinglish,
        )
    }

    private suspend fun executeRequest(
        request: Request,
        onRequestIdAssigned: (String) -> Unit = {},
        cancelRegistrar: TransportCancelRegistrar = TransportCancelRegistrar {},
    ): Pair<String, String?> {
        val call = client.newCall(request)
        cancelRegistrar.setCancelAction(Runnable { call.cancel() })
        return try {
            val response = awaitCall(call)
            response.use { resp ->
                val reqId = resp.header("X-Request-Id")
                if (!reqId.isNullOrBlank()) {
                    onRequestIdAssigned(reqId)
                }
                val responseBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw mapHttpError(resp.code, responseBody)
                }
                responseBody to reqId
            }
        } catch (e: IOException) {
            if (call.isCanceled()) throw CancellationException("HTTP call cancelled", e)
            throw e
        } finally {
            cancelRegistrar.setCancelAction(null)
        }
    }

    private suspend fun awaitCall(call: Call): Response = awaitLoopbackCall(call)

    private fun mapHttpError(status: Int, body: String): UoaiHttpException =
        parseUoaiHttpError(json, status, body)

    private fun inferMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "wav" -> "audio/wav"
        "pcm", "raw" -> "audio/pcm"
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "webm" -> "audio/webm"
        else -> "audio/wav"
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun buildLoopbackClient(
            credentialStore: CredentialStore,
            readTimeoutSec: Long = UoaiConstants.READ_TIMEOUT_SEC,
            callTimeoutSec: Long = 0L,
        ): OkHttpClient =
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
                .connectTimeout(UoaiConstants.CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
                .writeTimeout(UoaiConstants.WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
                .apply {
                    if (callTimeoutSec > 0L) callTimeout(callTimeoutSec, TimeUnit.SECONDS)
                }
                .addInterceptor(LoopbackOnlyInterceptor())
                .addInterceptor(BearerAuthInterceptor(credentialStore))
                .build()
    }
}

internal suspend fun awaitLoopbackCall(call: Call): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) {
                cont.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }
    })
}

internal fun parseUoaiHttpError(json: Json, status: Int, body: String): UoaiHttpException {
    val errObj = runCatching { json.parseToJsonElement(body).jsonObject["error"] as? JsonObject }.getOrNull()
    val code = errObj?.get("code")?.jsonPrimitive?.contentOrNull ?: "http_$status"
    val message = errObj?.get("message")?.jsonPrimitive?.contentOrNull
        ?: body.take(200).ifBlank { "HTTP $status" }
    return UoaiHttpException(status, code, TokenRedactor.redact(message))
}

/**
 * Enforces the zero-external-network privacy guarantee at the OkHttp transport layer.
 * Any non-loopback host is rejected immediately before opening a socket.
 */
class LoopbackOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (host != "127.0.0.1" && host != "localhost") {
            throw SecurityException("External network request blocked by privacy policy: host=$host")
        }
        return chain.proceed(chain.request())
    }
}

/**
 * Attaches the Keystore-backed Bearer token to every authenticated loopback request.
 * Never logs Authorization headers.
 */
class BearerAuthInterceptor(private val credentialStore: CredentialStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.url.encodedPath.endsWith("/health")) {
            return chain.proceed(original)
        }
        val token = credentialStore.loadToken()
            ?: throw UoaiHttpException(401, "missing_token", "App is not registered with UOAI.")
        val authed = original.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
        return chain.proceed(authed)
    }
}

@Serializable
private data class AudioStatusDto(
    val state: String = "UNKNOWN",
    @SerialName("model_loaded") val modelLoaded: Boolean = false,
    @SerialName("active_model_id") val activeModelId: String = "",
    @SerialName("active_profile") val activeProfile: String = "",
    @SerialName("auto_load_enabled") val autoLoadEnabled: Boolean = true,
    @SerialName("default_language") val defaultLanguage: String = "auto",
    @SerialName("queue_depth") val queueDepth: Int = 0,
    @SerialName("running_request_id") val runningRequestId: String? = null,
    val error: String? = null,
    @SerialName("max_upload_bytes") val maxUploadBytes: Long = UoaiConstants.MAX_AUDIO_UPLOAD_BYTES_DEFAULT,
    @SerialName("max_audio_duration_sec") val maxAudioDurationSec: Int = UoaiConstants.MAX_AUDIO_DURATION_SEC_DEFAULT,
    @SerialName("supported_formats") val supportedFormats: List<String> = emptyList(),
    @SerialName("gemma4_audio_ready") val gemma4AudioReady: Boolean = false,
    @SerialName("preferred_provider") val preferredProvider: String = "gemma4",
    @SerialName("external_providers_count") val externalProvidersCount: Int = 0,
)

@Serializable
private data class AudioModelListDto(
    val data: List<AudioModelDto> = emptyList(),
)

@Serializable
private data class AudioModelDto(
    val id: String,
    val profile: String = "",
    val name: String = id,
    val format: String? = null,
    val quantization: String? = null,
    val multilingual: Boolean = true,
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    @SerialName("approx_ram_mb") val approxRamMb: Int = 0,
    val installed: Boolean = false,
    val selected: Boolean = false,
    val loaded: Boolean = false,
    val recommended: Boolean = false,
    val provider: String = "whisper",
    @SerialName("engine_type") val engineType: String = "local_asr",
)

@Serializable
private data class AudioProviderListDto(
    val data: List<AudioProviderDto> = emptyList(),
)

@Serializable
private data class AudioProviderDto(
    val id: String,
    val name: String = id,
    val kind: String = "local_asr",
    val builtin: Boolean = false,
    val enabled: Boolean = true,
    val ready: Boolean = false,
    val recommended: Boolean = false,
    @SerialName("base_url") val baseUrl: String? = null,
    @SerialName("default_model") val defaultModel: String? = null,
    val models: List<String> = emptyList(),
    @SerialName("supports_streaming") val supportsStreaming: Boolean = false,
    val note: String? = null,
)

@Serializable
private data class AudioModelLoadDto(
    val loaded: Boolean = false,
    @SerialName("model_id") val modelId: String = "",
    val state: String = "",
    @SerialName("load_time_ms") val loadTimeMs: Long = 0L,
)

@Serializable
private data class AudioModelUnloadDto(
    val unloaded: Boolean = false,
    val state: String = "",
)

@Serializable
private data class TranscriptionResponseDto(
    val id: String? = null,
    val text: String = "",
    val model: String = "auto",
    val language: String = "auto",
    val duration: Double? = null,
    val segments: List<TranscriptionSegmentDto> = emptyList(),
    val provider: String? = null,
    @SerialName("roman_hinglish") val romanHinglish: String? = null,
    @SerialName("devanagari_hinglish") val devanagariHinglish: String? = null,
)

@Serializable
private data class TranscriptionSegmentDto(
    val id: Int? = null,
    val start: Double = 0.0,
    val end: Double = 0.0,
    val text: String = "",
    @SerialName("no_speech_prob") val noSpeechProb: Float? = null,
    val words: List<TranscriptionWordDto> = emptyList(),
)

@Serializable
private data class TranscriptionWordDto(
    val word: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0,
    val probability: Float? = null,
)
