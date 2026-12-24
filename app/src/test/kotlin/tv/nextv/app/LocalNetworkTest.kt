package tv.nextv.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

/** Adresse donnée au téléphone (QR codes) : celle du réseau de la maison, jamais celle d'un VPN. */
class LocalNetworkTest {

    private fun on(name: String, address: String) = name to InetAddress.getByName(address)

    @Test
    fun `the home network comes before a vpn, whatever the order`() {
        val vpn = on("tun0", "10.8.0.2")
        assertEquals("192.168.0.20", LocalNetwork.choose(listOf(vpn, on("wlan0", "192.168.0.20"))))
        assertEquals("192.168.0.21", LocalNetwork.choose(listOf(on("eth0", "192.168.0.21"), vpn)))
        // Aucune interface connue par son nom : une adresse privée vaut mieux que rien.
        assertEquals("10.0.0.5", LocalNetwork.choose(listOf(on("en0", "10.0.0.5"))))
    }

    @Test
    fun `without a private address, no page is offered`() {
        assertNull(LocalNetwork.choose(emptyList()))
        assertNull(LocalNetwork.choose(listOf(on("wlan0", "8.8.8.8"), on("wlan0", "fe80::1"))))
    }
}
