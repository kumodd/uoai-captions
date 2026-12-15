package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.RefinementPolicy
import com.uoai.captions.core.model.SegmentationPolicy
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.model.VideoAspectRatio
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.ceil

data class TranslationWindowPlan(
    val windowIndex: Int,
    val contextPrefixTexts: List<String>,
    val cues: List<CaptionCue>,
    val maxOutputTokens: Int,
)

data class TranslationOutcome(
    val cues: List<CaptionCue>,
    val targetLanguage: TranslationLanguage,
    val mode: TranslationMode,
    val translatedCount: Int,
    val fallbackCount: Int,
    val warning: String? = null,
)

interface CaptionTranslator {
    suspend fun translateProjectCaptions(
        projectId: String,
        targetLanguage: TranslationLanguage,
        mode: TranslationMode = TranslationMode.REPLACE,
        onProgress: (completedWindows: Int, totalWindows: Int) -> Unit = { _, _ -> },
    ): Result<TranslationOutcome>

    fun cancelActiveTranslation() {}
}

/**
 * Context-windowed local subtitle translation engine powered by Gemma 4 / UOAI.
 * Shares JSON extraction, token estimation, and 2-line orientation wrapping with the
 * existing refinement & segmentation engines so translated captions match layout bounds.
 */
object CaptionTranslatorEngine {

    internal const val MAX_CUES_PER_WINDOW = 8
    internal const val MAX_OUTPUT_TOKENS_PER_WINDOW = 768

    private val promptJson = Json { encodeDefaults = false }
    private val parseJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun buildSystemPrompt(
        targetLanguage: TranslationLanguage,
        aspectRatio: VideoAspectRatio,
    ): String {
        val maxChars = SegmentationPolicy().maxCharsPerLine(aspectRatio) * 2
        return """You are an expert video subtitle translator.
Translate every input subtitle line into ${targetLanguage.promptInstruction} (${targetLanguage.displayName}).
STRICT RULES:
1. Keep the EXACT same numeric "id" and item count as the input JSON array. Never merge, split, or drop items.
2. Preserve proper nouns, brand names, acronyms, and numbers accurately.
3. Keep each subtitle concise and natural for spoken video (aim <= $maxChars characters cleanly).
4. Output ONLY a valid JSON array in exact format [{"id": 0, "text": "..."}]. No markdown, no commentary."""
    }

    fun planWindows(
        cues: List<CaptionCue>,
        contextWindowTokens: Int,
        effectiveMaxOutputCap: Int,
        policy: RefinementPolicy = RefinementPolicy(),
    ): List<TranslationWindowPlan> {
        if (cues.isEmpty()) return emptyList()

        val safeContext = contextWindowTokens.coerceAtLeast(1024)
        val inputBudgetTokens = (safeContext * policy.inputBudgetFraction).toInt()
        val outputBudgetTokens = minOf(
            (safeContext * policy.outputBudgetFraction).toInt(),
            effectiveMaxOutputCap.coerceAtLeast(256),
        )
        // Translations (especially to CJK/Devanagari/European) can expand ~1.35x vs English tokens
        val overheadTokens = 180
        val availableIn = (inputBudgetTokens - overheadTokens).coerceAtLeast(220)
        val maxTargetTokens = minOf(availableIn, (outputBudgetTokens * 0.62).toInt()).coerceAtLeast(120)

        val plans = mutableListOf<TranslationWindowPlan>()
        var cursor = 0
        var windowIdx = 0

        while (cursor < cues.size) {
            val prefix = if (cursor > 0) {
                cues.subList(maxOf(0, cursor - 3), cursor).map { it.text.replace('\n', ' ') }
            } else {
                emptyList()
            }
            val prefixCost = prefix.sumOf { GemmaPromptBuilder.estimateTokens(it) + 4 }
            val targetBudget = (maxTargetTokens - prefixCost / 2).coerceAtLeast(120)

            val batch = mutableListOf<CaptionCue>()
            var batchTokens = 0
            while (cursor < cues.size && batch.size < MAX_CUES_PER_WINDOW) {
                val cue = cues[cursor]
                val cost = GemmaPromptBuilder.estimateTokens(cue.text) + 12
                if (batch.isNotEmpty() && batchTokens + cost > targetBudget) {
                    break
                }
                batch += cue
                batchTokens += cost
                cursor++
            }

            val windowMaxOut = minOf(
                effectiveMaxOutputCap,
                MAX_OUTPUT_TOKENS_PER_WINDOW,
                maxOf(192, ceil(batchTokens * 1.65).toInt() + 96),
            ).coerceAtLeast(128)

            plans += TranslationWindowPlan(
                windowIndex = windowIdx++,
                contextPrefixTexts = prefix,
                cues = batch,
                maxOutputTokens = windowMaxOut,
            )
        }
        return plans
    }

    fun buildUserPrompt(
        plan: TranslationWindowPlan,
        targetLanguage: TranslationLanguage,
    ): String = buildString {
        if (plan.contextPrefixTexts.isNotEmpty()) {
            appendLine("Preceding subtitles for context only (do NOT include in output):")
            plan.contextPrefixTexts.forEach { line -> appendLine("- $line") }
        }
        appendLine("Translate these subtitles into ${targetLanguage.displayName} (${targetLanguage.nativeLabel}) and return ONLY JSON array:")
        val payload = plan.cues.mapIndexed { idx, cue ->
            IndexedSegmentDto(id = idx, text = cue.text.replace('\n', ' ').trim())
        }
        append(promptJson.encodeToString(ListSerializer(IndexedSegmentDto.serializer()), payload))
    }

