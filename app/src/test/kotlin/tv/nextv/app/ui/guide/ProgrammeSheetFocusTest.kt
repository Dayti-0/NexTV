package tv.nextv.app.ui.guide

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle

/**
 * Fiche d'un programme (fenêtre à part) : la sélection est sur « Regarder » dès l'ouverture (programme en cours), sur
 * « Revoir » pour un programme passé qui a un replay. Un OK suffit alors, sans chercher la sélection.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class ProgrammeSheetFocusTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = 1_795_000_000_000L
    private val hour = 3_600_000L
    private val channel = GuideChannel(1, "Chaîne 1", "1", null, emptyList(), catchupDays = 7)

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun open(programme: GuideProgramme) {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                ProgrammeSheet(channel, programme, now, onWatch = {}, onDismiss = {}, onReplay = {})
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    @Test
    fun aLiveProgrammeOpensOnWatch() {
        open(GuideProgramme("Journal", now - hour, now + hour))
        assertTrue("sélection : ${focused()}", "Regarder" in focused())
    }

    @Test
    fun aPastProgrammeOpensOnReplay() {
        open(GuideProgramme("Journal", now - 3 * hour, now - 2 * hour))
        assertTrue("sélection : ${focused()}", "Revoir" in focused())
    }
}
