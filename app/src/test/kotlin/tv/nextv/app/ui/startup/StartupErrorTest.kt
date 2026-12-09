package tv.nextv.app.ui.startup

import android.app.Application
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle

/**
 * L'écran d'erreur de chargement d'une playlist donne accès aux Réglages (changer le DNS, voir le serveur trouvé) même
 * quand aucune playlist ne charge : sans ce bouton, la personne restait coincée sur l'écran d'erreur.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class StartupErrorTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the load error screen opens the settings`() {
        var opened = false
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                StartupContent(
                    state = StartupUiState(error = StartupError("Erreur réseau", canContinue = false)),
                    onRetry = {},
                    onContinue = {},
                    onChoosePlaylist = {},
                    onOpenSettings = { opened = true },
                    animate = false,
                )
            }
        }
        compose.onNodeWithText("Réglages").performClick()
        assertTrue(opened)
    }

    @Test
    fun `a lent playlist shows the locked screen, unlock first`() {
        var unlocked = false
        var codes = false
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                StartupContent(
                    state = StartupUiState(locked = LockedPlaylist(1, "Mon abonnement")),
                    onRetry = {},
                    onContinue = {},
                    onChoosePlaylist = {},
                    animate = false,
                    onUnlock = { unlocked = true },
                    onTrialCodes = { codes = true },
                )
            }
        }
        compose.onNodeWithText("Playlist verrouillée").assertExists()
        compose.onNodeWithText("Créer un code d’essai").performClick()
        assertTrue(codes)
        compose.onNodeWithText("Déverrouiller").performClick()
        assertTrue(unlocked)
    }
}
