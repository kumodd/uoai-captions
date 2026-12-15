package com.uoai.captions.core.uoai

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.uoai.captions.core.model.AsrRequestConfig
import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.RegistrationErrorCode
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.model.TimestampGranularity
import com.uoai.captions.core.model.UoaiAudioModelInfo
import com.uoai.captions.core.model.UoaiAudioProviderInfo
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import com.uoai.captions.core.model.UoaiCapabilitiesInfo
import com.uoai.captions.core.model.UoaiConstants
import com.uoai.captions.core.model.UoaiHealthInfo
import com.uoai.captions.core.model.UoaiLlmModelInfo
import com.uoai.sdk.ChatMessage
import com.uoai.sdk.ClientConfig
import com.uoai.sdk.RegistrationResult
import com.uoai.sdk.UniversalAIClient
import com.uoai.sdk.exceptions.NotRegisteredException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Path A of the hybrid UOAI architecture: wraps the compiled sdk-release.aar
 * [UniversalAIClient] for OS-verified registration, Keystore token persistence,
 * health/models/capabilities checks, LLM chat completions, and request cancellation.
 */
@Singleton
class SdkUoaiControlClient @Inject constructor(
    @ApplicationContext context: Context,
    private val credentialStore: CredentialStore,
) : UoaiControlClient {

    private val okHttpChatClient = OkHttpLlmChatClient(credentialStore = credentialStore)

    internal val sdkClient: UniversalAIClient = UniversalAIClient(
        context = context.applicationContext,
        config = ClientConfig(
            baseUrl = UoaiConstants.BASE_URL,
            model = "auto",
            features = listOf("chat", "streaming"),
            providerPackage = UoaiConstants.PROVIDER_PACKAGE,
            requestTimeoutMs = (UoaiConstants.READ_TIMEOUT_SEC * 1000L).toInt(),
        ),
    )

    override fun isProviderInstalled(): Boolean = sdkClient.isProviderInstalled()

    override fun isRegistered(): Boolean = sdkClient.isRegistered || credentialStore.hasToken()

    override fun getClientId(): String? = credentialStore.loadClientId()

    /**
     * Never attaches FLAG_ACTIVITY_NEW_TASK so Android preserves caller identity
     * and APK SHA-256 certificate verification inside com.uoai.provider.
     */
    override fun buildRegistrationIntent(): Intent = sdkClient.registrationIntent()

    override fun buildOpenProviderIntent(): Intent? = sdkClient.openProviderIntent()

    override fun handleRegistrationResult(resultCode: Int, data: Intent?): RegistrationOutcome {
        val sdkResult = sdkClient.handleRegistrationResult(resultCode, data)
        return when (sdkResult) {
            RegistrationResult.Approved -> {
                val token = data?.getStringExtra("token")
                val clientId = data?.getStringExtra("client_id")
                if (resultCode == Activity.RESULT_OK && !token.isNullOrBlank()) {
                    credentialStore.save(token, clientId)
                }
                RegistrationOutcome.Approved(clientId = clientId ?: credentialStore.loadClientId())
            }
            is RegistrationResult.Denied -> {
                val code = RegistrationErrorCode.fromRaw(sdkResult.code)
                RegistrationOutcome.Denied(
                    code = code,
                    rawCode = sdkResult.code,
                    message = TokenRedactor.redact(sdkResult.message),
                )
            }
        }
    }

    override fun clearCredentials() {
        sdkClient.clearCredentials()
        credentialStore.clear()
    }

    override suspend fun getHealth(): UoaiHealthInfo {
        val h = sdkClient.health()
        return UoaiHealthInfo(
            status = h.status,
            modelState = h.modelState,
            modelLoaded = h.modelLoaded,
            modelError = h.modelError?.let(TokenRedactor::redact),
        )
    }

    override suspend fun getModels(): List<UoaiLlmModelInfo> = runWithAuthCleanup {
        sdkClient.models().map { m ->
            UoaiLlmModelInfo(
                id = m.id,
                name = m.name,
                format = m.format,
                quantization = m.quantization,
                sizeBytes = m.sizeBytes,
                ready = m.ready,
                contextWindow = m.contextWindow,
            )
        }
    }

    override suspend fun getCapabilities(): UoaiCapabilitiesInfo = runWithAuthCleanup {
        val c = sdkClient.capabilities()
        UoaiCapabilitiesInfo(
            features = c.features,
            maxRequestBytes = c.maxRequestBytes,
            maxTokensLimit = c.maxTokensLimit,
            concurrentGenerations = c.concurrentGenerations,
            contextWindowTokens = c.contextWindowTokens ?: 8_192,
            defaultMaxTokens = c.defaultMaxTokens ?: 2_048,
            providerTools = c.providerTools,
        )
    }

    override suspend fun chatCompletion(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        maxTokens: Int,
        onRequestIdAssigned: (String) -> Unit,
        cancelRegistrar: TransportCancelRegistrar,
    ): ChatCompletionOutput = runWithAuthCleanup {
        if (credentialStore.hasToken()) {
            return@runWithAuthCleanup okHttpChatClient.chatCompletion(
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                maxTokens = maxTokens,
                onRequestIdAssigned = onRequestIdAssigned,
                cancelRegistrar = cancelRegistrar,
            )
        }
        val messages = buildList {
            if (systemPrompt.isNotBlank()) add(ChatMessage(role = "system", content = systemPrompt))
            add(ChatMessage(role = "user", content = userPrompt))
        }
        val res = withContext(Dispatchers.IO) {
            sdkClient.chat(
                messages = messages,
                model = model.ifBlank { "auto" },
                temperature = temperature,
                maxTokens = maxTokens,
            )
        }
        res.requestId?.let(onRequestIdAssigned)
        ChatCompletionOutput(content = res.text, requestId = res.requestId)
    }

    override suspend fun cancelRequest(requestId: String): Boolean {
        if (requestId.isBlank()) return false
        if (credentialStore.hasToken()) {
            return okHttpChatClient.cancelRequest(requestId)
        }
        return runCatching { sdkClient.cancel(requestId) }.getOrDefault(false)
    }

    private suspend inline fun <T> runWithAuthCleanup(block: () -> T): T = try {
        block()
    } catch (e: NotRegisteredException) {
        clearCredentials()
        throw e
    } catch (e: UoaiHttpException) {
        if (e.httpStatus == 401 || e.errorCode in setOf("missing_token", "invalid_token")) {
            clearCredentials()
        }
        throw e
    }
}

