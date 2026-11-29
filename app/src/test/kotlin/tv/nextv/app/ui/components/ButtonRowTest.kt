package tv.nextv.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonRowTest {

    @Test
    fun `buttons that fit stay on one line`() {
        assertEquals(listOf(listOf(0, 1, 2)), buttonLines(listOf(300, 300, 80), maxWidth = 800, gap = 20))
    }

    /** Fiche d'un film (audit de la 3.0) : l'étoile des favoris restait seule sous les trois boutons. */
    @Test
    fun `the last button is never alone on its line`() {
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3)),
            buttonLines(listOf(374, 336, 343, 84), maxWidth = 1168, gap = 20),
        )
    }

    @Test
    fun `a single button per line stays as it is`() {
        assertEquals(listOf(listOf(0), listOf(1)), buttonLines(listOf(500, 500), maxWidth = 600, gap = 20))
    }

    @Test
    fun `a button too wide to join the last one stays above`() {
        assertEquals(listOf(listOf(0, 1), listOf(2)), buttonLines(listOf(200, 500, 300), maxWidth = 720, gap = 20))
    }
}
