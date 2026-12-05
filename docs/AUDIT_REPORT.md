# PD Player — Workspace Audit & Upgrade Report

## 1. Scope & Baseline Notes

- **Inspected Root**: `/app/applet` (multi-module Gradle project: `:app`, `:pdplayer-core`, `:pdplayer-ui`, `:pdplayer-sample`).
- **Verified Upstream State**: Branch `main` on `nextrsolutions-afk/Pd-player`, latest remote commit `95b4e5658fa3db21d9ca4190b66602046ee45e40` (`Update codebase and run full CI verification`), GitHub Actions run `47506552644` (`completed` / `success`). Because `/app/applet` has no `.git` directory or push credentials, all audit upgrades are applied locally on disk.
- **Source of Truth**: All workspace source files, manifests, XML configurations, Room schema/migrations, Gradle version catalog, and test suites on disk.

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

---

## 3. Feature Status Overview

- **Preserved & Verified**: Full `:pdplayer-core` & `:pdplayer-ui` modularity, `:pdplayer-sample` demo app, MediaStore + SAF library + hidden folders + duplicate detection + Trash recovery, Media3 `ExoPlayer` + `MediaSessionService` foreground/background service, HW/SW/AUTO codec selector, MX gestures + Kids Lock + Screen Lock + PiP + Mini Player, 5-band Equalizer + Bass Boost + Virtualizer + PCM Treble/Volume Boost/Mono/Balance, external subtitle conversion + encoding + sync delay, AES-256-GCM V3 Private Vault, Network stream validator (`http`/`https`/`rtsp`), Local Wi-Fi Transfer server + QR code.
- **Intentional Limitations**:
  - `smb://`, `rtmp://`, `udp://`, `rtp://` remain explicitly rejected by `NetworkStreamValidator` without third-party native protocol plugins.
  - Binary DVD VobSub (`.idx` / MPEG-PS `.sub`) bitmaps are rejected cleanly with user guidance.
  - Proprietary bundled FFmpeg decoder extensions are not packaged; SW mode prioritizes platform software codecs (`c2.android.*` / `OMX.google.*`).
