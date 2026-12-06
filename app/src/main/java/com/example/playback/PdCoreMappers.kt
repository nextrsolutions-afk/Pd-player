package com.example.playback

import com.example.DecoderTelemetry
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PlaybackTrackInfo
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SubtitleStyleConfig
import com.pdplayer.core.PdAspectRatioMode
import com.pdplayer.core.PdAudioFxConfig
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdDecoderTelemetry
import com.pdplayer.core.PdGestureConfig
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdMediaType
import com.pdplayer.core.PdPlaybackLifecycleState
import com.pdplayer.core.PdPlaybackState
import com.pdplayer.core.PdPlaybackUiConfig
import com.pdplayer.core.PdPlayerError
import com.pdplayer.core.PdRepeatMode
import com.pdplayer.core.PdSubtitleStyleConfig
import com.pdplayer.core.PdTrackInfo

fun DecoderMode.toCore(): PdDecoderMode = when (this) {
    DecoderMode.AUTO -> PdDecoderMode.AUTO
    DecoderMode.HARDWARE -> PdDecoderMode.HARDWARE
    DecoderMode.SOFTWARE -> PdDecoderMode.SOFTWARE
}

fun PdDecoderMode.toApp(): DecoderMode = when (this) {
    PdDecoderMode.AUTO -> DecoderMode.AUTO
    PdDecoderMode.HARDWARE -> DecoderMode.HARDWARE
    PdDecoderMode.SOFTWARE -> DecoderMode.SOFTWARE
}

fun AspectRatioMode.toCore(): PdAspectRatioMode = when (this) {
    AspectRatioMode.FIT -> PdAspectRatioMode.FIT
    AspectRatioMode.FILL -> PdAspectRatioMode.FILL
    AspectRatioMode.STRETCH -> PdAspectRatioMode.STRETCH
    AspectRatioMode.CROP -> PdAspectRatioMode.CROP
    AspectRatioMode.RATIO_16_9 -> PdAspectRatioMode.RATIO_16_9
    AspectRatioMode.RATIO_4_3 -> PdAspectRatioMode.RATIO_4_3
    AspectRatioMode.ORIGINAL -> PdAspectRatioMode.ORIGINAL
}

fun PdAspectRatioMode.toApp(): AspectRatioMode = when (this) {
    PdAspectRatioMode.FIT -> AspectRatioMode.FIT
    PdAspectRatioMode.FILL -> AspectRatioMode.FILL
    PdAspectRatioMode.STRETCH -> AspectRatioMode.STRETCH
    PdAspectRatioMode.CROP -> AspectRatioMode.CROP
    PdAspectRatioMode.RATIO_16_9 -> AspectRatioMode.RATIO_16_9
    PdAspectRatioMode.RATIO_4_3 -> AspectRatioMode.RATIO_4_3
    PdAspectRatioMode.ORIGINAL -> AspectRatioMode.ORIGINAL
}

fun RepeatModeOption.toCore(): PdRepeatMode = when (this) {
    RepeatModeOption.OFF -> PdRepeatMode.OFF
    RepeatModeOption.ONE -> PdRepeatMode.ONE
    RepeatModeOption.ALL -> PdRepeatMode.ALL
}

fun PdRepeatMode.toApp(): RepeatModeOption = when (this) {
    PdRepeatMode.OFF -> RepeatModeOption.OFF
    PdRepeatMode.ONE -> RepeatModeOption.ONE
    PdRepeatMode.ALL -> RepeatModeOption.ALL
}

fun MediaType.toCore(): PdMediaType = when (this) {
    MediaType.VIDEO -> PdMediaType.VIDEO
    MediaType.AUDIO -> PdMediaType.AUDIO
}

fun PdMediaType.toApp(): MediaType = when (this) {
    PdMediaType.VIDEO -> MediaType.VIDEO
    PdMediaType.AUDIO -> MediaType.AUDIO
}

fun MediaItemModel.toCore(): PdMediaItem = PdMediaItem(
    id = id,
    uri = uri,
    title = title,
    displayName = displayName,
    mediaType = mediaType.toCore(),
    folderName = folderName,
    absolutePath = absolutePath,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    width = width,
    height = height,
    mimeType = mimeType,
    artist = artist,
    album = album,
    albumId = albumId,
    isPrivate = isPrivate,
    isNetworkStream = isNetworkStream
)

