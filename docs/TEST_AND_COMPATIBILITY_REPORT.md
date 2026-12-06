# PD Player — Test & Compatibility Report

Every finding below is strictly partitioned by actual verification evidence:
- **Verified Locally**: Executed in Gradle JVM / Robolectric (`compileSdk = 36`, Robolectric SDK 36).
- **Compiled & Static-Checked Only**: Verified via Kotlin compiler, AGP manifest/resource merger, APK packaging, and Android Lint.
- **Needs Real Device Verification**: Requires physical Android device or streaming emulator (none connected to the agent execution container).

---

## Verified Locally — Unit, Robolectric & Compose UI Tests (81 / 81 Passed)

Executed in modular Gradle batches on Temurin JDK 21 (`compileSdk = 36`, Robolectric `4.16.1` / SDK 36; locally run with GCS Maven mirror `JAVA_TOOL_OPTIONS="-Drobolectric.dependency.repo.url=https://maven-central.storage-download.googleapis.com/maven2"` due to Maven Central HTTP 429 rate limits inside the container):
```bash
gradle :pdplayer-core:testDebugUnitTest :pdplayer-ui:testDebugUnitTest --console=plain
gradle :app:testDebugUnitTest --tests "com.example.PlaybackAndSecurityRegressionTest" --tests "com.example.WifiServerSecurityTest" --tests "com.example.ExampleRobolectricTest" --tests "com.example.ExampleUnitTest" --tests "com.example.SubtitleConverterTest" --tests "com.example.VaultCryptoTest" --tests "com.example.VaultSecurityHardeningTest" --tests "com.example.SecurityManifestAndXmlTest" --tests "com.example.ViewModelSavedStateTest" --console=plain
gradle :app:testDebugUnitTest --tests "com.example.PlaybackAndVaultRobolectricTest" --tests "com.example.MediaAndDatabaseRobolectricTest" --console=plain
gradle :app:testDebugUnitTest --tests "com.example.PersonalManagerAndBackupTest" --tests "com.example.AdvancedFeaturesRobolectricTest" --console=plain
```

| Module | Test Suite | Tests | Passed | Coverage Summary |
| --- | --- | ---: | ---: | --- |
| `:app` | `VaultCryptoTest` | 4 | 4 | PBKDF2 secret verification, V1/V2 GCM chunk encryption, key-counter arithmetic |
| `:app` | `VaultSecurityHardeningTest` | 8 | 8 | V3 per-file DEKs + random Keystore wrap IVs, AAD chunk reordering/truncation/`fileUuid` tamper detection, PBKDF2 210k PIN hashes + persistent 5-attempt lockout, mid-stream lock `IOException`, invalidated key error propagation, `.tmp` orphan cleanup, Room `MIGRATION_2_3`, V2→V3 migration, Biometric `CryptoObject` unlock & `KeyPermanentlyInvalidatedException` key reset, truncated V3 file rejection, `PlaybackController.stopAndClearPrivatePlayback()` |
| `:app` | `PlaybackAndVaultRobolectricTest` | 6 | 6 | `BalanceAndBoostAudioProcessor` mono/balance/boost, PIN setup/verify/recovery, V3 multi-chunk seek/tamper detection, V1 CTR → V3 GCM migration, app lock suppression, `PlaybackController` frame-step math via unified `PdPlayerController` |
| `:app` | `PlaybackAndSecurityRegressionTest` | 4 | 4 | External intent URI validator blocking `pdvault://` & internal `filesDir`/`cacheDir`/`FileProvider` paths, `ActivityLogger` CR/LF control-char stripping, share filename traversal sanitization & private-item block, Photo Picker bookmark cleanup & explicit decoder override preservation |
| `:app` | `WifiServerSecurityTest` | 6 | 6 | Session token auth (`401`/`200`/Bearer), raw TCP & encoded path traversal (`403`), invalid/multi Range (`416`), oversized request line (`414`), oversized & `>64`-header floods (`431`), missing stream (`404`), private vault exclusion (`404`), per-IP rate limiting (`429`), bounded concurrency cap (`503`), 5s TTL auto-expiry, `"Unencrypted HTTP Notice"`, `HEAD` & suffix `Range` `206`, `Referrer-Policy` / CSP headers & clean `stop()` state |
| `:app` | `MediaAndDatabaseRobolectricTest` | 11 | 11 | Room CRUD & cascade delete, `MIGRATION_1_2`, DataStore settings persistence, duplicate finder/hidden folders/stream validator/QR generation, subtitle converter & `.idx`/binary `.sub` rejection, share position/trash cleanup, Compose 4-tab navigation (`Home`, `Audio`, `Transfer`, `Me`) + TopAppBar Settings + Videos Grid/List toggle, discreet Home/TopAppBar + `Me` categorized Settings search/drill-down/back navigation to Private Vault, Playback timeout chips, tokenized `WifiTransferServer` |
| `:app` | `AdvancedFeaturesRobolectricTest` | 5 | 5 | Smart media categorizer (`MediaCategorizer`) & manual overrides, Room `MIGRATION_3_4`, scene detection histogram distance & Vault guard, audio clarity/normalization/NR & custom speed presets, Private Vault frame capture / share / audio extraction guards |
| `:app` | `PersonalManagerAndBackupTest` | 8 | 8 | Room `MIGRATION_4_5` (`activity_logs`, `backup_records`, `picked_file_bookmarks` + indexes), `PersonalFileManager` category classification / folder summary / bookmarks, `ActivityLogger` redaction & retention pruning, `StorageManager` sizing / cache cleanup / trash empty, encrypted `.pdbak` create / tamper & wrong-passphrase rejection / out-of-range PBKDF2 & IV size checks / transactional restore, separate `.pdvaultbak` portable vault export/restore, Compose UI navigation across `FilesScreen`, `StorageManagerScreen`, `BackupRestoreScreen`, `PrivacyCenterScreen`, `ActivityDiagnosticsScreen` |
| `:app` | `SecurityManifestAndXmlTest` | 3 | 3 | `FLAG_ALLOW_BACKUP == 0`, non-exported `PdPlaybackService` & `FileProvider`, `backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml`, `network_security_config.xml`, private-item share block & traversal-filename staging confinement |
| `:app` | `ViewModelSavedStateTest` | 1 | 1 | `SavedStateHandle` persistence of `pd_search_query` & non-private `pd_last_media_uri` across `PdPlayerViewModel` recreation |
| `:app` | `SubtitleConverterTest` | 5 | 5 | SRT, ASS, SMI, MPL, MicroDVD parsing and VTT timestamp shifting |
| `:app` | `ExampleRobolectricTest` | 2 | 2 | Robolectric application context baseline |
| `:app` | `ExampleUnitTest` | 1 | 1 | JVM unit test baseline |
| `:pdplayer-core` | `PdCoreAdvancedFeaturesTest` | 4 | 4 | Core PCM normalization/noise reduction/dialogue clarity processing and frame/audio utility guards |
| `:pdplayer-core` | `PdPlayerControllerTest` | 7 | 7 | Speed clamping (`0.25f..4.0f`), repeat/shuffle/aspect/rotation/audio-only state, frame-step calculation, sleep timer, `release()` lifecycle guard, `PdCoreMediaCodecSelector`, `PdSubtitleConverter`, external telemetry, `autoPlayNext`, `PdPlaybackLifecycleState` transitions, rendered first-frame flag, rapid `playMedia()` serialization, `manageAudioEffects = false` opt-out |
| `:pdplayer-ui` | `PdVideoPlayerViewTest` | 6 | 6 | Compose `PdVideoPlayerView` rendering title/telemetry/subtitles, Play/Pause, HW/SW decoder pill, remaining-time toggle, orientation lock + 90° rotate, skip HUD, Lock/Kids Lock, error retry/SW fallback, ChromeOS shortcuts, pause-aware `FLAG_KEEP_SCREEN_ON`, `TextureView` XML inflation verification, lifecycle spinner gating & empty PiP rect guard |
| **Total** | **16 Suites** | **81** | **81** | **0 failures, 0 errors, 0 skipped** |

