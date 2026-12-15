package com.uoai.captions.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class JobStage {
    IDLE,
    PREFLIGHT_CHECKING,
    AWAITING_EXTERNAL_AUDIO_CONSENT,
    EXTRACTING_AUDIO,
    CHUNKING_AND_TRANSCRIBING,
    REFINING_WITH_LLM,
    TRANSLATING_CAPTIONS,
    ALIGNING_AND_SEGMENTING,
    READY_FOR_EDITING,
    EXPORTING_VIDEO,
    EXPORT_COMPLETED,
    EXPORT_FAILED_4K_OFFER_1080P,
    CANCELLING,
    CANCELLED,
    FAILED_RECOVERABLE;

    val isActiveProcessing: Boolean
        get() = this in setOf(
            PREFLIGHT_CHECKING,
            EXTRACTING_AUDIO,
            CHUNKING_AND_TRANSCRIBING,
            REFINING_WITH_LLM,
            TRANSLATING_CAPTIONS,
            ALIGNING_AND_SEGMENTING,
            EXPORTING_VIDEO,
            CANCELLING,
        )
}

@Serializable
data class CaptionProject(
    val projectId: String,
    val sourceUri: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val widthPx: Int,
    val heightPx: Int,
    val rotationDegrees: Int = 0,
    val fps: Float = 30f,
    val containerMimeType: String = "video/mp4",
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val thumbnailPath: String? = null,
    val jobStage: JobStage = JobStage.IDLE,
    val asrProviderId: String = "auto",
    val asrModelId: String = "auto",
    val language: String = "auto",
    val script: String = "canonical",
    val llmRefinementEnabled: Boolean = true,
    val llmModelId: String = "auto",
    val targetLanguageCode: String? = null,
    val translationMode: TranslationMode = TranslationMode.REPLACE,
    val externalAudioConsent: Boolean = false,
    val refinementFallbackUsed: Boolean = false,
    val refinementWarning: String? = null,
    val noSpeechDetected: Boolean = false,
    val lastExportUri: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val aspectRatio: VideoAspectRatio
        get() = VideoAspectRatio.fromDimensions(widthPx, heightPx, rotationDegrees)

    val effectiveWidthPx: Int get() = if (rotationDegrees % 180 != 0) heightPx else widthPx
    val effectiveHeightPx: Int get() = if (rotationDegrees % 180 != 0) widthPx else heightPx
    val is4kOrHigher: Boolean get() = maxOf(effectiveWidthPx, effectiveHeightPx) >= 3840 || minOf(effectiveWidthPx, effectiveHeightPx) >= 2160
}

data class ProcessingProgress(
    val projectId: String,
    val stage: JobStage,
    val stageTitle: String,
    val detail: String = "",
    /** Null means honest indeterminate progress (never fabricate percentages). */
    val fraction: Float? = null,
    val completedUnits: Int = 0,
    val totalUnits: Int = 0,
    val elapsedMs: Long = 0L,
    val activeRequestId: String? = null,
    val lastActiveStage: JobStage? = null,
    val error: AppError? = null,
)

enum class ExportFormat {
    BURNED_IN_MP4,
    SRT,
    VTT,
}

enum class ExportResolutionMode {
    ORIGINAL,
    FALLBACK_1080P,
}

data class ExportProgress(
    val isRunning: Boolean = false,
    val fraction: Float? = null,
    val outputFileName: String = "",
    val outputUri: String? = null,
    val format: ExportFormat = ExportFormat.BURNED_IN_MP4,
    val resolutionMode: ExportResolutionMode = ExportResolutionMode.ORIGINAL,
    val completed: Boolean = false,
    val cancelled: Boolean = false,
    val error: AppError? = null,
)
