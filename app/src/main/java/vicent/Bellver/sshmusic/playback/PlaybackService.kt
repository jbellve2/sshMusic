package vicent.Bellver.sshmusic.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import vicent.Bellver.sshmusic.MainActivity
import vicent.Bellver.sshmusic.R
import vicent.Bellver.sshmusic.SshMusicApplication
import vicent.Bellver.sshmusic.data.PlaybackStateStore
import vicent.Bellver.sshmusic.ssh.SshManager
import vicent.Bellver.sshmusic.ssh.isSupportedAudioName
import vicent.Bellver.sshmusic.ssh.parentRemotePath
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servei en primer pla amb ExoPlayer i una MediaLibrarySession de Media3:
 * - la música continua sonant amb la pantalla apagada o amb l'app en segon pla, i s'integra
 *   amb els controls multimèdia d'Android (notificació, pantalla de bloqueig, auriculars);
 * - Android Auto pot navegar per les carpetes SFTP i reproduir-ne les cançons;
 * - el que es descarrega per endavant es desa en una còpia en disc (MediaCache) perquè la
 *   reproducció no es talli si baixa la cobertura.
 */
class PlaybackService : MediaLibraryService() {

    private var librarySession: MediaLibrarySession? = null
    private var ioExecutor: ListeningExecutorService? = null
    private var mediaCache: MediaCache? = null
    private var playbackStateStore: PlaybackStateStore? = null
    private val persistRunnable = object : Runnable {
        override fun run() {
            librarySession?.player?.let { persistPlaybackState(it, includeQueue = false) }
            mainHandler.postDelayed(this, PERSIST_INTERVAL_MS)
        }
    }

    // Caràtula només per a la pista actual: posar imatges a totes les pistes de la cua
    // supera el límit de mida del Binder quan hi ha moltes carpetes i es perdien metadades.
    private var sshManager: SshManager? = null
    private var artworkExecutor: ExecutorService? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val artworkGeneration = AtomicInteger(0)
    private var artworkIndex = -1
    private var artworkMediaId: String? = null
    private val artworkCache = LruCache<String, ByteArray>(32)
    private val emptyCover = ByteArray(0)

    // Descàrrega anticipada de la cançó actual i de la següent a la còpia en disc.
    private var prefetchExecutor: ExecutorService? = null
    private val prefetchGeneration = AtomicInteger(0)
    @UnstableApi
    @Volatile
    private var prefetchWriter: CacheWriter? = null
    @Volatile
    private var prefetchSignature: String? = null

