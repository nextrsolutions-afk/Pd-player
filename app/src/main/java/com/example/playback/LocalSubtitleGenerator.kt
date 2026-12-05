package com.example.playback

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import com.example.domain.model.MediaItemModel
import com.pdplayer.core.PdAudioSpeechSegmenter
import com.pdplayer.core.PdSubtitleConverter
import com.pdplayer.core.PdSubtitleCueItem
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

enum class SubtitleLanguageOption(val tag: String, val label: String) {
    ENGLISH("en-US", "English"),
    URDU("ur-PK", "Urdu"),
    HINDI("hi-IN", "Hindi"),
    SPANISH("es-ES", "Spanish"),
    FRENCH("fr-FR", "French"),
    GERMAN("de-DE", "German"),
    ARABIC("ar-SA", "Arabic"),
    JAPANESE("ja-JP", "Japanese"),
    KOREAN("ko-KR", "Korean"),
    CHINESE("zh-CN", "Chinese")
}

sealed interface SubtitleGenerationState {
    data object Idle : SubtitleGenerationState
    data class Running(
        val stage: String,
        val progressFraction: Float,
        val processedSegments: Int,
        val totalSegments: Int
    ) : SubtitleGenerationState

    data class Completed(
        val cues: List<PdSubtitleCueItem>,
        val savedSrtFile: File,
        val savedVttFile: File,
        val usedSpeechToText: Boolean,
        val notes: String
    ) : SubtitleGenerationState

    data class Error(val message: String) : SubtitleGenerationState
}

/**
 * Zero-cost offline-first subtitle generator powered by [PdAudioSpeechSegmenter] (streaming
 * MediaExtractor + MediaCodec -> 16 kHz mono PCM + adaptive energy VAD) paired with Android's
 * built-in on-device [SpeechRecognizer] (API 33+ audio-pipe input).
 *
 * When a device lacks Android 13+ on-device speech recognition packs or cannot initialize
 * on-device STT, this engine cleanly outputs accurate speech-timestamped VAD draft cues so the
 * user can type/edit text directly in the Cue Editor without ever faking transcripts.
 */
