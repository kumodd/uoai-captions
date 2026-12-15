package com.uoai.captions.core.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.uoai.captions.core.model.AudioFormatSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class ExtractedAudioResult(
    val wavFile: File,
    val sampleRateHz: Int,
    val channels: Int,
    val durationMs: Long,
    val pcmBytesWritten: Long,
)

/**
 * Bounded-memory streaming audio extractor using Android MediaExtractor + MediaCodec.
 * Decodes AAC/MP3/Opus/PCM tracks directly to 16 kHz mono 16-bit WAV inside context.cacheDir
 * without ever loading the full audio or video stream into heap (BRD §11 / System Design §4 Stage 2).
 */
@Singleton
class StreamingAudioExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun extractToWav(
        sourceUriString: String,
        outputFile: File,
        spec: AudioFormatSpec = AudioFormatSpec(),
        expectedDurationMs: Long = 0L,
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onProgress: (Float) -> Unit = {},
    ): ExtractedAudioResult = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        val uri = Uri.parse(sourceUriString)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var pcmBytesWritten = 0L

        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    audioFormat = fmt
                    break
                }
            }
            require(audioTrackIdx >= 0 && audioFormat != null) {
                "No audio track found in source media."
            }

            extractor.selectTrack(audioTrackIdx)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44_100
            }
            var srcChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }
            val durationUs = when {
                audioFormat.containsKey(MediaFormat.KEY_DURATION) -> audioFormat.getLong(MediaFormat.KEY_DURATION)
                expectedDurationMs > 0L -> expectedDurationMs * 1000L
                else -> 0L
            }

            // Fast-path for uncompressed raw PCM tracks without MediaCodec overhead
            val isRawPcm = mime.equals("audio/raw", ignoreCase = true)

            BufferedOutputStream(FileOutputStream(outputFile), 256 * 1024).use { bos ->
                // Reserve 44-byte WAV header; patched in place at end
                bos.write(WavHeaderUtils.createHeader(0L, spec.sampleRateHz, spec.channels, spec.bitDepth))
                val resampleScratch = WavHeaderUtils.PcmResampleScratch()

                if (isRawPcm) {
                    val readBuf = java.nio.ByteBuffer.allocate(64 * 1024)
                    val byteArr = ByteArray(64 * 1024)
                    var lastProgressEmitMs = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (cancelFlag.get()) throw CancellationException("Audio extraction cancelled")
                        readBuf.clear()
                        val sampleSize = extractor.readSampleData(readBuf, 0)
                        if (sampleSize < 0) break
                        readBuf.get(byteArr, 0, sampleSize)
                        val outLen = WavHeaderUtils.downmixAndResampleInto(
                            inputBytes = byteArr,
                            length = sampleSize,
                            sourceSampleRate = srcSampleRate,
                            sourceChannels = srcChannels,
                            targetSampleRate = spec.sampleRateHz,
                            scratch = resampleScratch,
                        )
                        if (outLen > 0) {
                            bos.write(resampleScratch.output, 0, outLen)
                            pcmBytesWritten += outLen
                        }
                        val now = System.currentTimeMillis()
                        if (durationUs > 0L && now - lastProgressEmitMs >= 250L) {
                            lastProgressEmitMs = now
                            onProgress((extractor.sampleTime.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f))
                        }
                        extractor.advance()
                    }
                } else {
                    val decoder = MediaCodec.createDecoderByType(mime)
                    codec = decoder
                    decoder.configure(audioFormat, null, null, 0)
                    decoder.start()

                    val bufferInfo = MediaCodec.BufferInfo()
                    var inputDone = false
                    var outputDone = false
                    var reusableScratch = ByteArray(64 * 1024)
                    var lastProgressEmitMs = 0L

                    while (!outputDone) {
                        currentCoroutineContext().ensureActive()
                        if (cancelFlag.get()) throw CancellationException("Audio extraction cancelled")

                        if (!inputDone) {
                            val inIdx = decoder.dequeueInputBuffer(5_000L)
                            if (inIdx >= 0) {
                                val inBuf = decoder.getInputBuffer(inIdx)
                                val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                if (sampleSize < 0) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                    decoder.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                                    extractor.advance()
                                }
                            }
                        }

                        // Drain all ready output buffers in one pass before polling input again
                        var drainTimeoutUs = 5_000L
                        while (!outputDone) {
                            val outIdx = decoder.dequeueOutputBuffer(bufferInfo, drainTimeoutUs)
                            drainTimeoutUs = 0L
                            when {
                                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                    val outFmt = decoder.outputFormat
                                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                        srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    }
                                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    }
                                }
                                outIdx >= 0 -> {
                                    val outBuf = decoder.getOutputBuffer(outIdx)
                                    if (outBuf != null && bufferInfo.size > 0) {
                                        outBuf.position(bufferInfo.offset)
                                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                        if (reusableScratch.size < bufferInfo.size) {
                                            reusableScratch = ByteArray(bufferInfo.size)
                                        }
                                        outBuf.get(reusableScratch, 0, bufferInfo.size)
                                        val outLen = WavHeaderUtils.downmixAndResampleInto(
                                            inputBytes = reusableScratch,
                                            length = bufferInfo.size,
                                            sourceSampleRate = srcSampleRate,
                                            sourceChannels = srcChannels,
                                            targetSampleRate = spec.sampleRateHz,
                                            scratch = resampleScratch,
                                        )
                                        if (outLen > 0) {
                                            bos.write(resampleScratch.output, 0, outLen)
                                            pcmBytesWritten += outLen
                                        }
                                        val now = System.currentTimeMillis()
                                        if (durationUs > 0L && bufferInfo.presentationTimeUs > 0L && now - lastProgressEmitMs >= 250L) {
                                            lastProgressEmitMs = now
                                            onProgress((bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f))
                                        }
                                    }
                                    decoder.releaseOutputBuffer(outIdx, false)
                                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                        outputDone = true
                                    }
                                }
                            }
                        }
                    }
                }
                bos.flush()
            }

            WavHeaderUtils.patchHeaderInPlace(
                file = outputFile,
                pcmDataSizeBytes = pcmBytesWritten,
                sampleRateHz = spec.sampleRateHz,
                channels = spec.channels,
                bitsPerSample = spec.bitDepth,
            )

            val actualDurationMs = (pcmBytesWritten * 1000L) / spec.bytesPerSecond.coerceAtLeast(1)
            onProgress(1f)

            ExtractedAudioResult(
                wavFile = outputFile,
                sampleRateHz = spec.sampleRateHz,
                channels = spec.channels,
                durationMs = actualDurationMs,
                pcmBytesWritten = pcmBytesWritten,
            )
        } catch (t: Throwable) {
            if (outputFile.exists()) outputFile.delete()
            throw t
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
