package com.uoai.captions.core.uoai

import android.content.Intent
import com.uoai.captions.core.model.AsrRequestConfig
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.RegistrationOutcome
import com.uoai.captions.core.model.UoaiAudioModelInfo
import com.uoai.captions.core.model.UoaiAudioProviderInfo
import com.uoai.captions.core.model.UoaiAudioStatusInfo
import com.uoai.captions.core.model.UoaiCapabilitiesInfo
import com.uoai.captions.core.model.UoaiHealthInfo
import com.uoai.captions.core.model.UoaiLlmModelInfo

/**
 * Domain boundary for UOAI SDK lifecycle, registration, LLM chat completions, and request cancellation.
 */
interface UoaiControlClient {
    fun isProviderInstalled(): Boolean
    fun isRegistered(): Boolean
    fun getClientId(): String?
    fun buildRegistrationIntent(): Intent
    fun buildOpenProviderIntent(): Intent?
    fun handleRegistrationResult(resultCode: Int, data: Intent?): RegistrationOutcome
    fun clearCredentials()

    suspend fun getHealth(): UoaiHealthInfo
    suspend fun getModels(): List<UoaiLlmModelInfo>
    suspend fun getCapabilities(): UoaiCapabilitiesInfo
    suspend fun chatCompletion(
        model: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        maxTokens: Int,
        onRequestIdAssigned: (String) -> Unit = {},
        cancelRegistrar: TransportCancelRegistrar = TransportCancelRegistrar {},
    ): ChatCompletionOutput

    suspend fun cancelRequest(requestId: String): Boolean
}

data class ChatCompletionOutput(
    val content: String,
    val requestId: String?,
)

fun interface TransportCancelRegistrar {
    fun setCancelAction(action: Runnable?)
}

/**
 * Domain boundary for UOAI v1 audio endpoints (Gemma 4 direct multimodal, Whisper, Cactus Hinglish, external routing).
 */
interface AsrDataSource {
    suspend fun getAudioStatus(): UoaiAudioStatusInfo
    suspend fun getAudioModels(): List<UoaiAudioModelInfo>
    suspend fun getAudioProviders(): List<UoaiAudioProviderInfo>
    suspend fun loadAudioModel(model: String?): AudioModelActionResult
    suspend fun unloadAudioModel(force: Boolean = false): AudioModelActionResult
    suspend fun transcribeChunk(
        chunk: AudioChunkDescriptor,
        config: AsrRequestConfig,
        onRequestIdAssigned: (String) -> Unit = {},
        cancelRegistrar: TransportCancelRegistrar = TransportCancelRegistrar {},
    ): RawAsrChunkResult
}

data class AudioModelActionResult(
    val success: Boolean,
    val state: String,
    val modelId: String? = null,
    val loadTimeMs: Long = 0L,
)

class UoaiHttpException(
    val httpStatus: Int,
    val errorCode: String,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
