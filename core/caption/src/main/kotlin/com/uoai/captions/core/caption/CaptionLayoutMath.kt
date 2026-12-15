package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionBackgroundMode
import com.uoai.captions.core.model.CaptionHorizontalAlign
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.CaptionVerticalPosition
import com.uoai.captions.core.model.VideoAspectRatio

data class SafeZoneRect(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(1f)
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
}

data class CaptionLayoutMetrics(
    val canvasWidthPx: Float,
    val canvasHeightPx: Float,
    val aspectRatio: VideoAspectRatio,
    val safeZone: SafeZoneRect,
    val fontSizePx: Float,
    val strokeWidthPx: Float,
    val horizontalPaddingPx: Float,
    val verticalPaddingPx: Float,
    val cornerRadiusPx: Float,
    val maxTextWidthPx: Float,
    val shadowRadiusPx: Float,
    val shadowOffsetYPx: Float,
)

data class ResolvedCaptionBox(
    val boxLeftPx: Float,
    val boxTopPx: Float,
    val boxRightPx: Float,
    val boxBottomPx: Float,
    val textLeftPx: Float,
    val textTopPx: Float,
    val cornerRadiusPx: Float,
) {
    val widthFraction: Float get() = (boxRightPx - boxLeftPx)
    val heightFraction: Float get() = (boxBottomPx - boxTopPx)
}

/**
 * Resolution-independent caption geometry engine (System Design §7 / BRD §18).
 * Consumed identically by both Media3 ExoPlayer live preview and Media3 Transformer MP4 export
 * to guarantee preview-to-export dimensional parity well within ±2%.
 */
object CaptionLayoutMath {

    fun computeMetrics(
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        style: CaptionStyle,
        applySocialSafeZoneInsets: Boolean = false,
    ): CaptionLayoutMetrics {
        val w = viewportWidthPx.coerceAtLeast(1f)
        val h = viewportHeightPx.coerceAtLeast(1f)
        val aspectRatio = VideoAspectRatio.fromDimensions(w.toInt(), h.toInt(), 0)

        val (leftFrac, rightFrac, topFrac, bottomFrac) = if (applySocialSafeZoneInsets && aspectRatio == VideoAspectRatio.PORTRAIT_9_16) {
            // Social 9:16 Reels / Shorts safe zone avoiding right action bar & bottom description overlay
            Quad(0.06f, 0.16f, 0.14f, 0.22f)
        } else {
            when (aspectRatio) {
                VideoAspectRatio.LANDSCAPE_16_9 -> Quad(0.06f, 0.06f, 0.06f, 0.08f)
                VideoAspectRatio.PORTRAIT_9_16 -> Quad(0.06f, 0.06f, 0.10f, 0.14f)
                VideoAspectRatio.SQUARE_1_1 -> Quad(0.06f, 0.06f, 0.07f, 0.09f)
            }
        }

        val safeZone = SafeZoneRect(
            leftPx = w * leftFrac,
            topPx = h * topFrac,
            rightPx = w * (1f - rightFrac),
            bottomPx = h * (1f - bottomFrac),
        )

        val baseHeightFraction = when (aspectRatio) {
            VideoAspectRatio.LANDSCAPE_16_9 -> 0.056f
            VideoAspectRatio.PORTRAIT_9_16 -> 0.036f
            VideoAspectRatio.SQUARE_1_1 -> 0.046f
        }
        val clampedScale = style.fontSizeScale.coerceIn(0.65f, 1.75f)
        val fontSizePx = (h * baseHeightFraction * clampedScale).coerceIn(10f, h * 0.12f)
        val hPad = fontSizePx * 0.45f
        val vPad = fontSizePx * 0.24f
        val strokeWidth = if (style.strokeEnabled) {
            (fontSizePx * style.strokeWidthFraction.coerceIn(0.02f, 0.14f)).coerceAtLeast(1f)
        } else {
            0f
        }
        val cornerRadius = when (style.backgroundMode) {
            CaptionBackgroundMode.ROUNDED_PILL -> fontSizePx * 0.85f
            CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
            CaptionBackgroundMode.SOLID_BOX -> fontSizePx * 0.22f
            CaptionBackgroundMode.NONE -> 0f
        }
        val maxTextWidth = (safeZone.widthPx - hPad * 2f).coerceAtLeast(fontSizePx * 2f)

        return CaptionLayoutMetrics(
            canvasWidthPx = w,
            canvasHeightPx = h,
            aspectRatio = aspectRatio,
            safeZone = safeZone,
            fontSizePx = fontSizePx,
            strokeWidthPx = strokeWidth,
            horizontalPaddingPx = hPad,
            verticalPaddingPx = vPad,
            cornerRadiusPx = cornerRadius,
            maxTextWidthPx = maxTextWidth,
            shadowRadiusPx = if (style.shadowEnabled) fontSizePx * 0.12f else 0f,
            shadowOffsetYPx = if (style.shadowEnabled) fontSizePx * 0.06f else 0f,
        )
    }

