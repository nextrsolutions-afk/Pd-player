# PD Player — Security Architecture & Controls Report

## 1. Private Media Vault Cryptographic Design (V3 Envelope Encryption)

```
+-------------------------------------------------------------------+
|                     Android Keystore (Hardware/TEE)               |
|  - Alias: pd_player_vault_master_wrap_v3 (AES-256-GCM, random IV) |
|  - Alias: pd_player_biometric_gate_v1 (BIOMETRIC_STRONG bound)    |
+-------------------------------------------------------------------+
          | wrap/unwrap 32-byte DEK
          | AAD = "PDW3" || version(3) || fileUuid
          v
+-------------------------------------------------------------------+
|                  Room PrivateMediaEntity (Metadata)               |
|  - fileUuid, wrappedKeyHex, wrapIvHex, ivHex (8B noncePrefix)     |
|  - encryptionScheme = "AES_GCM_DEK_V3", chunkSizeBytes = 262144   |
+-------------------------------------------------------------------+
          | per-file random DEK + 8B noncePrefix || 4B chunkIndex
          | AAD = version(3) || uuidLen || fileUuid || chunkIdx || len || isFinal
          v
+-------------------------------------------------------------------+
|             Encrypted File (filesDir/private_vault/*.enc)         |
|  [Chunk 0 Ciphertext + 16B Tag][Chunk 1 Ciphertext + 16B Tag]...  |
+-------------------------------------------------------------------+
```

### Key Properties
1. **Per-File Unique DEK**: `VaultCrypto.generatePerFileDekBytes()` draws a fresh 256-bit AES key from `SecureRandom` per media file.
2. **Randomized Master-Key Wrapping**: `AndroidKeyStoreKeyProvider.getOrCreateVaultMasterWrapKey()` generates `pd_player_vault_master_wrap_v3` with randomized Keystore IVs enabled (`setRandomizedEncryptionRequired` stays default `true`). Each `wrapFileDek` binds `fileUuid` in AAD (`"PDW3" + version + fileUuid`).
3. **Chunked Authenticated Streaming**: Each 256 KiB plaintext chunk uses a unique 12-byte GCM nonce (`8-byte noncePrefix || 32-bit chunkIndex`) under that file's DEK, with AAD authenticating `(version=3, fileUuid, chunkIndex, plaintextChunkLength, isFinalChunk)` so chunk reordering, cross-file splicing, truncation, and last-chunk extension fail GCM verification.
4. **Crash-Safe Staging & Migration**: `moveToVault()` and `migrateLegacyVaultFiles()` encrypt to `.enc.tmp`, call `fd.sync()`, verify every chunk of the staged `.enc.tmp` before atomic `renameTo()` and Room commit, clean orphaned `.tmp` files on unlock/migration, and zeroize DEK/plaintext buffers (`VaultCrypto.zeroize`) + `fileDek.destroy()`.
5. **Mid-Stream Access Enforcement & Playback-Lock Coupling**: `VaultEncryptedDataSource.read()` re-verifies `isVaultUnlocked()` on every read, zeroizing cached plaintext buffers and throwing `IOException`. In addition, `PdPlayerViewModel` and `PlaybackController.stopAndClearPrivatePlayback()` immediately pause, stop, and clear `ExoPlayer` (`PdPlayerController.clearCurrentMedia()`) whenever `isVaultUnlocked` transitions `false`, preventing buffered frames/audio from continuing after lock.
6. **Hardware Biometric Binding**: `pd_player_biometric_gate_v1` requires `AUTH_BIOMETRIC_STRONG` (API 30+) and `setInvalidatedByBiometricEnrollment(true)` (API 24+). `PrivateVaultScreen` and `PdPlayerApp` wrap the cipher in `BiometricPrompt.CryptoObject`, exercise it in `PrivacyVaultManager.verifyBiometricCryptoAndUnlock()` (resetting invalidated keys safely), and surface hardware biometric errors cleanly to fall back to PIN.
7. **PIN Derivation & Lockout**: PINs and recovery phrases are salted (`16B` CSPRNG) and derived with `PBKDF2WithHmacSHA256` at `210,000` iterations, compared via `MessageDigest.isEqual`, and protected by persistent exponential lockout (`5 -> 30s`, `6 -> 60s`, `7 -> 120s`, `8+ -> 300s`).
8. **Discreet Access & Irreversible Uninstall Limitation**: Public Vault promos and lock buttons are absent from Home and `TopAppBar`; owner entry is under **Settings → Privacy & Storage**. Because Android Keystore keys and `private_vault/` are excluded from backups, uninstalling or clearing app data permanently destroys access to unexported encrypted media.

