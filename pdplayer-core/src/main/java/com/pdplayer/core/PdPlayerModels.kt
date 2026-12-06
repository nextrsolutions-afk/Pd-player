package com.pdplayer.core

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource

enum class PdMediaType {
    VIDEO,
    AUDIO
}

enum class PdAspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch"),
    CROP("Crop"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    ORIGINAL("Original")
}

enum class PdDecoderMode(val label: String) {
    AUTO("Auto"),
    HARDWARE("Hardware (HW)"),
    SOFTWARE("Software (SW)")
}

enum class PdRepeatMode(val label: String) {
    OFF("Off"),
    ONE("Repeat One"),
    ALL("Repeat All")
}

enum class PdPlaybackLifecycleState {
    IDLE,
    INITIALIZING,
    PREPARING,
    BUFFERING,
    READY,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR
}

data class PdMediaItem(
    val id: Long = 0L,
    val uri: Uri,
    val title: String,
    val displayName: String = title,
    val mediaType: PdMediaType = PdMediaType.VIDEO,
    val folderName: String = "",
    val absolutePath: String? = null,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val artist: String? = null,
    val album: String? = null,
    val albumId: Long? = null,
    val isPrivate: Boolean = false,
    val isNetworkStream: Boolean = false
)

data class PdTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val codec: String?,
    val channelCount: Int = 0,
    val sampleRate: Int = 0,
    val bitrate: Int = 0,
    val isSelected: Boolean = false,
    val isSupported: Boolean = true
)

data class PdDecoderTelemetry(
    val videoDecoderName: String = "Standby",
    val audioDecoderName: String = "Standby",
    val isHardwareVideoDecoder: Boolean? = null,
    val frameRate: Float = 0f,
    val videoBitrate: Int = 0
)

data class PdAudioFxConfig(
    val equalizerEnabled: Boolean = false,
    val presetName: String = "Flat",
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val trebleBoostLevel: Int = 0,
    val volumeBoostPercent: Int = 0,
    val leftRightBalance: Float = 0f,
    val monoAudioEnabled: Boolean = false,
    val dialogueClarityEnabled: Boolean = false,
    val audioNormalizationEnabled: Boolean = false,
    val noiseReductionEnabled: Boolean = false
)

data class PdAudioEffectCapabilities(
    val equalizerSupported: Boolean = false,
    val bassBoostSupported: Boolean = false,
    val virtualizerSupported: Boolean = false,
    val numberOfBands: Int = 5,
    val bandCenterFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val activeAudioSessionId: Int = 0
)

data class PdGestureConfig(
    val swipeBrightnessEnabled: Boolean = true,
    val swipeVolumeEnabled: Boolean = true,
    val horizontalSeekEnabled: Boolean = true,
    val doubleTapSeekEnabled: Boolean = true,
    val doubleTapPlayPauseEnabled: Boolean = true,
    val pinchToZoomEnabled: Boolean = true,
    val longPressSpeedEnabled: Boolean = true,
    val subtitleSwipeEnabled: Boolean = true,
    val gestureSensitivity: Float = 1.0f,
    val doubleTapSeekSeconds: Int = 10,
    val longPressSpeedMultiplier: Float = 2.0f,
    val kidsLockEnabled: Boolean = false
)

data class PdSubtitleStyleConfig(
    val fontSizeSp: Float = 18f,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val backgroundColorArgb: Int = 0x88000000.toInt(),
    val edgeOutlineEnabled: Boolean = true,
    val bottomMarginFraction: Float = 0.08f,
    val encodingCharset: String = "UTF-8",
    val defaultDelayMs: Long = 0L,
    val autoDetectExternalSubtitles: Boolean = true
)

