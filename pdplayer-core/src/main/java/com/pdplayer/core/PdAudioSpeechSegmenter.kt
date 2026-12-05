package com.pdplayer.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

data class PdSpeechInterval(
    val index: Int,
    val startMs: Long,
    val endMs: Long
)

data class PdAudioSpeechChunk(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val pcm16Samples: ShortArray
)

/**
 * Local zero-cost audio decoder & adaptive Voice Activity Detection (VAD) segmenter.
 * Uses Android's MediaExtractor + MediaCodec in bounded streaming chunks so long videos
 * never allocate unbounded memory.
 */
object PdAudioSpeechSegmenter {

    const val TARGET_SAMPLE_RATE = 16_000

    /**
     * Pure-Kotlin adaptive energy VAD over 16kHz mono PCM-16 samples.
     * Returns bounded speech timestamp intervals suitable for subtitle cues.
     */
    fun detectSpeechIntervals(
        samples16k: ShortArray,
        sampleRateHz: Int = TARGET_SAMPLE_RATE,
        offsetMs: Long = 0L,
        maxSegmentDurationMs: Long = 6_500L,
        minSegmentDurationMs: Long = 650L
    ): List<PdSpeechInterval> {
        if (samples16k.isEmpty() || sampleRateHz <= 0) return emptyList()
        val frameSamples = (sampleRateHz * 20) / 1000 // 20ms frame
        if (frameSamples <= 0 || samples16k.size < frameSamples) return emptyList()

        val frameCount = samples16k.size / frameSamples
        val frameRms = DoubleArray(frameCount)
        for (f in 0 until frameCount) {
            val base = f * frameSamples
            var sumSq = 0.0
            for (i in 0 until frameSamples) {
                val v = samples16k[base + i].toDouble()
                sumSq += v * v
            }
            frameRms[f] = sqrt(sumSq / frameSamples)
        }

        val sorted = frameRms.sortedArray()
        val noiseFloor = sorted[(sorted.size * 0.20).toInt().coerceIn(0, sorted.lastIndex)]
        val peak = sorted[(sorted.size * 0.95).toInt().coerceIn(0, sorted.lastIndex)]
        if (peak < 180.0) return emptyList() // Effectively silent track

        val threshold = maxOf(noiseFloor * 2.4 + 120.0, peak * 0.14).coerceAtMost(peak * 0.65)
        val hangoverFrames = 14 // ~280ms trailing speech bridge

        val rawSegments = mutableListOf<Pair<Int, Int>>()
        var inSpeech = false
        var segStartFrame = 0
        var silenceRun = 0

        for (f in 0 until frameCount) {
            val active = frameRms[f] >= threshold
            if (active) {
                if (!inSpeech) {
                    inSpeech = true
                    segStartFrame = (f - 2).coerceAtLeast(0)
                }
                silenceRun = 0
            } else if (inSpeech) {
                silenceRun++
                if (silenceRun >= hangoverFrames) {
                    val endFrame = (f - hangoverFrames + 4).coerceAtLeast(segStartFrame + 1)
                    rawSegments.add(segStartFrame to endFrame)
                    inSpeech = false
                    silenceRun = 0
                }
            }
        }
        if (inSpeech) {
            rawSegments.add(segStartFrame to frameCount)
        }

        val frameMs = 20L
        val result = mutableListOf<PdSpeechInterval>()
        var nextIndex = 1

        for ((startF, endF) in rawSegments) {
            val startMs = offsetMs + startF * frameMs
            val endMs = offsetMs + endF * frameMs
            val dur = endMs - startMs
            if (dur < minSegmentDurationMs) continue

            if (dur <= maxSegmentDurationMs) {
                result.add(PdSpeechInterval(nextIndex++, startMs, endMs))
            } else {
                // Split long uninterrupted speech at local low-energy frame minima
                var cursorF = startF
                val maxFrames = (maxSegmentDurationMs / frameMs).toInt().coerceAtLeast(50)
                while (cursorF < endF) {
                    val remaining = endF - cursorF
                    if (remaining <= maxFrames) {
                        val sMs = offsetMs + cursorF * frameMs
                        val eMs = offsetMs + endF * frameMs
                        if (eMs - sMs >= minSegmentDurationMs) {
                            result.add(PdSpeechInterval(nextIndex++, sMs, eMs))
                        }
                        break
                    }
                    val searchStart = (cursorF + (maxFrames * 0.6).toInt()).coerceAtMost(endF - 1)
                    val searchEnd = (cursorF + maxFrames).coerceAtMost(endF - 1)
                    var splitF = searchEnd
                    var bestEnergy = Double.MAX_VALUE
                    for (sf in searchStart..searchEnd) {
                        if (frameRms[sf] < bestEnergy) {
                            bestEnergy = frameRms[sf]
                            splitF = sf
                        }
                    }
                    val sMs = offsetMs + cursorF * frameMs
                    val eMs = offsetMs + splitF * frameMs
                    if (eMs - sMs >= minSegmentDurationMs) {
                        result.add(PdSpeechInterval(nextIndex++, sMs, eMs))
                    }
                    cursorF = splitF
                }
            }
        }

        return result
    }

