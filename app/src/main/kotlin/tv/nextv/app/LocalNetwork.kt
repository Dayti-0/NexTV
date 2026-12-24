package tv.nextv.app

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Adresse de l'appareil sur le réseau de la maison, pour les petites pages ouvertes par le téléphone (QR code). */
object LocalNetwork {

    /** Adresse de l'appareil (Wi-Fi ou câble), `null` sans réseau local. */
    fun address(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { network -> network.inetAddresses.toList().map { network.name to it } }
            .let(::choose)
    }.getOrNull()

    /**
     * Adresse à donner au téléphone parmi celles de l'appareil (nom de l'interface → adresse) : Wi-Fi ou Ethernet d'abord.
     * Celle d'un VPN est aussi une adresse « privée », mais le téléphone ne la joint pas.
     */
    internal fun choose(addresses: List<Pair<String, InetAddress>>): String? = addresses
        .filter { (_, address) -> address is Inet4Address && address.isSiteLocalAddress }
        .minByOrNull { (name, _) -> if (name.startsWith("wlan") || name.startsWith("eth")) 0 else 1 }
        ?.second?.hostAddress
}
