package com.example.playback

import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.domain.model.AudioFxConfig
import com.pdplayer.core.PdAudioEffectCapabilities
import com.pdplayer.core.PdAudioEffectController
import com.pdplayer.core.PdBalanceAndBoostAudioProcessor
import kotlinx.coroutines.flow.StateFlow

@OptIn(UnstableApi::class)
class BalanceAndBoostAudioProcessor(
    private val core: PdBalanceAndBoostAudioProcessor = PdBalanceAndBoostAudioProcessor()
) : AudioProcessor by core {
    fun updateConfig(newConfig: AudioFxConfig) = core.updateConfig(newConfig.toCore())

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) {
        core.flush(streamMetadata)
    }

    override fun getDurationAfterProcessorApplied(durationUs: Long): Long =
        core.getDurationAfterProcessorApplied(durationUs)
}

typealias AudioEffectCapabilities = PdAudioEffectCapabilities

class AndroidAudioEffectController(
    private val core: PdAudioEffectController = PdAudioEffectController()
) {
    val capabilities: StateFlow<AudioEffectCapabilities> = core.capabilities

    fun attachToSession(audioSessionId: Int, config: AudioFxConfig) =
        core.attachToSession(audioSessionId, config.toCore())

    fun applyConfig(config: AudioFxConfig) =
        core.applyConfig(config.toCore())

    fun release() = core.release()

    companion object {
        val PRESETS: Map<String, List<Int>> = PdAudioEffectController.PRESETS
    }
}
