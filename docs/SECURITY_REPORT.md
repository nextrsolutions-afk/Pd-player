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
2. **Randomized Master-Key Wrapping**: `AndroidKeyStoreKeyProvider.getOrCreateVaultMasterWrapKey()` generates `pd_player_vault_master_wrap_v3` without disabling `setRandomizedEncryptionRequired`. Each `wrapFileDek` lets Keystore produce a random 12-byte GCM IV and binds `fileUuid` in AAD (`"PDW3" + version + fileUuid`).
3. **Chunked Authenticated Streaming**: Each 256 KiB plaintext chunk uses a unique 12-byte GCM nonce (`8-byte noncePrefix || 32-bit chunkIndex`) under that file's DEK, with AAD authenticating `(version=3, fileUuid, chunkIndex, plaintextChunkLength, isFinalChunk)` so chunk reordering, cross-file splicing, truncation, and last-chunk extension all fail GCM tag verification.
4. **Crash-Safe Staging & Migration**: `moveToVault()` and `migrateLegacyVaultFiles()` encrypt to `.enc.tmp`, call `fd.sync()`, verify every chunk of the staged `.enc.tmp` in memory before atomic `renameTo()` and Room commit (never deleting the source encrypted file until verified & committed), clean up orphaned `.tmp` files on startup/migration, and zeroize plaintext/DEK byte arrays (`VaultCrypto.zeroize`) + destroy transient `SecretKeySpec` handles (`fileDek.destroy()`) in `finally`/`close()`.
5. **Mid-Stream Access Enforcement**: `VaultEncryptedDataSource.read()` re-verifies `isVaultUnlocked()` on every read call, immediately zeroizing cached decrypted chunks and throwing `IOException` if the vault is locked mid-playback, and closes file descriptors safely on legacy CTR initialization failures.
6. **Hardware Biometric Binding**: `pd_player_biometric_gate_v1` requires `AUTH_BIOMETRIC_STRONG` (API 30+) and `setInvalidatedByBiometricEnrollment(true)` (API 24+). `PrivateVaultScreen` wraps the cipher in `BiometricPrompt.CryptoObject` and `PrivacyVaultManager.verifyBiometricCryptoAndUnlock()` exercises the authenticated cipher before setting `isVaultUnlocked` (no unauthenticated UI bypass exists).
7. **PIN Derivation & Lockout**: PINs and recovery phrases are salted (`16B` CSPRNG) and derived with `PBKDF2WithHmacSHA256` at `210,000` iterations, compared via `MessageDigest.isEqual`, and protected by persistent exponential lockout (`5 -> 30s`, `6 -> 60s`, `7 -> 120s`, `8+ -> 300s`).

---

## 2. Local Wi-Fi Transfer Server Controls

- **Explicit Control & Cleartext Disclosure**: Started/stopped manually by the user; UI explicitly warns that local Wi-Fi transfer uses **unencrypted HTTP** (session tokens authenticate access on the LAN, but do not encrypt transport traffic).
- **Per-Session Authentication**: Generates a 24-byte `SecureRandom` hex token (`48` chars) per `start()`; requires `?token=<t>` or `Authorization: Bearer <t>` verified via constant-time `MessageDigest.isEqual` (`401 Unauthorized` otherwise).
- **Private Media Isolation**: Explicitly filters `!it.isPrivate && !it.isNetworkStream && it.uri.scheme != "pdvault"`.
- **Bounded Resources**: `Semaphore(8)` concurrent connection cap (`503 Service Unavailable`), bounded request-line and header parsing (`MAX_LINE_BYTES=8192`, `MAX_HEADERS=64` returning `414 URI Too Long` / `431 Request Header Fields Too Large`), sliding-window per-IP rate limiting (`120 req/min` default -> `429 Too Many Requests`, bounded `1024` IP slots), auto-expiry (`15 min` default TTL -> `410 Gone`), and Wi-Fi/site-local LAN IPv4 prioritization.
- **Path, Method & Range Hygiene**: Allows strictly `GET` and `HEAD` (`405`), URL-decodes and rejects null bytes, backslashes, `..` traversal, and non-matching routes (`403 Forbidden`), verifies stream readability before writing `200`/`206` headers (`404 Not Found`), and parses single byte ranges (`416 Range Not Satisfiable` on multi-range, malformed, or out-of-bounds offsets).

---

## 3. Platform Manifest, Backup, Share & Window Security

- **Backup Disabled**: `android:allowBackup="false"`, plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml` for `private_vault`, `recently_deleted`, `datastore`, and Room `pd_player_local.db*`.
- **Non-Exported Internals**: `PdPlaybackService` and `FileProvider` both declare `android:exported="false"`.
- **Scoped File Sharing**: `file_paths.xml` limits `FileProvider` strictly to `shared_media/`. `FileOperationsManager.buildShareIntent` throws `IllegalArgumentException` if invoked on a private/vault item.
- **Transport Policy**: `network_security_config.xml` sets global `<base-config cleartextTrafficPermitted="false">` with loopback (`localhost` / `127.0.0.1`) permitted only for local HTTP diagnostics/loopback tests.
- **Screen Capture Protection (`FLAG_SECURE`)**: `PdPlayerApp` sets `WindowManager.LayoutParams.FLAG_SECURE` whenever lock-screen privacy is enabled, App Lock is locked, the Private Vault screen is active, or the active media item has `isPrivate == true`.
- **No Sensitive Logging**: Neither PINs, recovery phrases, session tokens, DEKs, nor private vault filenames are emitted via `Log` calls.
