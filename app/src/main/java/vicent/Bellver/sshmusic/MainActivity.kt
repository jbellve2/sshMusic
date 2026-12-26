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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vicent.Bellver.sshmusic.ssh.SshState
import vicent.Bellver.sshmusic.ui.MainViewModel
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
    val context = LocalContext.current
    var notificationPermissionAsked by rememberSaveable { mutableStateOf(false) }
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
                onRetryPlayback = viewModel::retryPlayback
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
                onClearKnownHosts = viewModel::clearKnownHosts
            )
        }
    }
}
