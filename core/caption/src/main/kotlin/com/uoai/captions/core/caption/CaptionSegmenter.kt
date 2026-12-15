package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.SegmentationPolicy
import com.uoai.captions.core.model.VideoAspectRatio
import com.uoai.captions.core.model.WordToken
import java.util.UUID
import kotlin.math.roundToLong

/**
 * Automatic Caption Segmentation & Orientation-Aware Line Wrapping Engine (BRD §16 / System Design §4 Stage 6).
 * Produces readable ≤2-line cues respecting aspect ratio char limits, linguistic breaks, reading speed,
 * min/max duration bounds, and strict non-overlap invariants.
 */
object CaptionSegmenter {

    private val conjunctions = setOf(
        "and", "but", "or", "so", "because", "while", "when", "that", "which", "however",
        "aur", "lekin", "par", "kyunki", "toh", "ya", "jab",
    )
    private val badBreakBeforeWords = setOf(
        "the", "a", "an", "of", "in", "on", "to", "for", "with", "at", "by", "from", "into",
        "ka", "ki", "ke", "ko", "se", "me", "mein", "pe",
    )

    fun segment(
        alignedSegments: List<AsrSegment>,
        aspectRatio: VideoAspectRatio,
        videoDurationMs: Long,
        policy: SegmentationPolicy = SegmentationPolicy(),
    ): List<CaptionCue> {
        if (alignedSegments.isEmpty()) return emptyList()
        val maxCharsPerLine = policy.maxCharsPerLine(aspectRatio)
        val maxCharsPerCue = maxCharsPerLine * policy.maxLinesPerCue
        val rawCues = mutableListOf<CaptionCue>()

        for (seg in alignedSegments) {
            val cleanText = seg.text.trim().replace(Regex("\\s+"), " ")
            if (cleanText.isEmpty()) continue
            val segDuration = (seg.endMs - seg.startMs).coerceAtLeast(1L)

            if (cleanText.length <= maxCharsPerCue && segDuration <= policy.maxCueDurationMs) {
                rawCues += CaptionCue(
                    cueId = UUID.randomUUID().toString(),
                    orderIndex = rawCues.size,
                    startMs = seg.startMs,
                    endMs = seg.endMs,
                    text = wrapIntoTwoLines(cleanText, maxCharsPerLine),
                    wordTimings = seg.words,
                )
            } else {
                val pieces = splitSegmentText(cleanText, maxCharsPerCue, segDuration, policy)
                val pieceDurations = allocatePieceTimings(pieces, seg, seg.words)
                pieces.forEachIndexed { idx, piece ->
                    val (ps, pe, words) = pieceDurations[idx]
                    rawCues += CaptionCue(
                        cueId = UUID.randomUUID().toString(),
                        orderIndex = rawCues.size,
                        startMs = ps,
                        endMs = pe,
                        text = wrapIntoTwoLines(piece, maxCharsPerLine),
                        wordTimings = words,
                    )
                }
            }
        }

        // Enforce min duration where gap permits and guarantee zero overlaps + clamped end
        val finalized = mutableListOf<CaptionCue>()
        val maxEnd = videoDurationMs.coerceAtLeast(1L)
        for (i in rawCues.indices) {
            val current = rawCues[i]
            val prevEnd = finalized.lastOrNull()?.endMs ?: 0L
            val nextStart = rawCues.getOrNull(i + 1)?.startMs ?: maxEnd

            val start = current.startMs.coerceIn(prevEnd, maxOf(prevEnd, maxEnd - 1L))
            var end = current.endMs.coerceIn(start + 1L, maxEnd)
            val desiredMinEnd = minOf(start + policy.minCueDurationMs, nextStart, maxEnd)
            if (end < desiredMinEnd) {
                end = desiredMinEnd
            }
            if (end > nextStart && nextStart > start) {
                end = nextStart
            }
            if (end <= start) continue
            finalized += current.copy(
                orderIndex = finalized.size,
                startMs = start,
                endMs = end,
            )
        }
        return finalized
    }

