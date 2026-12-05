package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.example.R
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FolderModel
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.ViewLayoutMode
import com.example.ui.components.CompactSearchBar
import com.example.ui.components.FormatUtils
import com.example.ui.components.MediaGridCard
import com.example.ui.components.MediaListItemRow
import com.example.ui.components.MediaThumbnail
import com.example.ui.components.PermissionOrEmptyCard
import com.example.ui.components.SortAndViewBar
import com.example.ui.theme.LocalPdAccents
import com.example.ui.theme.PdAccentPair

@Composable
fun HomeScreen(
    videos: List<MediaItemModel>,
    audios: List<MediaItemModel>,
    folders: List<FolderModel>,
    continueWatching: List<PlaybackHistoryEntity>,
    recentHistory: List<PlaybackHistoryEntity>,
    favorites: List<FavoriteEntity>,
    hasPermission: Boolean,
    imageLoader: ImageLoader,
    onRequestPermission: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenSafFolder: () -> Unit,
    onPlayMedia: (MediaItemModel, List<MediaItemModel>) -> Unit,
    onResumeHistory: (PlaybackHistoryEntity) -> Unit,
    onNavigateVideos: () -> Unit,
    onNavigateMusic: () -> Unit,
    onNavigateFolder: (FolderModel) -> Unit,
    onNavigateFoldersList: () -> Unit = {},
    onNavigatePlaylists: () -> Unit = {},
    onNavigateNetwork: () -> Unit,
    onNavigateEqualizer: () -> Unit,
    onNavigateTrash: () -> Unit,
    onNavigateFavorites: () -> Unit
) {
    val accents = LocalPdAccents.current
    val allLocalMedia = remember(videos, audios) { videos + audios }
    val unifiedResumeItems = remember(continueWatching, recentHistory) {
        val seen = HashSet<String>()
        val merged = ArrayList<PlaybackHistoryEntity>(8)
        for (entry in continueWatching) {
            if (seen.add(entry.uri)) merged.add(entry)
        }
        for (entry in recentHistory) {
            if (merged.size >= 8) break
            if (seen.add(entry.uri)) merged.add(entry)
        }
        merged
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("home_screen"),
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(184.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(
                        width = 1.25.dp,
                        brush = Brush.linearGradient(
                            listOf(accents.cyan.accent.copy(alpha = 0.7f), accents.violet.accent.copy(alpha = 0.6f), accents.coral.accent.copy(alpha = 0.6f))
                        ),
                        shape = RoundedCornerShape(24.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_hero_cinema_1796376694232),
                    contentDescription = "PD Player Showcase",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFF070B14).copy(alpha = 0.88f),
                                    Color(0xFF1A1033).copy(alpha = 0.62f),
                                    Color.Black.copy(alpha = 0.35f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Surface(
                            color = accents.cyan.accent.copy(alpha = 0.18f),
                            shape = CircleShape,
                            modifier = Modifier.border(1.dp, accents.cyan.accent.copy(alpha = 0.5f), CircleShape)
                        ) {
                            Text(
                                text = "PD PLAYER",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accents.cyan.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Offline Cinema & Studio Audio",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HeroStatChip("${videos.size} Videos", accents.cyan.accent)
                            HeroStatChip("${audios.size} Tracks", accents.violet.accent)
                            HeroStatChip("${folders.size} Folders", accents.amber.accent)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenFile,
                            modifier = Modifier.testTag("home_open_file_button")
                        ) {
                            Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open File")
                        }
                        FilledTonalButton(
                            onClick = onOpenSafFolder,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = accents.violet.container.copy(alpha = 0.9f),
                                contentColor = accents.violet.accent
                            ),
                            modifier = Modifier.testTag("home_open_folder_button")
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Folder")
                        }
                    }
                }
            }
        }

        // Quick Tools Strip (multi-color category pills; Private Vault stays discreetly under Privacy Settings)
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    QuickActionPill("Videos", Icons.Default.VideoLibrary, accents.cyan, onNavigateVideos, "quick_videos")
                }
                item {
                    QuickActionPill("Folders", Icons.Default.Folder, accents.amber, onNavigateFoldersList, "quick_folders")
                }
                item {
                    QuickActionPill("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, accents.emerald, onNavigatePlaylists, "quick_playlists")
                }
                item {
                    QuickActionPill("Favorites", Icons.Default.Favorite, accents.coral, onNavigateFavorites, "quick_favorites")
                }
                item {
                    QuickActionPill("Equalizer", Icons.Default.Equalizer, accents.violet, onNavigateEqualizer, "quick_eq")
                }
                item {
                    QuickActionPill(
                        label = "Trash",
                        icon = Icons.Default.DeleteSweep,
                        accentPair = PdAccentPair(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer),
                        onClick = onNavigateTrash,
                        tag = "quick_trash"
                    )
                }
            }
        }

        if (!hasPermission && videos.isEmpty() && audios.isEmpty()) {
            item {
                PermissionOrEmptyCard(
                    hasPermission = false,
                    title = "Discover Local Media",
                    subtitle = "Grant media access to index local videos & music automatically, or open files directly via Storage Access Framework.",
                    onRequestPermission = onRequestPermission,
                    onOpenSingleFile = onOpenFile,
                    onOpenSafFolder = onOpenSafFolder
                )
            }
        }

        // Unified Context-Aware Continue Watching & Resume Widget
        if (unifiedResumeItems.isNotEmpty()) {
            item {
                SectionHeader(title = "Continue Watching & Resume", actionLabel = "Videos", onAction = onNavigateVideos)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(unifiedResumeItems, key = { it.uri }) { entry ->
                        val frac = if (entry.durationMs > 0) {
                            (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val matchedMedia = remember(entry.uri, allLocalMedia) {
                            allLocalMedia.firstOrNull { it.uri.toString() == entry.uri }
                        }
                        Card(
                            modifier = Modifier
                                .width(220.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, accents.cyan.accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                                .clickable { onResumeHistory(entry) }
                                .testTag("home_resume_card"),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                ) {
                                    if (matchedMedia != null) {
                                        MediaThumbnail(
                                            item = matchedMedia,
                                            imageLoader = imageLoader,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (entry.mediaType == "AUDIO") Icons.Default.MusicNote else Icons.Default.History,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.PlayArrow,
                                                contentDescription = "Resume",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Text(
                                                text = FormatUtils.formatDuration(entry.positionMs),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = accents.cyan.accent,
                                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.fillMaxWidth().height(4.dp)
                                )
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val timeSummary = if (entry.durationMs > entry.positionMs && entry.durationMs > 0L) {
                                        "${FormatUtils.formatDuration(entry.durationMs - entry.positionMs)} left"
                                    } else {
                                        "${entry.mediaType} • ${FormatUtils.formatDuration(entry.positionMs)}"
                                    }
                                    Text(
                                        text = timeSummary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recently Added Videos
        if (videos.isNotEmpty()) {
            item {
                SectionHeader(title = "Recently Added Videos", actionLabel = "See All", onAction = onNavigateVideos)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(videos.take(10), key = { it.id }) { video ->
                        Card(
                            modifier = Modifier
                                .width(172.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                .clickable { onPlayMedia(video, videos) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column {
                                MediaThumbnail(
                                    item = video,
                                    imageLoader = imageLoader,
                                    modifier = Modifier.fillMaxWidth().height(104.dp)
                                )
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = video.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = FormatUtils.formatSize(video.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Favorite Media
        if (favorites.isNotEmpty()) {
            item {
                SectionHeader(title = "Favorites", actionLabel = "All", onAction = onNavigateFavorites)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(favorites.take(10), key = { it.uri }) { fav ->
                        AssistChip(
                            onClick = {
                                val found = (videos + audios).firstOrNull { it.uri.toString() == fav.uri }
                                if (found != null) onPlayMedia(found, listOf(found))
                            },
                            label = { Text(fav.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = accents.coral.container.copy(alpha = 0.55f),
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = accents.coral.accent.copy(alpha = 0.35f)
                            ),
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Favorite,
                                    contentDescription = null,
                                    tint = accents.coral.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
        }

        // Quick Folders
        if (folders.isNotEmpty()) {
            item {
                SectionHeader(title = "Quick Access Folders")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(folders.take(10), key = { it.path }) { folder ->
                        Card(
                            modifier = Modifier
                                .width(156.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, accents.amber.accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                                .clickable { onNavigateFolder(folder) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(accents.amber.container),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = accents.amber.accent, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(folder.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${folder.videoCount}V • ${folder.audioCount}A",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.amber.accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatChip(
    label: String,
    accent: Color
) {
    Surface(
        color = Color.Black.copy(alpha = 0.45f),
        shape = CircleShape,
        modifier = Modifier.border(0.75.dp, accent.copy(alpha = 0.45f), CircleShape)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    accentPair: PdAccentPair,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, accentPair.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        color = accentPair.container.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentPair.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accentPair.accent, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun VideosScreen(
    videos: List<MediaItemModel>,
    duplicateGroups: List<DuplicateGroup>,
    searchQuery: String,
    selectedUris: Set<String>,
    preferences: PlayerPreferences,
    hasPermission: Boolean,
    isScanning: Boolean,
    imageLoader: ImageLoader,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSortChange: (SortField, SortOrder) -> Unit,
    onLayoutToggle: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenSafFolder: () -> Unit,
    onPlayVideo: (MediaItemModel) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onMoveSelectedToVault: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    onMoreClick: (MediaItemModel) -> Unit
) {
    var showDuplicatesDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().testTag("videos_screen")) {
        // Compact Search & Action Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactSearchBar(
                query = searchQuery,
                onQueryChange = onSearchChange,
                placeholder = "Search videos...",
                testTag = "video_search_input",
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("refresh_videos_button")) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh media library")
            }
            if (duplicateGroups.isNotEmpty()) {
                IconButton(onClick = { showDuplicatesDialog = true }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Find duplicate media", tint = MaterialTheme.colorScheme.secondary)
                }
            }
        }

        if (isScanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (selectedUris.isNotEmpty()) {
            SelectionActionBar(
                count = selectedUris.size,
                onSelectAll = onSelectAll,
                onClear = onClearSelection,
                onAddToPlaylist = onAddSelectedToPlaylist,
                onMoveToVault = onMoveSelectedToVault
            )
        } else {
            SortAndViewBar(
                totalCount = videos.size,
                sortField = preferences.sortField,
                sortOrder = preferences.sortOrder,
                layoutMode = preferences.viewLayoutMode,
                onSortChange = onSortChange,
                onLayoutToggle = onLayoutToggle
            )
        }

        if (videos.isEmpty()) {
            PermissionOrEmptyCard(
                hasPermission = hasPermission,
                title = "No Videos Found",
                subtitle = "Grant media access or open a video file or folder via Storage Access Framework.",
                onRequestPermission = onRequestPermission,
                onOpenSingleFile = onOpenFile,
                onOpenSafFolder = onOpenSafFolder
            )
        } else if (preferences.viewLayoutMode == ViewLayoutMode.LIST) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(videos, key = { it.uri.toString() }) { item ->
                    val uriStr = item.uri.toString()
                    MediaListItemRow(
                        item = item,
                        imageLoader = imageLoader,
                        isSelected = uriStr in selectedUris,
                        isSelectionMode = selectedUris.isNotEmpty(),
                        onClick = {
                            if (selectedUris.isNotEmpty()) onToggleSelect(uriStr) else onPlayVideo(item)
                        },
                        onLongClick = { onToggleSelect(uriStr) },
                        onMoreClick = { onMoreClick(item) }
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 164.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(videos, key = { it.uri.toString() }) { item ->
                    val uriStr = item.uri.toString()
                    MediaGridCard(
                        item = item,
                        imageLoader = imageLoader,
                        isSelected = uriStr in selectedUris,
                        onClick = {
                            if (selectedUris.isNotEmpty()) onToggleSelect(uriStr) else onPlayVideo(item)
                        },
                        onLongClick = { onToggleSelect(uriStr) },
                        onMoreClick = { onMoreClick(item) }
                    )
                }
            }
        }
    }

    if (showDuplicatesDialog) {
        AlertDialog(
            onDismissRequest = { showDuplicatesDialog = false },
            title = { Text("Potential Duplicates (${duplicateGroups.size} groups)") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(duplicateGroups) { group ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${group.items.size} copies • ${FormatUtils.formatSize(group.sizeBytes)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                group.items.forEach { dup ->
                                    Text(
                                        text = "• ${dup.displayName} (${dup.folderName})",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDuplicatesDialog = false }) { Text("Done") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    audios: List<MediaItemModel>,
    searchQuery: String,
    selectedUris: Set<String>,
    preferences: PlayerPreferences,
    hasPermission: Boolean,
    imageLoader: ImageLoader,
    onSearchChange: (String) -> Unit,
    onSortChange: (SortField, SortOrder) -> Unit,
    onLayoutToggle: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenSafFolder: () -> Unit,
    onPlayAudio: (MediaItemModel, List<MediaItemModel>) -> Unit,
    onShuffleAll: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onMoveSelectedToVault: () -> Unit,
    onAddSelectedToPlaylist: () -> Unit,
    onMoreClick: (MediaItemModel) -> Unit
) {
    val accents = LocalPdAccents.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Tracks", "Artists", "Albums")

    Column(modifier = Modifier.fillMaxSize().testTag("music_screen")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompactSearchBar(
                query = searchQuery,
                onQueryChange = onSearchChange,
                placeholder = "Search audio, artists, albums...",
                testTag = "music_search_input",
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onOpenEqualizer, modifier = Modifier.testTag("music_eq_button")) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accents.violet.container)
                        .border(1.dp, accents.violet.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Audio Equalizer", tint = accents.violet.accent, modifier = Modifier.size(19.dp))
                }
            }
        }

        if (selectedUris.isNotEmpty()) {
            SelectionActionBar(
                count = selectedUris.size,
                onSelectAll = onSelectAll,
                onClear = onClearSelection,
                onAddToPlaylist = onAddSelectedToPlaylist,
                onMoveToVault = onMoveSelectedToVault
            )
        } else if (audios.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onShuffleAll,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = accents.cyan.container,
                        contentColor = accents.cyan.accent
                    )
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle All")
                }
                FilledTonalButton(
                    onClick = onOpenEqualizer,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = accents.violet.container,
                        contentColor = accents.violet.accent
                    )
                ) {
                    Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("EQ & Audio FX")
                }
            }
        }

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) }
                )
            }
        }

        if (audios.isEmpty()) {
            PermissionOrEmptyCard(
                hasPermission = hasPermission,
                title = "No Audio Tracks Found",
                subtitle = "Grant audio access to browse MP3, FLAC, AAC, WAV, OGG, M4A, and Opus tracks, or open audio files directly.",
                onRequestPermission = onRequestPermission,
                onOpenSingleFile = onOpenFile,
                onOpenSafFolder = onOpenSafFolder
            )
        } else {
            when (selectedTab) {
                0 -> {
                    SortAndViewBar(
                        totalCount = audios.size,
                        sortField = preferences.sortField,
                        sortOrder = preferences.sortOrder,
                        layoutMode = preferences.viewLayoutMode,
                        onSortChange = onSortChange,
                        onLayoutToggle = onLayoutToggle
                    )
                    if (preferences.viewLayoutMode == ViewLayoutMode.LIST) {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(audios, key = { it.uri.toString() }) { item ->
                                val uriStr = item.uri.toString()
                                MediaListItemRow(
                                    item = item,
                                    imageLoader = imageLoader,
                                    isSelected = uriStr in selectedUris,
                                    isSelectionMode = selectedUris.isNotEmpty(),
                                    onClick = {
                                        if (selectedUris.isNotEmpty()) onToggleSelect(uriStr) else onPlayAudio(item, audios)
                                    },
                                    onLongClick = { onToggleSelect(uriStr) },
                                    onMoreClick = { onMoreClick(item) }
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 164.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(audios, key = { it.uri.toString() }) { item ->
                                val uriStr = item.uri.toString()
                                MediaGridCard(
                                    item = item,
                                    imageLoader = imageLoader,
                                    isSelected = uriStr in selectedUris,
                                    onClick = {
                                        if (selectedUris.isNotEmpty()) onToggleSelect(uriStr) else onPlayAudio(item, audios)
                                    },
                                    onLongClick = { onToggleSelect(uriStr) },
                                    onMoreClick = { onMoreClick(item) }
                                )
                            }
                        }
                    }
                }
                1 -> {
                    val grouped = remember(audios) {
                        audios.groupBy { it.artist?.takeIf { a -> a.isNotBlank() } ?: "Unknown Artist" }
                            .entries.sortedBy { it.key }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 100.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(grouped, key = { it.key }) { (artist, tracks) ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(1.dp, accents.violet.accent.copy(alpha = 0.24f), RoundedCornerShape(16.dp))
                                    .clickable {
                                        tracks.firstOrNull()?.let { onPlayAudio(it, tracks) }
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(accents.violet.container),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = accents.violet.accent)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(artist, style = MaterialTheme.typography.titleMedium)
                                        Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = accents.violet.accent)
                                    }
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Play artist", tint = accents.violet.accent)
                                }
                            }
                        }
                    }
                }
                2 -> {
                    val grouped = remember(audios) {
                        audios.groupBy { it.album?.takeIf { a -> a.isNotBlank() } ?: "Singles & Unknown" }
                            .entries.sortedBy { it.key }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 100.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(grouped, key = { it.key }) { (album, tracks) ->
                            val firstTrack = tracks.firstOrNull()
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    firstTrack?.let { onPlayAudio(it, tracks) }
                                },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (firstTrack != null) {
                                        MediaThumbnail(
                                            item = firstTrack,
                                            imageLoader = imageLoader,
                                            modifier = Modifier.size(48.dp)
                                        )
                                    } else {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
                                            contentDescription = album,
                                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(album, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Play album")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionBar(
    count: Int,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onMoveToVault: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClear) { Icon(Icons.Default.Close, contentDescription = "Clear selection") }
            Text("$count selected", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onSelectAll) { Icon(Icons.Default.SelectAll, contentDescription = "Select all") }
            IconButton(onClick = onAddToPlaylist) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to playlist") }
            IconButton(onClick = onMoveToVault) { Icon(Icons.Default.Lock, contentDescription = "Move to vault") }
        }
    }
}
