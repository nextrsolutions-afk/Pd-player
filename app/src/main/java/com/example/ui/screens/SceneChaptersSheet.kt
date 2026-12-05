package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.example.playback.SceneDetectionState
import com.pdplayer.ui.PdFormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SceneChaptersSheet(
    state: SceneDetectionState,
    sceneDetectionEnabled: Boolean,
    currentPositionMs: Long,
    onStartScan: (forceRescan: Boolean) -> Unit,
    onCancelScan: () -> Unit,
    onJumpToTimestamp: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Smart Scene Timeline", style = MaterialTheme.typography.titleLarge)
                if (sceneDetectionEnabled && state is SceneDetectionState.Completed) {
                    OutlinedButton(onClick = { onStartScan(true) }) {
                        Text("Rescan")
                    }
                }
            }

            if (!sceneDetectionEnabled) {
                Text(
                    text = "Scene detection is turned off in Settings → Playback & Decoder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                when (state) {
                    is SceneDetectionState.Idle -> {
                        Text(
                            text = "Analyze keyframes locally to build a clickable visual chapter timeline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { onStartScan(false) },
                            modifier = Modifier.testTag("scene_start_scan_button")
                        ) {
                            Text("Detect Scenes Locally")
                        }
                    }

                    is SceneDetectionState.Disabled -> {
                        Text(
                            text = "Scene detection is currently disabled in Settings.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    is SceneDetectionState.Running -> {
                        Text(
                            text = "Scanning keyframes (${(state.progressFraction * 100).toInt()}%) • Scenes found: ${state.detectedCount}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        LinearProgressIndicator(
                            progress = { state.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = onCancelScan,
                            modifier = Modifier.testTag("scene_cancel_scan_button")
                        ) {
                            Text("Cancel")
                        }
                    }

                    is SceneDetectionState.Completed -> {
                        Text(
                            text = "${state.chapters.size} scenes detected${if (state.fromCache) " (cached)" else ""} • Tap a thumbnail to jump",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(state.chapters, key = { it.index }) { chapter ->
                                val isNear = kotlin.math.abs(currentPositionMs - chapter.timestampMs) < 5_000L
                                Card(
                                    shape = RoundedCornerShape(12.dp),
                                    elevation = CardDefaults.cardElevation(defaultElevation = if (isNear) 4.dp else 1.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isNear) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .width(148.dp)
                                        .clickable {
                                            onJumpToTimestamp(chapter.timestampMs)
                                            onDismiss()
                                        }
                                        .testTag("scene_chapter_card_${chapter.index}")
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                                .background(Color.Black),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (chapter.thumbnailFile != null && chapter.thumbnailFile.exists()) {
                                                Image(
                                                    painter = rememberAsyncImagePainter(chapter.thumbnailFile),
                                                    contentDescription = "Scene ${chapter.index}",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Default.Movie,
                                                    contentDescription = null,
                                                    tint = Color.White.copy(alpha = 0.7f)
                                                )
                                            }
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.72f),
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(6.dp)
                                            ) {
                                                Text(
                                                    text = PdFormatUtils.formatDuration(chapter.timestampMs),
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Scene ${chapter.index}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is SceneDetectionState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Button(onClick = { onStartScan(true) }) {
                            Text("Retry Scene Scan")
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
