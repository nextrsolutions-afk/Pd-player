# PD Player — Workspace Audit & Repair Report

## 1. Scope & Baseline Notes

- **Inspected Root**: `/app/applet` (multi-module Gradle project: `:app`, `:pdplayer-core`, `:pdplayer-ui`, `:pdplayer-sample`).
- **Source of Truth**: All workspace source files, manifests, XML configurations, Room schema/migrations, Gradle version catalog, and test suites on disk.
- **Git History Limitation (Unverified / Category C)**: The container workspace does not contain a `.git` directory, so `git diff` against remote commit `dc78e2f8ed8fc0504c17d42eab20897c13a80797` on `main` could not be computed locally. All findings below are derived from direct inspection of every module and file on disk.

---

## 2. Summary of Issues Found & Resolved

### 2.1 Private Vault Cryptography & Lifecycle
| Finding | Risk / Impact | Resolution |
| --- | --- | --- |
| Legacy V2 `AES_GCM_CHUNKED_V2` shared one Android Keystore GCM key across files with `setRandomizedEncryptionRequired(false)` and omitted `fileUuid` & plaintext chunk length from AAD | Cross-file nonce/key reuse risk, weak chunk-boundary / truncation binding | Added `VaultCrypto.SCHEME_GCM_DEK_V3`: unique CSPRNG 256-bit per-file DEK wrapped by Android Keystore AES-256-GCM master key (`pd_player_vault_master_wrap_v3`) with randomized Keystore IVs enabled; V3 AAD binds `fileUuid`, `chunkIndex`, `plaintextChunkLength`, and `isFinalChunk` |
| Legacy V1 (`AES_CTR_V1`) & V2 files remained on disk unless manually converted | Old ciphertext weaker than V3 envelope encryption | Added crash-safe atomic `migrateLegacyVaultFiles()` staging to `.enc.tmp`, calling `fd.sync()`, running full V3 integrity verification before rename & Room `updatePrivateMedia`, cleaning orphaned `.tmp` files first |
| `markBiometricSuccess()` accepted UI callback alone | Weak cryptographic binding for biometric unlock | Added Android Keystore `BIOMETRIC_STRONG` key (`pd_player_biometric_gate_v1`) with `setInvalidatedByBiometricEnrollment(true)`, bound via `BiometricPrompt.CryptoObject(cipher)` and verified in `verifyBiometricCryptoAndUnlock(cipher)` |
| PIN brute-force had no persistent exponential backoff | Unlimited offline/local UI guessing | Added persistent `failed_pin_attempts` + `pin_lockout_until_ms` in DataStore (`30s / 60s / 120s / 300s` from 5th failure) |
| Active `VaultEncryptedDataSource` only checked lock state during `open()` | Locked vault during pause/background allowed cached-chunk reads until next `open()` | Added `isVaultUnlocked()` check inside `read(...)`, throwing `IOException` and zeroizing cached plaintext buffers (`VaultCrypto.zeroize(...)`) + `dek.destroy()` on `close()` |

### 2.2 Local Wi-Fi Transfer Server (`WifiTransferServer.kt`)
| Finding | Risk / Impact | Resolution |
| --- | --- | --- |
| Server exposed LAN HTTP endpoints without session authentication, unbounded threads, no IP rate cap, and weak path checks | Any LAN client could enumerate/fetch shared files, traverse paths, or exhaust memory/sockets | Enforced 24-byte CSPRNG `sessionToken` checked in constant time (`MessageDigest.isEqual`) via `Authorization: Bearer` or `?token=` (`401`), `Semaphore(8)` concurrency cap (`503`), per-IP sliding-window rate limiter (`429`), 15m TTL auto-expiry (`410`), strict URL-decoded path validation (`403`), RFC-style `Range` validation (`416`), HTML escaping, `pdvault://` / `isPrivate` exclusion, and HTTP security headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Cache-Control: no-store`) |

### 2.3 Manifest, Backup, FileProvider & Network Hardening
- **`AndroidManifest.xml`**: `android:allowBackup="false"`, `PdPlaybackService` `android:exported="false"`, `FileProvider` `android:exported="false"` with `android:grantUriPermissions="true"`.
- **`backup_rules.xml` & `data_extraction_rules.xml`**: Explicitly exclude `private_vault/`, `recently_deleted/`, `datastore/`, and `pd_player_local.db` (`-wal`/`-shm`) from both cloud backup and D2D transfer.
- **`file_paths.xml`**: Scoped strictly to `shared_media/` under cache and files directories (never root or `private_vault`).
- **`FileOperationsManager.buildShareIntent`**: Rejects `isPrivate` / `pdvault://` URIs (`IllegalArgumentException`) and stages `file://` media exclusively inside `cacheDir/shared_media/`.
- **`network_security_config.xml`**: Enforces HTTPS by default (`cleartextTrafficPermitted="false"`), allowing local loopback `localhost` / `127.0.0.1` for local server tests/diagnostics.

