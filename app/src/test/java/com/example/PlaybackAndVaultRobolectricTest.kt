package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.datasource.DataSpec
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PrivateMediaEntity
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultCrypto
import com.example.data.local.vault.VaultCrypto.toHex
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.data.local.vault.VaultKeyProvider
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.playback.BalanceAndBoostAudioProcessor
import com.example.playback.PlaybackController
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackAndVaultRobolectricTest {

    private fun testKeyProvider(
        ctrKey: SecretKey,
        gcmKey: SecretKey,
        masterWrapKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    ): VaultKeyProvider =
        object : VaultKeyProvider {
            override fun getOrCreateMasterKey(): SecretKey = ctrKey
            override fun getOrCreateGcmMasterKey(): SecretKey = gcmKey
            override fun getOrCreateVaultMasterWrapKey(): SecretKey = masterWrapKey
        }

    @Test
    fun `BalanceAndBoostAudioProcessor applies mono balance and distortion-protected boost`() {
        val processor = BalanceAndBoostAudioProcessor()
        processor.configure(AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
        processor.flush(androidx.media3.common.audio.AudioProcessor.StreamMetadata.DEFAULT)

        processor.updateConfig(
            AudioFxConfig(
                monoAudioEnabled = true,
                volumeBoostPercent = 100,
                leftRightBalance = -1.0f // Full left
            )
        )

        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        input.putShort(10000).putShort(0)
        input.putShort(20000).putShort(20000)
        input.flip()

        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.nativeOrder())
        val l1 = out.short
        val r1 = out.short
        assertTrue(l1 > 10000)
        assertEquals(0.toShort(), r1)
    }

    @Test
    fun `PrivacyVaultManager PIN setup verify and recovery reset keep vault and app locked`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val ctrKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val gcmKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = PrivacyVaultManager(
            context = context,
            privateMediaDao = db.privateMediaDao(),
            preferencesRepository = prefs,
            keyProvider = testKeyProvider(ctrKey, gcmKey)
        )

        vault.setupPin("4321", "silver river")
        assertTrue(vault.isVaultUnlocked.value)
        assertTrue(vault.isAppUnlocked.value)

        vault.lockVault()
        assertFalse(vault.isVaultUnlocked.value)

        assertFalse(vault.verifyPin("9999"))
        assertTrue(vault.verifyPin("4321"))

        vault.lockVault()
        assertFalse(vault.resetPinWithRecoveryPhrase("wrong phrase", "8765"))
        assertTrue(vault.resetPinWithRecoveryPhrase("Silver River", "8765"))
        assertFalse(vault.isVaultUnlocked.value)
        assertFalse(vault.isAppUnlocked.value)
        assertFalse(vault.verifyPin("4321"))
        assertTrue(vault.verifyPin("8765"))

        db.close()
    }

    @Test
    fun `PrivacyVaultManager encrypts V2 GCM chunked and VaultEncryptedDataSource supports cross-chunk seek and tamper detection`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val prefs = PreferencesRepository(context)
            val ctrKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val gcmKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val keyProvider = testKeyProvider(ctrKey, gcmKey)
            val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
            vault.setupPin("1122", null)

            // 300 KB payload spans 2 GCM chunks (256 KiB + 37,856 bytes)
            val payload = ByteArray(300_000) { i -> ((i * 29 + 5) and 0xFF).toByte() }
            val srcFile = File(context.cacheDir, "vault_src_sample.mp4").apply { writeBytes(payload) }
            val item = MediaItemModel(
                id = 101L,
                uri = Uri.fromFile(srcFile),
                title = "vault_src_sample",
                displayName = "vault_src_sample.mp4",
                mediaType = MediaType.VIDEO,
                folderName = "Movies",
                folderPath = srcFile.parent ?: "",
                absolutePath = srcFile.absolutePath,
                durationMs = 5000L,
                sizeBytes = payload.size.toLong(),
                dateAddedSec = 100L,
                mimeType = "video/mp4"
            )

            val insertedId = vault.moveToVault(item).getOrThrow()
            val entity = db.privateMediaDao().getPrivateMediaById(insertedId)!!
            assertEquals(VaultCrypto.SCHEME_GCM_DEK_V3, entity.encryptionScheme)
            assertTrue(entity.fileUuid.isNotBlank())
            assertTrue(entity.wrappedKeyHex.isNotBlank())
            assertTrue(entity.wrapIvHex.isNotBlank())
            assertEquals(payload.size.toLong(), entity.sizeBytes)
            assertEquals(VaultCrypto.DEFAULT_GCM_CHUNK_SIZE, entity.chunkSizeBytes)

            val vaultUri = VaultEncryptedDataSource.buildVaultUri(insertedId)
            val factory = VaultEncryptedDataSource.Factory(
                vaultDir = vault.vaultDir,
                privateMediaDao = db.privateMediaDao(),
                keyProvider = keyProvider,
                isVaultUnlocked = { vault.isVaultUnlocked.value }
            )

            // Full sequential read
            val dsFull = factory.createDataSource()
            dsFull.open(DataSpec(vaultUri))
            val readOut = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = dsFull.read(buf, 0, buf.size)
                if (n <= 0) break
                readOut.write(buf, 0, n)
            }
            dsFull.close()
            assertArrayEquals(payload, readOut.toByteArray())

            // Cross-chunk boundary seek (starts 44 bytes before 262,144 chunk boundary, reads 200 bytes)
            val dsSeek = factory.createDataSource()
            val seekSpec = DataSpec.Builder()
                .setUri(vaultUri)
                .setPosition(262_100L)
                .setLength(200L)
                .build()
            dsSeek.open(seekSpec)
            val seekBuf = ByteArray(200)
            var totalRead = 0
            while (totalRead < 200) {
                val n = dsSeek.read(seekBuf, totalRead, 200 - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            dsSeek.close()
            assertEquals(200, totalRead)
            assertArrayEquals(payload.copyOfRange(262_100, 262_300), seekBuf)

            // Locked vault rejects DataSource access
            vault.lockVault()
            val dsLocked = factory.createDataSource()
            assertThrows(IOException::class.java) {
                dsLocked.open(DataSpec(vaultUri))
            }
            dsLocked.close()

            // Unlock and tamper encrypted file on disk -> GCM rejects read
            vault.verifyPin("1122")
            val encFile = File(vault.vaultDir, entity.vaultFileName)
            RandomAccessFile(encFile, "rw").use { raf ->
                raf.seek(128)
                val b = raf.readByte()
                raf.seek(128)
                raf.writeByte(b.toInt() xor 0xFF)
            }
            val dsTampered = factory.createDataSource()
            dsTampered.open(DataSpec(vaultUri))
            assertThrows(IOException::class.java) {
                dsTampered.read(ByteArray(1024), 0, 1024)
            }
            dsTampered.close()

            vault.deleteVaultItemPermanently(insertedId)
            srcFile.delete()
            db.close()
        }

    @Test
    fun `PrivacyVaultManager migrateLegacyCtrFiles upgrades V1 CTR to V2 GCM cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val ctrKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val gcmKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val keyProvider = testKeyProvider(ctrKey, gcmKey)
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
        vault.setupPin("2468", null)

        val plaintext = ByteArray(60_000) { i -> ((i * 13 + 9) and 0xFF).toByte() }
        val ctrIv = VaultCrypto.generateIvBytes()
        val legacyFileName = "legacy_v1_test.enc"
        val legacyFile = File(vault.vaultDir, legacyFileName)
        legacyFile.writeBytes(VaultCrypto.createEncryptCipher(ctrKey, ctrIv).doFinal(plaintext))

        val legacyId = db.privateMediaDao().insertPrivateMedia(
            PrivateMediaEntity(
                originalDisplayName = "legacy_clip.mp4",
                originalMimeType = "video/mp4",
                vaultFileName = legacyFileName,
                mediaType = MediaType.VIDEO.name,
                durationMs = 2000L,
                sizeBytes = plaintext.size.toLong(),
                width = 1280,
                height = 720,
                addedAt = 1000L,
                ivHex = ctrIv.toHex(),
                encryptionScheme = VaultCrypto.SCHEME_CTR_V1,
                chunkSizeBytes = 0
            )
        )

        val migratedCount = vault.migrateLegacyCtrFiles()
        assertEquals(1, migratedCount)
        assertFalse(legacyFile.exists())

        val upgraded = db.privateMediaDao().getPrivateMediaById(legacyId)!!
        assertEquals(VaultCrypto.SCHEME_GCM_DEK_V3, upgraded.encryptionScheme)
        assertTrue(upgraded.fileUuid.isNotBlank())
        assertTrue(upgraded.wrappedKeyHex.isNotBlank())
        assertTrue(upgraded.wrapIvHex.isNotBlank())
        assertEquals(plaintext.size.toLong(), upgraded.sizeBytes)

        val ds = VaultEncryptedDataSource(
            vaultDir = vault.vaultDir,
            privateMediaDao = db.privateMediaDao(),
            keyProvider = keyProvider,
            isVaultUnlocked = { vault.isVaultUnlocked.value }
        )
        ds.open(DataSpec(VaultEncryptedDataSource.buildVaultUri(legacyId)))
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        ds.close()
        assertArrayEquals(plaintext, out.toByteArray())

        vault.deleteVaultItemPermanently(legacyId)
        db.close()
    }

    @Test
    fun `PrivacyVaultManager suppressNextAppLockOnce prevents locking once for external pickers`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val ctrKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, testKeyProvider(ctrKey, ctrKey))
        vault.setupPin("5555", null)

        vault.onAppBackgrounded()
        vault.suppressNextAppLockOnce()
        vault.checkAppLockOnForeground(appLockEnabled = true, hasPin = true, timeoutSeconds = 0)
        assertTrue(vault.isAppUnlocked.value)

        // Second foreground check without suppression locks both app and vault
        vault.onAppBackgrounded()
        vault.checkAppLockOnForeground(appLockEnabled = true, hasPin = true, timeoutSeconds = 0)
        assertFalse(vault.isAppUnlocked.value)
        assertFalse(vault.isVaultUnlocked.value)

        db.close()
    }

    @Test
    fun `PlaybackController computes dynamic frame step from FPS and clears errors cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val controller = PlaybackController(app, AppContainer(app))

        assertEquals(17L, controller.computeFrameStepMs(60f))
        assertEquals(42L, controller.computeFrameStepMs(24f))
        assertEquals(33L, controller.computeFrameStepMs(0f))
        assertEquals(8L, controller.computeFrameStepMs(240f))

        controller.clearError()
        assertEquals(null, controller.uiState.value.errorMessage)
        controller.release()
    }
}