fun PdMediaItem.toApp(): MediaItemModel = MediaItemModel(
    id = id,
    uri = uri,
    title = title,
    displayName = displayName,
    mediaType = mediaType.toApp(),
    folderName = folderName,
    folderPath = absolutePath?.substringBeforeLast('/') ?: "",
    absolutePath = absolutePath,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    dateAddedSec = 0L,
    width = width,
    height = height,
    mimeType = mimeType,
    artist = artist,
    album = album,
    albumId = albumId,
    isPrivate = isPrivate,
    isNetworkStream = isNetworkStream
)

fun PlaybackTrackInfo.toCore(): PdTrackInfo = PdTrackInfo(
    groupIndex = groupIndex,
    trackIndex = trackIndex,
    label = label,
    language = language,
    codec = codec,
    channelCount = channelCount,
    sampleRate = sampleRate,
    bitrate = bitrate,
    isSelected = isSelected,
    isSupported = isSupported
)

fun PdTrackInfo.toApp(): PlaybackTrackInfo = PlaybackTrackInfo(
    groupIndex = groupIndex,
    trackIndex = trackIndex,
    label = label,
    language = language,
    codec = codec,
    channelCount = channelCount,
    sampleRate = sampleRate,
    bitrate = bitrate,
    isSelected = isSelected,
    isSupported = isSupported
)

fun AudioFxConfig.toCore(): PdAudioFxConfig = PdAudioFxConfig(
    equalizerEnabled = equalizerEnabled,
    presetName = presetName,
    bandLevelsMb = bandLevelsMb,
    bassBoostStrength = bassBoostStrength,
    virtualizerStrength = virtualizerStrength,
    trebleBoostLevel = trebleBoostLevel,
    volumeBoostPercent = volumeBoostPercent,
    leftRightBalance = leftRightBalance,
    monoAudioEnabled = monoAudioEnabled,
    dialogueClarityEnabled = dialogueClarityEnabled,
    audioNormalizationEnabled = audioNormalizationEnabled,
    noiseReductionEnabled = noiseReductionEnabled
)

fun GestureConfig.toCore(): PdGestureConfig = PdGestureConfig(
    swipeBrightnessEnabled = swipeBrightnessEnabled,
    swipeVolumeEnabled = swipeVolumeEnabled,
    horizontalSeekEnabled = horizontalSeekEnabled,
    doubleTapSeekEnabled = doubleTapSeekEnabled,
    doubleTapPlayPauseEnabled = doubleTapPlayPauseEnabled,
    pinchToZoomEnabled = pinchToZoomEnabled,
    longPressSpeedEnabled = longPressSpeedEnabled,
    subtitleSwipeEnabled = subtitleSwipeEnabled,
    gestureSensitivity = gestureSensitivity,
    doubleTapSeekSeconds = doubleTapSeekSeconds,
    longPressSpeedMultiplier = longPressSpeedMultiplier,
    kidsLockEnabled = kidsLockEnabled
)

fun SubtitleStyleConfig.toCore(): PdSubtitleStyleConfig = PdSubtitleStyleConfig(
    fontSizeSp = fontSizeSp,
    textColorArgb = textColorArgb,
    backgroundColorArgb = backgroundColorArgb,
    edgeOutlineEnabled = edgeOutlineEnabled,
    bottomMarginFraction = bottomMarginFraction,
    encodingCharset = encodingCharset,
    defaultDelayMs = defaultDelayMs,
    autoDetectExternalSubtitles = autoDetectExternalSubtitles
)

fun PdSubtitleStyleConfig.toApp(): SubtitleStyleConfig = SubtitleStyleConfig(
    fontSizeSp = fontSizeSp,
    textColorArgb = textColorArgb,
    backgroundColorArgb = backgroundColorArgb,
    edgeOutlineEnabled = edgeOutlineEnabled,
    bottomMarginFraction = bottomMarginFraction,
    encodingCharset = encodingCharset,
    defaultDelayMs = defaultDelayMs,
    autoDetectExternalSubtitles = autoDetectExternalSubtitles
)

