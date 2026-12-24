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
    /**
     * Identifiant du compte enregistré d'un fournisseur dont la recherche en dépend (Atlas) : sa playlist enregistrée,
     * s'il y en a une. `null` : rien à demander pour ce fournisseur (aucun compte), la recherche est sautée.
     */
    private val accountUsername: suspend (IntegratedProvider) -> String? = { null },
    /** Nom de l'appareil envoyé dans la demande d'Atlas (comme l'appli d'origine) ; par défaut celui de l'appareil. */
    private val deviceName: () -> String = ::defaultDeviceName,
    /** Version d'Android envoyée dans la demande d'Atlas ; par défaut celle de l'appareil. */
    private val androidName: () -> String = { android.os.Build.VERSION.RELEASE ?: "" },
) {

    /** Dernière réponse lue, par fournisseur (heure de l'appareil). */
    private val checkedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Détail de la dernière recherche, par fournisseur : affiché dans la carte « Recherche du serveur » des Réglages. */
    private val lastResults = java.util.concurrent.ConcurrentHashMap<String, LookupResult>()

    /** Ce que la dernière recherche a donné pour [provider] (`null` : pas cherché depuis le lancement). */
    fun lastResult(provider: IntegratedProvider): LookupResult? = lastResults[provider.defaultName]

    /** Ce que la recherche des serveurs d'un fournisseur a donné (pour l'affichage des Réglages, jamais une décision). */
    data class LookupResult(
        val providerName: String,
        val atMillis: Long,
        /** La recherche a besoin d'un compte enregistré (Atlas) : [accountFound] n'a de sens que dans ce cas. */
        val accountNeeded: Boolean,
        val accountFound: Boolean,
        /** Code HTTP de la réponse, `null` si l'adresse de recherche n'a pas répondu (hors ligne, injoignable). */
        val httpStatus: Int?,
        /** Serveurs trouvés par cette recherche (vide = aucun). */
        val servers: List<String>,
        val outcome: Outcome,
    ) {
        enum class Outcome {
            /** Serveur(s) trouvé(s). */
            OK,

            /** Atlas : aucune playlist de ce fournisseur, donc pas de compte à chercher. */
            NO_ACCOUNT,

            /** L'adresse de recherche n'a pas répondu (hors ligne, injoignable). */
            NO_RESPONSE,

            /** Réponse en erreur (code HTTP hors 2xx). */
            HTTP_ERROR,

            /** Réponse correcte mais sans serveur pour ce compte. */
            EMPTY,

            /** Impossible de joindre l'adresse de recherche (erreur réseau). */
            NETWORK_ERROR,
        }
    }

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
     * redemandés et la playlist passe sur le nouveau serveur. Playlists réunies : pareil pour chacune des siennes qui ne charge
     * plus. Rend vrai si l'adresse de l'une a changé (à relire).
     */
    suspend fun followMoved(store: tv.nextv.core.repository.PlaylistStore, sourceId: Long): Boolean {
        val source = store.getSource(sourceId) ?: return false
        val playlists = if (!source.isCombined) listOf(source) else source.members.mapNotNull { store.getSource(it) }
            .filter { playlist -> playlist.status.error?.let(tv.nextv.core.source.Mirrors::isServerProblem) == true }
        val moving = playlists.filter { playlist ->
            (playlist.location as? tv.nextv.core.model.SourceLocation.Remote)?.url?.let { url -> followed.any { it.owns(url) } } == true
        }
        if (moving.isEmpty()) return false
        runCatching { refresh() }
        var moved = false
        for (provider in providers()) runCatching { val changed = provider.syncMirrors(store); if (moving.any { it.id in changed }) moved = true }
        return moved
    }

    /**
     * Demande ses serveurs du moment à chaque fournisseur suivi ; rend vrai si la liste de l'un d'eux a changé. Sans
     * réponse lisible (hors ligne, adresse changée), les serveurs connus restent.
     */
    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        var changed = false
        for (provider in followed) {
            val result = runCatching { lookupResult(provider) }.getOrElse { networkError(provider) }
            lastResults[provider.defaultName] = result
            val announced = result.servers
            if (announced.isEmpty()) continue
            checkedAt[provider.defaultName] = clock()
            if (provider.adopt(announced)) changed = true
            save(provider)
        }
        changed
    }

    /**
     * Serveurs du moment d'un fournisseur suivi, avec le détail de la recherche (compte, code HTTP, serveurs) : demande
     * d'enregistrement par compte (Atlas), signée (King) ou simple (Iron).
     */
    private suspend fun lookupResult(provider: IntegratedProvider): LookupResult {
        val now = clock()
        val form = provider.formLookup
        if (form != null) {
            val username = accountUsername(provider)?.takeIf { it.isNotBlank() }
                ?: return LookupResult(provider.defaultName, now, accountNeeded = true, accountFound = false, httpStatus = null, servers = emptyList(), outcome = LookupResult.Outcome.NO_ACCOUNT)
            val random = (java.util.Random().nextInt(8_378_600) + 10_000).toString()
            val (body, http) = fetchBodyWithStatus(atlasRequest(provider.hostLookup, form, username, random))
            val servers = if (http != null && http in 200..299) atlasServers(body, form.salt, random) else emptyList()
            return LookupResult(provider.defaultName, now, accountNeeded = true, accountFound = true, httpStatus = http, servers = servers, outcome = outcomeOf(http, servers))
        }
        val recipe = provider.signedLookup
        val request = if (recipe != null) signedDnsRequest(provider.hostLookup, recipe) else Request.Builder().url(provider.hostLookup).build()
        val (body, http) = fetchBodyWithStatus(request)
        val servers = if (http != null && http in 200..299) announcedServers(body) else emptyList()
        return LookupResult(provider.defaultName, now, accountNeeded = false, accountFound = false, httpStatus = http, servers = servers, outcome = outcomeOf(http, servers))
    }

    private fun outcomeOf(http: Int?, servers: List<String>): LookupResult.Outcome = when {
        http == null -> LookupResult.Outcome.NO_RESPONSE
        http < 200 || http >= 300 -> LookupResult.Outcome.HTTP_ERROR
        servers.isEmpty() -> LookupResult.Outcome.EMPTY
        else -> LookupResult.Outcome.OK
    }

    private fun networkError(provider: IntegratedProvider): LookupResult {
        val needsAccount = provider.formLookup != null
        return LookupResult(
            provider.defaultName, clock(), accountNeeded = needsAccount, accountFound = needsAccount,
            httpStatus = null, servers = emptyList(), outcome = LookupResult.Outcome.NETWORK_ERROR,
        )
    }

    /** Corps de la réponse et code HTTP (`null` : l'adresse n'a pas répondu — l'appel a levé une exception avant). */
    private fun fetchBodyWithStatus(request: Request): Pair<String, Int?> {
        val quick = client().newBuilder().callTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        quick.newCall(request).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) return "" to code
            val body = response.body ?: return "" to code
            // Petite réponse attendue (quelques adresses) : rien de plus n'est lu.
            val text = body.source().let { source ->
                source.request(MAX_BYTES)
                source.buffer.readUtf8(minOf(source.buffer.size, MAX_BYTES))
            }
            return text to code
        }
    }

    /**
     * Demande d'enregistrement d'Atlas (comme l'appli d'origine) : POST Form « m=gu », signé
     * `md5(clé*sel-identifiant-aléatoire-version-unknown-appareil-android)`, avec le même aléatoire dans le corps.
     */
    private fun atlasRequest(url: String, form: IntegratedProvider.FormLookup, username: String, random: String): Request {
        val device = deviceName()
        val android = androidName()
        val sc = md5("${form.key}*${form.salt}-$username-$random-${form.appVersion}-unknown-$device-$android")
        val body = okhttp3.FormBody.Builder()
            .add("m", "gu").add("k", form.key).add("sc", sc)
            .add("u", username).add("pw", "no_password").add("r", random)
            .add("av", form.appVersion).add("dt", "unknown").add("d", device).add("do", android)
            .build()
        return Request.Builder().url(url).header("User-Agent", "IPTV Smarters Pro").post(body).build()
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

        /**
         * Serveurs de la réponse d'enregistrement d'Atlas (JSON) : `status` doit valoir « true », `su` donne les serveurs
         * du compte séparés par des virgules (le 1er = principal), et `sc` les signe (`md5(su*sel*aléatoire)`, vérifié
         * comme l'appli d'origine). Vérification ou champ manquant : liste vide (serveurs intégrés gardés).
         */
        fun atlasServers(response: String, salt: String, random: String): List<String> {
            val json = runCatching { org.json.JSONObject(response) }.getOrNull() ?: return emptyList()
            if (!json.optString("status").equals("true", ignoreCase = true)) return emptyList()
            val su = json.optString("su").trim()
            if (su.isEmpty()) return emptyList()
            val sc = json.optString("sc")
            if (sc.isNotBlank() && !sc.equals(md5("$su*$salt*$random"), ignoreCase = true)) return emptyList()
            return su.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .mapNotNull { tv.nextv.core.source.Mirrors.normalize(it) }
                .distinct()
        }

        /** Nom de l'appareil comme l'appli d'origine : fabricant puis modèle, première lettre de chaque mot en majuscule. */
        fun defaultDeviceName(): String {
            val maker = android.os.Build.MANUFACTURER.orEmpty()
            val model = android.os.Build.MODEL.orEmpty()
            val name = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
            return name.split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }.trim().ifBlank { "Android" }
        }
    }
}
