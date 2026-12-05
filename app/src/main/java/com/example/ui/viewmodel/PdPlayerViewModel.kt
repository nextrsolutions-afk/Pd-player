package com.example.ui.viewmodel

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.PdPlayerApplication
import com.example.data.local.db.CustomEqProfileEntity
import com.example.data.local.scanner.DeleteOutcome
import com.example.data.local.vault.PinVerificationResult
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FolderModel
import com.example.domain.model.GestureConfig
import com.example.domain.model.MediaInspectorInfo
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.SubtitleStyleConfig
import com.example.domain.model.ViewLayoutMode
import com.example.network.NetworkStreamValidator
import com.example.playback.VideoFrameAndAudioTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

data class LibraryUiState(
    val isScanning: Boolean = false,
    val hasMediaPermission: Boolean = false,
    val videos: List<MediaItemModel> = emptyList(),
    val audios: List<MediaItemModel> = emptyList(),
    val safItems: List<MediaItemModel> = emptyList(),
    val folders: List<FolderModel> = emptyList(),
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val searchQuery: String = "",
    val selectedUris: Set<String> = emptySet(),
    val inspectorInfo: MediaInspectorInfo? = null,
    val pendingDeleteRequest: Pair<IntentSender, Long?>? = null,
    val snackbarMessage: String? = null
)

class PdPlayerViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val app = application as PdPlayerApplication
    private val container = app.container
    private val repo = container.mediaRepository
    private val prefsRepo = container.preferencesRepository
    private val vaultManager = container.privacyVaultManager

    val playbackController = container.playbackController
    val playbackState = playbackController.uiState
    val activePlayerFlow = playbackController.activePlayerFlow
    val decoderTelemetry = container.decoderTelemetry
    val audioCapabilities = container.audioEffectController.capabilities
    val wifiTransferState = container.wifiTransferServer.state

    val preferences: StateFlow<PlayerPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = PlayerPreferences()
    )

    val recentHistory = repo.recentHistory.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val continueWatching = repo.continueWatching.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favorites = repo.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlists = repo.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentlyDeleted = repo.recentlyDeleted.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val customEqProfiles = repo.customEqProfiles.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val streamHistory = repo.networkStreamHistory.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val privateMediaItems = vaultManager.privateMediaItems.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val isVaultUnlocked = vaultManager.isVaultUnlocked
    val isAppUnlocked = vaultManager.isAppUnlocked

    private val _libraryState = MutableStateFlow(
        LibraryUiState(searchQuery = savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty())
    )
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    val savedResumeUri: String?
        get() = savedStateHandle.get<String>(KEY_LAST_MEDIA_URI)

    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.collect { p ->
                val state = _libraryState.value
                val folders = withContext(Dispatchers.Default) {
                    repo.buildFolders(state.videos, state.audios, p.showHiddenFolders)
                }
                _libraryState.update { it.copy(folders = folders) }
            }
        }
        viewModelScope.launch {
            isVaultUnlocked.collect { unlocked ->
                if (unlocked) {
                    vaultManager.migrateLegacyVaultFiles()
                } else {
                    playbackController.stopAndClearPrivatePlayback()
                }
            }
        }
    }

    val filteredVideos: StateFlow<List<MediaItemModel>> = combine(_libraryState, preferences) { lib, prefs ->
        val base = lib.videos + lib.safItems.filter { it.mediaType == MediaType.VIDEO }
        filterAndSort(base, lib.searchQuery, prefs.sortField, prefs.sortOrder)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredAudios: StateFlow<List<MediaItemModel>> = combine(_libraryState, preferences) { lib, prefs ->
        val base = lib.audios + lib.safItems.filter { it.mediaType == MediaType.AUDIO }
        filterAndSort(base, lib.searchQuery, prefs.sortField, prefs.sortOrder)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setHasMediaPermission(granted: Boolean) {
        val changed = _libraryState.value.hasMediaPermission != granted
        _libraryState.update { it.copy(hasMediaPermission = granted) }
        if (granted && (changed || (_libraryState.value.videos.isEmpty() && _libraryState.value.audios.isEmpty()))) {
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _libraryState.update { it.copy(isScanning = true) }
            val videosDeferred = async { repo.scanVideos() }
            val audiosDeferred = async { repo.scanAudio() }
            val videos = videosDeferred.await()
            val audios = audiosDeferred.await()
            val showHidden = preferences.value.showHiddenFolders
            val (folders, duplicates) = withContext(Dispatchers.Default) {
                repo.buildFolders(videos, audios, showHidden) to repo.findDuplicateGroups(videos + audios)
            }
            _libraryState.update {
                it.copy(
                    isScanning = false,
                    videos = videos,
                    audios = audios,
                    folders = folders,
                    duplicateGroups = duplicates
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        _libraryState.update { it.copy(searchQuery = query) }
    }

    fun openSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            val items = repo.scanDocumentTree(treeUri)
            val snapshot = _libraryState.value
            val showHidden = preferences.value.showHiddenFolders
            val (merged, folders) = withContext(Dispatchers.Default) {
                val m = (snapshot.safItems + items).distinctBy { it.uri.toString() }
                val f = repo.buildFolders(
                    snapshot.videos + m.filter { it.mediaType == MediaType.VIDEO },
                    snapshot.audios + m.filter { it.mediaType == MediaType.AUDIO },
                    showHidden
                )
                m to f
            }
            _libraryState.update { state ->
                state.copy(
                    safItems = merged,
                    folders = folders,
                    snackbarMessage = "Added ${items.size} media files from folder"
                )
            }
        }
    }

    fun openPickedMediaUri(uri: Uri, autoPlay: Boolean = true) {
        viewModelScope.launch {
            val resolved = repo.resolveSingleUri(uri)
            if (resolved == null) {
                showMessage("Could not open selected media file")
                return@launch
            }
            _libraryState.update { state ->
                val merged = (listOf(resolved) + state.safItems).distinctBy { it.uri.toString() }
                state.copy(safItems = merged)
            }
            if (autoPlay) {
                playbackController.playMedia(resolved, listOf(resolved))
            }
        }
    }

    fun findMediaByUriString(uriString: String): MediaItemModel? {
        val lib = _libraryState.value
        return (lib.videos + lib.audios + lib.safItems).firstOrNull { it.uri.toString() == uriString }
    }

    fun playItem(item: MediaItemModel, queue: List<MediaItemModel> = listOf(item), audioOnly: Boolean = false) {
        if (!item.isPrivate) {
            savedStateHandle[KEY_LAST_MEDIA_URI] = item.uri.toString()
        }
        playbackController.playMedia(item, queue, audioOnly = audioOnly || item.mediaType == MediaType.AUDIO)
    }

    fun toggleSelection(uri: String) {
        _libraryState.update { state ->
            val next = if (uri in state.selectedUris) state.selectedUris - uri else state.selectedUris + uri
            state.copy(selectedUris = next)
        }
    }

    fun clearSelection() {
        _libraryState.update { it.copy(selectedUris = emptySet()) }
    }

    fun selectAll(items: List<MediaItemModel>) {
        _libraryState.update { it.copy(selectedUris = items.map { m -> m.uri.toString() }.toSet()) }
    }

    fun toggleFavorite(item: MediaItemModel) {
        viewModelScope.launch {
            val added = repo.toggleFavorite(item)
            showMessage(if (added) "Added to Favorites" else "Removed from Favorites")
        }
    }

    fun renameItem(item: MediaItemModel, newName: String) {
        viewModelScope.launch {
            repo.renameMedia(item, newName)
                .onSuccess {
                    showMessage("Renamed to $newName")
                    refreshLibrary()
                }
                .onFailure { showMessage(it.message ?: "Rename failed") }
        }
    }

    fun copyItem(item: MediaItemModel) {
        viewModelScope.launch {
            repo.copyMedia(item)
                .onSuccess {
                    showMessage("Copied to PD Player folder")
                    refreshLibrary()
                }
                .onFailure { showMessage(it.message ?: "Copy failed") }
        }
    }

    fun deleteItem(item: MediaItemModel) {
        viewModelScope.launch {
            when (val outcome = repo.deleteOrTrash(item, keepRecoveryCopy = true)) {
                is DeleteOutcome.Deleted -> {
                    showMessage("Moved to Recently Deleted")
                    refreshLibrary()
                }
                is DeleteOutcome.RequiresSystemConfirmation -> {
                    _libraryState.update {
                        it.copy(pendingDeleteRequest = outcome.intentSender to outcome.pendingTrashId)
                    }
                }
                is DeleteOutcome.Failed -> showMessage(outcome.message)
            }
        }
    }

    fun onSystemDeleteCompleted(confirmed: Boolean) {
        val pending = _libraryState.value.pendingDeleteRequest
        _libraryState.update { it.copy(pendingDeleteRequest = null) }
        viewModelScope.launch {
            if (confirmed) {
                showMessage("Deleted (recoverable from Trash)")
                refreshLibrary()
            } else {
                pending?.second?.let { repo.rollbackStagedTrash(it) }
                showMessage("Delete cancelled")
            }
        }
    }

    fun restoreTrashItem(trashId: Long) {
        viewModelScope.launch {
            repo.restoreFromTrash(trashId)
                .onSuccess {
                    showMessage("Restored media file")
                    refreshLibrary()
                }
                .onFailure { showMessage(it.message ?: "Restore failed") }
        }
    }

    fun deleteTrashPermanently(trashId: Long) {
        viewModelScope.launch {
            repo.deleteTrashPermanently(trashId)
            showMessage("Permanently deleted")
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repo.emptyTrash()
            showMessage("Trash emptied")
        }
    }

    fun inspectItem(item: MediaItemModel) {
        viewModelScope.launch {
            val tel = decoderTelemetry.value
            val info = repo.inspectMedia(item, tel.videoDecoderName, tel.isHardwareVideoDecoder)
            _libraryState.update { it.copy(inspectorInfo = info) }
        }
    }

    fun dismissInspector() {
        _libraryState.update { it.copy(inspectorInfo = null) }
    }

    // Playlists
    fun getPlaylistItems(playlistId: Long) = repo.getPlaylistItems(playlistId)

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.createPlaylist(name)
            showMessage("Playlist \"$name\" created")
        }
    }

    fun createPlaylistAndAdd(name: String, item: MediaItemModel) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repo.createPlaylist(name)
            repo.addToPlaylist(id, item)
            showMessage("Created \"$name\" and added item")
        }
    }

    fun createPlaylistAndAddSelection(name: String) {
        if (name.isBlank()) return
        val selected = _libraryState.value.selectedUris
        val all = _libraryState.value.videos + _libraryState.value.audios + _libraryState.value.safItems
        val matches = all.filter { it.uri.toString() in selected }
        viewModelScope.launch {
            val id = repo.createPlaylist(name)
            matches.forEach { repo.addToPlaylist(id, it) }
            clearSelection()
            showMessage("Created \"$name\" with ${matches.size} items")
        }
    }

    fun renamePlaylist(id: Long, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repo.renamePlaylist(id, newName)
            showMessage("Playlist renamed")
        }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            repo.deletePlaylist(id)
            showMessage("Playlist deleted")
        }
    }

    fun addItemToPlaylist(playlistId: Long, item: MediaItemModel) {
        viewModelScope.launch {
            repo.addToPlaylist(playlistId, item)
            showMessage("Added to playlist")
        }
    }

    fun addSelectedToPlaylist(playlistId: Long) {
        val selected = _libraryState.value.selectedUris
        val all = _libraryState.value.videos + _libraryState.value.audios + _libraryState.value.safItems
        val matches = all.filter { it.uri.toString() in selected }
        viewModelScope.launch {
            matches.forEach { repo.addToPlaylist(playlistId, it) }
            clearSelection()
            showMessage("Added ${matches.size} items to playlist")
        }
    }

    fun removePlaylistItem(itemId: Long) {
        viewModelScope.launch { repo.removePlaylistItem(itemId) }
    }

    // Private Vault
    fun setupVaultPin(pin: String, recoveryPhrase: String?) {
        viewModelScope.launch {
            vaultManager.setupPin(pin, recoveryPhrase)
            showMessage("Private Vault PIN configured")
        }
    }

    suspend fun verifyVaultPin(pin: String): Boolean = vaultManager.verifyPin(pin)

    suspend fun verifyVaultPinDetailed(pin: String): PinVerificationResult = vaultManager.verifyPinDetailed(pin)

    suspend fun resetVaultPin(recoveryPhrase: String, newPin: String): Boolean =
        vaultManager.resetPinWithRecoveryPhrase(recoveryPhrase, newPin)

    fun prepareBiometricAuthCipher(): Cipher? = vaultManager.prepareBiometricAuthCipher()

    fun onBiometricCryptoSuccess(cipher: Cipher?): Boolean =
        vaultManager.verifyBiometricCryptoAndUnlock(cipher)

    fun lockVault() {
        playbackController.stopAndClearPrivatePlayback()
        vaultManager.lockVault()
    }

    fun onAppBackgrounded() = vaultManager.onAppBackgrounded()
    fun suppressNextAppLockOnce() = vaultManager.suppressNextAppLockOnce()
    fun checkAppLockOnForeground() {
        val p = preferences.value.privacy
        vaultManager.checkAppLockOnForeground(p.appLockEnabled, p.hasPinConfigured, p.appLockTimeoutSeconds)
        if (!vaultManager.isVaultUnlocked.value) {
            playbackController.stopAndClearPrivatePlayback()
        }
    }

    fun moveToVault(item: MediaItemModel) {
        viewModelScope.launch {
            vaultManager.moveToVault(item)
                .onSuccess {
                    showMessage("Encrypted and stored in Private Vault")
                    // Also trigger MediaStore removal if user wants it hidden from normal library
                    deleteItemWithoutTrash(item)
                }
                .onFailure { showMessage(it.message ?: "Vault encryption failed") }
        }
    }

    fun moveSelectedToVault() {
        val selected = _libraryState.value.selectedUris
        val all = _libraryState.value.videos + _libraryState.value.audios + _libraryState.value.safItems
        val matches = all.filter { it.uri.toString() in selected }
        viewModelScope.launch {
            val encryptedItems = mutableListOf<MediaItemModel>()
            matches.forEach { item ->
                if (vaultManager.moveToVault(item).isSuccess) {
                    encryptedItems.add(item)
                }
            }
            clearSelection()
            if (encryptedItems.isNotEmpty()) {
                when (val outcome = repo.deleteMultipleWithoutTrash(encryptedItems)) {
                    is DeleteOutcome.Deleted -> refreshLibrary()
                    is DeleteOutcome.RequiresSystemConfirmation -> {
                        _libraryState.update { it.copy(pendingDeleteRequest = outcome.intentSender to null) }
                    }
                    is DeleteOutcome.Failed -> Unit
                }
            }
            showMessage("Encrypted ${encryptedItems.size} files into Private Vault")
        }
    }

    private fun deleteItemWithoutTrash(item: MediaItemModel) {
        viewModelScope.launch {
            when (val outcome = repo.deleteOrTrash(item, keepRecoveryCopy = false)) {
                is DeleteOutcome.Deleted -> refreshLibrary()
                is DeleteOutcome.RequiresSystemConfirmation -> {
                    _libraryState.update { it.copy(pendingDeleteRequest = outcome.intentSender to null) }
                }
                is DeleteOutcome.Failed -> Unit
            }
        }
    }

    fun exportFromVault(vaultEntityId: Long) {
        viewModelScope.launch {
            vaultManager.exportFromVault(vaultEntityId)
                .onSuccess {
                    showMessage("Decrypted and exported to device library")
                    refreshLibrary()
                }
                .onFailure { showMessage(it.message ?: "Export failed") }
        }
    }

    fun deleteVaultItem(vaultEntityId: Long) {
        viewModelScope.launch {
            vaultManager.deleteVaultItemPermanently(vaultEntityId)
            showMessage("Removed from Private Vault")
        }
    }

    // Video tools
    fun captureCurrentScreenshot() {
        val state = playbackState.value
        val item = state.currentItem ?: return
        if (item.isPrivate) {
            showMessage("Screenshots disabled for encrypted vault media")
            return
        }
        viewModelScope.launch {
            VideoFrameAndAudioTools.captureFrameToGallery(app, item.uri, state.positionMs, item.title)
                .onSuccess { showMessage("Screenshot saved to Pictures/PD Player") }
                .onFailure { showMessage(it.message ?: "Screenshot failed") }
        }
    }

    fun extractAudioFromItem(item: MediaItemModel) {
        viewModelScope.launch {
            showMessage("Extracting audio track...")
            VideoFrameAndAudioTools.extractAudioToMusic(app, item.uri, item.title)
                .onSuccess {
                    showMessage("Audio saved to Music/PD Player")
                    refreshLibrary()
                }
                .onFailure { showMessage(it.message ?: "Audio extraction failed") }
        }
    }

    // Network Streams & Wi-Fi Server
    fun playNetworkStream(rawUrl: String, customTitle: String = "") {
        val validated = NetworkStreamValidator.validateStreamUrl(rawUrl)
        validated.onFailure { showMessage(it.message ?: "Invalid URL") }
        validated.onSuccess { uri ->
            val title = customTitle.ifBlank { uri.lastPathSegment ?: uri.host ?: "Network Stream" }
            val streamItem = MediaItemModel(
                id = uri.toString().hashCode().toLong(),
                uri = uri,
                title = title,
                displayName = title,
                mediaType = MediaType.VIDEO,
                folderName = "Network Stream",
                folderPath = uri.toString(),
                absolutePath = null,
                durationMs = 0L,
                sizeBytes = 0L,
                dateAddedSec = System.currentTimeMillis() / 1000L,
                mimeType = "video/*",
                isNetworkStream = true
            )
            viewModelScope.launch { repo.recordNetworkStream(uri.toString(), title) }
            playbackController.playMedia(streamItem, listOf(streamItem))
        }
    }

    fun deleteStreamHistory(url: String) {
        viewModelScope.launch { repo.deleteNetworkStream(url) }
    }

    fun startWifiTransferServer(selectedUris: Set<String>? = null) {
        val allNonPrivate = (_libraryState.value.videos + _libraryState.value.audios)
            .filter { !it.isPrivate && !it.isNetworkStream }
        val items = if (selectedUris.isNullOrEmpty()) {
            allNonPrivate
        } else {
            allNonPrivate.filter { it.uri.toString() in selectedUris }
        }
        container.wifiTransferServer.start(items)
    }

    fun stopWifiTransferServer() {
        container.wifiTransferServer.stop()
    }

    fun toggleWifiTransferServer() {
        val current = wifiTransferState.value
        if (current.isRunning) {
            stopWifiTransferServer()
        } else {
            startWifiTransferServer(null)
        }
    }

    // Preferences updaters
    fun updatePlaybackPrefs(
        decoderMode: DecoderMode? = null,
        defaultSpeed: Float? = null,
        defaultAspect: AspectRatioMode? = null,
        autoPlayNext: Boolean? = null,
        resumePlayback: Boolean? = null,
        autoRotate: Boolean? = null,
        keepScreenOn: Boolean? = null,
        screenTimeoutOverrideSeconds: Int? = null,
        batterySaverMode: Boolean? = null,
        lowMemoryMode: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updatePlaybackSettings(
                decoderMode, defaultSpeed, defaultAspect, autoPlayNext,
                resumePlayback, autoRotate, keepScreenOn, screenTimeoutOverrideSeconds,
                batterySaverMode, lowMemoryMode
            )
            decoderMode?.let { container.activeDecoderMode = it }
            autoPlayNext?.let {
                container.autoPlayNext = it
                playbackController.coreController.setAutoPlayNext(it)
            }
            batterySaverMode?.let {
                container.batterySaverMode = it
                playbackController.coreController.setBatterySaverMode(it)
            }
            lowMemoryMode?.let { enabled ->
                container.lowMemoryMode = enabled
                if (enabled) {
                    container.imageLoader.memoryCache?.clear()
                }
            }
        }
    }

    fun updateUiAndLibraryPrefs(
        themeStyle: PlayerThemeStyle? = null,
        viewLayoutMode: ViewLayoutMode? = null,
        sortField: SortField? = null,
        sortOrder: SortOrder? = null,
        showHiddenFolders: Boolean? = null,
        toolbarShowScreenshot: Boolean? = null,
        toolbarShowFrameStep: Boolean? = null,
        toolbarShowAbRepeat: Boolean? = null,
        toolbarShowAudioOnly: Boolean? = null,
        toolbarShowPip: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateUiAndLibrarySettings(
                themeStyle, viewLayoutMode, sortField, sortOrder, showHiddenFolders,
                toolbarShowScreenshot, toolbarShowFrameStep, toolbarShowAbRepeat,
                toolbarShowAudioOnly, toolbarShowPip
            )
        }
    }

    fun updateGestures(config: GestureConfig) {
        viewModelScope.launch { prefsRepo.updateGestures(config) }
    }

    fun updateSubtitles(config: SubtitleStyleConfig) {
        viewModelScope.launch { prefsRepo.updateSubtitles(config) }
    }

    fun updateAudioFx(config: AudioFxConfig) {
        viewModelScope.launch { prefsRepo.updateAudioFx(config) }
    }

    fun saveCustomEqProfile(name: String) {
        if (name.isBlank()) return
        val fx = preferences.value.audioFx
        viewModelScope.launch {
            repo.saveEqProfile(
                name = name,
                bandLevelsMb = fx.bandLevelsMb,
                bassBoost = fx.bassBoostStrength,
                virtualizer = fx.virtualizerStrength,
                trebleBoost = fx.trebleBoostLevel,
                volumeBoost = fx.volumeBoostPercent
            )
            showMessage("Saved EQ profile \"$name\"")
        }
    }

    fun applyCustomEqProfile(profile: CustomEqProfileEntity) {
        val bands = profile.bandLevelsCsv.split(",").mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0, 0, 0, 0, 0) }
        updateAudioFx(
            preferences.value.audioFx.copy(
                equalizerEnabled = true,
                presetName = profile.name,
                bandLevelsMb = bands,
                bassBoostStrength = profile.bassBoost,
                virtualizerStrength = profile.virtualizer,
                trebleBoostLevel = profile.trebleBoost,
                volumeBoostPercent = profile.volumeBoost
            )
        )
    }

    fun deleteCustomEqProfile(id: Long) {
        viewModelScope.launch { repo.deleteEqProfile(id) }
    }

    fun updatePrivacyFlags(
        appLockEnabled: Boolean? = null,
        biometricEnabled: Boolean? = null,
        appLockTimeoutSeconds: Int? = null,
        lockScreenPrivacyEnabled: Boolean? = null,
        playbackPinLockEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updatePrivacyFlags(
                appLockEnabled, biometricEnabled, appLockTimeoutSeconds,
                lockScreenPrivacyEnabled, playbackPinLockEnabled
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repo.clearHistory()
            showMessage("Playback history cleared")
        }
    }

    fun buildShareIntent(item: MediaItemModel) = repo.buildShareIntent(item)
    fun buildSharePositionIntent(item: MediaItemModel, posMs: Long) = repo.buildSharePositionIntent(item, posMs)

    fun showMessage(msg: String) {
        _libraryState.update { it.copy(snackbarMessage = msg) }
    }

    fun consumeMessage() {
        _libraryState.update { it.copy(snackbarMessage = null) }
    }

    private fun filterAndSort(
        items: List<MediaItemModel>,
        query: String,
        sortField: SortField,
        sortOrder: SortOrder
    ): List<MediaItemModel> {
        val filtered = if (query.isBlank()) items else {
            val q = query.trim().lowercase()
            items.filter {
                it.title.lowercase().contains(q) ||
                    it.folderName.lowercase().contains(q) ||
                    (it.artist?.lowercase()?.contains(q) == true) ||
                    (it.album?.lowercase()?.contains(q) == true)
            }
        }
        val comparator: Comparator<MediaItemModel> = when (sortField) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            SortField.DATE -> compareBy { it.dateAddedSec }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.DURATION -> compareBy { it.durationMs }
        }
        return if (sortOrder == SortOrder.ASC) filtered.sortedWith(comparator)
        else filtered.sortedWith(comparator.reversed())
    }

    companion object {
        private const val KEY_SEARCH_QUERY = "pd_search_query"
        private const val KEY_LAST_MEDIA_URI = "pd_last_media_uri"
    }
}
