package com.example.data.local.vault

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyPermanentlyInvalidatedException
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
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

sealed class PinVerificationResult {
    data object Success : PinVerificationResult()
    data class Invalid(val failedAttempts: Int) : PinVerificationResult()
    data class LockedOut(val remainingSeconds: Long, val failedAttempts: Int) : PinVerificationResult()
}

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

    suspend fun verifyPin(candidatePin: String): Boolean =
        verifyPinDetailed(candidatePin) is PinVerificationResult.Success

    suspend fun verifyPinDetailed(candidatePin: String): PinVerificationResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val (attempts, lockoutUntilMs) = preferencesRepository.getPinLockoutState()
        if (lockoutUntilMs > now) {
            val remSec = ((lockoutUntilMs - now + 999L) / 1000L).coerceAtLeast(1L)
            return@withContext PinVerificationResult.LockedOut(remSec, attempts)
        }

        val creds = preferencesRepository.getPinCredentials()
            ?: return@withContext PinVerificationResult.Invalid(attempts)
        val ok = VaultCrypto.verifySecret(candidatePin, creds.first, creds.second)
        if (ok) {
            // Upgrade legacy plain-hex PBKDF2 hashes cleanly on successful unlock
            if (VaultCrypto.isLegacyPinHashFormat(creds.first)) {
                val upgradedSalt = VaultCrypto.generateSaltHex()
                val upgradedHash = VaultCrypto.hashSecret(candidatePin, upgradedSalt)
                preferencesRepository.savePinCredentials(upgradedHash, upgradedSalt, null, null)
            } else {
                preferencesRepository.updatePinLockoutState(0, 0L)
            }
            _isVaultUnlocked.value = true
            _isAppUnlocked.value = true
            PinVerificationResult.Success
        } else {
            val nextAttempts = attempts + 1
            val backoffSec = computeBackoffSeconds(nextAttempts)
            val nextLockoutUntil = if (backoffSec > 0L) now + (backoffSec * 1000L) else 0L
            preferencesRepository.updatePinLockoutState(nextAttempts, nextLockoutUntil)
            if (backoffSec > 0L) {
                PinVerificationResult.LockedOut(backoffSec, nextAttempts)
            } else {
                PinVerificationResult.Invalid(nextAttempts)
            }
        }
    }

    private fun computeBackoffSeconds(failedAttempts: Int): Long = when {
        failedAttempts < 5 -> 0L
        failedAttempts == 5 -> 30L
        failedAttempts == 6 -> 60L
        failedAttempts == 7 -> 120L
        else -> 300L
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

    fun prepareBiometricAuthCipher(): Cipher? = keyProvider.createBiometricAuthCipher()

    /**
     * Unlocks only after exercising the AndroidKeyStore biometric-bound Cipher returned by
     * [BiometricPrompt.AuthenticationResult.getCryptoObject], proving hardware authentication.
     */
    fun verifyBiometricCryptoAndUnlock(cipher: Cipher?): Boolean {
        if (cipher == null) return false
        return try {
            val out = cipher.doFinal(byteArrayOf(0x50, 0x44))
            VaultCrypto.zeroize(out)
            _isVaultUnlocked.value = true
            _isAppUnlocked.value = true
            true
        } catch (e: KeyPermanentlyInvalidatedException) {
            keyProvider.resetBiometricAuthKey()
            false
        } catch (_: Throwable) {
            false
        }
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

    fun cleanupOrphanedTempFiles(): Int {
        var deleted = 0
        vaultDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) {
                if (file.delete()) deleted++
            }
        }
        return deleted
    }

    /**
     * Encrypts [item] into app-private storage (`filesDir/private_vault/`) using
     * a unique cryptographically random 256-bit per-file DEK wrapped by the
     * AndroidKeyStore AES-256-GCM master wrapping key (with randomized Keystore IVs).
     * Stages to `.enc.tmp`, verifies integrity, and atomically renames before DB commit.
     */
    suspend fun moveToVault(item: MediaItemModel): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val fileUuid = UUID.randomUUID().toString()
            val noncePrefix = VaultCrypto.generateGcmNoncePrefix()
            val chunkSize = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
            val vaultFileName = "pv_$fileUuid.enc"
            val tmpFile = File(vaultDir, "$vaultFileName.tmp")
            val destFile = File(vaultDir, vaultFileName)

            val dekBytes = VaultCrypto.generatePerFileDekBytes()
            val fileDek = SecretKeySpec(dekBytes, "AES")
            try {
                val masterWrapKey = keyProvider.getOrCreateVaultMasterWrapKey()
                val wrappedDek = try {
                    VaultCrypto.wrapFileDek(masterWrapKey, dekBytes, fileUuid)
                } finally {
                    VaultCrypto.zeroize(dekBytes)
                }

                val input = context.contentResolver.openInputStream(item.uri)
                    ?: throw IllegalStateException("Unable to read source media")

                val totalBytes = try {
                    val count = FileOutputStream(tmpFile).use { out ->
                        val written = input.use { src ->
                            encryptStreamChunkedGcmV3(src, out, fileDek, fileUuid, noncePrefix, chunkSize)
                        }
                        runCatching { out.fd.sync() }
                        written
                    }
                    verifyV3EncryptedFileIntegrity(tmpFile, fileDek, fileUuid, noncePrefix, chunkSize, count)
                    if (!tmpFile.renameTo(destFile)) {
                        throw IllegalStateException("Atomic rename of encrypted vault file failed")
                    }
                    count
                } catch (t: Throwable) {
                    tmpFile.delete()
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
                    encryptionScheme = VaultCrypto.SCHEME_GCM_DEK_V3,
                    chunkSizeBytes = chunkSize,
                    fileUuid = fileUuid,
                    wrappedKeyHex = wrappedDek.wrappedKeyBytes.toHex(),
                    wrapIvHex = wrappedDek.wrapIvBytes.toHex()
                )
                try {
                    privateMediaDao.insertPrivateMedia(entity)
                } catch (t: Throwable) {
                    destFile.delete()
                    throw t
                }
            } finally {
                VaultCrypto.zeroize(dekBytes)
                runCatching { fileDek.destroy() }
            }
        }
    }

    /**
     * Crash-safe atomic upgrade for legacy V1 (AES-CTR) and V2 (shared-key AES-GCM) entries
     * into V3 (per-file random DEK + randomized Keystore wrap + full AAD).
     * Never writes plaintext temp files; cleans up orphaned `.tmp` files first.
     */
    suspend fun migrateLegacyCtrFiles(): Int = migrateLegacyVaultFiles()

    suspend fun migrateLegacyVaultFiles(): Int = withContext(Dispatchers.IO) {
        if (!_isVaultUnlocked.value) return@withContext 0
        cleanupOrphanedTempFiles()
        val legacyItems = privateMediaDao.getLegacyNonV3Media()
        if (legacyItems.isEmpty()) return@withContext 0

        val masterWrapKey = keyProvider.getOrCreateVaultMasterWrapKey()
        val chunkSize = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
        var migrated = 0

        for (entity in legacyItems) {
            val srcFile = File(vaultDir, entity.vaultFileName)
            if (!srcFile.exists()) continue

            val newUuid = UUID.randomUUID().toString()
            val newFileName = "pv_$newUuid.enc"
            val tmpFile = File(vaultDir, "$newFileName.tmp")
            val destFile = File(vaultDir, newFileName)
            val newNoncePrefix = VaultCrypto.generateGcmNoncePrefix()
            val dekBytes = VaultCrypto.generatePerFileDekBytes()
            val fileDek = SecretKeySpec(dekBytes, "AES")
            try {
                val wrappedResult = runCatching {
                    try {
                        VaultCrypto.wrapFileDek(masterWrapKey, dekBytes, newUuid)
                    } finally {
                        VaultCrypto.zeroize(dekBytes)
                    }
                }
                val wrappedDek = wrappedResult.getOrNull() ?: continue

                val migratedResult = runCatching {
                    val totalBytes = FileOutputStream(tmpFile).use { out ->
                        val written = when (entity.encryptionScheme) {
                            VaultCrypto.SCHEME_GCM_CHUNKED_V2 -> {
                                reencryptV2StreamToV3(entity, srcFile, out, fileDek, newUuid, newNoncePrefix, chunkSize)
                            }
                            else -> {
                                val ctrKey = keyProvider.getOrCreateMasterKey()
                                val ctrIv = VaultCrypto.hexToBytes(entity.ivHex)
                                val (ctrCipher, _) = VaultCrypto.createSeekingDecryptCipher(ctrKey, ctrIv, 0L)
                                FileInputStream(srcFile).use { fis ->
                                    CipherInputStream(fis, ctrCipher).use { decryptedStream ->
                                        encryptStreamChunkedGcmV3(
                                            decryptedStream,
                                            out,
                                            fileDek,
                                            newUuid,
                                            newNoncePrefix,
                                            chunkSize
                                        )
                                    }
                                }
                            }
                        }
                        runCatching { out.fd.sync() }
                        written
                    }

                    verifyV3EncryptedFileIntegrity(tmpFile, fileDek, newUuid, newNoncePrefix, chunkSize, totalBytes)
                    if (!tmpFile.renameTo(destFile)) {
                        throw IllegalStateException("Atomic rename during vault migration failed")
                    }

                    privateMediaDao.updatePrivateMedia(
                        entity.copy(
                            vaultFileName = newFileName,
                            sizeBytes = totalBytes,
                            ivHex = newNoncePrefix.toHex(),
                            encryptionScheme = VaultCrypto.SCHEME_GCM_DEK_V3,
                            chunkSizeBytes = chunkSize,
                            fileUuid = newUuid,
                            wrappedKeyHex = wrappedDek.wrappedKeyBytes.toHex(),
                            wrapIvHex = wrappedDek.wrapIvBytes.toHex()
                        )
                    )
                    srcFile.delete()
                    migrated++
                }
                if (migratedResult.isFailure) {
                    tmpFile.delete()
                    destFile.delete()
                }
            } finally {
                VaultCrypto.zeroize(dekBytes)
                runCatching { fileDek.destroy() }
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val outUri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry")

            try {
                context.contentResolver.openOutputStream(outUri)?.use { out ->
                    when (entity.encryptionScheme) {
                        VaultCrypto.SCHEME_GCM_DEK_V3 -> decryptV3FileToStream(entity, srcFile, out)
                        VaultCrypto.SCHEME_GCM_CHUNKED_V2 -> decryptV2FileToStream(entity, srcFile, out)
                        else -> decryptCtrFileToStream(entity, srcFile, out)
                    }
                } ?: throw IllegalStateException("Failed to open output stream for export")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(outUri, values, null, null)
                }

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
        File(vaultDir, "${entity.vaultFileName}.tmp").delete()
        privateMediaDao.deletePrivateMedia(vaultEntityId)
    }

    suspend fun getAllUnlockedVaultEntities(): List<PrivateMediaEntity> = withContext(Dispatchers.IO) {
        check(_isVaultUnlocked.value) { "Unlock Private Vault before exporting backup" }
        privateMediaDao.getAllPrivateMediaList()
    }

    suspend fun decryptVaultItemToStream(entity: PrivateMediaEntity, out: OutputStream) =
        withContext(Dispatchers.IO) {
            check(_isVaultUnlocked.value) { "Unlock Private Vault before reading vault media" }
            val srcFile = File(vaultDir, entity.vaultFileName)
            check(srcFile.exists()) { "Encrypted vault file missing" }
            when (entity.encryptionScheme) {
                VaultCrypto.SCHEME_GCM_DEK_V3 -> decryptV3FileToStream(entity, srcFile, out)
                VaultCrypto.SCHEME_GCM_CHUNKED_V2 -> decryptV2FileToStream(entity, srcFile, out)
                else -> decryptCtrFileToStream(entity, srcFile, out)
            }
        }

    suspend fun importStreamToVault(
        displayName: String,
        mimeType: String,
        mediaType: String,
        durationMs: Long,
        width: Int,
        height: Int,
        inputStream: InputStream
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            check(_isVaultUnlocked.value) { "Unlock Private Vault before importing backup" }
            val fileUuid = UUID.randomUUID().toString()
            val noncePrefix = VaultCrypto.generateGcmNoncePrefix()
            val chunkSize = VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
            val vaultFileName = "pv_$fileUuid.enc"
            val tmpFile = File(vaultDir, "$vaultFileName.tmp")
            val destFile = File(vaultDir, vaultFileName)

            val dekBytes = VaultCrypto.generatePerFileDekBytes()
            val fileDek = SecretKeySpec(dekBytes, "AES")
            try {
                val masterWrapKey = keyProvider.getOrCreateVaultMasterWrapKey()
                val wrappedDek = try {
                    VaultCrypto.wrapFileDek(masterWrapKey, dekBytes, fileUuid)
                } finally {
                    VaultCrypto.zeroize(dekBytes)
                }

                val totalBytes = try {
                    val count = FileOutputStream(tmpFile).use { out ->
                        val written = encryptStreamChunkedGcmV3(inputStream, out, fileDek, fileUuid, noncePrefix, chunkSize)
                        runCatching { out.fd.sync() }
                        written
                    }
                    verifyV3EncryptedFileIntegrity(tmpFile, fileDek, fileUuid, noncePrefix, chunkSize, count)
                    if (!tmpFile.renameTo(destFile)) {
                        throw IllegalStateException("Atomic rename of imported vault file failed")
                    }
                    count
                } catch (t: Throwable) {
                    tmpFile.delete()
                    destFile.delete()
                    throw t
                }

                val entity = PrivateMediaEntity(
                    originalDisplayName = displayName,
                    originalMimeType = mimeType.ifBlank { if (mediaType == MediaType.AUDIO.name) "audio/*" else "video/*" },
                    vaultFileName = vaultFileName,
                    mediaType = mediaType,
                    durationMs = durationMs,
                    sizeBytes = totalBytes,
                    width = width,
                    height = height,
                    addedAt = System.currentTimeMillis(),
                    ivHex = noncePrefix.toHex(),
                    encryptionScheme = VaultCrypto.SCHEME_GCM_DEK_V3,
                    chunkSizeBytes = chunkSize,
                    fileUuid = fileUuid,
                    wrappedKeyHex = wrappedDek.wrappedKeyBytes.toHex(),
                    wrapIvHex = wrappedDek.wrapIvBytes.toHex()
                )
                try {
                    privateMediaDao.insertPrivateMedia(entity)
                } catch (t: Throwable) {
                    destFile.delete()
                    throw t
                }
            } finally {
                VaultCrypto.zeroize(dekBytes)
                runCatching { fileDek.destroy() }
            }
        }
    }

    private fun encryptStreamChunkedGcmV3(
        src: InputStream,
        out: OutputStream,
        fileDek: SecretKey,
        fileUuid: String,
        noncePrefix: ByteArray,
        chunkSize: Int
    ): Long {
        var currentBuf = ByteArray(chunkSize)
        var nextBuf = ByteArray(chunkSize)
        try {
            var currentLen = readFullChunk(src, currentBuf)
            var chunkIndex = 0L
            var totalPlaintextBytes = 0L

            while (currentLen > 0) {
                val nextLen = readFullChunk(src, nextBuf)
                val isFinalChunk = (nextLen == 0)
                val encrypted = VaultCrypto.encryptGcmChunkV3(
                    fileDek = fileDek,
                    fileUuid = fileUuid,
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
        } finally {
            VaultCrypto.zeroize(currentBuf)
            VaultCrypto.zeroize(nextBuf)
        }
    }

    private fun verifyV3EncryptedFileIntegrity(
        encFile: File,
        fileDek: SecretKey,
        fileUuid: String,
        noncePrefix: ByteArray,
        chunkSize: Int,
        expectedPlaintextSize: Long
    ) {
        val encLen = encFile.length()
        if (expectedPlaintextSize == 0L) {
            check(encLen == 0L) { "Expected 0-byte ciphertext for empty payload" }
            return
        }
        val encStride = chunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES
        val fullChunks = encLen / encStride
        val remEnc = encLen % encStride
        check(remEnc == 0L || remEnc > VaultCrypto.GCM_TAG_BYTES) {
            "Corrupt staged encrypted file"
        }
        val totalChunks = if (remEnc == 0L) fullChunks else fullChunks + 1L
        val buf = ByteArray(encStride.toInt())
        var verifiedBytes = 0L
        encFile.inputStream().use { input ->
            for (idx in 0L until totalChunks) {
                val isFinal = (idx == totalChunks - 1L)
                val targetLen = if (isFinal && remEnc > 0L) remEnc.toInt() else encStride.toInt()
                val n = readFullBytes(input, buf, targetLen)
                check(n == targetLen) { "Unexpected EOF verifying staged chunk $idx" }
                val plain = VaultCrypto.decryptGcmChunkV3(
                    fileDek = fileDek,
                    fileUuid = fileUuid,
                    noncePrefix = noncePrefix,
                    chunkIndex = idx,
                    ciphertextWithTag = buf,
                    length = n,
                    isFinalChunk = isFinal
                )
                verifiedBytes += plain.size
                VaultCrypto.zeroize(plain)
            }
        }
        check(verifiedBytes == expectedPlaintextSize) {
            "Staged plaintext verification size mismatch ($verifiedBytes != $expectedPlaintextSize)"
        }
    }

    private fun reencryptV2StreamToV3(
        entity: PrivateMediaEntity,
        srcFile: File,
        out: OutputStream,
        newDek: SecretKey,
        newUuid: String,
        newNoncePrefix: ByteArray,
        newChunkSize: Int
    ): Long {
        // Decrypt V2 chunks in RAM and immediately stream into V3 encryptor via Piped/chunk feed
        val oldChunkSize = entity.chunkSizeBytes.takeIf { it > 0 } ?: VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
        val encFileLength = srcFile.length()
        if (encFileLength == 0L) return 0L

        val encStride = oldChunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES
        val fullChunks = encFileLength / encStride
        val remEnc = encFileLength % encStride
        check(remEnc == 0L || remEnc > VaultCrypto.GCM_TAG_BYTES) {
            "Corrupt V2 encrypted file"
        }
        val totalChunks = if (remEnc == 0L) fullChunks else fullChunks + 1L
        val oldKey = keyProvider.getOrCreateGcmMasterKey()
        val oldNoncePrefix = VaultCrypto.hexToBytes(entity.ivHex)

        // When chunkSize matches (default 256 KiB), 1:1 chunk re-encryption avoids extra buffering
        if (oldChunkSize == newChunkSize) {
            val encBuf = ByteArray(encStride.toInt())
            var totalPlaintext = 0L
            srcFile.inputStream().use { input ->
                for (chunkIdx in 0L until totalChunks) {
                    val isFinal = (chunkIdx == totalChunks - 1L)
                    val targetLen = if (isFinal && remEnc > 0L) remEnc.toInt() else encStride.toInt()
                    val read = readFullBytes(input, encBuf, targetLen)
                    check(read == targetLen) { "Unexpected EOF in V2 chunk $chunkIdx" }
                    val pt = VaultCrypto.decryptGcmChunk(
                        key = oldKey,
                        noncePrefix = oldNoncePrefix,
                        chunkIndex = chunkIdx,
                        ciphertextWithTag = encBuf,
                        length = read,
                        isFinalChunk = isFinal
                    )
                    try {
                        val encV3 = VaultCrypto.encryptGcmChunkV3(
                            fileDek = newDek,
                            fileUuid = newUuid,
                            noncePrefix = newNoncePrefix,
                            chunkIndex = chunkIdx,
                            plaintext = pt,
                            length = pt.size,
                            isFinalChunk = isFinal
                        )
                        out.write(encV3)
                        totalPlaintext += pt.size
                    } finally {
                        VaultCrypto.zeroize(pt)
                    }
                }
            }
            out.flush()
            return totalPlaintext
        } else {
            val v2PlainStream = object : InputStream() {
                private val fis = srcFile.inputStream()
                private val encBuf = ByteArray(encStride.toInt())
                private var chunkIdx = 0L
                private var currentPlain: ByteArray = ByteArray(0)
                private var pos = 0

                override fun read(): Int {
                    val single = ByteArray(1)
                    val n = read(single, 0, 1)
                    return if (n <= 0) -1 else (single[0].toInt() and 0xFF)
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    if (pos >= currentPlain.size) {
                        VaultCrypto.zeroize(currentPlain)
                        if (chunkIdx >= totalChunks) return -1
                        val isFinal = (chunkIdx == totalChunks - 1L)
                        val targetLen = if (isFinal && remEnc > 0L) remEnc.toInt() else encStride.toInt()
                        val read = readFullBytes(fis, encBuf, targetLen)
                        if (read != targetLen) throw IllegalStateException("Unexpected EOF in V2 chunk $chunkIdx")
                        currentPlain = VaultCrypto.decryptGcmChunk(
                            key = oldKey,
                            noncePrefix = oldNoncePrefix,
                            chunkIndex = chunkIdx,
                            ciphertextWithTag = encBuf,
                            length = read,
                            isFinalChunk = isFinal
                        )
                        chunkIdx++
                        pos = 0
                    }
                    val avail = currentPlain.size - pos
                    val copyLen = minOf(len, avail)
                    System.arraycopy(currentPlain, pos, b, off, copyLen)
                    pos += copyLen
                    return copyLen
                }

                override fun close() {
                    VaultCrypto.zeroize(currentPlain)
                    fis.close()
                }
            }
            return v2PlainStream.use { src ->
                encryptStreamChunkedGcmV3(src, out, newDek, newUuid, newNoncePrefix, newChunkSize)
            }
        }
    }

    private fun decryptV3FileToStream(entity: PrivateMediaEntity, srcFile: File, out: OutputStream) {
        val chunkSize = entity.chunkSizeBytes.takeIf { it > 0 } ?: VaultCrypto.DEFAULT_GCM_CHUNK_SIZE
        val encFileLength = srcFile.length()
        if (encFileLength == 0L) return

        val encStride = chunkSize.toLong() + VaultCrypto.GCM_TAG_BYTES
        val fullChunks = encFileLength / encStride
        val remEnc = encFileLength % encStride
        check(remEnc == 0L || remEnc > VaultCrypto.GCM_TAG_BYTES) {
            "Corrupt V3 encrypted vault file (truncated GCM tag)"
        }
        val totalChunks = if (remEnc == 0L) fullChunks else fullChunks + 1L

        val masterWrapKey = keyProvider.getOrCreateVaultMasterWrapKey()
        val fileDek = VaultCrypto.unwrapFileDek(
            masterWrapKey = masterWrapKey,
            wrappedKeyBytes = VaultCrypto.hexToBytes(entity.wrappedKeyHex),
            wrapIvBytes = VaultCrypto.hexToBytes(entity.wrapIvHex),
            fileUuid = entity.fileUuid
        )
        val noncePrefix = VaultCrypto.hexToBytes(entity.ivHex)
        val encBuf = ByteArray(encStride.toInt())
        var totalDecrypted = 0L
        try {
            srcFile.inputStream().use { input ->
                for (chunkIndex in 0L until totalChunks) {
                    val isFinalChunk = (chunkIndex == totalChunks - 1L)
                    val expectedEncLen = if (isFinalChunk && remEnc > 0L) remEnc.toInt() else encStride.toInt()
                    val read = readFullBytes(input, encBuf, expectedEncLen)
                    check(read == expectedEncLen) { "Unexpected EOF while reading encrypted vault chunk $chunkIndex" }
                    val decrypted = VaultCrypto.decryptGcmChunkV3(
                        fileDek = fileDek,
                        fileUuid = entity.fileUuid,
                        noncePrefix = noncePrefix,
                        chunkIndex = chunkIndex,
                        ciphertextWithTag = encBuf,
                        length = read,
                        isFinalChunk = isFinalChunk
                    )
                    try {
                        out.write(decrypted)
                        totalDecrypted += decrypted.size
                    } finally {
                        VaultCrypto.zeroize(decrypted)
                    }
                }
            }
            check(entity.sizeBytes == 0L || totalDecrypted == entity.sizeBytes) {
                "Vault export byte count mismatch"
            }
            out.flush()
        } finally {
            VaultCrypto.zeroize(encBuf)
            VaultCrypto.zeroize(noncePrefix)
            runCatching { fileDek.destroy() }
        }
    }

    private fun decryptV2FileToStream(entity: PrivateMediaEntity, srcFile: File, out: OutputStream) {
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
                try {
                    out.write(decrypted)
                    totalDecrypted += decrypted.size
                } finally {
                    VaultCrypto.zeroize(decrypted)
                }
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
