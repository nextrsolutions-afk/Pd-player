package com.example.data.local.backup

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.data.local.db.BackupRecordEntity
import com.example.data.local.db.CustomEqProfileEntity
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.MediaCategoryOverrideEntity
import com.example.data.local.db.NetworkStreamHistoryEntity
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PickedFileBookmarkEntity
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.data.local.db.PlaylistEntity
import com.example.data.local.db.PlaylistItemEntity
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.diagnostics.ActivityStatus
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.vault.PrivacyVaultManager
import com.example.data.local.vault.VaultCrypto
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.SubtitleStyleConfig
import com.example.domain.model.ViewLayoutMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupHeaderEnvelope(
    val formatVersion: Int = 1,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = VaultCrypto.DEFAULT_PBKDF2_ITERATIONS,
    val saltHex: String,
    val ivHex: String,
    val payloadSha256: String,
    val createdAtMs: Long,
    val appVersion: String,
    val includesVault: Boolean = false,
    val itemCountSummary: String = ""
)

@Serializable
data class BackupHistoryDto(
    val uri: String,
    val title: String,
    val mediaType: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastPlayedAt: Long,
    val playCount: Int
)

@Serializable
data class BackupFavoriteDto(
    val uri: String,
    val title: String,
    val mediaType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val addedAt: Long
)

@Serializable
data class BackupPlaylistItemDto(
    val uri: String,
    val title: String,
    val mediaType: String,
    val durationMs: Long,
    val sortIndex: Int
)

@Serializable
data class BackupPlaylistDto(
    val name: String,
    val createdAt: Long,
    val items: List<BackupPlaylistItemDto>
)

@Serializable
data class BackupVideoSettingsDto(
    val uri: String,
    val aspectRatio: String,
    val decoderMode: String,
    val playbackSpeed: Float,
    val externalSubtitleUri: String? = null,
    val subtitleDelayMs: Long,
    val rotationDegrees: Int
)

@Serializable
data class BackupEqProfileDto(
    val name: String,
    val bandLevelsCsv: String,
    val bassBoost: Int,
    val virtualizer: Int,
    val trebleBoost: Int,
    val volumeBoost: Int
)

@Serializable
data class BackupStreamHistoryDto(
    val url: String,
    val title: String,
    val lastOpenedAt: Long
)

@Serializable
data class BackupCategoryOverrideDto(
    val uri: String,
    val categoryName: String,
    val updatedAt: Long
)

@Serializable
data class BackupBookmarkDto(
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val category: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val addedAtMs: Long,
    val origin: String
)

@Serializable
data class BackupPreferencesDto(
    val decoderMode: String,
    val defaultPlaybackSpeed: Float,
    val defaultAspectRatio: String,
    val autoPlayNext: Boolean,
    val resumePlayback: Boolean,
    val autoRotateEnabled: Boolean,
    val keepScreenOn: Boolean,
    val screenTimeoutOverrideSeconds: Int,
    val batterySaverMode: Boolean,
    val lowMemoryMode: Boolean,
    val themeStyle: String,
    val viewLayoutMode: String,
    val sortField: String,
    val sortOrder: String,
    val showHiddenFolders: Boolean,
    val toolbarShowScreenshot: Boolean,
    val toolbarShowFrameStep: Boolean,
    val toolbarShowAbRepeat: Boolean,
    val toolbarShowAudioOnly: Boolean,
    val toolbarShowPip: Boolean,
    val sceneDetectionEnabled: Boolean,
    val swipeBrightnessEnabled: Boolean,
    val swipeVolumeEnabled: Boolean,
    val horizontalSeekEnabled: Boolean,
    val doubleTapSeekEnabled: Boolean,
    val doubleTapPlayPauseEnabled: Boolean,
    val pinchToZoomEnabled: Boolean,
    val longPressSpeedEnabled: Boolean,
    val subtitleSwipeEnabled: Boolean,
    val gestureSensitivity: Float,
    val doubleTapSeekSeconds: Int,
    val longPressSpeedMultiplier: Float,
    val kidsLockEnabled: Boolean,
    val subFontSizeSp: Float,
    val subTextColorArgb: Int,
    val subBgColorArgb: Int,
    val subEdgeOutline: Boolean,
    val subBottomMarginFraction: Float,
    val subEncodingCharset: String,
    val subDefaultDelayMs: Long,
    val subAutoDetectExternal: Boolean,
    val eqEnabled: Boolean,
    val eqPresetName: String,
    val eqBandLevelsCsv: String,
    val bassBoostStrength: Int,
    val virtualizerStrength: Int,
    val trebleBoostLevel: Int,
    val volumeBoostPercent: Int,
    val leftRightBalance: Float,
    val monoAudioEnabled: Boolean,
    val dialogueClarityEnabled: Boolean,
    val audioNormalizationEnabled: Boolean,
    val noiseReductionEnabled: Boolean,
    val biometricEnabled: Boolean,
    val appLockTimeoutSeconds: Int,
    val lockScreenPrivacyEnabled: Boolean,
    val confirmBeforeSharingFiles: Boolean,
    val maxCacheLimitMb: Int,
    val autoCleanTempCache: Boolean,
    val activityLogRetentionDays: Int,
    val autoBackupFrequencyDays: Int
)