### 2.4 Stability, Threading, State Restoration & UI Screen Protection
- Removed `runBlocking` in `PdPlaybackService.onCreate` (uses reactive `preferencesFlow.collect` in `serviceScope`) and in `PlaybackController.attachExternalSubtitle` (suspending + `withContext(Dispatchers.IO)`).
- Added `SavedStateHandle` persistence in `PdPlayerViewModel` (`pd_search_query` and `pd_last_media_uri`, never storing private `pdvault://` URIs).
- Enforced `WindowManager.LayoutParams.FLAG_SECURE` when `lockScreenPrivacyEnabled`, App Lock locked state, Private Vault route, or `currentItem?.isPrivate == true`.

### 2.5 Build Hygiene & Modular Extraction
- Removed unused `secrets` and `google-services` Gradle plugins/properties/classpath artifacts from the offline-first build.
- Extracted reusable modules `:pdplayer-core`, `:pdplayer-ui`, and `:pdplayer-sample` while preserving `:app`'s `applicationId` (`com.aistudio.pdplayer.kxmzqr`), `namespace` (`com.example`), AI Studio signing configuration, and full MX Player-style feature set.
- Fixed Android Lint findings in `:pdplayer-core`: explicit `MediaExtractor.SAMPLE_FLAG_*` -> `MediaCodec.BUFFER_FLAG_*` mapping in `PdVideoFrameAndAudioTools` and `@OptIn(UnstableApi::class)` on `PdAudioEffectController.attachToSession`.

---

## 3. Feature Status Overview

- **Implemented & Wired**: Video & Audio library (MediaStore + SAF picker + `.nomedia` hidden folder toggle + duplicate detection + Trash/Recently Deleted recovery), Media3 `ExoPlayer` + `MediaSessionService` foreground/background playback, Hardware/Software/Auto `MediaCodecSelector`, MX-style gestures (brightness, volume, horizontal seek, double-tap seek/play-pause, pinch-to-zoom, long-press speed, subtitle swipe), Kids Lock, Screen Lock (with optional PIN lock), Picture-in-Picture (`PictureInPictureParams` + RemoteActions), 5-band Equalizer + Bass Boost + Virtualizer + PCM Treble/Volume Boost/Mono/Balance, external subtitle parser (`SRT/VTT/ASS/SSA/SMI/MPL/SUB/TXT` -> WebVTT with delay & encoding selection), Private Vault (AES-256-GCM V3 envelope encryption), Network streams (`http`/`https`/`rtsp`) + Local Wi-Fi Share HTTP server + offline QR generation, plus reusable `:pdplayer-core` & `:pdplayer-ui` SDK and `:pdplayer-sample`.
- **Intentional Limitations**:
  - `smb://`, `rtmp://`, `udp://`, `rtp://` URLs are rejected explicitly by `NetworkStreamValidator` because stock Media3 build lacks SMB/FFmpeg native protocol modules.
  - Binary DVD VobSub (`.idx` / MPEG-PS `.sub`) bitmaps are rejected cleanly with guidance instead of failing silently.
  - Software decoding falls back/prioritizes platform SW codecs (`c2.android.*` / `OMX.google.*`); proprietary bundled FFmpeg decoder extensions are not packaged.
