package com.uoai.captions.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.uoai.captions.core.caption.CaptionFrameRenderer
import com.uoai.captions.core.model.CaptionStyle

/**
 * Live Compose caption overlay rendered directly over the Media3 ExoPlayer video viewport.
 * Computes the exact fitted video rectangle inside the container (accounting for letterboxing
 * or pillarboxing) and delegates drawing to [CaptionFrameRenderer.drawCaptionFrame] — the exact
 * same rendering code path used during Media3 Transformer burned-in MP4 export.
 */
@Composable
fun CaptionOverlayCanvas(
    captionText: String?,
    style: CaptionStyle,
    videoWidthPx: Int,
    videoHeightPx: Int,
    visible: Boolean,
    highlightedWordIndices: Set<Int> = emptySet(),
    showSafeZones: Boolean = style.showSocialSafeZones,
    modifier: Modifier = Modifier,
) {
    if (!visible && !showSafeZones) return
    val context = LocalContext.current
    Canvas(modifier = modifier.fillMaxSize()) {
        val containerW = size.width
        val containerH = size.height
        if (containerW <= 1f || containerH <= 1f) return@Canvas

        val vidW = videoWidthPx.coerceAtLeast(1).toFloat()
        val vidH = videoHeightPx.coerceAtLeast(1).toFloat()
        val videoAspect = vidW / vidH
        val containerAspect = containerW / containerH

        val (drawW, drawH) = if (containerAspect > videoAspect) {
            // Pillarbox (bars left/right)
            (containerH * videoAspect) to containerH
        } else {
            // Letterbox (bars top/bottom)
            containerW to (containerW / videoAspect)
        }
        val offsetX = (containerW - drawW) / 2f
        val offsetY = (containerH - drawH) / 2f

        drawIntoCanvas { composeCanvas ->
            val nativeCanvas = composeCanvas.nativeCanvas
            nativeCanvas.save()
            nativeCanvas.translate(offsetX, offsetY)
            nativeCanvas.clipRect(0f, 0f, drawW, drawH)
            CaptionFrameRenderer.drawCaptionFrame(
                canvas = nativeCanvas,
                viewportWidthPx = drawW,
                viewportHeightPx = drawH,
                text = if (visible) captionText else null,
                style = style,
                highlightedWordIndices = highlightedWordIndices,
                drawSafeZoneGuides = showSafeZones,
                context = context,
            )
            nativeCanvas.restore()
        }
    }
}
