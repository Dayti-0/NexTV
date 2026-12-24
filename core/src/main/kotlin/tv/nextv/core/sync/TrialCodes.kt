package tv.nextv.core.sync

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom

/**
 * Ce que contient un code d'essai : la playlist prêtée, la durée de l'essai (comptée à partir de la saisie du code) et
 * la date limite pour saisir le code.
 */
data class TrialOffer(val playlist: RemotePlaylist, val durationMillis: Long, val redeemBefore: Long) {
    /** Jamais l'adresse ni les identifiants dans un journal. */
    override fun toString(): String = "TrialOffer(${durationMillis / HOUR_MILLIS} h)"
}

/**
 * Code d'essai créé sur la télé qui prête son abonnement ([playlistName] : nom de la playlist prêtée, sur cette télé ;
 * [sourceId] : son numéro, 0 pour un code créé avant le verrouillage de la playlist prêtée).
 */
data class TrialCode(
    val code: String,
    val createdAt: Long,
    val redeemBefore: Long,
    val durationMillis: Long,
    val playlistName: String,
    val sourceId: Long = 0,
) {
    /** Jamais le code dans un journal. */
    override fun toString(): String = "TrialCode($playlistName, ${durationMillis / HOUR_MILLIS} h)"
}

/** Page d'un code, lue par la télé qui l'a créé. */
sealed interface TrialPage {
    /** Code pas encore saisi : l'offre attend. */
    data object Waiting : TrialPage

    /** Code saisi : essai commencé à [startedAt] et prévu jusqu'à [endsAt] (horloge de la télé de l'ami). */
    data class Taken(val startedAt: Long, val endsAt: Long) : TrialPage

    /** Essai arrêté (ou code annulé) depuis la télé qui l'a créé. */
    data class Stopped(val at: Long) : TrialPage

    /** Page vide ou disparue (filebin l'efface 7 jours après le dernier dépôt). */
    data object Gone : TrialPage
}

/** Où en est un code, vu de la télé qui l'a créé. */
sealed interface TrialCodeState {
    /** Pas encore saisi. */
    data object Waiting : TrialCodeState

    /** Saisi : l'essai tourne chez l'ami. */
    data class InUse(val startedAt: Long, val endsAt: Long) : TrialCodeState

    /** Arrêté depuis cette télé. */
    data class Stopped(val at: Long) : TrialCodeState

    /** Essai arrivé à son terme ([endsAt] : `null` si inconnu). */
    data class Finished(val endsAt: Long?) : TrialCodeState

    /** Jamais saisi avant la date limite. */
    data object Expired : TrialCodeState
}

/** Résultat de la saisie d'un code (télé de l'ami). */
sealed interface TrialRedeem {
    /** Essai accordé : la playlist à ajouter, pour [durationMillis] à partir de [startedAt]. */
    /** [list] : la playlist déjà téléchargée par la télé qui prête ([TrialCodes.attachList], gzip), si elle l'a jointe. */
    data class Granted(
        val code: String,
        val playlist: RemotePlaylist,
        val durationMillis: Long,
        val startedAt: Long,
        val list: ByteArray? = null,
    ) : TrialRedeem {
        override fun toString(): String = "Granted(${durationMillis / HOUR_MILLIS} h)"
    }

    /** Aucun essai sous ce code (faute de frappe, code annulé). */
    data object UnknownCode : TrialRedeem

    /** Code déjà saisi sur une télé : il ne sert qu'une fois. */
    data object AlreadyUsed : TrialRedeem

    /** Date limite pour saisir le code dépassée. */
    data object Expired : TrialRedeem
    data object Offline : TrialRedeem
}

