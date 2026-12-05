package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val itemCount: Int
)

@Dao
interface PlaybackHistoryDao {
    @Query("SELECT * FROM playback_history ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun getRecentHistory(limit: Int = 50): Flow<List<PlaybackHistoryEntity>>

    @Query("SELECT * FROM playback_history WHERE mediaType = 'VIDEO' AND positionMs > 3000 AND (durationMs <= 0 OR positionMs < durationMs - 5000) ORDER BY lastPlayedAt DESC LIMIT 20")
    fun getContinueWatching(): Flow<List<PlaybackHistoryEntity>>

    @Query("SELECT * FROM playback_history WHERE uri = :uri LIMIT 1")
    suspend fun getHistoryForUri(uri: String): PlaybackHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(entry: PlaybackHistoryEntity)

    @Query("DELETE FROM playback_history WHERE uri = :uri")
    suspend fun deleteHistory(uri: String)

    @Query("DELETE FROM playback_history")
    suspend fun clearAllHistory()
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun getAllFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE uri = :uri)")
    fun isFavoriteFlow(uri: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE uri = :uri)")
    suspend fun isFavorite(uri: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE uri = :uri")
    suspend fun removeFavorite(uri: String)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.createdAt, COUNT(pi.id) AS itemCount
        FROM playlists p
        LEFT JOIN playlist_items pi ON p.id = pi.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun getPlaylistsWithCount(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY sortIndex ASC, id ASC")
    fun getItemsForPlaylist(playlistId: Long): Flow<List<PlaylistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun createPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :newName WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, newName: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistItem(item: PlaylistItemEntity): Long

    @Query("DELETE FROM playlist_items WHERE id = :itemId")
    suspend fun removePlaylistItem(itemId: Long)

    @Query("SELECT COALESCE(MAX(sortIndex), -1) + 1 FROM playlist_items WHERE playlistId = :playlistId")
    suspend fun getNextSortIndex(playlistId: Long): Int

    @Transaction
    suspend fun addItemToPlaylist(
        playlistId: Long,
        uri: String,
        title: String,
        mediaType: String,
        durationMs: Long
    ) {
        val nextIndex = getNextSortIndex(playlistId)
        insertPlaylistItem(
            PlaylistItemEntity(
                playlistId = playlistId,
                uri = uri,
                title = title,
                mediaType = mediaType,
                durationMs = durationMs,
                sortIndex = nextIndex
            )
        )
    }
}

@Dao
interface VideoSettingsDao {
    @Query("SELECT * FROM video_settings WHERE uri = :uri LIMIT 1")
    suspend fun getSettingsForUri(uri: String): VideoSettingsEntity?

    @Query("SELECT * FROM video_settings WHERE uri = :uri LIMIT 1")
    fun observeSettingsForUri(uri: String): Flow<VideoSettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: VideoSettingsEntity)
}

@Dao
interface PrivateMediaDao {
    @Query("SELECT * FROM private_media ORDER BY addedAt DESC")
    fun getAllPrivateMedia(): Flow<List<PrivateMediaEntity>>

    @Query("SELECT * FROM private_media ORDER BY addedAt DESC")
    suspend fun getAllPrivateMediaList(): List<PrivateMediaEntity>

    @Query("SELECT * FROM private_media WHERE id = :id LIMIT 1")
    suspend fun getPrivateMediaById(id: Long): PrivateMediaEntity?

    @Query("SELECT * FROM private_media WHERE encryptionScheme = 'AES_CTR_V1'")
    suspend fun getLegacyCtrMedia(): List<PrivateMediaEntity>

    @Query("SELECT * FROM private_media WHERE encryptionScheme != 'AES_GCM_DEK_V3'")
    suspend fun getLegacyNonV3Media(): List<PrivateMediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrivateMedia(item: PrivateMediaEntity): Long

    @androidx.room.Update
    suspend fun updatePrivateMedia(item: PrivateMediaEntity)

    @Query("DELETE FROM private_media WHERE id = :id")
    suspend fun deletePrivateMedia(id: Long)
}

@Dao
interface RecentlyDeletedDao {
    @Query("SELECT * FROM recently_deleted ORDER BY deletedAt DESC")
    fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>>

    @Query("SELECT * FROM recently_deleted WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RecentlyDeletedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeleted(item: RecentlyDeletedEntity): Long

    @Query("DELETE FROM recently_deleted WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Query("DELETE FROM recently_deleted")
    suspend fun clearAll()
}

@Dao
interface CustomEqProfileDao {
    @Query("SELECT * FROM custom_eq_profiles ORDER BY id DESC")
    fun getAllProfiles(): Flow<List<CustomEqProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: CustomEqProfileEntity): Long

    @Query("DELETE FROM custom_eq_profiles WHERE id = :id")
    suspend fun deleteProfile(id: Long)
}

@Dao
interface NetworkStreamHistoryDao {
    @Query("SELECT * FROM network_stream_history ORDER BY lastOpenedAt DESC LIMIT 20")
    fun getStreamHistory(): Flow<List<NetworkStreamHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStream(item: NetworkStreamHistoryEntity)

    @Query("DELETE FROM network_stream_history WHERE url = :url")
    suspend fun deleteStream(url: String)
}

@Dao
interface MediaCategoryOverrideDao {
    @Query("SELECT * FROM media_category_overrides")
    fun observeAllOverrides(): Flow<List<MediaCategoryOverrideEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(entry: MediaCategoryOverrideEntity)

    @Query("DELETE FROM media_category_overrides WHERE uri = :uri")
    suspend fun deleteOverride(uri: String)
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 300): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs ORDER BY timestampMs DESC, id DESC")
    suspend fun getAllLogs(): List<ActivityLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entry: ActivityLogEntity): Long

    @Query("DELETE FROM activity_logs WHERE timestampMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long): Int

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()
}

@Dao
interface BackupRecordDao {
    @Query("SELECT * FROM backup_records ORDER BY createdAtMs DESC, id DESC")
    fun observeAllRecords(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backup_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BackupRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: BackupRecordEntity): Long

    @Query("UPDATE backup_records SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("DELETE FROM backup_records WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PickedFileBookmarkDao {
    @Query("SELECT * FROM picked_file_bookmarks ORDER BY addedAtMs DESC")
    fun observeAllBookmarks(): Flow<List<PickedFileBookmarkEntity>>

    @Query("SELECT * FROM picked_file_bookmarks ORDER BY addedAtMs DESC")
    suspend fun getAllBookmarks(): List<PickedFileBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: PickedFileBookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<PickedFileBookmarkEntity>)

    @Query("DELETE FROM picked_file_bookmarks WHERE uri = :uri")
    suspend fun deleteBookmark(uri: String)
}
