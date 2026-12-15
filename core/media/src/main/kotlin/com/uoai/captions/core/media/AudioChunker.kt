package com.uoai.captions.core.media

import com.uoai.captions.core.model.AudioChunkDescriptor
import com.uoai.captions.core.model.AudioFormatSpec
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Payload-safe sequential WAV audio chunker with energy-based VAD silence boundary detection
 * and deterministic overlap fallback (BRD §11 / System Design §4 Stage 2).
 * Streams via bounded RandomAccessFile windows (64 KB buffers) — never loads entire WAV in heap.
 */
@Singleton
class AudioChunker @Inject constructor() {

    fun chunkWavFile(
        sourceWav: File,
        outputDir: File,
        spec: AudioFormatSpec = AudioFormatSpec(),
        providerMaxUploadBytes: Long = spec.maxPayloadBytes,
        providerMaxDurationSec: Int = 600,
    ): List<AudioChunkDescriptor> {
        require(sourceWav.exists() && sourceWav.length() > WavHeaderUtils.WAV_HEADER_SIZE) {
            "Invalid WAV file for chunking: ${sourceWav.absolutePath}"
        }
        outputDir.mkdirs()

        val bytesPerSecond = spec.bytesPerSecond.toLong().coerceAtLeast(1L)
        val totalPcmBytes = (sourceWav.length() - WavHeaderUtils.WAV_HEADER_SIZE).coerceAtLeast(0L)
        val totalDurationMs = (totalPcmBytes * 1000L) / bytesPerSecond
        val maxChunkMs = spec.maxChunkDurationMs(providerMaxUploadBytes, providerMaxDurationSec)
        val maxChunkPcmBytes = alignToFrame((maxChunkMs * bytesPerSecond) / 1000L, spec.channels * (spec.bitDepth / 8))
        val overlapMs = spec.overlapMs.coerceIn(0L, maxChunkMs / 4L)
        val overlapBytes = alignToFrame((overlapMs * bytesPerSecond) / 1000L, spec.channels * (spec.bitDepth / 8))

        // Fast-path: single chunk if audio fits cleanly within one chunk window
        if (totalPcmBytes <= maxChunkPcmBytes) {
            val singleFile = File(outputDir, "chunk_0000.wav")
            copyWavSlice(sourceWav, singleFile, 0L, totalPcmBytes, spec)
            return listOf(
                AudioChunkDescriptor(
                    chunkIndex = 0,
                    filePath = singleFile.absolutePath,
                    offsetMs = 0L,
                    durationMs = totalDurationMs.coerceAtLeast(1L),
                    overlapPrefixMs = 0L,
                    byteSize = singleFile.length(),
                ),
            )
        }

        val chunks = mutableListOf<AudioChunkDescriptor>()
        RandomAccessFile(sourceWav, "r").use { raf ->
            var cursorByte = 0L
            var chunkIndex = 0

            while (cursorByte < totalPcmBytes) {
                val isFirst = chunkIndex == 0
                val chunkStartByte = if (isFirst) 0L else (cursorByte - overlapBytes).coerceAtLeast(0L)
                val overlapPrefixBytes = cursorByte - chunkStartByte
                val maxEndByte = minOf(chunkStartByte + maxChunkPcmBytes, totalPcmBytes)

                val chosenEndByte = if (maxEndByte >= totalPcmBytes) {
                    totalPcmBytes
                } else {
                    // Search the final 25% of this chunk for a quiet VAD silence window
                    val searchStart = alignToFrame(
                        chunkStartByte + ((maxEndByte - chunkStartByte) * 3L) / 4L,
                        spec.channels * (spec.bitDepth / 8),
                    )
                    findSilenceSplitPoint(
                        raf = raf,
                        pcmStartByte = searchStart,
                        pcmEndByte = maxEndByte,
                        spec = spec,
                    ) ?: maxEndByte
                }

                val sliceLength = alignToFrame(chosenEndByte - chunkStartByte, spec.channels * (spec.bitDepth / 8))
                    .coerceAtLeast(2L)
                val outFile = File(outputDir, "chunk_%04d.wav".format(chunkIndex))
                copyWavSlice(sourceWav, outFile, chunkStartByte, sliceLength, spec)

                val offsetMs = (chunkStartByte * 1000L) / bytesPerSecond
                val durationMs = (sliceLength * 1000L) / bytesPerSecond
                val actualOverlapPrefixMs = (overlapPrefixBytes * 1000L) / bytesPerSecond

                chunks += AudioChunkDescriptor(
                    chunkIndex = chunkIndex,
                    filePath = outFile.absolutePath,
                    offsetMs = offsetMs,
                    durationMs = durationMs.coerceAtLeast(1L),
                    overlapPrefixMs = actualOverlapPrefixMs,
                    byteSize = outFile.length(),
                )

                if (chunkStartByte + sliceLength >= totalPcmBytes) break
                // Always make forward progress
                cursorByte = maxOf(chunkStartByte + sliceLength, cursorByte + bytesPerSecond)
                chunkIndex++
            }
        }
        return chunks
    }

