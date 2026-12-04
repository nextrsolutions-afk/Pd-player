package com.example

import android.app.Application
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaStoreScanner
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.network.WifiTransferServer
import com.example.playback.AndroidAudioEffectController
import com.example.playback.BalanceAndBoostAudioProcessor
import com.example.playback.PlaybackController
import com.example.playback.SubtitleEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DecoderTelemetry(
    val videoDecoderName: String = "Standby",
    val audioDecoderName: String = "Standby",
    val isHardwareVideoDecoder: Boolean? = null,
    val frameRate: Float = 0f,
    val videoBitrate: Int = 0
)

class AppContainer(application: Application) {
    val database: PdPlayerDatabase = PdPlayerDatabase.getInstance(application)
    val preferencesRepository = PreferencesRepository(application)
    val scanner = MediaStoreScanner(application)
    val fileOperationsManager = FileOperationsManager(application, database.recentlyDeletedDao())

    val mediaRepository = MediaLibraryRepository(
        scanner = scanner,
        fileOps = fileOperationsManager,
        historyDao = database.playbackHistoryDao(),
        favoriteDao = database.favoriteDao(),
        playlistDao = database.playlistDao(),
        videoSettingsDao = database.videoSettingsDao(),
        recentlyDeletedDao = database.recentlyDeletedDao(),
        eqProfileDao = database.customEqProfileDao(),
        streamHistoryDao = database.networkStreamHistoryDao()
    )

    val privacyVaultManager = PrivacyVaultManager(
        context = application,
        privateMediaDao = database.privateMediaDao(),
        preferencesRepository = preferencesRepository
    )

    val subtitleEngine = SubtitleEngine(application)
    val balanceAndBoostAudioProcessor = BalanceAndBoostAudioProcessor()
    val audioEffectController = AndroidAudioEffectController()
    val wifiTransferServer = WifiTransferServer(application)

    @Volatile
    var activeDecoderMode: DecoderMode = DecoderMode.AUTO

    @Volatile
    var latestAudioFxConfig: AudioFxConfig = AudioFxConfig()

    @Volatile
    var activeServicePlayer: ExoPlayer? = null

    private val _decoderTelemetry = MutableStateFlow(DecoderTelemetry())
    val decoderTelemetry: StateFlow<DecoderTelemetry> = _decoderTelemetry.asStateFlow()

    val playbackController by lazy {
        PlaybackController(
            context = application,
            container = this
        )
    }

    fun updateVideoDecoderTelemetry(decoderName: String, isHardware: Boolean) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(
            videoDecoderName = decoderName,
            isHardwareVideoDecoder = isHardware
        )
    }

    fun updateAudioDecoderTelemetry(decoderName: String) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(audioDecoderName = decoderName)
    }

    fun updateVideoFormatTelemetry(frameRate: Float, bitrate: Int) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(
            frameRate = frameRate,
            videoBitrate = bitrate
        )
    }
}

class PdPlayerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