/**
 * Essai prêté par un code (Réglages › Configuration et sauvegarde › Codes d'essai) : une télé prête son abonnement à un
 * ami pour quelques heures, sans que l'ami voie jamais l'adresse de la playlist ni ses identifiants.
 *
 * 1. La télé qui prête tire un code à [DIGITS] chiffres et dépose l'offre ([OFFER_FILE] : playlist, durée, date limite)
 *    sur une page filebin tirée du code ([binOf]), chiffrée avec une clé tirée elle aussi du code ([keyOf]) : sans le
 *    code, la page ne montre que des octets illisibles.
 * 2. La télé de l'ami saisit le code : elle lit l'offre, note la saisie ([TAKEN_FILE] : début et fin de l'essai) et
 *    retire l'offre. Le code ne sert qu'une fois : une autre télé trouve la saisie et se voit refuser l'essai.
 * 3. La télé qui prête peut arrêter l'essai, ou annuler un code pas encore saisi ([stop] : [STOP_FILE], offre retirée) ;
 *    la télé de l'ami regarde régulièrement la page ([stopped]) et retire alors la playlist.
 * La fin de l'essai, elle, est comptée sur la télé de l'ami ([TrialUsage]), sans dépendre de filebin.
 *
 * La télé qui prête peut aussi joindre la playlist elle-même, déjà téléchargée et compressée ([attachList] : [LIST_FILE],
 * chiffrée avec la même clé) : la télé de l'ami la lit sur filebin au lieu de la demander au serveur du fournisseur
 * (43 Mo, ~4 Mo compressés ; chez un ami, le 10/12/2026, le serveur coupait la connexion avant d'envoyer quoi que ce soit).
 * Retirée de la page à la saisie du code, comme l'offre.
 */
