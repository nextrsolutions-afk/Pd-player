package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFramePercent
import coil.size.Precision
import android.content.ContentUris
import android.net.Uri
import com.example.PdPlayerApplication
import com.example.R
import com.example.data.local.db.PlaylistWithCount
import com.example.domain.model.MediaCategory
import com.example.domain.model.MediaInspectorInfo
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.ViewLayoutMode
import com.example.playback.PlaybackUiState
import com.example.ui.theme.LocalPdAccents
import java.util.Locale

object FormatUtils {
    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSec = ms / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}

@Composable
fun rememberVideoImageLoader(): ImageLoader {
    val context = LocalContext.current
    val appLoader = (context.applicationContext as? PdPlayerApplication)?.container?.imageLoader
    return appLoader ?: remember(context) {
        ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(false)
            .build()
    }
}

@Composable
fun CompactSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val accents = LocalPdAccents.current
    Surface(
        modifier = modifier
            .height(40.dp)
            .border(
                width = 1.dp,
                color = accents.cyan.accent.copy(alpha = 0.25f),
                shape = RoundedCornerShape(20.dp)
            ),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = accents.cyan.accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(testTag)
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MediaThumbnail(
    item: MediaItemModel,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (item.mediaType == MediaType.VIDEO && !item.isPrivate && !item.isNetworkStream) {
            AsyncImage(
                model = remember(item.uri, item.dateAddedSec) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .memoryCacheKey("thumb_${item.uri}_${item.dateAddedSec}")
                        .diskCacheKey("thumb_${item.uri}_${item.dateAddedSec}")
                        .allowRgb565(true)
                        .precision(Precision.INEXACT)
                        .videoFramePercent(0.05)
                        .size(280)
                        .build()
                },
                imageLoader = imageLoader,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (item.mediaType == MediaType.AUDIO) {
            val albumArtUri = remember(item.albumId) {
                item.albumId?.let {
                    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), it)
                }
            }
            if (albumArtUri != null && !item.isPrivate) {
                AsyncImage(
                    model = remember(albumArtUri) {
                        ImageRequest.Builder(context)
                            .data(albumArtUri)
                            .memoryCacheKey("album_${item.albumId}")
                            .diskCacheKey("album_${item.albumId}")
                            .allowRgb565(true)
                            .precision(Precision.INEXACT)
                            .size(240)
                            .build()
                    },
                    imageLoader = imageLoader,
                    placeholder = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
                    error = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Icon(
                imageVector = if (item.isPrivate) Icons.Default.Lock else Icons.Default.VideoFile,
                contentDescription = item.title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        }

        if (item.resolutionLabel.isNotBlank()) {
            val resAccent = LocalPdAccents.current.emerald.accent
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .border(0.75.dp, resAccent.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            ) {
                Text(
                    text = item.resolutionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = resAccent,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }

        if (item.durationMs > 0L) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
            ) {
                Text(
                    text = FormatUtils.formatDuration(item.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaListItemRow(
    item: MediaItemModel,
    imageLoader: ImageLoader,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accents = LocalPdAccents.current
    val typeAccent = if (item.mediaType == MediaType.AUDIO) accents.violet.accent else accents.cyan.accent
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) typeAccent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("media_row_${item.id}"),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaThumbnail(
                item = item,
                imageLoader = imageLoader,
                modifier = Modifier
                    .width(96.dp)
                    .height(62.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                val meta = buildString {
                    if (item.mediaType == MediaType.AUDIO && !item.artist.isNullOrBlank()) {
                        append(item.artist)
                        append(" • ")
                    }
                    append(FormatUtils.formatSize(item.sizeBytes))
                    append(" • ")
                    append(item.folderName)
                    if (item.mediaType == MediaType.VIDEO && !item.isPrivate && item.category != MediaCategory.OTHER_VIDEOS) {
                        append(" • ")
                        append(item.category.label)
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isSelectionMode) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(8.dp)
                )
            } else {
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("media_more_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Media options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaGridCard(
    item: MediaItemModel,
    imageLoader: ImageLoader,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
            MediaThumbnail(
                item = item,
                imageLoader = imageLoader,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = FormatUtils.formatSize(item.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onMoreClick, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Options")
                }
            }
        }
    }
}

@Composable
fun SortAndViewBar(
    totalCount: Int,
    sortField: SortField,
    sortOrder: SortOrder,
    layoutMode: ViewLayoutMode,
    onSortChange: (SortField, SortOrder) -> Unit,
    onLayoutToggle: () -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$totalCount items",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(
                    onClick = { showSortMenu = true },
                    modifier = Modifier.testTag("sort_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${sortField.name.lowercase().replaceFirstChar { it.uppercase() }} (${if (sortOrder == SortOrder.ASC) "↑" else "↓"})")
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    SortField.entries.forEach { field ->
                        DropdownMenuItem(
                            text = { Text(field.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            onClick = {
                                val nextOrder = if (field == sortField && sortOrder == SortOrder.DESC) SortOrder.ASC else SortOrder.DESC
                                onSortChange(field, nextOrder)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
            IconButton(
                onClick = onLayoutToggle,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("layout_toggle_button")
            ) {
                Icon(
                    imageVector = if (layoutMode == ViewLayoutMode.LIST) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                    contentDescription = "Toggle grid or list view"
                )
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val item = playbackState.currentItem ?: return
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val accents = LocalPdAccents.current
    val isAudio = playbackState.audioOnlyMode || item.mediaType == MediaType.AUDIO
    val barAccent = if (isAudio) accents.violet.accent else accents.cyan.accent

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, barAccent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenPlayer)
            .testTag("mini_player_bar"),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 6.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(accents.cyan.accent, accents.violet.accent)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isAudio) {
                            Icons.Default.MusicNote
                        } else Icons.Default.VideoFile,
                        contentDescription = null,
                        tint = Color.White
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${FormatUtils.formatDuration(playbackState.positionMs)} / ${FormatUtils.formatDuration(playbackState.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = barAccent
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("mini_play_pause")
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        tint = barAccent
                    )
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("mini_next")
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next")
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = barAccent,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            )
        }
    }
}

@Composable
fun PermissionOrEmptyCard(
    hasPermission: Boolean,
    title: String,
    subtitle: String,
    onRequestPermission: () -> Unit,
    onOpenSingleFile: () -> Unit,
    onOpenSafFolder: () -> Unit
) {
    val accents = LocalPdAccents.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(listOf(accents.cyan.accent.copy(alpha = 0.4f), accents.violet.accent.copy(alpha = 0.4f))),
                shape = RoundedCornerShape(20.dp)
            ),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(accents.cyan.container, accents.violet.container)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = accents.cyan.accent,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            if (!hasPermission) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth().testTag("grant_permission_button")
                ) {
                    Text("Grant Media Access")
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenSingleFile,
                    modifier = Modifier.weight(1f).testTag("pick_file_button")
                ) {
                    Text("Open File")
                }
                OutlinedButton(
                    onClick = onOpenSafFolder,
                    modifier = Modifier.weight(1f).testTag("pick_folder_button")
                ) {
                    Text("Pick Folder")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaActionBottomSheet(
    item: MediaItemModel,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onPlayAudioOnly: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onMoveToVault: () -> Unit,
    onExtractAudio: () -> Unit,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onInspect: () -> Unit,
    onDelete: () -> Unit,
    onChangeCategory: (() -> Unit)? = null
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Play Now") },
                leadingContent = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                modifier = Modifier.clickable { onPlay(); onDismiss() }
            )
            if (item.mediaType == MediaType.VIDEO) {
                ListItem(
                    headlineContent = { Text("Play as Audio Only (Background)") },
                    leadingContent = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                    modifier = Modifier.clickable { onPlayAudioOnly(); onDismiss() }
                )
                ListItem(
                    headlineContent = { Text("Extract Audio Track (.m4a)") },
                    leadingContent = { Icon(Icons.Default.AudioFile, contentDescription = null) },
                    modifier = Modifier.clickable { onExtractAudio(); onDismiss() }
                )
                if (!item.isPrivate && !item.isNetworkStream && onChangeCategory != null) {
                    ListItem(
                        headlineContent = { Text("Category: ${item.category.label}") },
                        supportingContent = { Text("Tap to change or reset auto-detection") },
                        leadingContent = { Icon(Icons.Default.Category, contentDescription = null) },
                        modifier = Modifier.clickable { onChangeCategory(); onDismiss() }
                    )
                }
            }
            ListItem(
                headlineContent = { Text(if (isFavorite) "Remove from Favorites" else "Add to Favorites") },
                leadingContent = {
                    Icon(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                    )
                },
                modifier = Modifier.clickable { onToggleFavorite(); onDismiss() }
            )
            ListItem(
                headlineContent = { Text("Add to Playlist") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                modifier = Modifier.clickable { onAddToPlaylist(); onDismiss() }
            )
            if (!item.isPrivate && !item.isNetworkStream) {
                ListItem(
                    headlineContent = { Text("Move to Private Vault (Encrypt)") },
                    leadingContent = { Icon(Icons.Default.Lock, contentDescription = null) },
                    modifier = Modifier.clickable { onMoveToVault(); onDismiss() }
                )
                ListItem(
                    headlineContent = { Text("Rename") },
                    leadingContent = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                    modifier = Modifier.clickable { onRename(); onDismiss() }
                )
                ListItem(
                    headlineContent = { Text("Copy to PD Player Folder") },
                    leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable { onCopy(); onDismiss() }
                )
                ListItem(
                    headlineContent = { Text("Share") },
                    leadingContent = { Icon(Icons.Default.Share, contentDescription = null) },
                    modifier = Modifier.clickable { onShare(); onDismiss() }
                )
            }
            ListItem(
                headlineContent = { Text("Media Details & Codec Inspector") },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                modifier = Modifier.clickable { onInspect(); onDismiss() }
            )
            ListItem(
                headlineContent = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingContent = {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                modifier = Modifier.clickable { onDelete(); onDismiss() }
            )
        }
    }
}

@Composable
fun MediaInspectorDialog(
    info: MediaInspectorInfo,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Media Inspector") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InspectorRow("Title", info.title)
                InspectorRow("Container", info.containerFormat)
                InspectorRow("MIME Type", info.mimeType.ifBlank { "N/A" })
                InspectorRow("File Size", FormatUtils.formatSize(info.fileSizeBytes))
                InspectorRow("Duration", FormatUtils.formatDuration(info.durationMs))
                InspectorRow("Resolution", info.resolution)
                InspectorRow("Frame Rate", info.frameRate)
                InspectorRow("Video Codec", info.videoCodec)
                InspectorRow("Video Bitrate", info.videoBitrate)
                InspectorRow("Audio Codec", info.audioCodec)
                InspectorRow("Audio Channels", info.audioChannels)
                InspectorRow("Sample Rate", info.audioSampleRate)
                InspectorRow("Audio Bitrate", info.audioBitrate)
                InspectorRow(
                    "Active Decoder",
                    buildString {
                        append(info.activeDecoderName)
                        info.isHardwareAccelerated?.let { hw ->
                            append(if (hw) " (HW)" else " (SW)")
                        }
                    }
                )
                InspectorRow("Location", info.pathOrUri)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun InspectorRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AddToPlaylistDialog(
    playlists: List<PlaylistWithCount>,
    onSelectPlaylist: (Long) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                playlists.forEach { pl ->
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        supportingContent = { Text("${pl.itemCount} items") },
                        modifier = Modifier.clickable {
                            onSelectPlaylist(pl.id)
                            onDismiss()
                        }
                    )
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New Playlist Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newName.isNotBlank()) {
                        onCreateAndAdd(newName.trim())
                        onDismiss()
                    }
                },
                enabled = newName.isNotBlank()
            ) {
                Text("Create & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun RenameMediaDialog(
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename File") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Filename") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(text); onDismiss() }, enabled = text.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CategoryPickerDialog(
    currentCategory: MediaCategory,
    onSelectCategory: (MediaCategory?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set Video Category") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ListItem(
                    headlineContent = { Text("Auto-Detect (Recommended)") },
                    supportingContent = { Text("Classify automatically from folder, filename & duration") },
                    modifier = Modifier.clickable { onSelectCategory(null); onDismiss() }
                )
                HorizontalDivider()
                MediaCategory.assignableVideoCategories.forEach { cat ->
                    ListItem(
                        headlineContent = { Text(cat.label) },
                        trailingContent = {
                            if (currentCategory == cat) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        modifier = Modifier.clickable { onSelectCategory(cat); onDismiss() }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