fun PlayerPreferences.toCorePlaybackUiConfig(): PdPlaybackUiConfig = PdPlaybackUiConfig(
    autoRotateEnabled = autoRotateEnabled,
    keepScreenOn = keepScreenOn,
    screenTimeoutOverrideSeconds = screenTimeoutOverrideSeconds,
    batterySaverMode = batterySaverMode,
    toolbarShowScreenshot = toolbarShowScreenshot,
    toolbarShowFrameStep = toolbarShowFrameStep,
    toolbarShowAbRepeat = toolbarShowAbRepeat,
    toolbarShowAudioOnly = toolbarShowAudioOnly,
    toolbarShowPip = toolbarShowPip,
    playbackPinLockEnabled = privacy.playbackPinLockEnabled,
    hasPinConfigured = privacy.hasPinConfigured,
    customSpeedPresets = customSpeedPresets,
    gestures = gestures.toCore(),
    subtitles = subtitles.toCore()
)

fun PlaybackUiState.toCore(): PdPlaybackState = PdPlaybackState(
    currentItem = currentItem?.toCore(),
    queue = queue.map { it.toCore() },
    currentIndex = currentIndex,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
    positionMs = positionMs,
    durationMs = durationMs,
    playbackSpeed = playbackSpeed,
    isTemporarySpeedActive = isTemporarySpeedActive,
    temporarySpeedMultiplier = temporarySpeedMultiplier,
    lastFrameStepPositionMs = lastFrameStepPositionMs,
    lastFrameStepDeltaMs = lastFrameStepDeltaMs,
    repeatMode = repeatMode.toCore(),
    shuffleEnabled = shuffleEnabled,
    audioOnlyMode = audioOnlyMode,
    aspectRatioMode = aspectRatioMode.toCore(),
    decoderMode = decoderMode.toCore(),
    videoWidth = videoWidth,
    videoHeight = videoHeight,
    rotationDegrees = rotationDegrees,
    audioTracks = audioTracks.map { it.toCore() },
    subtitleTracks = subtitleTracks.map { it.toCore() },
    activeSubtitleCues = activeSubtitleCues,
    loadedSubtitleCues = loadedSubtitleCues,
    externalSubtitleUri = externalSubtitleUri,
    externalSubtitleLabel = externalSubtitleLabel,
    subtitleDelayMs = subtitleDelayMs,
    abRepeatStartMs = abRepeatStartMs,
    abRepeatEndMs = abRepeatEndMs,
    sleepTimerRemainingSec = sleepTimerRemainingSec,
    error = errorMessage?.let { PdPlayerError.UnexpectedError(it) },
    lifecycleState = lifecycleState,
    hasRenderedFirstFrame = hasRenderedFirstFrame
)

fun PdPlaybackState.toApp(
    resolveItem: (PdMediaItem) -> MediaItemModel = { it.toApp() }
): PlaybackUiState = PlaybackUiState(
    currentItem = currentItem?.let(resolveItem),
    queue = queue.map(resolveItem),
    currentIndex = currentIndex,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
    positionMs = positionMs,
    durationMs = durationMs,
    playbackSpeed = playbackSpeed,
    isTemporarySpeedActive = isTemporarySpeedActive,
    temporarySpeedMultiplier = temporarySpeedMultiplier,
    lastFrameStepPositionMs = lastFrameStepPositionMs,
    lastFrameStepDeltaMs = lastFrameStepDeltaMs,
    repeatMode = repeatMode.toApp(),
    shuffleEnabled = shuffleEnabled,
    audioOnlyMode = audioOnlyMode,
    aspectRatioMode = aspectRatioMode.toApp(),
    decoderMode = decoderMode.toApp(),
    videoWidth = videoWidth,
    videoHeight = videoHeight,
    rotationDegrees = rotationDegrees,
    audioTracks = audioTracks.map { it.toApp() },
    subtitleTracks = subtitleTracks.map { it.toApp() },
    activeSubtitleCues = activeSubtitleCues,
    loadedSubtitleCues = loadedSubtitleCues,
    externalSubtitleUri = externalSubtitleUri,
    externalSubtitleLabel = externalSubtitleLabel,
    subtitleDelayMs = subtitleDelayMs,
    abRepeatStartMs = abRepeatStartMs,
    abRepeatEndMs = abRepeatEndMs,
    sleepTimerRemainingSec = sleepTimerRemainingSec,
    errorMessage = errorMessage,
    lifecycleState = lifecycleState,
    hasRenderedFirstFrame = hasRenderedFirstFrame
)

fun DecoderTelemetry.toCore(): PdDecoderTelemetry = PdDecoderTelemetry(
    videoDecoderName = videoDecoderName,
    audioDecoderName = audioDecoderName,
    isHardwareVideoDecoder = isHardwareVideoDecoder,
    frameRate = frameRate,
    videoBitrate = videoBitrate
)
