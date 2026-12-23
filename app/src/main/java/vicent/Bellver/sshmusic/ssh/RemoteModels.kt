package vicent.Bellver.sshmusic.ssh

import java.text.Normalizer
import java.util.Locale

data class ConnectionRequest(
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val startPath: String = ""
)

sealed interface SshState {
    data object Disconnected : SshState
    data class Connecting(val host: String, val port: Int) : SshState

    data class Connected(
        val host: String,
        val port: Int,
        val username: String,
        val homePath: String,
        val startPath: String,
        val hostKeyFingerprint: String
    ) : SshState

    data class Failed(val message: String) : SshState
}

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedEpochSeconds: Long?
)

data class RemoteListing(
    val path: String,
    val entries: List<RemoteEntry>
)

data class Breadcrumb(
    val label: String,
    val path: String,
    val isCurrent: Boolean
)

fun normalizeRemotePath(path: String): String {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return "/"
    val parts = trimmed.split('/')
    val stack = ArrayDeque<String>()
    for (part in parts) {
        when (part) {
            "", "." -> Unit
            ".." -> if (stack.isNotEmpty()) stack.removeLast()
            else -> stack.addLast(part)
        }
    }
    return "/" + stack.joinToString("/")
}

fun parentRemotePath(path: String): String {
    val normalized = normalizeRemotePath(path)
    if (normalized == "/") return "/"
    val parent = normalized.substringBeforeLast('/')
    return parent.ifEmpty { "/" }
}

fun joinRemotePath(directory: String, name: String): String {
    val normalized = normalizeRemotePath(directory)
    return if (normalized == "/") "/$name" else "$normalized/$name"
}

/**
 * Construeix les engrunes de la ruta. La primera sempre és l'arrel "/".
 */
fun buildBreadcrumbs(path: String): List<Breadcrumb> {
    val normalized = normalizeRemotePath(path)
    val result = mutableListOf(Breadcrumb(label = "/", path = "/", isCurrent = normalized == "/"))
    if (normalized == "/") return result

    val parts = normalized.trim('/').split('/')
    val accumulated = StringBuilder()
    parts.forEachIndexed { index, part ->
        accumulated.append('/').append(part)
        result += Breadcrumb(
            label = part,
            path = accumulated.toString(),
            isCurrent = index == parts.lastIndex
        )
    }
    return result
}

/**
 * Filtra carpetes i MP3 pel nom, ignorant majúscules i accents.
 */
fun filterEntries(entries: List<RemoteEntry>, query: String): List<RemoteEntry> {
    val needle = query.normalizedForSearch()
    if (needle.isEmpty()) return entries
    return entries.filter { it.name.normalizedForSearch().contains(needle) }
}

private fun String.normalizedForSearch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(DIACRITICS_REGEX, "")
        .lowercase(Locale.ROOT)
        .trim()

private val DIACRITICS_REGEX = Regex("\\p{M}+")
