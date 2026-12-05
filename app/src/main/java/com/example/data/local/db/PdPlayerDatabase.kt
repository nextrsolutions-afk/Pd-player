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
        NetworkStreamHistoryEntity::class,
        MediaCategoryOverrideEntity::class,
        ActivityLogEntity::class,
        BackupRecordEntity::class,
        PickedFileBookmarkEntity::class
    ],
    version = 5,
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
    abstract fun mediaCategoryOverrideDao(): MediaCategoryOverrideDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun backupRecordDao(): BackupRecordDao
    abstract fun pickedFileBookmarkDao(): PickedFileBookmarkDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS media_category_overrides (
                        uri TEXT NOT NULL PRIMARY KEY,
                        categoryName TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS activity_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        operation TEXT NOT NULL,
                        provider TEXT NOT NULL,
                        fileRef TEXT NOT NULL,
                        status TEXT NOT NULL,
                        errorCategory TEXT NOT NULL DEFAULT '',
                        summary TEXT NOT NULL,
                        recoveryAction TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_logs_timestampMs ON activity_logs(timestampMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_logs_status ON activity_logs(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_logs_operation ON activity_logs(operation)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS backup_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        fileName TEXT NOT NULL,
                        destinationUri TEXT NOT NULL,
                        destinationLabel TEXT NOT NULL,
                        formatVersion INTEGER NOT NULL DEFAULT 1,
                        includesVault INTEGER NOT NULL DEFAULT 0,
                        sizeBytes INTEGER NOT NULL,
                        checksumSha256 TEXT NOT NULL,
                        itemCountSummary TEXT NOT NULL,
                        status TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_backup_records_createdAtMs ON backup_records(createdAtMs)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS picked_file_bookmarks (
                        uri TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        category TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        lastModifiedMs INTEGER NOT NULL,
                        addedAtMs INTEGER NOT NULL,
                        origin TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_picked_file_bookmarks_category ON picked_file_bookmarks(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_picked_file_bookmarks_addedAtMs ON picked_file_bookmarks(addedAtMs)")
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
