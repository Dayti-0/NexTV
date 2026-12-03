package tv.nextv.app.ui.startup

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.data.sync.RemoteReceiveState
import tv.nextv.app.ui.phonesetup.PhoneSetupContent
import tv.nextv.app.ui.player.ResumePrompt
import tv.nextv.app.ui.player.ResumePromptCard
import tv.nextv.app.ui.settings.RemoteReceiveContent
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle

/**
 * Écrans affichés en tout premier (appli rouverte par Android après l'avoir fermée en arrière-plan, faute de mémoire :
 * l'écran où l'on était revient seul) : un élément est sélectionné dès l'ouverture, sans appui sur une flèche. Une
 * demande de sélection faite une seule fois échouait sans bruit à la première image (rien de sélectionné).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class OpeningFocusTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun televisionDevice() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
    }

    private fun focusedAtOpening(content: @Composable () -> Unit): String {
        compose.setContent { NexTvTheme(ThemeStyle.NIGHT) { content() } }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        return compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }
    }

    @Test
    fun welcomeOpensOnTheSubscriptionCard() {
        val focused = focusedAtOpening { WelcomeScreen(onAdd = {}, animate = false, onAddFromPhone = {}, onSettings = {}) }
        assertTrue("sélection : $focused", focused.isNotEmpty())
    }

    @Test
    fun phoneSetupOpensOnBack() {
        val focused = focusedAtOpening { PhoneSetupContent(address = "http://192.0.2.1:8080/abc", noNetwork = false, onBack = {}) }
        assertTrue("sélection : $focused", "Retour" in focused)
    }

    @Test
    fun remoteSetupOpensOnBack() {
        val focused = focusedAtOpening { RemoteReceiveContent(RemoteReceiveState.Opening, onBack = {}) }
        assertTrue("sélection : $focused", "Retour" in focused)
    }

    @Test
    fun aStartedFilmOpensOnResume() {
        val focused = focusedAtOpening { ResumePromptCard(ResumePrompt("Film", resumeLabel = null, positionMs = 754_000, startLabel = null), onAnswer = {}) }
        assertTrue("sélection : $focused", "Reprendre à 12:34" in focused)
    }
}
