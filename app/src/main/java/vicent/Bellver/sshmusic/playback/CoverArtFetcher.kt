package vicent.Bellver.sshmusic.playback

import android.util.LruCache
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Cerca una caràtula a internet (iTunes Search API, sense clau) com a últim recurs
 * quan la carpeta no té cap imatge local. Resultats en memòria per sessió.
 */
object CoverArtFetcher {

    private val cache = object : LruCache<String, ByteArray>(32) {
        override fun sizeOf(key: String, value: ByteArray): Int = 1
    }
    private val miss = ByteArray(0)

    @Synchronized
    private fun getCached(key: String): ByteArray? = cache.get(key)

    @Synchronized
    private fun putCached(key: String, value: ByteArray) {
        cache.put(key, value)
    }

    fun fetch(album: String?, artist: String?): ByteArray? {
        val query = buildQuery(album, artist) ?: return null
        val key = query.lowercase(Locale.ROOT)
        val cached = getCached(key)
        if (cached != null) return cached.takeIf { it.isNotEmpty() }

        val bytes = runCatching { fetchFromItunes(query) }.getOrNull()
        putCached(key, bytes ?: miss)
        return bytes
    }

    private fun buildQuery(album: String?, artist: String?): String? {
        val a = album?.trim().orEmpty()
        val ar = artist?.trim().orEmpty()
        val raw = when {
            a.isNotBlank() && ar.isNotBlank() -> "$ar $a"
            a.isNotBlank() -> a
            ar.isNotBlank() -> ar
            else -> return null
        }
        // Evita consultes massa genèriques o amb només símbols.
        val cleaned = raw.replace(Regex("[\\s_]+"), " ").trim()
        return cleaned.takeIf { it.length >= 2 }
    }

    private fun fetchFromItunes(query: String): ByteArray? {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val searchUrl = "https://itunes.apple.com/search?term=$encoded&media=music&entity=album&limit=1"
        val json = httpGetText(searchUrl) ?: return null
        val root = JSONObject(json)
        val results = root.optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val artwork = results.optJSONObject(0)?.optString("artworkUrl100").orEmpty()
        if (artwork.isBlank()) return null
        val hiRes = artwork.replace("100x100bb", "600x600bb")
        return httpGetBytes(hiRes)
    }

    private fun httpGetText(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "sshMusic/2.0")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetBytes(url: String): ByteArray? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 7000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "sshMusic/2.0")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            bytes.takeIf { it.isNotEmpty() && it.size <= 2 * 1024 * 1024 }
        } finally {
            conn.disconnect()
        }
    }
}
