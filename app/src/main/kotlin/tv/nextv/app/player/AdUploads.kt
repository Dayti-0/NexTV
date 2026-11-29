package tv.nextv.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Envoi des enregistrements d'analyse des pubs sur filebin.net (réglage) : chaque enregistrement terminé part tout seul
 * sur la page de l'appareil (`https://filebin.net/<bin>`), où Claude va le chercher — plus rien à récupérer à la main.
 * Une fois filebin d'accord sur la taille reçue, l'enregistrement est supprimé de l'appareil (place libérée) ; sans
 * cette confirmation, il est seulement marqué envoyé (« .envoye » dans son dossier) et gardé. Un envoi raté (réseau
 * coupé) est refait au suivant, à l'ouverture des réglages ou au prochain lancement. Les fichiers restent une semaine
 * sur filebin, et une page sans envoi pendant une semaine est fermée (réponse 405) : on passe alors à la page suivante
 * (`<bin>-1`, `<bin>-2`…, [nextBin]), que Claude sait aller chercher. Sans cela, la Fire TV n'envoyait plus rien depuis
 * le 24/11/2026 et gardait ses enregistrements.
 *
 * @param bin page de l'appareil, `null` quand l'envoi est coupé.
 * @param moveTo appelé avec la page suivante quand filebin a fermé la page en usage (à garder dans les réglages).
 * @param base adresse du service (changée pour les tests).
 */
class AdUploads(
    private val recordings: AdRecordings,
    client: OkHttpClient,
    private val scope: CoroutineScope,
    private val bin: () -> String?,
    private val moveTo: (String) -> Unit = {},
    private val base: String = "https://filebin.net",
) {
    /** État des envois, pour les réglages. */
    data class Status(val sent: Int = 0, val pending: Int = 0, val sending: String? = null, val failed: Boolean = false)

    private val client = client.newBuilder()
        .writeTimeout(2, TimeUnit.MINUTES)
        .readTimeout(2, TimeUnit.MINUTES)
        .callTimeout(30, TimeUnit.MINUTES)
        .build()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.IO.limitedParallelism(1)

    /** Enregistrements envoyés puis supprimés de l'appareil depuis le lancement. */
    @Volatile
    private var removed = 0

    private val mutableStatus = MutableStateFlow(Status())
    val status: StateFlow<Status> = mutableStatus.asStateFlow()

    /** Envoie les enregistrements pas encore envoyés (l'un après l'autre, en arrière-plan). */
    fun sendPending() {
        scope.launch(worker) { sendAll() }
    }

    /** Pour les tests : envoie tout de suite, sur le fil appelant. */
    internal fun sendAll() {
        var page = bin() ?: return
        var folders = recordings.folders()
        var failed = false
        for (folder in folders.filter { !File(it, SENT).exists() }) {
            update(folders, sending = folder.name, failed = failed)
            var sent = send(page, folder)
            if (sent == Sent.CLOSED) {
                // Page fermée par filebin : la suivante, gardée pour les envois d'après.
                page = nextBin(page)
                moveTo(page)
                sent = send(page, folder)
            }
            failed = sent != Sent.OK || failed
            folders = recordings.folders()
        }
        update(folders, sending = null, failed = failed)
        recordings.refresh()
    }

    private fun update(folders: List<File>, sending: String?, failed: Boolean) {
        val kept = folders.count { File(it, SENT).exists() }
        mutableStatus.value = Status(sent = removed + kept, pending = folders.size - kept, sending = sending, failed = failed)
    }

    private enum class Sent { OK, FAILED, CLOSED }

    private fun send(page: String, folder: File): Sent = try {
        val zip = StoredZip(folder)
        val body = object : RequestBody() {
            override fun contentType() = "application/zip".toMediaType()
            override fun contentLength() = zip.length
            override fun writeTo(sink: BufferedSink) = zip.writeTo(sink.outputStream())
        }
        val request = Request.Builder().url("$base/$page/${folder.name}.zip").post(body).build()
        client.newCall(request).execute().use { response ->
            if (response.code == HTTP_CLOSED) return@use Sent.CLOSED
            if (!response.isSuccessful) return@use Sent.FAILED
            when (receivedBytes(response.body.string())) {
                // Bien reçu en entier : plus besoin de le garder sur l'appareil.
                zip.length -> {
                    folder.deleteRecursively()
                    removed++
                    Sent.OK
                }
                // Pas de confirmation de la taille : gardé, mais pas renvoyé.
                null -> {
                    File(folder, SENT).writeText(System.currentTimeMillis().toString())
                    Sent.OK
                }
                // Taille différente : envoi incomplet, refait plus tard.
                else -> Sent.FAILED
            }
        }
    } catch (e: IOException) {
        Sent.FAILED
    }

    companion object {
        /** Taille du fichier reçu d'après la réponse de filebin (`"file": { … "bytes": N … }`), `null` si absente. */
        internal fun receivedBytes(answer: String): Long? =
            Regex("\"file\"\\s*:\\s*\\{[^}]*?\"bytes\"\\s*:\\s*(\\d+)").find(answer)?.groupValues?.get(1)?.toLongOrNull()

        /** Marque d'un enregistrement envoyé (fichier caché : pas dans les zips). */
        const val SENT = ".envoye"

        /** Page filebin propre à l'appareil : « nixtv- » et 12 lettres ou chiffres tirés au hasard. */
        fun newBin(): String = "nixtv-" + (1..12).map { "abcdefghijkmnpqrstuvwxyz23456789"[Random.nextInt(32)] }.joinToString("")

        /** Page qui suit [page] quand filebin l'a fermée : `nixtv-abc…` → `nixtv-abc…-1` → `nixtv-abc…-2`… */
        fun nextBin(page: String): String {
            val match = NUMBERED.matchEntire(page) ?: return "$page-1"
            return match.groupValues[1] + "-" + (match.groupValues[2].toInt() + 1)
        }

        /** Page déjà numérotée (le tirage au hasard a 12 signes : un « -2 » à la fin n'en fait pas partie). */
        private val NUMBERED = Regex("(nixtv-[a-z0-9]{12})-(\\d+)")

        /** Réponse de filebin pour une page fermée (supprimée, ou une semaine sans envoi). */
        private const val HTTP_CLOSED = 405
    }
}
