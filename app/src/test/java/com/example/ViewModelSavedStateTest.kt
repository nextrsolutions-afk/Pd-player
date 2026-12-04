package com.example

import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.vault.VaultEncryptedDataSource
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.ui.viewmodel.PdPlayerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ViewModelSavedStateTest {

    @Test
    fun `PdPlayerViewModel persists search query and non-private resume URI across SavedStateHandle recreation`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val handle = SavedStateHandle()
        val vm1 = PdPlayerViewModel(app, handle)

        vm1.updateSearchQuery("documentary 4k")
        assertEquals("documentary 4k", vm1.libraryState.value.searchQuery)

        val publicItem = MediaItemModel(
            id = 1L,
            uri = Uri.parse("content://media/external/video/media/42"),
            title = "Documentary 4K",
            displayName = "doc_4k.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Movies",
            folderPath = "/Movies",
            absolutePath = null,
            durationMs = 60_000L,
            sizeBytes = 1024L,
            dateAddedSec = 10L,
            isPrivate = false
        )
        vm1.playItem(publicItem, listOf(publicItem))
        assertEquals(publicItem.uri.toString(), vm1.savedResumeUri)

        // Private vault URIs must never leak into SavedStateHandle bundle
        val privateItem = MediaItemModel(
            id = -9L,
            uri = VaultEncryptedDataSource.buildVaultUri(9L),
            title = "Secret Clip",
            displayName = "secret.mp4",
            mediaType = MediaType.VIDEO,
            folderName = "Private Vault",
            folderPath = "",
            absolutePath = null,
            durationMs = 10_000L,
            sizeBytes = 512L,
            dateAddedSec = 20L,
            isPrivate = true,
            vaultEntityId = 9L
        )
        vm1.playItem(privateItem, listOf(privateItem))
        assertEquals(publicItem.uri.toString(), vm1.savedResumeUri)

        // Recreate ViewModel simulating process death restoration with preserved SavedStateHandle
        val vm2 = PdPlayerViewModel(app, handle)
        assertEquals("documentary 4k", vm2.libraryState.value.searchQuery)
        assertEquals(publicItem.uri.toString(), vm2.savedResumeUri)

        val emptyVm = PdPlayerViewModel(app, SavedStateHandle())
        assertEquals("", emptyVm.libraryState.value.searchQuery)
        assertNull(emptyVm.savedResumeUri)
    }
}