class TrialCodes(
    private val relay: SyncRelay,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    /**
     * Nouveau code pour prêter [playlist] pendant [durationMillis] (télé qui prête). Le code est à saisir dans les
     * [validMillis].
     * @throws IOException sans réseau.
     */
    suspend fun create(playlist: RemotePlaylist, durationMillis: Long, validMillis: Long = VALID_MILLIS): TrialCode {
        repeat(MAX_CODE_TRIES) {
            val code = SyncPairing.newCode(random, DIGITS)
            val bin = binOf(code)
            // Page déjà prise (autre code en cours, ou code ancien que filebin n'a pas encore effacé) : autre code.
            if (relay.list(bin).isNotEmpty()) return@repeat
            val now = clock()
            val offer = TrialOffer(playlist, durationMillis, now + validMillis)
            try {
                relay.write(bin, OFFER_FILE, encode(offerJson(offer), code))
            } catch (e: SyncBinClosedException) {
                return@repeat
            }
            return TrialCode(code, now, offer.redeemBefore, durationMillis, playlist.name)
        }
        throw IOException("Aucune page libre pour le code")
    }

    /**
     * Joint à [code] la playlist prêtée, déjà téléchargée ([gzipped] : texte compressé en gzip), chiffrée avec la clé du
     * code.
     * @throws IOException sans réseau.
     */
    suspend fun attachList(code: String, gzipped: ByteArray) {
        relay.write(binOf(code), LIST_FILE, SyncCodec.encrypt(gzipped, keyOf(code)))
    }

    /**
     * Page de [code] (télé qui l'a créé).
     * @throws IOException sans réseau.
     */
    suspend fun read(code: String): TrialPage {
        val bin = binOf(code)
        val files = relay.list(bin)
        if (STOP_FILE in files) {
            decode(relay.read(bin, STOP_FILE), code)?.let { return TrialPage.Stopped(it.optLong("at")) }
        }
        if (TAKEN_FILE in files) {
            decode(relay.read(bin, TAKEN_FILE), code)?.let { return TrialPage.Taken(it.optLong("start"), it.optLong("end")) }
        }
        return if (OFFER_FILE in files) TrialPage.Waiting else TrialPage.Gone
    }

    /**
     * Arrête l'essai sous [code], ou annule le code s'il n'a pas encore été saisi (télé qui l'a créé) : l'arrêt est noté
     * sur la page et l'offre (la playlist, chiffrée) en est retirée.
     * @throws IOException sans réseau.
     */
    suspend fun stop(code: String) {
        val bin = binOf(code)
        try {
            relay.write(bin, STOP_FILE, encode(JSONObject().put("v", 1).put("at", clock()), code))
        } catch (e: SyncBinClosedException) {
            // Page déjà effacée par filebin : il n'y a plus rien à arrêter ni à retirer.
            return
        }
        relay.deleteFile(bin, OFFER_FILE)
        try {
            relay.deleteFile(bin, LIST_FILE)
        } catch (e: IOException) {
            // Pas de liste jointe, ou déjà retirée.
        }
    }

    /**
     * Saisie d'un code sur la télé de l'ami : l'essai accordé, ou pourquoi il ne l'est pas. Le code est aussitôt marqué
     * comme utilisé et l'offre retirée de la page. Annulée avant (écran quitté), la saisie laisse le code intact ; à
     * partir de là, elle va jusqu'au bout : le code ne sert qu'une fois, il ne doit pas être pris pour rien.
     */
    suspend fun redeem(input: String): TrialRedeem {
        val code = SyncPairing.normalize(input, DIGITS) ?: return TrialRedeem.UnknownCode
        val bin = binOf(code)
        return try {
            val files = relay.list(bin)
            when {
                // Code annulé par la télé qui l'a créé.
                STOP_FILE in files -> TrialRedeem.UnknownCode
                TAKEN_FILE in files -> TrialRedeem.AlreadyUsed
                OFFER_FILE !in files -> TrialRedeem.UnknownCode
                else -> {
                    val offer = decode(relay.read(bin, OFFER_FILE), code)?.let(::parseOffer) ?: return TrialRedeem.UnknownCode
                    val now = clock()
                    if (now > offer.redeemBefore) return TrialRedeem.Expired
                    // Liste jointe : lue avant de prendre le code. Illisible ou coupée : l'ami la demandera au serveur.
                    val list = if (LIST_FILE in files) readList(bin, code) else null
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        relay.write(bin, TAKEN_FILE, encode(JSONObject().put("v", 1).put("start", now).put("end", now + offer.durationMillis), code))
                        // Offre retirée : la playlist (chiffrée) ne reste pas en ligne. La saisie notée suffit à refuser le
                        // code à une autre télé si le retrait échoue.
                        for (name in listOfNotNull(OFFER_FILE, LIST_FILE.takeIf { it in files })) {
                            try {
                                relay.deleteFile(bin, name)
                            } catch (e: IOException) {
                                // Retirée à l'arrêt de l'essai, ou effacée par filebin.
                            }
                        }
                        TrialRedeem.Granted(code, offer.playlist, offer.durationMillis, now, list)
                    }
                }
            }
        } catch (e: SyncBinClosedException) {
            TrialRedeem.UnknownCode
        } catch (e: IOException) {
            TrialRedeem.Offline
        }
    }

    /**
     * L'essai sous [code] a-t-il été arrêté par la télé qui l'a prêté (télé de l'ami) ? `null` sans réseau. Une page
     * disparue n'est pas un arrêt : l'essai va alors jusqu'à son terme.
     */
    suspend fun stopped(code: String): Boolean? = try {
        val bin = binOf(code)
        STOP_FILE in relay.list(bin) && decode(relay.read(bin, STOP_FILE), code) != null
    } catch (e: IOException) {
        null
    }

    private suspend fun readList(bin: String, code: String): ByteArray? = try {
        relay.read(bin, LIST_FILE)?.let { SyncCodec.decrypt(it, keyOf(code)) }
    } catch (e: SyncFormatException) {
        null
    } catch (e: IOException) {
        null
    }

    private fun encode(json: JSONObject, code: String): ByteArray = SyncCodec.encrypt(json.toString().toByteArray(Charsets.UTF_8), keyOf(code))

    /** `null` si le fichier manque ou ne se lit pas avec ce code. */
    private fun decode(bytes: ByteArray?, code: String): JSONObject? {
        bytes ?: return null
        return try {
            JSONObject(String(SyncCodec.decrypt(bytes, keyOf(code)), Charsets.UTF_8))
        } catch (e: SyncFormatException) {
            null
        } catch (e: JSONException) {
            null
        }
    }

    companion object {
        const val DIGITS = SyncPairing.LINK_DIGITS

        /** Délai pour saisir un code (filebin garde la page 7 jours après le dernier dépôt). */
        const val VALID_MILLIS = 6 * 24 * HOUR_MILLIS

        /** Durées d'essai proposées, et celle choisie d'office. */
        val DURATIONS = listOf(12 * HOUR_MILLIS, 24 * HOUR_MILLIS, 48 * HOUR_MILLIS, 72 * HOUR_MILLIS)
        const val DEFAULT_DURATION = 24 * HOUR_MILLIS

        const val OFFER_FILE = "essai.bin"
        const val TAKEN_FILE = "pris.bin"
        const val STOP_FILE = "arret.bin"
        const val LIST_FILE = "liste.bin"
        private const val MAX_CODE_TRIES = 5

        fun binOf(code: String): String = "nixtv-essai-" + "nixtv-essai|$code".encodeUtf8().sha256().hex().take(24)

        fun keyOf(code: String): ByteArray = "nixtv-essai-key|$code".encodeUtf8().sha256().toByteArray()

        /**
         * État de [code] d'après sa page ([page] `null` : page illisible, sans réseau) et le dernier état connu : une
         * page disparue après la saisie est un essai terminé, et le temps passe aussi sans réseau (essai fini, code
         * expiré).
         */
        fun stateOf(code: TrialCode, page: TrialPage?, previous: TrialCodeState?, now: Long): TrialCodeState {
            val seen = when (page) {
                null -> previous ?: TrialCodeState.Waiting
                TrialPage.Waiting -> TrialCodeState.Waiting
                is TrialPage.Taken -> TrialCodeState.InUse(page.startedAt, page.endsAt)
                is TrialPage.Stopped -> TrialCodeState.Stopped(page.at)
                TrialPage.Gone -> when (previous) {
                    is TrialCodeState.InUse -> TrialCodeState.Finished(previous.endsAt)
                    is TrialCodeState.Stopped, is TrialCodeState.Finished -> previous
                    else -> TrialCodeState.Expired
                }
            }
            return when (seen) {
                TrialCodeState.Waiting -> if (now >= code.redeemBefore) TrialCodeState.Expired else seen
                is TrialCodeState.InUse -> if (now >= seen.endsAt) TrialCodeState.Finished(seen.endsAt) else seen
                else -> seen
            }
        }

        fun offerJson(offer: TrialOffer): JSONObject = JSONObject()
            .put("v", 1)
            .put("playlist", playlistJson(offer.playlist))
            .put("duration", offer.durationMillis)
            .put("before", offer.redeemBefore)

        /** `null` si ce n'est pas une offre (ou sans adresse de playlist, ou sans durée). */
        fun parseOffer(json: JSONObject): TrialOffer? {
            val playlist = json.optJSONObject("playlist")?.let(::parsePlaylist) ?: return null
            val duration = json.optLong("duration").takeIf { it > 0 } ?: return null
            return TrialOffer(playlist, duration, json.optLong("before"))
        }

        fun playlistJson(playlist: RemotePlaylist): JSONObject = JSONObject()
            .put("name", playlist.name)
            .put("url", playlist.url)
            .put("user", playlist.username ?: JSONObject.NULL)
            .put("pass", playlist.password ?: JSONObject.NULL)
            .put("ua", playlist.userAgent ?: JSONObject.NULL)
            .put("mirrors", JSONArray(playlist.mirrors))

        fun parsePlaylist(json: JSONObject): RemotePlaylist? {
            val url = json.optString("url").takeIf { it.isNotBlank() } ?: return null
            fun text(name: String): String? = if (!json.has(name) || json.isNull(name)) null else json.optString(name)
            return RemotePlaylist(
                name = json.optString("name"),
                url = url,
                username = text("user"),
                password = text("pass"),
                userAgent = text("ua"),
                mirrors = json.optJSONArray("mirrors")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
            )
        }
    }
}

