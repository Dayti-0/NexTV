package tv.nextv.app

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.PlaylistStore
import tv.nextv.core.source.Mirrors
import tv.nextv.core.source.XtreamAccount

/**
 * Fournisseur dont les serveurs (principal puis secours) sont intégrés à l'application à la fabrication (secret de la
 * CI, jamais dans le dépôt public) : un compte ne demande que l'identifiant et le mot de passe, comme l'application
 * d'origine. King et Iron TV.
 */
open class IntegratedProvider(
    /** Nom donné à la playlist quand l'utilisateur n'en écrit pas. */
    val defaultName: String,
    servers: String,
    /**
     * Adresse où l'application d'origine demande ses serveurs du moment (secret de la CI, jamais dans le dépôt public),
     * vide sans elle : NixTV la lit au lancement ([ProviderHosts]) et suit seul les changements de serveur.
     */
    hostLookup: String = "",
) {

    /** Serveurs du fournisseur, principal d'abord ; vide si l'application a été fabriquée sans eux (pas d'onglet). */
    @Volatile
    var servers: List<String> = parse(servers)
        internal set

    @Volatile
    var hostLookup: String = hostLookup.trim()
        internal set

    /**
     * Recette de la demande des serveurs du moment quand elle doit être signée (King) : un POST JSON « getappdns »
     * signé, au lieu d'un simple GET (Iron). `null` : simple GET. Clés et sel dans les secrets de la CI, jamais dans le
     * dépôt public.
     */
    @Volatile
    var signedLookup: SignedLookup? = null
        internal set

    /** Clés de la demande signée « getappdns » : identifiants d'API du panneau et sel de la signature. */
    data class SignedLookup(val apiUser: String, val apiPass: String, val salt: String) {
        /** Toutes les valeurs sont présentes : la demande signée peut être faite. */
        val ready: Boolean get() = apiUser.isNotBlank() && apiPass.isNotBlank() && salt.isNotBlank()
    }

    /**
     * Recette de la demande d'enregistrement (Atlas) quand la recherche dépend du compte : un POST Form « m=gu » signé
     * md5, qui renvoie les serveurs du compte. `null` : pas de recherche par compte. Clé, sel et numéro de version de
     * l'appli d'origine dans les secrets de la CI, jamais dans le dépôt public. À la différence de King/Iron (serveurs du
     * fournisseur, les mêmes pour tous), ces serveurs sont ceux du compte : [ProviderHosts] fournit son identifiant.
     */
    @Volatile
    var formLookup: FormLookup? = null
        internal set

    /** Clés de la demande d'enregistrement « m=gu » : clé et sel de la signature, et numéro de version de l'appli. */
    data class FormLookup(val key: String, val salt: String, val appVersion: String) {
        /** Toutes les valeurs sont présentes : la demande peut être faite. */
        val ready: Boolean get() = key.isNotBlank() && salt.isNotBlank() && appVersion.isNotBlank()
    }

    /** La recherche a besoin de l'identifiant d'un compte enregistré (Atlas), pas seulement du fournisseur. */
    val lookupNeedsAccount: Boolean get() = formLookup != null

    /**
     * Serveurs qui ne sont plus annoncés (anciens serveurs, ceux de la fabrication) : une playlist restée sur l'un d'eux
     * est toujours reconnue, et [syncMirrors] la passe sur le serveur du moment.
     */
    @Volatile
    var formerServers: List<String> = emptyList()
        internal set

    val available: Boolean get() = servers.isNotEmpty()

    fun parse(text: String): List<String> =
        text.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.mapNotNull(Mirrors::normalize).distinct()

    /** Lien de playlist sur l'un des serveurs du fournisseur, actuels ou anciens (compte Xtream de ce fournisseur). */
    fun owns(url: String): Boolean {
        val server = XtreamAccount.parse(url)?.server ?: return false
        return (servers + formerServers).any { sameServer(it, server) }
    }

    /**
     * Serveurs annoncés par le fournisseur ([announcedServers]) : ils remplacent ceux d'avant, qui passent dans
     * [formerServers]. Rend vrai si la liste a changé.
     */
    fun adopt(announced: List<String>): Boolean {
        val wanted = announced.mapNotNull(Mirrors::normalize).distinct()
        if (wanted.isEmpty() || wanted == servers) return false
        formerServers = (formerServers + servers).distinct().filterNot { old -> wanted.any { sameServer(it, old) } }
        servers = wanted
        return true
    }

    /** Lien de la playlist du compte, sur le serveur principal ; `null` sans serveur. */
    fun playlistUrl(username: String, password: String): String? =
        servers.firstOrNull()?.let { XtreamAccount(it, username, password).playlistUrl() }

    /** Serveurs de secours d'une playlist du fournisseur : tous les autres que celui de [url]. */
    fun mirrorsFor(url: String): List<String> {
        val server = XtreamAccount.parse(url)?.server
        return servers.filterNot { server != null && sameServer(it, server) }
    }

    /**
     * Playlists du fournisseur déjà enregistrées : leurs serveurs de secours suivent la liste de l'application (nouveaux serveurs
     * ajoutés après coup, serveurs retirés). Sans cela, une playlist gardait ceux du jour de son ajout. Une playlist restée sur
     * un serveur qui n'est plus annoncé passe sur le serveur principal du moment, avec le même compte.
     * Rend les numéros des playlists dont l'adresse a changé (à relire).
     */
    suspend fun syncMirrors(store: PlaylistStore): Set<Long> {
        if (!available) return emptySet()
        val moved = mutableSetOf<Long>()
        for (source in store.getSources()) {
            val current = (source.location as? SourceLocation.Remote)?.url ?: continue
            if (!owns(current)) continue
            val server = XtreamAccount.parse(current)?.server
            val stillServed = server != null && servers.any { sameServer(it, server) }
            val url = if (stillServed) current else Mirrors.rewrite(current, servers.first()) ?: current
            val wanted = mirrorsFor(url)
            if (url == current && source.mirrors == wanted) continue
            store.updateSourceDefinition(source.copy(location = SourceLocation.Remote(url), mirrors = wanted))
            if (url != current) moved += source.id
        }
        return moved
    }

    private fun sameServer(a: String, b: String): Boolean {
        val x = a.toHttpUrlOrNull() ?: return false
        val y = b.toHttpUrlOrNull() ?: return false
        return x.host.equals(y.host, ignoreCase = true) && x.port == y.port
    }
}

