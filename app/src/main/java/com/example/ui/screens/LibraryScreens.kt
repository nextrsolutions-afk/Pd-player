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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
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
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.local.db.FavoriteEntity
import com.example.data.local.db.PlaybackHistoryEntity
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.FolderModel
import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PersonalFileItem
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
    onNavigateFavorites: () -> Unit,
    onNavigateFiles: () -> Unit = {},
    pickedPhotos: List<PersonalFileItem> = emptyList()
) {
    val accents = LocalPdAccents.current
    var previewPhoto by remember { mutableStateOf<PersonalFileItem?>(null) }
    val allLocalMediaByUri = remember(videos, audios) {
        HashMap<String, MediaItemModel>(videos.size + audios.size).apply {
            for (v in videos) put(v.uri.toString(), v)
            for (a in audios) put(a.uri.toString(), a)
        }
    }
    val primaryVisualMedia = remember(videos, audios) {
        if (videos.isNotEmpty()) videos else audios
    }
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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 136.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact navigation only. Device media is already scanned; do not show duplicate
        // Open File / Open Folder actions on the Home library.
        item(span = { GridItemSpan(maxLineSpan) }) {
            val primaryPair = PdAccentPair(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceVariant)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                item { QuickActionPill("Videos", Icons.Default.VideoLibrary, primaryPair, onNavigateVideos, "quick_videos") }
                item { QuickActionPill("Images", Icons.Default.Folder, primaryPair, onNavigateFiles, "quick_images") }
                item { QuickActionPill("Music", Icons.Default.MusicNote, primaryPair, onNavigateMusic, "quick_music") }
                item { QuickActionPill("Files", Icons.Default.Folder, primaryPair, onNavigateFiles, "quick_files") }
                item { QuickActionPill("Folders", Icons.Default.Folder, primaryPair, onNavigateFoldersList, "quick_folders") }
                item { QuickActionPill("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, primaryPair, onNavigatePlaylists, "quick_playlists") }
                item { QuickActionPill("Favorites", Icons.Default.Favorite, primaryPair, onNavigateFavorites, "quick_favorites") }
                item { QuickActionPill("Equalizer", Icons.Default.Equalizer, primaryPair, onNavigateEqualizer, "quick_eq") }
                item {
                    QuickActionPill(
                        label = "Trash",
                        icon = Icons.Default.DeleteSweep,
                        accentPair = PdAccentPair(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.surfaceVariant),
                        onClick = onNavigateTrash,
                        tag = "quick_trash"
                    )
                }
            }
        }

                val primaryPair = PdAccentPair(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceVariant)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        QuickActionPill("Files", Icons.Default.Folder, primaryPair, onNavigateFiles, "quick_files")
                    }
                    item {
                        QuickActionPill("Videos", Icons.Default.VideoLibrary, primaryPair, onNavigateVideos, "quick_videos")
                    }
                    item {
                        QuickActionPill("Folders", Icons.Default.Folder, primaryPair, onNavigateFoldersList, "quick_folders")
                    }
                    item {
                        QuickActionPill("Playlists", Icons.AutoMirrored.Filled.PlaylistPlay, primaryPair, onNavigatePlaylists, "quick_playlists")
                    }
                    item {
                        QuickActionPill("Favorites", Icons.Default.Favorite, primaryPair, onNavigateFavorites, "quick_favorites")
                    }
                    item {
                        QuickActionPill("Equalizer", Icons.Default.Equalizer, primaryPair, onNavigateEqualizer, "quick_eq")
                    }
                    item {
                        QuickActionPill(
                            label = "Trash",
                            icon = Icons.Default.DeleteSweep,
                            accentPair = PdAccentPair(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.surfaceVariant),
                            onClick = onNavigateTrash,
                            tag = "quick_trash"
                        )
                    }
                }
            }
        }

        if (!hasPermission && videos.isEmpty() && audios.isEmpty() && pickedPhotos.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PermissionOrEmptyCard(
                    hasPermission = false,
                    title = "No Media Loaded",
                    subtitle = "Grant media access to display your videos and audio here, or open files directly.",
                    onRequestPermission = onRequestPermission,
                    onOpenSingleFile = onOpenFile,
                    onOpenSafFolder = onOpenSafFolder
                )
            }
        }

        // Compact Continue Watching strip when available
        if (unifiedResumeItems.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionHeader(title = "Continue", actionLabel = "Videos", onAction = onNavigateVideos)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(unifiedResumeItems, key = { it.uri }) { entry ->
                            val frac = if (entry.durationMs > 0) {
                                (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            val matchedMedia = allLocalMediaByUri[entry.uri]
                            Card(
                                modifier = Modifier
                                    .width(176.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onResumeHistory(entry) }
                                    .testTag("home_resume_card"),
                                shape = RoundedCornerShape(14.dp),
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
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.68f),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    Icons.Default.PlayArrow,
                                                    contentDescription = "Resume",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp)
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
                                        modifier = Modifier.fillMaxWidth().height(3.dp)
                                    )
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Primary visual media gallery upfront
        if (primaryVisualMedia.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(
                    title = if (videos.isNotEmpty()) "Videos (${videos.size})" else "Audio (${audios.size})",
                    actionLabel = "See All",
                    onAction = if (videos.isNotEmpty()) onNavigateVideos else onNavigateMusic
                )
            }
            items(
                items = primaryVisualMedia,
                key = { "home_${it.uri}" }
            ) { item ->
                HomeMediaGridTile(
                    item = item,
                    imageLoader = imageLoader,
                    onClick = { onPlayMedia(item, primaryVisualMedia) }
                )
            }
        }

        if (pickedPhotos.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(
                    title = "Images (${pickedPhotos.size})",
                    actionLabel = "Files",
                    onAction = onNavigateFiles
                )
            }
            items(
                items = pickedPhotos.take(12),
                key = { "home_photo_${it.uri}" }
            ) { photo ->
                HomePhotoGridTile(
                    photo = photo,
                    imageLoader = imageLoader,
                    onClick = { previewPhoto = photo }
                )
            }
        }

        // Favorites (compact chips below gallery if present)
        if (favorites.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionHeader(title = "Favorites", actionLabel = "All", onAction = onNavigateFavorites)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(favorites.take(10), key = { it.uri }) { fav ->
                            AssistChip(
                                onClick = {
                                    val found = allLocalMediaByUri[fav.uri]
                                    if (found != null) onPlayMedia(found, listOf(found))
                                },
                                label = { Text(fav.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = accents.coral.container.copy(alpha = 0.45f),
                                    labelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Favorite,
                                        contentDescription = null,
                                        tint = accents.coral.accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // Quick Folders below gallery if present
        if (folders.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionHeader(title = "Folders", actionLabel = "All", onAction = onNavigateFoldersList)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(folders.take(10), key = { it.path }) { folder ->
                            Card(
                                modifier = Modifier
                                    .width(148.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onNavigateFolder(folder) },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Folder,
                                        contentDescription = null,
                                        tint = accents.amber.accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(folder.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${folder.videoCount}V • ${folder.audioCount}A",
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
        }
    }

    previewPhoto?.let { photo ->
        Dialog(
            onDismissRequest = { previewPhoto = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { previewPhoto = null }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = photo.uri,
                    imageLoader = imageLoader,
                    contentDescription = photo.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = { previewPhoto = null },
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun HomePhotoGridTile(
    photo: PersonalFileItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = remember(photo.uri, photo.lastModifiedMs) {
                ImageRequest.Builder(context)
                    .data(photo.uri)
                    .memoryCacheKey("photo_${photo.uri}_${photo.lastModifiedMs}")
                    .diskCacheKey("photo_${photo.uri}_${photo.lastModifiedMs}")
                    .allowRgb565(true)
                    .precision(Precision.INEXACT)
                    .size(280)
                    .build()
            },
            imageLoader = imageLoader,
            contentDescription = photo.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Text(
            text = photo.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun HomeMediaGridTile(
    item: MediaItemModel,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("home_media_tile_${item.id}")
    ) {
        MediaThumbnail(
            item = item,
            imageLoader = imageLoader,
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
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
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = accentPair.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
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
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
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
    onMoreClick: (MediaItemModel) -> Unit,
    selectedCategory: MediaCategory = MediaCategory.ALL,
    categoryCounts: Map<MediaCategory, Int> = emptyMap(),
    onSelectCategory: (MediaCategory) -> Unit = {}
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

        if (categoryCounts.size > 1 || selectedCategory != MediaCategory.ALL) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag("video_category_row")
            ) {
                val visibleCategories = MediaCategory.videoFilterTabs.filter { cat ->
                    cat == MediaCategory.ALL || cat == selectedCategory || (categoryCounts[cat] ?: 0) > 0
                }
                items(visibleCategories, key = { it.name }) { cat ->
                    val count = categoryCounts[cat] ?: 0
                    val label = if (count > 0 || cat == MediaCategory.ALL) "${cat.label} ($count)" else cat.label
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("video_category_chip_${cat.name.lowercase()}")
                    )
                }
            }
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
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Audio Equalizer", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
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
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle All")
                }
                FilledTonalButton(
                    onClick = onOpenEqualizer,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Default.Equalizer, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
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
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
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
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(artist, style = MaterialTheme.typography.titleMedium)
                                        Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Play artist", tint = MaterialTheme.colorScheme.primary)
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