private const val HOUR_MILLIS = 60 * 60_000L

/**
 * Relevé des horloges de l'appareil : heure ([wall], que l'on peut changer dans les paramètres), temps écoulé depuis le
 * démarrage de l'appareil ([sinceBoot], qui ne recule jamais, veille comprise) et numéro du démarrage ([boot], 0 si
 * inconnu).
 */
data class ClockReading(val wall: Long, val sinceBoot: Long, val boot: Int)

/**
 * Temps d'essai passé ([usedMillis]) et le relevé d'où compter la suite ([last]). Reculer l'heure de la télé ne
 * rallonge pas l'essai : tant que l'appareil n'a pas redémarré, c'est le temps écoulé depuis le démarrage qui compte ;
 * après un redémarrage, l'heure de l'appareil, sans jamais retrancher de temps.
 */
data class TrialUsage(val usedMillis: Long, val last: ClockReading) {
    fun advance(now: ClockReading): TrialUsage {
        val sameBoot = now.boot != 0 && now.boot == last.boot && now.sinceBoot >= last.sinceBoot
        val step = if (sameBoot) now.sinceBoot - last.sinceBoot else (now.wall - last.wall).coerceAtLeast(0)
        return TrialUsage(usedMillis + step, now)
    }

    companion object {
        fun start(now: ClockReading) = TrialUsage(0, now)
    }
}

