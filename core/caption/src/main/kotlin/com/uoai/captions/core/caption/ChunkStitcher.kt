package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.WordToken

data class ChunkTranscriptionPair(
    val chunk: AudioChunkDescriptor,
    val result: RawAsrChunkResult,
)

/**
 * Reassembles sequential chunked ASR results into a single monotonic timeline.
 * Offsets timestamps by cumulative chunk start, removes overlap duplicates deterministically,
 * and enforces valid bounds within [0, videoDurationMs].
 */
object ChunkStitcher {

    fun stitch(
        chunks: List<ChunkTranscriptionPair>,
        videoDurationMs: Long,
    ): List<AsrSegment> {
        if (chunks.isEmpty()) return emptyList()
        val ordered = chunks.sortedBy { it.chunk.chunkIndex }
        val stitched = mutableListOf<AsrSegment>()

        for ((idx, pair) in ordered.withIndex()) {
            val offset = pair.chunk.offsetMs
            val overlapPrefix = if (idx == 0) 0L else pair.chunk.overlapPrefixMs
            val overlapCutoffLocalMs = overlapPrefix / 2L

            val rebasedSegments = pair.result.segments.mapNotNull { seg ->
                val text = seg.text.trim()
                if (text.isEmpty()) return@mapNotNull null
                val localMid = (seg.startMs + seg.endMs) / 2L
                // Drop segments wholly within the discarded first half of an overlap region
                if (overlapPrefix > 0L && localMid < overlapCutoffLocalMs) {
                    return@mapNotNull null
                }

                val absStart = (offset + seg.startMs).coerceIn(0L, maxOf(0L, videoDurationMs - 1L))
                val absEnd = (offset + seg.endMs).coerceIn(absStart + 1L, maxOf(absStart + 1L, videoDurationMs))
                val absWords = seg.words.mapNotNull { w ->
                    val wt = w.text.trim()
                    if (wt.isEmpty()) return@mapNotNull null
                    val ws = (offset + w.startMs).coerceIn(absStart, absEnd)
                    val we = (offset + w.endMs).coerceIn(ws, absEnd)
                    WordToken(text = wt, startMs = ws, endMs = maxOf(ws + 1L, we).coerceAtMost(absEnd), confidence = w.confidence)
                }
                AsrSegment(
                    id = 0,
                    startMs = absStart,
                    endMs = absEnd,
                    text = text,
                    words = absWords,
                    noSpeechProb = seg.noSpeechProb,
                )
            }

            for (candidate in rebasedSegments) {
                val previous = stitched.lastOrNull()
                if (previous == null) {
                    stitched += candidate
                    continue
                }

                // Check for textual duplication at chunk boundary overlap
                val deduplicatedText = if (overlapPrefix > 0L && candidate.startMs <= previous.endMs + overlapPrefix) {
                    stripLeadingOverlapWords(previous.text, candidate.text)
                } else {
                    candidate.text
                }

                if (deduplicatedText.isBlank()) {
                    continue
                }

                val adjustedStart = maxOf(candidate.startMs, previous.endMs)
                val adjustedEnd = maxOf(candidate.endMs, adjustedStart + 100L).coerceAtMost(maxOf(adjustedStart + 1L, videoDurationMs))
                if (adjustedStart >= videoDurationMs) continue

                val trimmedWords = if (deduplicatedText == candidate.text) {
                    candidate.words.map { w ->
                        val ws = w.startMs.coerceIn(adjustedStart, adjustedEnd)
                        val we = w.endMs.coerceIn(ws, adjustedEnd)
                        w.copy(startMs = ws, endMs = maxOf(ws + 1L, we).coerceAtMost(adjustedEnd))
                    }
                } else {
                    // Words changed after overlap stripping; drop stale leading word tokens matching removed prefix
                    val keptCount = deduplicatedText.split(Regex("\\s+")).size
                    candidate.words.takeLast(keptCount).map { w ->
                        val ws = w.startMs.coerceIn(adjustedStart, adjustedEnd)
                        val we = w.endMs.coerceIn(ws, adjustedEnd)
                        w.copy(startMs = ws, endMs = maxOf(ws + 1L, we).coerceAtMost(adjustedEnd))
                    }
                }

                stitched += candidate.copy(
                    startMs = adjustedStart,
                    endMs = adjustedEnd,
                    text = deduplicatedText,
                    words = trimmedWords,
                )
            }
        }

        return stitched.mapIndexed { index, seg ->
            val clampedEnd = seg.endMs.coerceAtMost(videoDurationMs.coerceAtLeast(seg.startMs + 1L))
            seg.copy(id = index, endMs = maxOf(seg.startMs + 1L, clampedEnd))
        }
    }

    /**
     * Removes duplicated leading words in [nextText] that match the trailing words of [prevText]
     * (case- and punctuation-insensitive) across an audio chunk overlap boundary.
     */
    internal fun stripLeadingOverlapWords(prevText: String, nextText: String): String {
        val prevTokens = prevText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val nextTokens = nextText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (prevTokens.isEmpty() || nextTokens.isEmpty()) return nextText.trim()

        val prevNorm = prevTokens.map(::normalizeToken)
        val nextNorm = nextTokens.map(::normalizeToken)

        val maxOverlap = minOf(prevNorm.size, nextNorm.size, 8)
        for (k in maxOverlap downTo 1) {
            val prevSuffix = prevNorm.subList(prevNorm.size - k, prevNorm.size)
            val nextPrefix = nextNorm.subList(0, k)
            if (prevSuffix == nextPrefix) {
                return nextTokens.drop(k).joinToString(" ").trim()
            }
        }
        return nextText.trim()
    }

    private fun normalizeToken(token: String): String =
        token.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
}
