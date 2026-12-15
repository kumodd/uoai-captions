package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.WordToken
import kotlin.math.roundToLong

/**
 * Timestamp Preservation & Deterministic Alignment Engine (BRD §15 / System Design §4 Stage 5).
 * Treats original ASR timestamps as the single source of truth; LLM never invents timings.
 * Supports both segment-level preservation and Levenshtein/Myers word-level token alignment.
 */
object TimestampAligner {

    fun alignSegments(
        rawSegments: List<AsrSegment>,
        refinedSegments: List<AsrSegment>,
        videoDurationMs: Long,
    ): List<AsrSegment> {
        val refinedById = refinedSegments.associateBy { it.id }
        val aligned = rawSegments.map { raw ->
            val refined = refinedById[raw.id]
            val finalText = refined?.text?.trim().takeUnless { it.isNullOrEmpty() } ?: raw.text.trim()
            val alignedWords = if (raw.words.isNotEmpty()) {
                alignWordsWithinBounds(
                    rawWords = raw.words,
                    refinedText = finalText,
                    segmentStartMs = raw.startMs,
                    segmentEndMs = raw.endMs,
                )
            } else {
                emptyList()
            }
            // Anchor strictly to raw ASR [startMs, endMs]
            raw.copy(
                text = finalText,
                words = alignedWords,
            )
        }
        return enforceSegmentInvariants(aligned, videoDurationMs)
    }

    /**
     * Deterministic Levenshtein edit-script token alignment inside immutable [segmentStartMs, segmentEndMs].
     * - 1:1 match / substitution -> inherits original token [startMs, endMs]
     * - 1:N split -> distributes original token duration proportionally by character length
     * - N:1 merge -> spans [firstToken.startMs, lastToken.endMs]
     */
    internal fun alignWordsWithinBounds(
        rawWords: List<WordToken>,
        refinedText: String,
        segmentStartMs: Long,
        segmentEndMs: Long,
    ): List<WordToken> {
        val targetTokens = refinedText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (targetTokens.isEmpty()) return emptyList()
        if (rawWords.isEmpty()) return distributeEvenly(targetTokens, segmentStartMs, segmentEndMs)

        val n = rawWords.size
        val m = targetTokens.size
        val insCost = 2
        val delCost = 2
        val subMismatchCost = 3

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) dp[i][0] = i * delCost
        for (j in 0..m) dp[0][j] = j * insCost

        for (i in 1..n) {
            val rawNorm = normalize(rawWords[i - 1].text)
            for (j in 1..m) {
                val tgtNorm = normalize(targetTokens[j - 1])
                val subCost = if (rawNorm == tgtNorm) 0 else subMismatchCost
                dp[i][j] = minOf(
                    dp[i - 1][j - 1] + subCost,
                    dp[i - 1][j] + delCost,
                    dp[i][j - 1] + insCost,
                )
            }
        }

