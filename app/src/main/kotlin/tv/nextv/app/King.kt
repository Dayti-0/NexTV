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
) {

    /** Serveurs du fournisseur, principal d'abord ; vide si l'application a été fabriquée sans eux (pas d'onglet). */
    @Volatile
    var servers: List<String> = parse(servers)
        internal set

    val available: Boolean get() = servers.isNotEmpty()

    fun parse(text: String): List<String> =
        text.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.mapNotNull(Mirrors::normalize).distinct()

    /** Lien de playlist sur l'un des serveurs du fournisseur (compte Xtream de ce fournisseur). */
    fun owns(url: String): Boolean {
        val server = XtreamAccount.parse(url)?.server ?: return false
        return servers.any { sameServer(it, server) }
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
     * ajoutés après coup, serveurs retirés). Sans cela, une playlist gardait ceux du jour de son ajout.
     * Rend le nombre de playlists mises à jour.
     */
    suspend fun syncMirrors(store: PlaylistStore): Int {
        if (!available) return 0
        var updated = 0
        for (source in store.getSources()) {
            val url = (source.location as? SourceLocation.Remote)?.url ?: continue
            if (!owns(url)) continue
            val wanted = mirrorsFor(url)
            if (source.mirrors == wanted) continue
            store.updateSourceDefinition(source.copy(mirrors = wanted))
            updated++
        }
        return updated
    }

    private fun sameServer(a: String, b: String): Boolean {
        val x = a.toHttpUrlOrNull() ?: return false
        val y = b.toHttpUrlOrNull() ?: return false
        return x.host.equals(y.host, ignoreCase = true) && x.port == y.port
    }
}

/** Fournisseur King. */
object King : IntegratedProvider("King 365", BuildConfig.KING_SERVERS) {
    const val DEFAULT_NAME = "King 365"

    /** Lien de playlist sur l'un des serveurs King. */
    fun isKing(url: String): Boolean = owns(url)
}

/** Fournisseur Iron TV (serveurs : secret `NEXTV_IRON_SERVERS` de la CI). */
object Iron : IntegratedProvider("Iron TV", BuildConfig.IRON_SERVERS)

/** Fournisseurs intégrés, dans l'ordre des onglets. */
val integratedProviders: List<IntegratedProvider> get() = listOf(King, Iron)

/** Fournisseur intégré dont [url] est une playlist, `null` sinon. */
fun integratedProviderOf(url: String): IntegratedProvider? = integratedProviders.firstOrNull { it.available && it.owns(url) }
