package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 3,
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
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE private_media ADD COLUMN encryptionScheme TEXT NOT NULL DEFAULT 'AES_CTR_V1'"
                )
                db.execSQL(
                    "ALTER TABLE private_media ADD COLUMN chunkSizeBytes INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE private_media ADD COLUMN fileUuid TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE private_media ADD COLUMN wrappedKeyHex TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE private_media ADD COLUMN wrapIvHex TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        @Volatile
        private var INSTANCE: PdPlayerDatabase? = null

        fun getInstance(context: Context): PdPlayerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PdPlayerDatabase::class.java,
                    "pd_player_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
