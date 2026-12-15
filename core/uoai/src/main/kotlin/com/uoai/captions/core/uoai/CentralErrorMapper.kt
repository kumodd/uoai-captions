package com.uoai.captions.core.uoai

import com.uoai.captions.core.model.AppError
import com.uoai.sdk.exceptions.ApiException
import com.uoai.sdk.exceptions.ModelNotReadyException
import com.uoai.sdk.exceptions.NotRegisteredException
import com.uoai.sdk.exceptions.PermissionDeniedException
import com.uoai.sdk.exceptions.ProviderNotInstalledException
import com.uoai.sdk.exceptions.ProviderNotRunningException
import com.uoai.sdk.exceptions.RequestCancelledException
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

/**
 * Centralized error normalizer mapping SDK, OkHttp, and media exceptions into
 * actionable typed [AppError] instances (BRD §24 / System Design §9).
 */
object CentralErrorMapper {

    fun map(throwable: Throwable, requestedModel: String = "auto"): AppError {
        val safeMessage = TokenRedactor.redact(throwable.message)
        return when (throwable) {
            is CancellationException -> AppError.Cancelled()
            is RequestCancelledException -> AppError.Cancelled()
            is ProviderNotInstalledException -> AppError.ProviderNotInstalled()
            is ProviderNotRunningException -> AppError.ProviderStopped(safeMessage.ifBlank { null })
            is NotRegisteredException -> AppError.RegistrationRequired(safeMessage.ifBlank { null })
            is PermissionDeniedException -> AppError.PermissionDenied(
                missingPermission = inferPermissionFromMessage(safeMessage),
                detail = safeMessage.ifBlank { "UOAI denied permission for this operation." },
            )
            is ModelNotReadyException -> AppError.ModelNotLoaded(safeMessage.ifBlank { null })
            is ApiException -> mapHttpStatus(throwable.httpStatus, throwable.code, safeMessage, requestedModel)
            is UoaiHttpException -> mapHttpStatus(throwable.httpStatus, throwable.errorCode, safeMessage, requestedModel)
            is ConnectException -> AppError.ProviderStopped("Could not connect to UOAI at 127.0.0.1:8765.")
            is SocketTimeoutException -> AppError.ProviderTimeout("Local AI request timed out while waiting for UOAI.")
            is SecurityException -> AppError.Generic(
                title = "Security Restriction",
                message = safeMessage.ifBlank { "Access or network security check blocked this request." },
                recoveryHint = "Ensure media access is granted and requests stay strictly on 127.0.0.1.",
            )
            is IOException -> AppError.ProviderStopped(
                safeMessage.ifBlank { "Connection to UOAI was interrupted." },
            )
            else -> AppError.Generic(
                title = "Unexpected Error",
                message = safeMessage.ifBlank { "An unexpected error occurred during processing." },
            )
        }
    }

    fun mapHttpStatus(
        status: Int,
        code: String,
        rawMessage: String,
        requestedModel: String = "auto",
    ): AppError {
        val message = TokenRedactor.redact(rawMessage).ifBlank { "UOAI returned HTTP $status ($code)." }
        return when {
            status == 401 || code == "missing_token" || code == "invalid_token" ->
                AppError.RegistrationRequired("Your UOAI authorization token expired or was revoked. Please connect again.")
            status == 403 || code == "permission_denied" ->
                AppError.PermissionDenied(inferPermissionFromMessage(message), message)
            status == 404 || code == "model_not_found" || code == "provider_not_found" ->
                AppError.ModelNotFound(requestedModel, message)
            status == 409 && code == "request_cancelled" ->
                AppError.Cancelled()
            status == 409 && code == "asr_busy" ->
                AppError.ProviderQueueFull("UOAI ASR engine is busy with another request.")
            status == 413 || code == "request_too_large" || code == "audio_too_large" ->
                AppError.PayloadTooLarge(message)
            status == 429 || code == "queue_full" ->
                AppError.ProviderQueueFull(message)
            status == 503 || code == "model_not_ready" || code == "asr_model_not_ready" ->
                AppError.ModelNotLoaded(message)
            status == 504 || code == "request_timeout" || code == "external_provider_timeout" ->
                AppError.ProviderTimeout(message)
            status == 400 && code == "gemma4_audio_unsupported" ->
                AppError.ModelNotLoaded("Active Gemma 4 model does not include the audio encoder. Load Gemma 4 E2B or E4B, or select Whisper/Cactus.")
            status == 400 && code == "audio_too_long" ->
                AppError.PayloadTooLarge("Audio segment exceeded UOAI's max duration limit. Smaller chunks are required.")
            "Failed to invoke the compiled model" in message ||
                "clEnqueueNDRangeKernel" in message ||
                "litert_lm" in message ->
                AppError.Generic(
                    title = "Local LLM Hardware Limit",
                    message = "UOAI local LLM hit a GPU/memory limit. Tap Open UOAI to reload or switch accelerator (CPU/GPU), then retry.",
                    recoveryHint = "Open UOAI Provider, reload Gemma 4 / Qwen or switch GPU to CPU, then retry.",
                )
            else -> AppError.Generic(
                title = "UOAI Error ($status)",
                message = message,
                recoveryHint = "Check UOAI status and retry.",
            )
        }
    }

    fun isRetryableQueueOrLoadingError(throwable: Throwable): Boolean = when (throwable) {
        is UoaiHttpException -> throwable.httpStatus == 429 ||
            (throwable.httpStatus == 409 && throwable.errorCode == "asr_busy") ||
            (throwable.httpStatus == 503 && throwable.errorCode in setOf("model_not_ready", "asr_model_not_ready"))
        is ApiException -> throwable.httpStatus == 429 || throwable.httpStatus == 503
        else -> false
    }

    fun isUnauthorized(throwable: Throwable): Boolean = when (throwable) {
        is NotRegisteredException -> true
        is UoaiHttpException -> throwable.httpStatus == 401 || throwable.errorCode in setOf("missing_token", "invalid_token")
        is ApiException -> throwable.httpStatus == 401
        else -> false
    }

    fun isCancellation(throwable: Throwable): Boolean = when (throwable) {
        is CancellationException, is RequestCancelledException -> true
        is UoaiHttpException -> throwable.httpStatus == 409 && throwable.errorCode == "request_cancelled"
        is ApiException -> throwable.httpStatus == 409 && throwable.code == "request_cancelled"
        else -> false
    }

    private fun inferPermissionFromMessage(message: String): String? {
        val lower = message.lowercase()
        return when {
            "speech_to_text" in lower -> "speech_to_text"
            "asr_model_control" in lower -> "asr_model_control"
            "streaming" in lower -> "streaming"
            "chat" in lower -> "chat"
            else -> null
        }
    }
}
