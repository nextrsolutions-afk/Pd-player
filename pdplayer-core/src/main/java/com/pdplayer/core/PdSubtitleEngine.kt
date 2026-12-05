package com.pdplayer.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import java.io.File
import java.nio.charset.Charset

data class PdSubtitleCueItem(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class PdSubtitlePreparationResult(
    val config: MediaItem.SubtitleConfiguration,
    val formatLabel: String,
    val warningMessage: String? = null,
    val parsedCues: List<PdSubtitleCueItem> = emptyList()
)

object PdSubtitleConverter {

    val SUPPORTED_ENCODINGS = listOf(
        "UTF-8",
        "ISO-8859-1",
        "Windows-1252",
        "UTF-16",
        "Shift_JIS",
        "EUC-KR",
        "GBK"
    )

    val SUPPORTED_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa", "smi", "mpl", "sub", "txt")

    fun detectFormat(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase()

    fun parseToCues(rawContent: String, ext: String): List<PdSubtitleCueItem> {
        val cleanRaw = rawContent.removePrefix("\uFEFF")
        return when (ext.lowercase()) {
            "srt" -> parseSrt(cleanRaw)
            "vtt" -> parseVtt(cleanRaw)
            "ass", "ssa" -> parseAss(cleanRaw)
            "smi" -> parseSmi(cleanRaw)
            "mpl" -> parseMpl(cleanRaw)
            "sub" -> parseSub(cleanRaw)
            "txt" -> parseTxt(cleanRaw)
            else -> emptyList()
        }
    }

    fun convertToWebVtt(rawContent: String, ext: String, delayMs: Long = 0L): String {
        val cues = parseToCues(rawContent, ext)
        return cuesToWebVtt(cues, delayMs)
    }

    fun cuesToWebVtt(cues: List<PdSubtitleCueItem>, delayMs: Long = 0L): String {
        val sb = StringBuilder("WEBVTT\n\n")
        cues.forEachIndexed { idx, cue ->
            val start = (cue.startMs + delayMs).coerceAtLeast(0L)
            val end = (cue.endMs + delayMs).coerceAtLeast(start + 200L)
            if (cue.text.isNotBlank()) {
                sb.append(idx + 1).append('\n')
                sb.append(formatVttTime(start)).append(" --> ").append(formatVttTime(end)).append('\n')
                sb.append(cue.text.trim()).append("\n\n")
            }
        }
        return sb.toString()
    }

    fun cuesToSrt(cues: List<PdSubtitleCueItem>, delayMs: Long = 0L): String {
        val sb = StringBuilder()
        var index = 1
        cues.forEach { cue ->
            val start = (cue.startMs + delayMs).coerceAtLeast(0L)
            val end = (cue.endMs + delayMs).coerceAtLeast(start + 200L)
            if (cue.text.isNotBlank()) {
                sb.append(index++).append('\n')
                sb.append(formatSrtTime(start)).append(" --> ").append(formatSrtTime(end)).append('\n')
                sb.append(cue.text.trim()).append("\n\n")
            }
        }
        return sb.toString()
    }

    fun shiftCues(cues: List<PdSubtitleCueItem>, deltaMs: Long): List<PdSubtitleCueItem> {
        if (deltaMs == 0L) return cues
        return cues.map { cue ->
            val start = (cue.startMs + deltaMs).coerceAtLeast(0L)
            val end = (cue.endMs + deltaMs).coerceAtLeast(start + 200L)
            cue.copy(startMs = start, endMs = end)
        }
    }

    fun rescaleCues(
        cues: List<PdSubtitleCueItem>,
        anchor1SubMs: Long,
        anchor1TargetMs: Long,
        anchor2SubMs: Long,
        anchor2TargetMs: Long
    ): List<PdSubtitleCueItem> {
        val subSpan = (anchor2SubMs - anchor1SubMs).toDouble()
        if (subSpan <= 500.0) {
            return shiftCues(cues, anchor1TargetMs - anchor1SubMs)
        }
        val targetSpan = (anchor2TargetMs - anchor1TargetMs).coerceAtLeast(500L).toDouble()
        val scale = (targetSpan / subSpan).coerceIn(0.5, 2.0)
        return cues.map { cue ->
            val s = kotlin.math.round(anchor1TargetMs + (cue.startMs - anchor1SubMs) * scale).toLong().coerceAtLeast(0L)
            val e = kotlin.math.round(anchor1TargetMs + (cue.endMs - anchor1SubMs) * scale).toLong().coerceAtLeast(s + 200L)
            cue.copy(startMs = s, endMs = e)
        }
    }

    fun searchCues(cues: List<PdSubtitleCueItem>, query: String): List<PdSubtitleCueItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return cues
        return cues.filter { it.text.lowercase().contains(q) }
    }

    fun scoreSubtitleMatch(videoBaseName: String, subtitleFileName: String): Int {
        val ext = detectFormat(subtitleFileName)
        if (ext !in SUPPORTED_EXTENSIONS || ext == "txt") {
            if (ext != "txt") return 0
        }
        val subBase = subtitleFileName.substringBeforeLast('.').trim()
        if (subBase.equals(videoBaseName.trim(), ignoreCase = true)) return 100

        // Common language suffix pattern: MovieTitle.en / MovieTitle_eng / MovieTitle.ur
        val withoutLang = subBase.replace(Regex("""(?i)[._\-](?:en|eng|ur|urd|hi|hin|es|spa|fr|fre|de|ger|ar|ara|ja|jpn|ko|kor|zh|chi|pt|por|ru|rus|forced|sdh|cc)$"""), "")
        if (withoutLang.equals(videoBaseName.trim(), ignoreCase = true)) return 90

        val normVideo = normalizeName(videoBaseName)
        val normSub = normalizeName(withoutLang)
        if (normVideo.isEmpty() || normSub.isEmpty()) return 0
        if (normVideo == normSub) return 82
        if (normSub.startsWith(normVideo) || normVideo.startsWith(normSub)) {
            val minLen = minOf(normVideo.length, normSub.length)
            if (minLen >= 6) return 68
        }

        val vTokens = tokenize(videoBaseName)
        val sTokens = tokenize(withoutLang)
        if (vTokens.isEmpty() || sTokens.isEmpty()) return 0
        val overlap = vTokens.intersect(sTokens).size
        val ratio = overlap.toDouble() / maxOf(vTokens.size, sTokens.size).toDouble()
        return if (overlap >= 2 && ratio >= 0.65) (45 + (ratio * 25).toInt()) else 0
    }

    private fun normalizeName(raw: String): String =
        raw.lowercase().replace(Regex("""[^a-z0-9]"""), "")

    private fun tokenize(raw: String): Set<String> =
        raw.lowercase().split(Regex("""[^a-z0-9]+""")).filter { it.length >= 2 }.toSet()

    fun parseSrt(raw: String): List<PdSubtitleCueItem> {
        val blocks = raw.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
            .split(Regex("\n{2,}"))
        val cues = mutableListOf<PdSubtitleCueItem>()
        val timeRegex = Regex("""(\d{1,2}:\d{2}:\d{2}[,.]\d{1,3})\s*-->\s*(\d{1,2}:\d{2}:\d{2}[,.]\d{1,3})""")
        for (block in blocks) {
            val lines = block.lines()
            val timeIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeIdx == -1) continue
            val match = timeRegex.find(lines[timeIdx]) ?: continue
            val start = parseTimestampMs(match.groupValues[1])
            val end = parseTimestampMs(match.groupValues[2])
            val text = lines.drop(timeIdx + 1).joinToString("\n").stripHtmlBasic()
            if (text.isNotBlank()) cues.add(PdSubtitleCueItem(start, end, text))
        }
        return cues
    }

    fun parseVtt(raw: String): List<PdSubtitleCueItem> {
        val cleaned = raw.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
            .removePrefix("WEBVTT")
        val blocks = cleaned.trim().split(Regex("\n{2,}"))
        val cues = mutableListOf<PdSubtitleCueItem>()
        val timeRegex = Regex("""((?:\d{1,2}:)?\d{2}:\d{2}\.\d{1,3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}\.\d{1,3})""")
        for (block in blocks) {
            val lines = block.lines()
            val timeIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeIdx == -1) continue
            val match = timeRegex.find(lines[timeIdx]) ?: continue
            val start = parseTimestampMs(match.groupValues[1])
            val end = parseTimestampMs(match.groupValues[2])
            val text = lines.drop(timeIdx + 1).joinToString("\n").stripHtmlBasic()
            if (text.isNotBlank()) cues.add(PdSubtitleCueItem(start, end, text))
        }
        return cues
    }

    fun parseAss(raw: String): List<PdSubtitleCueItem> {
        val cues = mutableListOf<PdSubtitleCueItem>()
        raw.removePrefix("\uFEFF").replace("\r\n", "\n").lines().forEach { line ->
            if (line.startsWith("Dialogue:", ignoreCase = true)) {
                val payload = line.substringAfter(":").trim()
                val parts = payload.split(",", limit = 10)
                if (parts.size >= 10) {
                    val start = parseAssTimeMs(parts[1].trim())
                    val end = parseAssTimeMs(parts[2].trim())
                    val text = parts[9]
                        .replace(Regex("""\{[^}]*}"""), "")
                        .replace("\\N", "\n")
                        .replace("\\n", "\n")
                        .replace("\\h", " ")
                        .trim()
                    if (text.isNotBlank()) cues.add(PdSubtitleCueItem(start, end, text))
                }
            }
        }
        return cues
    }

    fun parseSmi(raw: String): List<PdSubtitleCueItem> {
        val syncRegex = Regex(
            """<SYNC\s+Start\s*=\s*(\d+)[^>]*>(.*?)(?=<SYNC\s+Start=|</BODY>|\z)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val rawCues = mutableListOf<Pair<Long, String>>()
        syncRegex.findAll(raw).forEach { match ->
            val startMs = match.groupValues[1].toLongOrNull() ?: return@forEach
            val body = match.groupValues[2]
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<[^>]+>"""), "")
                .replace("&nbsp;", " ")
                .trim()
            rawCues.add(startMs to body)
        }
        val cues = mutableListOf<PdSubtitleCueItem>()
        for (i in rawCues.indices) {
            val (start, text) = rawCues[i]
            if (text.isBlank()) continue
            val end = rawCues.getOrNull(i + 1)?.first ?: (start + 4000L)
            cues.add(PdSubtitleCueItem(start, maxOf(end, start + 300L), text))
        }
        return cues
    }

    fun parseMpl(raw: String): List<PdSubtitleCueItem> {
        val regex = Regex("""^\[(\d+)]\[(\d+)](.+)$""")
        val cues = mutableListOf<PdSubtitleCueItem>()
        raw.replace("\r\n", "\n").lines().forEach { line ->
            val match = regex.find(line.trim()) ?: return@forEach
            val start = (match.groupValues[1].toLongOrNull() ?: 0L) * 100L
            val end = (match.groupValues[2].toLongOrNull() ?: 0L) * 100L
            val text = match.groupValues[3].replace("|", "\n").trim()
            if (text.isNotBlank()) cues.add(PdSubtitleCueItem(start, maxOf(end, start + 300L), text))
        }
        return cues
    }

    fun parseSub(raw: String, fps: Double = 25.0): List<PdSubtitleCueItem> {
        val microDvdRegex = Regex("""^\{(\d+)}\{(\d+)}(.+)$""")
        val cues = mutableListOf<PdSubtitleCueItem>()
        val lines = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n").lines()
        for (line in lines) {
            val match = microDvdRegex.find(line.trim()) ?: continue
            val startFrame = match.groupValues[1].toLongOrNull() ?: continue
            val endFrame = match.groupValues[2].toLongOrNull() ?: continue
            val startMs = ((startFrame / fps) * 1000.0).toLong()
            val endMs = ((endFrame / fps) * 1000.0).toLong()
            val text = match.groupValues[3]
                .replace(Regex("""\{[^}]*}"""), "")
                .replace("|", "\n")
                .trim()
            if (text.isNotBlank()) cues.add(PdSubtitleCueItem(startMs, maxOf(endMs, startMs + 300L), text))
        }
        if (cues.isNotEmpty()) return cues

        val svTimeRegex = Regex("""^(\d{1,2}:\d{2}:\d{2}\.\d{1,2}),(\d{1,2}:\d{2}:\d{2}\.\d{1,2})$""")
        var i = 0
        while (i < lines.size) {
            val match = svTimeRegex.find(lines[i].trim())
            if (match != null) {
                val start = parseTimestampMs(match.groupValues[1])
                val end = parseTimestampMs(match.groupValues[2])
                val textLines = mutableListOf<String>()
                var j = i + 1
                while (j < lines.size && lines[j].isNotBlank() && !svTimeRegex.matches(lines[j].trim())) {
                    textLines.add(lines[j].replace("[br]", "\n", ignoreCase = true).trim())
                    j++
                }
                val text = textLines.joinToString("\n").trim()
                if (text.isNotBlank()) cues.add(PdSubtitleCueItem(start, maxOf(end, start + 300L), text))
                i = j
            } else {
                i++
            }
        }
        return cues
    }

    fun parseTxt(raw: String): List<PdSubtitleCueItem> {
        val clean = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        val tmRegex = Regex("""^\[?(\d{1,2}:\d{2}:\d{2})]?[:\s]+(.+)$""")
        val timed = mutableListOf<Pair<Long, String>>()
        clean.lines().forEach { line ->
            val match = tmRegex.find(line.trim()) ?: return@forEach
            val startMs = parseTimestampMs(match.groupValues[1] + ".000")
            val text = match.groupValues[2].replace("|", "\n").trim()
            if (text.isNotBlank()) timed.add(startMs to text)
        }
        if (timed.isNotEmpty()) {
            return timed.mapIndexed { idx, (start, text) ->
                val nextStart = timed.getOrNull(idx + 1)?.first ?: (start + 4000L)
                PdSubtitleCueItem(start, minOf(nextStart, start + 5000L).coerceAtLeast(start + 400L), text)
            }
        }
        val microOrSub = parseSub(clean)
        if (microOrSub.isNotEmpty()) return microOrSub
        return parseMpl(clean)
    }

    private fun parseTimestampMs(ts: String): Long {
        val norm = ts.replace(',', '.')
        val parts = norm.split(":")
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: 0L
                val m = parts[1].toLongOrNull() ?: 0L
                val secParts = parts[2].split(".")
                val s = secParts[0].toLongOrNull() ?: 0L
                val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                ((h * 3600L) + (m * 60L) + s) * 1000L + ms
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: 0L
                val secParts = parts[1].split(".")
                val s = secParts[0].toLongOrNull() ?: 0L
                val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                ((m * 60L) + s) * 1000L + ms
            }
            else -> 0L
        }
    }

    private fun parseAssTimeMs(ts: String): Long {
        val parts = ts.split(":")
        if (parts.size != 3) return 0L
        val h = parts[0].toLongOrNull() ?: 0L
        val m = parts[1].toLongOrNull() ?: 0L
        val secParts = parts[2].split(".")
        val s = secParts[0].toLongOrNull() ?: 0L
        val cs = secParts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L + (cs * 10L)
    }

    private fun formatVttTime(ms: Long): String {
        val totalSec = ms / 1000L
        val remMs = ms % 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return "%02d:%02d:%02d.%03d".format(h, m, s, remMs)
    }

    private fun formatSrtTime(ms: Long): String {
        val totalSec = ms / 1000L
        val remMs = ms % 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return "%02d:%02d:%02d,%03d".format(h, m, s, remMs)
    }

    private fun String.stripHtmlBasic(): String =
        replace(Regex("""<[^>]+>"""), "").trim()
}

