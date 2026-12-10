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
import tv.nextv.app.ui.common.describe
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

    /** Serveur qui tarde à répondre : l'écran dit qu'il attend le serveur, et depuis combien de temps (au lieu de « 2 % » seul). */
    @Test
    fun `waiting for the playlist server is shown with its duration`() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                StartupContent(
                    state = StartupUiState(percent = 2, step = StartupStep.PLAYLIST, playlistName = "Essai NixTV", waitingSeconds = 75),
                    onRetry = {},
                    onContinue = {},
                    onChoosePlaylist = {},
                    animate = false,
                )
            }
        }
        compose.onNodeWithText("En attente du serveur de la playlist… 1 min 15 s").assertExists()
    }

    /** Téléchargement en cours : reçu, taille totale et vitesse. */
    @Test
    fun `the playlist download shows its size and speed`() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                StartupContent(
                    state = StartupUiState(
                        percent = 20,
                        step = StartupStep.PLAYLIST,
                        playlistName = "Essai NixTV",
                        bytesReceived = 12_000_000,
                        bytesTotal = 43_000_000,
                        bytesPerSecond = 250_000,
                    ),
                    onRetry = {},
                    onContinue = {},
                    onChoosePlaylist = {},
                    animate = false,
                )
            }
        }
        compose.onNode(androidx.compose.ui.test.hasText(" sur ", substring = true).and(androidx.compose.ui.test.hasText("/s", substring = true)))
            .assertExists()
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

    /** Connexion coupée : le message dit de quel côté (téléphone d'un ami, 10/12/2026 : « connexion coupée » seul). */
    @Test
    fun `a cut connection says which side cut it`() {
        val resources = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>().resources
        fun text(cut: tv.nextv.core.error.SourceError.Cut?) =
            resources.describe(tv.nextv.core.error.SourceError.Network("SocketException", cut))
        assertTrue(text(tv.nextv.core.error.SourceError.Cut.RESET).startsWith("Connexion coupée par le serveur ou par le réseau"))
        assertTrue(text(tv.nextv.core.error.SourceError.Cut.ABORTED).startsWith("Connexion coupée par l’appareil lui-même"))
        assertTrue(text(tv.nextv.core.error.SourceError.Cut.CLOSED).startsWith("Le serveur a fermé la connexion avant la fin"))
        assertTrue(text(null).startsWith("Erreur réseau pendant le téléchargement"))
    }
}
