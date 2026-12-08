package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.StorageBreakdownInfo
import com.example.ui.components.FormatUtils
import com.example.ui.theme.LocalPdAccents

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StorageManagerScreen(
    breakdown: StorageBreakdownInfo,
    preferences: PlayerPreferences,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onClearCaches: () -> Unit,
    onEmptyTrash: () -> Unit,
    onUpdateCacheLimitMb: (Int) -> Unit,
    onUpdateAutoCleanTemp: (Boolean) -> Unit,
    onNavigateBackups: () -> Unit
) {
    LaunchedEffect(Unit) { onRefresh() }
    val accents = LocalPdAccents.current
    val usedDevice = (breakdown.deviceTotalBytes - breakdown.deviceAvailableBytes).coerceAtLeast(0L)
    val usedFraction = if (breakdown.deviceTotalBytes > 0L) {
        (usedDevice.toFloat() / breakdown.deviceTotalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("storage_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Storage Manager") },
                actions = {
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("storage_refresh_button")) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Storage")
                    }
                }
            )
        },
        modifier = Modifier.testTag("storage_manager_screen")
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.SdStorage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Device Storage (StatFs)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        LinearProgressIndicator(
                            progress = { usedFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Used: ${FormatUtils.formatSize(usedDevice)}", style = MaterialTheme.typography.bodySmall)
                            Text("Free: ${FormatUtils.formatSize(breakdown.deviceAvailableBytes)}", style = MaterialTheme.typography.bodySmall, color = accents.emerald.accent)
                            Text("Total: ${FormatUtils.formatSize(breakdown.deviceTotalBytes)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "App-Managed Storage (${FormatUtils.formatSize(breakdown.totalAppManagedBytes)})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        StorageMetricRow("Thumbnails & Scene Previews", breakdown.thumbnailsBytes, MaterialTheme.colorScheme.primary)
                        StorageMetricRow("Shared Media Staging Cache", breakdown.sharedCacheBytes, MaterialTheme.colorScheme.secondary)
                        StorageMetricRow("Temporary & Subtitle Caches", breakdown.tempCacheBytes, accents.amber.accent)
                        StorageMetricRow("Recently Deleted (Trash)", breakdown.trashBytes, MaterialTheme.colorScheme.error)
                        StorageMetricRow("Encrypted Local Backups", breakdown.backupsBytes, accents.emerald.accent)
                        StorageMetricRow("Private Vault (Encrypted Total Only)", breakdown.vaultBytes, MaterialTheme.colorScheme.tertiary, icon = Icons.Default.Lock)
                        StorageMetricRow("Library & History Database", breakdown.databaseBytes, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))

                        if (breakdown.isOverCacheLimit) {
                            Text(
                                "Cache exceeds configured ${preferences.management.maxCacheLimitMb} MB cap.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onClearCaches,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_clear_cache_btn")
                            ) {
                                Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Clear Cache")
                            }
                            OutlinedButton(
                                onClick = onEmptyTrash,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("storage_empty_trash_btn")
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Empty Trash")
                            }
                        }
                        OutlinedButton(
                            onClick = onNavigateBackups,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Manage Encrypted Backups")
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Cache Retention Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Maximum Cache Limit", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(64, 128, 256, 512, 1024).forEach { limitMb ->
                                FilterChip(
                                    selected = preferences.management.maxCacheLimitMb == limitMb,
                                    onClick = { onUpdateCacheLimitMb(limitMb) },
                                    label = { Text(if (limitMb >= 1024) "1 GB" else "$limitMb MB") },
                                    modifier = Modifier.testTag("storage_cache_limit_$limitMb")
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Auto-trim temp cache on app launch", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Switch(
                                checked = preferences.management.autoCleanTempCache,
                                onCheckedChange = onUpdateAutoCleanTemp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageMetricRow(
    label: String,
    bytes: Long,
    dotColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(dotColor)
            )
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = dotColor)
            }
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        Text(FormatUtils.formatSize(bytes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}
