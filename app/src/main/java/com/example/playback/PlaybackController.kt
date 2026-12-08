package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.AppContainer
import com.example.data.local.db.VideoSettingsEntity
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.DecoderMode
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PlaybackTrackInfo
import com.example.domain.model.RepeatModeOption
import com.google.common.util.concurrent.ListenableFuture
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdPlaybackLifecycleState
import com.pdplayer.core.PdPlayerConfig
import com.pdplayer.core.PdPlayerController
import com.pdplayer.core.PdPlayerEvent
import com.pdplayer.core.PdSubtitleCueItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class PlaybackUiState(
    val currentItem: MediaItemModel? = null,
    val queue: List<MediaItemModel> = emptyList(),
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
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val shuffleEnabled: Boolean = false,
    val audioOnlyMode: Boolean = false,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val rotationDegrees: Int = 0,
    val audioTracks: List<PlaybackTrackInfo> = emptyList(),
    val subtitleTracks: List<PlaybackTrackInfo> = emptyList(),
    val activeSubtitleCues: List<String> = emptyList(),
    val loadedSubtitleCues: List<PdSubtitleCueItem> = emptyList(),
    val externalSubtitleUri: Uri? = null,
    val externalSubtitleLabel: String? = null,
    val subtitleDelayMs: Long = 0L,
    val abRepeatStartMs: Long? = null,
    val abRepeatEndMs: Long? = null,
    val sleepTimerRemainingSec: Int? = null,
    val errorMessage: String? = null,
    val lifecycleState: PdPlaybackLifecycleState = PdPlaybackLifecycleState.IDLE,
    val hasRenderedFirstFrame: Boolean = false
)

/**
 * Main application playback coordinator backed by the shared `:pdplayer-core` [PdPlayerController].
 * Bridges MediaSessionService ([PdPlaybackService]) via async [MediaController], while persisting
 * Room playback history and per-video preferences in the main app.
 */
