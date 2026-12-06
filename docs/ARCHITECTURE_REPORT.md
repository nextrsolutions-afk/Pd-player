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
- **`PdPlayerModels.kt`**: SDK-public immutable models (`PdMediaItem`, `PdPlaybackLifecycleState`, `PdPlaybackState` with `lifecycleState` and `hasRenderedFirstFrame`, `PdDecoderMode`, `PdAspectRatioMode`, `PdRepeatMode`, `PdTrackInfo`, `PdDecoderTelemetry`, `PdAudioFxConfig`, `PdAudioEffectCapabilities`, `PdGestureConfig`, `PdSubtitleStyleConfig`, `PdPlaybackUiConfig`, `PdPlayerConfig` including `lowMemoryMode`, `autoPlayNext`, `batterySaverMode`, and `manageAudioEffects`), sealed `PdPlayerError`, and `PdPlayerEvent`.
- **`PdPlayerController.kt`**: Headless lifecycle-managed Media3 controller supporting standalone in-process `ExoPlayer` creation (`ensurePlayer()`), external `Player` / `MediaController` attachment (`attachExternalPlayer()`, `detachExternalPlayerIfSame()`), external decoder telemetry & `notifyRenderedFirstFrame()`, `playMedia()` job serialization (`playMediaJob?.cancel()`), error-recovery-aware `setDecoderMode()`/`retry()`, optional `manageAudioEffects` gating, `autoPlayNext`, `batterySaverMode`, speed clamping, frame-step calculation, A-B repeat loop, sleep timer, track selection, external subtitle attach/delay, `clearCurrentMedia()`, and explicit `release()`.
- **`PdDecoderSelector.kt`**: `PdCoreMediaCodecSelector` (AUTO / HARDWARE / SOFTWARE codec ordering, optional `preferHardwareOnAuto` for battery-conscious mode, plus `isHardwareCodecName` / `getSupportedHardwareDecodersSummary`) and `open class PdCoreRenderersFactory`.
- **`PdAudioEffectEngine.kt`**: `PdBalanceAndBoostAudioProcessor` (PCM-16 mono downmix, stereo L/R balance, treble shelf, soft-clipped volume boost) and `PdAudioEffectController` (`Equalizer`, `BassBoost`, `Virtualizer`).
- **`PdSubtitleEngine.kt`**: `PdSubtitleConverter` (`SRT`, `VTT`, `ASS/SSA`, `SMI`, `MPL`, `SUB`, `TXT` -> WebVTT with timestamp shifting) and `PdSubtitleEngine` (file format detection, binary VobSub `.idx`/`.sub` rejection, encoding transcoding).
- **`PdVideoFrameAndAudioTools.kt`**: Frame capture to MediaStore Pictures and direct AAC/M4A track extraction to MediaStore Music, with `Build.VERSION_CODES.Q` (`API 29+`) guards for `RELATIVE_PATH`/`IS_PENDING` supporting `minSdk = 24`.

### `:pdplayer-ui` (`com.pdplayer.ui`)
Depends strictly on `api(project(":pdplayer-core"))`, Material 3, Media3 UI, and Coil (zero `:app` or database imports):
- **`PdVideoPlayerView.kt` & `res/layout/pd_texture_player_view.xml`**: Reusable MX-style video player inflating `TextureView`-backed `PlayerView` (`keepContentOnPlayerReset = false`, `onRelease = { it.player = null }`) for Compose `graphicsLayer` transforms, clickable decoder pill (`player_decoder_pill`), vertical Brightness/Volume HUD meters, double-tap skip indicators, lifecycle-gated loading spinner, `Auto / Landscape / Portrait` orientation lock toggle, Screen Lock & Kids Lock, empty-rect-guarded PiP `RemoteAction` broadcast controls, error retry / SW-decoder fallback card, and optional `pinUnlockDialog`.
- **`PdAudioPlayerView.kt`**: Reusable Material 3 audio player view with queue bottom sheet, album art loader (`ImageLoader?` + `Painter?` fallback), shuffle/repeat/speed controls.
- **`PdPlayerSheets.kt`**: Reusable bottom sheets (`PdTrackAndDecoderSheet`, `PdSubtitleSyncAndStyleSheet`, `PdSpeedRepeatAndSleepSheet`).
- **`PdFormatUtils.kt`**: Duration formatting helper.

### `:app` (`com.example` / `applicationId = com.aistudio.pdplayer.kxmzqr`)
Consumes `:pdplayer-core` and `:pdplayer-ui` cleanly without duplicating core playback, codec selection, audio DSP, subtitle conversion, or player UI:
- **`PlaybackController.kt`** delegates core player attachment (`externalPlayerProvider` binding `MediaController` to `PdPlaybackService` with 6s timeout, `onDisconnected` cleanup, `preparePlayJob` serialization, and `manageAudioEffects = false` to avoid duplicate session `AudioEffect` handles), listener events, track parsing, adaptive position ticker, A-B repeat, sleep timer, frame stepping, decoder switching (preserving `hasExplicitDecoderOverride`), `autoPlayNext`/`batterySaverMode`/`AudioFx` synchronization, and lock-triggered private playback clearing (`stopAndClearPrivatePlayback()`) directly to a single `:pdplayer-core` `PdPlayerController` instance (`coreController`), mapping state via `PdCoreMappers.kt`.
- **`PdPlayerViewModel.kt`**: Uses narrowed `.map { ... }.distinctUntilChanged()` slices on `_libraryState`, hydrates persisted `SAF_TREE` bookmarks at startup, gates incoming external `ACTION_VIEW` URIs via `isSafeExternalPlayableUri()`, and cleans Photo Picker/read-only SAF bookmarks safely on removal.
- Adds library scanning (`MediaStoreScanner` + SAF), Home `Videos` + picked `Images` gallery (`LibraryScreens.kt`), Personal File Manager (`PersonalFileManager`), Storage Manager (`StorageManager`), Encrypted Backup (`AppBackupManager` with bounded reads and buffer zeroization), `ActivityLogger` (control-char stripping + token redaction), Room v5 (`PdPlayerDatabase`), DataStore (`PreferencesRepository`), Encrypted Private Vault (`PrivacyVaultManager`, `VaultCrypto`, `VaultEncryptedDataSource`), `PdPlaybackService`, hardened `WifiTransferServer`, Trash recovery, EQ profiles, 4-tab bottom navigation (`Home`, `Audio`, `Transfer`, `Me`), and management screens.
- Google Drive & Google Photos OAuth remain disabled per explicit user opt-out; zero cloud account tokens are stored.

### `:pdplayer-sample` (`com.pdplayer.sample`)
Minimal standalone application proving third-party drop-in reuse of `:pdplayer-core` + `:pdplayer-ui` (`SampleMainActivity.kt` with local video/audio picker, external subtitle picker, HTTPS test stream button, decoder mode chips, `BackHandler` navigation, and clean `PdPlayerController.release()` on `onDestroy()`).
