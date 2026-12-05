package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.SubtitleStyleConfig
import com.example.playback.PdMediaCodecSelector
import com.example.playback.SubtitleConverter
import com.example.ui.components.CompactSearchBar
import com.example.ui.theme.LocalPdAccents
import com.example.ui.theme.PdAccentPair

private enum class SettingsCategory(
    val title: String,
    val icon: ImageVector,
    val testTag: String,
    val keywords: String
) {
    PLAYBACK(
        title = "Playback & Decoder",
        icon = Icons.Default.PlayCircle,
        testTag = "settings_category_playback",
        keywords = "decoder hardware software aspect ratio speed resume auto play rotate screen timeout battery low memory"
    ),
    GESTURES(
        title = "Gestures & Kids Lock",
        icon = Icons.Default.TouchApp,
        testTag = "settings_category_gestures",
        keywords = "mx gestures sensitivity swipe brightness volume seek double tap pinch zoom long press kids lock"
    ),
    SUBTITLES(
        title = "Subtitle Engine",
        icon = Icons.Default.Subtitles,
        testTag = "settings_category_subtitles",
        keywords = "subtitles font size outline charset encoding utf-8 auto detect external srt vtt ass"
    ),
    APPEARANCE(
        title = "Theme & Player Toolbar",
        icon = Icons.Default.Palette,
        testTag = "settings_category_appearance",
        keywords = "theme midnight amoled crimson oceanic daylight hidden dot folders toolbar screenshot frame step ab repeat audio pip"
    ),
    PRIVACY(
        title = "Privacy & Storage",
        icon = Icons.Default.Security,
        testTag = "settings_category_privacy",
        keywords = "private vault pin biometric app lock timeout lock screen playback lock security permissions storage cache"
    ),
    NETWORK_DIAGNOSTICS(
        title = "Network, Trash & Diagnostics",
        icon = Icons.Default.Memory,
        testTag = "settings_category_network",
        keywords = "wifi transfer lan network stream trash recently deleted codec mediacodec clear history backup restore activity logs"
    )
}

