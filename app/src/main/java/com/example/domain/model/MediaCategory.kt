package com.example.domain.model

enum class MediaCategory(val label: String) {
    ALL("All"),
    MOVIES("Movies"),
    TV_EPISODES("TV Episodes"),
    MUSIC_VIDEOS("Music Videos"),
    SCREEN_RECORDINGS("Screen Recordings"),
    CAMERA_RECORDINGS("Camera"),
    SHORT_CLIPS("Short Clips"),
    DOWNLOADS("Downloads"),
    OTHER_VIDEOS("Other");

    companion object {
        val videoFilterTabs: List<MediaCategory> = listOf(
            ALL,
            MOVIES,
            TV_EPISODES,
            MUSIC_VIDEOS,
            SCREEN_RECORDINGS,
            CAMERA_RECORDINGS,
            SHORT_CLIPS,
            DOWNLOADS,
            OTHER_VIDEOS
        )

        val assignableVideoCategories: List<MediaCategory> = videoFilterTabs.filter { it != ALL }
    }
}
