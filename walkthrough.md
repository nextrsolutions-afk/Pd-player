# Security Summary

PD Player enforces defense-in-depth across local storage, encrypted private media, local network sharing, backup archives, and Android platform boundaries:

1. **Private Vault Storage & Key Management** (`PrivacyVaultManager`, `VaultCrypto`, `VaultEncryptedDataSource`):
   - Media moved into Private Vault is stored exclusively inside `filesDir/private_vault` (protected with `.nomedia` and excluded from Android auto-backup / device transfer via `backup_rules.xml` and `data_extraction_rules.xml`).
   - File contents use Version 3 authenticated chunked encryption (`AES/GCM/NoPadding`) with a per-file random 256-bit data encryption key (`DEK`) wrapped by an Android Keystore AES-GCM master wrapping key, and every chunk binds index and stream AAD tags to prevent chunk reordering or truncation.
   - PIN verification uses `PBKDF2WithHmacSHA256` (210,000 iterations), constant-time digest comparison (`MessageDigest.isEqual`), persistent monotonic lockout delays across failed attempts, and hardware-backed `BiometricPrompt.CryptoObject` validation.
   - Encrypted playback streams directly via `pdvault://` (`VaultEncryptedDataSource`) only while `isVaultUnlocked` is true and immediately halts and clears queue metadata if the vault locks or playback stops (`PdPlaybackService`, `PlaybackController.stopAndClearPrivatePlayback`).

2. **Encrypted Backup & Restore** (`AppBackupManager`):
   - `.pdbak` application backups and `.pdvaultbak` portable vault backups are encrypted with `AES/GCM/NoPadding` using `PBKDF2WithHmacSHA256` key derivation, AAD-bound envelope metadata, SHA-256 payload digest verification, and bounded read sizes (`MAX_APP_BACKUP_BYTES`, `MAX_VAULT_BACKUP_BYTES`).
   - Standard backups strictly exclude PIN hashes, Keystore key material, and Private Vault media. Database restoration runs inside `RoomDatabase.withTransaction` with a rollback snapshot on failure.

3. **Local Wi-Fi HTTP Transfer Server** (`WifiTransferServer`):
   - Server access is gated behind a 24-byte `SecureRandom` session token validated in constant time via `Authorization: Bearer` header or `token` query parameter, with a 15-minute session auto-expiration timer and strict opt-in sharing (Private Vault items and network streams are excluded).
   - Hardened HTTP parser enforces request line/header count bounds (`414`/`431`), per-IP fixed-window rate limiting (`429`), semaphore concurrency caps (`503`), validated `Range` headers (`416`), HTML output encoding (`&`, `<`, `>`, `"`, `'`), and strict security response headers (`Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`).

4. **Platform & File Operations Hygiene** (`AndroidManifest.xml`, `FileOperationsManager`, `network_security_config.xml`):
   - `android:allowBackup="false"`, `android:usesCleartextTraffic="true"` restricted explicitly in `network_security_config.xml` (blocking plaintext outside loopback/LAN ranges where needed), and single non-exported component configuration for internal receivers (`RECEIVER_NOT_EXPORTED`) and `FileProvider` (`file_paths.xml`).
   - `FileOperationsManager.moveToTrashOrDelete` rolls back staged Trash recovery copies (`rollbackStagedTrash`) whenever `DocumentsContract.deleteDocument` or pre-R `ContentResolver.delete` declines deletion.

## PoC Verification

All security and regression controls were verified via automated local unit and Robolectric tests (`:app:testDebugUnitTest` and `:pdplayer-core:testDebugUnitTest`):

- **Vault Cryptography, Lockout & Playback Isolation** (`PlaybackAndVaultRobolectricTest`, `PlaybackAndSecurityRegressionTest`):
  - Verified wrong PINs trigger persistent exponential lockout counters, tampered chunk ciphertexts fail GCM authentication, and `pdvault://` playback immediately clears when the vault locks or stops.
- **Wi-Fi HTTP Server Boundary Tests** (`WifiServerSecurityTest`):
  - Verified unauthenticated requests and wrong tokens are rejected (`401`), path traversal attempts (`..`) are blocked (`403`), oversized headers/URIs fail (`414`/`431`), out-of-bounds `Range` headers return `416`, and excessive burst traffic triggers `429`.
- **Backup Integrity, Tampering & Manifest Policy Checks** (`PersonalManagerAndBackupTest`, `SecurityManifestAndXmlTest`):
  - Verified wrong passphrase or tampered `.pdbak` ciphertext is rejected without altering existing Room tables or DataStore preferences, and verified `AndroidManifest.xml`, `backup_rules.xml`, and `data_extraction_rules.xml` exclude sensitive directories.
