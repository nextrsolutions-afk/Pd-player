package com.example

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PickedFileBookmarkEntity
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.PersonalFileManager
import com.example.domain.model.DecoderMode
import com.example.domain.model.FileOrigin
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PersonalFileCategory
import com.example.domain.model.PersonalFileItem
import com.example.ui.viewmodel.PdPlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackAndSecurityRegressionTest {

    @Test
    fun `External intent URI validator blocks pdvault, internal app directories, and sensitive FileProvider paths`() {
        val app = ApplicationProvider.getApplicationContext<PdPlayerApplication>()
        val vm = PdPlayerViewModel(app, SavedStateHandle())

        // Blocked URIs (PoC vectors)
        assertFalse(vm.isSafeExternalPlayableUri(Uri.parse("pdvault://item/42")))
        assertFalse(vm.isSafeExternalPlayableUri(Uri.fromFile(File(app.filesDir, "private_vault/secret.enc"))))
        assertFalse(vm.isSafeExternalPlayableUri(Uri.fromFile(File(app.cacheDir, "cached_secret.mp4"))))
        assertFalse(
            vm.isSafeExternalPlayableUri(
                Uri.parse("content://${app.packageName}.fileprovider/private_vault/item1.enc")
            )
        )
        assertFalse(
            vm.isSafeExternalPlayableUri(
                Uri.parse("content://${app.packageName}.fileprovider/backups/app.pdbak")
            )
        )

        // Allowed user media URIs
        assertTrue(vm.isSafeExternalPlayableUri(Uri.parse("content://media/external/video/media/99")))
        assertTrue(vm.isSafeExternalPlayableUri(Uri.parse("https://cdn.example.com/movie.mp4")))
    }

    @Test
    fun `ActivityLogger strips CR LF control characters to prevent forged log entries`() {
        val cleaned = ActivityLogger.sanitizeDetails("Opened clip.mp4\r\nFAKE_STATUS=SUCCESS token=abc123")
        assertFalse(cleaned.contains("\r"))
        assertFalse(cleaned.contains("\n"))
        assertFalse(cleaned.contains("abc123"))
        assertTrue(cleaned.contains("[REDACTED]"))
    }

    @Test
    fun `Share intent staging confines filenames inside shared_media and blocks private vault items`() {
        val app = ApplicationProvider.getApplicationContext<PdPlayerApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, PdPlayerDatabase::class.java).allowMainThreadQueries().build()
        val logger = ActivityLogger(db.activityLogDao())
        val fileOps = FileOperationsManager(app, db.recentlyDeletedDao())
        val personalMgr = PersonalFileManager(app, db.pickedFileBookmarkDao(), fileOps, logger)

        val privateItem = MediaItemModel(
            id = -1L,
            uri = Uri.parse("pdvault://item/7"),
            title = "Secret",
            displayName = "secret.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Vault",
            folderPath = "",
            absolutePath = null,
            durationMs = 1000L,
            sizeBytes = 100L,
            dateAddedSec = 1L,
            isPrivate = true
        )
        assertThrows(IllegalArgumentException::class.java) {
            fileOps.buildShareIntent(privateItem)
        }

        assertFalse(FileOperationsManager.sanitizeShareFileName("../../..//evil..mp4").contains(".."))
        assertEquals("media_item", FileOperationsManager.sanitizeShareFileName("..."))

        val contentSharedItem = PersonalFileItem(
            uri = Uri.parse("content://media/external/video/media/77"),
            displayName = "../../..//evil..mp4",
            title = "Evil",
            mimeType = "video/mp4",
            category = PersonalFileCategory.VIDEOS,
            origin = FileOrigin.SAF_DOCUMENT,
            sizeBytes = 1024L,
            lastModifiedMs = 1L,
            folderName = "Test",
            folderPath = ""
        )
        val intent = personalMgr.buildShareIntent(contentSharedItem)
        val sharedUri = androidx.core.content.IntentCompat.getParcelableExtra(
            intent,
            Intent.EXTRA_STREAM,
            Uri::class.java
        )
        assertEquals(contentSharedItem.uri, sharedUri)

        db.close()
    }

    @Test
    fun `PdPlayerViewModel removes Photo Picker bookmarks safely and preserves explicit decoder override`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<PdPlayerApplication>()
        val vm = PdPlayerViewModel(app, SavedStateHandle())
        val db = app.container.database
        val bookmarkUri = "content://media/picker/0/photo/9991"
        db.pickedFileBookmarkDao().upsertBookmark(
            PickedFileBookmarkEntity(
                uri = bookmarkUri,
                displayName = "holiday_shot.jpg",
                mimeType = "image/jpeg",
                category = PersonalFileCategory.PHOTOS.name,
                sizeBytes = 2048L,
                lastModifiedMs = 1000L,
                addedAtMs = 1000L,
                origin = FileOrigin.PHOTO_PICKER.name
            )
        )

        val photoItem = PersonalFileItem(
            uri = Uri.parse(bookmarkUri),
            displayName = "holiday_shot.jpg",
            title = "holiday_shot",
            mimeType = "image/jpeg",
            category = PersonalFileCategory.PHOTOS,
            origin = FileOrigin.PHOTO_PICKER,
            sizeBytes = 2048L,
            lastModifiedMs = 1000L,
            folderName = "Photos",
            folderPath = ""
        )

        vm.deletePersonalFile(photoItem)
        repeat(20) {
            ShadowLooper.idleMainLooper()
            if (db.pickedFileBookmarkDao().getAllBookmarks().none { it.uri == bookmarkUri }) return@repeat
            delay(25)
        }
        assertTrue(db.pickedFileBookmarkDao().getAllBookmarks().none { it.uri == bookmarkUri })

        // Explicit decoder override must remain active on AppContainer
        vm.updatePlaybackPrefs(decoderMode = DecoderMode.SOFTWARE)
        repeat(20) {
            ShadowLooper.idleMainLooper()
            if (app.container.hasExplicitDecoderOverride) return@repeat
            delay(25)
        }
        assertTrue(app.container.hasExplicitDecoderOverride)
        assertEquals(DecoderMode.SOFTWARE, app.container.activeDecoderMode)
    }
}
