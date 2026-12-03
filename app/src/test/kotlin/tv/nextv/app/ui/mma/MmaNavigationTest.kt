package tv.nextv.app.ui.mma

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.ui.guide.GuideChannel
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.mma.MmaEvent
import tv.nextv.core.mma.MmaFight
import tv.nextv.core.mma.MmaFighter
import tv.nextv.core.mma.MmaPromotion
import java.util.Calendar

/**
 * Section MMA à la télécommande : la liste des galas se parcourt d'un bout à l'autre (titres des jours sautés), et la
 * fiche d'un gala s'ouvre sur sa première chaîne puis se parcourt combat par combat sans en sortir.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class MmaNavigationTest {

    @get:Rule
    val compose = createComposeRule()

    private val hour = 60 * 60_000L
    private val noon = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun fight(event: Int, index: Int, main: Boolean) = MmaFight(
        weightClass = "Poids moyens",
        fighters = listOf(MmaFighter("Rouge $event-$index", record = "10-2-0"), MmaFighter("Bleu $event-$index", record = "9-3-0")),
        startMillis = noon,
        mainCard = main,
    )

    /** 20 galas sur deux semaines ; le n° 1 a une carte de 14 combats (4 en carte principale, 10 préliminaires). */
    private val cards = (0 until 20).map { i ->
        val start = noon + i * 17 * hour
        val promotion = MmaPromotion.entries[i % MmaPromotion.entries.size]
        val fights = if (i == 1) (0 until 14).map { fight(i, it, main = it < 4) } else emptyList()
        MmaCard(
            promotion = promotion,
            name = "Gala $i",
            startMillis = start,
            mainCardMillis = start + 2 * hour,
            endMillis = start + 6 * hour,
            event = MmaEvent("$i", promotion, "Gala $i", start, start + 2 * hour, fights),
            channels = (0..(i % 2)).map { c -> GuideChannel(100L + i * 10 + c, "Chaîne $i-$c", null, null, emptyList()) },
        )
    }

    /** Appui envoyé à la fenêtre du dessus (la fiche quand elle est ouverte). */
    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun focusedCard(): Int? = Regex("Gala (\\d+)").find(focused())?.groupValues?.get(1)?.toInt()

    private fun focusedFight(): Int? = Regex("Rouge 1-(\\d+)").find(focused())?.groupValues?.get(1)?.toInt()

    @Test
    fun theWholeListIsReachedAndAnEventSheetIsBrowsedFightByFight() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MmaContent(MmaUiState(loading = false, now = noon - hour, cards = cards), promotion = null, onPromotion = {}, onPlay = {})
            }
        }
        compose.waitForIdle()
        // Entrée dans la liste des galas depuis la colonne des organisations.
        if (focused().isEmpty()) press(Key.DirectionDown)
        repeat(3) { if (focusedCard() == null) press(Key.DirectionRight) }
        assertEquals(focused(), 0, focusedCard())
        repeat(19) { step ->
            press(Key.DirectionDown)
            assertEquals("↓ n° ${step + 1} : ${focused()}", step + 1, focusedCard())
        }
        repeat(19) { step ->
            press(Key.DirectionUp)
            assertEquals("↑ n° ${step + 1} : ${focused()}", 18 - step, focusedCard())
        }

        // Fiche du gala n° 1 (appui long) : sélection sur sa première chaîne.
        compose.onNodeWithText("Gala 1").performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue("fiche ouverte sans sélection sur la première chaîne : ${focused()}", "Chaîne 1-0" in focused())
        // ↓ jusqu'au dernier combat : chaque appui passe au combat suivant, la sélection reste dans la fiche.
        var guard = 0
        while (focusedFight() == null && guard++ < 4) press(Key.DirectionDown)
        assertEquals(focused(), 0, focusedFight())
        repeat(13) { step ->
            press(Key.DirectionDown)
            assertEquals("↓ combat n° ${step + 1} : ${focused()}", step + 1, focusedFight())
        }
        press(Key.DirectionDown)
        assertEquals("↓ au bout de la carte : ${focused()}", 13, focusedFight())
        repeat(13) { step ->
            press(Key.DirectionUp)
            assertEquals("↑ combat n° ${step + 1} : ${focused()}", 12 - step, focusedFight())
        }
        // Retour : fiche fermée, la sélection revient dans la liste des galas.
        press(Key.Back)
        assertTrue("sélection perdue après la fiche : ${focused()}", focusedCard() != null)
    }

    @Test
    fun aCardWithFightsOfTheSameNamesOpens() {
        // Combats pas encore annoncés (« TBA – TBA ») : deux lignes de même clé fermaient l'appli à l'ouverture de la fiche.
        val tba = MmaFight("Poids moyens", listOf(MmaFighter("TBA"), MmaFighter("TBA")), noon, mainCard = true)
        val event = MmaEvent("tba", MmaPromotion.UFC, "Gala TBA", noon + hour, noon + 3 * hour, listOf(tba, tba, tba.copy(mainCard = false), tba.copy(mainCard = false)))
        val card = MmaCard(
            MmaPromotion.UFC, "Gala TBA", noon + hour, noon + 3 * hour, noon + 6 * hour, event = event,
            channels = listOf(GuideChannel(7, "Chaîne TBA", null, null, emptyList())),
        )
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MmaContent(MmaUiState(loading = false, now = noon, cards = listOf(card)), promotion = null, onPromotion = {}, onPlay = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Gala TBA").performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue("fiche ouverte sans sélection sur sa chaîne : ${focused()}", "Chaîne TBA" in focused())
        repeat(4) { press(Key.DirectionDown) }
        assertTrue("sélection perdue dans la fiche : ${focused()}", "TBA" in focused())
    }
}
