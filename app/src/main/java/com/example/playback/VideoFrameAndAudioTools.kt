package com.example.playback

import android.content.Context
import android.net.Uri
import com.pdplayer.core.PdVideoFrameAndAudioTools

object VideoFrameAndAudioTools {

    suspend fun captureFrameToGallery(
        context: Context,
        videoUri: Uri,
        positionMs: Long,
        title: String
    ): Result<Uri> = PdVideoFrameAndAudioTools.captureFrameToGallery(context, videoUri, positionMs, title)

    suspend fun extractAudioToMusic(
        context: Context,
        videoUri: Uri,
        title: String
    ): Result<Uri> = PdVideoFrameAndAudioTools.extractAudioToMusic(context, videoUri, title)
}