data class PdPlaybackUiConfig(
    val autoRotateEnabled: Boolean = true,
    val keepScreenOn: Boolean = true,
    val screenTimeoutOverrideSeconds: Int = 0,
    val batterySaverMode: Boolean = false,
    val toolbarShowScreenshot: Boolean = true,
    val toolbarShowFrameStep: Boolean = true,
    val toolbarShowAbRepeat: Boolean = true,
    val toolbarShowAudioOnly: Boolean = true,
    val toolbarShowPip: Boolean = true,
    val playbackPinLockEnabled: Boolean = false,
    val hasPinConfigured: Boolean = false,
    val customSpeedPresets: List<Float> = emptyList(),
    val gestures: PdGestureConfig = PdGestureConfig(),
    val subtitles: PdSubtitleStyleConfig = PdSubtitleStyleConfig()
)

data class PdPlaybackState(
    val currentItem: PdMediaItem? = null,
    val queue: List<PdMediaItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isTemporarySpeedActive: Boolean = false,
    val temporarySpeedMultiplier: Float? = null,
    val lastFrameStepPositionMs: Long? = null,
    val lastFrameStepDeltaMs: Long? = null,
    val repeatMode: PdRepeatMode = PdRepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val audioOnlyMode: Boolean = false,
    val aspectRatioMode: PdAspectRatioMode = PdAspectRatioMode.FIT,
    val decoderMode: PdDecoderMode = PdDecoderMode.AUTO,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val rotationDegrees: Int = 0,
    val audioTracks: List<PdTrackInfo> = emptyList(),
    val subtitleTracks: List<PdTrackInfo> = emptyList(),
    val activeSubtitleCues: List<String> = emptyList(),
    val externalSubtitleUri: Uri? = null,
    val externalSubtitleLabel: String? = null,
    val subtitleDelayMs: Long = 0L,
    val loadedSubtitleCues: List<PdSubtitleCueItem> = emptyList(),
    val abRepeatStartMs: Long? = null,
    val abRepeatEndMs: Long? = null,
    val sleepTimerRemainingSec: Int? = null,
    val error: PdPlayerError? = null,
    val lifecycleState: PdPlaybackLifecycleState = PdPlaybackLifecycleState.IDLE,
    val hasRenderedFirstFrame: Boolean = false
) {
    val errorMessage: String? get() = error?.message
}

sealed interface PdPlayerError {
    val message: String
    val cause: Throwable?

    data class SourceError(
        override val message: String,
        override val cause: Throwable? = null
    ) : PdPlayerError

    data class DecoderError(
        override val message: String,
        override val cause: Throwable? = null
    ) : PdPlayerError

    data class NetworkError(
        override val message: String,
        override val cause: Throwable? = null
    ) : PdPlayerError

    data class UnexpectedError(
        override val message: String,
        override val cause: Throwable? = null
    ) : PdPlayerError
}

sealed interface PdPlayerEvent {
    data class PlaybackStarted(val mediaId: String) : PdPlayerEvent
    data object PlaybackEnded : PdPlayerEvent
    data class DecoderInitialized(val decoderName: String, val isHardware: Boolean) : PdPlayerEvent
    data class ErrorOccurred(val error: PdPlayerError) : PdPlayerEvent
    data class FrameStepped(
        val forward: Boolean,
        val positionMs: Long,
        val stepMs: Long = 33L,
        val estimatedFps: Float = 0f
    ) : PdPlayerEvent
}

@OptIn(UnstableApi::class)
data class PdPlayerConfig(
    val defaultDecoderMode: PdDecoderMode = PdDecoderMode.AUTO,
    val userAgent: String = "PDPlayerCore/1.0 (Android)",
    val allowCrossProtocolRedirects: Boolean = true,
    val lowMemoryMode: Boolean = false,
    val autoPlayNext: Boolean = true,
    val batterySaverMode: Boolean = false,
    val enableExtensionRenderers: Boolean = true,
    val handleAudioFocus: Boolean = true,
    val handleAudioBecomingNoisy: Boolean = true,
    val wakeModeLocal: Boolean = true,
    val httpConnectTimeoutMs: Int = 15_000,
    val httpReadTimeoutMs: Int = 15_000,
    val backBufferDurationMs: Int = 10_000,
    val customDataSourceFactory: DataSource.Factory? = null,
    val manageAudioEffects: Boolean = true
)
