package com.uoai.captions.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.annotation.OptIn
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.uoai.captions.core.caption.CaptionFrameRenderer
import com.uoai.captions.core.caption.CaptionTimelineEditor
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionStyle

/**
 * Media3 Transformer [BitmapOverlay] driven by the exact same [CaptionFrameRenderer]
 * used in live ExoPlayer preview (System Design §7 / BRD §19.1).
 * Caches the rendered bitmap per active cue to eliminate redundant allocations across frames
 * and caps overlay backing resolution at 1080p (scaled cleanly in GL for 4K) to keep heap ≤384 MB.
 */
@OptIn(UnstableApi::class)
class CaptionBitmapOverlay(
    private val context: Context? = null,
    private val cues: List<CaptionCue>,
    private val style: CaptionStyle,
    videoWidthPx: Int,
    videoHeightPx: Int,
) : BitmapOverlay() {

    private val scaleDownFactor: Float
    private val overlayWidth: Int
    private val overlayHeight: Int

    private val emptyBitmap: Bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.TRANSPARENT)
    }
    private val activeBitmap: Bitmap
    private val activeCanvas: Canvas
    private var lastRenderedCueKey: String? = null
    private val scaledOverlaySettings: OverlaySettings

    init {
        val safeW = videoWidthPx.coerceAtLeast(16)
        val safeH = videoHeightPx.coerceAtLeast(16)
        val maxSide = maxOf(safeW, safeH)
        scaleDownFactor = if (maxSide > 1920) 1920f / maxSide.toFloat() else 1f
        overlayWidth = (safeW * scaleDownFactor).toInt().coerceAtLeast(16)
        overlayHeight = (safeH * scaleDownFactor).toInt().coerceAtLeast(16)

        activeBitmap = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
        activeCanvas = Canvas(activeBitmap)

        val inverseScale = 1f / scaleDownFactor
        scaledOverlaySettings = StaticOverlaySettings.Builder()
            .setScale(inverseScale, inverseScale)
            .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val positionMs = presentationTimeUs / 1000L
        val idx = CaptionTimelineEditor.findActiveCueIndex(cues, positionMs)
        if (idx < 0) {
            return emptyBitmap
        }
        val cue = cues[idx]
        val cacheKey = "${cue.cueId}|${cue.text}|${cue.highlightedWordIndices}"
        if (cacheKey != lastRenderedCueKey) {
            activeBitmap.eraseColor(Color.TRANSPARENT)
            CaptionFrameRenderer.drawCaptionFrame(
                canvas = activeCanvas,
                viewportWidthPx = overlayWidth.toFloat(),
                viewportHeightPx = overlayHeight.toFloat(),
                text = cue.text,
                style = style,
                highlightedWordIndices = cue.highlightedWordIndices.toSet(),
                drawSafeZoneGuides = false, // Never burn safe-zone guides into final video
                context = context,
            )
            lastRenderedCueKey = cacheKey
        }
        return activeBitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = scaledOverlaySettings

    override fun release() {
        super.release()
        if (!activeBitmap.isRecycled) activeBitmap.recycle()
        if (!emptyBitmap.isRecycled) emptyBitmap.recycle()
    }
}
