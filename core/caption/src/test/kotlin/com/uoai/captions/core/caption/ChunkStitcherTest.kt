package com.uoai.captions.core.caption

import com.uoai.captions.core.model.AsrSegment
import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.RawAsrChunkResult
import com.uoai.captions.core.model.WordToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkStitcherTest {

    @Test
    fun `offsets chunk timestamps monotonically and deduplicates overlap words`() {
        val chunk0 = ChunkTranscriptionPair(
            chunk = AudioChunkDescriptor(
                chunkIndex = 0,
                filePath = "chunk_0.wav",
                offsetMs = 0L,
                durationMs = 50_000L,
                overlapPrefixMs = 0L,
            ),
            result = RawAsrChunkResult(
                text = "Welcome to Universal Offline AI Provider",
                segments = listOf(
                    AsrSegment(0, 1_000L, 48_500L, "Welcome to Universal Offline AI"),
                    AsrSegment(1, 48_600L, 49_900L, "running locally on device"),
                ),
            ),
        )
        val chunk1 = ChunkTranscriptionPair(
            chunk = AudioChunkDescriptor(
                chunkIndex = 1,
                filePath = "chunk_1.wav",
                offsetMs = 48_800L,
                durationMs = 45_000L,
                overlapPrefixMs = 1_200L,
            ),
            result = RawAsrChunkResult(
                text = "locally on device with Gemma four",
                segments = listOf(
                    // Midpoint at 200ms < overlapCutoff (600ms) -> dropped
                    AsrSegment(0, 50L, 350L, "running"),
                    // Starts inside overlap and repeats "locally on device"
                    AsrSegment(1, 400L, 4_200L, "locally on device with Gemma four"),
                    AsrSegment(2, 4_500L, 12_000L, "for fast private captions"),
                ),
            ),
        )

        val stitched = ChunkStitcher.stitch(listOf(chunk1, chunk0), videoDurationMs = 95_000L)

        assertEquals(4, stitched.size)
        assertEquals("Welcome to Universal Offline AI", stitched[0].text)
        assertEquals("running locally on device", stitched[1].text)
        assertEquals("with Gemma four", stitched[2].text)
        assertEquals("for fast private captions", stitched[3].text)

        // Verify strict monotonic non-overlapping bounds within videoDurationMs
        for (i in stitched.indices) {
            assertEquals(i, stitched[i].id)
            assertTrue(stitched[i].startMs < stitched[i].endMs)
            assertTrue(stitched[i].endMs <= 95_000L)
            if (i > 0) {
                assertTrue("Overlap at $i", stitched[i - 1].endMs <= stitched[i].startMs)
            }
        }
    }

    @Test
    fun `clamps final timestamps to videoDurationMs and offsets word timings`() {
        val pair = ChunkTranscriptionPair(
            chunk = AudioChunkDescriptor(0, "c0.wav", offsetMs = 10_000L, durationMs = 5_000L),
            result = RawAsrChunkResult(
                segments = listOf(
                    AsrSegment(
                        id = 0,
                        startMs = 500L,
                        endMs = 6_000L, // exceeds videoDurationMs of 14_000
                        text = "Hello world",
                        words = listOf(
                            WordToken("Hello", 500L, 2_000L),
                            WordToken("world", 2_100L, 6_000L),
                        ),
                    ),
                ),
            ),
        )

        val stitched = ChunkStitcher.stitch(listOf(pair), videoDurationMs = 14_000L)
        assertEquals(1, stitched.size)
        assertEquals(10_500L, stitched[0].startMs)
        assertEquals(14_000L, stitched[0].endMs)
        assertEquals(10_500L, stitched[0].words[0].startMs)
        assertEquals(14_000L, stitched[0].words[1].endMs)
    }
}
