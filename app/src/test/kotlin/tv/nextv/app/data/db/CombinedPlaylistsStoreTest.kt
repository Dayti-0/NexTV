package tv.nextv.app.data.db

import android.app.Application
import androidx.paging.PagingSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.app.data.progress.WatchedRepository
import tv.nextv.app.ui.detail.movieVersions
import tv.nextv.core.catalog.InternetRadios
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.io.OpenRequest
import tv.nextv.core.io.OpenedContent
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceStatus
import tv.nextv.core.repository.RefreshResult
import tv.nextv.core.repository.SourceInput
import tv.nextv.core.source.M3uPlaylistLoader

/**
 * Playlists réunies (« King + Atlas ») dans la vraie base : une ligne par chaîne, film et série avec les versions des deux
 * fournisseurs derrière elle, et ce que la personne avait déjà dans chacune (favoris, catégories masquées, reprises, « Déjà vu »,
 * chaînes récentes). King et Atlas ne changent pas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CombinedPlaylistsStoreTest {

    private val container = AppContainer(RuntimeEnvironment.getApplication())
    private val dao get() = container.channelDao
    private val repository get() = container.sourceRepository
    private val store get() = container.playlistStore

    private class Entry(val group: String, val name: String, val path: String)

    private fun live(name: String, group: String = "FRANCE") = Entry(group, name, "live")
    private fun movie(name: String, group: String = "Films") = Entry(group, name, "movie")
    private fun episode(name: String, group: String = "Séries") = Entry(group, name, "series")

    /** Playlist d'un fournisseur, lue avec les vraies règles (noms, qualités, radios de l'appli…) ; [later] : rechargée après. */
    private suspend fun load(id: Long, host: String, entries: List<Entry>, later: Boolean = false) {
        val text = buildString {
            appendLine("#EXTM3U")
            for (entry in entries) {
                appendLine("#EXTINF:-1 group-title=\"${entry.group}\",${entry.name}")
                val stream = Integer.toHexString(entry.name.hashCode())
                appendLine("http://$host.example.com/${entry.path}/u/p/$stream.${if (entry.path == "live") "ts" else "mkv"}")
            }
        }
        val opener = object : ContentOpener {
            override fun supports(location: SourceLocation) = true
            override suspend fun open(location: SourceLocation, request: OpenRequest) = OpenedContent(text.toByteArray().inputStream())
        }
        val channels = M3uPlaylistLoader(opener, internetRadios = true).load(PlaylistSource(name = "P", location = SourceLocation.LocalDocument("doc", "p.m3u")), null).channels
        store.replaceChannels(id, channels) {}
        val at = System.currentTimeMillis() + if (later) 60_000 else 0
        store.updateStatus(id, SourceStatus(lastAttemptAtMillis = at, lastSuccessAtMillis = at, channelCount = channels.size))
    }

    private suspend fun playlist(host: String, vararg entries: Entry): Long {
        val id = repository.add(SourceInput(host.replaceFirstChar { it.uppercase() }, SourceLocation.Remote("http://$host.example.com/p.m3u")))
        load(id, host, entries.toList())
        return id
    }

    /** Réunit [ids] et charge la liste, comme le fait « Réunir » : rien n'est téléchargé, chacune a déjà ses chaînes. */
    private suspend fun combined(vararg ids: Long): Long {
        val id = checkNotNull(repository.combine(ids.toList()))
        assertTrue(repository.refresh(id, includeEpg = false) is RefreshResult.Success)
        return id
    }

    private suspend fun <T : Any> PagingSource<Int, T>.all(): List<T> =
        (load(PagingSource.LoadParams.Refresh(null, 500, false)) as PagingSource.LoadResult.Page).data

    private suspend fun channels(sourceId: Long) = dao.pageChannels(sourceId, 0, "", "", 0).all().filter { it.groupTitle !in RADIOS }
    private suspend fun movies(sourceId: Long) = dao.pageMovies(sourceId, 0, "", "").all()
    private suspend fun series(sourceId: Long) = dao.pageSeries(sourceId, 0, "", "").all()

    private val king = arrayOf(
        live("|FR| TF1 HD"), live("|FR| TF1 FHD"), live("|FR| M6 HD"), live("|FR| CANAL+ SPORT FHD"),
        movie("À la dérive (2018) FHD"), movie("Arrival (2016) HD"),
        episode("Lost S01 E01"), episode("Lost S01 E02"),
    )
    private val atlas = arrayOf(
        live("DAZN EVENT 1", "SPORT FR"), live("TF1 FHD"), live("TF1 4K"), live("M6 FHD"),
        movie("À la dérive"), movie("Dune (2021)"), movie("Arrival (2016) HD"),
        episode("Lost S01 E01"), episode("Lost S01 E02"), episode("Lost S01 E03"), episode("Dark S01 E01"),
    )

    @Test
    fun aChannelOfBothProvidersIsOneTileWithTheVersionsOfBoth() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas)
        val id = combined(first, second)

        // Chaque chaîne une fois, dans l'ordre rangé ; la meilleure version s'affiche, d'où qu'elle vienne.
        val shown = channels(id)
        assertEquals(listOf("TF1 4K", "M6 FHD", "|FR| CANAL+ SPORT FHD", "DAZN EVENT 1"), shown.map { it.name })
        val tf1 = checkNotNull(dao.get(shown.first().id))
        assertEquals(second, tf1.originId)
        assertEquals(second, tf1.providerId)
        assertEquals("live:fr tf1", tf1.itemKey)
        val versions = dao.variants(id, tf1.variantKey)
        assertEquals(setOf(first to "HD", first to "FHD", second to "FHD", second to "UHD"), versions.map { it.originId to it.quality }.toSet())
        assertEquals(4, versions.size)
        // Recherche : une ligne aussi.
        assertEquals(listOf("TF1 4K"), dao.pageChannels(id, 0, "", "tf1", 0).all().map { it.name })

        // Les radios que l'appli ajoute à chaque playlist n'y sont qu'une fois.
        suspend fun radios(source: Long) = dao.liveToCombine(source).count { it.groupTitle in RADIOS }
        assertTrue(radios(first) > 10)
        assertEquals(radios(first), radios(id))

        // King et Atlas restent telles quelles.
        assertEquals(listOf("|FR| TF1 FHD", "|FR| M6 HD", "|FR| CANAL+ SPORT FHD"), channels(first).map { it.name })
        assertEquals(3, channels(second).size)
        assertEquals("King + Atlas", store.getSource(id)?.name)
        assertEquals(listOf(first, second), store.getSource(id)?.members)
    }

    @Test
    fun aFilmOfBothProvidersIsOnePosterWithTheVersionsOfBoth() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas)
        val id = combined(first, second)

        // « À la dérive » sans année chez Atlas : le même film que celui de King.
        assertEquals(listOf("Arrival", "Dune", "À la dérive"), movies(id).map { it.title }.sorted())
        val drift = movies(id).first { it.title == "À la dérive" }
        assertEquals("movie:a la derive:2018", drift.itemKey)
        assertEquals(listOf(first, second), dao.movieVersions(id, drift.itemKey, drift.id).map { it.originId })
        // Rien ne les distingue que leur fournisseur : son nom.
        val arrival = movies(id).first { it.title == "Arrival" }
        val versions = movieVersions(dao.movieVersions(id, arrival.itemKey, arrival.id), arrival.id, providers = mapOf(first to "King", second to "Atlas"))
        assertEquals(listOf("HD · King", "HD · Atlas"), versions.map { it.label })
        // Copie de l'autre fournisseur, quand le premier ne donne pas le film.
        val opened = checkNotNull(dao.get(arrival.id))
        val elsewhere = dao.copiesElsewhere(id, opened.originId, opened.kind, opened.itemKey, null, null, opened.qualityRank)
        assertEquals(listOf(second), elsewhere.map { it.originId })
        assertEquals(2, movies(first).size)
        assertEquals("movie:a la derive:", movies(second).first { it.title == "À la dérive" }.itemKey)
    }

    @Test
    fun aSeriesOfBothProvidersHasTheEpisodesOfBothOnceOpened() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas)
        val id = combined(first, second)

        val listed = series(id)
        assertEquals(listOf("Dark", "Lost"), listed.map { it.title }.sorted())
        // Trois épisodes chez Atlas : le plus grand nombre est annoncé.
        assertEquals(3, checkNotNull(dao.get(listed.first { it.title == "Lost" }.id)).variantCount)
        // Les épisodes ne sont copiés qu'à l'ouverture de la série, et une seule fois.
        val lost = "series:lost"
        assertEquals(2, dao.episodeRows(id, lost).size)
        assertEquals(1, dao.seasonCount(id, lost))
        val episodes = dao.episodes(id, lost)
        assertEquals(
            listOf(first to 1, first to 2, second to 1, second to 2, second to 3),
            episodes.map { it.originId to it.episode }.sortedWith(compareBy({ it.first }, { it.second })),
        )
        assertEquals(episodes.map { it.id }, dao.episodes(id, lost).map { it.id })
        assertEquals(listOf("Dark", "Lost"), series(id).map { it.title }.sorted())
        // Playlist ordinaire : tout y est déjà.
        assertEquals(emptyList<SeriesPartRow>(), dao.missingEpisodes(first, lost))
        assertEquals(2, dao.episodes(first, lost).size)
    }

    @Test
    fun whatWasSavedInEachPlaylistIsInTheNewOne() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas, live("CNN", "USA"), live("TF1 SD", "FRANCE SD"))
        container.favorites.toggle(first, ContentKind.LIVE, "live:fr m6", "M6", null)
        container.favorites.toggle(second, ContentKind.LIVE, "live:tf1", "TF1", null)
        container.favorites.toggle(second, ContentKind.MOVIE, "movie:a la derive:", "À la dérive", null)
        container.favorites.toggleGuideSelection(first, "live:fr tf1", "TF1", null)
        container.hiddenGroupDao.hide(HiddenGroupEntity(second, "LIVE", "USA"))
        container.hiddenGroupDao.hide(HiddenGroupEntity(second, "MOVIE", "Films"))
        val now = System.currentTimeMillis()
        fun progress(source: Long, key: String, kind: String, label: String?, position: Long, at: Long) = ProgressEntity(
            sourceId = source, itemKey = key, kind = kind, channelId = 5, title = key, episodeLabel = label, logoUrl = null,
            positionMs = position, durationMs = 6_000_000, updatedAt = at,
        )
        container.progress.replace(progress(second, "movie:a la derive:", "MOVIE", null, 1_200_000, now))
        container.progress.replace(progress(first, "series:lost", "SERIES", "S01E02", 900_000, now - 5_000))
        container.progress.replace(progress(second, "series:lost", "SERIES", "S01E03", 600_000, now))
        val seen = WatchedRepository.episodeKey("series:lost", 1, 1, "")
        container.watched.mark(first, seen)
        container.watched.mark(second, "movie:a la derive:")
        container.settings.addRecentChannel(second, "live:dazn event 1")
        container.settings.addRecentChannel(second, "live:tf1")
        container.settings.addRecentChannel(first, "live:fr m6")

        val id = combined(first, second)

        // Favoris : ceux de King, puis ceux d'Atlas, sous la clé de la même chaîne ou du même film.
        assertEquals(listOf("live:fr m6", "live:fr tf1"), dao.observeFavoriteChannels(id, 0).first().map { it.itemKey })
        assertTrue("movie:a la derive:2018" in container.favorites.observeKeys(id).first())
        assertEquals(listOf("live:fr tf1"), container.favorites.observeGuideSelection(id).first())
        // Catégorie masquée chez Atlas : masquée ; sauf celle que King montre.
        assertTrue(container.hiddenGroupDao.isHidden(id, "LIVE", "USA"))
        assertFalse(container.hiddenGroupDao.isHidden(id, "MOVIE", "Films"))
        // Reprises : la plus récente de chaque titre, rattachée à sa ligne.
        val drift = checkNotNull(container.progress.get(id, "movie:a la derive:2018"))
        assertEquals(1_200_000L, drift.positionMs)
        assertEquals("movie:a la derive:2018", dao.get(drift.channelId)?.itemKey)
        val lost = checkNotNull(container.progress.get(id, "series:lost"))
        assertEquals("S01E03", lost.episodeLabel)
        assertEquals(second to 3, dao.get(lost.channelId)?.let { it.originId to it.episode })
        assertEquals(setOf(seen, "movie:a la derive:2018"), container.watched.observeKeys(id).first())
        // Chaînes récentes : celles de King d'abord (réglages communs aux tests : d'autres peuvent s'y trouver).
        val recent = listOf("live:fr m6", "live:fr tf1", "live:dazn event 1")
        assertEquals(recent, container.settings.recentChannels(id).first().filter { it in recent })

        // Actualisée ensuite : rien n'est repris une seconde fois.
        container.favorites.toggle(id, ContentKind.LIVE, "live:fr m6", "M6", null)
        load(first, "king", king.toList(), later = true)
        repository.refresh(id, includeEpg = false, due = { false })
        assertEquals(listOf("live:fr tf1"), dao.observeFavoriteChannels(id, 0).first().map { it.itemKey })
    }

    @Test
    fun aReloadedPlaylistChangesTheListButNotItsRowNumbers() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas)
        val id = combined(first, second)
        val before = channels(id).associate { it.name to it.id }
        dao.setEpg(before.getValue("M6 FHD"), "M6.fr")
        val episodes = dao.episodes(id, "series:lost").map { it.id }.toSet()

        // Atlas retire M6, ajoute Arte et un épisode : sa propre actualisation, puis celle de la liste réunie.
        load(second, "atlas", atlas.filter { it.name != "TF1 4K" } + live("ARTE FHD") + episode("Lost S01 E04"), later = true)
        assertTrue(repository.refresh(id, includeEpg = false, due = { false }) is RefreshResult.Success)

        val after = channels(id)
        assertEquals(listOf("|FR| TF1 FHD", "M6 FHD", "ARTE FHD", "|FR| CANAL+ SPORT FHD", "DAZN EVENT 1"), after.map { it.name })
        for (row in after) before[row.name]?.let { assertEquals(row.name, it, row.id) }
        // Chaîne du guide et épisodes de la série ouverte : gardés.
        assertEquals("M6.fr", dao.get(before.getValue("M6 FHD"))?.epgChannelId)
        val now = dao.episodeRows(id, "series:lost").map { it.id }
        assertEquals(6, now.size)
        assertTrue(now.containsAll(episodes))

        // Rien de nouveau depuis : la liste n'est pas refaite.
        val stamp = store.getSource(id)?.status?.lastSuccessAtMillis
        repository.refresh(id, includeEpg = false, due = { false })
        assertEquals(stamp, store.getSource(id)?.status?.lastSuccessAtMillis)
    }

    @Test
    fun deletingOneOfThemDeletesOnlyWhatHasNothingLeftToCombine() = runBlocking {
        val first = playlist("king", *king)
        val second = playlist("atlas", *atlas)
        val third = playlist("iron", live("TF1 FHD"), live("RMC SPORT 1 FHD"))
        val pair = combined(first, second)
        val all = combined(first, second, third)
        assertNotEquals(pair, all)

        repository.delete(second)
        assertNull(store.getSource(pair))
        assertEquals(listOf(first, third), store.getSource(all)?.members)
        assertEquals(listOf("|FR| TF1 FHD", "|FR| M6 HD", "|FR| CANAL+ SPORT FHD", "RMC SPORT 1 FHD"), channels(all).map { it.name })

        repository.delete(all)
        assertNotNull(store.getSource(first))
        assertEquals(3, channels(first).size)
        assertEquals(0, dao.count(all, "LIVE"))
    }

    /** « Rassembler les chaînes » désactivé : les listes gardent les noms et l'ordre de chaque playlist, l'une après l'autre. */
    @Test
    fun withoutMergedChannelsTheOrderOfEachPlaylistIsKept() = runBlocking {
        container.settings.setMergeChannels(false)
        try {
            val first = playlist("king", *king)
            val second = playlist("atlas", *atlas)
            val id = combined(first, second)
            assertEquals(listOf("TF1 4K", "M6 FHD", "|FR| CANAL+ SPORT FHD", "DAZN EVENT 1").toSet(), channels(id).map { it.name }.toSet())
            assertEquals(4, dao.variants(id, checkNotNull(dao.get(channels(id).first { it.name == "TF1 4K" }.id)).variantKey).size)
        } finally {
            container.settings.setMergeChannels(true)
        }
    }

    /**
     * Une copie a toutes les colonnes de la ligne copiée : une colonne ajoutée à [ChannelEntity] sans l'être aux copies perdrait sa
     * valeur sans que rien ne le montre.
     */
    @Test
    fun aCopyKeepsEveryColumn() = runBlocking {
        val first = playlist("king", live("TF1"))
        val second = playlist("atlas", live("M6"))
        val list = checkNotNull(repository.combine(listOf(first, second)))
        fun full(kind: String, position: Int) = ChannelEntity(
            sourceId = second, position = position, name = "Nom", groupTitle = "Catégorie", logoUrl = "http://logo", tvgId = "tvg", tvgName = "tvg-name",
            channelNumber = "12", streamUrl = "http://atlas.example.com/movie/u/p/$position.mkv", streamHeaders = "en-têtes", streamFormat = "PROGRESSIVE",
            streamSupport = "PARTIAL", streamIssues = "ISSUE", epgChannelId = "epg", kind = kind, title = "Titre", variantKey = "version", quality = "FHD",
            year = 2001, seriesName = "Série", season = 2, episode = 3, qualityRank = 4, isPrimary = kind != "MOVIE", variantCount = 9, itemKey = "$kind:titre",
            catchupDays = 5, audio = 1, lineup = 60, listOrder = 80, theme = "Thème", listGroup = "Rubrique", niceTitle = "Nom propre", baseTitle = "Nom de base",
            french = false,
        )
        val empty = ChannelEntity(
            sourceId = 0, position = 0, name = "", groupTitle = null, logoUrl = null, tvgId = null, tvgName = null, channelNumber = null, streamUrl = "",
            streamHeaders = "", streamFormat = "", streamSupport = "", streamIssues = "",
        )
        // Une nouvelle colonne doit avoir ici une autre valeur que celle par défaut, sinon sa copie ne serait pas vérifiée.
        val same = ChannelEntity::class.java.declaredFields.filter { field ->
            field.isAccessible = true
            !field.isSynthetic && field.name !in setOf("id", "originId", "Companion", "\$stable") && field.get(full("MOVIE", 500)) == field.get(empty)
        }.map { it.name }
        assertEquals(emptyList<String>(), same)

        dao.insertAll(listOf(full("MOVIE", 500), full("SERIES", 501)))
        store.assemble(list, first = true) { _, _ -> }

        val offset = CombinedPlaylists.BLOCK
        for (kind in listOf("MOVIE", "SERIES")) {
            val row = checkNotNull(dao.byIds(dao.idsAndUrls(second, 0, 100).map { it.id }).first { it.kind == kind })
            val copy = checkNotNull(dao.get(CombinedPlaylists.copyId(row.id, list)))
            assertEquals(
                row.copy(
                    id = copy.id, sourceId = list, originId = second, epgChannelId = null,
                    position = row.position + offset, lineup = row.lineup + offset, listOrder = row.listOrder + offset,
                ),
                copy,
            )
            assertEquals(row.id, CombinedPlaylists.originalId(copy.id))
        }
    }

    private companion object {
        val RADIOS = setOf(InternetRadios.GROUP, InternetRadios.FRENCH_GROUP)
    }
}
