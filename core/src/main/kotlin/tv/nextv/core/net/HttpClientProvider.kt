package tv.nextv.core.net

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.dnsoverhttps.DnsOverHttps
import kotlinx.coroutines.suspendCancellableCoroutine
import tv.nextv.core.log.Logger
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fournit un [OkHttpClient] configuré par type de requête : délais, redirections, proxy
 * (selon [ProxySettings.scopes]), résolution des noms ([NetworkSettings.dns]) et
 * authentification par origine.
 *
 * Tous les clients partagent le pool de connexions et le dispatcher de [baseClient].
 * Les clients sont recréés quand les réglages changent ([update]).
 */
class HttpClientProvider(
    private val baseClient: OkHttpClient = OkHttpClient(),
    private val logger: Logger = Logger.None,
    proxySettings: ProxySettings = ProxySettings(),
    networkSettings: NetworkSettings = NetworkSettings(),
    /** DNS de secours retenus par serveur ([rescueDns]) : gardés quand les clients sont recréés. */
    val dnsPins: DnsPins = DnsPins(),
) {

    @Volatile
    var proxySettings: ProxySettings = proxySettings
        private set

    @Volatile
    var networkSettings: NetworkSettings = networkSettings
        private set

    private val clients = ConcurrentHashMap<RequestPurpose, OkHttpClient>()

    @Volatile
    private var resolver: FallbackDns? = null

    /** Résolveur de chaque DNS (DNS sur HTTPS, ou celui de l'appareil) ; remplacé par les essais ([useResolvers]). */
    @Volatile
    private var resolverOf: (DnsProvider, Boolean) -> Dns = ::single

    fun update(proxySettings: ProxySettings = this.proxySettings, networkSettings: NetworkSettings = this.networkSettings) {
        this.proxySettings = proxySettings
        this.networkSettings = networkSettings
        resolver = null
        clients.clear()
    }

    /** Vrai si les requêtes de ce type passent par le proxy configuré. */
    fun usesProxy(purpose: RequestPurpose): Boolean = proxySettings.appliesTo(purpose)

    fun client(purpose: RequestPurpose): OkHttpClient = clients.getOrPut(purpose) { build(purpose) }

    private fun build(purpose: RequestPurpose): OkHttpClient {
        val network = networkSettings
        val proxy = proxySettings
        val readTimeout = when (purpose) {
            RequestPurpose.STREAM -> network.streamReadTimeoutMillis
            RequestPurpose.PLAYLIST, RequestPurpose.EPG -> network.listReadTimeoutMillis
            else -> network.readTimeoutMillis
        }
        val builder = baseClient.newBuilder()
            .connectTimeout(network.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeout, TimeUnit.MILLISECONDS)
            .writeTimeout(network.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            // Les redirections sont suivies manuellement pour en limiter le nombre.
            .followRedirects(false)
            .followSslRedirects(false)
            .authenticator(ScopedCredentialsAuthenticator())
            .addInterceptor(RedirectInterceptor(network.maxRedirects))
            .dns(resolver())
        // Logos et images : l'agent de l'appli quand la requête n'en donne pas (Wikimedia, qui sert les logos des radios,
        // refuse celui d'OkHttp par défaut).
        if (purpose == RequestPurpose.IMAGE) {
            val agent = network.defaultUserAgent
            builder.addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(if (request.header("User-Agent") == null) request.newBuilder().header("User-Agent", agent).build() else request)
            }
        }

        if (proxy.appliesTo(purpose)) {
            builder.proxySelector(ConfiguredProxySelector.from(proxy))
            val credentials = proxy.credentials
            if (credentials != null && proxy.type == ProxyType.HTTP) {
                builder.proxyAuthenticator(BasicProxyAuthenticator(credentials))
            }
            logger.debug(TAG, "Proxy ${proxy.type} actif pour $purpose")
        } else {
            builder.proxy(Proxy.NO_PROXY)
        }
        return builder.build()
    }

    /** Résolveur partagé par tous les clients, recréé quand le réglage change. */
    private fun resolver(): FallbackDns = resolver ?: buildResolver(networkSettings.dns).also { resolver = it }

    private fun buildResolver(provider: DnsProvider): FallbackDns {
        val main = provider.withFallbacks()
        return FallbackDns(
            resolvers = main.mapIndexed { index, it -> it to resolverOf(it, index > 0) },
            logger = logger,
            spares = DnsProvider.entries.filter { it !in main }.map { it to resolverOf(it, true) },
            pins = dnsPins,
        )
    }

    /**
     * DNS de secours : rien ne se lit sur [host] (connexion impossible, refus, page au lieu du flux) alors qu'il a été
     * trouvé. Si un autre DNS le donne à une autre adresse, il est retenu pour ce serveur ([FallbackDns.rescue]) et les
     * connexions gardées ouvertes sont fermées : la suivante part vers la nouvelle adresse. Rien quand les requêtes de
     * ce type passent par un proxy (c'est lui qui trouve les serveurs), pour une adresse IP ou un serveur du réseau local.
     * Bloquant (requêtes DNS) : hors du fil principal.
     *
     * @return le DNS retenu ; `null` si le DNS n'y est pour rien (ou déjà vérifié il y a peu).
     */
    fun rescueDns(host: String, purpose: RequestPurpose = RequestPurpose.STREAM): DnsProvider? {
        if (!mayRescueDns(host, purpose)) return null
        val provider = resolver().rescue(host) ?: return null
        baseClient.connectionPool.evictAll()
        return provider
    }

    /** Le DNS de secours peut aider pour [host] : un nom de serveur public, trouvé par l'appli (sans proxy). */
    fun mayRescueDns(host: String, purpose: RequestPurpose = RequestPurpose.STREAM): Boolean =
        !usesProxy(purpose) && !isIpAddress(host) && !LocalAddresses.isLocal(host)

    /** Pour les essais : résolveur de chaque DNS (serveurs locaux sous un nom). Les clients sont recréés. */
    fun useResolvers(factory: (DnsProvider) -> Dns) {
        resolverOf = { provider, _ -> factory(provider) }
        resolver = null
        clients.clear()
    }

    private fun single(provider: DnsProvider, fallback: Boolean): Dns {
        val url = provider.dohUrl ?: return Dns.SYSTEM
        logger.debug(TAG, "DNS sur HTTPS : $provider")
        var client = baseClient.newBuilder().proxy(Proxy.NO_PROXY) // joint directement par ses adresses IP, sans proxy
        if (fallback) {
            // Un secours ne doit pas faire attendre longtemps le message d'erreur d'un appareil hors ligne.
            client = client.connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS)
        }
        return DnsOverHttps.Builder()
            .client(client.build())
            .url(url.toHttpUrl())
            .bootstrapDnsHosts(provider.addresses.map(InetAddress::getByName))
            .build()
    }

    private companion object {
        const val TAG = "HttpClientProvider"
        val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

        /** Adresse IP écrite telle quelle (aucun DNS ne s'en mêle). */
        fun isIpAddress(host: String): Boolean = ':' in host || IPV4.matches(host.trim('[', ']'))
    }
}

