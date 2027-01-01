package vicent.Bellver.sshmusic.ui

import android.app.Application
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vicent.Bellver.sshmusic.SshMusicApplication
import vicent.Bellver.sshmusic.data.ConnectionForm
import vicent.Bellver.sshmusic.data.PlaybackStateStore
import vicent.Bellver.sshmusic.data.SettingsStore
import vicent.Bellver.sshmusic.playback.CoverArtFetcher
import vicent.Bellver.sshmusic.playback.PlaybackService
import vicent.Bellver.sshmusic.playback.folderDisplayName
import vicent.Bellver.sshmusic.playback.mediaItemForRemotePath
import vicent.Bellver.sshmusic.playback.parseTrackMetadata
import vicent.Bellver.sshmusic.ssh.ConnectionRequest
import vicent.Bellver.sshmusic.ssh.RemoteEntry
import vicent.Bellver.sshmusic.ssh.RemoteTrack
import vicent.Bellver.sshmusic.ssh.SshState
import vicent.Bellver.sshmusic.ssh.filterEntries
import vicent.Bellver.sshmusic.ssh.parentRemotePath
import vicent.Bellver.sshmusic.update.GitHubUpdater
import vicent.Bellver.sshmusic.update.InstallPermissionRequiredException
import vicent.Bellver.sshmusic.update.UpdateRelease
import vicent.Bellver.sshmusic.update.UpdateUiState
import vicent.Bellver.sshmusic.update.isNewerVersion
import java.io.File
import java.io.IOException
import java.util.Locale

data class BrowserUiState(
    val entries: List<RemoteEntry> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val coverPath: String? = null
)

