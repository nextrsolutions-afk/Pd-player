# PD Player — Multi-Module Architecture & Modularization Report

## 1. Module Dependency Graph

```
        +-------------------+          +-------------------+
        |       :app        |          |  :pdplayer-sample |
        | Full PD Player    |          | Minimal SDK Demo  |
        | Room/Vault/Wi-Fi  |          | Local/HTTPS/Subs  |
        +---------+---------+          +---------+---------+
                  |                              |
                  |  implementation              | implementation
                  v                              v
        +-------------------+          +-------------------+
        |   :pdplayer-ui    |--------->|  :pdplayer-core   |
        | Compose Player UI |   api    | Headless Media3   |
        | Sheets / Gestures |          | AudioFX/Sub/Codec |
        +-------------------+          +-------------------+
```

---

## 2. Module Responsibilities

### `:pdplayer-core` (`com.pdplayer.core`)
Zero UI, zero Room, zero Vault, zero Activity dependencies. Provides reusable playback primitives:
- **`PdPlayerModels.kt`**: SDK-public immutable models (`PdMediaItem`, `PdPlaybackState`, `PdDecoderMode`, `PdAspectRatioMode`, `PdRepeatMode`, `PdTrackInfo`, `PdDecoderTelemetry`, `PdAudioFxConfig`, `PdAudioEffectCapabilities`, `PdGestureConfig`, `PdSubtitleStyleConfig`, `PdPlaybackUiConfig` including `screenTimeoutOverrideSeconds`/`batterySaverMode`, `PdPlayerConfig` including `lowMemoryMode`/`autoPlayNext`/`batterySaverMode`), sealed `PdPlayerError` (`SourceError`, `DecoderError`, `NetworkError`, `UnexpectedError`), and `PdPlayerEvent` (`PlaybackStarted`, `PlaybackEnded`, `DecoderInitialized`, `ErrorOccurred`, `FrameStepped`).
- **`PdPlayerController.kt`**: Headless lifecycle-managed Media3 controller supporting standalone in-process `ExoPlayer` creation (`ensurePlayer()`), external `Player` / `MediaController` attachment (`attachExternalPlayer()` or async `externalPlayerProvider` with initial state sync), external decoder telemetry synchronization (`updateExternalVideoDecoderTelemetry` / `updateExternalAudioDecoderTelemetry` / `updateExternalVideoFormatTelemetry`), `autoPlayNext` (`pauseAtEndOfMediaItems`), `batterySaverMode` (adaptive position ticker & hardware codec preference), speed clamping (`0.25f..4.0f`), frame-step calculation, A-B repeat loop, sleep timer, track selection, external subtitle attach/delay, audio processor + Android AudioEffect binding, `clearCurrentMedia()` buffer-safe stop/reset, and explicit `release()`.
- **`PdDecoderSelector.kt`**: `PdCoreMediaCodecSelector` (AUTO / HARDWARE / SOFTWARE codec ordering, optional `preferHardwareOnAuto` for battery-conscious mode, plus `isHardwareCodecName` / `getSupportedHardwareDecodersSummary`) and `open class PdCoreRenderersFactory`.
- **`PdAudioEffectEngine.kt`**: `PdBalanceAndBoostAudioProcessor` (PCM-16 mono downmix, stereo L/R balance, treble shelf, soft-clipped volume boost) and `PdAudioEffectController` (`Equalizer`, `BassBoost`, `Virtualizer`).
- **`PdSubtitleEngine.kt`**: `PdSubtitleConverter` (`SRT`, `VTT`, `ASS/SSA`, `SMI`, `MPL`, `SUB`, `TXT` -> WebVTT with timestamp shifting) and `PdSubtitleEngine` (file format detection, binary VobSub `.idx`/`.sub` rejection, encoding transcoding).
- **`PdVideoFrameAndAudioTools.kt`**: Frame capture to MediaStore Pictures and direct AAC/M4A track extraction to MediaStore Music, with `Build.VERSION_CODES.Q` (`API 29+`) guards for `RELATIVE_PATH`/`IS_PENDING` supporting `minSdk = 24`.