/**
 * Suit les redirections HTTP (301, 302, 303, 307, 308) en limitant leur nombre et en
 * refusant les schémas autres que HTTP(S). Le `Authorization` explicite n'est jamais
 * transmis à une autre origine ; l'[AuthScope] attaché à la requête reste valable,
 * mais [AuthScope.matches] empêche son usage hors de son origine.
 */
internal class RedirectInterceptor(private val maxRedirects: Int) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var redirects = 0
        while (response.isRedirect) {
            val location = response.header("Location") ?: return response
            val target = response.request.url.resolve(location) ?: return response // schéma non HTTP(S)
            if (++redirects > maxRedirects) {
                response.close()
                throw TooManyRedirectsException(maxRedirects)
            }
            val builder = request.newBuilder().url(target)
            if (response.code == 303 || (response.code in 301..302 && request.method == "POST")) {
                builder.method("GET", null)
            }
            if (!sameOrigin(request.url, target)) {
                builder.removeHeader("Authorization")
                builder.removeHeader("Cookie")
            }
            response.close()
            request = builder.build()
            response = chain.proceed(request)
        }
        return response
    }

    private fun sameOrigin(a: okhttp3.HttpUrl, b: okhttp3.HttpUrl) =
        a.scheme == b.scheme && a.host.equals(b.host, ignoreCase = true) && a.port == b.port
}

/** Levée quand une chaîne de redirections dépasse la limite (boucle probable). */
class TooManyRedirectsException(val limit: Int) : IOException("Too many redirects (limit $limit)")

/** Exécute l'appel de façon suspendue ; l'annulation de la coroutine annule la requête. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }
    })
}
