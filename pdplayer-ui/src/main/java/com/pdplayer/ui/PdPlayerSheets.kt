package com.pdplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdRepeatMode
import com.pdplayer.core.PdSubtitleConverter
import com.pdplayer.core.PdSubtitleStyleConfig
import com.pdplayer.core.PdTrackInfo

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PdTrackAndDecoderSheet(
    audioTracks: List<PdTrackInfo>,
    subtitleTracks: List<PdTrackInfo>,
    decoderMode: PdDecoderMode,
    activeDecoderName: String,
    isHardwareDecoder: Boolean?,
    onSelectAudio: (PdTrackInfo) -> Unit,
    onSelectSubtitle: (PdTrackInfo) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onSelectDecoder: (PdDecoderMode) -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("Decoder Engine", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Active: $activeDecoderName ${isHardwareDecoder?.let { if (it) "(Hardware)" else "(Software)" } ?: ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdDecoderMode.entries.forEach { mode ->
                    FilterChip(
                        selected = decoderMode == mode,
                        onClick = { onSelectDecoder(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Text("Audio Tracks (${audioTracks.size})", style = MaterialTheme.typography.titleMedium)
            if (audioTracks.isEmpty()) {
                Text("Default audio track", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                audioTracks.forEach { track ->
                    ListItem(
                        headlineContent = { Text(track.label) },
                        supportingContent = { Text(track.codec ?: "") },
                        trailingContent = {
                            if (track.isSelected) Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                        },
                        modifier = Modifier.clickable { onSelectAudio(track) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Subtitles (${subtitleTracks.size})", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPickExternalSubtitle(); onDismiss() }) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Load File")
                    }
                    TextButton(onClick = { onOpenSubtitleSettings(); onDismiss() }) {
                        Text("Sync & Style")
                    }
                }
            }

            ListItem(
                headlineContent = { Text("Disable Subtitles") },
                trailingContent = {
                    if (subtitleTracks.none { it.isSelected }) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                },
                modifier = Modifier.clickable { onDisableSubtitles() }
            )

            subtitleTracks.forEach { track ->
                ListItem(
                    headlineContent = { Text(track.label) },
                    supportingContent = { Text(track.codec ?: "") },
                    trailingContent = {
                        if (track.isSelected) Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier.clickable { onSelectSubtitle(track) }
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PdSubtitleSyncAndStyleSheet(
    style: PdSubtitleStyleConfig,
    currentDelayMs: Long,
    externalSubtitleLabel: String?,
    onDelayChange: (Long) -> Unit,
    onStyleChange: (PdSubtitleStyleConfig) -> Unit,
    onReapplyEncoding: (String) -> Unit,
    onPickSubtitleFile: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Subtitle Sync & Styling", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = onPickSubtitleFile) { Text("Open Subtitle") }
            }
            if (externalSubtitleLabel != null) {
                Text("Loaded: $externalSubtitleLabel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Text("Sync Delay: $currentDelayMs ms (${currentDelayMs / 1000.0} s)", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onDelayChange(currentDelayMs - 500L) }, modifier = Modifier.weight(1f)) { Text("-0.5s") }
                OutlinedButton(onClick = { onDelayChange(currentDelayMs - 100L) }, modifier = Modifier.weight(1f)) { Text("-0.1s") }
                OutlinedButton(onClick = { onDelayChange(0L) }, modifier = Modifier.weight(1f)) { Text("Reset") }
                OutlinedButton(onClick = { onDelayChange(currentDelayMs + 100L) }, modifier = Modifier.weight(1f)) { Text("+0.1s") }
                OutlinedButton(onClick = { onDelayChange(currentDelayMs + 500L) }, modifier = Modifier.weight(1f)) { Text("+0.5s") }
            }

            Text("Font Size: ${style.fontSizeSp.toInt()} sp", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = style.fontSizeSp,
                onValueChange = { onStyleChange(style.copy(fontSizeSp = it)) },
                valueRange = 12f..34f
            )

            Text("Bottom Offset: ${(style.bottomMarginFraction * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = style.bottomMarginFraction,
                onValueChange = { onStyleChange(style.copy(bottomMarginFraction = it)) },
                valueRange = 0.02f..0.45f
            )

            Text("Text Color", style = MaterialTheme.typography.titleSmall)
            val textColors = listOf(0xFFFFFFFF.toInt(), 0xFFFFEB3B.toInt(), 0xFF00E5FF.toInt(), 0xFF80FF72.toInt(), 0xFFFFB703.toInt())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                textColors.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (style.textColorArgb == argb) 3.dp else 1.dp,
                                color = if (style.textColorArgb == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                shape = CircleShape
                            )
                            .clickable { onStyleChange(style.copy(textColorArgb = argb)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Outline Shadow")
                Switch(
                    checked = style.edgeOutlineEnabled,
                    onCheckedChange = { onStyleChange(style.copy(edgeOutlineEnabled = it)) }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Dark Background Box")
                Switch(
                    checked = style.backgroundColorArgb != 0x00000000,
                    onCheckedChange = { enabled ->
                        onStyleChange(style.copy(backgroundColorArgb = if (enabled) 0x88000000.toInt() else 0x00000000))
                    }
                )
            }

            Text("Text Encoding", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdSubtitleConverter.SUPPORTED_ENCODINGS.forEach { charset ->
                    FilterChip(
                        selected = style.encodingCharset == charset,
                        onClick = {
                            onStyleChange(style.copy(encodingCharset = charset))
                            onReapplyEncoding(charset)
                        },
                        label = { Text(charset) }
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PdSpeedRepeatAndSleepSheet(
    currentSpeed: Float,
    repeatMode: PdRepeatMode,
    sleepRemainingSec: Int?,
    onSelectSpeed: (Float) -> Unit,
    onSelectRepeat: (PdRepeatMode) -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Playback Speed: ${"%.2f".format(currentSpeed)}x", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = currentSpeed,
                onValueChange = onSelectSpeed,
                valueRange = 0.25f..4.0f
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                speeds.forEach { spd ->
                    FilterChip(
                        selected = kotlin.math.abs(currentSpeed - spd) < 0.04f,
                        onClick = { onSelectSpeed(spd) },
                        label = { Text("${spd}x") }
                    )
                }
            }

            HorizontalDivider()
            Text("Repeat Mode", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdRepeatMode.entries.forEach { mode ->
                    FilterChip(
                        selected = repeatMode == mode,
                        onClick = { onSelectRepeat(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (sleepRemainingSec != null) "Sleep Timer: ${sleepRemainingSec / 60}m ${sleepRemainingSec % 60}s"
                    else "Sleep Timer",
                    style = MaterialTheme.typography.titleMedium
                )
                if (sleepRemainingSec != null) {
                    TextButton(onClick = onCancelSleepTimer) { Text("Cancel") }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(10, 15, 30, 45, 60, 90).forEach { mins ->
                    OutlinedButton(onClick = { onStartSleepTimer(mins); onDismiss() }) {
                        Text("${mins}m")
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