class LocalSubtitleGenerator(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<SubtitleGenerationState>(SubtitleGenerationState.Idle)
    val state: StateFlow<SubtitleGenerationState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun isOnDeviceSpeechToTextSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
    }

    fun getAvailableStorageMb(): Long {
        return runCatching {
            val stat = StatFs(appContext.filesDir.absolutePath)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    /**
     * Explicit user-initiated language pack download request (never called automatically).
     */
    fun requestOfflineLanguagePackDownload(languageTag: String): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return Result.failure(
                UnsupportedOperationException("On-device speech packs require Android 13 (API 33) or newer.")
            )
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
            return Result.failure(
                IllegalStateException("On-device SpeechRecognizer service is unavailable on this device.")
            )
        }
        return runCatching {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            try {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                }
                recognizer.triggerModelDownload(intent)
                "Requested Android offline speech pack download (~45-80 MB) for $languageTag."
            } finally {
                recognizer.destroy()
            }
        }
    }

    fun startGeneration(item: MediaItemModel, languageTag: String) {
        if (item.isPrivate || item.uri.scheme == "pdvault") {
            _state.value = SubtitleGenerationState.Error(
                "AI speech extraction is disabled for Private Vault media to preserve strict zero-leak isolation."
            )
            return
        }
        if (item.isNetworkStream) {
            _state.value = SubtitleGenerationState.Error(
                "Offline speech extraction requires a local video file on device storage."
            )
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            runGeneration(item, languageTag)
        }
    }

    fun cancelGeneration() {
        activeJob?.cancel()
        activeJob = null
        _state.value = SubtitleGenerationState.Idle
    }

    fun resetState() {
        if (activeJob?.isActive != true) {
            _state.value = SubtitleGenerationState.Idle
        }
    }

    fun release() {
        activeJob?.cancel()
        activeJob = null
        scope.cancel()
    }

    private suspend fun runGeneration(item: MediaItemModel, languageTag: String) {
        _state.value = SubtitleGenerationState.Running(
            stage = "Decoding audio & detecting speech segments...",
            progressFraction = 0.02f,
            processedSegments = 0,
            totalSegments = 0
        )

        val sttSupported = isOnDeviceSpeechToTextSupported()
        val generatedCues = mutableListOf<PdSubtitleCueItem>()
        var sttSucceededCount = 0
        var sttAttempted = false

        val extractResult = PdAudioSpeechSegmenter.extractSpeechChunks(
            context = appContext,
            videoUri = item.uri,
            onProgress = { decodeFraction ->
                val cur = _state.value
                val processed = (cur as? SubtitleGenerationState.Running)?.processedSegments ?: 0
                val total = (cur as? SubtitleGenerationState.Running)?.totalSegments ?: 0
                _state.value = SubtitleGenerationState.Running(
                    stage = if (sttSupported) {
                        "Analyzing audio & transcribing ($languageTag)..."
                    } else {
                        "Detecting speech intervals locally..."
                    },
                    progressFraction = (decodeFraction * 0.95f).coerceIn(0.02f, 0.95f),
                    processedSegments = processed,
                    totalSegments = total
                )
            },
            onChunk = { chunk ->
                currentCoroutineContext().ensureActive()
                var recognizedText: String? = null
                if (sttSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    sttAttempted = true
                    recognizedText = recognizePcmChunkOnDevice(
                        samples16k = chunk.pcm16Samples,
                        languageTag = languageTag
                    )
                    if (!recognizedText.isNullOrBlank()) {
                        sttSucceededCount++
                    }
                }
                val cueText = recognizedText?.takeIf { it.isNotBlank() }
                    ?: "[Speech #${chunk.index}]"
                generatedCues.add(
                    PdSubtitleCueItem(
                        startMs = chunk.startMs,
                        endMs = chunk.endMs,
                        text = cueText
                    )
                )
                val prevFrac = (_state.value as? SubtitleGenerationState.Running)?.progressFraction ?: 0.5f
                _state.value = SubtitleGenerationState.Running(
                    stage = if (sttSupported) {
                        "Processed segment #${chunk.index} ($languageTag)"
                    } else {
                        "Detected speech segment #${chunk.index}"
                    },
                    progressFraction = prevFrac,
                    processedSegments = generatedCues.size,
                    totalSegments = generatedCues.size
                )
            }
        )

        extractResult.onFailure { err ->
            _state.value = SubtitleGenerationState.Error(
                err.message ?: "Failed to decode audio from video for subtitle generation."
            )
            return
        }

        if (generatedCues.isEmpty()) {
            _state.value = SubtitleGenerationState.Error(
                "No audible speech intervals detected in the primary audio track."
            )
            return
        }

        val (srtFile, vttFile) = withContext(Dispatchers.IO) {
            val outDir = File(appContext.filesDir, "generated_subtitles").apply {
                if (!exists()) mkdirs()
            }
            val safeBase = (item.displayName.ifBlank { item.title })
                .substringBeforeLast('.')
                .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
                .take(48)
                .ifBlank { "video" }
            val stamp = System.currentTimeMillis()
            val srtOut = File(outDir, "${safeBase}_$stamp.srt")
            val vttOut = File(outDir, "${safeBase}_$stamp.vtt")
            srtOut.writeText(PdSubtitleConverter.cuesToSrt(generatedCues), Charsets.UTF_8)
            vttOut.writeText(PdSubtitleConverter.cuesToWebVtt(generatedCues), Charsets.UTF_8)
            srtOut to vttOut
        }

        val usedStt = sttSucceededCount > 0
        val notes = when {
            usedStt && sttSucceededCount == generatedCues.size ->
                "Transcribed all ${generatedCues.size} segments offline using Android on-device speech recognition ($languageTag)."
            usedStt ->
                "Transcribed $sttSucceededCount of ${generatedCues.size} segments offline ($languageTag). Remaining segments use timestamped draft markers ready for editing."
            sttAttempted ->
                "On-device speech model for $languageTag is not installed yet or returned empty audio text. Generated ${generatedCues.size} speech-timestamped VAD draft cues — tap Download Pack or edit cues directly."
            else ->
                "Android 13+ on-device speech recognition is unavailable on this OS/device. Generated ${generatedCues.size} speech-timestamped VAD draft cues ready for editing & SRT/VTT export."
        }

        _state.value = SubtitleGenerationState.Completed(
            cues = generatedCues,
            savedSrtFile = srtFile,
            savedVttFile = vttFile,
            usedSpeechToText = usedStt,
            notes = notes
        )
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun recognizePcmChunkOnDevice(
        samples16k: ShortArray,
        languageTag: String
    ): String? {
        if (samples16k.isEmpty()) return null
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return null
        val readFd = pipe[0]
        val writeFd = pipe[1]

        // Stream little-endian PCM16 samples into the write end of the pipe on IO
        val writerJob = scope.launch(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { os ->
                    val chunkShorts = 2048
                    val byteBuf = ByteBuffer.allocate(chunkShorts * 2).order(ByteOrder.LITTLE_ENDIAN)
                    var idx = 0
                    while (idx < samples16k.size) {
                        val count = minOf(chunkShorts, samples16k.size - idx)
                        byteBuf.clear()
                        for (i in 0 until count) {
                            byteBuf.putShort(samples16k[idx + i])
                        }
                        os.write(byteBuf.array(), 0, count * 2)
                        idx += count
                    }
                    os.flush()
                }
            } catch (_: IOException) {
                // Pipe closed early if recognizer stops or coroutine cancels
            }
        }

        return try {
            withTimeoutOrNull(12_000L) {
                withContext(Dispatchers.Main.immediate) {
                    suspendCancellableCoroutine<String?> { cont ->
                        val recognizer = runCatching {
                            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                        }.getOrNull()

                        if (recognizer == null) {
                            runCatching { readFd.close() }
                            if (cont.isActive) cont.resume(null)
                            return@suspendCancellableCoroutine
                        }

                        var settled = false
                        fun finish(value: String?) {
                            if (settled) return
                            settled = true
                            runCatching { recognizer.destroy() }
                            runCatching { readFd.close() }
                            if (cont.isActive) cont.resume(value)
                        }

                        cont.invokeOnCancellation {
                            runCatching { recognizer.cancel() }
                            runCatching { recognizer.destroy() }
                            runCatching { readFd.close() }
                        }

                        recognizer.setRecognitionListener(object : RecognitionListener {
                            override fun onReadyForSpeech(params: Bundle?) = Unit
                            override fun onBeginningOfSpeech() = Unit
                            override fun onRmsChanged(rmsdB: Float) = Unit
                            override fun onBufferReceived(buffer: ByteArray?) = Unit
                            override fun onEndOfSpeech() = Unit
                            override fun onPartialResults(partialResults: Bundle?) = Unit
                            override fun onEvent(eventType: Int, params: Bundle?) = Unit

                            override fun onError(error: Int) {
                                finish(null)
                            }

                            override fun onResults(results: Bundle?) {
                                val text = results
                                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                    ?.firstOrNull()
                                    ?.trim()
                                    ?.takeIf { it.isNotEmpty() }
                                finish(text)
                            }
                        })

                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                            putExtra(
                                RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                            putExtra(
                                RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,
                                PdAudioSpeechSegmenter.TARGET_SAMPLE_RATE
                            )
                        }
                        runCatching { recognizer.startListening(intent) }
                            .onFailure { finish(null) }
                    }
                }
            }
        } finally {
            writerJob.cancel()
            runCatching { readFd.close() }
            runCatching { writeFd.close() }
        }
    }
}
