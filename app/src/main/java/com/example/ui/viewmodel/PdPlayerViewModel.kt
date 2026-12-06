package com.example.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.PdPlayerApplication
import com.example.data.local.backup.AppBackupPayload
import com.example.data.local.backup.BackupPreviewInfo
import com.example.data.local.db.BackupRecordEntity
import com.example.data.local.db.CustomEqProfileEntity
import com.example.data.local.diagnostics.ActivityStatus
import com.example.data.local.scanner.DeleteOutcome
import com.example.data.local.scanner.MediaCategorizer
import com.example.data.local.vault.PinVerificationResult
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FileOrigin
import com.example.domain.model.FolderModel
import com.example.domain.model.GestureConfig
import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaInspectorInfo
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.PermissionAuditItem
import com.example.domain.model.PersonalFileCategory
import com.example.domain.model.PersonalFileItem
import com.example.domain.model.PersonalFolderEntry
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.StorageBreakdownInfo
import com.example.domain.model.SubtitleStyleConfig
import com.example.domain.model.ViewLayoutMode
import com.example.network.NetworkStreamValidator
import com.example.playback.LocalSubtitleGenerator
import com.example.playback.SceneDetectionState
import com.example.playback.SceneDetector
import com.example.playback.SubtitleGenerationState
import com.example.playback.VideoFrameAndAudioTools
import com.pdplayer.core.PdSubtitleCueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
    private val fileManager = container.personalFileManager
    private val storageManager = container.storageManager
    private val backupManager = container.appBackupManager
    private val activityLogger = container.activityLogger

    val playbackController = container.playbackController
    val playbackState = playbackController.uiState
    val activePlayerFlow = playbackController.activePlayerFlow
    val decoderTelemetry = container.decoderTelemetry
    val audioCapabilities = container.audioEffectController.capabilities
    val wifiTransferState = container.wifiTransferServer.state

    private val subtitleGenerator = LocalSubtitleGenerator(application)
    val subtitleGenerationState: StateFlow<SubtitleGenerationState> = subtitleGenerator.state
    val isOnDeviceSpeechSupported: Boolean
        get() = subtitleGenerator.isOnDeviceSpeechToTextSupported()
    val availableStorageMb: Long
        get() = subtitleGenerator.getAvailableStorageMb()

    private val sceneDetector = SceneDetector(application)
    val sceneDetectionState: StateFlow<SceneDetectionState> = sceneDetector.state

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

    val activityLogs = activityLogger.recentLogs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val backupRecords = backupManager.backupRecordsFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pickedBookmarks = fileManager.bookmarksFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _downloadsFiles = MutableStateFlow<List<PersonalFileItem>>(emptyList())
    private val _safTreeAllFiles = MutableStateFlow<List<PersonalFileItem>>(emptyList())
    private val _storageBreakdown = MutableStateFlow(StorageBreakdownInfo())
    val storageBreakdown: StateFlow<StorageBreakdownInfo> = _storageBreakdown.asStateFlow()
    private val _backupPreviewState = MutableStateFlow<BackupPreviewInfo?>(null)
    val backupPreviewState: StateFlow<BackupPreviewInfo?> = _backupPreviewState.asStateFlow()
    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _libraryState = MutableStateFlow(
        LibraryUiState(searchQuery = savedStateHandle.get<String>(KEY_SEARCH_QUERY).orEmpty())
    )
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    val savedResumeUri: String?
        get() = savedStateHandle.get<String>(KEY_LAST_MEDIA_URI)

    private val _selectedVideoCategory = MutableStateFlow(MediaCategory.ALL)
    val selectedVideoCategory: StateFlow<MediaCategory> = _selectedVideoCategory.asStateFlow()

    val categoryOverrides: StateFlow<Map<String, MediaCategory>> = repo.categoryOverrides
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private var scanJob: Job? = null
    private var lastScannedMediaVersion: String? = null

    private val mediaListsSlice = _libraryState
        .map { Triple(it.videos, it.audios, it.safItems) }
        .distinctUntilChanged()

    private val videosAndSafSlice = _libraryState
        .map { it.videos to it.safItems }
        .distinctUntilChanged()

    private val audiosAndSafSlice = _libraryState
        .map { it.audios to it.safItems }
        .distinctUntilChanged()

    private val searchQueryFlow = _libraryState
        .map { it.searchQuery }
        .distinctUntilChanged()

    private val sortPrefsFlow = preferences
        .map { it.sortField to it.sortOrder }
        .distinctUntilChanged()

    init {
        viewModelScope.launch {
            combine(
                mediaListsSlice,
                preferences.map { it.showHiddenFolders }.distinctUntilChanged()
            ) { (videos, audios, safItems), showHidden ->
                Triple(
                    videos + safItems.filter { it.mediaType == MediaType.VIDEO },
                    audios + safItems.filter { it.mediaType == MediaType.AUDIO },
                    showHidden
                )
            }.collect { (videos, audios, showHidden) ->
                val folders = withContext(Dispatchers.Default) {
                    repo.buildFolders(videos, audios, showHidden)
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
        viewModelScope.launch {
            kotlinx.coroutines.delay(2_500L)
            val mgmt = preferences.value.management
            activityLogger.pruneExpiredLogs(mgmt.activityLogRetentionDays)
            if (mgmt.autoCleanTempCache) {
                storageManager.enforceCacheLimit(mgmt.maxCacheLimitMb)
            }
            refreshStorageBreakdown()
        }
        viewModelScope.launch {
            val treeUris = runCatching {
                withContext(Dispatchers.IO) {
                    fileManager.bookmarksFlow.first()
                        .filter { it.category == "SAF_TREE" }
                        .map { Uri.parse(it.uri) }
                }
            }.getOrDefault(emptyList())
            if (treeUris.isNotEmpty()) {
                val loadedMedia = mutableListOf<MediaItemModel>()
                val loadedFiles = mutableListOf<PersonalFileItem>()
                treeUris.forEach { tUri ->
                    loadedMedia.addAll(repo.scanDocumentTree(tUri))
                    loadedFiles.addAll(fileManager.scanAllDocumentTree(tUri))
                }
                if (loadedMedia.isNotEmpty()) {
                    _libraryState.update { state ->
                        state.copy(safItems = (state.safItems + loadedMedia).distinctBy { it.uri.toString() })
                    }
                }
                if (loadedFiles.isNotEmpty()) {
                    _safTreeAllFiles.update { cur ->
                        (cur + loadedFiles).distinctBy { it.uri.toString() }
                    }
                }
            }
        }
    }

    val personalFiles: StateFlow<List<PersonalFileItem>> = combine(
        _libraryState.map { it.videos to it.audios }.distinctUntilChanged(),
        _downloadsFiles,
        _safTreeAllFiles,
        pickedBookmarks,
        favorites
    ) { (videos, audios), downloads, safAll, bookmarks, favs ->
        val favSet = favs.map { it.uri }.toSet()
        fileManager.buildUnifiedFiles(
            videos = videos,
            audios = audios,
            downloads = downloads,
            safTreeFiles = safAll,
            bookmarks = bookmarks,
            favoriteUris = favSet
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val personalFolders: StateFlow<List<PersonalFolderEntry>> = combine(
        personalFiles,
        pickedBookmarks
    ) { files, bookmarks ->
        fileManager.buildFoldersSummary(files, bookmarks)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val categorizedVideos: StateFlow<List<MediaItemModel>> = combine(
        videosAndSafSlice,
        categoryOverrides
    ) { (videos, safItems), overrides ->
        val base = videos + safItems.filter { it.mediaType == MediaType.VIDEO }
        MediaCategorizer.applyCategories(base, overrides)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videoCategoryCounts: StateFlow<Map<MediaCategory, Int>> = categorizedVideos
        .map { videos ->
            val map = linkedMapOf<MediaCategory, Int>()
            map[MediaCategory.ALL] = videos.size
            MediaCategory.assignableVideoCategories.forEach { cat ->
                val count = videos.count { it.category == cat }
                if (count > 0) map[cat] = count
            }
            map
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), mapOf(MediaCategory.ALL to 0))

    val filteredVideos: StateFlow<List<MediaItemModel>> = combine(
        categorizedVideos,
        searchQueryFlow,
        sortPrefsFlow,
        _selectedVideoCategory
    ) { allCategorized, query, (sortField, sortOrder), selectedCategory ->
        val byCat = if (selectedCategory == MediaCategory.ALL) {
            allCategorized
        } else {
            allCategorized.filter { it.category == selectedCategory }
        }
        filterAndSort(byCat, query, sortField, sortOrder)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredAudios: StateFlow<List<MediaItemModel>> = combine(
        audiosAndSafSlice,
        searchQueryFlow,
        sortPrefsFlow
    ) { (audios, safItems), query, (sortField, sortOrder) ->
        val base = audios + safItems.filter { it.mediaType == MediaType.AUDIO }
        filterAndSort(base, query, sortField, sortOrder)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectVideoCategory(category: MediaCategory) {
        _selectedVideoCategory.value = category
    }

    fun setMediaCategoryOverride(item: MediaItemModel, category: MediaCategory?) {
        viewModelScope.launch {
            repo.setCategoryOverride(item.uri.toString(), category)
            val label = if (category == null || category == MediaCategory.ALL) {
                "Auto-Detected"
            } else category.label
            showMessage("Category updated to $label")
        }
    }

    fun setHasMediaPermission(granted: Boolean) {
        val changed = _libraryState.value.hasMediaPermission != granted
        _libraryState.update { it.copy(hasMediaPermission = granted) }
        if (granted && (changed || (_libraryState.value.videos.isEmpty() && _libraryState.value.audios.isEmpty()))) {
            refreshLibrary(force = false)
        }
    }

    fun refreshLibrary(force: Boolean = true) {
        val currentVersion = repo.getMediaStoreVersion()
        val state = _libraryState.value
        if (!force &&
            currentVersion != null &&
            currentVersion == lastScannedMediaVersion &&
            (state.videos.isNotEmpty() || state.audios.isNotEmpty())
        ) {
            return
        }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _libraryState.update { it.copy(isScanning = true) }
            val videosDeferred = async { repo.scanVideos() }
            val audiosDeferred = async { repo.scanAudio() }
            val videos = videosDeferred.await()
            val audios = audiosDeferred.await()
            lastScannedMediaVersion = repo.getMediaStoreVersion()
            val showHidden = preferences.value.showHiddenFolders
            val folders = withContext(Dispatchers.Default) {
                repo.buildFolders(videos, audios, showHidden)
            }
            _libraryState.update {
                it.copy(
                    isScanning = false,
                    videos = videos,
                    audios = audios,
                    folders = folders
                )
            }
            val duplicates = withContext(Dispatchers.Default) {
                repo.findDuplicateGroups(videos + audios)
            }
            _libraryState.update {
                it.copy(duplicateGroups = duplicates)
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
            val allSafFiles = fileManager.scanAllDocumentTree(treeUri)
            fileManager.bookmarkSafTree(treeUri, allSafFiles.size)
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
            _safTreeAllFiles.update { cur ->
                (cur + allSafFiles).distinctBy { it.uri.toString() }
            }
            _libraryState.update { state ->
                state.copy(
                    safItems = merged,
                    folders = folders,
                    snackbarMessage = "Added ${allSafFiles.size} file(s) from folder"
                )
            }
        }
    }

    fun isSafeExternalPlayableUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "pdvault") return false
        if (scheme == "file") {
            val rawPath = uri.path ?: return false
            val canonical = runCatching { File(rawPath).canonicalPath }.getOrNull() ?: return false
            val privateRoots = listOfNotNull(
                runCatching { app.filesDir.canonicalPath }.getOrNull(),
                runCatching { app.cacheDir.canonicalPath }.getOrNull(),
                app.applicationInfo?.dataDir?.let { runCatching { File(it).canonicalPath }.getOrNull() }
            ).distinct()
            if (privateRoots.any { root -> canonical == root || canonical.startsWith("$root/") }) {
                return false
            }
        }
        if (scheme == "content" && uri.authority == "${app.packageName}.fileprovider") {
            val path = uri.path.orEmpty().lowercase()
            if (path.contains("private_vault") || path.contains("backups")) {
                return false
            }
        }
        return true
    }

    fun openPickedMediaUri(
        uri: Uri,
        autoPlay: Boolean = true,
        fromExternalIntent: Boolean = false,
        onResolved: (MediaItemModel?) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (fromExternalIntent && !isSafeExternalPlayableUri(uri)) {
                activityLogger.log(
                    operation = "EXT_URI_BLOCK",
                    provider = "Intent Router",
                    fileRef = uri.scheme ?: "unknown",
                    status = ActivityStatus.FAILED,
                    errorCategory = "SecurityException",
                    summary = "Blocked unsafe internal or vault URI from external intent"
                )
                showMessage("Blocked unsafe private URI")
                onResolved(null)
                return@launch
            }
            val resolved = repo.resolveSingleUri(uri)
            if (resolved == null) {
                showMessage("Could not open selected media file")
                onResolved(null)
                return@launch
            }
            _libraryState.update { state ->
                val merged = (listOf(resolved) + state.safItems).distinctBy { it.uri.toString() }
                state.copy(safItems = merged)
            }
            if (autoPlay) {
                playbackController.playMedia(resolved, listOf(resolved))
            }
            onResolved(resolved)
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

    // AI Smart Subtitle Generator & Cue Management
    fun startAiSubtitleGeneration(item: MediaItemModel, languageTag: String) {
        subtitleGenerator.startGeneration(item, languageTag)
    }

    fun cancelAiSubtitleGeneration() {
        subtitleGenerator.cancelGeneration()
        showMessage("Subtitle generation cancelled")
    }

    fun resetAiSubtitleState() {
        subtitleGenerator.resetState()
    }

    fun requestOfflineSpeechPack(languageTag: String) {
        subtitleGenerator.requestOfflineLanguagePackDownload(languageTag)
            .onSuccess { showMessage(it) }
            .onFailure { showMessage(it.message ?: "Offline speech pack request unavailable") }
    }

    fun applyGeneratedOrEditedCues(cues: List<PdSubtitleCueItem>, label: String = "Edited Subtitles") {
        playbackController.applyEditedSubtitleCues(cues, label) { res ->
            res.onSuccess { showMessage("Applied \"$label\" (${cues.size} cues)") }
                .onFailure { showMessage(it.message ?: "Failed to apply subtitles") }
        }
    }

    // Smart Scene Detection
    fun detectScenesForCurrentVideo(forceRescan: Boolean = false) {
        val current = playbackState.value.currentItem ?: return
        val prefs = preferences.value
        sceneDetector.detectScenes(
            item = current,
            enabled = prefs.sceneDetectionEnabled,
            lowMemoryMode = prefs.lowMemoryMode,
            forceRescan = forceRescan
        )
    }

    fun cancelSceneDetection() {
        sceneDetector.cancelDetection()
    }

    override fun onCleared() {
        subtitleGenerator.release()
        sceneDetector.release()
        super.onCleared()
    }

    // Video tools
    fun captureCurrentScreenshot() {
        val state = playbackState.value
        val item = state.currentItem ?: return
        if (item.isPrivate || item.uri.scheme == "pdvault") {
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
        if (item.isPrivate || item.uri.scheme == "pdvault") {
            showMessage("Audio extraction disabled for encrypted vault media")
            return
        }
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
            decoderMode?.let {
                container.hasExplicitDecoderOverride = true
                container.activeDecoderMode = it
            }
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
        toolbarShowPip: Boolean? = null,
        sceneDetectionEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateUiAndLibrarySettings(
                themeStyle, viewLayoutMode, sortField, sortOrder, showHiddenFolders,
                toolbarShowScreenshot, toolbarShowFrameStep, toolbarShowAbRepeat,
                toolbarShowAudioOnly, toolbarShowPip, sceneDetectionEnabled
            )
        }
    }

    fun saveCustomSpeedPreset(speed: Float) {
        viewModelScope.launch {
            prefsRepo.saveCustomSpeedPreset(speed)
            showMessage("Saved ${"%.2f".format(speed)}x speed preset")
        }
    }

    fun removeCustomSpeedPreset(speed: Float) {
        viewModelScope.launch {
            prefsRepo.removeCustomSpeedPreset(speed)
        }
    }

    fun updateLongPressSpeedMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(1.25f, 3.5f)
        updateGestures(preferences.value.gestures.copy(longPressSpeedMultiplier = clamped))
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
        playbackPinLockEnabled: Boolean? = null,
        confirmBeforeSharingFiles: Boolean? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updatePrivacyFlags(
                appLockEnabled, biometricEnabled, appLockTimeoutSeconds,
                lockScreenPrivacyEnabled, playbackPinLockEnabled, confirmBeforeSharingFiles
            )
        }
    }

    // Personal File Manager, Storage Manager, Encrypted Backup & Diagnostics
    fun refreshPersonalFiles() {
        refreshLibrary(force = true)
        viewModelScope.launch {
            val downloads = fileManager.scanDownloads()
            _downloadsFiles.value = downloads
            val treeUris = pickedBookmarks.value.filter { it.category == "SAF_TREE" }.map { Uri.parse(it.uri) }
            val reScanned = mutableListOf<PersonalFileItem>()
            treeUris.forEach { tUri ->
                reScanned.addAll(fileManager.scanAllDocumentTree(tUri))
            }
            if (reScanned.isNotEmpty()) {
                _safTreeAllFiles.value = reScanned.distinctBy { it.uri.toString() }
            }
            refreshStorageBreakdown()
        }
    }

    fun onPhotosPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val saved = fileManager.bookmarkPickedPhotos(uris)
            showMessage("Added ${saved.size} photo(s) via Photo Picker")
        }
    }

    fun onDocumentsPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val saved = fileManager.bookmarkPickedDocuments(uris)
            showMessage("Bookmarked ${saved.size} document(s)")
        }
    }

    fun removePickedBookmark(uriString: String) {
        viewModelScope.launch {
            fileManager.removeBookmark(uriString)
            showMessage("Removed from file bookmarks")
        }
    }

    fun renamePersonalFile(item: PersonalFileItem, newName: String) {
        viewModelScope.launch {
            fileManager.renameFile(item, newName)
                .onSuccess {
                    showMessage("Renamed to $newName")
                    refreshPersonalFiles()
                }
                .onFailure { showMessage(it.message ?: "Rename failed") }
        }
    }

    fun copyPersonalFile(item: PersonalFileItem) {
        viewModelScope.launch {
            fileManager.copyFileToAppCollection(item)
                .onSuccess { msg ->
                    showMessage(msg)
                    refreshPersonalFiles()
                }
                .onFailure { showMessage(it.message ?: "Copy failed") }
        }
    }

    fun deletePersonalFile(item: PersonalFileItem) {
        if (item.origin == FileOrigin.PHOTO_PICKER) {
            viewModelScope.launch {
                fileManager.removeBookmark(item.uri.toString())
                activityLogger.log(
                    operation = "BOOKMARK_REMOVE",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.SUCCESS,
                    summary = "Removed photo bookmark ${item.displayName}"
                )
                showMessage("Removed ${item.displayName} from library")
            }
            return
        }
        val playable = item.playableMedia
        if (playable != null && item.origin == FileOrigin.MEDIA_STORE) {
            deleteItem(playable)
            return
        }
        viewModelScope.launch {
            val outcomeMessage = withContext(Dispatchers.IO) {
                val physicalDeleted = runCatching {
                    when {
                        DocumentsContract.isDocumentUri(app, item.uri) ->
                            DocumentsContract.deleteDocument(app.contentResolver, item.uri)
                        item.uri.scheme == "file" && item.uri.path != null -> {
                            val f = File(item.uri.path!!)
                            !f.exists() || f.delete()
                        }
                        else -> app.contentResolver.delete(item.uri, null, null) > 0
                    }
                }.getOrDefault(false)

                if (item.origin == FileOrigin.SAF_DOCUMENT || physicalDeleted) {
                    fileManager.removeBookmark(item.uri.toString())
                }
                physicalDeleted
            }
            if (outcomeMessage) {
                activityLogger.log(
                    operation = "FILE_DELETE",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.SUCCESS,
                    summary = "Deleted ${item.displayName}"
                )
                showMessage("Deleted ${item.displayName}")
                refreshPersonalFiles()
            } else if (item.origin == FileOrigin.SAF_DOCUMENT) {
                activityLogger.log(
                    operation = "BOOKMARK_REMOVE",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.SUCCESS,
                    summary = "Removed read-only bookmark ${item.displayName}"
                )
                showMessage("Removed bookmark ${item.displayName} (original is read-only)")
            } else {
                activityLogger.log(
                    operation = "FILE_DELETE",
                    provider = item.origin.label,
                    fileRef = item.displayName,
                    status = ActivityStatus.FAILED,
                    errorCategory = "SecurityException",
                    summary = "System denied deleting external file",
                    recoveryAction = "Remove bookmark or delete via system Files app."
                )
                showMessage("System denied deleting ${item.displayName}")
            }
        }
    }

    fun buildPersonalShareIntent(item: PersonalFileItem): Intent {
        val intent = fileManager.buildShareIntent(item)
        viewModelScope.launch {
            activityLogger.log(
                operation = "FILE_SHARE",
                provider = item.origin.label,
                fileRef = item.displayName,
                status = ActivityStatus.SUCCESS,
                summary = "Prepared share intent for ${item.displayName}"
            )
        }
        return intent
    }

    fun refreshStorageBreakdown() {
        viewModelScope.launch {
            _storageBreakdown.value = storageManager.measureStorage(preferences.value.management.maxCacheLimitMb)
        }
    }

    fun clearAppCaches() {
        viewModelScope.launch {
            val freed = storageManager.clearThumbnailAndTempCache()
            refreshStorageBreakdown()
            showMessage("Cleared ${freed / 1024L} KB of app cache")
        }
    }

    fun emptyTrashAndRefreshStorage() {
        viewModelScope.launch {
            val freed = storageManager.emptyTrashAndMeasure()
            refreshStorageBreakdown()
            showMessage("Trash emptied (${freed / 1024L} KB reclaimed)")
        }
    }

    fun updateManagementPrefs(
        maxCacheLimitMb: Int? = null,
        autoCleanTempCache: Boolean? = null,
        activityLogRetentionDays: Int? = null,
        autoBackupEnabled: Boolean? = null,
        autoBackupFrequencyDays: Int? = null
    ) {
        viewModelScope.launch {
            prefsRepo.updateManagementSettings(
                maxCacheLimitMb = maxCacheLimitMb,
                autoCleanTempCache = autoCleanTempCache,
                activityLogRetentionDays = activityLogRetentionDays,
                autoBackupEnabled = autoBackupEnabled,
                autoBackupFrequencyDays = autoBackupFrequencyDays
            )
            if (maxCacheLimitMb != null || autoCleanTempCache == true) {
                storageManager.enforceCacheLimit(maxCacheLimitMb ?: preferences.value.management.maxCacheLimitMb)
                refreshStorageBreakdown()
            }
            if (activityLogRetentionDays != null) {
                activityLogger.pruneExpiredLogs(activityLogRetentionDays)
            }
        }
    }

    fun createLocalBackup(passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.createLocalBackup(passphrase)
                .onSuccess { rec ->
                    refreshStorageBreakdown()
                    showMessage("Backup created: ${rec.fileName}")
                }
                .onFailure { showMessage(it.message ?: "Backup failed") }
            _backupBusy.value = false
        }
    }

    fun exportBackupToUri(targetUri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.createBackupToUri(targetUri, passphrase)
                .onSuccess { rec ->
                    refreshStorageBreakdown()
                    showMessage("Exported backup: ${rec.fileName}")
                }
                .onFailure { showMessage(it.message ?: "Export failed") }
            _backupBusy.value = false
        }
    }

    fun verifyBackupRecord(record: BackupRecordEntity, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.verifyBackupRecord(record, passphrase)
                .onSuccess { preview ->
                    _backupPreviewState.value = preview
                    showMessage("Verified OK: ${preview.header.itemCountSummary}")
                }
                .onFailure { showMessage(it.message ?: "Verification failed") }
            _backupBusy.value = false
        }
    }

    fun previewBackupUri(sourceUri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.verifyAndPreviewBackup(sourceUri, passphrase)
                .onSuccess { preview ->
                    _backupPreviewState.value = preview
                }
                .onFailure { showMessage(it.message ?: "Could not open backup") }
            _backupBusy.value = false
        }
    }

    fun clearBackupPreview() {
        _backupPreviewState.value = null
    }

    fun restoreBackupFromUri(sourceUri: Uri, passphrase: String, createSafetySnapshot: Boolean = true) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.restoreBackup(sourceUri, passphrase, createSafetySnapshot)
                .onSuccess { payload ->
                    _backupPreviewState.value = null
                    refreshPersonalFiles()
                    showMessage("Restored ${payload.countSummary()}")
                }
                .onFailure { showMessage(it.message ?: "Restore failed") }
            _backupBusy.value = false
        }
    }

    fun deleteBackupRecord(record: BackupRecordEntity) {
        viewModelScope.launch {
            backupManager.deleteBackupRecord(record)
            refreshStorageBreakdown()
            showMessage("Deleted backup record")
        }
    }

    fun exportPortableVaultBackup(targetUri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.exportPortableVaultBackup(targetUri, passphrase)
                .onSuccess { count ->
                    refreshStorageBreakdown()
                    showMessage("Exported $count encrypted vault item(s)")
                }
                .onFailure { showMessage(it.message ?: "Vault export failed") }
            _backupBusy.value = false
        }
    }

    fun restorePortableVaultBackup(sourceUri: Uri, passphrase: String) {
        viewModelScope.launch {
            _backupBusy.value = true
            backupManager.restorePortableVaultBackup(sourceUri, passphrase)
                .onSuccess { count ->
                    refreshStorageBreakdown()
                    showMessage("Imported $count encrypted item(s) into Vault")
                }
                .onFailure { showMessage(it.message ?: "Vault import failed") }
            _backupBusy.value = false
        }
    }

    fun pruneExpiredActivityLogs() {
        viewModelScope.launch {
            val removed = activityLogger.pruneExpiredLogs(preferences.value.management.activityLogRetentionDays)
            showMessage("Removed $removed expired log entries")
        }
    }

    fun clearAllActivityLogs() {
        viewModelScope.launch {
            activityLogger.clearAllLogs()
            showMessage("Activity log cleared")
        }
    }

    fun buildPermissionAudit(): List<PermissionAuditItem> {
        val videoGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            videoGranted
        }
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

        return listOf(
            PermissionAuditItem(
                id = "perm_video",
                title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Read Video Library (READ_MEDIA_VIDEO)" else "Shared Storage (READ_EXTERNAL_STORAGE)",
                description = "Lists local videos automatically without manual file picking.",
                isGranted = videoGranted,
                isRequiredForCore = false,
                statusLabel = if (videoGranted) "Granted" else "Not Granted (SAF Picker still works)"
            ),
            PermissionAuditItem(
                id = "perm_audio",
                title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Read Audio Library (READ_MEDIA_AUDIO)" else "Audio Media Access",
                description = "Discovers local music and podcasts in the Audio tab.",
                isGranted = audioGranted,
                isRequiredForCore = false,
                statusLabel = if (audioGranted) "Granted" else "Not Granted"
            ),
            PermissionAuditItem(
                id = "perm_notif",
                title = "Playback Notifications (POST_NOTIFICATIONS)",
                description = "Displays media transport controls while playing in background.",
                isGranted = notifGranted,
                isRequiredForCore = false,
                statusLabel = if (notifGranted) "Granted" else "Optional"
            ),
            PermissionAuditItem(
                id = "perm_photos_saf",
                title = "Photos & Documents (Zero-Permission Pickers)",
                description = "Uses Android Photo Picker & SAF so broad image/all-files storage permissions are never requested.",
                isGranted = true,
                isRequiredForCore = false,
                statusLabel = "Active (Scoped & Least-Privilege)"
            )
        )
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
