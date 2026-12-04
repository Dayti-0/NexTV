package tv.nextv.app.ui.detail

import android.app.Application
import android.os.Looper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.EpisodeInfo
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Fiche d'une série commencée : elle s'ouvre sur la saison de l'épisode en cours (avant : toujours la saison 1), et la
 * suit au retour du lecteur, tant qu'aucune saison n'a été choisie à la main.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SeriesSheetSeasonTest {

    private val container = AppContainer(RuntimeEnvironment.getApplication())

    private fun idle(until: () -> Boolean) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (until()) return
            Thread.sleep(10)
        }
    }

    /** Série de trois saisons (3, 2 et 2 épisodes) ; rend la source et les épisodes par saison. */
    private fun series(): Pair<Long, List<List<Long>>> = runBlocking {
        val id = container.sourceRepository.add(SourceInput("P", SourceLocation.Remote("http://example.com/p.m3u")))
        val numbers = listOf(1 to 1, 1 to 2, 1 to 3, 2 to 1, 2 to 2, 3 to 1, 3 to 2)
        container.playlistStore.replaceChannels(
            id,
            numbers.mapIndexed { position, (season, episode) ->
                Channel(
                    position = position, name = "Les Voisins S0${season} E0$episode", stream = StreamDescriptor("http://example.com/s/$position.mkv"),
                    groupTitle = "Séries", kind = ContentKind.SERIES, title = "Les Voisins", episode = EpisodeInfo("Les Voisins", season, episode),
                )
            },
        ) {}
        val episodes = container.channelDao.episodes(id, "series:les voisins")
        id to episodes.groupBy { it.season }.toSortedMap(compareBy { it ?: 0 }).values.map { list -> list.map { it.id } }
    }

    private fun progress(sourceId: Long, episodeId: Long, positionMs: Long = 600_000) = ProgressEntity(
        sourceId = sourceId, itemKey = "series:les voisins", kind = ContentKind.SERIES.name, channelId = episodeId, title = "Les Voisins",
        episodeLabel = "S02E02", logoUrl = null, positionMs = positionMs, durationMs = 2_400_000, updatedAt = 0,
    )

    @Test
    fun theSheetOpensOnTheSeasonOfTheEpisodeBeingWatched() {
        val (sourceId, seasons) = series()
        runBlocking { container.progress.save(progress(sourceId, seasons[1][1])) }
        val viewModel = DetailViewModel(container, seasons[0][0], ContentKind.SERIES)
        idle { viewModel.state.value.progress != null }
        val state = viewModel.state.value
        assertEquals(listOf(1, 2, 3), state.seasons.map { it.number })
        assertEquals("Saison de l'épisode en cours", 1, state.selectedSeason)
        // Épisode suivant d'une autre saison (fin de S02E02) : la fiche le suit.
        runBlocking { container.progress.saveNext(progress(sourceId, seasons[2][0], positionMs = 0)) }
        idle { viewModel.state.value.progress?.channelId == seasons[2][0] }
        assertEquals(2, viewModel.state.value.selectedSeason)
        // Saison choisie à la main : elle reste, même si l'épisode en cours change.
        viewModel.selectSeason(0)
        runBlocking { container.progress.save(progress(sourceId, seasons[1][0])) }
        idle { viewModel.state.value.progress?.channelId == seasons[1][0] }
        assertEquals(0, viewModel.state.value.selectedSeason)
    }

    /**
     * Reprise notée sur une copie que la fiche ne montre pas (deux copies d'un épisode, la fiche en garde une) : la
     * copie montrée est « En cours », et sa saison est ouverte.
     */
    @Test
    fun anotherCopyOfTheEpisodeBeingWatchedIsShownAsCurrent() {
        fun row(id: Long, name: String, season: Int, episode: Int) =
            tv.nextv.app.data.db.EpisodeRow(id = id, name = name, season = season, episode = episode, logoUrl = null, streamSupport = "SUPPORTED", streamUrl = "http://example.com/$id.mkv")
        val all = listOf(
            row(1, "Lupin S01 E01", 1, 1),
            row(2, "Lupin S02 E01", 2, 1), row(3, "Lupin (VOSTFR) S02 E01", 2, 1),
            row(4, "Lupin S02 E02", 2, 2),
        )
        val seasons = distinctEpisodes(all).groupBy { it.season }.map { (number, episodes) -> Season(number, episodes) }
        assertEquals(listOf(1L, 2L, 4L), seasons.flatMap { it.episodes }.map { it.id })
        assertEquals(2L, shownEpisode(seasons, all, 3L)?.id)
        assertEquals(1, seasonIndexOf(seasons, shownEpisode(seasons, all, 3L)?.id))
        assertEquals(4L, shownEpisode(seasons, all, 4L)?.id)
        assertEquals(null, shownEpisode(seasons, all, 99L))
        assertEquals(null, shownEpisode(seasons, all, null))
    }

    @Test
    fun aSeriesNotStartedOpensOnTheFirstSeason() {
        val (_, seasons) = series()
        val viewModel = DetailViewModel(container, seasons[2][1], ContentKind.SERIES)
        idle { viewModel.state.value.seasons.isNotEmpty() }
        assertEquals(0, viewModel.state.value.selectedSeason)
        assertEquals(-1, seasonIndexOf(viewModel.state.value.seasons, null))
        assertEquals(2, seasonIndexOf(viewModel.state.value.seasons, seasons[2][1]))
    }
}
