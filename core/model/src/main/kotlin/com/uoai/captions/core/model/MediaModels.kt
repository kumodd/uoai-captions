package com.uoai.captions.core.model

import kotlinx.serialization.Serializable

enum class VideoAspectRatio {
    LANDSCAPE_16_9,
    PORTRAIT_9_16,
    SQUARE_1_1;

    val displayLabel: String
        get() = when (this) {
            LANDSCAPE_16_9 -> "16:9 Landscape"
            PORTRAIT_9_16 -> "9:16 Portrait"
            SQUARE_1_1 -> "1:1 Square"
        }

    companion object {
        fun fromDimensions(width: Int, height: Int, rotationDegrees: Int = 0): VideoAspectRatio {
            val (effW, effH) = if (rotationDegrees % 180 != 0) height to width else width to height
            if (effW <= 0 || effH <= 0) return LANDSCAPE_16_9
            val ratio = effW.toDouble() / effH.toDouble()
            return when {
                ratio >= 1.15 -> LANDSCAPE_16_9
                ratio <= 0.85 -> PORTRAIT_9_16
                else -> SQUARE_1_1
            }
        }
    }
}

@Serializable
data class MediaMetadataInfo(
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
    val hasAudioTrack: Boolean = false,
    val audioCodec: String? = null,
    val audioSampleRateHz: Int? = null,
    val audioChannelCount: Int? = null,
    val availableStorageBytes: Long = 0L,
    val requiredStorageBytes: Long = MIN_WORKING_STORAGE_BYTES,
    val thumbnailPath: String? = null,
) {
    val effectiveWidthPx: Int get() = if (rotationDegrees % 180 != 0) heightPx else widthPx
    val effectiveHeightPx: Int get() = if (rotationDegrees % 180 != 0) widthPx else heightPx
    val aspectRatio: VideoAspectRatio get() = VideoAspectRatio.fromDimensions(widthPx, heightPx, rotationDegrees)
    val hasSufficientStorage: Boolean get() = availableStorageBytes >= requiredStorageBytes
    val is4kOrHigher: Boolean get() = maxOf(effectiveWidthPx, effectiveHeightPx) >= 3840 || minOf(effectiveWidthPx, effectiveHeightPx) >= 2160

    companion object {
        const val MIN_WORKING_STORAGE_BYTES: Long = 500L * 1024L * 1024L

        fun computeRequiredStorageBytes(fileSizeBytes: Long): Long =
            maxOf(fileSizeBytes * 2L, MIN_WORKING_STORAGE_BYTES)
    }
}

@Serializable
data class AudioFormatSpec(
    val container: String = "wav",
    val codec: String = "pcm_s16le",
    val sampleRateHz: Int = 16_000,
    val channels: Int = 1,
    val bitDepth: Int = 16,
    /**
     * Conservative 1.85 MiB target payload keeps each chunk safely below both the
     * 2 MiB general request limit and the 25 MiB audio upload limit while bounding
     * per-chunk transcription latency well under the 180s timeout.
     */
    val maxPayloadBytes: Long = 1_900_000L,
    val targetChunkDurationSec: Int = 50,
    val overlapMs: Long = 1_200L,
    val vadSilenceThresholdRms: Double = 0.015,
    val vadMinSilenceMs: Long = 350L,
) {
    val bytesPerSecond: Int get() = sampleRateHz * channels * (bitDepth / 8)

    fun maxChunkDurationMs(providerUploadLimitBytes: Long = maxPayloadBytes, providerMaxSec: Int = 600): Long {
        val effectiveByteLimit = minOf(maxPayloadBytes, providerUploadLimitBytes - 65_536L).coerceAtLeast(128_000L)
        val byBytesMs = (effectiveByteLimit * 1000L) / bytesPerSecond.coerceAtLeast(1)
        val byTargetMs = targetChunkDurationSec * 1000L
        val byProviderSecMs = providerMaxSec * 1000L
        return minOf(byBytesMs, byTargetMs, byProviderSecMs).coerceAtLeast(5_000L)
    }
}

@Serializable
data class AudioChunkDescriptor(
    val chunkIndex: Int,
    val filePath: String,
    val offsetMs: Long,
    val durationMs: Long,
    val overlapPrefixMs: Long = 0L,
    val byteSize: Long = 0L,
)

@Serializable
data class AsrRequestConfig(
    val providerId: String? = null,
    val modelId: String = "auto",
    val language: String? = null,
    val script: String? = "canonical",
    val prompt: String? = null,
    val temperature: Float = 0.0f,
    val timestamps: Boolean = true,
    val useStreaming: Boolean = false,
)
