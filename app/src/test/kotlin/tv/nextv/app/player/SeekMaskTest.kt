package tv.nextv.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Film lu par VLC : la position demandée est montrée tant que VLC ne l'a pas atteinte (appuis rapides sur +10 s). */
class SeekMaskTest {
    private var now = 0L
    private val mask = SeekMask { now }

    @Test
    fun quickSeeksAddUpUntilVlcGetsThere() {
        assertEquals(10_000L, mask.position(10_000))
        // +10 s : VLC donne encore 10 s, la position demandée est montrée.
        mask.seek(20_000)
        assertEquals(20_000L, mask.position(10_000))
        // +10 s de nouveau, depuis la position demandée (pas depuis l'ancienne).
        mask.seek(mask.position(10_000) + 10_000)
        assertEquals(30_000L, mask.position(10_100))
        // VLC arrive : sa position fait foi, et la suite aussi.
        now += 500
        assertEquals(30_400L, mask.position(30_400))
        assertEquals(31_000L, mask.position(31_000))
    }

    @Test
    fun vlcPositionWinsAfterAWhile() {
        mask.seek(600_000)
        now += 1_000
        assertEquals(600_000L, mask.position(5_000))
        // Déplacement jamais fait (flux qui ne le permet pas) : la vraie position revient.
        now += 4_000
        assertEquals(5_000L, mask.position(5_000))
        assertEquals(6_000L, mask.position(6_000))
    }

    @Test
    fun clearedForANewFilm() {
        mask.seek(120_000)
        mask.clear()
        assertEquals(0L, mask.position(0))
    }
}
