package com.example.domain.model

data class GestureConfig(
    val swipeBrightnessEnabled: Boolean = true,
    val swipeVolumeEnabled: Boolean = true,
    val horizontalSeekEnabled: Boolean = true,
    val doubleTapSeekEnabled: Boolean = true,
    val doubleTapPlayPauseEnabled: Boolean = true,
    val pinchToZoomEnabled: Boolean = true,
    val longPressSpeedEnabled: Boolean = true,
    val subtitleSwipeEnabled: Boolean = true,
    val gestureSensitivity: Float = 1.0f, // 0.5x to 2.0x
    val doubleTapSeekSeconds: Int = 10,
    val longPressSpeedMultiplier: Float = 2.0f,
    val kidsLockEnabled: Boolean = false
)

data class SubtitleStyleConfig(
    val fontSizeSp: Float = 18f,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val backgroundColorArgb: Int = 0x88000000.toInt(),
    val edgeOutlineEnabled: Boolean = true,
    val bottomMarginFraction: Float = 0.08f,
    val encodingCharset: String = "UTF-8",
    val defaultDelayMs: Long = 0L,
    val autoDetectExternalSubtitles: Boolean = true
)

data class AudioFxConfig(
    val equalizerEnabled: Boolean = false,
    val presetName: String = "Flat",
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,     // 0..1000
    val virtualizerStrength: Int = 0,   // 0..1000
    val trebleBoostLevel: Int = 0,      // 0..100
    val volumeBoostPercent: Int = 0,    // 0..100 (soft-limited gain)
    val leftRightBalance: Float = 0f,   // -1.0 (Left) .. +1.0 (Right)
    val monoAudioEnabled: Boolean = false,
    val dialogueClarityEnabled: Boolean = false,
    val audioNormalizationEnabled: Boolean = false,
    val noiseReductionEnabled: Boolean = false
)

data class PrivacyConfig(
    val hasPinConfigured: Boolean = false,
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val appLockTimeoutSeconds: Int = 30,
    val lockScreenPrivacyEnabled: Boolean = false,
    val playbackPinLockEnabled: Boolean = false,
    val failedPinAttempts: Int = 0,
    val pinLockoutUntilMs: Long = 0L,
    val confirmBeforeSharingFiles: Boolean = true
)

data class StorageAndBackupConfig(
    val maxCacheLimitMb: Int = 256,
    val autoCleanTempCache: Boolean = true,
    val activityLogRetentionDays: Int = 30,
    val autoBackupEnabled: Boolean = false,
    val autoBackupFrequencyDays: Int = 7,
    val autoBackupDestinationUri: String? = null,
    val lastBackupTimestampMs: Long = 0L,
    val lastBackupStatus: String = "Never",
    val lastBackupChecksum: String = ""
)

data class PlayerPreferences(
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val defaultPlaybackSpeed: Float = 1.0f,
    val defaultAspectRatio: AspectRatioMode = AspectRatioMode.FIT,
    val autoPlayNext: Boolean = true,
    val resumePlayback: Boolean = true,
    val autoRotateEnabled: Boolean = true,
    val keepScreenOn: Boolean = true,
    val screenTimeoutOverrideSeconds: Int = 0, // 0 = follow system when paused
    val batterySaverMode: Boolean = false,
    val lowMemoryMode: Boolean = false,
    val themeStyle: PlayerThemeStyle = PlayerThemeStyle.MIDNIGHT_CINEMA,
    val viewLayoutMode: ViewLayoutMode = ViewLayoutMode.GRID,
    val sortField: SortField = SortField.DATE,
    val sortOrder: SortOrder = SortOrder.DESC,
    val showHiddenFolders: Boolean = false,
    val toolbarShowScreenshot: Boolean = true,
    val toolbarShowFrameStep: Boolean = true,
    val toolbarShowAbRepeat: Boolean = true,
    val toolbarShowAudioOnly: Boolean = true,
    val toolbarShowPip: Boolean = true,
    val sceneDetectionEnabled: Boolean = true,
    val customSpeedPresets: List<Float> = emptyList(),
    val gestures: GestureConfig = GestureConfig(),
    val subtitles: SubtitleStyleConfig = SubtitleStyleConfig(),
    val audioFx: AudioFxConfig = AudioFxConfig(),
    val privacy: PrivacyConfig = PrivacyConfig(),
    val management: StorageAndBackupConfig = StorageAndBackupConfig()
)
