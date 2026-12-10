package tv.nextv.core.error

/**
 * Erreur typée rencontrée lors de la validation, du téléchargement ou de l'analyse d'une source.
 *
 * Les erreurs sont persistées sous la forme ([code], [detail]) via [encode] / [decode] ;
 * le détail ne contient jamais d'URL complète ni d'identifiant.
 */
sealed class SourceError(val code: String) {

    open val detail: String? get() = null

    // --- Saisie / configuration -------------------------------------------------------------

    data class InvalidUrl(val reason: InvalidUrlReason) : SourceError("invalid_url") {
        override val detail get() = reason.name
    }

    data class UnsupportedScheme(val scheme: String) : SourceError("unsupported_scheme") {
        override val detail get() = scheme
    }

    data class UnsupportedSourceType(val type: String) : SourceError("unsupported_source_type") {
        override val detail get() = type
    }

    // --- Réseau ----------------------------------------------------------------------------

    data object Timeout : SourceError("timeout")

    data class UnknownHost(val host: String?) : SourceError("unknown_host") {
        override val detail get() = host
    }

    data object ConnectionFailed : SourceError("connection_failed")

    data object TlsFailure : SourceError("tls_failure")

    data object TooManyRedirects : SourceError("too_many_redirects")

    /** Redirection vers un schéma qui n'est pas suivi (ex. `rtsp://`, `ftp://`). */
    data class UnsupportedRedirect(val status: Int) : SourceError("unsupported_redirect") {
        override val detail get() = status.toString()
    }

    data object CleartextNotPermitted : SourceError("cleartext_not_permitted")

    data class HttpStatus(val status: Int) : SourceError("http_status") {
        override val detail get() = status.toString()
    }

    /** Le serveur exige une authentification et aucun identifiant n'est configuré. */
    data object AuthenticationRequired : SourceError("auth_required")

    /** Les identifiants ont été envoyés mais refusés. */
    data object AuthenticationFailed : SourceError("auth_failed")

    /** Le serveur ne propose qu'un schéma d'authentification non pris en charge (Digest, NTLM…). */
    data class UnsupportedAuthScheme(val scheme: String) : SourceError("auth_scheme_unsupported") {
        override val detail get() = scheme
    }

    data object ProxyUnreachable : SourceError("proxy_unreachable")

    data object ProxyAuthRequired : SourceError("proxy_auth_required")

    data class ProxyFailure(val status: Int?) : SourceError("proxy_failure") {
        override val detail get() = status?.toString()
    }

    /**
     * Erreur d'entrée/sortie réseau non classée. [type] est le nom de la classe d'exception ; [cut], qui a coupé la
     * connexion d'après le message du système (pas enregistré : seulement pour l'écran qui montre l'erreur).
     */
    data class Network(val type: String?, val cut: Cut? = null) : SourceError("network") {
        override val detail get() = type
    }

    /** Coupure d'une connexion établie. */
    enum class Cut {
        /** Coupée de l'autre côté : serveur, box internet ou fournisseur d'accès (« Connection reset », « Broken pipe »). */
        RESET,

        /**
         * Coupée par l'appareil lui-même (« Software caused connection abort ») : écran éteint ou appli mise en veille
         * sur un téléphone, changement de réseau. Code d'essai ouvert sur le téléphone d'un ami, 10/12/2026.
         */
        ABORTED,

        /** Le serveur a fermé la connexion avant la fin (« unexpected end of stream »). */
        CLOSED,
    }

    // --- Fichiers locaux -------------------------------------------------------------------

    data object FileNotFound : SourceError("file_not_found")

    /** L'autorisation d'accès au document a été perdue (fichier déplacé, permission révoquée…). */
    data object PermissionDenied : SourceError("permission_denied")

    // --- Contenu ---------------------------------------------------------------------------

    data object EmptyContent : SourceError("empty_content")

    /** Le serveur a renvoyé une page HTML (portail captif, abonnement expiré, page d'erreur…). */
    data object HtmlInsteadOfContent : SourceError("html_content")

    /** Le contenu n'est pas une playlist M3U exploitable. */
    data object NotAPlaylist : SourceError("not_a_playlist")

    /** La playlist est lisible mais ne contient aucune entrée. */
    data object NoChannels : SourceError("no_channels")

    /** Le contenu n'est pas un guide XMLTV valide. */
    data object InvalidXmltv : SourceError("invalid_xmltv")

