package tv.nextv.app.player

import android.app.Application
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.data.settings.AdMusicLevel
import java.io.File
import java.time.Duration

/** Musique des pubs : elle démarre et s'arrête avec la page de pubs, sans planter (radio injoignable ici). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AdMusicPlayerTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `starts with the break and fades out with the programme`() {
        val music = AdMusicPlayer(context)
        music.start(AdMusicPlayer.Source.Radio(AdRadios.of("fip")))
        assertTrue(music.playing)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        music.stop()
        assertFalse(music.playing)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        // Musique de l'appareil (fichier illisible ici : passe au suivant sans planter).
        val file = File(context.filesDir, "a.mp3").apply { writeBytes(ByteArray(1_000)) }
        music.start(AdMusicPlayer.Source.Tracks(listOf(file, file)))
        assertTrue(music.playing)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        music.stop()
        music.release()
        assertFalse(music.playing)
    }

    @Test
    fun `music stays a background sound and follows the chosen level`() {
        val music = AdMusicPlayer(context)
        music.start(AdMusicPlayer.Source.Radio(AdRadios.of("fip")))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(0.2f, music.volume, 0.001f)
        // Niveau changé pendant la musique : appliqué en fondu.
        music.level = AdMusicLevel.next(20) / 100f
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(0.35f, music.volume, 0.001f)
        music.release()
    }

    @Test
    fun `levels cycle and unknown values fall back to the background level`() {
        assertEquals(listOf(20, 35, 60, 10), AdMusicLevel.LEVELS.map(AdMusicLevel::next))
        assertEquals(20, AdMusicLevel.of(null))
        assertEquals(20, AdMusicLevel.of(80))
    }

    @Test
    fun `radios are known by their key, the first by default`() {
        assertEquals("FIP Jazz", AdRadios.of("fip_jazz").name)
        assertEquals("FIP", AdRadios.of(null).name)
        assertEquals("FIP", AdRadios.of("inconnue").name)
    }

    @Test
    fun `every ad radio has its own key`() {
        // Deux radios de même clé fermaient la fenêtre du choix de la radio (Réglages › Son).
        val keys = AdRadios.all.map { it.key }
        assertEquals(keys.groupBy { it }.filterValues { it.size > 1 }.keys.toString(), keys.size, keys.toSet().size)
    }

    /** Clé USB retirée, fichiers abîmés : un tour des morceaux, puis plus rien (ils étaient rouverts en boucle). */
    @Test
    fun `unreadable tracks are tried once each and again at the next break`() {
        val music = AdMusicPlayer(context)
        val files = listOf("b.mp3", "c.mp3").map { File(context.filesDir, it).apply { writeBytes(ByteArray(1_000)) } }
        fun awaitStopped() {
            // L'horloge de l'essai n'avance pas seule, et le lecteur relève ses erreurs à intervalles réguliers.
            val deadline = System.nanoTime() + 15_000_000_000L
            while (!music.stopped && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                Thread.sleep(20)
            }
            assertTrue("morceaux illisibles rouverts sans fin", music.stopped)
        }
        music.start(AdMusicPlayer.Source.Tracks(files))
        assertFalse(music.stopped)
        awaitStopped()
        assertTrue(music.failed)
        music.stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        // Pub suivante : nouvel essai.
        music.start(AdMusicPlayer.Source.Tracks(files))
        assertFalse(music.stopped)
        music.release()
    }
}
