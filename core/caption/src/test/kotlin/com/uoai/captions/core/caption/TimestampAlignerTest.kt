package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.WordToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampAlignerTest {

    @Test
    fun `segment-level alignment preserves exact immutable ASR timestamps`() {
        val raw = listOf(
            AsrSegment(0, 1_200L, 4_800L, "hello from jemma four"),
            AsrSegment(1, 5_000L, 8_400L, "offline captions work great"),
        )
        // Even if refined accidentally carries bogus timings, aligner locks strictly to raw ASR
        val refined = listOf(
            AsrSegment(0, 999L, 9_999L, "Hello from Gemma 4."),
            AsrSegment(1, 0L, 1_000L, "Offline captions work great."),
        )

        val aligned = TimestampAligner.alignSegments(raw, refined, videoDurationMs = 10_000L)
        assertEquals(1_200L, aligned[0].startMs)
        assertEquals(4_800L, aligned[0].endMs)
        assertEquals("Hello from Gemma 4.", aligned[0].text)
        assertEquals(5_000L, aligned[1].startMs)
        assertEquals(8_400L, aligned[1].endMs)
    }

    @Test
    fun `word-level alignment handles 1-to-1 substitution, 1-to-N split, and N-to-1 merge inside segment bounds`() {
        val raw = listOf(
            AsrSegment(
                id = 0,
                startMs = 1_000L,
                endMs = 4_000L,
                text = "you tube runs gemma4 locally",
                words = listOf(
                    WordToken("you", 1_000L, 1_400L),
                    WordToken("tube", 1_400L, 1_800L),
                    WordToken("runs", 1_800L, 2_200L),
                    WordToken("gemma4", 2_200L, 3_200L),
                    WordToken("locally", 3_200L, 4_000L),
                ),
            ),
        )
        // "you tube" -> "YouTube" (N:1 merge), "gemma4" -> "Gemma 4" (1:N split)
        val refined = listOf(
            AsrSegment(0, 1_000L, 4_000L, "YouTube runs Gemma 4 locally."),
        )

        val aligned = TimestampAligner.alignSegments(raw, refined, videoDurationMs = 10_000L)
        val words = aligned[0].words
        assertEquals(listOf("YouTube", "runs", "Gemma", "4", "locally."), words.map { it.text })

        // Merged token spans [1000, 1800]
        assertEquals(1_000L, words[0].startMs)
        assertEquals(1_800L, words[0].endMs)
        // Direct match preserves exact [1800, 2200]
        assertEquals(1_800L, words[1].startMs)
        assertEquals(2_200L, words[1].endMs)
        // Split tokens share [2200, 3200] proportionally without overlap
        assertEquals(2_200L, words[2].startMs)
        assertEquals(words[2].endMs, words[3].startMs)
        assertEquals(3_200L, words[3].endMs)
        // Trailing token stays inside segment end
        assertEquals(3_200L, words[4].startMs)
        assertEquals(4_000L, words[4].endMs)
    }

    @Test
    fun `global cue timeline validator detects overlaps, negative durations, and out-of-bounds`() {
        val badCues = listOf(
            CaptionCue("1", 0, -100L, 1_000L, "Bad negative start"),
            CaptionCue("2", 1, 900L, 2_000L, "Overlaps previous"),
            CaptionCue("3", 2, 2_500L, 2_500L, "Zero duration"),
            CaptionCue("4", 3, 3_000L, 12_000L, "Exceeds video duration"),
        )
        val violations = TimestampAligner.validateCueTimeline(badCues, videoDurationMs = 10_000L)
        assertTrue(violations.size >= 4)
    }
}
