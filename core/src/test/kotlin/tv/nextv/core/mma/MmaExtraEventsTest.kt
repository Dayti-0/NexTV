package tv.nextv.core.mma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Galas ajoutés à la main : horaires justes quel que soit le fuseau de l'appareil, carte complète, terminés tout seuls. */
class MmaExtraEventsTest {

    /** 24/12/2026 à 19:00 UTC, 20:00 à Paris. */
    private val start = 1_798_138_800_000L
    private val hour = 60 * 60_000L

    private fun paulDoumbe(now: Long) = MmaExtraEvents.at(now).single { it.id == "extra-paul-doumbe" }

    @Test
    fun paulDoumbeIsThereWithItsTimesAndItsBroadcaster() {
        val event = paulDoumbe(start - hour)
        assertEquals(MmaPromotion.BOXING, event.promotion)
        assertEquals(start, event.startMillis)
        assertTrue(event.timeKnown)
        val main = event.mainEvent!!
        assertEquals("Jake Paul – Cédric Doumbè", main.label)
        assertEquals("Poids lourds-légers", main.weightClass)
        // Entrée sur le ring vers 23:00 (Paris), annoncée à part du début de la soirée.
        assertEquals(start + 3 * hour, event.mainEventMillis)
        assertEquals("DAZN, en paiement à la séance", event.broadcaster)
        assertEquals(5, event.fights.size)
    }

    @Test
    fun itIsLiveDuringTheNightThenFinished() {
        assertFalse(paulDoumbe(start - 1).isLive(start - 1))
        for (hours in 0..5) assertTrue("+$hours h", (start + hours * hour).let { paulDoumbe(it).isLive(it) })
        val end = start + 6 * hour
        assertTrue(paulDoumbe(end).finished)
        assertFalse(paulDoumbe(end).isLive(end))
        // Résultats inconnus : aucun vainqueur affiché.
        paulDoumbe(end).fights.forEach { assertNull(it.label, it.result) }
    }

    @Test
    fun everyExtraEventCanBeShown() {
        val events = MmaExtraEvents.at(0)
        assertEquals(events.size, events.map { it.id }.distinct().size)
        for (event in events) {
            assertTrue(event.name, event.fights.isNotEmpty())
            for (fight in event.fights) {
                assertEquals(fight.label, 2, fight.fighters.size)
                assertTrue(fight.label, fight.startMillis >= event.startMillis && fight.startMillis < event.endMillis)
                fight.fighters.flatMap { listOfNotNull(it.flagUrl, it.photoUrl()) }.forEach { assertTrue(it, it.startsWith("https://")) }
            }
        }
        // Gardé sur l'appareil puis relu : rien ne se perd.
        assertEquals(events, MmaEventsCodec.decode(MmaEventsCodec.encode(events)))
    }
}
