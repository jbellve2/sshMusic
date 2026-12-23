package vicent.Bellver.sshmusic.playback

import android.net.Uri

data class TrackMetadata(
    val title: String,
    val artist: String?
)

/**
 * Intenta extreure artista i títol del nom del fitxer. Els noms habituals tipus
 * "Artista - Títol.mp3" es mostren com a tals; si no hi ha separador, tot és el títol.
 */
fun parseTrackMetadata(fileName: String): TrackMetadata {
    val base = fileName.substringBeforeLast('.', fileName).trim().ifEmpty { fileName }
    val separators = listOf(" - ", " – ", " — ")
    var splitIndex = -1
    var separatorLength = 0
    for (separator in separators) {
        val index = base.indexOf(separator)
        if (index > 0 && (splitIndex == -1 || index < splitIndex)) {
            splitIndex = index
            separatorLength = separator.length
        }
    }
    if (splitIndex > 0) {
        val artist = base.substring(0, splitIndex).trim().takeIf { it.isNotEmpty() }
        val title = base.substring(splitIndex + separatorLength).trim().takeIf { it.isNotEmpty() }
        if (title != null) {
            return TrackMetadata(title = title, artist = artist)
        }
    }
    return TrackMetadata(title = base, artist = null)
}

fun folderDisplayName(path: String): String {
    return path.trimEnd('/').substringAfterLast('/').ifBlank { "/" }
}

// --- URI personalitzada per als fitxers remots -------------------------------------------

const val REMOTE_SCHEME = "sshmusic"
private const val REMOTE_AUTHORITY = "track"
private const val PARAM_PATH = "path"

fun sftpTrackUri(remotePath: String): Uri =
    Uri.Builder()
        .scheme(REMOTE_SCHEME)
        .authority(REMOTE_AUTHORITY)
        .appendQueryParameter(PARAM_PATH, remotePath)
        .build()

fun remotePathFromUri(uri: Uri): String? = uri.getQueryParameter(PARAM_PATH)
