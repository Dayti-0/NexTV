package tv.nextv.app

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Serveurs du moment des fournisseurs intégrés (King, Iron TV), comme leurs applications d'origine : NixTV demande à
 * l'adresse de recherche du fournisseur ([IntegratedProvider.hostLookup]) la liste de ses serveurs et la garde dans
 * [directory] (un fichier par fournisseur). Elle est redemandée seulement quand il le faut (demande de l'utilisateur,
 * 5/12/2026) : aucun serveur connu, playlist qui ne charge plus ([followMoved]), ou vérification discrète au plus une fois
 * par jour ([checkDue]). Le fournisseur change de serveur : ses playlists suivent seules ([IntegratedProvider.syncMirrors]).
 */
class ProviderHosts(
    private val directory: File,
    private val client: () -> OkHttpClient,
    private val providers: () -> List<IntegratedProvider> = { integratedProviders },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** Dernière réponse lue, par fournisseur (heure de l'appareil). */
    private val checkedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Fournisseurs qui ont une adresse de recherche. */
    val followed: List<IntegratedProvider> get() = providers().filter { it.hostLookup.isNotBlank() }

    /** Serveurs gardés au dernier lancement : repris tout de suite, avant toute requête. */
    fun restore() {
        for (provider in followed) {
            val lines = runCatching { file(provider).readLines() }.getOrNull() ?: continue
            val saved = lines.firstOrNull { it.startsWith(SERVERS) }?.removePrefix(SERVERS)?.let(provider::parse).orEmpty()
            val former = lines.firstOrNull { it.startsWith(FORMER) }?.removePrefix(FORMER)?.let(provider::parse).orEmpty()
            provider.adopt(saved)
            provider.formerServers = (provider.formerServers + former).distinct().filterNot { it in provider.servers }
            lines.firstOrNull { it.startsWith(CHECKED) }?.removePrefix(CHECKED)?.trim()?.toLongOrNull()?.let { checkedAt[provider.defaultName] = it }
        }
    }

    /** Vrai s'il faut attendre la réponse avant de charger : un fournisseur suivi dont aucun serveur n'est connu. */
    val mustAsk: Boolean get() = followed.any { !it.available }

    /** Vérification discrète due : aucune réponse lue depuis [CHECK_EVERY_MILLIS] (ou l'heure de l'appareil a reculé). */
    fun checkDue(): Boolean {
        val now = clock()
        return followed.any { provider -> checkedAt[provider.defaultName]?.let { now - it !in 0 until CHECK_EVERY_MILLIS } ?: true }
    }

    /**
     * Playlist [sourceId] qui ne charge plus : si c'est une playlist d'un fournisseur suivi, ses serveurs du moment sont
     * redemandés et la playlist passe sur le nouveau serveur. Rend vrai si son adresse a changé (à relire).
     */
    suspend fun followMoved(store: tv.nextv.core.repository.PlaylistStore, sourceId: Long): Boolean {
        val url = (store.getSource(sourceId)?.location as? tv.nextv.core.model.SourceLocation.Remote)?.url ?: return false
        if (followed.none { it.owns(url) }) return false
        runCatching { refresh() }
        var moved = false
        for (provider in providers()) runCatching { if (sourceId in provider.syncMirrors(store)) moved = true }
        return moved
    }

    /**
     * Demande ses serveurs du moment à chaque fournisseur suivi ; rend vrai si la liste de l'un d'eux a changé. Sans
     * réponse lisible (hors ligne, adresse changée), les serveurs connus restent.
     */
    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        var changed = false
        for (provider in followed) {
            val announced = runCatching { announcedServers(fetch(provider)) }.getOrDefault(emptyList())
            if (announced.isEmpty()) continue
            checkedAt[provider.defaultName] = clock()
            if (provider.adopt(announced)) changed = true
            save(provider)
        }
        changed
    }

    private fun fetch(provider: IntegratedProvider): String {
        val recipe = provider.signedLookup
        val request = if (recipe != null) {
            signedDnsRequest(provider.hostLookup, recipe)
        } else {
            Request.Builder().url(provider.hostLookup).build()
        }
        val quick = client().newBuilder().callTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        quick.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return ""
            val body = response.body ?: return ""
            // Petite réponse attendue (quelques adresses) : rien de plus n'est lu.
            return body.source().let { source ->
                source.request(MAX_BYTES)
                source.buffer.readUtf8(minOf(source.buffer.size, MAX_BYTES))
            }
        }
    }

    /**
     * Demande signée « getappdns » (comme l'application King) : un POST JSON signé ; la réponse porte la liste « dns »
     * des serveurs du moment, lue ensuite par [announcedServers].
     */
    private fun signedDnsRequest(url: String, recipe: IntegratedProvider.SignedLookup): Request {
        val random = (java.util.Random().nextInt(8_378_600) + 10_000).toString()
        val month = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date())
        val body = signedDnsBody(recipe, deviceId(), random, month)
        return Request.Builder().url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    /** Identifiant d'appareil stable (comme l'application d'origine), gardé dans [directory]. */
    private fun deviceId(): String {
        val file = File(directory, "deviceid")
        runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        runCatching {
            directory.mkdirs()
            file.writeText(id)
        }
        return id
    }

    private fun save(provider: IntegratedProvider) {
        runCatching {
            directory.mkdirs()
            val text = "$SERVERS${provider.servers.joinToString(" ")}\n$FORMER${provider.formerServers.joinToString(" ")}\n" +
                "$CHECKED${checkedAt[provider.defaultName] ?: 0}\n"
            val target = file(provider)
            val temporary = File(directory, "${target.name}.tmp")
            temporary.writeText(text)
            if (!temporary.renameTo(target)) {
                target.writeText(text)
                temporary.delete()
            }
        }
    }

    private fun file(provider: IntegratedProvider) = File(directory, provider.defaultName.filter { it.isLetterOrDigit() }.lowercase() + ".txt")

    companion object {
        private const val SERVERS = "serveurs: "
        private const val FORMER = "anciens: "
        private const val CHECKED = "verifie: "
        const val CHECK_EVERY_MILLIS = 24L * 60 * 60 * 1000
        private const val MAX_BYTES = 64L * 1024
        const val LOOKUP_TIMEOUT_SECONDS = 6L

        /**
         * Corps JSON signé de la demande « getappdns » (comme l'application King) : la signature `sc` est
         * `md5(identifiant * sel * aléatoire * mois)`, le même aléatoire et le même mois que dans le corps.
         */
        fun signedDnsBody(recipe: IntegratedProvider.SignedLookup, deviceId: String, random: String, month: String): String {
            val sc = md5("${recipe.apiUser}*${recipe.salt}*$random*$month")
            return org.json.JSONObject(
                linkedMapOf(
                    "a" to recipe.apiUser,
                    "s" to recipe.apiPass,
                    "r" to random,
                    "d" to month,
                    "sc" to sc,
                    "action" to "getappdns",
                    "deviceid" to deviceId,
                ),
            ).toString()
        }

        /** MD5 en hexadécimal minuscule (comme l'application d'origine). */
        fun md5(text: String): String =
            java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
