package com.uoai.captions.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TimestampGranularity {
    WORD,
    SEGMENT,
    TEXT_ONLY,
}

@Serializable
data class WordToken(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float? = null,
)

@Serializable
data class AsrSegment(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<WordToken> = emptyList(),
    val noSpeechProb: Float? = null,
)

@Serializable
data class RawAsrChunkResult(
    val requestId: String? = null,
    val provider: String? = null,
    val model: String = "auto",
    val language: String = "auto",
    val durationMs: Long? = null,
    val text: String = "",
    val segments: List<AsrSegment> = emptyList(),
    val granularity: TimestampGranularity = TimestampGranularity.SEGMENT,
    val romanHinglish: String? = null,
    val devanagariHinglish: String? = null,
)

@Serializable
data class CaptionCue(
    val cueId: String,
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val isUserEdited: Boolean = false,
    val wordTimings: List<WordToken> = emptyList(),
    val highlightedWordIndices: List<Int> = emptyList(),
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

@Serializable
enum class CaptionBackgroundMode {
    NONE,
    SEMI_TRANSPARENT_BOX,
    SOLID_BOX,
    ROUNDED_PILL,
}

@Serializable
enum class CaptionVerticalPosition {
    BOTTOM,
    CENTER,
    TOP,
}

@Serializable
enum class CaptionHorizontalAlign {
    LEFT,
    CENTER,
    RIGHT,
}

@Serializable
enum class CaptionFontFamily(
    val displayName: String,
    val styleTag: String,
    val isBundled: Boolean = true,
) {
    MONTSERRAT("Montserrat", "Viral Bold", true),
    POPPINS("Poppins", "Modern Sans", true),
    INTER("Inter", "Clean Studio", true),
    BEBAS_NEUE("Bebas Neue", "Cinema Caps", true),
    ANTON("Anton", "Hook Impact", true),
    PLAYFAIR_DISPLAY("Playfair Display", "Editorial Serif", true),
    SPACE_GROTESK("Space Grotesk", "Tech Display", true),
    OSWALD("Oswald", "Documentary", true),
    JETBRAINS_MONO("JetBrains Mono", "Code Mono", true),
    BANGERS("Bangers", "Creator Pop", true),
    SANS_BOLD("System Bold", "Classic", false),
    SANS_REGULAR("System Sans", "Light", false),
    SERIF("System Serif", "Serif", false),
    MONOSPACE("System Mono", "Mono", false),
    CONDENSED("System Condensed", "Narrow", false);

    companion object {
        val creatorShowcase: List<CaptionFontFamily> = listOf(
            MONTSERRAT,
            POPPINS,
            INTER,
            BEBAS_NEUE,
            ANTON,
            PLAYFAIR_DISPLAY,
            SPACE_GROTESK,
            OSWALD,
            JETBRAINS_MONO,
            BANGERS,
            SANS_BOLD,
            SANS_REGULAR,
        )

        fun fromStored(raw: String?): CaptionFontFamily =
            entries.firstOrNull { it.name == raw } ?: INTER
    }
}

@Serializable
enum class CaptionTemplate(
    val displayName: String,
    val subtitle: String,
) {
    CLASSIC_STUDIO("Classic Studio", "Inter · dark plate"),
    CREATOR_VIRAL("Creator Bold", "Montserrat · gold stroke"),
    VIRAL_HOOK("Viral Impact", "Anton · coral pop"),
    CINEMA_POSTER("Cinema Poster", "Bebas Neue · dramatic"),
    REELS_PILL("Reels Pill", "Poppins · cyan pill"),
    PODCAST_CONTRAST("High Contrast", "Oswald · yellow box"),
    MINIMAL_CLEAN("Minimal", "Space Grotesk · shadow"),
    EDITORIAL_SERIF("Editorial", "Playfair · amber ink"),
    LIGHT_POP("Light Pill", "Poppins · dark ink"),
    CODE_TECH("Dev Mono", "JetBrains Mono · terminal");

    fun applyToStyle(current: CaptionStyle): CaptionStyle = when (this) {
        CLASSIC_STUDIO -> current.copy(
            templateId = name,
            fontSizeScale = 1.0f,
            textColorArgb = CaptionStyle.COLOR_WHITE,
            backgroundMode = CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
            backgroundColorArgb = 0xB3000000L,
            fontFamily = CaptionFontFamily.INTER,
            strokeEnabled = true,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.06f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_YELLOW,
            highlightBold = true,
            highlightScale = 1.06f,
        )
        CREATOR_VIRAL -> current.copy(
            templateId = name,
            fontSizeScale = 1.15f,
            textColorArgb = CaptionStyle.COLOR_WHITE,
            backgroundMode = CaptionBackgroundMode.NONE,
            backgroundColorArgb = 0xB3000000L,
            fontFamily = CaptionFontFamily.MONTSERRAT,
            strokeEnabled = true,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.10f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_YELLOW,
            highlightBold = true,
            highlightScale = 1.10f,
        )
        VIRAL_HOOK -> current.copy(
            templateId = name,
            fontSizeScale = 1.22f,
            textColorArgb = CaptionStyle.COLOR_WHITE,
            backgroundMode = CaptionBackgroundMode.NONE,
            backgroundColorArgb = 0xB3000000L,
            fontFamily = CaptionFontFamily.ANTON,
            strokeEnabled = true,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.11f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_CORAL,
            highlightBold = true,
            highlightScale = 1.09f,
        )
        CINEMA_POSTER -> current.copy(
            templateId = name,
            fontSizeScale = 1.18f,
            textColorArgb = 0xFFF8FAACL.let { CaptionStyle.COLOR_WHITE },
            backgroundMode = CaptionBackgroundMode.NONE,
            backgroundColorArgb = 0xB3000000L,
            fontFamily = CaptionFontFamily.BEBAS_NEUE,
            strokeEnabled = true,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.07f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_YELLOW,
            highlightBold = false,
            highlightScale = 1.08f,
        )
        REELS_PILL -> current.copy(
            templateId = name,
            fontSizeScale = 1.05f,
            textColorArgb = CaptionStyle.COLOR_WHITE,
            backgroundMode = CaptionBackgroundMode.ROUNDED_PILL,
            backgroundColorArgb = 0xCC0F172AL,
            fontFamily = CaptionFontFamily.POPPINS,
            strokeEnabled = false,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.05f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_CYAN,
            highlightBold = true,
            highlightScale = 1.06f,
        )
        PODCAST_CONTRAST -> current.copy(
            templateId = name,
            fontSizeScale = 1.08f,
            textColorArgb = CaptionStyle.COLOR_YELLOW,
            backgroundMode = CaptionBackgroundMode.SOLID_BOX,
            backgroundColorArgb = 0xF5090D16L,
            fontFamily = CaptionFontFamily.OSWALD,
            strokeEnabled = false,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.05f,
            shadowEnabled = false,
            highlightColorArgb = CaptionStyle.COLOR_WHITE,
            highlightBold = true,
            highlightScale = 1.08f,
        )
        MINIMAL_CLEAN -> current.copy(
            templateId = name,
            fontSizeScale = 0.96f,
            textColorArgb = CaptionStyle.COLOR_WHITE,
            backgroundMode = CaptionBackgroundMode.NONE,
            backgroundColorArgb = 0xB3000000L,
            fontFamily = CaptionFontFamily.SPACE_GROTESK,
            strokeEnabled = false,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.04f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_CYAN,
            highlightBold = true,
            highlightScale = 1.04f,
        )
        EDITORIAL_SERIF -> current.copy(
            templateId = name,
            fontSizeScale = 1.04f,
            textColorArgb = 0xFFFEFCE8L,
            backgroundMode = CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
            backgroundColorArgb = 0xBF18181BL,
            fontFamily = CaptionFontFamily.PLAYFAIR_DISPLAY,
            strokeEnabled = false,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.04f,
            shadowEnabled = true,
            highlightColorArgb = CaptionStyle.COLOR_ORANGE,
            highlightBold = true,
            highlightScale = 1.05f,
        )
        LIGHT_POP -> current.copy(
            templateId = name,
            fontSizeScale = 1.05f,
            textColorArgb = CaptionStyle.COLOR_BLACK,
            backgroundMode = CaptionBackgroundMode.ROUNDED_PILL,
            backgroundColorArgb = 0xF2FFFFFFL,
            fontFamily = CaptionFontFamily.POPPINS,
            strokeEnabled = false,
            strokeColorArgb = 0xFFFFFFFFL,
            strokeWidthFraction = 0.04f,
            shadowEnabled = true,
            highlightColorArgb = 0xFF0284C7L,
            highlightBold = true,
            highlightScale = 1.08f,
        )
        CODE_TECH -> current.copy(
            templateId = name,
            fontSizeScale = 0.94f,
            textColorArgb = 0xFFE2E8F0L,
            backgroundMode = CaptionBackgroundMode.SOLID_BOX,
            backgroundColorArgb = 0xEB090D16L,
            fontFamily = CaptionFontFamily.JETBRAINS_MONO,
            strokeEnabled = false,
            strokeColorArgb = 0xFF000000L,
            strokeWidthFraction = 0.04f,
            shadowEnabled = false,
            highlightColorArgb = CaptionStyle.COLOR_EMERALD,
            highlightBold = true,
            highlightScale = 1.04f,
        )
    }

    companion object {
        fun fromId(id: String?): CaptionTemplate =
            entries.firstOrNull { it.name == id } ?: CLASSIC_STUDIO
    }
}

@Serializable
enum class TranslationMode(
    val displayName: String,
    val description: String,
) {
    REPLACE("Replace Captions", "Show translated captions only"),
    BILINGUAL_STACKED("Bilingual (Original + Translation)", "Keep original line above translation"),
    ;

    companion object {
        fun fromStored(raw: String?): TranslationMode =
            entries.firstOrNull { it.name == raw } ?: REPLACE
    }
}

@Serializable
enum class TranslationLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val promptInstruction: String,
) {
    ENGLISH("en", "English", "English", "Natural conversational English"),
    SPANISH("es", "Spanish", "Español", "Natural Latin American / neutral Spanish"),
    HINDI("hi", "Hindi", "हिन्दी", "Natural conversational Hindi in Devanagari script"),
    HINGLISH("hi-Latn", "Hinglish", "Hinglish", "Natural conversational Hinglish written in Roman Latin script"),
    FRENCH("fr", "French", "Français", "Natural modern French"),
    GERMAN("de", "German", "Deutsch", "Natural modern German"),
    PORTUGUESE("pt", "Portuguese", "Português", "Natural Brazilian Portuguese"),
    ITALIAN("it", "Italian", "Italiano", "Natural modern Italian"),
    JAPANESE("ja", "Japanese", "日本語", "Natural concise Japanese subtitles"),
    KOREAN("ko", "Korean", "한국어", "Natural concise Korean subtitles"),
    ARABIC("ar", "Arabic", "العربية", "Clear Modern Standard Arabic subtitles"),
    INDONESIAN("id", "Indonesian", "Bahasa Indonesia", "Natural conversational Indonesian"),
    TURKISH("tr", "Turkish", "Türkçe", "Natural modern Turkish"),
    RUSSIAN("ru", "Russian", "Русский", "Natural modern Russian"),
    ;

    companion object {
        fun fromCode(code: String?): TranslationLanguage? =
            if (code.isNullOrBlank()) null else entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

@Serializable
data class CaptionStyle(
    val templateId: String = CaptionTemplate.CLASSIC_STUDIO.name,
    val fontSizeScale: Float = 1.0f,
    val textColorArgb: Long = COLOR_WHITE,
    val backgroundMode: CaptionBackgroundMode = CaptionBackgroundMode.SEMI_TRANSPARENT_BOX,
    val backgroundColorArgb: Long = 0xB3000000L,
    val verticalPosition: CaptionVerticalPosition = CaptionVerticalPosition.BOTTOM,
    val horizontalAlign: CaptionHorizontalAlign = CaptionHorizontalAlign.CENTER,
    val fontFamily: CaptionFontFamily = CaptionFontFamily.INTER,
    val strokeEnabled: Boolean = true,
    val strokeColorArgb: Long = 0xFF000000L,
    val strokeWidthFraction: Float = 0.06f,
    val shadowEnabled: Boolean = true,
    val showSocialSafeZones: Boolean = false,
    val highlightColorArgb: Long = COLOR_YELLOW,
    val highlightBold: Boolean = true,
    val highlightScale: Float = 1.06f,
) {
    companion object {
        const val COLOR_WHITE = 0xFFFFFFFFL
        const val COLOR_YELLOW = 0xFFFACC15L
        const val COLOR_BLACK = 0xFF0F172AL
        const val COLOR_CYAN = 0xFF38BDF8L
        const val COLOR_EMERALD = 0xFF10B981L
        const val COLOR_CORAL = 0xFFFB7185L
        const val COLOR_ORANGE = 0xFFF97316L
    }
}

/**
 * Configurable Gemma 4 refinement policy.
 * Note (BRD §14.4 / §27F): Both 25% and 35% drift thresholds appear in the spec;
 * 0.25 is locked as the conservative provisional default until product sign-off.
 */
data class RefinementPolicy(
    val maxWordDriftRatio: Double = 0.25,
    val inputBudgetFraction: Double = 0.40,
    val outputBudgetFraction: Double = 0.50,
    val safetyBufferFraction: Double = 0.10,
    val overlapSegmentCount: Int = 5,
    val temperature: Float = 0.1f,
    val maxGlossaryEntries: Int = 40,
)

data class RefinementWindowResult(
    val windowIndex: Int,
    val segments: List<AsrSegment>,
    val usedFallback: Boolean,
    val fallbackReason: String? = null,
    val updatedGlossary: List<String> = emptyList(),
    val failedSegmentIds: Set<Int> = emptySet(),
)

data class SegmentationPolicy(
    val maxLinesPerCue: Int = 2,
    val landscapeMaxCharsPerLine: Int = 40,
    val portraitMaxCharsPerLine: Int = 27,
    val squareMaxCharsPerLine: Int = 33,
    val minCueDurationMs: Long = 800L,
    val maxCueDurationMs: Long = 6_000L,
    val minEditableCueDurationMs: Long = 300L,
    val targetCharsPerSecond: Double = 18.0,
) {
    fun maxCharsPerLine(aspectRatio: VideoAspectRatio): Int = when (aspectRatio) {
        VideoAspectRatio.LANDSCAPE_16_9 -> landscapeMaxCharsPerLine
        VideoAspectRatio.PORTRAIT_9_16 -> portraitMaxCharsPerLine
        VideoAspectRatio.SQUARE_1_1 -> squareMaxCharsPerLine
    }
}
