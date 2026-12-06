package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.media3.exoplayer.ExoPlayer
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.backup.AppBackupManager
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaStoreScanner
import com.example.data.local.scanner.PersonalFileManager
import com.example.data.local.storage.StorageManager
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.network.WifiTransferServer
import com.example.playback.AndroidAudioEffectController
import com.example.playback.BalanceAndBoostAudioProcessor
import com.example.playback.PlaybackController
import com.example.playback.SubtitleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
        streamHistoryDao = database.networkStreamHistoryDao(),
        categoryOverrideDao = database.mediaCategoryOverrideDao()
    )

    val privacyVaultManager = PrivacyVaultManager(
        context = application,
        privateMediaDao = database.privateMediaDao(),
        preferencesRepository = preferencesRepository
    )

    val activityLogger = ActivityLogger(database.activityLogDao())

    val personalFileManager = PersonalFileManager(
        context = application,
        bookmarkDao = database.pickedFileBookmarkDao(),
        fileOps = fileOperationsManager,
        activityLogger = activityLogger
    )

    val storageManager = StorageManager(
        context = application,
        recentlyDeletedDao = database.recentlyDeletedDao(),
        activityLogger = activityLogger
    )

    val appBackupManager = AppBackupManager(
        context = application,
        database = database,
        preferencesRepository = preferencesRepository,
        privacyVaultManager = privacyVaultManager,
        activityLogger = activityLogger
    )

    val subtitleEngine: SubtitleEngine by lazy { SubtitleEngine(application) }
    val balanceAndBoostAudioProcessor = BalanceAndBoostAudioProcessor()
    val audioEffectController = AndroidAudioEffectController()
    val wifiTransferServer: WifiTransferServer by lazy { WifiTransferServer(application) }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(application)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(application)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(application.cacheDir.resolve("coil_media_thumbs"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    @Volatile
    var activeDecoderMode: DecoderMode = DecoderMode.AUTO

    @Volatile
    var hasExplicitDecoderOverride: Boolean = false

    @Volatile
    var latestAudioFxConfig: AudioFxConfig = AudioFxConfig()

    @Volatile
    var autoPlayNext: Boolean = true

    @Volatile
    var batterySaverMode: Boolean = false

    @Volatile
    var lowMemoryMode: Boolean = false

    @Volatile
    var activeServicePlayer: ExoPlayer? = null

    private val _decoderTelemetry = MutableStateFlow(DecoderTelemetry())
    val decoderTelemetry: StateFlow<DecoderTelemetry> = _decoderTelemetry.asStateFlow()

    private val playbackControllerDelegate = lazy {
        PlaybackController(
            context = application,
            container = this
        )
    }
    val playbackController by playbackControllerDelegate

    fun updateVideoDecoderTelemetry(decoderName: String, isHardware: Boolean) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(
            videoDecoderName = decoderName,
            isHardwareVideoDecoder = isHardware
        )
        if (playbackControllerDelegate.isInitialized()) {
            playbackController.coreController.updateExternalVideoDecoderTelemetry(decoderName, isHardware)
        }
    }

    fun resetVideoDecoderTelemetrySwitching() {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(
            videoDecoderName = "Switching...",
            isHardwareVideoDecoder = null
        )
        if (playbackControllerDelegate.isInitialized()) {
            playbackController.coreController.resetDecoderTelemetrySwitching()
        }
    }

    fun updateAudioDecoderTelemetry(decoderName: String) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(audioDecoderName = decoderName)
        if (playbackControllerDelegate.isInitialized()) {
            playbackController.coreController.updateExternalAudioDecoderTelemetry(decoderName)
        }
    }

    fun updateVideoFormatTelemetry(frameRate: Float, bitrate: Int) {
        _decoderTelemetry.value = _decoderTelemetry.value.copy(
            frameRate = frameRate,
            videoBitrate = bitrate
        )
        if (playbackControllerDelegate.isInitialized()) {
            playbackController.coreController.updateExternalVideoFormatTelemetry(frameRate, bitrate)
        }
    }

    fun notifyRenderedFirstFrame() {
        if (playbackControllerDelegate.isInitialized()) {
            playbackController.coreController.notifyRenderedFirstFrame()
        }
    }
}

class PdPlayerApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        applicationScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                val wasLowMemory = container.lowMemoryMode
                if (!container.hasExplicitDecoderOverride) {
                    container.activeDecoderMode = prefs.decoderMode
                }
                container.lowMemoryMode = prefs.lowMemoryMode
                container.autoPlayNext = prefs.autoPlayNext
                container.batterySaverMode = prefs.batterySaverMode
                container.latestAudioFxConfig = prefs.audioFx
                if (!wasLowMemory && prefs.lowMemoryMode) {
                    container.imageLoader.memoryCache?.clear()
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            container.imageLoader.memoryCache?.clear()
        }
    }
}
