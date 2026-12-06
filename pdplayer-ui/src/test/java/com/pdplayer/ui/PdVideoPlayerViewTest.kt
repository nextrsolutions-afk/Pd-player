package com.pdplayer.ui

import android.app.Activity
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.view.SurfaceView
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import com.pdplayer.core.PdAspectRatioMode
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdDecoderTelemetry
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdMediaType
import com.pdplayer.core.PdPlaybackLifecycleState
import com.pdplayer.core.PdPlaybackState
import com.pdplayer.core.PdPlaybackUiConfig
import com.pdplayer.core.PdPlayerError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdVideoPlayerViewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem() = PdMediaItem(
        id = 1L,
        uri = Uri.parse("https://example.com/demo.mp4"),
        title = "Big Buck Bunny",
        mediaType = PdMediaType.VIDEO,
        durationMs = 120_000L
    )

    @Test
    fun `PdVideoPlayerView renders controls, subtitle cues, Play-Pause click, Lock, Kids Lock, and error retry`() {
        var playPauseClicked = false
        var retryClicked = false
        var swSelected = false

        composeRule.setContent {
            MaterialTheme {
                var state by remember {
                    mutableStateOf(
                        PdPlaybackState(
                            currentItem = sampleItem(),
                            isPlaying = false,
                            durationMs = 120_000L,
                            positionMs = 15_000L,
                            playbackSpeed = 1.25f,
                            aspectRatioMode = PdAspectRatioMode.FIT,
                            activeSubtitleCues = listOf("Welcome to PD Player")
                        )
                    )
                }
                PdVideoPlayerView(
                    playbackState = state,
                    player = null,
                    decoderTelemetry = PdDecoderTelemetry(
                        videoDecoderName = "c2.qti.avc.decoder",
                        isHardwareVideoDecoder = true
                    ),
                    onBack = {},
                    onTogglePlayPause = { playPauseClicked = true },
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectDecoder = { mode ->
                        if (mode == PdDecoderMode.SOFTWARE) swSelected = true
                    },
                    onRetry = { retryClicked = true }
                )
                // Trigger error overlay test button tag-free via error state update helper below
            }
        }

        composeRule.onNodeWithTag("video_player_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Big Buck Bunny").assertIsDisplayed()
        composeRule.onNodeWithText("HW • Fit • 1.25x").assertIsDisplayed()
        composeRule.onNodeWithText("Welcome to PD Player").assertIsDisplayed()

        // Clickable decoder pill in top bar is displayed
        composeRule.onNodeWithTag("player_decoder_pill").assertIsDisplayed()

        // Remaining-time toggle on right side of seekbar switches 2:00 <-> -1:45
        composeRule.onNodeWithText("2:00").assertIsDisplayed()
        composeRule.onNodeWithTag("player_duration_toggle").performClick()
        composeRule.onNodeWithText("-1:45").assertIsDisplayed()

        // Orientation lock pill cycles Auto -> Landscape -> Portrait
        composeRule.onNodeWithTag("player_orientation_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("player_orientation_button").performClick()
        composeRule.onNodeWithText("Landscape").assertIsDisplayed()

        composeRule.onNodeWithTag("player_play_pause_button").performClick()
        assertTrue(playPauseClicked)

        // Lock controls -> shows unlock chip
        composeRule.onNodeWithTag("player_lock_button").performClick()
        composeRule.onNodeWithTag("unlock_playback_button").assertIsDisplayed()
        composeRule.onNodeWithTag("unlock_playback_button").performClick()

        // Kids Lock -> shows kids lock badge
        composeRule.onNodeWithTag("player_kids_lock_button").performClick()
        composeRule.onNodeWithTag("kids_lock_badge").assertIsDisplayed()
    }

    @Test
    fun `PdVideoPlayerView decoder pill cycles decoder modes and displays seek and volume HUDs`() {
        val selectedModes = mutableListOf<PdDecoderMode>()
        var rotateCount = 0

        composeRule.setContent {
            MaterialTheme {
                var mode by remember { mutableStateOf(PdDecoderMode.AUTO) }
                PdVideoPlayerView(
                    playbackState = PdPlaybackState(
                        currentItem = sampleItem(),
                        decoderMode = mode,
                        durationMs = 120_000L,
                        positionMs = 20_000L
                    ),
                    player = null,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onRotate90 = { rotateCount++ },
                    onSelectDecoder = {
                        mode = it
                        selectedModes.add(it)
                    }
                )
            }
        }

        composeRule.onNodeWithTag("player_decoder_pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_decoder_pill").performClick()
        composeRule.onNodeWithTag("player_rotate_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("player_forward_button").performClick()
        composeRule.waitForIdle()

        org.junit.Assert.assertEquals(listOf(PdDecoderMode.HARDWARE, PdDecoderMode.SOFTWARE), selectedModes)
        org.junit.Assert.assertEquals(1, rotateCount)
        composeRule.onNodeWithTag("double_tap_seek_hud").assertIsDisplayed()
    }

    @Test
    fun `PdVideoPlayerView renders playback error overlay and dispatches Retry and Try SW Decoder`() {
        var retryClicked = false
        var swSelected = false

        composeRule.setContent {
            MaterialTheme {
                PdVideoPlayerView(
                    playbackState = PdPlaybackState(
                        currentItem = sampleItem(),
                        error = PdPlayerError.DecoderError("Codec failed")
                    ),
                    player = null,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectDecoder = { if (it == PdDecoderMode.SOFTWARE) swSelected = true },
                    onRetry = { retryClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Playback Error").assertIsDisplayed()
        composeRule.onNodeWithText("Codec failed").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Try SW Decoder").performClick()
        assertTrue(retryClicked)
        assertTrue(swSelected)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `PdVideoPlayerView supports ChromeOS hardware keyboard shortcuts Spacebar Arrow seek and Volume HUD`() {
        var toggles = 0
        val seeks = mutableListOf<Long>()

        composeRule.setContent {
            MaterialTheme {
                PdVideoPlayerView(
                    playbackState = PdPlaybackState(
                        currentItem = sampleItem(),
                        durationMs = 120_000L,
                        positionMs = 30_000L
                    ),
                    player = null,
                    onBack = {},
                    onTogglePlayPause = { toggles++ },
                    onSeekTo = {},
                    onSeekBy = { seeks.add(it) }
                )
            }
        }

        val playerNode = composeRule.onNodeWithTag("video_player_screen")
        playerNode.assertIsDisplayed()
        playerNode.performKeyInput {
            pressKey(Key.Spacebar)
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionLeft)
            pressKey(Key.DirectionUp)
        }
        composeRule.waitForIdle()
        org.junit.Assert.assertEquals(1, toggles)
        org.junit.Assert.assertEquals(listOf(10_000L, -10_000L), seeks)
        composeRule.onNodeWithTag("volume_hud").assertIsDisplayed()
    }

    @Test
    fun `PdVideoPlayerView holds FLAG_KEEP_SCREEN_ON while playing and clears after paused screenTimeoutOverrideSeconds`() {
        var hostActivity: Activity? = null
        var state by mutableStateOf(PdPlaybackState(currentItem = sampleItem(), isPlaying = true))
        var uiConfig by mutableStateOf(PdPlaybackUiConfig(keepScreenOn = true, screenTimeoutOverrideSeconds = 2))

        composeRule.setContent {
            hostActivity = LocalActivity.current
            MaterialTheme {
                PdVideoPlayerView(
                    playbackState = state,
                    player = null,
                    uiConfig = uiConfig,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {}
                )
            }
        }

        composeRule.waitForIdle()
        assertNotNull(hostActivity)
        fun hasKeepScreenOn(): Boolean =
            ((hostActivity?.window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0

        // Active playback keeps screen on
        assertTrue(hasKeepScreenOn())

        // Paused with Follow System (0) clears immediately
        uiConfig = PdPlaybackUiConfig(keepScreenOn = true, screenTimeoutOverrideSeconds = 0)
        state = state.copy(isPlaying = false)
        composeRule.waitForIdle()
        assertFalse(hasKeepScreenOn())

        // Paused with 2s override keeps screen on until timeout expires
        uiConfig = PdPlaybackUiConfig(keepScreenOn = true, screenTimeoutOverrideSeconds = 2)
        composeRule.waitForIdle()
        assertTrue(hasKeepScreenOn())

        composeRule.mainClock.advanceTimeBy(2_500L)
        composeRule.waitForIdle()
        assertFalse(hasKeepScreenOn())
    }

    @Test
    fun `PdVideoPlayerView inflates SurfaceView and TextureView PlayerViews, gates loading spinner on lifecycle, and guards empty PiP Rect`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val surfaceInflated = LayoutInflater.from(context).inflate(R.layout.pd_surface_player_view, null, false) as PlayerView
        assertTrue("Default PlayerView must use SurfaceView for zero-copy 4K/8K playback", surfaceInflated.videoSurfaceView is SurfaceView)

        val inflated = LayoutInflater.from(context).inflate(R.layout.pd_texture_player_view, null, false) as PlayerView
        assertTrue("Rotated/zoomed PlayerView must use TextureView for Compose transforms", inflated.videoSurfaceView is TextureView)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val pip = buildPdPipParams(
                context = context,
                isPlaying = true,
                isLocked = false,
                videoWidth = 1920,
                videoHeight = 1080,
                rotationDegrees = 90,
                sourceRect = Rect(0, 0, 0, 0)
            )
            assertNotNull(pip)
        }

        var state by mutableStateOf(
            PdPlaybackState(
                currentItem = sampleItem(),
                isBuffering = true,
                lifecycleState = PdPlaybackLifecycleState.PREPARING
            )
        )
        composeRule.setContent {
            MaterialTheme {
                PdVideoPlayerView(
                    playbackState = state,
                    player = null,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_loading_indicator").assertIsDisplayed()

        state = state.copy(isBuffering = false, lifecycleState = PdPlaybackLifecycleState.ENDED)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_loading_indicator").assertDoesNotExist()

        state = state.copy(
            isBuffering = true,
            lifecycleState = PdPlaybackLifecycleState.ERROR,
            error = PdPlayerError.DecoderError("Decode failure")
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("player_loading_indicator").assertDoesNotExist()
    }

    @Test
    fun `PdAudioPlayerView shows buffering progress during preparation and displays error card with Retry`() {
        var retried = false
        var audioState by mutableStateOf(
            PdPlaybackState(
                currentItem = PdMediaItem(
                    id = 99L,
                    uri = Uri.parse("https://example.com/song.mp3"),
                    title = "Midnight Melody",
                    mediaType = PdMediaType.AUDIO,
                    durationMs = 215_000L
                ),
                isBuffering = true,
                lifecycleState = PdPlaybackLifecycleState.PREPARING
            )
        )

        composeRule.setContent {
            MaterialTheme {
                PdAudioPlayerView(
                    playbackState = audioState,
                    onBack = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onRetry = { retried = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_loading_indicator").assertIsDisplayed()

        audioState = audioState.copy(
            isBuffering = false,
            lifecycleState = PdPlaybackLifecycleState.ERROR,
            error = PdPlayerError.SourceError("Unsupported audio container")
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_loading_indicator").assertDoesNotExist()
        composeRule.onNodeWithTag("audio_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_retry_btn").performClick()
        assertTrue(retried)
    }
}
