# PD Player SDK — Integration Guide

## 1. Gradle Setup

In your multi-project `settings.gradle.kts`, include `:pdplayer-core` and (optionally) `:pdplayer-ui`:

```kotlin
include(":pdplayer-core", ":pdplayer-ui")
```

In your application module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":pdplayer-core"))
    implementation(project(":pdplayer-ui")) // Optional: omit if building your own Compose/XML UI
}
```

Minimum requirements:
- `minSdk = 24`, `compileSdk = 36`
- Java 11 bytecode target (`sourceCompatibility = JavaVersion.VERSION_11`)
- Jetpack Compose enabled for `:pdplayer-ui`

---

## 2. Quick Start — Headless Core + Drop-In Video UI

```kotlin
class PlayerActivity : ComponentActivity() {
    private lateinit var controller: PdPlayerController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = PdPlayerController(
            context = applicationContext,
            config = PdPlayerConfig(defaultDecoderMode = PdDecoderMode.AUTO)
        )

        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            val player by controller.activePlayerFlow.collectAsStateWithLifecycle()
            val telemetry by controller.decoderTelemetry.collectAsStateWithLifecycle()
            var uiConfig by remember { mutableStateOf(PdPlaybackUiConfig()) }

            PdVideoPlayerView(
                playbackState = state,
                player = player,
                uiConfig = uiConfig,
                decoderTelemetry = telemetry,
                onBack = { finish() },
                onTogglePlayPause = controller::togglePlayPause,
                onSeekTo = controller::seekTo,
                onSeekBy = controller::seekBy,
                onStepFrame = controller::stepFrame,
                onNext = controller::playNext,
                onPrevious = controller::playPrevious,
                onSetSpeed = controller::setPlaybackSpeed,
                onSetTempSpeed = controller::setTemporarySpeed,
                onSetRepeat = controller::setRepeatMode,
                onCycleAspectRatio = controller::setAspectRatio,
                onRotate90 = controller::rotateVideo90,
                onSelectDecoder = controller::setDecoderMode,
                onSelectAudioTrack = controller::selectAudioTrack,
                onSelectSubtitleTrack = controller::selectSubtitleTrack,
                onDisableSubtitles = controller::disableSubtitles,
                onUpdateSubtitleDelay = { controller.updateSubtitleDelay(it, uiConfig.subtitles.encodingCharset) },
                onUpdateSubtitleStyle = { uiConfig = uiConfig.copy(subtitles = it) },
                onReapplySubtitleEncoding = { enc ->
                    uiConfig = uiConfig.copy(subtitles = uiConfig.subtitles.copy(encodingCharset = enc))
                    controller.updateSubtitleDelay(state.subtitleDelayMs, enc)
                },
                onSetAbA = controller::setAbPointA,
                onSetAbB = controller::setAbPointB,
                onClearAb = controller::clearAbRepeat,
                onStartSleepTimer = controller::startSleepTimer,
                onCancelSleepTimer = controller::cancelSleepTimer,
                onToggleAudioOnly = controller::toggleAudioOnlyMode,
                onRetry = controller::retry
            )
        }
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }
}
```

---

## 3. Playing Local Media, Streams & External Subtitles

```kotlin
val item = PdMediaItem(
    uri = selectedUri,
    title = "Sample Video",
    mediaType = PdMediaType.VIDEO
)
controller.playMedia(item = item, autoPlay = true)

// Attach external .srt/.ass/.vtt/.smi/.mpl/.sub/.txt subtitle with optional delay:
lifecycleScope.launch {
    controller.attachExternalSubtitle(subtitleUri, encodingCharset = "UTF-8")
}
```

---

## 4. Custom DataSource & Service Integration

- **Custom DataSource (e.g., encrypted/authenticated streams)**: Supply `customDataSourceFactory` in `PdPlayerConfig`.
- **MediaSessionService / Background Service**: Build your own `MediaSessionService` using `PdCoreRenderersFactory` and `PdBalanceAndBoostAudioProcessor`, and connect `PdPlayerController` cleanly either via:
  - Constructor `externalPlayerProvider: (suspend () -> Player)?`, or
  - `controller.attachExternalPlayer(mediaController)`, while forwarding service `AnalyticsListener` codec info via `updateExternalVideoDecoderTelemetry(...)`, `updateExternalAudioDecoderTelemetry(...)`, and `updateExternalVideoFormatTelemetry(...)`.
- **Audio Effects**: Call `controller.applyAudioFx(PdAudioFxConfig(...))` at runtime for equalizer bands, bass boost, virtualizer, mono mix, L/R balance, treble shelf, and distortion-protected volume boost.

---

## 5. Required Android Permissions & Manifest Notes

Minimum manifest permissions depend on which playback capabilities your host app uses:

| Feature | Permission / Declaration | Notes |
| --- | --- | --- |
| Network streaming (`https://`, `http://`, `rtsp://`) | `android.permission.INTERNET` | Install-time permission; enable `usesCleartextTraffic="false"` by default |
| Local file playback without broad storage access (Recommended) | None (SAF `OpenDocument`) | Zero-permission system file picker as shown in `:pdplayer-sample` |
| Shared media library browsing (`MediaStore`) | `READ_MEDIA_VIDEO`, `READ_MEDIA_AUDIO` (API 33+) / `READ_EXTERNAL_STORAGE` (maxSdkVersion 32) | Request only if scanning all device folders; screenshot/extract tools guard `RELATIVE_PATH`/`IS_PENDING` for API 24–28 (`< Q`) compatibility |
| Background `MediaSessionService` playback | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS` (API 33+), `WAKE_MODE` | Required for Android 14+ background notification controls |
| Picture-in-Picture | `android:supportsPictureInPicture="true"` & `android:configChanges="screenSize\|smallestScreenSize\|screenLayout\|orientation"` | Set on the host playback `Activity` |

---

## 6. Audio Player View & Error Handling

- **`PdAudioPlayerView`**: Pass `playbackState`, an optional Coil `ImageLoader`, and optional `fallbackArtworkPainter`.
- **`controller.events`**: Collect `SharedFlow<PdPlayerEvent>` for playback start/end, active decoder initialization (`DecoderInitialized`), frame-stepping, and typed `PdPlayerError` subclasses (`SourceError`, `DecoderError`, `NetworkError`, `UnexpectedError`).

For a working end-to-end reference, inspect `/pdplayer-sample/src/main/java/com/pdplayer/sample/SampleMainActivity.kt`.
