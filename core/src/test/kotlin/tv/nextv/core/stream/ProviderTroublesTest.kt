package tv.nextv.core.stream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderTroublesTest {

    private var now = 1_000_000L
    private val troubles = ProviderTroubles { now }

    @Test
    fun `two channels that do not open put the provider aside for a while`() {
        troubles.failed(1, "tf1")
        assertFalse(troubles.down(1))
        // La même chaîne deux fois : c'est la chaîne.
        troubles.failed(1, "tf1")
        assertFalse(troubles.down(1))
        troubles.failed(1, "m6")
        assertTrue(troubles.down(1))
        assertFalse(troubles.down(2))
        now += ProviderTroubles.TROUBLE_MILLIS
        assertFalse(troubles.down(1))
        // Longtemps après : le compte repart de zéro.
        troubles.failed(1, "w9")
        assertFalse(troubles.down(1))
    }

    @Test
    fun `a channel that plays puts the provider back first`() {
        troubles.failed(1, "tf1")
        troubles.failed(1, "m6")
        assertTrue(troubles.down(1))
        troubles.played(1)
        assertFalse(troubles.down(1))
        troubles.failed(1, "tf1")
        assertFalse(troubles.down(1))
    }
}
