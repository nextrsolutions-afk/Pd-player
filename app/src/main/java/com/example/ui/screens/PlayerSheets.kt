package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.vault.PinVerificationResult
import com.example.domain.model.DecoderMode
import com.example.domain.model.PlaybackTrackInfo
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SubtitleStyleConfig
import com.example.playback.toApp
import com.example.playback.toCore
import com.pdplayer.ui.PdSpeedRepeatAndSleepSheet
import com.pdplayer.ui.PdSubtitleSyncAndStyleSheet
import com.pdplayer.ui.PdTrackAndDecoderSheet

@Composable
fun TrackAndDecoderSheet(
    audioTracks: List<PlaybackTrackInfo>,
    subtitleTracks: List<PlaybackTrackInfo>,
    decoderMode: DecoderMode,
    activeDecoderName: String,
    isHardwareDecoder: Boolean?,
    onSelectAudio: (PlaybackTrackInfo) -> Unit,
    onSelectSubtitle: (PlaybackTrackInfo) -> Unit,
    onDisableSubtitles: () -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onSelectDecoder: (DecoderMode) -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    PdTrackAndDecoderSheet(
        audioTracks = audioTracks.map { it.toCore() },
        subtitleTracks = subtitleTracks.map { it.toCore() },
        decoderMode = decoderMode.toCore(),
        activeDecoderName = activeDecoderName,
        isHardwareDecoder = isHardwareDecoder,
        onSelectAudio = { onSelectAudio(it.toApp()) },
        onSelectSubtitle = { onSelectSubtitle(it.toApp()) },
        onDisableSubtitles = onDisableSubtitles,
        onPickExternalSubtitle = onPickExternalSubtitle,
        onSelectDecoder = { onSelectDecoder(it.toApp()) },
        onOpenSubtitleSettings = onOpenSubtitleSettings,
        onDismiss = onDismiss
    )
}

@Composable
fun SubtitleSyncAndStyleSheet(
    style: SubtitleStyleConfig,
    currentDelayMs: Long,
    externalSubtitleLabel: String?,
    onDelayChange: (Long) -> Unit,
    onStyleChange: (SubtitleStyleConfig) -> Unit,
    onReapplyEncoding: (String) -> Unit,
    onPickSubtitleFile: () -> Unit,
    onDismiss: () -> Unit
) {
    PdSubtitleSyncAndStyleSheet(
        style = style.toCore(),
        currentDelayMs = currentDelayMs,
        externalSubtitleLabel = externalSubtitleLabel,
        onDelayChange = onDelayChange,
        onStyleChange = { onStyleChange(it.toApp()) },
        onReapplyEncoding = onReapplyEncoding,
        onPickSubtitleFile = onPickSubtitleFile,
        onDismiss = onDismiss
    )
}

@Composable
fun SpeedRepeatAndSleepSheet(
    currentSpeed: Float,
    repeatMode: RepeatModeOption,
    sleepRemainingSec: Int?,
    onSelectSpeed: (Float) -> Unit,
    onSelectRepeat: (RepeatModeOption) -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    PdSpeedRepeatAndSleepSheet(
        currentSpeed = currentSpeed,
        repeatMode = repeatMode.toCore(),
        sleepRemainingSec = sleepRemainingSec,
        onSelectSpeed = onSelectSpeed,
        onSelectRepeat = { onSelectRepeat(it.toApp()) },
        onStartSleepTimer = onStartSleepTimer,
        onCancelSleepTimer = onCancelSleepTimer,
        onDismiss = onDismiss
    )
}

@Composable
fun PlaybackPinUnlockDialog(
    onVerify: suspend (String) -> PinVerificationResult,
    onUnlocked: () -> Unit,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock Playback Controls") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter your PD Player PIN to unlock playback controls.")
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it; error = null },
                    label = { Text("PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("playback_pin_input")
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            var triggerCheck by remember { mutableStateOf(false) }
            LaunchedEffect(triggerCheck) {
                if (triggerCheck) {
                    verifying = true
                    when (val res = onVerify(pin)) {
                        is PinVerificationResult.Success -> onUnlocked()
                        is PinVerificationResult.Invalid -> {
                            val left = (5 - res.failedAttempts).coerceAtLeast(0)
                            error = if (left > 0) "Incorrect PIN ($left attempts left before lockout)"
                            else "Incorrect PIN"
                        }
                        is PinVerificationResult.LockedOut -> {
                            error = "Too many attempts. Try again in ${res.remainingSeconds}s."
                        }
                    }
                    verifying = false
                    triggerCheck = false
                }
            }
            Button(
                onClick = { triggerCheck = true },
                enabled = pin.isNotBlank() && !verifying
            ) { Text("Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
