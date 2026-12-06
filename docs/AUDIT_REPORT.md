# PD Player — Workspace Audit & Upgrade Report

## 1. Scope & Baseline Notes

- **Inspected Root**: `/app/applet` (multi-module Gradle project: `:app`, `:pdplayer-core`, `:pdplayer-ui`, `:pdplayer-sample`).
- **Source of Truth**: All workspace source files, manifests, XML configurations, Room v5 schema/migrations (`MIGRATION_1_2`..`MIGRATION_4_5`), Gradle version catalog, and test suites on disk. (Note: `/app/applet` has no `.git` history or push credentials; all changes reside locally on disk.)

---

## 2. Summary of Issues Audited, Preserved & Upgraded

### 2.1 Private Vault Cryptography, Playback Coupling & Discreet Access
| Finding | Risk / Impact | Resolution |
| --- | --- | --- |
| Legacy V2 `AES_GCM_CHUNKED_V2` shared key & weak AAD; legacy V1 CTR files on disk | Cross-file nonce/key risk | Preserved `VaultCrypto.SCHEME_GCM_DEK_V3` per-file DEKs + randomized Keystore AES-256-GCM wrapping key (`pd_player_vault_master_wrap_v3`) + crash-safe `migrateLegacyVaultFiles()` |
| Locking vault/app paused nothing in `ExoPlayer`, leaving up to 50s buffered private media active | Buffered private frames/audio could continue briefly after lock | Added `PdPlayerController.clearCurrentMedia()` (`:pdplayer-core`) and `PlaybackController.stopAndClearPrivatePlayback()`, invoked automatically in `PdPlayerViewModel` when `isVaultUnlocked` transitions `false`, on `lockVault()`, and on foreground lock timeout |
| `BiometricPrompt.AuthenticationCallback` ignored non-canceled error callbacks | Hardware lockout or sensor errors failed silently | Added `onAuthenticationError` feedback in both `PrivateVaultScreen` and `PdPlayerApp` App-Lock prompts |
| Prominent `Vault` button on Home hero, `quick_vault` pill, and `TopAppBar` Lock icon exposed Vault publicly | Visual exposure of hidden vault entry | Removed public Vault/Lock buttons from Home and `TopAppBar`; owner access remains discreet via **Settings → Privacy & Storage → Manage Private Vault & PIN** |
| Reinstall / app-data wipe implications understated in setup copy | Users could expect backup recovery of excluded vault files | Updated `PrivateVaultScreen` copy to state clearly that unexported encrypted media cannot survive uninstall or app data clear |

### 2.2 Local Wi-Fi Transfer Server (`WifiTransferServer.kt`)
| Finding | Risk / Impact | Resolution |
| --- | --- | --- |
| Tokenized LAN server lacked visible unencrypted-HTTP notice once running and in the served HTML portal | Users could mistake session token authentication for TLS encryption | Preserved full hardening (`401`, `403`, `410`, `414`, `416`, `429`, `431`, `503`, private vault exclusion) and added prominent **Unencrypted HTTP** banners in both the active Wi-Fi card (`NetworkAndTrashScreens.kt`) and `buildIndexHtml()` (`WifiTransferServer.kt`) |

### 2.3 Navigation, Settings Hierarchy, Home UX & Theme Accessibility
- **Categorized Settings Hierarchy (`SettingsScreen.kt`)**: Replaced the long vertical card list with 6 structured categories across two groups (*Player & Experience* and *Privacy, Storage & Network*), plus direct Audio FX entry, live state summaries, instant keyword filtering (`settings_search_input`), adaptive two-pane List-Detail mode on `>= 680.dp` tablets, and `BackHandler` drill-down navigation on compact screens.
- **Home Screen Polish (`LibraryScreens.kt`)**: Replaced duplicate `Continue Watching` + `Recently Played` lists with a single context-aware **`Continue Watching & Resume`** strip featuring thumbnails, bottom progress indicators, and remaining/elapsed time; kept quick actions focused on public media tools (`Videos`, `Music`, `Equalizer`, `Favorites`, `LAN & Stream`, `Trash`).
- **M3 Color Semantic Roles & Contrast (`Color.kt`, `Theme.kt`)**: Separated `tertiary` (Favorites/accents) from `error` (destructive deletes/warnings) across all 5 themes (`Midnight Cinema`, `AMOLED Pure Black`, `Crimson Studio`, `Oceanic Teal`, `Daylight Light`) and populated complete `onSecondaryContainer` / `onTertiary` / `onError` / `outlineVariant` contrast pairs.

### 2.4 Manifest, Backup, FileProvider & Platform Stability
- Preserved `android:allowBackup="false"`, `backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml` (`shared_media/`), `network_security_config.xml` (cleartext disabled globally except loopback diagnostics), `FLAG_SECURE`, non-blocking coroutines, and `Build.VERSION_CODES.Q` (`API 29+`) MediaStore guards for `minSdk = 24`.

