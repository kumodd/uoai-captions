package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionCue
import java.util.Locale

/**
 * Standards-compliant UTF-8 SRT and WebVTT serializer (BRD §19.2 / System Design §7).
 * Validates ordering, positive duration, and zero overlap before exporting.
 */
object SubtitleSerializer {

    fun toSrt(cues: List<CaptionCue>, videoDurationMs: Long = Long.MAX_VALUE): String {
        val sanitized = sanitizeForExport(cues, videoDurationMs)
        return buildString {
            sanitized.forEachIndexed { idx, cue ->
                appendLine(idx + 1)
                append(formatSrtTimestamp(cue.startMs))
                append(" --> ")
                appendLine(formatSrtTimestamp(cue.endMs))
                appendLine(cue.text.trim())
                appendLine()
            }
        }
    }

    fun toVtt(cues: List<CaptionCue>, videoDurationMs: Long = Long.MAX_VALUE): String {
        val sanitized = sanitizeForExport(cues, videoDurationMs)
        return buildString {
            appendLine("WEBVTT")
            appendLine()
            sanitized.forEachIndexed { idx, cue ->
                appendLine(idx + 1)
                append(formatVttTimestamp(cue.startMs))
                append(" --> ")
                appendLine(formatVttTimestamp(cue.endMs))
                appendLine(cue.text.trim())
                appendLine()
            }
        }
    }

    fun formatSrtTimestamp(ms: Long): String = formatTimestamp(ms, ',')

    fun formatVttTimestamp(ms: Long): String = formatTimestamp(ms, '.')

    fun formatShortTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val tenths = (clamped % 1000L) / 100L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d.%d", hours, minutes, seconds, tenths)
        } else {
            String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
        }
    }

    private fun formatTimestamp(ms: Long, millisSeparator: Char): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, millisSeparator, millis)
    }

    internal fun sanitizeForExport(cues: List<CaptionCue>, videoDurationMs: Long): List<CaptionCue> {
        val ordered = cues.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        val result = mutableListOf<CaptionCue>()
        var lastEnd = 0L
        for (cue in ordered) {
            val start = cue.startMs.coerceAtLeast(lastEnd)
            val cappedEnd = if (videoDurationMs != Long.MAX_VALUE) {
                cue.endMs.coerceAtMost(videoDurationMs)
            } else {
                cue.endMs
            }
            if (cappedEnd <= start) continue
            result += cue.copy(orderIndex = result.size, startMs = start, endMs = cappedEnd)
            lastEnd = cappedEnd
        }
        return result
    }
}
