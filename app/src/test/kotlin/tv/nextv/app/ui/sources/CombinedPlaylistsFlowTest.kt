package tv.nextv.app.ui.sources

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.app.ui.startup.StartupDestination
import tv.nextv.app.ui.startup.StartupViewModel
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.model.Channel
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceStatus
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * De l'écran Playlists à l'accueil : « Réunir » crée la playlist et l'ouvre, l'écran de démarrage la remplit sans rien
 * télécharger, et chaque playlist reste là pour être ouverte seule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CombinedPlaylistsFlowTest {

    private val application: Application = RuntimeEnvironment.getApplication()
    private val container = AppContainer(application)
    private val store = ViewModelStore()

    private fun await(what: String, until: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!until()) {
            assertTrue(what, System.nanoTime() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** Playlist à une adresse où rien ne répond (la télécharger échouerait) ; [loaded] : ses chaînes sont déjà enregistrées. */
    private fun playlist(name: String, vararg channels: String, loaded: Boolean = true): Long = runBlocking {
        val id = container.sourceRepository.add(SourceInput(name, SourceLocation.Remote("http://127.0.0.1:9/$name.m3u")))
        if (loaded) {
            container.playlistStore.replaceChannels(
                id,
                channels.mapIndexed { n, channel ->
                    Channel(
                        position = n, name = channel, stream = StreamDescriptor("http://127.0.0.1:9/live/$name/$n.ts"), title = channel,
                        variantKey = LiveVariants.key(QualityParser.parse(channel).variantKey),
                    )
                },
            )
            val now = System.currentTimeMillis()
            container.playlistStore.updateStatus(id, SourceStatus(lastAttemptAtMillis = now, lastSuccessAtMillis = now, channelCount = channels.size))
        }
        id
    }

    private fun screen(): SourcesViewModel {
        val viewModel = SourcesViewModel(container)
        store.put("playlists", viewModel)
        // L'écran écoute l'état, comme quand il est affiché.
        container.applicationScope.launch { viewModel.state.collect {} }
        await("playlists lues") { viewModel.state.value.loaded }
        return viewModel
    }

    private fun startup(): StartupViewModel = StartupViewModel(container, application.resources).also { store.put("startup", it) }

    private fun active(): Long? = runBlocking { container.settings.activePlaylistId.first() }
    private fun count(id: Long): Int = runBlocking { container.channelDao.count(id, "LIVE") }

    @Test
    fun combiningOpensTheNewPlaylistAndKeepsTheOthers() {
        val king = playlist("King", "TF1", "M6")
        val atlas = playlist("Atlas", "TF1", "DAZN 1")
        runBlocking { container.settings.setActivePlaylist(king) }
        val viewModel = screen()
        assertEquals(2, viewModel.state.value.combinable.size)

        viewModel.unite(listOf(king, atlas))
        await("playlist réunie choisie") { active() != king }
        val list = checkNotNull(active())
        assertEquals("King + Atlas", runBlocking { container.playlistStore.getSource(list) }?.name)

        val startup = startup()
        await("accueil") { startup.destination.value == StartupDestination.HOME }
        assertEquals(3, count(list))
        assertEquals(2, count(king))
        assertEquals(2, count(atlas))

        await("carte de la playlist réunie") { viewModel.state.value.items.any { it.source.id == list } }
        val item = viewModel.state.value.items.first { it.source.id == list }
        assertEquals(listOf("King", "Atlas"), item.parts)
        assertFalse(item.combinable)
        assertEquals(listOf(list), viewModel.state.value.combinedWith(atlas).map { it.source.id })

        // King seule : un choix comme avant.
        viewModel.activate(king)
        await("King choisie") { active() == king }

        // Réunion supprimée pendant qu'elle est affichée : King et Atlas restent, King s'ouvre.
        viewModel.activate(list)
        await("réunion choisie") { active() == list }
        viewModel.delete(list)
        await("réunion supprimée") { active() == king }
        assertNull(runBlocking { container.playlistStore.getSource(list) })
        assertEquals(2, count(atlas))
        store.clear()
    }

    /** Atlas supprimée : la réunion n'a plus rien à réunir, elle disparaît avec elle, et l'accueil repart sur une autre playlist. */
    @Test
    fun deletingOneOfThemWhileTheCombinedOneIsShownGoesBackToTheStart() {
        val king = playlist("King", "TF1")
        val atlas = playlist("Atlas", "M6")
        val list = runBlocking { checkNotNull(container.sourceRepository.combine(listOf(king, atlas))) }
        runBlocking { container.settings.setActivePlaylist(list) }
        val viewModel = screen()
        viewModel.delete(atlas)
        await("plus de playlist active") { active() == null }
        assertNull(runBlocking { container.playlistStore.getSource(list) })
        assertNotNull(runBlocking { container.playlistStore.getSource(king) })
        store.clear()
    }

    /** L'une des playlists ne charge pas : l'écran dit laquelle, et la liste s'ouvre avec ce que l'autre a. */
    @Test
    fun aPlaylistThatDoesNotLoadIsNamedAndTheOtherOneOpens() {
        val king = playlist("King", "TF1", "M6")
        val atlas = playlist("Atlas", loaded = false)
        val list = runBlocking { checkNotNull(container.sourceRepository.combine(listOf(king, atlas))) }
        runBlocking { container.settings.setActivePlaylist(list) }
        val startup = startup()
        await("erreur affichée") { startup.state.value.error != null }
        val error = checkNotNull(startup.state.value.error)
        assertTrue(error.message, error.message.startsWith("Atlas : "))
        assertTrue(error.canContinue)
        startup.continueWithCache()
        await("accueil") { startup.destination.value == StartupDestination.HOME }
        assertEquals(2, count(list))
        store.clear()
    }
}
