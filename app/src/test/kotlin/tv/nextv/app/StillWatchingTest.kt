package tv.nextv.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillWatchingTest {

    private val fireOs7 = 28
    private val fourHours = 4 * 60 * 60_000L

    /** Fire TV, 29/11/2026 à 11 h 51 : « Vous regardez toujours ? » après 4 h sans touche, enregistrement en cours. */
    @Test
    fun `sent home by Amazon after hours without a key during a recording - NixTV comes back`() {
        assertTrue(StillWatching.shouldComeBack(fireOs7, recording = true, screenOn = true, idleMillis = fourHours))
    }

    @Test
    fun `left by the user or without a recording - nothing`() {
        // Une touche il y a 10 min : c'est l'utilisateur qui est allé ailleurs.
        assertFalse(StillWatching.shouldComeBack(fireOs7, recording = true, screenOn = true, idleMillis = 10 * 60_000L))
        assertFalse(StillWatching.shouldComeBack(fireOs7, recording = false, screenOn = true, idleMillis = fourHours))
        // Appareil mis en veille (télé éteinte) : il reste en veille.
        assertFalse(StillWatching.shouldComeBack(fireOs7, recording = true, screenOn = false, idleMillis = fourHours))
        // Android 10 et après : ouvrir un écran depuis l'arrière-plan est interdit.
        assertFalse(StillWatching.shouldComeBack(29, recording = true, screenOn = true, idleMillis = fourHours))
    }
}
