package vicent.Bellver.sshmusic.ssh

import android.content.Context
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchChangedHostKeyException
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vicent.Bellver.sshmusic.data.SettingsStore
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * Gestiona una única sessió SSH/SFTP compartida entre la interfície i el servei de
 * reproducció. Les operacions de navegació fan servir un canal SFTP de control i cada
 * lectura d'àudio obre el seu propi canal, de manera que es pot navegar mentre sona música.
 */
class SshManager(context: Context) {

    private val settingsStore = SettingsStore(context.applicationContext)

    private val connectLock = Any()
    private val controlLock = Any()

    private val _state = MutableStateFlow<SshState>(SshState.Disconnected)
    val state: StateFlow<SshState> = _state.asStateFlow()

    @Volatile
    private var session: Session? = null

    @Volatile
    private var control: ChannelSftp? = null

    // Només es conserven mentre la sessió és activa (per poder reconectar si es cau la xarxa).
    @Volatile
    private var credentials: ConnectionRequest? = null

    fun connect(request: ConnectionRequest) {
        synchronized(connectLock) {
            connectLocked(request)
        }
    }

    /**
     * Connecta només si no hi ha cap sessió activa. Serveix perquè el servei de reproducció
     * (i Android Auto) pugui connectar-se sol quan l'app encara no s'ha obert.
     */
    fun ensureConnected(request: ConnectionRequest): Boolean = synchronized(connectLock) {
        if (isSessionReady()) {
            true
        } else {
            connectLocked(request)
            _state.value is SshState.Connected
        }
    }

    /**
     * Intenta connectar amb les dades desades (cal que la contrasenya s'hagi recordat).
     * És una operació bloquejant: s'ha de cridar des d'un fil d'entrada/sortida.
     */
    fun ensureConnectedFromSaved(): Boolean {
        if (isSessionReady()) return true
        val request = savedConnectionRequest() ?: return false
        return ensureConnected(request)
    }

