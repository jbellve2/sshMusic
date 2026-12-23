package vicent.Bellver.sshmusic.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ConnectionForm(
    val host: String = "",
    val port: String = "22",
    val username: String = "",
    val password: String = "",
    val remotePath: String = "",
    val rememberPassword: Boolean = true,
    val showPassword: Boolean = false
)

/**
 * Desa la configuració de connexió. La contrasenya (si l'usuari ho demana) es xifra
 * amb una clau AES-GCM que viu a l'Android Keystore i no surt del dispositiu.
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val hostKeyPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(HOST_KEYS_PREFS_NAME, Context.MODE_PRIVATE)
    private val cipher = SecretCipher()

    fun loadForm(): ConnectionForm {
        val remember = prefs.getBoolean(KEY_REMEMBER, true)
        val password = if (remember) {
            prefs.getString(KEY_PASSWORD, null)?.let { cipher.decrypt(it) }.orEmpty()
        } else {
            ""
        }
        return ConnectionForm(
            host = prefs.getString(KEY_HOST, "").orEmpty(),
            port = prefs.getInt(KEY_PORT, 22).coerceIn(1, 65535).toString(),
            username = prefs.getString(KEY_USERNAME, "").orEmpty(),
            password = password,
            remotePath = prefs.getString(KEY_REMOTE_PATH, "").orEmpty(),
            rememberPassword = remember
        )
    }

    fun saveForm(form: ConnectionForm) {
        prefs.edit {
            putString(KEY_HOST, form.host.trim())
            putInt(KEY_PORT, form.port.toIntOrNull()?.coerceIn(1, 65535) ?: 22)
            putString(KEY_USERNAME, form.username.trim())
            putString(KEY_REMOTE_PATH, form.remotePath.trim())
            putBoolean(KEY_REMEMBER, form.rememberPassword)

            if (form.rememberPassword && form.password.isNotEmpty()) {
                val encrypted = cipher.encrypt(form.password)
                if (encrypted != null) {
                    putString(KEY_PASSWORD, encrypted)
                } else {
                    remove(KEY_PASSWORD)
                }
            } else {
                remove(KEY_PASSWORD)
            }
        }
    }

    // Empremtes de claus de servidor (TOFU): "[host]:port" -> clau pública en base64.
    fun knownHostKey(host: String): String? = hostKeyPrefs.getString(host, null)

    fun storeKnownHostKey(host: String, encodedKey: String) {
        hostKeyPrefs.edit { putString(host, encodedKey) }
    }

    fun clearKnownHosts() {
        hostKeyPrefs.edit { clear() }
    }

    private class SecretCipher {
        fun encrypt(plainText: String): String? = try {
            val secretKey = getOrCreateKey()
            val encryptCipher = Cipher.getInstance(TRANSFORMATION)
            encryptCipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = encryptCipher.iv
            val encrypted = encryptCipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }

        fun decrypt(encoded: String): String? = try {
            val parts = encoded.split(":", limit = 2)
            if (parts.size != 2) {
                null
            } else {
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
                val secretKey = getOrCreateKey()
                val decryptCipher = Cipher.getInstance(TRANSFORMATION)
                decryptCipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                String(decryptCipher.doFinal(encrypted), Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }

        private fun getOrCreateKey(): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return existing

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            return generator.generateKey()
        }

        companion object {
            private const val ANDROID_KEYSTORE = "AndroidKeyStore"
            private const val KEY_ALIAS = "sshmusic_password_key"
            private const val TRANSFORMATION = "AES/GCM/NoPadding"
        }
    }

    companion object {
        private const val PREFS_NAME = "ssh_music_settings"
        private const val HOST_KEYS_PREFS_NAME = "ssh_music_known_hosts"

        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password_encrypted"
        private const val KEY_REMOTE_PATH = "remote_path"
        private const val KEY_REMEMBER = "remember_password"
    }
}
