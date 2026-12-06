package com.pdplayer.core

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time PCM AudioProcessor (PCM-16 & PCM-Float) supporting:
 * - Hum filter (90 Hz 1st-order HPF) & downward noise gate
 * - Dialogue clarity peaking EQ (+4.5 dB @ 2.4 kHz, Q = 1.1)
 * - Smart loudness normalization (RMS envelope AGC toward -16 dBFS)
 * - Mono downmix, L/R balance, treble boost, and tanh soft-clipped volume boost
 */
@OptIn(UnstableApi::class)
class PdBalanceAndBoostAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var config: PdAudioFxConfig = PdAudioFxConfig()

    private var sampleRateHz: Int = 44_100
    private var prevLeftSample = 0f
    private var prevRightSample = 0f

    // 90 Hz 1st-order high-pass filter state (L/R)
    private var hpfAlpha = 0.987f
    private var hpfPrevInL = 0f
    private var hpfPrevOutL = 0f
    private var hpfPrevInR = 0f
    private var hpfPrevOutR = 0f

    // Dialogue clarity peaking biquad coefficients & state (2.4 kHz, Q=1.1, +4.5 dB)
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var bqIn1L = 0f
    private var bqIn2L = 0f
    private var bqOut1L = 0f
    private var bqOut2L = 0f
    private var bqIn1R = 0f
    private var bqIn2R = 0f
    private var bqOut1R = 0f
    private var bqOut2R = 0f

    // Noise gate + AGC envelope state
    private var gateEnvelope = 0.05f
    private var agcRmsSq = 0.02f
    private var agcGain = 1.0f

    fun updateConfig(newConfig: PdAudioFxConfig) {
        config = newConfig
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (inputAudioFormat.channelCount <= 0 ||
            (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT)
        ) {
            // Bypass processor cleanly for passthrough/24-bit/32-bit/unrecognized PCM formats
            // so DefaultAudioSink never fails configuration on Hi-Res or surround audio.
            return AudioFormat.NOT_SET
        }
        recomputeCoefficients(inputAudioFormat.sampleRate.coerceAtLeast(8_000))
        return inputAudioFormat
    }

    internal fun recomputeCoefficients(sr: Int) {
        sampleRateHz = sr
        val dt = 1.0 / sr.toDouble()
        val rc = 1.0 / (2.0 * PI * 90.0)
        hpfAlpha = (rc / (rc + dt)).toFloat().coerceIn(0.85f, 0.998f)

        // Peaking EQ: f0 = 2400 Hz, gainDb = +4.5 dB, Q = 1.1
        val f0 = 2400.0.coerceAtMost(sr * 0.42)
        val gainDb = 4.5
        val q = 1.1
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / sr.toDouble()
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)

        val a0 = 1.0 + alpha / a
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * cosW0) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * cosW0) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val current = config
        val needsProcessing = current.monoAudioEnabled ||
            current.leftRightBalance != 0f ||
            current.trebleBoostLevel > 0 ||
            current.volumeBoostPercent > 0 ||
            current.dialogueClarityEnabled ||
            current.audioNormalizationEnabled ||
            current.noiseReductionEnabled

        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        if (!needsProcessing) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val gain = 1.0f + (current.volumeBoostPercent.coerceIn(0, 100) / 100f) * 1.5f
        val trebleAmt = (current.trebleBoostLevel.coerceIn(0, 100) / 100f) * 0.65f
        val bal = current.leftRightBalance.coerceIn(-1f, 1f)
        val leftGain = if (bal > 0f) 1f - bal else 1f
        val rightGain = if (bal < 0f) 1f + bal else 1f

        when (channels) {
            2 -> {
                val frameBytes = bytesPerSample * 2
                while (inputBuffer.remaining() >= frameBytes) {
                    var l = readSample(inputBuffer, isFloat)
                    var r = readSample(inputBuffer, isFloat)

                    if (current.monoAudioEnabled) {
                        val mono = (l + r) * 0.5f
                        l = mono
                        r = mono
                    }

                    if (current.noiseReductionEnabled) {
                        val outL = hpfAlpha * (hpfPrevOutL + l - hpfPrevInL)
                        hpfPrevInL = l
                        hpfPrevOutL = outL
                        l = outL

                        val outR = hpfAlpha * (hpfPrevOutR + r - hpfPrevInR)
                        hpfPrevInR = r
                        hpfPrevOutR = outR
                        r = outR

                        val level = maxOf(abs(l), abs(r))
                        gateEnvelope = if (level > gateEnvelope) {
                            gateEnvelope * 0.85f + level * 0.15f
                        } else {
                            gateEnvelope * 0.995f + level * 0.005f
                        }
                        if (gateEnvelope < 0.008f) {
                            val atten = (gateEnvelope / 0.008f).coerceIn(0.15f, 1f)
                            l *= atten
                            r *= atten
                        }
                    }

                    if (current.dialogueClarityEnabled) {
                        val yL = b0 * l + b1 * bqIn1L + b2 * bqIn2L - a1 * bqOut1L - a2 * bqOut2L
                        bqIn2L = bqIn1L; bqIn1L = l
                        bqOut2L = bqOut1L; bqOut1L = yL
                        l = yL

                        val yR = b0 * r + b1 * bqIn1R + b2 * bqIn2R - a1 * bqOut1R - a2 * bqOut2R
                        bqIn2R = bqIn1R; bqIn1R = r
                        bqOut2R = bqOut1R; bqOut1R = yR
                        r = yR
                    }

                    if (current.audioNormalizationEnabled) {
                        val energy = (l * l + r * r) * 0.5f
                        agcRmsSq = agcRmsSq * 0.999f + energy * 0.001f
                        val rms = sqrt(agcRmsSq.coerceAtLeast(1e-6f))
                        val targetAgc = (0.16f / rms).coerceIn(0.5f, 2.4f)
                        agcGain = agcGain * 0.995f + targetAgc * 0.005f
                        l *= agcGain
                        r *= agcGain
                    }

                    if (trebleAmt > 0f) {
                        val hl = l - prevLeftSample
                        val hr = r - prevRightSample
                        prevLeftSample = l
                        prevRightSample = r
                        l += hl * trebleAmt
                        r += hr * trebleAmt
                    }

                    writeSample(outputBuffer, softLimit(l * gain * leftGain), isFloat)
                    writeSample(outputBuffer, softLimit(r * gain * rightGain), isFloat)
                }
            }
            1 -> {
                while (inputBuffer.remaining() >= bytesPerSample) {
                    var sample = readSample(inputBuffer, isFloat)

                    if (current.noiseReductionEnabled) {
                        val out = hpfAlpha * (hpfPrevOutL + sample - hpfPrevInL)
                        hpfPrevInL = sample
                        hpfPrevOutL = out
                        sample = out

                        val level = abs(sample)
                        gateEnvelope = if (level > gateEnvelope) {
                            gateEnvelope * 0.85f + level * 0.15f
                        } else {
                            gateEnvelope * 0.995f + level * 0.005f
                        }
                        if (gateEnvelope < 0.008f) {
                            sample *= (gateEnvelope / 0.008f).coerceIn(0.15f, 1f)
                        }
                    }

                    if (current.dialogueClarityEnabled) {
                        val y = b0 * sample + b1 * bqIn1L + b2 * bqIn2L - a1 * bqOut1L - a2 * bqOut2L
                        bqIn2L = bqIn1L; bqIn1L = sample
                        bqOut2L = bqOut1L; bqOut1L = y
                        sample = y
                    }

                    if (current.audioNormalizationEnabled) {
                        val energy = sample * sample
                        agcRmsSq = agcRmsSq * 0.999f + energy * 0.001f
                        val rms = sqrt(agcRmsSq.coerceAtLeast(1e-6f))
                        val targetAgc = (0.16f / rms).coerceIn(0.5f, 2.4f)
                        agcGain = agcGain * 0.995f + targetAgc * 0.005f
                        sample *= agcGain
                    }

                    if (trebleAmt > 0f) {
                        val hp = sample - prevLeftSample
                        prevLeftSample = sample
                        sample += hp * trebleAmt
                    }
                    writeSample(outputBuffer, softLimit(sample * gain), isFloat)
                }
            }
            else -> {
                // Multi-channel surround (5.1 / 7.1): apply per-frame AGC + boost + soft limit
                // cleanly across all channels without cross-corrupting L/R IIR biquad state.
                val frameBytes = bytesPerSample * channels
                while (inputBuffer.remaining() >= frameBytes) {
                    var frameEnergy = 0f
                    val frameStartPos = inputBuffer.position()
                    if (current.audioNormalizationEnabled) {
                        for (c in 0 until channels) {
                            val s = readSample(inputBuffer, isFloat)
                            frameEnergy += s * s
                        }
                        inputBuffer.position(frameStartPos)
                        val meanEnergy = frameEnergy / channels.toFloat()
                        agcRmsSq = agcRmsSq * 0.999f + meanEnergy * 0.001f
                        val rms = sqrt(agcRmsSq.coerceAtLeast(1e-6f))
                        val targetAgc = (0.16f / rms).coerceIn(0.5f, 2.4f)
                        agcGain = agcGain * 0.995f + targetAgc * 0.005f
                    }
                    val totalGain = gain * (if (current.audioNormalizationEnabled) agcGain else 1f)
                    for (c in 0 until channels) {
                        var s = readSample(inputBuffer, isFloat) * totalGain
                        if (c == 0) s *= leftGain else if (c == 1) s *= rightGain
                        writeSample(outputBuffer, softLimit(s), isFloat)
                    }
                }
            }
        }

        while (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer.get())
        }
        outputBuffer.flip()
    }

    private fun readSample(buffer: ByteBuffer, isFloat: Boolean): Float {
        return if (isFloat) {
            buffer.float.let { if (it.isFinite()) it else 0f }
        } else {
            buffer.short / 32768f
        }
    }

    private fun writeSample(buffer: ByteBuffer, sample: Float, isFloat: Boolean) {
        if (isFloat) {
            buffer.putFloat(sample.coerceIn(-1f, 1f))
        } else {
            buffer.putShort((sample * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
    }

    /**
     * Pure-Kotlin helper used in JVM unit tests to verify DSP stability & filter response
     * without requiring a full ExoPlayer AudioTrack pipeline.
     */
    fun processPcm16MonoForTest(samples: ShortArray, sampleRate: Int = 44_100): ShortArray {
        recomputeCoefficients(sampleRate)
        val current = config
        val gain = 1.0f + (current.volumeBoostPercent.coerceIn(0, 100) / 100f) * 1.5f
        val trebleAmt = (current.trebleBoostLevel.coerceIn(0, 100) / 100f) * 0.65f
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            var s = samples[i] / 32768f
            if (current.noiseReductionEnabled) {
                val hpf = hpfAlpha * (hpfPrevOutL + s - hpfPrevInL)
                hpfPrevInL = s
                hpfPrevOutL = hpf
                s = hpf
                val lvl = abs(s)
                gateEnvelope = if (lvl > gateEnvelope) {
                    gateEnvelope * 0.85f + lvl * 0.15f
                } else {
                    gateEnvelope * 0.995f + lvl * 0.005f
                }
                if (gateEnvelope < 0.008f) {
                    s *= (gateEnvelope / 0.008f).coerceIn(0.15f, 1f)
                }
            }
            if (current.dialogueClarityEnabled) {
                val y = b0 * s + b1 * bqIn1L + b2 * bqIn2L - a1 * bqOut1L - a2 * bqOut2L
                bqIn2L = bqIn1L; bqIn1L = s
                bqOut2L = bqOut1L; bqOut1L = y
                s = y
            }
            if (current.audioNormalizationEnabled) {
                agcRmsSq = agcRmsSq * 0.999f + (s * s) * 0.001f
                val rms = sqrt(agcRmsSq.coerceAtLeast(1e-6f))
                val targetAgc = (0.16f / rms).coerceIn(0.5f, 2.4f)
                agcGain = agcGain * 0.995f + targetAgc * 0.005f
                s *= agcGain
            }
            if (trebleAmt > 0f) {
                val hp = s - prevLeftSample
                prevLeftSample = s
                s += hp * trebleAmt
            }
            s = softLimit(s * gain)
            out[i] = (s * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun softLimit(sample: Float): Float {
        if (sample in -0.85f..0.85f) return sample
        return tanh(sample.toDouble()).toFloat()
    }

    override fun onReset() {
        prevLeftSample = 0f
        prevRightSample = 0f
        hpfPrevInL = 0f; hpfPrevOutL = 0f
        hpfPrevInR = 0f; hpfPrevOutR = 0f
        bqIn1L = 0f; bqIn2L = 0f; bqOut1L = 0f; bqOut2L = 0f
        bqIn1R = 0f; bqIn2R = 0f; bqOut1R = 0f; bqOut2R = 0f
        gateEnvelope = 0.05f
        agcRmsSq = 0.02f
        agcGain = 1.0f
    }
}

class PdAudioEffectController {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var boundSessionId: Int = 0

    private val _capabilities = MutableStateFlow(PdAudioEffectCapabilities())
    val capabilities: StateFlow<PdAudioEffectCapabilities> = _capabilities.asStateFlow()

    @OptIn(UnstableApi::class)
    fun attachToSession(audioSessionId: Int, config: PdAudioFxConfig) {
        if (audioSessionId == 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        if (boundSessionId != audioSessionId) {
            release()
            boundSessionId = audioSessionId
            initEffects(audioSessionId)
        }
        applyConfig(config)
    }

    private fun initEffects(sessionId: Int) {
        var eqOk = false
        var bands = 5
        val freqs = mutableListOf<Int>()
        var minMb = -1500
        var maxMb = 1500

        runCatching {
            val eq = Equalizer(0, sessionId)
            equalizer = eq
            eqOk = true
            bands = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            minMb = range[0].toInt()
            maxMb = range[1].toInt()
            for (i in 0 until bands) {
                freqs.add(eq.getCenterFreq(i.toShort()) / 1000)
            }
        }

        var bassOk = false
        runCatching {
            val bb = BassBoost(0, sessionId)
            if (bb.strengthSupported) {
                bassBoost = bb
                bassOk = true
            } else {
                bb.release()
            }
        }

        var virtOk = false
        runCatching {
            val virt = Virtualizer(0, sessionId)
            if (virt.strengthSupported) {
                virtualizer = virt
                virtOk = true
            } else {
                virt.release()
            }
        }

        _capabilities.value = PdAudioEffectCapabilities(
            equalizerSupported = eqOk,
            bassBoostSupported = bassOk,
            virtualizerSupported = virtOk,
            numberOfBands = bands,
            bandCenterFreqsHz = freqs.ifEmpty { listOf(60, 230, 910, 3600, 14000) },
            minBandLevelMb = minMb,
            maxBandLevelMb = maxMb,
            activeAudioSessionId = sessionId
        )
    }

    fun applyConfig(config: PdAudioFxConfig) {
        val caps = _capabilities.value
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = config.equalizerEnabled
                if (config.equalizerEnabled) {
                    for (i in 0 until caps.numberOfBands) {
                        val level = config.bandLevelsMb.getOrElse(i) { 0 }
                            .coerceIn(caps.minBandLevelMb, caps.maxBandLevelMb)
                        eq.setBandLevel(i.toShort(), level.toShort())
                    }
                }
            }
        }
        runCatching {
            bassBoost?.let { bb ->
                bb.enabled = config.equalizerEnabled && config.bassBoostStrength > 0
                if (bb.enabled) {
                    bb.setStrength(config.bassBoostStrength.coerceIn(0, 1000).toShort())
                }
            }
        }
        runCatching {
            virtualizer?.let { virt ->
                virt.enabled = config.equalizerEnabled && config.virtualizerStrength > 0
                if (virt.enabled) {
                    virt.setStrength(config.virtualizerStrength.coerceIn(0, 1000).toShort())
                }
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        boundSessionId = 0
    }

    companion object {
        val PRESETS: Map<String, List<Int>> = linkedMapOf(
            "Flat" to listOf(0, 0, 0, 0, 0),
            "Cinema" to listOf(450, 200, -100, 300, 500),
            "Podcast / Speech" to listOf(-450, 150, 550, 650, 200),
            "Pure Voice" to listOf(-600, -100, 500, 700, 250),
            "Night Mode" to listOf(-400, 50, 400, 350, -150),
            "Bass Boost" to listOf(800, 500, 100, 0, 0),
            "Vocal Clarity" to listOf(-300, 100, 600, 500, 100),
            "Treble Boost" to listOf(0, 0, 150, 550, 800),
            "Rock" to listOf(500, 250, -150, 350, 600),
            "Classical" to listOf(350, 150, 0, 250, 400)
        )
    }
}