    /**
     * Scans PCM bytes in [pcmStartByte, pcmEndByte] using 50 ms energy frames to locate
     * the midpoint of the longest quiet VAD region (RMS < threshold for >= vadMinSilenceMs).
     */
    private fun findSilenceSplitPoint(
        raf: RandomAccessFile,
        pcmStartByte: Long,
        pcmEndByte: Long,
        spec: AudioFormatSpec,
    ): Long? {
        val frameAlign = spec.channels * (spec.bitDepth / 8)
        val windowMs = 50L
        val windowBytes = alignToFrame((spec.bytesPerSecond.toLong() * windowMs) / 1000L, frameAlign).toInt().coerceAtLeast(64)
        val minSilentWindows = ((spec.vadMinSilenceMs + windowMs - 1L) / windowMs).toInt().coerceAtLeast(2)
        val buf = ByteArray(windowBytes)

        var pos = pcmStartByte
        var currentRunStart = -1L
        var currentRunCount = 0
        var bestMidByte: Long? = null
        var bestRunCount = 0

        while (pos + windowBytes <= pcmEndByte) {
            raf.seek(WavHeaderUtils.WAV_HEADER_SIZE + pos)
            val read = raf.read(buf, 0, windowBytes)
            if (read < windowBytes) break
            val rms = WavHeaderUtils.computeRmsNormalized(buf, 0, read)
            if (rms <= spec.vadSilenceThresholdRms) {
                if (currentRunStart < 0L) currentRunStart = pos
                currentRunCount++
                if (currentRunCount >= minSilentWindows && currentRunCount >= bestRunCount) {
                    bestRunCount = currentRunCount
                    val runEnd = pos + windowBytes
                    bestMidByte = alignToFrame((currentRunStart + runEnd) / 2L, frameAlign)
                }
            } else {
                currentRunStart = -1L
                currentRunCount = 0
            }
            pos += windowBytes
        }
        return bestMidByte
    }

    private fun copyWavSlice(
        sourceWav: File,
        destFile: File,
        pcmOffsetBytes: Long,
        pcmLengthBytes: Long,
        spec: AudioFormatSpec,
    ) {
        val copyBuffer = ByteArray(256 * 1024)
        RandomAccessFile(sourceWav, "r").use { raf ->
            raf.seek(WavHeaderUtils.WAV_HEADER_SIZE + pcmOffsetBytes)
            BufferedOutputStream(FileOutputStream(destFile), 256 * 1024).use { bos ->
                bos.write(WavHeaderUtils.createHeader(pcmLengthBytes, spec.sampleRateHz, spec.channels, spec.bitDepth))
                var remaining = pcmLengthBytes
                while (remaining > 0L) {
                    val toRead = minOf(remaining, copyBuffer.size.toLong()).toInt()
                    val n = raf.read(copyBuffer, 0, toRead)
                    if (n <= 0) break
                    bos.write(copyBuffer, 0, n)
                    remaining -= n
                }
                bos.flush()
            }
        }
    }

    private fun alignToFrame(bytes: Long, frameSize: Int): Long {
        val f = frameSize.coerceAtLeast(1).toLong()
        return (bytes / f) * f
    }
}