    internal fun applyWindowTranslation(
        originalWindow: List<CaptionCue>,
        rawModelOutput: String,
        mode: TranslationMode,
        aspectRatio: VideoAspectRatio,
        segmentationPolicy: SegmentationPolicy = SegmentationPolicy(),
    ): Pair<List<CaptionCue>, Int> {
        if (originalWindow.isEmpty()) return emptyList<CaptionCue>() to 0
        val cleanedJson = RefinementValidator.extractJsonArray(rawModelOutput)
        val parsed = runCatching {
            parseJson.decodeFromString(ListSerializer(IndexedSegmentDto.serializer()), cleanedJson)
        }.getOrNull() ?: return originalWindow to originalWindow.size

        val byId = parsed.associateBy { it.id }
        val maxChars = segmentationPolicy.maxCharsPerLine(aspectRatio)
        var fallbackCount = 0

        val updated = originalWindow.mapIndexed { idx, cue ->
            val translatedRaw = byId[idx]?.text?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (translatedRaw.isEmpty()) {
                fallbackCount++
                cue
            } else {
                when (mode) {
                    TranslationMode.REPLACE -> {
                        val wrapped = CaptionSegmenter.wrapIntoTwoLines(translatedRaw, maxChars)
                        val preservedHighlights = remapSharedTokens(
                            oldText = cue.text,
                            oldIndices = cue.highlightedWordIndices,
                            newText = wrapped,
                        )
                        cue.copy(
                            text = wrapped,
                            isUserEdited = true,
                            highlightedWordIndices = preservedHighlights,
                        )
                    }
                    TranslationMode.BILINGUAL_STACKED -> {
                        val origSingle = cue.text.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
                        val origWordCount = CaptionTimelineEditor.tokenizeWords(origSingle).size
                        val keptOrigHighlights = cue.highlightedWordIndices.filter { it in 0 until origWordCount }
                        cue.copy(
                            text = "$origSingle\n$translatedRaw",
                            isUserEdited = true,
                            highlightedWordIndices = keptOrigHighlights,
                        )
                    }
                }
            }
        }
        return updated to fallbackCount
    }

    suspend fun translateAll(
        cues: List<CaptionCue>,
        targetLanguage: TranslationLanguage,
        mode: TranslationMode,
        aspectRatio: VideoAspectRatio,
        contextWindowTokens: Int,
        effectiveMaxOutputCap: Int,
        onProgress: (completedWindows: Int, totalWindows: Int) -> Unit = { _, _ -> },
        completeWindow: suspend (systemPrompt: String, userPrompt: String, maxTokens: Int, windowIndex: Int, totalWindows: Int) -> String,
    ): TranslationOutcome {
        if (cues.isEmpty()) {
            return TranslationOutcome(
                cues = emptyList(),
                targetLanguage = targetLanguage,
                mode = mode,
                translatedCount = 0,
                fallbackCount = 0,
            )
        }

        val plans = planWindows(
            cues = cues,
            contextWindowTokens = contextWindowTokens,
            effectiveMaxOutputCap = effectiveMaxOutputCap,
        )
        val systemPrompt = buildSystemPrompt(targetLanguage, aspectRatio)
        val outCues = ArrayList<CaptionCue>(cues.size)
        var fallbackTotal = 0

        for (plan in plans) {
            currentCoroutineContext().ensureActive()
            onProgress(plan.windowIndex, plans.size)
            val userPrompt = buildUserPrompt(plan, targetLanguage)
            val raw = completeWindow(systemPrompt, userPrompt, plan.maxOutputTokens, plan.windowIndex, plans.size)
            val (windowCues, winFallback) = applyWindowTranslation(
                originalWindow = plan.cues,
                rawModelOutput = raw,
                mode = mode,
                aspectRatio = aspectRatio,
            )
            outCues += windowCues
            fallbackTotal += winFallback
        }
        onProgress(plans.size, plans.size)

        val translatedCount = (cues.size - fallbackTotal).coerceAtLeast(0)
        val warning = when {
            fallbackTotal == cues.size -> "Could not translate captions via Gemma 4; kept original text."
            fallbackTotal > 0 -> "Translated $translatedCount of ${cues.size} cues ($fallbackTotal kept original due to JSON/format mismatch)."
            else -> null
        }

        return TranslationOutcome(
            cues = outCues,
            targetLanguage = targetLanguage,
            mode = mode,
            translatedCount = translatedCount,
            fallbackCount = fallbackTotal,
            warning = warning,
        )
    }

    private fun remapSharedTokens(
        oldText: String,
        oldIndices: List<Int>,
        newText: String,
    ): List<Int> {
        if (oldIndices.isEmpty()) return emptyList()
        val oldTokens = CaptionTimelineEditor.tokenizeWords(oldText)
        val targetNorms = oldIndices.mapNotNull { oldTokens.getOrNull(it) }
            .map { it.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "") }
            .filter { it.length >= 2 }
            .toSet()
        if (targetNorms.isEmpty()) return emptyList()
        val newTokens = CaptionTimelineEditor.tokenizeWords(newText)
        return newTokens.indices.filter { idx ->
            newTokens[idx].lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "") in targetNorms
        }
    }
}
