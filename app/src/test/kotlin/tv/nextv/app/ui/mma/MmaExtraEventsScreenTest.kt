package tv.nextv.app.ui.mma

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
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
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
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
import tv.nextv.app.ui.home.rememberHomeVisit
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.mma.MmaPromotion
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.ProxySettings
import tv.nextv.core.repository.SourceInput
import java.util.TimeZone

/**
 * Soirée de boxe ajoutée à la main (Paul – Doumbè) : présente dans la section MMA même sans calendrier ni guide, avec
 * l'heure du combat principal et le diffuseur. OK ouvre sa fiche, avec toutes les chaînes françaises du diffuseur que
 * contient la playlist (aucune : la fiche seule), ou directement celle dont le nom annonce le combat.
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

    private val container by lazy { AppContainer(RuntimeEnvironment.getApplication()) }

    /** Chaînes ouvertes ; l'accueil est alors caché par le lecteur, comme dans l'appli. */
    private val played = mutableListOf<Long>()
    private var showHome by mutableStateOf(true)

    /**
     * Vrai modèle de la section, à l'heure [now], réseau coupé (calendriers injoignables). [channels] : noms et catégories
     * d'une playlist lue et rangée par l'appli, servie en local.
     */
    private fun viewModel(now: Long, channels: List<Pair<String, String>> = emptyList()): MmaViewModel {
        val playlist = "#EXTM3U\n" + channels.withIndex().joinToString("") { (index, channel) ->
            "#EXTINF:-1 group-title=\"${channel.second}\",${channel.first}\nhttp://iptv.invalid/live/u/p/${index + 1}.ts\n"
        }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse(body = playlist)
        }
        server.start()
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput("P", SourceLocation.Remote(server.url("/p.m3u").toString())))
            if (channels.isNotEmpty()) {
                container.sourceRepository.refresh(id, includeEpg = false)
                container.channelFilters.apply(id, hideUhd = false, france3Region = null, mergeChannels = true, frenchOnly = false)
            }
            id
        }
        server.close()
        container.httpClients.update(proxySettings = ProxySettings(enabled = true, host = "127.0.0.1", port = 9))
        return MmaViewModel(container, sourceId, time = { now })
    }

    private fun show(viewModel: MmaViewModel) {
        compose.setContent {
            val state by viewModel.state.collectAsState()
            val saved = rememberSaveableStateHolder()
            NexTvTheme(ThemeStyle.NIGHT) {
                if (showHome) {
                    saved.SaveableStateProvider("home") {
                        rememberHomeVisit()
                        MmaContent(
                            state,
                            promotion = null,
                            onPromotion = {},
                            onPlay = {
                                played += it
                                showHome = false
                            },
                            onCardChosen = viewModel::prepareChannels,
                        )
                    }
                }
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

    /** Le combat a la sélection dans la liste. */
    private fun selectTheFight() {
        if (focused().isEmpty()) press(Key.DirectionDown)
        repeat(3) { if ("Doumbè" !in focused()) press(Key.DirectionRight) }
        assertTrue("combat non sélectionné : ${focused()}", "Doumbè" in focused())
    }

    /** Retour du lecteur à l'accueil. */
    private fun comeBack() {
        showHome = true
        repeat(10) {
            compose.mainClock.advanceTimeBy(150)
            compose.waitForIdle()
        }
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
        selectTheFight()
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
        assertEquals(emptyList<Long>(), played)
    }

    @Test
    fun allFrenchDaznChannelsAreOfferedInTheSheet() {
        // Noms des playlists King et Iron (24/12/2026), dans le désordre, avec un séparateur, des versions et l'étranger.
        val france = "LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE"
        val viewModel = viewModel(
            now = start - 2 * hour,
            channels = listOf(
                "|FR| TF1 FHD" to "FR TV",
                "▀▄ FR ▀▄ DAZN ▄▀▄" to france,
                "|LIGUE 1| DAZN LE MAG DIMANCHE SOIR HD (PAS DE MATCH)" to france,
                "|FR| DAZN PPV 10 FHD" to france,
                "|FR| DAZN PPV 1 FHD" to france,
                "|FR| DAZN PPV 2 FHD" to france,
                "|FR| DAZN LALIGA 1 HD (LIVE MATCH ONLY)" to "FR LALIGA | SERIE A (DAZN | DISNEY+)",
                "|FR| DAZN LALIGA 1 FHD (LIVE MATCH ONLY)" to "FR LALIGA | SERIE A (DAZN | DISNEY+)",
                "|UK| DAZN 1 FHD (LIVE ONLY)" to "UK PREMIER LEAGUE+ | DAZN | PREMIERSHIP | OTHERS|",
                "|BE| DAZN PROLEAGUE EVENT 5 FHD (LIVE EVENT ONLY)" to "DAZN BELGIQUE ( UNIQUEMENT LIVE )",
                "FR:DAZN3.HD" to "DAZN DISNEY+",
                "FR:Disny+1.HD" to "DAZN DISNEY+",
                "FR:DAZN.Events3.HD" to "SPORTS LIVE FR",
                "DE:DAZN1" to "GERMANY",
            ),
        )
        show(viewModel)
        val card = viewModel.state.value.cards.single { it.promotion == MmaPromotion.BOXING }
        val names = card.channels.map { it.name }
        assertEquals(
            listOf(
                "DAZN PPV 1", "DAZN PPV 2", "DAZN Events 3", "DAZN PPV 10", "DAZN 3", "DAZN LALIGA 1 (LIVE MATCH ONLY)",
                "LIGUE 1 DAZN LE MAG DIMANCHE SOIR (PAS DE MATCH)",
            ),
            names,
        )
        compose.onNodeWithText("Sur DAZN, en paiement à la séance").assertExists()
        compose.onNodeWithText("7 chaînes DAZN à essayer").assertExists()

        // OK : rien n'est lancé au hasard, la fiche s'ouvre sur la première chaîne ; ▶ passe à chacune des autres.
        selectTheFight()
        press(Key.DirectionCenter)
        assertEquals(emptyList<Long>(), played)
        compose.onNodeWithText("Chaînes DAZN à essayer", substring = true).assertExists()
        for ((index, name) in names.withIndex()) {
            if (index > 0) press(Key.DirectionRight)
            assertTrue("$name attendu : ${focused()}", "[$name]" in focused())
        }
        press(Key.DirectionDown)
        assertTrue("combats sous les chaînes : ${focused()}", "Doumbè" in focused())
        press(Key.DirectionUp)
        repeat(names.size) { if ("[${names[2]}]" !in focused()) press(Key.DirectionLeft) }
        press(Key.DirectionCenter)

        // La chaîne choisie est lancée, le lecteur a reçu toutes les autres (▲ ▼) ; au retour, le combat a la sélection.
        assertEquals(listOf(card.channels[2].id), played)
        val match = checkNotNull(container.pendingMatch.value)
        assertEquals(card.channels.map { it.id }, match.channelIds)
        assertEquals("Jake Paul – Cédric Doumbè", match.category.label)
        comeBack()
        assertTrue("sélection perdue au retour du lecteur : ${focused()}", "Doumbè" in focused())
    }

    @Test
    fun theChannelNamingTheFightOpensWithOk() {
        val viewModel = viewModel(
            now = start,
            channels = listOf(
                "DAZN FR 03| No Event" to "DAZN FRANCE",
                "DAZN FR 07| Jake Paul vs. Cédric Doumbè | Boxing (2026-12-24 20:00:00)" to "DAZN FRANCE",
                "DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-24 18:30:00)" to "DAZN FRANCE",
            ),
        )
        show(viewModel)
        val card = viewModel.state.value.cards.single { it.promotion == MmaPromotion.BOXING }
        // Celle d'un autre match (Venise – Sassuolo) n'est pas proposée.
        assertEquals(2, card.channels.size)
        assertEquals(true, card.announced)
        compose.onAllNodesWithText("à essayer", substring = true).assertCountEquals(0)
        selectTheFight()
        press(Key.DirectionCenter)
        assertEquals(listOf(card.channels.first().id), played)
        val name = runBlocking { container.channelDao.get(played.single())?.name.orEmpty() }
        assertTrue(name, "Doumbè" in name)
        comeBack()
        assertTrue("sélection perdue au retour du lecteur : ${focused()}", "Doumbè" in focused())
    }

    /** Noms de la playlist Atlas le soir du combat : « DAZN FR 01 » (préliminaires de l'après-midi) s'ouvrait à la place. */
    @Test
    fun theFightOpensRatherThanItsPreliminaries() {
        val viewModel = viewModel(
            now = start,
            channels = listOf(
                "DAZN FR 01|  Cedric Doumbè vs. Jake Paul : combats préliminaires | Paul vs. Doumbe (2026-12-24 14:00:00)" to "DAZN FRANCE",
                "DAZN FR 02|  US Comoé vs. RC Kadiogo | Ligue 1 - Burkina Faso (2026-12-24 16:30:00)" to "DAZN FRANCE",
                "DAZN FR 10|  Cedric Doumbè vs. Jake Paul | Paul vs. Doumbe (2026-12-24 20:00:00)" to "DAZN FRANCE",
                "PRIME FR 01|  Jake Paul vs. Doumbe: Prelims (2026-12-24 12:55:00)" to "PRIME SPORTS FRANCE",
                "DAZN EVENT 1" to "SPORT FR",
                "DAZN EVENT 2" to "SPORT FR",
            ),
        )
        show(viewModel)
        val card = viewModel.state.value.cards.single { it.promotion == MmaPromotion.BOXING }
        val slots = runBlocking { card.channels.map { container.channelDao.get(it.id)?.name.orEmpty().substringBefore('|') } }
        assertEquals(listOf("DAZN FR 10", "DAZN FR 01", "PRIME FR 01", "DAZN EVENT 1", "DAZN EVENT 2"), slots)
        selectTheFight()
        press(Key.DirectionCenter)
        assertEquals(listOf(card.channels.first().id), played)
        // Le lecteur n'essaie tout seul que celles qui annoncent le combat ; ▲ ▼ vont aussi aux autres.
        val match = checkNotNull(container.pendingMatch.value)
        assertEquals(card.channels.map { it.id }, match.channelIds)
        assertEquals(match.channelIds.take(3), match.searchedIds)
        assertEquals(match.channelIds.first(), match.announcedId)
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