/** Essai reçu sur cette télé : la playlist ajoutée ([sourceId]), son code, sa durée et le temps déjà passé. */
data class ReceivedTrial(
    val sourceId: Long,
    val code: String,
    val durationMillis: Long,
    val startedAt: Long,
    val usage: TrialUsage,
    /** Dernière vérification d'un arrêt par la télé qui a prêté l'abonnement (heure de l'appareil). */
    val checkedAt: Long = 0,
) {
    val remainingMillis: Long get() = (durationMillis - usage.usedMillis).coerceAtLeast(0)
    val over: Boolean get() = usage.usedMillis >= durationMillis

    override fun toString(): String = "ReceivedTrial($sourceId, reste ${remainingMillis / 60_000} min)"
}

/** Pourquoi un essai reçu a pris fin. */
enum class TrialEndReason { EXPIRED, STOPPED }

/** Code créé ici, avec son dernier état connu. */
data class GivenTrial(val code: TrialCode, val state: TrialCodeState = TrialCodeState.Waiting) {
    /**
     * Le code peut encore servir ou sert en ce moment (pas encore saisi et encore valable, ou essai en cours) : sa
     * playlist reste verrouillée sur la télé qui la prête.
     */
    fun live(now: Long): Boolean = when (val state = state) {
        TrialCodeState.Waiting -> now < code.redeemBefore
        is TrialCodeState.InUse -> now < state.endsAt
        else -> false
    }
}

/**
 * Essais de cette télé : codes qu'elle a créés ([given], le plus récent d'abord), essais qu'elle a reçus ([received]),
 * et fin d'un essai reçu à annoncer à l'écran ([ended]).
 */
data class TrialsState(
    val given: List<GivenTrial> = emptyList(),
    val received: List<ReceivedTrial> = emptyList(),
    val ended: TrialEndReason? = null,
) {
    /**
     * Playlists prêtées par un code qui sert encore : verrouillées sur cette télé (l'abonnement est chez l'ami pendant
     * l'essai). Les déverrouiller arrête l'essai.
     */
    fun lockedSources(now: Long): Set<Long> = given.filter { it.code.sourceId > 0 && it.live(now) }.mapTo(HashSet()) { it.code.sourceId }
}

