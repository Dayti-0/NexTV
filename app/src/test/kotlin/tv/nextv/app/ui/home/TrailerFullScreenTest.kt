package tv.nextv.app.ui.home

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle

/**
 * Bande-annonce en plein écran : pendant que YouTube se charge (2 s et plus), l'écran n'est plus tout noir, un rond de
 * chargement le dit (demande du 9/12/2026 : « on peut penser que ça bug »).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class TrailerFullScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aLoadingIndicatorShowsUntilTheVideoAppears() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                TrailerFullScreen("abcdefghijk", "fr", onClose = {})
            }
        }
        compose.waitForIdle()
        // La page de YouTube ne joue rien ici : la vidéo n'apparaît jamais, le chargement reste affiché.
        compose.onNodeWithText("Chargement de la bande-annonce…").assertExists()
    }
}
