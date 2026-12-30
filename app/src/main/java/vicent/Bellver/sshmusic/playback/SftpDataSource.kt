package vicent.Bellver.sshmusic.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import vicent.Bellver.sshmusic.ssh.RemoteStream
import vicent.Bellver.sshmusic.ssh.SshManager
import java.io.IOException

/**
 * Font de dades per a Media3/ExoPlayer que llegeix els fitxers d'àudio directament per SFTP.
 * ExoPlayer demana un rang (posició + mida) i aquí s'obre un canal SFTP nou a la posició
 * indicada; així es pot reproduir i cercar sense descarregar el fitxer sencer.
 */
@UnstableApi
class SftpDataSource(private val sshManager: SshManager) : BaseDataSource(/* isNetwork = */ true) {

    private var stream: RemoteStream? = null
    private var currentUri: Uri? = null
    private var bytesRemaining: Long = 0
    private var opened: Boolean = false

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)

        val path = remotePathFromUri(dataSpec.uri)
            ?: throw IOException("L'adreça de la pista remota no és vàlida.")
        if (dataSpec.position < 0) {
            throw IOException("La posició de lectura no és vàlida.")
        }

        val remoteStream = sshManager.openForRead(path, dataSpec.position)
        val available = remoteStream.totalSize - dataSpec.position
        val requested = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else available
        val length = minOf(requested, available).coerceAtLeast(0L)

        stream = remoteStream
        currentUri = dataSpec.uri
        bytesRemaining = length
        opened = true
        transferStarted(dataSpec)
        return length
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val input = stream?.input ?: throw IOException("El fitxer remot no està obert.")
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = try {
            input.read(buffer, offset, toRead)
        } catch (e: IOException) {
            throw IOException("S'ha perdut la connexió amb el servidor mentre es llegia el fitxer.", e)
        } catch (e: RuntimeException) {
            throw IOException("Error en llegir el fitxer del servidor.", e)
        }

        if (read == -1) return C.RESULT_END_OF_INPUT
        if (read == 0) return 0

        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        val oldStream = stream
        stream = null
        currentUri = null
        bytesRemaining = 0
        runCatching { oldStream?.close() }
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    @UnstableApi
    class Factory(private val sshManager: SshManager) : DataSource.Factory {
        override fun createDataSource(): DataSource = SftpDataSource(sshManager)
    }
}
