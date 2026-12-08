package com.example.data.local.scanner

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.db.RecentlyDeletedDao
import com.example.data.local.db.RecentlyDeletedEntity
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed class DeleteOutcome {
    data object Deleted : DeleteOutcome()
    data class RequiresSystemConfirmation(val intentSender: IntentSender, val pendingTrashId: Long?) : DeleteOutcome()
    data class Failed(val message: String) : DeleteOutcome()
}

class FileOperationsManager(
    private val context: Context,
    private val recentlyDeletedDao: RecentlyDeletedDao
) {
    private val trashDir: File by lazy {
        File(context.filesDir, "recently_deleted").apply {
            if (!exists()) mkdirs()
            File(this, ".nomedia").apply { if (!exists()) createNewFile() }
        }
    }

    suspend fun renameMedia(item: MediaItemModel, newDisplayName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sanitized = newDisplayName.trim().ifBlank {
                    throw IllegalArgumentException("Filename cannot be empty")
                }
                if (DocumentsContract.isDocumentUri(context, item.uri)) {
                    DocumentsContract.renameDocument(context.contentResolver, item.uri, sanitized)
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, sanitized)
                    }
                    val updated = context.contentResolver.update(item.uri, values, null, null)
                    if (updated <= 0) {
                        throw SecurityException("System denied renaming this external file (Scoped Storage)")
                    }
                }
                Unit
            }
        }

    suspend fun copyMediaToAppCollection(
        item: MediaItemModel,
        targetFolderSubpath: String = "PD Player"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val isAudio = item.mediaType == MediaType.AUDIO
            val collection = if (isAudio) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val baseDir = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            val relPath = "$baseDir/${targetFolderSubpath.trim('/')}"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType.ifBlank { if (isAudio) "audio/*" else "video/*" })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val destUri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("Could not create destination MediaStore item")
            try {
                val inputStream = context.contentResolver.openInputStream(item.uri)
                    ?: throw IllegalStateException("Could not open source file")
                inputStream.use { input ->
                    val outputStream = context.contentResolver.openOutputStream(destUri)
                        ?: throw IllegalStateException("Could not open destination output stream")
                    outputStream.use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(destUri, values, null, null)
                }
                destUri
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(destUri, null, null) }
                throw t
            }
        }
    }

    /**
     * Stages a safe recovery copy in `filesDir/recently_deleted/` before deleting the original URI.
     * On Android 11+ (R+), if the app doesn't own the MediaStore item, returns [DeleteOutcome.RequiresSystemConfirmation].
     */
    suspend fun moveToTrashOrDelete(item: MediaItemModel, keepRecoveryCopy: Boolean = true): DeleteOutcome =
        withContext(Dispatchers.IO) {
            var stagedTrashId: Long? = null
            if (keepRecoveryCopy && item.sizeBytes in 1L..(250L * 1024L * 1024L)) {
                runCatching {
                    val trashName = "trash_${UUID.randomUUID()}_${item.displayName}"
                    val destFile = File(trashDir, trashName)
                    val srcStream = context.contentResolver.openInputStream(item.uri)
                    if (srcStream == null) {
                        destFile.delete()
                    } else {
                        srcStream.use { input ->
                            FileOutputStream(destFile).use { out ->
                                input.copyTo(out, bufferSize = 64 * 1024)
                            }
                        }
                        if (destFile.exists() && destFile.length() > 0) {
                            stagedTrashId = recentlyDeletedDao.insertDeleted(
                                RecentlyDeletedEntity(
                                    originalDisplayName = item.displayName,
                                    mimeType = item.mimeType.ifBlank {
                                        if (item.mediaType == MediaType.AUDIO) "audio/*" else "video/*"
                                    },
                                    trashFileName = trashName,
                                    mediaType = item.mediaType.name,
                                    durationMs = item.durationMs,
                                    sizeBytes = destFile.length(),
                                    deletedAt = System.currentTimeMillis(),
                                    originalUri = item.uri.toString()
                                )
                            )
                        } else {
                            destFile.delete()
                        }
                    }
                }
            }

            try {
                if (DocumentsContract.isDocumentUri(context, item.uri)) {
                    val deleted = DocumentsContract.deleteDocument(context.contentResolver, item.uri)
                    if (!deleted) {
                        stagedTrashId?.let { rollbackStagedTrash(it) }
                    }
                    return@withContext if (deleted) DeleteOutcome.Deleted else DeleteOutcome.Failed("Document delete rejected")
                }
                val rows = context.contentResolver.delete(item.uri, null, null)
                if (rows > 0) {
                    DeleteOutcome.Deleted
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(
                            context.contentResolver,
                            listOf(item.uri)
                        )
                        DeleteOutcome.RequiresSystemConfirmation(pendingIntent.intentSender, stagedTrashId)
                    } else {
                        stagedTrashId?.let { rollbackStagedTrash(it) }
                        DeleteOutcome.Failed("Could not delete item")
                    }
                }
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(
                        context.contentResolver,
                        listOf(item.uri)
                    )
                    DeleteOutcome.RequiresSystemConfirmation(pendingIntent.intentSender, stagedTrashId)
                } else {
                    stagedTrashId?.let { rollbackStagedTrash(it) }
                    DeleteOutcome.Failed(sec.message ?: "Permission denied")
                }
            } catch (e: Exception) {
                stagedTrashId?.let { rollbackStagedTrash(it) }
                DeleteOutcome.Failed(e.message ?: "Delete failed")
            }
        }

    /**
     * Permanently deletes a batch of original items (without staging Trash copies),
     * combining any scoped-storage confirmations on Android 11+ into a single system prompt.
     */
    suspend fun deleteMultipleWithoutTrash(items: List<MediaItemModel>): DeleteOutcome =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext DeleteOutcome.Deleted
            val pendingConfirmUris = mutableListOf<Uri>()
            var deletedAny = false

            for (item in items) {
                runCatching {
                    if (DocumentsContract.isDocumentUri(context, item.uri)) {
                        if (DocumentsContract.deleteDocument(context.contentResolver, item.uri)) {
                            deletedAny = true
                        }
                    } else {
                        val rows = context.contentResolver.delete(item.uri, null, null)
                        if (rows > 0) {
                            deletedAny = true
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            pendingConfirmUris.add(item.uri)
                        }
                    }
                }.onFailure { err ->
                    if (err is SecurityException && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        pendingConfirmUris.add(item.uri)
                    }
                }
            }

            if (pendingConfirmUris.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent = MediaStore.createDeleteRequest(
                    context.contentResolver,
                    pendingConfirmUris
                )
                DeleteOutcome.RequiresSystemConfirmation(pendingIntent.intentSender, null)
            } else if (deletedAny) {
                DeleteOutcome.Deleted
            } else {
                DeleteOutcome.Failed("Could not remove original media files")
            }
        }

    suspend fun rollbackStagedTrash(trashId: Long) = withContext(Dispatchers.IO) {
        val entry = recentlyDeletedDao.getById(trashId) ?: return@withContext
        File(trashDir, entry.trashFileName).delete()
        recentlyDeletedDao.deleteEntry(trashId)
    }

    suspend fun restoreFromTrash(trashId: Long): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val entry = recentlyDeletedDao.getById(trashId)
                ?: throw IllegalArgumentException("Deleted item not found")
            val file = File(trashDir, entry.trashFileName)
            check(file.exists()) { "Recovery file missing" }

            val isAudio = entry.mediaType == MediaType.AUDIO.name
            val collection = if (isAudio) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val relPath = if (isAudio) "${Environment.DIRECTORY_MUSIC}/PD Player Restored"
            else "${Environment.DIRECTORY_MOVIES}/PD Player Restored"

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, entry.originalDisplayName)
                put(MediaStore.MediaColumns.MIME_TYPE, entry.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val destUri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("Failed to restore to MediaStore")
            try {
                file.inputStream().use { input ->
                    val output = context.contentResolver.openOutputStream(destUri)
                        ?: throw IllegalStateException("Failed to open destination stream during restore")
                    output.use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(destUri, values, null, null)
                }

                file.delete()
                recentlyDeletedDao.deleteEntry(trashId)
                destUri
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(destUri, null, null) }
                throw t
            }
        }
    }

    suspend fun permanentlyDeleteTrashItem(trashId: Long) = withContext(Dispatchers.IO) {
        val entry = recentlyDeletedDao.getById(trashId) ?: return@withContext
        File(trashDir, entry.trashFileName).delete()
        recentlyDeletedDao.deleteEntry(trashId)
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        trashDir.listFiles()?.forEach { file ->
            if (file.name != ".nomedia") file.delete()
        }
        recentlyDeletedDao.clearAll()
    }

    fun buildShareIntent(item: MediaItemModel): Intent {
        require(!item.isPrivate && item.uri.scheme != "pdvault") {
            "Encrypted Private Vault items cannot be shared directly; export from Vault first"
        }
        val shareUri = if (item.uri.scheme == "file" && item.absolutePath != null) {
            val sharedDir = File(context.cacheDir, "shared_media").apply {
                if (!exists()) mkdirs()
            }
            val source = File(item.absolutePath)
            val safeName = sanitizeShareFileName(item.displayName)
            val stagedFile = File(sharedDir, safeName)
            require(stagedFile.canonicalPath.startsWith(sharedDir.canonicalPath + File.separator)) {
                "Invalid share staging path"
            }
            if (source.canonicalPath != stagedFile.canonicalPath && source.exists()) {
                source.inputStream().use { inp ->
                    stagedFile.outputStream().use { out -> inp.copyTo(out, 64 * 1024) }
                }
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                stagedFile
            )
        } else {
            item.uri
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildSharePositionIntent(item: MediaItemModel, positionMs: Long): Intent {
        require(!item.isPrivate && item.uri.scheme != "pdvault") {
            "Encrypted Private Vault items cannot be shared"
        }
        val sec = positionMs / 1000L
        val mins = sec / 60L
        val rem = sec % 60L
        val formatted = "%d:%02d".format(mins, rem)
        val text = "Watching \"${item.title}\" at $formatted in PD Player"
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }

    companion object {
        fun sanitizeShareFileName(displayName: String): String =
            displayName
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .replace(Regex("\\.{2,}"), ".")
                .trim('.')
                .ifBlank { "media_item" }
    }
}
