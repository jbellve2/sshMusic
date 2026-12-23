package vicent.Bellver.sshmusic.playback

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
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
import java.util.concurrent.Executors

/**
 * Servei en primer pla amb ExoPlayer i una MediaLibrarySession de Media3:
 * - la música continua sonant amb la pantalla apagada o amb l'app en segon pla, i s'integra
 *   amb els controls multimèdia d'Android (notificació, pantalla de bloqueig, auriculars);
 * - Android Auto pot navegar per les carpetes SFTP i reproduir-ne els MP3;
 * - el que es descarrega per endavant es desa en una còpia en disc (MediaCache) perquè la
 *   reproducció no es talli si baixa la cobertura.
 */
class PlaybackService : MediaLibraryService() {

    private var librarySession: MediaLibrarySession? = null
    private var ioExecutor: ListeningExecutorService? = null
    private var mediaCache: MediaCache? = null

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

        // Buffer generós: descarrega fins a 2 minuts per endavant (i els desa a la còpia en
        // disc) per poder continuar escoltant si es perd la cobertura.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 120_000,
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

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_stat_music)
        setMediaNotificationProvider(notificationProvider)

        val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
        ioExecutor = executor
        val callback = AutoLibraryCallback(app.sshManager, executor, packageName)

        librarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(createSessionActivity())
            .build()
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
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    @UnstableApi
    override fun onDestroy() {
        librarySession?.let { session ->
            session.player.release()
            session.release()
        }
        librarySession = null
        ioExecutor?.shutdownNow()
        ioExecutor = null
        mediaCache?.release()
        mediaCache = null
        super.onDestroy()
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
    }
}
