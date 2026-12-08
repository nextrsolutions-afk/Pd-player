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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.db.NetworkStreamHistoryEntity
import com.example.data.local.db.RecentlyDeletedEntity
import com.example.domain.model.MediaItemModel
import com.example.network.NetworkStreamValidator
import com.example.network.QrCodeGenerator
import com.example.network.WifiTransferState
import com.example.ui.components.FormatUtils
import com.example.ui.theme.LocalPdAccents
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkStreamScreen(
    streamHistory: List<NetworkStreamHistoryEntity>,
    wifiState: WifiTransferState,
    sharableMedia: List<MediaItemModel> = emptyList(),
    showTopBackBar: Boolean = true,
    onBack: () -> Unit,
    onPlayUrl: (String, String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onStartWifiServer: (Set<String>?) -> Unit = {},
    onStopWifiServer: () -> Unit = {}
) {
    val accents = LocalPdAccents.current
    var urlText by remember { mutableStateOf("") }
    var titleText by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var showWifiConfirmDialog by remember { mutableStateOf(false) }
    var shareAllNonPrivate by remember { mutableStateOf(true) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var remainingExpirySec by remember { mutableLongStateOf(0L) }

    LaunchedEffect(wifiState.isRunning, wifiState.expiresAtMs) {
        if (!wifiState.isRunning || wifiState.expiresAtMs <= 0L) {
            remainingExpirySec = 0L
        } else {
            while (wifiState.isRunning) {
                remainingExpirySec = ((wifiState.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        }
    }

    val qrBitmap = remember(wifiState.serverUrl) {
        wifiState.serverUrl?.let { QrCodeGenerator.generateQrBitmap(it, 420) }
    }

    Column(modifier = Modifier.fillMaxSize().testTag("network_stream_screen")) {
        if (showTopBackBar) {
            TopAppBar(
                title = { Text("Local Network & Streaming") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        } else {
            Text(
                text = "Transfer & Network",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 80.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Stream URL Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("Play Network Media URL", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Supports HTTPS, HLS (.m3u8), DASH (.mpd), RTSP, and loopback HTTP (http://localhost). SMB, RTMP, UDP, and RTP require an HTTPS/RTSP bridge.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = urlText,
                            onValueChange = {
                                urlText = it
                                urlError = null
                            },
                            label = { Text("Stream URL (e.g. https://example.com/stream.m3u8)") },
                            isError = urlError != null,
                            supportingText = urlError?.let { err ->
                                { Text(err, color = MaterialTheme.colorScheme.error) }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("stream_url_input")
                        )
                        OutlinedTextField(
                            value = titleText,
                            onValueChange = { titleText = it },
                            label = { Text("Display Title (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                NetworkStreamValidator.validateStreamUrl(urlText)
                                    .onSuccess {
                                        urlError = null
                                        onPlayUrl(urlText.trim(), titleText)
                                    }
                                    .onFailure {
                                        urlError = it.message ?: "Invalid stream URL"
                                    }
                            },
                            enabled = urlText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().testTag("stream_play_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stream Now")
                        }
                    }
                }
            }

            // Local Wi-Fi Transfer Server Card
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (wifiState.isRunning) accents.emerald.container else MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Wifi,
                                        contentDescription = null,
                                        tint = if (wifiState.isRunning) accents.emerald.accent else MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("Local Wi-Fi Media Server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Token-protected HTTP sharing on LAN • Auto-expires in 15m",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = {
                                if (wifiState.isRunning) {
                                    onStopWifiServer()
                                } else {
                                    showWifiConfirmDialog = true
                                }
                            },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (wifiState.isRunning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (wifiState.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("wifi_server_toggle_btn")
                        ) {
                            Text(if (wifiState.isRunning) "Stop Wi-Fi Server" else "Configure & Start Wi-Fi Transfer")
                        }

                        if (wifiState.isRunning && wifiState.serverUrl != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().testTag("wifi_http_disclosure_banner")
                            ) {
                                Text(
                                    text = "Unencrypted HTTP on LAN: session token authenticates requests, but traffic is not TLS-encrypted. Use only on trusted Wi-Fi.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Text(
                                text = "Tokenized URL (same Wi-Fi network):\n${wifiState.serverUrl}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            qrBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Wi-Fi Transfer QR Code",
                                    modifier = Modifier
                                        .size(180.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                            Text(
                                text = "Sharing ${wifiState.sharedItemsCount} non-private items • Auto-stops in ${remainingExpirySec / 60}m ${remainingExpirySec % 60}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            wifiState.lastClientInfo?.let { info ->
                                Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }

                        wifiState.errorMessage?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (streamHistory.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    Spacer(Modifier.height(4.dp))
                    Text("Recent Network Streams", style = MaterialTheme.typography.titleMedium)
                }
                items(streamHistory, key = { it.url }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onPlayUrl(item.url, item.title) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onDeleteHistory(item.url) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete stream history")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWifiConfirmDialog) {
        val nonPrivate = remember(sharableMedia) { sharableMedia.filter { !it.isPrivate && !it.isNetworkStream } }
        AlertDialog(
            onDismissRequest = { showWifiConfirmDialog = false },
            title = { Text("Start Local Wi-Fi Transfer?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Traffic on your local Wi-Fi uses unencrypted HTTP protected by a single-session token and expires automatically after 15 minutes. Private Vault files are always excluded.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { shareAllNonPrivate = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = shareAllNonPrivate, onClick = { shareAllNonPrivate = true })
                        Text("All non-private library media (${nonPrivate.size})", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { shareAllNonPrivate = false },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = !shareAllNonPrivate, onClick = { shareAllNonPrivate = false })
                        Text("Only selected items (${selectedUris.size})", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!shareAllNonPrivate) {
                        LazyColumn(modifier = Modifier.height(180.dp)) {
                            items(nonPrivate.take(40), key = { it.uri.toString() }) { item ->
                                val uriStr = item.uri.toString()
                                val checked = uriStr in selectedUris
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedUris = if (checked) selectedUris - uriStr else selectedUris + uriStr
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { c ->
                                            selectedUris = if (c) selectedUris + uriStr else selectedUris - uriStr
                                        }
                                    )
                                    Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onStartWifiServer(if (shareAllNonPrivate) null else selectedUris)
                        showWifiConfirmDialog = false
                    },
                    enabled = shareAllNonPrivate || selectedUris.isNotEmpty()
                ) { Text("Start Server") }
            },
            dismissButton = {
                TextButton(onClick = { showWifiConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    items: List<RecentlyDeletedEntity>,
    onBack: () -> Unit,
    onRestore: (Long) -> Unit,
    onDeletePermanently: (Long) -> Unit,
    onEmptyTrash: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("trash_screen")) {
        TopAppBar(
            title = { Text("Recently Deleted (${items.size})") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (items.isNotEmpty()) {
                    TextButton(onClick = onEmptyTrash) { Text("Empty Trash", color = MaterialTheme.colorScheme.error) }
                }
            }
        )

        if (items.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Trash is empty", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Recoverable copies of recently deleted files appear here before permanent removal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 80.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.originalDisplayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.mediaType} • ${FormatUtils.formatSize(item.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRestore(item.id) }) {
                                Icon(Icons.Default.RestoreFromTrash, contentDescription = "Restore", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { onDeletePermanently(item.id) }) {
                                Icon(Icons.Default.DeleteForever, contentDescription = "Delete permanently", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
