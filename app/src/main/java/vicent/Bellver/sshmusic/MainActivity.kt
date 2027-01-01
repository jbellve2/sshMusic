package vicent.Bellver.sshmusic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vicent.Bellver.sshmusic.ssh.SshState
import vicent.Bellver.sshmusic.ui.MainViewModel
import vicent.Bellver.sshmusic.ui.components.UpdateDialog
import vicent.Bellver.sshmusic.ui.screens.BrowserScreen
import vicent.Bellver.sshmusic.ui.screens.ConnectScreen
import vicent.Bellver.sshmusic.ui.theme.SshMusicTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SshMusicTheme {
                SshMusicRoot()
            }
        }
    }
}

@Composable
private fun SshMusicRoot(viewModel: MainViewModel = viewModel()) {
    val sshState by viewModel.sshState.collectAsStateWithLifecycle()
    val updateState = viewModel.updateState
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationPermissionAsked by rememberSaveable { mutableStateOf(false) }

    // En tornar de la configuració de permisos, continua automàticament la instal·lació.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumedForUpdate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Si es denega, la reproducció continua funcionant. */ }

    // A Android 13+ cal permís per mostrar la notificació de reproducció.
    LaunchedEffect(sshState is SshState.Connected) {
        if (sshState is SshState.Connected &&
            !notificationPermissionAsked &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionAsked = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    when (val state = sshState) {
        is SshState.Connected -> {
            BrowserScreen(
                connected = state,
                browser = viewModel.browser,
                currentPath = viewModel.currentPath,
                filter = viewModel.filter,
                playerState = viewModel.playerState,
                controllerReady = viewModel.controllerReady,
                randomLoading = viewModel.randomLoading,
                onOpenFolder = viewModel::openFolder,
                onPlayTrack = viewModel::playVisibleTrack,
                onPlayRandom = viewModel::playRandom,
                onNavigate = viewModel::navigateTo,
                onNavigateUp = viewModel::navigateUp,
                onRefresh = viewModel::refresh,
                onRetryLoad = viewModel::retryLoad,
                onDismissError = viewModel::dismissBrowserError,
                onFilterChange = viewModel::onFilterChange,
                onClearFilter = viewModel::clearFilter,
                onDisconnect = viewModel::disconnect,
                onTogglePlayPause = viewModel::togglePlayPause,
                onPrevious = viewModel::previousTrack,
                onNext = viewModel::nextTrack,
                onSeek = viewModel::seekTo,
                onStopPlayback = viewModel::stopPlayback,
                onRetryPlayback = viewModel::retryPlayback,
                onCheckUpdates = viewModel::checkForUpdates
            )
        }

        else -> {
            ConnectScreen(
                form = viewModel.form,
                isConnecting = state is SshState.Connecting,
                errorMessage = viewModel.formError ?: (state as? SshState.Failed)?.message,
                knownHostsNotice = viewModel.knownHostsNotice,
                onFormChange = viewModel::updateForm,
                onConnect = viewModel::connect,
                onClearKnownHosts = viewModel::clearKnownHosts,
                onCheckUpdates = viewModel::checkForUpdates
            )
        }
    }

    UpdateDialog(
        state = updateState,
        onDismiss = viewModel::dismissUpdateDialog,
        onRetryCheck = viewModel::checkForUpdates,
        onOpenPermissionSettings = viewModel::openUpdatePermissionSettings,
        onRetryInstall = viewModel::retryInstallUpdate
    )
}
