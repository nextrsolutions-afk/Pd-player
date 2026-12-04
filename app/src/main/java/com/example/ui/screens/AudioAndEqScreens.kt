package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.db.CustomEqProfileEntity
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.MediaType
import com.example.domain.model.RepeatModeOption
import com.example.playback.AndroidAudioEffectController
import com.example.playback.AudioEffectCapabilities
import com.example.playback.PlaybackUiState
import com.example.ui.components.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(
    playbackState: PlaybackUiState,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: (RepeatModeOption) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onJumpQueue: (Int) -> Unit,
    onSwitchToVideo: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val item = playbackState.currentItem
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSpeedSleep by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("audio_player_screen")
    ) {
        TopAppBar(
            title = { Text("Now Playing") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (item?.mediaType == MediaType.VIDEO) {
                    IconButton(onClick = onSwitchToVideo) {
                        Icon(Icons.Default.OndemandVideo, contentDescription = "Switch to Video")
                    }
                }
                IconButton(onClick = onOpenEqualizer, modifier = Modifier.testTag("audio_eq_btn")) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Equalizer")
                }
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue")
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
                contentDescription = item?.title ?: "Audio cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(240.dp)
                    .clip(RoundedCornerShape(28.dp))
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = item?.title ?: "No Track Selected",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(item?.artist, item?.album).joinToString(" • ")
                        .ifBlank { item?.folderName ?: "PD Audio Engine" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Seek Slider
            val dur = playbackState.durationMs.coerceAtLeast(1L)
            val pos = (scrubMs ?: playbackState.positionMs).coerceIn(0L, dur)
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { scrubMs = it.toLong() },
                    onValueChangeFinished = {
                        scrubMs?.let { onSeekTo(it) }
                        scrubMs = null
                    },
                    valueRange = 0f..dur.toFloat()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(FormatUtils.formatDuration(pos), style = MaterialTheme.typography.labelMedium)
                    Text(FormatUtils.formatDuration(dur), style = MaterialTheme.typography.labelMedium)
                }
            }

            // Transport Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playbackState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(68.dp).testTag("audio_play_pause_btn")
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(36.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = {
                    val all = RepeatModeOption.entries
                    val next = all[(all.indexOf(playbackState.repeatMode) + 1) % all.size]
                    onCycleRepeat(next)
                }) {
                    Icon(
                        imageVector = if (playbackState.repeatMode == RepeatModeOption.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (playbackState.repeatMode != RepeatModeOption.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Bottom quick tools
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { showSpeedSleep = true }) {
                    Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${"%.2f".format(playbackState.playbackSpeed)}x")
                }
                FilledTonalButton(onClick = { showSpeedSleep = true }) {
                    Icon(Icons.Default.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        playbackState.sleepTimerRemainingSec?.let { "${it / 60}m" } ?: "Sleep"
                    )
                }
                FilledTonalButton(onClick = onOpenEqualizer) {
                    Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("EQ")
                }
            }
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
            Text(
                "Playback Queue (${playbackState.queue.size})",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(playbackState.queue) { idx, qItem ->
                    val current = idx == playbackState.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpQueue(idx); showQueueSheet = false }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = qItem.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showSpeedSleep) {
        SpeedRepeatAndSleepSheet(
            currentSpeed = playbackState.playbackSpeed,
            repeatMode = playbackState.repeatMode,
            sleepRemainingSec = playbackState.sleepTimerRemainingSec,
            onSelectSpeed = onSetSpeed,
            onSelectRepeat = onCycleRepeat,
            onStartSleepTimer = onStartSleepTimer,
            onCancelSleepTimer = onCancelSleepTimer,
            onDismiss = { showSpeedSleep = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(
    config: AudioFxConfig,
    capabilities: AudioEffectCapabilities,
    customProfiles: List<CustomEqProfileEntity>,
    onBack: () -> Unit,
    onConfigChange: (AudioFxConfig) -> Unit,
    onSaveCustomProfile: (String) -> Unit,
    onApplyCustomProfile: (CustomEqProfileEntity) -> Unit,
    onDeleteCustomProfile: (Long) -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("equalizer_screen")
    ) {
        TopAppBar(
            title = { Text("Audio Enhancement & EQ") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = { showSaveDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Save custom preset")
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Device Capability Banner
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Master Equalizer", style = MaterialTheme.typography.titleMedium)
                            val capText = buildString {
                                append(if (capabilities.equalizerSupported) "HW EQ Ready" else "DSP Active")
                                append(" • Bass: ${if (capabilities.bassBoostSupported) "Yes" else "N/A"}")
                                append(" • Spatial: ${if (capabilities.virtualizerSupported) "Yes" else "N/A"}")
                            }
                            Text(capText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = config.equalizerEnabled,
                            onCheckedChange = { onConfigChange(config.copy(equalizerEnabled = it)) },
                            modifier = Modifier.testTag("eq_master_switch")
                        )
                    }
                }
            }

            // Built-in Presets
            Text("Presets", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AndroidAudioEffectController.PRESETS.forEach { (name, bands) ->
                    FilterChip(
                        selected = config.presetName == name,
                        onClick = {
                            onConfigChange(
                                config.copy(
                                    equalizerEnabled = true,
                                    presetName = name,
                                    bandLevelsMb = bands
                                )
                            )
                        },
                        label = { Text(name) }
                    )
                }
            }

            // Custom Saved Profiles
            if (customProfiles.isNotEmpty()) {
                Text("Custom Profiles", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    customProfiles.forEach { profile ->
                        FilterChip(
                            selected = config.presetName == profile.name,
                            onClick = { onApplyCustomProfile(profile) },
                            label = { Text(profile.name) },
                            trailingIcon = {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Delete profile",
                                    modifier = Modifier.size(16.dp).clickable { onDeleteCustomProfile(profile.id) }
                                )
                            }
                        )
                    }
                }
            }

            // Band Sliders
            Text("Graphic Equalizer Bands", style = MaterialTheme.typography.titleMedium)
            val minMb = capabilities.minBandLevelMb.toFloat()
            val maxMb = capabilities.maxBandLevelMb.toFloat()
            val count = minOf(capabilities.numberOfBands, 5)
            for (i in 0 until count) {
                val freqHz = capabilities.bandCenterFreqsHz.getOrElse(i) { 1000 }
                val freqLabel = if (freqHz >= 1000) "${freqHz / 1000} kHz" else "$freqHz Hz"
                val level = config.bandLevelsMb.getOrElse(i) { 0 }
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(freqLabel, style = MaterialTheme.typography.labelMedium)
                        Text("${level / 100.0} dB", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = level.toFloat().coerceIn(minMb, maxMb),
                        onValueChange = { newVal ->
                            val updated = config.bandLevelsMb.toMutableList()
                            while (updated.size <= i) updated.add(0)
                            updated[i] = newVal.toInt()
                            onConfigChange(config.copy(equalizerEnabled = true, presetName = "Custom", bandLevelsMb = updated))
                        },
                        valueRange = minMb..maxMb
                    )
                }
            }

            HorizontalDivider()

            // Bass Boost & Virtualizer
            Text("Bass Boost: ${config.bassBoostStrength / 10}%", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.bassBoostStrength.toFloat(),
                onValueChange = { onConfigChange(config.copy(equalizerEnabled = true, bassBoostStrength = it.toInt())) },
                valueRange = 0f..1000f
            )

            Text("3D Virtualizer: ${config.virtualizerStrength / 10}%", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.virtualizerStrength.toFloat(),
                onValueChange = { onConfigChange(config.copy(equalizerEnabled = true, virtualizerStrength = it.toInt())) },
                valueRange = 0f..1000f
            )

            // DSP Processor Controls (works on all devices via Media3 AudioProcessor)
            Text("Treble Clarity: ${config.trebleBoostLevel}%", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.trebleBoostLevel.toFloat(),
                onValueChange = { onConfigChange(config.copy(trebleBoostLevel = it.toInt())) },
                valueRange = 0f..100f
            )

            Text("Volume Boost (Soft-Limiter Protected): +${config.volumeBoostPercent}%", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.volumeBoostPercent.toFloat(),
                onValueChange = { onConfigChange(config.copy(volumeBoostPercent = it.toInt())) },
                valueRange = 0f..100f
            )

            val balLabel = when {
                config.leftRightBalance < -0.05f -> "Left ${(-config.leftRightBalance * 100).toInt()}%"
                config.leftRightBalance > 0.05f -> "Right ${(config.leftRightBalance * 100).toInt()}%"
                else -> "Center"
            }
            Text("L / R Stereo Balance: $balLabel", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.leftRightBalance,
                onValueChange = { onConfigChange(config.copy(leftRightBalance = it)) },
                valueRange = -1f..1f
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Mono Audio Downmix", style = MaterialTheme.typography.titleSmall)
                    Text("Combines left and right channels", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.monoAudioEnabled,
                    onCheckedChange = { onConfigChange(config.copy(monoAudioEnabled = it)) }
                )
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save EQ Profile") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = { onSaveCustomProfile(name); showSaveDialog = false }, enabled = name.isNotBlank()) {
                    Text("Save")
                }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") } }
        )
    }
}
