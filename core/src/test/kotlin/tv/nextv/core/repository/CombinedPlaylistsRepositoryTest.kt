package tv.nextv.core.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import tv.nextv.core.epg.EpgFeed
import tv.nextv.core.epg.EpgFeedProvider
import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.epg.EpgLoader
import tv.nextv.core.error.SourceError
import tv.nextv.core.io.CompositeContentOpener
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.io.OpenRequest
import tv.nextv.core.io.OpenedContent
import tv.nextv.core.io.ProgressListener
import tv.nextv.core.log.Redactor
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.source.FakeDocumentOpener
import tv.nextv.core.source.M3uPlaylistLoader
import tv.nextv.core.source.PlaylistLoaderRegistry
import java.io.File

/** Playlists réunies en une nouvelle (« King + Atlas ») : ce qui est téléchargé, et quand leur liste est refaite. */
class CombinedPlaylistsRepositoryTest {

    private var now = 1_704_110_400_000L // 2024-01-01T12:00:00Z
    private val store = InMemoryPlaylistStore()
    private val documents = mutableMapOf(
        "king" to playlist("TF1", "Canal+"),
        "atlas" to playlist("TF1", "DAZN 1", "DAZN 2"),
        "iron" to playlist("beIN 1"),
    )

    /** Playlists lues, dans l'ordre. */
    private val loaded = mutableListOf<String>()
    private val adopted = mutableListOf<List<Long>>()
    private val guides = mutableListOf<String>()

    private val opener = object : ContentOpener {
        private val files = FakeDocumentOpener(documents)
        override fun supports(location: SourceLocation) = files.supports(location)
        override suspend fun open(location: SourceLocation, request: OpenRequest): OpenedContent {
            loaded += (location as SourceLocation.LocalDocument).uri
            return files.open(location, request)
        }
    }

    private val repository = SourceRepository(
        store = store,
        credentialStore = InMemoryCredentialStore(),
        loaders = PlaylistLoaderRegistry(listOf(M3uPlaylistLoader(CompositeContentOpener(listOf(opener))))),
        epgLoader = EpgLoader(CompositeContentOpener(emptyList()), EpgImporter({ KXmlParser() }, clock = { now })),
        redactor = Redactor(),
        clock = { now },
        epgFeed = object : EpgFeedProvider {
            private val file = File.createTempFile("guide", ".xml").apply { writeText(GUIDE); deleteOnExit() }
            override suspend fun obtain(force: Boolean, progress: ProgressListener?) = EpgFeed(file, updatedAtMillis = 0, fetchedAtMillis = 0)
            override fun cached() = null
        },
        sourceEpgFeed = { source -> guides += source.name; null },
        onCombined = { source, _ -> adopted += source.members },
    )

    private fun playlist(vararg names: String) =
        names.joinToString("\n", prefix = "#EXTM3U\n") { "#EXTINF:-1,$it\nhttp://s/${it.lowercase().replace(' ', '-')}.ts" }.toByteArray()

    private suspend fun add(name: String): Long = repository.add(SourceInput(name = name, location = SourceLocation.LocalDocument(name.lowercase())))

    private suspend fun names(id: Long) = store.channels[id].orEmpty().map { it.second.name }

    @Test
    fun `a combined playlist is a new one made of what the others already have`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        repository.refresh(king)
        repository.refresh(atlas)
        loaded.clear()
        now += HOUR

        val id = repository.combine(listOf(king, atlas))!!

        // Une nouvelle playlist, à côté des deux autres : elle se remplit sans rien télécharger.
        assertEquals("King + Atlas", store.source(id).name)
        assertEquals(listOf(king, atlas), store.source(id).members)
        assertEquals(listOf("King", "Atlas", "King + Atlas"), store.getSources().map(PlaylistSource::name))

        val result = repository.refresh(id, includeEpg = false) as RefreshResult.Success
        assertEquals(5, result.channelCount)
        assertEquals(emptyList<String>(), loaded)
        assertEquals(listOf("TF1", "Canal+", "TF1", "DAZN 1", "DAZN 2"), names(id))
        assertEquals(listOf(id to true), store.assembled)
        // Reprises de lecture, « Déjà vu »… repris une seule fois, à la création.
        assertEquals(listOf(listOf(king, atlas)), adopted)
        assertEquals(listOf("TF1", "Canal+"), names(king))

