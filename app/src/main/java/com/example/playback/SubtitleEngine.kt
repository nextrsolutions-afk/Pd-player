package com.example.playback

import android.content.Context
import android.net.Uri
import com.example.domain.model.MediaItemModel
import com.pdplayer.core.PdSubtitleConverter
import com.pdplayer.core.PdSubtitleCueItem
import com.pdplayer.core.PdSubtitleEngine
import com.pdplayer.core.PdSubtitlePreparationResult

typealias SubtitleCueItem = PdSubtitleCueItem
typealias SubtitlePreparationResult = PdSubtitlePreparationResult

object SubtitleConverter {
    val SUPPORTED_ENCODINGS = PdSubtitleConverter.SUPPORTED_ENCODINGS
    val SUPPORTED_EXTENSIONS = PdSubtitleConverter.SUPPORTED_EXTENSIONS

    fun detectFormat(fileName: String): String = PdSubtitleConverter.detectFormat(fileName)

    fun parseToCues(rawContent: String, ext: String): List<SubtitleCueItem> =
        PdSubtitleConverter.parseToCues(rawContent, ext)

    fun convertToWebVtt(rawContent: String, ext: String, delayMs: Long = 0L): String =
        PdSubtitleConverter.convertToWebVtt(rawContent, ext, delayMs)

    fun cuesToWebVtt(cues: List<SubtitleCueItem>, delayMs: Long = 0L): String =
        PdSubtitleConverter.cuesToWebVtt(cues, delayMs)

    fun cuesToSrt(cues: List<SubtitleCueItem>, delayMs: Long = 0L): String =
        PdSubtitleConverter.cuesToSrt(cues, delayMs)

    fun shiftCues(cues: List<SubtitleCueItem>, deltaMs: Long): List<SubtitleCueItem> =
        PdSubtitleConverter.shiftCues(cues, deltaMs)

    fun rescaleCues(
        cues: List<SubtitleCueItem>,
        anchor1SubMs: Long,
        anchor1TargetMs: Long,
        anchor2SubMs: Long,
        anchor2TargetMs: Long
    ): List<SubtitleCueItem> =
        PdSubtitleConverter.rescaleCues(cues, anchor1SubMs, anchor1TargetMs, anchor2SubMs, anchor2TargetMs)

    fun searchCues(cues: List<SubtitleCueItem>, query: String): List<SubtitleCueItem> =
        PdSubtitleConverter.searchCues(cues, query)

    fun scoreSubtitleMatch(videoBaseName: String, subtitleFileName: String): Int =
        PdSubtitleConverter.scoreSubtitleMatch(videoBaseName, subtitleFileName)

    fun parseSrt(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseSrt(raw)
    fun parseVtt(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseVtt(raw)
    fun parseAss(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseAss(raw)
    fun parseSmi(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseSmi(raw)
    fun parseMpl(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseMpl(raw)
    fun parseSub(raw: String, fps: Double = 25.0): List<SubtitleCueItem> = PdSubtitleConverter.parseSub(raw, fps)
    fun parseTxt(raw: String): List<SubtitleCueItem> = PdSubtitleConverter.parseTxt(raw)
}

class SubtitleEngine(context: Context) {
    private val core = PdSubtitleEngine(context)

    fun findMatchingExternalSubtitle(videoItem: MediaItemModel): Uri? =
        core.findMatchingExternalSubtitle(
            absolutePath = videoItem.absolutePath,
            displayName = videoItem.displayName,
            title = videoItem.title
        )

    fun prepareExternalSubtitle(
        uri: Uri,
        encodingCharset: String,
        delayMs: Long
    ): Result<SubtitlePreparationResult> =
        core.prepareExternalSubtitle(uri, encodingCharset, delayMs)

    fun loadExternalSubtitleCues(
        uri: Uri,
        encodingCharset: String = "UTF-8"
    ): Result<List<SubtitleCueItem>> =
        core.loadExternalSubtitleCues(uri, encodingCharset)
}