### `:pdplayer-ui` (`com.pdplayer.ui`)
Depends strictly on `api(project(":pdplayer-core"))`, Material 3, Media3 UI, and Coil (zero `:app` or database imports):
- **`PdVideoPlayerView.kt`**: Reusable MX-style video player surface with `PlayerView` integration, clickable top-bar `HW`/`SW`/`AUTO` decoder pill (`player_decoder_pill`), side vertical Brightness (left edge) and Volume (right edge) HUD meters (`MxVerticalLevelHud`), left/right double-tap skip indicators (`-10s`/`+10s`), top floating long-press speed pill, horizontal seek scrub preview pill, clickable remaining-time duration toggle (`player_duration_toggle`), `Auto / Landscape / Portrait` activity orientation lock toggle alongside 90° canvas rotation, grouped bottom action pills (`MxPlayerActionPill`), non-overlapping animated subtitle positioning, brightness/volume/seek/pinch-zoom/pan/long-press/subtitle-height gestures, Screen Lock & Kids Lock (ripple effects + 4-corner/long-press unlock), Picture-in-Picture params + `RemoteAction` broadcast controls (`ContextCompat.RECEIVER_NOT_EXPORTED`), error retry / SW-decoder fallback card, and optional `pinUnlockDialog` composable slot.
- **`PdAudioPlayerView.kt`**: Reusable Material 3 audio player view with queue bottom sheet, album art loader (`ImageLoader?` + `Painter?` fallback), shuffle/repeat/speed controls.
- **`PdPlayerSheets.kt`**: Reusable bottom sheets (`PdTrackAndDecoderSheet`, `PdSubtitleSyncAndStyleSheet`, `PdSpeedRepeatAndSleepSheet`).
- **`PdFormatUtils.kt`**: Duration formatting helper.

### `:app` (`com.example` / `applicationId = com.aistudio.pdplayer.kxmzqr`)
Consumes `:pdplayer-core` and `:pdplayer-ui` cleanly without duplicating core playback, codec selection, audio DSP, subtitle conversion, or player UI:
- **`PlaybackController.kt`** delegates core player attachment (`externalPlayerProvider` binding `MediaController` to `PdPlaybackService`), listener events, track parsing, adaptive position ticker, A-B repeat, sleep timer, frame stepping, decoder switching, `autoPlayNext`/`batterySaverMode`/`AudioFx` synchronization, and lock-triggered private playback clearing (`stopAndClearPrivatePlayback()`) directly to a single `:pdplayer-core` `PdPlayerController` instance (`coreController`), mapping state via `PdCoreMappers.kt` and persisting Room playback history and per-video preferences (`VideoSettingsEntity`).
- Adds library scanning (`MediaStoreScanner` + SAF), Personal File Manager (`PersonalFileManager` scanning `MediaStore.Downloads`, SAF folders, and zero-permission Photo Picker/SAF document bookmarks), `StorageManager` (`StatFs` + cache/trash/backup/database measurements and cache trimming), `AppBackupManager` (AES-256-GCM `.pdbak` & separate optional `.pdvaultbak` encrypted archives with transactional restore/rollback), `ActivityLogger` (redacted local audit trail with retention pruning), Room (`PdPlayerDatabase` v5 with `MIGRATION_1_2`..`MIGRATION_4_5`), DataStore (`PreferencesRepository` synced via `PdPlayerApplication` & `PdPlaybackService`), Encrypted Private Vault (`PrivacyVaultManager`, `VaultCrypto`, `VaultEncryptedDataSource`), `PdPlaybackService`, `WifiTransferServer`, Trash recovery, EQ profiles, 4-tab bottom navigation (`Home`, `Audio`, `Transfer`, `Me`), TopAppBar `Settings` shortcut (`topbar_settings_button`), management screens (`FilesScreen`, `StorageManagerScreen`, `PrivacyCenterScreen`, `BackupRestoreScreen`, `ActivityDiagnosticsScreen`), and unified `PdPlayerApp` + `PdPlayerViewModel`.
- Google Drive & Google Photos OAuth remain disabled per explicit user opt-out; zero cloud account tokens are stored.

### `:pdplayer-sample` (`com.pdplayer.sample`)
Minimal standalone application proving third-party drop-in reuse of `:pdplayer-core` + `:pdplayer-ui` (`SampleMainActivity.kt` with local video/audio picker, external subtitle picker, HTTPS test stream button, decoder mode chips, `BackHandler` navigation, and clean `PdPlayerController.release()` on `onDestroy()`).
