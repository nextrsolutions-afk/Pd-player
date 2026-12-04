package com.example.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.domain.model.AudioFxConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.tanh

/**
 * Real-time PCM-16 AudioProcessor supporting:
 * - Mono downmix
 * - Left/Right stereo balance (-1.0 .. +1.0)
 * - Treble shelf boost (0..100)
 * - Volume boost (0..100%) with tanh soft-clipping distortion protection
 */
@OptIn(UnstableApi::class)
class BalanceAndBoostAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var config: AudioFxConfig = AudioFxConfig()

    private var prevLeftSample = 0f
    private var prevRightSample = 0f

    fun updateConfig(newConfig: AudioFxConfig) {
        config = newConfig
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val current = config
        val needsProcessing = current.monoAudioEnabled ||
            current.leftRightBalance != 0f ||
            current.trebleBoostLevel > 0 ||
            current.volumeBoostPercent > 0

        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        if (!needsProcessing) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val gain = 1.0f + (current.volumeBoostPercent.coerceIn(0, 100) / 100f) * 1.5f
        val trebleAmt = (current.trebleBoostLevel.coerceIn(0, 100) / 100f) * 0.65f
        val bal = current.leftRightBalance.coerceIn(-1f, 1f)
        val leftGain = if (bal > 0f) 1f - bal else 1f
        val rightGain = if (bal < 0f) 1f + bal else 1f

        if (channels == 2) {
            while (inputBuffer.remaining() >= 4) {
                var l = inputBuffer.short / 32768f
                var r = inputBuffer.short / 32768f

                if (current.monoAudioEnabled) {
                    val mono = (l + r) * 0.5f
                    l = mono
                    r = mono
                }

                if (trebleAmt > 0f) {
                    val hl = l - prevLeftSample
                    val hr = r - prevRightSample
                    prevLeftSample = l
                    prevRightSample = r
                    l += hl * trebleAmt
                    r += hr * trebleAmt
                }

                l = softLimit(l * gain * leftGain)
                r = softLimit(r * gain * rightGain)

                outputBuffer.putShort((l * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                outputBuffer.putShort((r * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
        } else {
            while (inputBuffer.remaining() >= 2) {
                var sample = inputBuffer.short / 32768f
                if (trebleAmt > 0f) {
                    val hp = sample - prevLeftSample
                    prevLeftSample = sample
                    sample += hp * trebleAmt
                }
                sample = softLimit(sample * gain)
                outputBuffer.putShort((sample * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
            while (inputBuffer.hasRemaining()) {
                outputBuffer.put(inputBuffer.get())
            }
        }

        outputBuffer.flip()
    }

    private fun softLimit(sample: Float): Float {
        if (sample in -0.85f..0.85f) return sample
        return tanh(sample.toDouble()).toFloat()
    }

    override fun onReset() {
        prevLeftSample = 0f
        prevRightSample = 0f
    }
}

data class AudioEffectCapabilities(
    val equalizerSupported: Boolean = false,
    val bassBoostSupported: Boolean = false,
    val virtualizerSupported: Boolean = false,
    val numberOfBands: Int = 5,
    val bandCenterFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val activeAudioSessionId: Int = 0
)

class AndroidAudioEffectController {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var boundSessionId: Int = 0

    private val _capabilities = MutableStateFlow(AudioEffectCapabilities())
    val capabilities: StateFlow<AudioEffectCapabilities> = _capabilities.asStateFlow()

    fun attachToSession(audioSessionId: Int, config: AudioFxConfig) {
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

        _capabilities.value = AudioEffectCapabilities(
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

    fun applyConfig(config: AudioFxConfig) {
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
            "Bass Boost" to listOf(800, 500, 100, 0, 0),
            "Vocal Clarity" to listOf(-300, 100, 600, 500, 100),
            "Treble Boost" to listOf(0, 0, 150, 550, 800),
            "Rock" to listOf(500, 250, -150, 350, 600),
            "Classical" to listOf(350, 150, 0, 250, 400)
        )
    }
}