    data class TooLarge(val limitBytes: Long) : SourceError("too_large") {
        override val detail get() = limitBytes.toString()
    }

    /**
     * Playlist reçue avec beaucoup moins d'entrées que la précédente ([received] au lieu de [expected]) :
     * sans doute une réponse coupée en route. Elle n'est pas enregistrée du premier coup.
     */
    data class Incomplete(val received: Int, val expected: Int) : SourceError("incomplete") {
        override val detail get() = "$received/$expected"
    }

    // --- Appareil ---------------------------------------------------------------------------

    /**
     * Enregistrement impossible sur l'appareil (stockage plein, base illisible…). [type] est le nom de la
     * classe d'exception. Les données déjà enregistrées sont conservées.
     */
    data class Storage(val type: String?) : SourceError("storage") {
        override val detail get() = type
    }

    /** Contenu trop gros pour la mémoire de l'appareil. */
    data object OutOfMemory : SourceError("out_of_memory")

    data class Unknown(val type: String?) : SourceError("unknown") {
        override val detail get() = type
    }

    fun encode(): Pair<String, String?> = code to detail

    companion object {
        fun decode(code: String, detail: String?): SourceError = when (code) {
            "invalid_url" -> InvalidUrl(
                InvalidUrlReason.entries.firstOrNull { it.name == detail } ?: InvalidUrlReason.MALFORMED,
            )
            "unsupported_scheme" -> UnsupportedScheme(detail.orEmpty())
            "unsupported_source_type" -> UnsupportedSourceType(detail.orEmpty())
            "timeout" -> Timeout
            "unknown_host" -> UnknownHost(detail)
            "connection_failed" -> ConnectionFailed
            "tls_failure" -> TlsFailure
            "too_many_redirects" -> TooManyRedirects
            "unsupported_redirect" -> UnsupportedRedirect(detail?.toIntOrNull() ?: 0)
            "cleartext_not_permitted" -> CleartextNotPermitted
            "http_status" -> HttpStatus(detail?.toIntOrNull() ?: 0)
            "auth_required" -> AuthenticationRequired
            "auth_failed" -> AuthenticationFailed
            "auth_scheme_unsupported" -> UnsupportedAuthScheme(detail.orEmpty())
            "proxy_unreachable" -> ProxyUnreachable
            "proxy_auth_required" -> ProxyAuthRequired
            "proxy_failure" -> ProxyFailure(detail?.toIntOrNull())
            "network" -> Network(detail)
            "file_not_found" -> FileNotFound
            "permission_denied" -> PermissionDenied
            "empty_content" -> EmptyContent
            "html_content" -> HtmlInsteadOfContent
            "not_a_playlist" -> NotAPlaylist
            "no_channels" -> NoChannels
            "invalid_xmltv" -> InvalidXmltv
            "too_large" -> TooLarge(detail?.toLongOrNull() ?: 0)
            "incomplete" -> Incomplete(
                detail?.substringBefore('/')?.toIntOrNull() ?: 0,
                detail?.substringAfter('/', "")?.toIntOrNull() ?: 0,
            )
            "storage" -> Storage(detail)
            "out_of_memory" -> OutOfMemory
            else -> Unknown(detail)
        }

        /**
         * Erreur pour une exception inattendue : [Storage] si elle vient de l'enregistrement sur l'appareil
         * (base SQLite, fichier), sinon [Unknown].
         */
        fun of(e: Throwable): SourceError {
            if (e is SourceException) return e.error
            if (e is OutOfMemoryError) return OutOfMemory
            var cause: Throwable? = e
            while (cause != null) {
                if (cause is java.io.IOException || cause.javaClass.name.contains("sqlite", ignoreCase = true)) {
                    return Storage(cause.javaClass.simpleName)
                }
                cause = cause.cause?.takeIf { it !== cause }
            }
            return Unknown(e.javaClass.simpleName)
        }
    }
}

enum class InvalidUrlReason {
    EMPTY,
    MISSING_SCHEME,
    MISSING_HOST,
    MALFORMED,
    INVALID_CHARACTERS,
}

/** Exception porteuse d'une [SourceError]. Son message ne contient aucune donnée sensible. */
class SourceException(
    val error: SourceError,
    cause: Throwable? = null,
) : Exception("Source error: ${error.code}${error.detail?.let { " ($it)" }.orEmpty()}", cause)