class PdSubtitleEngine(private val context: Context) {

    fun findMatchingExternalSubtitle(
        absolutePath: String?,
        displayName: String? = null,
        title: String? = null
    ): Uri? {
        val absPath = absolutePath ?: return null
        val videoFile = File(absPath)
        val parent = videoFile.parentFile ?: return null
        if (!parent.exists() || !parent.canRead()) return null
        val candidateBaseNames = listOfNotNull(
            videoFile.nameWithoutExtension.takeIf { it.isNotBlank() },
            displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() },
            title?.takeIf { it.isNotBlank() }
        ).distinct()

        val searchDirs = buildList {
            add(parent)
            listOf("Subs", "subs", "Subtitles", "subtitles").forEach { subFolder ->
                val dir = File(parent, subFolder)
                if (dir.exists() && dir.isDirectory && dir.canRead()) add(dir)
            }
        }

        val candidates = searchDirs
            .flatMap { dir -> dir.listFiles()?.toList().orEmpty() }
            .filter { file ->
                file.isFile &&
                    PdSubtitleConverter.detectFormat(file.name) in PdSubtitleConverter.SUPPORTED_EXTENSIONS
            }

        val bestMatch = candidates
            .mapNotNull { file ->
                val ext = PdSubtitleConverter.detectFormat(file.name)
                if (ext == "idx") return@mapNotNull null
                val score = candidateBaseNames.maxOfOrNull { base ->
                    PdSubtitleConverter.scoreSubtitleMatch(base, file.name)
                } ?: 0
                if (score >= 45) score to file else null
            }
            .sortedWith(
                compareByDescending<Pair<Int, File>> { it.first }
                    .thenBy { if (PdSubtitleConverter.detectFormat(it.second.name) == "txt") 1 else 0 }
            )
            .firstOrNull()?.second

