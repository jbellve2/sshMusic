package vicent.Bellver.sshmusic.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateRelease(
    val tagName: String,
    val versionName: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

class InstallPermissionRequiredException :
    IOException("Cal permetre la instal·lació d'aplicacions desconegudes per a sshMusic.")

/**
 * Consulta l'última release publicada al GitHub del projecte i en descarrega l'APK.
 * Totes les operacions de xarxa són bloquejants: s'han de cridar des d'un fil d'entrada/sortida.
 */
class GitHubUpdater(private val context: Context) {

    private val packageManager = context.packageManager

    fun currentVersionName(): String = runCatching {
        packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "desconeguda" }

    fun fetchLatestRelease(): UpdateRelease {
        val url = URL(RELEASES_URL)
        val connection = openFollowingRedirects(url, GITHUB_API_ACCEPT)
        val body = try {
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = JSONObject(body)
        val tag = json.optString("tag_name").trim()
        if (tag.isEmpty()) throw IOException("La resposta de GitHub no conté cap versió.")
        val notes = json.optString("body").trim()
        val assets = json.optJSONArray("assets")
            ?: throw IOException("La release no té cap fitxer adjunt.")
        var apkAsset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            apkAsset = asset
            if (name.contains("sshMusic", ignoreCase = true)) break
        }
        val asset = apkAsset ?: throw IOException("La última release no inclou cap APK.")
        val downloadUrl = asset.optString("browser_download_url")
        if (downloadUrl.isBlank()) throw IOException("La release no té cap enllaç de descàrrega.")
        return UpdateRelease(
            tagName = tag,
            versionName = displayVersion(tag),
            notes = notes,
            assetName = asset.optString("name"),
            downloadUrl = downloadUrl,
            sizeBytes = asset.optLong("size", 0L)
        )
    }

    /**
     * Descarrega l'APK de [release] a la carpeta de memòria cau. Si ja hi és sencer, el
     * reutilitza sense tornar-lo a baixar. [onProgress] rep el percentatge (0..100) o null
     * si la mida total és desconeguda.
     */
    fun downloadApk(release: UpdateRelease, onProgress: (Int?) -> Unit): File {
        val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val safeName = release.assetName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "sshMusic-${release.versionName}.apk" }
        val target = File(dir, safeName)
        val part = File(dir, "$safeName.part")

        if (isValidCachedApk(target, release)) {
            onProgress(100)
            return target
        }
        target.delete()
        part.delete()

        val connection = openFollowingRedirects(URL(release.downloadUrl), OCTET_STREAM_ACCEPT)
        try {
            val total = connection.contentLengthLong.takeIf { it > 0L }
                ?: release.sizeBytes.takeIf { it > 0L }
            var downloaded = 0L
            var lastPercent = -1
            if (total == null) onProgress(null)
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total != null) {
                            val percent = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
            if (part.length() <= 0L) throw IOException("El fitxer descarregat és buit.")
            val archiveInfo = packageManager.getPackageArchiveInfo(part.absolutePath, 0)
                ?: throw IOException("El fitxer descarregat no és un APK vàlid.")
            if (archiveInfo.packageName != context.packageName) {
                throw IOException("L'APK descarregat no correspon a sshMusic.")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            dir.listFiles()
                ?.filter { it.name != target.name && it.name.endsWith(".apk", ignoreCase = true) }
                ?.forEach { it.delete() }
            onProgress(100)
            return target
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    fun canInstallPackages(): Boolean = packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openInstaller(apkFile: File) {
        if (!apkFile.exists()) throw IOException("L'APK descarregat ja no existeix.")
        if (!canInstallPackages()) throw InstallPermissionRequiredException()
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updates",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun isValidCachedApk(file: File, release: UpdateRelease): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        if (release.sizeBytes > 0L && file.length() != release.sizeBytes) return false
        val info = packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return false
        return info.packageName == context.packageName
    }

    private fun openFollowingRedirects(url: URL, accept: String): HttpURLConnection {
        var current = url
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "sshMusic/${currentVersionName()}")
                setRequestProperty("Accept", accept)
                if (accept == GITHUB_API_ACCEPT) {
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("Massa redireccions en connectar amb GitHub.")
                }
                current = URL(current, location)
                redirects++
                continue
            }
            if (code !in 200..299) {
                val remaining = connection.getHeaderField("X-RateLimit-Remaining")
                val errorText = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull().orEmpty()
                connection.disconnect()
                if (code == 403 && remaining == "0") {
                    throw IOException("S'ha superat el límit de consultes a GitHub. Torna-ho a provar més tard.")
                }
                if (code == 404) {
                    throw IOException("No s'ha trobat cap release publicada a GitHub.")
                }
                throw IOException("GitHub ha respost amb l'error $code. $errorText".trim())
            }
            return connection
        }
    }

    companion object {
        const val RELEASES_URL = "https://api.github.com/repos/jbellve2/sshMusic/releases/latest"
        private const val UPDATES_DIR = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val GITHUB_API_ACCEPT = "application/vnd.github+json"
        private const val OCTET_STREAM_ACCEPT = "application/octet-stream"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
    }
}
