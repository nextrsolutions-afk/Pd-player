# PD Player — Test & Compatibility Report

Every finding below is strictly partitioned by actual verification evidence:
- **(A) Verified Locally**: Executed in Gradle JVM / Robolectric (`compileSdk = 36`, Robolectric SDK 36).
- **(B) Compiled & Static-Checked Only**: Verified via Kotlin compiler, AGP manifest/resource merger, APK packaging, and Android Lint.
- **(C) Unverified / Hardware-Dependent**: Requires physical Android device or connected streaming emulator (none available in this headless build environment).

---

## (A) Verified Locally — Unit, Robolectric & Compose UI Tests (44 / 44 Passed)

Executed on Temurin JDK 21 (`compileSdk = 36`, Robolectric `4.16.1` / SDK 36; locally run with GCS Maven mirror `JAVA_TOOL_OPTIONS="-Drobolectric.dependency.repo.url=https://maven-central.storage-download.googleapis.com/maven2"` due to Maven Central HTTP 429 rate limits inside the container):
```bash
gradle :pdplayer-core:testDebugUnitTest :pdplayer-ui:testDebugUnitTest :app:testDebugUnitTest --console=plain
```

| Module | Test Suite | Tests | Passed | Coverage Summary |
| --- | --- | ---: | ---: | --- |
| `:app` | `VaultCryptoTest` | 4 | 4 | PBKDF2 secret verification, V1/V2 GCM chunk encryption, key-counter arithmetic |
| `:app` | `VaultSecurityHardeningTest` | 5 | 5 | V3 per-file random DEKs + random Keystore wrap IVs, AAD chunk reordering/truncation/`fileUuid` tamper detection, PBKDF2 210k PIN hashes + persisted 5-attempt exponential lockout, mid-stream lock `IOException`, invalidated key error propagation, `.tmp` orphan cleanup, Room `MIGRATION_2_3`, V2->V3 upgrade |
| `:app` | `PlaybackAndVaultRobolectricTest` | 6 | 6 | `BalanceAndBoostAudioProcessor` mono/balance/boost, PIN setup/verify/recovery, V3 multi-chunk seek/tamper detection, V1 CTR -> V3 GCM migration, app lock suppression, `PlaybackController` frame-step math via unified `PdPlayerController` |
| `:app` | `WifiServerSecurityTest` | 4 | 4 | Session token auth (401/200/Bearer), raw TCP & encoded path traversal (403), invalid/multi Range (416), oversized request line (414), oversized header (431), missing stream (404), private vault exclusion (404), per-IP rate limiting (429), bounded concurrency cap (503), 5s TTL auto-expiration |
| `:app` | `MediaAndDatabaseRobolectricTest` | 8 | 8 | Room CRUD & cascade delete, `MIGRATION_1_2`, DataStore settings persistence, duplicate finder/hidden folders/stream validator/QR generation, subtitle converter & `.idx`/binary `.sub` rejection, share position/trash cleanup, Compose 7-tab navigation, tokenized `WifiTransferServer` HTTP/Range/405 |
| `:app` | `SecurityManifestAndXmlTest` | 3 | 3 | `FLAG_ALLOW_BACKUP == 0`, non-exported `PdPlaybackService` & `FileProvider`, `backup_rules.xml`, `data_extraction_rules.xml`, `file_paths.xml`, `network_security_config.xml`, private-item share block |
| `:app` | `ViewModelSavedStateTest` | 1 | 1 | `SavedStateHandle` persistence of `pd_search_query` & non-private `pd_last_media_uri` across `PdPlayerViewModel` recreation |
| `:app` | `SubtitleConverterTest` | 5 | 5 | SRT, ASS, SMI, MPL, MicroDVD parsing and VTT timestamp shifting |
| `:app` | `ExampleRobolectricTest` / `ExampleUnitTest` | 2 | 2 | Template application/unit baseline |
| `:pdplayer-core` | `PdPlayerControllerTest` | 4 | 4 | Speed clamping (`0.25f..4.0f`), repeat/shuffle/aspect/rotation/audio-only state, frame-step calculation, sleep timer, `release()` lifecycle guard, `PdCoreMediaCodecSelector` codec classification, `PdSubtitleConverter`, external decoder telemetry updates |
| `:pdplayer-ui` | `PdVideoPlayerViewTest` | 2 | 2 | Compose `PdVideoPlayerView` rendering title/telemetry/subtitles, Play/Pause click, Lock/Kids Lock badge transitions, error overlay Retry + SW Decoder buttons |
| **Total** | **12 Suites** | **44** | **44** | **0 failures, 0 errors, 0 skipped** |

---

## (B) Compiled & Static-Checked Only

Executed cleanly with exit code `0`:
```bash
gradle :pdplayer-core:lintDebug :pdplayer-ui:lintDebug :pdplayer-sample:lintDebug :app:lintDebug :app:assembleDebug :pdplayer-sample:assembleDebug --console=plain
```
- **Android Lint**: `:pdplayer-core:lintDebug`, `:pdplayer-ui:lintDebug`, `:pdplayer-sample:lintDebug`, and `:app:lintDebug` all passed with `0` errors.
- **APK Assembly**: `:app:assembleDebug` and `:pdplayer-sample:assembleDebug` built cleanly against `compileSdk = 36` (`minSdk = 24`, `targetSdk = 36`).
- **CI Definition**: `/.github/workflows/android-ci.yml` upgraded to Temurin JDK 21 (resolving `DefaultSdkProvider.java:170` `UnsupportedOperationException` on Robolectric 4.16.1 + SDK 36) with dependency resolution, compilation, multi-module unit tests, multi-module lint, debug APK assembly, and artifact upload. (GitHub Actions runner execution itself requires pushing/triggering remotely on GitHub.)

---

## (C) Unverified / Hardware-Dependent Items

The container lacks a physical Android device, Android Emulator, ADB, and Git remote connectivity; the following remain **unverified at runtime on real hardware**:
1. **Android Keystore TEE / StrongBox & `BiometricPrompt` UI**: Real device enrollment invalidation (`KeyPermanentlyInvalidatedException` triggered by OS biometric settings) and hardware fingerprint/face prompt dialog UX. Robolectric tests inject a `VaultKeyProvider` substitute using standard JCA AES-256 keys.
2. **Hardware/OEM MediaCodec Decoders & Surface Rendering**: Real 4K HEVC/VP9/AV1 hardware vs. software decoder fallback, `MediaMetadataRetriever` frame capture, `MediaMuxer` M4A extraction on real MP4 streams, and `WindowManager` `FLAG_SECURE` OS screenshot blocking.
3. **Android 14+ Foreground Service (`mediaPlayback`), System AudioEffects & PiP**: Notification controls lockscreen rendering, live `Equalizer`/`BassBoost`/`Virtualizer` DSP output on audio sessions, and OS Picture-in-Picture window transitions.
4. **Scoped Storage `MediaStore.createDeleteRequest` & Multi-Device LAN Transfer**: System confirmation dialogs on Android 11+ (`R+`) and real Wi-Fi LAN streaming between two physical devices.
5. **Upstream Git Diff Verification**: No `.git` directory is present in `/app/applet`, so commit history diffing against `dc78e2f8ed8fc0504c17d42eab20897c13a80797` could not be checked locally.
