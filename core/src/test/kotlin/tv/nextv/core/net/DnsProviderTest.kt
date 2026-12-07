package tv.nextv.core.net

import okhttp3.Dns
import okhttp3.dnsoverhttps.DnsOverHttps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.UnknownHostException

class DnsProviderTest {

    private fun HttpClientProvider.resolvers(purpose: RequestPurpose = RequestPurpose.STREAM) =
        (client(purpose).dns as FallbackDns).resolvers

    @Test
    fun `system resolver first by default, then unfiltered public resolvers`() {
        val provider = HttpClientProvider()
        RequestPurpose.entries.forEach { purpose ->
            val resolvers = provider.resolvers(purpose)
            assertEquals(listOf(DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE), resolvers.map { it.first })
            assertSame(Dns.SYSTEM, resolvers.first().second)
        }
    }

    @Test
    fun `public resolver over https first for every request type`() {
        val provider = HttpClientProvider(networkSettings = NetworkSettings(dns = DnsProvider.QUAD9))
        RequestPurpose.entries.forEach { purpose ->
            val dns = provider.resolvers(purpose).first().second as DnsOverHttps
            assertEquals("dns.quad9.net", dns.url.host)
        }
    }

    @Test
    fun `quad9 falls back to the device and then to cloudflare`() {
        assertEquals(listOf(DnsProvider.QUAD9, DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE), DnsProvider.QUAD9.withFallbacks())
        assertEquals(listOf(DnsProvider.CLOUDFLARE, DnsProvider.SYSTEM, DnsProvider.GOOGLE), DnsProvider.CLOUDFLARE.withFallbacks())
        assertEquals(listOf(DnsProvider.GOOGLE, DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE), DnsProvider.GOOGLE.withFallbacks())
    }

    @Test
    fun `changing the setting rebuilds the clients`() {
        val provider = HttpClientProvider(networkSettings = NetworkSettings(dns = DnsProvider.QUAD9))
        assertTrue(provider.resolvers().first().second is DnsOverHttps)
        provider.update(networkSettings = NetworkSettings(dns = DnsProvider.SYSTEM))
        assertSame(Dns.SYSTEM, provider.resolvers().first().second)
        provider.update(networkSettings = NetworkSettings(dns = DnsProvider.CLOUDFLARE))
        assertEquals("cloudflare-dns.com", (provider.resolvers().first().second as DnsOverHttps).url.host)
    }

    @Test
    fun `quad9 is reached by its fixed addresses`() {
        assertEquals(listOf("9.9.9.9", "149.112.112.112"), DnsProvider.QUAD9.addresses.take(2))
    }

    // --- Secours ---

    private val server = InetAddress.getByAddress("playlist.example", byteArrayOf(203.toByte(), 0, 113, 7))

    private class Counting(val answer: (String) -> List<InetAddress>) : Dns {
        var calls = 0
        override fun lookup(hostname: String): List<InetAddress> {
            calls++
            return answer(hostname)
        }
    }

    private val blocking = Counting { throw UnknownHostException(it) }

    @Test
    fun `a server blocked by the chosen resolver is found by the next one`() {
        val next = Counting { listOf(server) }
        val dns = FallbackDns(listOf(DnsProvider.QUAD9 to blocking, DnsProvider.SYSTEM to next))

        assertEquals(listOf(server), dns.lookup("playlist.example"))
        assertEquals(listOf(server), dns.lookup("playlist.example"))
        // Le résolveur qui a trouvé est retenu : le premier n'est pas réinterrogé.
        assertEquals(1, blocking.calls)
        assertEquals(2, next.calls)
    }

    @Test
    fun `a working resolver is the only one asked`() {
        val first = Counting { listOf(server) }
        val second = Counting { listOf(server) }
        FallbackDns(listOf(DnsProvider.SYSTEM to first, DnsProvider.CLOUDFLARE to second)).lookup("playlist.example")
        assertEquals(1, first.calls)
        assertEquals(0, second.calls)
    }

