package vicent.Bellver.sshmusic.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import vicent.Bellver.sshmusic.ssh.parentRemotePath

/**
 * Construeix el MediaItem d'una pista remota a partir de la seva ruta SFTP.
 */
fun mediaItemForRemotePath(
    remotePath: String,
    albumName: String = defaultAlbumName(remotePath),
    artworkData: ByteArray? = null
): MediaItem {
    val info = parseTrackMetadata(remotePath.substringAfterLast('/'))
    val metadataBuilder = MediaMetadata.Builder()
        .setTitle(info.title)
        .setAlbumTitle(albumName)
        .setDisplayTitle(
            if (info.artist != null) "${info.artist} - ${info.title}" else info.title
        )
    if (info.artist != null) {
        metadataBuilder.setArtist(info.artist)
    }
    if (artworkData != null) {
        metadataBuilder.setArtworkData(
            compressCoverArtwork(artworkData),
            MediaMetadata.PICTURE_TYPE_FRONT_COVER
        )
    }
    return MediaItem.Builder()
        .setUri(sftpTrackUri(remotePath))
        .setMediaId(remotePath)
        .setMimeType(MimeTypes.AUDIO_MPEG)
        .setMediaMetadata(metadataBuilder.build())
        .build()
}

fun defaultAlbumName(remotePath: String): String {
    val folder = parentRemotePath(remotePath)
    return if (folder == "/") "Música remota" else folderDisplayName(folder)
}
