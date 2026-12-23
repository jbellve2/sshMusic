package vicent.Bellver.sshmusic.ssh

import android.util.Base64
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import vicent.Bellver.sshmusic.data.SettingsStore

/**
 * Trust On First Use: la primera vegada que es connecta a un servidor es desa la seva
 * clau pública. Si més endavant el servidor presenta una clau diferent, es rebutja la
 * connexió per protegir-se d'un atac de tipus man-in-the-middle.
 */
class TofuHostKeyRepository(private val settingsStore: SettingsStore) : HostKeyRepository {

    override fun check(host: String, key: ByteArray): Int {
        val encoded = Base64.encodeToString(key, Base64.NO_WRAP)
        val stored = settingsStore.knownHostKey(host)
        if (stored == null) {
            settingsStore.storeKnownHostKey(host, encoded)
            return HostKeyRepository.OK
        }
        return if (stored == encoded) HostKeyRepository.OK else HostKeyRepository.CHANGED
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit

    override fun remove(host: String?, type: String?) {
        if (host == null) settingsStore.clearKnownHosts()
    }

    override fun remove(host: String?, type: String?, key: ByteArray?) {
        if (host == null) settingsStore.clearKnownHosts()
    }

    override fun getKnownHostsRepositoryID(): String = "sshMusic"

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

/**
 * JSch només demana confirmació a l'usuari quan la clau ha canviat. Com que el repositori
 * TOFU ja accepta les claus noves, qualsevol pregunta que arribi aquí és un canvi de clau
 * i s'ha de rebutjar.
 */
object RejectHostKeyChangeUserInfo : UserInfo {
    override fun getPassphrase(): String? = null
    override fun getPassword(): String? = null
    override fun promptPassword(message: String?): Boolean = false
    override fun promptPassphrase(message: String?): Boolean = false
    override fun promptYesNo(message: String?): Boolean = false
    override fun showMessage(message: String?) = Unit
}