### 2.5 Playback Preferences Runtime Wiring & Settings Completion
| Finding | Impact | Resolution |
| --- | --- | --- |
| `screenTimeoutOverrideSeconds` persisted in DataStore but had no Settings UI control and `PdVideoPlayerView` kept `FLAG_KEEP_SCREEN_ON` permanently whenever enabled even while paused | Screen stayed awake indefinitely on pause regardless of timeout preference | Added `screenTimeoutOverrideSeconds` to `PdPlaybackUiConfig` (`PdPlayerModels.kt` / `PdCoreMappers.kt`), replaced static `DisposableEffect` flag hold in `PdVideoPlayerView` with a pause-aware `LaunchedEffect` timeout handler (preserving active playback keep-screen-on and clearing immediately on exit), and added **Paused Screen Timeout** chips (`Follow System`, `30s`, `1m`, `2m`, `5m`) under **Settings → Playback & Decoder** |
| `autoPlayNext` persisted and toggled in Settings but never read by `PdPlayerController`, `PlaybackController`, or `PdPlaybackService` | Queued media always auto-advanced even when disabled | Added `autoPlayNext` to `PdPlayerConfig`, `PdPlayerController.setAutoPlayNext()`, and synchronized `ExoPlayer.pauseAtEndOfMediaItems = !autoPlayNext && repeatMode != Player.REPEAT_MODE_ONE` across both `:pdplayer-core` and `PdPlaybackService` |
| `lowMemoryMode` existed in `:pdplayer-core` (`DefaultLoadControl`) but was omitted in `PlaybackController` and hardcoded in `PdPlaybackService` | Standard `15s/50s` buffers were always allocated even when Low-Memory Buffer Mode was enabled | Synced `AppContainer.lowMemoryMode` from `PreferencesRepository` in `PdPlayerApplication` and `PdPlayerViewModel`, configured `DefaultLoadControl` dynamically (`8s/20s` / `5s` back-buffer when enabled), and cleared `imageLoader.memoryCache` when activated |
| `batterySaverMode` persisted and toggled in Settings with zero runtime consumers | No power-saving behavior applied | Added `batterySaverMode` to `PdPlayerConfig` / `PdPlaybackUiConfig`, throttled `PdPlayerController` idle/playing ticker wakeups when enabled (while keeping A-B repeat accurate), and added `preferHardwareOnAuto` to `PdCoreMediaCodecSelector` / `PdRenderersFactory` to prefer hardware decoders on `AUTO` |
| `longPressSpeedMultiplier` used at runtime (`PdVideoPlayerView`) had no multiplier selector in Settings | Users were locked to the `2.0x` default unless edited programmatically | Added **Long-Press Speed Multiplier** chips (`1.5x`, `2.0x`, `2.5x`, `3.0x`) under **Settings → Gestures & Kids Lock** when long-press speed is enabled |

### 2.6 Personal File Manager, Storage Manager, Encrypted Backup & Privacy Center
| Capability | Implementation & Safeguards |
| --- | --- |
| Local File Management (`FilesScreen` / `PersonalFileManager`) | Unified browser for Videos, Photos (via zero-permission `PickMultipleVisualMedia`), Audio, Documents (`OpenMultipleDocuments` & `MediaStore.Downloads` API 29+), and SAF folders (`OpenDocumentTree` with persisted bookmark hydration), with search, sort, Grid/List toggle, metadata inspector, safe rename/copy/share (`confirmBeforeSharingFiles`), Photo Picker/SAF read-only bookmark cleanup on delete, and Favorites. |
| Storage Manager (`StorageManagerScreen` / `StorageManager`) | `StatFs` device metrics, itemized app-managed storage (thumbnails, shared cache, temp cache, trash, backups, aggregate-only Private Vault size, Room DB+WAL/SHM), Cache/Trash cleanup, configurable cache limit auto-trim on launch (`maxCacheLimitMb`), and retention toggles. |
| Encrypted Backup & Restore (`BackupRestoreScreen` / `AppBackupManager`) | AES-256-GCM + PBKDF2-HMAC-SHA256 (210k iterations) + SHA-256 `.pdbak` archives with bounded streaming reads (`64 MiB` / `128 MiB` archive size caps), salt/IV/KDF range checks, plaintext buffer zeroization, verification preview, pre-restore snapshot, transactional Room restore + rollback, and separate opt-in `.pdvaultbak` portable vault export/import. |
| Privacy & Activity Diagnostics (`PrivacyCenterScreen`, `ActivityDiagnosticsScreen`, `ActivityLogger`) | Permission audit panel, system app-settings shortcut, explicit `"Google Drive & Google Photos: Disabled (Opted Out)"` notice, Room v5 `activity_logs` audit trail with CR/LF control-char stripping and token/PIN/`pdvault://` redaction. |

