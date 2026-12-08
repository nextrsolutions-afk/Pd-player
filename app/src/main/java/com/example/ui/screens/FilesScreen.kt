package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFramePercent
import coil.size.Precision
import com.example.domain.model.PersonalFileCategory
import com.example.domain.model.PersonalFileItem
import com.example.domain.model.PersonalFolderEntry
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.ViewLayoutMode
import com.example.ui.components.CompactSearchBar
import com.example.ui.components.FormatUtils
import com.example.ui.theme.LocalPdAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    files: List<PersonalFileItem>,
    folders: List<PersonalFolderEntry>,
    imageLoader: ImageLoader,
    confirmBeforeSharing: Boolean,
    layoutMode: ViewLayoutMode,
    onToggleLayout: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onPickPhotos: () -> Unit,
    onPickDocuments: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPlayMedia: (PersonalFileItem) -> Unit,
    onOpenDocumentExternal: (PersonalFileItem) -> Unit,
    onShareFile: (PersonalFileItem) -> Unit,
    onRenameFile: (PersonalFileItem, String) -> Unit,
    onCopyFile: (PersonalFileItem) -> Unit,
    onDeleteFile: (PersonalFileItem) -> Unit,
    onRemoveBookmark: (PersonalFileItem) -> Unit = {},
    onToggleFavorite: (PersonalFileItem) -> Unit
) {
    val accents = LocalPdAccents.current
    var selectedCategoryName by rememberSaveable { mutableStateOf(PersonalFileCategory.ALL.name) }
    val selectedCategory = remember(selectedCategoryName) {
        runCatching { PersonalFileCategory.valueOf(selectedCategoryName) }.getOrDefault(PersonalFileCategory.ALL)
    }
    var selectedFolderPath by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortFieldName by rememberSaveable { mutableStateOf(SortField.DATE.name) }
    var sortOrderName by rememberSaveable { mutableStateOf(SortOrder.DESC.name) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    var actionFile by remember { mutableStateOf<PersonalFileItem?>(null) }
    var inspectFile by remember { mutableStateOf<PersonalFileItem?>(null) }
    var previewPhoto by remember { mutableStateOf<PersonalFileItem?>(null) }
    var renameTarget by remember { mutableStateOf<PersonalFileItem?>(null) }
    var shareConfirmTarget by remember { mutableStateOf<PersonalFileItem?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<PersonalFileItem?>(null) }

    val sortField = runCatching { SortField.valueOf(sortFieldName) }.getOrDefault(SortField.DATE)
    val sortOrder = runCatching { SortOrder.valueOf(sortOrderName) }.getOrDefault(SortOrder.DESC)

    val filteredFiles = remember(files, selectedCategory, selectedFolderPath, searchQuery, sortField, sortOrder) {
        val recentCutoff = System.currentTimeMillis() - 14L * 24L * 60L * 60L * 1000L
        val base = files.filter { item ->
            val folderOk = selectedFolderPath == null || item.folderPath == selectedFolderPath
            val catOk = when (selectedCategory) {
                PersonalFileCategory.ALL, PersonalFileCategory.FOLDERS -> true
                PersonalFileCategory.DOWNLOADS -> item.origin == com.example.domain.model.FileOrigin.DOWNLOADS
                PersonalFileCategory.RECENT -> item.lastModifiedMs >= recentCutoff || item.lastModifiedMs == 0L
                PersonalFileCategory.FAVORITES -> item.isFavorite
                else -> item.category == selectedCategory
            }
            val q = searchQuery.trim().lowercase()
            val searchOk = q.isEmpty() ||
                item.displayName.lowercase().contains(q) ||
                item.folderName.lowercase().contains(q) ||
                item.mimeType.lowercase().contains(q)
            folderOk && catOk && searchOk
        }
        val cmp: Comparator<PersonalFileItem> = when (sortField) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
            SortField.DATE -> compareBy { it.lastModifiedMs }
            SortField.SIZE -> compareBy { it.sizeBytes }
            SortField.DURATION -> compareBy { it.durationMs }
        }
        if (sortOrder == SortOrder.ASC) base.sortedWith(cmp) else base.sortedWith(cmp.reversed())
    }

    fun requestShare(item: PersonalFileItem) {
        if (confirmBeforeSharing) {
            shareConfirmTarget = item
        } else {
            onShareFile(item)
        }
    }

    fun openPrimary(item: PersonalFileItem) {
        when {
            item.playableMedia != null -> onPlayMedia(item)
            item.category == PersonalFileCategory.PHOTOS -> previewPhoto = item
            else -> onOpenDocumentExternal(item)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("files_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Personal Files", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (selectedFolderPath != null) "Folder filter active" else "${filteredFiles.size} item(s) • Local & SAF",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("files_refresh_button")) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Files")
                    }
                    IconButton(onClick = onToggleLayout, modifier = Modifier.testTag("files_layout_toggle")) {
                        Icon(
                            if (layoutMode == ViewLayoutMode.GRID) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                            contentDescription = "Toggle Layout"
                        )
                    }
                    Box {
                        IconButton(onClick = { sortMenuOpen = true }, modifier = Modifier.testTag("files_sort_button")) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            listOf(SortField.DATE to "Date", SortField.NAME to "Name", SortField.SIZE to "Size").forEach { (field, lbl) ->
                                DropdownMenuItem(
                                    text = { Text("Sort by $lbl") },
                                    onClick = {
                                        if (sortField == field) {
                                            sortOrderName = if (sortOrder == SortOrder.DESC) SortOrder.ASC.name else SortOrder.DESC.name
                                        } else {
                                            sortFieldName = field.name
                                            sortOrderName = if (field == SortField.NAME) SortOrder.ASC.name else SortOrder.DESC.name
                                        }
                                        sortMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        modifier = Modifier.testTag("files_screen")
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            CompactSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search files, photos, docs...",
                testTag = "files_search_input",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    AssistChip(
                        onClick = onPickPhotos,
                        label = { Text("Pick Photos") },
                        leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("files_pick_photos_btn")
                    )
                }
                item {
                    AssistChip(
                        onClick = onPickDocuments,
                        label = { Text("Pick Docs") },
                        leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("files_pick_docs_btn")
                    )
                }
                item {
                    AssistChip(
                        onClick = onPickSafFolder,
                        label = { Text("Add Folder") },
                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("files_pick_folder_btn")
                    )
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(PersonalFileCategory.entries) { category ->
                    FilterChip(
                        selected = selectedCategory == category && selectedFolderPath == null,
                        onClick = {
                            selectedCategoryName = category.name
                            selectedFolderPath = null
                        },
                        label = { Text(category.label) },
                        modifier = Modifier.testTag("files_cat_${category.name.lowercase()}")
                    )
                }
            }

            if (selectedFolderPath != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Showing folder items",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = { selectedFolderPath = null }) {
                        Text("Clear Folder Filter")
                    }
                }
            }

            if (selectedCategory == PersonalFileCategory.FOLDERS && selectedFolderPath == null) {
                if (folders.isEmpty()) {
                    EmptyPersonalFilesPlaceholder(
                        title = "No Folders Indexed Yet",
                        subtitle = "Grant media access or tap Add Folder above to browse local directories.",
                        onPickSafFolder = onPickSafFolder
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(folders, key = { it.path }) { folder ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedFolderPath = folder.path
                                        selectedCategoryName = PersonalFileCategory.ALL.name
                                    },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                ListItem(
                                    headlineContent = { Text(folder.name, fontWeight = FontWeight.Medium) },
                                    supportingContent = {
                                        Text("${folder.fileCount} files • ${FormatUtils.formatSize(folder.totalSizeBytes)}")
                                    },
                                    leadingContent = {
                                        Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                )
                            }
                        }
                    }
                }
            } else if (filteredFiles.isEmpty()) {
                EmptyPersonalFilesPlaceholder(
                    title = "No Files in ${selectedCategory.label}",
                    subtitle = "Use Pick Photos, Pick Docs, or Add Folder above using Android zero-permission scoped pickers.",
                    onPickSafFolder = onPickSafFolder
                )
            } else if (layoutMode == ViewLayoutMode.GRID) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(152.dp),
                    contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredFiles, key = { it.uri.toString() }) { item ->
                        PersonalFileGridCard(
                            item = item,
                            imageLoader = imageLoader,
                            onClick = { openPrimary(item) },
                            onMore = { actionFile = item }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredFiles, key = { it.uri.toString() }) { item ->
                        PersonalFileListRow(
                            item = item,
                            imageLoader = imageLoader,
                            onClick = { openPrimary(item) },
                            onMore = { actionFile = item }
                        )
                    }
                }
            }
        }
    }

    actionFile?.let { file ->
        ModalBottomSheet(onDismissRequest = { actionFile = null }) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("File Details & Metadata") },
                    leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                    modifier = Modifier.clickable {
                        inspectFile = file
                        actionFile = null
                    }
                )
                if (file.playableMedia != null) {
                    ListItem(
                        headlineContent = { Text(if (file.isFavorite) "Remove from Favorites" else "Add to Favorites") },
                        leadingContent = {
                            Icon(if (file.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = null)
                        },
                        modifier = Modifier.clickable {
                            onToggleFavorite(file)
                            actionFile = null
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Copy to App Collection") },
                    leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    modifier = Modifier.clickable {
                        onCopyFile(file)
                        actionFile = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Rename") },
                    leadingContent = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                    modifier = Modifier.clickable {
                        renameTarget = file
                        actionFile = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Share") },
                    leadingContent = { Icon(Icons.Default.Share, contentDescription = null) },
                    modifier = Modifier.clickable {
                        requestShare(file)
                        actionFile = null
                    }
                )
                if (file.origin == com.example.domain.model.FileOrigin.SAF_DOCUMENT ||
                    file.origin == com.example.domain.model.FileOrigin.PHOTO_PICKER
                ) {
                    ListItem(
                        headlineContent = { Text("Remove Bookmark") },
                        supportingContent = { Text("Removes shortcut from Personal Files without deleting source") },
                        leadingContent = { Icon(Icons.Default.BookmarkRemove, contentDescription = null) },
                        modifier = Modifier.clickable {
                            onRemoveBookmark(file)
                            actionFile = null
                        }
                    )
                }
                if (file.origin != com.example.domain.model.FileOrigin.PHOTO_PICKER) {
                    ListItem(
                        headlineContent = { Text("Delete / Remove", color = MaterialTheme.colorScheme.error) },
                        leadingContent = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable {
                            deleteConfirmTarget = file
                            actionFile = null
                        }
                    )
                }
            }
        }
    }

    inspectFile?.let { file ->
        AlertDialog(
            onDismissRequest = { inspectFile = null },
            title = { Text("File Inspector") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoPairRow("Name", file.displayName)
                    InfoPairRow("Category", file.category.label)
                    InfoPairRow("Source", file.origin.label)
                    InfoPairRow("MIME Type", file.mimeType.ifBlank { "Unknown" })
                    InfoPairRow("Size", FormatUtils.formatSize(file.sizeBytes))
                    InfoPairRow("Folder", file.folderName.ifBlank { "Root" })
                    InfoPairRow("Modified", formatDateTime(file.lastModifiedMs))
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectFile = null }) { Text("Close") }
            }
        )
    }

    previewPhoto?.let { photo ->
        AlertDialog(
            onDismissRequest = { previewPhoto = null },
            title = { Text(photo.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsyncImage(
                        model = photo.uri,
                        imageLoader = imageLoader,
                        contentDescription = photo.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Text(
                        text = "${FormatUtils.formatSize(photo.sizeBytes)} • ${photo.mimeType.ifBlank { "image" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = photo
                    previewPhoto = null
                    requestShare(target)
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { previewPhoto = null }) { Text("Close") }
            }
        )
    }

    renameTarget?.let { target ->
        var text by remember(target) { mutableStateOf(target.displayName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Display Name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameFile(target, text)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    shareConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { shareConfirmTarget = null },
            title = { Text("Confirm File Share") },
            text = {
                Text("Share \"${target.displayName}\" (${FormatUtils.formatSize(target.sizeBytes)}) with another app?")
            },
            confirmButton = {
                TextButton(onClick = {
                    onShareFile(target)
                    shareConfirmTarget = null
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { shareConfirmTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Remove File?") },
            text = {
                Text(
                    if (target.playableMedia != null)
                        "\"${target.displayName}\" will be moved to Recently Deleted if supported, then removed."
                    else
                        "Delete \"${target.displayName}\" or remove its bookmark from Personal Files?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteFile(target)
                    deleteConfirmTarget = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PersonalFileGridCard(
    item: PersonalFileItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                PersonalFileThumb(item = item, imageLoader = imageLoader, modifier = Modifier.fillMaxSize())
                if (item.extension.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = item.extension.take(5),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${FormatUtils.formatSize(item.sizeBytes)} • ${item.origin.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onMore) {
                    Icon(Icons.Default.MoreVert, contentDescription = "File Actions")
                }
            }
        }
    }
}

@Composable
private fun PersonalFileListRow(
    item: PersonalFileItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                PersonalFileThumb(item = item, imageLoader = imageLoader, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.category.label} • ${FormatUtils.formatSize(item.sizeBytes)} • ${item.folderName.ifBlank { item.origin.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Default.MoreVert, contentDescription = "More Options")
            }
        }
    }
}

@Composable
private fun PersonalFileThumb(
    item: PersonalFileItem,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val accents = LocalPdAccents.current
    when (item.category) {
        PersonalFileCategory.PHOTOS -> {
            AsyncImage(
                model = remember(item.uri, item.lastModifiedMs) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .memoryCacheKey("file_photo_${item.uri}_${item.lastModifiedMs}")
                        .diskCacheKey("file_photo_${item.uri}_${item.lastModifiedMs}")
                        .allowRgb565(true)
                        .precision(Precision.INEXACT)
                        .size(280)
                        .build()
                },
                imageLoader = imageLoader,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        PersonalFileCategory.VIDEOS -> {
            AsyncImage(
                model = remember(item.uri, item.lastModifiedMs) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .memoryCacheKey("file_vid_${item.uri}_${item.lastModifiedMs}")
                        .diskCacheKey("file_vid_${item.uri}_${item.lastModifiedMs}")
                        .allowRgb565(true)
                        .precision(Precision.INEXACT)
                        .videoFramePercent(0.05)
                        .size(280)
                        .build()
                },
                imageLoader = imageLoader,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        PersonalFileCategory.AUDIO -> Icon(Icons.Default.AudioFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        PersonalFileCategory.DOWNLOADS -> Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        PersonalFileCategory.DOCUMENTS -> Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
        else -> Icon(Icons.Default.VideoFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun EmptyPersonalFilesPlaceholder(
    title: String,
    subtitle: String,
    onPickSafFolder: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onPickSafFolder) { Text("Select Folder") }
        }
    }
}

@Composable
private fun InfoPairRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatDateTime(ms: Long): String {
    if (ms <= 0L) return "Unknown"
    return SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(ms))
}