data class PlayerUiState(
    val hasMedia: Boolean = false,
    val currentMediaId: String? = null,
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playWhenReady: Boolean = false,
    val positionMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SshMusicApplication
    private val settingsStore = SettingsStore(application)
    private val playbackStateStore = PlaybackStateStore(application)
    private val controllerFuture: ListenableFuture<MediaController>
    private var controller: MediaController? = null
    private var browserJob: Job? = null
    private var restoreJob: Job? = null
    private var restoreAttempted = false

    val sshManager = app.sshManager
    val sshState = sshManager.state

    var form by mutableStateOf(settingsStore.loadForm())
        private set
    var formError by mutableStateOf<String?>(null)
        private set
    var knownHostsNotice by mutableStateOf<String?>(null)
        private set

    var currentPath by mutableStateOf<String?>(null)
        private set
    var filter by mutableStateOf("")
        private set
    var browser by mutableStateOf(BrowserUiState())
        private set

    var playerState by mutableStateOf(PlayerUiState())
        private set
    var controllerReady by mutableStateOf(false)
        private set
    private var playbackError by mutableStateOf<String?>(null)

    var randomLoading by mutableStateOf(false)
        private set
    private var randomJob: Job? = null

    private val updater = GitHubUpdater(application)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var updateJob: Job? = null
    var updateState by mutableStateOf<UpdateUiState>(UpdateUiState.Hidden)
        private set

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncPlayerState()
        }

        override fun onPlayerError(error: PlaybackException) {
            playbackError = friendlyPlaybackError(error)
            syncPlayerState()
        }
    }

    init {
        val sessionToken = SessionToken(
            application,
            ComponentName(application, PlaybackService::class.java)
        )
        controllerFuture = MediaController.Builder(application, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                try {
                    val connectedController = controllerFuture.get()
                    controller = connectedController
                    connectedController.addListener(playerListener)
                    controllerReady = true
                    syncPlayerState()
                    maybeRestorePlayback()
                } catch (_: Exception) {
                    playbackError = "No s'ha pogut iniciar el reproductor."
                    syncPlayerState()
                }
            },
            ContextCompat.getMainExecutor(application)
        )

        viewModelScope.launch {
            sshManager.state.collect { state ->
                when (state) {
                    is SshState.Connected -> {
                        if (currentPath == null) {
                            loadDirectory(state.startPath, resetFilter = true)
                        }
                        maybeRestorePlayback()
                    }

                    is SshState.Disconnected, is SshState.Failed -> {
                        browserJob?.cancel()
                        restoreJob?.cancel()
                        restoreJob = null
                        restoreAttempted = false
                        currentPath = null
                        filter = ""
                        browser = BrowserUiState()
                    }

                    is SshState.Connecting -> Unit
                }
            }
        }

        // Actualitza la posició mentre sona música perquè la barra de progrés es mogui.
        viewModelScope.launch {
            while (isActive) {
                val c = controller
                if (c != null && playerState.hasMedia &&
                    (playerState.isPlaying || playerState.isBuffering)
                ) {
                    val duration = playerState.durationMs
                    val position = c.currentPosition.coerceAtLeast(0L)
                    val buffered = c.bufferedPosition.coerceAtLeast(0L)
                    playerState = playerState.copy(
                        positionMs = if (duration > 0) position.coerceAtMost(duration) else position,
                        bufferedMs = if (duration > 0) buffered.coerceAtMost(duration) else buffered
                    )
                }
                delay(250)
            }
        }
    }

    // --- Actualitzacions des de GitHub ----------------------------------------------------

    /**
     * Comprova l'última release publicada a GitHub; si és més nova que la versió instal·lada,
     * en descarrega l'APK i obre l'instal·lador del sistema.
     */
    fun checkForUpdates() {
        if (updateState.isBusy) return
        updateJob?.cancel()
        updateState = UpdateUiState.Checking
        updateJob = viewModelScope.launch {
            try {
                val currentVersion = updater.currentVersionName()
                val release = withContext(Dispatchers.IO) { updater.fetchLatestRelease() }
                if (!isNewerVersion(release.versionName, currentVersion)) {
                    updateState = UpdateUiState.UpToDate(currentVersion)
                    return@launch
                }
                updateState = UpdateUiState.Downloading(release, 0)
                val apkFile = withContext(Dispatchers.IO) {
                    updater.downloadApk(release) { percent ->
                        mainHandler.post {
                            val state = updateState
                            if (state is UpdateUiState.Downloading && state.release == release) {
                                updateState = state.copy(progressPercent = percent)
                            }
                        }
                    }
                }
                if (!isActive) return@launch
                openUpdateInstaller(release, apkFile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateState = UpdateUiState.Failed(friendlyUpdateError(e))
            }
        }
    }

    private fun openUpdateInstaller(release: UpdateRelease, apkFile: File) {
        if (!updater.canInstallPackages()) {
            updateState = UpdateUiState.PermissionRequired(release, apkFile)
            return
        }
        runCatching { updater.openInstaller(apkFile) }
            .onSuccess { updateState = UpdateUiState.ReadyToInstall(release, apkFile) }
            .onFailure { error ->
                updateState = if (error is InstallPermissionRequiredException) {
                    UpdateUiState.PermissionRequired(release, apkFile)
                } else {
                    UpdateUiState.Failed(
                        error.message ?: "No s'ha pogut obrir l'instal·lador del sistema."
                    )
                }
            }
    }

    fun openUpdatePermissionSettings() {
        updater.openInstallPermissionSettings()
    }

    fun retryInstallUpdate() {
        val state = updateState
        when (state) {
            is UpdateUiState.PermissionRequired -> openUpdateInstaller(state.release, state.apkFile)
            is UpdateUiState.ReadyToInstall -> openUpdateInstaller(state.release, state.apkFile)
            else -> Unit
        }
    }

    fun onAppResumedForUpdate() {
        val state = updateState
        if (state is UpdateUiState.PermissionRequired && updater.canInstallPackages()) {
            openUpdateInstaller(state.release, state.apkFile)
        }
    }

    fun dismissUpdateDialog() {
        if (updateState.isBusy) return
        updateState = UpdateUiState.Hidden
    }

    private fun friendlyUpdateError(error: Throwable): String {
        val message = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .firstOrNull { it.isNotBlank() }
            ?: error.javaClass.simpleName
        val lower = message.lowercase(Locale.ROOT)
        return when {
            "unable to resolve host" in lower ||
                "unknownhost" in lower ||
                "no address associated" in lower ||
                "failed to connect" in lower ->
                "No s'ha pogut connectar amb GitHub. Comprova la connexió a internet."
            "timeout" in lower || "timed out" in lower ->
                "Temps d'espera exhaurit en connectar amb GitHub."
            else -> message
        }
    }

    // --- Formulari de connexió ------------------------------------------------------------

    fun updateForm(newForm: ConnectionForm) {
        form = newForm
        formError = null
    }

    fun connect() {
        if (sshState.value is SshState.Connecting) return

        val rawHost = form.host.trim().removePrefix("ssh://").trim()
        val host = rawHost.trimEnd('/')
        val port = form.port.toIntOrNull()
        val username = form.username.trim()
        val password = form.password

        val validationError = when {
            host.isBlank() -> "Introdueix el servidor (host o adreça IP)."
            host.any { it.isWhitespace() } -> "El servidor no pot contenir espais."
            rawHost.contains('/') ->
                "Introdueix només el servidor, sense cap ruta."
            port == null || port !in 1..65535 -> "El port ha de ser un número entre 1 i 65535."
            username.isBlank() -> "Introdueix el nom d'usuari."
            password.isEmpty() -> "Introdueix la contrasenya."
            else -> null
        }
        if (validationError != null) {
            formError = validationError
            return
        }

        formError = null
        knownHostsNotice = null
        val cleanForm = form.copy(host = host, username = username)
        settingsStore.saveForm(cleanForm)

        // Conserva l'estat desat per poder reprendre la mateixa cançó si es reconnecta
        // al mateix servidor.
        restoreAttempted = false
        stopPlaybackInternal(clearSavedState = false)
        browserJob?.cancel()
        currentPath = null
        filter = ""
        browser = BrowserUiState()

        val request = ConnectionRequest(
            host = host,
            port = port!!,
            username = username,
            password = password,
            startPath = form.remotePath.trim()
        )
        viewModelScope.launch(Dispatchers.IO) {
            sshManager.connect(request)
        }
    }

    fun disconnect() {
        restoreAttempted = true
        stopPlaybackInternal(clearSavedState = true)
        viewModelScope.launch(Dispatchers.IO) {
            sshManager.disconnect()
        }
    }

    fun clearKnownHosts() {
        sshManager.clearKnownHosts()
        knownHostsNotice = "S'han esborrat les claus de servidor desades."
    }

    // --- Navegació SFTP -------------------------------------------------------------------

    fun loadDirectory(path: String, resetFilter: Boolean) {
        browserJob?.cancel()
        if (resetFilter) filter = ""
        browser = browser.copy(isLoading = true, errorMessage = null)
        browserJob = viewModelScope.launch {
            try {
                val listing = withContext(Dispatchers.IO) { sshManager.listDirectory(path) }
                currentPath = listing.path
                browser = BrowserUiState(entries = listing.entries, isLoading = false, coverPath = listing.coverPath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                browser = browser.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "No s'ha pogut llegir la carpeta."
                )
            }
        }
    }

    fun openFolder(entry: RemoteEntry) {
        if (entry.isDirectory) loadDirectory(entry.path, resetFilter = true)
    }

    fun navigateTo(path: String) {
        if (path != currentPath) loadDirectory(path, resetFilter = true)
    }

    fun navigateUp() {
        val path = currentPath ?: return
        val parent = parentRemotePath(path)
        if (parent != path) loadDirectory(parent, resetFilter = true)
    }

    fun refresh() {
        val path = currentPath ?: return
        loadDirectory(path, resetFilter = false)
    }

    fun retryLoad() {
        val path = currentPath
            ?: (sshState.value as? SshState.Connected)?.startPath
            ?: return
        loadDirectory(path, resetFilter = currentPath == null)
    }

    fun dismissBrowserError() {
        browser = browser.copy(errorMessage = null)
    }

    fun onFilterChange(value: String) {
        filter = value
    }

    fun clearFilter() {
        filter = ""
    }

    // --- Reproducció ----------------------------------------------------------------------

    /**
     * Reprodueix [entry] dins de la cua de cançons visibles (respectant el filtre de cerca).
     */
    fun playVisibleTrack(entry: RemoteEntry) {
        val queue = filterEntries(browser.entries, filter)
        playTrack(entry, queue)
    }

    /**
     * Reprodueix [entry] dins de la cua indicada.
     */
    fun playTrack(entry: RemoteEntry, queue: List<RemoteEntry>) {
        val c = controller ?: return
        val tracks = queue.filter { !it.isDirectory }
        if (tracks.isEmpty()) return
        cancelRandomLoading()

        val startIndex = tracks.indexOfFirst { it.path == entry.path }.let { if (it >= 0) it else 0 }
        val folderName = currentPath?.let(::folderDisplayName) ?: "Música remota"
        val cover = browser.coverPath
        viewModelScope.launch {
            val coverBytes = withContext(Dispatchers.IO) {
                cover?.let { runCatching { sshManager.readBytes(it) }.getOrNull() }
                    ?: CoverArtFetcher.fetch(
                        album = folderName,
                        artist = tracks.firstNotNullOfOrNull { parseTrackMetadata(it.name).artist }
                    )
            }
            // Només la pista actual porta la caràtula incrustada; la resta es carreguen quan
            // passen a sonar per no inflar la llista de la sessió (límit del Binder).
            val items = tracks.mapIndexed { index, entry ->
                mediaItemFor(entry, folderName, if (index == startIndex) coverBytes else null)
            }
            playbackError = null
            c.shuffleModeEnabled = false
            c.setMediaItems(items, startIndex, 0L)
            c.prepare()
            c.play()
            syncPlayerState()
        }
    }

    /**
     * Reprodueix aleatòriament totes les cançons de la carpeta actual (incloent subcarpetes).
     *
     * Comença de seguida amb una cançó a l'atzar del primer lot trobat, mentre el
     * recorregut SFTP continua en segon pla. Quan acaba de recórrer tot l'arbre, afegeix a la
     * cua la resta de cançons de totes les carpetes ben barrejades, de manera que la selecció
     * no es limita a un sol àlbum. Només es carrega la caràtula de la primera pista.
     */
    fun playRandom() {
        val c = controller ?: return
        val path = currentPath ?: return
        if (randomLoading) return
        randomLoading = true
        browser = browser.copy(errorMessage = null)

        var job: Job? = null
        job = viewModelScope.launch {
            val firstBatch = CompletableDeferred<List<RemoteTrack>>()
            val allTracks = CompletableDeferred<List<RemoteTrack>>()
            val collector = launch(Dispatchers.IO) {
                try {
                    val tracks = sshManager.collectAudioFiles(
                        path = path,
                        onBatch = { batch -> firstBatch.complete(batch) },
                        shouldContinue = { isActive }
                    )
                    firstBatch.complete(emptyList())
                    allTracks.complete(tracks)
                } catch (e: Throwable) {
                    firstBatch.completeExceptionally(e)
                    allTracks.completeExceptionally(e)
                    if (e is CancellationException) throw e
                }
            }

            var started = false
            try {
                val first = firstBatch.await()
                if (first.isEmpty()) {
                    browser = browser.copy(errorMessage = "No s'ha trobat cap cançó en aquesta carpeta.")
                    return@launch
                }

                val startTrack = first.random()
                // Només es llegeix la imatge local per començar de seguida; si la carpeta no
                // en té, la caràtula d'internet es baixarà en segon pla.
                val localCover = withContext(Dispatchers.IO) {
                    loadLocalCoverFor(startTrack)
                }
                val startItem = mediaItemFor(
                    startTrack.entry,
                    folderDisplayName(startTrack.folderPath),
                    localCover
                )
                playbackError = null
                c.shuffleModeEnabled = false
                c.setMediaItems(listOf(startItem), 0, 0L)
                c.prepare()
                c.play()
                syncPlayerState()
                started = true

                // Espera que acabi el recorregut en segon pla i afegeix la resta barrejada.
                val tracks = try {
                    allTracks.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                val rest = tracks
                    .filter { it.entry.path != startTrack.entry.path }
                    .shuffled()
                if (rest.isNotEmpty()) {
                    val items = rest.map { track ->
                        mediaItemFor(track.entry, folderDisplayName(track.folderPath))
                    }
                    c.addMediaItems(items)
                    syncPlayerState()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!started) {
                    browser = browser.copy(
                        errorMessage = e.message ?: "No s'han pogut carregar les cançons aleatòries."
                    )
                }
            } finally {
                collector.cancel()
                if (randomJob === job) {
                    randomJob = null
                    randomLoading = false
                }
            }
        }
        randomJob = job
    }

    private fun loadLocalCoverFor(track: RemoteTrack): ByteArray? =
        track.coverPath?.let { path ->
            runCatching { sshManager.readBytes(path) }.getOrNull()
        }

    private fun cancelRandomLoading() {
        randomJob?.cancel()
        randomJob = null
        randomLoading = false
    }

    private fun mediaItemFor(entry: RemoteEntry, folderName: String, artworkData: ByteArray? = null): MediaItem =
        mediaItemForRemotePath(entry.path, folderName, artworkData)

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return

        when {
            c.playbackState == Player.STATE_IDLE -> {
                playbackError = null
                c.prepare()
                c.play()
            }

            c.playbackState == Player.STATE_ENDED -> {
                playbackError = null
                c.seekTo(0, 0L)
                c.play()
            }

            c.playWhenReady -> c.pause()
            else -> c.play()
        }
        syncPlayerState()
    }

    fun nextTrack() {
        val c = controller ?: return
        if (c.hasNextMediaItem()) c.seekToNextMediaItem()
    }

    fun previousTrack() {
        val c = controller ?: return
        if (c.currentPosition > 3_000L) {
            c.seekTo(0L)
        } else if (c.hasPreviousMediaItem()) {
            c.seekToPreviousMediaItem()
        } else {
            c.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        val duration = playerState.durationMs
        val target = if (duration > 0) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        playbackError = null
        c.seekTo(target)
        playerState = playerState.copy(positionMs = target, errorMessage = null)
    }

    /**
     * Recarrega la reproducció quan l'usuari prem «Recarrega» després d'un error (p. ex.
     * «Source error» per manca de cobertura). Torna a connectar la sessió SSH i reconstrueix
     * la font de mitjans a la mateixa pista i posició, de manera que no cal reiniciar l'app.
     */
    fun retryPlayback() {
        val c = controller ?: return
        val count = c.mediaItemCount
        if (count == 0) return
        val index = c.currentMediaItemIndex.takeIf { it in 0 until count } ?: 0
        val position = c.currentPosition.coerceAtLeast(0L)
        val items = (0 until count).map { c.getMediaItemAt(it) }

        playbackError = null
        playerState = playerState.copy(isBuffering = true, errorMessage = null)
        viewModelScope.launch {
            // La reconnexió és bloquejant i, si la cobertura encara no ha tornat, no passa res:
            // es torna a provar cada cop que l'usuari prem el botó.
            withContext(Dispatchers.IO) { sshManager.reconnectNow() }
            val current = controller ?: return@launch
            if (current.mediaItemCount == 0) return@launch
            playbackError = null
            runCatching {
                current.stop()
                current.setMediaItems(items, index, position)
                current.prepare()
                current.play()
            }.onFailure { error ->
                playbackError = error.message ?: "No s'ha pogut recarregar la reproducció."
            }
            syncPlayerState()
        }
    }

    fun stopPlayback() {
        restoreAttempted = true
        stopPlaybackInternal(clearSavedState = true)
    }

    private fun stopPlaybackInternal(clearSavedState: Boolean) {
        cancelRandomLoading()
        restoreJob?.cancel()
        restoreJob = null
        val c = controller
        playbackError = null
        c?.stop()
        c?.clearMediaItems()
        playerState = PlayerUiState()
        if (clearSavedState) {
            playbackStateStore.clear()
        }
    }

    /**
     * Recupera l'última sessió desada (cua, pista i posició) quan el reproductor és buit i
     * la sessió SSH ja està connectada. Es deixa preparada i en pausa al mateix punt.
     */
    private fun maybeRestorePlayback() {
        if (restoreAttempted) return
        val c = controller ?: return
        if (!controllerReady) return
        val connected = sshState.value as? SshState.Connected ?: return
        if (c.mediaItemCount > 0) {
            restoreAttempted = true
            return
        }
        restoreAttempted = true
        restoreJob = viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { playbackStateStore.load() } ?: return@launch
            if (saved.scope.isNotEmpty() && saved.scope != playbackScope(connected)) {
                withContext(Dispatchers.IO) { playbackStateStore.clear() }
                return@launch
            }
            val items = withContext(Dispatchers.IO) {
                saved.mediaIds.map { path -> mediaItemForRemotePath(path) }
            }
            val currentController = controller ?: return@launch
            if (items.isEmpty() || currentController.mediaItemCount > 0) return@launch
            val index = saved.currentIndex.coerceIn(0, items.lastIndex)
            playbackError = null
            currentController.shuffleModeEnabled = false
            currentController.setMediaItems(items, index, saved.resumePositionMs)
            currentController.prepare()
            syncPlayerState()
        }
    }

    private fun playbackScope(state: SshState.Connected): String =
        "${state.host.trim().lowercase(Locale.ROOT)}:${state.port}:${state.username}"

    private fun syncPlayerState() {
        val c = controller ?: run {
            playerState = PlayerUiState(errorMessage = playbackError)
            return
        }
        val item = c.currentMediaItem
        val metadata = c.mediaMetadata
        val rawDuration = c.duration
        val duration = if (rawDuration == C.TIME_UNSET || rawDuration < 0L) 0L else rawDuration
        val rawPosition = c.currentPosition.coerceAtLeast(0L)
        val position = if (duration > 0L) rawPosition.coerceAtMost(duration) else rawPosition
        val rawBuffered = c.bufferedPosition.coerceAtLeast(0L)
        val buffered = if (duration > 0L) rawBuffered.coerceAtMost(duration) else rawBuffered
        val hasMedia = item != null && c.mediaItemCount > 0
        val fallbackTitle = item?.mediaId
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            .orEmpty()

        playerState = PlayerUiState(
            hasMedia = hasMedia,
            currentMediaId = item?.mediaId,
            title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() },
            album = metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() },
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            playWhenReady = c.playWhenReady,
            positionMs = position,
            bufferedMs = buffered,
            durationMs = duration,
            hasPrevious = c.hasPreviousMediaItem(),
            hasNext = c.hasNextMediaItem(),
            errorMessage = playbackError
        )
    }

    private fun friendlyPlaybackError(error: PlaybackException): String {
        val ioCause = generateSequence<Throwable>(error.cause) { it.cause }
            .filterIsInstance<IOException>()
            .firstOrNull { !it.message.isNullOrBlank() && it.message != "Source error" }
        if (ioCause?.message != null) return ioCause.message!!

        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "No s'ha pogut connectar amb el servidor SSH."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Temps d'espera exhaurit en llegir el fitxer."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "El fitxer ja no existeix al servidor."
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                "No tens permisos per llegir aquest fitxer."
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                "Aquest fitxer d'àudio no es pot descodificar."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                "El fitxer no té un format d'àudio vàlid."
            else -> "No s'ha pogut reproduir el fitxer."
        }
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
