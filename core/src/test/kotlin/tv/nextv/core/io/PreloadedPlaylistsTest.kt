package tv.nextv.core.io

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.nextv.core.error.SourceError
import tv.nextv.core.error.SourceException
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.RequestPurpose
import tv.nextv.core.source.M3uPlaylistLoader
import tv.nextv.core.source.gzip
import java.util.zip.GZIPInputStream

/**
 * Playlist jointe à un code d'essai : chez un ami (10/12/2026), le serveur du fournisseur coupait la connexion avant
 * d'envoyer la playlist ; la télé qui prête la joint au code, et le premier chargement la lit sans ce serveur.
 */
class PreloadedPlaylistsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val url = "http://fournisseur.test:8080/get.php?username=moi&password=secret&type=m3u_plus"
    private val text = "#EXTM3U\n#EXTINF:-1 group-title=\"FR\",TF1\nhttp://fournisseur.test:8080/moi/secret/1\n" +
        "#EXTINF:-1 group-title=\"FR\",France 2\nhttp://fournisseur.test:8080/moi/secret/2\n"

    /** Serveur du fournisseur qui coupe toujours la connexion. */
    private class CuttingServer : ContentOpener {
        var opened = 0
        override fun supports(location: SourceLocation) = location is SourceLocation.Remote
        override suspend fun open(location: SourceLocation, request: OpenRequest): OpenedContent {
            opened++
            throw SourceException(SourceError.Network("SocketException", SourceError.Cut.RESET))
        }
    }

    /** Serveur qui donne [body]. */
    private class Server(private val body: ByteArray) : ContentOpener {
        override fun supports(location: SourceLocation) = location is SourceLocation.Remote
        override suspend fun open(location: SourceLocation, request: OpenRequest) = OpenedContent(body.inputStream())
    }

    @Test
    fun `the playlist is packed small, and a page that is not a playlist is not`() {
        val packed = PreloadedPlaylists.compress(text.toByteArray().inputStream())
        assertNotNull(packed)
        assertEquals(text, GZIPInputStream(packed!!.inputStream()).readBytes().toString(Charsets.UTF_8))
        // Déjà compressée par le serveur : relue puis recompressée.
        assertNotNull(PreloadedPlaylists.compress(gzip(text).inputStream()))
        assertNull(PreloadedPlaylists.compress("<html>Bloqué</html>".toByteArray().inputStream()))
    }

    @Test
    fun `the lending tv packs the playlist from its server`() = runBlocking {
        val source = PlaylistSource(name = "Abonnement", location = SourceLocation.Remote(url))
        val packed = PreloadedPlaylists.pack(Server(text.toByteArray()), source, credentials = null)
        assertEquals(text, GZIPInputStream(packed!!.inputStream()).readBytes().toString(Charsets.UTF_8))
    }

    @Test
    fun `the first load reads the attached playlist without the provider server, once`() = runBlocking {
        val preloaded = PreloadedPlaylists(folder.newFolder("listes"))
        preloaded.put(url, PreloadedPlaylists.compress(text.toByteArray().inputStream())!!)
        val server = CuttingServer()
        val loader = M3uPlaylistLoader(PreloadedContentOpener(server, preloaded))
        val source = PlaylistSource(name = "Essai NixTV", location = SourceLocation.Remote(url))

        val playlist = loader.load(source, credentials = null)
        assertEquals(listOf("TF1", "France 2"), playlist.channels.map { it.name })
        assertEquals(0, server.opened)
        // Lue jusqu'au bout : effacée, les actualisations suivantes demandent au serveur.
        assertNull(preloaded.find(url))
        val error = try {
            loader.load(source, credentials = null)
            null
        } catch (e: SourceException) {
            e.error
        }
        assertTrue(error is SourceError.Network)
        assertTrue(server.opened > 0)
    }

    @Test
    fun `an old attached playlist is forgotten`() {
        var now = 1_000_000_000L
        val directory = folder.newFolder("listes")
        val preloaded = PreloadedPlaylists(directory, maxAgeMillis = 1_000, clock = { now })
        preloaded.put(url, byteArrayOf(1, 2, 3))
        directory.listFiles()!!.forEach { it.setLastModified(now) }
        assertNotNull(preloaded.find(url))
        now += 2_000
        assertNull(preloaded.find(url))
    }

    @Test
    fun `only playlists use the attached list`() = runBlocking {
        val preloaded = PreloadedPlaylists(folder.newFolder("listes"))
        preloaded.put(url, byteArrayOf(1))
        val server = CuttingServer()
        try {
            PreloadedContentOpener(server, preloaded).open(SourceLocation.Remote(url), OpenRequest(RequestPurpose.EPG))
        } catch (e: SourceException) {
            // Le guide passe par le serveur.
        }
        assertEquals(1, server.opened)
    }
}
