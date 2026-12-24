package tv.nextv.app.ui.mma

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.mma.MmaPromotion
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.ProxySettings
import tv.nextv.core.repository.SourceInput
import java.util.TimeZone

/**
 * Soirée de boxe ajoutée à la main (Paul – Doumbè) : présente dans la section MMA même sans calendrier ni guide, avec
 * l'heure du combat principal et le diffuseur ; OK ouvre sa fiche (aucune chaîne), parcourue combat par combat.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class MmaExtraEventsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val zone = TimeZone.getDefault()

    /** 24/12/2026 à 20:00, heure de Paris. */
    private val start = 1_798_138_800_000L
    private val hour = 60 * 60_000L

    @Before
    fun parisTime() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))

    @After
    fun deviceTime() = TimeZone.setDefault(zone)

    /** Vrai modèle de la section, à l'heure [now], réseau coupé (calendriers injoignables). */
    private fun viewModel(now: Long): MmaViewModel {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        container.httpClients.update(proxySettings = ProxySettings(enabled = true, host = "127.0.0.1", port = 9))
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput("P", SourceLocation.Remote("http://127.0.0.1:9/p.m3u"))) }
        return MmaViewModel(container, sourceId, time = { now })
    }

    private fun show(viewModel: MmaViewModel) {
        compose.setContent {
            val state by viewModel.state.collectAsState()
            NexTvTheme(ThemeStyle.NIGHT) {
                MmaContent(state, promotion = null, onPromotion = {}, onPlay = { throw AssertionError("aucune chaîne à ouvrir") })
            }
        }
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (!viewModel.state.value.loading) return
            Thread.sleep(20)
        }
        throw AssertionError("section restée en chargement")
    }

    /** Appui envoyé à la fenêtre du dessus (la fiche quand elle est ouverte). */
    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    @Test
    fun theFightIsInTheSectionAndItsSheetOpensWithOk() {
        val viewModel = viewModel(now = start - 2 * hour)
        show(viewModel)
        val state = viewModel.state.value
        assertTrue("calendrier censé être injoignable", state.scheduleUnavailable)
        val card = state.cards.single { it.promotion == MmaPromotion.BOXING }
        assertNull(card.channel)

        // Ligne de la liste : heure de la soirée, combat, heure du combat principal, diffuseur.
        compose.onNodeWithText("Aujourd’hui", substring = true).assertExists()
        compose.onNodeWithText("20:00").assertExists()
        compose.onNodeWithText("Cédric Doumbè").assertExists()
        compose.onNodeWithText("Jake Paul").assertExists()
        compose.onNodeWithText("Combat principal vers 23:00 · Poids lourds-légers").assertExists()
        compose.onNodeWithText("Sur DAZN, en paiement à la séance").assertExists()
        compose.onAllNodesWithText("En cours").assertCountEquals(0)

        // Entrée dans la liste, puis OK : pas de chaîne, la fiche s'ouvre avec « Fermer » sélectionné.
        if (focused().isEmpty()) press(Key.DirectionDown)
        repeat(3) { if ("Doumbè" !in focused()) press(Key.DirectionRight) }
        assertTrue("combat non sélectionné : ${focused()}", "Doumbè" in focused())
        press(Key.DirectionCenter)
        compose.onNodeWithText("combat principal vers 23:00".replace(' ', '\u00A0'), substring = true).assertExists()
        compose.onNodeWithText("Coca-Cola Arena, Dubaï".replace(' ', '\u00A0'), substring = true).assertExists()
        assertTrue("« Fermer » non sélectionné : ${focused()}", "Fermer" in focused())

        // Les cinq combats, un par un.
        for (name in listOf("Doumbè", "Cameron", "Overeem", "Thibeault", "Harvey")) {
            press(Key.DirectionDown)
            assertTrue("$name attendu : ${focused()}", name in focused())
        }
        press(Key.Back)
        assertTrue("sélection perdue après la fiche : ${focused()}", "Doumbè" in focused())
    }

    @Test
    fun theFightIsLiveDuringTheEvening() {
        val viewModel = viewModel(now = start + 3 * hour)
        show(viewModel)
        assertEquals(true, viewModel.state.value.cards.single { it.promotion == MmaPromotion.BOXING }.isLive(viewModel.state.value.now))
        compose.onNodeWithText("Cédric Doumbè").assertExists()
        compose.onNodeWithText("En cours").assertExists()
    }
}
