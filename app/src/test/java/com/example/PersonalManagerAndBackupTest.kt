package com.example

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.backup.AppBackupManager
import com.example.data.local.db.ActivityLogEntity
import com.example.data.local.db.CustomEqProfileEntity
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.MediaCategoryOverrideEntity
import com.example.data.local.db.NetworkStreamHistoryEntity
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PickedFileBookmarkEntity
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.data.local.db.PlaylistEntity
import com.example.data.local.db.RecentlyDeletedEntity
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.diagnostics.ActivityStatus
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.PersonalFileManager
import com.example.data.local.storage.StorageManager
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultKeyInvalidatedException
import com.example.data.local.vault.VaultKeyProvider
import com.example.domain.model.FileOrigin
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PersonalFileCategory
import com.example.domain.model.PersonalFileItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalManagerAndBackupTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun generateAes256Key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun testKeyProvider(
        ctrKey: SecretKey = generateAes256Key(),
        gcmKey: SecretKey = generateAes256Key(),
        masterWrapKey: SecretKey = generateAes256Key()
    ): VaultKeyProvider = object : VaultKeyProvider {
        override fun getOrCreateMasterKey(): SecretKey = ctrKey
        override fun getOrCreateGcmMasterKey(): SecretKey = gcmKey
        override fun getOrCreateVaultMasterWrapKey(): SecretKey = masterWrapKey
    }

    @Test
    fun `Room MIGRATION_4_5 preserves v4 tables and creates activity_logs, backup_records, and picked_file_bookmarks`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_4_5_test.db").apply { delete() }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS playback_history (
                            uri TEXT NOT NULL PRIMARY KEY,
                            title TEXT NOT NULL,
                            mediaType TEXT NOT NULL,
                            positionMs INTEGER NOT NULL,
                            durationMs INTEGER NOT NULL,
                            lastPlayedAt INTEGER NOT NULL,
                            playCount INTEGER NOT NULL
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
            INSERT INTO playback_history (uri, title, mediaType, positionMs, durationMs, lastPlayedAt, playCount)
            VALUES ('content://media/video/42', 'Saved Clip', 'VIDEO', 15000, 60000, 1700000000, 2)
            """.trimIndent()
        )

        PdPlayerDatabase.MIGRATION_4_5.migrate(sqliteDb)

        sqliteDb.query("SELECT title, positionMs FROM playback_history WHERE uri = 'content://media/video/42'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Saved Clip", c.getString(0))
            assertEquals(15000L, c.getLong(1))
        }

        val tables = mutableSetOf<String>()
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        assertTrue("activity_logs" in tables)
        assertTrue("backup_records" in tables)
        assertTrue("picked_file_bookmarks" in tables)

        val indexes = mutableSetOf<String>()
        sqliteDb.query("SELECT name FROM sqlite_master WHERE type='index'").use { c ->
            while (c.moveToNext()) indexes.add(c.getString(0))
        }
        assertTrue("index_activity_logs_timestampMs" in indexes)
        assertTrue("index_backup_records_createdAtMs" in indexes)
        assertTrue("index_picked_file_bookmarks_category" in indexes)

        helper.close()
        dbFile.delete()
    }

    @Test
    fun `PersonalFileManager classifies categories, builds unified files and folders, and removes bookmarks`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logger = ActivityLogger(db.activityLogDao())
        val fileOps = FileOperationsManager(context, db.recentlyDeletedDao())
        val manager = PersonalFileManager(context, db.pickedFileBookmarkDao(), fileOps, logger)

        assertEquals(PersonalFileCategory.VIDEOS, PersonalFileManager.classifyCategory("demo.mp4", "video/mp4"))
        assertEquals(PersonalFileCategory.AUDIO, PersonalFileManager.classifyCategory("song.flac", "audio/flac"))
        assertEquals(PersonalFileCategory.PHOTOS, PersonalFileManager.classifyCategory("shot.heic", "image/heic"))
        assertEquals(PersonalFileCategory.DOCUMENTS, PersonalFileManager.classifyCategory("manual.pdf", "application/pdf"))

        val publicVideo = MediaItemModel(
            id = 1L,
            uri = Uri.parse("content://media/video/1"),
            title = "Holiday",
            displayName = "Holiday.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Movies",
            folderPath = "/storage/emulated/0/Movies",
            absolutePath = "/storage/emulated/0/Movies/Holiday.mp4",
            durationMs = 120_000L,
            sizeBytes = 50_000L,
            dateAddedSec = 5000L
        )
        val privateVideo = publicVideo.copy(
            id = 2L,
            uri = Uri.parse("pdvault://item/9"),
            isPrivate = true
        )
        val downloadPdf = PersonalFileItem(
            uri = Uri.parse("content://downloads/public_downloads/8"),
            displayName = "invoice.pdf",
            title = "invoice",
            mimeType = "application/pdf",
            category = PersonalFileCategory.DOCUMENTS,
            origin = FileOrigin.DOWNLOADS,
            sizeBytes = 2048L,
            lastModifiedMs = 6_000_000L,
            folderName = "Downloads",
            folderPath = "Download"
        )
        val bookmarkPhoto = PickedFileBookmarkEntity(
            uri = "content://media/picker/0/photo/11",
            displayName = "receipt.jpg",
            mimeType = "image/jpeg",
            category = PersonalFileCategory.PHOTOS.name,
            sizeBytes = 4096L,
            lastModifiedMs = 7_000_000L,
            addedAtMs = 7_000_000L,
            origin = FileOrigin.PHOTO_PICKER.name
        )
        db.pickedFileBookmarkDao().upsertBookmark(bookmarkPhoto)

        val unified = manager.buildUnifiedFiles(
            videos = listOf(publicVideo, privateVideo),
            audios = emptyList(),
            downloads = listOf(downloadPdf),
            safTreeFiles = emptyList(),
            bookmarks = db.pickedFileBookmarkDao().getAllBookmarks(),
            favoriteUris = setOf(publicVideo.uri.toString())
        )

        assertEquals(3, unified.size)
        assertFalse(unified.any { it.uri.toString().startsWith("pdvault://") })
        assertTrue(unified.first { it.uri == publicVideo.uri }.isFavorite)

        val folders = manager.buildFoldersSummary(unified, db.pickedFileBookmarkDao().getAllBookmarks())
        assertTrue(folders.any { it.path == "/storage/emulated/0/Movies" && it.fileCount == 1 })
        assertTrue(folders.any { it.path == "Download" && it.fileCount == 1 })

        manager.removeBookmark(bookmarkPhoto.uri)
        assertTrue(db.pickedFileBookmarkDao().getAllBookmarks().isEmpty())
        db.close()
    }

    @Test
    fun `ActivityLogger redacts sensitive tokens, PINs, passphrases, and pdvault references and prunes old entries`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logger = ActivityLogger(db.activityLogDao())

        val redacted = ActivityLogger.sanitizeDetails(
            "Failed bearer abcdef12345 token=xyz999 pin:2580 passphrase=hunter pdvault://item/44"
        )
        assertFalse(redacted.contains("abcdef12345"))
        assertFalse(redacted.contains("xyz999"))
        assertFalse(redacted.contains("2580"))
        assertFalse(redacted.contains("hunter"))
        assertFalse(redacted.contains("pdvault://item/44"))
        assertTrue(redacted.contains("[REDACTED]"))
        assertTrue(redacted.contains("pdvault://[redacted]"))

        logger.log(
            operation = "VAULT_EXPORT",
            provider = "Vault",
            fileRef = "secret_clip.mp4",
            status = ActivityStatus.SUCCESS,
            summary = "token=secretvalue999 exported",
            isSensitiveRef = true
        )

        val now = System.currentTimeMillis()
        db.activityLogDao().insertLog(
            ActivityLogEntity(
                timestampMs = now - 40L * 86_400_000L,
                operation = "OLD_EVENT",
                provider = "Local",
                fileRef = "old.mp4",
                status = ActivityStatus.SUCCESS,
                summary = "Expired record"
            )
        )

        val beforePrune = logger.recentLogs.first()
        assertEquals(2, beforePrune.size)
        val sensitiveEntry = beforePrune.first { it.operation == "VAULT_EXPORT" }
        assertEquals("[Redacted Protected Item]", sensitiveEntry.fileRef)
        assertFalse(sensitiveEntry.summary.contains("secretvalue999"))

        val pruned = logger.pruneExpiredLogs(retentionDays = 30)
        assertEquals(1, pruned)
        val afterPrune = logger.recentLogs.first()
        assertEquals(1, afterPrune.size)
        assertEquals("VAULT_EXPORT", afterPrune.first().operation)

        db.close()
    }

    @Test
    fun `StorageManager measures directories, clears caches, enforces cache limits, and empties trash`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logger = ActivityLogger(db.activityLogDao())
        val storage = StorageManager(context, db.recentlyDeletedDao(), logger)

        val thumbsDir = File(context.cacheDir, "coil_media_thumbs").apply { mkdirs() }
        val sharedDir = File(context.cacheDir, "shared_media").apply { mkdirs() }
        val trashDir = File(context.filesDir, "recently_deleted").apply { mkdirs() }
        val vaultDir = File(context.filesDir, "private_vault").apply { mkdirs() }

        val thumbFile = File(thumbsDir, "t1.jpg").apply { writeBytes(ByteArray(2048) { 1 }) }
        val sharedFile = File(sharedDir, "s1.mp4").apply { writeBytes(ByteArray(4096) { 2 }) }
        val trashFile = File(trashDir, "del1.mp4").apply { writeBytes(ByteArray(1024) { 3 }) }
        val vaultFile = File(vaultDir, "pv_hidden.enc").apply { writeBytes(ByteArray(3072) { 4 }) }

        db.recentlyDeletedDao().insertDeleted(
            RecentlyDeletedEntity(
                originalDisplayName = "del1.mp4",
                mimeType = "video/mp4",
                trashFileName = "del1.mp4",
                mediaType = "VIDEO",
                durationMs = 1000L,
                sizeBytes = 1024L,
                deletedAt = 10L,
                originalUri = "content://v/1"
            )
        )

        ShadowStatFs.registerStats(context.filesDir, 1024 * 1024, 512 * 1024, 512 * 1024)
        val measured = storage.measureStorage(maxCacheLimitMb = 128)
        assertTrue(measured.deviceTotalBytes > 0L)
        assertTrue(measured.thumbnailsBytes >= 2048L)
        assertTrue(measured.sharedCacheBytes >= 4096L)
        assertTrue(measured.trashBytes >= 1024L)
        assertTrue(measured.vaultBytes >= 3072L)

        // Limit enforcement retains files within 32MB minimum cap and clears cleanly via explicit clear
        storage.enforceCacheLimit(32)
        assertTrue(thumbFile.exists())

        val cleared = storage.clearThumbnailAndTempCache()
        assertTrue(cleared >= 6144L)
        assertFalse(thumbFile.exists())
        assertFalse(sharedFile.exists())

        val emptied = storage.emptyTrashAndMeasure()
        assertTrue(emptied >= 1024L)
        assertFalse(trashFile.exists())
        assertTrue(db.recentlyDeletedDao().getRecentlyDeleted().first().isEmpty())

        // Private vault content must never be touched by cache/trash cleanup
        assertTrue(vaultFile.exists())
        vaultFile.delete()
        db.close()
    }

    @Test
    fun `AppBackupManager creates encrypted pdbak archives, rejects tamper or wrong passphrase, and restores transactionally`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val logger = ActivityLogger(db.activityLogDao())
        val keyProvider = testKeyProvider()
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
        val backupMgr = AppBackupManager(context, db, prefs, vault, logger)

        vault.setupPin("2468", "silver forest")
        vault.importStreamToVault(
            displayName = "vault_secret.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO.name,
            durationMs = 2000L,
            width = 1280,
            height = 720,
            inputStream = ByteArrayInputStream("VAULT_SECRET_DATA".toByteArray())
        ).getOrThrow()

        db.playbackHistoryDao().upsertHistory(
            PlaybackHistoryEntity("content://media/video/10", "Concert", "VIDEO", 30_000L, 120_000L, 1_000L, 3)
        )
        db.favoriteDao().addFavorite(
            FavoriteEntity("content://media/video/10", "Concert", "VIDEO", 120_000L, 50_000L, 2_000L)
        )
        val plId = db.playlistDao().createPlaylist(PlaylistEntity(name = "Weekend", createdAt = 3_000L))
        db.playlistDao().addItemToPlaylist(plId, "content://media/audio/5", "Track A", "AUDIO", 210_000L)
        db.customEqProfileDao().insertProfile(CustomEqProfileEntity(name = "Warm", bandLevelsCsv = "200,100,0,100,200", bassBoost = 400, virtualizer = 300, trebleBoost = 1, volumeBoost = 15))
        db.networkStreamHistoryDao().upsertStream(NetworkStreamHistoryEntity("https://cdn.example.com/a.m3u8", "Demo Stream", 4_000L))
        db.mediaCategoryOverrideDao().upsertOverride(MediaCategoryOverrideEntity("content://media/video/10", "MOVIES", 5_000L))
        db.pickedFileBookmarkDao().upsertBookmark(PickedFileBookmarkEntity("content://doc/1", "notes.pdf", "application/pdf", "DOCUMENTS", 1024L, 6_000L, 6_000L, FileOrigin.SAF_DOCUMENT.name))
        prefs.updatePrivacyFlags(confirmBeforeSharingFiles = false)

        val record = backupMgr.createLocalBackup("StrongPass#123").getOrThrow()
        val archiveUri = Uri.parse(record.destinationUri)
        val archiveFile = File(archiveUri.path!!)
        assertTrue(archiveFile.exists())
        assertFalse(record.includesVault)

        // Wrong passphrase must fail
        assertTrue(backupMgr.verifyAndPreviewBackup(archiveUri, "WrongPass#999").isFailure)

        // Missing file must fail
        assertTrue(backupMgr.verifyAndPreviewBackup(Uri.fromFile(File(backupMgr.backupsDir, "does_not_exist.pdbak")), "StrongPass#123").isFailure)

        // Tampered archive bytes must fail AEAD/SHA verification
        val tamperedFile = File(backupMgr.backupsDir, "tampered.pdbak").apply {
            val bytes = archiveFile.readBytes()
            bytes[bytes.size - 5] = (bytes[bytes.size - 5].toInt() xor 0xFF).toByte()
            writeBytes(bytes)
        }
        assertTrue(backupMgr.verifyAndPreviewBackup(Uri.fromFile(tamperedFile), "StrongPass#123").isFailure)
        tamperedFile.delete()

        // Valid preview verifies content and confirms PIN/vault exclusion
        val preview = backupMgr.verifyAndPreviewBackup(archiveUri, "StrongPass#123").getOrThrow()
        val payload = preview.payload
        assertNotNull(payload)
        assertEquals(1, payload!!.playlists.size)
        assertEquals("Weekend", payload.playlists.first().name)
        assertEquals(1, payload.pickedBookmarks.size)
        assertFalse(payload.preferences.confirmBeforeSharingFiles)
        assertFalse(String(archiveFile.readBytes(), Charsets.UTF_8).contains("vault_secret.mp4"))

        // Mutate database & preferences, then restore transactionally with safety snapshot
        db.openHelper.writableDatabase.execSQL("DELETE FROM playback_history")
        db.openHelper.writableDatabase.execSQL("DELETE FROM playlists")
        db.playlistDao().createPlaylist(PlaylistEntity(name = "Temporary Overwrite", createdAt = 9_999L))
        prefs.updatePrivacyFlags(confirmBeforeSharingFiles = true)

        val restored = backupMgr.restoreBackup(archiveUri, "StrongPass#123", createPreRestoreSnapshot = true).getOrThrow()
        assertEquals("Weekend", restored.playlists.first().name)

        val restoredPlaylists = db.playlistDao().getPlaylistsWithCount().first()
        assertEquals(1, restoredPlaylists.size)
        assertEquals("Weekend", restoredPlaylists.first().name)
        assertEquals(1, db.playbackHistoryDao().getRecentHistory(10).first().size)
        assertFalse(prefs.preferencesFlow.first().privacy.confirmBeforeSharingFiles)

        // Vault and PIN remain untouched by standard restore
        assertEquals(1, db.privateMediaDao().getAllPrivateMediaList().size)
        assertTrue(vault.verifyPin("2468"))

        // Pre-restore safety snapshot recorded in backup_records
        val allRecords = backupMgr.backupRecordsFlow.first()
        assertTrue(allRecords.any { it.destinationLabel == "Pre-Restore Safety Snapshot" })

        // Standard .pdbak archive must be rejected if passed to Portable Vault restore
        assertTrue(backupMgr.restorePortableVaultBackup(archiveUri, "StrongPass#123").isFailure)

        // Restore default preference for UI tests
        prefs.updatePrivacyFlags(confirmBeforeSharingFiles = true)
        archiveFile.delete()
        allRecords.forEach { backupMgr.deleteBackupRecord(it) }
        db.close()
    }

    @Test
    fun `AppBackupManager exports and restores separate encrypted Portable Vault archive pdvaultbak`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db1 = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java).allowMainThreadQueries().build()
        val prefs1 = PreferencesRepository(context)
        val logger1 = ActivityLogger(db1.activityLogDao())
        val vault1 = PrivacyVaultManager(context, db1.privateMediaDao(), prefs1, testKeyProvider())
        val backupMgr1 = AppBackupManager(context, db1, prefs1, vault1, logger1)

        vault1.setupPin("1122", null)
        val secretPayload = ByteArray(40_000) { i -> ((i * 13 + 5) and 0xFF).toByte() }
        val vaultId1 = vault1.importStreamToVault(
            displayName = "private_export_clip.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO.name,
            durationMs = 5_000L,
            width = 1920,
            height = 1080,
            inputStream = ByteArrayInputStream(secretPayload)
        ).getOrThrow()

        val exportFile = File(context.cacheDir, "portable_test.pdvaultbak").apply { delete() }
        val exportUri = Uri.fromFile(exportFile)

        // Locked vault refuses export
        vault1.lockVault()
        assertTrue(backupMgr1.exportPortableVaultBackup(exportUri, "VaultPass#99").isFailure)

        // Unlocked vault exports cleanly
        assertTrue(vault1.verifyPin("1122"))
        val exportedCount = backupMgr1.exportPortableVaultBackup(exportUri, "VaultPass#99").getOrThrow()
        assertEquals(1, exportedCount)
        assertTrue(exportFile.exists())

        // Cross-type rejection: standard backup inspector rejects .pdvaultbak
        assertTrue(backupMgr1.verifyAndPreviewBackup(exportUri, "VaultPass#99").isFailure)

        vault1.deleteVaultItemPermanently(vaultId1)
        db1.close()

        // Import into a brand new database & fresh Keystore wrapping key
        val db2 = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java).allowMainThreadQueries().build()
        val logger2 = ActivityLogger(db2.activityLogDao())
        val vault2 = PrivacyVaultManager(context, db2.privateMediaDao(), prefs1, testKeyProvider())
        val backupMgr2 = AppBackupManager(context, db2, prefs1, vault2, logger2)
        vault2.setupPin("3344", null)

        val importedCount = backupMgr2.restorePortableVaultBackup(exportUri, "VaultPass#99").getOrThrow()
        assertEquals(1, importedCount)
        val restoredEntity = db2.privateMediaDao().getAllPrivateMediaList().single()
        assertEquals("private_export_clip.mp4", restoredEntity.originalDisplayName)

        val decryptedOut = ByteArrayOutputStream()
        vault2.decryptVaultItemToStream(restoredEntity, decryptedOut)
        assertArrayEquals(secretPayload, decryptedOut.toByteArray())

        vault2.deleteVaultItemPermanently(restoredEntity.id)
        exportFile.delete()
        db2.close()
    }

    @Test
    fun `Compose UI navigates Personal Files, Storage Manager, Backup & Restore, Privacy Center, and Diagnostics`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Open Personal Files from Home quick pill and navigate back
        composeRule.onNodeWithTag("quick_files").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("files_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("files_pick_photos_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("files_pick_docs_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("files_pick_folder_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("files_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Open Me tab -> Storage Manager -> Back
        composeRule.onNodeWithTag("nav_me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("me_storage_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("storage_manager_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("storage_clear_cache_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("storage_back_button").performClick()
        composeRule.waitForIdle()

        // Open Backup & Restore -> Back
        composeRule.onNodeWithTag("me_backup_chip").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_restore_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_create_local_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_back_button").performClick()
        composeRule.waitForIdle()

        // Open Settings -> Privacy & Storage -> Privacy & Permissions Center (verifying Drive/Photos opt-out disclosure) -> Activity Diagnostics
        composeRule.onNodeWithTag("settings_search_input").performTextInput("Privacy")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_category_privacy").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_privacy_center_row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("privacy_center_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Google Drive & Google Photos: Disabled (Opted Out)").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("privacy_open_logs_btn"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("privacy_confirm_share_toggle").assertIsDisplayed()

        composeRule.onNodeWithTag("privacy_open_logs_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity_diagnostics_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("logs_prune_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("logs_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("privacy_center_screen").assertIsDisplayed()
    }

    @Test
    fun `AppBackupManager rejects corrupt salt-iv sizes and out-of-range PBKDF2 iteration headers`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java).allowMainThreadQueries().build()
        val prefs = PreferencesRepository(context)
        val logger = ActivityLogger(db.activityLogDao())
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, testKeyProvider())
        val backupMgr = AppBackupManager(context, db, prefs, vault, logger)

        // Malformed header with tiny iteration count (CPU downgrade / invalid KDF PoC)
        val lowIterBackup = File(context.cacheDir, "poc_low_iter.pdbak").apply {
            writeText(
                "PDBK_V1\n" +
                    """{"formatVersion":1,"iterations":5,"saltHex":"00112233445566778899aabbccddeeff","ivHex":"00112233445566778899aabb","payloadSha256":"00","createdAtMs":1,"appVersion":"1.0","includesVault":false,"itemCountSummary":"0"}""" +
                    "\nAAAA"
            )
        }
        assertTrue(backupMgr.verifyAndPreviewBackup(Uri.fromFile(lowIterBackup), "StrongPass#123").isFailure)
        lowIterBackup.delete()

        // Malformed header with truncated IV length
        val badIvBackup = File(context.cacheDir, "poc_bad_iv.pdbak").apply {
            writeText(
                "PDBK_V1\n" +
                    """{"formatVersion":1,"iterations":10000,"saltHex":"00112233445566778899aabbccddeeff","ivHex":"0011","payloadSha256":"00","createdAtMs":1,"appVersion":"1.0","includesVault":false,"itemCountSummary":"0"}""" +
                    "\nAAAA"
            )
        }
        assertTrue(backupMgr.verifyAndPreviewBackup(Uri.fromFile(badIvBackup), "StrongPass#123").isFailure)
        badIvBackup.delete()

        db.close()
    }
}
