package com.uoai.captions.core.caption

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.uoai.captions.core.model.CaptionBackgroundMode
import com.uoai.captions.core.model.CaptionFontFamily
import com.uoai.captions.core.model.CaptionHorizontalAlign
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.VideoAspectRatio
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

/**
 * Single-source Android Canvas caption renderer shared by:
 *  1. Media3 ExoPlayer Compose preview overlay (:core:designsystem)
 *  2. Media3 Transformer burned-in MP4 BitmapOverlay (:core:media)
 *
 * Includes bundled creator typography caching ([ConcurrentHashMap]) and a bounded
 * LRU prepared-layout cache so steady-state playback and scrub frames allocate 0 layouts/paints.
 */
object CaptionFrameRenderer {

    private const val LAYOUT_CACHE_LIMIT = 24
    private val tokenRegex = Regex("\\S+")
    private val outerPunctuation = setOf(',', '.', '!', '?', ':', ';', '"', '\'', '(', ')', '[', ']', '।', '¿', '¡', '。', '、', '，')

    private val typefaceCache = ConcurrentHashMap<CaptionFontFamily, Typeface>()

    private data class CaptionRenderKey(
        val text: String,
        val highlightSignature: Int,
        val fontFamily: CaptionFontFamily,
        val fontSizeScaleBits: Int,
        val textColorArgb: Long,
        val backgroundMode: CaptionBackgroundMode,
        val backgroundColorArgb: Long,
        val verticalPosition: com.uoai.captions.core.model.CaptionVerticalPosition,
        val horizontalAlign: CaptionHorizontalAlign,
        val strokeEnabled: Boolean,
        val strokeColorArgb: Long,
        val strokeWidthBits: Int,
        val shadowEnabled: Boolean,
        val safeZones: Boolean,
        val highlightColorArgb: Long,
        val highlightBold: Boolean,
        val highlightScaleBits: Int,
        val widthInt: Int,
        val heightInt: Int,
    )

    private class PreparedCaptionFrame(
        val fillLayout: StaticLayout,
        val strokeLayout: StaticLayout?,
        val boxRect: RectF?,
        val cornerRadiusPx: Float,
        val bgPaint: Paint?,
        val textLeftPx: Float,
        val textTopPx: Float,
    )

