package com.pdplayer.sample

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdMediaType
import com.pdplayer.core.PdPlaybackUiConfig
import com.pdplayer.core.PdPlayerConfig
import com.pdplayer.core.PdPlayerController
import com.pdplayer.core.PdSubtitleStyleConfig
import com.pdplayer.ui.PdAudioPlayerView
import com.pdplayer.ui.PdVideoPlayerView
import kotlinx.coroutines.launch

private enum class SampleScreen {
    HOME,
    VIDEO_PLAYER,
    AUDIO_PLAYER
}

class SampleMainActivity : ComponentActivity() {

    private lateinit var controller: PdPlayerController
    private var inPipModeState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        controller = PdPlayerController(
            context = applicationContext,
            config = PdPlayerConfig(
                defaultDecoderMode = PdDecoderMode.AUTO,
                userAgent = "PDPlayerSample/1.0 (Android)"
            )
        )

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SampleRoot(
                    controller = controller,
                    isInPipMode = inPipModeState
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipModeState = isInPictureInPictureMode
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SampleRoot(
    controller: PdPlayerController,
    isInPipMode: Boolean
) {
    val playbackState by controller.state.collectAsStateWithLifecycle()
    val player by controller.activePlayerFlow.collectAsStateWithLifecycle()
    val telemetry by controller.decoderTelemetry.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf(SampleScreen.HOME) }
    var subtitleStyle by remember { mutableStateOf(PdSubtitleStyleConfig()) }
    var streamUrl by remember { mutableStateOf("https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4") }
    var urlError by remember { mutableStateOf<String?>(null) }

    val openMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val isAudio = uri.toString().lowercase().let {
                it.endsWith(".mp3") || it.endsWith(".flac") || it.endsWith(".m4a") || it.endsWith(".wav")
            }
            val item = PdMediaItem(
                uri = uri,
                title = uri.lastPathSegment ?: "Picked Media",
                mediaType = if (isAudio) PdMediaType.AUDIO else PdMediaType.VIDEO
            )
            controller.playMedia(item, audioOnly = isAudio)
            currentScreen = if (isAudio) SampleScreen.AUDIO_PLAYER else SampleScreen.VIDEO_PLAYER
        }
    }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val openSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                controller.attachExternalSubtitle(uri, subtitleStyle.encodingCharset)
            }
        }
    }

    BackHandler(enabled = currentScreen != SampleScreen.HOME) {
        if (currentScreen == SampleScreen.VIDEO_PLAYER) {
            controller.pause()
        }
        currentScreen = SampleScreen.HOME
    }

    when (currentScreen) {
        SampleScreen.HOME -> {
            Scaffold(
                topBar = {
                    TopAppBar(title = { Text("PD Player SDK Sample") })
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Reusable SDK Demo", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Demonstrates embedding :pdplayer-core (PdPlayerController) and :pdplayer-ui (PdVideoPlayerView & PdAudioPlayerView) independently of the main PD Player app.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Text("Decoder Mode", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PdDecoderMode.entries.forEach { mode ->
                            FilterChip(
                                selected = playbackState.decoderMode == mode,
                                onClick = { controller.setDecoderMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = streamUrl,
                        onValueChange = { streamUrl = it; urlError = null },
                        label = { Text("HTTPS Stream URL (MP4 / HLS / DASH)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    urlError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Button(
                        onClick = {
                            val parsed = runCatching { Uri.parse(streamUrl.trim()) }.getOrNull()
                            if (parsed == null || parsed.scheme?.lowercase() != "https" || parsed.host.isNullOrBlank()) {
                                urlError = "Enter a valid https:// media URL"
                            } else {
                                val item = PdMediaItem(
                                    uri = parsed,
                                    title = parsed.lastPathSegment ?: "Network Stream",
                                    mediaType = PdMediaType.VIDEO,
                                    isNetworkStream = true
                                )
                                controller.playMedia(item)
                                currentScreen = SampleScreen.VIDEO_PLAYER
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Play HTTPS Stream")
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = { openMediaLauncher.launch(arrayOf("video/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Video")
                        }
                        OutlinedButton(
                            onClick = { openMediaLauncher.launch(arrayOf("audio/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AudioFile, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Audio")
                        }
                    }

                    if (playbackState.currentItem != null) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                currentScreen = if (playbackState.audioOnlyMode) {
                                    SampleScreen.AUDIO_PLAYER
                                } else SampleScreen.VIDEO_PLAYER
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Resume: ${playbackState.currentItem?.title}")
                        }
                    }
                }
            }
        }

        SampleScreen.VIDEO_PLAYER -> {
            PdVideoPlayerView(
                playbackState = playbackState,
                player = player,
                uiConfig = PdPlaybackUiConfig(
                    toolbarShowScreenshot = false,
                    subtitles = subtitleStyle
                ),
                decoderTelemetry = telemetry,
                isInPipMode = isInPipMode,
                onBack = {
                    controller.pause()
                    currentScreen = SampleScreen.HOME
                },
                onTogglePlayPause = controller::togglePlayPause,
                onSeekTo = controller::seekTo,
                onSeekBy = controller::seekBy,
                onStepFrame = controller::stepFrame,
                onNext = controller::playNext,
                onPrevious = controller::playPrevious,
                onSetSpeed = controller::setPlaybackSpeed,
                onSetTempSpeed = controller::setTemporarySpeed,
                onSetRepeat = controller::setRepeatMode,
                onCycleAspectRatio = controller::setAspectRatio,
                onRotate90 = controller::rotateVideo90,
                onSelectDecoder = controller::setDecoderMode,
                onSelectAudioTrack = controller::selectAudioTrack,
                onSelectSubtitleTrack = controller::selectSubtitleTrack,
                onDisableSubtitles = controller::disableSubtitles,
                onPickExternalSubtitle = { openSubtitleLauncher.launch(arrayOf("*/*")) },
                onUpdateSubtitleDelay = { delayMs ->
                    controller.updateSubtitleDelay(delayMs, subtitleStyle.encodingCharset)
                },
                onUpdateSubtitleStyle = { subtitleStyle = it },
                onStartSleepTimer = controller::startSleepTimer,
                onCancelSleepTimer = controller::cancelSleepTimer,
                onSetAbA = controller::setAbPointA,
                onSetAbB = controller::setAbPointB,
                onClearAb = controller::clearAbRepeat,
                onToggleAudioOnly = controller::toggleAudioOnlyMode,
                onOpenAudioPlayer = { currentScreen = SampleScreen.AUDIO_PLAYER },
                onRetry = controller::retry
            )
        }

        SampleScreen.AUDIO_PLAYER -> {
            PdAudioPlayerView(
                playbackState = playbackState,
                onBack = { currentScreen = SampleScreen.HOME },
                onTogglePlayPause = controller::togglePlayPause,
                onSeekTo = controller::seekTo,
                onNext = controller::playNext,
                onPrevious = controller::playPrevious,
                onToggleShuffle = controller::toggleShuffle,
                onCycleRepeat = controller::setRepeatMode,
                onSetSpeed = controller::setPlaybackSpeed,
                onStartSleepTimer = controller::startSleepTimer,
                onCancelSleepTimer = controller::cancelSleepTimer,
                onJumpQueue = controller::jumpToQueueIndex,
                onSwitchToVideo = {
                    controller.setAudioOnlyMode(false)
                    currentScreen = SampleScreen.VIDEO_PLAYER
                }
            )
        }
    }
}