    @Test
    fun `a blocking answer such as 0_0_0_0 counts as not found`() {
        val sinkhole = Counting { listOf(InetAddress.getByAddress(it, ByteArray(4))) }
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to sinkhole, DnsProvider.CLOUDFLARE to Counting { listOf(server) }))
        assertEquals(listOf(server), dns.lookup("playlist.example"))
    }

    @Test
    fun `the blocking answer is kept when nothing better is found`() {
        val loopback = listOf(InetAddress.getByAddress("playlist.example", byteArrayOf(127, 0, 0, 1)))
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to Counting { loopback }, DnsProvider.CLOUDFLARE to blocking))
        assertEquals(loopback, dns.lookup("playlist.example"))
    }

    @Test
    fun `localhost is never taken for a blocking answer`() {
        val loopback = listOf(InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1)))
        val other = Counting { listOf(server) }
        assertEquals(loopback, FallbackDns(listOf(DnsProvider.SYSTEM to Counting { loopback }, DnsProvider.CLOUDFLARE to other)).lookup("localhost"))
        assertEquals(0, other.calls)
    }

    @Test(expected = UnknownHostException::class)
    fun `unknown everywhere is still an unknown host`() {
        FallbackDns(listOf(DnsProvider.SYSTEM to blocking, DnsProvider.CLOUDFLARE to Counting { throw UnknownHostException(it) }))
            .lookup("nowhere.example")
    }

    // --- DNS de secours (rien ne se lit à l'adresse donnée) ---

    @get:Rule
    val folder = TemporaryFolder()

    private fun address(vararg bytes: Int, host: String = "playlist.example") =
        InetAddress.getByAddress(host, bytes.map { it.toByte() }.toByteArray())

    /** Page de blocage du fournisseur d'accès : une vraie adresse, mais pas celle du serveur. */
    private val blockPage = address(198, 51, 100, 9)

    @Test
    fun `the rescue keeps the first other resolver that finds the server elsewhere`() {
        val device = Counting { listOf(blockPage) }
        val cloudflare = Counting { listOf(server) }
        val google = Counting { listOf(server) }
        val pins = DnsPins()
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to device, DnsProvider.GOOGLE to google, DnsProvider.CLOUDFLARE to cloudflare), pins = pins)

        assertEquals(listOf(blockPage), dns.lookup("playlist.example"))
        // Cloudflare d'abord (résolveur public qui ne filtre pas), même placé après Google dans la liste.
        assertEquals(DnsProvider.CLOUDFLARE, dns.rescue("playlist.example"))
        assertEquals(0, google.calls)
        assertEquals(listOf(server), dns.lookup("Playlist.Example"))
        assertEquals(1, device.calls)
        assertEquals(DnsProvider.CLOUDFLARE, pins.of("playlist.example"))
    }

    @Test
    fun `the rescue does nothing when every resolver gives the same address`() {
        val device = Counting { listOf(server) }
        val others = Counting { listOf(server) }
        val pins = DnsPins()
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to device, DnsProvider.CLOUDFLARE to others), spares = listOf(DnsProvider.QUAD9 to others), pins = pins)

        dns.lookup("playlist.example")
        assertNull(dns.rescue("playlist.example"))
        // Tous interrogés (Cloudflare, puis Quad9) : le DNS n'y est pour rien, le serveur garde le sien.
        assertEquals(2, others.calls)
        dns.lookup("playlist.example")
        assertEquals(2, device.calls)
        assertNull(pins.of("playlist.example"))
    }

    @Test
    fun `answers that fail or look blocked are passed over by the rescue`() {
        val sinkhole = Counting { listOf(InetAddress.getByAddress(it, ByteArray(4))) }
        val quad9 = Counting { listOf(server) }
        val dns = FallbackDns(
            listOf(DnsProvider.SYSTEM to Counting { listOf(blockPage) }, DnsProvider.CLOUDFLARE to blocking, DnsProvider.GOOGLE to sinkhole),
            spares = listOf(DnsProvider.QUAD9 to quad9),
        )
        dns.lookup("playlist.example")
        assertEquals(DnsProvider.QUAD9, dns.rescue("playlist.example"))
        assertEquals(listOf(server), dns.lookup("playlist.example"))
    }

    @Test
    fun `a spare resolver is only asked by the rescue`() {
        val quad9 = Counting { listOf(server) }
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to Counting { listOf(blockPage) }), spares = listOf(DnsProvider.QUAD9 to quad9))
        dns.lookup("playlist.example")
        dns.lookup("playlist.example")
        assertEquals(0, quad9.calls)
        assertEquals(DnsProvider.QUAD9, dns.rescue("playlist.example"))
        assertEquals(listOf(server), dns.lookup("playlist.example"))
    }

    @Test
    fun `a server never found has no rescue`() {
        val other = Counting { listOf(server) }
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to blocking), spares = listOf(DnsProvider.CLOUDFLARE to other))
        assertNull(dns.rescue("playlist.example"))
        assertEquals(0, other.calls)
    }

    @Test
    fun `only one rescue per server for a while`() {
        var now = 1_000_000L
        val device = Counting { listOf(blockPage) }
        val other = Counting { listOf(blockPage) }
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to device, DnsProvider.CLOUDFLARE to other), clock = { now })
        dns.lookup("playlist.example")
        assertNull(dns.rescue("playlist.example"))
        assertEquals(1, other.calls)
        // Chaque chaîne qui ne s'ouvre pas ne refait pas la vérification.
        now += FallbackDns.RESCUE_PAUSE_MILLIS - 1
        assertNull(dns.rescue("playlist.example"))
        assertEquals(1, other.calls)
        now += 1
        assertNull(dns.rescue("playlist.example"))
        assertEquals(2, other.calls)
    }

    @Test
    fun `an ipv6 address alone does not make another server`() {
        val v6 = InetAddress.getByAddress("playlist.example", ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[15] = 7 })
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to Counting { listOf(server) }, DnsProvider.CLOUDFLARE to Counting { listOf(server, v6) }))
        dns.lookup("playlist.example")
        assertNull(dns.rescue("playlist.example"))
        assertTrue(FallbackDns.otherServers(listOf(blockPage), listOf(server, v6)))
        assertFalse(FallbackDns.otherServers(listOf(server, blockPage), listOf(server)))
    }

    @Test
    fun `rescued servers are kept from one launch to the next, until another dns is chosen`() {
        val file = folder.root.resolve("dns/serveurs.tsv")
        val first = DnsPins { file }
        first.pin("Playlist.Example", DnsProvider.GOOGLE)

        val next = DnsPins { file }
        assertEquals(DnsProvider.GOOGLE, next.of("playlist.example"))
        val device = Counting { listOf(blockPage) }
        val google = Counting { listOf(server) }
        val dns = FallbackDns(listOf(DnsProvider.SYSTEM to device, DnsProvider.CLOUDFLARE to Counting { listOf(blockPage) }), spares = listOf(DnsProvider.GOOGLE to google), pins = next)
        // Le DNS de secours passe en premier dès le lancement : le DNS de l'appareil n'est pas interrogé.
        assertEquals(listOf(server), dns.lookup("playlist.example"))
        assertEquals(0, device.calls)

        next.clear()
        assertNull(next.of("playlist.example"))
        assertFalse(file.exists())
        assertNull(DnsPins { file }.of("playlist.example"))
    }

    @Test
    fun `the clients rescue a named server but never an address, a local server or one behind a proxy`() {
        val wrong = address(127, 0, 0, 2, host = "tv.localhost")
        val right = address(127, 0, 0, 1, host = "tv.localhost")
        val provider = HttpClientProvider()
        provider.useResolvers { dns -> Dns { if (dns == DnsProvider.SYSTEM) listOf(wrong) else listOf(right) } }

        assertEquals(listOf(wrong), provider.client(RequestPurpose.STREAM).dns.lookup("tv.localhost"))
        assertNull(provider.rescueDns("203.0.113.7"))
        assertNull(provider.rescueDns("box.local"))
        assertEquals(DnsProvider.CLOUDFLARE, provider.rescueDns("tv.localhost"))
        assertEquals(listOf(right), provider.client(RequestPurpose.STREAM).dns.lookup("tv.localhost"))
        // Le réglage du proxy recrée les clients : le DNS de secours reste.
        provider.update(proxySettings = ProxySettings(enabled = true, host = "proxy.example", port = 3128, scopes = setOf(ProxyScope.STREAMS)))
        assertEquals(listOf(right), provider.client(RequestPurpose.PLAYLIST).dns.lookup("tv.localhost"))
        assertNull(provider.rescueDns("other.localhost", RequestPurpose.STREAM))
    }
}
