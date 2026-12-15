package com.uoai.captions.core.model

sealed class AppError(
    val title: String,
    val message: String,
    val recoveryActionLabel: String? = null,
    val recoveryHint: String? = null,
    val isUserCancellation: Boolean = false,
) {
    class ProviderNotInstalled : AppError(
        title = "UOAI Provider Required",
        message = "Universal Offline AI Provider (com.uoai.provider) is not installed on this device.",
        recoveryActionLabel = "Recheck Installation",
        recoveryHint = "Install Universal Offline AI Provider to run on-device speech recognition and Gemma 4 caption refinement.",
    )

    class ProviderStopped(detail: String? = null) : AppError(
        title = "Local AI Provider Stopped",
        message = detail ?: "UOAI API service is not running on 127.0.0.1:8765.",
        recoveryActionLabel = "Open UOAI",
        recoveryHint = "Open Universal Offline AI Provider, tap Start API, then return and tap Retry.",
    )

    class RegistrationRequired(detail: String? = null) : AppError(
        title = "Connect Local AI",
        message = detail ?: "Authorize this app with Universal Offline AI Provider before generating captions.",
        recoveryActionLabel = "Connect Local AI",
        recoveryHint = "Approve chat and speech-to-text permissions in the UOAI prompt.",
    )

    class RegistrationFailed(val code: RegistrationErrorCode, detail: String) : AppError(
        title = when (code) {
            RegistrationErrorCode.CERTIFICATE_MISMATCH -> "Signing Certificate Mismatch"
            RegistrationErrorCode.DISABLED -> "Client Disabled in UOAI"
            RegistrationErrorCode.REJECTED -> "Authorization Rejected"
            RegistrationErrorCode.NO_CALLER -> "Registration Launch Error"
            RegistrationErrorCode.IDENTITY -> "App Identity Verification Failed"
            RegistrationErrorCode.CANCELLED -> "Registration Cancelled"
            RegistrationErrorCode.UNKNOWN -> "Registration Failed"
        },
        message = detail,
        recoveryActionLabel = if (code == RegistrationErrorCode.DISABLED) "Open UOAI" else "Try Again",
        recoveryHint = when (code) {
            RegistrationErrorCode.CERTIFICATE_MISMATCH ->
                "Remove the old client entry for this app inside UOAI → Clients, then register again."
            RegistrationErrorCode.DISABLED ->
                "Open UOAI → Clients and re-enable UOAI Captions."
            RegistrationErrorCode.REJECTED ->
                "Tap Connect Local AI and approve the requested permissions."
            else -> "Return to Home and tap Connect Local AI."
        },
    )

    class PermissionDenied(val missingPermission: String?, detail: String) : AppError(
        title = "Missing UOAI Permission",
        message = detail,
        recoveryActionLabel = "Open UOAI",
        recoveryHint = "Enable ${missingPermission ?: "required audio and chat"} permissions for UOAI Captions in UOAI → Clients.",
    )

    class ModelNotInstalled(detail: String? = null) : AppError(
        title = "No AI Model Installed",
        message = detail ?: "No Gemma 4 or local ASR model is installed in UOAI.",
        recoveryActionLabel = "Open UOAI",
        recoveryHint = "Download a Gemma 4 (E2B/E4B) or Whisper/Cactus model in UOAI, then tap Retry.",
    )

    class ModelNotLoaded(detail: String? = null) : AppError(
        title = "Installed Model Not Loaded",
        message = detail ?: "A model is installed on disk in UOAI but is not currently loaded into memory.",
        recoveryActionLabel = "Open UOAI",
        recoveryHint = "Open UOAI and load the installed model into RAM, then tap Retry.",
    )

    class ModelNotFound(val requestedModel: String, detail: String) : AppError(
        title = "Model Not Found",
        message = detail,
        recoveryActionLabel = "Refresh Models",
        recoveryHint = "Re-query available models and choose an installed model.",
    )

    class ExternalAudioConsentRequired(val providerName: String) : AppError(
        title = "External Audio Provider Active",
        message = UoaiConstants.EXTERNAL_AUDIO_WARNING_TEXT,
        recoveryActionLabel = "Open UOAI",
        recoveryHint = "Active route: $providerName. Switch to Local Audio in UOAI or explicitly confirm continuing.",
    )

    class PayloadTooLarge(detail: String) : AppError(
        title = "Audio or Request Payload Too Large",
        message = detail,
        recoveryActionLabel = "Retry With Smaller Chunks",
        recoveryHint = "The app will automatically reduce chunk duration to fit provider payload limits.",
    )

    class ProviderQueueFull(detail: String) : AppError(
        title = "UOAI Queue Full",
        message = detail,
        recoveryActionLabel = "Retry",
        recoveryHint = "Another app is currently using the local AI worker. Wait a moment and retry.",
    )

    class ProviderTimeout(detail: String) : AppError(
        title = "Local AI Request Timed Out",
        message = detail,
        recoveryActionLabel = "Retry",
        recoveryHint = "Try a shorter chunk window or continue with raw ASR output.",
    )

    class Cancelled : AppError(
        title = "Cancelled",
        message = "Operation was cancelled.",
        isUserCancellation = true,
    )

    class NoAudioTrack : AppError(
        title = "No Audio Track Found",
        message = "The selected video does not contain an audio track to transcribe.",
        recoveryActionLabel = "Choose Another Video",
        recoveryHint = "Pick a video containing spoken audio.",
    )

    class NoSpeechDetected : AppError(
        title = "No Speech Detected",
        message = "No spoken dialogue was detected in this video's audio track.",
        recoveryActionLabel = "Add Captions Manually",
        recoveryHint = "Your video is ready in the editor so you can add captions manually.",
    )

    class UnsupportedMedia(detail: String) : AppError(
        title = "Unsupported Video File",
        message = detail,
        recoveryActionLabel = "Choose Another Video",
        recoveryHint = "Supported containers: MP4, MOV, MKV, WebM with H.264/H.265 video and AAC/MP3/Opus/PCM audio.",
    )

    class InsufficientStorage(val requiredMb: Long, val availableMb: Long) : AppError(
        title = "Insufficient Storage",
        message = "At least ${requiredMb} MB of free space is required, but only ${availableMb} MB is available.",
        recoveryActionLabel = "Clear App Cache",
        recoveryHint = "Free up device storage or clear temporary caption cache and retry.",
    )

    class Export4kHardwareFailed(detail: String) : AppError(
        title = "4K Hardware Encoding Failed",
        message = detail,
        recoveryActionLabel = "Export at 1080p",
        recoveryHint = "Incomplete output was removed. Export at 1080p for reliable hardware acceleration.",
    )

    class LlmRefinementFailed(detail: String) : AppError(
        title = "Contextual Refinement Skipped",
        message = detail,
        recoveryActionLabel = "Retry Refinement",
        recoveryHint = "Your raw ASR transcript was preserved safely and is ready to edit.",
    )

    class Generic(title: String, message: String, recoveryHint: String? = null) : AppError(
        title = title,
        message = message,
        recoveryActionLabel = "Retry",
        recoveryHint = recoveryHint,
    )
}
