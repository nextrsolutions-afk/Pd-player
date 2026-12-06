package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityManifestAndXmlTest {

    private fun readXmlTextAndAttributes(context: Context, xmlResId: Int): String {
        val sb = StringBuilder()
        context.resources.getXml(xmlResId).use { parser ->
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    sb.append('<').append(parser.name)
                    for (i in 0 until parser.attributeCount) {
                        sb.append(' ')
                            .append(parser.getAttributeName(i))
                            .append('=')
                            .append(parser.getAttributeValue(i))
                    }
                    sb.append(">\n")
                } else if (event == XmlPullParser.TEXT) {
                    sb.append(parser.text)
                }
                event = parser.next()
            }
        }
        return sb.toString()
    }

    @Test
    fun `AndroidManifest disables backup, hides PdPlaybackService and FileProvider from external export`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS
        )

        val appInfo = pkgInfo.applicationInfo!!
        assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)

        val playbackService = pkgInfo.services?.firstOrNull { it.name.endsWith("PdPlaybackService") }
        assertTrue("PdPlaybackService must be registered", playbackService != null)
        assertFalse("PdPlaybackService must not be exported", playbackService!!.exported)

        val fileProvider = pkgInfo.providers?.firstOrNull { it.name == "androidx.core.content.FileProvider" }
        assertTrue("FileProvider must be registered", fileProvider != null)
        assertFalse("FileProvider must not be exported", fileProvider!!.exported)
        assertTrue(fileProvider.grantUriPermissions)

        val featInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_CONFIGURATIONS)
        val touchscreenFeature = featInfo.reqFeatures?.firstOrNull { it.name == PackageManager.FEATURE_TOUCHSCREEN }
        assertTrue("Manifest should explicitly declare optional touchscreen for ChromeOS", touchscreenFeature != null)
        assertEquals(0, touchscreenFeature!!.flags and FeatureInfo.FLAG_REQUIRED)
    }

    @Test
    fun `Backup, FileProvider, and NetworkSecurityConfig XML exclude vault and enforce HTTPS by default`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val backupXml = readXmlTextAndAttributes(context, R.xml.backup_rules)
        assertTrue(backupXml.contains("private_vault"))
        assertTrue(backupXml.contains("recently_deleted"))
        assertTrue(backupXml.contains("datastore"))
        assertTrue(backupXml.contains("pd_player_local.db"))

        val dataExtractionXml = readXmlTextAndAttributes(context, R.xml.data_extraction_rules)
        assertTrue(dataExtractionXml.contains("cloud-backup"))
        assertTrue(dataExtractionXml.contains("device-transfer"))
        assertTrue(dataExtractionXml.contains("private_vault"))
        assertTrue(dataExtractionXml.contains("datastore"))

        val filePathsXml = readXmlTextAndAttributes(context, R.xml.file_paths)
        assertTrue(filePathsXml.contains("shared_media/"))
        assertFalse(filePathsXml.contains("private_vault"))
        assertFalse("Must not expose root-path", filePathsXml.contains("<root-path"))
        assertFalse("Must not expose unrestricted cache-path '.'", filePathsXml.contains("path=."))

        val netSecXml = readXmlTextAndAttributes(context, R.xml.network_security_config)
        assertTrue(netSecXml.contains("cleartextTrafficPermitted=false"))
        assertTrue(netSecXml.contains("localhost"))
        assertTrue(netSecXml.contains("127.0.0.1"))
    }

    @Test
    fun `FileOperationsManager refuses private vault sharing and stages file URIs inside shared_media cache`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val fileOps = FileOperationsManager(context, db.recentlyDeletedDao())

        val privItem = MediaItemModel(
            id = -1L,
            uri = VaultEncryptedDataSource.buildVaultUri(1L),
            title = "Secret",
            displayName = "secret.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Private Vault",
            folderPath = "",
            absolutePath = null,
            durationMs = 1000L,
            sizeBytes = 100L,
            dateAddedSec = 1L,
            mimeType = "video/mp4",
            isPrivate = true
        )
        assertThrows(IllegalArgumentException::class.java) {
            fileOps.buildShareIntent(privItem)
        }

        val src = File(context.cacheDir, "share_src_clip.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val pubItem = MediaItemModel(
            id = 10L,
            uri = Uri.fromFile(src),
            title = "Share Clip",
            displayName = "share_src_clip.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Cache",
            folderPath = src.parent.orEmpty(),
            absolutePath = src.absolutePath,
            durationMs = 1000L,
            sizeBytes = 4L,
            dateAddedSec = 1L,
            mimeType = "video/mp4",
            isPrivate = false
        )
        val intent = fileOps.buildShareIntent(pubItem)
        val sharedUri = androidx.core.content.IntentCompat.getParcelableExtra(
            intent,
            android.content.Intent.EXTRA_STREAM,
            Uri::class.java
        )!!
        assertEquals("${context.packageName}.fileprovider", sharedUri.authority)
        assertTrue(File(context.cacheDir, "shared_media/share_src_clip.mp4").exists())

        src.delete()
        File(context.cacheDir, "shared_media/share_src_clip.mp4").delete()

        // Verify traversal displayName is confined inside shared_media
        val travSrc = File(context.cacheDir, "trav_src.mp4").apply { writeBytes(byteArrayOf(5, 6)) }
        val travItem = pubItem.copy(uri = Uri.fromFile(travSrc), displayName = "../../..//evil..mp4", absolutePath = travSrc.absolutePath)
        val travIntent = fileOps.buildShareIntent(travItem)
        val travUri = androidx.core.content.IntentCompat.getParcelableExtra(
            travIntent,
            android.content.Intent.EXTRA_STREAM,
            Uri::class.java
        )!!
        assertFalse(travUri.toString().contains(".."))
        travSrc.delete()
        db.close()
    }
}
