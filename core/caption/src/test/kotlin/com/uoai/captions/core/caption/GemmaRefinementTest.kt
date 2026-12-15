package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.RefinementPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaRefinementTest {

    @Test
    fun `plans sliding windows respecting dynamic context window and 5-segment overlap`() {
        val segments = (0 until 40).map { i ->
            AsrSegment(
                id = i,
                startMs = i * 2_000L,
                endMs = (i + 1) * 2_000L,
                text = "This is spoken test segment number $i discussing Kubernetes and Android Media3 architecture.",
            )
        }

        val plans = GemmaPromptBuilder.planWindows(
            segments = segments,
            contextWindowTokens = 2_048,
            effectiveMaxOutputCap = 1_024,
            policy = RefinementPolicy(overlapSegmentCount = 5),
        )

        assertTrue("Expected multiple windows for tight 2K context", plans.size >= 2)
        // Every segment covered exactly once as target
        assertEquals((0 until 40).toList(), plans.flatMap { it.targetSegments }.map { it.id })
        // Second window includes up to 5 read-only preceding segments
        assertEquals(5, plans[1].contextPrefixSegments.size)
        assertEquals(
            plans[0].targetSegments.takeLast(5).map { it.id },
            plans[1].contextPrefixSegments.map { it.id },
        )
    }

    @Test
    fun `validates well-formed JSON including markdown fences and extracts entity glossary`() {
        val raw = listOf(
            AsrSegment(0, 0L, 3_000L, "today we are testing jemma four with uoai provider"),
            AsrSegment(1, 3_000L, 6_000L, "it runs locally on android without cloud upload"),
        )
        val modelOutput = """
            ```json
            [
              {"id": 0, "text": "Today we are testing Gemma 4 with UOAI Provider."},
              {"id": 1, "text": "It runs locally on Android without cloud upload."}
            ]
            ```
        """.trimIndent()

        val result = RefinementValidator.validateWindow(0, raw, modelOutput, emptyList())

        assertFalse(result.usedFallback)
        assertEquals("Today we are testing Gemma 4 with UOAI Provider.", result.segments[0].text)
        assertEquals("It runs locally on Android without cloud upload.", result.segments[1].text)
        assertTrue(result.updatedGlossary.contains("UOAI"))
        assertTrue(result.updatedGlossary.any { it.contains("Gemma") || it.contains("Android") })
    }

    @Test
    fun `falls back to raw ASR when JSON is malformed or segment IDs do not match`() {
        val raw = listOf(
            AsrSegment(0, 0L, 2_000L, "raw segment zero"),
            AsrSegment(1, 2_000L, 4_000L, "raw segment one"),
        )

        val malformed = RefinementValidator.validateWindow(0, raw, "Sure! Here is your transcript: not json", emptyList())
        assertTrue(malformed.usedFallback)
        assertEquals(raw, malformed.segments)

        val missingId = RefinementValidator.validateWindow(
            0,
            raw,
            """[{"id": 0, "text": "Refined zero."}]""",
            emptyList(),
        )
        assertTrue(missingId.usedFallback)
        assertEquals(raw, missingId.segments)

        val duplicateId = RefinementValidator.validateWindow(
            0,
            raw,
            """[{"id": 0, "text": "A"}, {"id": 0, "text": "B"}]""",
            emptyList(),
        )
        assertTrue(duplicateId.usedFallback)
        assertEquals(raw, duplicateId.segments)
    }

    @Test
    fun `enforces conservative 25 percent word-count drift threshold per segment`() {
        val raw = listOf(
            AsrSegment(0, 0L, 4_000L, "this is a ten word sentence for testing drift limits"),
            AsrSegment(1, 4_000L, 8_000L, "second segment stays completely faithful to the original spoken words"),
        )
        // Segment 0 adds 5 hallucinated words (+50% > 25% threshold) -> must revert ONLY segment 0
        // Segment 1 changes punctuation/capitalization (0% drift) -> must keep refined text
        val output = """
            [
              {"id": 0, "text": "This is a ten word sentence for testing drift limits plus extra hallucinated commentary here."},
              {"id": 1, "text": "Second segment stays completely faithful to the original spoken words."}
            ]
        """.trimIndent()

        val res = RefinementValidator.validateWindow(
            windowIndex = 0,
            originalSegments = raw,
            rawModelOutput = output,
            existingGlossary = emptyList(),
            policy = RefinementPolicy(maxWordDriftRatio = 0.25),
        )

        assertTrue(res.usedFallback)
        assertEquals(setOf(0), res.failedSegmentIds)
        assertEquals(raw[0].text, res.segments[0].text)
        assertEquals("Second segment stays completely faithful to the original spoken words.", res.segments[1].text)
    }
}
