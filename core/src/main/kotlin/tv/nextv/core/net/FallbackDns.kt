package tv.nextv.core.net

import okhttp3.Dns
import tv.nextv.core.log.Logger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * Résolution avec secours : le résolveur choisi d'abord, puis les autres quand il ne trouve pas
 * le serveur.
 *
 * Certains résolveurs bloquent des serveurs de playlist : Quad9 répond « nom inconnu » pour les
 * adresses qu'il juge suspectes (playlist qui ne charge plus, 24/11/2026), un fournisseur d'accès
 * ou un filtre (Pi-hole, AdGuard) renvoie 0.0.0.0 ou 127.0.0.1. Une réponse de ce genre compte
 * comme un échec ; elle n'est rendue que si aucun autre résolveur ne fait mieux (jamais pire
 * qu'avant).
 *
 * Le résolveur qui a trouvé un serveur est retenu pour lui jusqu'au prochain changement de réglage
 * (le résolveur entier est alors recréé) : pas de nouvel essai du premier à chaque requête.
 *
 * Un DNS peut aussi donner une adresse où rien ne répond comme il faut (serveur détourné vers une page de blocage,
 * adresse périmée) : la lecture échoue alors que le nom est trouvé. Le DNS de secours ([rescue]) le voit en comparant
 * avec les autres DNS ([spares] compris) ; celui qui donne une autre adresse est retenu pour ce serveur ([pins]).
 */
