package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.MediaItemModel
import com.example.playback.SubtitleGenerationState
import com.example.playback.SubtitleLanguageOption
import com.pdplayer.core.PdSubtitleCueItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSubtitleGeneratorContent(
    currentItem: MediaItemModel?,
    generationState: SubtitleGenerationState,
    isOnDeviceSpeechSupported: Boolean,
    availableStorageMb: Long,
    onStartGeneration: (MediaItemModel, String) -> Unit,
    onCancelGeneration: () -> Unit,
    onRequestLanguagePack: (String) -> Unit,
    onApplyCues: (List<PdSubtitleCueItem>, String) -> Unit,
    onExportSrt: () -> Unit,
    onExportVtt: () -> Unit,
    onResetError: () -> Unit,
    onCloseSheet: () -> Unit
) {
    var selectedLangTag by rememberSaveable { mutableStateOf(SubtitleLanguageOption.ENGLISH.tag) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Offline Zero-Cost Speech Engine",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isOnDeviceSpeechSupported) {
                        "Android 13+ on-device speech recognizer available (~45-80 MB per optional language pack). No paid API or cloud upload."
                    } else {
                        "Local adaptive VAD speech segmenter ready (0 MB download). Android 13+ offline STT is unavailable on this OS, so speech-timestamped draft cues will be created for editing."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Free device storage: $availableStorageMb MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Text("Language", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubtitleLanguageOption.entries.forEach { option ->
                FilterChip(
                    selected = selectedLangTag == option.tag,
                    onClick = { selectedLangTag = option.tag },
                    label = { Text(option.label) }
                )
            }
        }

        if (isOnDeviceSpeechSupported) {
            OutlinedButton(
                onClick = { onRequestLanguagePack(selectedLangTag) },
                modifier = Modifier.testTag("ai_sub_download_pack_button")
            ) {
                Text("Download Offline Language Pack (~45-80 MB)")
            }
        }

        when (generationState) {
            is SubtitleGenerationState.Idle -> {
                Button(
                    onClick = {
                        if (currentItem != null) {
                            onStartGeneration(currentItem, selectedLangTag)
                        }
                    },
                    enabled = currentItem != null && !currentItem.isPrivate && !currentItem.isNetworkStream,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_sub_generate_button")
                ) {
                    Text(
                        when {
                            currentItem == null -> "No Active Video"
                            currentItem.isPrivate -> "Disabled for Private Vault"
                            currentItem.isNetworkStream -> "Local Files Only"
                            else -> "Generate Subtitles Locally"
                        }
                    )
                }
            }

            is SubtitleGenerationState.Running -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = generationState.stage,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    LinearProgressIndicator(
                        progress = { generationState.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "${(generationState.progressFraction * 100).toInt()}% • Segments found: ${generationState.processedSegments}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onCancelGeneration,
                        modifier = Modifier.testTag("ai_sub_cancel_button")
                    ) {
                        Text("Cancel Generation")
                    }
                }
            }

            is SubtitleGenerationState.Completed -> {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Generated ${generationState.cues.size} cues",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = generationState.notes,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Saved locally: ${generationState.savedSrtFile.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onApplyCues(generationState.cues, "AI Subtitles ($selectedLangTag)")
                            onCloseSheet()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_sub_apply_button")
                    ) { Text("Apply to Video") }
                    OutlinedButton(onClick = onExportSrt) { Text("Export .SRT") }
                    OutlinedButton(onClick = onExportVtt) { Text("Export .VTT") }
                }
                TextButton(
                    onClick = {
                        if (currentItem != null) {
                            onStartGeneration(currentItem, selectedLangTag)
                        }
                    }
                ) {
                    Text("Regenerate")
                }
            }

            is SubtitleGenerationState.Error -> {
                Text(
                    text = generationState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (currentItem != null) {
                                onStartGeneration(currentItem, selectedLangTag)
                            }
                        }
                    ) { Text("Retry") }
                    TextButton(onClick = onResetError) { Text("Dismiss") }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