@Serializable
data class AppBackupPayload(
    val schemaVersion: Int = 5,
    val createdAtMs: Long,
    val history: List<BackupHistoryDto>,
    val favorites: List<BackupFavoriteDto>,
    val playlists: List<BackupPlaylistDto>,
    val videoSettings: List<BackupVideoSettingsDto>,
    val eqProfiles: List<BackupEqProfileDto>,
    val streamHistory: List<BackupStreamHistoryDto>,
    val categoryOverrides: List<BackupCategoryOverrideDto>,
    val pickedBookmarks: List<BackupBookmarkDto>,
    val preferences: BackupPreferencesDto
) {
    fun countSummary(): String =
        "${playlists.size} playlists, ${favorites.size} favorites, ${history.size} history, ${pickedBookmarks.size} bookmarks"
}

@Serializable
data class PortableVaultItemDto(
    val originalDisplayName: String,
    val originalMimeType: String,
    val mediaType: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val payloadBase64: String
)

@Serializable
data class PortableVaultPayload(
    val vaultFormatVersion: Int = 1,
    val createdAtMs: Long,
    val items: List<PortableVaultItemDto>
)

data class BackupPreviewInfo(
    val header: BackupHeaderEnvelope,
    val payload: AppBackupPayload?,
    val vaultItemCount: Int = 0
)

