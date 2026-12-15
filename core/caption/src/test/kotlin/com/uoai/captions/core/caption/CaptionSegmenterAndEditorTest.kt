package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.VideoAspectRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionSegmenterAndEditorTest {

    @Test
    fun `segments long utterance into 2-line orientation-aware non-overlapping cues`() {
        val longSeg = AsrSegment(
            id = 0,
            startMs = 0L,
            endMs = 14_000L,
            text = "Welcome back everyone! Today we are building an offline Android video captioning app powered by Gemma 4 and Universal Offline AI Provider.",
        )

        val landscapeCues = CaptionSegmenter.segment(listOf(longSeg), VideoAspectRatio.LANDSCAPE_16_9, 15_000L)
        val portraitCues = CaptionSegmenter.segment(listOf(longSeg), VideoAspectRatio.PORTRAIT_9_16, 15_000L)

        assertTrue("Portrait should break into at least as many cues as landscape", portraitCues.size >= landscapeCues.size)
        assertTrue(TimestampAligner.validateCueTimeline(landscapeCues, 15_000L).isEmpty())
        assertTrue(TimestampAligner.validateCueTimeline(portraitCues, 15_000L).isEmpty())

        // Every cue strictly ≤2 lines
        (landscapeCues + portraitCues).forEach { cue ->
            assertTrue("More than 2 lines: ${cue.text}", cue.text.split("\n").size <= 2)
        }
    }

    @Test
    fun `serializes valid UTF-8 SRT and VTT timestamps`() {
        val cues = listOf(
            CaptionCue("a", 0, 1_250L, 4_500L, "Hello world,\nwelcome to UOAI."),
            CaptionCue("b", 1, 3_661_005L, 3_665_999L, "नमस्ते और स्वागत है।"),
        )

        val srt = SubtitleSerializer.toSrt(cues)
        assertTrue(srt.contains("1\n00:00:01,250 --> 00:00:04,500\nHello world,\nwelcome to UOAI."))
        assertTrue(srt.contains("2\n01:01:01,005 --> 01:01:05,999\nनमस्ते और स्वागत है।"))

        val vtt = SubtitleSerializer.toVtt(cues)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.250 --> 00:00:04.500"))
        assertTrue(vtt.contains("01:01:01.005 --> 01:01:05.999"))
    }

    @Test
    fun `timeline editor enforces min 300ms duration, zero overlap, split, merge, and find-replace`() {
        val initial = listOf(
            CaptionCue("c1", 0, 0L, 2_000L, "Hello jemma four"),
            CaptionCue("c2", 1, 2_200L, 4_200L, "Testing jemma four captions"),
        )

        // Prevent blank text
        assertEquals(initial, CaptionTimelineEditor.updateCueText(initial, "c1", "   "))

        // Nudge end cannot overlap c2.startMs (2200)
        val nudged = CaptionTimelineEditor.nudgeEnd(initial, "c1", 500L, 10_000L)
        assertEquals(2_200L, nudged[0].endMs)

        // Nudge start cannot shrink duration below 300ms
        val shrunk = CaptionTimelineEditor.nudgeStart(initial, "c1", 1_900L, 10_000L)
        assertEquals(1_700L, shrunk[0].startMs)
        assertEquals(300L, shrunk[0].durationMs)

        // Split c1
        val split = CaptionTimelineEditor.splitCue(initial, "c1")
        assertEquals(3, split.size)
        assertEquals(split[0].endMs, split[1].startMs)
        assertTrue(TimestampAligner.validateCueTimeline(split, 10_000L).isEmpty())

        // Merge back
        val merged = CaptionTimelineEditor.mergeWithNext(split, split[0].cueId)
        assertEquals(2, merged.size)
        assertEquals("Hello jemma four", merged[0].text)

        // Global Find & Replace
        val replaced = CaptionTimelineEditor.findAndReplaceAll(initial, "jemma four", "Gemma 4", ignoreCase = true)
        assertEquals(2, replaced.replacementsCount)
        assertEquals("Hello Gemma 4", replaced.cues[0].text)
        assertEquals("Testing Gemma 4 captions", replaced.cues[1].text)

        // Fast binary search seek lookup
        assertEquals(0, CaptionTimelineEditor.findActiveCueIndex(initial, 1_500L))
        assertEquals(-1, CaptionTimelineEditor.findActiveCueIndex(initial, 2_100L))
        assertEquals(1, CaptionTimelineEditor.findActiveCueIndex(initial, 2_200L))
    }

    @Test
    fun `detects two-line overflow accurately for portrait vs landscape`() {
        val text = "This caption line is comfortably under eighty characters for widescreen display"
        assertFalse(CaptionSegmenter.exceedsTwoLineLimit(text, VideoAspectRatio.LANDSCAPE_16_9))
        assertTrue(CaptionSegmenter.exceedsTwoLineLimit(text, VideoAspectRatio.PORTRAIT_9_16))
    }
}