### 2.7 Video Playback Repair, Lifecycle State & Performance Optimization
| Finding | Root Cause / Risk | Resolution |
| --- | --- | --- |
| Black/broken video frame under Compose transforms & navigation | Default `SurfaceView` in `PlayerView(ctx)` clips or blacks out during `graphicsLayer` zoom/pan/rotation andCompose navigation transitions; old `player` surface lingered on dispose | Added `pd_texture_player_view.xml` (`app:surface_type="texture_view"`, `app:keep_content_on_player_reset="false"`) and `onRelease = { view -> view.player = null }` in `PdVideoPlayerView.kt` |
| Rapid tap / queue switch race & stale `itemsByUri` map | Concurrent `playMedia()` calls overwrote `ExoPlayer.setMediaItems()` and cleared `itemsByUri` too early; `MediaController` connect hung without timeout or disconnect cleanup | Serialized `PdPlayerController.playMedia()` (`playMediaJob?.cancel()`) and `PlaybackController.playMedia()` (`preparePlayJob?.cancel()`), added `6s` connect timeout, and registered `MediaController.Listener.onDisconnected` with `detachExternalPlayerIfSame()` |
| Duplicate `AudioEffect` session handles | Both `PdPlaybackService` and `PlaybackController.coreController` attached `Equalizer`/`BassBoost`/`Virtualizer` to the same `audioSessionId` | Added `PdPlayerConfig.manageAudioEffects` (`false` in `PlaybackController`) so only `PdPlaybackService` binds system audio effects |
| Decoder override clobbered on service startup | `PdPlaybackService.onCreate()` reset `container.activeDecoderMode` after an explicit playback decoder selection | Preserved explicit selection via `AppContainer.hasExplicitDecoderOverride` and removed the service overwrite |
| Spinner/error/SW recovery & PiP edge cases | Switching to `SOFTWARE` after a codec error did not always resume playback; loading spinner stayed active on `ENDED`/`IDLE`; empty `sourceRect` failed `PictureInPictureParams` | Added `PdPlaybackLifecycleState` + `hasRenderedFirstFrame`, updated `setDecoderMode()`/`retry()` to resume from error states, gated `player_loading_indicator` on active buffering/preparing without error, and guarded empty `sourceRect` in `buildPdPipParams()` |
| Library UI recomputation overhead & minimal Home UX | Selection/snackbar changes re-sorted/re-categorized the entire library; Home needed spacious visual gallery access | Narrowed `_libraryState` into `.map { ... }.distinctUntilChanged()` slices in `PdPlayerViewModel`; kept `Videos` + picked `Images` (`HomePhotoGridTile` + full-screen `Dialog` viewer) prominent on Home |

### 2.8 URI Validation, Network & Backup Hardening
- **External `ACTION_VIEW` URI Gate (`PdPlayerViewModel.isSafeExternalPlayableUri`)**: Rejects `pdvault://` URIs, canonical paths inside `filesDir`/`cacheDir`/`dataDir`, and internal `FileProvider` `private_vault`/`backups` routes before opening or playing external intents; routes opened files to `AudioPlayer` or `VideoPlayer` by resolved `MediaType`.
- **Share Path Confinement (`FileOperationsManager.sanitizeShareFileName`)**: Collapses consecutive `..`, strips invalid characters/leading dots, and verifies `canonicalPath.startsWith(sharedDir.canonicalPath + File.separator)` before staging into `shared_media/`.
- **Wi-Fi Server Race & Headers (`WifiTransferServer`)**: Clears `isRunning` before closing `ServerSocket` in `stop()`, strips control chars in `lastClientInfo`, and adds `Referrer-Policy: no-referrer` and `Content-Security-Policy` headers.

---

## 3. Feature Status Overview

- **Preserved & Verified**: Full `:pdplayer-core` & `:pdplayer-ui` modularity, `:pdplayer-sample` demo app, MediaStore + SAF library + Personal File Manager (`FilesScreen`), Home gallery (`Videos` + picked `Images`), Storage Manager (`StorageManagerScreen`), Encrypted App & Portable Vault Backup (`BackupRestoreScreen`), Privacy & Permissions Center (`PrivacyCenterScreen`), Activity Diagnostics (`ActivityDiagnosticsScreen`), Room v5 (`MIGRATION_1_2`..`MIGRATION_4_5`), Media3 `ExoPlayer` + `MediaSessionService`, HW/SW/AUTO codec selector, MX gestures + Kids Lock + Screen Lock + PiP + Mini Player, 5-band Equalizer + Audio FX, external subtitle engine + offline subtitle generator + scene detection, AES-256-GCM V3 Private Vault, Network stream validator (`http`/`https`/`rtsp`), Local Wi-Fi Transfer server + QR code.
- **Intentional Limitations & User Opt-Outs**:
  - **Google Drive & Google Photos**: Intentionally disabled per explicit user opt-out (`set_up_oauth` declined); no Drive/Photos APIs, OAuth tokens, or simulated cloud listings are present.
  - `smb://`, `rtmp://`, `udp://`, `rtp://` remain explicitly rejected by `NetworkStreamValidator` without third-party native protocol plugins.
  - Binary DVD VobSub (`.idx` / MPEG-PS `.sub`) bitmaps are rejected cleanly with user guidance.
  - Proprietary bundled FFmpeg decoder extensions are not packaged; SW mode prioritizes platform software codecs (`c2.android.*` / `OMX.google.*`).
