package com.pdplayer.core

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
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
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Headless reusable Media3 playback controller for PD Player SDK consumers.
 * Zero Activity / Vault / DB / UI dependencies.
 * Can run standalone in-process (managing its own ExoPlayer) or bind to an external Player.
 */
@OptIn(UnstableApi::class)
class PdPlayerController(
    context: Context,
    private val config: PdPlayerConfig = PdPlayerConfig(),
    private val externalPlayerProvider: (suspend () -> Player)? = null,
    private val onSetExactSeekMode: ((Boolean) -> Unit)? = null,
    private val onApplyExternalDecoderMode: ((mode: PdDecoderMode, seekPosMs: Long, shouldPlay: Boolean, reprepare: Boolean) -> Boolean)? = null
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val audioProcessor = PdBalanceAndBoostAudioProcessor()
    val audioEffectController = PdAudioEffectController()
    val subtitleEngine = PdSubtitleEngine(appContext)
    val audioCapabilities: StateFlow<PdAudioEffectCapabilities> = audioEffectController.capabilities

    @Volatile
    var activeDecoderMode: PdDecoderMode = config.defaultDecoderMode

    @Volatile
    var latestAudioFxConfig: PdAudioFxConfig = PdAudioFxConfig()

    @Volatile
    private var autoPlayNextEnabled: Boolean = config.autoPlayNext

    @Volatile
    private var batterySaverModeEnabled: Boolean = config.batterySaverMode

    private val _state = MutableStateFlow(PdPlaybackState(decoderMode = config.defaultDecoderMode))
    val state: StateFlow<PdPlaybackState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<PdPlayerEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<PdPlayerEvent> = _events.asSharedFlow()

    private val _decoderTelemetry = MutableStateFlow(PdDecoderTelemetry())
    val decoderTelemetry: StateFlow<PdDecoderTelemetry> = _decoderTelemetry.asStateFlow()

    private val _activePlayerFlow = MutableStateFlow<Player?>(null)
    val activePlayerFlow: StateFlow<Player?> = _activePlayerFlow.asStateFlow()

    private var managedPlayer: Player? = null
    private var ownsPlayerInstance: Boolean = false
    private var playMediaJob: Job? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var restoreSeekParamsJob: Job? = null
    private var savedSeekParameters: SeekParameters = SeekParameters.DEFAULT
    private var exactSeekApplied: Boolean = false
    private var isReleased = false

    // Track decoder modes already attempted per media URI to avoid retry loops while
    // allowing a second decoder path when the first fallback also fails.
    private val decoderModesAttemptedByUri = mutableMapOf<String, MutableSet<PdDecoderMode>>()
    private var autoSwFallbackAttemptedForUri: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val pState = managedPlayer?.playbackState ?: Player.STATE_IDLE
            _state.update { current ->
                val nextLifecycle = when {
                    current.error != null -> PdPlaybackLifecycleState.ERROR
                    pState == Player.STATE_ENDED -> PdPlaybackLifecycleState.ENDED
                    pState == Player.STATE_BUFFERING -> PdPlaybackLifecycleState.BUFFERING
                    isPlaying -> PdPlaybackLifecycleState.PLAYING
                    pState == Player.STATE_READY -> PdPlaybackLifecycleState.PAUSED
                    else -> current.lifecycleState
                }
                current.copy(isPlaying = isPlaying, lifecycleState = nextLifecycle)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val p = managedPlayer
            _state.update { current ->
                val nextLifecycle = when (playbackState) {
                    Player.STATE_BUFFERING -> PdPlaybackLifecycleState.BUFFERING
                    Player.STATE_READY -> if (p?.isPlaying == true) {
                        PdPlaybackLifecycleState.PLAYING
                    } else {
                        PdPlaybackLifecycleState.READY
                    }
                    Player.STATE_ENDED -> PdPlaybackLifecycleState.ENDED
                    else -> if (current.error != null) PdPlaybackLifecycleState.ERROR else PdPlaybackLifecycleState.IDLE
                }
                current.copy(
                    isBuffering = buffering,
                    isPlaying = if (playbackState == Player.STATE_ENDED) false else current.isPlaying,
                    durationMs = p?.duration?.takeIf { d -> d > 0 } ?: current.durationMs,
                    lifecycleState = nextLifecycle
                )
            }
            if (playbackState == Player.STATE_READY) {
                val id = _state.value.currentItem?.uri?.toString().orEmpty()
                _events.tryEmit(PdPlayerEvent.PlaybackStarted(id))
            } else if (playbackState == Player.STATE_ENDED) {
                _events.tryEmit(PdPlayerEvent.PlaybackEnded)
            }
        }

        override fun onRenderedFirstFrame() {
            _state.update { it.copy(hasRenderedFirstFrame = true) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val idx = managedPlayer?.currentMediaItemIndex ?: 0
            val queueItem = _state.value.queue.getOrNull(idx)
            autoSwFallbackAttemptedForUri = null
            mediaItem?.localConfiguration?.uri?.toString()?.let { uri ->
                decoderModesAttemptedByUri[uri] = mutableSetOf(activeDecoderMode)
            }
            _state.update {
                it.copy(
                    currentIndex = idx,
                    currentItem = queueItem ?: it.currentItem,
                    videoWidth = queueItem?.width ?: 0,
                    videoHeight = queueItem?.height ?: 0,
                    hasRenderedFirstFrame = false,
                    abRepeatStartMs = null,
                    abRepeatEndMs = null,
                    activeSubtitleCues = emptyList(),
                    loadedSubtitleCues = emptyList(),
                    error = null
                )
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            parseTracks(tracks)
        }

        override fun onCues(cueGroup: CueGroup) {
            val lines = cueGroup.cues.mapNotNull { cue -> cue.text?.toString()?.trim() }
                .filter { it.isNotEmpty() }
            _state.update { it.copy(activeSubtitleCues = lines) }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (config.manageAudioEffects) {
                audioEffectController.attachToSession(audioSessionId, latestAudioFxConfig)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentUri = _state.value.currentItem?.uri?.toString()
            val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
            if (isDecoderError && currentUri != null) {
                val attempted = decoderModesAttemptedByUri.getOrPut(currentUri) {
                    mutableSetOf(activeDecoderMode)
                }
                attempted += activeDecoderMode
                val fallbackMode = when (activeDecoderMode) {
                    PdDecoderMode.AUTO -> listOf(PdDecoderMode.SOFTWARE, PdDecoderMode.HARDWARE)
                        .firstOrNull { it !in attempted }
                    PdDecoderMode.SOFTWARE -> PdDecoderMode.HARDWARE.takeIf { it !in attempted }
                    PdDecoderMode.HARDWARE -> PdDecoderMode.SOFTWARE.takeIf { it !in attempted }
                }
                if (fallbackMode != null) {
                    attempted += fallbackMode
                    autoSwFallbackAttemptedForUri = currentUri
                    setDecoderMode(fallbackMode)
                    return
                }
            }
            val mapped = mapPlaybackError(error)
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    lifecycleState = PdPlaybackLifecycleState.ERROR,
                    error = mapped
                )
            }
            _events.tryEmit(PdPlayerEvent.ErrorOccurred(mapped))
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long
        ) {
            _state.update { it.copy(hasRenderedFirstFrame = true) }
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            val isHw = PdCoreMediaCodecSelector.isHardwareCodecName(decoderName)
            _decoderTelemetry.update {
                it.copy(videoDecoderName = decoderName, isHardwareVideoDecoder = isHw)
            }
            _events.tryEmit(PdPlayerEvent.DecoderInitialized(decoderName, isHw))
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            _decoderTelemetry.update { it.copy(audioDecoderName = decoderName) }
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            _decoderTelemetry.update {
                it.copy(frameRate = format.frameRate, videoBitrate = format.bitrate)
            }
        }
    }

    fun attachExternalPlayer(player: Player) {
        if (isReleased) return
        if (managedPlayer === player) return
        detachCurrentPlayer()
        managedPlayer = player
        ownsPlayerInstance = false
        _activePlayerFlow.value = player
        player.addListener(playerListener)
        syncFromPlayer(player)
        startPositionTicker()
    }

    fun detachExternalPlayerIfSame(player: Player) {
        if (managedPlayer === player && !ownsPlayerInstance) {
            detachCurrentPlayer()
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    lifecycleState = PdPlaybackLifecycleState.IDLE
                )
            }
        }
    }

    fun notifyRenderedFirstFrame() {
        _state.update { it.copy(hasRenderedFirstFrame = true) }
    }

    private fun syncFromPlayer(player: Player) {
        val repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> PdRepeatMode.ONE
            Player.REPEAT_MODE_ALL -> PdRepeatMode.ALL
            else -> PdRepeatMode.OFF
        }
        val videoSize = player.videoSize
        _state.update {
            val pState = player.playbackState
            val nextLifecycle = when {
                it.error != null -> PdPlaybackLifecycleState.ERROR
                pState == Player.STATE_ENDED -> PdPlaybackLifecycleState.ENDED
                pState == Player.STATE_BUFFERING -> PdPlaybackLifecycleState.BUFFERING
                player.isPlaying -> PdPlaybackLifecycleState.PLAYING
                pState == Player.STATE_READY -> PdPlaybackLifecycleState.READY
                else -> it.lifecycleState
            }
            it.copy(
                isPlaying = player.isPlaying,
                isBuffering = pState == Player.STATE_BUFFERING,
                durationMs = player.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                playbackSpeed = player.playbackParameters.speed.coerceIn(0.25f, 4.0f),
                repeatMode = repeat,
                shuffleEnabled = player.shuffleModeEnabled,
                videoWidth = if (videoSize.width > 0) videoSize.width else it.videoWidth,
                videoHeight = if (videoSize.height > 0) videoSize.height else it.videoHeight,
                lifecycleState = nextLifecycle
            )
        }
        if (player.currentTracks.groups.isNotEmpty()) {
            parseTracks(player.currentTracks)
        }
    }

    fun updateExternalVideoDecoderTelemetry(decoderName: String, isHardware: Boolean) {
        _decoderTelemetry.update {
            it.copy(videoDecoderName = decoderName, isHardwareVideoDecoder = isHardware)
        }
        _events.tryEmit(PdPlayerEvent.DecoderInitialized(decoderName, isHardware))
    }

    fun updateExternalAudioDecoderTelemetry(decoderName: String) {
        _decoderTelemetry.update { it.copy(audioDecoderName = decoderName) }
    }

    fun updateExternalVideoFormatTelemetry(frameRate: Float, videoBitrate: Int) {
        _decoderTelemetry.update {
            it.copy(frameRate = frameRate, videoBitrate = videoBitrate)
        }
    }

    fun resetDecoderTelemetrySwitching() {
        _decoderTelemetry.update {
            it.copy(videoDecoderName = "Switching...", isHardwareVideoDecoder = null)
        }
    }

    private suspend fun ensurePlayerOrExternal(): Player {
        check(!isReleased) { "PdPlayerController has already been released" }
        managedPlayer?.let { return it }
        externalPlayerProvider?.let { provider ->
            try {
                val ext = provider.invoke()
                attachExternalPlayer(ext)
                return ext
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Fall back to in-process ExoPlayer if MediaController service bind fails/times out
            }
        }
        return ensurePlayer()
    }

    private fun withManagedOrExternalPlayer(action: (Player) -> Unit) {
        if (isReleased) return
        val current = managedPlayer
        if (current != null) {
            action(current)
        } else {
            scope.launch {
                runCatching { ensurePlayerOrExternal() }
                    .onSuccess { player -> action(player) }
                    .onFailure { err ->
                        val mapped = PdPlayerError.UnexpectedError(err.message ?: "Playback service error", err)
                        _state.update { it.copy(error = mapped) }
                        _events.tryEmit(PdPlayerEvent.ErrorOccurred(mapped))
                    }
            }
        }
    }

    fun ensurePlayer(): Player {
        check(!isReleased) { "PdPlayerController has already been released" }
        managedPlayer?.let { return it }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(config.userAgent)
            .setAllowCrossProtocolRedirects(config.allowCrossProtocolRedirects)
            .setConnectTimeoutMs(config.httpConnectTimeoutMs)
            .setReadTimeoutMs(config.httpReadTimeoutMs)
        val defaultFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val dsFactory: DataSource.Factory = config.customDataSourceFactory ?: defaultFactory
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val renderersFactory = PdCoreRenderersFactory(
            context = appContext,
            decoderModeProvider = { activeDecoderMode },
            customAudioProcessor = audioProcessor,
            enableExtensionRenderers = config.enableExtensionRenderers,
            preferHardwareOnAuto = { batterySaverModeEnabled }
        )
        val trackSelector = DefaultTrackSelector(appContext).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedAudioConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .build()
        }
        val backBufferMs = if (config.lowMemoryMode) {
            config.backBufferDurationMs.coerceAtMost(5_000)
        } else {
            config.backBufferDurationMs.coerceAtLeast(12_000)
        }
        val targetBufferBytes = if (config.lowMemoryMode) 36 * 1024 * 1024 else 112 * 1024 * 1024
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (config.lowMemoryMode) 8_000 else 15_000,
                if (config.lowMemoryMode) 22_000 else 45_000,
                1_000,
                2_000
            )
            .setTargetBufferBytes(targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(backBufferMs, true)
            .build()

        val builder = ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory, extractorsFactory))
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(config.handleAudioBecomingNoisy)

        if (config.handleAudioFocus) {
            builder.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
        }
        if (config.wakeModeLocal) {
            builder.setWakeMode(C.WAKE_MODE_LOCAL)
        }

        val exo = builder.build()
        syncPauseAtEndOfMediaItems(exo)
        exo.addListener(playerListener)
        exo.addAnalyticsListener(analyticsListener)
        managedPlayer = exo
        ownsPlayerInstance = true
        _activePlayerFlow.value = exo
        startPositionTicker()
        return exo
    }

    fun setAutoPlayNext(enabled: Boolean) {
        autoPlayNextEnabled = enabled
        managedPlayer?.let { syncPauseAtEndOfMediaItems(it) }
    }

    fun setBatterySaverMode(enabled: Boolean) {
        batterySaverModeEnabled = enabled
    }

    private fun syncPauseAtEndOfMediaItems(player: Player) {
        if (player is ExoPlayer) {
            player.pauseAtEndOfMediaItems =
                !autoPlayNextEnabled && player.repeatMode != Player.REPEAT_MODE_ONE
        }
    }

    fun playMedia(
        item: PdMediaItem,
        queue: List<PdMediaItem> = listOf(item),
        startPositionMs: Long = 0L,
        audioOnly: Boolean = item.mediaType == PdMediaType.AUDIO,
        externalSubtitleUri: Uri? = null,
        subtitleEncoding: String = "UTF-8",
        subtitleDelayMs: Long = 0L,
        autoPlay: Boolean = true,
        playbackSpeed: Float? = null,
        aspectRatioMode: PdAspectRatioMode? = null,
        decoderMode: PdDecoderMode? = null,
        rotationDegrees: Int? = null
    ) {
        if (isReleased) return
        playMediaJob?.cancel()
        autoSwFallbackAttemptedForUri = null
        decoderModesAttemptedByUri.clear()
        val fullQueue = if (queue.isEmpty()) listOf(item) else queue
        val fullStartIdx = fullQueue.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
        val (effectiveQueue, startIdx) = windowQueueForIpc(fullQueue, fullStartIdx)
        val clampedStartPos = startPositionMs.coerceAtLeast(0L)
        val resolvedSpeed = (playbackSpeed ?: _state.value.playbackSpeed).coerceIn(0.25f, 4.0f)

        decoderMode?.let { activeDecoderMode = it }
        _state.update {
            it.copy(
                currentItem = item,
                queue = effectiveQueue,
                currentIndex = startIdx,
                isPlaying = false,
                isBuffering = true,
                positionMs = clampedStartPos,
                durationMs = item.durationMs.coerceAtLeast(0L),
                videoWidth = item.width,
                videoHeight = item.height,
                audioOnlyMode = audioOnly,
                playbackSpeed = resolvedSpeed,
                isTemporarySpeedActive = false,
                temporarySpeedMultiplier = null,
                lastFrameStepPositionMs = null,
                lastFrameStepDeltaMs = null,
                aspectRatioMode = aspectRatioMode ?: it.aspectRatioMode,
                decoderMode = decoderMode ?: it.decoderMode,
                rotationDegrees = rotationDegrees ?: it.rotationDegrees,
                subtitleDelayMs = subtitleDelayMs,
                externalSubtitleUri = externalSubtitleUri,
                externalSubtitleLabel = externalSubtitleUri?.lastPathSegment,
                loadedSubtitleCues = emptyList(),
                abRepeatStartMs = null,
                abRepeatEndMs = null,
                error = null,
                lifecycleState = PdPlaybackLifecycleState.INITIALIZING,
                hasRenderedFirstFrame = false
            )
        }

        playMediaJob = scope.launch {
            try {
                var initialLoadedCues: List<PdSubtitleCueItem> = emptyList()
                val mediaItems = if (externalSubtitleUri == null) {
                    effectiveQueue.map { qItem -> buildMedia3Item(qItem, null) }
                } else {
                    withContext(Dispatchers.IO) {
                        val prepResult = subtitleEngine.prepareExternalSubtitle(
                            externalSubtitleUri,
                            subtitleEncoding,
                            subtitleDelayMs
                        ).getOrNull()
                        if (prepResult != null) {
                            initialLoadedCues = prepResult.parsedCues
                        }
                        effectiveQueue.mapIndexed { idx, qItem ->
                            buildMedia3Item(
                                qItem,
                                if (idx == startIdx) prepResult?.config else null
                            )
                        }
                    }
                }
                if (!isActive || isReleased) return@launch

                _state.update {
                    it.copy(
                        loadedSubtitleCues = initialLoadedCues,
                        lifecycleState = PdPlaybackLifecycleState.PREPARING
                    )
                }

                val player = ensurePlayerOrExternal()
                if (!isActive || isReleased) return@launch
                if (ownsPlayerInstance && player is ExoPlayer) {
                    val wake = when {
                        item.isNetworkStream -> C.WAKE_MODE_NETWORK
                        config.wakeModeLocal -> C.WAKE_MODE_LOCAL
                        else -> C.WAKE_MODE_NONE
                    }
                    player.setWakeMode(wake)
                    if (config.handleAudioFocus) {
                        val contentType = if (item.mediaType == PdMediaType.AUDIO || audioOnly) {
                            C.AUDIO_CONTENT_TYPE_MUSIC
                        } else {
                            C.AUDIO_CONTENT_TYPE_MOVIE
                        }
                        player.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(contentType)
                                .setUsage(C.USAGE_MEDIA)
                                .build(),
                            true
                        )
                    }
                }
                syncPauseAtEndOfMediaItems(player)
                player.setMediaItems(mediaItems, startIdx, clampedStartPos)
                player.playbackParameters = PlaybackParameters(resolvedSpeed, 1.0f)
                player.playWhenReady = autoPlay
                player.prepare()
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (!isActive) return@launch
                val mapped = PdPlayerError.UnexpectedError(err.message ?: "Playback service error", err)
                _state.update {
                    it.copy(
                        isBuffering = false,
                        lifecycleState = PdPlaybackLifecycleState.ERROR,
                        error = mapped
                    )
                }
                _events.tryEmit(PdPlayerEvent.ErrorOccurred(mapped))
            }
        }
    }

    private fun enableExactSeekTemporarily(p: Player) {
        restoreSeekParamsJob?.cancel()
        if (!exactSeekApplied) {
            if (p is ExoPlayer) {
                savedSeekParameters = p.seekParameters
                p.setSeekParameters(SeekParameters.EXACT)
            } else {
                onSetExactSeekMode?.invoke(true)
            }
            exactSeekApplied = true
        }
        restoreSeekParamsJob = scope.launch {
            delay(700L)
            restoreNormalSeekParameters(p)
        }
    }

    private fun restoreNormalSeekParameters(p: Player?) {
        restoreSeekParamsJob?.cancel()
        restoreSeekParamsJob = null
        if (!exactSeekApplied) return
        if (p is ExoPlayer) {
            p.setSeekParameters(savedSeekParameters)
        } else {
            onSetExactSeekMode?.invoke(false)
        }
        exactSeekApplied = false
    }

    fun play() {
        withManagedOrExternalPlayer { p ->
            restoreNormalSeekParameters(p)
            resumeOrPreparePlayer(p)
        }
    }

    fun pause() {
        managedPlayer?.pause()
    }

    fun togglePlayPause() {
        withManagedOrExternalPlayer { p ->
            if (p.isPlaying) {
                p.pause()
            } else {
                restoreNormalSeekParameters(p)
                resumeOrPreparePlayer(p)
            }
        }
    }

    private fun resumeOrPreparePlayer(p: Player) {
        when (p.playbackState) {
            Player.STATE_ENDED -> {
                p.seekTo(0L)
                p.playWhenReady = true
                p.play()
            }
            Player.STATE_IDLE -> {
                if (p.mediaItemCount > 0) {
                    p.playWhenReady = true
                    p.prepare()
                    p.play()
                } else {
                    _state.value.currentItem?.let { current ->
                        playMedia(
                            item = current,
                            queue = _state.value.queue.ifEmpty { listOf(current) },
                            startPositionMs = _state.value.positionMs,
                            audioOnly = _state.value.audioOnlyMode
                        )
                    }
                }
            }
            else -> {
                p.playWhenReady = true
                p.play()
            }
        }
    }

    internal companion object {
        const val MAX_BINDER_SAFE_QUEUE = 80

        fun windowQueueForIpc(
            queue: List<PdMediaItem>,
            startIdx: Int,
            maxWindowSize: Int = MAX_BINDER_SAFE_QUEUE
        ): Pair<List<PdMediaItem>, Int> {
            if (queue.size <= maxWindowSize || maxWindowSize <= 0) {
                return queue to startIdx.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
            }
            val safeIdx = startIdx.coerceIn(0, queue.lastIndex)
            val half = maxWindowSize / 2
            val maxStart = (queue.size - maxWindowSize).coerceAtLeast(0)
            val windowStart = (safeIdx - half).coerceIn(0, maxStart)
            val windowEnd = (windowStart + maxWindowSize).coerceAtMost(queue.size)
            val sliced = queue.subList(windowStart, windowEnd).toList()
            return sliced to (safeIdx - windowStart)
        }
    }

    fun seekTo(positionMs: Long) {
        withManagedOrExternalPlayer { p ->
            restoreNormalSeekParameters(p)
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            p.seekTo(positionMs.coerceIn(0L, dur))
        }
    }

    fun seekBy(deltaMs: Long) {
        withManagedOrExternalPlayer { p ->
            restoreNormalSeekParameters(p)
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, dur))
        }
    }

    fun stepFrame(forward: Boolean) {
        withManagedOrExternalPlayer { p ->
            if (p.isPlaying) p.pause()
            enableExactSeekTemporarily(p)
            val fps = _decoderTelemetry.value.frameRate
            val step = computeFrameStepMs(fps)
            val dur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            val target = if (forward) (p.currentPosition + step).coerceAtMost(dur)
            else (p.currentPosition - step).coerceAtLeast(0L)
            val signedDelta = if (forward) step else -step
            p.seekTo(target)
            _state.update {
                it.copy(
                    positionMs = target,
                    lastFrameStepPositionMs = target,
                    lastFrameStepDeltaMs = signedDelta
                )
            }
            _events.tryEmit(PdPlayerEvent.FrameStepped(forward, target, step, fps))
        }
    }

    fun computeFrameStepMs(fps: Float): Long {
        return if (fps in 1f..240f) {
            kotlin.math.round(1000f / fps).toLong().coerceIn(8L, 100L)
        } else {
            33L
        }
    }

    fun playNext() {
        withManagedOrExternalPlayer { p ->
            if (p.hasNextMediaItem()) p.seekToNextMediaItem()
        }
    }

    fun playPrevious() {
        withManagedOrExternalPlayer { p ->
            if (p.currentPosition > 3500L) {
                p.seekTo(0L)
            } else if (p.hasPreviousMediaItem()) {
                p.seekToPreviousMediaItem()
            }
        }
    }

    fun jumpToQueueIndex(index: Int) {
        withManagedOrExternalPlayer { p ->
            if (index in 0 until p.mediaItemCount) {
                p.seekTo(index, 0L)
                p.playWhenReady = true
                p.play()
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val rounded = (kotlin.math.round(speed * 100f) / 100f).coerceIn(0.25f, 4.0f)
        _state.update {
            it.copy(
                playbackSpeed = rounded,
                isTemporarySpeedActive = false,
                temporarySpeedMultiplier = null
            )
        }
        withManagedOrExternalPlayer { it.playbackParameters = PlaybackParameters(rounded, 1.0f) }
    }

    fun stepPlaybackSpeed(delta: Float) {
        setPlaybackSpeed(_state.value.playbackSpeed + delta)
    }

    fun setTemporarySpeed(speed: Float?) {
        if (speed != null) {
            val temp = (kotlin.math.round(speed * 100f) / 100f).coerceIn(0.25f, 4.0f)
            _state.update {
                it.copy(
                    isTemporarySpeedActive = true,
                    temporarySpeedMultiplier = temp
                )
            }
            managedPlayer?.playbackParameters = PlaybackParameters(temp, 1.0f)
        } else {
            val base = _state.value.playbackSpeed.coerceIn(0.25f, 4.0f)
            _state.update {
                it.copy(
                    isTemporarySpeedActive = false,
                    temporarySpeedMultiplier = null
                )
            }
            managedPlayer?.playbackParameters = PlaybackParameters(base, 1.0f)
        }
    }

    fun setRepeatMode(option: PdRepeatMode) {
        _state.update { it.copy(repeatMode = option) }
        withManagedOrExternalPlayer { p ->
            p.repeatMode = when (option) {
                PdRepeatMode.OFF -> Player.REPEAT_MODE_OFF
                PdRepeatMode.ONE -> Player.REPEAT_MODE_ONE
                PdRepeatMode.ALL -> Player.REPEAT_MODE_ALL
            }
            syncPauseAtEndOfMediaItems(p)
        }
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffleEnabled
        _state.update { it.copy(shuffleEnabled = next) }
        withManagedOrExternalPlayer { it.shuffleModeEnabled = next }
    }

    fun setAspectRatio(mode: PdAspectRatioMode) {
        _state.update { it.copy(aspectRatioMode = mode) }
    }

    fun rotateVideo90() {
        val next = (_state.value.rotationDegrees + 90) % 360
        _state.update { it.copy(rotationDegrees = next) }
    }

    fun toggleAudioOnlyMode() {
        _state.update { it.copy(audioOnlyMode = !it.audioOnlyMode) }
    }

    fun setAudioOnlyMode(enabled: Boolean) {
        _state.update { it.copy(audioOnlyMode = enabled) }
    }

    fun setDecoderMode(mode: PdDecoderMode) {
        activeDecoderMode = mode
        _state.value.currentItem?.uri?.toString()?.let { uri ->
            decoderModesAttemptedByUri.getOrPut(uri) { mutableSetOf() }.add(mode)
        }
        resetDecoderTelemetrySwitching()
        val hadError = _state.value.error != null
        val savedPos = _state.value.positionMs.coerceAtLeast(0L)
        _state.update {
            it.copy(
                decoderMode = mode,
                error = null,
                isBuffering = true,
                lifecycleState = PdPlaybackLifecycleState.PREPARING,
                hasRenderedFirstFrame = false
            )
        }
        withManagedOrExternalPlayer { p ->
            val pos = p.currentPosition.takeIf { it > 0L } ?: savedPos
            val shouldPlay = p.isPlaying || p.playWhenReady || hadError || p.playerError != null
            val hasItems = p.mediaItemCount > 0
            if (!ownsPlayerInstance && onApplyExternalDecoderMode?.invoke(mode, pos, shouldPlay, hasItems) == true) {
                return@withManagedOrExternalPlayer
            }
            if (!hasItems) {
                _state.value.currentItem?.let { current ->
                    playMedia(
                        item = current,
                        queue = _state.value.queue.ifEmpty { listOf(current) },
                        startPositionMs = pos,
                        audioOnly = _state.value.audioOnlyMode,
                        externalSubtitleUri = _state.value.externalSubtitleUri,
                        subtitleDelayMs = _state.value.subtitleDelayMs,
                        autoPlay = shouldPlay,
                        playbackSpeed = _state.value.playbackSpeed,
                        aspectRatioMode = _state.value.aspectRatioMode,
                        decoderMode = mode,
                        rotationDegrees = _state.value.rotationDegrees
                    )
                }
                return@withManagedOrExternalPlayer
            }
            p.stop()
            p.prepare()
            if (pos > 0L) p.seekTo(pos)
            p.playWhenReady = shouldPlay
            if (shouldPlay) p.play()
        }
    }

    fun retry() {
        val savedPos = _state.value.positionMs.coerceAtLeast(0L)
        _state.update {
            it.copy(
                error = null,
                isBuffering = true,
                lifecycleState = PdPlaybackLifecycleState.PREPARING
            )
        }
        withManagedOrExternalPlayer { p ->
            if (p.mediaItemCount == 0) {
                _state.value.currentItem?.let { current ->
                    playMedia(
                        item = current,
                        queue = _state.value.queue.ifEmpty { listOf(current) },
                        startPositionMs = savedPos,
                        audioOnly = _state.value.audioOnlyMode,
                        externalSubtitleUri = _state.value.externalSubtitleUri,
                        subtitleDelayMs = _state.value.subtitleDelayMs,
                        autoPlay = true,
                        playbackSpeed = _state.value.playbackSpeed,
                        aspectRatioMode = _state.value.aspectRatioMode,
                        decoderMode = _state.value.decoderMode,
                        rotationDegrees = _state.value.rotationDegrees
                    )
                }
                return@withManagedOrExternalPlayer
            }
            val pos = p.currentPosition.takeIf { it > 0L } ?: savedPos
            p.prepare()
            if (pos > 0L) p.seekTo(pos)
            p.playWhenReady = true
            p.play()
        }
    }

    fun selectAudioTrack(track: PdTrackInfo) {
        withManagedOrExternalPlayer { p ->
            val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return@withManagedOrExternalPlayer
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                .build()
        }
    }

    fun selectSubtitleTrack(track: PdTrackInfo) {
        withManagedOrExternalPlayer { p ->
            val group = p.currentTracks.groups.getOrNull(track.groupIndex) ?: return@withManagedOrExternalPlayer
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
                .build()
        }
    }

    fun disableSubtitles() {
        withManagedOrExternalPlayer { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
        _state.update { it.copy(activeSubtitleCues = emptyList()) }
    }

    suspend fun attachExternalSubtitle(
        uri: Uri,
        encodingCharset: String = "UTF-8"
    ): Result<String> {
        val item = _state.value.currentItem
            ?: return Result.failure(IllegalStateException("No active media"))
        val delayMs = _state.value.subtitleDelayMs
        val prep = withContext(Dispatchers.IO) {
            subtitleEngine.prepareExternalSubtitle(uri, encodingCharset, delayMs)
        }
        prep.onSuccess { result ->
            _state.update {
                it.copy(
                    externalSubtitleUri = uri,
                    externalSubtitleLabel = result.config.label ?: uri.lastPathSegment,
                    loadedSubtitleCues = result.parsedCues
                )
            }
            withManagedOrExternalPlayer { p ->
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

    fun updateSubtitleDelay(newDelayMs: Long, encodingCharset: String = "UTF-8") {
        _state.update { it.copy(subtitleDelayMs = newDelayMs) }
        val extUri = _state.value.externalSubtitleUri
        if (extUri != null) {
            scope.launch { attachExternalSubtitle(extUri, encodingCharset) }
        }
    }

    suspend fun applySubtitleCues(
        cues: List<PdSubtitleCueItem>,
        label: String = "Edited Subtitles"
    ): Result<Uri> = runCatching {
        val outFile = withContext(Dispatchers.IO) {
            subtitleEngine.writeTempVttFromCues(cues, delayMs = 0L)
        }
        val vttUri = Uri.fromFile(outFile)
        _state.update {
            it.copy(
                subtitleDelayMs = 0L,
                externalSubtitleUri = vttUri,
                externalSubtitleLabel = label,
                loadedSubtitleCues = cues
            )
        }
        val item = _state.value.currentItem ?: return@runCatching vttUri
        val config = MediaItem.SubtitleConfiguration.Builder(vttUri)
            .setMimeType(androidx.media3.common.MimeTypes.TEXT_VTT)
            .setLanguage("und")
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        withManagedOrExternalPlayer { p ->
            val idx = p.currentMediaItemIndex.coerceAtLeast(0)
            val pos = p.currentPosition
            val wasPlaying = p.isPlaying
            val updatedItem = buildMedia3Item(item, config)
            p.replaceMediaItem(idx, updatedItem)
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
            p.seekTo(idx, pos)
            p.prepare()
            p.playWhenReady = wasPlaying
        }
        vttUri
    }

    fun exportLoadedSubtitles(format: String): String? {
        val state = _state.value
        val cues = state.loadedSubtitleCues
        if (cues.isEmpty()) return null
        return if (format.equals("srt", ignoreCase = true)) {
            PdSubtitleConverter.cuesToSrt(cues, state.subtitleDelayMs)
        } else {
            PdSubtitleConverter.cuesToWebVtt(cues, state.subtitleDelayMs)
        }
    }

    fun setAbPointA() {
        val pos = managedPlayer?.currentPosition ?: return
        _state.update { it.copy(abRepeatStartMs = pos, abRepeatEndMs = null) }
    }

    fun setAbPointB() {
        val pos = managedPlayer?.currentPosition ?: return
        val a = _state.value.abRepeatStartMs ?: 0L
        if (pos > a + 500L) {
            _state.update { it.copy(abRepeatEndMs = pos) }
        }
    }

    fun clearAbRepeat() {
        _state.update { it.copy(abRepeatStartMs = null, abRepeatEndMs = null) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            return
        }
        sleepTimerJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0 && isActive) {
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
                delay(1000L)
                remaining--
            }
            _state.update { it.copy(sleepTimerRemainingSec = null) }
            pause()
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _state.update { it.copy(sleepTimerRemainingSec = null) }
    }

    fun applyAudioFx(config: PdAudioFxConfig) {
        latestAudioFxConfig = config
        audioProcessor.updateConfig(config)
        if (this.config.manageAudioEffects) {
            audioEffectController.applyConfig(config)
        }
    }

    fun clearCurrentMedia() {
        playMediaJob?.cancel()
        playMediaJob = null
        managedPlayer?.let { p ->
            p.pause()
            p.stop()
            p.clearMediaItems()
        }
        itemsClearResetState()
    }

    private fun itemsClearResetState() {
        _state.update {
            it.copy(
                currentItem = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                activeSubtitleCues = emptyList(),
                loadedSubtitleCues = emptyList(),
                externalSubtitleUri = null,
                externalSubtitleLabel = null,
                abRepeatStartMs = null,
                abRepeatEndMs = null,
                error = null,
                lifecycleState = PdPlaybackLifecycleState.IDLE,
                hasRenderedFirstFrame = false
            )
        }
    }

    fun clearError() {
        _state.update {
            it.copy(
                error = null,
                lifecycleState = if (it.lifecycleState == PdPlaybackLifecycleState.ERROR) {
                    PdPlaybackLifecycleState.IDLE
                } else {
                    it.lifecycleState
                }
            )
        }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        playMediaJob?.cancel()
        playMediaJob = null
        restoreSeekParamsJob?.cancel()
        restoreSeekParamsJob = null
        positionTickerJob?.cancel()
        positionTickerJob = null
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        detachCurrentPlayer()
        audioEffectController.release()
        scope.cancel()
    }

    private fun detachCurrentPlayer() {
        managedPlayer?.let { p ->
            p.removeListener(playerListener)
            if (p is ExoPlayer) {
                p.removeAnalyticsListener(analyticsListener)
            }
            if (ownsPlayerInstance) {
                p.release()
            }
        }
        managedPlayer = null
        ownsPlayerInstance = false
        _activePlayerFlow.value = null
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val p = managedPlayer
                if (p != null && p.mediaItemCount > 0) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    _state.update { it.copy(positionMs = pos, durationMs = dur) }

                    val s = _state.value
                    val a = s.abRepeatStartMs
                    val b = s.abRepeatEndMs
                    if (a != null && b != null && b > a && pos >= b) {
                        p.seekTo(a)
                    }
                }
                val tickDelayMs = when {
                    !batterySaverModeEnabled -> 250L
                    _state.value.abRepeatStartMs != null && _state.value.abRepeatEndMs != null -> 500L
                    p?.isPlaying == true -> 1000L
                    else -> 1500L
                }
                delay(tickDelayMs)
            }
        }
    }

    private fun parseTracks(tracks: Tracks) {
        val audioList = mutableListOf<PdTrackInfo>()
        val subList = mutableListOf<PdTrackInfo>()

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
                            PdTrackInfo(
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
                            PdTrackInfo(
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
        _state.update { it.copy(audioTracks = audioList, subtitleTracks = subList) }
    }

    private fun buildMedia3Item(
        item: PdMediaItem,
        subtitleConfig: MediaItem.SubtitleConfiguration? = null
    ): MediaItem {
        val isPrivateMedia = item.isPrivate || item.uri.scheme == "pdvault"
        val isAudioFlag = android.os.Bundle().apply {
            putBoolean("pd_is_audio", item.mediaType == PdMediaType.AUDIO)
        }
        val metadata = if (isPrivateMedia) {
            MediaMetadata.Builder()
                .setTitle("Protected Media")
                .setArtist("Private Vault")
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setExtras(isAudioFlag)
                .build()
        } else {
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.artist ?: item.folderName)
                .setAlbumTitle(item.album)
                .setExtras(isAudioFlag)
                .build()
        }
        val builder = MediaItem.Builder()
            .setUri(item.uri)
            .setMediaId(item.uri.toString())
            .setMediaMetadata(metadata)
        if (subtitleConfig != null) {
            builder.setSubtitleConfigurations(listOf(subtitleConfig))
        }
        return builder.build()
    }

    private fun mapPlaybackError(error: PlaybackException): PdPlayerError {
        val msg = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> PdPlayerError.NetworkError(msg, error)

            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> PdPlayerError.DecoderError(msg, error)

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> PdPlayerError.SourceError(msg, error)

            else -> PdPlayerError.UnexpectedError(msg, error)
        }
    }
}
