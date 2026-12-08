package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.backup.BackupPreviewInfo
import com.example.data.local.db.BackupRecordEntity
import com.example.domain.model.PlayerPreferences
import com.example.ui.components.FormatUtils
import com.example.ui.theme.LocalPdAccents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class BackupPassphraseAction {
    CREATE_LOCAL,
    EXPORT_SAF,
    VERIFY_RECORD,
    RESTORE_RECORD,
    IMPORT_SAF_INSPECT_OR_RESTORE,
    VAULT_EXPORT,
    VAULT_RESTORE
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BackupRestoreScreen(
    preferences: PlayerPreferences,
    records: List<BackupRecordEntity>,
    backupPreview: BackupPreviewInfo?,
    isBusy: Boolean,
    isVaultUnlocked: Boolean,
    pendingPickedRestoreUri: Uri?,
    onClearPendingPickedRestoreUri: () -> Unit,
    onBack: () -> Unit,
    onCreateLocalBackup: (String) -> Unit,
    onRequestExportSafBackup: (String) -> Unit,
    onLaunchPickBackupFile: () -> Unit,
    onVerifyRecord: (BackupRecordEntity, String) -> Unit,
    onPreviewUri: (Uri, String) -> Unit,
    onClearPreview: () -> Unit,
    onRestoreUri: (Uri, String, Boolean) -> Unit,
    onDeleteRecord: (BackupRecordEntity) -> Unit,
    onUpdateSchedule: (Boolean?, Int?) -> Unit,
    onOpenVault: () -> Unit,
    onRequestExportVaultBackup: (String) -> Unit,
    onLaunchRestoreVaultBackup: (String) -> Unit
) {
    val accents = LocalPdAccents.current
    val mgmt = preferences.management

    var activeAction by remember { mutableStateOf<BackupPassphraseAction?>(null) }
    var selectedRecord by remember { mutableStateOf<BackupRecordEntity?>(null) }
    var activeUriForPreviewOrRestore by remember { mutableStateOf<Uri?>(null) }
    var lastEnteredPassphrase by remember { mutableStateOf("") }
    var createSafetySnapshot by remember { mutableStateOf(true) }

    if (pendingPickedRestoreUri != null && activeAction == null) {
        activeUriForPreviewOrRestore = pendingPickedRestoreUri
        activeAction = BackupPassphraseAction.IMPORT_SAF_INSPECT_OR_RESTORE
        onClearPendingPickedRestoreUri()
    }

    val isReminderDue = remember(mgmt.autoBackupEnabled, mgmt.lastBackupTimestampMs, mgmt.autoBackupFrequencyDays) {
        mgmt.autoBackupEnabled &&
            (System.currentTimeMillis() - mgmt.lastBackupTimestampMs) > mgmt.autoBackupFrequencyDays * 86_400_000L
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("backup_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Backup & Restore") }
            )
        },
        modifier = Modifier.testTag("backup_restore_screen")
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isBusy) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.EnhancedEncryption, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Encrypted App Archive (.pdbak)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "AES-256-GCM encrypted with PBKDF2-SHA256 & SHA-256 verification. Includes playlists, favorites, history, video settings, EQ profiles, streams & preferences. Strictly excludes PIN hashes, Keystore keys & Private Vault media.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Last Status: ${mgmt.lastBackupStatus}" +
                                if (mgmt.lastBackupTimestampMs > 0L) " (${formatBackupDate(mgmt.lastBackupTimestampMs)})" else "",
                            style = MaterialTheme.typography.labelMedium
                        )
                        if (isReminderDue) {
                            Text(
                                text = "Scheduled backup reminder is due (every ${mgmt.autoBackupFrequencyDays} days).",
                                style = MaterialTheme.typography.labelMedium,
                                color = accents.amber.accent
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { activeAction = BackupPassphraseAction.CREATE_LOCAL },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).testTag("backup_create_local_btn")
                            ) {
                                Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create Local")
                            }
                            OutlinedButton(
                                onClick = { activeAction = BackupPassphraseAction.EXPORT_SAF },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).testTag("backup_export_saf_btn")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export (.pdbak)")
                            }
                        }
                        OutlinedButton(
                            onClick = onLaunchPickBackupFile,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().testTag("backup_import_saf_btn")
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Inspect or Restore from File")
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Backup Reminder Schedule", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Switch(
                                checked = mgmt.autoBackupEnabled,
                                onCheckedChange = { onUpdateSchedule(it, null) }
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3, 7, 14, 30).forEach { days ->
                                FilterChip(
                                    selected = mgmt.autoBackupFrequencyDays == days,
                                    onClick = { onUpdateSchedule(null, days) },
                                    label = { Text("Every ${days}d") }
                                )
                            }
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text("Portable Encrypted Vault Backup (.pdvaultbak)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "Separate opt-in archive for unlocked Private Vault items. Items are re-encrypted with a dedicated passphrase and never included in standard app backups.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!isVaultUnlocked) {
                            OutlinedButton(onClick = onOpenVault, modifier = Modifier.fillMaxWidth()) {
                                Text("Unlock Private Vault to Export/Import")
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { activeAction = BackupPassphraseAction.VAULT_EXPORT },
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f).testTag("backup_vault_export_btn")
                                ) {
                                    Text("Export Vault")
                                }
                                OutlinedButton(
                                    onClick = { activeAction = BackupPassphraseAction.VAULT_RESTORE },
                                    enabled = !isBusy,
                                    modifier = Modifier.weight(1f).testTag("backup_vault_restore_btn")
                                ) {
                                    Text("Import Vault")
                                }
                            }
                        }
                    }
                }
            }

            if (records.isNotEmpty()) {
                item {
                    Text(
                        text = "BACKUP ARCHIVE HISTORY (${records.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(records, key = { it.id }) { rec ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(rec.fileName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(
                                    text = rec.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accents.emerald.accent
                                )
                            }
                            Text(
                                text = "${rec.destinationLabel} • ${FormatUtils.formatSize(rec.sizeBytes)} • ${formatBackupDate(rec.createdAtMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(rec.itemCountSummary, style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = "SHA-256: ${rec.checksumSha256.take(16)}...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider()
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!rec.includesVault) {
                                    TextButton(onClick = {
                                        selectedRecord = rec
                                        activeAction = BackupPassphraseAction.VERIFY_RECORD
                                    }) {
                                        Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Verify")
                                    }
                                    TextButton(onClick = {
                                        selectedRecord = rec
                                        activeUriForPreviewOrRestore = Uri.parse(rec.destinationUri)
                                        activeAction = BackupPassphraseAction.RESTORE_RECORD
                                    }) {
                                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Restore")
                                    }
                                }
                                TextButton(onClick = { onDeleteRecord(rec) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeAction?.let { action ->
        var pass by remember(action) { mutableStateOf("") }
        var confirmPass by remember(action) { mutableStateOf("") }
        val requiresConfirm = action == BackupPassphraseAction.CREATE_LOCAL ||
            action == BackupPassphraseAction.EXPORT_SAF ||
            action == BackupPassphraseAction.VAULT_EXPORT

        val title = when (action) {
            BackupPassphraseAction.CREATE_LOCAL -> "Encrypt Local Backup"
            BackupPassphraseAction.EXPORT_SAF -> "Encrypt Exported Backup"
            BackupPassphraseAction.VERIFY_RECORD -> "Verify Backup Archive"
            BackupPassphraseAction.RESTORE_RECORD -> "Restore Local Backup"
            BackupPassphraseAction.IMPORT_SAF_INSPECT_OR_RESTORE -> "Inspect Selected Backup"
            BackupPassphraseAction.VAULT_EXPORT -> "Encrypt Portable Vault Archive"
            BackupPassphraseAction.VAULT_RESTORE -> "Unlock Portable Vault Archive"
        }

        val valid = pass.length >= 6 && (!requiresConfirm || pass == confirmPass)

        AlertDialog(
            onDismissRequest = { activeAction = null },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (requiresConfirm) "Choose a passphrase (min 6 chars). Keep it safe—without it the archive cannot be decrypted."
                        else "Enter the passphrase used when creating this archive.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                    )
                    if (requiresConfirm) {
                        OutlinedTextField(
                            value = confirmPass,
                            onValueChange = { confirmPass = it },
                            label = { Text("Confirm Passphrase") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_confirm_input")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        lastEnteredPassphrase = pass
                        when (action) {
                            BackupPassphraseAction.CREATE_LOCAL -> onCreateLocalBackup(pass)
                            BackupPassphraseAction.EXPORT_SAF -> onRequestExportSafBackup(pass)
                            BackupPassphraseAction.VERIFY_RECORD -> selectedRecord?.let { onVerifyRecord(it, pass) }
                            BackupPassphraseAction.RESTORE_RECORD,
                            BackupPassphraseAction.IMPORT_SAF_INSPECT_OR_RESTORE -> {
                                activeUriForPreviewOrRestore?.let { onPreviewUri(it, pass) }
                            }
                            BackupPassphraseAction.VAULT_EXPORT -> onRequestExportVaultBackup(pass)
                            BackupPassphraseAction.VAULT_RESTORE -> onLaunchRestoreVaultBackup(pass)
                        }
                        activeAction = null
                    },
                    modifier = Modifier.testTag("backup_passphrase_submit")
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { activeAction = null }) { Text("Cancel") }
            }
        )
    }

    backupPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = onClearPreview,
            title = { Text("Backup Verified") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Created: ${formatBackupDate(preview.header.createdAtMs)}", style = MaterialTheme.typography.bodySmall)
                    Text("App Version: ${preview.header.appVersion}", style = MaterialTheme.typography.bodySmall)
                    Text("Contents: ${preview.header.itemCountSummary}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("SHA-256: ${preview.header.payloadSha256.take(24)}...", style = MaterialTheme.typography.labelSmall)
                    val targetUri = activeUriForPreviewOrRestore
                    if (targetUri != null && lastEnteredPassphrase.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = createSafetySnapshot,
                                onCheckedChange = { createSafetySnapshot = it }
                            )
                            Text("Create pre-restore safety snapshot", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                val targetUri = activeUriForPreviewOrRestore
                if (targetUri != null && lastEnteredPassphrase.isNotEmpty()) {
                    TextButton(
                        onClick = { onRestoreUri(targetUri, lastEnteredPassphrase, createSafetySnapshot) },
                        modifier = Modifier.testTag("backup_confirm_restore_btn")
                    ) { Text("Restore Now") }
                } else {
                    TextButton(onClick = onClearPreview) { Text("OK") }
                }
            },
            dismissButton = {
                TextButton(onClick = onClearPreview) { Text("Close") }
            }
        )
    }
}

private fun formatBackupDate(ms: Long): String {
    if (ms <= 0L) return "Unknown"
    return SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(ms))
}
