package tv.nextv.core.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.math.sin

class StillPictureTest {
    private val width = 480
    private val height = 270

    /** Image point par point (luminosité de 0 à 255), avec un léger bruit de compression. */
    private fun picture(seed: Int = 0, noise: Int = 2, level: (x: Int, y: Int) -> Int): ByteArray {
        val random = java.util.Random(seed.toLong())
        return ByteArray(width * height) { i ->
            (level(i % width, i / width) + random.nextInt(2 * noise + 1) - noise).coerceIn(0, 255).toByte()
        }
    }

    /**
     * Écran d'attente comme celui d'Atlas : un dessin à gauche, [lines] lignes de texte clair ([shift] : ailleurs dans l'image).
     * [wave] : ampleur du fond qui ondule d'une seconde à l'autre (0 : fond fixe).
     */
    private fun card(second: Int, wave: Int = 0, lines: Int = 6, shift: Int = 0, seed: Int = second): ByteArray = picture(seed) { x, y ->
        val line = (y - 90 - shift) / 14
        val inText = x in 180..370 && y >= 90 + shift && line < lines && (y - 90 - shift) % 14 < 7
        // Lettres : traits verticaux de deux points, différents d'une ligne à l'autre.
        val ink = inText && (x * (line + 3) / 5) % 5 < 2
        val frame = (x in 80..150 && y in 115..185) && (x < 84 || x > 146 || y < 119 || y > 181)
        when {
            ink || frame -> 215
            else -> (60 + 30.0 * x / width + wave * sin(x / 60.0 + y / 90.0 + second * 1.1)).roundToInt()
        }
    }

    /** Plan de télévision : décor détaillé partout, et une présentatrice qui bouge un peu à chaque seconde. */
    private fun studio(second: Int): ByteArray = picture(second) { x, y ->
        val left = 200 + (second % 4) * 5
        if (x in left..left + 60 && y in 60..160) 120 + ((x - left) * 7 + y * 3) % 90 else 60 + (x / 6 * 31 + y / 6 * 17) % 120
    }

    /** Images données une par seconde à partir de [from] ; le premier évènement et la seconde où il arrive. */
    private fun StillPicture.watch(from: Int, seconds: Int, image: (Int) -> ByteArray): Pair<StillPicture.Event, Int>? {
        for (second in from until from + seconds) frame(image(second), second * 1_000L)?.let { return it to second - from }
        return null
    }

    @Test
    fun `the waiting screen of a provider is found after a few seconds`() {
        val still = StillPicture(width, height)
        still.reset(0, "DAZN 1")
        val (event, after) = checkNotNull(still.watch(1, 40) { card(it) })
        assertEquals(StillPicture.Event.STILL, event)
        assertTrue("$after s", after * 1_000L in StillPicture.CARD_MILLIS..StillPicture.CARD_MILLIS + 1_000)
        assertNotNull(still.card)
        assertEquals(StillPicture.Status.WAITING_SCREEN, still.status(20_000))
    }

    /** « Quand c'est sur cette page, ça change pas de chaîne » : le fond de l'écran bouge, son texte non. */
    @Test
    fun `a moving background does not make it a channel`() {
        for (wave in listOf(6, 20, 45)) {
            val still = StillPicture(width, height)
            still.reset(0, "DAZN 1")
            val (event, after) = checkNotNull(still.watch(1, 40) { card(it, wave) })
            assertEquals("fond $wave", StillPicture.Event.STILL, event)
            assertTrue("fond $wave : $after s", after <= 9)
        }
    }

    @Test
    fun `the same waiting screen on the next channels is found at once`() {
        val saved = ArrayList<List<String>>()
        val cards = WaitingCards { saved += it }
        val first = StillPicture(width, height, cards)
        first.reset(0, "DAZN 1")
        assertEquals(StillPicture.Event.STILL, first.watch(1, 20) { card(it) }?.first)
        val second = StillPicture(width, height, cards)
        second.reset(100_000, "DAZN Event 2")
        val (event, after) = checkNotNull(second.watch(101, 20) { card(it, wave = 20) })
        assertEquals(StillPicture.Event.STILL, event)
        assertEquals(1, after)
        assertEquals(first.card, second.card)
        // Vu sur DAZN seulement : ce peut être le sien (« reprise dans un instant »), rien n'est encore gardé.
        assertFalse(cards.hasProviders)
        assertTrue(saved.isEmpty())
        // Vu aussi sur une chaîne sans rapport : c'est celui du fournisseur.
        val third = StillPicture(width, height, cards)
        third.reset(150_000, "CANAL+ FOOT")
        assertEquals(StillPicture.Event.STILL to 1, third.watch(151, 20) { card(it) })
        assertTrue(cards.isProviders(checkNotNull(third.card)))
        assertEquals(1, saved.single().size)
        // Au lancement suivant de l'application : reconnu dès la première chaîne.
        val later = StillPicture(width, height, WaitingCards(saved.single()))
        later.reset(0, "TF1")
        assertEquals(StillPicture.Event.STILL to 1, later.watch(1, 20) { card(it) })
        // Un autre écran (celui de la chaîne, « le combat commence bientôt ») n'est pas pris pour lui.
        val other = StillPicture(width, height, cards)
        other.reset(200_000, "DAZN 3")
        assertTrue(checkNotNull(other.watch(201, 20) { card(it, lines = 9, shift = -60) }).second >= 8)
        assertFalse(other.card == second.card)
    }

