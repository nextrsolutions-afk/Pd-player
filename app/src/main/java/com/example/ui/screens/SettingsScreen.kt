package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.SubtitleStyleConfig
import com.example.playback.PdMediaCodecSelector
import com.example.playback.SubtitleConverter

@OptIn(ExperimentalLayoutApi::class)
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
    onNavigateNetwork: () -> Unit
) {
    var showCodecDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
        }

        // 1. Playback Settings
        item {
            SettingsCard(title = "Playback & Display", icon = Icons.Default.PlayCircle) {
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
                SettingToggle("Battery-Conscious Mode", preferences.batterySaverMode) {
                    onUpdatePlayback(null, null, null, null, null, null, null, null, it, null)
                }
                SettingToggle("Low-Memory Buffer Mode", preferences.lowMemoryMode) {
                    onUpdatePlayback(null, null, null, null, null, null, null, null, null, it)
                }
            }
        }

        // 2. Gesture Settings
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
                SettingToggle("Subtitle Vertical Drag", g.subtitleSwipeEnabled) {
                    onUpdateGestures(g.copy(subtitleSwipeEnabled = it))
                }
                SettingToggle("Kids Lock Mode (Playful Ripples & 4-Corner Unlock)", g.kidsLockEnabled) {
                    onUpdateGestures(g.copy(kidsLockEnabled = it))
                }
            }
        }

        // 3. Subtitle Settings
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

        // 4. Audio FX
        item {
            SettingsCard(title = "Audio Enhancement", icon = Icons.Default.Equalizer) {
                ListItem(
                    headlineContent = { Text("Open Equalizer, Bass Boost & Balance") },
                    supportingContent = { Text("Active Preset: ${preferences.audioFx.presetName}") },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onNavigateEqualizer)
                )
            }
        }

        // 5. Privacy & Security
        item {
            val p = preferences.privacy
            SettingsCard(title = "Privacy & App Lock", icon = Icons.Default.Lock) {
                ListItem(
                    headlineContent = { Text("Manage Private Vault & PIN") },
                    supportingContent = { Text(if (p.hasPinConfigured) "PIN configured (AES-256 encrypted)" else "Tap to set up PIN") },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onNavigateVault)
                )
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

        // 6. Theme & Toolbar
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

        // 7. Storage, Network & Advanced
        item {
            SettingsCard(title = "Storage, LAN & Diagnostics", icon = Icons.Default.Memory) {
                ListItem(
                    headlineContent = { Text("Network Streams & Wi-Fi Transfer") },
                    leadingContent = { Icon(Icons.Default.Wifi, contentDescription = null) },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onNavigateNetwork)
                )
                ListItem(
                    headlineContent = { Text("Recently Deleted (Trash Recovery)") },
                    leadingContent = { Icon(Icons.Default.DeleteSweep, contentDescription = null) },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onNavigateTrash)
                )
                ListItem(
                    headlineContent = { Text("Hardware & Software MediaCodec List") },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable { showCodecDialog = true }
                )
                TextButton(onClick = onClearHistory) {
                    Text("Clear Recent Playback History", color = MaterialTheme.colorScheme.error)
                }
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

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium)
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
