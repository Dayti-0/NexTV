package tv.nextv.core.mma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Calendrier des galas gardé sur l'appareil : relu tel quel. */
class MmaEventsCodecTest {

    @Test
    fun eventsAreReadBackUnchanged() {
        val events = listOf(
            MmaEvent(
                id = "600056",
                promotion = MmaPromotion.UFC,
                name = "UFC Fight Night: Adesanya vs. Magomedov",
                startMillis = 1_795_000_000_000L,
                mainCardMillis = 1_795_010_800_000L,
                fights = listOf(
                    MmaFight(
                        weightClass = "Poids moyens",
                        fighters = listOf(
                            MmaFighter("Israel Adesanya", "I. Adesanya", "Nigeria", "https://a.espncdn.com/flag.png", "24-4-0", "3022677"),
                            MmaFighter("Shara Magomedov", record = "14-0-0"),
                        ),
                        startMillis = 1_795_015_000_000L,
                        mainCard = true,
                        result = MmaResult(winner = 1, round = 2, clock = "3:12", decision = false),
                    ),
                    MmaFight(null, listOf(MmaFighter("A"), MmaFighter("B", nickname = "Le Fauve", photo = "https://ares/photo.jpg")), 1_795_001_000_000L, mainCard = false, live = true),
                ),
                finished = false,
                venue = "Paris, Accor Arena",
            ),
            MmaEvent("sherdog-1", MmaPromotion.KSW, "KSW 124", 1_795_100_000_000L, null, emptyList(), finished = true, timeKnown = false, broadcaster = "KSW TV"),
        )
        assertEquals(events, MmaEventsCodec.decode(MmaEventsCodec.encode(events)))
    }

    @Test
    fun unreadableTextGivesNothing() {
        assertNull(MmaEventsCodec.decode("{coupé"))
    }
}