    /**
     * Tanca la sessió actual (encara que JSch la cregui viva) i torna a connectar amb les
     * mateixes credencials. Serveix perquè el botó de recarregar pugui recuperar la
     * reproducció quan torna la cobertura, sense haver de reiniciar l'app.
     *
     * És una operació bloquejant: cal cridar-la des d'un fil d'entrada/sortida.
     */
    fun reconnectNow(): Boolean = synchronized(connectLock) {
        val active = credentials ?: savedConnectionRequest() ?: return@synchronized false
        cleanupCurrent()
        try {
            reconnectLocked(active)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun savedConnectionRequest(): ConnectionRequest? {
        val saved = settingsStore.loadForm()
        val host = saved.host.trim().removePrefix("ssh://").trim().trimEnd('/')
        val port = saved.port.toIntOrNull()?.takeIf { it in 1..65535 } ?: 22
        val username = saved.username.trim()
        if (host.isBlank() || username.isBlank() || saved.password.isEmpty()) return null
        return ConnectionRequest(
            host = host,
            port = port,
            username = username,
            password = saved.password,
            startPath = saved.remotePath.trim()
        )
    }

    /**
     * Identifica el servidor per separat les còpies en memòria cau de fitxers de servidors
     * diferents que tinguin la mateixa ruta.
     */
    fun cacheScope(): String {
        val active = credentials ?: return "default"
        return "${active.host.trim().lowercase(Locale.ROOT)}:${active.port}:${active.username}"
    }

    private fun isSessionReady(): Boolean {
        val currentSession = session
        val currentControl = control
        return _state.value is SshState.Connected &&
            currentSession != null && currentSession.isConnected &&
            currentControl != null && currentControl.isConnected
    }

    private fun connectLocked(request: ConnectionRequest) {
        credentials = null
        cleanupCurrent()
        _state.value = SshState.Connecting(request.host, request.port)
        try {
            val opened = openSession(request)
            val newControl = openControlChannel(opened.session)
            try {
                val home = newControl.home ?: "/"
                val realStart = resolveStartPath(newControl, request.startPath, home)
                session = opened.session
                control = newControl
                credentials = request.copy(startPath = realStart)
                _state.value = SshState.Connected(
                    host = request.host,
                    port = request.port,
                    username = request.username,
                    homePath = home,
                    startPath = realStart,
                    hostKeyFingerprint = opened.fingerprint
                )
            } catch (e: Exception) {
                runCatching { newControl.disconnect() }
                runCatching { opened.session.disconnect() }
                throw e
            }
        } catch (e: Exception) {
            cleanupCurrent()
            credentials = null
            _state.value = SshState.Failed(friendlyConnectMessage(e, request))
        }
    }

    fun disconnect() {
        synchronized(connectLock) {
            credentials = null
            cleanupCurrent()
            _state.value = SshState.Disconnected
        }
    }

    fun clearKnownHosts() {
        settingsStore.clearKnownHosts()
    }

        /**
     * Llegeix el contingut d'una carpeta remota. Només retorna carpetes i fitxers d'àudio
     * amb un format suportat (vegeu [AUDIO_MIME_TYPES]).
     * També detecta una imatge de caràtula (cover/folder/front...) per mostrar-la al reproductor.
     */
    fun listDirectory(path: String): RemoteListing = synchronized(controlLock) {
        val sftp = ensureControlLocked()
        try {
            val realPath = normalizeRemotePath(sftp.realpath(path))
            val attrs = sftp.stat(realPath)
            if (!attrs.isDir) {
                throw IOException("La ruta no és una carpeta: ")
            }
            val rawEntries = sftp.ls(realPath)

            val entries = ArrayList<RemoteEntry>(rawEntries.size)
            val imageNames = ArrayList<String>(4)
            for (entry in rawEntries) {
                val name = entry.filename
                if (name == "." || name == ".." || name.startsWith(".")) continue

                val fullPath = joinRemotePath(realPath, name)
                var entryAttrs = entry.attrs
                var isDirectory = entryAttrs.isDir

                if (entryAttrs.isLink) {
                    try {
                        entryAttrs = sftp.stat(fullPath)
                        isDirectory = entryAttrs.isDir
                    } catch (_: SftpException) {
                        // Enllaç trencat: no el mostrem.
                        continue
                    }
                }

                if (!isDirectory && isCoverImageName(name)) {
                    imageNames += name
                }

                val isAudio = !isDirectory && isSupportedAudioName(name)
                if (!isDirectory && !isAudio) continue

                entries += RemoteEntry(
                    name = name,
                    path = fullPath,
                    isDirectory = isDirectory,
                    sizeBytes = entryAttrs.size,
                    modifiedEpochSeconds = entryAttrs.mTime.toLong().takeIf { it > 0 }
                )
            }

            val sorted = entries.sortedWith(
                compareBy<RemoteEntry> { !it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
            val coverPath = pickCoverImage(imageNames)?.let { joinRemotePath(realPath, it) }
            RemoteListing(realPath, sorted, coverPath)
        } catch (e: SftpException) {
            throw IOException(friendlySftpMessage(e, path), e)
        }
    }
    /**
     * Recull recursivament els fitxers d'àudio suportats dins d'una carpeta (i les seves
     * subcarpetes). Es limita a [maxItems] per evitar recorreguts massa grans.
     *
     * Recorre en profunditat per trobar cançons al més aviat possible i, després de cada
     * carpeta llegida, avisa [onBatch] amb les pistes trobades perquè es pugui començar a
     * reproduir sense esperar que acabi tot el recorregut. [shouldContinue] permet aturar-lo.
     */
    fun collectAudioFiles(
        path: String,
        maxItems: Int = 500,
        onBatch: ((List<RemoteTrack>) -> Unit)? = null,
        shouldContinue: () -> Boolean = { true }
    ): List<RemoteTrack> {
        val result = ArrayList<RemoteTrack>()
        val pending = ArrayDeque<String>()
        pending.addLast(normalizeRemotePath(path))
        while (pending.isNotEmpty() && result.size < maxItems && shouldContinue()) {
            val dir = pending.removeLast()
            val listing = listDirectory(dir)
            // Les subcarpetes s'apilen en ordre aleatori perquè la primera cançó que es
            // reprodueix pugui venir de qualsevol àlbum, no sempre de l'últim.
            listing.entries
                .filter { it.isDirectory }
                .shuffled()
                .forEach { pending.addLast(it.path) }
            val batch = ArrayList<RemoteTrack>()
            for (entry in listing.entries) {
                if (entry.isDirectory) continue
                val track = RemoteTrack(
                    entry = entry,
                    folderPath = listing.path,
                    coverPath = listing.coverPath
                )
                result += track
                batch += track
                if (result.size >= maxItems) break
            }
            if (batch.isNotEmpty()) onBatch?.invoke(batch)
        }
        return result
    }
/**
     * Obre un flux de lectura sequential a partir de [offset] bytes. JSch envia la primera
     * petició SFTP directament a aquesta posició, cosa que permet cercar dins la cançó sense
     * descarregar-la sencera.
     */
    fun openForRead(path: String, offset: Long): RemoteStream = synchronized(connectLock) {
        val activeSession = ensureSessionLocked()
        val channel = try {
            activeSession.openChannel("sftp") as ChannelSftp
        } catch (e: Exception) {
            runCatching { activeSession.disconnect() }
            cleanupCurrent()
            throw IOException("S'ha perdut la connexió amb el servidor.", e)
        }

        try {
            channel.connect(CONNECT_TIMEOUT_MS)
        } catch (e: Exception) {
            runCatching { channel.disconnect() }
            runCatching { activeSession.disconnect() }
            cleanupCurrent()
            throw IOException("S'ha perdut la connexió amb el servidor.", e)
        }

        try {
            val attrs = channel.stat(path)
            if (attrs.isDir) {
                throw IOException("No es pot reproduir una carpeta.")
            }
            val totalSize = attrs.size
            if (offset < 0 || offset > totalSize) {
                throw IOException("La posició de lectura no és vàlida per a aquest fitxer.")
            }
            val input = channel.get(path, null, offset)
            RemoteStream(channel, input, totalSize)
        } catch (e: SftpException) {
            runCatching { channel.disconnect() }
            throw IOException(friendlySftpMessage(e, path), e)
        } catch (e: Exception) {
            runCatching { channel.disconnect() }
            throw if (e is IOException) e else IOException("No s'ha pogut obrir el fitxer al servidor.", e)
        }
    }

    /**
     * Llegeix un fitxer petit sencer (p. ex. una caràtula). Limita la mida per seguretat.
     */
    fun readBytes(path: String, maxBytes: Int = 2 * 1024 * 1024): ByteArray {
        val stream = openForRead(path, 0L)
        try {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = stream.input.read(buffer)
                if (n <= 0) break
                total += n
                if (total > maxBytes) throw IOException("La imatge de caràtula és massa gran.")
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            stream.close()
        }
    }
    // --- Gestió interna de la sessió -----------------------------------------------------

    private fun ensureControlLocked(): ChannelSftp {
        val currentSession = session
        val currentControl = control
        if (currentSession != null && currentSession.isConnected &&
            currentControl != null && currentControl.isConnected
        ) {
            return currentControl
        }
        return synchronized(connectLock) {
            val s = session
            val c = control
            if (s != null && s.isConnected && c != null && c.isConnected) {
                c
            } else {
                val active = credentials
                    ?: throw IOException("La sessió SSH no està connectada.")
                reconnectLocked(active)
                control ?: throw IOException("No s'ha pogut obrir el canal SFTP.")
            }
        }
    }

    private fun ensureSessionLocked(): Session {
        val current = session
        if (current != null && current.isConnected) return current
        val active = credentials
            ?: throw IOException("La sessió SSH no està connectada.")
        return reconnectLocked(active)
    }

    private fun reconnectLocked(active: ConnectionRequest): Session {
        cleanupCurrent()
        try {
            val opened = openSession(active)
            val newControl = openControlChannel(opened.session)
            try {
                val home = newControl.home ?: "/"
                val realStart = resolveStartPath(newControl, active.startPath, home)
                session = opened.session
                control = newControl
                credentials = active.copy(startPath = realStart)
                _state.value = SshState.Connected(
                    host = active.host,
                    port = active.port,
                    username = active.username,
                    homePath = home,
                    startPath = realStart,
                    hostKeyFingerprint = opened.fingerprint
                )
                return opened.session
            } catch (e: Exception) {
                runCatching { newControl.disconnect() }
                runCatching { opened.session.disconnect() }
                throw e
            }
        } catch (e: Exception) {
            cleanupCurrent()
            // Es conserven les credencials i l'estat perquè una caiguda transitòria de
            // cobertura no obligui a reiniciar l'app: el proper intent tornarà a connectar.
            val message = friendlyConnectMessage(e, active)
            throw IOException(message, e)
        }
    }

    private data class OpenedSession(val session: Session, val fingerprint: String)

    private fun openSession(request: ConnectionRequest): OpenedSession {
        val jsch = JSch()
        jsch.hostKeyRepository = TofuHostKeyRepository(settingsStore)
        val newSession = jsch.getSession(request.username, request.host, request.port)
        newSession.setPassword(request.password.toByteArray(Charsets.UTF_8))
        newSession.userInfo = RejectHostKeyChangeUserInfo
        newSession.setConfig("StrictHostKeyChecking", "ask")
        newSession.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        newSession.setServerAliveInterval(SERVER_ALIVE_INTERVAL_MS)
        newSession.setServerAliveCountMax(3)
        try {
            newSession.connect(CONNECT_TIMEOUT_MS)
        } catch (e: Exception) {
            runCatching { newSession.disconnect() }
            throw e
        }
        val fingerprint = runCatching {
            newSession.hostKey?.getFingerPrint(jsch)
        }.getOrNull().orEmpty()
        return OpenedSession(newSession, fingerprint)
    }

    private fun openControlChannel(sshSession: Session): ChannelSftp {
        val channel = sshSession.openChannel("sftp") as ChannelSftp
        channel.connect(CONNECT_TIMEOUT_MS)
        return channel
    }

    private fun resolveStartPath(sftp: ChannelSftp, input: String, home: String): String {
        val cleaned = input.trim()
        val expanded = when {
            cleaned.isEmpty() || cleaned == "~" -> home
            cleaned.startsWith("~/") -> home.trimEnd('/') + "/" + cleaned.substring(2)
            else -> cleaned
        }
        val absolute = if (expanded.startsWith("/")) expanded else home.trimEnd('/') + "/" + expanded
        val real = normalizeRemotePath(sftp.realpath(absolute))
        val attrs = sftp.stat(real)
        if (!attrs.isDir) {
            throw RemotePathException("La ruta remota no és una carpeta: $real")
        }
        return real
    }

    private fun cleanupCurrent() {
        val oldControl = control
        control = null
        runCatching { oldControl?.disconnect() }
        val oldSession = session
        session = null
        runCatching { oldSession?.disconnect() }
    }

    private fun friendlySftpMessage(e: SftpException, path: String): String = when (e.id) {
        ChannelSftp.SSH_FX_NO_SUCH_FILE -> "No existeix cap carpeta o fitxer a «$path»."
        ChannelSftp.SSH_FX_PERMISSION_DENIED -> "No tens permisos per accedir a «$path»."
        ChannelSftp.SSH_FX_NO_CONNECTION,
        ChannelSftp.SSH_FX_CONNECTION_LOST -> "S'ha perdut la connexió amb el servidor."
        else -> "Error SFTP: ${e.message ?: "codi ${e.id}"}"
    }

    private fun friendlyConnectMessage(e: Throwable, request: ConnectionRequest): String {
        if (e is RemotePathException) return e.message ?: "La carpeta remota no és vàlida."
        if (e is SftpException) {
            return friendlySftpMessage(e, request.startPath.ifBlank { "/" })
        }

        val raw = generateSequence(e) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" | ")
        val lower = raw.lowercase(Locale.ROOT)
        val target = "${request.host}:${request.port}"

        return when {
            e is JSchChangedHostKeyException ||
                "hostkey has been changed" in lower ||
                "changed hostkey" in lower ->
                "La clau del servidor ha canviat. Si és el teu servidor, esborra la clau desada i torna a connectar."

            "auth fail" in lower || "auth cancel" in lower || "userauth" in lower ->
                "Usuari o contrasenya incorrectes."

            "unknownhost" in lower || "name or service not known" in lower ||
                "no address associated" in lower || "failed to resolve" in lower ->
                "No s'ha trobat el servidor «${request.host}». Comprova l'adreça."

            "connection refused" in lower || "connectexception" in lower ->
                "Connexió rebutjada a $target. Comprova el port i que el servei SSH estigui actiu."

            "timeout" in lower || "timed out" in lower ->
                "Temps d'espera esgotat en connectar amb $target."

            "network is unreachable" in lower || "no route to host" in lower ->
                "No hi ha connexió de xarxa amb $target."

            "connection reset" in lower || "broken pipe" in lower || "end of io stream" in lower ->
                "El servidor ha tancat la connexió."

            e is JSchException && e.message.isNullOrBlank() ->
                "No s'ha pogut connectar amb $target."

            else -> "No s'ha pogut connectar amb $target. ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private class RemotePathException(message: String) : Exception(message)

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val SERVER_ALIVE_INTERVAL_MS = 15_000
    }
}

class RemoteStream(
    val channel: ChannelSftp,
    val input: InputStream,
    val totalSize: Long
) {
    fun close() {
        runCatching { input.close() }
        runCatching { channel.disconnect() }
    }
}