    /**
     * Streams decoded mono 16kHz PCM audio in ~25-second windows, runs VAD, and emits speech chunks
     * to keep RAM flat regardless of video length.
     */
    suspend fun extractSpeechChunks(
        context: Context,
        videoUri: Uri,
        onProgress: (Float) -> Unit,
        onChunk: suspend (PdAudioSpeechChunk) -> Unit
    ): Result<Int> = runCatching {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrack == -1 || inputFormat == null) {
                throw IllegalStateException("No audio track found in this video.")
            }

            extractor.selectTrack(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Missing audio MIME type.")
            val totalDurationMs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                (inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(1L)
            } else 0L

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sourceSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44_100
            var sourceChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2
            var pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            val windowTargetSamples = TARGET_SAMPLE_RATE * 24 // 24s window (~768 KB)
            var windowSamples = ShortArray(windowTargetSamples)
            var windowCount = 0
            var windowStartMs = 0L
            var totalEmittedChunks = 0
            var globalIndex = 1

            suspend fun flushWindow() {
                if (windowCount <= 0) return
                val trimmed = windowSamples.copyOf(windowCount)
                val intervals = detectSpeechIntervals(
                    samples16k = trimmed,
                    sampleRateHz = TARGET_SAMPLE_RATE,
                    offsetMs = windowStartMs
                )
                for (interval in intervals) {
                    currentCoroutineContext().ensureActive()
                    val relStartSample = (((interval.startMs - windowStartMs) * TARGET_SAMPLE_RATE) / 1000L)
                        .toInt().coerceIn(0, trimmed.size)
                    val relEndSample = (((interval.endMs - windowStartMs) * TARGET_SAMPLE_RATE) / 1000L)
                        .toInt().coerceIn(relStartSample, trimmed.size)
                    val slice = trimmed.copyOfRange(relStartSample, relEndSample)
                    if (slice.isNotEmpty()) {
                        onChunk(
                            PdAudioSpeechChunk(
                                index = globalIndex++,
                                startMs = interval.startMs,
                                endMs = interval.endMs,
                                pcm16Samples = slice
                            )
                        )
                        totalEmittedChunks++
                    }
                }
                windowStartMs += (windowCount * 1000L) / TARGET_SAMPLE_RATE
                windowCount = 0
            }

            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                currentCoroutineContext().ensureActive()

                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            if (totalDurationMs > 0L) {
                                onProgress(((ptsUs / 1000L).toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 0.99f))
                            }
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val shortBuf = outBuf.asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val frameCount = totalShorts / sourceChannels
                            if (frameCount > 0) {
                                val mono = ShortArray(frameCount)
                                for (f in 0 until frameCount) {
                                    var sum = 0
                                    for (ch in 0 until sourceChannels) {
                                        sum += shortBuf.get().toInt()
                                    }
                                    mono[f] = (sum / sourceChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                }
                                val resampled = downsampleLinear16k(mono, sourceSampleRate)
                                var offset = 0
                                while (offset < resampled.size) {
                                    val copyLen = minOf(resampled.size - offset, windowSamples.size - windowCount)
                                    System.arraycopy(resampled, offset, windowSamples, windowCount, copyLen)
                                    windowCount += copyLen
                                    offset += copyLen
                                    if (windowCount >= windowSamples.size) {
                                        flushWindow()
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                }
            }
            flushWindow()
            onProgress(1f)
            totalEmittedChunks
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun downsampleLinear16k(mono: ShortArray, sourceRateHz: Int): ShortArray {
        if (mono.isEmpty() || sourceRateHz <= 0) return ShortArray(0)
        if (sourceRateHz == TARGET_SAMPLE_RATE) return mono
        val ratio = sourceRateHz.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val outLen = kotlin.math.floor(mono.size / ratio).toInt().coerceAtLeast(1)
        val out = ShortArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, mono.lastIndex)
            val idx1 = (idx0 + 1).coerceIn(0, mono.lastIndex)
            val frac = srcPos - idx0
            val sample = mono[idx0] * (1.0 - frac) + mono[idx1] * frac
            out[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}
