package com.kimia.recorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import com.kimia.recorder.ui.KimiaBackgroundBrush
import com.kimia.recorder.ui.KimiaBorderBrush
import com.kimia.recorder.ui.KimiaCardBrush
import com.kimia.recorder.ui.KimiaColors
import com.kimia.recorder.ui.components.KimiaMotion
import com.kimia.recorder.ui.components.KimiaGlowBackground
import com.kimia.recorder.ui.components.rememberReducedMotion
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.ui.DiagnosticsScreen
import com.kimia.recorder.ui.HomeScreen
import com.kimia.recorder.ui.KimiaTheme
import com.kimia.recorder.ui.RecorderViewModel
import com.kimia.recorder.ui.RecordingsScreen
import com.kimia.recorder.ui.SettingsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KimiaTheme {
                Surface(modifier = Modifier) {
                    AppRoot()
                }
            }
        }
    }
}

private enum class Screen { HOME, SETTINGS, RECORDINGS, DIAGNOSTICS }

@Composable
private fun AppRoot(vm: RecorderViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by vm.settings.collectAsStateWithLifecycle()
    val recorderState by vm.recorderState.collectAsStateWithLifecycle()
    val recordings by vm.recordings.collectAsStateWithLifecycle()

    var screenName by rememberSaveable { mutableStateOf(Screen.HOME.name) }
    val screen = runCatching { Screen.valueOf(screenName) }.getOrDefault(Screen.HOME)

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        overlayGranted = Settings.canDrawOverlays(context)
    }

    fun showMessage(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    // Permission chain, requested lazily at the moment the user presses
    // Record (never at first launch): notifications (API 33+) -> microphone
    // (only when the audio mode needs it) -> MediaProjection consent.
    // Declaration order matters: each launcher's callback may only reference
    // launchers/functions declared above it.
    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            vm.startRecording(result.resultCode, data)
        } else {
            showMessage(context.getString(R.string.error_permission_denied))
        }
    }

    fun requestProjection() {
        val projectionManager =
            context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            // Continue without the microphone: the service degrades to
            // video-only (or internal-only) and logs the reason. The user
            // can grant the permission later in system Settings.
            showMessage(context.getString(R.string.error_audio_permission))
        }
        requestProjection()
    }

    fun requestAudioThenProjection() {
        val needsAudio = settings.audioMode != AudioMode.OFF
        val audioGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (needsAudio && !audioGranted) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            requestProjection()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        requestAudioThenProjection()
    }

    fun startRecordingFlow() {
        val needsNotifications = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsNotifications) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestAudioThenProjection()
        }
    }

    fun openLastRecording() {
        val uriString = recorderState.lastOutputUri
        val path = recorderState.lastOutputName
        val intent = when {
            uriString != null -> Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(uriString), "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            path != null -> {
                // Fallback file store: open via the app-specific Movies dir is
                // not directly accessible; ask the system by content uri is
                // unavailable, so report the location instead.
                showMessage(path)
                return
            }
            else -> return
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            showMessage(context.getString(R.string.error_recording_failed_fallback))
        }
    }

    fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            showMessage(context.getString(R.string.error_overlay_permission))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        bottomBar = {
            // Floating glass tab bar (v2): card-gradient pill surface with
            // a gradient hairline border; items keep Material3 behavior
            // with cyan selection tokens.
            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .background(KimiaCardBrush, RoundedCornerShape(28.dp))
                    .border(1.dp, KimiaBorderBrush, RoundedCornerShape(28.dp)),
            ) {
                NavigationBar(
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = screen == Screen.HOME,
                        onClick = { screenName = Screen.HOME.name },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_home)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = KimiaColors.Accent,
                        selectedTextColor = KimiaColors.Accent,
                        indicatorColor = KimiaColors.Accent.copy(alpha = 0.18f),
                        unselectedIconColor = KimiaColors.TextMuted,
                        unselectedTextColor = KimiaColors.TextMuted,
                    ),
                    )
                    NavigationBarItem(
                        selected = screen == Screen.SETTINGS,
                        onClick = { screenName = Screen.SETTINGS.name },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_settings)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = KimiaColors.Accent,
                        selectedTextColor = KimiaColors.Accent,
                        indicatorColor = KimiaColors.Accent.copy(alpha = 0.18f),
                        unselectedIconColor = KimiaColors.TextMuted,
                        unselectedTextColor = KimiaColors.TextMuted,
                    ),
                    )
                    NavigationBarItem(
                        selected = screen == Screen.DIAGNOSTICS,
                        onClick = { screenName = Screen.DIAGNOSTICS.name },
                        icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_diagnostics)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = KimiaColors.Accent,
                        selectedTextColor = KimiaColors.Accent,
                        indicatorColor = KimiaColors.Accent.copy(alpha = 0.18f),
                        unselectedIconColor = KimiaColors.TextMuted,
                        unselectedTextColor = KimiaColors.TextMuted,
                    ),
                    )
                    NavigationBarItem(
                        selected = screen == Screen.RECORDINGS,
                        onClick = { screenName = Screen.RECORDINGS.name },
                        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_recordings)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = KimiaColors.Accent,
                        selectedTextColor = KimiaColors.Accent,
                        indicatorColor = KimiaColors.Accent.copy(alpha = 0.18f),
                        unselectedIconColor = KimiaColors.TextMuted,
                        unselectedTextColor = KimiaColors.TextMuted,
                    ),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KimiaBackgroundBrush)
                .padding(innerPadding),
        ) {
            // Static ambient glow + dot grid behind every screen (one
            // draw, no animation - see the KimiaTheme performance note).
            KimiaGlowBackground()
            val reducedMotion = rememberReducedMotion()
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    (fadeIn(tween(KimiaMotion.screenFadeMs(reducedMotion))) +
                        slideInHorizontally(tween(KimiaMotion.screenSlideMs(reducedMotion))) { it / 3 }) togetherWith
                        (fadeOut(tween(KimiaMotion.screenFadeMs(reducedMotion))) +
                            slideOutHorizontally(tween(KimiaMotion.screenSlideMs(reducedMotion))) { -it / 3 })
                },
                label = "screenTransition",
            ) { targetScreen ->
            when (targetScreen) {
                Screen.HOME -> HomeScreen(
                    state = recorderState,
                    settings = settings,
                    onStartClick = { startRecordingFlow() },
                    onStopClick = { vm.stopRecording() },
                    onPauseToggle = { vm.togglePause() },
                    onProfileSelected = { profile -> vm.applyProfile(profile) },
                    onViewLastRecording = { openLastRecording() },
                    recordings = recordings,
                    onOpenRecordings = { screenName = Screen.RECORDINGS.name },
                    onRefreshRecordings = { vm.refreshRecordings() },
                )
                Screen.SETTINGS -> SettingsScreen(
                    settings = settings,
                    overlayGranted = overlayGranted,
                    onProfileSelected = { profile -> vm.applyProfile(profile) },
                    onManualChange = { transform -> vm.updateCustom(transform) },
                    onSettingsChange = { transform -> vm.updateSettings(transform) },
                    onRequestOverlayPermission = { requestOverlayPermission() },
                )
                Screen.RECORDINGS -> RecordingsScreen(viewModel = vm)
                Screen.DIAGNOSTICS -> DiagnosticsScreen(state = recorderState)
            }
            }
        }
    }
}
