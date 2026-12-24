package tv.nextv.app.ui.multiview

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Multi-écran : plusieurs directs en même temps, le son sur l'écran sélectionné, OK pour l'agrandir, Retour pour revenir
 * à l'écran scindé puis au lecteur normal.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class MultiViewTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun idle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun awaitActive(container: AppContainer, active: Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (container.playbackActive.value != active && System.nanoTime() < deadline) idle()
        assertEquals(active, container.playbackActive.value)
    }

    /** Touche Retour, comme l'envoie Android à l'activité. */
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun `the arrows follow the layout, whatever the number of screens`() {
        fun rects(count: Int) = tileRects(count, 960.dp, 540.dp)
        // Deux écrans côte à côte.
        assertEquals(1, moveFocus(0, rects(2), Key.DirectionRight))
        assertNull(moveFocus(0, rects(2), Key.DirectionDown))
        // Trois : 0 1 / 2 au milieu ; depuis 2, haut va sur l'un des deux du dessus, bas depuis 1 sur 2.
        assertEquals(2, moveFocus(1, rects(3), Key.DirectionDown))
        assertEquals(2, moveFocus(0, rects(3), Key.DirectionDown))
        assertTrue(moveFocus(2, rects(3), Key.DirectionUp) in setOf(0, 1))
        assertNull(moveFocus(2, rects(3), Key.DirectionRight))
        // Quatre : 0 1 / 2 3.
        assertEquals(3, moveFocus(2, rects(4), Key.DirectionRight))
        assertEquals(1, moveFocus(3, rects(4), Key.DirectionUp))
        assertNull(moveFocus(1, rects(4), Key.DirectionRight))
        assertNull(moveFocus(0, rects(4), Key.DirectionUp))
        // Cinq : 0 1 2 / 3 4 ; l'écran du milieu descend sur l'un des deux, ceux du bord sur le plus proche.
        assertEquals(2, moveFocus(1, rects(5), Key.DirectionRight))
        assertEquals(3, moveFocus(0, rects(5), Key.DirectionDown))
        assertEquals(4, moveFocus(2, rects(5), Key.DirectionDown))
        assertEquals(0, moveFocus(3, rects(5), Key.DirectionUp))
        assertEquals(2, moveFocus(4, rects(5), Key.DirectionUp))
    }

    @Test
    fun `every layout stays inside the part of the screen all tvs show, in 16 by 9`() {
        val width = 960.dp
        val height = 540.dp
        for (count in 1..MultiViewUi.MAX_TILES) {
            val rects = tileRects(count, width, height)
            assertEquals(count, rects.size)
            rects.forEach { rect ->
                // Rien dans les 5 % du tour (télé Tokai : bords coupés).
                assertTrue("$count : $rect", rect.x >= width * 0.05f - 0.5.dp)
                assertTrue("$count : $rect", rect.x + rect.width <= width * 0.95f + 0.5.dp)
                assertTrue("$count : $rect", rect.y >= height * 0.05f - 0.5.dp)
                assertTrue("$count : $rect", rect.y + rect.height <= height * 0.95f + 0.5.dp)
                assertEquals(16f / 9f, rect.width / rect.height, 0.01f)
            }
            // Pas d'écrans qui se chevauchent.
            for (a in rects.indices) for (b in rects.indices) if (a < b) {
                val r = rects[a]
                val o = rects[b]
                assertTrue(r.x + r.width <= o.x || o.x + o.width <= r.x || r.y + r.height <= o.y || o.y + o.height <= r.y)
            }
        }
        // Deux écrans : l'écran coupé en deux, côte à côte, à la même hauteur et de même taille.
        val two = tileRects(2, width, height)
        assertEquals(two[0].y, two[1].y)
        assertEquals(two[0].width, two[1].width)
        assertTrue(two[0].width > width * 0.4f)
        // Trois : le troisième au milieu, de la même taille que les deux du dessus.
        val three = tileRects(3, width, height)
        assertEquals(three[0].width, three[2].width)
        assertEquals((width - three[2].width) / 2, three[2].x)
    }

    @Test
    fun `ok enlarges the selected screen, back comes back to the split screen and then leaves`() {
        var state by mutableStateOf(
            MultiViewUi(tiles = listOf(MultiTile(1, "TF1"), MultiTile(2, "France 2")), focused = 1, audible = 1),
        )
        var exited = false
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MultiViewContent(
                    state = state,
                    players = listOf(null, null),
                    onFocus = { state = state.copy(focused = it, audible = if (it < state.tiles.size) it else state.audible) },
                    onEnlarge = { state = state.copy(fullscreen = it) },
                    onShrink = { state = state.copy(fullscreen = null) },
                    onExit = { exited = true },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("France 2").assertExists()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals(0, state.focused)
        assertEquals(0, state.audible)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(0, state.fullscreen)
        // Retour : écran scindé.
        back()
        assertNull(state.fullscreen)
        assertFalse(exited)
        // Retour sur l'écran scindé : on quitte le multi-écran.
        back()
        assertTrue(exited)
    }

    @Test
    fun `menu offers to change, enlarge, add or remove a screen`() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MultiViewContent(state = MultiViewUi(tiles = listOf(MultiTile(1, "TF1"), MultiTile(2, "M6"))), players = listOf(null, null))
            }
        }
        compose.waitForIdle()
        compose.onRoot().performKeyInput { pressKey(Key.Menu) }
        compose.waitForIdle()
        compose.onNodeWithText("Changer de chaîne").assertExists()
        compose.onNodeWithText("Retirer cet écran").assertExists()
        // On n'ajoute un écran que par ce menu (pas de case « Ajouter » dans la grille).
        compose.onNodeWithText("Ajouter une chaîne").assertExists()
    }

    @Test
    fun `the grid has no add box, and the menu no longer offers to add once five screens are shown`() {
        val five = (1L..5L).map { MultiTile(it, "Chaîne $it") }
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MultiViewContent(state = MultiViewUi(tiles = five), players = List(5) { null })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Ajouter une chaîne").assertDoesNotExist()
        compose.onRoot().performKeyInput { pressKey(Key.Menu) }
        compose.waitForIdle()
        compose.onNodeWithText("Changer de chaîne").assertExists()
        compose.onNodeWithText("Ajouter une chaîne").assertDoesNotExist()
    }

    /** Chaînes « TF1 » (`/live/1.ts`) et « M6 » (`/live/2.ts`) servies par [server], qui note chaque ouverture. */
    private class Streams : AutoCloseable {
        val opened: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    opened += request.url.encodedPath
                    // Flux très lent : l'écran reste en chargement, sans erreur.
                    return MockResponse.Builder().addHeader("Content-Type", "video/mp2t")
                        .body(okio.Buffer().write(ByteArray(200_000))).throttleBody(188, 1, java.util.concurrent.TimeUnit.SECONDS).build()
                }
            }
            start()
        }

        fun channels(container: AppContainer): Pair<Long, Long> = runBlocking {
            val sourceId = container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote(server.url("/list.m3u").toString())))
            container.playlistStore.replaceChannels(
                sourceId,
                listOf("TF1", "M6").mapIndexed { index, name ->
                    Channel(position = index, name = name, stream = StreamDescriptor(server.url("/live/${index + 1}.ts").toString()), kind = ContentKind.LIVE, title = name)
                },
            )
            container.settings.setActivePlaylist(sourceId)
            checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1")) to checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:m6"))
        }

        override fun close() = server.close()
    }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition() && System.nanoTime() < deadline) idle()
        assertTrue(message, condition())
    }

    @Test
    fun `a screen removed while it opens never takes a connection`() = Streams().use { streams ->
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val (tf1, m6) = streams.channels(container)
        val viewModel = MultiViewViewModel(container, SavedStateHandle(mapOf(MultiViewViewModel.ARG_CHANNEL_ID to tf1)))
        val store = ViewModelStore().apply { put("multiview", viewModel) }
        awaitTrue("première chaîne ouverte") { "/live/1.ts" in streams.opened }
        viewModel.add(m6)
        viewModel.remove(1)
        repeat(5) { idle() }
        assertEquals(listOf("TF1"), viewModel.state.value.tiles.map { it.title })
        assertEquals(1, viewModel.players.value.size)
        assertFalse(streams.opened.toString(), "/live/2.ts" in streams.opened)
        store.clear()
    }

    @Test
    fun `a live stream the server ends is opened again`() = Streams().use { streams ->
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val (tf1, _) = streams.channels(container)
        val viewModel = MultiViewViewModel(container, SavedStateHandle(mapOf(MultiViewViewModel.ARG_CHANNEL_ID to tf1)))
        val store = ViewModelStore().apply { put("multiview", viewModel) }
        awaitTrue("chaîne ouverte") { "/live/1.ts" in streams.opened }
        assertTrue(viewModel.state.value.tiles.single().loading)
        val before = streams.opened.size
        // Plus rien à lire : l'état « terminé » du lecteur, comme quand le serveur ferme la connexion.
        viewModel.players.value.single()!!.clearMediaItems()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        awaitTrue("chaîne rouverte") { streams.opened.size > before }
        assertFalse(viewModel.state.value.tiles.single().failed)
        store.clear()
    }

    @Test
    fun `the last watched channels come after the favourites in the picker`() {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        Streams().use { streams ->
            val (tf1, m6) = streams.channels(container)
            val sourceId = runBlocking { checkNotNull(container.channelDao.get(tf1)).sourceId }
            runBlocking {
                container.settings.addRecentChannel(sourceId, "live:m6")
                container.settings.addRecentChannel(sourceId, "live:tf1")
            }
            val viewModel = MultiViewViewModel(container, SavedStateHandle(mapOf(MultiViewViewModel.ARG_CHANNEL_ID to tf1)))
            val store = ViewModelStore().apply { put("multiview", viewModel) }
            awaitTrue("choix prêt") { viewModel.state.value.picker?.loading == false }
            val picker = viewModel.state.value.picker!!
            assertTrue(picker.category!!.recent)
            // Sans TF1, la dernière regardée : elle est déjà à l'écran.
            assertEquals(listOf(m6), picker.channels.map { it.id })
            store.clear()
        }
    }

    @Test
    fun `ok tries a failed screen again, even in full screen`() {
        var retried = -1
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                MultiViewContent(
                    state = MultiViewUi(tiles = listOf(MultiTile(1, "TF1"), MultiTile(2, "M6", failed = true)), focused = 1, audible = 1, fullscreen = 1),
                    players = listOf(null, null),
                    onRetry = { retried = it },
                    animate = false,
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Chaîne indisponible · OK pour réessayer").assertExists()
        // Plusieurs écrans : la limite de l'abonnement est la cause la plus courante, elle est dite.
        compose.onNodeWithText("Votre abonnement n’accepte peut-être pas autant de chaînes à la fois.").assertExists()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, retried)
    }

    @Test
    fun `each screen has its own player, only the selected one is heard, and everything is released at the end`() {
        val application: Application = RuntimeEnvironment.getApplication()
        val container = AppContainer(application)
        val (tf1, m6) = runBlocking {
            val sourceId = container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u")))
            container.playlistStore.replaceChannels(
                sourceId,
                listOf(
                    Channel(position = 0, name = "TF1", stream = StreamDescriptor("http://127.0.0.1:9/live/1.ts"), kind = ContentKind.LIVE, title = "TF1"),
                    Channel(position = 1, name = "M6", stream = StreamDescriptor("http://127.0.0.1:9/live/2.ts"), kind = ContentKind.LIVE, title = "M6"),
                ),
            )
            container.settings.setActivePlaylist(sourceId)
            checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1")) to checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:m6"))
        }
        val viewModel = MultiViewViewModel(container, SavedStateHandle(mapOf(MultiViewViewModel.ARG_CHANNEL_ID to tf1)))
        val store = ViewModelStore().apply { put("multiview", viewModel) }
        idle()
        assertTrue(container.playbackOpen.value)
        assertTrue(container.playbackActive.value)
        assertEquals("TF1", viewModel.state.value.tiles.single().title)

        // Choix d'une chaîne pour un nouvel écran, ouvert d'entrée : catégories et chaînes de la playlist.
        assertEquals(null, viewModel.state.value.picker?.target)
        assertTrue(viewModel.state.value.picker != null)
        val deadline = System.nanoTime() + 5_000_000_000L
        while (viewModel.state.value.picker?.loading != false && System.nanoTime() < deadline) idle()
        assertTrue(viewModel.state.value.picker!!.channels.any { it.id == m6 })
        viewModel.pick(m6)
        idle()
        assertNull(viewModel.state.value.picker)
        assertEquals(listOf("TF1", "M6"), viewModel.state.value.tiles.map { it.title })
        // Le nouvel écran est sélectionné : c'est lui qu'on entend.
        val players = viewModel.players.value
        assertEquals(2, players.size)
        assertEquals(1, viewModel.state.value.audible)
        assertEquals(0f, players[0]!!.volume)
        assertEquals(1f, players[1]!!.volume)
        viewModel.focus(0)
        assertEquals(1f, players[0]!!.volume)
        assertEquals(0f, players[1]!!.volume)
        // Plein écran : même lecteur, le son reste le sien.
        viewModel.enlarge(1)
        assertEquals(1, viewModel.state.value.fullscreen)
        assertEquals(1f, players[1]!!.volume)
        viewModel.shrink()
        assertNull(viewModel.state.value.fullscreen)
        assertEquals(m6, viewModel.selectedRow())

        // Appli en arrière-plan : connexions rendues ; au retour, elles reprennent.
        viewModel.pause()
        awaitActive(container, false)
        viewModel.resume()
        awaitActive(container, true)

        viewModel.remove(0)
        assertEquals(listOf("M6"), viewModel.state.value.tiles.map { it.title })
        store.clear()
        awaitActive(container, false)
        val deadline2 = System.nanoTime() + 5_000_000_000L
        while (container.playbackOpen.value && System.nanoTime() < deadline2) idle()
        assertFalse(container.playbackOpen.value)
    }
}
