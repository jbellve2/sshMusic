package vicent.Bellver.sshmusic.playback

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import vicent.Bellver.sshmusic.data.PlaybackStateStore
import vicent.Bellver.sshmusic.ssh.RemoteEntry
import vicent.Bellver.sshmusic.ssh.RemoteTrack
import vicent.Bellver.sshmusic.ssh.SshManager
import vicent.Bellver.sshmusic.ssh.SshState
import vicent.Bellver.sshmusic.ssh.audioMimeTypeFor
import vicent.Bellver.sshmusic.ssh.isSupportedAudioName
import vicent.Bellver.sshmusic.ssh.parentRemotePath
import java.util.concurrent.Callable

/**
 * Biblioteca de mitjans per a Android Auto: exposa les carpetes SFTP i les cançons com un
 * arbre navegable (MediaBrowser) i converteix les peticions de reproducció del cotxe en
 * la mateixa cua de la carpeta que fa servir l'app.
 *
 * Els identificadors dels elements són les rutes remotes absolutes (comencen per "/");
 * l'arrel de la biblioteca fa servir [ROOT_ID].
 */
class AutoLibraryCallback(
    private val sshManager: SshManager,
    private val executor: ListeningExecutorService,
    private val ownPackageName: String,
    private val playbackStateStore: PlaybackStateStore
) : MediaLibrarySession.Callback {

    /**
     * El servei s'ha d'exportar perquè Android Auto (una altra app) s'hi pugui enllaçar,
     * però només s'accepten la mateixa app, els controladors de confiança del sistema i
     * les apps d'Android Auto / Assistència de Google.
     */
    @UnstableApi
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val pkg = controller.packageName
        val allowed = controller.isTrusted ||
            pkg == ownPackageName ||
            pkg == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME ||
            pkg in AUTOMOTIVE_PACKAGES
        Log.i(
            TAG,
            "Connexió de ${controller.packageName} (trusted=${controller.isTrusted}): " +
                if (allowed) "acceptada" else "rebutjada"
        )
        return if (allowed) {
            MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()
        } else {
            MediaSession.ConnectionResult.reject()
        }
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))

    @UnstableApi
    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> {
        if (isRandomId(mediaId)) {
            return Futures.immediateFuture(LibraryResult.ofItem(randomItem(randomPathFromId(mediaId)), null))
        }
        if (mediaId == ROOT_ID || isFolderId(mediaId)) {
            val item = when {
                mediaId == ROOT_ID -> rootItem()
                else -> folderItem(mediaId, folderDisplayName(mediaId))
            }
            return Futures.immediateFuture(LibraryResult.ofItem(item, null))
        }
        if (isTrackId(mediaId)) {
            return executor.submit(Callable {
                val folder = parentRemotePath(mediaId)
                val cover = loadCoverBytes(findCoverForFolder(folder)) ?: CoverArtFetcher.fetch(
                    album = albumName(folder),
                    artist = parseTrackMetadata(mediaId.substringAfterLast('/')).artist
                )
                LibraryResult.ofItem(trackItem(mediaId, albumName(folder), cover), null)
            })
        }
        return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
    }

    @UnstableApi
    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
        executor.submit(Callable {
            try {
                val children = loadChildren(parentId)
                val total = children.size
                val from = page.toLong() * pageSize.toLong()
                if (page < 0 || from >= total) {
                    LibraryResult.ofItemList(ImmutableList.of(), params)
                } else {
                    val to = minOf(total.toLong(), from + pageSize.toLong()).toInt()
                    LibraryResult.ofItemList(
                        ImmutableList.copyOf(children.subList(from.toInt(), to)),
                        params
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "No s'ha pogut llegir la carpeta $parentId", e)
                LibraryResult.ofError(SessionError.ERROR_IO, params)
            }
        })

    @UnstableApi
    override fun onAddMediaItems(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        if (mediaItems.none { needsResolution(it) }) {
            return Futures.immediateFuture(mediaItems)
        }
        return executor.submit(Callable {
            val coverCache = HashMap<String, ByteArray?>()
            mediaItems.map { item ->
                val id = item.mediaId
                when {
                    isRandomId(id) -> randomItem(randomPathFromId(id))
                    needsResolution(item) && isTrackId(id) -> {
                        val folder = parentRemotePath(id)
                        val cover = coverCache.getOrPut(folder) {
                            loadCoverBytes(findCoverForFolder(folder)) ?: CoverArtFetcher.fetch(
                                album = albumName(folder),
                                artist = parseTrackMetadata(id.substringAfterLast('/')).artist
                            )
                        }
                        trackItem(id, albumName(folder), cover)
                    }
                    else -> item
                }
            }
        })
    }

    /**
     * Quan Android Auto demana reproduir una pista (playFromMediaId), amplia la cua amb totes
     * les cançons de la mateixa carpeta i hi situa la pista triada, igual que fa l'app.
     */
    @UnstableApi
    override fun onSetMediaItems(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        if (mediaItems.size == 1) {
            val item = mediaItems[0]
            val id = item.mediaId
            if (isRandomId(id)) {
                return executor.submit(Callable {
                    val tracks = collectRandomTracks(randomPathFromId(id))
                    if (tracks.isEmpty()) {
                        MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                    } else {
                        val queue = buildRandomQueue(tracks)
                        MediaSession.MediaItemsWithStartPosition(queue, 0, C.TIME_UNSET)
                    }
                })
            }
            if (needsResolution(item) && isTrackId(id)) {
                return executor.submit(Callable {
                    val queue = buildFolderQueue(id)
                    val index = queue.indexOfFirst { it.mediaId == id }
                    if (queue.isEmpty() || index < 0) {
                        val folder = parentRemotePath(id)
                        val cover = loadCoverBytes(findCoverForFolder(folder)) ?: CoverArtFetcher.fetch(
                            album = albumName(folder),
                            artist = parseTrackMetadata(id.substringAfterLast('/')).artist
                        )
                        MediaSession.MediaItemsWithStartPosition(
                            listOf(trackItem(id, albumName(folder), cover)),
                            C.INDEX_UNSET,
                            C.TIME_UNSET
                        )
                    } else {
                        MediaSession.MediaItemsWithStartPosition(queue, index, startPositionMs)
                    }
                })
            }
        }
        return super.onSetMediaItems(session, controller, mediaItems, startIndex, startPositionMs)
    }

    @UnstableApi
    override fun onPlaybackResumption(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val player = session.player
        if (player.mediaItemCount > 0) {
            val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    items,
                    player.currentMediaItemIndex,
                    player.currentPosition
                )
            )
        }
        val saved = playbackStateStore.load()
            ?: return Futures.immediateFailedFuture(
                UnsupportedOperationException("No hi ha cap pista per reprendre.")
            )
        return executor.submit(Callable {
            if (!sshManager.ensureConnectedFromSaved()) {
                throw UnsupportedOperationException("La sessió SSH no està connectada.")
            }
            val items = saved.mediaIds.map { path ->
                trackItem(path, albumName(parentRemotePath(path)), null)
            }
            if (items.isEmpty()) {
                throw UnsupportedOperationException("No hi ha cap pista per reprendre.")
            }
            val index = saved.currentIndex.coerceIn(0, items.lastIndex)
            MediaSession.MediaItemsWithStartPosition(items, index, saved.resumePositionMs)
        })
    }

    // --- Construcció de la biblioteca -----------------------------------------------------

    private fun loadChildren(parentId: String): List<MediaItem> {
        val remotePath = when {
            parentId == ROOT_ID -> {
                if (!sshManager.ensureConnectedFromSaved()) {
                    throw IllegalStateException("La sessió SSH no està connectada.")
                }
                (sshManager.state.value as? SshState.Connected)?.startPath ?: "/"
            }

            isFolderId(parentId) -> {
                if (!sshManager.ensureConnectedFromSaved()) {
                    throw IllegalStateException("La sessió SSH no està connectada.")
                }
                parentId
            }

            else -> throw IllegalArgumentException("Carpeta desconeguda: $parentId")
        }
        val listing = sshManager.listDirectory(remotePath)
        val album = albumName(listing.path)
        val cover = loadCoverBytes(listing.coverPath) ?: CoverArtFetcher.fetch(
            album = album,
            artist = listing.entries.firstNotNullOfOrNull { if (!it.isDirectory) parseTrackMetadata(it.name).artist else null }
        )
        val items = ArrayList<MediaItem>(listing.entries.size + 1)
        if (listing.entries.isNotEmpty()) {
            items += randomItem(listing.path)
        }
        listing.entries.mapTo(items) { entry -> itemForEntry(entry, album, cover) }
        return items
    }

    private fun buildFolderQueue(trackPath: String): List<MediaItem> {
        if (!sshManager.ensureConnectedFromSaved()) return emptyList()
        return try {
            val listing = sshManager.listDirectory(parentRemotePath(trackPath))
            val album = albumName(listing.path)
            val cover = loadCoverBytes(listing.coverPath) ?: CoverArtFetcher.fetch(
                album = album,
                artist = listing.entries.firstNotNullOfOrNull { if (!it.isDirectory) parseTrackMetadata(it.name).artist else null }
            )
            listing.entries
                .filter { !it.isDirectory }
                .map { entry ->
                    // Només la pista seleccionada porta la imatge; la resta es carreguen al sonar.
                    trackItem(entry.path, album, if (entry.path == trackPath) cover else null)
                }
        } catch (e: Exception) {
            Log.w(TAG, "No s'ha pogut construir la cua de la carpeta de $trackPath", e)
            emptyList()
        }
    }

    private fun itemForEntry(entry: RemoteEntry, album: String, cover: ByteArray?): MediaItem =
        if (entry.isDirectory) {
            folderItem(entry.path, entry.name)
        } else {
            trackItem(entry.path, album, cover)
        }

    private fun rootItem(): MediaItem {
        val connected = sshManager.state.value as? SshState.Connected
        val title = connected?.startPath
            ?.takeIf { it != "/" }
            ?.let(::folderDisplayName)
            ?: ROOT_TITLE
        return MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()
    }

    private fun folderItem(path: String, name: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(path)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(name)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()

    private fun trackItem(path: String, album: String, artworkData: ByteArray? = null): MediaItem {
        val info = parseTrackMetadata(path.substringAfterLast('/'))
        val metadata = MediaMetadata.Builder()
            .setTitle(info.title)
            .setArtist(info.artist)
            .setAlbumTitle(album)
            .setDisplayTitle(
                if (info.artist != null) "${info.artist} - ${info.title}" else info.title
            )
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        if (artworkData != null) {
            metadata.setArtworkData(
                compressCoverArtwork(artworkData),
                MediaMetadata.PICTURE_TYPE_FRONT_COVER
            )
        }
        val builder = MediaItem.Builder()
            .setUri(sftpTrackUri(path))
            .setMediaId(path)
        audioMimeTypeFor(path)?.let { builder.setMimeType(it) }
        return builder
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun albumName(folderPath: String): String =
        if (folderPath == "/") ROOT_TITLE else folderDisplayName(folderPath)

    private fun findCoverForFolder(folderPath: String): String? =
        runCatching { sshManager.listDirectory(folderPath).coverPath }.getOrNull()

    private fun loadCoverBytes(coverPath: String?): ByteArray? {
        if (coverPath == null) return null
        return runCatching { sshManager.readBytes(coverPath) }.getOrNull()
    }

    private fun needsResolution(item: MediaItem): Boolean = item.localConfiguration == null

    private fun isTrackId(id: String): Boolean =
        id.startsWith("/") && isSupportedAudioName(id)

    private fun isFolderId(id: String): Boolean = id.startsWith("/")

    private fun randomIdFor(path: String): String = "$RANDOM_PREFIX$path"
    private fun isRandomId(id: String): Boolean = id.startsWith(RANDOM_PREFIX)
    private fun randomPathFromId(id: String): String = id.removePrefix(RANDOM_PREFIX).ifBlank { "/" }

    private fun randomItem(path: String): MediaItem {
        val name = if (path == "/") ROOT_TITLE else folderDisplayName(path)
        return MediaItem.Builder()
            .setMediaId(randomIdFor(path))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Aleatori: $name")
                    .setArtist("Reprodueix cançons aleatòries d'aquesta carpeta")
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .build()
            )
            .build()
    }

    private fun collectRandomTracks(path: String): List<RemoteTrack> {
        if (!sshManager.ensureConnectedFromSaved()) return emptyList()
        return try {
            sshManager.collectAudioFiles(path).shuffled()
        } catch (e: Exception) {
            Log.w(TAG, "No s'ha pogut construir la cua aleatòria de $path", e)
            emptyList()
        }
    }

    private fun buildRandomQueue(tracks: List<RemoteTrack>): List<MediaItem> {
        if (tracks.isEmpty()) return emptyList()
        // Només la primera pista (la que comença a sonar) porta la imatge local; la resta de
        // caràtules les carrega el servei de reproducció quan cada pista passa a ser l'actual.
        val firstCover = loadCoverBytes(tracks.first().coverPath)
        return tracks.mapIndexed { index, track ->
            trackItem(
                track.entry.path,
                albumName(track.folderPath),
                if (index == 0) firstCover else null
            )
        }
    }

    companion object {
        const val ROOT_ID = "root"
        private const val RANDOM_PREFIX = "random://"
        private const val ROOT_TITLE = "Música remota"
        private const val TAG = "SshMusicAuto"

        // Apps de Google que poden connectar-se a la biblioteca des del cotxe o per veu.
        internal val AUTOMOTIVE_PACKAGES = setOf(
            "com.google.android.projection.gearhead", // Android Auto
            "com.google.android.googlequicksearchbox", // Google / Assistència
            "com.google.android.carassistant", // Assistència a Android Automotive OS
            "com.google.android.apps.bard" // Gemini
        )
    }
}
