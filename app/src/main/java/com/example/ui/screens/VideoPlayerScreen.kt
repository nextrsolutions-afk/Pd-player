package com.example.ui.screens

import android.app.Activity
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
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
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
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.DecoderTelemetry
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.DecoderMode
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlaybackTrackInfo
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SubtitleStyleConfig
import com.example.playback.PlaybackUiState
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.delay

private const val ACTION_PIP_CONTROL = "com.example.pdplayer.PIP_CONTROL"
private const val EXTRA_PIP_CMD = "pip_cmd"
private const val PIP_CMD_PLAY_PAUSE = 1
private const val PIP_CMD_NEXT = 2

internal fun Context.findComponentActivity(): ComponentActivity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(UnstableApi::class)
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
    onVerifyPin: suspend (String) -> Boolean
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockButtonBriefly by remember { mutableStateOf(false) }
    var showPinUnlockDialog by remember { mutableStateOf(false) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }

    // Zoom & Pan state
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Gesture HUD overlays
    var hudText by remember { mutableStateOf<String?>(null) }
    var brightnessLevel by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (current in 0f..1f) current else 0.5f)
    }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volumeLevel by remember(audioManager) {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume)
    }
    var seekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }
    var isLongPressBoost by remember { mutableStateOf(false) }
    var isBrightnessHud by remember { mutableStateOf(false) }
    var isVolumeHud by remember { mutableStateOf(false) }

    // Keep Screen On & Auto-Rotation
    DisposableEffect(activity, preferences.keepScreenOn, preferences.autoRotateEnabled) {
        if (preferences.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (preferences.autoRotateEnabled) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Auto-hide controls after 4s
    LaunchedEffect(controlsVisible, playbackState.isPlaying, showTrackSheet, showSubtitleSheet, showSpeedSheet) {
        if (controlsVisible && playbackState.isPlaying && !showTrackSheet && !showSubtitleSheet && !showSpeedSheet) {
            delay(4000L)
            controlsVisible = false
        }
    }

    // Auto-hide temporary HUD
    LaunchedEffect(hudText) {
        if (hudText != null && !isLongPressBoost && seekPreviewMs == null) {
            delay(1100L)
            hudText = null
            isBrightnessHud = false
            isVolumeHud = false
        }
    }

    // Auto-hide brief unlock pill when locked
    LaunchedEffect(showUnlockButtonBriefly) {
        if (showUnlockButtonBriefly) {
            delay(3000L)
            showUnlockButtonBriefly = false
        }
    }

    // Register PiP remote action broadcast receiver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        DisposableEffect(player) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != ACTION_PIP_CONTROL) return
                    when (intent.getIntExtra(EXTRA_PIP_CMD, 0)) {
                        PIP_CMD_PLAY_PAUSE -> onTogglePlayPause()
                        PIP_CMD_NEXT -> onNext()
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

    // Switch to Audio Player UI if user toggles Audio-Only Mode
    LaunchedEffect(playbackState.audioOnlyMode) {
        if (playbackState.audioOnlyMode) {
            onOpenAudioPlayer()
        }
    }

    BackHandler(enabled = !isInPipMode) {
        if (isLocked) {
            showUnlockButtonBriefly = true
        } else {
            onBack()
        }
    }

    fun buildPipParams(sourceRect: android.graphics.Rect? = null): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val builder = PictureInPictureParams.Builder()
        val w = playbackState.videoWidth.takeIf { it > 0 } ?: 16
        val h = playbackState.videoHeight.takeIf { it > 0 } ?: 9
        val ratio = (w.toFloat() / h.toFloat()).coerceIn(0.45f, 2.35f)
        val safeW = (ratio * 1000).toInt().coerceAtLeast(100)
        builder.setAspectRatio(Rational(safeW, 1000))
        if (sourceRect != null) builder.setSourceRectHint(sourceRect)

        val toggleIcon = AndroidIcon.createWithResource(
            context,
            if (playbackState.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        val nextIcon = AndroidIcon.createWithResource(context, android.R.drawable.ic_media_next)
        val playPauseAction = RemoteAction(
            toggleIcon,
            if (playbackState.isPlaying) "Pause" else "Play",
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
        builder.setActions(listOf(playPauseAction, nextAction))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(playbackState.isPlaying && !isLocked)
        }
        return builder.build()
    }

    fun enterPipNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            buildPipParams()?.let { params ->
                runCatching { activity?.enterPictureInPictureMode(params) }
            }
        }
    }

    val resizeMode = when (playbackState.aspectRatioMode) {
        AspectRatioMode.FIT, AspectRatioMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectRatioMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
    }

    val pipModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Modifier.onGloballyPositioned { coords ->
            val rect = coords.boundsInWindow().toAndroidRectF().toRect()
            buildPipParams(rect)?.let { params ->
                runCatching { activity?.setPictureInPictureParams(params) }
            }
        }
    } else Modifier

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(pipModifier)
            .testTag("video_player_screen")
    ) {
        val boxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        // Video Surface (Media3 PlayerView)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    subtitleView?.visibility = View.GONE
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                    this.player = player
                    this.resizeMode = resizeMode
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                view.resizeMode = resizeMode
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                    rotationZ = playbackState.rotationDegrees.toFloat()
                }
        )

        // Gesture Layer (disabled in PiP)
        if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Pinch to zoom & pan
                    .pointerInput(isLocked, preferences.gestures.pinchToZoomEnabled) {
                        if (!isLocked && preferences.gestures.pinchToZoomEnabled) {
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
                    // Tap / Double Tap / Long Press
                    .pointerInput(isLocked, preferences.gestures) {
                        detectTapGestures(
                            onTap = {
                                if (isLocked) {
                                    showUnlockButtonBriefly = !showUnlockButtonBriefly
                                } else {
                                    controlsVisible = !controlsVisible
                                }
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val xFrac = offset.x / boxWidthPx
                                val seekMs = preferences.gestures.doubleTapSeekSeconds * 1000L
                                when {
                                    xFrac < 0.33f && preferences.gestures.doubleTapSeekEnabled -> {
                                        onSeekBy(-seekMs)
                                        hudText = "-${preferences.gestures.doubleTapSeekSeconds}s"
                                    }
                                    xFrac > 0.67f && preferences.gestures.doubleTapSeekEnabled -> {
                                        onSeekBy(seekMs)
                                        hudText = "+${preferences.gestures.doubleTapSeekSeconds}s"
                                    }
                                    preferences.gestures.doubleTapPlayPauseEnabled -> {
                                        onTogglePlayPause()
                                        hudText = if (playbackState.isPlaying) "Paused" else "Playing"
                                    }
                                }
                            },
                            onLongPress = {
                                if (!isLocked && preferences.gestures.longPressSpeedEnabled) {
                                    isLongPressBoost = true
                                    val mult = preferences.gestures.longPressSpeedMultiplier
                                    onSetTempSpeed(mult)
                                    hudText = "${"%.1f".format(mult)}x Fast Speed"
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
                    // Brightness / Volume / Horizontal Seek / Subtitle Swipe
                    .pointerInput(isLocked, preferences.gestures, playbackState.positionMs, playbackState.durationMs) {
                        if (isLocked) return@pointerInput
                        var dragMode = 0 // 0=none, 1=hseek, 2=brightness, 3=volume, 4=subtitle
                        var dragStartX = 0f
                        var dragStartY = 0f
                        var initialPos = 0L

                        detectDragGestures(
                            onDragStart = { start ->
                                dragMode = 0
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
                                if (dragMode != 0) hudText = null
                                isBrightnessHud = false
                                isVolumeHud = false
                                dragMode = 0
                            },
                            onDragCancel = {
                                seekPreviewMs = null
                                seekDeltaMs = 0L
                                isBrightnessHud = false
                                isVolumeHud = false
                                dragMode = 0
                            },
                            onDrag = { change, dragAmount ->
                                val sensitivity = preferences.gestures.gestureSensitivity
                                if (dragMode == 0) {
                                    if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y)) {
                                        if (preferences.gestures.horizontalSeekEnabled) {
                                            dragMode = 1
                                        }
                                    } else {
                                        val isSubZone = dragStartY > boxHeightPx * 0.78f &&
                                            dragStartX in (boxWidthPx * 0.25f)..(boxWidthPx * 0.75f)
                                        dragMode = when {
                                            isSubZone && preferences.gestures.subtitleSwipeEnabled -> 4
                                            dragStartX < boxWidthPx * 0.45f && preferences.gestures.swipeBrightnessEnabled -> 2
                                            dragStartX > boxWidthPx * 0.55f && preferences.gestures.swipeVolumeEnabled -> 3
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
                                        hudText = "${FormatUtils.formatDuration(target)} ($sign${FormatUtils.formatDuration(kotlin.math.abs(seekDeltaMs))})"
                                    }
                                    2 -> {
                                        isBrightnessHud = true
                                        val delta = (-dragAmount.y / boxHeightPx) * 1.4f * sensitivity
                                        brightnessLevel = (brightnessLevel + delta).coerceIn(0.02f, 1.0f)
                                        activity?.window?.let { win ->
                                            val lp = win.attributes
                                            lp.screenBrightness = brightnessLevel
                                            win.attributes = lp
                                        }
                                        hudText = "Brightness ${(brightnessLevel * 100).toInt()}%"
                                    }
                                    3 -> {
                                        isVolumeHud = true
                                        val delta = (-dragAmount.y / boxHeightPx) * 1.4f * sensitivity
                                        volumeLevel = (volumeLevel + delta).coerceIn(0f, 1f)
                                        val targetVol = (volumeLevel * maxVolume).toInt().coerceIn(0, maxVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        hudText = "Volume ${(volumeLevel * 100).toInt()}%"
                                    }
                                    4 -> {
                                        val deltaFrac = -dragAmount.y / boxHeightPx
                                        val nextFrac = (preferences.subtitles.bottomMarginFraction + deltaFrac).coerceIn(0.02f, 0.45f)
                                        onUpdateSubtitleStyle(preferences.subtitles.copy(bottomMarginFraction = nextFrac))
                                        hudText = "Subtitle Height ${(nextFrac * 100).toInt()}%"
                                    }
                                }
                            }
                        )
                    }
            )
        }

        // Styled Compose Subtitle Overlay
        if (playbackState.activeSubtitleCues.isNotEmpty()) {
            val subStyle = preferences.subtitles
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = (maxHeight * subStyle.bottomMarginFraction).coerceAtLeast(12.dp)),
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

        // Buffering indicator
        if (playbackState.isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Error Overlay
        playbackState.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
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
                        TextButton(onClick = { onSelectDecoder(DecoderMode.SOFTWARE) }) { Text("Try SW Decoder") }
                        Button(onClick = onBack) { Text("Close") }
                    }
                }
            }
        }

        // Gesture Temporary HUD Indicator
        if (!isInPipMode && hudText != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (isBrightnessHud) {
                        Icon(Icons.Default.BrightnessHigh, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { brightnessLevel }, modifier = Modifier.width(120.dp))
                        Spacer(Modifier.height(4.dp))
                    } else if (isVolumeHud) {
                        Icon(Icons.Default.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { volumeLevel }, modifier = Modifier.width(120.dp))
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = hudText ?: "",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        // Kids Lock / Playback Lock Overlay
        if (!isInPipMode && isLocked && showUnlockButtonBriefly) {
            Surface(
                color = Color.Black.copy(alpha = 0.8f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
                    .clickable {
                        if (preferences.privacy.playbackPinLockEnabled && preferences.privacy.hasPinConfigured) {
                            showPinUnlockDialog = true
                        } else {
                            isLocked = false
                            controlsVisible = true
                        }
                    }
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

        // Full Player HUD Controls
        AnimatedVisibility(
            visible = !isInPipMode && !isLocked && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.82f)
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playbackState.currentItem?.title ?: "Video Player",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val hwBadge = when (decoderTelemetry.isHardwareVideoDecoder) {
                            true -> "HW"
                            false -> "SW"
                            null -> playbackState.decoderMode.name
                        }
                        Text(
                            text = "$hwBadge • ${playbackState.aspectRatioMode.label} • ${"%.2f".format(playbackState.playbackSpeed)}x",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    IconButton(onClick = { showTrackSheet = true }, modifier = Modifier.testTag("player_tracks_button")) {
                        Icon(Icons.Default.Audiotrack, contentDescription = "Audio & Decoder", tint = Color.White)
                    }
                    IconButton(onClick = { showSubtitleSheet = true }, modifier = Modifier.testTag("player_subtitles_button")) {
                        Icon(Icons.Default.Subtitles, contentDescription = "Subtitles", tint = Color.White)
                    }
                    if (preferences.toolbarShowAudioOnly) {
                        IconButton(onClick = onToggleAudioOnly, modifier = Modifier.testTag("player_audio_only_button")) {
                            Icon(Icons.Default.Headphones, contentDescription = "Audio-only mode", tint = Color.White)
                        }
                    }
                    if (preferences.toolbarShowPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        IconButton(onClick = { enterPipNow() }, modifier = Modifier.testTag("player_pip_button")) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Picture in Picture", tint = Color.White)
                        }
                    }
                    playbackState.currentItem?.let { item ->
                        IconButton(onClick = { onInspectVideo(item) }) {
                            Icon(Icons.Default.Info, contentDescription = "Video Info", tint = Color.White)
                        }
                    }
                }

                // Center Play/Pause + Skip Cluster
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    IconButton(onClick = { onSeekBy(-(preferences.gestures.doubleTapSeekSeconds * 1000L)) }) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    FilledTonalIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(64.dp).testTag("player_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = { onSeekBy(preferences.gestures.doubleTapSeekSeconds * 1000L) }) {
                        Icon(Icons.Default.Forward10, contentDescription = "Fast forward", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }

                // Bottom Controls & Configurable Tools Strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // Seek Bar Row
                    val dur = playbackState.durationMs.coerceAtLeast(1L)
                    val cur = (seekPreviewMs ?: playbackState.positionMs).coerceIn(0L, dur)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = FormatUtils.formatDuration(cur),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = cur.toFloat(),
                            onValueChange = { seekPreviewMs = it.toLong() },
                            onValueChangeFinished = {
                                seekPreviewMs?.let { onSeekTo(it) }
                                seekPreviewMs = null
                            },
                            valueRange = 0f..dur.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag("player_seek_slider")
                        )
                        Text(
                            text = FormatUtils.formatDuration(dur),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    // Primary Transport + Quick Tools Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = { isLocked = true; controlsVisible = false; showUnlockButtonBriefly = true }, modifier = Modifier.testTag("player_lock_button")) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Lock controls", tint = Color.White)
                        }
                        IconButton(onClick = onPrevious) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                        }
                        IconButton(onClick = onNext) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
                        }
                        IconButton(onClick = { showSpeedSheet = true }, modifier = Modifier.testTag("player_speed_button")) {
                            Icon(Icons.Default.Speed, contentDescription = "Speed & Sleep", tint = Color.White)
                        }
                        IconButton(
                            onClick = {
                                val all = AspectRatioMode.entries
                                val next = all[(all.indexOf(playbackState.aspectRatioMode) + 1) % all.size]
                                onCycleAspectRatio(next)
                                hudText = "Aspect: ${next.label}"
                            },
                            modifier = Modifier.testTag("player_aspect_button")
                        ) {
                            Icon(Icons.Default.AspectRatio, contentDescription = "Aspect Ratio", tint = Color.White)
                        }
                        IconButton(onClick = onRotate90) {
                            Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate video", tint = Color.White)
                        }
                        IconButton(onClick = onOpenEqualizer) {
                            Icon(Icons.Default.Equalizer, contentDescription = "Equalizer", tint = Color.White)
                        }
                        if (preferences.toolbarShowScreenshot) {
                            IconButton(onClick = onCaptureScreenshot) {
                                Icon(Icons.Default.CameraAlt, contentDescription = "Screenshot", tint = Color.White)
                            }
                        }
                        if (preferences.toolbarShowFrameStep) {
                            IconButton(onClick = { onStepFrame(false) }) {
                                Icon(Icons.Default.FastRewind, contentDescription = "Previous frame", tint = Color.White)
                            }
                            IconButton(onClick = { onStepFrame(true) }) {
                                Icon(Icons.Default.FastForward, contentDescription = "Next frame", tint = Color.White)
                            }
                        }
                        if (preferences.toolbarShowAbRepeat) {
                            val abLabel = when {
                                playbackState.abRepeatStartMs == null -> "A-B"
                                playbackState.abRepeatEndMs == null -> "Set B"
                                else -> "Clear A-B"
                            }
                            TextButton(onClick = {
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
                        playbackState.currentItem?.let { item ->
                            IconButton(onClick = { onSharePosition(item, playbackState.positionMs) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share timestamp", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTrackSheet) {
        TrackAndDecoderSheet(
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
            onDismiss = { showTrackSheet = false }
        )
    }

    if (showSubtitleSheet) {
        SubtitleSyncAndStyleSheet(
            style = preferences.subtitles,
            currentDelayMs = playbackState.subtitleDelayMs,
            externalSubtitleLabel = playbackState.externalSubtitleLabel,
            onDelayChange = onUpdateSubtitleDelay,
            onStyleChange = onUpdateSubtitleStyle,
            onReapplyEncoding = onReapplySubtitleEncoding,
            onPickSubtitleFile = onPickExternalSubtitle,
            onDismiss = { showSubtitleSheet = false }
        )
    }

    if (showSpeedSheet) {
        SpeedRepeatAndSleepSheet(
            currentSpeed = playbackState.playbackSpeed,
            repeatMode = playbackState.repeatMode,
            sleepRemainingSec = playbackState.sleepTimerRemainingSec,
            onSelectSpeed = onSetSpeed,
            onSelectRepeat = onSetRepeat,
            onStartSleepTimer = onStartSleepTimer,
            onCancelSleepTimer = onCancelSleepTimer,
            onDismiss = { showSpeedSheet = false }
        )
    }

    if (showPinUnlockDialog) {
        PlaybackPinUnlockDialog(
            onVerify = onVerifyPin,
            onUnlocked = {
                showPinUnlockDialog = false
                isLocked = false
                controlsVisible = true
            },
            onDismiss = { showPinUnlockDialog = false }
        )
    }
}
