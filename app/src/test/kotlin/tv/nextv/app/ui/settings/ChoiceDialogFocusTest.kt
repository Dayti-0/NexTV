package tv.nextv.app.ui.settings

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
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
 * Fenêtre de choix des réglages : la sélection est posée sur le choix en cours, pas sur le premier (un OK de trop
 * changeait sinon le réglage). Le contenu d'une fenêtre n'existe qu'une image après son ouverture.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class ChoiceDialogFocusTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theCurrentChoiceIsSelectedWhenTheDialogOpens() {
        val choices = (1..12).map { Choice("k$it", "Choix $it") }
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                ChoiceDialog(title = "Qualité visée", choices = choices, selected = "k7", onSelect = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        val focused = compose.onAllNodes(isFocused() and hasText("Choix 7", substring = true), useUnmergedTree = false).fetchSemanticsNodes()
        val any = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        assertTrue("choix sélectionné : $any", focused.isNotEmpty())
    }
}
