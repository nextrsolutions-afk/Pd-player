package com.example.domain.model

import android.net.Uri

enum class MediaType {
    VIDEO,
    AUDIO
}

enum class SortField {
    NAME,
    DATE,
    SIZE,
    DURATION
}

enum class SortOrder {
    ASC,
    DESC
}

enum class ViewLayoutMode {
    LIST,
    GRID
}

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch"),
    CROP("Crop"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    ORIGINAL("Original")
}

enum class DecoderMode(val label: String) {
    AUTO("Auto"),
    HARDWARE("Hardware (HW)"),
    SOFTWARE("Software (SW)")
}

enum class RepeatModeOption(val label: String) {
    OFF("Off"),
    ONE("Repeat One"),
    ALL("Repeat All")
}

enum class PlayerThemeStyle(val label: String) {
    MIDNIGHT_CINEMA("Midnight Cinema"),
    AMOLED_BLACK("AMOLED Pure Black"),
    CRIMSON_STUDIO("Crimson Studio"),
    OCEANIC_TEAL("Oceanic Teal"),
    DAYLIGHT_LIGHT("Daylight")
}

data class MediaItemModel(
    val id: Long,
    val uri: Uri,
    val title: String,
    val displayName: String,
    val mediaType: MediaType,
    val folderName: String,
    val folderPath: String,
    val absolutePath: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val artist: String? = null,
    val album: String? = null,
    val albumId: Long? = null,
    val isPrivate: Boolean = false,
    val vaultEntityId: Long? = null,
    val isNetworkStream: Boolean = false,
    val category: MediaCategory = MediaCategory.OTHER_VIDEOS
) {
    val resolutionLabel: String
        get() = when {
            width >= 3840 || height >= 2160 -> "4K"
            width >= 2560 || height >= 1440 -> "2K"
            width >= 1920 || height >= 1080 -> "1080p"
            width >= 1280 || height >= 720 -> "720p"
            width > 0 && height > 0 -> "${width}×${height}"
            else -> ""
        }
}

data class FolderModel(
    val path: String,
    val name: String,
    val videoCount: Int,
    val audioCount: Int,
    val totalSizeBytes: Long,
    val latestDateSec: Long
) {
    val totalCount: Int get() = videoCount + audioCount
}

data class PlaybackTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String?,
    val codec: String?,
    val channelCount: Int = 0,
    val sampleRate: Int = 0,
    val bitrate: Int = 0,
    val isSelected: Boolean = false,
    val isSupported: Boolean = true
)

data class MediaInspectorInfo(
    val title: String,
    val pathOrUri: String,
    val containerFormat: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val resolution: String,
    val frameRate: String,
    val videoCodec: String,
    val videoBitrate: String,
    val audioCodec: String,
    val audioChannels: String,
    val audioSampleRate: String,
    val audioBitrate: String,
    val activeDecoderName: String,
    val isHardwareAccelerated: Boolean?
)

data class DuplicateGroup(
    val key: String,
    val sizeBytes: Long,
    val items: List<MediaItemModel>
)
