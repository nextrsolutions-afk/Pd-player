package com.example.data.repository

import android.net.Uri
import com.example.data.local.db.CustomEqProfileDao
import com.example.data.local.db.CustomEqProfileEntity
import com.example.data.local.db.FavoriteDao
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.MediaCategoryOverrideDao
import com.example.data.local.db.MediaCategoryOverrideEntity
import com.example.data.local.db.NetworkStreamHistoryDao
import com.example.data.local.db.NetworkStreamHistoryEntity
import com.example.data.local.db.PlaybackHistoryDao
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.data.local.db.PlaylistDao
import com.example.data.local.db.PlaylistEntity
import com.example.data.local.db.PlaylistItemEntity
import com.example.data.local.db.PlaylistWithCount
import com.example.data.local.db.RecentlyDeletedDao
import com.example.data.local.db.RecentlyDeletedEntity
import com.example.data.local.db.VideoSettingsDao
import com.example.data.local.db.VideoSettingsEntity
import com.example.data.local.scanner.DeleteOutcome
import com.example.data.local.scanner.FileOperationsManager
import com.example.data.local.scanner.MediaStoreScanner
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaInspectorInfo
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class MediaLibraryRepository(
    private val scanner: MediaStoreScanner,
    private val fileOps: FileOperationsManager,
    private val historyDao: PlaybackHistoryDao,
    private val favoriteDao: FavoriteDao,
    private val playlistDao: PlaylistDao,
    private val videoSettingsDao: VideoSettingsDao,
    private val recentlyDeletedDao: RecentlyDeletedDao,
    private val eqProfileDao: CustomEqProfileDao,
    private val streamHistoryDao: NetworkStreamHistoryDao,
    private val categoryOverrideDao: MediaCategoryOverrideDao? = null
) {
    val recentHistory: Flow<List<PlaybackHistoryEntity>> = historyDao.getRecentHistory()
    val continueWatching: Flow<List<PlaybackHistoryEntity>> = historyDao.getContinueWatching()
    val favorites: Flow<List<FavoriteEntity>> = favoriteDao.getAllFavorites()
    val playlists: Flow<List<PlaylistWithCount>> = playlistDao.getPlaylistsWithCount()
    val recentlyDeleted: Flow<List<RecentlyDeletedEntity>> = recentlyDeletedDao.getRecentlyDeleted()
    val customEqProfiles: Flow<List<CustomEqProfileEntity>> = eqProfileDao.getAllProfiles()
    val networkStreamHistory: Flow<List<NetworkStreamHistoryEntity>> = streamHistoryDao.getStreamHistory()
    val categoryOverrides: Flow<Map<String, MediaCategory>> = categoryOverrideDao
        ?.observeAllOverrides()
        ?.map { entries ->
            entries.mapNotNull { entity ->
                runCatching { MediaCategory.valueOf(entity.categoryName) }.getOrNull()?.let { entity.uri to it }
            }.toMap()
        }
        ?: flowOf(emptyMap())

    fun getMediaStoreVersion(): String? = scanner.getMediaStoreVersion()

    suspend fun scanVideos(): List<MediaItemModel> = scanner.scanVideos()
    suspend fun scanAudio(): List<MediaItemModel> = scanner.scanAudio()
    suspend fun scanDocumentTree(treeUri: Uri): List<MediaItemModel> = scanner.scanDocumentTree(treeUri)
    suspend fun resolveSingleUri(uri: Uri): MediaItemModel? = scanner.resolveSinglePickedUri(uri)

    fun buildFolders(videos: List<MediaItemModel>, audios: List<MediaItemModel>, includeHidden: Boolean) =
        scanner.buildFolders(videos, audios, includeHidden)

    fun findDuplicateGroups(items: List<MediaItemModel>): List<DuplicateGroup> =
        scanner.findDuplicateGroups(items)

    suspend fun inspectMedia(
        item: MediaItemModel,
        activeDecoderName: String,
        isHardwareAccelerated: Boolean?
    ): MediaInspectorInfo = scanner.inspectMediaMetadata(item, activeDecoderName, isHardwareAccelerated)

    // History & Resume
    suspend fun getSavedPositionMs(uri: String): Long =
        historyDao.getHistoryForUri(uri)?.positionMs ?: 0L

    suspend fun recordPlaybackProgress(
        uri: String,
        title: String,
        mediaType: MediaType,
        positionMs: Long,
        durationMs: Long
    ) {
        val existing = historyDao.getHistoryForUri(uri)
        historyDao.upsertHistory(
            PlaybackHistoryEntity(
                uri = uri,
                title = title,
                mediaType = mediaType.name,
                positionMs = positionMs,
                durationMs = durationMs,
                lastPlayedAt = System.currentTimeMillis(),
                playCount = (existing?.playCount ?: 0) + if (existing == null) 1 else 0
            )
        )
    }

    suspend fun clearHistory() = historyDao.clearAllHistory()

    // Favorites
    fun isFavoriteFlow(uri: String): Flow<Boolean> = favoriteDao.isFavoriteFlow(uri)

    suspend fun toggleFavorite(item: MediaItemModel): Boolean {
        val uriStr = item.uri.toString()
        val exists = favoriteDao.isFavorite(uriStr)
        if (exists) {
            favoriteDao.removeFavorite(uriStr)
        } else {
            favoriteDao.addFavorite(
                FavoriteEntity(
                    uri = uriStr,
                    title = item.title,
                    mediaType = item.mediaType.name,
                    durationMs = item.durationMs,
                    sizeBytes = item.sizeBytes,
                    addedAt = System.currentTimeMillis()
                )
            )
        }
        return !exists
    }

    // Playlists
    fun getPlaylistItems(playlistId: Long): Flow<List<PlaylistItemEntity>> =
        playlistDao.getItemsForPlaylist(playlistId)

    suspend fun createPlaylist(name: String): Long =
        playlistDao.createPlaylist(PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis()))

    suspend fun renamePlaylist(playlistId: Long, newName: String) =
        playlistDao.renamePlaylist(playlistId, newName.trim())

    suspend fun deletePlaylist(playlistId: Long) = playlistDao.deletePlaylist(playlistId)

    suspend fun addToPlaylist(playlistId: Long, item: MediaItemModel) {
        playlistDao.addItemToPlaylist(
            playlistId = playlistId,
            uri = item.uri.toString(),
            title = item.title,
            mediaType = item.mediaType.name,
            durationMs = item.durationMs
        )
    }

    suspend fun removePlaylistItem(itemId: Long) = playlistDao.removePlaylistItem(itemId)

    // Per-video settings
    suspend fun getVideoSettings(uri: String): VideoSettingsEntity? =
        videoSettingsDao.getSettingsForUri(uri)

    suspend fun saveVideoSettings(settings: VideoSettingsEntity) =
        videoSettingsDao.saveSettings(settings)

    // File Operations & Trash
    suspend fun renameMedia(item: MediaItemModel, newName: String) = fileOps.renameMedia(item, newName)
    suspend fun copyMedia(item: MediaItemModel, subfolder: String = "PD Player") =
        fileOps.copyMediaToAppCollection(item, subfolder)

    suspend fun deleteOrTrash(item: MediaItemModel, keepRecoveryCopy: Boolean = true): DeleteOutcome =
        fileOps.moveToTrashOrDelete(item, keepRecoveryCopy)

    suspend fun deleteMultipleWithoutTrash(items: List<MediaItemModel>): DeleteOutcome =
        fileOps.deleteMultipleWithoutTrash(items)

    suspend fun rollbackStagedTrash(trashId: Long) = fileOps.rollbackStagedTrash(trashId)
    suspend fun restoreFromTrash(trashId: Long) = fileOps.restoreFromTrash(trashId)
    suspend fun deleteTrashPermanently(trashId: Long) = fileOps.permanentlyDeleteTrashItem(trashId)
    suspend fun emptyTrash() = fileOps.emptyTrash()

    fun buildShareIntent(item: MediaItemModel) = fileOps.buildShareIntent(item)
    fun buildSharePositionIntent(item: MediaItemModel, positionMs: Long) =
        fileOps.buildSharePositionIntent(item, positionMs)

    // Custom EQ Profiles
    suspend fun saveEqProfile(
        name: String,
        bandLevelsMb: List<Int>,
        bassBoost: Int,
        virtualizer: Int,
        trebleBoost: Int,
        volumeBoost: Int
    ): Long = eqProfileDao.insertProfile(
        CustomEqProfileEntity(
            name = name.trim(),
            bandLevelsCsv = bandLevelsMb.joinToString(","),
            bassBoost = bassBoost,
            virtualizer = virtualizer,
            trebleBoost = trebleBoost,
            volumeBoost = volumeBoost
        )
    )

    suspend fun deleteEqProfile(id: Long) = eqProfileDao.deleteProfile(id)

    // Network Streams
    suspend fun recordNetworkStream(url: String, title: String) {
        streamHistoryDao.upsertStream(
            NetworkStreamHistoryEntity(
                url = url.trim(),
                title = title.ifBlank { url.trim() },
                lastOpenedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteNetworkStream(url: String) = streamHistoryDao.deleteStream(url)

    suspend fun setCategoryOverride(uri: String, category: MediaCategory?) {
        val dao = categoryOverrideDao ?: return
        if (category == null || category == MediaCategory.ALL) {
            dao.deleteOverride(uri)
        } else {
            dao.upsertOverride(
                MediaCategoryOverrideEntity(
                    uri = uri,
                    categoryName = category.name,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }
}
