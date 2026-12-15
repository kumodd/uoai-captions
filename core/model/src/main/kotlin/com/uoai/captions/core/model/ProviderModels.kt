package com.uoai.captions.core.model

import kotlinx.serialization.Serializable

object UoaiConstants {
    const val PROVIDER_PACKAGE = "com.uoai.provider"
    const val REGISTER_ACTION = "com.uoai.provider.action.REGISTER"
    const val BASE_URL = "http://127.0.0.1:8765/v1"
    const val CONNECT_TIMEOUT_SEC = 3L
    const val READ_TIMEOUT_SEC = 300L
    const val WRITE_TIMEOUT_SEC = 300L
    const val MAX_CHAT_REQUEST_BYTES = 2_097_152L
    const val MAX_AUDIO_UPLOAD_BYTES_DEFAULT = 26_214_400L
    const val MAX_AUDIO_DURATION_SEC_DEFAULT = 600
    const val MAX_TOKENS_HARD_LIMIT = 32_768
    const val CONCURRENT_GENERATIONS = 1

    const val EXTERNAL_AUDIO_WARNING_TEXT =
        "UOAI is currently configured to use an external audio provider. " +
            "Switch to Local Audio in UOAI for offline processing, or explicitly choose to continue with external processing."
}

enum class ProviderReadinessStatus {
    PROVIDER_NOT_INSTALLED,
    PROVIDER_STOPPED,
    REGISTRATION_REQUIRED,
    MODEL_NOT_INSTALLED,
    MODEL_NOT_LOADED,
    LOCAL_AUDIO_NOT_READY,
    EXTERNAL_AUDIO_PROVIDER_ACTIVE,
    LOCAL_AI_READY,
}

enum class RegistrationErrorCode {
    NO_CALLER,
    IDENTITY,
    CERTIFICATE_MISMATCH,
    DISABLED,
    REJECTED,
    CANCELLED,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): RegistrationErrorCode = when (raw?.lowercase()) {
            "no_caller" -> NO_CALLER
            "identity" -> IDENTITY
            "certificate_mismatch" -> CERTIFICATE_MISMATCH
            "disabled" -> DISABLED
            "rejected" -> REJECTED
            "cancelled", null -> CANCELLED
            else -> UNKNOWN
        }
    }
}

sealed interface RegistrationOutcome {
    data class Approved(val clientId: String?) : RegistrationOutcome
    data class Denied(
        val code: RegistrationErrorCode,
        val rawCode: String,
        val message: String,
    ) : RegistrationOutcome
}

@Serializable
data class UoaiHealthInfo(
    val status: String,
    val modelState: String,
    val modelLoaded: Boolean,
    val modelError: String? = null,
    val apiVersion: String = "v1",
)

@Serializable
data class UoaiLlmModelInfo(
    val id: String,
    val name: String? = null,
    val format: String? = null,
    val quantization: String? = null,
    val sizeBytes: Long? = null,
    val ready: Boolean = false,
    val contextWindow: Int? = null,
)

@Serializable
data class UoaiCapabilitiesInfo(
    val features: List<String> = emptyList(),
    val maxRequestBytes: Int = UoaiConstants.MAX_CHAT_REQUEST_BYTES.toInt(),
    val maxTokensLimit: Int = UoaiConstants.MAX_TOKENS_HARD_LIMIT,
    val concurrentGenerations: Int = UoaiConstants.CONCURRENT_GENERATIONS,
    val contextWindowTokens: Int = 8_192,
    val defaultMaxTokens: Int = 2_048,
    val providerTools: List<String> = emptyList(),
)

@Serializable
data class UoaiAudioStatusInfo(
    val state: String,
    val modelLoaded: Boolean,
    val activeModelId: String,
    val activeProfile: String,
    val autoLoadEnabled: Boolean = true,
    val defaultLanguage: String = "auto",
    val queueDepth: Int = 0,
    val runningRequestId: String? = null,
    val error: String? = null,
    val maxUploadBytes: Long = UoaiConstants.MAX_AUDIO_UPLOAD_BYTES_DEFAULT,
    val maxAudioDurationSec: Int = UoaiConstants.MAX_AUDIO_DURATION_SEC_DEFAULT,
    val supportedFormats: List<String> = emptyList(),
    val gemma4AudioReady: Boolean = false,
    val preferredProvider: String = "gemma4",
    val externalProvidersCount: Int = 0,
) {
    val isLocalAudioReady: Boolean get() = modelLoaded || gemma4AudioReady
}

@Serializable
data class UoaiAudioModelInfo(
    val id: String,
    val profile: String,
    val name: String,
    val format: String? = null,
    val quantization: String? = null,
    val multilingual: Boolean = true,
    val sizeBytes: Long = 0L,
    val approxRamMb: Int = 0,
    val installed: Boolean = false,
    val selected: Boolean = false,
    val loaded: Boolean = false,
    val recommended: Boolean = false,
    val provider: String = "whisper",
    val engineType: String = "local_asr",
)

@Serializable
data class UoaiAudioProviderInfo(
    val id: String,
    val name: String,
    val kind: String,
    val builtin: Boolean = false,
    val enabled: Boolean = true,
    val ready: Boolean = false,
    val recommended: Boolean = false,
    val baseUrl: String? = null,
    val defaultModel: String? = null,
    val models: List<String> = emptyList(),
    val supportsStreaming: Boolean = false,
    val note: String? = null,
) {
    val isExternal: Boolean get() = !builtin
}

data class ProviderPreflightSnapshot(
    val providerInstalled: Boolean,
    val isRegistered: Boolean,
    val clientId: String? = null,
    val health: UoaiHealthInfo? = null,
    val llmModels: List<UoaiLlmModelInfo> = emptyList(),
    val capabilities: UoaiCapabilitiesInfo? = null,
    val audioStatus: UoaiAudioStatusInfo? = null,
    val audioModels: List<UoaiAudioModelInfo> = emptyList(),
    val audioProviders: List<UoaiAudioProviderInfo> = emptyList(),
    val readinessStatus: ProviderReadinessStatus,
    val statusDetail: String,
    val isExternalAudioActive: Boolean = false,
    val activeAudioProviderName: String? = null,
    val activeAudioProviderId: String? = null,
    val checkedAtMs: Long = System.currentTimeMillis(),
) {
    val activeLlmModel: UoaiLlmModelInfo?
        get() = llmModels.firstOrNull { it.ready } ?: llmModels.firstOrNull()

    val isLlmReady: Boolean
        get() = health?.modelLoaded == true || llmModels.any { it.ready }

    val canRunTranscription: Boolean
        get() = readinessStatus == ProviderReadinessStatus.LOCAL_AI_READY ||
            readinessStatus == ProviderReadinessStatus.EXTERNAL_AUDIO_PROVIDER_ACTIVE

    fun effectiveMaxOutputTokens(requestedMaxTokens: Int?): Int {
        val cap = capabilities ?: return requestedMaxTokens?.coerceIn(1, UoaiConstants.MAX_TOKENS_HARD_LIMIT) ?: 2048
        val desired = requestedMaxTokens ?: cap.defaultMaxTokens
        return minOf(desired, cap.maxTokensLimit, UoaiConstants.MAX_TOKENS_HARD_LIMIT).coerceAtLeast(1)
    }

    fun isProviderExternal(providerId: String?): Boolean {
        if (providerId.isNullOrBlank() || providerId == "auto") return isExternalAudioActive
        val matched = audioProviders.firstOrNull { it.id == providerId }
        if (matched != null) return matched.isExternal
        return providerId !in setOf("gemma4", "whisper", "cactus")
    }
}
