package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.RefinementPolicy
import com.uoai.captions.core.model.RefinementWindowResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.abs

@Serializable
data class IndexedSegmentDto(
    val id: Int,
    val text: String,
)

data class RefinementWindowPlan(
    val windowIndex: Int,
    val contextPrefixSegments: List<AsrSegment>,
    val targetSegments: List<AsrSegment>,
    val maxOutputTokens: Int,
)

/**
 * Constructs context-window-aware Gemma 4 refinement windows and prompts adhering to
 * BRD §14 (40% input / 50% output / 10% safety buffer, 5-segment context overlap, glossary carryover).
 */
object GemmaPromptBuilder {

    internal const val MAX_SEGMENTS_PER_WINDOW = 10
    internal const val MAX_OUTPUT_TOKENS_PER_WINDOW = 768

    private val json = Json { encodeDefaults = false }

    const val SYSTEM_PROMPT = """You are a strict speech-to-text transcript proofreader for video subtitles.
Fix ONLY transcription errors: phonetic homophones, spelling, people/brand/organization names, technical vocabulary, acronyms, capitalization, and punctuation.
STRICT RULES:
1. NEVER invent dialogue, add explanations, delete spoken phrases, paraphrase, or summarize.
2. NEVER translate the transcript; preserve the original spoken language (including Hinglish or mixed languages).
3. Keep the EXACT same segment IDs and count as the input array. Never merge or drop segments.
4. Output ONLY a valid JSON array of objects in the exact format [{"id": 0, "text": "..."}]. No markdown, no commentary."""

    fun planWindows(
        segments: List<AsrSegment>,
        contextWindowTokens: Int,
        effectiveMaxOutputCap: Int,
        policy: RefinementPolicy = RefinementPolicy(),
        glossarySizeTokens: Int = 150,
    ): List<RefinementWindowPlan> {
        if (segments.isEmpty()) return emptyList()

        val safeContext = contextWindowTokens.coerceAtLeast(1024)
        val inputBudgetTokens = (safeContext * policy.inputBudgetFraction).toInt()
        val outputBudgetTokens = minOf(
            (safeContext * policy.outputBudgetFraction).toInt(),
            effectiveMaxOutputCap.coerceAtLeast(256),
        )
        val systemOverheadTokens = estimateTokens(SYSTEM_PROMPT) + glossarySizeTokens + 160
        val availableSegmentInputTokens = (inputBudgetTokens - systemOverheadTokens).coerceAtLeast(256)
        // Output needs room for every target segment JSON object; keep target payload bounded by both input and output budgets
        val maxTargetTokens = minOf(availableSegmentInputTokens, (outputBudgetTokens * 0.75).toInt()).coerceAtLeast(128)

        val plans = mutableListOf<RefinementWindowPlan>()
        var cursor = 0
        var windowIndex = 0

        while (cursor < segments.size) {
            val contextPrefix = if (cursor > 0) {
                segments.subList(maxOf(0, cursor - policy.overlapSegmentCount), cursor)
            } else {
                emptyList()
            }
            val contextCost = contextPrefix.sumOf { estimateSegmentTokens(it) }
            val targetBudget = (maxTargetTokens - contextCost / 2).coerceAtLeast(128)

            val batch = mutableListOf<AsrSegment>()
            var batchTokens = 0
            while (cursor < segments.size && batch.size < MAX_SEGMENTS_PER_WINDOW) {
                val seg = segments[cursor]
                val segCost = estimateSegmentTokens(seg)
                if (batch.isNotEmpty() && batchTokens + segCost > targetBudget) {
                    break
                }
                batch += seg
                batchTokens += segCost
                cursor++
            }

            val windowMaxOut = minOf(
                effectiveMaxOutputCap,
                MAX_OUTPUT_TOKENS_PER_WINDOW,
                maxOf(192, (batchTokens * 1.4).toInt() + 96),
            ).coerceAtLeast(128)

            plans += RefinementWindowPlan(
                windowIndex = windowIndex++,
                contextPrefixSegments = contextPrefix,
                targetSegments = batch,
                maxOutputTokens = windowMaxOut,
            )
        }
        return plans
    }

    fun buildUserPrompt(
        plan: RefinementWindowPlan,
        glossary: List<String>,
        languageHint: String? = null,
    ): String = buildString {
        if (!languageHint.isNullOrBlank() && languageHint != "auto") {
            appendLine("Spoken language hint: $languageHint (preserve original language/script; do not translate).")
        }
        if (glossary.isNotEmpty()) {
            appendLine("Consistent terminology/proper nouns established earlier: ${glossary.joinToString(", ")}")
        }
        if (plan.contextPrefixSegments.isNotEmpty()) {
            appendLine("Read-only preceding context (do NOT include these IDs in your JSON output):")
            plan.contextPrefixSegments.forEach { seg ->
                appendLine("- ${seg.text}")
            }
        }
        appendLine("Correct the following JSON segments and return ONLY the corrected JSON array with identical IDs:")
        val payload = plan.targetSegments.map { IndexedSegmentDto(id = it.id, text = it.text) }
        append(json.encodeToString(ListSerializer(IndexedSegmentDto.serializer()), payload))
    }

    internal fun estimateSegmentTokens(segment: AsrSegment): Int =
        estimateTokens(segment.text) + 12

    internal fun estimateTokens(text: String): Int =
        (text.length / 4).coerceAtLeast(1)
}

