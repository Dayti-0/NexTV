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
    fun `the grid moves with the arrows, two columns`() {
        // Trois écrans + « Ajouter » : 0 1 / 2 3.
        assertEquals(1, moveFocus(0, 4, Key.DirectionRight))
        assertEquals(2, moveFocus(0, 4, Key.DirectionDown))
        assertEquals(3, moveFocus(2, 4, Key.DirectionRight))
        assertEquals(1, moveFocus(3, 4, Key.DirectionUp))
        assertNull(moveFocus(1, 4, Key.DirectionRight))
        assertNull(moveFocus(0, 4, Key.DirectionUp))
        // Deux écrans + « Ajouter » : 0 1 / 2 ; depuis 1, bas va sur la case seule de la ligne du dessous.
        assertEquals(2, moveFocus(1, 3, Key.DirectionDown))
        assertNull(moveFocus(2, 3, Key.DirectionRight))
        // Un écran + « Ajouter », côte à côte.
        assertEquals(1, moveFocus(0, 2, Key.DirectionRight))
        assertNull(moveFocus(0, 2, Key.DirectionDown))
    }

    @Test
    fun `two slots sit side by side in 16 by 9, more make a two by two grid`() {
        val two = slotRects(2, 960.dp, 540.dp)
        assertEquals(two[0].y, two[1].y)
        assertTrue(two[0].height < 540.dp)
        val four = slotRects(4, 960.dp, 540.dp)
        assertEquals(4, four.size)
        assertEquals(four[0].x, four[2].x)
        assertTrue(four[2].y > four[0].y)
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

        // Choix d'une chaîne pour un nouvel écran : catégories et chaînes de la playlist.
        viewModel.openPicker(null)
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