        // Backtrace into aligned edit operations (rawIdx?, targetIdx?)
        val ops = mutableListOf<Pair<Int?, Int?>>()
        var i = n
        var j = m
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0) {
                val subCost = if (normalize(rawWords[i - 1].text) == normalize(targetTokens[j - 1])) 0 else subMismatchCost
                if (dp[i][j] == dp[i - 1][j - 1] + subCost) {
                    ops += (i - 1) to (j - 1)
                    i--; j--
                    continue
                }
            }
            if (i > 0 && dp[i][j] == dp[i - 1][j] + delCost) {
                ops += (i - 1) to null
                i--
            } else {
                ops += null to (j - 1)
                j--
            }
        }
        ops.reverse()

        // Partition ops by exact-match anchors; non-anchor regions cleanly group 1:1 subs, 1:N splits, and N:1 merges.
        val result = mutableListOf<WordToken>()
        var idx = 0
        while (idx < ops.size) {
            val (rIdx, tIdx) = ops[idx]
            val isExactMatch = rIdx != null && tIdx != null &&
                normalize(rawWords[rIdx].text) == normalize(targetTokens[tIdx])
            if (isExactMatch) {
                val rw = rawWords[rIdx]
                result += WordToken(
                    text = targetTokens[tIdx],
                    startMs = rw.startMs.coerceIn(segmentStartMs, segmentEndMs),
                    endMs = rw.endMs.coerceIn(segmentStartMs, segmentEndMs),
                    confidence = rw.confidence,
                )
                idx++
            } else {
                val rawGroup = mutableListOf<Int>()
                val tgtGroup = mutableListOf<Int>()
                while (idx < ops.size) {
                    val (ri, ti) = ops[idx]
                    val anchorReached = ri != null && ti != null &&
                        normalize(rawWords[ri].text) == normalize(targetTokens[ti])
                    if (anchorReached) break
                    if (ri != null) rawGroup += ri
                    if (ti != null) tgtGroup += ti
                    idx++
                }
                if (tgtGroup.isNotEmpty()) {
                    val spanStart = when {
                        rawGroup.isNotEmpty() -> rawWords[rawGroup.first()].startMs
                        result.isNotEmpty() -> result.last().endMs
                        else -> segmentStartMs
                    }.coerceIn(segmentStartMs, segmentEndMs)

                    val spanEnd = when {
                        rawGroup.isNotEmpty() -> rawWords[rawGroup.last()].endMs
                        else -> {
                            val nextRawIdx = ops.drop(idx).firstNotNullOfOrNull { it.first }
                            nextRawIdx?.let { rawWords[it].startMs } ?: segmentEndMs
                        }
                    }.coerceIn(spanStart, segmentEndMs)

                    val subTokens = tgtGroup.map { targetTokens[it] }
                    result += distributeByCharWeight(
                        subTokens,
                        spanStart,
                        maxOf(spanStart + 1L, spanEnd).coerceAtMost(segmentEndMs),
                    )
                }
            }
        }

        // Enforce monotonic non-overlapping bounds inside [segmentStartMs, segmentEndMs]
        var cursor = segmentStartMs
        return result.map { token ->
            val s = token.startMs.coerceIn(cursor, maxOf(cursor, segmentEndMs - 1L))
            val e = token.endMs.coerceIn(s + 1L, maxOf(s + 1L, segmentEndMs))
            cursor = e
            token.copy(startMs = s, endMs = e)
        }
    }

    private fun distributeByCharWeight(tokens: List<String>, startMs: Long, endMs: Long): List<WordToken> {
        val totalDuration = (endMs - startMs).coerceAtLeast(tokens.size.toLong())
        val totalChars = tokens.sumOf { it.length.coerceAtLeast(1) }.toDouble()
        var current = startMs
        return tokens.mapIndexed { idx, word ->
            val weight = word.length.coerceAtLeast(1).toDouble() / totalChars
            val nextEnd = if (idx == tokens.lastIndex) {
                endMs
            } else {
                (current + (totalDuration * weight).roundToLong()).coerceIn(current + 1L, endMs)
            }
            val token = WordToken(text = word, startMs = current, endMs = maxOf(current + 1L, nextEnd))
            current = token.endMs
            token
        }
    }

    private fun distributeEvenly(tokens: List<String>, startMs: Long, endMs: Long): List<WordToken> =
        distributeByCharWeight(tokens, startMs, endMs)

    fun enforceSegmentInvariants(segments: List<AsrSegment>, videoDurationMs: Long): List<AsrSegment> {
        if (segments.isEmpty()) return emptyList()
        val maxEnd = videoDurationMs.coerceAtLeast(1L)
        val sorted = segments.sortedBy { it.startMs }
        val repaired = mutableListOf<AsrSegment>()
        var lastEnd = 0L
        for (seg in sorted) {
            val text = seg.text.trim()
            if (text.isEmpty()) continue
            val start = seg.startMs.coerceIn(lastEnd, maxOf(lastEnd, maxEnd - 1L))
            val end = seg.endMs.coerceIn(start + 1L, maxEnd)
            if (start >= end) continue
            repaired += seg.copy(id = repaired.size, startMs = start, endMs = end, text = text)
            lastEnd = end
        }
        return repaired
    }

    /**
     * Global cue timeline verifier (BRD §15 / System Design §4 Stage 5):
     * Enforces 0 <= startMs < endMs <= videoDurationMs and cue[i].endMs <= cue[i+1].startMs.
     */
    fun validateCueTimeline(cues: List<CaptionCue>, videoDurationMs: Long): List<String> {
        val violations = mutableListOf<String>()
        cues.forEachIndexed { idx, cue ->
            if (cue.startMs < 0L) violations += "Cue #$idx has negative startMs (${cue.startMs})."
            if (cue.startMs >= cue.endMs) violations += "Cue #$idx has invalid range (${cue.startMs} >= ${cue.endMs})."
            if (videoDurationMs > 0L && cue.endMs > videoDurationMs) {
                violations += "Cue #$idx endMs (${cue.endMs}) exceeds videoDurationMs ($videoDurationMs)."
            }
            if (cue.text.isBlank()) violations += "Cue #$idx has blank text."
            if (idx > 0 && cues[idx - 1].endMs > cue.startMs) {
                violations += "Cue #${idx - 1} (${cues[idx - 1].endMs}) overlaps Cue #$idx (${cue.startMs})."
            }
        }
        return violations
    }

    private fun normalize(word: String): String =
        word.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
}
