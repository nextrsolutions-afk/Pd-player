package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaybackHistoryEntity::class,
        FavoriteEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        VideoSettingsEntity::class,
        PrivateMediaEntity::class,
        RecentlyDeletedEntity::class,
        CustomEqProfileEntity::class,
        NetworkStreamHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PdPlayerDatabase : RoomDatabase() {
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun videoSettingsDao(): VideoSettingsDao
    abstract fun privateMediaDao(): PrivateMediaDao
    abstract fun recentlyDeletedDao(): RecentlyDeletedDao
    abstract fun customEqProfileDao(): CustomEqProfileDao
    abstract fun networkStreamHistoryDao(): NetworkStreamHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: PdPlayerDatabase? = null

        fun getInstance(context: Context): PdPlayerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PdPlayerDatabase::class.java,
                    "pd_player_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
