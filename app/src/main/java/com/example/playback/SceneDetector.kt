package com.example.playback

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.graphics.scale
import com.example.domain.model.MediaItemModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.abs

data class VideoSceneChapter(
    val index: Int,
    val timestampMs: Long,
    val thumbnailFile: File?,
    val transitionScore: Float
)

sealed interface SceneDetectionState {
    data object Idle : SceneDetectionState
    data object Disabled : SceneDetectionState
    data class Running(
        val mediaUri: String,
        val progressFraction: Float,
        val detectedCount: Int
    ) : SceneDetectionState

    data class Completed(
        val mediaUri: String,
        val chapters: List<VideoSceneChapter>,
        val fromCache: Boolean
    ) : SceneDetectionState

    data class Error(val message: String) : SceneDetectionState
}

/**
 * Local zero-cost scene boundary detector & bounded disk thumbnail cache.
 * Samples low-resolution keyframes via [MediaMetadataRetriever] on background IO threads
 * and detects visual shot transitions using normalized 48-bin RGB histograms.
 */
class SceneDetector(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<SceneDetectionState>(SceneDetectionState.Idle)
    val state: StateFlow<SceneDetectionState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun detectScenes(
        item: MediaItemModel,
        enabled: Boolean,
        lowMemoryMode: Boolean,
        forceRescan: Boolean = false
    ) {
        if (!enabled) {
            activeJob?.cancel()
            _state.value = SceneDetectionState.Disabled
            return
        }
        if (item.isPrivate || item.uri.scheme == "pdvault") {
            _state.value = SceneDetectionState.Error(
                "Scene thumbnails are disabled for Private Vault media to prevent plaintext cache leaks."
            )
            return
        }
        if (item.isNetworkStream) {
            _state.value = SceneDetectionState.Error(
                "Scene detection is only available for local on-device video files."
            )
            return
        }

        val uriKey = item.uri.toString()
        val currentState = _state.value
        if (!forceRescan && currentState is SceneDetectionState.Completed && currentState.mediaUri == uriKey) {
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            runDetection(item, lowMemoryMode, forceRescan)
        }
    }

    fun cancelDetection() {
        activeJob?.cancel()
        activeJob = null
        _state.value = SceneDetectionState.Idle
    }

    fun reset() {
        activeJob?.cancel()
        activeJob = null
        _state.value = SceneDetectionState.Idle
    }

    fun release() {
        activeJob?.cancel()
        activeJob = null
        scope.cancel()
    }

    private suspend fun runDetection(
        item: MediaItemModel,
        lowMemoryMode: Boolean,
        forceRescan: Boolean
    ) {
        val uriKey = item.uri.toString()
        val rootCache = File(appContext.cacheDir, "scene_thumbs").apply { if (!exists()) mkdirs() }
        val videoCacheDir = File(rootCache, sha256Short(uriKey)).apply { if (!exists()) mkdirs() }
        val manifestFile = File(videoCacheDir, "manifest.txt")

        if (!forceRescan && manifestFile.exists()) {
            val cached = readCachedChapters(videoCacheDir, manifestFile)
            if (cached.isNotEmpty()) {
                _state.value = SceneDetectionState.Completed(uriKey, cached, fromCache = true)
                return
            }
        } else if (forceRescan) {
            videoCacheDir.listFiles()?.forEach { it.delete() }
        }

        enforceBoundedCacheSize(rootCache, MAX_CACHE_BYTES)
        _state.value = SceneDetectionState.Running(uriKey, 0.02f, 0)

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, item.uri)
            val metaDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val durationMs = metaDur.takeIf { it > 0L } ?: item.durationMs
            if (durationMs <= 1500L) {
                _state.value = SceneDetectionState.Error("Video is too short for scene analysis.")
                return
            }

            // Sample at most ~60 evenly spaced timestamps (or every 3s for shorter videos)
            val maxSamples = if (lowMemoryMode) 36 else 60
            val stepMs = maxOf(2_500L, durationMs / maxSamples)
            val sampleW = if (lowMemoryMode) 72 else 96
            val sampleH = if (lowMemoryMode) 40 else 54
            val thumbW = if (lowMemoryMode) 128 else 160
            val thumbH = if (lowMemoryMode) 72 else 90

            val chapters = mutableListOf<VideoSceneChapter>()
            var prevHist: FloatArray? = null
            var lastSceneMs = -MIN_SCENE_GAP_MS
            val pixelBuffer = IntArray(sampleW * sampleH)

            var tMs = 0L
            var stepCount = 0
            val estimatedSteps = ((durationMs / stepMs) + 1).toInt().coerceAtLeast(1)

            while (tMs < durationMs && chapters.size < MAX_SCENES_PER_VIDEO) {
                currentCoroutineContext().ensureActive()
                val rawBmp = fetchScaledFrame(retriever, tMs * 1000L, sampleW, sampleH)
                if (rawBmp != null) {
                    val bmp = if (rawBmp.width != sampleW || rawBmp.height != sampleH) {
                        val scaled = rawBmp.scale(sampleW, sampleH)
                        rawBmp.recycle()
                        scaled
                    } else {
                        rawBmp
                    }
                    bmp.getPixels(pixelBuffer, 0, sampleW, 0, 0, sampleW, sampleH)
                    val hist = computeRgbHistogram(pixelBuffer)
                    val distance = prevHist?.let { computeHistogramDistance(it, hist) } ?: 1.0f

                    val shouldRecord = chapters.isEmpty() ||
                        (distance >= SCENE_THRESHOLD && (tMs - lastSceneMs) >= MIN_SCENE_GAP_MS)

                    if (shouldRecord) {
                        val thumbFile = File(videoCacheDir, "scene_${chapters.size + 1}_$tMs.jpg")
                        saveThumbnailBitmap(retriever, tMs * 1000L, thumbW, thumbH, bmp, thumbFile)
                        chapters.add(
                            VideoSceneChapter(
                                index = chapters.size + 1,
                                timestampMs = tMs,
                                thumbnailFile = thumbFile.takeIf { it.exists() },
                                transitionScore = distance
                            )
                        )
                        lastSceneMs = tMs
                    }
                    prevHist = hist
                    bmp.recycle()
                }
                stepCount++
                val progress = (stepCount.toFloat() / estimatedSteps.toFloat()).coerceIn(0.05f, 0.98f)
                _state.value = SceneDetectionState.Running(uriKey, progress, chapters.size)
                tMs += stepMs
            }

            if (chapters.isEmpty()) {
                _state.value = SceneDetectionState.Error("Unable to decode video frames for scene timeline.")
                return
            }

            writeCachedManifest(manifestFile, chapters)
            _state.value = SceneDetectionState.Completed(uriKey, chapters, fromCache = false)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            _state.value = SceneDetectionState.Error(t.message ?: "Scene detection failed.")
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun fetchScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetW,
                    targetH
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        }.getOrNull()
    }

    private fun saveThumbnailBitmap(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        thumbW: Int,
        thumbH: Int,
        fallbackLowRes: Bitmap,
        dest: File
    ) {
        val hiBmp = fetchScaledFrame(retriever, timeUs, thumbW, thumbH)
        val source = hiBmp ?: fallbackLowRes
        runCatching {
            FileOutputStream(dest).use { fos ->
                source.compress(Bitmap.CompressFormat.JPEG, 65, fos)
            }
        }
        if (hiBmp != null && hiBmp !== fallbackLowRes) {
            hiBmp.recycle()
        }
    }

    private fun readCachedChapters(dir: File, manifest: File): List<VideoSceneChapter> {
        return runCatching {
            manifest.readLines().mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size < 4) return@mapNotNull null
                val idx = parts[0].toIntOrNull() ?: return@mapNotNull null
                val ts = parts[1].toLongOrNull() ?: return@mapNotNull null
                val score = parts[2].toFloatOrNull() ?: 0f
                val fileName = parts[3]
                val file = File(dir, fileName).takeIf { it.exists() }
                VideoSceneChapter(idx, ts, file, score)
            }
        }.getOrDefault(emptyList())
    }

    private fun writeCachedManifest(manifest: File, chapters: List<VideoSceneChapter>) {
        runCatching {
            val content = chapters.joinToString("\n") { c ->
                "${c.index}|${c.timestampMs}|${c.transitionScore}|${c.thumbnailFile?.name.orEmpty()}"
            }
            manifest.writeText(content, Charsets.UTF_8)
        }
    }

    private fun enforceBoundedCacheSize(rootDir: File, maxBytes: Long) {
        val subDirs = rootDir.listFiles()?.filter { it.isDirectory } ?: return
        var total = subDirs.sumOf { dir -> dir.listFiles()?.sumOf { it.length() } ?: 0L }
        if (total <= maxBytes) return
        subDirs.sortedBy { it.lastModified() }.forEach { dir ->
            if (total <= maxBytes) return@forEach
            val dirBytes = dir.listFiles()?.sumOf { it.length() } ?: 0L
            dir.deleteRecursively()
            total -= dirBytes
        }
    }

    companion object {
        private const val SCENE_THRESHOLD = 0.42f
        private const val MIN_SCENE_GAP_MS = 4_000L
        private const val MAX_SCENES_PER_VIDEO = 32
        private const val MAX_CACHE_BYTES = 24L * 1024L * 1024L

        /**
         * Computes a normalized 48-bin RGB histogram (16 R + 16 G + 16 B bins).
         */
        fun computeRgbHistogram(pixels: IntArray): FloatArray {
            val hist = FloatArray(48)
            if (pixels.isEmpty()) return hist
            for (px in pixels) {
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                hist[r shr 4] += 1f
                hist[16 + (g shr 4)] += 1f
                hist[32 + (b shr 4)] += 1f
            }
            val inv = 1f / (pixels.size * 3f)
            for (i in hist.indices) {
                hist[i] *= inv
            }
            return hist
        }

        /**
         * Returns normalized L1 histogram difference in [0f, 2f].
         */
        fun computeHistogramDistance(histA: FloatArray, histB: FloatArray): Float {
            val len = minOf(histA.size, histB.size)
            if (len == 0) return 0f
            var sum = 0f
            for (i in 0 until len) {
                sum += abs(histA[i] - histB[i])
            }
            return sum
        }

        private fun sha256Short(raw: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return bytes.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}
