package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionFontFamily
import com.uoai.captions.core.model.CaptionHorizontalAlign
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.CaptionTemplate
import com.uoai.captions.core.model.CaptionVerticalPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTemplatesAndHighlightsTest {

    @Test
    fun `caption templates map cleanly via fromId and preserve layout alignment`() {
        assertEquals(10, CaptionTemplate.entries.size)
        assertEquals(CaptionTemplate.CLASSIC_STUDIO, CaptionTemplate.fromId(null))
        assertEquals(CaptionTemplate.CLASSIC_STUDIO, CaptionTemplate.fromId("UNKNOWN_TEMPLATE"))
        assertEquals(CaptionFontFamily.INTER, CaptionFontFamily.fromStored(null))
        assertEquals(CaptionFontFamily.SANS_BOLD, CaptionFontFamily.fromStored("SANS_BOLD"))
        assertEquals(CaptionFontFamily.MONTSERRAT, CaptionFontFamily.fromStored("MONTSERRAT"))
        assertTrue(CaptionFontFamily.creatorShowcase.contains(CaptionFontFamily.BEBAS_NEUE))
        assertTrue(CaptionFontFamily.creatorShowcase.contains(CaptionFontFamily.ANTON))
        assertTrue(CaptionFontFamily.creatorShowcase.contains(CaptionFontFamily.PLAYFAIR_DISPLAY))

        val base = CaptionStyle(
            verticalPosition = CaptionVerticalPosition.TOP,
            horizontalAlign = CaptionHorizontalAlign.LEFT,
            showSocialSafeZones = true,
        )

        CaptionTemplate.entries.forEach { template ->
            assertEquals(template, CaptionTemplate.fromId(template.name))
            val applied = template.applyToStyle(base)
            assertEquals(template.name, applied.templateId)
            assertEquals(CaptionVerticalPosition.TOP, applied.verticalPosition)
            assertEquals(CaptionHorizontalAlign.LEFT, applied.horizontalAlign)
            assertTrue(applied.showSocialSafeZones)
            assertTrue(applied.highlightScale >= 1.0f)
        }
    }

    @Test
    fun `toggleHighlightWord and clearHighlightedWords handle bounds cleanly`() {
        val initial = listOf(
            CaptionCue("c1", 0, 0L, 2_000L, "Build offline Android captions fast"),
        )

        assertEquals(listOf("Build", "offline", "Android", "captions", "fast"), CaptionTimelineEditor.tokenizeWords(initial[0].text))

        val step1 = CaptionTimelineEditor.toggleHighlightWord(initial, "c1", 2)
        val step2 = CaptionTimelineEditor.toggleHighlightWord(step1, "c1", 0)
        assertEquals(listOf(0, 2), step2[0].highlightedWordIndices)

        // Toggle off index 0
        val step3 = CaptionTimelineEditor.toggleHighlightWord(step2, "c1", 0)
        assertEquals(listOf(2), step3[0].highlightedWordIndices)

        // Out-of-bounds index is ignored
        val step4 = CaptionTimelineEditor.toggleHighlightWord(step3, "c1", 99)
        assertEquals(listOf(2), step4[0].highlightedWordIndices)

        // Clear removes all highlights
        val cleared = CaptionTimelineEditor.clearHighlightedWords(step3, "c1")
        assertTrue(cleared[0].highlightedWordIndices.isEmpty())
    }

    @Test
    fun `autoHighlightKeywords picks acronyms numbers and proper nouns up to three`() {
        val cues = listOf(
            CaptionCue("c1", 0, 0L, 3_000L, "we run UOAI with 4K Gemma exports"),
            CaptionCue("c2", 1, 3_000L, 5_000L, "plain lowercase words supercalifragilistic"),
        )

        val auto1 = CaptionTimelineEditor.autoHighlightKeywords(cues, "c1")
        // Indices: 2="UOAI", 4="4K", 5="Gemma"
        assertEquals(listOf(2, 4, 5), auto1[0].highlightedWordIndices)

        // Falls back to longest word >= 4 chars when no digits/acronyms/proper nouns exist
        val auto2 = CaptionTimelineEditor.autoHighlightKeywords(auto1, "c2")
        assertEquals(listOf(3), auto2[1].highlightedWordIndices)
    }

    @Test
    fun `highlightWordAcrossAllCues matches case-insensitively ignoring punctuation`() {
        val cues = listOf(
            CaptionCue("c1", 0, 0L, 2_000L, "Offline AI, truly private."),
            CaptionCue("c2", 1, 2_000L, 4_000L, "Keep offline models ready!"),
        )

        val updated = CaptionTimelineEditor.highlightWordAcrossAllCues(cues, "offline,")
        assertEquals(listOf(0), updated[0].highlightedWordIndices)
        assertEquals(listOf(1), updated[1].highlightedWordIndices)

        // Re-applying same word does not create duplicate indices
        val idempotent = CaptionTimelineEditor.highlightWordAcrossAllCues(updated, "OFFLINE")
        assertEquals(listOf(0), idempotent[0].highlightedWordIndices)
        assertEquals(listOf(1), idempotent[1].highlightedWordIndices)
    }

    @Test
    fun `updateCueText splitCue and mergeWithNext preserve highlighted words`() {
        val initial = listOf(
            CaptionCue(
                cueId = "c1",
                orderIndex = 0,
                startMs = 0L,
                endMs = 4_000L,
                text = "fast offline video captions",
                highlightedWordIndices = listOf(1, 3), // "offline", "captions"
            ),
        )

        // Editing text shifts highlighted word positions cleanly
        val edited = CaptionTimelineEditor.updateCueText(initial, "c1", "super fast offline video captions")
        assertEquals(listOf(2, 4), edited[0].highlightedWordIndices)

        // Split divides indices around midpoint (5 tokens -> mid=2: indices 0..1 go left, 2..4 go right - 2)
        val split = CaptionTimelineEditor.splitCue(edited, "c1")
        assertEquals(2, split.size)
        assertEquals("super fast", split[0].text)
        assertTrue(split[0].highlightedWordIndices.isEmpty())
        assertEquals("offline video captions", split[1].text)
        assertEquals(listOf(0, 2), split[1].highlightedWordIndices)

        // Merge shifts second cue highlights back by first cue word count
        val merged = CaptionTimelineEditor.mergeWithNext(split, split[0].cueId)
        assertEquals(1, merged.size)
        assertEquals("super fast offline video captions", merged[0].text)
        assertEquals(listOf(2, 4), merged[0].highlightedWordIndices)
    }

    @Test
    fun `buildStyledSequence returns original text when empty and handles highlights safely`() {
        val style = CaptionTemplate.CREATOR_VIRAL.applyToStyle(CaptionStyle())
        val plain = CaptionFrameRenderer.buildStyledSequence(
            text = "Hello, world!",
            highlightedWordIndices = emptySet(),
            style = style,
            includeForegroundColor = true,
        )
        assertEquals("Hello, world!", plain)

        val styledFill = CaptionFrameRenderer.buildStyledSequence(
            text = "Hello, world!",
            highlightedWordIndices = setOf(1, 99),
            style = style,
            includeForegroundColor = true,
        )
        assertNotNull(styledFill)

        val styledStroke = CaptionFrameRenderer.buildStyledSequence(
            text = "Hello, world!",
            highlightedWordIndices = setOf(0, 1),
            style = style,
            includeForegroundColor = false,
        )
        assertNotNull(styledStroke)
    }
}
