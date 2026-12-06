package com.pdplayer.ui

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.drawable.Icon as AndroidIcon
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.toRect
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pdplayer.core.PdAspectRatioMode
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdDecoderTelemetry
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdPlaybackLifecycleState
import com.pdplayer.core.PdPlaybackState
import com.pdplayer.core.PdPlaybackUiConfig
import com.pdplayer.core.PdRepeatMode
import com.pdplayer.core.PdSubtitleCueItem
import com.pdplayer.core.PdSubtitleStyleConfig
import com.pdplayer.core.PdTrackInfo
import kotlinx.coroutines.delay

private const val ACTION_PIP_CONTROL = "com.pdplayer.ui.PIP_CONTROL"
private const val EXTRA_PIP_CMD = "pip_cmd"
private const val PIP_CMD_PLAY_PAUSE = 1
private const val PIP_CMD_NEXT = 2
private const val PIP_CMD_PREV = 3

@RequiresApi(Build.VERSION_CODES.O)
fun buildPdPipParams(
    context: Context,
    isPlaying: Boolean,
    isLocked: Boolean,
    videoWidth: Int,
    videoHeight: Int,
    rotationDegrees: Int = 0,
    sourceRect: android.graphics.Rect? = null
): PictureInPictureParams {
    val builder = PictureInPictureParams.Builder()
    val rawW = videoWidth.takeIf { it > 0 } ?: 16
    val rawH = videoHeight.takeIf { it > 0 } ?: 9
    val rotated = kotlin.math.abs(rotationDegrees % 180) == 90
    val w = if (rotated) rawH else rawW
    val h = if (rotated) rawW else rawH
    val ratio = (w.toFloat() / h.toFloat()).coerceIn(0.45f, 2.35f)
    val safeW = (ratio * 1000).toInt().coerceAtLeast(100)
    builder.setAspectRatio(Rational(safeW, 1000))
    if (sourceRect != null && !sourceRect.isEmpty && sourceRect.width() > 0 && sourceRect.height() > 0) {
        builder.setSourceRectHint(sourceRect)
    }

    val prevIcon = AndroidIcon.createWithResource(context, android.R.drawable.ic_media_previous)
    val toggleIcon = AndroidIcon.createWithResource(
        context,
        if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
    )
    val nextIcon = AndroidIcon.createWithResource(context, android.R.drawable.ic_media_next)

    val prevAction = RemoteAction(
        prevIcon,
        "Previous",
        "Previous video",
        PendingIntent.getBroadcast(
            context,
            3,
            Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_CMD, PIP_CMD_PREV),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    )
    val playPauseAction = RemoteAction(
        toggleIcon,
        if (isPlaying) "Pause" else "Play",
        "Toggle playback",
        PendingIntent.getBroadcast(
            context,
            1,
            Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_CMD, PIP_CMD_PLAY_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    )
    val nextAction = RemoteAction(
        nextIcon,
        "Next",
        "Next video",
        PendingIntent.getBroadcast(
            context,
            2,
            Intent(ACTION_PIP_CONTROL).setPackage(context.packageName).putExtra(EXTRA_PIP_CMD, PIP_CMD_NEXT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    )
    builder.setActions(listOf(prevAction, playPauseAction, nextAction))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(isPlaying && !isLocked)
        builder.setSeamlessResizeEnabled(true)
    }
    return builder.build()
}

private enum class PlayerOrientationLock(val label: String) {
    AUTO("Auto"),
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait")
}

private object MxPlayerColors {
    val Cyan = Color(0xFF00E5FF)
    val Violet = Color(0xFFA78BFA)
    val Emerald = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Coral = Color(0xFFFF5277)
    val Sky = Color(0xFF38BDF8)
}

fun Context.findComponentActivity(): ComponentActivity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(UnstableApi::class)
@Composable
fun PdVideoPlayerView(
    playbackState: PdPlaybackState,
    player: Player?,
    uiConfig: PdPlaybackUiConfig = PdPlaybackUiConfig(),
    decoderTelemetry: PdDecoderTelemetry = PdDecoderTelemetry(),
    isInPipMode: Boolean = false,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onStepFrame: (Boolean) -> Unit = {},
    onNext: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
    onSetTempSpeed: (Float?) -> Unit = {},
    onSetRepeat: (PdRepeatMode) -> Unit = {},
    onCycleAspectRatio: (PdAspectRatioMode) -> Unit = {},
    onRotate90: () -> Unit = {},
    onSelectDecoder: (PdDecoderMode) -> Unit = {},
    onSelectAudioTrack: (PdTrackInfo) -> Unit = {},
    onSelectSubtitleTrack: (PdTrackInfo) -> Unit = {},
    onDisableSubtitles: () -> Unit = {},
    onPickExternalSubtitle: () -> Unit = {},
    onUpdateSubtitleDelay: (Long) -> Unit = {},
    onUpdateSubtitleStyle: (PdSubtitleStyleConfig) -> Unit = {},
    onReapplySubtitleEncoding: (String) -> Unit = {},
    onSetAbA: () -> Unit = {},
    onSetAbB: () -> Unit = {},
    onClearAb: () -> Unit = {},
    onStartSleepTimer: (Int) -> Unit = {},
    onCancelSleepTimer: () -> Unit = {},
    onCaptureScreenshot: () -> Unit = {},
    onToggleAudioOnly: () -> Unit = {},
    onOpenAudioPlayer: () -> Unit = {},
    onOpenEqualizer: (() -> Unit)? = null,
    onInspectVideo: ((PdMediaItem) -> Unit)? = null,
    onSharePosition: ((PdMediaItem, Long) -> Unit)? = null,
    onRetry: () -> Unit = {},
    onSaveCustomSpeedPreset: ((Float) -> Unit)? = null,
    onRemoveCustomSpeedPreset: ((Float) -> Unit)? = null,
    onChangeLongPressSpeed: ((Float) -> Unit)? = null,
    onApplyEditedCues: ((List<PdSubtitleCueItem>, String) -> Unit)? = null,
    onExportSubtitles: ((String) -> Unit)? = null,
    aiSubtitleTabContent: (@Composable (onCloseSheet: () -> Unit) -> Unit)? = null,
    onOpenScenes: (() -> Unit)? = null,
    sceneCountBadge: Int = 0,
    pinUnlockDialog: (@Composable (onUnlocked: () -> Unit, onDismiss: () -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var isLocked by rememberSaveable(uiConfig.gestures.kidsLockEnabled) {
        mutableStateOf(uiConfig.gestures.kidsLockEnabled)
    }
    var controlsVisible by rememberSaveable(uiConfig.gestures.kidsLockEnabled) {
        mutableStateOf(!uiConfig.gestures.kidsLockEnabled)
    }
    var isKidsLockActive by rememberSaveable(uiConfig.gestures.kidsLockEnabled) {
        mutableStateOf(uiConfig.gestures.kidsLockEnabled)
    }
    var orientationLockName by rememberSaveable { mutableStateOf(PlayerOrientationLock.AUTO.name) }
    val orientationLock = remember(orientationLockName) {
        PlayerOrientationLock.entries.firstOrNull { it.name == orientationLockName } ?: PlayerOrientationLock.AUTO
    }
    var showRemainingDuration by rememberSaveable { mutableStateOf(false) }

    var showUnlockButtonBriefly by remember { mutableStateOf(false) }
    var showPinUnlockDialog by remember { mutableStateOf(false) }
    var kidsCornerStep by remember { mutableIntStateOf(0) }
    var kidsRipples by remember { mutableStateOf<List<Triple<Long, Offset, Color>>>(emptyList()) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableIntStateOf(0) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    var hudText by remember { mutableStateOf<String?>(null) }
    var doubleTapSeekIndicator by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    val initialWindowBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    var brightnessLevel by remember(activity) {
        mutableFloatStateOf(if (initialWindowBrightness in 0f..1f) initialWindowBrightness else 0.5f)
    }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volumeLevel by remember(audioManager) {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume)
    }
    var seekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }
    var isSliderScrubbing by remember { mutableStateOf(false) }
    var isLongPressBoost by remember { mutableStateOf(false) }
    var isBrightnessHud by remember { mutableStateOf(false) }
    var isVolumeHud by remember { mutableStateOf(false) }
    var lastUnmutedVolume by remember { mutableFloatStateOf(0.5f) }
    var showFrameStepHud by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    fun bumpInteraction() {
        interactionNonce++
    }

    LaunchedEffect(isInPipMode, isLocked) {
        if (!isInPipMode && !isLocked) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(activity, uiConfig.autoRotateEnabled, orientationLock) {
        activity?.requestedOrientation = when (orientationLock) {
            PlayerOrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlayerOrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            PlayerOrientationLock.AUTO -> if (uiConfig.autoRotateEnabled) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = initialWindowBrightness
                win.attributes = lp
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(
        activity,
        uiConfig.keepScreenOn,
        uiConfig.screenTimeoutOverrideSeconds,
        playbackState.isPlaying
    ) {
        val win = activity?.window ?: return@LaunchedEffect
        if (!uiConfig.keepScreenOn) {
            win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return@LaunchedEffect
        }
        if (playbackState.isPlaying) {
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            val overrideSec = uiConfig.screenTimeoutOverrideSeconds
            if (overrideSec <= 0) {
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                delay(overrideSec * 1000L)
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    LaunchedEffect(
        controlsVisible,
        playbackState.isPlaying,
        showTrackSheet,
        showSubtitleSheet,
        showSpeedSheet,
        isSliderScrubbing,
        interactionNonce
    ) {
        if (controlsVisible && playbackState.isPlaying && !showTrackSheet && !showSubtitleSheet && !showSpeedSheet && !isSliderScrubbing) {
            delay(4000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(hudText, isBrightnessHud, isVolumeHud, isLongPressBoost, seekPreviewMs) {
        if ((hudText != null || isBrightnessHud || isVolumeHud) && !isLongPressBoost && seekPreviewMs == null) {
            delay(1100L)
            hudText = null
            isBrightnessHud = false
            isVolumeHud = false
        }
    }

    LaunchedEffect(doubleTapSeekIndicator) {
        if (doubleTapSeekIndicator != null) {
            delay(750L)
            doubleTapSeekIndicator = null
        }
    }

    LaunchedEffect(playbackState.lastFrameStepPositionMs, playbackState.lastFrameStepDeltaMs, playbackState.isPlaying) {
        if (playbackState.isPlaying) {
            showFrameStepHud = false
        } else if (playbackState.lastFrameStepPositionMs != null && playbackState.lastFrameStepDeltaMs != null) {
            showFrameStepHud = true
            delay(2600L)
            showFrameStepHud = false
        }
    }

    LaunchedEffect(showUnlockButtonBriefly) {
        if (showUnlockButtonBriefly) {
            delay(3000L)
            showUnlockButtonBriefly = false
        }
    }

    LaunchedEffect(kidsRipples.size) {
        if (kidsRipples.isNotEmpty()) {
            delay(750L)
            val cutoff = System.currentTimeMillis() - 700L
            kidsRipples = kidsRipples.filter { it.first > cutoff }
        }
    }
    LaunchedEffect(kidsCornerStep) {
        if (kidsCornerStep > 0) {
            delay(4500L)
            kidsCornerStep = 0
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        DisposableEffect(player) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != ACTION_PIP_CONTROL) return
                    when (intent.getIntExtra(EXTRA_PIP_CMD, 0)) {
                        PIP_CMD_PLAY_PAUSE -> onTogglePlayPause()
                        PIP_CMD_NEXT -> onNext()
                        PIP_CMD_PREV -> onPrevious()
                    }
                }
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(ACTION_PIP_CONTROL),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    LaunchedEffect(playbackState.audioOnlyMode) {
        if (playbackState.audioOnlyMode) {
            onOpenAudioPlayer()
        }
    }

    BackHandler(enabled = !isInPipMode) {
        if (isLocked) {
            if (isKidsLockActive) {
                kidsRipples = (kidsRipples.takeLast(8) + Triple(System.currentTimeMillis(), Offset(240f, 240f), Color(0xFF00E5FF)))
            } else {
                showUnlockButtonBriefly = true
            }
        } else {
            onBack()
        }
    }

    fun requestUnlock() {
        if (uiConfig.playbackPinLockEnabled && uiConfig.hasPinConfigured && pinUnlockDialog != null) {
            showPinUnlockDialog = true
        } else {
            isLocked = false
            controlsVisible = true
            bumpInteraction()
        }
    }

    var pipSourceRect by remember { mutableStateOf<android.graphics.Rect?>(null) }

    fun enterPipNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = buildPdPipParams(
                context = context,
                isPlaying = playbackState.isPlaying,
                isLocked = isLocked,
                videoWidth = playbackState.videoWidth,
                videoHeight = playbackState.videoHeight,
                rotationDegrees = playbackState.rotationDegrees,
                sourceRect = pipSourceRect
            )
            runCatching { activity?.enterPictureInPictureMode(params) }
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        LaunchedEffect(
            playbackState.isPlaying,
            isLocked,
            playbackState.videoWidth,
            playbackState.videoHeight,
            playbackState.rotationDegrees,
            pipSourceRect
        ) {
            val params = buildPdPipParams(
                context = context,
                isPlaying = playbackState.isPlaying,
                isLocked = isLocked,
                videoWidth = playbackState.videoWidth,
                videoHeight = playbackState.videoHeight,
                rotationDegrees = playbackState.rotationDegrees,
                sourceRect = pipSourceRect
            )
            runCatching { activity?.setPictureInPictureParams(params) }
        }
        DisposableEffect(activity) {
            onDispose {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        activity?.setPictureInPictureParams(
                            PictureInPictureParams.Builder()
                                .setAutoEnterEnabled(false)
                                .build()
                        )
                    }
                }
            }
        }
    }

    val resizeMode = when (playbackState.aspectRatioMode) {
        PdAspectRatioMode.FIT, PdAspectRatioMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        PdAspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        PdAspectRatioMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        PdAspectRatioMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        PdAspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        PdAspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
    }

    val pipModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Modifier.onGloballyPositioned { coords ->
            val rect = coords.boundsInWindow().toAndroidRectF().toRect()
            if (pipSourceRect != rect) {
                pipSourceRect = rect
            }
        }
    } else Modifier

    val edgeMarginPx = with(LocalDensity.current) { 24.dp.toPx() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(pipModifier)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (isInPipMode || isLocked || showTrackSheet || showSubtitleSheet || showSpeedSheet || showPinUnlockDialog) {
                    return@onPreviewKeyEvent false
                }
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val stepMs = uiConfig.gestures.doubleTapSeekSeconds * 1000L
                when (keyEvent.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause -> {
                        onTogglePlayPause()
                        controlsVisible = true
                        bumpInteraction()
                        hudText = if (playbackState.isPlaying) "Paused" else "Playing"
                        true
                    }
                    Key.DirectionLeft, Key.J -> {
                        onSeekBy(-stepMs)
                        controlsVisible = true
                        bumpInteraction()
                        doubleTapSeekIndicator = false to uiConfig.gestures.doubleTapSeekSeconds
                        true
                    }
                    Key.DirectionRight, Key.L -> {
                        onSeekBy(stepMs)
                        controlsVisible = true
                        bumpInteraction()
                        doubleTapSeekIndicator = true to uiConfig.gestures.doubleTapSeekSeconds
                        true
                    }
                    Key.DirectionUp -> {
                        val step = (1f / maxVolume).coerceAtLeast(0.05f)
                        volumeLevel = (volumeLevel + step).coerceIn(0f, 1f)
                        if (volumeLevel > 0f) lastUnmutedVolume = volumeLevel
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeLevel * maxVolume).toInt().coerceIn(0, maxVolume), 0)
                        isVolumeHud = true
                        isBrightnessHud = false
                        hudText = null
                        true
                    }
                    Key.DirectionDown -> {
                        val step = (1f / maxVolume).coerceAtLeast(0.05f)
                        volumeLevel = (volumeLevel - step).coerceIn(0f, 1f)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeLevel * maxVolume).toInt().coerceIn(0, maxVolume), 0)
                        isVolumeHud = true
                        isBrightnessHud = false
                        hudText = null
                        true
                    }
                    Key.M -> {
                        if (volumeLevel > 0f) {
                            lastUnmutedVolume = volumeLevel
                            volumeLevel = 0f
                        } else {
                            volumeLevel = lastUnmutedVolume.coerceAtLeast(0.25f)
                        }
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeLevel * maxVolume).toInt().coerceIn(0, maxVolume), 0)
                        isVolumeHud = true
                        isBrightnessHud = false
                        hudText = null
                        true
                    }
                    Key.F, Key.C -> {
                        controlsVisible = !controlsVisible
                        bumpInteraction()
                        true
                    }
                    Key.Comma -> {
                        onStepFrame(false)
                        controlsVisible = true
                        bumpInteraction()
                        true
                    }
                    Key.Period -> {
                        onStepFrame(true)
                        controlsVisible = true
                        bumpInteraction()
                        true
                    }
                    else -> false
                }
            }
            .testTag("video_player_screen")
    ) {
        val boxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val isWidePlayer = maxWidth >= 560.dp

        val useTextureSurface = (playbackState.rotationDegrees % 360) != 0 || zoomScale > 1.01f
        val viewModifier = if (useTextureSurface) {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                    rotationZ = playbackState.rotationDegrees.toFloat()
                }
        } else {
            Modifier.fillMaxSize()
        }

        androidx.compose.runtime.key(useTextureSurface) {
            val layoutRes = if (useTextureSurface) {
                R.layout.pd_texture_player_view
            } else {
                R.layout.pd_surface_player_view
            }
            AndroidView(
                factory = { ctx ->
                    val inflated = runCatching {
                        LayoutInflater.from(ctx).inflate(layoutRes, null, false) as? PlayerView
                    }.getOrNull()
                    (inflated ?: PlayerView(ctx)).apply {
                        useController = false
                        subtitleView?.visibility = View.GONE
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setKeepContentOnPlayerReset(false)
                        this.player = player
                        this.resizeMode = resizeMode
                    }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = viewModifier
            )
        }

        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (!isLocked && (event.type == PointerEventType.Enter || event.type == PointerEventType.Move)) {
                                    controlsVisible = true
                                    bumpInteraction()
                                }
                            }
                        }
                    }
                    .pointerInput(isLocked, uiConfig.gestures.pinchToZoomEnabled) {
                        if (!isLocked && uiConfig.gestures.pinchToZoomEnabled) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                if (zoom != 1f || zoomScale > 1.02f) {
                                    val nextScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = nextScale
                                    panOffset = if (nextScale <= 1.01f) {
                                        zoomScale = 1f
                                        Offset.Zero
                                    } else {
                                        Offset(
                                            x = (panOffset.x + pan.x).coerceIn(-boxWidthPx * 0.5f, boxWidthPx * 0.5f),
                                            y = (panOffset.y + pan.y).coerceIn(-boxHeightPx * 0.5f, boxHeightPx * 0.5f)
                                        )
                                    }
                                    hudText = "Zoom ${"%.1f".format(zoomScale)}x"
                                }
                            }
                        }
                    }
                    .pointerInput(isLocked, isKidsLockActive, uiConfig.gestures) {
                        val rippleColors = listOf(
                            Color(0xFF00E5FF),
                            Color(0xFFFFB300),
                            Color(0xFFFF4081),
                            Color(0xFF69F0AE),
                            Color(0xFF7C4DFF)
                        )
                        detectTapGestures(
                            onTap = { tapOffset ->
                                if (isLocked) {
                                    if (isKidsLockActive) {
                                        val now = System.currentTimeMillis()
                                        val color = rippleColors[(kidsRipples.size) % rippleColors.size]
                                        kidsRipples = (kidsRipples.takeLast(8) + Triple(now, tapOffset, color))

                                        val inLeft = tapOffset.x < boxWidthPx * 0.25f
                                        val inRight = tapOffset.x > boxWidthPx * 0.75f
                                        val inTop = tapOffset.y < boxHeightPx * 0.25f
                                        val inBottom = tapOffset.y > boxHeightPx * 0.75f

                                        val matchedCorner = when (kidsCornerStep) {
                                            0 -> inLeft && inTop
                                            1 -> inRight && inTop
                                            2 -> inRight && inBottom
                                            3 -> inLeft && inBottom
                                            else -> false
                                        }
                                        if (matchedCorner) {
                                            if (kidsCornerStep == 3) {
                                                kidsCornerStep = 0
                                                requestUnlock()
                                            } else {
                                                kidsCornerStep++
                                            }
                                        } else {
                                            kidsCornerStep = if (inLeft && inTop) 1 else 0
                                        }
                                    } else {
                                        showUnlockButtonBriefly = !showUnlockButtonBriefly
                                    }
                                } else {
                                    controlsVisible = !controlsVisible
                                    if (controlsVisible) bumpInteraction()
                                }
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val xFrac = offset.x / boxWidthPx
                                val seekSec = uiConfig.gestures.doubleTapSeekSeconds
                                val seekMs = seekSec * 1000L
                                when {
                                    xFrac < 0.33f && uiConfig.gestures.doubleTapSeekEnabled -> {
                                        onSeekBy(-seekMs)
                                        doubleTapSeekIndicator = false to seekSec
                                    }
                                    xFrac > 0.67f && uiConfig.gestures.doubleTapSeekEnabled -> {
                                        onSeekBy(seekMs)
                                        doubleTapSeekIndicator = true to seekSec
                                    }
                                    uiConfig.gestures.doubleTapPlayPauseEnabled -> {
                                        onTogglePlayPause()
                                        hudText = if (playbackState.isPlaying) "Paused" else "Playing"
                                    }
                                }
                            },
                            onLongPress = {
                                if (!isLocked && uiConfig.gestures.longPressSpeedEnabled) {
                                    isLongPressBoost = true
                                    val mult = uiConfig.gestures.longPressSpeedMultiplier
                                    onSetTempSpeed(mult)
                                    hudText = "${"%.1f".format(mult)}x Speed"
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isLongPressBoost) {
                                    isLongPressBoost = false
                                    onSetTempSpeed(null)
                                    hudText = null
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, uiConfig.gestures, playbackState.positionMs, playbackState.durationMs, edgeMarginPx) {
                        if (isLocked) return@pointerInput
                        var dragMode = 0
                        var ignoreEdgeDrag = false
                        var dragStartX = 0f
                        var dragStartY = 0f
                        var initialPos = 0L

                        detectDragGestures(
                            onDragStart = { start ->
                                dragMode = 0
                                ignoreEdgeDrag = start.x < edgeMarginPx ||
                                    start.x > (boxWidthPx - edgeMarginPx) ||
                                    start.y < edgeMarginPx ||
                                    start.y > (boxHeightPx - edgeMarginPx)
                                dragStartX = start.x
                                dragStartY = start.y
                                initialPos = playbackState.positionMs
                            },
                            onDragEnd = {
                                if (dragMode == 1 && seekPreviewMs != null) {
                                    onSeekTo(seekPreviewMs!!)
                                }
                                seekPreviewMs = null
                                seekDeltaMs = 0L
                                if (dragMode == 1 || dragMode == 4) hudText = null
                                dragMode = 0
                                ignoreEdgeDrag = false
                            },
                            onDragCancel = {
                                seekPreviewMs = null
                                seekDeltaMs = 0L
                                isBrightnessHud = false
                                isVolumeHud = false
                                dragMode = 0
                            },
                            onDrag = { change, dragAmount ->
                                if (ignoreEdgeDrag) return@detectDragGestures
                                val sensitivity = uiConfig.gestures.gestureSensitivity
                                if (dragMode == 0) {
                                    if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y)) {
                                        if (uiConfig.gestures.horizontalSeekEnabled) {
                                            dragMode = 1
                                        }
                                    } else {
                                        val isSubZone = dragStartY > boxHeightPx * 0.78f &&
                                            dragStartX in (boxWidthPx * 0.25f)..(boxWidthPx * 0.75f)
                                        dragMode = when {
                                            isSubZone && uiConfig.gestures.subtitleSwipeEnabled -> 4
                                            dragStartX < boxWidthPx * 0.45f && uiConfig.gestures.swipeBrightnessEnabled -> 2
                                            dragStartX > boxWidthPx * 0.55f && uiConfig.gestures.swipeVolumeEnabled -> 3
                                            else -> 0
                                        }
                                    }
                                }

                                when (dragMode) {
                                    1 -> {
                                        val deltaPx = change.position.x - dragStartX
                                        val totalDur = playbackState.durationMs.coerceAtLeast(60_000L)
                                        val maxSpan = minOf(totalDur, 180_000L)
                                        val deltaMs = ((deltaPx / boxWidthPx) * maxSpan * sensitivity).toLong()
                                        val target = (initialPos + deltaMs).coerceIn(0L, totalDur)
                                        seekDeltaMs = target - initialPos
                                        seekPreviewMs = target
                                        val sign = if (seekDeltaMs >= 0) "+" else "-"
                                        hudText = "${PdFormatUtils.formatDuration(target)}  ($sign${PdFormatUtils.formatDuration(kotlin.math.abs(seekDeltaMs))})"
                                    }
                                    2 -> {
                                        isBrightnessHud = true
                                        isVolumeHud = false
                                        val delta = (-dragAmount.y / boxHeightPx) * 1.4f * sensitivity
                                        brightnessLevel = (brightnessLevel + delta).coerceIn(0.02f, 1.0f)
                                        activity?.window?.let { win ->
                                            val lp = win.attributes
                                            lp.screenBrightness = brightnessLevel
                                            win.attributes = lp
                                        }
                                        hudText = null
                                    }
                                    3 -> {
                                        isVolumeHud = true
                                        isBrightnessHud = false
                                        val delta = (-dragAmount.y / boxHeightPx) * 1.4f * sensitivity
                                        volumeLevel = (volumeLevel + delta).coerceIn(0f, 1f)
                                        val targetVol = (volumeLevel * maxVolume).toInt().coerceIn(0, maxVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        hudText = null
                                    }
                                    4 -> {
                                        val deltaFrac = -dragAmount.y / boxHeightPx
                                        val nextFrac = (uiConfig.subtitles.bottomMarginFraction + deltaFrac).coerceIn(0.02f, 0.45f)
                                        onUpdateSubtitleStyle(uiConfig.subtitles.copy(bottomMarginFraction = nextFrac))
                                        hudText = "Subtitle Height ${(nextFrac * 100).toInt()}%"
                                    }
                                }
                            }
                        )
                    }
            )
        }

        if (playbackState.activeSubtitleCues.isNotEmpty()) {
            val subStyle = uiConfig.subtitles
            val baseBottom = (maxHeight * subStyle.bottomMarginFraction).coerceAtLeast(14.dp)
            val effectiveBottom by animateDpAsState(
                targetValue = if (controlsVisible && !isLocked && !isInPipMode) {
                    maxOf(baseBottom, 118.dp)
                } else {
                    baseBottom
                },
                animationSpec = tween(durationMillis = 180),
                label = "subtitleBottomPad"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = effectiveBottom),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    color = Color(subStyle.backgroundColorArgb),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = playbackState.activeSubtitleCues.joinToString("\n"),
                        color = Color(subStyle.textColorArgb),
                        fontSize = if (isInPipMode) 11.sp else subStyle.fontSizeSp.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            shadow = if (subStyle.edgeOutlineEnabled) {
                                Shadow(color = Color.Black, offset = Offset(2f, 2f), blurRadius = 4f)
                            } else null
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        val showLoadingSpinner = (
            playbackState.isBuffering ||
                playbackState.lifecycleState == PdPlaybackLifecycleState.INITIALIZING ||
                playbackState.lifecycleState == PdPlaybackLifecycleState.PREPARING
            ) &&
            playbackState.error == null &&
            playbackState.lifecycleState != PdPlaybackLifecycleState.ENDED &&
            playbackState.lifecycleState != PdPlaybackLifecycleState.IDLE

        if (showLoadingSpinner) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("player_loading_indicator"),
                color = MaterialTheme.colorScheme.primary
            )
        }

        playbackState.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Playback Error", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(6.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                        TextButton(onClick = { onSelectDecoder(PdDecoderMode.SOFTWARE) }) { Text("Try SW Decoder") }
                        Button(onClick = onBack) { Text("Close") }
                    }
                }
            }
        }

        // MX-style Side Vertical Brightness Meter (Left Edge)
        AnimatedVisibility(
            visible = !isInPipMode && isBrightnessHud,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 28.dp)
        ) {
            MxVerticalLevelHud(
                icon = Icons.Default.BrightnessHigh,
                level = brightnessLevel,
                accentColor = MxPlayerColors.Amber,
                label = "${(brightnessLevel * 100).toInt()}%",
                modifier = Modifier.testTag("brightness_hud")
            )
        }

        // MX-style Side Vertical Volume Meter (Right Edge)
        AnimatedVisibility(
            visible = !isInPipMode && isVolumeHud,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp)
        ) {
            MxVerticalLevelHud(
                icon = if (volumeLevel <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                level = volumeLevel,
                accentColor = MxPlayerColors.Sky,
                label = "${(volumeLevel * 100).toInt()}%",
                modifier = Modifier.testTag("volume_hud")
            )
        }

        // MX-style Double-Tap Seek Feedback Overlay (Left / Right)
        AnimatedVisibility(
            visible = !isInPipMode && doubleTapSeekIndicator != null,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(if (doubleTapSeekIndicator?.first == true) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 36.dp)
        ) {
            val isForward = doubleTapSeekIndicator?.first == true
            val sec = doubleTapSeekIndicator?.second ?: 10
            val seekAccent = if (isForward) MxPlayerColors.Cyan else MxPlayerColors.Amber
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .border(1.dp, seekAccent.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
                    .testTag("double_tap_seek_hud")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!isForward) {
                        Icon(Icons.Default.FastRewind, contentDescription = null, tint = seekAccent, modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = if (isForward) "+${sec}s" else "-${sec}s",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (isForward) {
                        Icon(Icons.Default.FastForward, contentDescription = null, tint = seekAccent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // MX-style Top Floating Pill for Long-Press Speed Boost
        val activeTempSpeed = playbackState.temporarySpeedMultiplier
            ?: if (isLongPressBoost) uiConfig.gestures.longPressSpeedMultiplier else null
        AnimatedVisibility(
            visible = !isInPipMode && (isLongPressBoost || playbackState.isTemporarySpeedActive) && activeTempSpeed != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(top = 18.dp)
        ) {
            val shownMult = activeTempSpeed ?: uiConfig.gestures.longPressSpeedMultiplier
            Surface(
                color = Color.Black.copy(alpha = 0.82f),
                shape = CircleShape,
                modifier = Modifier
                    .border(1.dp, MxPlayerColors.Violet.copy(alpha = 0.75f), CircleShape)
                    .testTag("long_press_speed_hud")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.FastForward, contentDescription = null, tint = MxPlayerColors.Violet, modifier = Modifier.size(18.dp))
                    Text(
                        text = "${"%.2f".format(shownMult).trimEnd('0').trimEnd('.')}x Hold Speed",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Frame-step precision HUD
        AnimatedVisibility(
            visible = !isInPipMode && showFrameStepHud && playbackState.lastFrameStepPositionMs != null,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(top = 62.dp)
        ) {
            val stepPos = playbackState.lastFrameStepPositionMs ?: playbackState.positionMs
            val stepDelta = playbackState.lastFrameStepDeltaMs ?: 0L
            val fpsText = decoderTelemetry.frameRate.takeIf { it > 0f }?.let { " • ${"%.1f".format(it)} fps" } ?: ""
            Surface(
                color = Color.Black.copy(alpha = 0.85f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .border(1.dp, MxPlayerColors.Cyan.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .testTag("frame_step_hud")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Frame ${if (stepDelta >= 0) "+" else "-"}${kotlin.math.abs(stepDelta)}ms$fpsText • ${PdFormatUtils.formatDurationWithMs(stepPos)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Step precision depends on container keyframe interval",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Centered Pill for Horizontal Seek Preview / Zoom / Subtitle Height / Transient Info
        if (!isInPipMode && hudText != null && !isLongPressBoost && !isBrightnessHud && !isVolumeHud) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            ) {
                Text(
                    text = hudText ?: "",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
        }

        if (!isInPipMode && isLocked && isKidsLockActive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                kidsRipples.forEach { (_, center, color) ->
                    drawCircle(color = color.copy(alpha = 0.36f), radius = 64.dp.toPx(), center = center)
                    drawCircle(color = color.copy(alpha = 0.7f), radius = 26.dp.toPx(), center = center)
                }
            }
            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 16.dp)
                    .pointerInput(uiConfig.playbackPinLockEnabled, uiConfig.hasPinConfigured) {
                        detectTapGestures(
                            onLongPress = { requestUnlock() }
                        )
                    }
                    .testTag("kids_lock_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.ChildCare, contentDescription = "Kids Lock active", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    val hint = if (kidsCornerStep > 0) "Corner $kidsCornerStep/4" else "Kids Lock • Tap corners or hold"
                    Text(hint, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (!isInPipMode && isLocked && !isKidsLockActive && showUnlockButtonBriefly) {
            Surface(
                color = Color.Black.copy(alpha = 0.82f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                    .clickable { requestUnlock() }
                    .testTag("unlock_playback_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "Unlock", tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Tap to Unlock", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        AnimatedVisibility(
            visible = !isInPipMode && !isLocked && controlsVisible,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.78f),
                            0.24f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.86f)
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // MX-style Top Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("player_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playbackState.currentItem?.title ?: "Video Player",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val hwBadge = when (decoderTelemetry.isHardwareVideoDecoder) {
                            true -> "HW"
                            false -> "SW"
                            null -> playbackState.decoderMode.name
                        }
                        val statusBits = buildList {
                            add(playbackState.aspectRatioMode.label)
                            add("${"%.2f".format(playbackState.playbackSpeed)}x")
                            if (playbackState.abRepeatStartMs != null) {
                                add(if (playbackState.abRepeatEndMs == null) "A-..." else "A-B")
                            }
                            playbackState.sleepTimerRemainingSec?.let { sec ->
                                add("${(sec / 60).coerceAtLeast(1)}m")
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$hwBadge • ${statusBits.joinToString(" • ")}",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Clickable MX-style HW/SW Decoder Switch Pill
                    val activeDecoderLabel = when {
                        playbackState.decoderMode == PdDecoderMode.SOFTWARE -> "SW"
                        playbackState.decoderMode == PdDecoderMode.HARDWARE -> "HW"
                        decoderTelemetry.isHardwareVideoDecoder == true -> "HW"
                        decoderTelemetry.isHardwareVideoDecoder == false -> "SW"
                        else -> "AUTO"
                    }
                    val isSw = activeDecoderLabel == "SW"
                    val decoderColor = if (isSw) MxPlayerColors.Amber else MxPlayerColors.Cyan
                    Surface(
                        color = decoderColor.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .border(
                                width = 1.dp,
                                color = decoderColor,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clip(RoundedCornerShape(8.dp))
                            .minimumInteractiveComponentSize()
                            .clickable {
                                bumpInteraction()
                                val nextMode = when (playbackState.decoderMode) {
                                    PdDecoderMode.AUTO -> PdDecoderMode.HARDWARE
                                    PdDecoderMode.HARDWARE -> PdDecoderMode.SOFTWARE
                                    PdDecoderMode.SOFTWARE -> PdDecoderMode.AUTO
                                }
                                onSelectDecoder(nextMode)
                                hudText = "Decoder: ${nextMode.label}"
                            }
                            .testTag("player_decoder_pill")
                    ) {
                        Text(
                            text = activeDecoderLabel,
                            color = decoderColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }

                    IconButton(
                        onClick = { bumpInteraction(); showTrackSheet = true },
                        modifier = Modifier.testTag("player_tracks_button")
                    ) {
                        Icon(Icons.Default.Audiotrack, contentDescription = "Audio & Decoder", tint = MxPlayerColors.Violet)
                    }
                    IconButton(
                        onClick = { bumpInteraction(); showSubtitleSheet = true },
                        modifier = Modifier.testTag("player_subtitles_button")
                    ) {
                        Icon(Icons.Default.Subtitles, contentDescription = "Subtitles", tint = MxPlayerColors.Emerald)
                    }
                    if (uiConfig.toolbarShowAudioOnly) {
                        IconButton(
                            onClick = { bumpInteraction(); onToggleAudioOnly() },
                            modifier = Modifier.testTag("player_audio_only_button")
                        ) {
                            Icon(Icons.Default.Headphones, contentDescription = "Audio-only mode", tint = MxPlayerColors.Sky)
                        }
                    }
                    if (uiConfig.toolbarShowPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        IconButton(
                            onClick = { bumpInteraction(); enterPipNow() },
                            modifier = Modifier.testTag("player_pip_button")
                        ) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Picture in Picture", tint = Color.White)
                        }
                    }
                    if (onInspectVideo != null) {
                        playbackState.currentItem?.let { item ->
                            IconButton(
                                onClick = { bumpInteraction(); onInspectVideo(item) },
                                modifier = Modifier.testTag("player_info_button")
                            ) {
                                Icon(Icons.Default.Info, contentDescription = "Video Info", tint = Color.White.copy(alpha = 0.9f))
                            }
                        }
                    }
                }

                // MX-style Center Transport Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isWidePlayer) 28.dp else 18.dp)
                ) {
                    if (isWidePlayer) {
                        IconButton(
                            onClick = { bumpInteraction(); onPrevious() },
                            modifier = Modifier.testTag("player_center_prev_button")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                    IconButton(
                        onClick = {
                            bumpInteraction()
                            val sec = uiConfig.gestures.doubleTapSeekSeconds
                            onSeekBy(-(sec * 1000L))
                            doubleTapSeekIndicator = false to sec
                        },
                        modifier = Modifier.testTag("player_rewind_button")
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind", tint = MxPlayerColors.Amber, modifier = Modifier.size(34.dp))
                    }
                    Surface(
                        onClick = { bumpInteraction(); onTogglePlayPause() },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier
                            .size(70.dp)
                            .border(
                                width = 2.dp,
                                brush = Brush.linearGradient(
                                    listOf(MxPlayerColors.Cyan, MxPlayerColors.Violet, MxPlayerColors.Coral)
                                ),
                                shape = CircleShape
                            )
                            .testTag("player_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            bumpInteraction()
                            val sec = uiConfig.gestures.doubleTapSeekSeconds
                            onSeekBy(sec * 1000L)
                            doubleTapSeekIndicator = true to sec
                        },
                        modifier = Modifier.testTag("player_forward_button")
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Fast forward", tint = MxPlayerColors.Cyan, modifier = Modifier.size(34.dp))
                    }
                    if (isWidePlayer) {
                        IconButton(
                            onClick = { bumpInteraction(); onNext() },
                            modifier = Modifier.testTag("player_center_next_button")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                    }
                }

                // MX-style Bottom Scrubber & Grouped Action Strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    val dur = playbackState.durationMs.coerceAtLeast(1L)
                    val cur = (seekPreviewMs ?: playbackState.positionMs).coerceIn(0L, dur)

                    if (isSliderScrubbing) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 2.dp)
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        ) {
                            Text(
                                text = "${PdFormatUtils.formatDuration(cur)} / ${PdFormatUtils.formatDuration(dur)}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = PdFormatUtils.formatDuration(cur),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = cur.toFloat(),
                            onValueChange = {
                                isSliderScrubbing = true
                                seekPreviewMs = it.toLong()
                                bumpInteraction()
                            },
                            onValueChangeFinished = {
                                seekPreviewMs?.let { onSeekTo(it) }
                                seekPreviewMs = null
                                isSliderScrubbing = false
                                bumpInteraction()
                            },
                            valueRange = 0f..dur.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .testTag("player_seek_slider")
                        )
                        val rightTimeText = if (showRemainingDuration) {
                            "-${PdFormatUtils.formatDuration((dur - cur).coerceAtLeast(0L))}"
                        } else {
                            PdFormatUtils.formatDuration(dur)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    bumpInteraction()
                                    showRemainingDuration = !showRemainingDuration
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("player_duration_toggle"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = rightTimeText,
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Pinned Left Lock Controls
                        IconButton(
                            onClick = {
                                isKidsLockActive = false
                                isLocked = true
                                controlsVisible = false
                                showUnlockButtonBriefly = true
                            },
                            modifier = Modifier.testTag("player_lock_button")
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Lock controls", tint = MxPlayerColors.Sky)
                        }
                        IconButton(
                            onClick = {
                                isKidsLockActive = true
                                kidsCornerStep = 0
                                isLocked = true
                                controlsVisible = false
                            },
                            modifier = Modifier.testTag("player_kids_lock_button")
                        ) {
                            Icon(Icons.Default.ChildCare, contentDescription = "Kids Lock", tint = MxPlayerColors.Coral)
                        }

                        // Scrollable Tool Actions
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            // Speed & Sleep Pill
                            val speedHighlight = kotlin.math.abs(playbackState.playbackSpeed - 1.0f) > 0.02f ||
                                playbackState.sleepTimerRemainingSec != null
                            MxPlayerActionPill(
                                icon = Icons.Default.Speed,
                                label = "${"%.2f".format(playbackState.playbackSpeed).trimEnd('0').trimEnd('.')}x",
                                highlighted = speedHighlight,
                                accentColor = MxPlayerColors.Violet,
                                onClick = { bumpInteraction(); showSpeedSheet = true },
                                modifier = Modifier.testTag("player_speed_button")
                            )

                            // Aspect Ratio Pill
                            MxPlayerActionPill(
                                icon = Icons.Default.AspectRatio,
                                label = playbackState.aspectRatioMode.label,
                                highlighted = playbackState.aspectRatioMode != PdAspectRatioMode.FIT,
                                accentColor = MxPlayerColors.Emerald,
                                onClick = {
                                    bumpInteraction()
                                    val all = PdAspectRatioMode.entries
                                    val next = all[(all.indexOf(playbackState.aspectRatioMode) + 1) % all.size]
                                    onCycleAspectRatio(next)
                                    hudText = "Aspect: ${next.label}"
                                },
                                modifier = Modifier.testTag("player_aspect_button")
                            )

                            // Screen Orientation Mode Lock (Auto / Landscape / Portrait)
                            val orientIcon = when (orientationLock) {
                                PlayerOrientationLock.LANDSCAPE -> Icons.Default.ScreenLockLandscape
                                PlayerOrientationLock.PORTRAIT -> Icons.Default.ScreenLockPortrait
                                PlayerOrientationLock.AUTO -> Icons.Default.ScreenRotation
                            }
                            MxPlayerActionPill(
                                icon = orientIcon,
                                label = orientationLock.label,
                                highlighted = orientationLock != PlayerOrientationLock.AUTO,
                                accentColor = MxPlayerColors.Amber,
                                onClick = {
                                    bumpInteraction()
                                    val all = PlayerOrientationLock.entries
                                    val next = all[(all.indexOf(orientationLock) + 1) % all.size]
                                    orientationLockName = next.name
                                    hudText = "Orientation: ${next.label}"
                                },
                                modifier = Modifier.testTag("player_orientation_button")
                            )

                            if (!isWidePlayer) {
                                IconButton(onClick = { bumpInteraction(); onPrevious() }) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                                }
                                IconButton(onClick = { bumpInteraction(); onNext() }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
                                }
                            }

                            // Video Canvas 90-deg Rotate
                            IconButton(
                                onClick = { bumpInteraction(); onRotate90() },
                                modifier = Modifier.testTag("player_rotate_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate video 90°", tint = MxPlayerColors.Cyan)
                            }

                            if (onOpenScenes != null && !(playbackState.currentItem?.isPrivate == true)) {
                                MxPlayerActionPill(
                                    icon = Icons.Default.AutoAwesomeMotion,
                                    label = if (sceneCountBadge > 0) "Scenes ($sceneCountBadge)" else "Scenes",
                                    highlighted = sceneCountBadge > 0,
                                    accentColor = MxPlayerColors.Cyan,
                                    onClick = { bumpInteraction(); onOpenScenes() },
                                    modifier = Modifier.testTag("player_scenes_button")
                                )
                            }

                            if (onOpenEqualizer != null) {
                                IconButton(onClick = { bumpInteraction(); onOpenEqualizer() }) {
                                    Icon(Icons.Default.Equalizer, contentDescription = "Equalizer", tint = MxPlayerColors.Violet)
                                }
                            }
                            if (uiConfig.toolbarShowScreenshot) {
                                IconButton(onClick = { bumpInteraction(); onCaptureScreenshot() }) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = "Screenshot", tint = Color.White)
                                }
                            }
                            if (uiConfig.toolbarShowFrameStep) {
                                IconButton(
                                    onClick = { bumpInteraction(); onStepFrame(false) },
                                    modifier = Modifier.testTag("player_frame_back_button")
                                ) {
                                    Icon(Icons.Default.FastRewind, contentDescription = "Previous frame", tint = Color.White)
                                }
                                IconButton(
                                    onClick = { bumpInteraction(); onStepFrame(true) },
                                    modifier = Modifier.testTag("player_frame_forward_button")
                                ) {
                                    Icon(Icons.Default.FastForward, contentDescription = "Next frame", tint = Color.White)
                                }
                            }
                            if (uiConfig.toolbarShowAbRepeat) {
                                val abLabel = when {
                                    playbackState.abRepeatStartMs == null -> "A-B"
                                    playbackState.abRepeatEndMs == null -> "Set B"
                                    else -> "Clear A-B"
                                }
                                TextButton(onClick = {
                                    bumpInteraction()
                                    when {
                                        playbackState.abRepeatStartMs == null -> onSetAbA()
                                        playbackState.abRepeatEndMs == null -> onSetAbB()
                                        else -> onClearAb()
                                    }
                                }) {
                                    Icon(Icons.Default.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(abLabel, color = Color.White)
                                }
                            }
                            if (onSharePosition != null) {
                                playbackState.currentItem?.let { item ->
                                    IconButton(onClick = { bumpInteraction(); onSharePosition(item, playbackState.positionMs) }) {
                                        Icon(Icons.Default.Share, contentDescription = "Share timestamp", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTrackSheet) {
        PdTrackAndDecoderSheet(
            audioTracks = playbackState.audioTracks,
            subtitleTracks = playbackState.subtitleTracks,
            decoderMode = playbackState.decoderMode,
            activeDecoderName = decoderTelemetry.videoDecoderName,
            isHardwareDecoder = decoderTelemetry.isHardwareVideoDecoder,
            onSelectAudio = onSelectAudioTrack,
            onSelectSubtitle = onSelectSubtitleTrack,
            onDisableSubtitles = onDisableSubtitles,
            onPickExternalSubtitle = onPickExternalSubtitle,
            onSelectDecoder = onSelectDecoder,
            onOpenSubtitleSettings = { showSubtitleSheet = true },
            onDismiss = { showTrackSheet = false; bumpInteraction() }
        )
    }

    if (showSubtitleSheet) {
        PdSubtitleSyncAndStyleSheet(
            style = uiConfig.subtitles,
            currentDelayMs = playbackState.subtitleDelayMs,
            externalSubtitleLabel = playbackState.externalSubtitleLabel,
            onDelayChange = onUpdateSubtitleDelay,
            onStyleChange = onUpdateSubtitleStyle,
            onReapplyEncoding = onReapplySubtitleEncoding,
            onPickSubtitleFile = onPickExternalSubtitle,
            onDismiss = { showSubtitleSheet = false; bumpInteraction() },
            loadedCues = playbackState.loadedSubtitleCues,
            currentPositionMs = playbackState.positionMs,
            onSeekToCue = { pos ->
                onSeekTo(pos)
                bumpInteraction()
            },
            onApplyEditedCues = onApplyEditedCues,
            onExportSubtitles = onExportSubtitles,
            aiGeneratorTabContent = aiSubtitleTabContent?.let { content ->
                { content { showSubtitleSheet = false; bumpInteraction() } }
            }
        )
    }

    if (showSpeedSheet) {
        PdSpeedRepeatAndSleepSheet(
            currentSpeed = playbackState.playbackSpeed,
            repeatMode = playbackState.repeatMode,
            sleepRemainingSec = playbackState.sleepTimerRemainingSec,
            onSelectSpeed = onSetSpeed,
            onSelectRepeat = onSetRepeat,
            onStartSleepTimer = onStartSleepTimer,
            onCancelSleepTimer = onCancelSleepTimer,
            onDismiss = { showSpeedSheet = false; bumpInteraction() },
            customSpeedPresets = uiConfig.customSpeedPresets,
            onSaveCustomSpeedPreset = onSaveCustomSpeedPreset,
            onRemoveCustomSpeedPreset = onRemoveCustomSpeedPreset,
            longPressSpeedMultiplier = uiConfig.gestures.longPressSpeedMultiplier,
            onChangeLongPressSpeed = onChangeLongPressSpeed
        )
    }

    if (showPinUnlockDialog && pinUnlockDialog != null) {
        pinUnlockDialog(
            {
                showPinUnlockDialog = false
                isLocked = false
                controlsVisible = true
                bumpInteraction()
            },
            { showPinUnlockDialog = false }
        )
    }
}

@Composable
private fun MxVerticalLevelHud(
    icon: ImageVector,
    level: Float,
    accentColor: Color,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.8f),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .width(54.dp)
            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(110.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(level.coerceIn(0.04f, 1f))
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(accentColor, accentColor.copy(alpha = 0.55f))
                            )
                        )
                )
            }
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MxPlayerActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (highlighted) {
            accentColor.copy(alpha = 0.24f)
        } else {
            Color.White.copy(alpha = 0.10f)
        },
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .border(
                width = 1.dp,
                color = if (highlighted) accentColor.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp)
            )
            .clip(RoundedCornerShape(10.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) accentColor else accentColor.copy(alpha = 0.88f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

