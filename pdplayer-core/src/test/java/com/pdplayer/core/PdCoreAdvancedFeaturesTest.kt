package com.pdplayer.core

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdCoreAdvancedFeaturesTest {

    @Test
    fun `PdSubtitleConverter matches filenames, shifts, rescales drift, searches and exports SRT roundtrip`() {
        assertEquals(100, PdSubtitleConverter.scoreSubtitleMatch("Inception_2010", "Inception_2010.srt"))
        assertEquals(90, PdSubtitleConverter.scoreSubtitleMatch("Inception_2010", "Inception_2010.en.srt"))
        assertTrue(PdSubtitleConverter.scoreSubtitleMatch("Inception 2010", "Inception.2010.eng.vtt") >= 80)
        assertEquals(0, PdSubtitleConverter.scoreSubtitleMatch("Inception_2010", "Completely_Other_Movie.srt"))

        val cues = listOf(
            PdSubtitleCueItem(startMs = 2_000L, endMs = 4_000L, text = "First line"),
            PdSubtitleCueItem(startMs = 10_000L, endMs = 12_000L, text = "Second dialogue cue")
        )

        val shifted = PdSubtitleConverter.shiftCues(cues, -1_500L)
        assertEquals(500L, shifted[0].startMs)
        assertEquals(8_500L, shifted[1].startMs)

        // Two-point linear drift rescale: sub span 2s..10s (8s) -> target 4s..20s (16s, 2x scale)
        val rescaled = PdSubtitleConverter.rescaleCues(
            cues = cues,
            anchor1SubMs = 2_000L,
            anchor1TargetMs = 4_000L,
            anchor2SubMs = 10_000L,
            anchor2TargetMs = 20_000L
        )
        assertEquals(4_000L, rescaled[0].startMs)
        assertEquals(8_000L, rescaled[0].endMs)
        assertEquals(20_000L, rescaled[1].startMs)

        val searched = PdSubtitleConverter.searchCues(cues, "dialogue")
        assertEquals(1, searched.size)
        assertEquals("Second dialogue cue", searched[0].text)

        val srt = PdSubtitleConverter.cuesToSrt(cues)
        val parsedBack = PdSubtitleConverter.parseToCues(srt, "srt")
        assertEquals(2, parsedBack.size)
        assertEquals(2_000L, parsedBack[0].startMs)
        assertEquals("Second dialogue cue", parsedBack[1].text)
    }

    @Test
    fun `PdAudioSpeechSegmenter detects intervals on speech bursts, splits long runs and downsamples accurately`() {
        val sr = PdAudioSpeechSegmenter.TARGET_SAMPLE_RATE
        // Silent buffer -> 0 intervals
        val silent = ShortArray(sr * 3)
        assertTrue(PdAudioSpeechSegmenter.detectSpeechIntervals(silent, sr).isEmpty())

        // Construct 6s buffer: 1s quiet, 1.5s speech tone, 1s quiet, 1.5s speech tone, 1s quiet
        val samples = ShortArray(sr * 6)
        for (i in samples.indices) {
            val t = i.toDouble() / sr
            val inBurst1 = t in 1.0..2.5
            val inBurst2 = t in 3.5..5.0
            samples[i] = if (inBurst1 || inBurst2) {
                (sin(2.0 * PI * 440.0 * t) * 9000.0).toInt().toShort()
            } else {
                0
            }
        }
        val intervals = PdAudioSpeechSegmenter.detectSpeechIntervals(samples, sr)
        assertEquals(2, intervals.size)
        assertTrue(intervals[0].startMs in 850L..1150L)
        assertTrue(intervals[1].startMs in 3350L..3650L)

        // Long continuous speech burst (14s) with maxSegmentDurationMs = 5000 must split into >= 2 cues
        val longSpeech = ShortArray(sr * 14) { i ->
            val t = i.toDouble() / sr
            (sin(2.0 * PI * 320.0 * t) * 8000.0).toInt().toShort()
        }
        val splitIntervals = PdAudioSpeechSegmenter.detectSpeechIntervals(
            samples16k = longSpeech,
            sampleRateHz = sr,
            maxSegmentDurationMs = 5_000L
        )
        assertTrue(splitIntervals.size >= 2)
        assertTrue(splitIntervals.all { (it.endMs - it.startMs) <= 5_200L })

        // 48kHz -> 16kHz downsample preserves 1/3 sample count & bounded amplitude
        val mono48k = ShortArray(48_000) { i ->
            (sin(2.0 * PI * 500.0 * i / 48_000.0) * 10_000.0).toInt().toShort()
        }
        val down16k = PdAudioSpeechSegmenter.downsampleLinear16k(mono48k, 48_000)
        assertEquals(16_000, down16k.size)
        assertTrue(down16k.maxOf { abs(it.toInt()) } > 8_000)
    }

    @Test
    fun `PdBalanceAndBoostAudioProcessor applies noise reduction, dialogue clarity, and normalization safely`() {
        val sampleRate = 44_100
        val count = 8_820 // 200ms

        // 1. Noise reduction high-pass attenuates 50 Hz hum
        val humProcessor = PdBalanceAndBoostAudioProcessor()
        humProcessor.updateConfig(PdAudioFxConfig(noiseReductionEnabled = true))
        val hum = ShortArray(count) { i ->
            (sin(2.0 * PI * 50.0 * i / sampleRate) * 12_000.0).toInt().toShort()
        }
        val humOut = humProcessor.processPcm16MonoForTest(hum, sampleRate)
        assertTrue(rmsOf(humOut.drop(2000).toShortArray()) < rmsOf(hum.drop(2000).toShortArray()))

        // 2. Dialogue clarity boosts 2.4 kHz presence band
        val clarityProcessor = PdBalanceAndBoostAudioProcessor()
        clarityProcessor.updateConfig(PdAudioFxConfig(dialogueClarityEnabled = true))
        val voiceBand = ShortArray(count) { i ->
            (sin(2.0 * PI * 2400.0 * i / sampleRate) * 4_000.0).toInt().toShort()
        }
        val clarityOut = clarityProcessor.processPcm16MonoForTest(voiceBand, sampleRate)
        assertTrue(rmsOf(clarityOut.drop(1000).toShortArray()) > rmsOf(voiceBand.drop(1000).toShortArray()) * 1.2)

        // 3. Loudness normalization lifts quiet signal toward target RMS without clipping
        val normProcessor = PdBalanceAndBoostAudioProcessor()
        normProcessor.updateConfig(PdAudioFxConfig(audioNormalizationEnabled = true))
        val quiet = ShortArray(count) { i ->
            (sin(2.0 * PI * 600.0 * i / sampleRate) * 900.0).toInt().toShort()
        }
        val normOut = normProcessor.processPcm16MonoForTest(quiet, sampleRate)
        assertTrue(rmsOf(normOut.drop(3000).toShortArray()) > rmsOf(quiet.drop(3000).toShortArray()) * 1.3)
        assertTrue(normOut.maxOf { abs(it.toInt()) } <= 32767)
    }

    @Test
    fun `PdPlayerController isolates temporary speed and redacts private vault MediaSession metadata`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(context)

        controller.setPlaybackSpeed(1.25f)
        assertEquals(1.25f, controller.state.value.playbackSpeed, 0.001f)
        controller.setTemporarySpeed(2.5f)
        assertTrue(controller.state.value.isTemporarySpeedActive)
        assertEquals(2.5f, controller.state.value.temporarySpeedMultiplier ?: 0f, 0.001f)
        assertEquals(1.25f, controller.state.value.playbackSpeed, 0.001f)

        controller.setTemporarySpeed(null)
        assertFalse(controller.state.value.isTemporarySpeedActive)
        assertNull(controller.state.value.temporarySpeedMultiplier)
        assertEquals(1.25f, controller.state.value.playbackSpeed, 0.001f)

        val player = controller.ensurePlayer()
        controller.playMedia(
            PdMediaItem(
                id = -7L,
                uri = Uri.parse("pdvault://item/7"),
                title = "TopSecretPersonalVideo",
                displayName = "TopSecretPersonalVideo.mp4",
                folderName = "Private Vault",
                isPrivate = true
            )
        )
        repeat(10) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (player.mediaItemCount > 0) return@repeat
            Thread.sleep(20)
        }
        val mediaItem = player.getMediaItemAt(0)
        assertEquals("Protected Media", mediaItem.mediaMetadata.title?.toString())
        assertEquals("Private Vault", mediaItem.mediaMetadata.artist?.toString())
        assertFalse(mediaItem.mediaMetadata.title?.toString()?.contains("TopSecret") == true)

        controller.release()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun `PdBalanceAndBoostAudioProcessor supports PCM_FLOAT, 6ch surround, and bypasses unsupported formats without throwing`() {
        val processor = PdBalanceAndBoostAudioProcessor()
        processor.updateConfig(PdAudioFxConfig(volumeBoostPercent = 25, dialogueClarityEnabled = true))

        // 1. PCM_FLOAT stereo configures cleanly and processes samples
        val floatFormat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        val outFloatFmt = processor.configure(floatFormat)
        assertEquals(C.ENCODING_PCM_FLOAT, outFloatFmt.encoding)
        processor.flush()
        assertTrue(processor.isActive)

        val inFloatBuf = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)
        inFloatBuf.putFloat(0.25f).putFloat(-0.25f).putFloat(0.5f).putFloat(-0.5f)
        inFloatBuf.flip()
        processor.queueInput(inFloatBuf)
        val outFloatBuf = processor.output
        assertEquals(16, outFloatBuf.remaining())

        // 2. Unsupported 24-bit PCM returns NOT_SET (inactive passthrough) instead of throwing
        val hiResFormat = AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT)
        val outHiRes = processor.configure(hiResFormat)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, outHiRes)
        processor.flush()
        assertFalse(processor.isActive)

        // 3. 6-channel (5.1) PCM_16BIT configures cleanly and preserves frame count
        val surroundFormat = AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)
        val outSurround = processor.configure(surroundFormat)
        assertEquals(6, outSurround.channelCount)
        processor.flush()
        assertTrue(processor.isActive)

        val inSurround = ByteBuffer.allocateDirect(24).order(ByteOrder.LITTLE_ENDIAN)
        repeat(12) { idx -> inSurround.putShort(((idx - 5) * 400).toShort()) }
        inSurround.flip()
        processor.queueInput(inSurround)
        assertEquals(24, processor.output.remaining())
    }

    private fun rmsOf(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in samples) {
            sumSq += s.toDouble() * s.toDouble()
        }
        return sqrt(sumSq / samples.size)
    }
}
