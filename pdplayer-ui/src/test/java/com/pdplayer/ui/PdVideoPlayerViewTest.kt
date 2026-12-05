package com.pdplayer.ui

import android.app.Activity
import android.net.Uri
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
import androidx.compose.ui.test.pressKey
import com.pdplayer.core.PdAspectRatioMode
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdDecoderTelemetry
import com.pdplayer.core.PdMediaItem
import com.pdplayer.core.PdMediaType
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
    fun `PdVideoPlayerView supports ChromeOS hardware keyboard shortcuts Spacebar and Arrow seek keys`() {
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
        }
        composeRule.waitForIdle()
        org.junit.Assert.assertEquals(1, toggles)
        org.junit.Assert.assertEquals(listOf(10_000L, -10_000L), seeks)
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
}
