package tv.nextv.app.data.reminders

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Rappel d'un programme du guide : prévenir quand il commence, avec de quoi ouvrir sa chaîne. */
data class ProgrammeReminder(
    val channelId: Long,
    val channelName: String,
    val title: String,
    val startMillis: Long,
    val stopMillis: Long,
) {
    /** Un seul rappel par programme d'une chaîne. */
    val key: String get() = "$channelId@$startMillis"
}

/**
 * Rappels des programmes à venir (fiche d'un programme du guide › « Me rappeler »), gardés dans les préférences de
 * l'appareil. Un rappel arrive [LEAD_MILLIS] avant le début du programme ([takeDue]), une seule fois ; ceux dont le
 * programme est fini sont oubliés.
 */
class ProgrammeReminders(private val prefs: SharedPreferences) {
    private val all = MutableStateFlow(read())

    val reminders: StateFlow<List<ProgrammeReminder>> = all.asStateFlow()

    fun isSet(channelId: Long, startMillis: Long): Boolean = all.value.any { it.channelId == channelId && it.startMillis == startMillis }

    /** Ajoute le rappel, ou le retire s'il y était déjà. */
    @Synchronized
    fun toggle(reminder: ProgrammeReminder) {
        val current = all.value
        all.value = if (current.any { it.key == reminder.key }) current.filterNot { it.key == reminder.key } else (current + reminder).sortedBy { it.startMillis }
        write()
    }

    /** Rappels qui arrivent maintenant ([now] ≥ début − [LEAD_MILLIS], programme pas fini) : retirés de la liste. */
    @Synchronized
    fun takeDue(now: Long): List<ProgrammeReminder> {
        val current = all.value
        val due = current.filter { it.startMillis - LEAD_MILLIS <= now && now < it.stopMillis }
        val kept = current.filter { it.stopMillis > now && it !in due }
        if (kept.size != current.size) {
            all.value = kept
            write()
        }
        return due
    }

    private fun read(): List<ProgrammeReminder> = try {
        val array = JSONArray(prefs.getString(KEY, null) ?: return emptyList())
        (0 until array.length()).map { index ->
            val json = array.getJSONObject(index)
            ProgrammeReminder(json.getLong("channel"), json.getString("name"), json.getString("title"), json.getLong("start"), json.getLong("stop"))
        }
    } catch (e: JSONException) {
        emptyList()
    }

    private fun write() {
        val array = JSONArray()
        all.value.forEach {
            array.put(JSONObject().put("channel", it.channelId).put("name", it.channelName).put("title", it.title).put("start", it.startMillis).put("stop", it.stopMillis))
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    companion object {
        /** Le rappel arrive une minute avant le début : le temps d'ouvrir la chaîne. */
        const val LEAD_MILLIS = 60_000L

        private const val KEY = "reminders"
    }
}

/**
 * Rappels à montrer l'un après l'autre (le premier à l'écran) : ceux qui viennent d'arriver ([arrived]) passent après
 * ceux qui attendent, sans doublon ; celui d'un programme fini est retiré (fenêtre restée ouverte pendant une absence).
 * Avant, deux programmes à la même heure : seul le second était annoncé.
 */
fun queueReminders(waiting: List<ProgrammeReminder>, arrived: List<ProgrammeReminder>, now: Long): List<ProgrammeReminder> =
    (waiting + arrived).filter { it.stopMillis > now }.distinctBy { it.key }
