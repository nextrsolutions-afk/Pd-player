package com.example.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.media3.common.Player
import com.example.DecoderTelemetry
import com.example.data.local.vault.PinVerificationResult
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.DecoderMode
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PlaybackTrackInfo
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SubtitleStyleConfig
import com.example.playback.PlaybackUiState
import com.example.playback.toApp
import com.example.playback.toCore
import com.example.playback.toCorePlaybackUiConfig
import com.pdplayer.core.PdSubtitleCueItem
import com.pdplayer.ui.PdVideoPlayerView
import com.pdplayer.ui.findComponentActivity as coreFindComponentActivity

internal fun Context.findComponentActivity(): ComponentActivity? = coreFindComponentActivity()

@Composable
fun VideoPlayerScreen(
    playbackState: PlaybackUiState,
    player: Player?,
    preferences: PlayerPreferences,
    decoderTelemetry: DecoderTelemetry,
    isInPipMode: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onStepFrame: (Boolean) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetTempSpeed: (Float?) -> Unit,
    onSetRepeat: (RepeatModeOption) -> Unit,
    onCycleAspectRatio: (AspectRatioMode) -> Unit,
    onRotate90: () -> Unit,
    onSelectDecoder: (DecoderMode) -> Unit,
    onSelectAudioTrack: (PlaybackTrackInfo) -> Unit,
    onSelectSubtitleTrack: (PlaybackTrackInfo) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onUpdateSubtitleDelay: (Long) -> Unit,
    onUpdateSubtitleStyle: (SubtitleStyleConfig) -> Unit,
    onReapplySubtitleEncoding: (String) -> Unit,
    onSetAbA: () -> Unit,
    onSetAbB: () -> Unit,
    onClearAb: () -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onToggleAudioOnly: () -> Unit,
    onOpenAudioPlayer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onInspectVideo: (MediaItemModel) -> Unit,
    onSharePosition: (MediaItemModel, Long) -> Unit,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onRetry: () -> Unit = {},
    onSaveCustomSpeedPreset: ((Float) -> Unit)? = null,
    onRemoveCustomSpeedPreset: ((Float) -> Unit)? = null,
    onChangeLongPressSpeed: ((Float) -> Unit)? = null,
    onApplyEditedCues: ((List<PdSubtitleCueItem>, String) -> Unit)? = null,
    onExportSubtitles: ((String) -> Unit)? = null,
    aiSubtitleTabContent: (@Composable (onCloseSheet: () -> Unit) -> Unit)? = null,
    onOpenScenes: (() -> Unit)? = null,
    sceneCountBadge: Int = 0
) {
    PdVideoPlayerView(
        playbackState = playbackState.toCore(),
        player = player,
        uiConfig = preferences.toCorePlaybackUiConfig(),
        decoderTelemetry = decoderTelemetry.toCore(),
        isInPipMode = isInPipMode,
        onBack = onBack,
        onTogglePlayPause = onTogglePlayPause,
        onSeekTo = onSeekTo,
        onSeekBy = onSeekBy,
        onStepFrame = onStepFrame,
        onNext = onNext,
        onPrevious = onPrevious,
        onSetSpeed = onSetSpeed,
        onSetTempSpeed = onSetTempSpeed,
        onSetRepeat = { onSetRepeat(it.toApp()) },
        onCycleAspectRatio = { onCycleAspectRatio(it.toApp()) },
        onRotate90 = onRotate90,
        onSelectDecoder = { onSelectDecoder(it.toApp()) },
        onSelectAudioTrack = { onSelectAudioTrack(it.toApp()) },
        onSelectSubtitleTrack = { onSelectSubtitleTrack(it.toApp()) },
        onDisableSubtitles = onDisableSubtitles,
        onPickExternalSubtitle = onPickExternalSubtitle,
        onUpdateSubtitleDelay = onUpdateSubtitleDelay,
        onUpdateSubtitleStyle = { onUpdateSubtitleStyle(it.toApp()) },
        onReapplySubtitleEncoding = onReapplySubtitleEncoding,
        onSetAbA = onSetAbA,
        onSetAbB = onSetAbB,
        onClearAb = onClearAb,
        onStartSleepTimer = onStartSleepTimer,
        onCancelSleepTimer = onCancelSleepTimer,
        onCaptureScreenshot = onCaptureScreenshot,
        onToggleAudioOnly = onToggleAudioOnly,
        onOpenAudioPlayer = onOpenAudioPlayer,
        onOpenEqualizer = onOpenEqualizer,
        onInspectVideo = playbackState.currentItem?.let { current ->
            { _ -> onInspectVideo(current) }
        },
        onSharePosition = playbackState.currentItem?.let { current ->
            { _, posMs -> onSharePosition(current, posMs) }
        },
        onRetry = onRetry,
        onSaveCustomSpeedPreset = onSaveCustomSpeedPreset,
        onRemoveCustomSpeedPreset = onRemoveCustomSpeedPreset,
        onChangeLongPressSpeed = onChangeLongPressSpeed,
        onApplyEditedCues = onApplyEditedCues,
        onExportSubtitles = onExportSubtitles,
        aiSubtitleTabContent = aiSubtitleTabContent,
        onOpenScenes = onOpenScenes,
        sceneCountBadge = sceneCountBadge,
        pinUnlockDialog = { onUnlocked, onDismiss ->
            PlaybackPinUnlockDialog(
                onVerify = onVerifyPin,
                onUnlocked = onUnlocked,
                onDismiss = onDismiss
            )
        }
    )
}
