package tv.nextv.app.launcher

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.NexTvApplication
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Aperçu vidéo du lanceur : NixTV relaie le flux d'une chaîne sur 127.0.0.1, liste HLS réécrite (aucune adresse du
 * fournisseur ni de son compte), segments relayés, jeton exigé, et rien tant qu'un lecteur de NixTV lit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NexTvApplication::class)
class LauncherPreviewTest {

    private val application = RuntimeEnvironment.getApplication() as NexTvApplication
    private val container get() = application.container
    private val provider = MockWebServer()
    private val local = OkHttpClient()

    @Before
    fun start() = provider.start()

    @After
    fun stop() = provider.close()

    private fun channel(path: String): Long = runBlocking {
        val sourceId = container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote(provider.url("/get.php?username=jean&password=secret").toString())))
        container.playlistStore.replaceChannels(
            sourceId,
            listOf(Channel(position = 0, name = "TF1", stream = StreamDescriptor(provider.url(path).toString()), kind = ContentKind.LIVE, title = "TF1")),
        ) {}
        container.settings.setActivePlaylist(sourceId)
        checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1"))
    }

    private fun get(url: String): Pair<Int, ByteArray> = local.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body.bytes() }

    @Test
    fun anHlsChannelIsRelayedWithoutTheProviderAddress() {
        val id = channel("/live/jean/secret/1.m3u8")
        provider.enqueue(
            MockResponse.Builder().addHeader("Content-Type", "application/vnd.apple.mpegurl")
                .body("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-KEY:METHOD=AES-128,URI=\"cle.key\"\n#EXTINF:6,\nseg-1.ts\n#EXTINF:6,\n${provider.url("/live/jean/secret/seg-2.ts")}\n").build(),
        )
        val address = checkNotNull(container.launcherPreview.addressOf(id))
        assertTrue(address, address.startsWith("http://127.0.0.1:"))
        val (code, body) = get(address)
        val playlist = String(body)
        println(playlist)
        assertEquals(200, code)
        for (forbidden in listOf("jean", "secret", provider.hostName + ":" + provider.port, "seg-", "cle.key")) {
            assertFalse("« $forbidden » dans la liste relayée : $playlist", playlist.contains(forbidden))
        }
        val segment = byteArrayOf(0x47, 1, 2, 3, 4)
        provider.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body(okio.Buffer().write(segment)).build())
        val first = playlist.lines().first { it.startsWith("/apercu/") }
        val base = address.substringBefore("/apercu/")
        val (segmentCode, segmentBody) = get(base + first)
        assertEquals(200, segmentCode)
        assertArrayEquals(segment, segmentBody)
        // Requêtes faites au fournisseur : la liste puis le premier segment, à leurs vraies adresses.
        assertEquals("/live/jean/secret/1.m3u8", provider.takeRequest().url.encodedPath)
        assertEquals("/live/jean/secret/seg-1.ts", provider.takeRequest().url.encodedPath)
        // Mauvais jeton : refusé.
        assertEquals(403, get(address.replace(Regex("/apercu/[0-9a-f]+/"), "/apercu/0000/")).first)
    }

    @Test
    fun aContinuousStreamIsRelayedAndRefusedWhileNixTvPlays() {
        val id = channel("/live/jean/secret/1.ts")
        val bytes = ByteArray(4096) { (it % 251).toByte() }
        provider.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body(okio.Buffer().write(bytes)).build())
        val address = checkNotNull(container.launcherPreview.addressOf(id))
        val (code, body) = get(address)
        assertEquals(200, code)
        assertArrayEquals(bytes, body)
        fun await(active: Boolean) {
            val deadline = System.nanoTime() + 3_000_000_000L
            while (container.playbackActive.value != active && System.nanoTime() < deadline) Thread.sleep(20)
            assertEquals(active, container.playbackActive.value)
        }
        // Un lecteur de NixTV qui lit : une seule connexion, l'aperçu est refusé.
        container.playerOpened()
        container.playerActive(true)
        try {
            await(true)
            assertEquals(409, get(address).first)
            // Direct resté derrière NixTV passé en arrière-plan (touche Accueil vers le lanceur) : son flux est fermé,
            // l'aperçu est de nouveau servi alors que le lecteur est toujours ouvert.
            container.playerActive(false)
            await(false)
            assertTrue(container.playbackOpen.value)
            provider.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body(okio.Buffer().write(bytes)).build())
            val (again, relayed) = get(address)
            assertEquals(200, again)
            assertArrayEquals(bytes, relayed)
        } finally {
            container.playerClosed()
        }
    }

    /**
     * Service lié par le lanceur pendant l'aperçu (Android gèle sinon NixTV en arrière-plan) : trouvé par son action
     * dans le paquet de NixTV, il marque la liaison, et la fin de la liaison coupe l'aperçu en cours.
     */
    @Test
    fun theLauncherBindsThePreviewService() {
        val intent = android.content.Intent(LauncherPreviewService.ACTION).setPackage(application.packageName)
        val found = application.packageManager.queryIntentServices(intent, 0)
        assertEquals(listOf(LauncherPreviewService::class.java.name), found.map { it.serviceInfo.name })
        assertTrue("Service exporté", found.single().serviceInfo.exported)
        val controller = org.robolectric.Robolectric.buildService(LauncherPreviewService::class.java, intent).create()
        val service = controller.get()
        assertTrue(service.onBind(intent) != null)
        assertTrue(container.launcherPreview.isBound)
        // Aperçu en cours (flux continu qui ne finit pas), puis le lanceur se délie : la lecture relayée s'arrête.
        val id = channel("/live/jean/secret/1.ts")
        provider.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body(okio.Buffer().write(ByteArray(1024))).throttleBody(256, 1, java.util.concurrent.TimeUnit.SECONDS).build())
        val address = checkNotNull(container.launcherPreview.addressOf(id))
        val reading = Thread { runCatching { get(address) } }.apply { start() }
        Thread.sleep(1_500)
        service.onUnbind(intent)
        assertFalse(container.launcherPreview.isBound)
        reading.join(3_000)
        assertFalse("Aperçu toujours en cours après la fin de la liaison", reading.isAlive)
        controller.destroy()
    }

    /** Demande trop longue ou coupée (autre appli de la télé sur ce port) : refusée, les aperçus suivants marchent. */
    @Test
    fun aBrokenRequestDoesNotStopThePreviews() {
        val id = channel("/live/jean/secret/1.ts")
        val address = checkNotNull(container.launcherPreview.addressOf(id))
        val port = java.net.URI(address).port
        java.net.Socket("127.0.0.1", port).use { other ->
            other.soTimeout = 10_000
            // 2 049 octets sans retour à la ligne : un de plus que la limite.
            other.getOutputStream().write("GET /${"a".repeat(2_044)}".toByteArray())
            assertTrue(other.getInputStream().bufferedReader().readLine().contains("400"))
        }
        java.net.Socket("127.0.0.1", port).use { it.getOutputStream().write("GET".toByteArray()) }
        val bytes = byteArrayOf(0x47, 1, 2, 3)
        provider.enqueue(MockResponse.Builder().addHeader("Content-Type", "video/mp2t").body(okio.Buffer().write(bytes)).build())
        val (code, body) = get(address)
        assertEquals(200, code)
        assertArrayEquals(bytes, body)
    }
}
