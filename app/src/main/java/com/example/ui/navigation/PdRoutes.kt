package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface PdRoute {
    @Serializable data object Home : PdRoute
    @Serializable data object Videos : PdRoute
    @Serializable data object Music : PdRoute
    @Serializable data object Folders : PdRoute
    @Serializable data object Playlists : PdRoute
    @Serializable data object Favorites : PdRoute
    @Serializable data object Me : PdRoute
    @Serializable data object Settings : PdRoute
    @Serializable data object VideoPlayer : PdRoute
    @Serializable data object AudioPlayer : PdRoute
    @Serializable data object PrivateVault : PdRoute
    @Serializable data object Trash : PdRoute
    @Serializable data object NetworkStream : PdRoute
    @Serializable data object Equalizer : PdRoute
    @Serializable data object Files : PdRoute
    @Serializable data object StorageManager : PdRoute
    @Serializable data object PrivacyCenter : PdRoute
    @Serializable data object BackupRestore : PdRoute
    @Serializable data object ActivityDiagnostics : PdRoute
    @Serializable data class FolderDetail(val folderPath: String, val folderName: String) : PdRoute
    @Serializable data class PlaylistDetail(val playlistId: Long, val playlistName: String) : PdRoute
}