    /**
     * Wraps [text] into at most 2 balanced lines respecting [maxCharsPerLine] and linguistic breaks.
     */
    fun wrapIntoTwoLines(text: String, maxCharsPerLine: Int): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.length <= maxCharsPerLine) return clean
        val words = clean.split(" ")
        if (words.size <= 1) return clean

        var bestSplitIdx = -1
        var bestScore = Double.NEGATIVE_INFINITY

        for (splitIdx in 1 until words.size) {
            val line1 = words.subList(0, splitIdx).joinToString(" ")
            val line2 = words.subList(splitIdx, words.size).joinToString(" ")
            val overflow1 = (line1.length - maxCharsPerLine).coerceAtLeast(0)
            val overflow2 = (line2.length - maxCharsPerLine).coerceAtLeast(0)
            val balancePenalty = kotlin.math.abs(line1.length - line2.length) * 0.35
            val breakBonus = linguisticBreakBonus(words[splitIdx - 1], words[splitIdx])

            val score = breakBonus - (overflow1 + overflow2) * 12.0 - balancePenalty
            if (score > bestScore) {
                bestScore = score
                bestSplitIdx = splitIdx
            }
        }

        if (bestSplitIdx <= 0) return clean
        val first = words.subList(0, bestSplitIdx).joinToString(" ")
        val second = words.subList(bestSplitIdx, words.size).joinToString(" ")
        return "$first\n$second"
    }

    fun exceedsTwoLineLimit(
        text: String,
        aspectRatio: VideoAspectRatio,
        policy: SegmentationPolicy = SegmentationPolicy(),
    ): Boolean {
        val maxChars = policy.maxCharsPerLine(aspectRatio)
        val explicitLines = text.split("\n")
        if (explicitLines.size > policy.maxLinesPerCue) return true
        if (explicitLines.size == 2) {
            return explicitLines.any { it.trim().length > maxChars + 4 }
        }
        val clean = text.trim().replace(Regex("\\s+"), " ")
        return clean.length > maxChars * policy.maxLinesPerCue
    }

    private fun splitSegmentText(
        text: String,
        maxCharsPerCue: Int,
        segDurationMs: Long,
        policy: SegmentationPolicy,
    ): List<String> {
        val words = text.split(" ").filter { it.isNotEmpty() }
        if (words.size <= 1) return listOf(text)

        val minPiecesByDuration = ((segDurationMs + policy.maxCueDurationMs - 1L) / policy.maxCueDurationMs).toInt().coerceAtLeast(1)
        val targetMaxChars = minOf(
            maxCharsPerCue,
            if (minPiecesByDuration > 1) (text.length / minPiecesByDuration) + 12 else maxCharsPerCue,
        ).coerceAtLeast(16)

        val pieces = mutableListOf<String>()
        var startIdx = 0
        while (startIdx < words.size) {
            val remainingText = words.subList(startIdx, words.size).joinToString(" ")
            if (remainingText.length <= targetMaxChars) {
                pieces += remainingText
                break
            }

            // Pick best linguistic split point near targetMaxChars
            var bestEnd = startIdx + 1
            var bestScore = Double.NEGATIVE_INFINITY
            var accLen = 0
            for (endIdx in (startIdx + 1) until words.size) {
                val word = words[endIdx - 1]
                accLen += (if (endIdx == startIdx + 1) 0 else 1) + word.length
                if (accLen > maxCharsPerCue && bestEnd > startIdx + 1) break
                val fillRatio = accLen.toDouble() / targetMaxChars.toDouble()
                val proximityScore = -kotlin.math.abs(1.0 - fillRatio) * 18.0
                val overflowPenalty = if (accLen > maxCharsPerCue) (accLen - maxCharsPerCue) * 10.0 else 0.0
                val linguistic = linguisticBreakBonus(words[endIdx - 1], words[endIdx])
                val score = proximityScore + linguistic - overflowPenalty
                if (score > bestScore) {
                    bestScore = score
                    bestEnd = endIdx
                }
            }
            pieces += words.subList(startIdx, bestEnd).joinToString(" ")
            startIdx = bestEnd
        }
        return pieces
    }

    private fun linguisticBreakBonus(prevWord: String, nextWord: String): Double {
        var score = 0.0
        val lastChar = prevWord.lastOrNull()
        when (lastChar) {
            '.', '?', '!', '।' -> score += 28.0
            ',', ';', ':', '—', '-' -> score += 16.0
        }
        val prevLower = prevWord.lowercase().trimEnd('.', ',', ';', ':', '?', '!')
        val nextLower = nextWord.lowercase().trimEnd('.', ',', ';', ':', '?', '!')
        if (nextLower in conjunctions) score += 10.0
        if (prevLower in badBreakBeforeWords) score -= 12.0
        // Penalize splitting inside multi-word capitalized Proper Nouns (e.g., "Gemma 4", "New Delhi")
        val prevStartsUpper = prevWord.firstOrNull()?.isUpperCase() == true && lastChar !in setOf('.', '?', '!')
        val nextStartsUpper = nextWord.firstOrNull()?.isUpperCase() == true
        if (prevStartsUpper && nextStartsUpper) score -= 14.0
        return score
    }

    private fun allocatePieceTimings(
        pieces: List<String>,
        segment: AsrSegment,
        words: List<WordToken>,
    ): List<Triple<Long, Long, List<WordToken>>> {
        if (words.isNotEmpty()) {
            val totalPieceWords = pieces.sumOf { it.split(" ").size }
            if (totalPieceWords == words.size) {
                var offset = 0
                return pieces.map { piece ->
                    val count = piece.split(" ").size
                    val sub = words.subList(offset, offset + count)
                    offset += count
                    Triple(sub.first().startMs, sub.last().endMs, sub)
                }
            }
        }
        val totalChars = pieces.sumOf { it.length.coerceAtLeast(1) }.toDouble()
        val totalDuration = (segment.endMs - segment.startMs).coerceAtLeast(pieces.size.toLong())
        var cursor = segment.startMs
        return pieces.mapIndexed { idx, piece ->
            val fraction = piece.length.coerceAtLeast(1).toDouble() / totalChars
            val end = if (idx == pieces.lastIndex) {
                segment.endMs
            } else {
                (cursor + (totalDuration * fraction).roundToLong()).coerceIn(cursor + 1L, segment.endMs)
            }
            val res = Triple(cursor, maxOf(cursor + 1L, end), emptyList<WordToken>())
            cursor = res.second
            res
        }
    }
}