class FallbackDns(
    val resolvers: List<Pair<DnsProvider, Dns>>,
    private val logger: Logger = Logger.None,
    /** Autres DNS, jamais essayés pour trouver un serveur : seulement par le DNS de secours, et pour les serveurs retenus. */
    private val spares: List<Pair<DnsProvider, Dns>> = emptyList(),
    /** DNS de secours retenus par serveur ([rescue]), gardés d'un lancement à l'autre. */
    private val pins: DnsPins = DnsPins(),
    private val clock: () -> Long = System::currentTimeMillis,
) : Dns {

    private val all = resolvers + spares
    private val chosen = ConcurrentHashMap<String, Int>()

    /** Dernières adresses rendues pour chaque serveur : celles qu'une lecture impossible met en cause ([rescue]). */
    private val answers = ConcurrentHashMap<String, List<InetAddress>>()

    /** Dernier passage du DNS de secours pour chaque serveur. */
    private val rescued = ConcurrentHashMap<String, Long>()

    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.lowercase()
        val first = current(host)
        val order = listOf(first) + resolvers.indices.filter { it != first }
        var suspect: List<InetAddress>? = null
        var error: UnknownHostException? = null
        for (index in order) {
            val (provider, dns) = all[index]
            val found = try {
                dns.lookup(hostname)
            } catch (e: UnknownHostException) {
                if (error == null) error = e
                continue
            }
            if (found.isEmpty()) continue
            if (looksBlocked(host, found)) {
                if (suspect == null) suspect = found
                continue
            }
            if (index != first) {
                chosen[host] = index
                // Sans le nom du serveur : le journal ne doit pas révéler l'adresse de la playlist.
                logger.info(TAG, "Serveur introuvable par ${all[first].first}, trouvé par $provider")
            }
            if (answers.size >= MAX_ANSWERS && !answers.containsKey(host)) answers.clear()
            answers[host] = found
            return found
        }
        return suspect ?: throw (error ?: UnknownHostException(hostname))
    }

    /** DNS qui passe en premier pour [host] : celui qui l'a trouvé en dernier, son DNS de secours, sinon le choisi. */
    private fun current(host: String): Int =
        chosen[host] ?: pins.of(host)?.let { pinned -> all.indexOfFirst { it.first == pinned }.takeIf { it >= 0 } } ?: 0

    /**
     * DNS de secours : rien ne se lit sur [hostname] alors qu'il a été trouvé (DNS du fournisseur d'accès qui détourne le
     * serveur, adresse périmée ; « j'ai changé le DNS, ça a fonctionné direct », 7/12/2026). Les autres DNS sont
     * interrogés, Cloudflare et Google d'abord ; le premier qui le trouve à d'autres adresses lui est attaché ([pins]) et
     * sert aux connexions suivantes. Bloquant (requêtes DNS) : hors du fil principal.
     *
     * @return ce DNS ; `null` quand le DNS n'y est pour rien (les autres donnent les mêmes adresses, ou ne le trouvent
     * pas), pour un serveur jamais trouvé, ou quand ce serveur a déjà eu son essai il y a moins de [RESCUE_PAUSE_MILLIS].
     */
    fun rescue(hostname: String): DnsProvider? {
        val host = hostname.lowercase()
        // Jamais trouvé : tous les DNS habituels l'ont déjà cherché en vain ([lookup]).
        val failing = answers[host] ?: return null
        val started = clock()
        rescued[host]?.let { if (started - it < RESCUE_PAUSE_MILLIS) return null }
        rescued[host] = started
        val first = current(host)
        val candidates = all.indices.filter { it != first }.sortedBy { RESCUE_ORDER.indexOf(all[it].first) }
        for (index in candidates) {
            // Appareil hors ligne (chaque DNS attend sa limite) : pas plus de quelques secondes avant la suite.
            if (clock() - started > RESCUE_BUDGET_MILLIS) break
            val (provider, dns) = all[index]
            val found = try {
                dns.lookup(hostname)
            } catch (e: Exception) {
                continue
            }
            if (found.isEmpty() || looksBlocked(host, found) || !otherServers(failing, found)) continue
            chosen[host] = index
            answers[host] = found
            pins.pin(host, provider)
            logger.info(TAG, "Rien ne se lit à l'adresse donnée par ${all[first].first} : DNS de secours $provider (autre adresse)")
            return provider
        }
        logger.info(TAG, "Rien ne se lit à l'adresse donnée par ${all[first].first} : les autres DNS ne donnent pas mieux")
        return null
    }

    internal companion object {
        const val TAG = "FallbackDns"

        /** Un essai du DNS de secours par serveur pendant ce temps (la vérification interroge tous les DNS). */
        const val RESCUE_PAUSE_MILLIS = 10 * 60_000L

        /** Durée au-delà de laquelle le DNS de secours n'interroge plus d'autre DNS. */
        const val RESCUE_BUDGET_MILLIS = 5_000L

        /** Serveurs dont les dernières adresses sont gardées (images, guides… : la liste repart de zéro au-delà). */
        const val MAX_ANSWERS = 256

        /** Ordre d'essai du DNS de secours : résolveurs publics qui ne filtrent pas, puis Quad9, puis l'appareil. */
        val RESCUE_ORDER = listOf(DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE, DnsProvider.QUAD9, DnsProvider.SYSTEM)

        /** Réponse de blocage : seulement 0.0.0.0 / 127.x / ::, pour un nom qui n'est pas local. */
        fun looksBlocked(host: String, found: List<InetAddress>): Boolean =
            host != "localhost" && !host.endsWith(".localhost") &&
                found.all { it.isAnyLocalAddress || it.isLoopbackAddress }

        /**
         * [found] désigne d'autres serveurs que [failing] : aucune adresse IPv4 en commun (IPv6 quand l'un des deux n'en
         * a pas). Un appareil sans IPv6 ne reçoit pas les adresses IPv6 que donne un DNS sur HTTPS : elles ne comptent
         * pas, sinon tout serveur paraîtrait ailleurs.
         */
        fun otherServers(failing: List<InetAddress>, found: List<InetAddress>): Boolean {
            val before = failing.filterIsInstance<Inet4Address>()
            val after = found.filterIsInstance<Inet4Address>()
            return if (before.isNotEmpty() && after.isNotEmpty()) after.none { it in before } else found.none { it in failing }
        }
    }
}

/**
 * Ordre d'essai : le résolveur choisi, puis celui de l'appareil, puis un résolveur public qui ne
 * filtre pas (Cloudflare, ou Google si Cloudflare est déjà le choix). Trois au plus, pour qu'un
 * appareil hors ligne n'attende pas trop longtemps son message d'erreur. Quad9, qui filtre, n'est
 * jamais pris en secours.
 */
fun DnsProvider.withFallbacks(): List<DnsProvider> =
    (listOf(this) + listOf(DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE).filter { it != this }).take(3)