    @Test
    fun `a channel that moves is a channel`() {
        val still = StillPicture(width, height)
        still.reset(0)
        assertNull(still.frame(studio(1), 1_000))
        assertEquals(StillPicture.Event.MOVING, still.frame(studio(2), 2_000))
        assertEquals(StillPicture.Status.MOVING, still.status(2_000))
        // Ensuite, plus rien à chercher : aucun écran de fournisseur n'est connu.
        assertFalse(still.wants(5_000))
        // Un tableau de résultats fixe pendant vingt secondes n'est pas l'écran d'attente du fournisseur.
        assertNull(still.watch(10, 60) { if (it in 20..40) card(20, lines = 8, shift = -50, seed = it) else studio(it) })
    }

    @Test
    fun `a countdown is not a waiting screen`() {
        val still = StillPicture(width, height)
        still.reset(0)
        // Chiffres des secondes, assez grands, qui changent sous le texte.
        val (event, _) = checkNotNull(
            still.watch(1, 20) { second ->
                card(second).also { frame ->
                    for (y in 200 until 232) for (x in 240 until 264) {
                        if ((x / 4 * (second % 10 + 2) + y / 4) % 3 == 0) frame[y * width + x] = 230.toByte()
                    }
                }
            },
        )
        assertEquals(StillPicture.Event.MOVING, event)
    }

    @Test
    fun `any other still picture takes longer`() {
        val still = StillPicture(width, height)
        still.reset(0)
        val (event, after) = checkNotNull(still.watch(1, 40) { studio(4) })
        assertEquals(StillPicture.Event.STILL, event)
        assertTrue("$after s", after * 1_000L >= StillPicture.STILL_MILLIS)
        assertNull(still.card)
    }

    @Test
    fun `the provider's waiting screen in the middle of a programme`() {
        val saved = ArrayList<List<String>>()
        val known = WaitingCards { saved += it }
        for (channel in listOf("DAZN 1", "Canal+")) {
            StillPicture(width, height, known).run {
                reset(0, channel)
                assertEquals(StillPicture.Event.STILL, watch(1, 20) { card(it) }?.first)
            }
        }
        val still = StillPicture(width, height, known)
        still.reset(0, "DAZN 1")
        assertEquals(StillPicture.Event.MOVING, still.watch(1, 5) { studio(it) }?.first)
        // Une image de temps en temps suffit.
        assertFalse(still.wants(3_000))
        assertTrue(still.wants(6_000))
        // Source coupée chez le fournisseur : son écran remplace la chaîne.
        val (event, after) = checkNotNull(still.watch(60, 40) { card(it, wave = 10) })
        assertEquals(StillPicture.Event.LOST, event)
        assertTrue("$after s", after in 5..12)
        // La chaîne revient d'elle-même : signalé aussi, et tout recommence.
        assertEquals(StillPicture.Event.MOVING, still.watch(120, 20) { studio(it) }?.first)
        assertEquals(StillPicture.Status.MOVING, still.status(140_000))
    }

    /** Entre deux combats, DAZN montre son propre écran pendant plusieurs minutes : on y reste. */
    @Test
    fun `the broadcaster's own break screen is not left`() {
        val cards = WaitingCards()
        for (channel in listOf("DAZN 1 Paul – Doumbè", "DAZN 2 Paul – Doumbè", "PPV 1 Paul – Doumbè")) {
            StillPicture(width, height, cards).run {
                reset(0, channel)
                assertEquals(StillPicture.Event.STILL, watch(1, 20) { card(it) }?.first)
            }
        }
        val still = StillPicture(width, height, cards)
        still.reset(0, "DAZN 1 Paul – Doumbè")
        assertEquals(StillPicture.Event.MOVING, still.watch(1, 5) { studio(it) }?.first)
        assertNull(still.watch(60, 300) { card(it) })
    }

    @Test
    fun `black or plain pictures do not count`() {
        val still = StillPicture(width, height)
        still.reset(0)
        val black = ByteArray(width * height)
        assertNull(still.watch(1, 60) { black })
        // Que du noir : l'appareil ne laisse pas lire l'écran, inutile d'insister.
        assertEquals(StillPicture.Status.UNREADABLE, still.status(61_000))
        assertFalse(still.wants(65_000))
        still.reset(100_000)
        assertNull(still.watch(101, 20) { picture(it) { _, _ -> 90 } })
        // Aucune image reçue : l'appareil ne laisse pas lire l'écran.
        still.reset(200_000)
        assertEquals(StillPicture.Status.WATCHING, still.status(201_000))
        assertEquals(StillPicture.Status.UNREADABLE, still.status(220_000))
        still.stop()
        assertNull(still.status(230_000))
        assertFalse(still.wants(230_000))
    }

    @Test
    fun `text on a black background counts`() {
        val still = StillPicture(width, height)
        still.reset(0)
        val (event, _) = checkNotNull(still.watch(1, 20) { second -> picture(second, noise = 0) { x, y -> if (y in 120..127 && x in 100..380 && x % 5 < 2 || y in 140..147 && x in 100..380 && x % 7 < 3) 200 else 0 } })
        assertEquals(StillPicture.Event.STILL, event)
    }
}
