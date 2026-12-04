package com.example.data.local.vault

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.example.data.local.db.PrivateMediaDao
import com.example.data.local.db.PrivateMediaEntity
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.vault.VaultCrypto.toHex
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import javax.crypto.CipherInputStream

class PrivacyVaultManager(
    private val context: Context,
    private val privateMediaDao: PrivateMediaDao,
    private val preferencesRepository: PreferencesRepository,
    val keyProvider: VaultKeyProvider = AndroidKeyStoreKeyProvider()
) {
    val vaultDir: File by lazy {
        File(context.filesDir, "private_vault").apply {
            if (!exists()) mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(true)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private var lastBackgroundTimestampMs: Long = 0L
    private var suppressNextAppLock: Boolean = false

    val privateMediaItems: Flow<List<MediaItemModel>> =
        privateMediaDao.getAllPrivateMedia().map { list ->
            list.map { entity ->
                MediaItemModel(
                    id = -entity.id,
                    uri = VaultEncryptedDataSource.buildVaultUri(entity.id),
                    title = entity.originalDisplayName.substringBeforeLast('.'),
                    displayName = entity.originalDisplayName,
                    mediaType = if (entity.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                    folderName = "Private Vault",
                    folderPath = vaultDir.absolutePath,
                    absolutePath = null, // Never expose internal encrypted filename to general UI
                    durationMs = entity.durationMs,
                    sizeBytes = entity.sizeBytes,
                    dateAddedSec = entity.addedAt / 1000L,
                    width = entity.width,
                    height = entity.height,
                    mimeType = entity.originalMimeType,
                    isPrivate = true,
                    vaultEntityId = entity.id
                )
            }
        }

    suspend fun setupPin(pin: String, recoveryPhrase: String?) = withContext(Dispatchers.IO) {
        val pinSalt = VaultCrypto.generateSaltHex()
        val pinHash = VaultCrypto.hashSecret(pin, pinSalt)
        val normalizedRecovery = recoveryPhrase?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val recSalt = normalizedRecovery?.let { VaultCrypto.generateSaltHex() }
        val recHash = if (normalizedRecovery != null && recSalt != null) {
            VaultCrypto.hashSecret(normalizedRecovery, recSalt)
        } else null

        preferencesRepository.savePinCredentials(pinHash, pinSalt, recHash, recSalt)
        _isVaultUnlocked.value = true
        _isAppUnlocked.value = true
    }

    suspend fun verifyPin(candidatePin: String): Boolean = withContext(Dispatchers.IO) {
        val creds = preferencesRepository.getPinCredentials() ?: return@withContext false
        val ok = VaultCrypto.verifySecret(candidatePin, creds.first, creds.second)
        if (ok) {
            _isVaultUnlocked.value = true
            _isAppUnlocked.value = true
        }
        ok
    }

    suspend fun resetPinWithRecoveryPhrase(recoveryPhrase: String, newPin: String): Boolean =
        withContext(Dispatchers.IO) {
            val recCreds = preferencesRepository.getRecoveryCredentials() ?: return@withContext false
            val normalized = recoveryPhrase.trim().lowercase()
            val verified = VaultCrypto.verifySecret(normalized, recCreds.first, recCreds.second)
            if (!verified) return@withContext false

            val newSalt = VaultCrypto.generateSaltHex()
            val newHash = VaultCrypto.hashSecret(newPin, newSalt)
            // Keep existing recovery credentials; require re-unlocking with new PIN for both vault & app.
            preferencesRepository.savePinCredentials(newHash, newSalt, null, null)
            _isVaultUnlocked.value = false
            _isAppUnlocked.value = false
            true
        }

    fun markBiometricSuccess() {
        _isVaultUnlocked.value = true
        _isAppUnlocked.value = true
    }

    fun lockVault() {
        _isVaultUnlocked.value = false
    }

    fun lockApp() {
        _isAppUnlocked.value = false
        _isVaultUnlocked.value = false
    }

    fun onAppBackgrounded() {
        lastBackgroundTimestampMs = System.currentTimeMillis()
    }

    fun suppressNextAppLockOnce() {
        suppressNextAppLock = true
    }

    fun checkAppLockOnForeground(appLockEnabled: Boolean, hasPin: Boolean, timeoutSeconds: Int) {
        if (!appLockEnabled || !hasPin) {
            suppressNextAppLock = false
            _isAppUnlocked.value = true
            return
        }
        if (suppressNextAppLock) {
            suppressNextAppLock = false
            _isAppUnlocked.value = true
            return
        }
        if (lastBackgroundTimestampMs == 0L) {
            _isAppUnlocked.value = false
            return
        }
        val elapsedSec = (System.currentTimeMillis() - lastBackgroundTimestampMs) / 1000L
        if (elapsedSec >= timeoutSeconds) {
            _isAppUnlocked.value = false
            _isVaultUnlocked.value = false
        }
    }

    /**
     * Encrypts [item] into app-private storage (`filesDir/private_vault/`) using
     * authenticated chunked AndroidKeyStore AES-256-GCM (256 KiB chunks with 128-bit tags).
     */
    suspend fun moveToVault(item: MediaItemModel): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val noncePrefix = VaultCrypto.generateGcmNoncePrefix()
            val key = keyProvider.getOrCreateGcmMasterKey()
            val chunkSize = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
            val vaultFileName = "pv_${UUID.randomUUID()}.enc"
            val destFile = File(vaultDir, vaultFileName)

            val input = context.contentResolver.openInputStream(item.uri)
                ?: throw IllegalStateException("Unable to read source media")

            val totalBytes = try {
                FileOutputStream(destFile).use { out ->
                    input.use { src ->
                        encryptStreamChunkedGcm(src, out, key, noncePrefix, chunkSize)
                    }
                }
            } catch (t: Throwable) {
                destFile.delete()
                throw t
            }

            val entity = PrivateMediaEntity(
                originalDisplayName = item.displayName,
                originalMimeType = item.mimeType.ifBlank {
                    if (item.mediaType == MediaType.AUDIO) "audio/*" else "video/*"
                },
                vaultFileName = vaultFileName,
                mediaType = item.mediaType.name,
                durationMs = item.durationMs,
                sizeBytes = totalBytes,
                width = item.width,
                height = item.height,
                addedAt = System.currentTimeMillis(),
                ivHex = noncePrefix.toHex(),
                encryptionScheme = VaultCrypto.SCHEME_GCM_CHUNKED_V2,
                chunkSizeBytes = chunkSize
            )
            privateMediaDao.insertPrivateMedia(entity)
        }
    }

    /**
     * Transparently upgrades legacy unauthenticated V1 AES-CTR vault entries to chunked AES-256-GCM
     * directly in RAM chunks (never creating plaintext temp files on disk).
     */
    suspend fun migrateLegacyCtrFiles(): Int = withContext(Dispatchers.IO) {
        if (!_isVaultUnlocked.value) return@withContext 0
        val legacyItems = privateMediaDao.getLegacyCtrMedia()
        if (legacyItems.isEmpty()) return@withContext 0

        val ctrKey = keyProvider.getOrCreateMasterKey()
        val gcmKey = keyProvider.getOrCreateGcmMasterKey()
        val chunkSize = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
        var migrated = 0

        for (entity in legacyItems) {
            val srcFile = File(vaultDir, entity.vaultFileName)
            if (!srcFile.exists()) continue

            val newFileName = "pv_${UUID.randomUUID()}.enc"
            val destFile = File(vaultDir, newFileName)
            val noncePrefix = VaultCrypto.generateGcmNoncePrefix()

            val migratedResult = runCatching {
                val ctrIv = VaultCrypto.hexToBytes(entity.ivHex)
                val (ctrCipher, _) = VaultCrypto.createSeekingDecryptCipher(ctrKey, ctrIv, 0L)
                val totalBytes = FileInputStream(srcFile).use { fis ->
                    CipherInputStream(fis, ctrCipher).use { decryptedStream ->
                        FileOutputStream(destFile).use { out ->
                            encryptStreamChunkedGcm(decryptedStream, out, gcmKey, noncePrefix, chunkSize)
                        }
                    }
                }
                privateMediaDao.updatePrivateMedia(
                    entity.copy(
                        vaultFileName = newFileName,
                        sizeBytes = totalBytes,
                        ivHex = noncePrefix.toHex(),
                        encryptionScheme = VaultCrypto.SCHEME_GCM_CHUNKED_V2,
                        chunkSizeBytes = chunkSize
                    )
                )
                srcFile.delete()
                migrated++
            }
            if (migratedResult.isFailure) {
                destFile.delete()
            }
        }
        migrated
    }

    /**
     * Decrypts a private vault item back to public MediaStore (Movies/PD Player or Music/PD Player)
     * and removes the encrypted vault entry.
     */
    suspend fun exportFromVault(vaultEntityId: Long): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            check(_isVaultUnlocked.value) { "Unlock vault before exporting" }
            val entity = privateMediaDao.getPrivateMediaById(vaultEntityId)
                ?: throw IllegalArgumentException("Vault item not found")
            val srcFile = File(vaultDir, entity.vaultFileName)
            check(srcFile.exists()) { "Encrypted vault file missing" }

            val isAudio = entity.mediaType == MediaType.AUDIO.name
            val collection = if (isAudio) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val relativeDir = if (isAudio) {
                "${Environment.DIRECTORY_MUSIC}/PD Player"
            } else {
                "${Environment.DIRECTORY_MOVIES}/PD Player"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, entity.originalDisplayName)
                put(MediaStore.MediaColumns.MIME_TYPE, entity.originalMimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val outUri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry")

            try {
                context.contentResolver.openOutputStream(outUri)?.use { out ->
                    if (entity.encryptionScheme == VaultCrypto.SCHEME_GCM_CHUNKED_V2) {
                        decryptGcmFileToStream(entity, srcFile, out)
                    } else {
                        decryptCtrFileToStream(entity, srcFile, out)
                    }
                } ?: throw IllegalStateException("Failed to open output stream for export")

                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(outUri, values, null, null)

                srcFile.delete()
                privateMediaDao.deletePrivateMedia(vaultEntityId)
                outUri
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(outUri, null, null) }
                throw t
            }
        }
    }

    suspend fun deleteVaultItemPermanently(vaultEntityId: Long) = withContext(Dispatchers.IO) {
        val entity = privateMediaDao.getPrivateMediaById(vaultEntityId) ?: return@withContext
        File(vaultDir, entity.vaultFileName).delete()
        privateMediaDao.deletePrivateMedia(vaultEntityId)
    }

    private fun encryptStreamChunkedGcm(
        src: InputStream,
        out: OutputStream,
        key: javax.crypto.SecretKey,
        noncePrefix: ByteArray,
        chunkSize: Int
    ): Long {
        var currentBuf = ByteArray(chunkSize)
        var nextBuf = ByteArray(chunkSize)
        var currentLen = readFullChunk(src, currentBuf)
        var chunkIndex = 0L
        var totalPlaintextBytes = 0L

        while (currentLen > 0) {
            val nextLen = readFullChunk(src, nextBuf)
            val isFinalChunk = (nextLen == 0)
            val encrypted = VaultCrypto.encryptGcmChunk(
                key = key,
                noncePrefix = noncePrefix,
                chunkIndex = chunkIndex,
                plaintext = currentBuf,
                length = currentLen,
                isFinalChunk = isFinalChunk
            )
            out.write(encrypted)
            totalPlaintextBytes += currentLen
            chunkIndex++

            val tmp = currentBuf
            currentBuf = nextBuf
            nextBuf = tmp
            currentLen = nextLen
        }
        out.flush()
        return totalPlaintextBytes
    }

    private fun decryptGcmFileToStream(entity: PrivateMediaEntity, srcFile: File, out: OutputStream) {
        val chunkSize = entity.chunkSizeBytes.takeIf { it > 0 } ?: VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
        val encFileLength = srcFile.length()
        if (encFileLength == 0L) return

        val encStride = chunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES
        val fullChunks = encFileLength / encStride
        val remEnc = encFileLength % encStride
        check(remEnc == 0L || remEnc > VaultCrypto.GCM_TAG_BYTES) {
            "Corrupt encrypted vault file (truncated GCM tag)"
        }
        val totalChunks = if (remEnc == 0L) fullChunks else fullChunks + 1L
        val key = keyProvider.getOrCreateGcmMasterKey()
        val noncePrefix = VaultCrypto.hexToBytes(entity.ivHex)

        val encBuf = ByteArray(encStride.toInt())
        var totalDecrypted = 0L
        srcFile.inputStream().use { input ->
            for (chunkIndex in 0L until totalChunks) {
                val isFinalChunk = (chunkIndex == totalChunks - 1L)
                val expectedEncLen = if (isFinalChunk && remEnc > 0L) {
                    remEnc.toInt()
                } else {
                    encStride.toInt()
                }
                val read = readFullBytes(input, encBuf, expectedEncLen)
                check(read == expectedEncLen) { "Unexpected EOF while reading encrypted vault chunk $chunkIndex" }
                val decrypted = VaultCrypto.decryptGcmChunk(
                    key = key,
                    noncePrefix = noncePrefix,
                    chunkIndex = chunkIndex,
                    ciphertextWithTag = encBuf,
                    length = read,
                    isFinalChunk = isFinalChunk
                )
                out.write(decrypted)
                totalDecrypted += decrypted.size
            }
        }
        check(entity.sizeBytes == 0L || totalDecrypted == entity.sizeBytes) {
            "Vault export byte count mismatch"
        }
        out.flush()
    }

    private fun decryptCtrFileToStream(entity: PrivateMediaEntity, srcFile: File, out: OutputStream) {
        val key = keyProvider.getOrCreateMasterKey()
        val iv = VaultCrypto.hexToBytes(entity.ivHex)
        val (cipher, _) = VaultCrypto.createSeekingDecryptCipher(key, iv, 0L)
        srcFile.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                val dec = cipher.update(buf, 0, read)
                if (dec != null && dec.isNotEmpty()) {
                    out.write(dec)
                }
            }
            val finalBytes = cipher.doFinal()
            if (finalBytes != null && finalBytes.isNotEmpty()) {
                out.write(finalBytes)
            }
        }
        out.flush()
    }

    private fun readFullChunk(input: InputStream, buf: ByteArray): Int {
        return readFullBytes(input, buf, buf.size)
    }

    private fun readFullBytes(input: InputStream, buf: ByteArray, targetLen: Int): Int {
        var total = 0
        while (total < targetLen) {
            val r = input.read(buf, total, targetLen - total)
            if (r == -1) break
            total += r
        }
        return total
    }
}
