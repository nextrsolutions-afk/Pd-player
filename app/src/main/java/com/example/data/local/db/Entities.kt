package com.example.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val mediaType: String, // "VIDEO" or "AUDIO"
    val positionMs: Long,
    val durationMs: Long,
    val lastPlayedAt: Long,
    val playCount: Int = 1
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val mediaType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val addedAt: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "playlist_items",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId")]
)
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val uri: String,
    val title: String,
    val mediaType: String,
    val durationMs: Long,
    val sortIndex: Int
)

@Entity(tableName = "video_settings")
data class VideoSettingsEntity(
    @PrimaryKey val uri: String,
    val aspectRatio: String = "FIT",
    val decoderMode: String = "AUTO",
    val playbackSpeed: Float = 1.0f,
    val externalSubtitleUri: String? = null,
    val subtitleDelayMs: Long = 0L,
    val rotationDegrees: Int = 0
)

@Entity(tableName = "private_media")
data class PrivateMediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalDisplayName: String,
    val originalMimeType: String,
    val vaultFileName: String,
    val mediaType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val addedAt: Long,
    val ivHex: String,
    val encryptionScheme: String = "AES_GCM_DEK_V3",
    val chunkSizeBytes: Int = 262_144,
    val fileUuid: String = "",
    val wrappedKeyHex: String = "",
    val wrapIvHex: String = ""
)

@Entity(tableName = "recently_deleted")
data class RecentlyDeletedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalDisplayName: String,
    val mimeType: String,
    val trashFileName: String,
    val mediaType: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val deletedAt: Long,
    val originalUri: String
)

@Entity(tableName = "custom_eq_profiles")
data class CustomEqProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bandLevelsCsv: String,
    val bassBoost: Int,
    val virtualizer: Int,
    val trebleBoost: Int,
    val volumeBoost: Int
)

@Entity(tableName = "network_stream_history")
data class NetworkStreamHistoryEntity(
    @PrimaryKey val url: String,
    val title: String,
    val lastOpenedAt: Long
)
