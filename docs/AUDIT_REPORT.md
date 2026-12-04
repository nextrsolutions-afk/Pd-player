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
| `markBiometricSuccess()` accepted unauthenticated unlock calls | Potential programmatic bypass of `CryptoObject` gate | Removed `markBiometricSuccess()` completely; biometric unlock now goes strictly through `verifyBiometricCryptoAndUnlock(cipher)` backed by Android Keystore `BIOMETRIC_STRONG` key (`pd_player_biometric_gate_v1`) |
| PIN brute-force had no persistent exponential backoff | Unlimited offline/local UI guessing | Added persistent `failed_pin_attempts` + `pin_lockout_until_ms` in DataStore (`30s / 60s / 120s / 300s` from 5th failure) |
| Active `VaultEncryptedDataSource` only checked lock state during `open()` and left legacy CTR init error/buffer paths unzeroized | Locked vault or CTR init failures risked unclosed descriptors / lingering plaintext/DEK key handles | Added `isVaultUnlocked()` check inside `read(...)`, `try/catch` file-descriptor cleanup in legacy CTR `open()`, and deterministic `VaultCrypto.zeroize(...)` + `SecretKey.destroy()` across V3 encrypt/migrate/decrypt/stream `finally`/`close()` blocks |

### 2.2 Local Wi-Fi Transfer Server (`WifiTransferServer.kt`)
| Finding | Risk / Impact | Resolution |
| --- | --- | --- |
| Server lacked session authentication, bounded parsing/concurrency, IP rate limiting, and explicit line-limit rejection | Any LAN client could enumerate/fetch shared files, send >8 KiB headers/paths, or trigger cellular IP selection | Enforced 24-byte CSPRNG `sessionToken` (`MessageDigest.isEqual`) via `Authorization: Bearer` or `?token=` (`401`), `Semaphore(8)` concurrency cap (`503`), per-IP sliding-window rate limiter (`429`) with bounded tracked-IP table (`1024`), 15m TTL auto-expiry (`410`), explicit `414` (oversized request line) & `431` (oversized/excessive headers), URL-decoded path validation (`403`), pre-header stream readability checks (`404`), RFC `Range` validation (`416`), `pdvault://` / `isPrivate` exclusion, Wi-Fi/site-local LAN IPv4 prioritization, and HTTP security headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Cache-Control: no-store`) |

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

### 2.5 Build Hygiene, CI Compatibility, API 24 Support & SDK Unification
- Fixed GitHub CI failure (`DefaultSdkProvider.java:170` `UnsupportedOperationException` on `PdPlayerControllerTest`): upgraded `/.github/workflows/android-ci.yml` from JDK 17 to Temurin JDK 21 (required by Robolectric 4.16.1 targeting SDK 36) and structured explicit 6-stage CI (dependency resolution, compilation across all modules, unit/Robolectric tests with `--continue`, multi-module lint including `:pdplayer-sample`, debug APK assembly, and report/APK artifact upload).
- Unified `:app`'s `PlaybackController` onto `:pdplayer-core`'s `PdPlayerController` (`coreController`) via `externalPlayerProvider`, eliminating duplicate `Player.Listener`, track parsing, 250ms ticker, A-B repeat, sleep timer, and frame-step code while preserving `MediaSessionService` binding and Room persistence.
- Guarded `MediaStore.MediaColumns.RELATIVE_PATH` and `IS_PENDING` writes/updates with `Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q` across `PdVideoFrameAndAudioTools`, `FileOperationsManager`, and `PrivacyVaultManager` so API 24–28 devices do not throw `IllegalArgumentException`.
- Removed unused `secrets` and `google-services` Gradle plugins/properties/classpath artifacts from the offline-first build while preserving `:app`'s `applicationId` (`com.aistudio.pdplayer.kxmzqr`), `namespace` (`com.example`), and AI Studio signing configuration.

---

## 3. Feature Status Overview

- **Implemented & Wired**: Video & Audio library (MediaStore + SAF picker + `.nomedia` hidden folder toggle + duplicate detection + Trash/Recently Deleted recovery), Media3 `ExoPlayer` + `MediaSessionService` foreground/background playback, Hardware/Software/Auto `MediaCodecSelector`, MX-style gestures (brightness, volume, horizontal seek, double-tap seek/play-pause, pinch-to-zoom, long-press speed, subtitle swipe), Kids Lock, Screen Lock (with optional PIN lock), Picture-in-Picture (`PictureInPictureParams` + RemoteActions), 5-band Equalizer + Bass Boost + Virtualizer + PCM Treble/Volume Boost/Mono/Balance, external subtitle parser (`SRT/VTT/ASS/SSA/SMI/MPL/SUB/TXT` -> WebVTT with delay & encoding selection), Private Vault (AES-256-GCM V3 envelope encryption), Network streams (`http`/`https`/`rtsp`) + Local Wi-Fi Share HTTP server + offline QR generation, plus reusable `:pdplayer-core` & `:pdplayer-ui` SDK and `:pdplayer-sample`.
- **Intentional Limitations**:
  - `smb://`, `rtmp://`, `udp://`, `rtp://` URLs are rejected explicitly by `NetworkStreamValidator` because stock Media3 build lacks SMB/FFmpeg native protocol modules.
  - Binary DVD VobSub (`.idx` / MPEG-PS `.sub`) bitmaps are rejected cleanly with guidance instead of failing silently.
  - Software decoding falls back/prioritizes platform SW codecs (`c2.android.*` / `OMX.google.*`); proprietary bundled FFmpeg decoder extensions are not packaged.
