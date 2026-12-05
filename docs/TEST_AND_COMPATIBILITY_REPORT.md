# PD Player — Test & Compatibility Report

Every finding below is strictly partitioned by actual verification evidence:
- **Verified Locally**: Executed in Gradle JVM / Robolectric (`compileSdk = 36`, Robolectric SDK 36).
- **Compiled & Static-Checked Only**: Verified via Kotlin compiler, AGP manifest/resource merger, APK packaging, and Android Lint.
- **Needs Real Device Verification**: Requires physical Android device or streaming emulator (none connected to the agent execution container).

---

## Verified Locally — Unit, Robolectric & Compose UI Tests (57 / 57 Passed)

Executed on Temurin JDK 21 (`compileSdk = 36`, Robolectric `4.16.1` / SDK 36; locally run with GCS Maven mirror `JAVA_TOOL_OPTIONS="-Drobolectric.dependency.repo.url=https://maven-central.storage-download.googleapis.com/maven2"` due to Maven Central HTTP 429 rate limits inside the container):
```bash
gradle :pdplayer-core:testDebugUnitTest :pdplayer-ui:testDebugUnitTest :app:testDebugUnitTest --rerun-tasks --console=plain
```

| Module | Test Suite | Tests | Passed | Coverage Summary |
| --- | --- | ---: | ---: | --- |
| `:app` | `VaultCryptoTest` | 4 | 4 | PBKDF2 secret verification, V1/V2 GCM chunk encryption, key-counter arithmetic |
| `:app` | `VaultSecurityHardeningTest` | 8 | 8 | V3 per-file DEKs + random Keystore wrap IVs, AAD chunk reordering/truncation/`fileUuid` tamper detection, PBKDF2 210k PIN hashes + persistent 5-attempt lockout, mid-stream lock `IOException`, invalidated key error propagation, `.tmp` orphan cleanup, Room `MIGRATION_2_3`, V2→V3 migration, Biometric `CryptoObject` unlock & `KeyPermanentlyInvalidatedException` key reset, truncated V3 file rejection, `PlaybackController.stopAndClearPrivatePlayback()` halting live private `ExoPlayer` while leaving public playback intact |
| `:app` | `PlaybackAndVaultRobolectricTest` | 6 | 6 | `BalanceAndBoostAudioProcessor` mono/balance/boost, PIN setup/verify/recovery, V3 multi-chunk seek/tamper detection, V1 CTR → V3 GCM migration, app lock suppression, `PlaybackController` frame-step math via unified `PdPlayerController` |
| `:app` | `WifiServerSecurityTest` | 5 | 5 | Session token auth (`401`/`200`/Bearer), raw TCP & encoded path traversal (`403`), invalid/multi Range (`416`), oversized request line (`414`), oversized & `>64`-header floods (`431`), missing stream (`404`), private vault exclusion (`404`), per-IP rate limiting (`429`), bounded concurrency cap (`503`), 5s TTL auto-expiry, explicit `"Unencrypted HTTP Notice"` in HTML index, `HEAD` & suffix `Range` `206` |
| `:app` | `MediaAndDatabaseRobolectricTest` | 11 | 11 | Room CRUD & cascade delete, `MIGRATION_1_2`, DataStore settings persistence (decoder, gestures, Kids Lock, AudioFx, `autoPlayNext`, `screenTimeoutOverrideSeconds`, `batterySaverMode`, `lowMemoryMode` + core UI config mapping), duplicate finder/hidden folders/stream validator/QR generation, subtitle converter & `.idx`/binary `.sub` rejection, share position/trash cleanup, Compose 4-tab navigation (`Home`, `Audio`, `Transfer`, `Me`) + TopAppBar Settings + Videos Grid/List toggle, discreet Home/TopAppBar (zero Vault promos) + `Me` categorized Settings search/drill-down/back navigation to Private Vault, Playback timeout chip selection & persistence, tokenized `WifiTransferServer` HTTP/Range/405 |
| `:app` | `SecurityManifestAndXmlTest` | 3 | 3 | `FLAG_ALLOW_BACKUP == 0`, non-exported `PdPlaybackService` & `FileProvider`, `backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml`, `network_security_config.xml`, private-item share block |
| `:app` | `ViewModelSavedStateTest` | 1 | 1 | `SavedStateHandle` persistence of `pd_search_query` & non-private `pd_last_media_uri` across `PdPlayerViewModel` recreation |
| `:app` | `SubtitleConverterTest` | 5 | 5 | SRT, ASS, SMI, MPL, MicroDVD parsing and VTT timestamp shifting |
| `:app` | `ExampleRobolectricTest` | 2 | 2 | Robolectric application context baseline |
| `:app` | `ExampleUnitTest` | 1 | 1 | JVM unit test baseline |
| `:pdplayer-core` | `PdPlayerControllerTest` | 6 | 6 | Speed clamping (`0.25f..4.0f`), repeat/shuffle/aspect/rotation/audio-only state, frame-step calculation, sleep timer, `release()` lifecycle guard, `PdCoreMediaCodecSelector` codec classification, `PdSubtitleConverter`, external decoder telemetry updates, `autoPlayNext` → `ExoPlayer.pauseAtEndOfMediaItems` + `batterySaverMode` & `screenTimeoutOverrideSeconds` defaults |
| `:pdplayer-ui` | `PdVideoPlayerViewTest` | 5 | 5 | Compose `PdVideoPlayerView` rendering title/telemetry/subtitles, Play/Pause click, clickable HW/SW decoder pill cycling, remaining-time toggle, orientation lock + 90° canvas rotate, double-tap/seek skip HUD, Lock/Kids Lock badge transitions, error overlay Retry + SW Decoder buttons, ChromeOS keyboard shortcuts + side vertical Volume HUD, pause-aware `FLAG_KEEP_SCREEN_ON` timeout enforcement via `screenTimeoutOverrideSeconds` |
| **Total** | **12 Suites** | **57** | **57** | **0 failures, 0 errors, 0 skipped** |

