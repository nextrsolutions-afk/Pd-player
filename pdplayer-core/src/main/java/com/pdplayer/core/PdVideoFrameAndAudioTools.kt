package com.pdplayer.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

object PdVideoFrameAndAudioTools {

    suspend fun captureFrameToGallery(
        context: Context,
        videoUri: Uri,
        positionMs: Long,
        title: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoUri.scheme != "pdvault") { "Disabled for Private Vault media" }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, videoUri)
                val bitmap = retriever.getFrameAtTime(
                    positionMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST
                ) ?: throw IllegalStateException("Could not decode frame at current timestamp")

                val safeTitle = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
                val fileName = "PD_${safeTitle}_${System.currentTimeMillis()}.png"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PD Player")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val outUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to create screenshot entry")

                try {
                    context.contentResolver.openOutputStream(outUri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: throw IllegalStateException("Unable to write screenshot")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        context.contentResolver.update(outUri, values, null, null)
                    }
                    outUri
                } catch (t: Throwable) {
                    runCatching { context.contentResolver.delete(outUri, null, null) }
                    throw t
                } finally {
                    bitmap.recycle()
                }
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    suspend fun extractAudioToMusic(
        context: Context,
        videoUri: Uri,
        title: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoUri.scheme != "pdvault") { "Disabled for Private Vault media" }
            val extractor = MediaExtractor()
            val tempOut = File(context.cacheDir, "extract_${System.currentTimeMillis()}.m4a")
            try {
                extractor.setDataSource(context, videoUri, null)
                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex == -1 || audioFormat == null) {
                    throw IllegalStateException("No audio track found in this video")
                }

                val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime != MediaFormat.MIMETYPE_AUDIO_AAC &&
                    mime != "audio/mp4a-latm" &&
                    mime != MediaFormat.MIMETYPE_AUDIO_AMR_NB &&
                    mime != MediaFormat.MIMETYPE_AUDIO_AMR_WB
                ) {
                    throw IllegalStateException(
                        "Direct M4A extraction supports AAC/MP4 audio tracks (found $mime)"
                    )
                }

                extractor.selectTrack(audioTrackIndex)
                val muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val muxTrackIndex = muxer.addTrack(audioFormat)
                    muxer.start()
                    val maxBufSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(128 * 1024)
                    } else 256 * 1024
                    val buffer = ByteBuffer.allocate(maxBufSize)
                    val bufferInfo = MediaCodec.BufferInfo()

                    while (true) {
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = extractor.sampleTime
                        val sampleFlags = extractor.sampleFlags
                        var codecFlags = 0
                        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
                        ) {
                            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                        }
                        bufferInfo.flags = codecFlags
                        muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
                        extractor.advance()
                    }
                    muxer.stop()
                } finally {
                    runCatching { muxer.release() }
                }

                val safeTitle = title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
                val outName = "${safeTitle}_audio_${System.currentTimeMillis()}.m4a"
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, outName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/PD Player")
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                }
                val outUri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to save extracted audio")

                try {
                    tempOut.inputStream().use { input ->
                        context.contentResolver.openOutputStream(outUri)?.use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        } ?: throw IllegalStateException("Unable to write extracted audio")
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                        context.contentResolver.update(outUri, values, null, null)
                    }
                    outUri
                } catch (t: Throwable) {
                    runCatching { context.contentResolver.delete(outUri, null, null) }
                    throw t
                }
            } finally {
                runCatching { extractor.release() }
                tempOut.delete()
            }
        }
    }
}
