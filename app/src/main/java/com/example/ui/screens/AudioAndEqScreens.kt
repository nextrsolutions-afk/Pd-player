package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.example.DecoderTelemetry
import com.example.R
import com.example.data.local.db.CustomEqProfileEntity
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.RepeatModeOption
import com.example.playback.AndroidAudioEffectController
import com.example.playback.AudioEffectCapabilities
import com.example.playback.PlaybackUiState
import com.example.playback.toApp
import com.example.playback.toCore
import com.example.ui.components.rememberVideoImageLoader
import com.example.ui.theme.LocalPdAccents
import com.pdplayer.ui.PdAudioPlayerView

@Composable
fun AudioPlayerScreen(
    playbackState: PlaybackUiState,
    imageLoader: ImageLoader = rememberVideoImageLoader(),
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
    onOpenEqualizer: () -> Unit,
    onRetry: () -> Unit = {}
) {
    PdAudioPlayerView(
        playbackState = playbackState.toCore(),
        imageLoader = imageLoader,
        fallbackArtworkPainter = painterResource(id = R.drawable.img_audio_vinyl_1796376693524),
        onBack = onBack,
        onTogglePlayPause = onTogglePlayPause,
        onSeekTo = onSeekTo,
        onNext = onNext,
        onPrevious = onPrevious,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = { onCycleRepeat(it.toApp()) },
        onSetSpeed = onSetSpeed,
        onStartSleepTimer = onStartSleepTimer,
        onCancelSleepTimer = onCancelSleepTimer,
        onJumpQueue = onJumpQueue,
        onSwitchToVideo = onSwitchToVideo,
        onOpenEqualizer = onOpenEqualizer,
        onRetry = onRetry
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(
    config: AudioFxConfig,
    capabilities: AudioEffectCapabilities,
    customProfiles: List<CustomEqProfileEntity>,
    playbackState: PlaybackUiState? = null,
    decoderTelemetry: DecoderTelemetry? = null,
    onBack: () -> Unit,
    onConfigChange: (AudioFxConfig) -> Unit,
    onSaveCustomProfile: (String) -> Unit,
    onApplyCustomProfile: (CustomEqProfileEntity) -> Unit,
    onDeleteCustomProfile: (Long) -> Unit
) {
    val accents = LocalPdAccents.current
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
            // Active Stream & Channel Info Card
            val activeAudioTrack = playbackState?.audioTracks?.firstOrNull { it.isSelected }
                ?: playbackState?.audioTracks?.firstOrNull()
            if (playbackState?.currentItem != null || decoderTelemetry != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accents.cyan.accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Active Audio Stream", style = MaterialTheme.typography.labelLarge, color = accents.cyan.accent)
                        playbackState?.currentItem?.let { current ->
                            Text(
                                text = current.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val chText = when (activeAudioTrack?.channelCount ?: 0) {
                            1 -> "Mono (1 ch)"
                            2 -> "Stereo (2 ch)"
                            6 -> "5.1 Surround (6 ch)"
                            8 -> "7.1 Surround (8 ch)"
                            in 3..32 -> "${activeAudioTrack?.channelCount} ch"
                            else -> "Unknown"
                        }
                        val srText = activeAudioTrack?.sampleRate?.takeIf { it > 0 }?.let { "$it Hz" } ?: "N/A"
                        val brText = activeAudioTrack?.bitrate?.takeIf { it > 0 }?.let { "${it / 1000} kbps" } ?: "VBR/N/A"
                        val codecText = activeAudioTrack?.codec ?: "Auto"
                        Text(
                            text = "$codecText • $chText • $srText • $brText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        decoderTelemetry?.let { tel ->
                            Text(
                                text = "Decoder: ${tel.audioDecoderName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accents.emerald.accent
                            )
                        }
                    }
                }
            }

            // Device Capability Banner
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, accents.violet.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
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
            val bandColors = listOf(
                accents.cyan.accent,
                accents.sky.accent,
                accents.emerald.accent,
                accents.amber.accent,
                accents.violet.accent
            )
            val minMb = capabilities.minBandLevelMb.toFloat()
            val maxMb = capabilities.maxBandLevelMb.toFloat()
            val count = minOf(capabilities.numberOfBands, 5)
            for (i in 0 until count) {
                val bandAccent = bandColors[i % bandColors.size]
                val freqHz = capabilities.bandCenterFreqsHz.getOrElse(i) { 1000 }
                val freqLabel = if (freqHz >= 1000) "${freqHz / 1000} kHz" else "$freqHz Hz"
                val level = config.bandLevelsMb.getOrElse(i) { 0 }
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(freqLabel, style = MaterialTheme.typography.labelMedium)
                        Text("${level / 100.0} dB", style = MaterialTheme.typography.labelMedium, color = bandAccent)
                    }
                    Slider(
                        value = level.toFloat().coerceIn(minMb, maxMb),
                        onValueChange = { newVal ->
                            val updated = config.bandLevelsMb.toMutableList()
                            while (updated.size <= i) updated.add(0)
                            updated[i] = newVal.toInt()
                            onConfigChange(config.copy(equalizerEnabled = true, presetName = "Custom", bandLevelsMb = updated))
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = bandAccent,
                            activeTrackColor = bandAccent
                        ),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mono Audio Downmix", style = MaterialTheme.typography.titleSmall)
                    Text("Combines left and right channels", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.monoAudioEnabled,
                    onCheckedChange = { onConfigChange(config.copy(monoAudioEnabled = it)) }
                )
            }

            HorizontalDivider()
            Text("Smart Audio Processing", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dialogue Clarity (2.4 kHz)", style = MaterialTheme.typography.titleSmall)
                    Text("Peaking EQ boost (+4.5 dB) for clear speech", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.dialogueClarityEnabled,
                    onCheckedChange = { onConfigChange(config.copy(dialogueClarityEnabled = it)) },
                    modifier = Modifier.testTag("eq_dialogue_clarity_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart Loudness Normalization", style = MaterialTheme.typography.titleSmall)
                    Text("Smooth AGC leveling across quiet & loud scenes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.audioNormalizationEnabled,
                    onCheckedChange = { onConfigChange(config.copy(audioNormalizationEnabled = it)) },
                    modifier = Modifier.testTag("eq_normalization_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hum Filter & Noise Gate", style = MaterialTheme.typography.titleSmall)
                    Text("90 Hz high-pass rumble filter + quiet-floor gate", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = config.noiseReductionEnabled,
                    onCheckedChange = { onConfigChange(config.copy(noiseReductionEnabled = it)) },
                    modifier = Modifier.testTag("eq_noise_reduction_switch")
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