---

## Compiled & Static-Checked Only

- Multi-module Android Lint passed with **0 errors** across all 4 modules (`:pdplayer-core:lintDebug`, `:pdplayer-ui:lintDebug`, `:pdplayer-sample:lintDebug`, `:app:lintDebug`) targeting `compileSdk = 36` (`minSdk = 24`, `targetSdk = 36`) on Temurin JDK 21.
- Applet build (`compile_applet` / `:app:assembleDebug`) and `:pdplayer-sample:assembleDebug` succeeded cleanly.
- Physical device hardware MediaCodec playback/surface rendering, Keystore TEE biometric enrollment invalidation, `MediaSessionService` media notifications, and system Picker sheets cannot run in the headless container and require validation on a real device or streaming emulator.

---

## Needs Real Device Verification (Hardware-Dependent)

The container lacks a physical Android device or attached ADB emulator; the following require validation on real Android hardware or the streaming emulator:
1. **Hardware Android Keystore TEE / StrongBox & `BiometricPrompt` UI**: Real device enrollment invalidation (`KeyPermanentlyInvalidatedException` triggered in OS settings) and hardware fingerprint/face prompt dialog UX.
2. **Hardware/OEM MediaCodec Decoders & Surface Rendering**: Real 4K HEVC/VP9/AV1 hardware vs. software decoder fallback, `MediaMetadataRetriever` frame capture, `MediaMuxer` M4A extraction on real MP4 streams, and OS `FLAG_SECURE` screenshot blocking.
3. **Android 14+ Foreground Service (`mediaPlayback`), System AudioEffects & PiP**: Lockscreen media notification controls, live `Equalizer`/`BassBoost`/`Virtualizer` DSP output on real audio sessions, and OS Picture-in-Picture transitions.
4. **System Pickers (`Photo Picker`, `SAF OpenMultipleDocuments`, `OpenDocumentTree`), Scoped Storage Delete & Multi-Device Wi-Fi Transfer**: Real Android system chooser sheets, `MediaStore.createDeleteRequest` confirmation dialogs on Android 11+ (`R+`), and LAN streaming between two devices.
