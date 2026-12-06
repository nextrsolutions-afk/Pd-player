package com.pdplayer.ui

import android.content.ContentUris
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pdplayer.core.PdMediaType
import com.pdplayer.core.PdPlaybackLifecycleState
import com.pdplayer.core.PdPlaybackState
import com.pdplayer.core.PdRepeatMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdAudioPlayerView(
    playbackState: PdPlaybackState,
    imageLoader: ImageLoader? = null,
    fallbackArtworkPainter: Painter? = null,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit = {},
    onPrevious: () -> Unit = {},
    onToggleShuffle: () -> Unit = {},
    onCycleRepeat: (PdRepeatMode) -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
    onStartSleepTimer: (Int) -> Unit = {},
    onCancelSleepTimer: () -> Unit = {},
    onJumpQueue: (Int) -> Unit = {},
    onSwitchToVideo: () -> Unit = {},
    onOpenEqualizer: (() -> Unit)? = null,
    onRetry: () -> Unit = {}
) {
    val context = LocalContext.current
    val resolvedLoader = imageLoader ?: remember(context) { ImageLoader(context) }
    val item = playbackState.currentItem
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSpeedSleep by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val audioCyan = Color(0xFF00E5FF)
    val audioViolet = Color(0xFFA78BFA)
    val audioEmerald = Color(0xFF34D399)
    val audioAmber = Color(0xFFFBBF24)
    val audioCoral = Color(0xFFFF6B8B)
    val bgBrush = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
            audioViolet.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.background
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(bgBrush)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (showQueueSheet || showSpeedSleep || keyEvent.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                when (keyEvent.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause -> {
                        onTogglePlayPause()
                        true
                    }
                    Key.DirectionLeft -> {
                        val target = (playbackState.positionMs - 10_000L).coerceAtLeast(0L)
                        onSeekTo(target)
                        true
                    }
                    Key.DirectionRight -> {
                        val maxDur = playbackState.durationMs.coerceAtLeast(0L)
                        val target = (playbackState.positionMs + 10_000L).coerceAtMost(maxDur)
                        onSeekTo(target)
                        true
                    }
                    else -> false
                }
            }
            .testTag("audio_player_screen")
    ) {
        TopAppBar(
            title = { Text("Now Playing") },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (item?.mediaType == PdMediaType.VIDEO) {
                    IconButton(onClick = onSwitchToVideo) {
                        Icon(Icons.Default.OndemandVideo, contentDescription = "Switch to Video", tint = audioCyan)
                    }
                }
                if (onOpenEqualizer != null) {
                    IconButton(onClick = onOpenEqualizer, modifier = Modifier.testTag("audio_eq_btn")) {
                        Icon(Icons.Default.Equalizer, contentDescription = "Equalizer", tint = audioViolet)
                    }
                }
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = audioEmerald)
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            val artFrameModifier = Modifier
                .size(240.dp)
                .clip(RoundedCornerShape(28.dp))
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(listOf(audioCyan.copy(alpha = 0.7f), audioViolet.copy(alpha = 0.7f), audioCoral.copy(alpha = 0.7f))),
                    shape = RoundedCornerShape(28.dp)
                )
            val albumArtUri = remember(item?.albumId, item?.isPrivate) {
                if (item != null && !item.isPrivate && item.albumId != null) {
                    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), item.albumId!!)
                } else null
            }
            if (albumArtUri != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(albumArtUri)
                        .size(512)
                        .build(),
                    imageLoader = resolvedLoader,
                    placeholder = fallbackArtworkPainter,
                    error = fallbackArtworkPainter,
                    contentDescription = item?.title ?: "Audio cover",
                    contentScale = ContentScale.Crop,
                    modifier = artFrameModifier
                )
            } else if (fallbackArtworkPainter != null) {
                Image(
                    painter = fallbackArtworkPainter,
                    contentDescription = item?.title ?: "Audio cover",
                    contentScale = ContentScale.Crop,
                    modifier = artFrameModifier
                )
            } else {
                Box(
                    modifier = artFrameModifier
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = item?.title ?: "Audio cover",
                        tint = audioCyan,
                        modifier = Modifier.size(88.dp)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = item?.title ?: "No Track Selected",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    text = listOfNotNull(item?.artist, item?.album).joinToString(" • ")
                        .ifBlank { item?.folderName ?: "PD Audio Engine" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val errMsg = playbackState.error?.message
            val isLoadingAudio = errMsg == null && (
                playbackState.isBuffering ||
                    playbackState.lifecycleState == PdPlaybackLifecycleState.INITIALIZING ||
                    playbackState.lifecycleState == PdPlaybackLifecycleState.PREPARING
                )
            if (errMsg != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.testTag("audio_retry_btn")
                        ) {
                            Text("Retry")
                        }
                    }
                }
            } else if (isLoadingAudio) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_loading_indicator"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(0.55f),
                        color = audioCyan
                    )
                    Text(
                        text = "Loading audio...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val dur = playbackState.durationMs.coerceAtLeast(1L)
            val pos = (scrubMs ?: playbackState.positionMs).coerceIn(0L, dur)
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { scrubMs = it.toLong() },
                    onValueChangeFinished = {
                        scrubMs?.let { onSeekTo(it) }
                        scrubMs = null
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    valueRange = 0f..dur.toFloat()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(PdFormatUtils.formatDuration(pos), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(PdFormatUtils.formatDuration(dur), style = MaterialTheme.typography.labelMedium)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playbackState.shuffleEnabled) audioEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.size(68.dp).testTag("audio_play_pause_btn")
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(36.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = {
                    val all = PdRepeatMode.entries
                    val next = all[(all.indexOf(playbackState.repeatMode) + 1) % all.size]
                    onCycleRepeat(next)
                }) {
                    Icon(
                        imageVector = if (playbackState.repeatMode == PdRepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (playbackState.repeatMode != PdRepeatMode.OFF) audioAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = { showSpeedSleep = true },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = audioViolet.copy(alpha = 0.2f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = audioViolet, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${"%.2f".format(playbackState.playbackSpeed)}x")
                }
                FilledTonalButton(
                    onClick = { showSpeedSleep = true },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = audioAmber.copy(alpha = 0.18f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Default.Bedtime, contentDescription = null, tint = audioAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(playbackState.sleepTimerRemainingSec?.let { "${it / 60}m" } ?: "Sleep")
                }
                if (onOpenEqualizer != null) {
                    FilledTonalButton(
                        onClick = onOpenEqualizer,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = audioCoral.copy(alpha = 0.18f),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(Icons.Default.Equalizer, contentDescription = null, tint = audioCoral, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("EQ")
                    }
                }
            }
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
            Text(
                "Playback Queue (${playbackState.queue.size})",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(playbackState.queue) { idx, qItem ->
                    val current = idx == playbackState.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpQueue(idx); showQueueSheet = false }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = qItem.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showSpeedSleep) {
        PdSpeedRepeatAndSleepSheet(
            currentSpeed = playbackState.playbackSpeed,
            repeatMode = playbackState.repeatMode,
            sleepRemainingSec = playbackState.sleepTimerRemainingSec,
            onSelectSpeed = onSetSpeed,
            onSelectRepeat = onCycleRepeat,
            onStartSleepTimer = onStartSleepTimer,
            onCancelSleepTimer = onCancelSleepTimer,
            onDismiss = { showSpeedSleep = false }
        )
    }
}