    fun resolveCaptionBox(
        metrics: CaptionLayoutMetrics,
        measuredTextWidthPx: Float,
        measuredTextHeightPx: Float,
        style: CaptionStyle,
    ): ResolvedCaptionBox {
        val textW = measuredTextWidthPx.coerceIn(1f, metrics.maxTextWidthPx)
        val textH = measuredTextHeightPx.coerceIn(1f, metrics.safeZone.heightPx)
        val hasBg = style.backgroundMode != CaptionBackgroundMode.NONE
        val padX = if (hasBg) metrics.horizontalPaddingPx else 0f
        val padY = if (hasBg) metrics.verticalPaddingPx else 0f

        val boxW = (textW + padX * 2f).coerceAtMost(metrics.safeZone.widthPx)
        val boxH = (textH + padY * 2f).coerceAtMost(metrics.safeZone.heightPx)

        val boxLeft = when (style.horizontalAlign) {
            CaptionHorizontalAlign.LEFT -> metrics.safeZone.leftPx
            CaptionHorizontalAlign.CENTER -> metrics.safeZone.leftPx + (metrics.safeZone.widthPx - boxW) / 2f
            CaptionHorizontalAlign.RIGHT -> metrics.safeZone.rightPx - boxW
        }.coerceIn(metrics.safeZone.leftPx, (metrics.safeZone.rightPx - boxW).coerceAtLeast(metrics.safeZone.leftPx))

        val boxTop = when (style.verticalPosition) {
            CaptionVerticalPosition.TOP -> metrics.safeZone.topPx
            CaptionVerticalPosition.CENTER -> metrics.safeZone.topPx + (metrics.safeZone.heightPx - boxH) / 2f
            CaptionVerticalPosition.BOTTOM -> metrics.safeZone.bottomPx - boxH
        }.coerceIn(metrics.safeZone.topPx, (metrics.safeZone.bottomPx - boxH).coerceAtLeast(metrics.safeZone.topPx))

        val resolvedCorner = if (style.backgroundMode == CaptionBackgroundMode.ROUNDED_PILL) {
            minOf(metrics.cornerRadiusPx, boxH / 2f)
        } else {
            metrics.cornerRadiusPx
        }

        return ResolvedCaptionBox(
            boxLeftPx = boxLeft,
            boxTopPx = boxTop,
            boxRightPx = boxLeft + boxW,
            boxBottomPx = boxTop + boxH,
            textLeftPx = boxLeft + padX,
            textTopPx = boxTop + padY,
            cornerRadiusPx = resolvedCorner,
        )
    }

    /** Computes social 9:16 safe-zone guide rectangle for preview overlay visualization (P1). */
    fun socialSafeZoneGuideRect(viewportWidthPx: Float, viewportHeightPx: Float): SafeZoneRect =
        SafeZoneRect(
            leftPx = viewportWidthPx * 0.06f,
            topPx = viewportHeightPx * 0.14f,
            rightPx = viewportWidthPx * 0.84f,
            bottomPx = viewportHeightPx * 0.78f,
        )

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}
