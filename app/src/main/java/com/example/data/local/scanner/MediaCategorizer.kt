package com.example.data.local.scanner

import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType

/**
 * Deterministic, transparent, zero-cost local video categorization using existing
 * MediaStore / SAF metadata (filename, folder path, duration, resolution).
 * Never mutates underlying files on disk.
 */
object MediaCategorizer {

    private val EPISODE_REGEX = Regex(
        pattern = """(?i)(?:^|[\s._\-\[\(])(?:s\d{1,2}e\d{1,3}|\d{1,2}x\d{1,3}|season[\s._-]?\d{1,2}|episode[\s._-]?\d{1,3}|ep[\s._-]?\d{1,3})(?:$|[\s._\-\]\)])"""
    )
    private val CAMERA_NAME_REGEX = Regex(
        pattern = """(?i)^(?:vid|pxl|img|dji|mvimg|gopr|gh|gx)[\s_-]?\d{4,}.*|^\d{8}_\d{6}.*"""
    )

    fun categorize(
        item: MediaItemModel,
        manualOverride: MediaCategory? = null
    ): MediaCategory {
        if (manualOverride != null && manualOverride != MediaCategory.ALL) {
            return manualOverride
        }
        if (item.mediaType == MediaType.AUDIO) {
            return MediaCategory.OTHER_VIDEOS
        }

        val nameLower = item.displayName.lowercase()
        val titleLower = item.title.lowercase()
        val folderLower = item.folderName.lowercase()
        val pathLower = (item.absolutePath ?: item.folderPath).lowercase()
        val combinedText = "$titleLower $nameLower $folderLower $pathLower"

        // 1. Screen Recordings
        if (pathLower.contains("screenrecorder") ||
            pathLower.contains("screen_record") ||
            pathLower.contains("screen record") ||
            pathLower.contains("/recordings/screen") ||
            nameLower.startsWith("screenrecording") ||
            nameLower.startsWith("screen_recording") ||
            nameLower.startsWith("screen-recording") ||
            nameLower.contains("azrecorder") ||
            nameLower.contains("mobizen") ||
            (folderLower.contains("screenshots") && item.mediaType == MediaType.VIDEO)
        ) {
            return MediaCategory.SCREEN_RECORDINGS
        }

        // 2. Camera Recordings
        if (pathLower.contains("/dcim/camera") ||
            folderLower == "camera" ||
            folderLower.contains("open camera") ||
            CAMERA_NAME_REGEX.matches(nameLower)
        ) {
            return MediaCategory.CAMERA_RECORDINGS
        }

        // 3. TV Episodes
        if (EPISODE_REGEX.containsMatchIn(nameLower) ||
            EPISODE_REGEX.containsMatchIn(titleLower) ||
            folderLower.contains("tv show") ||
            folderLower.contains("tv series") ||
            folderLower == "series" ||
            folderLower == "episodes" ||
            folderLower.contains("anime")
        ) {
            return MediaCategory.TV_EPISODES
        }

        // 4. Music Videos
        if (combinedText.contains("music video") ||
            combinedText.contains("official video") ||
            combinedText.contains("lyric video") ||
            combinedText.contains("vevo") ||
            combinedText.contains("karaoke") ||
            folderLower == "music videos" ||
            folderLower == "mv"
        ) {
            return MediaCategory.MUSIC_VIDEOS
        }

        // 5. Movies (duration >= 45 min, or >= 20 min inside movie/film folders or HD/cinema naming)
        val isMovieNamedOrFoldered = folderLower.contains("movie") ||
            folderLower.contains("film") ||
            folderLower.contains("cinema") ||
            nameLower.contains("bluray") ||
            nameLower.contains("webrip") ||
            nameLower.contains("hdrip") ||
            nameLower.contains("bdrip") ||
            nameLower.contains("dvdrip")
        if (item.durationMs >= 2_700_000L || (item.durationMs >= 1_200_000L && isMovieNamedOrFoldered)) {
            return MediaCategory.MOVIES
        }

        // 6. Short Clips (<= 60s or explicit short/reel folder/name)
        if ((item.durationMs in 1L..60_000L) ||
            folderLower.contains("shorts") ||
            folderLower.contains("reels") ||
            folderLower.contains("tiktok") ||
            folderLower.contains("status") ||
            nameLower.contains("short_") ||
            nameLower.contains("_clip")
        ) {
            return MediaCategory.SHORT_CLIPS
        }

        // 7. Downloads & Messaging Transfers
        if (pathLower.contains("/download") ||
            folderLower == "download" ||
            folderLower == "downloads" ||
            folderLower.contains("telegram") ||
            folderLower.contains("whatsapp") ||
            folderLower.contains("snaptube") ||
            folderLower.contains("vidmate")
        ) {
            return MediaCategory.DOWNLOADS
        }

        return MediaCategory.OTHER_VIDEOS
    }

    fun applyCategories(
        items: List<MediaItemModel>,
        overridesByUri: Map<String, MediaCategory>
    ): List<MediaItemModel> {
        return items.map { item ->
            val override = overridesByUri[item.uri.toString()]
            val cat = categorize(item, override)
            if (item.category == cat) item else item.copy(category = cat)
        }
    }
}
