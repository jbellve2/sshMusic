package vicent.Bellver.sshmusic.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException

data class SavedPlaybackState(
    val mediaIds: List<String>,
    val currentIndex: Int,
    val positionMs: Long,
    val durationMs: Long,
    val scope: String
) {
    /**
     * Posició on reprendre la reproducció. Si la sessió s'havia acabat (la pista era al
     * final), es torna a començar aquella mateixa pista des del principi.
     */
    val resumePositionMs: Long
        get() {
            if (positionMs <= 0L) return 0L
            val nearEnd = durationMs > 0L && positionMs >= durationMs - END_TOLERANCE_MS
            return if (nearEnd) 0L else positionMs
        }

    private companion object {
        const val END_TOLERANCE_MS = 1_000L
    }
}

/**
 * Desa l'estat de reproducció per poder reprendre la mateixa cançó i la mateixa cua en
 * tornar a obrir l'app o el cotxe. La cua es desa en unes preferències separades de la
 * posició perquè aquesta última s'actualitza sovint i no cal reescriure tota la llista.
 */
class PlaybackStateStore(context: Context) {

    private val queuePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(QUEUE_PREFS_NAME, Context.MODE_PRIVATE)
    private val statePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(STATE_PREFS_NAME, Context.MODE_PRIVATE)

    private var lastIndex = Int.MIN_VALUE
    private var lastPosition = Long.MIN_VALUE
    private var lastDuration = Long.MIN_VALUE

    @Synchronized
    fun saveQueue(mediaIds: List<String>, scope: String) {
        if (mediaIds.isEmpty()) return
        val json = JSONArray(mediaIds).toString()
        // Si la cua no ha canviat, no toquem l'àmbit desat: durant una caiguda de xarxa
        // el gestor SSH pot retornar un àmbit provisional i no volem perdre el bo.
        if (json == queuePrefs.getString(KEY_QUEUE, null)) return
        queuePrefs.edit {
            putString(KEY_QUEUE, json)
            putString(KEY_SCOPE, scope)
        }
    }

    @Synchronized
    fun saveProgress(index: Int, positionMs: Long, durationMs: Long) {
        if (index < 0 || positionMs < 0L || durationMs < 0L) return
        if (index == lastIndex && positionMs == lastPosition && durationMs == lastDuration) return
        lastIndex = index
        lastPosition = positionMs
        lastDuration = durationMs
        statePrefs.edit {
            putInt(KEY_INDEX, index)
            putLong(KEY_POSITION, positionMs)
            putLong(KEY_DURATION, durationMs)
        }
    }

    @Synchronized
    fun load(): SavedPlaybackState? {
        val json = queuePrefs.getString(KEY_QUEUE, null) ?: return null
        val mediaIds: List<String> = try {
            val array = JSONArray(json)
            val ids = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                val id = array.optString(i, "")
                if (id.isNotBlank()) ids += id
            }
            ids
        } catch (_: JSONException) {
            return null
        }
        if (mediaIds.isEmpty()) return null

        val index = statePrefs.getInt(KEY_INDEX, 0).coerceIn(0, mediaIds.lastIndex)
        val position = statePrefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L)
        val duration = statePrefs.getLong(KEY_DURATION, 0L).coerceAtLeast(0L)
        val scope = queuePrefs.getString(KEY_SCOPE, "").orEmpty()
        return SavedPlaybackState(mediaIds, index, position, duration, scope)
    }

    @Synchronized
    fun clear() {
        lastIndex = Int.MIN_VALUE
        lastPosition = Long.MIN_VALUE
        lastDuration = Long.MIN_VALUE
        queuePrefs.edit { clear() }
        statePrefs.edit { clear() }
    }

    private companion object {
        const val QUEUE_PREFS_NAME = "ssh_music_playback_queue"
        const val STATE_PREFS_NAME = "ssh_music_playback_state"
        const val KEY_QUEUE = "queue"
        const val KEY_SCOPE = "scope"
        const val KEY_INDEX = "index"
        const val KEY_POSITION = "position_ms"
        const val KEY_DURATION = "duration_ms"
    }
}
