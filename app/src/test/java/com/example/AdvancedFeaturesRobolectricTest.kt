package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaCategorizer
import com.example.data.local.scanner.MediaStoreScanner
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.playback.SceneDetectionState
import com.example.playback.SceneDetector
import com.example.playback.VideoFrameAndAudioTools
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdvancedFeaturesRobolectricTest {

    private fun sampleVideo(
        uriStr: String = "content://media/external/video/media/1",
        title: String = "Clip",
        displayName: String = "Clip.mp4",
        folderName: String = "Videos",
        folderPath: String = "/storage/emulated/0/Videos",
        absolutePath: String? = "/storage/emulated/0/Videos/Clip.mp4",
        durationMs: Long = 180_000L,
        isPrivate: Boolean = false
    ) = MediaItemModel(
        id = 1L,
        uri = Uri.parse(uriStr),
        title = title,
        displayName = displayName,
        mediaType = MediaType.VIDEO,
        folderName = folderName,
        folderPath = folderPath,
        absolutePath = absolutePath,
        durationMs = durationMs,
        sizeBytes = 10_000L,
        dateAddedSec = 100L,
        mimeType = "video/mp4",
        isPrivate = isPrivate
    )

    @Test
    fun `MediaCategorizer classifies folders, durations, and patterns deterministically and respects manual overrides`() {
        val screenRec = sampleVideo(
            displayName = "Screenrecording_2026.mp4",
            folderName = "ScreenRecorder",
            folderPath = "/storage/emulated/0/Movies/ScreenRecorder"
        )
        assertEquals(MediaCategory.SCREEN_RECORDINGS, MediaCategorizer.categorize(screenRec))

        val cameraRec = sampleVideo(
            displayName = "PXL_20260405_120000.mp4",
            folderName = "Camera",
            folderPath = "/storage/emulated/0/DCIM/Camera",
            absolutePath = "/storage/emulated/0/DCIM/Camera/PXL_20260405_120000.mp4"
        )
        assertEquals(MediaCategory.CAMERA_RECORDINGS, MediaCategorizer.categorize(cameraRec))

        val episode = sampleVideo(
            title = "Planet.Earth.S02E03",
            displayName = "Planet.Earth.S02E03.mkv"
        )
        assertEquals(MediaCategory.TV_EPISODES, MediaCategorizer.categorize(episode))

        val musicVid = sampleVideo(
            title = "Artist - Track (Official Video)",
            displayName = "Artist - Track (Official Video).mp4"
        )
        assertEquals(MediaCategory.MUSIC_VIDEOS, MediaCategorizer.categorize(musicVid))

        val movie = sampleVideo(
            title = "Feature Film",
            durationMs = 5_400_000L
        )
        assertEquals(MediaCategory.MOVIES, MediaCategorizer.categorize(movie))

        val shortClip = sampleVideo(
            title = "Quick Clip",
            durationMs = 25_000L
        )
        assertEquals(MediaCategory.SHORT_CLIPS, MediaCategorizer.categorize(shortClip))

        val download = sampleVideo(
            folderName = "Telegram Video",
            folderPath = "/storage/emulated/0/Download/Telegram",
            absolutePath = "/storage/emulated/0/Download/Telegram/video.mp4"
        )
        assertEquals(MediaCategory.DOWNLOADS, MediaCategorizer.categorize(download))

        // Manual override takes priority over heuristics
        assertEquals(
            MediaCategory.MOVIES,
            MediaCategorizer.categorize(shortClip, manualOverride = MediaCategory.MOVIES)
        )
    }

    @Test
    fun `Room MIGRATION_3_4 creates media_category_overrides and repository persists overrides`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_3_4_test.db").apply { delete() }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS dummy (id INTEGER PRIMARY KEY NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        PdPlayerDatabase.MIGRATION_3_4.migrate(sqliteDb)
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='media_category_overrides'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("media_category_overrides", cursor.getString(0))
        }
        helper.close()
        dbFile.delete()

        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = MediaLibraryRepository(
            scanner = MediaStoreScanner(context),
            fileOps = FileOperationsManager(context, db.recentlyDeletedDao()),
            historyDao = db.playbackHistoryDao(),
            favoriteDao = db.favoriteDao(),
            playlistDao = db.playlistDao(),
            videoSettingsDao = db.videoSettingsDao(),
            recentlyDeletedDao = db.recentlyDeletedDao(),
            eqProfileDao = db.customEqProfileDao(),
            streamHistoryDao = db.networkStreamHistoryDao(),
            categoryOverrideDao = db.mediaCategoryOverrideDao()
        )
        val keyUri = "content://media/external/video/media/99"
        repo.setCategoryOverride(keyUri, MediaCategory.TV_EPISODES)
        assertEquals(MediaCategory.TV_EPISODES, repo.categoryOverrides.first()[keyUri])
        repo.setCategoryOverride(keyUri, null)
        assertFalse(repo.categoryOverrides.first().containsKey(keyUri))
        db.close()
    }

    @Test
    fun `SceneDetector histogram distance detects shot transitions and blocks private vault items`() {
        val darkPixels = IntArray(64) { 0xFF080808.toInt() }
        val brightBluePixels = IntArray(64) { 0xFF1080F0.toInt() }
        val histDark = SceneDetector.computeRgbHistogram(darkPixels)
        val histDark2 = SceneDetector.computeRgbHistogram(darkPixels)
        val histBright = SceneDetector.computeRgbHistogram(brightBluePixels)

        assertEquals(0f, SceneDetector.computeHistogramDistance(histDark, histDark2), 0.0001f)
        assertTrue(SceneDetector.computeHistogramDistance(histDark, histBright) >= 0.42f)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val detector = SceneDetector(context)
        val privateItem = sampleVideo(
            uriStr = "pdvault://item/42",
            isPrivate = true
        )
        detector.detectScenes(privateItem, enabled = true, lowMemoryMode = false)
        assertTrue(detector.state.value is SceneDetectionState.Error)

        detector.detectScenes(sampleVideo(), enabled = false, lowMemoryMode = false)
        assertTrue(detector.state.value is SceneDetectionState.Disabled)
        detector.release()
    }

    @Test
    fun `PreferencesRepository persists audio enhancement flags, scene toggle and custom speed presets`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = PreferencesRepository(context)

        prefsRepo.updateAudioFx(
            AudioFxConfig(
                equalizerEnabled = true,
                presetName = "Podcast / Speech",
                dialogueClarityEnabled = true,
                audioNormalizationEnabled = true,
                noiseReductionEnabled = true
            )
        )
        prefsRepo.updateUiAndLibrarySettings(sceneDetectionEnabled = false)
        prefsRepo.saveCustomSpeedPreset(1.35f)

        val loaded = prefsRepo.preferencesFlow.first()
        assertTrue(loaded.audioFx.dialogueClarityEnabled)
        assertTrue(loaded.audioFx.audioNormalizationEnabled)
        assertTrue(loaded.audioFx.noiseReductionEnabled)
        assertEquals("Podcast / Speech", loaded.audioFx.presetName)
        assertFalse(loaded.sceneDetectionEnabled)
        assertTrue(loaded.customSpeedPresets.any { kotlin.math.abs(it - 1.35f) < 0.01f })

        prefsRepo.removeCustomSpeedPreset(1.35f)
        val afterRemove = prefsRepo.preferencesFlow.first()
        assertFalse(afterRemove.customSpeedPresets.any { kotlin.math.abs(it - 1.35f) < 0.01f })
    }

    @Test
    fun `Private Vault guards reject sharing position and media tools extraction`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val fileOps = FileOperationsManager(context, db.recentlyDeletedDao())
        val privateItem = sampleVideo(
            uriStr = "pdvault://item/12",
            title = "SecretTitle",
            isPrivate = true
        )

        assertThrows(IllegalArgumentException::class.java) {
            fileOps.buildShareIntent(privateItem)
        }
        assertThrows(IllegalArgumentException::class.java) {
            fileOps.buildSharePositionIntent(privateItem, 15_000L)
        }
        assertTrue(
            VideoFrameAndAudioTools.captureFrameToGallery(context, privateItem.uri, 1_000L, privateItem.title).isFailure
        )
        assertTrue(
            VideoFrameAndAudioTools.extractAudioToMusic(context, privateItem.uri, privateItem.title).isFailure
        )

        db.close()
    }
}
