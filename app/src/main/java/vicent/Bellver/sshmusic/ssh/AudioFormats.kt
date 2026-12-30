package vicent.Bellver.sshmusic.ssh

import java.util.Locale

/**
 * Extensions d'àudio que Media3/ExoPlayer pot reproduir de sèrie, amb el tipus MIME
 * corresponent perquè el reproductor i Android Auto el reconeguin correctament.
 */
private val AUDIO_MIME_TYPES: Map<String, String> = mapOf(
    "mp3" to "audio/mpeg",
    "flac" to "audio/flac",
    "m4a" to "audio/mp4",
    "m4b" to "audio/mp4",
    "mp4" to "audio/mp4",
    "aac" to "audio/aac",
    "ogg" to "audio/ogg",
    "oga" to "audio/ogg",
    "opus" to "audio/opus",
    "wav" to "audio/wav",
    "mka" to "audio/x-matroska",
    "webm" to "audio/webm"
)

/** Cert si el nom del fitxer té una extensió d'àudio suportada. */
fun isSupportedAudioName(name: String): Boolean = audioExtension(name) in AUDIO_MIME_TYPES

/** Tipus MIME de la pista segons l'extensió, o null si no es reconeix. */
fun audioMimeTypeFor(name: String): String? = AUDIO_MIME_TYPES[audioExtension(name)]

private fun audioExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.lastIndex) return ""
    return name.substring(dot + 1).lowercase(Locale.ROOT)
}
