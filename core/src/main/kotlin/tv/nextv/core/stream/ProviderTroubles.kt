package tv.nextv.core.stream

/**
 * Playlists réunies : fournisseurs qui n'ouvrent plus rien en ce moment (serveur en panne, abonnement déjà utilisé ailleurs).
 * Après [MAX_FAILURES] chaînes de suite qu'il n'a pas pu ouvrir, les suivantes commencent par l'autre fournisseur, à qualité
 * égale : sans cela, chaque zapping attendrait plusieurs secondes un serveur qui ne répond pas. Au bout de [TROUBLE_MILLIS], ou dès
 * qu'une de ses chaînes joue, il redevient le premier.
 */
class ProviderTroubles(private val clock: () -> Long = System::currentTimeMillis) {

    private class Failures(val channels: MutableSet<String> = HashSet(), var last: Long = 0)

    private val failures = HashMap<Long, Failures>()

    /** [provider] n'a pas pu ouvrir [channel]. */
    @Synchronized
    fun failed(provider: Long, channel: String) {
        val now = clock()
        val known = failures[provider]?.takeIf { now - it.last in 0 until TROUBLE_MILLIS } ?: Failures().also { failures[provider] = it }
        known.channels += channel
        known.last = now
    }

    /** Une chaîne de [provider] joue. */
    @Synchronized
    fun played(provider: Long) {
        failures.remove(provider)
    }

    /** Vrai si [provider] n'ouvre plus rien en ce moment. */
    @Synchronized
    fun down(provider: Long): Boolean =
        failures[provider]?.let { it.channels.size >= MAX_FAILURES && clock() - it.last in 0 until TROUBLE_MILLIS } == true

    companion object {
        /** Une seule chaîne qui ne s'ouvre pas : c'est la chaîne, pas le fournisseur. */
        const val MAX_FAILURES = 2
        const val TROUBLE_MILLIS = 10 * 60_000L
    }
}
