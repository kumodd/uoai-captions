package com.uoai.captions.core.media

import com.uoai.captions.core.model.AudioFormatSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.sin

class WavAndAudioChunkerTest {

    @Test
    fun `downmixes stereo 32kHz PCM to mono 16kHz and computes accurate RMS`() {
        val srcRate = 32_000
        val frames = 3_200 // 100 ms
        val stereo = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (sin(2.0 * Math.PI * 440.0 * i / srcRate) * 16_000.0).toInt().toShort()
            stereo.putShort(s)
            stereo.putShort(s)
        }
        val mono16k = WavHeaderUtils.downmixAndResamplePcm16(
            inputBytes = stereo.array(),
            length = stereo.array().size,
            sourceSampleRate = srcRate,
            sourceChannels = 2,
            targetSampleRate = 16_000,
        )
        // 100ms at 16kHz 16-bit mono = 1600 samples = 3200 bytes
        assertEquals(3_200, mono16k.size)
        val rms = WavHeaderUtils.computeRmsNormalized(mono16k, 0, mono16k.size)
        assertTrue("Expected audible sine wave RMS > 0.25, got $rms", rms > 0.25)

        val silent = ByteArray(1600)
        assertEquals(0.0, WavHeaderUtils.computeRmsNormalized(silent, 0, silent.size), 0.0001)
    }

    @Test
    fun `reusable fixed-point resampler downmixes stereo 48kHz to mono 16kHz across repeated chunks`() {
        val srcRate = 48_000
        val frames = 2_400 // 50 ms
        val stereo = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (sin(2.0 * Math.PI * 330.0 * i / srcRate) * 18_000.0).toInt().toShort()
            stereo.putShort(s)
            stereo.putShort(s)
        }
        val input = stereo.array()
        val scratch = WavHeaderUtils.PcmResampleScratch(initialSamples = 512)
        repeat(3) {
            val writtenBytes = WavHeaderUtils.downmixAndResampleInto(
                inputBytes = input,
                length = input.size,
                sourceSampleRate = srcRate,
                sourceChannels = 2,
                targetSampleRate = 16_000,
                scratch = scratch,
            )
            // 50 ms at 16 kHz mono 16-bit = 800 samples = 1600 bytes
            assertEquals(1_600, writtenBytes)
            val rms = WavHeaderUtils.computeRmsNormalized(scratch.output, 0, writtenBytes)
            assertTrue("Expected audible RMS > 0.3, got $rms", rms > 0.3)
        }
    }

    @Test
    fun `chunks long WAV sequentially respecting payload limits and prefers VAD silence boundary`() {
        val tmpDir = Files.createTempDirectory("chunker_test").toFile()
        try {
            val sourceWav = File(tmpDir, "source.wav")
            val spec = AudioFormatSpec(
                sampleRateHz = 16_000,
                channels = 1,
                bitDepth = 16,
                targetChunkDurationSec = 10,
                maxPayloadBytes = 400_000L, // ~12.5 s max
                overlapMs = 1_000L,
                vadSilenceThresholdRms = 0.02,
                vadMinSilenceMs = 400L,
            )

            // Build 22 seconds of speech tone with a 1-second silence gap between 8.5s and 9.5s
            val totalSeconds = 22
            val totalSamples = totalSeconds * 16_000
            val pcm = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until totalSamples) {
                val sec = i / 16_000.0
                val sample: Short = if (sec in 8.5..9.5) {
                    0
                } else {
                    (sin(2.0 * Math.PI * 300.0 * sec) * 14_000.0).toInt().toShort()
                }
                pcm.putShort(sample)
            }
            val pcmBytes = pcm.array()
            FileOutputStream(sourceWav).use { fos ->
                fos.write(WavHeaderUtils.createHeader(pcmBytes.size.toLong(), 16_000, 1, 16))
                fos.write(pcmBytes)
            }

            val outDir = File(tmpDir, "chunks")
            val chunker = AudioChunker()
            val descriptors = chunker.chunkWavFile(
                sourceWav = sourceWav,
                outputDir = outDir,
                spec = spec,
                providerMaxUploadBytes = 2_097_152L,
            )

            assertTrue("Expected >= 3 chunks for 22s with 10s cap", descriptors.size >= 3)
            // First chunk should split inside the [8500ms, 9500ms] silence window!
            assertTrue(
                "Expected VAD split near 8.5-9.5s, got ${descriptors[0].durationMs}ms",
                descriptors[0].durationMs in 8_400L..9_600L,
            )
            // All chunks have valid WAV headers, positive size <= maxPayloadBytes, monotonic offsets
            descriptors.forEachIndexed { idx, d ->
                val f = File(d.filePath)
                assertTrue(f.exists())
                assertTrue("Chunk $idx exceeds payload limit", d.byteSize <= spec.maxPayloadBytes)
                assertEquals("RIFF", String(f.readBytes().copyOfRange(0, 4), Charsets.US_ASCII))
                if (idx > 0) {
                    assertTrue(d.offsetMs > descriptors[idx - 1].offsetMs)
                    assertEquals(spec.overlapMs, d.overlapPrefixMs)
                }
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
