package com.example.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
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

        val dataSourceFactory = buildCompositeDataSourceFactory(app)
        val renderersFactory = PdRenderersFactory(
            context = this,
            decoderModeProvider = { app.container.activeDecoderMode },
            customAudioProcessor = app.container.balanceAndBoostAudioProcessor,
            preferHardwareOnAuto = { app.container.batterySaverMode }
        )

        val lowMem = app.container.lowMemoryMode
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (lowMem) 8_000 else 15_000,
                if (lowMem) 20_000 else 50_000,
                1_500,
                3_000
            )
            .setBackBuffer(if (lowMem) 5_000 else 10_000, true)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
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
                val scheme = mediaItem?.localConfiguration?.uri?.scheme?.lowercase()
                if (scheme == VaultEncryptedDataSource.SCHEME &&
                    !app.container.privacyVaultManager.isVaultUnlocked.value
                ) {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    return
                }
                val isNetwork = scheme == "http" || scheme == "https" || scheme == "rtsp"
                exoPlayer.setWakeMode(if (isNetwork) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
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
                if (customCommand.customAction == ACTION_SET_SEEK_EXACT) {
                    val exact = args.getBoolean(EXTRA_EXACT, false)
                    exoPlayer.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.DEFAULT)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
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

    private fun buildCompositeDataSourceFactory(app: PdPlayerApplication): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("PDPlayer/1.0 (Android)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
        val defaultFactory = DefaultDataSource.Factory(this, httpFactory)
        val vaultFactory = VaultEncryptedDataSource.Factory(
            vaultDir = app.container.privacyVaultManager.vaultDir,
            privateMediaDao = app.container.database.privateMediaDao(),
            keyProvider = app.container.privacyVaultManager.keyProvider,
            isVaultUnlocked = { app.container.privacyVaultManager.isVaultUnlocked.value }
        )

        return DataSource.Factory {
            RoutingDataSource(defaultFactory.createDataSource(), vaultFactory.createDataSource())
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

    private class RoutingDataSource(
        private val defaultDs: DataSource,
        private val vaultDs: DataSource
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            defaultDs.addTransferListener(transferListener)
            vaultDs.addTransferListener(transferListener)
        }

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            val target = if (dataSpec.uri.scheme == VaultEncryptedDataSource.SCHEME) vaultDs else defaultDs
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): android.net.Uri? = active?.uri

        override fun close() {
            active?.close()
            active = null
        }
    }

    companion object {
        const val ACTION_SET_SEEK_EXACT = "com.pdplayer.SET_SEEK_EXACT"
        const val EXTRA_EXACT = "exact"
    }
}
