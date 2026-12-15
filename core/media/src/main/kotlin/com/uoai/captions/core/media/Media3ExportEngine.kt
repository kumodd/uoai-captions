package com.uoai.captions.core.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.uoai.captions.core.caption.SubtitleSerializer
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.ExportFormat
import com.uoai.captions.core.model.ExportResolutionMode
import com.uoai.captions.core.model.MediaMetadataInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface VideoExportOutcome {
    data class Success(val mediaStoreUri: Uri, val fileName: String) : VideoExportOutcome
    data class Failure(val error: AppError) : VideoExportOutcome
}

/**
 * Hardware-accelerated burned-in MP4 exporter (Media3 Transformer + OpenGL OverlayEffect)
 * and UTF-8 SRT/VTT exporter (BRD §19 / System Design §7).
 * Non-destructive: writes <original_name>_captioned.mp4 via MediaStore.Video with IS_PENDING.
 */
@Singleton
class Media3ExportEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheManager: CacheManager,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun buildCaptionedMp4FileName(originalFileName: String, languageSuffix: String? = null): String {
        val base = originalFileName.substringBeforeLast('.').ifBlank { "video" }
        val lang = languageSuffix?.takeIf { it.isNotBlank() }?.let { "_${it.lowercase()}" }.orEmpty()
        return "${base}${lang}_captioned.mp4"
    }

    fun buildSubtitleFileName(
        originalFileName: String,
        format: ExportFormat,
        languageSuffix: String? = null,
    ): String {
        val base = originalFileName.substringBeforeLast('.').ifBlank { "captions" }
        val lang = languageSuffix?.takeIf { it.isNotBlank() }?.let { "_${it.lowercase()}" }.orEmpty()
        val ext = if (format == ExportFormat.VTT) "vtt" else "srt"
        return "${base}${lang}.$ext"
    }

    @OptIn(UnstableApi::class)
    suspend fun exportBurnedInMp4(
        project: CaptionProject,
        cues: List<CaptionCue>,
        style: CaptionStyle,
        resolutionMode: ExportResolutionMode = ExportResolutionMode.ORIGINAL,
        onProgress: (Float?) -> Unit = {},
    ): VideoExportOutcome {
        val requiredBytes = MediaMetadataInfo.computeRequiredStorageBytes(project.fileSizeBytes)
        val availableBytes = cacheManager.availableStorageBytes()
        if (availableBytes < requiredBytes) {
            return VideoExportOutcome.Failure(
                AppError.InsufficientStorage(
                    requiredMb = requiredBytes / (1024L * 1024L),
                    availableMb = availableBytes / (1024L * 1024L),
                ),
            )
        }

        val outputFileName = buildCaptionedMp4FileName(project.fileName, project.targetLanguageCode)
        val tempOutputFile = cacheManager.exportTempFile("tmp_${System.currentTimeMillis()}_$outputFileName")
        tempOutputFile.parentFile?.mkdirs()
        if (tempOutputFile.exists()) tempOutputFile.delete()

        val (targetW, targetH) = computeExportDimensions(
            project.effectiveWidthPx,
            project.effectiveHeightPx,
            resolutionMode,
        )

        return try {
            runTransformer(
                sourceUri = Uri.parse(project.sourceUri),
                tempOutputFile = tempOutputFile,
                cues = cues,
                style = style,
                targetWidth = targetW,
                targetHeight = targetH,
                resolutionMode = resolutionMode,
                onProgress = onProgress,
            )

            val savedUri = publishToMediaStoreVideo(tempOutputFile, outputFileName)
            tempOutputFile.delete()
            VideoExportOutcome.Success(mediaStoreUri = savedUri, fileName = outputFileName)
        } catch (e: CancellationException) {
            tempOutputFile.delete()
            VideoExportOutcome.Failure(AppError.Cancelled())
        } catch (e: ExportException) {
            tempOutputFile.delete()
            if (project.is4kOrHigher && resolutionMode == ExportResolutionMode.ORIGINAL) {
                VideoExportOutcome.Failure(
                    AppError.Export4kHardwareFailed(
                        "Hardware encoder could not complete 4K export (${e.errorCodeName}). Partial output was cleaned up.",
                    ),
                )
            } else {
                VideoExportOutcome.Failure(
                    AppError.Generic(
                        title = "Video Export Failed",
                        message = e.message ?: "Media3 Transformer failed (${e.errorCodeName}).",
                        recoveryHint = "Check free storage and retry export.",
                    ),
                )
            }
        } catch (t: Throwable) {
            tempOutputFile.delete()
            VideoExportOutcome.Failure(
                AppError.Generic(
                    title = "Video Export Failed",
                    message = t.message ?: "Unable to render captioned video.",
                    recoveryHint = "Check available storage and retry.",
                ),
            )
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransformer(
        sourceUri: Uri,
        tempOutputFile: File,
        cues: List<CaptionCue>,
        style: CaptionStyle,
        targetWidth: Int,
        targetHeight: Int,
        resolutionMode: ExportResolutionMode,
        onProgress: (Float?) -> Unit,
    ) = suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        val captionOverlay = CaptionBitmapOverlay(
            context = context,
            cues = cues,
            style = style,
            videoWidthPx = targetWidth,
            videoHeightPx = targetHeight,
        )

        val videoEffects = buildList<Effect> {
            if (resolutionMode == ExportResolutionMode.FALLBACK_1080P) {
                add(Presentation.createForWidthAndHeight(targetWidth, targetHeight, Presentation.LAYOUT_SCALE_TO_FIT))
            }
            add(OverlayEffect(listOf(captionOverlay)))
        }

        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
            .setEffects(Effects(/* audioProcessors= */ emptyList(), videoEffects))
            .build()

        var progressRunnable: Runnable? = null
        var transformerRef: Transformer? = null

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (finished.compareAndSet(false, true)) {
                    progressRunnable?.let { mainHandler.removeCallbacks(it) }
                    onProgress(1f)
                    if (cont.isActive) cont.resume(Unit)
                }
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException,
            ) {
                if (finished.compareAndSet(false, true)) {
                    progressRunnable?.let { mainHandler.removeCallbacks(it) }
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }
        }

        mainHandler.post {
            if (!cont.isActive) return@post
            try {
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .addListener(listener)
                    .build()
                transformerRef = transformer

                val progressHolder = ProgressHolder()
                val poller = object : Runnable {
                    override fun run() {
                        if (finished.get()) return
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.99f))
                        } else if (state == Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY) {
                            onProgress(null)
                        }
                        mainHandler.postDelayed(this, 200L)
                    }
                }
                progressRunnable = poller
                transformer.start(editedMediaItem, tempOutputFile.absolutePath)
                mainHandler.postDelayed(poller, 200L)
            } catch (t: Throwable) {
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resumeWithException(t)
                }
            }
        }

        cont.invokeOnCancellation {
            finished.set(true)
            mainHandler.post {
                progressRunnable?.let { mainHandler.removeCallbacks(it) }
                runCatching { transformerRef?.cancel() }
                if (tempOutputFile.exists()) tempOutputFile.delete()
            }
        }
    }

    private suspend fun publishToMediaStoreVideo(sourceFile: File, displayName: String): Uri =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/UOAI Captions")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore video entry.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Could not open MediaStore output stream.")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, doneValues, null, null)
                }
                uri
            } catch (t: Throwable) {
                // Clean up incomplete MediaStore entry on failure
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        }

    suspend fun exportSubtitleToSafUri(
        targetUri: Uri,
        cues: List<CaptionCue>,
        format: ExportFormat,
        videoDurationMs: Long,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val content = when (format) {
                ExportFormat.SRT -> SubtitleSerializer.toSrt(cues, videoDurationMs)
                ExportFormat.VTT -> SubtitleSerializer.toVtt(cues, videoDurationMs)
                ExportFormat.BURNED_IN_MP4 -> error("Use exportBurnedInMp4 for MP4 export")
            }
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open selected document for writing.")
        }
    }

    suspend fun createShareableSubtitleUri(
        originalFileName: String,
        cues: List<CaptionCue>,
        format: ExportFormat,
        videoDurationMs: Long,
        languageSuffix: String? = null,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = buildSubtitleFileName(originalFileName, format, languageSuffix)
            val file = cacheManager.exportTempFile(fileName)
            file.parentFile?.mkdirs()
            val content = when (format) {
                ExportFormat.SRT -> SubtitleSerializer.toSrt(cues, videoDurationMs)
                ExportFormat.VTT -> SubtitleSerializer.toVtt(cues, videoDurationMs)
                ExportFormat.BURNED_IN_MP4 -> error("Use exportBurnedInMp4 for MP4 export")
            }
            file.writeText(content, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }

    private fun computeExportDimensions(
        srcW: Int,
        srcH: Int,
        mode: ExportResolutionMode,
    ): Pair<Int, Int> {
        val w = srcW.coerceAtLeast(16)
        val h = srcH.coerceAtLeast(16)
        if (mode == ExportResolutionMode.ORIGINAL) return w to h
        val shortSide = minOf(w, h)
        if (shortSide <= 1080) return w to h
        val scale = 1080f / shortSide.toFloat()
        val nw = ((w * scale).toInt() / 2) * 2
        val nh = ((h * scale).toInt() / 2) * 2
        return nw.coerceAtLeast(16) to nh.coerceAtLeast(16)
    }
}