        // Réunies de nouveau dans le même ordre : la même playlist.
        assertEquals(id, repository.combine(listOf(king, atlas)))
        assertNull(repository.combine(listOf(king)))
        assertNull(repository.combine(listOf(king, id)))
    }

    @Test
    fun `refreshing it reloads the playlists that are due and builds its list again`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        repository.refresh(king)
        now += 10 * HOUR
        repository.refresh(atlas)
        val id = repository.combine(listOf(king, atlas))!!
        repository.refresh(id)
        loaded.clear()
        documents["king"] = playlist("TF1", "Canal+", "Canal+ Sport")

        // Chacune a sa date ; seule celle dont c'est le moment est relue.
        assertEquals(listOf(king, atlas), repository.providersOf(store.source(id)).map { it.id })
        assertEquals(listOf(king), repository.providersOf(store.source(king)).map { it.id })
        now += 3 * HOUR
        val limit = now - 12 * HOUR
        val result = repository.refresh(id, due = { (it.status.lastSuccessAtMillis ?: 0) <= limit }) as RefreshResult.Success
        assertEquals(listOf("king"), loaded)
        assertEquals(6, result.channelCount)
        assertEquals(listOf(id to true, id to false), store.assembled)

        // Rien de nouveau : la liste n'est pas refaite.
        now += HOUR
        repository.refresh(id, due = { false })
        repository.refreshEpg(id)
        assertEquals(2, store.assembled.size)

        // Actualisation demandée par la personne : toutes sont relues.
        loaded.clear()
        repository.refresh(id)
        assertEquals(listOf("king", "atlas"), loaded)
        assertEquals(1, adopted.size)
    }

    @Test
    fun `a playlist reloaded on its own reaches the combined one the next time it opens`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        val id = repository.combine(listOf(king, atlas))!!
        // Jamais chargées : elles le sont avec elle.
        repository.refresh(id)
        assertEquals(listOf("king", "atlas"), loaded)
        now += HOUR
        documents["atlas"] = playlist("DAZN 1")
        repository.refresh(atlas)
        assertEquals(5, names(id).size)

        now += HOUR
        // À l'ouverture, seul le guide est vérifié : la liste suit quand même.
        assertTrue(repository.refreshEpg(id) is RefreshResult.Success)
        assertEquals(listOf("TF1", "Canal+", "DAZN 1"), names(id))
        // Guide de la liste entière, avec ceux des deux fournisseurs.
        assertEquals("JT", store.programmes[id]!!.single().title)
        assertEquals(listOf("King", "Atlas"), guides.takeLast(2))
    }

    @Test
    fun `one provider down does not hold the other back`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        repository.refresh(king)
        repository.refresh(atlas)
        val id = repository.combine(listOf(king, atlas))!!
        repository.refresh(id)

        now += 24 * HOUR
        documents.remove("atlas")
        documents["king"] = playlist("TF1")
        val result = repository.refresh(id)

        assertEquals(RefreshResult.Failure(SourceError.FileNotFound), result)
        assertEquals(SourceError.FileNotFound, store.source(id).status.error)
        // King est à jour, Atlas garde ce qu'il avait.
        assertEquals(listOf("TF1", "TF1", "DAZN 1", "DAZN 2"), names(id))

        // Atlas revient : l'erreur s'efface.
        now += HOUR
        documents["atlas"] = playlist("DAZN 1")
        assertTrue(repository.refresh(id) is RefreshResult.Success)
        assertNull(store.source(id).status.error)
    }

    @Test
    fun `a full storage while the list is built keeps the previous one`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        val id = repository.combine(listOf(king, atlas))!!
        repository.refresh(id)
        now += HOUR
        repository.refresh(king)
        store.failOnReplaceChannels = IllegalStateException("plein")

        assertTrue(repository.refresh(id, due = { false }) is RefreshResult.Failure)
        assertEquals(5, names(id).size)
        store.failOnReplaceChannels = null
        now += HOUR
        assertTrue(repository.refresh(id, due = { false }) is RefreshResult.Success)
    }

    @Test
    fun `deleting a playlist takes it out of the combined ones`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        val iron = add("Iron")
        val two = repository.combine(listOf(king, atlas))!!
        val three = repository.combine(listOf(king, atlas, iron))!!
        repository.refresh(two)
        repository.refresh(three)
        now += HOUR

        repository.delete(atlas)

        // Il ne restait que King : plus rien à réunir. L'autre continue sans Atlas.
        assertNull(store.getSource(two))
        assertEquals(listOf(king, iron), store.source(three).members)
        assertEquals(listOf("TF1", "Canal+", "beIN 1"), names(three))

        // Supprimer la playlist réunie ne touche pas aux autres.
        repository.delete(three)
        assertEquals(listOf(king, iron), store.getSources().map { it.id })
        assertEquals(listOf("TF1", "Canal+"), names(king))
    }

    @Test
    fun `refreshing everything loads each playlist once`() = runBlocking {
        val king = add("King")
        val atlas = add("Atlas")
        val id = repository.combine(listOf(king, atlas))!!
        repository.refresh(id)
        loaded.clear()
        now += HOUR

        val results = repository.refreshAll()

        assertEquals(listOf(king, atlas, id), results.keys.toList())
        assertEquals(listOf("king", "atlas"), loaded)
        assertEquals(2, store.assembled.size)
        assertFalse(id in repository.refreshing.value)
    }

    private companion object {
        const val HOUR = 60 * 60_000L
        val GUIDE = """
            <tv>
              <channel id="tf1.fr"><display-name>TF1</display-name></channel>
              <programme start="20240101110000 +0000" stop="20240103130000 +0000" channel="tf1.fr"><title>JT</title></programme>
            </tv>
        """.trimIndent()
    }
}
