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
            val announced = runCatching { lookup(provider) }.getOrDefault(emptyList())
            if (announced.isEmpty()) continue
            checkedAt[provider.defaultName] = clock()
            if (provider.adopt(announced)) changed = true
            save(provider)
        }
        changed
    }

    /** Serveurs du moment d'un fournisseur suivi : demande d'enregistrement par compte (Atlas), signée (King) ou simple (Iron). */
    private suspend fun lookup(provider: IntegratedProvider): List<String> {
        val form = provider.formLookup
        if (form != null) {
            val username = accountUsername(provider)?.takeIf { it.isNotBlank() } ?: return emptyList()
            val random = (java.util.Random().nextInt(8_378_600) + 10_000).toString()
            return atlasServers(fetchBody(atlasRequest(provider.hostLookup, form, username, random)), form.salt, random)
        }
        val recipe = provider.signedLookup
        val request = if (recipe != null) signedDnsRequest(provider.hostLookup, recipe) else Request.Builder().url(provider.hostLookup).build()
        return announcedServers(fetchBody(request))
    }

    private fun fetchBody(request: Request): String {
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
