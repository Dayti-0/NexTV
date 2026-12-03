package tv.nextv.app.ui.football

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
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
import tv.nextv.core.football.Competition
import java.util.Calendar

/**
 * Section Foot à la télécommande sur une semaine de matchs : la liste se parcourt d'un bout à l'autre sans perdre la
 * sélection (un match par appui), et la fiche d'un match s'ouvre sur sa première chaîne.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class FootballNavigationTest {

    @get:Rule
    val compose = createComposeRule()

    private val minute = 60_000L
    private val noon = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val competitions = Competition.entries.filter { it.followed }

    /** 30 matchs sur une semaine, de toutes les compétitions suivies, chacun sur une à trois chaînes. */
    private val matches = (0 until 30).map { i ->
        val channels = (0..(i % 3)).map { c -> GuideChannel(1_000L + i * 10 + c, "Chaîne $i-$c", null, null, emptyList()) }
        FootballMatch(
            competition = competitions[i % competitions.size],
            home = "Domicile $i",
            away = "Extérieur $i",
            kickoffMillis = noon + i * 5 * 60 * minute,
            endMillis = noon + i * 5 * 60 * minute + 115 * minute,
            channel = channels.first(),
            channels = channels,
            otherChannels = channels.size - 1,
        )
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun focusedMatch(): Int? = Regex("Domicile (\\d+)").find(focused())?.groupValues?.get(1)?.toInt()

    @Test
    fun theWholeWeekIsReachedAndAMatchSheetOpensOnItsFirstChannel() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                FootballContent(FootballUiState(loading = false, now = noon, matches = matches), competition = null, onCompetition = {}, onPlay = {})
            }
        }
        compose.waitForIdle()
        // Entrée dans la liste des matchs depuis la liste des compétitions.
        if (focused().isEmpty()) press(Key.DirectionDown)
        repeat(3) { if (focusedMatch() == null) press(Key.DirectionRight) }
        assertEquals(focused(), 0, focusedMatch())
        // Jusqu'au dernier match, puis retour au premier : chaque appui passe au match voisin.
        repeat(29) { step ->
            press(Key.DirectionDown)
            assertEquals("↓ n° ${step + 1} : ${focused()}", step + 1, focusedMatch())
        }
        repeat(29) { step ->
            press(Key.DirectionUp)
            assertEquals("↑ n° ${step + 1} : ${focused()}", 28 - step, focusedMatch())
        }
        // Fiche du match n° 2 (trois chaînes ; appui long) : la sélection est sur sa première chaîne.
        compose.onNodeWithText("Domicile 2 – Extérieur 2").performTouchInput { longClick() }
        compose.waitForIdle()
        assertTrue("fiche ouverte sans sélection sur la première chaîne : ${focused()}", "Chaîne 2-0" in focused())
    }
}