---

## 2. Local Wi-Fi Transfer Server Controls

- **Explicit Control & Honest Unencrypted HTTP Disclosure**: Started/stopped manually by the user; confirmation dialog, active server warning banner (`wifi_http_disclosure_banner`), and the served HTML portal (`buildIndexHtml`) all explicitly disclose that LAN transfer uses **unencrypted HTTP** (the session token authenticates LAN requests, but does not TLS-encrypt media traffic).
- **Per-Session Authentication**: Generates a 24-byte `SecureRandom` hex token (`48` chars) per `start()`; requires `?token=<t>` or `Authorization: Bearer <t>` verified via constant-time `MessageDigest.isEqual` (`401 Unauthorized` otherwise).
- **Private Media Isolation**: Explicitly filters `!it.isPrivate && !it.isNetworkStream && it.uri.scheme != "pdvault"`.
- **Bounded Resources**: `Semaphore(8)` concurrent connection cap (`503`), bounded request-line and header parsing (`MAX_LINE_BYTES=8192`, `MAX_HEADERS=64` returning `414` / `431`), sliding-window per-IP rate limiting (`120 req/min` default -> `429`, bounded `1024` IP slots), auto-expiry (`15 min` default TTL -> `410`), and Wi-Fi/site-local LAN IPv4 prioritization.
- **Path, Method & Range Hygiene**: Allows strictly `GET` and `HEAD` (`405`), URL-decodes and rejects null bytes, backslashes, `..` traversal, and non-matching routes (`403`), verifies stream readability before writing headers (`404`), and validates single/suffix byte ranges (`416` on malformed, multi-range, or out-of-bounds offsets).

---

## 3. Platform Manifest, Backup, Share & Window Security

- **Backup Disabled**: `android:allowBackup="false"`, plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml` for `private_vault`, `recently_deleted`, `datastore`, and Room `pd_player_local.db*`.
- **Non-Exported Internals**: `PdPlaybackService` and `FileProvider` both declare `android:exported="false"`.
- **Scoped File Sharing**: `file_paths.xml` limits `FileProvider` strictly to `shared_media/`. `FileOperationsManager.buildShareIntent` throws `IllegalArgumentException` on private/vault items.
- **Transport Policy**: `network_security_config.xml` sets global `<base-config cleartextTrafficPermitted="false">` with loopback (`localhost` / `127.0.0.1`) permitted only for local diagnostics/tests.
- **Screen Capture Protection (`FLAG_SECURE`)**: `PdPlayerApp` sets `WindowManager.LayoutParams.FLAG_SECURE` whenever lock-screen privacy is enabled, App Lock is locked, the Private Vault screen is active, or `currentItem?.isPrivate == true`.
- **No Sensitive Logging**: Neither PINs, recovery phrases, session tokens, DEKs, nor private vault filenames are logged. `ActivityLogger.sanitizeDetails()` scrubs `Bearer` tokens, `token=`, `pin:`, `passphrase=`, and `pdvault://` URIs before writing to Room `activity_logs`.

---

## 4. Backup Encryption, Least-Privilege Permissions & Cloud Opt-Out