        return bestMatch?.let { Uri.fromFile(it) }
    }

    fun loadExternalSubtitleCues(
        uri: Uri,
        encodingCharset: String = "UTF-8"
    ): Result<List<PdSubtitleCueItem>> = runCatching {
        val fileName = resolveFileName(uri)
        val ext = PdSubtitleConverter.detectFormat(fileName)
        if (ext == "idx") {
            throw IllegalArgumentException("VobSub .idx bitmap indices are not text subtitles.")
        }
        if (ext !in PdSubtitleConverter.SUPPORTED_EXTENSIONS) {
            throw IllegalArgumentException("Unsupported subtitle format: .$ext")
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open subtitle file")
        val charset = runCatching { Charset.forName(encodingCharset) }.getOrDefault(Charsets.UTF_8)
        val rawText = String(bytes, charset).removePrefix("\uFEFF")
        PdSubtitleConverter.parseToCues(rawText, ext)
    }

    fun writeTempVttFromCues(cues: List<PdSubtitleCueItem>, delayMs: Long = 0L): File {
        val cacheDir = File(context.cacheDir, "subtitles").apply { if (!exists()) mkdirs() }
        val vttText = PdSubtitleConverter.cuesToWebVtt(cues, delayMs)
        val outFile = File(cacheDir, "sub_edited_${System.currentTimeMillis()}.vtt")
        outFile.writeText(vttText, Charsets.UTF_8)
        return outFile
    }

    fun prepareExternalSubtitle(
        uri: Uri,
        encodingCharset: String,
        delayMs: Long
    ): Result<PdSubtitlePreparationResult> = runCatching {
        val fileName = resolveFileName(uri)
        val ext = PdSubtitleConverter.detectFormat(fileName)

        if (ext == "idx") {
            throw IllegalArgumentException(
                "VobSub .idx files reference binary DVD bitmap .sub streams; please select a text subtitle (.srt, .ass, .ssa, .vtt, .smi, .mpl, text .sub, or .txt)."
            )
        }
        if (ext !in PdSubtitleConverter.SUPPORTED_EXTENSIONS) {
            throw IllegalArgumentException("Unsupported subtitle format: .$ext")
        }

        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open subtitle file")

        if (ext == "sub" && bytes.size >= 4 &&
            bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
            bytes[2] == 0x01.toByte() && bytes[3] == 0xBA.toByte()
        ) {
            throw IllegalArgumentException(
                "Binary VobSub .sub bitmap subtitles are not supported by text rendering; select a MicroDVD/SubViewer text .sub or .srt/.ass/.vtt file."
            )
        }

        val charset = runCatching { Charset.forName(encodingCharset) }.getOrDefault(Charsets.UTF_8)
        val rawText = String(bytes, charset).removePrefix("\uFEFF")
        val parsedCues = PdSubtitleConverter.parseToCues(rawText, ext)
        if (parsedCues.isEmpty()) {
            throw IllegalArgumentException("No valid timed cues found in $fileName")
        }

        val cacheDir = File(context.cacheDir, "subtitles").apply { if (!exists()) mkdirs() }
        val needsConversionOrShift = ext !in setOf("srt", "vtt", "ass", "ssa") ||
            delayMs != 0L ||
            !encodingCharset.equals("UTF-8", ignoreCase = true)

        if (!needsConversionOrShift) {
            val mime = when (ext) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.TEXT_VTT
            }
            val config = MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setLanguage("und")
                .setLabel(fileName)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            return@runCatching PdSubtitlePreparationResult(config, ext.uppercase(), parsedCues = parsedCues)
        }

        val vttText = PdSubtitleConverter.cuesToWebVtt(parsedCues, delayMs)
        val outFile = File(cacheDir, "sub_${System.currentTimeMillis()}.vtt")
        outFile.writeText(vttText, Charsets.UTF_8)

        val config = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(outFile))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage("und")
            .setLabel("$fileName (${ext.uppercase()})")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        PdSubtitlePreparationResult(config, "${ext.uppercase()} → VTT", parsedCues = parsedCues)
    }

    private fun resolveFileName(uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "subtitle.srt").name
        var name = uri.lastPathSegment ?: "subtitle.srt"
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = c.getString(idx) ?: name
                }
            }
        }
        return name
    }
}
