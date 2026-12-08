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
}
