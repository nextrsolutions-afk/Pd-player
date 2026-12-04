package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AspectRatioMode
import com.example.domain.model.AudioFxConfig
import com.example.domain.model.DecoderMode
import com.example.domain.model.GestureConfig
import com.example.domain.model.PlayerPreferences
import com.example.domain.model.PlayerThemeStyle
import com.example.domain.model.PrivacyConfig
import com.example.domain.model.SortField
import com.example.domain.model.SortOrder
import com.example.domain.model.SubtitleStyleConfig
import com.example.domain.model.ViewLayoutMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.pdDataStore: DataStore<Preferences> by preferencesDataStore(name = "pd_player_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DECODER_MODE = stringPreferencesKey("decoder_mode")
        val DEFAULT_SPEED = floatPreferencesKey("default_speed")
        val DEFAULT_ASPECT = stringPreferencesKey("default_aspect")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val RESUME_PLAYBACK = booleanPreferencesKey("resume_playback")
        val AUTO_ROTATE = booleanPreferencesKey("auto_rotate")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val SCREEN_TIMEOUT_OVERRIDE = intPreferencesKey("screen_timeout_override")
        val BATTERY_SAVER = booleanPreferencesKey("battery_saver")
        val LOW_MEMORY = booleanPreferencesKey("low_memory")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val VIEW_LAYOUT = stringPreferencesKey("view_layout")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val SHOW_HIDDEN_FOLDERS = booleanPreferencesKey("show_hidden_folders")

        val TB_SCREENSHOT = booleanPreferencesKey("tb_screenshot")
        val TB_FRAME_STEP = booleanPreferencesKey("tb_frame_step")
        val TB_AB_REPEAT = booleanPreferencesKey("tb_ab_repeat")
        val TB_AUDIO_ONLY = booleanPreferencesKey("tb_audio_only")
        val TB_PIP = booleanPreferencesKey("tb_pip")

        val GESTURE_BRIGHTNESS = booleanPreferencesKey("gesture_brightness")
        val GESTURE_VOLUME = booleanPreferencesKey("gesture_volume")
        val GESTURE_H_SEEK = booleanPreferencesKey("gesture_h_seek")
        val GESTURE_DT_SEEK = booleanPreferencesKey("gesture_dt_seek")
        val GESTURE_DT_PLAY = booleanPreferencesKey("gesture_dt_play")
        val GESTURE_PINCH_ZOOM = booleanPreferencesKey("gesture_pinch_zoom")
        val GESTURE_LONG_PRESS_SPEED = booleanPreferencesKey("gesture_long_press_speed")
        val GESTURE_SUB_SWIPE = booleanPreferencesKey("gesture_sub_swipe")
        val GESTURE_SENSITIVITY = floatPreferencesKey("gesture_sensitivity")
        val GESTURE_DT_SECONDS = intPreferencesKey("gesture_dt_seconds")
        val GESTURE_LP_MULT = floatPreferencesKey("gesture_lp_mult")
        val KIDS_LOCK_ENABLED = booleanPreferencesKey("kids_lock_enabled")

        val SUB_FONT_SIZE = floatPreferencesKey("sub_font_size")
        val SUB_TEXT_COLOR = intPreferencesKey("sub_text_color")
        val SUB_BG_COLOR = intPreferencesKey("sub_bg_color")
        val SUB_OUTLINE = booleanPreferencesKey("sub_outline")
        val SUB_BOTTOM_FRAC = floatPreferencesKey("sub_bottom_frac")
        val SUB_ENCODING = stringPreferencesKey("sub_encoding")
        val SUB_DELAY_MS = longPreferencesKey("sub_delay_ms")
        val SUB_AUTO_DETECT = booleanPreferencesKey("sub_auto_detect")

        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BANDS = stringPreferencesKey("eq_bands")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val VIRTUALIZER = intPreferencesKey("virtualizer")
        val TREBLE_BOOST = intPreferencesKey("treble_boost")
        val VOLUME_BOOST = intPreferencesKey("volume_boost")
        val BALANCE = floatPreferencesKey("balance")
        val MONO_AUDIO = booleanPreferencesKey("mono_audio")

        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val RECOVERY_HASH = stringPreferencesKey("recovery_hash")
        val RECOVERY_SALT = stringPreferencesKey("recovery_salt")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val PIN_LOCKOUT_UNTIL_MS = longPreferencesKey("pin_lockout_until_ms")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val APP_LOCK_TIMEOUT = intPreferencesKey("app_lock_timeout")
        val LOCKSCREEN_PRIVACY = booleanPreferencesKey("lockscreen_privacy")
        val PLAYBACK_PIN_LOCK = booleanPreferencesKey("playback_pin_lock")
    }

    val preferencesFlow: Flow<PlayerPreferences> = context.pdDataStore.data.map { prefs ->
        val bandsCsv = prefs[Keys.EQ_BANDS] ?: "0,0,0,0,0"
        val bandLevels = bandsCsv.split(",").mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0, 0, 0, 0, 0) }

        PlayerPreferences(
            decoderMode = enumOrDefault(prefs[Keys.DECODER_MODE], DecoderMode.AUTO),
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_SPEED] ?: 1.0f,
            defaultAspectRatio = enumOrDefault(prefs[Keys.DEFAULT_ASPECT], AspectRatioMode.FIT),
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            resumePlayback = prefs[Keys.RESUME_PLAYBACK] ?: true,
            autoRotateEnabled = prefs[Keys.AUTO_ROTATE] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            screenTimeoutOverrideSeconds = prefs[Keys.SCREEN_TIMEOUT_OVERRIDE] ?: 0,
            batterySaverMode = prefs[Keys.BATTERY_SAVER] ?: false,
            lowMemoryMode = prefs[Keys.LOW_MEMORY] ?: false,
            themeStyle = enumOrDefault(prefs[Keys.THEME_STYLE], PlayerThemeStyle.MIDNIGHT_CINEMA),
            viewLayoutMode = enumOrDefault(prefs[Keys.VIEW_LAYOUT], ViewLayoutMode.LIST),
            sortField = enumOrDefault(prefs[Keys.SORT_FIELD], SortField.DATE),
            sortOrder = enumOrDefault(prefs[Keys.SORT_ORDER], SortOrder.DESC),
            showHiddenFolders = prefs[Keys.SHOW_HIDDEN_FOLDERS] ?: false,
            toolbarShowScreenshot = prefs[Keys.TB_SCREENSHOT] ?: true,
            toolbarShowFrameStep = prefs[Keys.TB_FRAME_STEP] ?: true,
            toolbarShowAbRepeat = prefs[Keys.TB_AB_REPEAT] ?: true,
            toolbarShowAudioOnly = prefs[Keys.TB_AUDIO_ONLY] ?: true,
            toolbarShowPip = prefs[Keys.TB_PIP] ?: true,
            gestures = GestureConfig(
                swipeBrightnessEnabled = prefs[Keys.GESTURE_BRIGHTNESS] ?: true,
                swipeVolumeEnabled = prefs[Keys.GESTURE_VOLUME] ?: true,
                horizontalSeekEnabled = prefs[Keys.GESTURE_H_SEEK] ?: true,
                doubleTapSeekEnabled = prefs[Keys.GESTURE_DT_SEEK] ?: true,
                doubleTapPlayPauseEnabled = prefs[Keys.GESTURE_DT_PLAY] ?: true,
                pinchToZoomEnabled = prefs[Keys.GESTURE_PINCH_ZOOM] ?: true,
                longPressSpeedEnabled = prefs[Keys.GESTURE_LONG_PRESS_SPEED] ?: true,
                subtitleSwipeEnabled = prefs[Keys.GESTURE_SUB_SWIPE] ?: true,
                gestureSensitivity = prefs[Keys.GESTURE_SENSITIVITY] ?: 1.0f,
                doubleTapSeekSeconds = prefs[Keys.GESTURE_DT_SECONDS] ?: 10,
                longPressSpeedMultiplier = prefs[Keys.GESTURE_LP_MULT] ?: 2.0f,
                kidsLockEnabled = prefs[Keys.KIDS_LOCK_ENABLED] ?: false
            ),
            subtitles = SubtitleStyleConfig(
                fontSizeSp = prefs[Keys.SUB_FONT_SIZE] ?: 18f,
                textColorArgb = prefs[Keys.SUB_TEXT_COLOR] ?: 0xFFFFFFFF.toInt(),
                backgroundColorArgb = prefs[Keys.SUB_BG_COLOR] ?: 0x88000000.toInt(),
                edgeOutlineEnabled = prefs[Keys.SUB_OUTLINE] ?: true,
                bottomMarginFraction = prefs[Keys.SUB_BOTTOM_FRAC] ?: 0.08f,
                encodingCharset = prefs[Keys.SUB_ENCODING] ?: "UTF-8",
                defaultDelayMs = prefs[Keys.SUB_DELAY_MS] ?: 0L,
                autoDetectExternalSubtitles = prefs[Keys.SUB_AUTO_DETECT] ?: true
            ),
            audioFx = AudioFxConfig(
                equalizerEnabled = prefs[Keys.EQ_ENABLED] ?: false,
                presetName = prefs[Keys.EQ_PRESET] ?: "Flat",
                bandLevelsMb = bandLevels,
                bassBoostStrength = prefs[Keys.BASS_BOOST] ?: 0,
                virtualizerStrength = prefs[Keys.VIRTUALIZER] ?: 0,
                trebleBoostLevel = prefs[Keys.TREBLE_BOOST] ?: 0,
                volumeBoostPercent = prefs[Keys.VOLUME_BOOST] ?: 0,
                leftRightBalance = prefs[Keys.BALANCE] ?: 0f,
                monoAudioEnabled = prefs[Keys.MONO_AUDIO] ?: false
            ),
            privacy = PrivacyConfig(
                hasPinConfigured = !prefs[Keys.PIN_HASH].isNullOrEmpty(),
                appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: true,
                appLockTimeoutSeconds = prefs[Keys.APP_LOCK_TIMEOUT] ?: 30,
                lockScreenPrivacyEnabled = prefs[Keys.LOCKSCREEN_PRIVACY] ?: false,
                playbackPinLockEnabled = prefs[Keys.PLAYBACK_PIN_LOCK] ?: false,
                failedPinAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0,
                pinLockoutUntilMs = prefs[Keys.PIN_LOCKOUT_UNTIL_MS] ?: 0L
            )
        )
    }

    suspend fun updatePlaybackSettings(
        decoderMode: DecoderMode? = null,
        defaultSpeed: Float? = null,
        defaultAspect: AspectRatioMode? = null,
        autoPlayNext: Boolean? = null,
        resumePlayback: Boolean? = null,
        autoRotate: Boolean? = null,
        keepScreenOn: Boolean? = null,
        screenTimeoutOverrideSeconds: Int? = null,
        batterySaverMode: Boolean? = null,
        lowMemoryMode: Boolean? = null
    ) {
        context.pdDataStore.edit { p ->
            decoderMode?.let { p[Keys.DECODER_MODE] = it.name }
            defaultSpeed?.let { p[Keys.DEFAULT_SPEED] = it }
            defaultAspect?.let { p[Keys.DEFAULT_ASPECT] = it.name }
            autoPlayNext?.let { p[Keys.AUTO_PLAY_NEXT] = it }
            resumePlayback?.let { p[Keys.RESUME_PLAYBACK] = it }
            autoRotate?.let { p[Keys.AUTO_ROTATE] = it }
            keepScreenOn?.let { p[Keys.KEEP_SCREEN_ON] = it }
            screenTimeoutOverrideSeconds?.let { p[Keys.SCREEN_TIMEOUT_OVERRIDE] = it }
            batterySaverMode?.let { p[Keys.BATTERY_SAVER] = it }
            lowMemoryMode?.let { p[Keys.LOW_MEMORY] = it }
        }
    }

    suspend fun updateUiAndLibrarySettings(
        themeStyle: PlayerThemeStyle? = null,
        viewLayoutMode: ViewLayoutMode? = null,
        sortField: SortField? = null,
        sortOrder: SortOrder? = null,
        showHiddenFolders: Boolean? = null,
        toolbarShowScreenshot: Boolean? = null,
        toolbarShowFrameStep: Boolean? = null,
        toolbarShowAbRepeat: Boolean? = null,
        toolbarShowAudioOnly: Boolean? = null,
        toolbarShowPip: Boolean? = null
    ) {
        context.pdDataStore.edit { p ->
            themeStyle?.let { p[Keys.THEME_STYLE] = it.name }
            viewLayoutMode?.let { p[Keys.VIEW_LAYOUT] = it.name }
            sortField?.let { p[Keys.SORT_FIELD] = it.name }
            sortOrder?.let { p[Keys.SORT_ORDER] = it.name }
            showHiddenFolders?.let { p[Keys.SHOW_HIDDEN_FOLDERS] = it }
            toolbarShowScreenshot?.let { p[Keys.TB_SCREENSHOT] = it }
            toolbarShowFrameStep?.let { p[Keys.TB_FRAME_STEP] = it }
            toolbarShowAbRepeat?.let { p[Keys.TB_AB_REPEAT] = it }
            toolbarShowAudioOnly?.let { p[Keys.TB_AUDIO_ONLY] = it }
            toolbarShowPip?.let { p[Keys.TB_PIP] = it }
        }
    }

    suspend fun updateGestures(config: GestureConfig) {
        context.pdDataStore.edit { p ->
            p[Keys.GESTURE_BRIGHTNESS] = config.swipeBrightnessEnabled
            p[Keys.GESTURE_VOLUME] = config.swipeVolumeEnabled
            p[Keys.GESTURE_H_SEEK] = config.horizontalSeekEnabled
            p[Keys.GESTURE_DT_SEEK] = config.doubleTapSeekEnabled
            p[Keys.GESTURE_DT_PLAY] = config.doubleTapPlayPauseEnabled
            p[Keys.GESTURE_PINCH_ZOOM] = config.pinchToZoomEnabled
            p[Keys.GESTURE_LONG_PRESS_SPEED] = config.longPressSpeedEnabled
            p[Keys.GESTURE_SUB_SWIPE] = config.subtitleSwipeEnabled
            p[Keys.GESTURE_SENSITIVITY] = config.gestureSensitivity
            p[Keys.GESTURE_DT_SECONDS] = config.doubleTapSeekSeconds
            p[Keys.GESTURE_LP_MULT] = config.longPressSpeedMultiplier
            p[Keys.KIDS_LOCK_ENABLED] = config.kidsLockEnabled
        }
    }

    suspend fun updateSubtitles(config: SubtitleStyleConfig) {
        context.pdDataStore.edit { p ->
            p[Keys.SUB_FONT_SIZE] = config.fontSizeSp
            p[Keys.SUB_TEXT_COLOR] = config.textColorArgb
            p[Keys.SUB_BG_COLOR] = config.backgroundColorArgb
            p[Keys.SUB_OUTLINE] = config.edgeOutlineEnabled
            p[Keys.SUB_BOTTOM_FRAC] = config.bottomMarginFraction
            p[Keys.SUB_ENCODING] = config.encodingCharset
            p[Keys.SUB_DELAY_MS] = config.defaultDelayMs
            p[Keys.SUB_AUTO_DETECT] = config.autoDetectExternalSubtitles
        }
    }

    suspend fun updateAudioFx(config: AudioFxConfig) {
        context.pdDataStore.edit { p ->
            p[Keys.EQ_ENABLED] = config.equalizerEnabled
            p[Keys.EQ_PRESET] = config.presetName
            p[Keys.EQ_BANDS] = config.bandLevelsMb.joinToString(",")
            p[Keys.BASS_BOOST] = config.bassBoostStrength
            p[Keys.VIRTUALIZER] = config.virtualizerStrength
            p[Keys.TREBLE_BOOST] = config.trebleBoostLevel
            p[Keys.VOLUME_BOOST] = config.volumeBoostPercent
            p[Keys.BALANCE] = config.leftRightBalance
            p[Keys.MONO_AUDIO] = config.monoAudioEnabled
        }
    }

    suspend fun savePinCredentials(pinHash: String, pinSalt: String, recoveryHash: String?, recoverySalt: String?) {
        context.pdDataStore.edit { p ->
            p[Keys.PIN_HASH] = pinHash
            p[Keys.PIN_SALT] = pinSalt
            p[Keys.FAILED_PIN_ATTEMPTS] = 0
            p[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
            if (recoveryHash != null && recoverySalt != null) {
                p[Keys.RECOVERY_HASH] = recoveryHash
                p[Keys.RECOVERY_SALT] = recoverySalt
            }
        }
    }

    suspend fun clearPinCredentials() {
        context.pdDataStore.edit { p ->
            p.remove(Keys.PIN_HASH)
            p.remove(Keys.PIN_SALT)
            p.remove(Keys.RECOVERY_HASH)
            p.remove(Keys.RECOVERY_SALT)
            p[Keys.FAILED_PIN_ATTEMPTS] = 0
            p[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
            p[Keys.APP_LOCK_ENABLED] = false
            p[Keys.PLAYBACK_PIN_LOCK] = false
        }
    }

    suspend fun getPinCredentials(): Pair<String, String>? {
        val prefs = context.pdDataStore.data.first()
        val hash = prefs[Keys.PIN_HASH]
        val salt = prefs[Keys.PIN_SALT]
        return if (!hash.isNullOrEmpty() && !salt.isNullOrEmpty()) hash to salt else null
    }

    suspend fun getRecoveryCredentials(): Pair<String, String>? {
        val prefs = context.pdDataStore.data.first()
        val hash = prefs[Keys.RECOVERY_HASH]
        val salt = prefs[Keys.RECOVERY_SALT]
        return if (!hash.isNullOrEmpty() && !salt.isNullOrEmpty()) hash to salt else null
    }

    suspend fun getPinLockoutState(): Pair<Int, Long> {
        val prefs = context.pdDataStore.data.first()
        return (prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0) to (prefs[Keys.PIN_LOCKOUT_UNTIL_MS] ?: 0L)
    }

    suspend fun updatePinLockoutState(failedAttempts: Int, lockoutUntilMs: Long) {
        context.pdDataStore.edit { p ->
            p[Keys.FAILED_PIN_ATTEMPTS] = failedAttempts
            p[Keys.PIN_LOCKOUT_UNTIL_MS] = lockoutUntilMs
        }
    }

    suspend fun updatePrivacyFlags(
        appLockEnabled: Boolean? = null,
        biometricEnabled: Boolean? = null,
        appLockTimeoutSeconds: Int? = null,
        lockScreenPrivacyEnabled: Boolean? = null,
        playbackPinLockEnabled: Boolean? = null
    ) {
        context.pdDataStore.edit { p ->
            appLockEnabled?.let { p[Keys.APP_LOCK_ENABLED] = it }
            biometricEnabled?.let { p[Keys.BIOMETRIC_ENABLED] = it }
            appLockTimeoutSeconds?.let { p[Keys.APP_LOCK_TIMEOUT] = it }
            lockScreenPrivacyEnabled?.let { p[Keys.LOCKSCREEN_PRIVACY] = it }
            playbackPinLockEnabled?.let { p[Keys.PLAYBACK_PIN_LOCK] = it }
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
    }
}
