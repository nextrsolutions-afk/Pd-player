package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasTestTag
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.data.local.db.PlaylistEntity
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaStoreScanner
import com.example.data.local.vault.VaultCrypto
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.network.NetworkStreamValidator
import com.example.network.QrCodeGenerator
import com.example.network.WifiTransferServer
import com.example.playback.SubtitleEngine
import com.example.playback.toCorePlaybackUiConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaAndDatabaseRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `Room database persists history favorites and cascade-deletes playlists`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        db.playbackHistoryDao().upsertHistory(
            PlaybackHistoryEntity(
                uri = "content://media/video/1",
                title = "Sample 4K Clip",
                mediaType = "VIDEO",
                positionMs = 45_000L,
                durationMs = 120_000L,
                lastPlayedAt = System.currentTimeMillis()
            )
        )
        val continueList = db.playbackHistoryDao().getContinueWatching().first()
        assertEquals(1, continueList.size)
        assertEquals(45_000L, continueList.first().positionMs)

        db.favoriteDao().addFavorite(
            FavoriteEntity("content://media/video/1", "Sample 4K Clip", "VIDEO", 120_000L, 10_000L, 1L)
        )
        assertTrue(db.favoriteDao().isFavorite("content://media/video/1"))

        val plId = db.playlistDao().createPlaylist(PlaylistEntity(name = "Road Trip", createdAt = 1L))
        db.playlistDao().addItemToPlaylist(plId, "content://media/audio/2", "Track 1", "AUDIO", 200_000L)
        val plItems = db.playlistDao().getItemsForPlaylist(plId).first()
        assertEquals(1, plItems.size)

        db.playlistDao().deletePlaylist(plId)
        assertTrue(db.playlistDao().getItemsForPlaylist(plId).first().isEmpty())
        db.close()
    }

    @Test
    fun `Room MIGRATION_1_2 preserves legacy private_media rows with AES_CTR_V1 defaults`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_1_2_test.db").apply { delete() }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS private_media (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            originalDisplayName TEXT NOT NULL,
                            originalMimeType TEXT NOT NULL,
                            vaultFileName TEXT NOT NULL,
                            mediaType TEXT NOT NULL,
                            durationMs INTEGER NOT NULL,
                            sizeBytes INTEGER NOT NULL,
                            width INTEGER NOT NULL,
                            height INTEGER NOT NULL,
                            addedAt INTEGER NOT NULL,
                            ivHex TEXT NOT NULL
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        sqliteDb.execSQL(
            """
            INSERT INTO private_media (
                originalDisplayName, originalMimeType, vaultFileName, mediaType,
                durationMs, sizeBytes, width, height, addedAt, ivHex
            ) VALUES (
                'secret.mp4', 'video/mp4', 'pv_old.enc', 'VIDEO',
                1000, 2048, 1920, 1080, 123456, '00112233445566778899aabbccddeeff'
            )
            """.trimIndent()
        )

        PdPlayerDatabase.MIGRATION_1_2.migrate(sqliteDb)

        sqliteDb.query("SELECT encryptionScheme, chunkSizeBytes FROM private_media WHERE originalDisplayName = 'secret.mp4'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(VaultCrypto.SCHEME_CTR_V1, cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
        }
        helper.close()
        dbFile.delete()
    }

    @Test
    fun `DataStore preferences persist decoder mode gestures Kids Lock and AudioFx config`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        repo.updatePlaybackSettings(decoderMode = DecoderMode.SOFTWARE, defaultSpeed = 1.5f)
        repo.updateGestures(
            GestureConfig(
                gestureSensitivity = 1.6f,
                kidsLockEnabled = true,
                doubleTapSeekSeconds = 15
            )
        )
        repo.updateAudioFx(
            AudioFxConfig(
                equalizerEnabled = true,
                presetName = "Bass",
                bassBoostStrength = 750,
                monoAudioEnabled = true
            )
        )
        val loaded = repo.preferencesFlow.first()
        assertEquals(DecoderMode.SOFTWARE, loaded.decoderMode)
        assertEquals(1.5f, loaded.defaultPlaybackSpeed, 0.01f)
        assertTrue(loaded.gestures.kidsLockEnabled)
        assertEquals(1.6f, loaded.gestures.gestureSensitivity, 0.01f)
        assertEquals(15, loaded.gestures.doubleTapSeekSeconds)
        assertTrue(loaded.audioFx.equalizerEnabled)
        assertEquals(750, loaded.audioFx.bassBoostStrength)
        assertTrue(loaded.audioFx.monoAudioEnabled)
    }

    @Test
    fun `Playback power timeout and low memory preferences persist and map to core UI config`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        repo.updatePlaybackSettings(
            autoPlayNext = false,
            screenTimeoutOverrideSeconds = 120,
            batterySaverMode = true,
            lowMemoryMode = true
        )
        val loaded = repo.preferencesFlow.first()
        assertFalse(loaded.autoPlayNext)
        assertEquals(120, loaded.screenTimeoutOverrideSeconds)
        assertTrue(loaded.batterySaverMode)
        assertTrue(loaded.lowMemoryMode)

        val coreUi = loaded.toCorePlaybackUiConfig()
        assertEquals(120, coreUi.screenTimeoutOverrideSeconds)
        assertTrue(coreUi.batterySaverMode)

        // Reset back to defaults so UI tests observe canonical defaults
        repo.updatePlaybackSettings(
            autoPlayNext = true,
            screenTimeoutOverrideSeconds = 0,
            batterySaverMode = false,
            lowMemoryMode = false
        )
    }

    @Test
    fun `Duplicate finder hidden folder filter NetworkStreamValidator and QR generator work accurately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scanner = MediaStoreScanner(context)
        val a = MediaItemModel(1, Uri.parse("content://v/1"), "Movie", "movie.mp4", MediaType.VIDEO, "Movies", "/Movies", null, 60_000, 50_000_000, 1)
        val b = MediaItemModel(2, Uri.parse("content://v/2"), "Movie Copy", "movie_copy.mp4", MediaType.VIDEO, "Downloads", "/Downloads", null, 60_000, 50_000_000, 2)
        val hidden = MediaItemModel(3, Uri.parse("content://v/3"), "Secret", "secret.mp4", MediaType.VIDEO, ".hidden", "/Movies/.hidden", null, 20_000, 10_000_000, 3)

        val groups = scanner.findDuplicateGroups(listOf(a, b))
        assertEquals(1, groups.size)

        assertEquals(2, scanner.buildFolders(listOf(a, b, hidden), emptyList(), includeHidden = false).size)
        assertEquals(3, scanner.buildFolders(listOf(a, b, hidden), emptyList(), includeHidden = true).size)

        assertTrue(NetworkStreamValidator.validateStreamUrl("https://cdn.example.com/video.m3u8").isSuccess)
        assertTrue(NetworkStreamValidator.validateStreamUrl("http://192.168.1.10:8080/video.mp4").isSuccess)
        assertTrue(NetworkStreamValidator.validateStreamUrl("rtsp://cam.local:554/stream").isSuccess)
        assertTrue(NetworkStreamValidator.validateStreamUrl("smb://nas/movies/film.mkv").isFailure)
        assertTrue(NetworkStreamValidator.validateStreamUrl("rtmp://live.example.com/app").isFailure)
        assertTrue(NetworkStreamValidator.validateStreamUrl("udp://@239.0.0.1:1234").isFailure)
        assertTrue(NetworkStreamValidator.validateStreamUrl("rtp://192.168.1.5:5004").isFailure)
        assertTrue(NetworkStreamValidator.validateStreamUrl("not_a_url").isFailure)

        val qr = QrCodeGenerator.generateQrBitmap("http://192.168.1.10:8787", 128)
        assertNotNull(qr)
    }

    @Test
    fun `SubtitleEngine rejects idx binary VobSub sub and plain prose txt while converting SMI to VTT`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = SubtitleEngine(context)

        val idxFile = File(context.cacheDir, "movie.idx").apply { writeText("id: en, index: 0") }
        val idxRes = engine.prepareExternalSubtitle(Uri.fromFile(idxFile), "UTF-8", 0L)
        assertTrue(idxRes.isFailure)

        val binSubFile = File(context.cacheDir, "movie.sub").apply {
            writeBytes(byteArrayOf(0x00, 0x00, 0x01, 0xBA.toByte(), 0x44, 0x00))
        }
        val binRes = engine.prepareExternalSubtitle(Uri.fromFile(binSubFile), "UTF-8", 0L)
        assertTrue(binRes.isFailure)

        val proseTxtFile = File(context.cacheDir, "readme.txt").apply {
            writeText("Not a timed subtitle file.")
        }
        val proseRes = engine.prepareExternalSubtitle(Uri.fromFile(proseTxtFile), "UTF-8", 0L)
        assertTrue(proseRes.isFailure)

        val smiFile = File(context.cacheDir, "clip.smi").apply {
            writeText("<SAMI><BODY><SYNC Start=1000><P>Line One</BODY></SAMI>")
        }
        val smiRes = engine.prepareExternalSubtitle(Uri.fromFile(smiFile), "UTF-8", 500L)
        assertTrue(smiRes.isSuccess)
        assertEquals("SMI → VTT", smiRes.getOrThrow().formatLabel)

        idxFile.delete()
        binSubFile.delete()
        proseTxtFile.delete()
        smiFile.delete()
    }

    @Test
    fun `FileOperationsManager builds share position intent and clears trash`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val fileOps = FileOperationsManager(context, db.recentlyDeletedDao())
        val item = MediaItemModel(1, Uri.parse("content://v/1"), "Concert", "concert.mp4", MediaType.VIDEO, "Movies", "/Movies", null, 180_000, 50_000, 1)

        val shareIntent = fileOps.buildSharePositionIntent(item, 125_000L)
        assertEquals(Intent.ACTION_SEND, shareIntent.action)
        assertEquals("text/plain", shareIntent.type)
        val sharedText = shareIntent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        assertTrue(sharedText.contains("Concert"))
        assertTrue(sharedText.contains("2:05"))

        db.recentlyDeletedDao().insertDeleted(
            com.example.data.local.db.RecentlyDeletedEntity(
                originalDisplayName = "old.mp4",
                mimeType = "video/mp4",
                trashFileName = "trash_old.mp4",
                mediaType = "VIDEO",
                durationMs = 1000L,
                sizeBytes = 500L,
                deletedAt = 100L,
                originalUri = "content://v/old"
            )
        )
        assertEquals(1, db.recentlyDeletedDao().getRecentlyDeleted().first().size)
        fileOps.emptyTrash()
        assertTrue(db.recentlyDeletedDao().getRecentlyDeleted().first().isEmpty())
        db.close()
    }

    @Test
    fun `Compose UI navigates across 4 bottom tabs TopAppBar Settings and collection screens`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Bottom bar contains only the 4 primary tabs (Settings & Videos are not in bottom bar)
        composeRule.onNodeWithTag("nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_audio").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_transfer").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_me").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_videos").assertDoesNotExist()

        // Home quick pill opens Videos screen with Grid/List view toggle intact
        composeRule.onNodeWithTag("quick_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("videos_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("video_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("layout_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Audio & Transfer tabs
        composeRule.onNodeWithTag("nav_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("music_search_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_transfer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_stream_screen").assertIsDisplayed()

        // Me tab hosts all settings plus quick library collections
        composeRule.onNodeWithTag("nav_me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("me_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("me_videos_chip").assertIsDisplayed()

        composeRule.onNodeWithTag("me_folders_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("me_playlists_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playlists_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("me_favorites_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_back_button").performClick()
        composeRule.waitForIdle()

        // TopAppBar Settings icon replaces old Wi-Fi icon and opens dedicated Settings screen
        composeRule.onNodeWithTag("topbar_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screen_back_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("me_screen").assertIsDisplayed()
    }

    @Test
    fun `Home screen hides public Vault promos and Me Settings hierarchy routes owner to Private Vault`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // The device library is already scanned, so Home must not show duplicate manual import actions.
        composeRule.onNodeWithTag("home_open_file_button").assertDoesNotExist()
        composeRule.onNodeWithTag("home_open_folder_button").assertDoesNotExist()
        composeRule.onNodeWithTag("quick_videos").assertExists()
        composeRule.onNodeWithTag("quick_images").assertExists()
        composeRule.onNodeWithTag("topbar_settings_button").assertIsDisplayed()
        composeRule.onNodeWithTag("topbar_network_button").assertDoesNotExist()
        composeRule.onNodeWithTag("home_vault_button").assertDoesNotExist()
        composeRule.onNodeWithTag("quick_vault").assertDoesNotExist()
        composeRule.onNodeWithText("Private Vault").assertDoesNotExist()

        // Navigate to Me tab where all settings live
        composeRule.onNodeWithTag("nav_me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("me_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_playback").assertIsDisplayed()

        // Compact search filters down to Privacy & Storage, drill down, verify Back button, then open owner Private Vault
        composeRule.onNodeWithTag("settings_search_input").performTextInput("Vault")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_category_privacy").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_privacy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_vault_row").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_detail_back_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_category_privacy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_vault_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("private_vault_screen").assertIsDisplayed()
    }

    @Test
    fun `WifiTransferServer serves HTML index byte-range media and security headers`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleBytes = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(Charsets.UTF_8)
        val tmpFile = File(context.cacheDir, "wifi_share_test.mp4").apply { writeBytes(sampleBytes) }
        val item = MediaItemModel(
            id = 99L,
            uri = Uri.fromFile(tmpFile),
            title = "wifi_share_test",
            displayName = "wifi_share_test.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Cache",
            folderPath = tmpFile.parent ?: "",
            absolutePath = tmpFile.absolutePath,
            durationMs = 1000L,
            sizeBytes = sampleBytes.size.toLong(),
            dateAddedSec = 10L,
            mimeType = "video/mp4"
        )

        val server = WifiTransferServer(context)
        server.start(listOf(item), port = 0)
        try {
            var serverUrl: String? = null
            repeat(40) {
                serverUrl = server.state.value.serverUrl
                if (serverUrl != null) return@repeat
                delay(25)
            }
            val token = server.state.value.sessionToken
            assertNotNull(token)
            val port = Uri.parse(serverUrl!!).port
            assertTrue(port > 0)

            // Unauthenticated GET / -> 401 Unauthorized
            val unauthConn = java.net.URL("http://127.0.0.1:$port/").openConnection() as java.net.HttpURLConnection
            unauthConn.requestMethod = "GET"
            assertEquals(401, unauthConn.responseCode)
            unauthConn.disconnect()

            // Test GET / index HTML & headers with session token
            val idxConn = java.net.URL("http://127.0.0.1:$port/?token=$token").openConnection() as java.net.HttpURLConnection
            idxConn.requestMethod = "GET"
            assertEquals(200, idxConn.responseCode)
            assertEquals("nosniff", idxConn.getHeaderField("X-Content-Type-Options"))
            assertEquals("no-store", idxConn.getHeaderField("Cache-Control"))
            val html = idxConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("wifi_share_test.mp4"))
            idxConn.disconnect()

            // Test GET /media/0 with Range header + Authorization Bearer -> 206 Partial Content
            val rangeConn = java.net.URL("http://127.0.0.1:$port/media/0").openConnection() as java.net.HttpURLConnection
            rangeConn.setRequestProperty("Authorization", "Bearer $token")
            rangeConn.setRequestProperty("Range", "bytes=5-14")
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 5-14/${sampleBytes.size}", rangeConn.getHeaderField("Content-Range"))
            val chunk = rangeConn.inputStream.readBytes()
            assertEquals("56789ABCDE", String(chunk, Charsets.UTF_8))
            rangeConn.disconnect()

            // Test POST / with valid token -> 405 Method Not Allowed
            val postConn = java.net.URL("http://127.0.0.1:$port/?token=$token").openConnection() as java.net.HttpURLConnection
            postConn.requestMethod = "POST"
            postConn.doOutput = true
            assertEquals(405, postConn.responseCode)
            postConn.disconnect()
        } finally {
            server.stop()
            tmpFile.delete()
        }
    }

    @Test
    fun `Settings Playback category exposes Paused Screen Timeout chips and persists selection`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_me").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_category_playback").performClick()
        composeRule.waitForIdle()

        val timeoutChip60 = composeRule.onNodeWithTag("settings_screen_timeout_chip_60")
        timeoutChip60.performScrollTo()
        timeoutChip60.assertIsDisplayed()
        timeoutChip60.performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("settings_screen_timeout_chip_60") and isSelected())
                .fetchSemanticsNodes().isNotEmpty()
        }
        timeoutChip60.assertIsSelected()

        val timeoutChip0 = composeRule.onNodeWithTag("settings_screen_timeout_chip_0")
        timeoutChip0.performScrollTo()
        timeoutChip0.performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("settings_screen_timeout_chip_0") and isSelected())
                .fetchSemanticsNodes().isNotEmpty()
        }
        timeoutChip0.assertIsSelected()
    }
}