- **Encrypted App Archives (`.pdbak` / `PDBK_V1`)**: `AppBackupManager` derives a 256-bit AES key via `PBKDF2WithHmacSHA256` (`210,000` iterations, 16-byte random salt) and encrypts JSON payloads with AES-256-GCM (12-byte random IV, header envelope bound as AAD) plus SHA-256 payload verification. Strictly **excludes** PIN hashes, recovery phrases, lockout counters, Android Keystore keys, temp caches, and Private Vault media.
- **Separate Portable Vault Export (`.pdvaultbak` / `PDVB_V1`)**: Opt-in only when the Private Vault is already unlocked; re-encrypts vault content under an explicit passphrase and rejects cross-type import with `.pdbak`. Standard `restoreBackup()` captures a pre-restore safety snapshot and executes Room updates inside `database.withTransaction` with deterministic rollback on error.
- **Least-Privilege Local File Access**: Uses Android's zero-permission `PickMultipleVisualMedia`, `OpenMultipleDocuments`, and `OpenDocumentTree` alongside existing media permissions (`READ_MEDIA_VIDEO`/`READ_MEDIA_AUDIO`). Broad permissions such as `READ_MEDIA_IMAGES` and `MANAGE_EXTERNAL_STORAGE` are intentionally omitted.
- **Cloud Accounts Opted Out**: Google Drive & Google Photos OAuth were explicitly declined by the user; no Google Sign-In/Drive/Photos APIs, tokens, or simulated cloud accounts exist. `PrivacyCenterScreen` discloses `"Google Drive & Google Photos: Disabled (Opted Out)"`.

---

# Security Summary

- **External Intent URI Gate**: `PdPlayerViewModel.isSafeExternalPlayableUri()` validates incoming external `ACTION_VIEW` URIs before resolution or playback, rejecting `pdvault://` URIs, canonical paths inside internal `filesDir`/`cacheDir`/`dataDir`, and internal `FileProvider` `private_vault`/`backups` routes.
- **Backup Memory & Header Validation**: `AppBackupManager` enforces bounded streaming reads (`64 MiB` for `.pdbak`, `128 MiB` for `.pdvaultbak`), validates exact salt (`16B`), IV (`12B`), and PBKDF2 iteration ranges (`10,000..500,000`), and zeroizes temporary plaintext payload buffers immediately after JSON encoding/decoding.
- **Share Staging Confinement**: `FileOperationsManager.sanitizeShareFileName()` normalizes filenames (collapsing `..`, stripping non-allowlisted characters and leading dots) and verifies canonical containment inside `cacheDir/shared_media/` before issuing a `FileProvider` URI, while blocking `pdvault://` / private items.
- **Local HTTP Server & Log Hygiene**: `WifiTransferServer` clears active state before closing `ServerSocket` on `stop()`, strips CR/LF and control characters from client request metadata, and sets `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, and `Content-Security-Policy` headers. `ActivityLogger.sanitizeDetails()` strips control characters alongside token/PIN/`pdvault://` redaction.

## PoC Verification

Each remediated safeguard is covered by an automated JVM/Robolectric verification test that reproduces the blocked input vector and asserts rejection or confinement:

1. **External Private URI Rejection (`PlaybackAndSecurityRegressionTest`)**: Supplies `pdvault://item/42`, `file://${filesDir}/private_vault/secret.enc`, `file://${cacheDir}/cached_secret.mp4`, and `content://${packageName}.fileprovider/private_vault/...` & `.../backups/...` URIs to `PdPlayerViewModel.isSafeExternalPlayableUri()` and confirms all return `false`, while `content://media/...` and `https://...` return `true`.
2. **Oversized/Corrupt Backup Header Rejection (`PersonalManagerAndBackupTest`)**: Feeds forged `.pdbak` envelopes with an invalid PBKDF2 iteration count (`5`) and a truncated IV (`2B`) into `AppBackupManager.verifyAndPreviewBackup()` and verifies deterministic rejection before cipher initialization.
3. **Share Staging Path Confinement (`PlaybackAndSecurityRegressionTest` & `SecurityManifestAndXmlTest`)**: Stages a traversal filename (`../../..//evil..mp4`) through `FileOperationsManager.sanitizeShareFileName()` and `buildShareIntent()`, confirming no `..` segments remain and `FileProvider` URI remains scoped inside `shared_media/`, while `pdvault://` throws `IllegalArgumentException`.
4. **HTTP Response Headers & Clean Server Stop (`WifiServerSecurityTest`)**: Fetches the local Wi-Fi portal index via loopback HTTP and verifies `Referrer-Policy: no-referrer`, `Content-Security-Policy: default-src 'none'...`, and `isRunning == false` with `errorMessage == null` after `stop()`.
5. **Audit Log Control-Character Scrubbing (`PlaybackAndSecurityRegressionTest`)**: Passes `"\r\nFAKE_STATUS=SUCCESS token=abc123"` to `ActivityLogger.sanitizeDetails()` and confirms CR/LF stripping and `[REDACTED]` replacement.