/**
 * Anti-hallucination guardrail validating Gemma 4 structured JSON responses against raw ASR
 * (BRD §14.2 & §14.4 / System Design §4 Stage 4).
 */
object RefinementValidator {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun validateWindow(
        windowIndex: Int,
        originalSegments: List<AsrSegment>,
        rawModelOutput: String,
        existingGlossary: List<String>,
        policy: RefinementPolicy = RefinementPolicy(),
    ): RefinementWindowResult {
        if (originalSegments.isEmpty()) {
            return RefinementWindowResult(windowIndex, emptyList(), usedFallback = false, updatedGlossary = existingGlossary)
        }

        val cleanedJson = extractJsonArray(rawModelOutput)
        val parsed = runCatching {
            json.decodeFromString(ListSerializer(IndexedSegmentDto.serializer()), cleanedJson)
        }.getOrElse { err ->
            return RefinementWindowResult(
                windowIndex = windowIndex,
                segments = originalSegments,
                usedFallback = true,
                fallbackReason = "Malformed JSON from Gemma 4 (${err.message?.take(80) ?: "parse error"}); retained raw ASR.",
                updatedGlossary = existingGlossary,
                failedSegmentIds = originalSegments.map { it.id }.toSet(),
            )
        }

        // Check segment count and exact 1:1 ID set match (zero missing or duplicate IDs)
        val expectedIds = originalSegments.map { it.id }
        val returnedIds = parsed.map { it.id }
        if (parsed.size != originalSegments.size || returnedIds.toSet().size != returnedIds.size || returnedIds.toSet() != expectedIds.toSet()) {
            return RefinementWindowResult(
                windowIndex = windowIndex,
                segments = originalSegments,
                usedFallback = true,
                fallbackReason = "Segment ID mismatch (expected ${expectedIds.size} IDs, got ${parsed.size}); retained raw ASR.",
                updatedGlossary = existingGlossary,
                failedSegmentIds = expectedIds.toSet(),
            )
        }

        val byId = parsed.associateBy { it.id }
        val failedIds = mutableSetOf<Int>()
        val validatedSegments = originalSegments.map { orig ->
            val candidate = byId[orig.id]?.text?.trim().orEmpty()
            val origTrimmed = orig.text.trim()
            val blankViolation = origTrimmed.isNotEmpty() && candidate.isEmpty()
            val driftRatio = computeWordCountDrift(origTrimmed, candidate)
            val driftViolation = driftRatio > policy.maxWordDriftRatio

            if (blankViolation || driftViolation) {
                failedIds += orig.id
                orig
            } else {
                orig.copy(text = candidate)
            }
        }

        val updatedGlossary = updateGlossary(existingGlossary, validatedSegments, policy.maxGlossaryEntries)
        val allFailed = failedIds.size == originalSegments.size
        val partialFallback = failedIds.isNotEmpty()

        return RefinementWindowResult(
            windowIndex = windowIndex,
            segments = validatedSegments,
            usedFallback = partialFallback,
            fallbackReason = when {
                allFailed -> "Word-count drift exceeded ${(policy.maxWordDriftRatio * 100).toInt()}% threshold on all segments; retained raw ASR."
                partialFallback -> "Retained raw ASR for ${failedIds.size} segment(s) exceeding ${(policy.maxWordDriftRatio * 100).toInt()}% word-count drift limit."
                else -> null
            },
            updatedGlossary = updatedGlossary,
            failedSegmentIds = failedIds,
        )
    }

    internal fun extractJsonArray(raw: String): String {
        val trimmed = raw.trim()
        // Strip optional ```json ... ``` fences if emitted
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        } else {
            trimmed
        }
        val start = unfenced.indexOf('[')
        val end = unfenced.lastIndexOf(']')
        return if (start >= 0 && end > start) unfenced.substring(start, end + 1) else unfenced
    }

    internal fun computeWordCountDrift(original: String, refined: String): Double {
        val origWords = countWords(original)
        val refWords = countWords(refined)
        if (origWords == 0) return if (refWords == 0) 0.0 else 1.0
        // For very short utterances (<=3 words), allow a single word split/merge (e.g., "you tube" -> "YouTube")
        if (origWords <= 3 && abs(refWords - origWords) <= 1) return 0.0
        return abs(refWords - origWords).toDouble() / origWords.toDouble()
    }

    private fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

    private fun updateGlossary(
        existing: List<String>,
        segments: List<AsrSegment>,
        maxEntries: Int,
    ): List<String> {
        val terms = LinkedHashSet<String>(existing)
        // Extract acronyms (2-6 uppercase letters/digits) and mid-sentence Proper Nouns
        val acronymRegex = Regex("""\b[A-Z][A-Z0-9]{1,6}\b""")
        val properNounRegex = Regex("""(?<=\s)[A-Z][a-zA-Z0-9]+(?:\s+[A-Z][a-zA-Z0-9]+){0,2}""")
        val stopWords = setOf("I", "A", "OK", "TV", "AM", "PM", "The", "This", "That", "And", "But")

        for (seg in segments) {
            acronymRegex.findAll(seg.text).forEach { match ->
                val term = match.value.trim()
                if (term !in stopWords && terms.size < maxEntries) terms += term
            }
            properNounRegex.findAll(seg.text).forEach { match ->
                val term = match.value.trim()
                if (term !in stopWords && term.length >= 3 && terms.size < maxEntries) terms += term
            }
        }
        return terms.take(maxEntries)
    }
}
