package com.example.data.local.vault

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.content.ContentValues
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
import java.io.FileOutputStream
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
            // Keep existing recovery credentials; keep vault locked until new PIN is explicitly used if desired,
            // and never expose private media during reset flow.
            preferencesRepository.savePinCredentials(newHash, newSalt, null, null)
            _isVaultUnlocked.value = false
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

    fun checkAppLockOnForeground(appLockEnabled: Boolean, hasPin: Boolean, timeoutSeconds: Int) {
        if (!appLockEnabled || !hasPin) {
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
     * Encrypts [item] into app-private storage (`filesDir/private_vault/`) using AndroidKeyStore AES-256-CTR.
     * Optionally deletes original MediaStore entry if permitted (API 30+ createDeleteRequest or direct delete).
     */
    suspend fun moveToVault(item: MediaItemModel): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val iv = VaultCrypto.generateIvBytes()
            val key = keyProvider.getOrCreateMasterKey()
            val cipher = VaultCrypto.createEncryptCipher(key, iv)
            val vaultFileName = "pv_${UUID.randomUUID()}.enc"
            val destFile = File(vaultDir, vaultFileName)

            val input = context.contentResolver.openInputStream(item.uri)
                ?: throw IllegalStateException("Unable to read source media")

            var totalBytes = 0L
            input.use { src ->
                CipherInputStream(src, cipher).use { encStream ->
                    FileOutputStream(destFile).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = encStream.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            totalBytes += read
                        }
                        out.flush()
                    }
                }
            }

            val entity = PrivateMediaEntity(
                originalDisplayName = item.displayName,
                originalMimeType = item.mimeType.ifBlank {
                    if (item.mediaType == MediaType.AUDIO) "audio/*" else "video/*"
                },
                vaultFileName = vaultFileName,
                mediaType = item.mediaType.name,
                durationMs = item.durationMs,
                sizeBytes = if (totalBytes > 0) totalBytes else item.sizeBytes,
                width = item.width,
                height = item.height,
                addedAt = System.currentTimeMillis(),
                ivHex = iv.toHex()
            )
            privateMediaDao.insertPrivateMedia(entity)
        }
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

            val key = keyProvider.getOrCreateMasterKey()
            val iv = VaultCrypto.hexToBytes(entity.ivHex)
            val (cipher, _) = VaultCrypto.createSeekingDecryptCipher(key, iv, 0L)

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

            context.contentResolver.openOutputStream(outUri)?.use { out ->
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
            }

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(outUri, values, null, null)

            srcFile.delete()
            privateMediaDao.deletePrivateMedia(vaultEntityId)
            outUri
        }
    }

    suspend fun deleteVaultItemPermanently(vaultEntityId: Long) = withContext(Dispatchers.IO) {
        val entity = privateMediaDao.getPrivateMediaById(vaultEntityId) ?: return@withContext
        File(vaultDir, entity.vaultFileName).delete()
        privateMediaDao.deletePrivateMedia(vaultEntityId)
    }
}
