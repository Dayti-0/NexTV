package tv.nextv.core.net

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * DNS de secours retenu pour un serveur ([FallbackDns.rescue]) : le DNS habituel le donnait à une adresse où rien ne se
 * lisait, celui-ci le trouve à une autre. Il passe en premier pour ce serveur, d'un lancement à l'autre (fichier [file],
 * une ligne « serveur<TAB>DNS »), jusqu'à ce que l'utilisateur choisisse un autre DNS ([clear]).
 *
 * Le fichier n'est lu qu'à la première résolution (hors du fil principal).
 */
class DnsPins(private val file: () -> File? = { null }) {

    private val pins: MutableMap<String, DnsProvider> by lazy { ConcurrentHashMap(read()) }

    fun of(host: String): DnsProvider? = pins[host.lowercase()]

    fun pin(host: String, provider: DnsProvider) {
        val key = host.lowercase()
        pins[key] = provider
        // Quelques serveurs seulement en pratique (ceux des abonnements) : une limite contre un fichier qui grossit sans fin.
        while (pins.size > MAX_PINS) pins.keys.firstOrNull { it != key }?.let(pins::remove) ?: break
        save()
    }

    /** Autre DNS choisi par l'utilisateur : son choix vaut de nouveau pour tous les serveurs. */
    fun clear() {
        pins.clear()
        save()
    }

    private fun read(): Map<String, DnsProvider> = runCatching {
        val source = file()?.takeIf { it.isFile } ?: return@runCatching emptyMap()
        source.readLines().mapNotNull { line ->
            val host = line.substringBefore('\t').trim().lowercase()
            val provider = DnsProvider.entries.firstOrNull { it.name == line.substringAfter('\t', "").trim() }
            if (host.isEmpty() || provider == null) null else host to provider
        }.toMap()
    }.getOrDefault(emptyMap())

    @Synchronized
    private fun save() {
        val target = file() ?: return
        runCatching {
            if (pins.isEmpty()) {
                target.delete()
                return@runCatching
            }
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeText(pins.entries.joinToString("") { (host, provider) -> "$host\t${provider.name}\n" })
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        }
    }

    private companion object {
        const val MAX_PINS = 32
    }
}