    private val layoutCacheLock = Any()
    private val layoutCache = object : LinkedHashMap<CaptionRenderKey, PreparedCaptionFrame>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CaptionRenderKey, PreparedCaptionFrame>?): Boolean =
            size > LAYOUT_CACHE_LIMIT
    }

    private val safeShadePaint = Paint().apply {
        color = Color.argb(40, 8, 12, 18)
        style = Paint.Style.FILL
    }
    private val safeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 56, 189, 248)
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }

    fun clearRenderCaches() {
        synchronized(layoutCacheLock) {
            layoutCache.clear()
        }
    }

    fun drawCaptionFrame(
        canvas: Canvas,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        text: String?,
        style: CaptionStyle,
        highlightedWordIndices: Set<Int> = emptySet(),
        drawSafeZoneGuides: Boolean = false,
        context: Context? = null,
    ) {
        if (viewportWidthPx <= 1f || viewportHeightPx <= 1f) return

        val aspect = VideoAspectRatio.fromDimensions(viewportWidthPx.toInt(), viewportHeightPx.toInt(), 0)
        val useSafeZones = style.showSocialSafeZones && aspect == VideoAspectRatio.PORTRAIT_9_16
        if (drawSafeZoneGuides && useSafeZones) {
            drawSocialSafeZoneOverlay(canvas, viewportWidthPx, viewportHeightPx, context)
        }

        val cleanText = text?.trim().orEmpty()
        if (cleanText.isEmpty()) return

        val key = CaptionRenderKey(
            text = cleanText,
            highlightSignature = highlightedWordIndices.sorted().hashCode(),
            fontFamily = style.fontFamily,
            fontSizeScaleBits = style.fontSizeScale.toBits(),
            textColorArgb = style.textColorArgb,
            backgroundMode = style.backgroundMode,
            backgroundColorArgb = style.backgroundColorArgb,
            verticalPosition = style.verticalPosition,
            horizontalAlign = style.horizontalAlign,
            strokeEnabled = style.strokeEnabled,
            strokeColorArgb = style.strokeColorArgb,
            strokeWidthBits = style.strokeWidthFraction.toBits(),
            shadowEnabled = style.shadowEnabled,
            safeZones = useSafeZones,
            highlightColorArgb = style.highlightColorArgb,
            highlightBold = style.highlightBold,
            highlightScaleBits = style.highlightScale.toBits(),
            widthInt = viewportWidthPx.toInt(),
            heightInt = viewportHeightPx.toInt(),
        )

        val prepared = synchronized(layoutCacheLock) { layoutCache[key] }
            ?: prepareCaptionFrame(
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                cleanText = cleanText,
                style = style,
                highlightedWordIndices = highlightedWordIndices,
                applySafeZones = useSafeZones,
                context = context,
            ).also { frame ->
                synchronized(layoutCacheLock) {
                    layoutCache[key] = frame
                }
            }

        if (prepared.bgPaint != null && prepared.boxRect != null) {
            canvas.drawRoundRect(prepared.boxRect, prepared.cornerRadiusPx, prepared.cornerRadiusPx, prepared.bgPaint)
        }

        canvas.save()
        canvas.translate(prepared.textLeftPx, prepared.textTopPx)
        prepared.strokeLayout?.draw(canvas)
        prepared.fillLayout.draw(canvas)
        canvas.restore()
    }

    private fun prepareCaptionFrame(
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        cleanText: String,
        style: CaptionStyle,
        highlightedWordIndices: Set<Int>,
        applySafeZones: Boolean,
        context: Context?,
    ): PreparedCaptionFrame {
        val metrics = CaptionLayoutMath.computeMetrics(
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
            style = style,
            applySocialSafeZoneInsets = applySafeZones,
        )

        val typeface = resolveTypeface(style.fontFamily, context)
        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = style.textColorArgb.toInt()
            textSize = metrics.fontSizePx
            this.typeface = typeface
            if (style.shadowEnabled) {
                setShadowLayer(
                    metrics.shadowRadiusPx,
                    0f,
                    metrics.shadowOffsetYPx,
                    Color.argb(195, 0, 0, 0),
                )
            }
        }

        val layoutAlignment = when (style.horizontalAlign) {
            CaptionHorizontalAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            CaptionHorizontalAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            CaptionHorizontalAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }

        val fillSequence = buildStyledSequence(
            text = cleanText,
            highlightedWordIndices = highlightedWordIndices,
            style = style,
            includeForegroundColor = true,
        )

        val maxWidthInt = metrics.maxTextWidthPx.toInt().coerceAtLeast(16)
        val measuredLayout = StaticLayout.Builder
            .obtain(fillSequence, 0, fillSequence.length, fillPaint, maxWidthInt)
            .setAlignment(layoutAlignment)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setIncludePad(false)
            .setLineSpacing(0f, 1.15f)
            .build()

        var maxLineWidth = 0f
        for (line in 0 until measuredLayout.lineCount) {
            maxLineWidth = maxOf(maxLineWidth, measuredLayout.getLineWidth(line))
        }
        val tightWidthInt = (ceil(maxLineWidth).toInt() + 2).coerceIn(16, maxWidthInt)
        val tightLayout = if (tightWidthInt == maxWidthInt) {
            measuredLayout
        } else {
            StaticLayout.Builder
                .obtain(fillSequence, 0, fillSequence.length, fillPaint, tightWidthInt)
                .setAlignment(layoutAlignment)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.15f)
                .build()
        }

        val box = CaptionLayoutMath.resolveCaptionBox(
            metrics = metrics,
            measuredTextWidthPx = tightWidthInt.toFloat(),
            measuredTextHeightPx = tightLayout.height.toFloat(),
            style = style,
        )

        val (bgPaint, boxRect) = if (style.backgroundMode != CaptionBackgroundMode.NONE) {
            val bgColor = when (style.backgroundMode) {
                CaptionBackgroundMode.SOLID_BOX -> Color.argb(
                    245,
                    Color.red(style.backgroundColorArgb.toInt()),
                    Color.green(style.backgroundColorArgb.toInt()),
                    Color.blue(style.backgroundColorArgb.toInt()),
                )
                CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
                CaptionBackgroundMode.ROUNDED_PILL -> style.backgroundColorArgb.toInt()
                CaptionBackgroundMode.NONE -> Color.TRANSPARENT
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                this.style = Paint.Style.FILL
            }
            p to RectF(box.boxLeftPx, box.boxTopPx, box.boxRightPx, box.boxBottomPx)
        } else {
            null to null
        }

        val strokeLayout = if (style.strokeEnabled && metrics.strokeWidthPx > 0f) {
            val strokeSequence = buildStyledSequence(
                text = cleanText,
                highlightedWordIndices = highlightedWordIndices,
                style = style,
                includeForegroundColor = false,
            )
            val strokePaint = TextPaint(fillPaint).apply {
                clearShadowLayer()
                this.style = Paint.Style.STROKE
                strokeWidth = metrics.strokeWidthPx
                strokeJoin = Paint.Join.ROUND
                color = style.strokeColorArgb.toInt()
            }
            StaticLayout.Builder
                .obtain(strokeSequence, 0, strokeSequence.length, strokePaint, tightWidthInt)
                .setAlignment(layoutAlignment)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.15f)
                .build()
        } else {
            null
        }

        return PreparedCaptionFrame(
            fillLayout = tightLayout,
            strokeLayout = strokeLayout,
            boxRect = boxRect,
            cornerRadiusPx = box.cornerRadiusPx,
            bgPaint = bgPaint,
            textLeftPx = box.textLeftPx,
            textTopPx = box.textTopPx,
        )
    }

    internal fun buildStyledSequence(
        text: String,
        highlightedWordIndices: Set<Int>,
        style: CaptionStyle,
        includeForegroundColor: Boolean,
    ): CharSequence {
        if (highlightedWordIndices.isEmpty()) return text
        val builder = SpannableStringBuilder(text)
        val matches = tokenRegex.findAll(text).toList()
        val scale = style.highlightScale.coerceIn(1.0f, 1.25f)

        highlightedWordIndices.forEach { wordIdx ->
            val match = matches.getOrNull(wordIdx) ?: return@forEach
            var start = match.range.first
            var end = match.range.last + 1
            while (start < end && text[start] in outerPunctuation) start++
            while (end > start && text[end - 1] in outerPunctuation) end--
            if (start >= end) {
                start = match.range.first
                end = match.range.last + 1
            }
            if (style.highlightBold) {
                builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (scale > 1.001f) {
                builder.setSpan(RelativeSizeSpan(scale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (includeForegroundColor) {
                builder.setSpan(
                    ForegroundColorSpan(style.highlightColorArgb.toInt()),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        return builder
    }

    private fun drawSocialSafeZoneOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        context: Context?,
    ) {
        val safe = CaptionLayoutMath.socialSafeZoneGuideRect(width, height)
        canvas.drawRect(0f, 0f, width, safe.topPx, safeShadePaint)
        canvas.drawRect(0f, safe.bottomPx, width, height, safeShadePaint)
        canvas.drawRect(safe.rightPx, safe.topPx, width, safe.bottomPx, safeShadePaint)
        canvas.drawRect(0f, safe.topPx, safe.leftPx, safe.bottomPx, safeShadePaint)

        canvas.drawRect(safe.leftPx, safe.topPx, safe.rightPx, safe.bottomPx, safeBorderPaint)

        val labelTextSize = (height * 0.022f).coerceIn(10f, 22f)
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 56, 189, 248)
            textSize = labelTextSize
            typeface = resolveTypeface(CaptionFontFamily.INTER, context)
        }
        canvas.drawText("9:16 Safe Area", safe.leftPx + 8f, safe.topPx - 8f, labelPaint)
    }

    fun resolveTypeface(
        family: CaptionFontFamily,
        context: Context? = null,
    ): Typeface {
        typefaceCache[family]?.let { return it }

        val built = if (context != null) {
            loadBundledTypeface(family, context)
        } else {
            resolveSystemFallback(family)
        }
        if (context != null) {
            typefaceCache.putIfAbsent(family, built)
        }
        return built
    }

    private fun loadBundledTypeface(family: CaptionFontFamily, context: Context): Typeface {
        val (resId, variationSettings) = when (family) {
            CaptionFontFamily.MONTSERRAT -> R.font.font_montserrat_extrabold to "'wght' 800"
            CaptionFontFamily.POPPINS -> R.font.font_poppins_bold to null
            CaptionFontFamily.INTER -> R.font.font_inter_bold to "'wght' 700"
            CaptionFontFamily.BEBAS_NEUE -> R.font.font_bebas_neue to null
            CaptionFontFamily.ANTON -> R.font.font_anton to null
            CaptionFontFamily.PLAYFAIR_DISPLAY -> R.font.font_playfair_bold to "'wght' 700"
            CaptionFontFamily.SPACE_GROTESK -> R.font.font_space_grotesk_bold to "'wght' 700"
            CaptionFontFamily.OSWALD -> R.font.font_oswald_bold to "'wght' 700"
            CaptionFontFamily.JETBRAINS_MONO -> R.font.font_jetbrains_mono_bold to "'wght' 700"
            CaptionFontFamily.BANGERS -> R.font.font_bangers to null
            CaptionFontFamily.SANS_BOLD,
            CaptionFontFamily.SANS_REGULAR,
            CaptionFontFamily.SERIF,
            CaptionFontFamily.MONOSPACE,
            CaptionFontFamily.CONDENSED -> return resolveSystemFallback(family)
        }

        return runCatching {
            buildFontWithSystemFallback(context, resId, variationSettings, family)
        }.getOrElse {
            resolveSystemFallback(family)
        }
    }

    private fun buildFontWithSystemFallback(
        context: Context,
        resId: Int,
        variationSettings: String?,
        family: CaptionFontFamily,
    ): Typeface {
        val builder = Font.Builder(context.resources, resId)
        if (!variationSettings.isNullOrBlank()) {
            builder.setFontVariationSettings(variationSettings)
        }
        val font = builder.build()
        val fontFamily = FontFamily.Builder(font).build()
        val systemFallback = when (family) {
            CaptionFontFamily.PLAYFAIR_DISPLAY, CaptionFontFamily.SERIF -> "serif"
            CaptionFontFamily.JETBRAINS_MONO, CaptionFontFamily.MONOSPACE -> "monospace"
            else -> "sans-serif"
        }
        return Typeface.CustomFallbackBuilder(fontFamily)
            .setSystemFallback(systemFallback)
            .build()
    }

    private fun resolveSystemFallback(family: CaptionFontFamily): Typeface = when (family) {
        CaptionFontFamily.PLAYFAIR_DISPLAY, CaptionFontFamily.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        CaptionFontFamily.JETBRAINS_MONO, CaptionFontFamily.MONOSPACE -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        CaptionFontFamily.OSWALD, CaptionFontFamily.BEBAS_NEUE, CaptionFontFamily.CONDENSED ->
            Typeface.create("sans-serif-condensed", Typeface.BOLD)
        CaptionFontFamily.SANS_REGULAR -> Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
}
