package com.example.data.local.scanner

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.data.local.db.PickedFileBookmarkDao
import com.example.data.local.db.PickedFileBookmarkEntity
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.diagnostics.ActivityStatus
import com.example.domain.model.FileOrigin
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PersonalFileCategory
import com.example.domain.model.PersonalFileItem
import com.example.domain.model.PersonalFolderEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class PersonalFileManager(
    private val context: Context,
    private val bookmarkDao: PickedFileBookmarkDao,
    private val fileOps: FileOperationsManager,
    private val activityLogger: ActivityLogger
) {
    val bookmarksFlow: Flow<List<PickedFileBookmarkEntity>> = bookmarkDao.observeAllBookmarks()

    suspend fun scanDownloads(): List<PersonalFileItem> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext emptyList()
        val result = mutableListOf<PersonalFileItem>()
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.MIME_TYPE,
            MediaStore.Downloads.SIZE,
            MediaStore.Downloads.DATE_MODIFIED,
            MediaStore.Downloads.RELATIVE_PATH
        )
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Downloads.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Downloads.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Downloads.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                val relCol = cursor.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val displayName = cursor.safeString(nameCol) ?: "Download_$id"
                    val mime = cursor.safeString(mimeCol) ?: ""
                    val relPath = cursor.safeString(relCol)?.trimEnd('/') ?: Environment.DIRECTORY_DOWNLOADS
                    val resolvedCategory = classifyCategory(displayName, mime, defaultCat = PersonalFileCategory.DOCUMENTS)
                    val playable = toPlayableMediaIfApplicable(
                        id = id,
                        uri = uri,
                        displayName = displayName,
                        mime = mime,
                        sizeBytes = cursor.safeLong(sizeCol),
                        lastModMs = cursor.safeLong(modCol) * 1000L,
                        folderName = "Downloads",
                        folderPath = relPath
                    )
                    result.add(
                        PersonalFileItem(
                            uri = uri,
                            displayName = displayName,
                            title = displayName.substringBeforeLast('.').ifBlank { displayName },
                            mimeType = mime,
                            category = resolvedCategory,
                            origin = FileOrigin.DOWNLOADS,
                            sizeBytes = cursor.safeLong(sizeCol),
                            lastModifiedMs = cursor.safeLong(modCol) * 1000L,
                            durationMs = playable?.durationMs ?: 0L,
                            folderName = "Downloads",
                            folderPath = relPath,
                            playableMedia = playable
                        )
                    )
                }
            }
        }
        result
    }

    /**
     * Scans a user-authorized SAF directory tree recursively (bounded depth & count)
     * across ALL file categories (Videos, Photos, Audio, Documents/Archives).
     */
    suspend fun scanAllDocumentTree(
        treeUri: Uri,
        maxDepth: Int = 3,
        maxItems: Int = 1000
    ): List<PersonalFileItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<PersonalFileItem>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext emptyList()
        val folderDisplayName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Picked Folder" }

        suspend fun walk(parentDocId: String, currentFolderName: String, depth: Int) {
            if (depth > maxDepth || items.size >= maxItems) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext() && items.size < maxItems) {
                        currentCoroutineContext().ensureActive()
                        val docId = cursor.safeString(idCol) ?: continue
                        val name = cursor.safeString(nameCol) ?: docId
                        if (name.startsWith(".")) continue
                        val mime = cursor.safeString(mimeCol) ?: ""

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, name, depth + 1)
                            continue
                        }

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val size = cursor.safeLong(sizeCol)
                        val lastMod = cursor.safeLong(modCol)
                        val cat = classifyCategory(name, mime, defaultCat = PersonalFileCategory.DOCUMENTS)
                        val playable = toPlayableMediaIfApplicable(
                            id = docUri.toString().hashCode().toLong(),
                            uri = docUri,
                            displayName = name,
                            mime = mime,
                            sizeBytes = size,
                            lastModMs = lastMod,
                            folderName = currentFolderName,
                            folderPath = treeUri.toString()
                        )
                        items.add(
                            PersonalFileItem(
                                uri = docUri,
                                displayName = name,
                                title = name.substringBeforeLast('.').ifBlank { name },
                                mimeType = mime,
                                category = cat,
                                origin = FileOrigin.SAF_TREE,
                                sizeBytes = size,
                                lastModifiedMs = lastMod,
                                durationMs = playable?.durationMs ?: 0L,
                                folderName = currentFolderName,
                                folderPath = treeUri.toString(),
                                playableMedia = playable
                            )
                        )
                    }
                }
            }
        }

        walk(rootDocId, folderDisplayName, 0)
        items
    }

    suspend fun bookmarkPickedPhotos(uris: List<Uri>): List<PickedFileBookmarkEntity> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext emptyList()
        val entities = uris.mapNotNull { uri ->
            resolveBookmarkEntity(uri, FileOrigin.PHOTO_PICKER)
        }
        if (entities.isNotEmpty()) {
            bookmarkDao.upsertAll(entities)
            activityLogger.log(
                operation = "PICK_PHOTOS",
                provider = "Android Photo Picker",
                fileRef = "${entities.size} photo(s)",
                status = ActivityStatus.SUCCESS,
                summary = "Added ${entities.size} zero-permission photo item(s)"
            )
        }
        entities
    }

    suspend fun bookmarkPickedDocuments(uris: List<Uri>): List<PickedFileBookmarkEntity> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext emptyList()
        val entities = uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            resolveBookmarkEntity(uri, FileOrigin.SAF_DOCUMENT)
        }
        if (entities.isNotEmpty()) {
            bookmarkDao.upsertAll(entities)
            activityLogger.log(
                operation = "PICK_DOCUMENT",
                provider = "SAF Document Picker",
                fileRef = if (entities.size == 1) entities.first().displayName else "${entities.size} document(s)",
                status = ActivityStatus.SUCCESS,
                summary = "Bookmarked ${entities.size} user-selected document(s)"
            )
        }
        entities
    }

    suspend fun bookmarkSafTree(treeUri: Uri, scannedCount: Int) = withContext(Dispatchers.IO) {
        val label = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }
            .getOrNull()
            ?.substringAfterLast(':')
            ?.substringAfterLast('/')
            ?.ifBlank { "Picked Folder" } ?: "Picked Folder"
        bookmarkDao.upsertBookmark(
            PickedFileBookmarkEntity(
                uri = treeUri.toString(),
                displayName = label,
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                category = "SAF_TREE",
                sizeBytes = 0L,
                lastModifiedMs = System.currentTimeMillis(),
                addedAtMs = System.currentTimeMillis(),
                origin = FileOrigin.SAF_TREE.name
            )
        )
        activityLogger.log(
            operation = "SAF_TREE",
            provider = "SAF Folder Access",
            fileRef = label,
            status = ActivityStatus.SUCCESS,
            summary = "Authorized folder \"$label\" ($scannedCount files indexed)"
        )
    }

    suspend fun removeBookmark(uriString: String) = withContext(Dispatchers.IO) {
        bookmarkDao.deleteBookmark(uriString)
    }

    fun buildUnifiedFiles(
        videos: List<MediaItemModel>,
        audios: List<MediaItemModel>,
        downloads: List<PersonalFileItem>,
        safTreeFiles: List<PersonalFileItem>,
        bookmarks: List<PickedFileBookmarkEntity>,
        favoriteUris: Set<String>
    ): List<PersonalFileItem> {
        val seen = LinkedHashMap<String, PersonalFileItem>()

        videos.filter { !it.isPrivate && !it.isNetworkStream }.forEach { item ->
            val key = item.uri.toString()
            seen[key] = PersonalFileItem(
                uri = item.uri,
                displayName = item.displayName,
                title = item.title,
                mimeType = item.mimeType.ifBlank { "video/*" },
                category = PersonalFileCategory.VIDEOS,
                origin = FileOrigin.MEDIA_STORE,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.dateAddedSec * 1000L,
                durationMs = item.durationMs,
                width = item.width,
                height = item.height,
                folderName = item.folderName,
                folderPath = item.folderPath,
                isFavorite = key in favoriteUris,
                playableMedia = item
            )
        }

        audios.filter { !it.isPrivate && !it.isNetworkStream }.forEach { item ->
            val key = item.uri.toString()
            seen[key] = PersonalFileItem(
                uri = item.uri,
                displayName = item.displayName,
                title = item.title,
                mimeType = item.mimeType.ifBlank { "audio/*" },
                category = PersonalFileCategory.AUDIO,
                origin = FileOrigin.MEDIA_STORE,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.dateAddedSec * 1000L,
                durationMs = item.durationMs,
                folderName = item.folderName,
                folderPath = item.folderPath,
                isFavorite = key in favoriteUris,
                playableMedia = item
            )
        }

        downloads.forEach { dl ->
            val key = dl.uri.toString()
            seen.putIfAbsent(key, dl.copy(isFavorite = key in favoriteUris))
        }

        safTreeFiles.forEach { sf ->
            val key = sf.uri.toString()
            seen.putIfAbsent(key, sf.copy(isFavorite = key in favoriteUris))
        }

        bookmarks.filter { it.category != "SAF_TREE" }.forEach { bm ->
            val key = bm.uri
            if (!seen.containsKey(key)) {
                val parsedUri = Uri.parse(bm.uri)
                val cat = runCatching { PersonalFileCategory.valueOf(bm.category) }
                    .getOrDefault(classifyCategory(bm.displayName, bm.mimeType, PersonalFileCategory.DOCUMENTS))
                val origin = runCatching { FileOrigin.valueOf(bm.origin) }.getOrDefault(FileOrigin.SAF_DOCUMENT)
                val playable = toPlayableMediaIfApplicable(
                    id = key.hashCode().toLong(),
                    uri = parsedUri,
                    displayName = bm.displayName,
                    mime = bm.mimeType,
                    sizeBytes = bm.sizeBytes,
                    lastModMs = bm.lastModifiedMs,
                    folderName = origin.label,
                    folderPath = key
                )
                seen[key] = PersonalFileItem(
                    uri = parsedUri,
                    displayName = bm.displayName,
                    title = bm.displayName.substringBeforeLast('.').ifBlank { bm.displayName },
                    mimeType = bm.mimeType,
                    category = cat,
                    origin = origin,
                    sizeBytes = bm.sizeBytes,
                    lastModifiedMs = bm.lastModifiedMs,
                    durationMs = playable?.durationMs ?: 0L,
                    folderName = origin.label,
                    folderPath = origin.name,
                    isFavorite = key in favoriteUris,
                    playableMedia = playable
                )
            }
        }

        return seen.values.sortedByDescending { it.lastModifiedMs }
    }

    fun buildFoldersSummary(
        files: List<PersonalFileItem>,
        bookmarks: List<PickedFileBookmarkEntity>
    ): List<PersonalFolderEntry> {
        val safTreePaths = bookmarks.filter { it.category == "SAF_TREE" }.map { it.uri }.toSet()
        return files
            .filter { it.folderPath.isNotBlank() }
            .groupBy { it.folderPath }
            .map { (path, group) ->
                PersonalFolderEntry(
                    path = path,
                    name = group.first().folderName.ifBlank { path.substringAfterLast('/') },
                    fileCount = group.size,
                    totalSizeBytes = group.sumOf { it.sizeBytes },
                    latestModifiedMs = group.maxOfOrNull { it.lastModifiedMs } ?: 0L,
                    isSafTree = path in safTreePaths
                )
            }
            .sortedByDescending { it.latestModifiedMs }
    }

    suspend fun renameFile(item: PersonalFileItem, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val sanitized = newName.trim()
        if (sanitized.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Filename cannot be empty"))
        }
        val res = runCatching {
            if (DocumentsContract.isDocumentUri(context, item.uri)) {
                DocumentsContract.renameDocument(context.contentResolver, item.uri, sanitized)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, sanitized)
                }
                val rows = context.contentResolver.update(item.uri, values, null, null)
                if (rows <= 0) {
                    throw SecurityException("System denied renaming external file (Scoped Storage)")
                }
            }
            Unit
        }
        res.onSuccess {
            activityLogger.log(
                operation = "FILE_RENAME",
                provider = item.origin.label,
                fileRef = sanitized,
                status = ActivityStatus.SUCCESS,
                summary = "Renamed file to \"$sanitized\""
            )
        }.onFailure { err ->
            activityLogger.log(
                operation = "FILE_RENAME",
                provider = item.origin.label,
                fileRef = item.displayName,
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Rename failed",
                recoveryAction = "Use SAF document picker or rename within app-owned folder."
            )
        }
        res
    }

    suspend fun copyFileToAppCollection(item: PersonalFileItem): Result<String> = withContext(Dispatchers.IO) {
        val media = item.playableMedia
        if (media != null) {
            return@withContext fileOps.copyMediaToAppCollection(media).map {
                activityLogger.log(
                    operation = "FILE_COPY",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.SUCCESS,
                    summary = "Copied media to PD Player collection"
                )
                "Copied to PD Player collection"
            }.onFailure { err ->
                activityLogger.log(
                    operation = "FILE_COPY",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.FAILED,
                    errorCategory = err::class.java.simpleName,
                    summary = err.message ?: "Copy failed",
                    recoveryAction = "Check available device storage and retry."
                )
            }
        }

        val res = runCatching {
            val safeName = item.displayName.replace(Regex("""[^A-Za-z0-9._ -]"""), "_").ifBlank { "file_copy" }
            if (item.category == PersonalFileCategory.PHOTOS) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType.ifBlank { "image/*" })
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PD Player")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val destUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create MediaStore image entry")
                copyStreamsAndFinalize(item.uri, destUri, values)
                "Saved copy to Pictures/PD Player"
            } else {
                val docsDir = File(context.filesDir, "saved_documents").apply {
                    if (!exists()) mkdirs()
                }
                val dest = File(docsDir, safeName)
                val inp = context.contentResolver.openInputStream(item.uri)
                    ?: throw IllegalStateException("Cannot read source file")
                inp.use { src ->
                    dest.outputStream().use { out -> src.copyTo(out, 64 * 1024) }
                }
                bookmarkDao.upsertBookmark(
                    PickedFileBookmarkEntity(
                        uri = Uri.fromFile(dest).toString(),
                        displayName = dest.name,
                        mimeType = item.mimeType.ifBlank { "application/octet-stream" },
                        category = PersonalFileCategory.DOCUMENTS.name,
                        sizeBytes = dest.length(),
                        lastModifiedMs = System.currentTimeMillis(),
                        addedAtMs = System.currentTimeMillis(),
                        origin = FileOrigin.SAF_DOCUMENT.name
                    )
                )
                "Saved copy to app documents"
            }
        }
        res.onSuccess { msg ->
            activityLogger.log(
                operation = "FILE_COPY",
                provider = item.origin.label,
                fileRef = item.displayName,
                status = ActivityStatus.SUCCESS,
                summary = msg
            )
        }.onFailure { err ->
            activityLogger.log(
                operation = "FILE_COPY",
                provider = item.origin.label,
                fileRef = item.displayName,
                status = ActivityStatus.FAILED,
                errorCategory = err::class.java.simpleName,
                summary = err.message ?: "Copy failed",
                recoveryAction = "Ensure source file still exists and storage has free space."
            )
        }
        res
    }

    private fun copyStreamsAndFinalize(srcUri: Uri, destUri: Uri, values: ContentValues) {
        try {
            val inp = context.contentResolver.openInputStream(srcUri)
                ?: throw IllegalStateException("Cannot open source stream")
            inp.use { src ->
                val out = context.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Cannot open destination stream")
                out.use { dst -> src.copyTo(dst, 64 * 1024) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(destUri, values, null, null)
            }
        } catch (t: Throwable) {
            runCatching { context.contentResolver.delete(destUri, null, null) }
            throw t
        }
    }

    fun buildShareIntent(item: PersonalFileItem): Intent {
        require(item.uri.scheme != "pdvault") {
            "Encrypted Private Vault items cannot be shared directly."
        }
        val shareUri = if (item.uri.scheme == "file" && item.uri.path != null) {
            val sharedDir = File(context.cacheDir, "shared_media").apply {
                if (!exists()) mkdirs()
            }
            val source = File(item.uri.path!!)
            val safeName = FileOperationsManager.sanitizeShareFileName(item.displayName)
            val staged = File(sharedDir, safeName)
            require(staged.canonicalPath.startsWith(sharedDir.canonicalPath + File.separator)) {
                "Invalid share staging path"
            }
            if (source.canonicalPath != staged.canonicalPath && source.exists()) {
                source.inputStream().use { inp -> staged.outputStream().use { out -> inp.copyTo(out, 64 * 1024) } }
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", staged)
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

    private fun resolveBookmarkEntity(uri: Uri, origin: FileOrigin): PickedFileBookmarkEntity? {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Picked File"
        var size = 0L
        var lastMod = System.currentTimeMillis()
        val mime = context.contentResolver.getType(uri) ?: ""
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                    if (modIdx >= 0 && !c.isNull(modIdx)) lastMod = c.getLong(modIdx)
                }
            }
        }
        val defaultCat = if (origin == FileOrigin.PHOTO_PICKER) PersonalFileCategory.PHOTOS else PersonalFileCategory.DOCUMENTS
        val category = classifyCategory(displayName, mime, defaultCat)
        return PickedFileBookmarkEntity(
            uri = uri.toString(),
            displayName = displayName,
            mimeType = mime.ifBlank { inferMimeFromExtension(displayName) },
            category = category.name,
            sizeBytes = size,
            lastModifiedMs = lastMod,
            addedAtMs = System.currentTimeMillis(),
            origin = origin.name
        )
    }

    private fun toPlayableMediaIfApplicable(
        id: Long,
        uri: Uri,
        displayName: String,
        mime: String,
        sizeBytes: Long,
        lastModMs: Long,
        folderName: String,
        folderPath: String
    ): MediaItemModel? {
        val isVideo = mime.startsWith("video/") || MediaStoreScanner.hasVideoExtension(displayName)
        val isAudio = mime.startsWith("audio/") || MediaStoreScanner.hasAudioExtension(displayName)
        if (!isVideo && !isAudio) return null
        return MediaItemModel(
            id = id,
            uri = uri,
            title = displayName.substringBeforeLast('.').ifBlank { displayName },
            displayName = displayName,
            mediaType = if (isAudio) MediaType.AUDIO else MediaType.VIDEO,
            folderName = folderName,
            folderPath = folderPath,
            absolutePath = null,
            durationMs = 0L,
            sizeBytes = sizeBytes,
            dateAddedSec = lastModMs / 1000L,
            mimeType = mime.ifBlank { if (isAudio) "audio/*" else "video/*" }
        )
    }

    private fun Cursor.safeString(index: Int): String? =
        if (index >= 0 && !isNull(index)) getString(index) else null

    private fun Cursor.safeLong(index: Int): Long =
        if (index >= 0 && !isNull(index)) getLong(index) else 0L

    companion object {
        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif")

        fun classifyCategory(
            name: String,
            mimeType: String,
            defaultCat: PersonalFileCategory = PersonalFileCategory.DOCUMENTS
        ): PersonalFileCategory {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                mimeType.startsWith("video/") || MediaStoreScanner.hasVideoExtension(name) -> PersonalFileCategory.VIDEOS
                mimeType.startsWith("audio/") || MediaStoreScanner.hasAudioExtension(name) -> PersonalFileCategory.AUDIO
                mimeType.startsWith("image/") || ext in IMAGE_EXTS -> PersonalFileCategory.PHOTOS
                mimeType.isNotBlank() || ext.isNotBlank() -> PersonalFileCategory.DOCUMENTS
                else -> defaultCat
            }
        }

        fun inferMimeFromExtension(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "txt", "log", "md" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "zip" -> "application/zip"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            else -> "application/octet-stream"
        }
    }
}