@Composable
fun SettingsScreen(
    preferences: PlayerPreferences,
    onUpdatePlayback: (
        decoderMode: DecoderMode?,
        defaultSpeed: Float?,
        defaultAspect: AspectRatioMode?,
        autoPlayNext: Boolean?,
        resumePlayback: Boolean?,
        autoRotate: Boolean?,
        keepScreenOn: Boolean?,
        screenTimeoutOverrideSeconds: Int?,
        batterySaverMode: Boolean?,
        lowMemoryMode: Boolean?
    ) -> Unit,
    onUpdateThemeAndToolbar: (
        themeStyle: PlayerThemeStyle?,
        showHiddenFolders: Boolean?,
        tbScreenshot: Boolean?,
        tbFrameStep: Boolean?,
        tbAbRepeat: Boolean?,
        tbAudioOnly: Boolean?,
        tbPip: Boolean?
    ) -> Unit,
    onUpdateGestures: (GestureConfig) -> Unit,
    onUpdateSubtitles: (SubtitleStyleConfig) -> Unit,
    onUpdatePrivacy: (
        appLockEnabled: Boolean?,
        biometricEnabled: Boolean?,
        appLockTimeoutSeconds: Int?,
        lockScreenPrivacyEnabled: Boolean?,
        playbackPinLockEnabled: Boolean?
    ) -> Unit,
    onClearHistory: () -> Unit,
    onNavigateEqualizer: () -> Unit,
    onNavigateVault: () -> Unit,
    onNavigateTrash: () -> Unit,
    onNavigateNetwork: () -> Unit,
    headerTitle: String = "Settings",
    showTopBackButton: Boolean = false,
    onBackScreen: () -> Unit = {},
    showMeHubSection: Boolean = false,
    meSummaryText: String = "",
    onNavigateVideos: () -> Unit = {},
    onNavigateFolders: () -> Unit = {},
    onNavigatePlaylists: () -> Unit = {},
    onNavigateFavorites: () -> Unit = {},
    onNavigateFiles: () -> Unit = {},
    onNavigateStorage: () -> Unit = {},
    onNavigatePrivacyCenter: () -> Unit = {},
    onNavigateBackupRestore: () -> Unit = {},
    onNavigateActivityLogs: () -> Unit = {},
    rootTestTag: String = "settings_screen",
    onToggleSceneDetection: ((Boolean) -> Unit)? = null
) {
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = remember(selectedCategoryName) {
        selectedCategoryName?.let { name -> SettingsCategory.entries.firstOrNull { it.name == name } }
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showCodecDialog by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag(rootTestTag)) {
        val isWideLayout = maxWidth >= 680.dp

        if (isWideLayout) {
            val activeCategory = selectedCategory ?: SettingsCategory.PLAYBACK
            Row(modifier = Modifier.fillMaxSize()) {
                SettingsOverviewList(
                    preferences = preferences,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    selectedCategory = activeCategory,
                    onSelectCategory = { selectedCategoryName = it.name },
                    onNavigateEqualizer = onNavigateEqualizer,
                    headerTitle = headerTitle,
                    showTopBackButton = showTopBackButton,
                    onBackScreen = onBackScreen,
                    showMeHubSection = showMeHubSection,
                    meSummaryText = meSummaryText,
                    onNavigateVideos = onNavigateVideos,
                    onNavigateFolders = onNavigateFolders,
                    onNavigatePlaylists = onNavigatePlaylists,
                    onNavigateFavorites = onNavigateFavorites,
                    onNavigateFiles = onNavigateFiles,
                    onNavigateStorage = onNavigateStorage,
                    onNavigateBackupRestore = onNavigateBackupRestore,
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight()
                )
                VerticalDivider()
                SettingsCategoryDetailPane(
                    category = activeCategory,
                    preferences = preferences,
                    showBackHeader = false,
                    onBack = { selectedCategoryName = null },
                    onUpdatePlayback = onUpdatePlayback,
                    onUpdateThemeAndToolbar = onUpdateThemeAndToolbar,
                    onUpdateGestures = onUpdateGestures,
                    onUpdateSubtitles = onUpdateSubtitles,
                    onUpdatePrivacy = onUpdatePrivacy,
                    onClearHistory = onClearHistory,
                    onNavigateVault = onNavigateVault,
                    onNavigateTrash = onNavigateTrash,
                    onNavigateNetwork = onNavigateNetwork,
                    onNavigateStorage = onNavigateStorage,
                    onNavigatePrivacyCenter = onNavigatePrivacyCenter,
                    onNavigateBackupRestore = onNavigateBackupRestore,
                    onNavigateActivityLogs = onNavigateActivityLogs,
                    onOpenCodecs = { showCodecDialog = true },
                    onToggleSceneDetection = onToggleSceneDetection,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            if (selectedCategory != null) {
                BackHandler { selectedCategoryName = null }
                SettingsCategoryDetailPane(
                    category = selectedCategory,
                    preferences = preferences,
                    showBackHeader = true,
                    onBack = { selectedCategoryName = null },
                    onUpdatePlayback = onUpdatePlayback,
                    onUpdateThemeAndToolbar = onUpdateThemeAndToolbar,
                    onUpdateGestures = onUpdateGestures,
                    onUpdateSubtitles = onUpdateSubtitles,
                    onUpdatePrivacy = onUpdatePrivacy,
                    onClearHistory = onClearHistory,
                    onNavigateVault = onNavigateVault,
                    onNavigateTrash = onNavigateTrash,
                    onNavigateNetwork = onNavigateNetwork,
                    onNavigateStorage = onNavigateStorage,
                    onNavigatePrivacyCenter = onNavigatePrivacyCenter,
                    onNavigateBackupRestore = onNavigateBackupRestore,
                    onNavigateActivityLogs = onNavigateActivityLogs,
                    onOpenCodecs = { showCodecDialog = true },
                    onToggleSceneDetection = onToggleSceneDetection,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                SettingsOverviewList(
                    preferences = preferences,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    selectedCategory = null,
                    onSelectCategory = { selectedCategoryName = it.name },
                    onNavigateEqualizer = onNavigateEqualizer,
                    headerTitle = headerTitle,
                    showTopBackButton = showTopBackButton,
                    onBackScreen = onBackScreen,
                    showMeHubSection = showMeHubSection,
                    meSummaryText = meSummaryText,
                    onNavigateVideos = onNavigateVideos,
                    onNavigateFolders = onNavigateFolders,
                    onNavigatePlaylists = onNavigatePlaylists,
                    onNavigateFavorites = onNavigateFavorites,
                    onNavigateFiles = onNavigateFiles,
                    onNavigateStorage = onNavigateStorage,
                    onNavigateBackupRestore = onNavigateBackupRestore,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showCodecDialog) {
        val codecs = remember { PdMediaCodecSelector.getSupportedHardwareDecodersSummary() }
        AlertDialog(
            onDismissRequest = { showCodecDialog = false },
            title = { Text("Device Video Decoders (${codecs.size})") },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(codecs) { line ->
                        Text(line, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCodecDialog = false }) { Text("Close") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsOverviewList(
    preferences: PlayerPreferences,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    selectedCategory: SettingsCategory?,
    onSelectCategory: (SettingsCategory) -> Unit,
    onNavigateEqualizer: () -> Unit,
    headerTitle: String = "Settings",
    showTopBackButton: Boolean = false,
    onBackScreen: () -> Unit = {},
    showMeHubSection: Boolean = false,
    meSummaryText: String = "",
    onNavigateVideos: () -> Unit = {},
    onNavigateFolders: () -> Unit = {},
    onNavigatePlaylists: () -> Unit = {},
    onNavigateFavorites: () -> Unit = {},
    onNavigateFiles: () -> Unit = {},
    onNavigateStorage: () -> Unit = {},
    onNavigateBackupRestore: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val accents = LocalPdAccents.current
    fun accentForCategory(cat: SettingsCategory): PdAccentPair = when (cat) {
        SettingsCategory.PLAYBACK -> accents.cyan
        SettingsCategory.GESTURES -> accents.violet
        SettingsCategory.SUBTITLES -> accents.amber
        SettingsCategory.APPEARANCE -> accents.coral
        SettingsCategory.PRIVACY -> accents.sky
        SettingsCategory.NETWORK_DIAGNOSTICS -> accents.emerald
    }

    val q = searchQuery.trim().lowercase()
    val playerGroup = listOf(
        SettingsCategory.PLAYBACK,
        SettingsCategory.GESTURES,
        SettingsCategory.SUBTITLES,
        SettingsCategory.APPEARANCE
    ).filter { q.isEmpty() || it.title.lowercase().contains(q) || it.keywords.contains(q) }

    val showEq = q.isEmpty() || "equalizer audio fx bass boost balance virtualizer".contains(q)

    val privacyNetworkGroup = listOf(
        SettingsCategory.PRIVACY,
        SettingsCategory.NETWORK_DIAGNOSTICS
    ).filter { q.isEmpty() || it.title.lowercase().contains(q) || it.keywords.contains(q) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (showTopBackButton) {
                    IconButton(onClick = onBackScreen, modifier = Modifier.testTag("settings_screen_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
            }
            Spacer(Modifier.height(6.dp))
            CompactSearchBar(
                query = searchQuery,
                onQueryChange = onSearchChange,
                placeholder = "Search settings...",
                testTag = "settings_search_input",
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (showMeHubSection && q.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                listOf(accents.cyan.accent.copy(alpha = 0.55f), accents.coral.accent.copy(alpha = 0.55f))
                            ),
                            shape = RoundedCornerShape(18.dp)
                        ),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(accents.cyan.accent, accents.violet.accent, accents.coral.accent)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                            Column {
                                Text("My Library & Preferences", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (meSummaryText.isNotEmpty()) {
                                    Text(
                                        text = meSummaryText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MeColoredChip("Files", Icons.Default.FolderOpen, accents.sky, onNavigateFiles, "me_files_chip")
                            MeColoredChip("Videos", Icons.Default.VideoLibrary, accents.cyan, onNavigateVideos, "me_videos_chip")
                            MeColoredChip("Folders", Icons.Default.Folder, accents.amber, onNavigateFolders, "me_folders_chip")
                            MeColoredChip("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, accents.emerald, onNavigatePlaylists, "me_playlists_chip")
                            MeColoredChip("Favorites", Icons.Default.Favorite, accents.coral, onNavigateFavorites, "me_favorites_chip")
                            MeColoredChip("Storage", Icons.Default.SdStorage, accents.violet, onNavigateStorage, "me_storage_chip")
                            MeColoredChip("Backup", Icons.Default.Backup, accents.emerald, onNavigateBackupRestore, "me_backup_chip")
                        }
                    }
                }
            }
        }

        if (playerGroup.isNotEmpty() || showEq) {
            item {
                SettingsGroupHeader("Player & Experience")
            }
            items(playerGroup, key = { it.name }) { cat ->
                SettingsCategoryRowCard(
                    title = cat.title,
                    summary = categorySummary(cat, preferences),
                    icon = cat.icon,
                    accentPair = accentForCategory(cat),
                    selected = selectedCategory == cat,
                    testTag = cat.testTag,
                    onClick = { onSelectCategory(cat) }
                )
            }
            if (showEq) {
                item {
                    SettingsCategoryRowCard(
                        title = "Audio Enhancement & Equalizer",
                        summary = "Preset: ${preferences.audioFx.presetName} • Boost ${preferences.audioFx.volumeBoostPercent}%",
                        icon = Icons.Default.Equalizer,
                        accentPair = accents.emerald,
                        selected = false,
                        testTag = "settings_category_audio",
                        onClick = onNavigateEqualizer
                    )
                }
            }
        }

        if (privacyNetworkGroup.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                SettingsGroupHeader("Privacy, Storage & Network")
            }
            items(privacyNetworkGroup, key = { it.name }) { cat ->
                SettingsCategoryRowCard(
                    title = cat.title,
                    summary = categorySummary(cat, preferences),
                    icon = cat.icon,
                    accentPair = accentForCategory(cat),
                    selected = selectedCategory == cat,
                    testTag = cat.testTag,
                    onClick = { onSelectCategory(cat) }
                )
            }
        }
    }
}

@Composable
private fun MeColoredChip(
    label: String,
    icon: ImageVector,
    accentPair: PdAccentPair,
    onClick: () -> Unit,
    tag: String
) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, fontWeight = FontWeight.Medium) },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = accentPair.container.copy(alpha = 0.78f),
            labelColor = MaterialTheme.colorScheme.onSurface
        ),
        border = AssistChipDefaults.assistChipBorder(
            enabled = true,
            borderColor = accentPair.accent.copy(alpha = 0.4f)
        ),
        leadingIcon = {
            Icon(icon, contentDescription = null, tint = accentPair.accent, modifier = Modifier.size(16.dp))
        },
        modifier = Modifier.testTag(tag)
    )
}

private fun categorySummary(cat: SettingsCategory, prefs: PlayerPreferences): String = when (cat) {
    SettingsCategory.PLAYBACK -> "${prefs.decoderMode.label} • ${prefs.defaultAspectRatio.label} • ${"%.2f".format(prefs.defaultPlaybackSpeed)}x"
    SettingsCategory.GESTURES -> "Sensitivity ${"%.1f".format(prefs.gestures.gestureSensitivity)}x • Seek ${prefs.gestures.doubleTapSeekSeconds}s"
    SettingsCategory.SUBTITLES -> "${prefs.subtitles.fontSizeSp.toInt()}sp • ${prefs.subtitles.encodingCharset}"
    SettingsCategory.APPEARANCE -> "${prefs.themeStyle.label} theme • Toolbar & folders"
    SettingsCategory.PRIVACY -> {
        val lockState = if (prefs.privacy.appLockEnabled && prefs.privacy.hasPinConfigured) "App Lock On" else "App Lock Off"
        val pinState = if (prefs.privacy.hasPinConfigured) "PIN Ready" else "No PIN"
        "$lockState • $pinState • Private Media"
    }
    SettingsCategory.NETWORK_DIAGNOSTICS -> "LAN HTTP Transfer • Trash • Codecs • History"
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .semantics { heading() }
    )
}

@Composable
private fun SettingsCategoryRowCard(
    title: String,
    summary: String,
    icon: ImageVector,
    accentPair: PdAccentPair,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        accentPair.container.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = accentPair.accent.copy(alpha = if (selected) 0.65f else 0.22f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentPair.container)
                    .border(1.dp, accentPair.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentPair.accent
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = accentPair.accent.copy(alpha = 0.8f)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCategoryDetailPane(
    category: SettingsCategory,
    preferences: PlayerPreferences,
    showBackHeader: Boolean,
    onBack: () -> Unit,
    onUpdatePlayback: (
        decoderMode: DecoderMode?,
        defaultSpeed: Float?,
        defaultAspect: AspectRatioMode?,
        autoPlayNext: Boolean?,
        resumePlayback: Boolean?,
        autoRotate: Boolean?,
        keepScreenOn: Boolean?,
        screenTimeoutOverrideSeconds: Int?,
        batterySaverMode: Boolean?,
        lowMemoryMode: Boolean?
    ) -> Unit,
    onUpdateThemeAndToolbar: (
        themeStyle: PlayerThemeStyle?,
        showHiddenFolders: Boolean?,
        tbScreenshot: Boolean?,
        tbFrameStep: Boolean?,
        tbAbRepeat: Boolean?,
        tbAudioOnly: Boolean?,
        tbPip: Boolean?
    ) -> Unit,
    onUpdateGestures: (GestureConfig) -> Unit,
    onUpdateSubtitles: (SubtitleStyleConfig) -> Unit,
    onUpdatePrivacy: (
        appLockEnabled: Boolean?,
        biometricEnabled: Boolean?,
        appLockTimeoutSeconds: Int?,
        lockScreenPrivacyEnabled: Boolean?,
        playbackPinLockEnabled: Boolean?
    ) -> Unit,
    onClearHistory: () -> Unit,
    onNavigateVault: () -> Unit,
    onNavigateTrash: () -> Unit,
    onNavigateNetwork: () -> Unit,
    onNavigateStorage: () -> Unit = {},
    onNavigatePrivacyCenter: () -> Unit = {},
    onNavigateBackupRestore: () -> Unit = {},
    onNavigateActivityLogs: () -> Unit = {},
    onOpenCodecs: () -> Unit,
    onToggleSceneDetection: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.testTag("settings_detail_${category.name.lowercase()}")) {
        if (showBackHeader) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_detail_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Settings")
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!showBackHeader) {
                item {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                }
            }

            when (category) {
                SettingsCategory.PLAYBACK -> {
                    item {
                        SettingsCard(title = "Decoder & Display", icon = Icons.Default.PlayCircle) {
                            Text("Default Decoder", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DecoderMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = preferences.decoderMode == mode,
                                        onClick = { onUpdatePlayback(mode, null, null, null, null, null, null, null, null, null) },
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Default Aspect Ratio", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AspectRatioMode.entries.forEach { ratio ->
                                    FilterChip(
                                        selected = preferences.defaultAspectRatio == ratio,
                                        onClick = { onUpdatePlayback(null, null, ratio, null, null, null, null, null, null, null) },
                                        label = { Text(ratio.label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Default Speed: ${"%.2f".format(preferences.defaultPlaybackSpeed)}x", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = preferences.defaultPlaybackSpeed,
                                onValueChange = { onUpdatePlayback(null, it, null, null, null, null, null, null, null, null) },
                                valueRange = 0.25f..3.0f
                            )
                            SettingToggle("Resume Playback Position", preferences.resumePlayback) {
                                onUpdatePlayback(null, null, null, null, it, null, null, null, null, null)
                            }
                            SettingToggle("Auto-Play Next Video", preferences.autoPlayNext) {
                                onUpdatePlayback(null, null, null, it, null, null, null, null, null, null)
                            }
                            SettingToggle("Auto-Rotate Video Screen", preferences.autoRotateEnabled) {
                                onUpdatePlayback(null, null, null, null, null, it, null, null, null, null)
                            }
                            SettingToggle("Keep Screen On During Playback", preferences.keepScreenOn) {
                                onUpdatePlayback(null, null, null, null, null, null, it, null, null, null)
                            }
                            Text(
                                text = "Paused Screen Timeout",
                                style = MaterialTheme.typography.labelLarge
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    0 to "Follow System",
                                    30 to "30s",
                                    60 to "1m",
                                    120 to "2m",
                                    300 to "5m"
                                ).forEach { (sec, lbl) ->
                                    FilterChip(
                                        selected = preferences.screenTimeoutOverrideSeconds == sec,
                                        enabled = preferences.keepScreenOn,
                                        onClick = { onUpdatePlayback(null, null, null, null, null, null, null, sec, null, null) },
                                        label = { Text(lbl) },
                                        modifier = Modifier.testTag("settings_screen_timeout_chip_$sec")
                                    )
                                }
                            }
                            SettingToggle("Battery-Conscious Mode", preferences.batterySaverMode) {
                                onUpdatePlayback(null, null, null, null, null, null, null, null, it, null)
                            }
                            SettingToggle("Low-Memory Buffer Mode", preferences.lowMemoryMode) {
                                onUpdatePlayback(null, null, null, null, null, null, null, null, null, it)
                            }
                            if (onToggleSceneDetection != null) {
                                SettingToggle("Auto Scene Detection (Thumbnails & Timeline)", preferences.sceneDetectionEnabled) {
                                    onToggleSceneDetection(it)
                                }
                            }
                        }
                    }
                }

                SettingsCategory.GESTURES -> {
                    item {
                        val g = preferences.gestures
                        SettingsCard(title = "MX-Style Gestures", icon = Icons.Default.TouchApp) {
                            Text("Gesture Sensitivity: ${"%.1f".format(g.gestureSensitivity)}x", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = g.gestureSensitivity,
                                onValueChange = { onUpdateGestures(g.copy(gestureSensitivity = it)) },
                                valueRange = 0.5f..2.0f
                            )
                            Text("Double-Tap Seek: ${g.doubleTapSeekSeconds}s", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = g.doubleTapSeekSeconds.toFloat(),
                                onValueChange = { onUpdateGestures(g.copy(doubleTapSeekSeconds = it.toInt())) },
                                valueRange = 5f..30f
                            )
                            SettingToggle("Left Swipe Brightness", g.swipeBrightnessEnabled) {
                                onUpdateGestures(g.copy(swipeBrightnessEnabled = it))
                            }
                            SettingToggle("Right Swipe Volume", g.swipeVolumeEnabled) {
                                onUpdateGestures(g.copy(swipeVolumeEnabled = it))
                            }
                            SettingToggle("Horizontal Swipe Seek", g.horizontalSeekEnabled) {
                                onUpdateGestures(g.copy(horizontalSeekEnabled = it))
                            }
                            SettingToggle("Double-Tap Rewind / Forward", g.doubleTapSeekEnabled) {
                                onUpdateGestures(g.copy(doubleTapSeekEnabled = it))
                            }
                            SettingToggle("Double-Tap Center Play / Pause", g.doubleTapPlayPauseEnabled) {
                                onUpdateGestures(g.copy(doubleTapPlayPauseEnabled = it))
                            }
                            SettingToggle("Pinch to Zoom & Pan", g.pinchToZoomEnabled) {
                                onUpdateGestures(g.copy(pinchToZoomEnabled = it))
                            }
                            SettingToggle("Long-Press Fast Speed (${g.longPressSpeedMultiplier}x)", g.longPressSpeedEnabled) {
                                onUpdateGestures(g.copy(longPressSpeedEnabled = it))
                            }
                            if (g.longPressSpeedEnabled) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(1.5f, 2.0f, 2.5f, 3.0f).forEach { mult ->
                                        FilterChip(
                                            selected = g.longPressSpeedMultiplier == mult,
                                            onClick = { onUpdateGestures(g.copy(longPressSpeedMultiplier = mult)) },
                                            label = { Text("${mult}x") },
                                            modifier = Modifier.testTag("settings_long_press_speed_chip_${mult}")
                                        )
                                    }
                                }
                            }
                            SettingToggle("Subtitle Vertical Drag", g.subtitleSwipeEnabled) {
                                onUpdateGestures(g.copy(subtitleSwipeEnabled = it))
                            }
                            SettingToggle("Kids Lock Mode (Playful Ripples & 4-Corner Unlock)", g.kidsLockEnabled) {
                                onUpdateGestures(g.copy(kidsLockEnabled = it))
                            }
                        }
                    }
                }

                SettingsCategory.SUBTITLES -> {
                    item {
                        val s = preferences.subtitles
                        SettingsCard(title = "Subtitle Engine", icon = Icons.Default.Subtitles) {
                            Text("Default Font Size: ${s.fontSizeSp.toInt()} sp", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = s.fontSizeSp,
                                onValueChange = { onUpdateSubtitles(s.copy(fontSizeSp = it)) },
                                valueRange = 12f..34f
                            )
                            SettingToggle("Auto-Detect Matching External Subtitles", s.autoDetectExternalSubtitles) {
                                onUpdateSubtitles(s.copy(autoDetectExternalSubtitles = it))
                            }
                            SettingToggle("Edge Outline Shadow", s.edgeOutlineEnabled) {
                                onUpdateSubtitles(s.copy(edgeOutlineEnabled = it))
                            }
                            Text("Default Subtitle Encoding", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SubtitleConverter.SUPPORTED_ENCODINGS.forEach { enc ->
                                    FilterChip(
                                        selected = s.encodingCharset == enc,
                                        onClick = { onUpdateSubtitles(s.copy(encodingCharset = enc)) },
                                        label = { Text(enc) }
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsCategory.APPEARANCE -> {
                    item {
                        SettingsCard(title = "Theme & Player Toolbar", icon = Icons.Default.Palette) {
                            Text("App Theme", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PlayerThemeStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = preferences.themeStyle == style,
                                        onClick = { onUpdateThemeAndToolbar(style, null, null, null, null, null, null) },
                                        label = { Text(style.label) }
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                            SettingToggle("Show Hidden Folders (dot folders)", preferences.showHiddenFolders) {
                                onUpdateThemeAndToolbar(null, it, null, null, null, null, null)
                            }
                            SettingToggle("Toolbar: Screenshot Button", preferences.toolbarShowScreenshot) {
                                onUpdateThemeAndToolbar(null, null, it, null, null, null, null)
                            }
                            SettingToggle("Toolbar: Frame-by-Frame Step", preferences.toolbarShowFrameStep) {
                                onUpdateThemeAndToolbar(null, null, null, it, null, null, null)
                            }
                            SettingToggle("Toolbar: A-B Repeat Loop", preferences.toolbarShowAbRepeat) {
                                onUpdateThemeAndToolbar(null, null, null, null, it, null, null)
                            }
                            SettingToggle("Toolbar: Audio-Only Mode", preferences.toolbarShowAudioOnly) {
                                onUpdateThemeAndToolbar(null, null, null, null, null, it, null)
                            }
                            SettingToggle("Toolbar: Picture-in-Picture", preferences.toolbarShowPip) {
                                onUpdateThemeAndToolbar(null, null, null, null, null, null, it)
                            }
                        }
                    }
                }

                SettingsCategory.PRIVACY -> {
                    item {
                        val p = preferences.privacy
                        SettingsCard(title = "Private Storage & App Lock", icon = Icons.Default.Lock) {
                            ListItem(
                                headlineContent = { Text("Manage Private Vault & PIN") },
                                supportingContent = {
                                    Text(if (p.hasPinConfigured) "PIN configured (AES-256-GCM encrypted)" else "Tap to set up PIN")
                                },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateVault).testTag("settings_vault_row")
                            )
                            ListItem(
                                headlineContent = { Text("Privacy & Permissions Center") },
                                supportingContent = { Text("Audit runtime permissions, share prompts & retention") },
                                leadingContent = { Icon(Icons.Default.Security, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigatePrivacyCenter).testTag("settings_privacy_center_row")
                            )
                            ListItem(
                                headlineContent = { Text("Storage Manager & Cache Limits") },
                                supportingContent = { Text("Inspect device space, caches, trash & vault usage") },
                                leadingContent = { Icon(Icons.Default.SdStorage, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateStorage).testTag("settings_storage_row")
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            SettingToggle("Require PIN on App Launch / Resume", p.appLockEnabled && p.hasPinConfigured) { enabled ->
                                if (!p.hasPinConfigured) onNavigateVault()
                                else onUpdatePrivacy(enabled, null, null, null, null)
                            }
                            SettingToggle("Biometric Unlock", p.biometricEnabled) {
                                onUpdatePrivacy(null, it, null, null, null)
                            }
                            SettingToggle("Lock-Screen Privacy (Hide Sensitive Previews)", p.lockScreenPrivacyEnabled) {
                                onUpdatePrivacy(null, null, null, it, null)
                            }
                            SettingToggle("PIN-Protected Playback Unlock", p.playbackPinLockEnabled && p.hasPinConfigured) { enabled ->
                                if (!p.hasPinConfigured) onNavigateVault()
                                else onUpdatePrivacy(null, null, null, null, enabled)
                            }
                            Text("App Lock Timeout", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "Immediate", 30 to "30s", 60 to "1m", 300 to "5m").forEach { (sec, lbl) ->
                                    FilterChip(
                                        selected = p.appLockTimeoutSeconds == sec,
                                        onClick = { onUpdatePrivacy(null, null, sec, null, null) },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsCategory.NETWORK_DIAGNOSTICS -> {
                    item {
                        SettingsCard(title = "Network, Trash & Diagnostics", icon = Icons.Default.Memory) {
                            ListItem(
                                headlineContent = { Text("Backup & Restore (.pdbak)") },
                                supportingContent = { Text("Encrypted app archive, verify checksums & restore") },
                                leadingContent = { Icon(Icons.Default.Backup, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateBackupRestore).testTag("settings_backup_row")
                            )
                            ListItem(
                                headlineContent = { Text("Activity & Diagnostics Log") },
                                supportingContent = { Text("View file, backup & cleanup records") },
                                leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateActivityLogs).testTag("settings_activity_logs_row")
                            )
                            ListItem(
                                headlineContent = { Text("Network Streams & Wi-Fi Transfer") },
                                supportingContent = { Text("Stream HLS/DASH/RTSP or share over LAN") },
                                leadingContent = { Icon(Icons.Default.Wifi, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateNetwork).testTag("settings_network_row")
                            )
                            ListItem(
                                headlineContent = { Text("Recently Deleted (Trash Recovery)") },
                                supportingContent = { Text("Restore or permanently remove deleted items") },
                                leadingContent = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onNavigateTrash).testTag("settings_trash_row")
                            )
                            ListItem(
                                headlineContent = { Text("Hardware & Software MediaCodec List") },
                                supportingContent = { Text("Inspect device video decoder capabilities") },
                                trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                                modifier = Modifier.clickable(onClick = onOpenCodecs).testTag("settings_codecs_row")
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            TextButton(onClick = onClearHistory, modifier = Modifier.testTag("settings_clear_history_btn")) {
                                Text("Clear Recent Playback History", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    val accents = LocalPdAccents.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accents.cyan.container),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accents.cyan.accent, modifier = Modifier.size(18.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun SettingToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
