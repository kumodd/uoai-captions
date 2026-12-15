package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionStyle
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Verifies the proposed ±2% preview-to-export dimensional parity requirement (BRD §18 / System Design §7)
 * across 16:9, 9:16, and 1:1 aspect ratios from phone preview size up to 4K export resolution.
 */
class CaptionLayoutParityTest {

    @Test
    fun `normalized font size and caption bounding box match within 2 percent across preview and 4K export`() {
        val style = CaptionStyle(fontSizeScale = 1.15f)
        val aspectPairs = listOf(
            // (previewW, previewH) to (exportW, exportH)
            (640f to 360f) to (3840f to 2160f),   // 16:9 4K
            (360f to 640f) to (1080f to 1920f),   // 9:16 1080p Reels/Shorts
            (400f to 400f) to (1080f to 1080f),   // 1:1 Square
        )

        for ((preview, export) in aspectPairs) {
            val prevMetrics = CaptionLayoutMath.computeMetrics(preview.first, preview.second, style)
            val expMetrics = CaptionLayoutMath.computeMetrics(export.first, export.second, style)

            val prevFontFrac = prevMetrics.fontSizePx / preview.second
            val expFontFrac = expMetrics.fontSizePx / export.second
            assertTrue(
                "Font fraction drift exceeded 2%: prev=$prevFontFrac exp=$expFontFrac",
                abs(prevFontFrac - expFontFrac) / expFontFrac <= 0.02f,
            )

            // Proportional text box scaled by resolution ratio
            val scale = export.second / preview.second
            val prevTextW = preview.first * 0.55f
            val prevTextH = prevMetrics.fontSizePx * 2.2f
            val prevBox = CaptionLayoutMath.resolveCaptionBox(prevMetrics, prevTextW, prevTextH, style)
            val expBox = CaptionLayoutMath.resolveCaptionBox(expMetrics, prevTextW * scale, prevTextH * scale, style)

            val prevBoxLeftFrac = prevBox.boxLeftPx / preview.first
            val expBoxLeftFrac = expBox.boxLeftPx / export.first
            val prevBoxTopFrac = prevBox.boxTopPx / preview.second
            val expBoxTopFrac = expBox.boxTopPx / export.second
            val prevBoxWFrac = (prevBox.boxRightPx - prevBox.boxLeftPx) / preview.first
            val expBoxWFrac = (expBox.boxRightPx - expBox.boxLeftPx) / export.first

            assertTrue("boxLeft drift > 2%", abs(prevBoxLeftFrac - expBoxLeftFrac) <= 0.02f)
            assertTrue("boxTop drift > 2%", abs(prevBoxTopFrac - expBoxTopFrac) <= 0.02f)
            assertTrue("boxWidth drift > 2%", abs(prevBoxWFrac - expBoxWFrac) <= 0.02f)
        }
    }
}
