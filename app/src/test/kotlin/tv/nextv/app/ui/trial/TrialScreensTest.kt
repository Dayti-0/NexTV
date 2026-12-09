package tv.nextv.app.ui.trial

import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.NexTvApplication
import tv.nextv.app.data.trial.RedeemOutcome
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.sync.GivenTrial
import tv.nextv.core.sync.TrialCode
import tv.nextv.core.sync.TrialCodeState
import tv.nextv.core.sync.TrialEndReason

/**
 * Écrans des codes d'essai à la télécommande : « Prêter mon abonnement » et « J'ai un code d'essai » ouverts pour de vrai
 * (conteneur de l'appli, aucune playlist), puis leur contenu avec des codes dans chaque état.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NexTvApplication::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class TrialScreensTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun televisionDevice() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { NexTvTheme(ThemeStyle.NIGHT) { content() } }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun shown(text: String): Boolean = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the lending screen opens on create and says when there is nothing to lend`() {
        show { TrialCodesScreen(onBack = {}) }
        compose.waitUntil(10_000) { shown("Aucune playlist en ligne à prêter sur cette télé.") }
        assertTrue("sélection : ${focused()}", "Créer un code" in focused())
        assertTrue(shown("Bon à savoir"))
    }

    @Test
    fun `the code screen opens on the code and refuses a code too short`() {
        show { TrialRedeemScreen(onBack = {}, onInstalled = {}) }
        assertTrue("sélection : ${focused()}", focused().isNotEmpty())
        compose.onNodeWithText("Commencer l’essai").performClick()
        compose.waitForIdle()
        assertTrue(shown("Le code a 8 chiffres : vérifiez-le."))
    }

    @Test
    fun `the typed code is the one checked`() {
        var checked: String? = null
        show { TrialRedeemContent(phase = RedeemPhase.Idle, onBack = {}, onRedeem = { checked = it }, initialCode = "48291306") }
        compose.onNodeWithText("Commencer l’essai").performClick()
        assertEquals("48291306", checked)
    }

    @Test
    fun `each refusal says what to do`() {
        val messages = mapOf(
            RedeemOutcome.UnknownCode to "Code inconnu ou annulé : vérifiez les chiffres, ou demandez un nouveau code.",
            RedeemOutcome.AlreadyUsed to "Ce code a déjà servi sur une autre télé : demandez un nouveau code.",
            RedeemOutcome.Expired to "Ce code n’est plus valable : demandez un nouveau code.",
            RedeemOutcome.Offline to "Pas de connexion à Internet : vérifiez le réseau de la télé et réessayez.",
        )
        var phase: RedeemPhase by mutableStateOf(RedeemPhase.Idle)
        show { TrialRedeemContent(phase = phase, onBack = {}, onRedeem = {}) }
        for ((outcome, message) in messages) {
            phase = RedeemPhase.Failed(outcome)
            compose.waitForIdle()
            assertTrue(message, shown(message))
        }
    }

    @Test
    fun `each code shows where it stands and what can be done`() {
        val now = 1_765_000_000_000L
        fun code(digits: String) = TrialCode(digits, now - HOUR, now + 5 * 24 * HOUR, 24 * HOUR, "Mon abonnement")
        val stopped = mutableListOf<String>()
        val forgotten = mutableListOf<String>()
        var duration = 0L
        show {
            TrialCodesContent(
                state = TrialCodesUi(
                    loaded = true,
                    playlists = listOf(LendablePlaylist(1, "Mon abonnement")),
                    playlistId = 1,
                    created = code("48291306"),
                    codes = listOf(
                        GivenTrial(code("48291306")),
                        GivenTrial(code("11112222"), TrialCodeState.InUse(now - HOUR, now + 23 * HOUR + 5 * 60_000)),
                        GivenTrial(code("33334444"), TrialCodeState.Finished(now - HOUR)),
                    ),
                ),
                onBack = {},
                onDuration = { duration = it },
                onStop = { stopped += it },
                onForget = { forgotten += it },
                now = now,
            )
        }
        assertTrue(compose.onAllNodesWithText("4829 1306").fetchSemanticsNodes().size >= 1)
        assertTrue(shown("Essai en cours · encore 23 h 05 min"))
        assertTrue(shown("Essai terminé"))
        compose.onNodeWithText("Arrêter l’essai").performScrollTo().performClick()
        compose.onNodeWithText("Annuler ce code").performScrollTo().performClick()
        compose.onNodeWithText("Retirer de la liste").performScrollTo().performClick()
        assertEquals(listOf("11112222", "48291306"), stopped)
        assertEquals(listOf("33334444"), forgotten)

        // Durée de l'essai : choisie dans la liste.
        compose.onNodeWithText("Durée de l’essai").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("48 heures").performClick()
        assertEquals(48 * HOUR, duration)
    }

    @Test
    fun `the end of a trial says why`() {
        show { TrialEndedCard(TrialEndReason.STOPPED, onDismiss = {}) }
        assertTrue(shown("La personne qui vous a prêté son abonnement a arrêté l’essai : la playlist d’essai a été retirée de cette télé."))
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }
}
