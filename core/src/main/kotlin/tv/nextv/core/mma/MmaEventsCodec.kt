package tv.nextv.core.mma

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Calendrier des galas en JSON, gardé sur l'appareil : la section MMA l'affiche dès l'ouverture, pendant que le calendrier
 * est relu (15 à 20 s à froid sur la box, avec « 0 » partout, le 28/11/2026).
 */
object MmaEventsCodec {

    fun encode(events: List<MmaEvent>): String = JSONArray().apply { events.forEach { put(event(it)) } }.toString()

    /** Galas lus, `null` si le texte est illisible (ancien format, fichier coupé). */
    fun decode(text: String): List<MmaEvent>? = try {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { event(array.getJSONObject(it)) }
    } catch (e: JSONException) {
        null
    }

    private fun event(event: MmaEvent) = JSONObject()
        .put("id", event.id)
        .put("promotion", event.promotion.name)
        .put("name", event.name)
        .put("start", event.startMillis)
        .putOpt("mainCard", event.mainCardMillis)
        .put("fights", JSONArray().apply { event.fights.forEach { put(fight(it)) } })
        .put("finished", event.finished)
        .putOpt("venue", event.venue)
        .put("timeKnown", event.timeKnown)
        .putOpt("broadcaster", event.broadcaster)

    private fun event(json: JSONObject): MmaEvent? {
        val promotion = MmaPromotion.entries.firstOrNull { it.name == json.optString("promotion") } ?: return null
        val fights = json.optJSONArray("fights") ?: JSONArray()
        return MmaEvent(
            id = json.getString("id"),
            promotion = promotion,
            name = json.getString("name"),
            startMillis = json.getLong("start"),
            mainCardMillis = if (json.has("mainCard")) json.getLong("mainCard") else null,
            fights = (0 until fights.length()).map { fight(fights.getJSONObject(it)) },
            finished = json.optBoolean("finished"),
            venue = json.optStringOrNull("venue"),
            timeKnown = json.optBoolean("timeKnown", true),
            broadcaster = json.optStringOrNull("broadcaster"),
        )
    }

    private fun fight(fight: MmaFight) = JSONObject()
        .putOpt("weightClass", fight.weightClass)
        .put("fighters", JSONArray().apply { fight.fighters.forEach { put(fighter(it)) } })
        .put("start", fight.startMillis)
        .put("mainCard", fight.mainCard)
        .put("live", fight.live)
        .putOpt(
            "result",
            fight.result?.let { result ->
                JSONObject().putOpt("winner", result.winner).put("round", result.round).put("clock", result.clock).put("decision", result.decision)
            },
        )

    private fun fight(json: JSONObject): MmaFight {
        val fighters = json.optJSONArray("fighters") ?: JSONArray()
        return MmaFight(
            weightClass = json.optStringOrNull("weightClass"),
            fighters = (0 until fighters.length()).map { fighter(fighters.getJSONObject(it)) },
            startMillis = json.optLong("start"),
            mainCard = json.optBoolean("mainCard"),
            live = json.optBoolean("live"),
            result = json.optJSONObject("result")?.let { result ->
                MmaResult(
                    winner = if (result.has("winner")) result.getInt("winner") else null,
                    round = result.optInt("round"),
                    clock = result.optString("clock"),
                    decision = result.optBoolean("decision"),
                )
            },
        )
    }

    private fun fighter(fighter: MmaFighter) = JSONObject()
        .put("name", fighter.name)
        .put("shortName", fighter.shortName)
        .putOpt("country", fighter.country)
        .putOpt("flag", fighter.flagUrl)
        .putOpt("record", fighter.record)
        .putOpt("espnId", fighter.espnId)
        .putOpt("nickname", fighter.nickname)
        .putOpt("photo", fighter.photo)

    private fun fighter(json: JSONObject): MmaFighter {
        val name = json.getString("name")
        return MmaFighter(
            name = name,
            shortName = json.optStringOrNull("shortName") ?: name,
            country = json.optStringOrNull("country"),
            flagUrl = json.optStringOrNull("flag"),
            record = json.optStringOrNull("record"),
            espnId = json.optStringOrNull("espnId"),
            nickname = json.optStringOrNull("nickname"),
            photo = json.optStringOrNull("photo"),
        )
    }

    private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
}
