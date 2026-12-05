package com.example.ui.screens

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.data.local.vault.PinVerificationResult
import com.example.domain.model.MediaItemModel
import com.example.domain.model.PrivacyConfig
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.launch
import javax.crypto.Cipher

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateVaultScreen(
    privacyConfig: PrivacyConfig,
    isVaultUnlocked: Boolean,
    privateItems: List<MediaItemModel>,
    allLibraryItems: List<MediaItemModel>,
    onBack: () -> Unit,
    onSetupPin: (String, String?) -> Unit,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onResetPinWithRecovery: suspend (String, String) -> Boolean,
    onPrepareBiometricCipher: () -> Cipher?,
    onBiometricCryptoSuccess: (Cipher?) -> Boolean,
    onLockVault: () -> Unit,
    onPlayPrivateItem: (MediaItemModel) -> Unit,
    onMoveIntoVault: (MediaItemModel) -> Unit,
    onExportFromVault: (Long) -> Unit,
    onDeletePrivateItem: (Long) -> Unit
) {
    val context = LocalContext.current
    var showImportPicker by remember { mutableStateOf(false) }
    var biometricNotice by remember { mutableStateOf<String?>(null) }

    val biometricAvailable = remember(context) {
        val bm = BiometricManager.from(context)
        bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun launchBiometricPrompt() {
        val activity = context as? FragmentActivity ?: return
        val cipher = onPrepareBiometricCipher()
        if (cipher == null) {
            biometricNotice = "Hardware biometric key was reset or unavailable. Please unlock with your PIN."
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val unlocked = onBiometricCryptoSuccess(result.cryptoObject?.cipher)
                    if (!unlocked) {
                        biometricNotice = "Biometrics changed on this device. Unlock using your PIN."
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        biometricNotice = errString.toString()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock PD Private Vault")
            .setSubtitle("Hardware-verified biometrics required to access AES-256 encrypted media")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    Column(modifier = Modifier.fillMaxSize().testTag("private_vault_screen")) {
        TopAppBar(
            title = { Text("Private Vault") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (isVaultUnlocked && privacyConfig.hasPinConfigured) {
                    IconButton(onClick = { showImportPicker = true }, modifier = Modifier.testTag("vault_add_btn")) {
                        Icon(Icons.Default.Add, contentDescription = "Encrypt media into vault")
                    }
                    IconButton(onClick = onLockVault, modifier = Modifier.testTag("vault_lock_btn")) {
                        Icon(Icons.Default.Lock, contentDescription = "Lock vault")
                    }
                }
            }
        )

        if (!privacyConfig.hasPinConfigured) {
            VaultSetupPinView(onSetupPin = onSetupPin)
        } else if (!isVaultUnlocked) {
            VaultLockedPinView(
                biometricAvailable = biometricAvailable && privacyConfig.biometricEnabled,
                biometricNotice = biometricNotice,
                onVerifyPin = onVerifyPin,
                onResetPinWithRecovery = onResetPinWithRecovery,
                onLaunchBiometric = ::launchBiometricPrompt
            )
        } else {
            // Unlocked Vault Contents
            if (privateItems.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_vault_shield_1796376694175),
                        contentDescription = "Private Vault",
                        modifier = Modifier.size(120.dp).clip(RoundedCornerShape(24.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("Encrypted Vault Is Empty", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Files moved here are encrypted with AES-256-GCM (Android Keystore) inside app-private storage, excluded from system MediaStore and cloud backups. Export items back to your library before uninstalling or clearing app data.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { showImportPicker = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Move Media Into Vault")
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 80.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(privateItems, key = { it.vaultEntityId ?: it.id }) { item ->
                        val vId = item.vaultEntityId ?: return@items
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onPlayPrivateItem(item) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${item.mediaType} • ${FormatUtils.formatSize(item.sizeBytes)} • AES-256 Encrypted",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onPlayPrivateItem(item) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Play encrypted media")
                                }
                                IconButton(onClick = { onExportFromVault(vId) }) {
                                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Export back to library")
                                }
                                IconButton(onClick = { onDeletePrivateItem(vId) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete permanently", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportPicker) {
        AlertDialog(
            onDismissRequest = { showImportPicker = false },
            title = { Text("Select Media to Encrypt") },
            text = {
                if (allLibraryItems.isEmpty()) {
                    Text("No device media items found.")
                } else {
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        items(allLibraryItems.take(50), key = { it.uri.toString() }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMoveIntoVault(item)
                                        showImportPicker = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(FormatUtils.formatSize(item.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showImportPicker = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun VaultSetupPinView(onSetupPin: (String, String?) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_vault_shield_1796376694175),
            contentDescription = "Vault security",
            modifier = Modifier.size(110.dp).clip(RoundedCornerShape(22.dp)),
            contentScale = ContentScale.Crop
        )
        Text("Set Up Private Vault PIN", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Protect hidden media with PBKDF2-hashed PIN & authenticated AES-256-GCM file encryption. Vault files use hardware Android Keystore keys and are excluded from backups—uninstalling or wiping app data permanently removes unexported vault files.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it; error = null },
            label = { Text("Create PIN (min 4 digits)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_setup_pin_input")
        )
        OutlinedTextField(
            value = confirmPin,
            onValueChange = { confirmPin = it; error = null },
            label = { Text("Confirm PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_setup_confirm_input")
        )
        OutlinedTextField(
            value = recovery,
            onValueChange = { recovery = it },
            label = { Text("Recovery Secret Phrase (recommended)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_setup_recovery_input")
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(
            onClick = {
                when {
                    pin.length < 4 -> error = "PIN must be at least 4 characters"
                    pin != confirmPin -> error = "PINs do not match"
                    else -> onSetupPin(pin, recovery)
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("vault_setup_submit_btn")
        ) {
            Text("Enable Private Vault")
        }
    }
}

@Composable
fun VaultLockedPinView(
    biometricAvailable: Boolean,
    onVerifyPin: suspend (String) -> PinVerificationResult,
    onResetPinWithRecovery: suspend (String, String) -> Boolean,
    onLaunchBiometric: () -> Unit,
    biometricNotice: String? = null,
    title: String = "Private Vault Locked"
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showRecovery by remember { mutableStateOf(false) }

    LaunchedEffect(biometricAvailable) {
        if (biometricAvailable) onLaunchBiometric()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_vault_shield_1796376694175),
            contentDescription = "Locked",
            modifier = Modifier.size(110.dp).clip(RoundedCornerShape(22.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        biometricNotice?.let { notice ->
            Text(notice, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it; error = null },
            label = { Text("Enter PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_unlock_pin_input")
        )
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                scope.launch {
                    when (val res = onVerifyPin(pin)) {
                        is PinVerificationResult.Success -> error = null
                        is PinVerificationResult.Invalid -> {
                            val left = (5 - res.failedAttempts).coerceAtLeast(0)
                            error = if (left > 0) "Invalid PIN ($left attempts before temporary lockout)"
                            else "Invalid PIN"
                        }
                        is PinVerificationResult.LockedOut -> {
                            error = "Too many attempts. Try again in ${res.remainingSeconds}s."
                        }
                    }
                }
            },
            enabled = pin.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("vault_unlock_submit_btn")
        ) {
            Text("Unlock")
        }
        if (biometricAvailable) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onLaunchBiometric, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Fingerprint, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Unlock with Biometrics")
            }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { showRecovery = true }) {
            Text("Forgot PIN? Recover without exposing media")
        }
    }

    if (showRecovery) {
        var phrase by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var recError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showRecovery = false },
            title = { Text("Reset PIN via Recovery Phrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Private files remain locked until you sign in with your new PIN.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it; recError = null },
                        label = { Text("Recovery Secret Phrase") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it; recError = null },
                        label = { Text("New PIN (min 4 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    recError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPin.length < 4) {
                            recError = "PIN must be at least 4 characters"
                        } else {
                            scope.launch {
                                val ok = onResetPinWithRecovery(phrase, newPin)
                                if (ok) showRecovery = false else recError = "Recovery phrase incorrect or not set"
                            }
                        }
                    }
                ) { Text("Reset PIN") }
            },
            dismissButton = { TextButton(onClick = { showRecovery = false }) { Text("Cancel") } }
        )
    }
}
