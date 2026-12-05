package tv.nextv.core.source

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.nextv.core.io.RemoteContentOpener
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.HttpClientProvider
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.io.StringWriter
import java.util.zip.GZIPInputStream

class PlaylistOutlineTest {

    private val playlist = """
        #EXTM3U url-tvg="http://line.example:8080/xmltv.php?username=jean42&password=s3cr3t"
        #EXTINF:-1 tvg-id="TF1.fr" tvg-name="FR| TF1 FHD" tvg-logo="http://line.example:8080/images/tf1.png?token=abc123" group-title="FR| GENERALISTE",FR| TF1 FHD
        #EXTVLCOPT:http-user-agent=Secret/1.0
        http://line.example:8080/live/jean42/s3cr3t/101.ts
        #EXTINF:-1 tvg-id="" tvg-name="Dune (2021)" tvg-logo="https://image.tmdb.org/t/p/w600/dune.jpg" group-title="VOD | FILMS 4K",Dune (2021) jean42
        http://line.example:8080/movie/jean42/s3cr3t/2002.mkv
        #EXTINF:-1 catchup-source="http://line.example:8080/timeshift/jean42/s3cr3t/{duration}/{start}/101.ts" tvg-id="x",Série S01 E02
        http://line.example:8080/series/jean42/s3cr3t/3003.mp4
        #EXTINF:-1,M6 HD
        http://line.example:8080/jean42/s3cr3t/104
    """.trimIndent()

    private val source = PlaylistSource(
        name = "Iron",
        location = SourceLocation.Remote("http://line.example:8080/get.php?username=jean42&password=s3cr3t&type=m3u_plus&output=ts"),
    )

    private fun outline(text: String = playlist): Pair<String, Int> {
        val writer = StringWriter()
        val count = PlaylistOutline.write(StringReader(text), writer, PlaylistOutline.secretsOf(source, null))
        return writer.toString() to count
    }

    @Test
    fun `nothing of the server or the account is left`() {
        val (text, count) = outline()
        assertEquals(4, count)
        for (secret in listOf("line.example", "jean42", "s3cr3t", "abc123", "8080", "Secret/1.0", "xmltv")) {
            assertFalse("$secret dans\n$text", secret in text)
        }
    }

    @Test
    fun `names, categories, guide ids and address shapes are kept`() {
        val lines = outline().first.lines()
        assertEquals("#EXTM3U", lines[0])
        assertEquals(
            "#EXTINF:-1 tvg-id=\"TF1.fr\" tvg-name=\"FR| TF1 FHD\" group-title=\"FR| GENERALISTE\" tvg-logo=\"http://logo.invalid/tf1.png\",FR| TF1 FHD",
            lines[1],
        )
        assertEquals("http://iptv.invalid/live/u/p/101.ts", lines[2])
        assertEquals("http://iptv.invalid/movie/u/p/2002.mkv", lines[4])
        assertTrue(lines[3], lines[3].endsWith(",Dune (2021) •"))
        assertEquals("#EXTINF:-1 tvg-id=\"x\",Série S01 E02", lines[5])
        assertEquals("http://iptv.invalid/series/u/p/3003.mp4", lines[6])
        assertEquals("#EXTINF:-1,M6 HD", lines[7])
        assertEquals("http://iptv.invalid/u/p/104", lines[8])
    }

    @Test
    fun `the outline loads like the playlist`() = runBlocking {
        val opener = FakeDocumentOpener(mapOf("content://liste" to outline().first.toByteArray()))
        val loaded = M3uPlaylistLoader(opener).load(PlaylistSource(name = "x", location = SourceLocation.LocalDocument("content://liste")), null, null)
        val kinds = loaded.channels.map { it.kind.name }
        assertEquals(listOf("LIVE", "MOVIE", "SERIES", "LIVE"), kinds)
    }

    @Test
    fun `codes are typed back with dashes and capitals`() {
        val code = PlaylistOutline.newCode()
        assertEquals(PlaylistOutline.CODE_LENGTH, code.length)
        assertEquals(code, PlaylistOutline.normalize(PlaylistOutline.display(code)))
        assertEquals("nixtv-liste-$code", PlaylistOutline.bin(code))
        assertNull(PlaylistOutline.normalize("abc"))
        assertNull(PlaylistOutline.normalize("abcdefg0"))
    }

    @Test
    fun `download writes the gzipped outline`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(200).body(playlist.replace("line.example:8080", "${server.hostName}:${server.port}")).build())
            val url = server.url("/get.php?username=jean42&password=s3cr3t&type=m3u_plus&output=ts").toString()
            val out = ByteArrayOutputStream()
            val count = PlaylistOutline.download(RemoteContentOpener(HttpClientProvider()), source.copy(location = SourceLocation.Remote(url)), null, out)
            assertEquals(4, count)
            val text = GZIPInputStream(out.toByteArray().inputStream()).bufferedReader().readText()
            assertTrue(text.startsWith("#EXTM3U\n#EXTINF:-1 tvg-id=\"TF1.fr\""))
            assertFalse("s3cr3t" in text || "jean42" in text || server.hostName in text)
        }
    }
}