class AppBackupManager(
    private val context: Context,
    private val database: PdPlayerDatabase,
    private val preferencesRepository: PreferencesRepository,
    private val privacyVaultManager: PrivacyVaultManager,
    private val activityLogger: ActivityLogger
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val secureRandom = SecureRandom()

    val backupsDir: File by lazy {
        File(context.filesDir, "backups").apply {
            if (!exists()) mkdirs()
            File(this, ".nomedia").apply { if (!exists()) createNewFile() }
        }
    }

    val backupRecordsFlow: Flow<List<BackupRecordEntity>> =
        database.backupRecordDao().observeAllRecords()

    suspend fun createLocalBackup(
        passphrase: String,
        label: String = "Manual Local Backup"
    ): Result<BackupRecordEntity> = withContext(Dispatchers.IO) {
        runCatching {
            validatePassphrase(passphrase)
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
            val fileName = "pdplayer_backup_$stamp.pdbak"
            val tmpFile = File(backupsDir, "$fileName.tmp")
            val destFile = File(backupsDir, fileName)

            val payload = captureCurrentPayload(now)
            val summary = payload.countSummary()
            val plainBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val archive = try {
                buildEncryptedEnvelope(
                    magic = MAGIC_APP_V1,
                    plainBytes = plainBytes,
                    passphrase = passphrase,
                    createdAtMs = now,
                    includesVault = false,
                    summary = summary
                )
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }

            try {
                FileOutputStream(tmpFile).use { out ->
                    out.write(archive.fullBytes)
                    runCatching { out.fd.sync() }
                }
                if (!tmpFile.renameTo(destFile)) {
                    throw IllegalStateException("Atomic rename of backup archive failed")
                }
            } catch (t: Throwable) {
                tmpFile.delete()
                destFile.delete()
                throw t
            }

            val record = BackupRecordEntity(
                createdAtMs = now,
                fileName = fileName,
                destinationUri = Uri.fromFile(destFile).toString(),
                destinationLabel = label,
                formatVersion = 1,
                includesVault = false,
                sizeBytes = destFile.length(),
                checksumSha256 = archive.header.payloadSha256,
                itemCountSummary = summary,
                status = "CREATED"
            )
            val insertedId = database.backupRecordDao().insertRecord(record)
            val savedRecord = record.copy(id = insertedId)
            preferencesRepository.updateManagementSettings(
                lastBackupTimestampMs = now,
                lastBackupStatus = "Success ($label)",
                lastBackupChecksum = archive.header.payloadSha256
            )
            activityLogger.log(
                operation = "BACKUP_CREATE",
                provider = label,
                fileRef = fileName,
                status = ActivityStatus.SUCCESS,
                summary = "Created encrypted backup ($summary)"
            )
            savedRecord
        }.onFailure { err ->
            preferencesRepository.updateManagementSettings(
                lastBackupStatus = "Failed: ${err.message ?: "Error"}"
            )
            activityLogger.log(
                operation = "BACKUP_CREATE",
                provider = label,
                fileRef = "pdplayer_backup",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Backup creation failed",
                recoveryAction = "Use at least 6 characters for passphrase and ensure free storage exists."
            )
        }
    }

    suspend fun createBackupToUri(
        targetUri: Uri,
        passphrase: String
    ): Result<BackupRecordEntity> = withContext(Dispatchers.IO) {
        runCatching {
            validatePassphrase(passphrase)
            val now = System.currentTimeMillis()
            val payload = captureCurrentPayload(now)
            val summary = payload.countSummary()
            val plainBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val archive = try {
                buildEncryptedEnvelope(
                    magic = MAGIC_APP_V1,
                    plainBytes = plainBytes,
                    passphrase = passphrase,
                    createdAtMs = now,
                    includesVault = false,
                    summary = summary
                )
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }

            val outStream = context.contentResolver.openOutputStream(targetUri)
                ?: throw IllegalStateException("Cannot write to selected backup destination")
            outStream.use { out ->
                out.write(archive.fullBytes)
                out.flush()
            }

            val resolvedName = resolveDisplayName(targetUri) ?: "external_backup.pdbak"
            val record = BackupRecordEntity(
                createdAtMs = now,
                fileName = resolvedName,
                destinationUri = targetUri.toString(),
                destinationLabel = "SAF Export",
                formatVersion = 1,
                includesVault = false,
                sizeBytes = archive.fullBytes.size.toLong(),
                checksumSha256 = archive.header.payloadSha256,
                itemCountSummary = summary,
                status = "CREATED"
            )
            val insertedId = database.backupRecordDao().insertRecord(record)
            preferencesRepository.updateManagementSettings(
                lastBackupTimestampMs = now,
                lastBackupStatus = "Exported to SAF",
                lastBackupChecksum = archive.header.payloadSha256
            )
            activityLogger.log(
                operation = "BACKUP_CREATE",
                provider = "SAF Export",
                fileRef = resolvedName,
                status = ActivityStatus.SUCCESS,
                summary = "Exported encrypted backup ($summary)"
            )
            record.copy(id = insertedId)
        }.onFailure { err ->
            activityLogger.log(
                operation = "BACKUP_CREATE",
                provider = "SAF Export",
                fileRef = targetUri.lastPathSegment ?: "export.pdbak",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "SAF backup export failed",
                recoveryAction = "Choose a writable location and verify free space."
            )
        }
    }

    suspend fun verifyAndPreviewBackup(
        sourceUri: Uri,
        passphrase: String
    ): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = readUriBytes(sourceUri, maxBytes = MAX_APP_BACKUP_BYTES)
            val (header, plainBytes) = decryptEnvelope(rawBytes, passphrase, expectVault = false)
            val payload = try {
                json.decodeFromString<AppBackupPayload>(String(plainBytes, Charsets.UTF_8))
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }
            activityLogger.log(
                operation = "BACKUP_VERIFY",
                provider = "Local Backup",
                fileRef = resolveDisplayName(sourceUri) ?: "backup.pdbak",
                status = ActivityStatus.SUCCESS,
                summary = "Verified integrity & checksum (${payload.countSummary()})"
            )
            BackupPreviewInfo(header = header, payload = payload)
        }.onFailure { err ->
            activityLogger.log(
                operation = "BACKUP_VERIFY",
                provider = "Local Backup",
                fileRef = resolveDisplayName(sourceUri) ?: "backup.pdbak",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Verification failed",
                recoveryAction = "Verify the passphrase and ensure the archive was not corrupted."
            )
        }
    }

    suspend fun verifyBackupRecord(record: BackupRecordEntity, passphrase: String): Result<BackupPreviewInfo> {
        val result = verifyAndPreviewBackup(Uri.parse(record.destinationUri), passphrase)
        if (result.isSuccess) {
            database.backupRecordDao().updateStatus(record.id, "VERIFIED")
        }
        return result
    }

    suspend fun restoreBackup(
        sourceUri: Uri,
        passphrase: String,
        createPreRestoreSnapshot: Boolean = true
    ): Result<AppBackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = readUriBytes(sourceUri, maxBytes = MAX_APP_BACKUP_BYTES)
            val (header, plainBytes) = decryptEnvelope(rawBytes, passphrase, expectVault = false)
            val targetPayload = try {
                json.decodeFromString<AppBackupPayload>(String(plainBytes, Charsets.UTF_8))
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }

            // Capture rollback snapshot before mutating DB or preferences
            val preRestoreSnapshot = captureCurrentPayload(System.currentTimeMillis())
            if (createPreRestoreSnapshot) {
                runCatching { createLocalBackup(passphrase, label = "Pre-Restore Safety Snapshot") }
            }

            try {
                applyPayloadTransactionally(targetPayload)
                applyPreferences(targetPayload.preferences)
            } catch (t: Throwable) {
                // Deterministic rollback on failure
                runCatching { applyPayloadTransactionally(preRestoreSnapshot) }
                runCatching { applyPreferences(preRestoreSnapshot.preferences) }
                throw t
            }

            preferencesRepository.updateManagementSettings(
                lastBackupTimestampMs = System.currentTimeMillis(),
                lastBackupStatus = "Restored (${targetPayload.countSummary()})",
                lastBackupChecksum = header.payloadSha256
            )
            activityLogger.log(
                operation = "BACKUP_RESTORE",
                provider = "Local Backup",
                fileRef = resolveDisplayName(sourceUri) ?: "backup.pdbak",
                status = ActivityStatus.SUCCESS,
                summary = "Restored ${targetPayload.countSummary()}"
            )
            targetPayload
        }.onFailure { err ->
            activityLogger.log(
                operation = "BACKUP_RESTORE",
                provider = "Local Backup",
                fileRef = resolveDisplayName(sourceUri) ?: "backup.pdbak",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Restore failed; previous data preserved",
                recoveryAction = "Check passphrase or archive integrity; no partial restore was committed."
            )
        }
    }

    /**
     * Separate opt-in portable backup for unlocked Private Vault items.
     * Re-encrypts vault content under an explicit portable passphrase into a `.pdvaultbak` file.
     * Private vault items are NEVER included in standard app backups.
     */
    suspend fun exportPortableVaultBackup(
        targetUri: Uri,
        passphrase: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            validatePassphrase(passphrase)
            val entities = privacyVaultManager.getAllUnlockedVaultEntities()
            val dtos = entities.map { entity ->
                val baos = ByteArrayOutputStream()
                privacyVaultManager.decryptVaultItemToStream(entity, baos)
                val raw = baos.toByteArray()
                val encoded = Base64.encodeToString(raw, Base64.NO_WRAP)
                VaultCrypto.zeroize(raw)
                PortableVaultItemDto(
                    originalDisplayName = entity.originalDisplayName,
                    originalMimeType = entity.originalMimeType,
                    mediaType = entity.mediaType,
                    durationMs = entity.durationMs,
                    width = entity.width,
                    height = entity.height,
                    payloadBase64 = encoded
                )
            }
            val now = System.currentTimeMillis()
            val payload = PortableVaultPayload(createdAtMs = now, items = dtos)
            val plainBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val archive = try {
                buildEncryptedEnvelope(
                    magic = MAGIC_VAULT_V1,
                    plainBytes = plainBytes,
                    passphrase = passphrase,
                    createdAtMs = now,
                    includesVault = true,
                    summary = "${dtos.size} encrypted vault item(s)"
                )
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }
            val outStream = context.contentResolver.openOutputStream(targetUri)
                ?: throw IllegalStateException("Cannot write portable vault archive")
            outStream.use { it.write(archive.fullBytes); it.flush() }

            val record = BackupRecordEntity(
                createdAtMs = now,
                fileName = resolveDisplayName(targetUri) ?: "vault_backup.pdvaultbak",
                destinationUri = targetUri.toString(),
                destinationLabel = "Portable Vault Archive",
                formatVersion = 1,
                includesVault = true,
                sizeBytes = archive.fullBytes.size.toLong(),
                checksumSha256 = archive.header.payloadSha256,
                itemCountSummary = "${dtos.size} vault item(s)",
                status = "CREATED"
            )
            database.backupRecordDao().insertRecord(record)
            activityLogger.log(
                operation = "VAULT_BACKUP_EXPORT",
                provider = "Portable Vault",
                fileRef = "${dtos.size} item(s)",
                status = ActivityStatus.SUCCESS,
                summary = "Exported passphrase-encrypted portable vault archive (${dtos.size} items)",
                isSensitiveRef = true
            )
            dtos.size
        }.onFailure { err ->
            activityLogger.log(
                operation = "VAULT_BACKUP_EXPORT",
                provider = "Portable Vault",
                fileRef = "Vault Archive",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Portable vault export failed",
                recoveryAction = "Ensure Private Vault is unlocked before exporting."
            )
        }
    }

    suspend fun restorePortableVaultBackup(
        sourceUri: Uri,
        passphrase: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            check(privacyVaultManager.isVaultUnlocked.value) {
                "Unlock Private Vault before importing a portable vault archive"
            }
            val rawBytes = readUriBytes(sourceUri, maxBytes = MAX_VAULT_BACKUP_BYTES)
            val (_, plainBytes) = decryptEnvelope(rawBytes, passphrase, expectVault = true)
            val payload = try {
                json.decodeFromString<PortableVaultPayload>(String(plainBytes, Charsets.UTF_8))
            } finally {
                VaultCrypto.zeroize(plainBytes)
            }
            var imported = 0
            for (item in payload.items) {
                val decoded = Base64.decode(item.payloadBase64, Base64.DEFAULT)
                try {
                    privacyVaultManager.importStreamToVault(
                        displayName = item.originalDisplayName,
                        mimeType = item.originalMimeType,
                        mediaType = item.mediaType,
                        durationMs = item.durationMs,
                        width = item.width,
                        height = item.height,
                        inputStream = ByteArrayInputStream(decoded)
                    ).getOrThrow()
                    imported++
                } finally {
                    VaultCrypto.zeroize(decoded)
                }
            }
            activityLogger.log(
                operation = "VAULT_BACKUP_RESTORE",
                provider = "Portable Vault",
                fileRef = "$imported item(s)",
                status = ActivityStatus.SUCCESS,
                summary = "Re-encrypted and imported $imported item(s) into Private Vault",
                isSensitiveRef = true
            )
            imported
        }.onFailure { err ->
            activityLogger.log(
                operation = "VAULT_BACKUP_RESTORE",
                provider = "Portable Vault",
                fileRef = "Vault Archive",
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Portable vault restore failed",
                recoveryAction = "Unlock Private Vault and verify the archive passphrase."
            )
        }
    }

    suspend fun deleteBackupRecord(record: BackupRecordEntity) = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(record.destinationUri)
            if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).delete()
            }
        }
        database.backupRecordDao().deleteById(record.id)
    }

    private suspend fun captureCurrentPayload(now: Long): AppBackupPayload {
        val history = database.playbackHistoryDao().getRecentHistory(500).first().map {
            BackupHistoryDto(it.uri, it.title, it.mediaType, it.positionMs, it.durationMs, it.lastPlayedAt, it.playCount)
        }
        val favorites = database.favoriteDao().getAllFavorites().first().map {
            BackupFavoriteDto(it.uri, it.title, it.mediaType, it.durationMs, it.sizeBytes, it.addedAt)
        }
        val playlistMeta = database.playlistDao().getPlaylistsWithCount().first()
        val playlists = playlistMeta.map { pl ->
            val items = database.playlistDao().getItemsForPlaylist(pl.id).first().map { item ->
                BackupPlaylistItemDto(item.uri, item.title, item.mediaType, item.durationMs, item.sortIndex)
            }
            BackupPlaylistDto(pl.name, pl.createdAt, items)
        }
        val videoSettings = collectVideoSettingsForUris(
            (history.map { it.uri } + favorites.map { it.uri }).distinct()
        )
        val eqProfiles = database.customEqProfileDao().getAllProfiles().first().map {
            BackupEqProfileDto(it.name, it.bandLevelsCsv, it.bassBoost, it.virtualizer, it.trebleBoost, it.volumeBoost)
        }
        val streamHistory = database.networkStreamHistoryDao().getStreamHistory().first().map {
            BackupStreamHistoryDto(it.url, it.title, it.lastOpenedAt)
        }
        val overrides = database.mediaCategoryOverrideDao().observeAllOverrides().first().map {
            BackupCategoryOverrideDto(it.uri, it.categoryName, it.updatedAt)
        }
        val bookmarks = database.pickedFileBookmarkDao().getAllBookmarks().map {
            BackupBookmarkDto(it.uri, it.displayName, it.mimeType, it.category, it.sizeBytes, it.lastModifiedMs, it.addedAtMs, it.origin)
        }
        val prefs = preferencesRepository.preferencesFlow.first()
        return AppBackupPayload(
            createdAtMs = now,
            history = history,
            favorites = favorites,
            playlists = playlists,
            videoSettings = videoSettings,
            eqProfiles = eqProfiles,
            streamHistory = streamHistory,
            categoryOverrides = overrides,
            pickedBookmarks = bookmarks,
            preferences = prefs.toBackupDto()
        )
    }

    private suspend fun collectVideoSettingsForUris(uris: List<String>): List<BackupVideoSettingsDto> {
        val out = mutableListOf<BackupVideoSettingsDto>()
        for (u in uris) {
            database.videoSettingsDao().getSettingsForUri(u)?.let { vs ->
                out.add(
                    BackupVideoSettingsDto(
                        uri = vs.uri,
                        aspectRatio = vs.aspectRatio,
                        decoderMode = vs.decoderMode,
                        playbackSpeed = vs.playbackSpeed,
                        externalSubtitleUri = vs.externalSubtitleUri,
                        subtitleDelayMs = vs.subtitleDelayMs,
                        rotationDegrees = vs.rotationDegrees
                    )
                )
            }
        }
        return out
    }

    private suspend fun applyPayloadTransactionally(payload: AppBackupPayload) {
        val db = database
        val historyDao = db.playbackHistoryDao()
        val favDao = db.favoriteDao()
        val plDao = db.playlistDao()
        val eqDao = db.customEqProfileDao()
        val streamDao = db.networkStreamHistoryDao()
        val overrideDao = db.mediaCategoryOverrideDao()
        val bookmarkDao = db.pickedFileBookmarkDao()

        db.withTransaction {
            db.openHelper.writableDatabase.apply {
                execSQL("DELETE FROM playback_history")
                execSQL("DELETE FROM favorites")
                execSQL("DELETE FROM playlist_items")
                execSQL("DELETE FROM playlists")
                execSQL("DELETE FROM custom_eq_profiles")
                execSQL("DELETE FROM network_stream_history")
                execSQL("DELETE FROM media_category_overrides")
                execSQL("DELETE FROM picked_file_bookmarks")
            }

            payload.history.forEach {
                historyDao.upsertHistory(
                    PlaybackHistoryEntity(it.uri, it.title, it.mediaType, it.positionMs, it.durationMs, it.lastPlayedAt, it.playCount)
                )
            }
            payload.favorites.forEach {
                favDao.addFavorite(
                    FavoriteEntity(it.uri, it.title, it.mediaType, it.durationMs, it.sizeBytes, it.addedAt)
                )
            }
            payload.playlists.forEach { pl ->
                val newId = plDao.createPlaylist(PlaylistEntity(name = pl.name, createdAt = pl.createdAt))
                pl.items.forEach { item ->
                    plDao.insertPlaylistItem(
                        PlaylistItemEntity(
                            playlistId = newId,
                            uri = item.uri,
                            title = item.title,
                            mediaType = item.mediaType,
                            durationMs = item.durationMs,
                            sortIndex = item.sortIndex
                        )
                    )
                }
            }
            payload.videoSettings.forEach { vs ->
                db.videoSettingsDao().saveSettings(
                    com.example.data.local.db.VideoSettingsEntity(
                        uri = vs.uri,
                        aspectRatio = vs.aspectRatio,
                        decoderMode = vs.decoderMode,
                        playbackSpeed = vs.playbackSpeed,
                        externalSubtitleUri = vs.externalSubtitleUri,
                        subtitleDelayMs = vs.subtitleDelayMs,
                        rotationDegrees = vs.rotationDegrees
                    )
                )
            }
            payload.eqProfiles.forEach {
                eqDao.insertProfile(
                    CustomEqProfileEntity(
                        name = it.name,
                        bandLevelsCsv = it.bandLevelsCsv,
                        bassBoost = it.bassBoost,
                        virtualizer = it.virtualizer,
                        trebleBoost = it.trebleBoost,
                        volumeBoost = it.volumeBoost
                    )
                )
            }
            payload.streamHistory.forEach {
                streamDao.upsertStream(NetworkStreamHistoryEntity(it.url, it.title, it.lastOpenedAt))
            }
            payload.categoryOverrides.forEach {
                overrideDao.upsertOverride(MediaCategoryOverrideEntity(it.uri, it.categoryName, it.updatedAt))
            }
            bookmarkDao.upsertAll(
                payload.pickedBookmarks.map {
                    PickedFileBookmarkEntity(
                        uri = it.uri,
                        displayName = it.displayName,
                        mimeType = it.mimeType,
                        category = it.category,
                        sizeBytes = it.sizeBytes,
                        lastModifiedMs = it.lastModifiedMs,
                        addedAtMs = it.addedAtMs,
                        origin = it.origin
                    )
                }
            )
        }
    }

    private suspend fun applyPreferences(dto: BackupPreferencesDto) {
        preferencesRepository.updatePlaybackSettings(
            decoderMode = runCatching { DecoderMode.valueOf(dto.decoderMode) }.getOrDefault(DecoderMode.AUTO),
            defaultSpeed = dto.defaultPlaybackSpeed,
            defaultAspect = runCatching { AspectRatioMode.valueOf(dto.defaultAspectRatio) }.getOrDefault(AspectRatioMode.FIT),
            autoPlayNext = dto.autoPlayNext,
            resumePlayback = dto.resumePlayback,
            autoRotate = dto.autoRotateEnabled,
            keepScreenOn = dto.keepScreenOn,
            screenTimeoutOverrideSeconds = dto.screenTimeoutOverrideSeconds,
            batterySaverMode = dto.batterySaverMode,
            lowMemoryMode = dto.lowMemoryMode
        )
        preferencesRepository.updateUiAndLibrarySettings(
            themeStyle = runCatching { PlayerThemeStyle.valueOf(dto.themeStyle) }.getOrDefault(PlayerThemeStyle.MIDNIGHT_CINEMA),
            viewLayoutMode = runCatching { ViewLayoutMode.valueOf(dto.viewLayoutMode) }.getOrDefault(ViewLayoutMode.GRID),
            sortField = runCatching { SortField.valueOf(dto.sortField) }.getOrDefault(SortField.DATE),
            sortOrder = runCatching { SortOrder.valueOf(dto.sortOrder) }.getOrDefault(SortOrder.DESC),
            showHiddenFolders = dto.showHiddenFolders,
            toolbarShowScreenshot = dto.toolbarShowScreenshot,
            toolbarShowFrameStep = dto.toolbarShowFrameStep,
            toolbarShowAbRepeat = dto.toolbarShowAbRepeat,
            toolbarShowAudioOnly = dto.toolbarShowAudioOnly,
            toolbarShowPip = dto.toolbarShowPip,
            sceneDetectionEnabled = dto.sceneDetectionEnabled
        )
        preferencesRepository.updateGestures(
            GestureConfig(
                swipeBrightnessEnabled = dto.swipeBrightnessEnabled,
                swipeVolumeEnabled = dto.swipeVolumeEnabled,
                horizontalSeekEnabled = dto.horizontalSeekEnabled,
                doubleTapSeekEnabled = dto.doubleTapSeekEnabled,
                doubleTapPlayPauseEnabled = dto.doubleTapPlayPauseEnabled,
                pinchToZoomEnabled = dto.pinchToZoomEnabled,
                longPressSpeedEnabled = dto.longPressSpeedEnabled,
                subtitleSwipeEnabled = dto.subtitleSwipeEnabled,
                gestureSensitivity = dto.gestureSensitivity,
                doubleTapSeekSeconds = dto.doubleTapSeekSeconds,
                longPressSpeedMultiplier = dto.longPressSpeedMultiplier,
                kidsLockEnabled = dto.kidsLockEnabled
            )
        )
        preferencesRepository.updateSubtitles(
            SubtitleStyleConfig(
                fontSizeSp = dto.subFontSizeSp,
                textColorArgb = dto.subTextColorArgb,
                backgroundColorArgb = dto.subBgColorArgb,
                edgeOutlineEnabled = dto.subEdgeOutline,
                bottomMarginFraction = dto.subBottomMarginFraction,
                encodingCharset = dto.subEncodingCharset,
                defaultDelayMs = dto.subDefaultDelayMs,
                autoDetectExternalSubtitles = dto.subAutoDetectExternal
            )
        )
        val bandList = dto.eqBandLevelsCsv.split(",").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(0, 0, 0, 0, 0) }
        preferencesRepository.updateAudioFx(
            AudioFxConfig(
                equalizerEnabled = dto.eqEnabled,
                presetName = dto.eqPresetName,
                bandLevelsMb = bandList,
                bassBoostStrength = dto.bassBoostStrength,
                virtualizerStrength = dto.virtualizerStrength,
                trebleBoostLevel = dto.trebleBoostLevel,
                volumeBoostPercent = dto.volumeBoostPercent,
                leftRightBalance = dto.leftRightBalance,
                monoAudioEnabled = dto.monoAudioEnabled,
                dialogueClarityEnabled = dto.dialogueClarityEnabled,
                audioNormalizationEnabled = dto.audioNormalizationEnabled,
                noiseReductionEnabled = dto.noiseReductionEnabled
            )
        )
        preferencesRepository.updatePrivacyFlags(
            biometricEnabled = dto.biometricEnabled,
            appLockTimeoutSeconds = dto.appLockTimeoutSeconds,
            lockScreenPrivacyEnabled = dto.lockScreenPrivacyEnabled,
            confirmBeforeSharingFiles = dto.confirmBeforeSharingFiles
        )
        preferencesRepository.updateManagementSettings(
            maxCacheLimitMb = dto.maxCacheLimitMb,
            autoCleanTempCache = dto.autoCleanTempCache,
            activityLogRetentionDays = dto.activityLogRetentionDays,
            autoBackupFrequencyDays = dto.autoBackupFrequencyDays
        )
    }

    private data class BuiltArchive(
        val header: BackupHeaderEnvelope,
        val fullBytes: ByteArray
    )

    private fun buildEncryptedEnvelope(
        magic: String,
        plainBytes: ByteArray,
        passphrase: String,
        createdAtMs: Long,
        includesVault: Boolean,
        summary: String
    ): BuiltArchive {
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val sha256 = sha256Hex(plainBytes)

        val header = BackupHeaderEnvelope(
            formatVersion = 1,
            iterations = VaultCrypto.DEFAULT_PBKDF2_ITERATIONS,
            saltHex = salt.joinToString("") { "%02x".format(it) },
            ivHex = iv.joinToString("") { "%02x".format(it) },
            payloadSha256 = sha256,
            createdAtMs = createdAtMs,
            appVersion = BuildConfig.VERSION_NAME,
            includesVault = includesVault,
            itemCountSummary = summary
        )
        val headerJsonBytes = json.encodeToString(header).toByteArray(Charsets.UTF_8)
        val keyBytes = deriveAesKeyBytes(passphrase, salt, header.iterations)
        val keySpec = SecretKeySpec(keyBytes, "AES")
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
                updateAAD(headerJsonBytes)
            }
            val ciphertext = cipher.doFinal(plainBytes)
            val baos = ByteArrayOutputStream()
            baos.write(magic.toByteArray(Charsets.UTF_8))
            baos.write(headerJsonBytes)
            baos.write('\n'.code)
            baos.write(ciphertext)
            BuiltArchive(header = header, fullBytes = baos.toByteArray())
        } finally {
            VaultCrypto.zeroize(keyBytes)
        }
    }

    private fun decryptEnvelope(
        rawBytes: ByteArray,
        passphrase: String,
        expectVault: Boolean
    ): Pair<BackupHeaderEnvelope, ByteArray> {
        require(passphrase.isNotEmpty()) { "Passphrase is required to decrypt backup" }
        val magicLineEnd = rawBytes.indexOf('\n'.code.toByte())
        require(magicLineEnd > 0) { "Unrecognized backup format (missing header)" }
        val magicLine = String(rawBytes, 0, magicLineEnd + 1, Charsets.UTF_8)
        val expectedMagic = if (expectVault) MAGIC_VAULT_V1 else MAGIC_APP_V1
        require(magicLine == expectedMagic) {
            if (expectVault && magicLine == MAGIC_APP_V1) {
                "This is a standard app backup (.pdbak), not a Portable Vault archive (.pdvaultbak)."
            } else if (!expectVault && magicLine == MAGIC_VAULT_V1) {
                "This is a Portable Vault archive (.pdvaultbak). Restore it from the Vault Backup card."
            } else {
                "Unsupported or corrupted backup file header"
            }
        }
        val headerLineEnd = rawBytes.indexOf('\n'.code.toByte(), startIndex = magicLineEnd + 1)
        require(headerLineEnd > magicLineEnd) { "Corrupt backup envelope header" }
        val headerJsonBytes = rawBytes.copyOfRange(magicLineEnd + 1, headerLineEnd)
        val header = json.decodeFromString<BackupHeaderEnvelope>(String(headerJsonBytes, Charsets.UTF_8))
        require(header.formatVersion == 1) { "Unsupported backup format version: ${header.formatVersion}" }
        require(header.includesVault == expectVault) { "Backup type mismatch" }

        require(header.iterations in MIN_PBKDF2_ITERATIONS..MAX_PBKDF2_ITERATIONS) {
            "Unsupported backup KDF iterations: ${header.iterations}"
        }

        val ciphertext = rawBytes.copyOfRange(headerLineEnd + 1, rawBytes.size)
        val salt = VaultCrypto.hexToBytes(header.saltHex)
        val iv = VaultCrypto.hexToBytes(header.ivHex)
        require(salt.size == 16 && iv.size == 12) {
            "Corrupt backup cryptographic header parameters"
        }
        val keyBytes = deriveAesKeyBytes(passphrase, salt, header.iterations)
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val plainBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
                updateAAD(headerJsonBytes)
            }
            cipher.doFinal(ciphertext)
        } catch (t: Throwable) {
            throw IllegalArgumentException("Incorrect passphrase or tampered/corrupt backup file", t)
        } finally {
            VaultCrypto.zeroize(keyBytes)
        }

        val actualSha = sha256Hex(plainBytes)
        require(
            MessageDigest.isEqual(
                actualSha.toByteArray(Charsets.UTF_8),
                header.payloadSha256.toByteArray(Charsets.UTF_8)
            )
        ) { "Backup SHA-256 integrity verification failed" }

        return header to plainBytes
    }

    private fun deriveAesKeyBytes(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations.coerceIn(MIN_PBKDF2_ITERATIONS, MAX_PBKDF2_ITERATIONS), 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            VaultCrypto.zeroize(chars)
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun readUriBytes(uri: Uri, maxBytes: Int = MAX_APP_BACKUP_BYTES): ByteArray {
        val inp = if (uri.scheme == "file" && uri.path != null) {
            val file = File(uri.path!!)
            require(file.exists()) { "Backup file not found at ${file.name}" }
            require(file.length() <= maxBytes) {
                "Backup archive exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)"
            }
            file.inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Cannot open selected backup file")
        }
        return inp.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                total += read
                require(total <= maxBytes) {
                    "Backup archive exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB)"
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun validatePassphrase(passphrase: String) {
        require(passphrase.length >= 6) {
            "Backup passphrase must be at least 6 characters long."
        }
    }

    private fun ByteArray.indexOf(target: Byte, startIndex: Int = 0): Int {
        for (i in startIndex until size) {
            if (this[i] == target) return i
        }
        return -1
    }

    private fun PlayerPreferences.toBackupDto() = BackupPreferencesDto(
        decoderMode = decoderMode.name,
        defaultPlaybackSpeed = defaultPlaybackSpeed,
        defaultAspectRatio = defaultAspectRatio.name,
        autoPlayNext = autoPlayNext,
        resumePlayback = resumePlayback,
        autoRotateEnabled = autoRotateEnabled,
        keepScreenOn = keepScreenOn,
        screenTimeoutOverrideSeconds = screenTimeoutOverrideSeconds,
        batterySaverMode = batterySaverMode,
        lowMemoryMode = lowMemoryMode,
        themeStyle = themeStyle.name,
        viewLayoutMode = viewLayoutMode.name,
        sortField = sortField.name,
        sortOrder = sortOrder.name,
        showHiddenFolders = showHiddenFolders,
        toolbarShowScreenshot = toolbarShowScreenshot,
        toolbarShowFrameStep = toolbarShowFrameStep,
        toolbarShowAbRepeat = toolbarShowAbRepeat,
        toolbarShowAudioOnly = toolbarShowAudioOnly,
        toolbarShowPip = toolbarShowPip,
        sceneDetectionEnabled = sceneDetectionEnabled,
        swipeBrightnessEnabled = gestures.swipeBrightnessEnabled,
        swipeVolumeEnabled = gestures.swipeVolumeEnabled,
        horizontalSeekEnabled = gestures.horizontalSeekEnabled,
        doubleTapSeekEnabled = gestures.doubleTapSeekEnabled,
        doubleTapPlayPauseEnabled = gestures.doubleTapPlayPauseEnabled,
        pinchToZoomEnabled = gestures.pinchToZoomEnabled,
        longPressSpeedEnabled = gestures.longPressSpeedEnabled,
        subtitleSwipeEnabled = gestures.subtitleSwipeEnabled,
        gestureSensitivity = gestures.gestureSensitivity,
        doubleTapSeekSeconds = gestures.doubleTapSeekSeconds,
        longPressSpeedMultiplier = gestures.longPressSpeedMultiplier,
        kidsLockEnabled = gestures.kidsLockEnabled,
        subFontSizeSp = subtitles.fontSizeSp,
        subTextColorArgb = subtitles.textColorArgb,
        subBgColorArgb = subtitles.backgroundColorArgb,
        subEdgeOutline = subtitles.edgeOutlineEnabled,
        subBottomMarginFraction = subtitles.bottomMarginFraction,
        subEncodingCharset = subtitles.encodingCharset,
        subDefaultDelayMs = subtitles.defaultDelayMs,
        subAutoDetectExternal = subtitles.autoDetectExternalSubtitles,
        eqEnabled = audioFx.equalizerEnabled,
        eqPresetName = audioFx.presetName,
        eqBandLevelsCsv = audioFx.bandLevelsMb.joinToString(","),
        bassBoostStrength = audioFx.bassBoostStrength,
        virtualizerStrength = audioFx.virtualizerStrength,
        trebleBoostLevel = audioFx.trebleBoostLevel,
        volumeBoostPercent = audioFx.volumeBoostPercent,
        leftRightBalance = audioFx.leftRightBalance,
        monoAudioEnabled = audioFx.monoAudioEnabled,
        dialogueClarityEnabled = audioFx.dialogueClarityEnabled,
        audioNormalizationEnabled = audioFx.audioNormalizationEnabled,
        noiseReductionEnabled = audioFx.noiseReductionEnabled,
        biometricEnabled = privacy.biometricEnabled,
        appLockTimeoutSeconds = privacy.appLockTimeoutSeconds,
        lockScreenPrivacyEnabled = privacy.lockScreenPrivacyEnabled,
        confirmBeforeSharingFiles = privacy.confirmBeforeSharingFiles,
        maxCacheLimitMb = management.maxCacheLimitMb,
        autoCleanTempCache = management.autoCleanTempCache,
        activityLogRetentionDays = management.activityLogRetentionDays,
        autoBackupFrequencyDays = management.autoBackupFrequencyDays
    )

    companion object {
        private const val MAGIC_APP_V1 = "PDBK_V1\n"
        private const val MAGIC_VAULT_V1 = "PDVB_V1\n"
        const val MAX_APP_BACKUP_BYTES = 64 * 1024 * 1024
        const val MAX_VAULT_BACKUP_BYTES = 128 * 1024 * 1024
        private const val MIN_PBKDF2_ITERATIONS = 10_000
        private const val MAX_PBKDF2_ITERATIONS = 500_000
    }
}