@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val container: AppContainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var connectionDeferred: CompletableDeferred<MediaController>? = null
    private var preparePlayJob: Job? = null
    private var isReleased = false

    private val itemsByUri = ConcurrentHashMap<String, MediaItemModel>()

    val coreController: PdPlayerController = PdPlayerController(
        context = context,
        config = PdPlayerConfig(
            defaultDecoderMode = container.activeDecoderMode.toCore(),
            userAgent = "PDPlayer/1.0 (Android)",
            lowMemoryMode = container.lowMemoryMode,
            autoPlayNext = container.autoPlayNext,
            batterySaverMode = container.batterySaverMode,
            manageAudioEffects = false,
            customDataSourceFactory = container.createMediaDataSourceFactory()
        ),
        externalPlayerProvider = { awaitConnectedMediaController() },
        onSetExactSeekMode = { exact ->
            mediaController?.sendCustomCommand(
                SessionCommand(PdPlaybackService.ACTION_SET_SEEK_EXACT, Bundle.EMPTY),
                Bundle().apply { putBoolean(PdPlaybackService.EXTRA_EXACT, exact) }
            )
        },
        onApplyExternalDecoderMode = { mode, seekPosMs, shouldPlay, reprepare ->
            val appMode = mode.toApp()
            container.hasExplicitDecoderOverride = true
            container.activeDecoderMode = appMode
            container.resetVideoDecoderTelemetrySwitching()
            val mc = mediaController
            if (mc != null && mc.isConnected) {
                mc.sendCustomCommand(
                    SessionCommand(PdPlaybackService.ACTION_SET_DECODER_MODE, Bundle.EMPTY),
                    Bundle().apply {
                        putString(PdPlaybackService.EXTRA_DECODER_MODE, appMode.name)
                        putLong(PdPlaybackService.EXTRA_SEEK_POS_MS, seekPosMs)
                        putBoolean(PdPlaybackService.EXTRA_SHOULD_PLAY, shouldPlay)
                        putBoolean(PdPlaybackService.EXTRA_REPREPARE, reprepare)
                    }
                )
                reprepare
            } else {
                false
            }
        }
    )

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    val activePlayerFlow: StateFlow<Player?> = coreController.activePlayerFlow

    private var lastSavedPositionTick = 0L
    private var wasPlaying = false

    init {
        val initialTel = container.decoderTelemetry.value
        coreController.updateExternalVideoFormatTelemetry(initialTel.frameRate, initialTel.videoBitrate)

        scope.launch {
            coreController.state.collect { coreState ->
                _uiState.value = coreState.toApp { resolveAppItem(it) }

                if (wasPlaying && !coreState.isPlaying) {
                    saveCurrentProgress()
                }
                wasPlaying = coreState.isPlaying

                if (coreState.isPlaying && abs(coreState.positionMs - lastSavedPositionTick) >= 3000L) {
                    lastSavedPositionTick = coreState.positionMs
                    saveCurrentProgress()
                }
            }
        }

        scope.launch {
            coreController.events.collect { event ->
                if (event is PdPlayerEvent.PlaybackEnded) {
                    saveCurrentProgress()
                }
            }
        }

        scope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                coreController.setAutoPlayNext(prefs.autoPlayNext)
                coreController.setBatterySaverMode(prefs.batterySaverMode)
                coreController.applyAudioFx(prefs.audioFx.toCore())
            }
        }
    }

    private fun resolveAppItem(coreItem: PdMediaItem): MediaItemModel {
        return itemsByUri[coreItem.uri.toString()] ?: coreItem.toApp()
    }

    fun ensureConnected() {
        if (isReleased) return
        val existing = mediaController
        if (existing != null) {
            if (existing.isConnected) return
            mediaController = null
            coreController.detachExternalPlayerIfSame(existing)
        }
        if (controllerFuture != null) return

        val deferred = CompletableDeferred<MediaController>()
        connectionDeferred = deferred
        val sessionToken = SessionToken(context, ComponentName(context, PdPlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (mediaController === controller) {
                        mediaController = null
                    }
                    controllerFuture = null
                    connectionDeferred = null
                    coreController.detachExternalPlayerIfSame(controller)
                }
            })
            .buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                if (isReleased) {
                    controller.release()
                    deferred.cancel()
                    return@runCatching
                }
                mediaController = controller
                coreController.attachExternalPlayer(controller)
                deferred.complete(controller)
            }.onFailure { err ->
                if (controllerFuture === future) controllerFuture = null
                if (connectionDeferred === deferred) connectionDeferred = null
                deferred.completeExceptionally(err)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private suspend fun awaitConnectedMediaController(): MediaController {
        val current = mediaController
        if (current != null && current.isConnected) return current
        ensureConnected()
        val deferred = connectionDeferred ?: CompletableDeferred<MediaController>().also {
            connectionDeferred = it
        }
        return try {
            withTimeout(2_500L) {
                deferred.await()
            }
        } catch (t: Throwable) {
            if (mediaController?.isConnected != true) {
                controllerFuture?.let { MediaController.releaseFuture(it) }
                controllerFuture = null
                connectionDeferred = null
                mediaController = null
            }
            if (t is kotlinx.coroutines.TimeoutCancellationException) {
                throw IllegalStateException("Playback service connection timed out", t)
            }
            throw t
        }
    }

    fun playMedia(
        item: MediaItemModel,
        queue: List<MediaItemModel> = listOf(item),
        audioOnly: Boolean = item.mediaType == MediaType.AUDIO
    ) {
        if (isReleased) return
        preparePlayJob?.cancel()
        lastSavedPositionTick = 0L

        preparePlayJob = scope.launch {
            val prefs = container.latestPreferences
            val itemUriStr = item.uri.toString()
            val prepared = withContext(Dispatchers.IO) {
                val settingsDeferred = async { container.mediaRepository.getVideoSettings(itemUriStr) }
                val resumeDeferred = async {
                    if (prefs.resumePlayback) {
                        container.mediaRepository.getSavedPositionMs(itemUriStr)
                    } else 0L
                }
                val savedSettings = settingsDeferred.await()
                val resumeMs = resumeDeferred.await()

                val startPos = if (item.durationMs > 0 && resumeMs >= item.durationMs - 4000L) 0L else resumeMs
                val effectiveSpeed = savedSettings?.playbackSpeed ?: prefs.defaultPlaybackSpeed
                val effectiveAspect = savedSettings?.let {
                    runCatching { AspectRatioMode.valueOf(it.aspectRatio) }.getOrNull()
                } ?: prefs.defaultAspectRatio
                val effectiveDecoder = savedSettings?.let {
                    runCatching { DecoderMode.valueOf(it.decoderMode) }.getOrNull()
                } ?: prefs.decoderMode
                val effectiveDelay = savedSettings?.subtitleDelayMs ?: prefs.subtitles.defaultDelayMs
                val effectiveRotation = savedSettings?.rotationDegrees ?: 0
                val extSubUri: Uri? = savedSettings?.externalSubtitleUri?.let { Uri.parse(it) }

                PreparedPlaybackConfig(
                    startPos = startPos,
                    effectiveSpeed = effectiveSpeed,
                    effectiveAspect = effectiveAspect,
                    effectiveDecoder = effectiveDecoder,
                    hasSavedDecoder = savedSettings != null,
                    effectiveDelay = effectiveDelay,
                    effectiveRotation = effectiveRotation,
                    extSubUri = extSubUri,
                    subtitleEncoding = prefs.subtitles.encodingCharset,
                    autoPlayNext = prefs.autoPlayNext,
                    batterySaverMode = prefs.batterySaverMode
                )
            }
            if (!isActive || isReleased) return@launch

            if (itemsByUri.size > 500) {
                itemsByUri.clear()
            }
            queue.forEach { itemsByUri[it.uri.toString()] = it }
            itemsByUri[itemUriStr] = item

            container.hasExplicitDecoderOverride = prepared.hasSavedDecoder
            container.activeDecoderMode = prepared.effectiveDecoder
            coreController.setAutoPlayNext(prepared.autoPlayNext)
            coreController.setBatterySaverMode(prepared.batterySaverMode)
            coreController.playMedia(
                item = item.toCore(),
                queue = queue.map { it.toCore() },
                startPositionMs = prepared.startPos,
                audioOnly = audioOnly,
                externalSubtitleUri = prepared.extSubUri,
                subtitleEncoding = prepared.subtitleEncoding,
                subtitleDelayMs = prepared.effectiveDelay,
                autoPlay = true,
                playbackSpeed = prepared.effectiveSpeed,
                aspectRatioMode = prepared.effectiveAspect.toCore(),
                decoderMode = prepared.effectiveDecoder.toCore(),
                rotationDegrees = prepared.effectiveRotation
            )

            // Detect sidecar subtitle asynchronously AFTER starting playback so playback startup stays instant
            if (prepared.extSubUri == null &&
                !audioOnly &&
                !item.isPrivate &&
                !item.isNetworkStream &&
                prefs.subtitles.autoDetectExternalSubtitles
            ) {
                scope.launch {
                    val detected = withContext(Dispatchers.IO) {
                        container.subtitleEngine.findMatchingExternalSubtitle(item)
                    } ?: return@launch
                    val cur = coreController.state.value
                    if (!isReleased && cur.currentItem?.uri == item.uri && cur.externalSubtitleUri == null) {
                        coreController.attachExternalSubtitle(detected, prepared.subtitleEncoding)
                    }
                }
            }
        }
    }

    private data class PreparedPlaybackConfig(
        val startPos: Long,
        val effectiveSpeed: Float,
        val effectiveAspect: AspectRatioMode,
        val effectiveDecoder: DecoderMode,
        val hasSavedDecoder: Boolean,
        val effectiveDelay: Long,
        val effectiveRotation: Int,
        val extSubUri: Uri?,
        val subtitleEncoding: String,
        val autoPlayNext: Boolean,
        val batterySaverMode: Boolean
    )

    fun togglePlayPause() = coreController.togglePlayPause()

    fun pause() = coreController.pause()

    fun play() = coreController.play()

    fun seekTo(positionMs: Long) = coreController.seekTo(positionMs)

    fun seekBy(deltaMs: Long) = coreController.seekBy(deltaMs)

    fun stepFrame(forward: Boolean) = coreController.stepFrame(forward)

    internal fun computeFrameStepMs(fps: Float): Long = coreController.computeFrameStepMs(fps)

    fun playNext() = coreController.playNext()

    fun playPrevious() = coreController.playPrevious()

    fun jumpToQueueIndex(index: Int) = coreController.jumpToQueueIndex(index)

    fun setPlaybackSpeed(speed: Float) {
        coreController.setPlaybackSpeed(speed)
        persistCurrentVideoSettings()
    }

    fun stepPlaybackSpeed(delta: Float) {
        coreController.stepPlaybackSpeed(delta)
        persistCurrentVideoSettings()
    }

    fun setTemporarySpeed(speed: Float?) = coreController.setTemporarySpeed(speed)

    fun setRepeatMode(option: RepeatModeOption) = coreController.setRepeatMode(option.toCore())

    fun toggleShuffle() = coreController.toggleShuffle()

    fun setAspectRatio(mode: AspectRatioMode) {
        coreController.setAspectRatio(mode.toCore())
        persistCurrentVideoSettings()
    }

    fun rotateVideo90() {
        coreController.rotateVideo90()
        persistCurrentVideoSettings()
    }

    fun toggleAudioOnlyMode() = coreController.toggleAudioOnlyMode()

    fun setAudioOnlyMode(enabled: Boolean) {
        coreController.setAudioOnlyMode(enabled)
        _uiState.value = _uiState.value.copy(audioOnlyMode = enabled)
    }

    fun setDecoderMode(mode: DecoderMode) {
        container.hasExplicitDecoderOverride = true
        container.activeDecoderMode = mode
        container.resetVideoDecoderTelemetrySwitching()
        coreController.setDecoderMode(mode.toCore())
        persistCurrentVideoSettings()
    }

    fun retryCurrentMedia() = coreController.retry()

    fun selectAudioTrack(track: PlaybackTrackInfo) = coreController.selectAudioTrack(track.toCore())

    fun selectSubtitleTrack(track: PlaybackTrackInfo) = coreController.selectSubtitleTrack(track.toCore())

    fun disableSubtitles() = coreController.disableSubtitles()

    fun launchAttachExternalSubtitle(
        uri: Uri,
        encodingOverride: String? = null,
        onComplete: (Result<String>) -> Unit = {}
    ) {
        scope.launch {
            val result = attachExternalSubtitle(uri, encodingOverride)
            onComplete(result)
        }
    }

    suspend fun attachExternalSubtitle(uri: Uri, encodingOverride: String? = null): Result<String> {
        val encoding = encodingOverride ?: container.latestPreferences.subtitles.encodingCharset
        val result = coreController.attachExternalSubtitle(uri, encoding)
        if (result.isSuccess) {
            persistCurrentVideoSettings()
        }
        return result
    }

    fun updateSubtitleDelay(newDelayMs: Long) {
        val encoding = container.latestPreferences.subtitles.encodingCharset
        coreController.updateSubtitleDelay(newDelayMs, encoding)
        persistCurrentVideoSettings()
    }

    fun applyEditedSubtitleCues(
        cues: List<PdSubtitleCueItem>,
        label: String = "Edited Subtitles",
        onComplete: (Result<Uri>) -> Unit = {}
    ) {
        scope.launch {
            val res = coreController.applySubtitleCues(cues, label)
            if (res.isSuccess) {
                persistCurrentVideoSettings()
            }
            onComplete(res)
        }
    }

    fun exportLoadedSubtitles(format: String): String? =
        coreController.exportLoadedSubtitles(format)

    fun setAbPointA() = coreController.setAbPointA()

    fun setAbPointB() = coreController.setAbPointB()

    fun clearAbRepeat() = coreController.clearAbRepeat()

    fun startSleepTimer(minutes: Int) = coreController.startSleepTimer(minutes)

    fun cancelSleepTimer() = coreController.cancelSleepTimer()

    fun saveCurrentProgress() {
        val state = _uiState.value
        val item = state.currentItem ?: return
        if (item.isPrivate) return // Do not leak private vault filenames into general playback history
        val pos = mediaController?.currentPosition ?: state.positionMs
        val dur = mediaController?.duration?.takeIf { it > 0 } ?: state.durationMs
        scope.launch {
            container.mediaRepository.recordPlaybackProgress(
                uri = item.uri.toString(),
                title = item.title,
                mediaType = item.mediaType,
                positionMs = pos,
                durationMs = dur
            )
        }
    }

    private fun persistCurrentVideoSettings() {
        val state = _uiState.value
        val item = state.currentItem ?: return
        if (item.isPrivate) return
        scope.launch {
            container.mediaRepository.saveVideoSettings(
                VideoSettingsEntity(
                    uri = item.uri.toString(),
                    aspectRatio = state.aspectRatioMode.name,
                    decoderMode = state.decoderMode.name,
                    playbackSpeed = state.playbackSpeed,
                    externalSubtitleUri = state.externalSubtitleUri?.toString(),
                    subtitleDelayMs = state.subtitleDelayMs,
                    rotationDegrees = state.rotationDegrees
                )
            )
        }
    }

    fun stopAndClearPrivatePlayback(): Boolean {
        val current = _uiState.value.currentItem ?: coreController.state.value.currentItem?.let { resolveAppItem(it) }
        val isPriv = current?.isPrivate == true || current?.uri?.scheme == "pdvault"
        if (!isPriv) return false
        itemsByUri.clear()
        coreController.clearCurrentMedia()
        return true
    }

    fun clearError() = coreController.clearError()

    fun release() {
        isReleased = true
        preparePlayJob?.cancel()
        preparePlayJob = null
        coreController.release()
        connectionDeferred?.cancel()
        connectionDeferred = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        itemsByUri.clear()
        scope.cancel()
    }
}
