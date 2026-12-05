package com.example.data.local.scanner

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FolderModel
import com.example.domain.model.MediaInspectorInfo
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

class MediaStoreScanner(private val context: Context) {

    fun getMediaStoreVersion(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL) }.getOrNull()
    } else {
        null
    }

    suspend fun scanVideos(): List<MediaItemModel> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaItemModel>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.TITLE)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            @Suppress("DEPRECATION")
            add(MediaStore.Video.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val displayName = cursor.safeString(nameCol) ?: "Video_$id"
                    val title = cursor.safeString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val absPath = cursor.safeString(dataCol)
                    val relPath = if (relPathCol >= 0) cursor.safeString(relPathCol) else null
                    val folderPath = absPath?.let { File(it).parent }
                        ?: relPath?.trimEnd('/')
                        ?: "Internal"
                    val folderName = cursor.safeString(bucketCol)
                        ?: folderPath.substringAfterLast('/').ifBlank { "Internal" }

                    result.add(
                        MediaItemModel(
                            id = id,
                            uri = uri,
                            title = title,
                            displayName = displayName,
                            mediaType = MediaType.VIDEO,
                            folderName = folderName,
                            folderPath = folderPath,
                            absolutePath = absPath,
                            durationMs = cursor.safeLong(durCol),
                            sizeBytes = cursor.safeLong(sizeCol),
                            dateAddedSec = cursor.safeLong(dateCol),
                            width = cursor.safeInt(widthCol),
                            height = cursor.safeInt(heightCol),
                            mimeType = cursor.safeString(mimeCol) ?: "video/*"
                        )
                    )
                }
            }
        }
        result
    }

    suspend fun scanAudio(): List<MediaItemModel> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaItemModel>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            @Suppress("DEPRECATION")
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} > 1000",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else -1
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val displayName = cursor.safeString(nameCol) ?: "Audio_$id"
                    val title = cursor.safeString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val absPath = cursor.safeString(dataCol)
                    val relPath = if (relPathCol >= 0) cursor.safeString(relPathCol) else null
                    val folderPath = absPath?.let { File(it).parent }
                        ?: relPath?.trimEnd('/')
                        ?: "Music"
                    val folderName = (if (bucketCol >= 0) cursor.safeString(bucketCol) else null)
                        ?: folderPath.substringAfterLast('/').ifBlank { "Music" }

                    result.add(
                        MediaItemModel(
                            id = id,
                            uri = uri,
                            title = title,
                            displayName = displayName,
                            mediaType = MediaType.AUDIO,
                            folderName = folderName,
                            folderPath = folderPath,
                            absolutePath = absPath,
                            durationMs = cursor.safeLong(durCol),
                            sizeBytes = cursor.safeLong(sizeCol),
                            dateAddedSec = cursor.safeLong(dateCol),
                            mimeType = cursor.safeString(mimeCol) ?: "audio/*",
                            artist = cursor.safeString(artistCol)?.takeIf { it != "<unknown>" },
                            album = cursor.safeString(albumCol)?.takeIf { it != "<unknown>" },
                            albumId = cursor.safeLong(albumIdCol).takeIf { it > 0 }
                        )
                    )
                }
            }
        }
        result
    }

    /**
     * Zero-permission Storage Access Framework tree scan for user-selected folders.
     */
    suspend fun scanDocumentTree(treeUri: Uri): List<MediaItemModel> = withContext(Dispatchers.IO) {
        val items = mutableListOf<MediaItemModel>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri)
        )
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

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val docId = cursor.safeString(idCol) ?: continue
                    val name = cursor.safeString(nameCol) ?: docId
                    val mime = cursor.safeString(mimeCol) ?: ""
                    val isVideo = mime.startsWith("video/") || hasVideoExtension(name)
                    val isAudio = mime.startsWith("audio/") || hasAudioExtension(name)
                    if (!isVideo && !isAudio) continue

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    items.add(
                        MediaItemModel(
                            id = docUri.toString().hashCode().toLong(),
                            uri = docUri,
                            title = name.substringBeforeLast('.'),
                            displayName = name,
                            mediaType = if (isVideo) MediaType.VIDEO else MediaType.AUDIO,
                            folderName = "Picked Folder",
                            folderPath = treeUri.toString(),
                            absolutePath = null,
                            durationMs = 0L,
                            sizeBytes = cursor.safeLong(sizeCol),
                            dateAddedSec = cursor.safeLong(modCol) / 1000L,
                            mimeType = mime
                        )
                    )
                }
            }
        }
        items
    }

    suspend fun resolveSinglePickedUri(uri: Uri): MediaItemModel? = withContext(Dispatchers.IO) {
        var displayName = uri.lastPathSegment ?: "Picked Media"
        var size = 0L
        val mime = context.contentResolver.getType(uri) ?: ""
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                }
            }
        }
        val isAudio = mime.startsWith("audio/") || hasAudioExtension(displayName)
        var durationMs = 0L
        var width = 0
        var height = 0
        var artist: String? = null
        var album: String? = null

        runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            } finally {
                runCatching { mmr.release() }
            }
        }

        MediaItemModel(
            id = uri.toString().hashCode().toLong(),
            uri = uri,
            title = displayName.substringBeforeLast('.'),
            displayName = displayName,
            mediaType = if (isAudio) MediaType.AUDIO else MediaType.VIDEO,
            folderName = "Opened Files",
            folderPath = "external",
            absolutePath = null,
            durationMs = durationMs,
            sizeBytes = size,
            dateAddedSec = System.currentTimeMillis() / 1000L,
            width = width,
            height = height,
            mimeType = mime,
            artist = artist,
            album = album
        )
    }

    suspend fun inspectMediaMetadata(
        item: MediaItemModel,
        activeDecoderName: String,
        isHardwareAccelerated: Boolean?
    ): MediaInspectorInfo = withContext(Dispatchers.IO) {
        var videoCodec = "Unknown"
        var audioCodec = "Unknown"
        var fps = "N/A"
        var videoBitrate = "N/A"
        var audioBitrate = "N/A"
        var channels = "N/A"
        var sampleRate = "N/A"
        var width = item.width
        var height = item.height
        var durationMs = item.durationMs

        if (!item.isPrivate && !item.isNetworkStream) {
            runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, item.uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("video/") && videoCodec == "Unknown") {
                            videoCodec = mime
                            if (format.containsKey(MediaFormat.KEY_WIDTH)) width = format.getInteger(MediaFormat.KEY_WIDTH)
                            if (format.containsKey(MediaFormat.KEY_HEIGHT)) height = format.getInteger(MediaFormat.KEY_HEIGHT)
                            if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                fps = "${format.getInteger(MediaFormat.KEY_FRAME_RATE)} fps"
                            }
                            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                videoBitrate = "${format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000} kbps"
                            }
                            if (durationMs == 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                                durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                            }
                        } else if (mime.startsWith("audio/") && audioCodec == "Unknown") {
                            audioCodec = mime
                            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                channels = when (ch) {
                                    1 -> "Mono (1 ch)"
                                    2 -> "Stereo (2 ch)"
                                    6 -> "5.1 Surround (6 ch)"
                                    8 -> "7.1 Surround (8 ch)"
                                    else -> "$ch channels"
                                }
                            }
                            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = "${format.getInteger(MediaFormat.KEY_SAMPLE_RATE)} Hz"
                            }
                            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                audioBitrate = "${format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000} kbps"
                            }
                        }
                    }
                } finally {
                    runCatching { extractor.release() }
                }
            }
        }

        val container = item.displayName.substringAfterLast('.', "").uppercase().ifBlank { "Media" }
        MediaInspectorInfo(
            title = item.title,
            pathOrUri = item.absolutePath ?: item.uri.toString(),
            containerFormat = container,
            mimeType = item.mimeType,
            fileSizeBytes = item.sizeBytes,
            durationMs = durationMs,
            resolution = if (width > 0 && height > 0) "${width} × ${height}" else "Audio Only",
            frameRate = fps,
            videoCodec = videoCodec,
            videoBitrate = videoBitrate,
            audioCodec = audioCodec,
            audioChannels = channels,
            audioSampleRate = sampleRate,
            audioBitrate = audioBitrate,
            activeDecoderName = activeDecoderName,
            isHardwareAccelerated = isHardwareAccelerated
        )
    }

    fun buildFolders(
        videos: List<MediaItemModel>,
        audios: List<MediaItemModel>,
        includeHidden: Boolean
    ): List<FolderModel> {
        val all = (videos + audios).filter { item ->
            includeHidden || (!item.folderName.startsWith(".") && !item.folderPath.contains("/."))
        }
        return all.groupBy { it.folderPath }
            .map { (path, group) ->
                FolderModel(
                    path = path,
                    name = group.first().folderName,
                    videoCount = group.count { it.mediaType == MediaType.VIDEO },
                    audioCount = group.count { it.mediaType == MediaType.AUDIO },
                    totalSizeBytes = group.sumOf { it.sizeBytes },
                    latestDateSec = group.maxOfOrNull { it.dateAddedSec } ?: 0L
                )
            }
            .sortedByDescending { it.latestDateSec }
    }

    fun findDuplicateGroups(items: List<MediaItemModel>): List<DuplicateGroup> {
        return items
            .filter { it.sizeBytes > 0L }
            .groupBy { item ->
                if (item.durationMs > 0L) {
                    "${item.sizeBytes}_${item.durationMs / 1000L}"
                } else {
                    "${item.sizeBytes}_0_${item.width}x${item.height}_${item.displayName.lowercase()}"
                }
            }
            .filterValues { it.size > 1 }
            .map { (key, group) ->
                DuplicateGroup(
                    key = key,
                    sizeBytes = group.first().sizeBytes,
                    items = group
                )
            }
    }

    private fun Cursor.safeString(index: Int): String? =
        if (index >= 0 && !isNull(index)) getString(index) else null

    private fun Cursor.safeLong(index: Int): Long =
        if (index >= 0 && !isNull(index)) getLong(index) else 0L

    private fun Cursor.safeInt(index: Int): Int =
        if (index >= 0 && !isNull(index)) getInt(index) else 0

    companion object {
        private val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "ts", "m4v", "flv", "wmv")
        private val AUDIO_EXTS = setOf("mp3", "aac", "flac", "wav", "ogg", "m4a", "opus", "wma", "alac")

        fun hasVideoExtension(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in VIDEO_EXTS

        fun hasAudioExtension(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in AUDIO_EXTS
    }
}
