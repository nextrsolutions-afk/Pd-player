package com.example.data.local.storage

import android.content.Context
import android.os.StatFs
import com.example.data.local.db.RecentlyDeletedDao
import com.example.data.local.diagnostics.ActivityLogger
import com.example.data.local.diagnostics.ActivityStatus
import com.example.domain.model.StorageBreakdownInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class StorageManager(
    private val context: Context,
    private val recentlyDeletedDao: RecentlyDeletedDao,
    private val activityLogger: ActivityLogger
) {
    suspend fun measureStorage(maxCacheLimitMb: Int): StorageBreakdownInfo = withContext(Dispatchers.IO) {
        val statFs = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val deviceTotal = statFs?.totalBytes ?: 0L
        val deviceFree = statFs?.freeBytes ?: 0L
        val deviceAvail = statFs?.availableBytes ?: 0L

        val coilThumbsDir = File(context.cacheDir, "coil_media_thumbs")
        val sceneThumbsDir = File(context.cacheDir, "scene_thumbs")
        val sharedMediaDir = File(context.cacheDir, "shared_media")
        val trashDir = File(context.filesDir, "recently_deleted")
        val backupsDir = File(context.filesDir, "backups")
        val vaultDir = File(context.filesDir, "private_vault")

        val thumbnailsBytes = directorySize(coilThumbsDir) + directorySize(sceneThumbsDir)
        val sharedCacheBytes = directorySize(sharedMediaDir)
        val totalCacheRoot = directorySize(context.cacheDir) + directorySize(context.codeCacheDir)
        val tempCacheBytes = (totalCacheRoot - thumbnailsBytes - sharedCacheBytes).coerceAtLeast(0L)

        val trashBytes = directorySize(trashDir)
        val backupsBytes = directorySize(backupsDir)
        val vaultBytes = directorySize(vaultDir)
        val databaseBytes = measureDatabaseBytes()

        StorageBreakdownInfo(
            deviceTotalBytes = deviceTotal,
            deviceFreeBytes = deviceFree,
            deviceAvailableBytes = deviceAvail,
            thumbnailsBytes = thumbnailsBytes,
            sharedCacheBytes = sharedCacheBytes,
            tempCacheBytes = tempCacheBytes,
            trashBytes = trashBytes,
            backupsBytes = backupsBytes,
            vaultBytes = vaultBytes,
            databaseBytes = databaseBytes,
            maxCacheLimitBytes = maxCacheLimitMb.coerceAtLeast(32).toLong() * 1024L * 1024L
        )
    }

    suspend fun clearThumbnailAndTempCache(): Long = withContext(Dispatchers.IO) {
        var reclaimed = 0L
        listOf(
            File(context.cacheDir, "coil_media_thumbs"),
            File(context.cacheDir, "scene_thumbs"),
            File(context.cacheDir, "shared_media"),
            File(context.cacheDir, "subtitles")
        ).forEach { dir ->
            reclaimed += deleteContentsRecursively(dir)
        }
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.isFile) {
                val len = child.length()
                if (child.delete()) reclaimed += len
            }
        }
        activityLogger.log(
            operation = "CACHE_CLEANUP",
            provider = "Storage Manager",
            fileRef = "App Cache",
            status = ActivityStatus.SUCCESS,
            summary = "Cleared thumbnails & temp cache (${reclaimed / 1024L} KB reclaimed)"
        )
        reclaimed
    }

    suspend fun enforceCacheLimit(maxCacheLimitMb: Int): Long = withContext(Dispatchers.IO) {
        val limitBytes = maxCacheLimitMb.coerceAtLeast(32).toLong() * 1024L * 1024L
        val cacheFiles = collectCacheFilesSortedOldestFirst(
            File(context.cacheDir, "coil_media_thumbs"),
            File(context.cacheDir, "scene_thumbs"),
            File(context.cacheDir, "shared_media")
        )
        var currentTotal = cacheFiles.sumOf { it.length() }
        var reclaimed = 0L
        for (f in cacheFiles) {
            if (currentTotal <= limitBytes) break
            val size = f.length()
            if (f.delete()) {
                currentTotal -= size
                reclaimed += size
            }
        }
        if (reclaimed > 0L) {
            activityLogger.log(
                operation = "CACHE_TRIM",
                provider = "Storage Manager",
                fileRef = "Cache Limit (${maxCacheLimitMb} MB)",
                status = ActivityStatus.SUCCESS,
                summary = "Trimmed oldest cache files (${reclaimed / 1024L} KB reclaimed)"
            )
        }
        reclaimed
    }

    suspend fun emptyTrashAndMeasure(): Long = withContext(Dispatchers.IO) {
        val trashDir = File(context.filesDir, "recently_deleted")
        val sizeBefore = directorySize(trashDir)
        trashDir.listFiles()?.forEach { file ->
            if (file.name != ".nomedia") file.delete()
        }
        recentlyDeletedDao.clearAll()
        activityLogger.log(
            operation = "TRASH_EMPTY",
            provider = "Storage Manager",
            fileRef = "Recently Deleted",
            status = ActivityStatus.SUCCESS,
            summary = "Emptied trash (${sizeBefore / 1024L} KB reclaimed)"
        )
        sizeBefore
    }

    private fun measureDatabaseBytes(): Long {
        val dbFile = context.getDatabasePath("pd_player_local.db")
        val walFile = File("${dbFile.absolutePath}-wal")
        val shmFile = File("${dbFile.absolutePath}-shm")
        return listOf(dbFile, walFile, shmFile).sumOf { if (it.exists()) it.length() else 0L }
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) directorySize(child) else child.length()
        }
        return total
    }

    private fun deleteContentsRecursively(dir: File): Long {
        if (!dir.exists()) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                freed += deleteContentsRecursively(child)
                child.delete()
            } else if (child.name != ".nomedia") {
                val len = child.length()
                if (child.delete()) freed += len
            }
        }
        return freed
    }

    private fun collectCacheFilesSortedOldestFirst(vararg dirs: File): List<File> {
        val all = mutableListOf<File>()
        fun collect(d: File) {
            if (!d.exists()) return
            d.listFiles()?.forEach { child ->
                if (child.isDirectory) collect(child) else if (child.name != ".nomedia") all.add(child)
            }
        }
        dirs.forEach { collect(it) }
        return all.sortedBy { it.lastModified() }
    }
}
