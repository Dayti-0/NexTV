package tv.nextv.app.data.catalog

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.io.OpenRequest
import tv.nextv.core.io.OpenedContent
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.source.PlaylistOutline
import java.util.zip.GZIPInputStream

class PlaylistOutlineSenderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()

    private val playlist = """
        #EXTM3U
        #EXTINF:-1 tvg-id="TF1.fr" group-title="FR| GENERALISTE",FR| TF1 FHD
        http://line.example:8080/live/jean42/s3cr3t/101.ts
    """.trimIndent()

    private val opener = object : ContentOpener {
        override fun supports(location: SourceLocation) = true
        override suspend fun open(location: SourceLocation, request: OpenRequest) = OpenedContent(playlist.byteInputStream())
    }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    @Test
    fun `the outline goes to the code's page without the account`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(201).body("{}").build())
        val sender = PlaylistOutlineSender(opener, OkHttpClient(), folder.root, base = server.url("/").toString().trimEnd('/'))
        val source = PlaylistSource(name = "Iron", location = SourceLocation.Remote("http://line.example:8080/get.php?username=jean42&password=s3cr3t&type=m3u_plus"))

        val sent = sender.send(source, null)

        assertEquals(1, sent.entries)
        val request = server.takeRequest()
        assertEquals("/${PlaylistOutline.bin(sent.code)}/${PlaylistOutline.FILE_NAME}", request.url.encodedPath)
        val text = GZIPInputStream(request.body!!.toByteArray().inputStream()).bufferedReader().readText()
        assertTrue(text, "FR| TF1 FHD" in text && "live/u/p/101.ts" in text)
        assertFalse(text, "jean42" in text || "s3cr3t" in text || "line.example" in text)
        // Rien ne reste dans le cache.
        assertTrue(folder.root.listFiles().isNullOrEmpty())
    }
}
