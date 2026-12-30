package vicent.Bellver.sshmusic.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import vicent.Bellver.sshmusic.ssh.SshManager
import java.io.File

/**
 * Còpia en disc (LRU) dels trossos d'àudio que ja s'han llegit per SFTP. ExoPlayer hi va
 * desant tot el que descarrega per endavant, de manera que si es perd la cobertura es pot
 * continuar reproduint des del disc i, més tard, no cal tornar a baixar el que ja és a la còpia.
 *
 * La mida màxima és fixa (512 MB) i el sistema pot esborrar aquesta carpeta de memòria cau
 * si necessita espai; no conté cap dada de connexió.
 */
class MediaCache @UnstableApi constructor(context: Context) {

    @UnstableApi
    private val cache: SimpleCache = SimpleCache(
        File(context.applicationContext.cacheDir, CACHE_DIR_NAME),
        LeastRecentlyUsedCacheEvictor(MAX_BYTES),
        StandaloneDatabaseProvider(context.applicationContext)
    )

    @UnstableApi
    fun dataSourceFactory(sshManager: SshManager): DataSource.Factory {
        val keyFactory = CacheKeyFactory { dataSpec ->
            "${sshManager.cacheScope()}|${dataSpec.uri}"
        }
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(SftpDataSource.Factory(sshManager))
            .setCacheKeyFactory(keyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    @UnstableApi
    fun release() {
        cache.release()
    }

    companion object {
        private const val CACHE_DIR_NAME = "media_cache"
        private const val MAX_BYTES = 512L * 1024L * 1024L
    }
}
