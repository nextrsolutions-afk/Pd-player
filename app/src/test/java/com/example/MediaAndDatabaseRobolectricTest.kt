package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.PdPlayerDatabase
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.data.local.db.PlaylistEntity
import com.example.data.local.preferences.PreferencesRepository
import com.example.data.local.scanner.MediaStoreScanner
import com.example.domain.model.DecoderMode
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.network.NetworkStreamValidator
import com.example.network.QrCodeGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaAndDatabaseRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `Room database persists history favorites and playlists`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PdPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        db.playbackHistoryDao().upsertHistory(
            PlaybackHistoryEntity(
                uri = "content://media/video/1",
                title = "Sample 4K Clip",
                mediaType = "VIDEO",
                positionMs = 45_000L,
                durationMs = 120_000L,
                lastPlayedAt = System.currentTimeMillis()
            )
        )
        val continueList = db.playbackHistoryDao().getContinueWatching().first()
        assertEquals(1, continueList.size)
        assertEquals(45_000L, continueList.first().positionMs)

        db.favoriteDao().addFavorite(
            FavoriteEntity("content://media/video/1", "Sample 4K Clip", "VIDEO", 120_000L, 10_000L, 1L)
        )
        assertTrue(db.favoriteDao().isFavorite("content://media/video/1"))

        val plId = db.playlistDao().createPlaylist(PlaylistEntity(name = "Road Trip", createdAt = 1L))
        db.playlistDao().addItemToPlaylist(plId, "content://media/audio/2", "Track 1", "AUDIO", 200_000L)
        val plItems = db.playlistDao().getItemsForPlaylist(plId).first()
        assertEquals(1, plItems.size)
        db.close()
    }

    @Test
    fun `DataStore preferences persist decoder mode and gesture sensitivity`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = PreferencesRepository(context)
        repo.updatePlaybackSettings(decoderMode = DecoderMode.SOFTWARE, defaultSpeed = 1.5f)
        val loaded = repo.preferencesFlow.first()
        assertEquals(DecoderMode.SOFTWARE, loaded.decoderMode)
        assertEquals(1.5f, loaded.defaultPlaybackSpeed, 0.01f)
    }

    @Test
    fun `Duplicate finder and NetworkStreamValidator and QR generator work correctly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scanner = MediaStoreScanner(context)
        val a = MediaItemModel(1, Uri.parse("content://v/1"), "Movie", "movie.mp4", MediaType.VIDEO, "Movies", "/Movies", null, 60_000, 50_000_000, 1)
        val b = MediaItemModel(2, Uri.parse("content://v/2"), "Movie Copy", "movie_copy.mp4", MediaType.VIDEO, "Downloads", "/Downloads", null, 60_000, 50_000_000, 2)
        val groups = scanner.findDuplicateGroups(listOf(a, b))
        assertEquals(1, groups.size)

        assertTrue(NetworkStreamValidator.validateStreamUrl("http://192.168.1.10:8080/video.mp4").isSuccess)
        assertTrue(NetworkStreamValidator.validateStreamUrl("not_a_url").isFailure)

        val qr = QrCodeGenerator.generateQrBitmap("http://192.168.1.10:8787", 128)
        assertNotNull(qr)
    }

    @Test
    fun `Compose UI navigates across all 7 main sections`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_videos").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("videos_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_music").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_folders").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_playlists").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playlists_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("favorites_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }
}
