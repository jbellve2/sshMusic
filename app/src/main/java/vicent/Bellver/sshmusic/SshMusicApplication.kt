package vicent.Bellver.sshmusic

import android.app.Application
import vicent.Bellver.sshmusic.ssh.SshManager

class SshMusicApplication : Application() {

    lateinit var sshManager: SshManager
        private set

    override fun onCreate() {
        super.onCreate()
        sshManager = SshManager(this)
    }
}
