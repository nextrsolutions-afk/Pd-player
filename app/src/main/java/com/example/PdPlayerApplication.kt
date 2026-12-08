package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import coil.ImageLoader
import coil.decode.DataSource as CoilDataSource
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.memory.MemoryCache
import coil.request.Options
import com.example.data.local.backup.AppBackupManager
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaStoreScanner
import com.example.data.local.scanner.PersonalFileManager
import com.example.data.local.storage.StorageManager
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.PlayerPreferences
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
        val ioThumbDispatcher = Dispatchers.IO.limitedParallelism(2)
        ImageLoader.Builder(application)
            .components {
                add(MediaStoreThumbnailFetcher.Factory(application))
                add(VideoFrameDecoder.Factory())
            }
            .fetcherDispatcher(ioThumbDispatcher)
            .decoderDispatcher(ioThumbDispatcher)
            .bitmapFactoryMaxParallelism(2)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(application)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(application.cacheDir.resolve("coil_media_thumbs"))
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }

    @OptIn(UnstableApi::class)
    fun createMediaDataSourceFactory(): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("PDPlayer/1.0 (Android)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
        val defaultFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val vaultFactory = VaultEncryptedDataSource.Factory(
            vaultDir = privacyVaultManager.vaultDir,
            privateMediaDao = database.privateMediaDao(),
            keyProvider = privacyVaultManager.keyProvider,
            isVaultUnlocked = { privacyVaultManager.isVaultUnlocked.value }
        )
        return DataSource.Factory {
            RoutingMediaDataSource(defaultFactory.createDataSource(), vaultFactory.createDataSource())
        }
    }

    private val appContext: Context = application.applicationContext

    @Volatile
    var latestPreferences: PlayerPreferences = PlayerPreferences()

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
                container.latestPreferences = prefs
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

@OptIn(UnstableApi::class)
private class RoutingMediaDataSource(
    private val defaultDs: DataSource,
    private val vaultDs: DataSource
) : DataSource {
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        defaultDs.addTransferListener(transferListener)
        vaultDs.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val target = if (dataSpec.uri.scheme == VaultEncryptedDataSource.SCHEME) vaultDs else defaultDs
        active = target
        return target.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        active?.responseHeaders ?: emptyMap()

    override fun close() {
        active?.close()
        active = null
    }
}

private class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val uri: Uri,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val targetW = (options.size.width as? coil.size.Dimension.Pixels)?.px?.coerceIn(128, 512) ?: 320
        val targetH = (options.size.height as? coil.size.Dimension.Pixels)?.px?.coerceIn(128, 512) ?: 320

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fastThumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(targetW, targetH), null)
            }.getOrNull()
            if (fastThumb != null) {
                return DrawableResult(
                    drawable = BitmapDrawable(context.resources, fastThumb),
                    isSampled = true,
                    dataSource = CoilDataSource.DISK
                )
            }
        }

        val isVideo = uri.path?.contains("/video/") == true ||
            context.contentResolver.getType(uri)?.startsWith("video/") == true
        if (isVideo) {
            val retriever = MediaMetadataRetriever()
            val frame = try {
                retriever.setDataSource(context, uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        targetW,
                        targetH
                    )
                } else {
                    retriever.frameAtTime
                }
            } finally {
                runCatching { retriever.release() }
            }
            if (frame != null) {
                return DrawableResult(
                    drawable = BitmapDrawable(context.resources, frame),
                    isSampled = true,
                    dataSource = CoilDataSource.DISK
                )
            }
            return null
        }

        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
                decoder.setTargetSize(targetW, targetH)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return null
            BitmapDrawable(context.resources, bmp)
        }
        return DrawableResult(
            drawable = decoded,
            isSampled = true,
            dataSource = CoilDataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            if (data.scheme != "content" || data.authority != MediaStore.AUTHORITY) return null
            val path = data.path.orEmpty()
            if (!path.contains("/video/") && !path.contains("/images/")) return null
            return MediaStoreThumbnailFetcher(context, data, options)
        }
    }
}
