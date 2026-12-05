package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.media3.datasource.DataSpec
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PrivateMediaEntity
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.vault.PinVerificationResult
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultCrypto
import com.example.data.local.vault.VaultCrypto.toHex
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.data.local.vault.VaultKeyInvalidatedException
import com.example.data.local.vault.VaultKeyProvider
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.playback.PlaybackController
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherSpi
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultSecurityHardeningTest {

    private fun generateAes256Key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun testKeyProvider(
        ctrKey: SecretKey = generateAes256Key(),
        gcmKey: SecretKey = generateAes256Key(),
        masterWrapKey: SecretKey = generateAes256Key(),
        invalidatedWrapKey: Boolean = false
    ): VaultKeyProvider = object : VaultKeyProvider {
        override fun getOrCreateMasterKey(): SecretKey = ctrKey
        override fun getOrCreateGcmMasterKey(): SecretKey = gcmKey
        override fun getOrCreateVaultMasterWrapKey(): SecretKey {
            if (invalidatedWrapKey) {
                throw VaultKeyInvalidatedException(
                    "Master wrap key permanently invalidated",
                    KeyPermanentlyInvalidatedException("Biometric enrollment changed")
                )
            }
            return masterWrapKey
        }
    }

    @Test
    fun `V3 DEK wrapping uses randomized IVs and authenticates fileUuid binding`() {
        val masterWrapKey = generateAes256Key()
        val dek1Bytes = VaultCrypto.generatePerFileDekBytes()
        val dek2Bytes = VaultCrypto.generatePerFileDekBytes()
        assertFalse(dek1Bytes.contentEquals(dek2Bytes))

        val uuidA = UUID.randomUUID().toString()
        val uuidB = UUID.randomUUID().toString()

        val wrapA1 = VaultCrypto.wrapFileDek(masterWrapKey, dek1Bytes, uuidA)
        val wrapA2 = VaultCrypto.wrapFileDek(masterWrapKey, dek1Bytes, uuidA)
        val wrapB = VaultCrypto.wrapFileDek(masterWrapKey, dek2Bytes, uuidB)

        assertEquals(12, wrapA1.wrapIvBytes.size)
        assertFalse(
            "Keystore wrap must generate a fresh random IV per wrap",
            wrapA1.wrapIvBytes.contentEquals(wrapA2.wrapIvBytes)
        )

        val unwrappedA = VaultCrypto.unwrapFileDek(masterWrapKey, wrapA1.wrappedKeyBytes, wrapA1.wrapIvBytes, uuidA)
        assertArrayEquals(dek1Bytes, unwrappedA.encoded)

        // Swapping fileUuid must fail GCM authentication on DEK unwrap
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.unwrapFileDek(masterWrapKey, wrapA1.wrappedKeyBytes, wrapA1.wrapIvBytes, uuidB)
        }
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.unwrapFileDek(masterWrapKey, wrapB.wrappedKeyBytes, wrapB.wrapIvBytes, uuidA)
        }
    }

    @Test
    fun `V3 chunk encryption detects chunk swapping, truncation, final-flag spoofing, and fileUuid swap`() {
        val dekA = SecretKeySpec(VaultCrypto.generatePerFileDekBytes(), "AES")
        val dekB = SecretKeySpec(VaultCrypto.generatePerFileDekBytes(), "AES")
        val uuidA = UUID.randomUUID().toString()
        val uuidB = UUID.randomUUID().toString()
        val noncePrefix = VaultCrypto.generateGcmNoncePrefix()

        val pt0 = ByteArray(1024) { (it and 0xFF).toByte() }
        val pt1 = ByteArray(512) { ((it + 77) and 0xFF).toByte() }

        val ct0 = VaultCrypto.encryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 0L, plaintext = pt0, isFinalChunk = false)
        val ct1 = VaultCrypto.encryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 1L, plaintext = pt1, isFinalChunk = true)

        // Valid decrypt succeeds
        assertArrayEquals(pt0, VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, 0L, ct0, isFinalChunk = false))
        assertArrayEquals(pt1, VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, 1L, ct1, isFinalChunk = true))

        // Chunk reordering (swapping chunk 0 ciphertext into chunkIndex 1) fails AAD/nonce auth
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 1L, ciphertextWithTag = ct0, isFinalChunk = false)
        }

        // Spoofing isFinalChunk on chunk 0 or stripping final chunk protection fails AAD auth
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 0L, ciphertextWithTag = ct0, isFinalChunk = true)
        }
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 1L, ciphertextWithTag = ct1, isFinalChunk = false)
        }

        // Cross-file DEK or fileUuid substitution fails auth
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekA, uuidB, noncePrefix, chunkIndex = 0L, ciphertextWithTag = ct0, isFinalChunk = false)
        }
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekB, uuidA, noncePrefix, chunkIndex = 0L, ciphertextWithTag = ct0, isFinalChunk = false)
        }

        // Truncation fails
        val truncated = ct1.copyOf(ct1.size - 1)
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptGcmChunkV3(dekA, uuidA, noncePrefix, chunkIndex = 1L, ciphertextWithTag = truncated, isFinalChunk = true)
        }
    }

    @Test
    fun `PIN storage uses PBKDF2 210k format and persists exponential lockout across instances`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val vault1 = PrivacyVaultManager(context, db.privateMediaDao(), prefs, testKeyProvider())

        vault1.setupPin("2580", "amber mountain")
        val creds = prefs.getPinCredentials()!!
        assertTrue(creds.first.startsWith("pbkdf2_sha256$210000$"))
        assertFalse(creds.first.contains("2580"))
        assertNotEquals("2580", creds.first)

        vault1.lockVault()
        // 4 invalid attempts -> Invalid(1..4)
        for (attempt in 1..4) {
            val res = vault1.verifyPinDetailed("0000")
            assertTrue(res is PinVerificationResult.Invalid)
            assertEquals(attempt, (res as PinVerificationResult.Invalid).failedAttempts)
        }

        // 5th invalid attempt -> LockedOut(30s, 5)
        val fifth = vault1.verifyPinDetailed("0000")
        assertTrue(fifth is PinVerificationResult.LockedOut)
        assertEquals(30L, (fifth as PinVerificationResult.LockedOut).remainingSeconds)

        // New PrivacyVaultManager reading persisted DataStore remains locked out even for valid PIN
        val vault2 = PrivacyVaultManager(context, db.privateMediaDao(), prefs, testKeyProvider())
        val whileLocked = vault2.verifyPinDetailed("2580")
        assertTrue(whileLocked is PinVerificationResult.LockedOut)

        // Clear lockout timestamp for expiration simulation, then valid PIN resets failure counter
        prefs.updatePinLockoutState(5, System.currentTimeMillis() - 1000L)
        val recovered = vault2.verifyPinDetailed("2580")
        assertEquals(PinVerificationResult.Success, recovered)
        assertEquals(0 to 0L, prefs.getPinLockoutState())

        db.close()
    }

    @Test
    fun `Mid-stream vault lock aborts active VaultEncryptedDataSource reads and invalidated key throws IOException`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val keyProvider = testKeyProvider()
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
        vault.setupPin("1357", null)

        val payload = ByteArray(280_000) { i -> ((i * 19 + 3) and 0xFF).toByte() }
        val srcFile = File(context.cacheDir, "midstream_lock_src.mp4").apply { writeBytes(payload) }
        val item = MediaItemModel(
            id = 55L,
            uri = Uri.fromFile(srcFile),
            title = "midstream_lock_src",
            displayName = "midstream_lock_src.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Cache",
            folderPath = srcFile.parent.orEmpty(),
            absolutePath = srcFile.absolutePath,
            durationMs = 4000L,
            sizeBytes = payload.size.toLong(),
            dateAddedSec = 50L,
            mimeType = "video/mp4"
        )

        val id = vault.moveToVault(item).getOrThrow()
        val vaultUri = VaultEncryptedDataSource.buildVaultUri(id)

        val ds = VaultEncryptedDataSource(vault.vaultDir, db.privateMediaDao(), keyProvider) {
            vault.isVaultUnlocked.value
        }
        ds.open(DataSpec(vaultUri))
        val firstBuf = ByteArray(1024)
        assertEquals(1024, ds.read(firstBuf, 0, firstBuf.size))

        // Lock vault while stream is active -> immediate IOException on next read
        vault.lockVault()
        assertThrows(IOException::class.java) {
            ds.read(firstBuf, 0, firstBuf.size)
        }
        ds.close()

        // Simulate KeyPermanentlyInvalidatedException when opening V3 item
        vault.verifyPin("1357")
        val invalidatedDs = VaultEncryptedDataSource(
            vault.vaultDir,
            db.privateMediaDao(),
            testKeyProvider(invalidatedWrapKey = true)
        ) { vault.isVaultUnlocked.value }
        val openErr = assertThrows(IOException::class.java) {
            invalidatedDs.open(DataSpec(vaultUri))
        }
        assertTrue(openErr.cause is VaultKeyInvalidatedException)
        invalidatedDs.close()

        vault.deleteVaultItemPermanently(id)
        srcFile.delete()
        db.close()
    }

    @Test
    fun `V2 to V3 migration upgrades cleanly, cleans orphaned tmp files, and MIGRATION_2_3 preserves columns`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_2_3_test.db").apply { delete() }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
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
                            ivHex TEXT NOT NULL,
                            encryptionScheme TEXT NOT NULL,
                            chunkSizeBytes INTEGER NOT NULL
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
                durationMs, sizeBytes, width, height, addedAt, ivHex, encryptionScheme, chunkSizeBytes
            ) VALUES (
                'v2_clip.mp4', 'video/mp4', 'pv_v2.enc', 'VIDEO',
                1000, 2048, 1280, 720, 123456, '0011223344556677', 'AES_GCM_CHUNKED_V2', 262144
            )
            """.trimIndent()
        )
        PdPlayerDatabase.MIGRATION_2_3.migrate(sqliteDb)
        sqliteDb.query("SELECT fileUuid, wrappedKeyHex, wrapIvHex FROM private_media WHERE originalDisplayName = 'v2_clip.mp4'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(0))
            assertEquals("", cursor.getString(1))
            assertEquals("", cursor.getString(2))
        }
        helper.close()
        dbFile.delete()

        // Full V2 -> V3 live vault migration + orphan cleanup
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val gcmKey = generateAes256Key()
        val wrapKey = generateAes256Key()
        val keyProvider = testKeyProvider(gcmKey = gcmKey, masterWrapKey = wrapKey)
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
        vault.setupPin("9876", null)

        // Create orphan tmp file
        val orphan = File(vault.vaultDir, "pv_orphan.enc.tmp").apply { writeText("stale") }

        val plaintext = ByteArray(100_000) { i -> ((i * 7 + 1) and 0xFF).toByte() }
        val v2Prefix = VaultCrypto.generateGcmNoncePrefix()
        val v2File = File(vault.vaultDir, "legacy_v2.enc")
        v2File.writeBytes(
            VaultCrypto.encryptGcmChunk(
                key = gcmKey,
                noncePrefix = v2Prefix,
                chunkIndex = 0L,
                plaintext = plaintext,
                isFinalChunk = true
            )
        )
        val v2Id = db.privateMediaDao().insertPrivateMedia(
            PrivateMediaEntity(
                originalDisplayName = "legacy_v2_clip.mp4",
                originalMimeType = "video/mp4",
                vaultFileName = v2File.name,
                mediaType = MediaType.VIDEO.name,
                durationMs = 3000L,
                sizeBytes = plaintext.size.toLong(),
                width = 1920,
                height = 1080,
                addedAt = 2000L,
                ivHex = v2Prefix.toHex(),
                encryptionScheme = VaultCrypto.SCHEME_GCM_CHUNKED_V2,
                chunkSizeBytes = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
            )
        )

        val migratedCount = vault.migrateLegacyVaultFiles()
        assertEquals(1, migratedCount)
        assertFalse("Orphan tmp file must be cleaned up", orphan.exists())
        assertFalse("Old V2 file must be removed after V3 commit", v2File.exists())

        val upgraded = db.privateMediaDao().getPrivateMediaById(v2Id)!!
        assertEquals(VaultCrypto.SCHEME_GCM_DEK_V3, upgraded.encryptionScheme)
        assertTrue(upgraded.fileUuid.isNotBlank())
        assertTrue(upgraded.wrappedKeyHex.isNotBlank())
        assertTrue(upgraded.wrapIvHex.isNotBlank())

        val ds = VaultEncryptedDataSource(vault.vaultDir, db.privateMediaDao(), keyProvider) { true }
        ds.open(DataSpec(VaultEncryptedDataSource.buildVaultUri(v2Id)))
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = ds.read(buf, 0, buf.size)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        ds.close()
        assertArrayEquals(plaintext, out.toByteArray())

        vault.deleteVaultItemPermanently(v2Id)
        db.close()
    }

    @Test
    fun `Biometric CryptoObject verification unlocks on valid cipher and resets key on KeyPermanentlyInvalidatedException`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        var resetCalled = false
        val bioKeyProvider = object : VaultKeyProvider {
            private val k1 = generateAes256Key()
            private val k2 = generateAes256Key()
            private val k3 = generateAes256Key()
            override fun getOrCreateMasterKey(): SecretKey = k1
            override fun getOrCreateGcmMasterKey(): SecretKey = k2
            override fun getOrCreateVaultMasterWrapKey(): SecretKey = k3
            override fun resetBiometricAuthKey() {
                resetCalled = true
            }
        }
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, bioKeyProvider)
        vault.setupPin("1234", null)
        vault.lockVault()

        // Null cipher fails closed
        assertFalse(vault.verifyBiometricCryptoAndUnlock(null))
        assertFalse(vault.isVaultUnlocked.value)

        // Cipher throwing KeyPermanentlyInvalidatedException triggers resetBiometricAuthKey() and remains locked
        val invalidCipher = object : Cipher(
            object : CipherSpi() {
                override fun engineSetMode(mode: String?) = Unit
                override fun engineSetPadding(padding: String?) = Unit
                override fun engineGetBlockSize(): Int = 16
                override fun engineGetOutputSize(inputLen: Int): Int = 32
                override fun engineGetIV(): ByteArray = ByteArray(12)
                override fun engineGetParameters() = null
                override fun engineInit(opmode: Int, key: java.security.Key?, random: java.security.SecureRandom?) = Unit
                override fun engineInit(opmode: Int, key: java.security.Key?, params: java.security.spec.AlgorithmParameterSpec?, random: java.security.SecureRandom?) = Unit
                override fun engineInit(opmode: Int, key: java.security.Key?, params: java.security.AlgorithmParameters?, random: java.security.SecureRandom?) = Unit
                override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray = ByteArray(0)
                override fun engineUpdate(input: ByteArray?, inputOffset: Int, inputLen: Int, output: ByteArray?, outputOffset: Int): Int = 0
                override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int): ByteArray {
                    throw KeyPermanentlyInvalidatedException("Biometric enrollment invalidated")
                }
                override fun engineDoFinal(input: ByteArray?, inputOffset: Int, inputLen: Int, output: ByteArray?, outputOffset: Int): Int = 0
            },
                null,
                "AES/GCM/NoPadding"
            ) {}.apply {
                init(Cipher.ENCRYPT_MODE, generateAes256Key())
            }
            assertFalse(vault.verifyBiometricCryptoAndUnlock(invalidCipher))
            assertTrue(resetCalled)
            assertFalse(vault.isVaultUnlocked.value)

        // Valid AES cipher succeeds
        val bioKey = generateAes256Key()
        val validCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, bioKey)
        }
        assertTrue(vault.verifyBiometricCryptoAndUnlock(validCipher))
        assertTrue(vault.isVaultUnlocked.value)
        assertTrue(vault.isAppUnlocked.value)

        db.close()
    }

    @Test
    fun `Truncated V3 vault file rejects DataSource open with IOException`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = PreferencesRepository(context)
        val keyProvider = testKeyProvider()
        val vault = PrivacyVaultManager(context, db.privateMediaDao(), prefs, keyProvider)
        vault.setupPin("4444", null)

        val payload = ByteArray(1024) { 0x42 }
        val srcFile = File(context.cacheDir, "trunc_v3_src.mp4").apply { writeBytes(payload) }
        val item = MediaItemModel(
            id = 88L,
            uri = Uri.fromFile(srcFile),
            title = "trunc_v3_src",
            displayName = "trunc_v3_src.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Cache",
            folderPath = srcFile.parent.orEmpty(),
            absolutePath = srcFile.absolutePath,
            durationMs = 1000L,
            sizeBytes = payload.size.toLong(),
            dateAddedSec = 10L,
            mimeType = "video/mp4"
        )
        val id = vault.moveToVault(item).getOrThrow()
        val entity = db.privateMediaDao().getPrivateMediaById(id)!!
        // Truncate ciphertext down to <= 16 bytes (incomplete GCM tag)
        File(vault.vaultDir, entity.vaultFileName).writeBytes(ByteArray(12) { 0x01 })

        val ds = VaultEncryptedDataSource(vault.vaultDir, db.privateMediaDao(), keyProvider) { true }
        assertThrows(IOException::class.java) {
            ds.open(DataSpec(VaultEncryptedDataSource.buildVaultUri(id)))
        }
        ds.close()

        vault.deleteVaultItemPermanently(id)
        srcFile.delete()
        db.close()
    }

    @Test
    fun `PlaybackController stops and clears active private vault item when vault locks`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val container = AppContainer(app)
        val controller = PlaybackController(app, container)

        val privateItem = MediaItemModel(
            id = -9L,
            uri = VaultEncryptedDataSource.buildVaultUri(9L),
            title = "Hidden Clip",
            displayName = "hidden.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Private Vault",
            folderPath = "",
            absolutePath = null,
            durationMs = 5000L,
            sizeBytes = 1024L,
            dateAddedSec = 1L,
            isPrivate = true,
            vaultEntityId = 9L
        )
        val player = controller.coreController.ensurePlayer()
        controller.coreController.playMedia(
            com.pdplayer.core.PdMediaItem(
                uri = privateItem.uri,
                title = privateItem.title,
                displayName = privateItem.displayName
            )
        )
        repeat(15) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (controller.coreController.state.value.currentItem != null) return@repeat
            Thread.sleep(20)
        }
        assertTrue(controller.stopAndClearPrivatePlayback())
        assertNull(controller.coreController.state.value.currentItem)
        assertFalse(controller.coreController.state.value.isPlaying)
        assertEquals(0, player.mediaItemCount)

        // Non-private media is NOT stopped/cleared by stopAndClearPrivatePlayback()
        val publicItem = privateItem.copy(
            id = 10L,
            uri = Uri.parse("file:///sdcard/Movies/public.mp4"),
            isPrivate = false,
            vaultEntityId = null
        )
        controller.coreController.playMedia(
            com.pdplayer.core.PdMediaItem(
                uri = publicItem.uri,
                title = publicItem.title,
                displayName = publicItem.displayName
            )
        )
        repeat(10) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (controller.coreController.state.value.currentItem != null) return@repeat
            Thread.sleep(20)
        }
        assertFalse(controller.stopAndClearPrivatePlayback())
        assertEquals(publicItem.uri, controller.coreController.state.value.currentItem?.uri)

        controller.release()
    }
}
