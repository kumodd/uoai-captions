package com.uoai.captions.core.media

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin WAV RIFF header builder & streaming PCM 16-bit downmix/resample utilities.
 * Operates strictly on bounded buffers to maintain ≤256 MB heap budgets.
 */
object WavHeaderUtils {

    const val WAV_HEADER_SIZE = 44

    fun createHeader(
        pcmDataSizeBytes: Long,
        sampleRateHz: Int = 16_000,
        channels: Int = 1,
        bitsPerSample: Int = 16,
    ): ByteArray {
        val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val clampedDataSize = pcmDataSizeBytes.coerceIn(0L, 0x7FFF_FF00L).toInt()
        val chunkSize = 36 + clampedDataSize

        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(chunkSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // PCM fmt chunk size
        buffer.putShort(1) // PCM format tag
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRateHz)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(bitsPerSample.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(clampedDataSize)
        return buffer.array()
    }

    fun patchHeaderInPlace(
        file: java.io.File,
        pcmDataSizeBytes: Long,
        sampleRateHz: Int = 16_000,
        channels: Int = 1,
        bitsPerSample: Int = 16,
    ) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            raf.write(createHeader(pcmDataSizeBytes, sampleRateHz, channels, bitsPerSample))
        }
    }

    /**
     * Reusable primitive buffers for streaming PCM downmix/resampling with zero per-frame allocations.
     */
    class PcmResampleScratch(initialSamples: Int = 8_192) {
        var mono = ShortArray(initialSamples)
        var output = ByteArray(initialSamples * 2)

        fun ensureMonoCapacity(needed: Int) {
            if (mono.size < needed) {
                mono = ShortArray(maxOf(needed, mono.size * 2))
            }
        }

        fun ensureOutputBytes(needed: Int) {
            if (output.size < needed) {
                output = ByteArray(maxOf(needed, output.size * 2))
            }
        }
    }

    /**
     * Converts interleaved 16-bit signed LE PCM with [sourceChannels] and [sourceSampleRate]
     * into mono 16-bit signed LE PCM at [targetSampleRate] using linear interpolation.
     */
    fun downmixAndResamplePcm16(
        inputBytes: ByteArray,
        length: Int,
        sourceSampleRate: Int,
        sourceChannels: Int,
        targetSampleRate: Int = 16_000,
    ): ByteArray {
        val scratch = PcmResampleScratch()
        val outLen = downmixAndResampleInto(
            inputBytes = inputBytes,
            length = length,
            sourceSampleRate = sourceSampleRate,
            sourceChannels = sourceChannels,
            targetSampleRate = targetSampleRate,
            scratch = scratch,
        )
        return if (outLen <= 0) ByteArray(0) else scratch.output.copyOf(outLen)
    }

    /**
     * Zero-allocation hot path writing resampled 16-bit signed LE mono PCM into [scratch.output]
     * using 16.16 fixed-point linear interpolation. Returns valid byte count in [scratch.output].
     */
    fun downmixAndResampleInto(
        inputBytes: ByteArray,
        length: Int,
        sourceSampleRate: Int,
        sourceChannels: Int,
        targetSampleRate: Int = 16_000,
        scratch: PcmResampleScratch,
    ): Int {
        val channels = sourceChannels.coerceAtLeast(1)
        val bytesPerFrame = channels * 2
        val frameCount = length / bytesPerFrame
        if (frameCount <= 0) return 0

        if (sourceSampleRate == targetSampleRate || sourceSampleRate <= 0) {
            val outBytesNeeded = frameCount * 2
            scratch.ensureOutputBytes(outBytesNeeded)
            val out = scratch.output
            var inPos = 0
            var outPos = 0
            if (channels == 1) {
                System.arraycopy(inputBytes, 0, out, 0, outBytesNeeded)
                return outBytesNeeded
            }
            for (i in 0 until frameCount) {
                var sum = 0
                for (ch in 0 until channels) {
                    val lo = inputBytes[inPos].toInt() and 0xFF
                    val hi = inputBytes[inPos + 1].toInt()
                    sum += ((hi shl 8) or lo).toShort().toInt()
                    inPos += 2
                }
                val avg = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[outPos] = (avg and 0xFF).toByte()
                out[outPos + 1] = ((avg shr 8) and 0xFF).toByte()
                outPos += 2
            }
            return outBytesNeeded
        }

        scratch.ensureMonoCapacity(frameCount)
        val mono = scratch.mono
        var inPos = 0
        if (channels == 1) {
            for (i in 0 until frameCount) {
                val lo = inputBytes[inPos].toInt() and 0xFF
                val hi = inputBytes[inPos + 1].toInt()
                mono[i] = ((hi shl 8) or lo).toShort()
                inPos += 2
            }
        } else {
            for (i in 0 until frameCount) {
                var sum = 0
                for (ch in 0 until channels) {
                    val lo = inputBytes[inPos].toInt() and 0xFF
                    val hi = inputBytes[inPos + 1].toInt()
                    sum += ((hi shl 8) or lo).toShort().toInt()
                    inPos += 2
                }
                mono[i] = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        val stepFixed = ((sourceSampleRate.toLong() shl 16) / targetSampleRate.toLong().coerceAtLeast(1L)).coerceAtLeast(1L)
        val outSamples = (((frameCount.toLong() shl 16) / stepFixed).toInt()).coerceAtLeast(1)
        val outBytesNeeded = outSamples * 2
        scratch.ensureOutputBytes(outBytesNeeded)
        val out = scratch.output

        var srcPosFixed = 0L
        var outPos = 0
        val lastFrameIdx = frameCount - 1
        for (i in 0 until outSamples) {
            val idx0 = (srcPosFixed ushr 16).toInt().coerceIn(0, lastFrameIdx)
            val idx1 = if (idx0 < lastFrameIdx) idx0 + 1 else lastFrameIdx
            val frac = (srcPosFixed and 0xFFFFL).toInt()
            val s0 = mono[idx0].toInt()
            val s1 = mono[idx1].toInt()
            val interpolated = s0 + (((s1 - s0) * frac) shr 16)
            val clamped = interpolated.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[outPos] = (clamped and 0xFF).toByte()
            out[outPos + 1] = ((clamped shr 8) and 0xFF).toByte()
            outPos += 2
            srcPosFixed += stepFixed
        }
        return outBytesNeeded
    }

    /** Computes normalized RMS amplitude in [0.0, 1.0] for 16-bit signed LE mono PCM bytes. */
    fun computeRmsNormalized(pcmBytes: ByteArray, offset: Int, length: Int): Double {
        val samples = length / 2
        if (samples <= 0) return 0.0
        var sumSq = 0.0
        var i = offset
        val end = offset + samples * 2
        while (i < end) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        return kotlin.math.sqrt(sumSq / samples)
    }
}
