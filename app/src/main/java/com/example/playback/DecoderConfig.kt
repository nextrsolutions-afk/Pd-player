package com.example.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo as Media3CodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.example.domain.model.DecoderMode
import com.pdplayer.core.PdCoreMediaCodecSelector
import com.pdplayer.core.PdCoreRenderersFactory

@OptIn(UnstableApi::class)
class PdMediaCodecSelector(
    decoderModeProvider: () -> DecoderMode,
    preferHardwareOnAuto: () -> Boolean = { false }
) : MediaCodecSelector {
    private val coreSelector = PdCoreMediaCodecSelector(
        decoderModeProvider = { decoderModeProvider().toCore() },
        preferHardwareOnAuto = preferHardwareOnAuto
    )

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): List<Media3CodecInfo> = coreSelector.getDecoderInfos(
        mimeType,
        requiresSecureDecoder,
        requiresTunnelingDecoder
    )

    companion object {
        fun isSoftwareCodec(info: Media3CodecInfo): Boolean = PdCoreMediaCodecSelector.isSoftwareCodec(info)
        fun isHardwareCodecName(codecName: String): Boolean = PdCoreMediaCodecSelector.isHardwareCodecName(codecName)
        fun getSupportedHardwareDecodersSummary(): List<String> = PdCoreMediaCodecSelector.getSupportedHardwareDecodersSummary()
    }
}

@OptIn(UnstableApi::class)
class PdRenderersFactory(
    context: Context,
    decoderModeProvider: () -> DecoderMode,
    customAudioProcessor: AudioProcessor,
    preferHardwareOnAuto: () -> Boolean = { false }
) : PdCoreRenderersFactory(
    context = context,
    decoderModeProvider = { decoderModeProvider().toCore() },
    customAudioProcessor = customAudioProcessor,
    enableExtensionRenderers = true,
    preferHardwareOnAuto = preferHardwareOnAuto
)
