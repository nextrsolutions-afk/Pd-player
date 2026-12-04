package com.example.playback

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo as Media3CodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.example.domain.model.DecoderMode

@OptIn(UnstableApi::class)
class PdMediaCodecSelector(
    private val decoderModeProvider: () -> DecoderMode
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): List<Media3CodecInfo> {
        val defaultList = MediaCodecSelector.DEFAULT.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        )
        val mode = decoderModeProvider()
        if (mode == DecoderMode.AUTO || defaultList.isEmpty()) {
            return defaultList
        }
        val softwareList = defaultList.filter { isSoftwareCodec(it) }
        val hardwareList = defaultList.filterNot { isSoftwareCodec(it) }

        return when (mode) {
            DecoderMode.HARDWARE -> (hardwareList + softwareList).ifEmpty { defaultList }
            DecoderMode.SOFTWARE -> (softwareList + hardwareList).ifEmpty { defaultList }
            DecoderMode.AUTO -> defaultList
        }
    }

    companion object {
        fun isSoftwareCodec(info: Media3CodecInfo): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return info.softwareOnly
            }
            return !isHardwareCodecName(info.name)
        }

        fun isHardwareCodecName(codecName: String): Boolean {
            val lower = codecName.lowercase()
            if (lower.isBlank() || lower == "unknown") return false
            if (lower.startsWith("omx.google.") || lower.startsWith("c2.android.") || lower.contains(".sw.")) {
                return false
            }
            return true
        }

        fun getSupportedHardwareDecodersSummary(): List<String> {
            return runCatching {
                val list = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                list.filter { !it.isEncoder && it.supportedTypes.any { t -> t.startsWith("video/") } }
                    .map { info ->
                        val hw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            if (info.isHardwareAccelerated) "HW" else "SW"
                        } else {
                            if (isHardwareCodecName(info.name)) "HW" else "SW"
                        }
                        "$hw • ${info.name} (${info.supportedTypes.joinToString(",")})"
                    }
                    .distinct()
            }.getOrDefault(emptyList())
        }
    }
}

@OptIn(UnstableApi::class)
class PdRenderersFactory(
    context: Context,
    private val decoderModeProvider: () -> DecoderMode,
    private val customAudioProcessor: AudioProcessor
) : DefaultRenderersFactory(context) {

    init {
        setEnableDecoderFallback(true)
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setMediaCodecSelector(PdMediaCodecSelector(decoderModeProvider))
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? {
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(customAudioProcessor))
            .build()
    }
}