/** État des essais gardé sur l'appareil (chiffré par l'appli : il contient des codes et des identifiants de playlist). */
object TrialsStateCodec {
    fun encode(state: TrialsState): String = JSONObject()
        .put("v", 1)
        .put("given", JSONArray(state.given.map(::givenJson)))
        .put("received", JSONArray(state.received.map(::receivedJson)))
        .put("ended", state.ended?.name ?: JSONObject.NULL)
        .toString()

    /** État vide si le texte est illisible. */
    fun decode(text: String): TrialsState = try {
        val json = JSONObject(text)
        TrialsState(
            given = json.optJSONArray("given").objects().mapNotNull(::parseGiven),
            received = json.optJSONArray("received").objects().mapNotNull(::parseReceived),
            ended = if (json.isNull("ended")) null else TrialEndReason.entries.firstOrNull { it.name == json.optString("ended") },
        )
    } catch (e: JSONException) {
        TrialsState()
    }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }.orEmpty()

    private fun givenJson(given: GivenTrial): JSONObject {
        val code = given.code
        val state = when (val state = given.state) {
            TrialCodeState.Waiting -> JSONObject().put("s", "waiting")
            is TrialCodeState.InUse -> JSONObject().put("s", "in_use").put("start", state.startedAt).put("end", state.endsAt)
            is TrialCodeState.Stopped -> JSONObject().put("s", "stopped").put("at", state.at)
            is TrialCodeState.Finished -> JSONObject().put("s", "finished").put("end", state.endsAt ?: JSONObject.NULL)
            TrialCodeState.Expired -> JSONObject().put("s", "expired")
        }
        return JSONObject()
            .put("code", code.code)
            .put("created", code.createdAt)
            .put("before", code.redeemBefore)
            .put("duration", code.durationMillis)
            .put("name", code.playlistName)
            .put("source", code.sourceId)
            .put("state", state)
    }

    private fun parseGiven(json: JSONObject): GivenTrial? {
        val code = json.optString("code").takeIf { it.length == TrialCodes.DIGITS && it.all(Char::isDigit) } ?: return null
        val stateJson = json.optJSONObject("state") ?: JSONObject()
        val state = when (stateJson.optString("s")) {
            "in_use" -> TrialCodeState.InUse(stateJson.optLong("start"), stateJson.optLong("end"))
            "stopped" -> TrialCodeState.Stopped(stateJson.optLong("at"))
            "finished" -> TrialCodeState.Finished(if (stateJson.isNull("end")) null else stateJson.optLong("end"))
            "expired" -> TrialCodeState.Expired
            else -> TrialCodeState.Waiting
        }
        return GivenTrial(
            TrialCode(code, json.optLong("created"), json.optLong("before"), json.optLong("duration"), json.optString("name"), json.optLong("source")),
            state,
        )
    }

    private fun receivedJson(trial: ReceivedTrial): JSONObject = JSONObject()
        .put("source", trial.sourceId)
        .put("code", trial.code)
        .put("duration", trial.durationMillis)
        .put("start", trial.startedAt)
        .put("used", trial.usage.usedMillis)
        .put("wall", trial.usage.last.wall)
        .put("since_boot", trial.usage.last.sinceBoot)
        .put("boot", trial.usage.last.boot)
        .put("checked", trial.checkedAt)

    private fun parseReceived(json: JSONObject): ReceivedTrial? {
        val source = json.optLong("source").takeIf { it > 0 } ?: return null
        return ReceivedTrial(
            sourceId = source,
            code = json.optString("code"),
            durationMillis = json.optLong("duration"),
            startedAt = json.optLong("start"),
            usage = TrialUsage(json.optLong("used"), ClockReading(json.optLong("wall"), json.optLong("since_boot"), json.optInt("boot"))),
            checkedAt = json.optLong("checked"),
        )
    }
}
