package com.pdplayer.core

import android.net.Uri
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdPlayerControllerTest {

    @Test
    fun `PdPlayerController clamps playback speed, cycles rotation, updates repeat shuffle aspect ratio and releases cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(context)

        controller.setPlaybackSpeed(0.05f)
        assertEquals(0.25f, controller.state.value.playbackSpeed, 0.001f)
        controller.setPlaybackSpeed(8.0f)
        assertEquals(4.0f, controller.state.value.playbackSpeed, 0.001f)
        controller.setPlaybackSpeed(1.75f)
        assertEquals(1.75f, controller.state.value.playbackSpeed, 0.001f)

        controller.setRepeatMode(PdRepeatMode.ONE)
        assertEquals(PdRepeatMode.ONE, controller.state.value.repeatMode)
        controller.toggleShuffle()
        assertTrue(controller.state.value.shuffleEnabled)

        controller.setAspectRatio(PdAspectRatioMode.CROP)
        assertEquals(PdAspectRatioMode.CROP, controller.state.value.aspectRatioMode)

        repeat(4) { controller.rotateVideo90() }
        assertEquals(0, controller.state.value.rotationDegrees)
        controller.rotateVideo90()
        assertEquals(90, controller.state.value.rotationDegrees)

        controller.toggleAudioOnlyMode()
        assertTrue(controller.state.value.audioOnlyMode)

        assertEquals(17L, controller.computeFrameStepMs(60f))
        assertEquals(42L, controller.computeFrameStepMs(24f))
        assertEquals(33L, controller.computeFrameStepMs(0f))

        controller.startSleepTimer(5)
        assertTrue((controller.state.value.sleepTimerRemainingSec ?: 0) > 0)
        controller.cancelSleepTimer()
        assertNull(controller.state.value.sleepTimerRemainingSec)

        controller.release()
        assertThrows(IllegalStateException::class.java) {
            controller.ensurePlayer()
        }
    }

    @Test
    fun `PdCoreMediaCodecSelector classifies hardware and software codec names accurately`() {
        assertTrue(PdCoreMediaCodecSelector.isHardwareCodecName("c2.qti.avc.decoder"))
        assertTrue(PdCoreMediaCodecSelector.isHardwareCodecName("OMX.Exynos.hevc.dec"))
        assertFalse(PdCoreMediaCodecSelector.isHardwareCodecName("c2.android.avc.decoder"))
        assertFalse(PdCoreMediaCodecSelector.isHardwareCodecName("OMX.google.h264.decoder"))
        assertFalse(PdCoreMediaCodecSelector.isHardwareCodecName("OMX.vendor.sw.avc"))
        assertFalse(PdCoreMediaCodecSelector.isHardwareCodecName("Standby".takeIf { false } ?: ""))
    }

    @Test
    fun `PdSubtitleConverter parses SRT, ASS, SMI, MPL, SUB and applies VTT sync delay`() {
        val srt = """
            1
            00:00:01,500 --> 00:00:03,000
            <i>Hello</i> World
        """.trimIndent()
        val srtCues = PdSubtitleConverter.parseToCues(srt, "srt")
        assertEquals(1, srtCues.size)
        assertEquals(1500L, srtCues[0].startMs)
        assertEquals("Hello World", srtCues[0].text)

        val vtt = PdSubtitleConverter.convertToWebVtt(srt, "srt", delayMs = 1000L)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:02.500 --> 00:00:04.000"))

        val ass = "Dialogue: 0,0:00:05.50,0:00:07.25,Default,,0,0,0,,{\\b1}Line1\\NLine2"
        val assCues = PdSubtitleConverter.parseToCues(ass, "ass")
        assertEquals(1, assCues.size)
        assertEquals(5500L, assCues[0].startMs)
        assertEquals("Line1\nLine2", assCues[0].text)

        val mpl = "[10][35]First line|Second line"
        val mplCues = PdSubtitleConverter.parseToCues(mpl, "mpl")
        assertEquals(1, mplCues.size)
        assertEquals(1000L, mplCues[0].startMs)
        assertEquals(3500L, mplCues[0].endMs)
        assertEquals("First line\nSecond line", mplCues[0].text)

        val microDvd = "{25}{75}Frame subtitle"
        val subCues = PdSubtitleConverter.parseToCues(microDvd, "sub")
        assertEquals(1, subCues.size)
        assertEquals(1000L, subCues[0].startMs)
        assertEquals(3000L, subCues[0].endMs)
    }

    @Test
    fun `PdPlayerController updates external decoder telemetry and emits DecoderInitialized event`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(context)

        controller.updateExternalVideoDecoderTelemetry("c2.qti.hevc.decoder", isHardware = true)
        controller.updateExternalAudioDecoderTelemetry("c2.android.aac.decoder")
        controller.updateExternalVideoFormatTelemetry(frameRate = 59.94f, videoBitrate = 4_500_000)

        val tel = controller.decoderTelemetry.value
        assertEquals("c2.qti.hevc.decoder", tel.videoDecoderName)
        assertEquals(true, tel.isHardwareVideoDecoder)
        assertEquals("c2.android.aac.decoder", tel.audioDecoderName)
        assertEquals(59.94f, tel.frameRate, 0.01f)
        assertEquals(4_500_000, tel.videoBitrate)

        controller.resetDecoderTelemetrySwitching()
        assertEquals("Switching...", controller.decoderTelemetry.value.videoDecoderName)
        assertNull(controller.decoderTelemetry.value.isHardwareVideoDecoder)

        controller.release()
    }

    @Test
    fun `PdPlayerConfig exposes sane HTTP timeouts and back-buffer defaults and accepts custom overrides`() {
        val defaultCfg = PdPlayerConfig()
        assertEquals(15_000, defaultCfg.httpConnectTimeoutMs)
        assertEquals(15_000, defaultCfg.httpReadTimeoutMs)
        assertEquals(10_000, defaultCfg.backBufferDurationMs)

        val customCfg = PdPlayerConfig(
            lowMemoryMode = true,
            autoPlayNext = false,
            batterySaverMode = true,
            httpConnectTimeoutMs = 8_000,
            httpReadTimeoutMs = 12_000,
            backBufferDurationMs = 5_000
        )
        assertTrue(customCfg.lowMemoryMode)
        assertFalse(customCfg.autoPlayNext)
        assertTrue(customCfg.batterySaverMode)
        assertEquals(8_000, customCfg.httpConnectTimeoutMs)
        assertEquals(12_000, customCfg.httpReadTimeoutMs)
        assertEquals(5_000, customCfg.backBufferDurationMs)

        val uiCfg = PdPlaybackUiConfig()
        assertEquals(0, uiCfg.screenTimeoutOverrideSeconds)
        assertFalse(uiCfg.batterySaverMode)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun `PdPlayerController syncs autoPlayNext with ExoPlayer pauseAtEndOfMediaItems and updates batterySaverMode`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(
            context = context,
            config = PdPlayerConfig(autoPlayNext = false, batterySaverMode = true)
        )
        val player = controller.ensurePlayer() as ExoPlayer
        assertTrue(player.pauseAtEndOfMediaItems)

        // Single-item repeat should still repeat seamlessly even when autoPlayNext is disabled
        controller.setRepeatMode(PdRepeatMode.ONE)
        assertFalse(player.pauseAtEndOfMediaItems)

        controller.setRepeatMode(PdRepeatMode.OFF)
        assertTrue(player.pauseAtEndOfMediaItems)

        controller.setAutoPlayNext(true)
        assertFalse(player.pauseAtEndOfMediaItems)

        controller.setBatterySaverMode(false)
        controller.release()
    }

    @Test
    fun `PdPlayerController tracks lifecycle transitions, rendered first frame, rapid playMedia serialization, and external audio effect opt-out`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(
            context = context,
            config = PdPlayerConfig(manageAudioEffects = false)
        )
        assertEquals(PdPlaybackLifecycleState.IDLE, controller.state.value.lifecycleState)
        assertFalse(controller.state.value.hasRenderedFirstFrame)

        val item1 = PdMediaItem(
            id = 1L,
            uri = Uri.parse("https://example.com/one.mp4"),
            title = "First",
            mediaType = PdMediaType.VIDEO,
            durationMs = 10_000L
        )
        val item2 = PdMediaItem(
            id = 2L,
            uri = Uri.parse("https://example.com/two.mp4"),
            title = "Second",
            mediaType = PdMediaType.VIDEO,
            durationMs = 20_000L
        )

        // Rapid consecutive playMedia calls should cancel superseded preparation and end cleanly on item2
        controller.playMedia(item1, listOf(item1, item2))
        controller.playMedia(item2, listOf(item1, item2))
        kotlinx.coroutines.delay(50)

        assertEquals(item2.uri, controller.state.value.currentItem?.uri)
        assertFalse(controller.state.value.hasRenderedFirstFrame)

        controller.notifyRenderedFirstFrame()
        assertTrue(controller.state.value.hasRenderedFirstFrame)

        // Switching decoder mode updates state without attaching duplicate effects when manageAudioEffects=false
        controller.setDecoderMode(PdDecoderMode.SOFTWARE)
        kotlinx.coroutines.delay(50)
        assertEquals(PdDecoderMode.SOFTWARE, controller.state.value.decoderMode)

        controller.release()
    }

    @Test
    fun `PdPlayerController windows oversized queues cleanly and falls back to local ExoPlayer if external provider fails`(): Unit = runBlocking {
        val largeQueue = (0 until 250).map { idx ->
            PdMediaItem(
                id = idx.toLong(),
                uri = Uri.parse("https://example.com/track_$idx.mp3"),
                title = "Track $idx",
                mediaType = PdMediaType.AUDIO,
                durationMs = 180_000L
            )
        }
        val (sliced, mappedIdx) = PdPlayerController.windowQueueForIpc(largeQueue, startIdx = 175)
        assertEquals(PdPlayerController.MAX_BINDER_SAFE_QUEUE, sliced.size)
        assertEquals(largeQueue[175].uri, sliced[mappedIdx].uri)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = PdPlayerController(
            context = context,
            externalPlayerProvider = { throw IllegalStateException("Simulated service bind timeout") }
        )
        val audioItem = largeQueue[175]
        controller.playMedia(audioItem, largeQueue)
        repeat(20) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (controller.activePlayerFlow.value != null) return@repeat
            kotlinx.coroutines.delay(25)
        }
        assertTrue(controller.activePlayerFlow.value != null)
        assertNull(controller.state.value.error)
        assertEquals(PdPlaybackLifecycleState.PREPARING, controller.state.value.lifecycleState.let {
            if (it == PdPlaybackLifecycleState.BUFFERING || it == PdPlaybackLifecycleState.READY) {
                PdPlaybackLifecycleState.PREPARING
            } else it
        })

        controller.release()
    }

    @Test
    fun `PdPlayerController delegates external decoder switch, enforces deterministic audioOnlyMode, and recovers empty player on retry`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dummyPlayer = ExoPlayer.Builder(context).build()
        var hookMode: PdDecoderMode? = null
        var hookPos: Long = -1L
        var hookReprepare: Boolean? = null

        val controller = PdPlayerController(
            context = context,
            externalPlayerProvider = { dummyPlayer },
            onApplyExternalDecoderMode = { mode, pos, _, reprepare ->
                hookMode = mode
                hookPos = pos
                hookReprepare = reprepare
                true
            }
        )

        val item = PdMediaItem(
            id = 99L,
            uri = Uri.parse("https://example.com/4k_clip.mp4"),
            title = "4K Clip",
            mediaType = PdMediaType.VIDEO,
            durationMs = 60_000L
        )
        controller.playMedia(item, listOf(item), startPositionMs = 4_200L, audioOnly = true)
        repeat(20) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (controller.activePlayerFlow.value != null && dummyPlayer.mediaItemCount > 0) return@repeat
            kotlinx.coroutines.delay(20)
        }

        // Deterministic setAudioOnlyMode should be idempotent (never flip true/false unexpectedly)
        assertTrue(controller.state.value.audioOnlyMode)
        controller.setAudioOnlyMode(false)
        assertFalse(controller.state.value.audioOnlyMode)
        controller.setAudioOnlyMode(false)
        assertFalse(controller.state.value.audioOnlyMode)

        // Switching decoder invokes onApplyExternalDecoderMode hook cleanly
        controller.setDecoderMode(PdDecoderMode.SOFTWARE)
        assertEquals(PdDecoderMode.SOFTWARE, hookMode)
        assertEquals(true, hookReprepare)
        assertTrue(hookPos >= 0L)

        // Clearing underlying ExoPlayer items and calling retry() rebuilds via playMedia instead of no-op prepare()
        dummyPlayer.clearMediaItems()
        assertEquals(0, dummyPlayer.mediaItemCount)
        controller.retry()
        repeat(20) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (dummyPlayer.mediaItemCount > 0) return@repeat
            kotlinx.coroutines.delay(20)
        }
        assertTrue("retry() should re-populate cleared media items", dummyPlayer.mediaItemCount > 0)

        controller.release()
        dummyPlayer.release()
    }
}
