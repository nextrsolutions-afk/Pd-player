package com.example.domain.model

import android.net.Uri

enum class PersonalFileCategory(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    PHOTOS("Photos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    DOWNLOADS("Downloads"),
    RECENT("Recent"),
    FAVORITES("Favorites"),
    FOLDERS("Folders")
}

enum class FileOrigin(val label: String) {
    MEDIA_STORE("Device Media"),
    DOWNLOADS("Downloads"),
    PHOTO_PICKER("Photo Picker"),
    SAF_DOCUMENT("Document Picker"),
    SAF_TREE("Picked Folder")
}

data class PersonalFileItem(
    val uri: Uri,
    val displayName: String,
    val title: String,
    val mimeType: String,
    val category: PersonalFileCategory,
    val origin: FileOrigin,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val folderName: String = "",
    val folderPath: String = "",
    val isFavorite: Boolean = false,
    val playableMedia: MediaItemModel? = null
) {
    val extension: String
        get() = displayName.substringAfterLast('.', "").uppercase()
}

data class PersonalFolderEntry(
    val path: String,
    val name: String,
    val fileCount: Int,
    val totalSizeBytes: Long,
    val latestModifiedMs: Long,
    val isSafTree: Boolean = false
)

data class StorageBreakdownInfo(
    val deviceTotalBytes: Long = 0L,
    val deviceFreeBytes: Long = 0L,
    val deviceAvailableBytes: Long = 0L,
    val thumbnailsBytes: Long = 0L,
    val sharedCacheBytes: Long = 0L,
    val tempCacheBytes: Long = 0L,
    val trashBytes: Long = 0L,
    val backupsBytes: Long = 0L,
    val vaultBytes: Long = 0L,
    val databaseBytes: Long = 0L,
    val maxCacheLimitBytes: Long = 256L * 1024L * 1024L
) {
    val totalCacheBytes: Long
        get() = thumbnailsBytes + sharedCacheBytes + tempCacheBytes

    val totalAppManagedBytes: Long
        get() = totalCacheBytes + trashBytes + backupsBytes + vaultBytes + databaseBytes

    val isOverCacheLimit: Boolean
        get() = maxCacheLimitBytes > 0L && totalCacheBytes > maxCacheLimitBytes
}

data class PermissionAuditItem(
    val id: String,
    val title: String,
    val description: String,
    val isGranted: Boolean,
    val isRequiredForCore: Boolean,
    val statusLabel: String
)
