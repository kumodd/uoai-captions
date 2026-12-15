package com.uoai.captions.core.caption

import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.model.VideoAspectRatio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.fail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTranslatorEngineTest {

    @Test
    fun `planWindows respects tight context windows across many cues`() {
        val cues = (0 until 30).map { i ->
            CaptionCue(
                cueId = "c$i",
                orderIndex = i,
                startMs = i * 2_000L,
                endMs = (i + 1) * 2_000L,
                text = "Sample English subtitle sentence number $i with extra words for token budgeting.",
            )
        }
        val plans = CaptionTranslatorEngine.planWindows(
            cues = cues,
            contextWindowTokens = 2_048,
            effectiveMaxOutputCap = 512,
        )
        assertTrue("Should split across multiple context windows", plans.size >= 2)
        assertEquals(cues.size, plans.sumOf { it.cues.size })
    }

    @Test
    fun `translateAll replaces text cleanly wraps two lines and falls back on missing ids`() = runTest {
        val input = listOf(
            CaptionCue("c1", 0, 0L, 2_500L, "Download UOAI locally today", highlightedWordIndices = listOf(1)),
            CaptionCue("c2", 1, 2_500L, 5_000L, "Privacy comes first always"),
        )

        val outcome = CaptionTranslatorEngine.translateAll(
            cues = input,
            targetLanguage = TranslationLanguage.SPANISH,
            mode = TranslationMode.REPLACE,
            aspectRatio = VideoAspectRatio.PORTRAIT_9_16,
            contextWindowTokens = 4_096,
            effectiveMaxOutputCap = 2_048,
        ) { _, _, _, _, _ ->
            // Simulate fenced JSON where cue id 1 is missing (should fallback to original for cue 1)
            """```json
            [{"id": 0, "text": "Descarga UOAI en tu teléfono hoy mismo"}]
            ```"""
        }

        assertEquals(2, outcome.cues.size)
        assertEquals(1, outcome.translatedCount)
        assertEquals(1, outcome.fallbackCount)
        assertNotNull(outcome.warning)
        assertTrue(outcome.cues[0].text.contains("UOAI"))
        assertTrue(outcome.cues[0].text.split("\n").size <= 2)
        // Shared proper noun "UOAI" keeps highlight on index 1
        assertEquals(listOf(1), outcome.cues[0].highlightedWordIndices)
        // Missing id 1 preserved original cue safely
        assertEquals("Privacy comes first always", outcome.cues[1].text)
    }

    @Test
    fun `translateAll bilingual stacked mode preserves original line and highlights`() = runTest {
        val input = listOf(
            CaptionCue("c1", 0, 0L, 3_000L, "Offline\nprivacy", highlightedWordIndices = listOf(1)),
        )

        val outcome = CaptionTranslatorEngine.translateAll(
            cues = input,
            targetLanguage = TranslationLanguage.HINDI,
            mode = TranslationMode.BILINGUAL_STACKED,
            aspectRatio = VideoAspectRatio.LANDSCAPE_16_9,
            contextWindowTokens = 4_096,
            effectiveMaxOutputCap = 2_048,
        ) { _, _, _, _, _ ->
            """[{"id": 0, "text": "ऑफ़लाइन गोपनीयता"}]"""
        }

        assertNull(outcome.warning)
        assertEquals(1, outcome.translatedCount)
        assertEquals("Offline privacy\nऑफ़लाइन गोपनीयता", outcome.cues[0].text)
        assertEquals(listOf(1), outcome.cues[0].highlightedWordIndices)
    }

    @Test
    fun `planWindows caps batch size at 8 cues even on 32K context so Gemma 4 updates incrementally`() {
        val cues = (0 until 29).map { i ->
            CaptionCue(
                cueId = "c$i",
                orderIndex = i,
                startMs = i * 2_000L,
                endMs = (i + 1) * 2_000L,
                text = "Short line $i",
            )
        }
        val plans = CaptionTranslatorEngine.planWindows(
            cues = cues,
            contextWindowTokens = 32_768,
            effectiveMaxOutputCap = 2_048,
        )
        assertEquals(4, plans.size)
        assertEquals(listOf(8, 8, 8, 5), plans.map { it.cues.size })
        assertTrue(plans.all { it.maxOutputTokens <= CaptionTranslatorEngine.MAX_OUTPUT_TOKENS_PER_WINDOW })
    }

    @Test
    fun `translateAll propagates cancellation and provider failures instead of silently skipping`() = runTest {
        val input = listOf(CaptionCue("c1", 0, 0L, 2_000L, "Hello world"))
        try {
            CaptionTranslatorEngine.translateAll(
                cues = input,
                targetLanguage = TranslationLanguage.SPANISH,
                mode = TranslationMode.REPLACE,
                aspectRatio = VideoAspectRatio.LANDSCAPE_16_9,
                contextWindowTokens = 4_096,
                effectiveMaxOutputCap = 1_024,
            ) { _, _, _, _, _ ->
                throw CancellationException("Stopped by user")
            }
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // expected
        }

        try {
            CaptionTranslatorEngine.translateAll(
                cues = input,
                targetLanguage = TranslationLanguage.SPANISH,
                mode = TranslationMode.REPLACE,
                aspectRatio = VideoAspectRatio.LANDSCAPE_16_9,
                contextWindowTokens = 4_096,
                effectiveMaxOutputCap = 1_024,
            ) { _, _, _, _, _ ->
                throw IllegalStateException("Gemma 4 timed out")
            }
            fail("Expected provider error to propagate")
        } catch (e: IllegalStateException) {
            assertEquals("Gemma 4 timed out", e.message)
        }
    }
}
