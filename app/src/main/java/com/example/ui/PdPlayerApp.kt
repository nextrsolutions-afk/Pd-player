package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.ViewLayoutMode
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.CategoryPickerDialog
import com.example.ui.components.MediaActionBottomSheet
import com.example.ui.components.MediaInspectorDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.RenameMediaDialog
import com.example.ui.components.rememberVideoImageLoader
import com.example.ui.navigation.PdRoute
import com.example.ui.screens.ActivityDiagnosticsScreen
import com.example.ui.screens.AudioPlayerScreen
import com.example.ui.screens.BackupRestoreScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.FavoritesScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.FolderDetailScreen
import com.example.ui.screens.FoldersScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.NetworkStreamScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.PrivacyCenterScreen
import com.example.ui.screens.PrivateVaultScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageManagerScreen
import com.example.ui.screens.TrashScreen
import com.example.ui.screens.VaultLockedPinView
import com.example.playback.SceneDetectionState
import com.example.playback.SubtitleGenerationState
import com.example.ui.screens.AiSubtitleGeneratorContent
import com.example.ui.screens.SceneChaptersSheet
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.screens.findComponentActivity
import com.example.ui.theme.LocalPdAccents
import com.example.ui.theme.PdAccentPair
import com.example.ui.theme.PdPlayerTheme
import com.example.ui.viewmodel.PdPlayerViewModel
import com.pdplayer.core.PdSubtitleConverter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class NavTab(
    val route: PdRoute,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

private val MAIN_TABS = listOf(
    NavTab(PdRoute.Home, "Home", Icons.Default.Home, "nav_home"),
    NavTab(PdRoute.Music, "Audio", Icons.Default.MusicNote, "nav_audio"),
    NavTab(PdRoute.NetworkStream, "Transfer", Icons.Default.SwapHoriz, "nav_transfer"),
    NavTab(PdRoute.Me, "Me", Icons.Default.Person, "nav_me")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdPlayerApp(
    viewModel: PdPlayerViewModel,
    isInPipMode: Boolean,
    incomingExternalUri: Uri? = null,
    onConsumeExternalUri: () -> Unit = {},
    onVideoPlayerActiveChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val libState by viewModel.libraryState.collectAsStateWithLifecycle()
    val filteredVideos by viewModel.filteredVideos.collectAsStateWithLifecycle()
    val filteredAudios by viewModel.filteredAudios.collectAsStateWithLifecycle()
    val isPlayingPrivateMedia by remember(viewModel) {
        viewModel.playbackState
            .map { it.currentItem?.isPrivate == true }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val audioCaps by viewModel.audioCapabilities.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val recentlyDeleted by viewModel.recentlyDeleted.collectAsStateWithLifecycle()
    val customEqProfiles by viewModel.customEqProfiles.collectAsStateWithLifecycle()
    val privateItems by viewModel.privateMediaItems.collectAsStateWithLifecycle()
    val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsStateWithLifecycle()
    val isAppUnlocked by viewModel.isAppUnlocked.collectAsStateWithLifecycle()
    val wifiState by viewModel.wifiTransferState.collectAsStateWithLifecycle()
    val streamHistory by viewModel.streamHistory.collectAsStateWithLifecycle()
    val selectedVideoCategory by viewModel.selectedVideoCategory.collectAsStateWithLifecycle()
    val videoCategoryCounts by viewModel.videoCategoryCounts.collectAsStateWithLifecycle()
    val aiSubtitleState by viewModel.subtitleGenerationState.collectAsStateWithLifecycle()
    val sceneState by viewModel.sceneDetectionState.collectAsStateWithLifecycle()
    val personalFiles by viewModel.personalFiles.collectAsStateWithLifecycle()
    val personalFolders by viewModel.personalFolders.collectAsStateWithLifecycle()
    val storageBreakdown by viewModel.storageBreakdown.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val backupRecords by viewModel.backupRecords.collectAsStateWithLifecycle()
    val backupPreviewState by viewModel.backupPreviewState.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()

    val imageLoader = rememberVideoImageLoader()

    var actionSheetItem by remember { mutableStateOf<MediaItemModel?>(null) }
    var playlistDialogItem by remember { mutableStateOf<MediaItemModel?>(null) }
    var playlistDialogForSelection by remember { mutableStateOf(false) }
    var renameDialogItem by remember { mutableStateOf<MediaItemModel?>(null) }
    var deleteConfirmItem by remember { mutableStateOf<MediaItemModel?>(null) }
    var categoryPickerItem by remember { mutableStateOf<MediaItemModel?>(null) }
    var pendingSubtitleExportContent by remember { mutableStateOf<String?>(null) }
    var showSceneChaptersSheet by remember { mutableStateOf(false) }
    var pendingBackupPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingPickedRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var pendingVaultBackupPassphrase by remember { mutableStateOf<String?>(null) }

    // Permissions helper
    val requiredMediaPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun checkMediaGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.setHasMediaPermission(checkMediaGranted())
    }

    val singleFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.openPickedMediaUri(uri, autoPlay = true) { resolved ->
                if (resolved != null) {
                    val dest = if (resolved.mediaType == MediaType.AUDIO) PdRoute.AudioPlayer else PdRoute.VideoPlayer
                    navController.navigate(dest)
                }
            }
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.openSafFolder(treeUri)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onPhotosPicked(uris)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onDocumentsPicked(uris)
        }
    }

    val exportBackupSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pass = pendingBackupPassphrase
        pendingBackupPassphrase = null
        if (uri != null && !pass.isNullOrEmpty()) {
            viewModel.exportBackupToUri(uri, pass)
        }
    }

    val importBackupSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingPickedRestoreUri = uri
        }
    }

    val exportVaultBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pass = pendingVaultBackupPassphrase
        pendingVaultBackupPassphrase = null
        if (uri != null && !pass.isNullOrEmpty()) {
            viewModel.exportPortableVaultBackup(uri, pass)
        }
    }

    val importVaultBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val pass = pendingVaultBackupPassphrase
        pendingVaultBackupPassphrase = null
        if (uri != null && !pass.isNullOrEmpty()) {
            viewModel.restorePortableVaultBackup(uri, pass)
        }
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.playbackController.launchAttachExternalSubtitle(uri) { result ->
                result.onSuccess { fmt -> viewModel.showMessage("Subtitle loaded ($fmt)") }
                    .onFailure { err -> viewModel.showMessage(err.message ?: "Unsupported subtitle") }
            }
        }
    }

    val exportSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip")
    ) { uri ->
        val content = pendingSubtitleExportContent
        pendingSubtitleExportContent = null
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess { viewModel.showMessage("Exported .SRT subtitle") }
                .onFailure { viewModel.showMessage(it.message ?: "Failed to export .SRT") }
        }
    }

    val exportVttLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/vtt")
    ) { uri ->
        val content = pendingSubtitleExportContent
        pendingSubtitleExportContent = null
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess { viewModel.showMessage("Exported .VTT subtitle") }
                .onFailure { viewModel.showMessage(it.message ?: "Failed to export .VTT") }
        }
    }

    fun launchSubtitleTextExport(format: String, rawContent: String?) {
        if (rawContent.isNullOrBlank()) {
            viewModel.showMessage("No subtitle cues available to export")
            return
        }
        val baseName = (viewModel.playbackState.value.currentItem?.title ?: "subtitles")
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            .take(40)
            .ifBlank { "subtitles" }
        pendingSubtitleExportContent = rawContent
        viewModel.suppressNextAppLockOnce()
        if (format.equals("srt", ignoreCase = true)) {
            exportSrtLauncher.launch("$baseName.srt")
        } else {
            exportVttLauncher.launch("$baseName.vtt")
        }
    }

    val deleteIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemDeleteCompleted(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(libState.pendingDeleteRequest) {
        libState.pendingDeleteRequest?.let { (sender, _) ->
            viewModel.suppressNextAppLockOnce()
            deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LaunchedEffect(Unit) {
        val granted = checkMediaGranted()
        viewModel.setHasMediaPermission(granted)
    }

    LaunchedEffect(incomingExternalUri) {
        if (incomingExternalUri != null) {
            viewModel.openPickedMediaUri(
                uri = incomingExternalUri,
                autoPlay = true,
                fromExternalIntent = true
            ) { resolved ->
                if (resolved != null) {
                    val dest = if (resolved.mediaType == MediaType.AUDIO) PdRoute.AudioPlayer else PdRoute.VideoPlayer
                    navController.navigate(dest)
                }
            }
            onConsumeExternalUri()
        }
    }

    LaunchedEffect(libState.snackbarMessage) {
        libState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isFullScreenPlayer = currentDest?.hasRoute<PdRoute.VideoPlayer>() == true ||
        currentDest?.hasRoute<PdRoute.AudioPlayer>() == true
    val isMainTabRoute = MAIN_TABS.any { tab -> currentDest?.hasRoute(tab.route::class) == true }
    val collectionTopBarTitle = when {
        currentDest?.hasRoute<PdRoute.Videos>() == true -> "Videos"
        currentDest?.hasRoute<PdRoute.Folders>() == true -> "Folders"
        currentDest?.hasRoute<PdRoute.Playlists>() == true -> "Playlists"
        currentDest?.hasRoute<PdRoute.Favorites>() == true -> "Favorites"
        else -> null
    }
    val isOnVaultRoute = currentDest?.hasRoute<PdRoute.PrivateVault>() == true
    val isAppLockActive = prefs.privacy.appLockEnabled && prefs.privacy.hasPinConfigured && !isAppUnlocked
    val shouldSecureWindow = prefs.privacy.lockScreenPrivacyEnabled ||
        isAppLockActive ||
        isOnVaultRoute ||
        isPlayingPrivateMedia

    // FLAG_SECURE on lock screen privacy, app lock gate, Private Vault screen, and private playback
    DisposableEffect(activity, shouldSecureWindow) {
        if (shouldSecureWindow) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose { }
    }

    LaunchedEffect(currentDest) {
        onVideoPlayerActiveChanged(currentDest?.hasRoute<PdRoute.VideoPlayer>() == true)
    }

    fun launchMediaPlayer(item: MediaItemModel, queue: List<MediaItemModel>, audioOnly: Boolean = false) {
        viewModel.playItem(item, queue, audioOnly)
        if (audioOnly || item.mediaType == MediaType.AUDIO) {
            navController.navigate(PdRoute.AudioPlayer)
        } else {
            navController.navigate(PdRoute.VideoPlayer)
        }
    }

    PdPlayerTheme(themeStyle = prefs.themeStyle) {
        // App-Level PIN Lock Gate
        if (isAppLockActive) {
            var appBiometricNotice by remember { mutableStateOf<String?>(null) }
            val appBiometricAvailable = remember(context) {
                BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                    BiometricManager.BIOMETRIC_SUCCESS
            }
            fun launchAppBiometric() {
                val fragActivity = context as? FragmentActivity ?: return
                val cipher = viewModel.prepareBiometricAuthCipher()
                if (cipher == null) {
                    appBiometricNotice = "Hardware biometric key was reset or unavailable. Unlock using your PIN."
                    return
                }
                val executor = ContextCompat.getMainExecutor(context)
                val prompt = BiometricPrompt(
                    fragActivity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            val unlocked = viewModel.onBiometricCryptoSuccess(result.cryptoObject?.cipher)
                            if (!unlocked) {
                                appBiometricNotice = "Biometrics changed on this device. Unlock using your PIN."
                            }
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                                errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                                errorCode != BiometricPrompt.ERROR_CANCELED
                            ) {
                                appBiometricNotice = errString.toString()
                            }
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock PD Player")
                    .setSubtitle("Verify hardware biometrics to access your media library")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButtonText("Use PIN")
                    .build()
                prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            }
            Surface(modifier = Modifier.fillMaxSize()) {
                VaultLockedPinView(
                    biometricAvailable = appBiometricAvailable && prefs.privacy.biometricEnabled,
                    biometricNotice = appBiometricNotice,
                    onVerifyPin = viewModel::verifyVaultPinDetailed,
                    onResetPinWithRecovery = viewModel::resetVaultPin,
                    onLaunchBiometric = ::launchAppBiometric,
                    title = "PD Player Locked"
                )
            }
            return@PdPlayerTheme
        }

        val accents = LocalPdAccents.current
        fun accentForTab(tag: String): PdAccentPair = when (tag) {
            "nav_home" -> accents.cyan
            "nav_audio" -> accents.violet
            "nav_transfer" -> accents.emerald
            "nav_me" -> accents.coral
            else -> accents.cyan
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp && !isFullScreenPlayer

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && isMainTabRoute) {
                    NavigationRail(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        MAIN_TABS.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            val pair = accentForTab(tab.tag)
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = pair.accent,
                                    selectedTextColor = pair.accent,
                                    indicatorColor = pair.container
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        if ((isMainTabRoute || collectionTopBarTitle != null) && !isInPipMode) {
                            TopAppBar(
                                navigationIcon = {
                                    if (collectionTopBarTitle != null) {
                                        IconButton(
                                            onClick = { navController.popBackStack() },
                                            modifier = Modifier.testTag("collection_back_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                        }
                                    }
                                },
                                title = {
                                    if (collectionTopBarTitle != null) {
                                        Text(
                                            text = collectionTopBarTitle,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                    } else {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(
                                                        Brush.linearGradient(
                                                            listOf(accents.cyan.accent, accents.violet.accent, accents.coral.accent)
                                                        )
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Text(
                                                text = "PD Player",
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(
                                        onClick = {
                                            navController.navigate(PdRoute.Settings) {
                                                launchSingleTop = true
                                            }
                                        },
                                        modifier = Modifier.testTag("topbar_settings_button")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(accents.cyan.container.copy(alpha = 0.75f))
                                                .border(1.dp, accents.cyan.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Settings,
                                                contentDescription = "Settings",
                                                tint = accents.cyan.accent,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.background
                                )
                            )
                        }
                    },
                    bottomBar = {
                        if (!isFullScreenPlayer && !isInPipMode) {
                            Column {
                                MiniPlayerHost(
                                    viewModel = viewModel,
                                    onOpenPlayer = { item, audioOnly ->
                                        if (item.mediaType == MediaType.AUDIO || audioOnly) {
                                            navController.navigate(PdRoute.AudioPlayer)
                                        } else {
                                            navController.navigate(PdRoute.VideoPlayer)
                                        }
                                    }
                                )
                                if (!useRail && isMainTabRoute) {
                                    PdBottomNavBar(
                                        tabs = MAIN_TABS,
                                        isSelected = { tab -> currentDest?.hasRoute(tab.route::class) == true },
                                        onSelect = { tab ->
                                            navController.navigate(tab.route) {
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = PdRoute.Home,
                        modifier = if (isFullScreenPlayer) Modifier.fillMaxSize() else Modifier.padding(innerPadding)
                    ) {
                        composable<PdRoute.Home> {
                            val pickedPhotos = remember(personalFiles) {
                                personalFiles.filter { it.category == com.example.domain.model.PersonalFileCategory.PHOTOS }
                            }
                            HomeScreen(
                                videos = filteredVideos,
                                audios = filteredAudios,
                                pickedPhotos = pickedPhotos,
                                folders = libState.folders,
                                continueWatching = continueWatching,
                                recentHistory = recentHistory,
                                favorites = favorites,
                                hasPermission = libState.hasMediaPermission,
                                imageLoader = imageLoader,
                                onRequestPermission = {
                                    viewModel.suppressNextAppLockOnce()
                                    permissionLauncher.launch(requiredMediaPermissions)
                                },
                                onOpenFile = {
                                    viewModel.suppressNextAppLockOnce()
                                    singleFileLauncher.launch(arrayOf("video/*", "audio/*"))
                                },
                                onOpenSafFolder = {
                                    viewModel.suppressNextAppLockOnce()
                                    safFolderLauncher.launch(null)
                                },
                                onPlayMedia = { item, q -> launchMediaPlayer(item, q) },
                                onResumeHistory = { entry ->
                                    val existing = viewModel.findMediaByUriString(entry.uri)
                                    val item = existing ?: MediaItemModel(
                                        id = entry.uri.hashCode().toLong(),
                                        uri = Uri.parse(entry.uri),
                                        title = entry.title,
                                        displayName = entry.title,
                                        mediaType = if (entry.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                                        folderName = "Recent",
                                        folderPath = "",
                                        absolutePath = null,
                                        durationMs = entry.durationMs,
                                        sizeBytes = 0L,
                                        dateAddedSec = entry.lastPlayedAt / 1000L
                                    )
                                    launchMediaPlayer(item, listOf(item))
                                },
                                onNavigateVideos = { navController.navigate(PdRoute.Videos) },
                                onNavigateMusic = { navController.navigate(PdRoute.Music) },
                                onNavigateFolder = { f -> navController.navigate(PdRoute.FolderDetail(f.path, f.name)) },
                                onNavigateFoldersList = { navController.navigate(PdRoute.Folders) },
                                onNavigatePlaylists = { navController.navigate(PdRoute.Playlists) },
                                onNavigateNetwork = { navController.navigate(PdRoute.NetworkStream) },
                                onNavigateEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onNavigateTrash = { navController.navigate(PdRoute.Trash) },
                                onNavigateFavorites = { navController.navigate(PdRoute.Favorites) },
                                onNavigateFiles = { navController.navigate(PdRoute.Files) }
                            )
                        }

                        composable<PdRoute.Videos> {
                            VideosScreen(
                                videos = filteredVideos,
                                duplicateGroups = libState.duplicateGroups,
                                searchQuery = libState.searchQuery,
                                selectedUris = libState.selectedUris,
                                preferences = prefs,
                                hasPermission = libState.hasMediaPermission,
                                isScanning = libState.isScanning,
                                imageLoader = imageLoader,
                                onSearchChange = viewModel::updateSearchQuery,
                                onRefresh = viewModel::refreshLibrary,
                                onSortChange = { field, order -> viewModel.updateUiAndLibraryPrefs(sortField = field, sortOrder = order) },
                                onLayoutToggle = {
                                    val next = if (prefs.viewLayoutMode == ViewLayoutMode.LIST) ViewLayoutMode.GRID else ViewLayoutMode.LIST
                                    viewModel.updateUiAndLibraryPrefs(viewLayoutMode = next)
                                },
                                onRequestPermission = {
                                    viewModel.suppressNextAppLockOnce()
                                    permissionLauncher.launch(requiredMediaPermissions)
                                },
                                onOpenFile = {
                                    viewModel.suppressNextAppLockOnce()
                                    singleFileLauncher.launch(arrayOf("video/*"))
                                },
                                onOpenSafFolder = {
                                    viewModel.suppressNextAppLockOnce()
                                    safFolderLauncher.launch(null)
                                },
                                onPlayVideo = { item -> launchMediaPlayer(item, filteredVideos) },
                                onToggleSelect = viewModel::toggleSelection,
                                onSelectAll = { viewModel.selectAll(filteredVideos) },
                                onClearSelection = viewModel::clearSelection,
                                onMoveSelectedToVault = viewModel::moveSelectedToVault,
                                onAddSelectedToPlaylist = { playlistDialogForSelection = true },
                                onMoreClick = { actionSheetItem = it },
                                selectedCategory = selectedVideoCategory,
                                categoryCounts = videoCategoryCounts,
                                onSelectCategory = viewModel::selectVideoCategory
                            )
                        }

                        composable<PdRoute.Music> {
                            MusicScreen(
                                audios = filteredAudios,
                                searchQuery = libState.searchQuery,
                                selectedUris = libState.selectedUris,
                                preferences = prefs,
                                hasPermission = libState.hasMediaPermission,
                                imageLoader = imageLoader,
                                onSearchChange = viewModel::updateSearchQuery,
                                onSortChange = { field, order -> viewModel.updateUiAndLibraryPrefs(sortField = field, sortOrder = order) },
                                onLayoutToggle = {
                                    val next = if (prefs.viewLayoutMode == ViewLayoutMode.LIST) ViewLayoutMode.GRID else ViewLayoutMode.LIST
                                    viewModel.updateUiAndLibraryPrefs(viewLayoutMode = next)
                                },
                                onRequestPermission = {
                                    viewModel.suppressNextAppLockOnce()
                                    permissionLauncher.launch(requiredMediaPermissions)
                                },
                                onOpenFile = {
                                    viewModel.suppressNextAppLockOnce()
                                    singleFileLauncher.launch(arrayOf("audio/*"))
                                },
                                onOpenSafFolder = {
                                    viewModel.suppressNextAppLockOnce()
                                    safFolderLauncher.launch(null)
                                },
                                onPlayAudio = { item, q -> launchMediaPlayer(item, q, audioOnly = true) },
                                onShuffleAll = {
                                    if (filteredAudios.isNotEmpty()) {
                                        val shuffled = filteredAudios.shuffled()
                                        launchMediaPlayer(shuffled.first(), shuffled, audioOnly = true)
                                    }
                                },
                                onOpenEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onToggleSelect = viewModel::toggleSelection,
                                onSelectAll = { viewModel.selectAll(filteredAudios) },
                                onClearSelection = viewModel::clearSelection,
                                onMoveSelectedToVault = viewModel::moveSelectedToVault,
                                onAddSelectedToPlaylist = { playlistDialogForSelection = true },
                                onMoreClick = { actionSheetItem = it }
                            )
                        }

                        composable<PdRoute.Folders> {
                            FoldersScreen(
                                folders = libState.folders,
                                onOpenSafFolder = {
                                    viewModel.suppressNextAppLockOnce()
                                    safFolderLauncher.launch(null)
                                },
                                onFolderClick = { f -> navController.navigate(PdRoute.FolderDetail(f.path, f.name)) }
                            )
                        }

                        composable<PdRoute.FolderDetail> { entry ->
                            val route = entry.toRoute<PdRoute.FolderDetail>()
                            val folderItems = remember(libState.videos, libState.audios, libState.safItems, route.folderPath) {
                                (libState.videos + libState.audios + libState.safItems)
                                    .filter { it.folderPath == route.folderPath }
                            }
                            FolderDetailScreen(
                                folderName = route.folderName,
                                items = folderItems,
                                imageLoader = imageLoader,
                                onBack = { navController.popBackStack() },
                                onPlay = { item, q -> launchMediaPlayer(item, q) },
                                onMoreClick = { actionSheetItem = it }
                            )
                        }

                        composable<PdRoute.Playlists> {
                            PlaylistsScreen(
                                playlists = playlists,
                                onCreatePlaylist = viewModel::createPlaylist,
                                onRenamePlaylist = viewModel::renamePlaylist,
                                onDeletePlaylist = viewModel::deletePlaylist,
                                onOpenPlaylist = { pl -> navController.navigate(PdRoute.PlaylistDetail(pl.id, pl.name)) }
                            )
                        }

                        composable<PdRoute.PlaylistDetail> { entry ->
                            val route = entry.toRoute<PdRoute.PlaylistDetail>()
                            val items by viewModel.getPlaylistItems(route.playlistId).collectAsStateWithLifecycle(emptyList())
                            PlaylistDetailScreen(
                                playlistName = route.playlistName,
                                items = items,
                                onBack = { navController.popBackStack() },
                                onPlayAll = {
                                    val models = items.map { pItem ->
                                        viewModel.findMediaByUriString(pItem.uri) ?: MediaItemModel(
                                            id = pItem.id,
                                            uri = Uri.parse(pItem.uri),
                                            title = pItem.title,
                                            displayName = pItem.title,
                                            mediaType = if (pItem.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                                            folderName = route.playlistName,
                                            folderPath = "",
                                            absolutePath = null,
                                            durationMs = pItem.durationMs,
                                            sizeBytes = 0L,
                                            dateAddedSec = 0L
                                        )
                                    }
                                    models.firstOrNull()?.let { launchMediaPlayer(it, models) }
                                },
                                onPlayItem = { pItem ->
                                    val found = viewModel.findMediaByUriString(pItem.uri) ?: MediaItemModel(
                                        id = pItem.id,
                                        uri = Uri.parse(pItem.uri),
                                        title = pItem.title,
                                        displayName = pItem.title,
                                        mediaType = if (pItem.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                                        folderName = route.playlistName,
                                        folderPath = "",
                                        absolutePath = null,
                                        durationMs = pItem.durationMs,
                                        sizeBytes = 0L,
                                        dateAddedSec = 0L
                                    )
                                    launchMediaPlayer(found, listOf(found))
                                },
                                onRemoveItem = viewModel::removePlaylistItem
                            )
                        }

                        composable<PdRoute.Favorites> {
                            FavoritesScreen(
                                favorites = favorites,
                                onPlayFavorite = { fav ->
                                    val found = viewModel.findMediaByUriString(fav.uri) ?: MediaItemModel(
                                        id = fav.uri.hashCode().toLong(),
                                        uri = Uri.parse(fav.uri),
                                        title = fav.title,
                                        displayName = fav.title,
                                        mediaType = if (fav.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                                        folderName = "Favorites",
                                        folderPath = "",
                                        absolutePath = null,
                                        durationMs = fav.durationMs,
                                        sizeBytes = fav.sizeBytes,
                                        dateAddedSec = fav.addedAt / 1000L
                                    )
                                    launchMediaPlayer(found, listOf(found))
                                },
                                onRemoveFavorite = { fav ->
                                    viewModel.toggleFavorite(
                                        MediaItemModel(
                                            id = 0,
                                            uri = Uri.parse(fav.uri),
                                            title = fav.title,
                                            displayName = fav.title,
                                            mediaType = if (fav.mediaType == "AUDIO") MediaType.AUDIO else MediaType.VIDEO,
                                            folderName = "",
                                            folderPath = "",
                                            absolutePath = null,
                                            durationMs = fav.durationMs,
                                            sizeBytes = fav.sizeBytes,
                                            dateAddedSec = 0L
                                        )
                                    )
                                }
                            )
                        }

                        composable<PdRoute.Me> {
                            SettingsScreen(
                                preferences = prefs,
                                onUpdatePlayback = viewModel::updatePlaybackPrefs,
                                onUpdateThemeAndToolbar = { theme, hidden, ss, fs, ab, ao, pip ->
                                    viewModel.updateUiAndLibraryPrefs(
                                        themeStyle = theme,
                                        showHiddenFolders = hidden,
                                        toolbarShowScreenshot = ss,
                                        toolbarShowFrameStep = fs,
                                        toolbarShowAbRepeat = ab,
                                        toolbarShowAudioOnly = ao,
                                        toolbarShowPip = pip
                                    )
                                },
                                onUpdateGestures = viewModel::updateGestures,
                                onUpdateSubtitles = viewModel::updateSubtitles,
                                onUpdatePrivacy = { appLock, bio, timeout, lockScreen, pbPin ->
                                    viewModel.updatePrivacyFlags(appLock, bio, timeout, lockScreen, pbPin)
                                },
                                onClearHistory = viewModel::clearHistory,
                                onNavigateEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onNavigateVault = { navController.navigate(PdRoute.PrivateVault) },
                                onNavigateTrash = { navController.navigate(PdRoute.Trash) },
                                onNavigateNetwork = { navController.navigate(PdRoute.NetworkStream) },
                                headerTitle = "Me",
                                showMeHubSection = true,
                                meSummaryText = "${filteredVideos.size} Videos • ${filteredAudios.size} Audio • ${playlists.size} Playlists • ${favorites.size} Favorites",
                                onNavigateVideos = { navController.navigate(PdRoute.Videos) },
                                onNavigateFolders = { navController.navigate(PdRoute.Folders) },
                                onNavigatePlaylists = { navController.navigate(PdRoute.Playlists) },
                                onNavigateFavorites = { navController.navigate(PdRoute.Favorites) },
                                onNavigateFiles = { navController.navigate(PdRoute.Files) },
                                onNavigateStorage = { navController.navigate(PdRoute.StorageManager) },
                                onNavigatePrivacyCenter = { navController.navigate(PdRoute.PrivacyCenter) },
                                onNavigateBackupRestore = { navController.navigate(PdRoute.BackupRestore) },
                                onNavigateActivityLogs = { navController.navigate(PdRoute.ActivityDiagnostics) },
                                rootTestTag = "me_screen",
                                onToggleSceneDetection = { enabled ->
                                    viewModel.updateUiAndLibraryPrefs(sceneDetectionEnabled = enabled)
                                }
                            )
                        }

                        composable<PdRoute.Settings> {
                            SettingsScreen(
                                preferences = prefs,
                                onUpdatePlayback = viewModel::updatePlaybackPrefs,
                                onUpdateThemeAndToolbar = { theme, hidden, ss, fs, ab, ao, pip ->
                                    viewModel.updateUiAndLibraryPrefs(
                                        themeStyle = theme,
                                        showHiddenFolders = hidden,
                                        toolbarShowScreenshot = ss,
                                        toolbarShowFrameStep = fs,
                                        toolbarShowAbRepeat = ab,
                                        toolbarShowAudioOnly = ao,
                                        toolbarShowPip = pip
                                    )
                                },
                                onUpdateGestures = viewModel::updateGestures,
                                onUpdateSubtitles = viewModel::updateSubtitles,
                                onUpdatePrivacy = { appLock, bio, timeout, lockScreen, pbPin ->
                                    viewModel.updatePrivacyFlags(appLock, bio, timeout, lockScreen, pbPin)
                                },
                                onClearHistory = viewModel::clearHistory,
                                onNavigateEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onNavigateVault = { navController.navigate(PdRoute.PrivateVault) },
                                onNavigateTrash = { navController.navigate(PdRoute.Trash) },
                                onNavigateNetwork = { navController.navigate(PdRoute.NetworkStream) },
                                onNavigateFiles = { navController.navigate(PdRoute.Files) },
                                onNavigateStorage = { navController.navigate(PdRoute.StorageManager) },
                                onNavigatePrivacyCenter = { navController.navigate(PdRoute.PrivacyCenter) },
                                onNavigateBackupRestore = { navController.navigate(PdRoute.BackupRestore) },
                                onNavigateActivityLogs = { navController.navigate(PdRoute.ActivityDiagnostics) },
                                showTopBackButton = true,
                                onBackScreen = { navController.popBackStack() },
                                onToggleSceneDetection = { enabled ->
                                    viewModel.updateUiAndLibraryPrefs(sceneDetectionEnabled = enabled)
                                }
                            )
                        }

                        composable<PdRoute.VideoPlayer> {
                            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
                            val activePlayer by viewModel.activePlayerFlow.collectAsStateWithLifecycle()
                            val decoderTelemetry by viewModel.decoderTelemetry.collectAsStateWithLifecycle()
                            VideoPlayerScreen(
                                playbackState = playbackState,
                                player = activePlayer,
                                preferences = prefs,
                                decoderTelemetry = decoderTelemetry,
                                isInPipMode = isInPipMode,
                                onBack = { navController.popBackStack() },
                                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                onSeekTo = { viewModel.playbackController.seekTo(it) },
                                onSeekBy = { viewModel.playbackController.seekBy(it) },
                                onStepFrame = { viewModel.playbackController.stepFrame(it) },
                                onNext = { viewModel.playbackController.playNext() },
                                onPrevious = { viewModel.playbackController.playPrevious() },
                                onSetSpeed = { viewModel.playbackController.setPlaybackSpeed(it) },
                                onSetTempSpeed = { viewModel.playbackController.setTemporarySpeed(it) },
                                onSetRepeat = { viewModel.playbackController.setRepeatMode(it) },
                                onCycleAspectRatio = { viewModel.playbackController.setAspectRatio(it) },
                                onRotate90 = { viewModel.playbackController.rotateVideo90() },
                                onSelectDecoder = { viewModel.playbackController.setDecoderMode(it) },
                                onSelectAudioTrack = { viewModel.playbackController.selectAudioTrack(it) },
                                onSelectSubtitleTrack = { viewModel.playbackController.selectSubtitleTrack(it) },
                                onDisableSubtitles = { viewModel.playbackController.disableSubtitles() },
                                onPickExternalSubtitle = {
                                    viewModel.suppressNextAppLockOnce()
                                    subtitlePickerLauncher.launch(arrayOf("*/*"))
                                },
                                onUpdateSubtitleDelay = { viewModel.playbackController.updateSubtitleDelay(it) },
                                onUpdateSubtitleStyle = viewModel::updateSubtitles,
                                onReapplySubtitleEncoding = { enc ->
                                    playbackState.externalSubtitleUri?.let { subUri ->
                                        viewModel.playbackController.launchAttachExternalSubtitle(subUri, enc)
                                    }
                                },
                                onSetAbA = { viewModel.playbackController.setAbPointA() },
                                onSetAbB = { viewModel.playbackController.setAbPointB() },
                                onClearAb = { viewModel.playbackController.clearAbRepeat() },
                                onStartSleepTimer = { viewModel.playbackController.startSleepTimer(it) },
                                onCancelSleepTimer = { viewModel.playbackController.cancelSleepTimer() },
                                onCaptureScreenshot = viewModel::captureCurrentScreenshot,
                                onToggleAudioOnly = { viewModel.playbackController.toggleAudioOnlyMode() },
                                onOpenAudioPlayer = {
                                    navController.navigate(PdRoute.AudioPlayer) {
                                        popUpTo(PdRoute.VideoPlayer) { inclusive = true }
                                    }
                                },
                                onOpenEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onInspectVideo = viewModel::inspectItem,
                                onSharePosition = { item, pos ->
                                    runCatching {
                                        context.startActivity(Intent.createChooser(viewModel.buildSharePositionIntent(item, pos), "Share Playback Position"))
                                    }.onFailure { err ->
                                        viewModel.showMessage(err.message ?: "Unable to share playback position")
                                    }
                                },
                                onVerifyPin = viewModel::verifyVaultPinDetailed,
                                onRetry = { viewModel.playbackController.retryCurrentMedia() },
                                onSaveCustomSpeedPreset = viewModel::saveCustomSpeedPreset,
                                onRemoveCustomSpeedPreset = viewModel::removeCustomSpeedPreset,
                                onChangeLongPressSpeed = viewModel::updateLongPressSpeedMultiplier,
                                onApplyEditedCues = viewModel::applyGeneratedOrEditedCues,
                                onExportSubtitles = { fmt ->
                                    launchSubtitleTextExport(
                                        fmt,
                                        viewModel.playbackController.exportLoadedSubtitles(fmt)
                                    )
                                },
                                aiSubtitleTabContent = { onCloseSheet ->
                                    AiSubtitleGeneratorContent(
                                        currentItem = playbackState.currentItem,
                                        generationState = aiSubtitleState,
                                        isOnDeviceSpeechSupported = viewModel.isOnDeviceSpeechSupported,
                                        availableStorageMb = viewModel.availableStorageMb,
                                        onStartGeneration = viewModel::startAiSubtitleGeneration,
                                        onCancelGeneration = viewModel::cancelAiSubtitleGeneration,
                                        onRequestLanguagePack = viewModel::requestOfflineSpeechPack,
                                        onApplyCues = viewModel::applyGeneratedOrEditedCues,
                                        onExportSrt = {
                                            val completed = aiSubtitleState as? SubtitleGenerationState.Completed
                                            val text = completed?.let { PdSubtitleConverter.cuesToSrt(it.cues) }
                                            launchSubtitleTextExport("srt", text)
                                        },
                                        onExportVtt = {
                                            val completed = aiSubtitleState as? SubtitleGenerationState.Completed
                                            val text = completed?.let { PdSubtitleConverter.cuesToWebVtt(it.cues) }
                                            launchSubtitleTextExport("vtt", text)
                                        },
                                        onResetError = viewModel::resetAiSubtitleState,
                                        onCloseSheet = onCloseSheet
                                    )
                                },
                                onOpenScenes = {
                                    viewModel.detectScenesForCurrentVideo(forceRescan = false)
                                    showSceneChaptersSheet = true
                                },
                                sceneCountBadge = (sceneState as? SceneDetectionState.Completed)
                                    ?.takeIf { it.mediaUri == playbackState.currentItem?.uri?.toString() }
                                    ?.chapters?.size ?: 0
                            )
                        }

                        composable<PdRoute.AudioPlayer> {
                            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
                            AudioPlayerScreen(
                                playbackState = playbackState,
                                imageLoader = imageLoader,
                                onBack = { navController.popBackStack() },
                                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                onSeekTo = { viewModel.playbackController.seekTo(it) },
                                onNext = { viewModel.playbackController.playNext() },
                                onPrevious = { viewModel.playbackController.playPrevious() },
                                onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
                                onCycleRepeat = { viewModel.playbackController.setRepeatMode(it) },
                                onSetSpeed = { viewModel.playbackController.setPlaybackSpeed(it) },
                                onStartSleepTimer = { viewModel.playbackController.startSleepTimer(it) },
                                onCancelSleepTimer = { viewModel.playbackController.cancelSleepTimer() },
                                onJumpQueue = { viewModel.playbackController.jumpToQueueIndex(it) },
                                onSwitchToVideo = {
                                    viewModel.playbackController.toggleAudioOnlyMode()
                                    navController.navigate(PdRoute.VideoPlayer) {
                                        popUpTo(PdRoute.AudioPlayer) { inclusive = true }
                                    }
                                },
                                onOpenEqualizer = { navController.navigate(PdRoute.Equalizer) },
                                onRetry = { viewModel.playbackController.retryCurrentMedia() }
                            )
                        }

                        composable<PdRoute.Equalizer> {
                            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
                            val decoderTelemetry by viewModel.decoderTelemetry.collectAsStateWithLifecycle()
                            EqualizerScreen(
                                config = prefs.audioFx,
                                capabilities = audioCaps,
                                customProfiles = customEqProfiles,
                                playbackState = playbackState,
                                decoderTelemetry = decoderTelemetry,
                                onBack = { navController.popBackStack() },
                                onConfigChange = viewModel::updateAudioFx,
                                onSaveCustomProfile = viewModel::saveCustomEqProfile,
                                onApplyCustomProfile = viewModel::applyCustomEqProfile,
                                onDeleteCustomProfile = viewModel::deleteCustomEqProfile
                            )
                        }

                        composable<PdRoute.PrivateVault> {
                            PrivateVaultScreen(
                                privacyConfig = prefs.privacy,
                                isVaultUnlocked = isVaultUnlocked,
                                privateItems = privateItems,
                                allLibraryItems = libState.videos + libState.audios,
                                onBack = { navController.popBackStack() },
                                onSetupPin = viewModel::setupVaultPin,
                                onVerifyPin = viewModel::verifyVaultPinDetailed,
                                onResetPinWithRecovery = viewModel::resetVaultPin,
                                onPrepareBiometricCipher = viewModel::prepareBiometricAuthCipher,
                                onBiometricCryptoSuccess = viewModel::onBiometricCryptoSuccess,
                                onLockVault = viewModel::lockVault,
                                onPlayPrivateItem = { item -> launchMediaPlayer(item, privateItems) },
                                onMoveIntoVault = viewModel::moveToVault,
                                onExportFromVault = viewModel::exportFromVault,
                                onDeletePrivateItem = viewModel::deleteVaultItem
                            )
                        }

                        composable<PdRoute.NetworkStream> {
                            NetworkStreamScreen(
                                streamHistory = streamHistory,
                                wifiState = wifiState,
                                sharableMedia = libState.videos + libState.audios,
                                showTopBackBar = false,
                                onBack = { navController.popBackStack() },
                                onPlayUrl = { url, title ->
                                    viewModel.playNetworkStream(url, title)
                                    navController.navigate(PdRoute.VideoPlayer)
                                },
                                onDeleteHistory = viewModel::deleteStreamHistory,
                                onStartWifiServer = viewModel::startWifiTransferServer,
                                onStopWifiServer = viewModel::stopWifiTransferServer
                            )
                        }

                        composable<PdRoute.Trash> {
                            TrashScreen(
                                items = recentlyDeleted,
                                onBack = { navController.popBackStack() },
                                onRestore = viewModel::restoreTrashItem,
                                onDeletePermanently = viewModel::deleteTrashPermanently,
                                onEmptyTrash = viewModel::emptyTrash
                            )
                        }

                        composable<PdRoute.Files> {
                            FilesScreen(
                                files = personalFiles,
                                folders = personalFolders,
                                imageLoader = imageLoader,
                                confirmBeforeSharing = prefs.privacy.confirmBeforeSharingFiles,
                                layoutMode = prefs.viewLayoutMode,
                                onToggleLayout = {
                                    val next = if (prefs.viewLayoutMode == ViewLayoutMode.LIST) ViewLayoutMode.GRID else ViewLayoutMode.LIST
                                    viewModel.updateUiAndLibraryPrefs(viewLayoutMode = next)
                                },
                                onBack = { navController.popBackStack() },
                                onRefresh = viewModel::refreshPersonalFiles,
                                onPickPhotos = {
                                    viewModel.suppressNextAppLockOnce()
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onPickDocuments = {
                                    viewModel.suppressNextAppLockOnce()
                                    documentPickerLauncher.launch(arrayOf("*/*"))
                                },
                                onPickSafFolder = {
                                    viewModel.suppressNextAppLockOnce()
                                    safFolderLauncher.launch(null)
                                },
                                onPlayMedia = { file ->
                                    val playable = file.playableMedia ?: return@FilesScreen
                                    launchMediaPlayer(playable, listOf(playable))
                                },
                                onOpenDocumentExternal = { file ->
                                    runCatching {
                                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(file.uri, file.mimeType.ifBlank { "*/*" })
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(viewIntent, "Open Document"))
                                    }.onFailure {
                                        viewModel.showMessage("No app installed to open ${file.displayName}")
                                    }
                                },
                                onShareFile = { file ->
                                    runCatching {
                                        context.startActivity(Intent.createChooser(viewModel.buildPersonalShareIntent(file), "Share File"))
                                    }.onFailure { err ->
                                        viewModel.showMessage(err.message ?: "Unable to share file")
                                    }
                                },
                                onRenameFile = viewModel::renamePersonalFile,
                                onCopyFile = viewModel::copyPersonalFile,
                                onDeleteFile = viewModel::deletePersonalFile,
                                onToggleFavorite = { file ->
                                    file.playableMedia?.let { viewModel.toggleFavorite(it) }
                                }
                            )
                        }

                        composable<PdRoute.StorageManager> {
                            StorageManagerScreen(
                                breakdown = storageBreakdown,
                                preferences = prefs,
                                onBack = { navController.popBackStack() },
                                onRefresh = viewModel::refreshStorageBreakdown,
                                onClearCaches = viewModel::clearAppCaches,
                                onEmptyTrash = viewModel::emptyTrashAndRefreshStorage,
                                onUpdateCacheLimitMb = { mb -> viewModel.updateManagementPrefs(maxCacheLimitMb = mb) },
                                onUpdateAutoCleanTemp = { enabled -> viewModel.updateManagementPrefs(autoCleanTempCache = enabled) },
                                onNavigateBackups = { navController.navigate(PdRoute.BackupRestore) }
                            )
                        }

                        composable<PdRoute.PrivacyCenter> {
                            val auditItems = remember(prefs, libState.hasMediaPermission) {
                                viewModel.buildPermissionAudit()
                            }
                            PrivacyCenterScreen(
                                preferences = prefs,
                                permissionAudit = auditItems,
                                onBack = { navController.popBackStack() },
                                onRequestMediaPermission = {
                                    viewModel.suppressNextAppLockOnce()
                                    permissionLauncher.launch(requiredMediaPermissions)
                                },
                                onUpdatePrivacyFlags = viewModel::updatePrivacyFlags,
                                onUpdateLogRetentionDays = { days -> viewModel.updateManagementPrefs(activityLogRetentionDays = days) },
                                onNavigateVault = { navController.navigate(PdRoute.PrivateVault) },
                                onNavigateLogs = { navController.navigate(PdRoute.ActivityDiagnostics) }
                            )
                        }

                        composable<PdRoute.BackupRestore> {
                            BackupRestoreScreen(
                                preferences = prefs,
                                records = backupRecords,
                                backupPreview = backupPreviewState,
                                isBusy = backupBusy,
                                isVaultUnlocked = isVaultUnlocked,
                                pendingPickedRestoreUri = pendingPickedRestoreUri,
                                onClearPendingPickedRestoreUri = { pendingPickedRestoreUri = null },
                                onBack = { navController.popBackStack() },
                                onCreateLocalBackup = viewModel::createLocalBackup,
                                onRequestExportSafBackup = { pass ->
                                    pendingBackupPassphrase = pass
                                    viewModel.suppressNextAppLockOnce()
                                    exportBackupSafLauncher.launch("pdplayer_backup.pdbak")
                                },
                                onLaunchPickBackupFile = {
                                    viewModel.suppressNextAppLockOnce()
                                    importBackupSafLauncher.launch(arrayOf("*/*"))
                                },
                                onVerifyRecord = viewModel::verifyBackupRecord,
                                onPreviewUri = viewModel::previewBackupUri,
                                onClearPreview = viewModel::clearBackupPreview,
                                onRestoreUri = viewModel::restoreBackupFromUri,
                                onDeleteRecord = viewModel::deleteBackupRecord,
                                onUpdateSchedule = { enabled, days ->
                                    viewModel.updateManagementPrefs(autoBackupEnabled = enabled, autoBackupFrequencyDays = days)
                                },
                                onOpenVault = { navController.navigate(PdRoute.PrivateVault) },
                                onRequestExportVaultBackup = { pass ->
                                    pendingVaultBackupPassphrase = pass
                                    viewModel.suppressNextAppLockOnce()
                                    exportVaultBackupLauncher.launch("pdplayer_vault.pdvaultbak")
                                },
                                onLaunchRestoreVaultBackup = { pass ->
                                    pendingVaultBackupPassphrase = pass
                                    viewModel.suppressNextAppLockOnce()
                                    importVaultBackupLauncher.launch(arrayOf("*/*"))
                                }
                            )
                        }

                        composable<PdRoute.ActivityDiagnostics> {
                            ActivityDiagnosticsScreen(
                                logs = activityLogs,
                                retentionDays = prefs.management.activityLogRetentionDays,
                                onBack = { navController.popBackStack() },
                                onPruneExpired = viewModel::pruneExpiredActivityLogs,
                                onClearAll = viewModel::clearAllActivityLogs
                            )
                        }
                    }
                }
            }
        }

        // Shared Dialogs & Sheets
        actionSheetItem?.let { item ->
            val isFav = favorites.any { it.uri == item.uri.toString() }
            MediaActionBottomSheet(
                item = item,
                isFavorite = isFav,
                onDismiss = { actionSheetItem = null },
                onPlay = { launchMediaPlayer(item, listOf(item)) },
                onPlayAudioOnly = { launchMediaPlayer(item, listOf(item), audioOnly = true) },
                onToggleFavorite = { viewModel.toggleFavorite(item) },
                onAddToPlaylist = { playlistDialogItem = item },
                onMoveToVault = { viewModel.moveToVault(item) },
                onExtractAudio = { viewModel.extractAudioFromItem(item) },
                onRename = { renameDialogItem = item },
                onCopy = { viewModel.copyItem(item) },
                onShare = {
                    runCatching {
                        context.startActivity(Intent.createChooser(viewModel.buildShareIntent(item), "Share Media"))
                    }.onFailure { err ->
                        viewModel.showMessage(err.message ?: "Unable to share this item")
                    }
                },
                onInspect = { viewModel.inspectItem(item) },
                onDelete = { deleteConfirmItem = item },
                onChangeCategory = { categoryPickerItem = item }
            )
        }

        categoryPickerItem?.let { item ->
            CategoryPickerDialog(
                currentCategory = item.category,
                onSelectCategory = { cat -> viewModel.setMediaCategoryOverride(item, cat) },
                onDismiss = { categoryPickerItem = null }
            )
        }

        playlistDialogItem?.let { item ->
            AddToPlaylistDialog(
                playlists = playlists,
                onSelectPlaylist = { plId -> viewModel.addItemToPlaylist(plId, item) },
                onCreateAndAdd = { name ->
                    viewModel.createPlaylistAndAdd(name, item)
                },
                onDismiss = { playlistDialogItem = null }
            )
        }

        if (playlistDialogForSelection) {
            AddToPlaylistDialog(
                playlists = playlists,
                onSelectPlaylist = { plId -> viewModel.addSelectedToPlaylist(plId) },
                onCreateAndAdd = { name -> viewModel.createPlaylistAndAddSelection(name) },
                onDismiss = { playlistDialogForSelection = false }
            )
        }

        renameDialogItem?.let { item ->
            RenameMediaDialog(
                initialName = item.displayName,
                onConfirm = { newName -> viewModel.renameItem(item, newName) },
                onDismiss = { renameDialogItem = null }
            )
        }

        deleteConfirmItem?.let { item ->
            AlertDialog(
                onDismissRequest = { deleteConfirmItem = null },
                title = { Text("Delete File?") },
                text = { Text("\"${item.displayName}\" will be moved to Recently Deleted (recoverable) if supported, then removed from library.") },
                confirmButton = {
                    TextButton(onClick = { viewModel.deleteItem(item); deleteConfirmItem = null }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deleteConfirmItem = null }) { Text("Cancel") }
                }
            )
        }

        libState.inspectorInfo?.let { info ->
            MediaInspectorDialog(
                info = info,
                onDismiss = viewModel::dismissInspector
            )
        }

        if (showSceneChaptersSheet) {
            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            val activeUri = playbackState.currentItem?.uri?.toString()
            val scopedSceneState = when (val s = sceneState) {
                is SceneDetectionState.Completed -> if (s.mediaUri == activeUri) s else SceneDetectionState.Idle
                is SceneDetectionState.Running -> if (s.mediaUri == activeUri) s else SceneDetectionState.Idle
                else -> s
            }
            SceneChaptersSheet(
                state = scopedSceneState,
                sceneDetectionEnabled = prefs.sceneDetectionEnabled,
                currentPositionMs = playbackState.positionMs,
                onStartScan = { force -> viewModel.detectScenesForCurrentVideo(forceRescan = force) },
                onCancelScan = viewModel::cancelSceneDetection,
                onJumpToTimestamp = { ts -> viewModel.playbackController.seekTo(ts) },
                onDismiss = { showSceneChaptersSheet = false }
            )
        }
    }
}

@Composable
private fun MiniPlayerHost(
    viewModel: PdPlayerViewModel,
    onOpenPlayer: (MediaItemModel, Boolean) -> Unit
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val item = playbackState.currentItem ?: return
    MiniPlayerBar(
        playbackState = playbackState,
        onOpenPlayer = { onOpenPlayer(item, playbackState.audioOnlyMode) },
        onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
        onNext = { viewModel.playbackController.playNext() }
    )
}

@Composable
private fun PdBottomNavBar(
    tabs: List<NavTab>,
    isSelected: (NavTab) -> Boolean,
    onSelect: (NavTab) -> Unit
) {
    val accents = LocalPdAccents.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = isSelected(tab)
                    val pair = when (tab.tag) {
                        "nav_home" -> accents.cyan
                        "nav_audio" -> accents.violet
                        "nav_transfer" -> accents.emerald
                        "nav_me" -> accents.coral
                        else -> accents.cyan
                    }
                    val bg = if (selected) pair.container else MaterialTheme.colorScheme.surface
                    val fg = if (selected) pair.accent else MaterialTheme.colorScheme.onSurfaceVariant

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(bg)
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = pair.accent.copy(alpha = 0.42f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                } else Modifier
                            )
                            .clickable { onSelect(tab) }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag(tab.tag)
                    ) {
                        Icon(tab.icon, contentDescription = tab.label, tint = fg, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            color = fg,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
