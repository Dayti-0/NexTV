package tv.nextv.core.source

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import tv.nextv.core.error.SourceError
import tv.nextv.core.error.SourceException
import tv.nextv.core.io.CompositeContentOpener
import tv.nextv.core.io.RemoteContentOpener
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.DnsProvider
import tv.nextv.core.net.HttpClientProvider
import tv.nextv.core.net.NetworkSettings
import tv.nextv.core.net.RequestPurpose
import java.net.InetAddress

/**
 * DNS de secours pour la playlist : le DNS de l'appareil donne le serveur à une page de blocage (fournisseur d'accès qui
 * le détourne) ; un autre DNS le donne à sa vraie adresse, et la playlist y est redemandée. Serveurs locaux sous un nom en
 * `.localhost` : 127.0.0.2 pour la page de blocage, 127.0.0.1 pour le vrai serveur, à la même porte.
 */
class PlaylistDnsRescueTest {

    private val server = MockWebServer()
    private val blockPage = MockWebServer()
    private val clients = HttpClientProvider(networkSettings = NetworkSettings(connectTimeoutMillis = 2_000, readTimeoutMillis = 2_000))
    private val loader = M3uPlaylistLoader(
        CompositeContentOpener(listOf(RemoteContentOpener(clients))),
        rescueDns = { host -> clients.rescueDns(host, RequestPurpose.PLAYLIST) != null },
    )

    @Before
    fun setUp() {
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        blockPage.start(InetAddress.getByName("127.0.0.2"), server.port)
    }

    @After
    fun tearDown() {
        server.close()
        blockPage.close()
    }

    private fun address(last: Int) = InetAddress.getByAddress("playlist.localhost", byteArrayOf(127, 0, 0, last.toByte()))

    private fun source() = PlaylistSource(
        name = "Test",
        location = SourceLocation.Remote("http://playlist.localhost:${server.port}/get.php?username=u&password=p&type=m3u_plus"),
    )

    private fun page() = MockResponse.Builder().code(200).addHeader("Content-Type", "text/html")
        .body("<!DOCTYPE html><html><body>Ce site est bloqué sur décision de justice</body></html>").build()

    private fun playlist() = MockResponse.Builder().code(200).addHeader("Content-Type", "application/x-mpegurl")
        .body("#EXTM3U\n#EXTINF:-1,TF1\n/live/u/p/1.ts\n").build()

    @Test
    fun `a playlist behind a blocking page comes through another dns`() = runBlocking {
        blockPage.enqueue(page())
        server.enqueue(playlist())
        clients.useResolvers { dns -> Dns { if (dns == DnsProvider.SYSTEM) listOf(address(2)) else listOf(address(1)) } }

        val result = loader.load(source(), credentials = null)

        assertEquals("TF1", result.channels.single().name)
        assertEquals(1, blockPage.requestCount)
        assertEquals(1, server.requestCount)
        assertEquals(DnsProvider.CLOUDFLARE, clients.dnsPins.of("playlist.localhost"))
    }

    @Test
    fun `the error stays when every dns gives the same address`() {
        blockPage.enqueue(page())
        clients.useResolvers { Dns { listOf(address(2)) } }

        val error = try {
            runBlocking { loader.load(source(), credentials = null) }
            null
        } catch (e: SourceException) {
            e.error
        }

        assertEquals(SourceError.HtmlInsteadOfContent, error)
        assertEquals(1, blockPage.requestCount)
        assertNull(clients.dnsPins.of("playlist.localhost"))
    }
}