/**
 * Hybrid ASR data source combining Path B ([OkHttpAsrDataSource] for strict loopback
 * enforcement, immediate Call.cancel(), and full SSE/multipart header tracking) with
 * automatic fallback to Path A ([UniversalAIClient] from sdk-release.aar) if credentials
 * exist only in the SDK store.
 */
@Singleton
class HybridAsrDataSource @Inject constructor(
    private val credentialStore: CredentialStore,
    private val sdkControlClient: SdkUoaiControlClient,
) : AsrDataSource {

    private val okHttpSource = OkHttpAsrDataSource(credentialStore = credentialStore)

    private val useOkHttp: Boolean
        get() = credentialStore.hasToken()

    override suspend fun getAudioStatus(): UoaiAudioStatusInfo =
        if (useOkHttp) {
            okHttpSource.getAudioStatus()
        } else {
            val s = sdkControlClient.sdkClient.audioStatus()
            UoaiAudioStatusInfo(
                state = s.state,
                modelLoaded = s.modelLoaded,
                activeModelId = s.activeModelId,
                activeProfile = s.activeProfile,
                autoLoadEnabled = s.autoLoadEnabled,
                defaultLanguage = s.defaultLanguage,
                queueDepth = s.queueDepth,
                runningRequestId = s.runningRequestId,
                error = s.error,
                maxUploadBytes = s.maxUploadBytes,
                maxAudioDurationSec = s.maxAudioDurationSec,
                supportedFormats = s.supportedFormats,
                gemma4AudioReady = s.gemma4AudioReady,
                preferredProvider = s.preferredProvider,
                externalProvidersCount = s.externalProvidersCount,
            )
        }

    override suspend fun getAudioModels(): List<UoaiAudioModelInfo> =
        if (useOkHttp) {
            okHttpSource.getAudioModels()
        } else {
            sdkControlClient.sdkClient.audioModels().map { m ->
                UoaiAudioModelInfo(
                    id = m.id,
                    profile = m.profile,
                    name = m.name,
                    format = m.format,
                    quantization = m.quantization,
                    multilingual = m.multilingual,
                    sizeBytes = m.sizeBytes,
                    approxRamMb = m.approxRamMb,
                    installed = m.installed,
                    selected = m.selected,
                    loaded = m.loaded,
                    recommended = m.recommended,
                    provider = m.provider,
                    engineType = m.engineType,
                )
            }
        }

    override suspend fun getAudioProviders(): List<UoaiAudioProviderInfo> =
        if (useOkHttp) {
            okHttpSource.getAudioProviders()
        } else {
            sdkControlClient.sdkClient.audioProviders().map { p ->
                UoaiAudioProviderInfo(
                    id = p.id,
                    name = p.name,
                    kind = p.kind,
                    builtin = p.builtin,
                    enabled = p.enabled,
                    ready = p.ready,
                    recommended = p.recommended,
                    baseUrl = p.baseUrl,
                    defaultModel = p.defaultModel,
                    models = p.models,
                    supportsStreaming = p.supportsStreaming,
                    note = p.note,
                )
            }
        }

    override suspend fun loadAudioModel(model: String?): AudioModelActionResult =
        if (useOkHttp) {
            okHttpSource.loadAudioModel(model)
        } else {
            val res = sdkControlClient.sdkClient.loadAudioModel(model)
            AudioModelActionResult(
                success = res.loaded,
                state = res.state,
                modelId = res.modelId,
                loadTimeMs = res.loadTimeMs,
            )
        }

    override suspend fun unloadAudioModel(force: Boolean): AudioModelActionResult =
        if (useOkHttp) {
            okHttpSource.unloadAudioModel(force)
        } else {
            val res = sdkControlClient.sdkClient.unloadAudioModel(force)
            AudioModelActionResult(success = res.unloaded, state = res.state)
        }

    override suspend fun transcribeChunk(
        chunk: AudioChunkDescriptor,
        config: AsrRequestConfig,
        onRequestIdAssigned: (String) -> Unit,
        cancelRegistrar: TransportCancelRegistrar,
    ): RawAsrChunkResult =
        if (useOkHttp) {
            okHttpSource.transcribeChunk(chunk, config, onRequestIdAssigned, cancelRegistrar)
        } else {
            val res = sdkControlClient.sdkClient.transcribe(
                audioFile = File(chunk.filePath),
                model = config.modelId.ifBlank { "auto" },
                language = config.language?.takeIf { it.isNotBlank() && it != "auto" },
                prompt = config.prompt,
                temperature = config.temperature,
                timestamps = config.timestamps,
                provider = config.providerId?.takeIf { it.isNotBlank() && it != "auto" },
                script = config.script,
            )
            onRequestIdAssigned(res.id)
            val segments = res.segments.mapIndexedNotNull { idx, seg ->
                val text = seg.text.trim()
                if (text.isEmpty()) return@mapIndexedNotNull null
                val startMs = (seg.start * 1000.0).roundToLong().coerceAtLeast(0L)
                val endMs = (seg.end * 1000.0).roundToLong().coerceAtLeast(startMs + 1L)
                AsrSegment(id = seg.id, startMs = startMs, endMs = endMs, text = text, noSpeechProb = seg.noSpeechProb)
            }
            val durationMs = res.duration?.let { (it * 1000.0).roundToLong() } ?: chunk.durationMs
            val fallbackSegments = if (segments.isEmpty() && res.text.isNotBlank()) {
                listOf(AsrSegment(0, 0L, durationMs.coerceAtLeast(1L), res.text.trim()))
            } else {
                segments
            }
            RawAsrChunkResult(
                requestId = res.id,
                provider = res.provider,
                model = res.model,
                language = res.language,
                durationMs = durationMs,
                text = res.text,
                segments = fallbackSegments,
                granularity = if (segments.isNotEmpty()) TimestampGranularity.SEGMENT else TimestampGranularity.TEXT_ONLY,
                romanHinglish = res.romanHinglish,
                devanagariHinglish = res.devanagariHinglish,
            )
        }
}
