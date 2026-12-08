package com.example.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.PdPlayerApplication
import com.example.data.local.vault.VaultEncryptedDataSource
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PdPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val app = application as PdPlayerApplication

        val dataSourceFactory = app.container.createMediaDataSourceFactory()
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val renderersFactory = PdRenderersFactory(
            context = this,
            decoderModeProvider = { app.container.activeDecoderMode },
            customAudioProcessor = app.container.balanceAndBoostAudioProcessor,
            preferHardwareOnAuto = { app.container.batterySaverMode }
        )

        val trackSelector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedAudioConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .build()
        }

        val lowMem = app.container.lowMemoryMode
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (lowMem) 8_000 else 15_000,
                if (lowMem) 22_000 else 45_000,
                1_000,
                2_000
            )
            .setTargetBufferBytes(if (lowMem) 36 * 1024 * 1024 else 112 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(if (lowMem) 5_000 else 12_000, true)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        exoPlayer.pauseAtEndOfMediaItems =
            !app.container.autoPlayNext && exoPlayer.repeatMode != Player.REPEAT_MODE_ONE

        var lastAudioContentType = C.AUDIO_CONTENT_TYPE_MOVIE
        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                app.container.audioEffectController.attachToSession(
                    audioSessionId,
                    app.container.latestAudioFxConfig
                )
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                exoPlayer.pauseAtEndOfMediaItems =
                    !app.container.autoPlayNext && repeatMode != Player.REPEAT_MODE_ONE
            }

            override fun onRenderedFirstFrame() {
                app.container.notifyRenderedFirstFrame()
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                val uri = mediaItem?.localConfiguration?.uri
                val scheme = uri?.scheme?.lowercase()
                if (scheme == VaultEncryptedDataSource.SCHEME &&
                    !app.container.privacyVaultManager.isVaultUnlocked.value
                ) {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    return
                }
                val isNetwork = scheme == "http" || scheme == "https" || scheme == "rtsp"
                exoPlayer.setWakeMode(if (isNetwork) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)

                val isAudio = mediaItem?.mediaMetadata?.extras?.getBoolean("pd_is_audio") == true ||
                    uri?.path?.contains("/audio/") == true
                val nextContentType = if (isAudio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE
                if (nextContentType != lastAudioContentType) {
                    lastAudioContentType = nextContentType
                    exoPlayer.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(nextContentType)
                            .setUsage(C.USAGE_MEDIA)
                            .build(),
                        true
                    )
                }
            }
        })

        exoPlayer.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long
            ) {
                app.container.notifyRenderedFirstFrame()
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                app.container.updateVideoDecoderTelemetry(
                    decoderName = decoderName,
                    isHardware = PdMediaCodecSelector.isHardwareCodecName(decoderName)
                )
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                app.container.updateAudioDecoderTelemetry(decoderName)
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                app.container.updateVideoFormatTelemetry(format.frameRate, format.bitrate)
            }
        })

        app.container.balanceAndBoostAudioProcessor.updateConfig(app.container.latestAudioFxConfig)

        val sessionIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val base = super.onConnect(session, controller)
                val sessionCommands = base.availableSessionCommands
                    .buildUpon()
                    .add(SessionCommand(ACTION_SET_SEEK_EXACT, Bundle.EMPTY))
                    .add(SessionCommand(ACTION_SET_DECODER_MODE, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .setAvailablePlayerCommands(base.availablePlayerCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    ACTION_SET_SEEK_EXACT -> {
                        val exact = args.getBoolean(EXTRA_EXACT, false)
                        exoPlayer.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.DEFAULT)
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    ACTION_SET_DECODER_MODE -> {
                        val modeName = args.getString(EXTRA_DECODER_MODE)
                        val mode = runCatching {
                            if (modeName != null) com.example.domain.model.DecoderMode.valueOf(modeName)
                            else app.container.activeDecoderMode
                        }.getOrDefault(app.container.activeDecoderMode)
                        app.container.hasExplicitDecoderOverride = true
                        app.container.activeDecoderMode = mode
                        app.container.resetVideoDecoderTelemetrySwitching()
                        val reprepare = args.getBoolean(EXTRA_REPREPARE, false)
                        if (reprepare && exoPlayer.mediaItemCount > 0) {
                            val seekPos = args.getLong(
                                EXTRA_SEEK_POS_MS,
                                exoPlayer.currentPosition.coerceAtLeast(0L)
                            ).coerceAtLeast(0L)
                            val shouldPlay = args.getBoolean(EXTRA_SHOULD_PLAY, true)
                            exoPlayer.stop()
                            exoPlayer.prepare()
                            if (seekPos > 0L) exoPlayer.seekTo(seekPos)
                            exoPlayer.playWhenReady = shouldPlay
                            if (shouldPlay) exoPlayer.play()
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        val session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionIntent)
            .setCallback(sessionCallback)
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build()
        )

        player = exoPlayer
        mediaSession = session
        app.container.activeServicePlayer = exoPlayer

        serviceScope.launch {
            app.container.preferencesRepository.preferencesFlow.collect { updatedPrefs ->
                app.container.autoPlayNext = updatedPrefs.autoPlayNext
                app.container.batterySaverMode = updatedPrefs.batterySaverMode
                app.container.lowMemoryMode = updatedPrefs.lowMemoryMode
                exoPlayer.pauseAtEndOfMediaItems =
                    !updatedPrefs.autoPlayNext && exoPlayer.repeatMode != Player.REPEAT_MODE_ONE
                app.container.latestAudioFxConfig = updatedPrefs.audioFx
                app.container.balanceAndBoostAudioProcessor.updateConfig(updatedPrefs.audioFx)
                app.container.audioEffectController.applyConfig(updatedPrefs.audioFx)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = mediaSession?.player
        if (currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        val app = application as PdPlayerApplication
        app.container.activeServicePlayer = null
        app.container.audioEffectController.release()
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_SET_SEEK_EXACT = "com.pdplayer.SET_SEEK_EXACT"
        const val EXTRA_EXACT = "exact"
        const val ACTION_SET_DECODER_MODE = "com.pdplayer.SET_DECODER_MODE"
        const val EXTRA_DECODER_MODE = "decoder_mode"
        const val EXTRA_SEEK_POS_MS = "seek_pos_ms"
        const val EXTRA_SHOULD_PLAY = "should_play"
        const val EXTRA_REPREPARE = "reprepare"
    }
}
