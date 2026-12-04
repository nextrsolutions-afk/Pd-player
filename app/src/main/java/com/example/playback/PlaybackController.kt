package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlaybackUiState(
    val currentItem: MediaItemModel? = null,
    val queue: List<MediaItemModel> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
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
    val externalSubtitleUri: Uri? = null,
    val externalSubtitleLabel: String? = null,
    val subtitleDelayMs: Long = 0L,
    val abRepeatStartMs: Long? = null,
    val abRepeatEndMs: Long? = null,
    val sleepTimerRemainingSec: Int? = null,
    val errorMessage: String? = null
)

@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val container: AppContainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _activePlayerFlow = MutableStateFlow<Player?>(null)
    val activePlayerFlow: StateFlow<Player?> = _activePlayerFlow.asStateFlow()

    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var lastSavedPositionTick = 0L
    private var pendingAction: ((MediaController) -> Unit)? = null

    fun ensureConnected() {
        if (mediaController != null || controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PdPlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val controller = future.get()
                mediaController = controller
                _activePlayerFlow.value = controller
                attachListeners(controller)
                startPositionTicker()
                pendingAction?.invoke(controller)
                pendingAction = null
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Playback service error") }
                controllerFuture = null
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(block: (MediaController) -> Unit) {
        val current = mediaController
        if (current != null) {
            block(current)
        } else {
            pendingAction = block
            ensureConnected()
        }
    }

    private fun attachListeners(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (!isPlaying) saveCurrentProgress()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _uiState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = player.duration.takeIf { d -> d > 0 } ?: it.durationMs
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveCurrentProgress()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = player.currentMediaItemIndex
                val queueItem = _uiState.value.queue.getOrNull(idx)
                _uiState.update {
                    it.copy(
                        currentIndex = idx,
                        currentItem = queueItem ?: it.currentItem,
                        abRepeatStartMs = null,
                        abRepeatEndMs = null,
                        activeSubtitleCues = emptyList(),
                        errorMessage = null
                    )
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                _uiState.update {
                    it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                parseTracks(tracks)
            }

            override fun onCues(cueGroup: CueGroup) {
                val lines = cueGroup.cues.mapNotNull { cue -> cue.text?.toString()?.trim() }
                    .filter { it.isNotEmpty() }
                _uiState.update { it.copy(activeSubtitleCues = lines) }
            }

            override fun onPlayerError(error: PlaybackException) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
                    )
                }
            }
        })
    }

    private fun parseTracks(tracks: Tracks) {
        val audioList = mutableListOf<PlaybackTrackInfo>()
        val subList = mutableListOf<PlaybackTrackInfo>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            for (trackIdx in 0 until group.length) {
                val format = group.getTrackFormat(trackIdx)
                val selected = group.isTrackSelected(trackIdx)
                val supported = group.isTrackSupported(trackIdx)
                val lang = format.language?.takeIf { it != "und" }
                val baseLabel = format.label ?: lang?.uppercase() ?: "Track ${trackIdx + 1}"

                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val ch = if (format.channelCount > 0) " • ${format.channelCount}ch" else ""
                        audioList.add(
                            PlaybackTrackInfo(
                                groupIndex = groupIdx,
                                trackIndex = trackIdx,
                                label = "$baseLabel$ch",
                                language = lang,
                                codec = format.sampleMimeType,
                                channelCount = format.channelCount,
                                sampleRate = format.sampleRate,
                                bitrate = format.bitrate,
                                isSelected = selected,
                                isSupported = supported
                            )
                        )
                    }
                    C.TRACK_TYPE_TEXT -> {
                        subList.add(
                            PlaybackTrackInfo(
                                groupIndex = groupIdx,
                                trackIndex = trackIdx,
                                label = baseLabel,
                                language = lang,
                                codec = format.sampleMimeType,
                                isSelected = selected,
                                isSupported = supported
                            )
                        )
                    }
                }
            }
        }
        _uiState.update { it.copy(audioTracks = audioList, subtitleTracks = subList) }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val p = mediaController
                if (p != null && p.mediaItemCount > 0) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.takeIf { it > 0 } ?: _uiState.value.durationMs
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }

                    // Check A-B repeat loop
                    val state = _uiState.value
                    val a = state.abRepeatStartMs
                    val b = state.abRepeatEndMs
                    if (a != null && b != null && b > a && pos >= b) {
                        p.seekTo(a)
                    }

                    // Persist resume position every ~3 seconds during playback
                    if (p.isPlaying && kotlin.math.abs(pos - lastSavedPositionTick) >= 3000L) {
                        lastSavedPositionTick = pos
                        saveCurrentProgress()
                    }
                }
                delay(250L)
            }
        }
    }

    fun playMedia(
        item: MediaItemModel,
        queue: List<MediaItemModel> = listOf(item),
        audioOnly: Boolean = item.mediaType == MediaType.AUDIO
    ) {
        scope.launch {
            val prepared = withContext(Dispatchers.IO) {
                val prefs = container.preferencesRepository.preferencesFlow.first()
                val savedSettings = container.mediaRepository.getVideoSettings(item.uri.toString())
                val resumeMs = if (prefs.resumePlayback) {
                    container.mediaRepository.getSavedPositionMs(item.uri.toString())
                } else 0L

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

                container.activeDecoderMode = effectiveDecoder

                var extSubUri: Uri? = savedSettings?.externalSubtitleUri?.let { Uri.parse(it) }
                if (extSubUri == null && !audioOnly && prefs.subtitles.autoDetectExternalSubtitles) {
                    extSubUri = container.subtitleEngine.findMatchingExternalSubtitle(item)
                }

                val startIdx = queue.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
                val mediaItems = queue.mapIndexed { idx, qItem ->
                    val subConfig = if (idx == startIdx && extSubUri != null) {
                        container.subtitleEngine.prepareExternalSubtitle(
                            extSubUri,
                            prefs.subtitles.encodingCharset,
                            effectiveDelay
                        ).getOrNull()?.config
                    } else null
                    buildMedia3Item(qItem, subConfig)
                }
                PreparedPlayback(
                    startPos = startPos,
                    startIdx = startIdx,
                    effectiveSpeed = effectiveSpeed,
                    effectiveAspect = effectiveAspect,
                    effectiveDecoder = effectiveDecoder,
                    effectiveDelay = effectiveDelay,
                    effectiveRotation = effectiveRotation,
                    extSubUri = extSubUri,
                    mediaItems = mediaItems
                )
            }

            _uiState.update {
                it.copy(
                    currentItem = item,
                    queue = queue,
                    currentIndex = prepared.startIdx,
                    audioOnlyMode = audioOnly,
                    playbackSpeed = prepared.effectiveSpeed,
                    aspectRatioMode = prepared.effectiveAspect,
                    decoderMode = prepared.effectiveDecoder,
                    subtitleDelayMs = prepared.effectiveDelay,
                    externalSubtitleUri = prepared.extSubUri,
                    externalSubtitleLabel = prepared.extSubUri?.lastPathSegment,
                    rotationDegrees = prepared.effectiveRotation,
                    abRepeatStartMs = null,
                    abRepeatEndMs = null,
                    errorMessage = null
                )
            }

            withController { player ->
                player.setMediaItems(prepared.mediaItems, prepared.startIdx, prepared.startPos)
                player.playbackParameters = PlaybackParameters(prepared.effectiveSpeed)
                player.prepare()
                player.play()
            }
        }
    }

    private data class PreparedPlayback(
        val startPos: Long,
        val startIdx: Int,
        val effectiveSpeed: Float,
        val effectiveAspect: AspectRatioMode,
        val effectiveDecoder: DecoderMode,
        val effectiveDelay: Long,
        val effectiveRotation: Int,
        val extSubUri: Uri?,
        val mediaItems: List<MediaItem>
    )

    private fun buildMedia3Item(
        item: MediaItemModel,
        subtitleConfig: MediaItem.SubtitleConfiguration? = null
    ): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(item.uri)
            .setMediaId(item.uri.toString())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setArtist(item.artist ?: item.folderName)
                    .setAlbumTitle(item.album)
                    .build()
            )
        if (subtitleConfig != null) {
            builder.setSubtitleConfigurations(listOf(subtitleConfig))
        }
        return builder.build()
    }

    fun togglePlayPause() {
        withController { p ->
            if (p.isPlaying) p.pause() else p.play()
        }
    }

    fun pause() {
        mediaController?.pause()
    }

    fun play() {
        mediaController?.play()
    }

    fun seekTo(positionMs: Long) {
        withController { p ->
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            p.seekTo(positionMs.coerceIn(0L, dur))
        }
    }

    fun seekBy(deltaMs: Long) {
        withController { p ->
            val target = (p.currentPosition + deltaMs).coerceAtLeast(0L)
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            p.seekTo(target.coerceAtMost(dur))
        }
    }

    fun stepFrame(forward: Boolean) {
        withController { p ->
            if (p.isPlaying) p.pause()
            val frameStepMs = computeFrameStepMs(container.decoderTelemetry.value.frameRate)
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            val target = if (forward) {
                (p.currentPosition + frameStepMs).coerceAtMost(dur)
            } else {
                (p.currentPosition - frameStepMs).coerceAtLeast(0L)
            }
            p.seekTo(target)
        }
    }

    internal fun computeFrameStepMs(fps: Float): Long {
        return if (fps in 1f..240f) {
            kotlin.math.round(1000f / fps).toLong().coerceIn(8L, 100L)
        } else {
            33L
        }
    }

    fun playNext() {
        withController { p ->
            if (p.hasNextMediaItem()) p.seekToNextMediaItem()
        }
    }

    fun playPrevious() {
        withController { p ->
            if (p.currentPosition > 3500L) {
                p.seekTo(0L)
            } else if (p.hasPreviousMediaItem()) {
                p.seekToPreviousMediaItem()
            }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        withController { p ->
            if (index in 0 until p.mediaItemCount) {
                p.seekTo(index, 0L)
                p.play()
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4.0f)
        _uiState.update { it.copy(playbackSpeed = clamped) }
        withController { p -> p.playbackParameters = PlaybackParameters(clamped) }
        persistCurrentVideoSettings()
    }

    fun setTemporarySpeed(speed: Float?) {
        val target = (speed ?: _uiState.value.playbackSpeed).coerceIn(0.25f, 4.0f)
        mediaController?.playbackParameters = PlaybackParameters(target)
    }

    fun setRepeatMode(option: RepeatModeOption) {
        _uiState.update { it.copy(repeatMode = option) }
        withController { p ->
            p.repeatMode = when (option) {
                RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
                RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
                RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
            }
        }
    }

    fun toggleShuffle() {
        val next = !_uiState.value.shuffleEnabled
        _uiState.update { it.copy(shuffleEnabled = next) }
        withController { p -> p.shuffleModeEnabled = next }
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatioMode = mode) }
        persistCurrentVideoSettings()
    }

    fun rotateVideo90() {
        val next = (_uiState.value.rotationDegrees + 90) % 360
        _uiState.update { it.copy(rotationDegrees = next) }
        persistCurrentVideoSettings()
    }

    fun toggleAudioOnlyMode() {
        _uiState.update { it.copy(audioOnlyMode = !it.audioOnlyMode) }
    }

    fun setDecoderMode(mode: DecoderMode) {
        container.activeDecoderMode = mode
        container.resetVideoDecoderTelemetrySwitching()
        _uiState.update { it.copy(decoderMode = mode, errorMessage = null) }
        persistCurrentVideoSettings()
        withController { p ->
            val pos = p.currentPosition
            val wasPlaying = p.isPlaying
            p.stop()
            p.prepare()
            p.seekTo(pos)
            p.playWhenReady = wasPlaying
        }
    }

    fun retryCurrentMedia() {
        _uiState.update { it.copy(errorMessage = null) }
        withController { p ->
            val pos = p.currentPosition.coerceAtLeast(0L)
            p.prepare()
            if (pos > 0L) p.seekTo(pos)
            p.play()
        }
    }

    fun selectAudioTrack(track: PlaybackTrackInfo) {
        withController { p ->
            val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return@withController
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                .build()
        }
    }

    fun selectSubtitleTrack(track: PlaybackTrackInfo) {
        withController { p ->
            val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return@withController
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                .build()
        }
    }

    fun disableSubtitles() {
        withController { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
        _uiState.update { it.copy(activeSubtitleCues = emptyList()) }
    }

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
        val item = _uiState.value.currentItem ?: return Result.failure(IllegalStateException("No active media"))
        val delayMs = _uiState.value.subtitleDelayMs
        val prep = withContext(Dispatchers.IO) {
            val encoding = encodingOverride ?: container.preferencesRepository.preferencesFlow.first().subtitles.encodingCharset
            container.subtitleEngine.prepareExternalSubtitle(uri, encoding, delayMs)
        }
        prep.onSuccess { result ->
            _uiState.update {
                it.copy(
                    externalSubtitleUri = uri,
                    externalSubtitleLabel = result.config.label ?: uri.lastPathSegment
                )
            }
            persistCurrentVideoSettings()
            withController { p ->
                val idx = p.currentMediaItemIndex.coerceAtLeast(0)
                val pos = p.currentPosition
                val wasPlaying = p.isPlaying
                val updatedItem = buildMedia3Item(item, result.config)
                p.replaceMediaItem(idx, updatedItem)
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
                p.seekTo(idx, pos)
                p.prepare()
                p.playWhenReady = wasPlaying
            }
        }
        return prep.map { it.formatLabel }
    }

    fun updateSubtitleDelay(newDelayMs: Long) {
        _uiState.update { it.copy(subtitleDelayMs = newDelayMs) }
        persistCurrentVideoSettings()
        val extUri = _uiState.value.externalSubtitleUri
        if (extUri != null) {
            launchAttachExternalSubtitle(extUri)
        }
    }

    fun setAbPointA() {
        val pos = mediaController?.currentPosition ?: return
        _uiState.update { it.copy(abRepeatStartMs = pos, abRepeatEndMs = null) }
    }

    fun setAbPointB() {
        val pos = mediaController?.currentPosition ?: return
        val a = _uiState.value.abRepeatStartMs ?: 0L
        if (pos > a + 500L) {
            _uiState.update { it.copy(abRepeatEndMs = pos) }
        }
    }

    fun clearAbRepeat() {
        _uiState.update { it.copy(abRepeatStartMs = null, abRepeatEndMs = null) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingSec = null) }
            return
        }
        sleepTimerJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0 && isActive) {
                _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            _uiState.update { it.copy(sleepTimerRemainingSec = null) }
            pause()
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _uiState.update { it.copy(sleepTimerRemainingSec = null) }
    }

    fun saveCurrentProgress() {
        val item = _uiState.value.currentItem ?: return
        if (item.isPrivate) return // Do not leak private vault filenames into general playback history
        val pos = mediaController?.currentPosition ?: _uiState.value.positionMs
        val dur = mediaController?.duration?.takeIf { it > 0 } ?: _uiState.value.durationMs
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

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun release() {
        positionTickerJob?.cancel()
        positionTickerJob = null
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        pendingAction = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        _activePlayerFlow.value = null
    }
}