    // Només aquests mètodes fan servir APIs marcades com a @UnstableApi per Media3
    // (còpia en disc, LoadControl, biblioteca i SftpDataSource). La resta de la classe és
    // estable, perquè MainViewModel pugui referenciar PlaybackService sense opt-in.
    @UnstableApi
    override fun onCreate() {
        super.onCreate()

        val app = application as SshMusicApplication
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val cache = MediaCache(this)
        mediaCache = cache
        playbackStateStore = PlaybackStateStore(this)
        sshManager = app.sshManager
        artworkExecutor = Executors.newFixedThreadPool(3)
        prefetchExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "sshMusic-prefetch").apply { isDaemon = true }
        }

        // Buffer generós: descarrega fins a 4 minuts per endavant (i els desa a la còpia en
        // disc) per poder continuar escoltant si es perd la cobertura.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 240_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .setTargetBufferBytes(16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(cache.dataSourceFactory(app.sshManager))
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(10))

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(object : Player.Listener {
            @UnstableApi
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updateCurrentArtwork(player, mediaItem)
                persistPlaybackState(player, includeQueue = true)
                schedulePrefetch(player)
            }

            @UnstableApi
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                schedulePrefetch(player)
            }

            @UnstableApi
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) schedulePrefetch(player)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                persistPlaybackState(player, includeQueue = true)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                persistPlaybackState(player, includeQueue = false)
            }
        })

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_stat_music)
        setMediaNotificationProvider(notificationProvider)

        val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
        ioExecutor = executor
        val callback = AutoLibraryCallback(app.sshManager, executor, packageName, playbackStateStore!!)

        librarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(createSessionActivity())
            .build()
        mainHandler.postDelayed(persistRunnable, PERSIST_INTERVAL_MS)
        Log.i(TAG, "Servei de reproducció i biblioteca creat")
    }

    @UnstableApi
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        val session = librarySession ?: return null
        val pkg = controllerInfo.packageName
        return if (controllerInfo.isTrusted ||
            pkg == packageName ||
            pkg == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME ||
            pkg in AutoLibraryCallback.AUTOMOTIVE_PACKAGES
        ) {
            session
        } else {
            Log.w(TAG, "Sessió rebutjada per a ${controllerInfo.packageName}")
            null
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = librarySession?.player
        player?.let { persistPlaybackState(it, includeQueue = true) }
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    @UnstableApi
    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        librarySession?.let { session ->
            persistPlaybackState(session.player, includeQueue = true)
            session.player.release()
            session.release()
        }
        librarySession = null
        artworkGeneration.incrementAndGet()
        artworkExecutor?.shutdownNow()
        artworkExecutor = null
        artworkCache.evictAll()
        cancelPrefetch()
        prefetchExecutor?.shutdownNow()
        prefetchExecutor = null
        ioExecutor?.shutdownNow()
        ioExecutor = null
        mediaCache?.release()
        mediaCache = null
        playbackStateStore = null
        sshManager = null
        super.onDestroy()
    }

    // Descarrega sencera la cançó actual i la següent a la còpia en disc, de manera que es
    // puguin continuar escoltant sense cobertura (com el buffer de Spotify).
    @UnstableApi
    private fun schedulePrefetch(player: Player) {
        val cache = mediaCache ?: return
        val manager = sshManager ?: return
        val executor = prefetchExecutor ?: return
        val count = player.mediaItemCount
        val index = player.currentMediaItemIndex
        if (count == 0 || index !in 0 until count) return

        val targets = ArrayList<String>(2)
        fun addTarget(position: Int) {
            if (position !in 0 until count) return
            val id = player.getMediaItemAt(position).mediaId
            if (id.startsWith("/") && isSupportedAudioName(id) && id !in targets) {
                targets += id
            }
        }
        addTarget(index)
        addTarget(index + 1)
        if (targets.isEmpty()) return

        val signature = targets.joinToString("|")
        if (signature == prefetchSignature) return
        cancelPrefetch()
        prefetchSignature = signature
        val generation = prefetchGeneration.get()

        executor.execute {
            var failed = false
            try {
                for (path in targets) {
                    if (prefetchGeneration.get() != generation) return@execute
                    val writer = runCatching { cache.createPrefetchWriter(manager, path) }
                        .getOrNull()
                    if (writer == null) {
                        failed = true
                        break
                    }
                    prefetchWriter = writer
                    try {
                        writer.cache()
                    } catch (e: Exception) {
                        if (prefetchGeneration.get() == generation) {
                            Log.d(TAG, "No s'ha pogut descarregar per endavant $path", e)
                        }
                        failed = true
                        break
                    } finally {
                        if (prefetchWriter === writer) prefetchWriter = null
                    }
                }
            } finally {
                if (prefetchGeneration.get() == generation && failed) {
                    prefetchSignature = null
                    schedulePrefetchRetry(generation)
                }
            }
        }
    }

    @UnstableApi
    private fun schedulePrefetchRetry(generation: Int) {
        mainHandler.postDelayed({
            if (prefetchGeneration.get() != generation) return@postDelayed
            val player = librarySession?.player ?: return@postDelayed
            if (player.playbackState == Player.STATE_READY) schedulePrefetch(player)
        }, PREFETCH_RETRY_MS)
    }

    @UnstableApi
    private fun cancelPrefetch() {
        prefetchGeneration.incrementAndGet()
        prefetchWriter?.cancel()
        prefetchWriter = null
    }

    // Desa la cua (quan canvia) i la pista/posició actuals per poder reprendre la sessió
    // quan l'app o el cotxe es tornen a obrir.
    private fun persistPlaybackState(player: Player, includeQueue: Boolean) {
        val store = playbackStateStore ?: return
        val count = player.mediaItemCount
        if (count == 0) return
        if (includeQueue) {
            val ids = ArrayList<String>(count)
            for (i in 0 until count) {
                val id = player.getMediaItemAt(i).mediaId
                if (id.isNotBlank()) ids += id
            }
            val manager = sshManager
            val scope = manager?.cacheScope().orEmpty()
            if (ids.isNotEmpty() && scope.isNotBlank()) {
                store.saveQueue(ids, scope)
            }
        }
        val index = player.currentMediaItemIndex
        if (index !in 0 until count) return
        val rawDuration = player.duration
        val duration = if (rawDuration == C.TIME_UNSET || rawDuration < 0L) 0L else rawDuration
        val position = player.currentPosition.coerceAtLeast(0L)
        store.saveProgress(index, position, duration)
    }

    private fun updateCurrentArtwork(player: Player, mediaItem: MediaItem?) {
        val mediaId = mediaItem?.mediaId ?: return
        if (!mediaId.startsWith("/") || !isSupportedAudioName(mediaId)) return
        val index = player.currentMediaItemIndex
        if (index == C.INDEX_UNSET) return

        val oldIndex = artworkIndex
        val oldId = artworkMediaId
        if (oldIndex >= 0 && oldId != null && (oldIndex != index || oldId != mediaId)) {
            stripArtworkAt(player, oldIndex, oldId)
            artworkIndex = -1
            artworkMediaId = null
        }

        if (mediaItem.mediaMetadata.artworkData != null) {
            artworkGeneration.incrementAndGet()
            artworkIndex = index
            artworkMediaId = mediaId
            return
        }

        val token = artworkGeneration.incrementAndGet()
        val executor = artworkExecutor ?: return
        executor.execute {
            val cover = loadFolderCover(parentRemotePath(mediaId), mediaId)
            if (cover == null || cover.isEmpty()) return@execute
            mainHandler.post {
                if (artworkGeneration.get() != token) return@post
                val current = player.currentMediaItem ?: return@post
                if (current.mediaId != mediaId) return@post
                val currentIndex = player.currentMediaItemIndex
                if (currentIndex == C.INDEX_UNSET) return@post
                stripArtworkAt(player, artworkIndex, artworkMediaId)
                val updated = current.buildUpon()
                    .setMediaMetadata(
                        current.mediaMetadata.buildUpon()
                            .setArtworkData(
                                compressCoverArtwork(cover),
                                MediaMetadata.PICTURE_TYPE_FRONT_COVER
                            )
                            .build()
                    )
                    .build()
                runCatching { player.replaceMediaItem(currentIndex, updated) }
                artworkIndex = currentIndex
                artworkMediaId = mediaId
            }
        }
    }

    private fun stripArtworkAt(player: Player, index: Int, mediaId: String?) {
        if (index < 0 || index >= player.mediaItemCount || mediaId == null) return
        val item = player.getMediaItemAt(index)
        if (item.mediaId != mediaId || item.mediaMetadata.artworkData == null) return
        val strippedMetadata = item.mediaMetadata.buildUpon()
            .setArtworkData(null, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setArtworkUri(null)
            .build()
        runCatching {
            player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(strippedMetadata).build())
        }
    }

    private fun loadFolderCover(folderPath: String, mediaId: String): ByteArray? {
        val cached = artworkCache.get(folderPath)
        if (cached != null) return cached.takeIf { it.isNotEmpty() }
        val manager = sshManager ?: return null
        val cover = runCatching {
            val listing = manager.listDirectory(folderPath)
            val coverPath = listing.coverPath
            if (coverPath != null) {
                manager.readBytes(coverPath)
            } else {
                CoverArtFetcher.fetch(
                    album = folderDisplayName(folderPath),
                    artist = parseTrackMetadata(mediaId.substringAfterLast('/')).artist
                )
            }
        }.getOrNull()
        artworkCache.put(folderPath, cover ?: emptyCover)
        return cover
    }

    private fun createSessionActivity(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "sshmusic_playback"
        private const val TAG = "SshMusicAuto"
        private const val PERSIST_INTERVAL_MS = 1_000L
        private const val PREFETCH_RETRY_MS = 30_000L
    }
}