/** Fournisseur King. */
object King : IntegratedProvider("King 365", BuildConfig.KING_SERVERS, BuildConfig.KING_HOST_LOOKUP) {
    const val DEFAULT_NAME = "King 365"

    init {
        // Serveurs du moment demandés comme l'application d'origine : POST « getappdns » signé (sel et clés d'API dans
        // les secrets de la CI `NEXTV_KING_LOOKUP_USER`, `NEXTV_KING_LOOKUP_PASS`, `NEXTV_KING_LOOKUP_SALT`, jamais dans
        // le dépôt public). Sans ces secrets, King garde ses serveurs intégrés (pas de recherche en direct).
        signedLookup = SignedLookup(BuildConfig.KING_LOOKUP_USER, BuildConfig.KING_LOOKUP_PASS, BuildConfig.KING_LOOKUP_SALT)
            .takeIf { it.ready }
    }

    /** Lien de playlist sur l'un des serveurs King. */
    fun isKing(url: String): Boolean = owns(url)
}

/** Fournisseur Iron TV (serveurs : secret `NEXTV_IRON_SERVERS` de la CI ; serveurs du moment : `NEXTV_IRON_HOST_LOOKUP`). */
object Iron : IntegratedProvider("Iron TV", BuildConfig.IRON_SERVERS, BuildConfig.IRON_HOST_LOOKUP)

/**
 * Fournisseur Atlas Pro (serveurs : secret `NEXTV_ATLAS_SERVERS` de la CI ; serveurs du moment : `NEXTV_ATLAS_HOST_LOOKUP`).
 * Atlas se branche aussi par un code d'activation, converti en identifiant et mot de passe par le panneau du fournisseur
 * ([AtlasActivation]) : adresse et clés dans les secrets `NEXTV_ATLAS_ACTIVATION`, `NEXTV_ATLAS_API_USER`,
 * `NEXTV_ATLAS_API_PASS` (jamais dans le dépôt public).
 */
object Atlas : IntegratedProvider("Atlas Pro", BuildConfig.ATLAS_SERVERS, BuildConfig.ATLAS_HOST_LOOKUP) {
    /** Adresse du panneau d'activation (base, sans chemin) ; vide : l'onglet ne propose que l'identifiant et le mot de passe. */
    @Volatile
    var activationUrl: String = BuildConfig.ATLAS_ACTIVATION_URL.trim()
        internal set

    @Volatile
    var apiUser: String = BuildConfig.ATLAS_API_USER
        internal set

    @Volatile
    var apiPass: String = BuildConfig.ATLAS_API_PASS
        internal set

    /** Vrai si cette version sait convertir un code en identifiants (adresse et clés du panneau connues). */
    val canActivate: Boolean get() = activationUrl.isNotBlank() && apiUser.isNotBlank() && apiPass.isNotBlank()

    init {
        // Serveurs du moment demandés comme l'appli d'origine : POST Form « m=gu » signé, qui renvoie les serveurs du
        // compte enregistré (clé, sel et numéro de version dans les secrets de la CI `NEXTV_ATLAS_LOOKUP_KEY`,
        // `NEXTV_ATLAS_LOOKUP_SALT`, `NEXTV_ATLAS_LOOKUP_VERSION`). Sans ces secrets (ou sans `ATLAS_HOST_LOOKUP`), Atlas
        // garde ses serveurs intégrés.
        formLookup = FormLookup(BuildConfig.ATLAS_LOOKUP_KEY, BuildConfig.ATLAS_LOOKUP_SALT, BuildConfig.ATLAS_LOOKUP_VERSION)
            .takeIf { it.ready }
    }
}

/** Fournisseurs intégrés, dans l'ordre des onglets. */
val integratedProviders: List<IntegratedProvider> get() = listOf(King, Iron, Atlas)

/** Fournisseur intégré dont [url] est une playlist, `null` sinon. */
fun integratedProviderOf(url: String): IntegratedProvider? = integratedProviders.firstOrNull { it.available && it.owns(url) }

/**
 * Serveurs annoncés par la réponse de l'adresse de recherche d'un fournisseur : toutes les adresses de serveur
 * (« http://nom:port », sans chemin) qu'elle contient, dans l'ordre (le principal d'abord). Celles qui ont un chemin
 * (page d'activation par code…) ne sont pas des serveurs de playlist.
 */
fun announcedServers(response: String): List<String> =
    Regex("""https?://[^\s"'<>,]+""").findAll(response.replace("\\/", "/"))
        .map { it.value }
        .filter { text -> text.toHttpUrlOrNull()?.let { it.encodedPath == "/" && it.query == null } == true }
        .mapNotNull(Mirrors::normalize)
        .distinct()
        .toList()
