package vicent.Bellver.sshmusic.update

/**
 * Extreu els números de versió d'una etiqueta o nom com «v2.2», «2.2.1» o «release-2.2».
 */
fun versionParts(version: String): List<Int> =
    Regex("\\d+").findAll(version).mapNotNull { it.value.toIntOrNull() }.toList()

/**
 * Retorna true si [remote] és una versió més nova que [current]. Es comparen els números
 * component a component, de manera que «2.10» és més nou que «2.9».
 */
fun isNewerVersion(remote: String, current: String): Boolean {
    val remoteParts = versionParts(remote)
    val currentParts = versionParts(current)
    if (remoteParts.isEmpty() || currentParts.isEmpty()) {
        return remote.isNotBlank() && remote.trim() != current.trim()
    }
    val length = maxOf(remoteParts.size, currentParts.size)
    for (i in 0 until length) {
        val r = remoteParts.getOrElse(i) { 0 }
        val c = currentParts.getOrElse(i) { 0 }
        if (r != c) return r > c
    }
    return false
}

/**
 * Converteix una etiqueta de release («v2.2») en una versió mostrable («2.2»).
 */
fun displayVersion(tagOrName: String): String =
    tagOrName.trim().removePrefix("v").removePrefix("V").ifBlank { tagOrName.trim() }