---

## Compiled & Static-Checked Only

- Multi-module Android Lint passed with **0 errors** across all 4 modules (`:pdplayer-core:lintDebug`: 0 issues; `:pdplayer-ui:lintDebug`: 1 warning; `:pdplayer-sample:lintDebug`: 3 warnings; `:app:lintDebug`: 89 warnings) targeting `compileSdk = 36` (`minSdk = 24`, `targetSdk = 36`) on Temurin JDK 21.
- Debug APK builds succeeded cleanly:
  - `:app:assembleDebug`: `app/build/outputs/apk/debug/app-debug.apk` (`36,115,044` bytes)
  - `:pdplayer-sample:assembleDebug`: `pdplayer-sample/build/outputs/apk/debug/pdplayer-sample-debug.apk` (`26,574,125` bytes)
- Remote GitHub state verified at commit `e188b2ae5677dafda7a947cdb4ccbdc1711d1419`. Local 4-tab navigation + MX-style `PdVideoPlayerView` UI upgrade changes on `/app/applet` remain unpushed until exported/pushed from outside this container.

---

## Needs Real Device Verification (Hardware-Dependent)

The container lacks a physical Android device or attached ADB emulator; the following require validation on real Android hardware or the streaming emulator:
1. **Hardware Android Keystore TEE / StrongBox & `BiometricPrompt` UI**: Real device enrollment invalidation (`KeyPermanentlyInvalidatedException` triggered in OS settings) and hardware fingerprint/face prompt dialog UX.
2. **Hardware/OEM MediaCodec Decoders & Surface Rendering**: Real 4K HEVC/VP9/AV1 hardware vs. software decoder fallback, `MediaMetadataRetriever` frame capture, `MediaMuxer` M4A extraction on real MP4 streams, and OS `FLAG_SECURE` screenshot blocking.
3. **Android 14+ Foreground Service (`mediaPlayback`), System AudioEffects & PiP**: Lockscreen media notification controls, live `Equalizer`/`BassBoost`/`Virtualizer` DSP output on real audio sessions, and OS Picture-in-Picture transitions.
4. **Scoped Storage `MediaStore.createDeleteRequest` & Multi-Device Wi-Fi Transfer**: System deletion confirmation dialogs on Android 11+ (`R+`) and real Wi-Fi LAN streaming/QR scanning between two devices.
