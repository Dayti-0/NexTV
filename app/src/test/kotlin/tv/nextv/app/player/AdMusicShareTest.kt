package tv.nextv.app.player

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

/** Musique des pubs envoyée depuis le téléphone, par la petite page du réseau de la maison. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdMusicShareTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `without the code, the phone gets nothing`() {
        AdMusicShare.open(AdMusicLibrary(folder.newFolder("music")), host = "127.0.0.1")!!.use { share ->
            val wrong = URL(share.address.substringBeforeLast('/').substringBeforeLast('/') + "/autre/x.mp3").openConnection() as HttpURLConnection
            assertEquals(404, wrong.responseCode)
        }
    }

    @Test
    fun `music is sent from the phone to the device`() {
        val music = AdMusicLibrary(folder.newFolder("music"))
        AdMusicShare.open(music, host = "127.0.0.1")!!.use { share ->
            assertTrue(URL(share.address).openStream().use { it.readBytes().decodeToString() }.contains("Envoyer vers la télé"))
            fun put(name: String, bytes: ByteArray): Int {
                val connection = URL(share.address + "musique/" + java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")).openConnection() as HttpURLConnection
                connection.requestMethod = "PUT"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                return connection.responseCode
            }
            val song = ByteArray(300_000) { (it % 251).toByte() }
            assertEquals(200, put("Mon morceau prefere.mp3", song))
            // Pas un morceau de musique, ou un chemin : refusé.
            assertEquals(400, put("photo.jpg", ByteArray(10)))
            assertEquals(400, put("../../evil.mp3", ByteArray(0)))
            assertEquals(1, share.received)
        }
        val tracks = music.tracks()
        assertEquals(listOf("Mon morceau prefere.mp3"), tracks.map { it.name })
        assertEquals(300_000L, tracks.single().length())
        assertEquals(1, music.count.value)
        music.deleteUploads()
        assertEquals(0, music.count.value)
    }

    @Test
    fun `a badly written name is refused and the page keeps answering`() {
        AdMusicShare.open(AdMusicLibrary(folder.newFolder("music")), host = "127.0.0.1")!!.use { share ->
            val connection = URL(share.address + "musique/%zz.mp3").openConnection() as HttpURLConnection
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(0)
            connection.outputStream.close()
            assertEquals(400, connection.responseCode)
            // Adresse recopiée sans la barre de la fin : la page envoie quand même au bon endroit.
            val page = URL(share.address.dropLast(1)).openStream().use { it.readBytes().decodeToString() }
            val code = share.address.dropLast(1).substringAfterLast('/')
            assertTrue(page, page.contains("fetch('/$code/musique/'"))
        }
    }

    @Test
    fun `a transfer cut in the middle leaves nothing behind`() {
        val uploads = folder.newFolder("music")
        val music = AdMusicLibrary(uploads)
        AdMusicShare.open(music, host = "127.0.0.1")!!.use { share ->
            val url = URL(share.address)
            java.net.Socket(url.host, url.port).use { phone ->
                phone.soTimeout = 10_000
                phone.getOutputStream().apply {
                    write("PUT ${url.path}musique/coupe.mp3 HTTP/1.1\r\nContent-Length: 1000\r\n\r\n".toByteArray())
                    write(ByteArray(10))
                    flush()
                }
                phone.shutdownOutput()
                assertTrue(phone.getInputStream().bufferedReader().readLine().contains("400"))
            }
            assertEquals(0, share.received)
        }
        assertEquals(emptyList<String>(), uploads.list().orEmpty().toList())
    }

    @Test
    fun `a very long name is shortened but keeps its extension`() {
        val music = AdMusicLibrary(folder.newFolder("music"))
        for (letter in listOf("a", "é", "\uD83C\uDFB5")) {
            val name = music.target(letter.repeat(300) + ".mp3")!!.name
            assertTrue(name, name.endsWith("$letter.mp3"))
            assertTrue(name, name.toByteArray().size <= 200)
        }
        assertEquals("Court.flac", music.target("Court.flac")!!.name)
    }
}
