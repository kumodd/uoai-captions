package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionCue
import java.util.UUID

data class FindReplaceResult(
    val cues: List<CaptionCue>,
    val replacementsCount: Int,
)

/**
 * Pure immutable operations for P0 text editing and P1 timing editing (BRD §17.3–17.4).
 * Automatically enforces zero overlaps, minimum 300 ms cue duration, valid bounds, and fast binary-search seek lookup.
 */
object CaptionTimelineEditor {

    const val MIN_EDITABLE_DURATION_MS = 300L
    const val DEFAULT_NEW_CUE_DURATION_MS = 2_000L

    /** O(log N) lookup for ≤100 ms scrub/seek caption refresh. */
    fun findActiveCueIndex(cues: List<CaptionCue>, positionMs: Long): Int {
        if (cues.isEmpty()) return -1
        var low = 0
        var high = cues.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cue = cues[mid]
            when {
                positionMs < cue.startMs -> high = mid - 1
                positionMs >= cue.endMs -> low = mid + 1
                else -> return mid
            }
        }
        return -1
    }

    fun tokenizeWords(text: String): List<String> =
        text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun updateCueText(cues: List<CaptionCue>, cueId: String, newText: String): List<CaptionCue> {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return cues // Prevent accidental blank captions (BRD §17.3)
        return cues.map { cue ->
            if (cue.cueId == cueId) {
                val remappedHighlights = remapHighlightedIndices(
                    oldText = cue.text,
                    oldIndices = cue.highlightedWordIndices,
                    newText = trimmed,
                )
                cue.copy(
                    text = trimmed,
                    isUserEdited = true,
                    highlightedWordIndices = remappedHighlights,
                )
            } else {
                cue
            }
        }
    }

    fun toggleHighlightWord(
        cues: List<CaptionCue>,
        cueId: String,
        wordIndex: Int,
    ): List<CaptionCue> = cues.map { cue ->
        if (cue.cueId != cueId) return@map cue
        val tokens = tokenizeWords(cue.text)
        if (wordIndex !in tokens.indices) return@map cue
        val updated = if (wordIndex in cue.highlightedWordIndices) {
            cue.highlightedWordIndices.filterNot { it == wordIndex }
        } else {
            (cue.highlightedWordIndices + wordIndex).distinct().sorted()
        }
        cue.copy(highlightedWordIndices = updated)
    }

    fun clearHighlightedWords(cues: List<CaptionCue>, cueId: String): List<CaptionCue> =
        cues.map { cue ->
            if (cue.cueId == cueId) cue.copy(highlightedWordIndices = emptyList()) else cue
        }

    fun autoHighlightKeywords(cues: List<CaptionCue>, cueId: String): List<CaptionCue> =
        cues.map { cue ->
            if (cue.cueId != cueId) return@map cue
            val tokens = tokenizeWords(cue.text)
            if (tokens.isEmpty()) return@map cue
            val picked = mutableListOf<Int>()
            tokens.forEachIndexed { idx, raw ->
                val core = normalizeHighlightWord(raw)
                val hasDigits = raw.any { it.isDigit() }
                val isAcronym = raw.length >= 2 && raw.count { it.isLetter() } >= 2 && raw.all { !it.isLetter() || it.isUpperCase() }
                val isProperNoun = idx > 0 && raw.firstOrNull()?.isUpperCase() == true
                if ((hasDigits || isAcronym || isProperNoun) && core.isNotEmpty()) {
                    picked += idx
                }
            }
            if (picked.isEmpty()) {
                val longestIdx = tokens.indices.maxByOrNull { normalizeHighlightWord(tokens[it]).length }
                if (longestIdx != null && normalizeHighlightWord(tokens[longestIdx]).length >= 4) {
                    picked += longestIdx
                }
            }
            cue.copy(highlightedWordIndices = picked.take(3).sorted())
        }

    fun highlightWordAcrossAllCues(cues: List<CaptionCue>, rawWord: String): List<CaptionCue> {
        val targetNorm = normalizeHighlightWord(rawWord)
        if (targetNorm.isEmpty()) return cues
        return cues.map { cue ->
            val tokens = tokenizeWords(cue.text)
            val matching = tokens.indices.filter { normalizeHighlightWord(tokens[it]) == targetNorm }
            if (matching.isEmpty()) {
                cue
            } else {
                cue.copy(highlightedWordIndices = (cue.highlightedWordIndices + matching).distinct().sorted())
            }
        }
    }

    private fun remapHighlightedIndices(
        oldText: String,
        oldIndices: List<Int>,
        newText: String,
    ): List<Int> {
        if (oldIndices.isEmpty()) return emptyList()
        val oldTokens = tokenizeWords(oldText)
        val newTokens = tokenizeWords(newText)
        val highlightedWords = oldIndices.mapNotNull { oldTokens.getOrNull(it) }
            .map(::normalizeHighlightWord)
            .filter { it.isNotEmpty() }
            .toSet()
        if (highlightedWords.isEmpty()) return emptyList()
        return newTokens.indices.filter { normalizeHighlightWord(newTokens[it]) in highlightedWords }
    }

    private fun normalizeHighlightWord(token: String): String =
        token.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    fun nudgeStart(
        cues: List<CaptionCue>,
        cueId: String,
        deltaMs: Long,
        videoDurationMs: Long,
    ): List<CaptionCue> {
        val idx = cues.indexOfFirst { it.cueId == cueId }
        if (idx < 0) return cues
        val current = cues[idx]
        val minStart = cues.getOrNull(idx - 1)?.endMs ?: 0L
        val maxStart = (current.endMs - MIN_EDITABLE_DURATION_MS).coerceAtLeast(minStart)
        val newStart = (current.startMs + deltaMs).coerceIn(minStart, maxStart)
        return setBounds(cues, cueId, newStart, current.endMs, videoDurationMs)
    }

    fun nudgeEnd(
        cues: List<CaptionCue>,
        cueId: String,
        deltaMs: Long,
        videoDurationMs: Long,
    ): List<CaptionCue> {
        val idx = cues.indexOfFirst { it.cueId == cueId }
        if (idx < 0) return cues
        val current = cues[idx]
        val maxEnd = minOf(cues.getOrNull(idx + 1)?.startMs ?: videoDurationMs, videoDurationMs)
        val minEnd = (current.startMs + MIN_EDITABLE_DURATION_MS).coerceAtMost(maxEnd)
        val newEnd = (current.endMs + deltaMs).coerceIn(minEnd, maxEnd)
        return setBounds(cues, cueId, current.startMs, newEnd, videoDurationMs)
    }

    fun setBounds(
        cues: List<CaptionCue>,
        cueId: String,
        requestedStartMs: Long,
        requestedEndMs: Long,
        videoDurationMs: Long,
    ): List<CaptionCue> {
        val idx = cues.indexOfFirst { it.cueId == cueId }
        if (idx < 0) return cues
        val prevEnd = cues.getOrNull(idx - 1)?.endMs ?: 0L
        val nextStart = minOf(cues.getOrNull(idx + 1)?.startMs ?: videoDurationMs, videoDurationMs)
        if (nextStart - prevEnd < MIN_EDITABLE_DURATION_MS) return cues

        val clampedStart = requestedStartMs.coerceIn(prevEnd, nextStart - MIN_EDITABLE_DURATION_MS)
        val clampedEnd = requestedEndMs.coerceIn(clampedStart + MIN_EDITABLE_DURATION_MS, nextStart)

        return cues.mapIndexed { i, cue ->
            if (i == idx) {
                cue.copy(startMs = clampedStart, endMs = clampedEnd, isUserEdited = true)
            } else {
                cue
            }
        }
    }

    fun splitCue(cues: List<CaptionCue>, cueId: String, splitAtMs: Long? = null): List<CaptionCue> {
        val idx = cues.indexOfFirst { it.cueId == cueId }
        if (idx < 0) return cues
        val target = cues[idx]
        if (target.durationMs < MIN_EDITABLE_DURATION_MS * 2) return cues

        val splitPoint = (splitAtMs ?: ((target.startMs + target.endMs) / 2L))
            .coerceIn(target.startMs + MIN_EDITABLE_DURATION_MS, target.endMs - MIN_EDITABLE_DURATION_MS)

        val words = target.text.trim().replace("\n", " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val mid = words.size / 2
        val (firstText, secondText) = if (words.size >= 2) {
            words.subList(0, mid).joinToString(" ") to words.subList(mid, words.size).joinToString(" ")
        } else {
            target.text to target.text
        }
        val firstHighlights = if (words.size >= 2) {
            target.highlightedWordIndices.filter { it in 0 until mid }
        } else {
            target.highlightedWordIndices
        }
        val secondHighlights = if (words.size >= 2) {
            target.highlightedWordIndices.filter { it >= mid }.map { it - mid }
        } else {
            target.highlightedWordIndices
        }

        val firstCue = target.copy(
            endMs = splitPoint,
            text = firstText,
            isUserEdited = true,
            wordTimings = emptyList(),
            highlightedWordIndices = firstHighlights,
        )
        val secondCue = CaptionCue(
            cueId = UUID.randomUUID().toString(),
            orderIndex = idx + 1,
            startMs = splitPoint,
            endMs = target.endMs,
            text = secondText,
            isUserEdited = true,
            highlightedWordIndices = secondHighlights,
        )

        val updated = cues.toMutableList()
        updated[idx] = firstCue
        updated.add(idx + 1, secondCue)
        return reindex(updated)
    }

    fun mergeWithNext(cues: List<CaptionCue>, cueId: String): List<CaptionCue> {
        val idx = cues.indexOfFirst { it.cueId == cueId }
        if (idx < 0 || idx >= cues.lastIndex) return cues
        val first = cues[idx]
        val second = cues[idx + 1]
        val firstWordCount = tokenizeWords(first.text).size
        val mergedText = "${first.text.trim()} ${second.text.trim()}".replace(Regex("\\s+"), " ")
        val merged = first.copy(
            endMs = second.endMs,
            text = mergedText,
            isUserEdited = true,
            wordTimings = first.wordTimings + second.wordTimings,
            highlightedWordIndices = (first.highlightedWordIndices + second.highlightedWordIndices.map { it + firstWordCount })
                .distinct()
                .sorted(),
        )
        val updated = cues.toMutableList()
        updated[idx] = merged
        updated.removeAt(idx + 1)
        return reindex(updated)
    }

    fun addCue(
        cues: List<CaptionCue>,
        atPositionMs: Long,
        videoDurationMs: Long,
        defaultText: String = "New caption",
    ): List<CaptionCue> {
        val safeDuration = videoDurationMs.coerceAtLeast(MIN_EDITABLE_DURATION_MS)
        val sorted = cues.sortedBy { it.startMs }
        val desiredStart = atPositionMs.coerceIn(0L, safeDuration - MIN_EDITABLE_DURATION_MS)

        // Find gap containing or right after desiredStart
        val candidateGap = findGapForInsertion(sorted, desiredStart, safeDuration) ?: return cues
        val (gapStart, gapEnd) = candidateGap
        val start = desiredStart.coerceIn(gapStart, gapEnd - MIN_EDITABLE_DURATION_MS)
        val end = minOf(start + DEFAULT_NEW_CUE_DURATION_MS, gapEnd)

        val newCue = CaptionCue(
            cueId = UUID.randomUUID().toString(),
            orderIndex = 0,
            startMs = start,
            endMs = end,
            text = defaultText.trim().ifEmpty { "New caption" },
            isUserEdited = true,
        )
        return reindex((sorted + newCue).sortedBy { it.startMs })
    }

    fun deleteCue(cues: List<CaptionCue>, cueId: String): List<CaptionCue> =
        reindex(cues.filterNot { it.cueId == cueId })

    fun findAndReplaceAll(
        cues: List<CaptionCue>,
        query: String,
        replacement: String,
        ignoreCase: Boolean = true,
    ): FindReplaceResult {
        if (query.isEmpty()) return FindReplaceResult(cues, 0)
        var totalReplaced = 0
        val regex = Regex(Regex.escape(query), if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        val updated = cues.map { cue ->
            val count = regex.findAll(cue.text).count()
            if (count > 0) {
                val replaced = regex.replace(cue.text, Regex.escapeReplacement(replacement)).trim()
                if (replaced.isNotEmpty()) {
                    totalReplaced += count
                    cue.copy(text = replaced, isUserEdited = true)
                } else {
                    cue
                }
            } else {
                cue
            }
        }
        return FindReplaceResult(updated, totalReplaced)
    }

    private fun findGapForInsertion(
        sorted: List<CaptionCue>,
        desiredStart: Long,
        videoDurationMs: Long,
    ): Pair<Long, Long>? {
        val gaps = mutableListOf<Pair<Long, Long>>()
        var cursor = 0L
        for (cue in sorted) {
            if (cue.startMs - cursor >= MIN_EDITABLE_DURATION_MS) {
                gaps += cursor to cue.startMs
            }
            cursor = maxOf(cursor, cue.endMs)
        }
        if (videoDurationMs - cursor >= MIN_EDITABLE_DURATION_MS) {
            gaps += cursor to videoDurationMs
        }
        if (gaps.isEmpty()) return null
        // Prefer gap containing desiredStart, else nearest gap >= desiredStart, else last gap
        return gaps.firstOrNull { desiredStart in it.first..it.second }
            ?: gaps.firstOrNull { it.first >= desiredStart }
            ?: gaps.last()
    }

    private fun reindex(cues: List<CaptionCue>): List<CaptionCue> =
        cues.mapIndexed { idx, cue -> cue.copy(orderIndex = idx) }
}
