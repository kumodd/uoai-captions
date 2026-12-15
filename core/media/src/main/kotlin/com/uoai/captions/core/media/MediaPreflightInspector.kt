package com.uoai.captions.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.MediaMetadataInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface MediaInspectionResult {
    data class Valid(val metadata: MediaMetadataInfo) : MediaInspectionResult
    data class Invalid(val error: AppError) : MediaInspectionResult
}

/**
 * Inspects selected video URIs (Photo Picker / SAF read-only content:// URIs) using
 * MediaMetadataRetriever and MediaExtractor within the ≤2s target (BRD §10 / System Design §4 Stage 1).
 */
@Singleton
class MediaPreflightInspector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheManager: CacheManager,
) {
    suspend fun inspect(uriString: String, projectIdForThumbnail: String): MediaInspectionResult =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            val resolver = context.contentResolver

            val (displayName, fileSizeBytes) = queryDisplayNameAndSize(uri)
            val mimeType = resolver.getType(uri) ?: inferMimeFromName(displayName)

            if (fileSizeBytes <= 0L) {
                return@withContext MediaInspectionResult.Invalid(
                    AppError.UnsupportedMedia("The selected file is empty or unreadable (0 bytes)."),
                )
            }

            if (!isSupportedContainer(mimeType, displayName)) {
                return@withContext MediaInspectionResult.Invalid(
                    AppError.UnsupportedMedia("Unsupported container '$mimeType'. Supported formats: MP4, MOV, MKV, WebM."),
                )
            }

            var durationMs = 0L
            var widthPx = 0
            var heightPx = 0
            var rotation = 0
            var fps = 30f
            var videoCodec: String? = null
            var hasAudio = false
            var audioCodec: String? = null
            var audioSampleRate: Int? = null
            var audioChannels: Int? = null
            var thumbnailPath: String? = null

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                widthPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                heightPx = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    ?.equals("yes", ignoreCase = true) == true

                val frameBitmap = runCatching {
                    retriever.getFrameAtTime(minOf(1_000_000L, durationMs * 500L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
                if (frameBitmap != null) {
                    val scaled = scaleDownThumbnail(frameBitmap, maxDim = 480)
                    val outFile = cacheManager.thumbnailFile(projectIdForThumbnail)
                    FileOutputStream(outFile).use { fos ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                    }
                    if (scaled !== frameBitmap) scaled.recycle()
                    frameBitmap.recycle()
                    thumbnailPath = outFile.absolutePath
                }
            } catch (e: Throwable) {
                return@withContext MediaInspectionResult.Invalid(
                    AppError.UnsupportedMedia("Unable to read video metadata: ${e.message ?: "corrupted or unsupported file"}"),
                )
            } finally {
                runCatching { retriever.release() }
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (trackMime.startsWith("video/") && videoCodec == null) {
                        videoCodec = trackMime
                        if (widthPx == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                            widthPx = format.getInteger(MediaFormat.KEY_WIDTH)
                        }
                        if (heightPx == 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                            heightPx = format.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30f) }
                        }
                        if (durationMs == 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                        }
                    } else if (trackMime.startsWith("audio/") && audioCodec == null) {
                        hasAudio = true
                        audioCodec = trackMime
                        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            audioSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            audioChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (durationMs == 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                        }
                    }
                }
            } catch (e: Throwable) {
                return@withContext MediaInspectionResult.Invalid(
                    AppError.UnsupportedMedia("Unable to inspect media tracks: ${e.message ?: "unreadable stream"}"),
                )
            } finally {
                runCatching { extractor.release() }
            }

            if (durationMs <= 0L || widthPx <= 0 || heightPx <= 0) {
                return@withContext MediaInspectionResult.Invalid(
                    AppError.UnsupportedMedia("Video stream has invalid duration or dimensions."),
                )
            }

            if (!hasAudio) {
                return@withContext MediaInspectionResult.Invalid(AppError.NoAudioTrack())
            }

            val availableStorage = cacheManager.availableStorageBytes()
            val requiredStorage = MediaMetadataInfo.computeRequiredStorageBytes(fileSizeBytes)

            MediaInspectionResult.Valid(
                MediaMetadataInfo(
                    sourceUri = uriString,
                    fileName = displayName,
                    fileSizeBytes = fileSizeBytes,
                    durationMs = durationMs,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    rotationDegrees = rotation,
                    fps = fps.coerceIn(1f, 240f),
                    containerMimeType = mimeType,
                    videoCodec = videoCodec,
                    hasAudioTrack = true,
                    audioCodec = audioCodec,
                    audioSampleRateHz = audioSampleRate,
                    audioChannelCount = audioChannels,
                    availableStorageBytes = availableStorage,
                    requiredStorageBytes = requiredStorage,
                    thumbnailPath = thumbnailPath,
                ),
            )
        }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "video.mp4"
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
        }
        if (size <= 0L) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) size = afd.length
                }
            }
        }
        return name to size
    }

    private fun isSupportedContainer(mimeType: String, fileName: String): Boolean {
        val m = mimeType.lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (m in setOf("video/mp4", "video/quicktime", "video/x-matroska", "video/webm", "video/3gpp")) return true
        return ext in setOf("mp4", "m4v", "mov", "mkv", "webm")
    }

    private fun inferMimeFromName(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        else -> "video/mp4"
    }

    private fun scaleDownThumbnail(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxSide.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
}
