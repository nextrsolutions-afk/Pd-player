package com.example

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.PdPlayerApp
import com.example.ui.viewmodel.PdPlayerViewModel
import com.pdplayer.ui.buildPdPipParams
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : FragmentActivity() {

    private val viewModel: PdPlayerViewModel by viewModels()
    private val isInPipModeFlow = MutableStateFlow(false)
    private var incomingUri by mutableStateOf<Uri?>(null)
    private var isVideoPlayerActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val isInPip by isInPipModeFlow.collectAsStateWithLifecycle()
            PdPlayerApp(
                viewModel = viewModel,
                isInPipMode = isInPip,
                incomingExternalUri = incomingUri,
                onConsumeExternalUri = { incomingUri = null },
                onVideoPlayerActiveChanged = { isVideoPlayerActive = it }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                incomingUri = uri
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            viewModel.playbackController.ensureConnected()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkAppLockOnForeground()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackgrounded()
        viewModel.playbackController.saveCurrentProgress()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = viewModel.playbackState.value
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            isVideoPlayerActive &&
            state.isPlaying
        ) {
            runCatching {
                enterPictureInPictureMode(
                    buildPdPipParams(
                        context = this,
                        isPlaying = state.isPlaying,
                        isLocked = viewModel.preferences.value.gestures.kidsLockEnabled,
                        videoWidth = state.videoWidth,
                        videoHeight = state.videoHeight,
                        rotationDegrees = state.rotationDegrees
                    )
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeFlow.value = isInPictureInPictureMode
    }
}
