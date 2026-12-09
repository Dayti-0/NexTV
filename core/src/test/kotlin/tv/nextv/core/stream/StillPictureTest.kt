package tv.nextv.core.stream

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class StillPictureTest {
    private val width = 480
    private val height = 270

    /** Image d'attente : fond bleu (gris moyen) avec un cadre et du texte clairs, toujours la même. */
    private fun slate(noise: Int = 0, seed: Int = 0): ByteArray {
        val random = java.util.Random(seed.toLong())
        return ByteArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val base = if (x in 120..200 && y in 90..180) 200 else if (y in 100..110 && x in 240..420) 230 else 70
            (base + if (noise > 0) random.nextInt(2 * noise + 1) - noise else 0).coerceIn(0, 255).toByte()
        }
    }

    /** Présentatrice : même décor, un petit carré (le visage) qui bouge un peu à chaque seconde. */
    private fun anchor(second: Int): ByteArray {
        val frame = slate()
        val left = 300 + (second % 3) * 6
        for (y in 60 until 100) for (x in left until left + 30) frame[y * width + x] = 150.toByte()
        return frame
    }

    @Test
    fun `a picture that never moves is a waiting screen`() {
        val still = StillPicture(width, height)
        still.reset(0)
        var event: StillPicture.Event? = null
        var second = 1
        while (event == null && second < 40) {
            // Bruit de compression léger : l'image ne bouge pas pour autant.
            event = still.frame(slate(noise = 3, seed = second), second * 1_000L)
            second++
        }
        assertEquals(StillPicture.Event.STILL, event)
        assertTrue(second * 1_000L >= StillPicture.STILL_MILLIS)
        assertFalse(still.watching)
    }

    @Test
    fun `a news anchor moves`() {
        val still = StillPicture(width, height)
        still.reset(0)
        assertNull(still.frame(anchor(1), 1_000))
        assertEquals(StillPicture.Event.MOVING, still.frame(anchor(2), 2_000))
        // Une fois vu bouger : plus rien n'est suivi pour cette version.
        assertNull(still.frame(slate(), 3_000))
        assertFalse(still.watching)
    }

    @Test
    fun `black or plain pictures and late still pictures do not count`() {
        val still = StillPicture(width, height)
        still.reset(0)
        val black = ByteArray(width * height)
        for (second in 1..40) assertNull(still.frame(black, second * 1_000L))
        // Image fixe qui n'arrive qu'après le temps de suivi (pause, mire) : rien.
        for (second in 41..70) assertNull(still.frame(slate(), second * 1_000L))
        assertFalse(still.watching)
        // Nouvelle version : le suivi recommence.
        still.reset(100_000)
        assertTrue(still.watching)
    }
}
