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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pdplayer.core.PdDecoderMode
import com.pdplayer.core.PdRepeatMode
import com.pdplayer.core.PdSubtitleConverter
import com.pdplayer.core.PdSubtitleCueItem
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
    onDismiss: () -> Unit,
    loadedCues: List<PdSubtitleCueItem> = emptyList(),
    currentPositionMs: Long = 0L,
    onSeekToCue: ((Long) -> Unit)? = null,
    onApplyEditedCues: ((List<PdSubtitleCueItem>, String) -> Unit)? = null,
    onExportSubtitles: ((String) -> Unit)? = null,
    aiGeneratorTabContent: (@Composable () -> Unit)? = null
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var editingCueIndex by remember { mutableStateOf<Int?>(null) }
    var showDriftSyncDialog by remember { mutableStateOf(false) }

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
                Text("Subtitles & Sync", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = onPickSubtitleFile) { Text("Open File") }
            }
            if (externalSubtitleLabel != null) {
                Text(
                    text = "Loaded: $externalSubtitleLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("Sync & Style") },
                    modifier = Modifier.testTag("sub_tab_sync_style")
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("Cues (${loadedCues.size})") },
                    modifier = Modifier.testTag("sub_tab_cues")
                )
                if (aiGeneratorTabContent != null) {
                    FilterChip(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        label = { Text("AI Generate") },
                        modifier = Modifier.testTag("sub_tab_ai_generate")
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    Text(
                        "Sync Delay: $currentDelayMs ms (${currentDelayMs / 1000.0} s)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onDelayChange(currentDelayMs - 500L) }, modifier = Modifier.weight(1f)) { Text("-0.5s") }
                        OutlinedButton(onClick = { onDelayChange(currentDelayMs - 100L) }, modifier = Modifier.weight(1f)) { Text("-0.1s") }
                        OutlinedButton(onClick = { onDelayChange(0L) }, modifier = Modifier.weight(1f)) { Text("Reset") }
                        OutlinedButton(onClick = { onDelayChange(currentDelayMs + 100L) }, modifier = Modifier.weight(1f)) { Text("+0.1s") }
                        OutlinedButton(onClick = { onDelayChange(currentDelayMs + 500L) }, modifier = Modifier.weight(1f)) { Text("+0.5s") }
                    }

                    if (loadedCues.isNotEmpty() && (onApplyEditedCues != null || onExportSubtitles != null)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (onApplyEditedCues != null && loadedCues.size >= 2) {
                                OutlinedButton(
                                    onClick = { showDriftSyncDialog = true },
                                    modifier = Modifier.testTag("sub_drift_sync_button")
                                ) {
                                    Text("2-Point Drift Sync")
                                }
                            }
                            if (onExportSubtitles != null) {
                                OutlinedButton(
                                    onClick = { onExportSubtitles("srt") },
                                    modifier = Modifier.testTag("sub_export_srt_button")
                                ) { Text("Export .SRT") }
                                OutlinedButton(
                                    onClick = { onExportSubtitles("vtt") },
                                    modifier = Modifier.testTag("sub_export_vtt_button")
                                ) { Text("Export .VTT") }
                            }
                        }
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
                }

                1 -> {
                    if (loadedCues.isEmpty()) {
                        Text(
                            text = "No external or generated subtitle cues loaded yet. Open a subtitle file or generate one in the AI Generate tab.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Search cues") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sub_cue_search_input")
                        )

                        if (onApplyEditedCues != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val shifted = PdSubtitleConverter.shiftCues(loadedCues, -250L)
                                        onApplyEditedCues(shifted, externalSubtitleLabel ?: "Edited Subtitles")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Shift All -0.25s") }
                                OutlinedButton(
                                    onClick = {
                                        val shifted = PdSubtitleConverter.shiftCues(loadedCues, 250L)
                                        onApplyEditedCues(shifted, externalSubtitleLabel ?: "Edited Subtitles")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Shift All +0.25s") }
                            }
                        }

                        val filteredPairs = remember(loadedCues, searchQuery) {
                            val q = searchQuery.trim().lowercase()
                            loadedCues.mapIndexedNotNull { index, cue ->
                                if (q.isEmpty() || cue.text.lowercase().contains(q)) index to cue else null
                            }
                        }

                        Text(
                            text = "Showing ${filteredPairs.size} of ${loadedCues.size} cues (tap a cue to seek)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(filteredPairs, key = { _, pair -> pair.first }) { _, (origIdx, cue) ->
                                val isActive = currentPositionMs in cue.startMs..cue.endMs
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    tonalElevation = if (isActive) 4.dp else 1.dp,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onSeekToCue?.invoke(cue.startMs)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${PdFormatUtils.formatDurationWithMs(cue.startMs)} → ${PdFormatUtils.formatDurationWithMs(cue.endMs)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = cue.text,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        if (onApplyEditedCues != null) {
                                            IconButton(
                                                onClick = { editingCueIndex = origIdx },
                                                modifier = Modifier.testTag("edit_cue_button_$origIdx")
                                            ) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit cue #${origIdx + 1}")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    aiGeneratorTabContent?.invoke()
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    val editIdx = editingCueIndex
    if (editIdx != null && editIdx in loadedCues.indices && onApplyEditedCues != null) {
        val originalCue = loadedCues[editIdx]
        var draftText by remember(editIdx) { mutableStateOf(originalCue.text) }
        var draftStart by remember(editIdx) { mutableLongStateOf(originalCue.startMs) }
        var draftEnd by remember(editIdx) { mutableLongStateOf(originalCue.endMs) }

        AlertDialog(
            onDismissRequest = { editingCueIndex = null },
            title = { Text("Edit Cue #${editIdx + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${PdFormatUtils.formatDurationWithMs(draftStart)} → ${PdFormatUtils.formatDurationWithMs(draftEnd)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                draftStart = (draftStart - 250L).coerceAtLeast(0L)
                                draftEnd = (draftEnd - 250L).coerceAtLeast(draftStart + 250L)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("-0.25s") }
                        OutlinedButton(
                            onClick = {
                                draftStart += 250L
                                draftEnd = (draftEnd + 250L).coerceAtLeast(draftStart + 250L)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("+0.25s") }
                    }
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        label = { Text("Subtitle text") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = loadedCues.toMutableList()
                        updated[editIdx] = originalCue.copy(
                            startMs = draftStart,
                            endMs = draftEnd,
                            text = draftText.trim().ifBlank { originalCue.text }
                        )
                        onApplyEditedCues(updated, externalSubtitleLabel ?: "Edited Subtitles")
                        editingCueIndex = null
                    }
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { editingCueIndex = null }) { Text("Cancel") }
            }
        )
    }

    if (showDriftSyncDialog && loadedCues.size >= 2 && onApplyEditedCues != null) {
        val firstCue = loadedCues.first()
        val lastCue = loadedCues.last()
        var anchor1OffsetMs by remember { mutableLongStateOf(0L) }
        var anchor2OffsetMs by remember { mutableLongStateOf(0L) }

        AlertDialog(
            onDismissRequest = { showDriftSyncDialog = false },
            title = { Text("2-Point Drift Resync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Adjust first and last cue anchors if subtitles gradually drift out of sync (e.g. PAL vs NTSC framerate difference).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "First cue (${PdFormatUtils.formatDurationWithMs(firstCue.startMs)}): ${anchor1OffsetMs} ms",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { anchor1OffsetMs -= 1000L }, modifier = Modifier.weight(1f)) { Text("-1s") }
                        OutlinedButton(onClick = { anchor1OffsetMs -= 200L }, modifier = Modifier.weight(1f)) { Text("-0.2s") }
                        OutlinedButton(onClick = { anchor1OffsetMs += 200L }, modifier = Modifier.weight(1f)) { Text("+0.2s") }
                        OutlinedButton(onClick = { anchor1OffsetMs += 1000L }, modifier = Modifier.weight(1f)) { Text("+1s") }
                    }
                    Text(
                        "Last cue (${PdFormatUtils.formatDurationWithMs(lastCue.startMs)}): ${anchor2OffsetMs} ms",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { anchor2OffsetMs -= 1000L }, modifier = Modifier.weight(1f)) { Text("-1s") }
                        OutlinedButton(onClick = { anchor2OffsetMs -= 200L }, modifier = Modifier.weight(1f)) { Text("-0.2s") }
                        OutlinedButton(onClick = { anchor2OffsetMs += 200L }, modifier = Modifier.weight(1f)) { Text("+0.2s") }
                        OutlinedButton(onClick = { anchor2OffsetMs += 1000L }, modifier = Modifier.weight(1f)) { Text("+1s") }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val rescaled = PdSubtitleConverter.rescaleCues(
                            cues = loadedCues,
                            anchor1SubMs = firstCue.startMs,
                            anchor1TargetMs = (firstCue.startMs + anchor1OffsetMs).coerceAtLeast(0L),
                            anchor2SubMs = lastCue.startMs,
                            anchor2TargetMs = (lastCue.startMs + anchor2OffsetMs).coerceAtLeast(1000L)
                        )
                        onApplyEditedCues(rescaled, externalSubtitleLabel ?: "Resynced Subtitles")
                        showDriftSyncDialog = false
                    }
                ) { Text("Rescale & Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showDriftSyncDialog = false }) { Text("Cancel") }
            }
        )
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
    onDismiss: () -> Unit,
    customSpeedPresets: List<Float> = emptyList(),
    onSaveCustomSpeedPreset: ((Float) -> Unit)? = null,
    onRemoveCustomSpeedPreset: ((Float) -> Unit)? = null,
    longPressSpeedMultiplier: Float = 2.0f,
    onChangeLongPressSpeed: ((Float) -> Unit)? = null
) {
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f)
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
                Text("Playback Speed: ${"%.2f".format(currentSpeed)}x", style = MaterialTheme.typography.titleMedium)
                if (onSaveCustomSpeedPreset != null) {
                    val alreadySaved = customSpeedPresets.any { kotlin.math.abs(it - currentSpeed) < 0.01f } ||
                        speeds.any { kotlin.math.abs(it - currentSpeed) < 0.01f }
                    OutlinedButton(
                        onClick = { onSaveCustomSpeedPreset(currentSpeed) },
                        enabled = !alreadySaved,
                        modifier = Modifier.testTag("speed_save_preset_button")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (alreadySaved) "Saved" else "Save")
                    }
                }
            }
            Slider(
                value = currentSpeed,
                onValueChange = onSelectSpeed,
                valueRange = 0.25f..4.0f
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onSelectSpeed((currentSpeed - 0.10f).coerceIn(0.25f, 4.0f)) },
                    modifier = Modifier.weight(1f).testTag("speed_minus_10")
                ) { Text("-0.10") }
                OutlinedButton(
                    onClick = { onSelectSpeed((currentSpeed - 0.05f).coerceIn(0.25f, 4.0f)) },
                    modifier = Modifier.weight(1f).testTag("speed_minus_05")
                ) { Text("-0.05") }
                OutlinedButton(
                    onClick = { onSelectSpeed(1.0f) },
                    modifier = Modifier.weight(1f).testTag("speed_reset_1x")
                ) { Text("1.0x") }
                OutlinedButton(
                    onClick = { onSelectSpeed((currentSpeed + 0.05f).coerceIn(0.25f, 4.0f)) },
                    modifier = Modifier.weight(1f).testTag("speed_plus_05")
                ) { Text("+0.05") }
                OutlinedButton(
                    onClick = { onSelectSpeed((currentSpeed + 0.10f).coerceIn(0.25f, 4.0f)) },
                    modifier = Modifier.weight(1f).testTag("speed_plus_10")
                ) { Text("+0.10") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                speeds.forEach { spd ->
                    FilterChip(
                        selected = kotlin.math.abs(currentSpeed - spd) < 0.02f,
                        onClick = { onSelectSpeed(spd) },
                        label = { Text("${spd}x") }
                    )
                }
            }

            if (customSpeedPresets.isNotEmpty()) {
                Text("Custom Presets", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    customSpeedPresets.forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(currentSpeed - preset) < 0.02f,
                            onClick = { onSelectSpeed(preset) },
                            label = { Text("${"%.2f".format(preset)}x") },
                            trailingIcon = if (onRemoveCustomSpeedPreset != null) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove preset ${"%.2f".format(preset)}x",
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { onRemoveCustomSpeedPreset(preset) }
                                    )
                                }
                            } else null
                        )
                    }
                }
            }

            if (onChangeLongPressSpeed != null) {
                Text("Hold-to-Speed Multiplier", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1.5f, 2.0f, 2.5f, 3.0f).forEach { mult ->
                        FilterChip(
                            selected = kotlin.math.abs(longPressSpeedMultiplier - mult) < 0.05f,
                            onClick = { onChangeLongPressSpeed(mult) },
                            label = { Text("${mult}x Hold") }
                        )
                    }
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
