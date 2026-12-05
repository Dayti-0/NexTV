package tv.nextv.app.data.db

import android.app.Application
import androidx.paging.PagingSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.EpisodeInfo
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Outil de mesure (ignoré sans `LIST_PROBE`) : temps des requêtes des listes (chaînes, films, séries, catégories) sur une
 * grosse playlist fabriquée — `LIST_PROBE=1`, et au besoin `PROBE_LIVE` (chaînes, 1 500), `PROBE_MOVIES` (40 000),
 * `PROBE_EPISODES` (30 000). Lancer avec `--rerun` ; les temps sont dans la sortie du test (lignes « PROBE »). Une Fire
 * TV est bien plus lente que cette machine : comparer avant / après, pas les valeurs elles-mêmes.
 *
 * Mesuré le 5/12/2026 (40 000 films) : une page de films d'une catégorie 200 → 12 ms, tous les films 220 → 80 ms,
 * recherche 240 → 130 ms, catégories de films 104 → 30 ms. Avec `PROBE_LIVE=10000` (13 000 chaînes) : une catégorie de
 * chaînes 17 → 8 ms, zapping depuis la fin d'une catégorie 13 → 4 ms.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ListQueryProbeTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val container = AppContainer(application)

    private fun count(name: String, default: Int) = System.getenv(name)?.toIntOrNull() ?: default

    private fun <T : Any> time(label: String, block: suspend () -> T) = runBlocking {
        var size = -1
        val times = (1..3).map {
            val start = System.nanoTime()
            size = when (val result = block()) {
                is PagingSource.LoadResult.Page<*, *> -> result.data.size
                is List<*> -> result.size
                else -> -1
            }
            (System.nanoTime() - start) / 1_000_000
        }
        println("PROBE $label : ${times.joinToString(" / ")} ms ($size lignes)")
    }

    @Test
    fun probe() {
        assumeTrue(System.getenv("LIST_PROBE") != null)
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Grosse", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
        val channels = ArrayList<Channel>()
        var n = 0
        fun live(name: String, group: String): Channel {
            val parsed = QualityParser.parse(name)
            return Channel(
                position = n++, name = name, stream = StreamDescriptor("http://h/live/$n.ts"), groupTitle = group, kind = ContentKind.LIVE,
                title = parsed.baseName, variantKey = LiveVariants.key(parsed.variantKey), quality = parsed.quality, audio = parsed.audioRank,
            )
        }
        // 40 catégories d'un seul tenant, comme dans une vraie playlist.
        val liveCount = count("PROBE_LIVE", 1500)
        repeat(liveCount) { i ->
            channels += live("FR| CHAINE $i HD", "Groupe ${i * 40 / liveCount}")
            if (i % 3 == 0) channels += live("FR| CHAINE $i FHD", "Groupe ${i * 40 / liveCount}")
        }
        val movies = count("PROBE_MOVIES", 40_000)
        repeat(movies) { i ->
            // Une copie sur dix : même film, autre catégorie.
            val title = "Film numero ${i % (movies * 9 / 10)}"
            channels += Channel(position = n++, name = title, stream = StreamDescriptor("http://h/movie/$i.mkv"), groupTitle = "Films ${i % 60}", kind = ContentKind.MOVIE, title = title, year = 1990 + i % 30)
        }
        repeat(count("PROBE_EPISODES", 30_000)) { i ->
            val series = "Serie ${i / 20}"
            channels += Channel(
                position = n++, name = "$series S01E${i % 20}", stream = StreamDescriptor("http://h/series/$i.mkv"), groupTitle = "Series ${(i / 20) % 30}",
                kind = ContentKind.SERIES, title = series, episode = EpisodeInfo(series, 1, i % 20 + 1),
            )
        }
        runBlocking { container.playlistStore.replaceChannels(sourceId, channels) }
        val dao = container.channelDao
        // Quelques centaines de films « déjà vus » : rangés en fin de liste.
        val seen = runBlocking { dao.movieRow(sourceId, null, 5000).map { it.itemKey } }.take(300)
        val database = AppContainer::class.java.getDeclaredField("database").apply { isAccessible = true }.get(container) as NexTvDatabase
        runBlocking { database.seenTitleDao().replace(sourceId, seen) }

        // Ouverture d'une liste : nombre de lignes puis première page (180 = 3 pages de l'accueil), comme Paging.
        fun <V : Any> opening(source: () -> PagingSource<Int, V>) = suspend { source().load(PagingSource.LoadParams.Refresh(null, 180, false)) }
        val now = System.currentTimeMillis()
        time("chaînes, toutes", opening { dao.pageChannels(sourceId, 0, "", "", now) })
        time("chaînes, une catégorie", opening { dao.pageChannels(sourceId, 1, "Groupe 3", "", now) })
        time("chaînes, recherche", opening { dao.pageChannels(sourceId, 0, "", "Chaine 12", now) })
        // Zapping depuis la dernière chaîne de la plus petite catégorie placée en tête : aucune suivante dans la catégorie,
        // toute la fin de la liste est parcourue.
        val (zapGroup, lastInGroup) = database.openHelper.readableDatabase.query(
            "SELECT IFNULL(listGroup, ''), MAX(listOrder) FROM channels WHERE kind = 'LIVE' GROUP BY IFNULL(listGroup, '') " +
                "ORDER BY MIN(listOrder) LIMIT 1",
        ).use { it.moveToFirst(); it.getString(0) to it.getInt(1) }
        println("PROBE catégorie « $zapGroup », dernier rang $lastInGroup")
        time("zapping, fin de catégorie") { listOfNotNull(dao.nextChannelId(sourceId, 1, zapGroup, lastInGroup)) }
        time("zapping, début de catégorie") { listOfNotNull(dao.previousChannelId(sourceId, 1, zapGroup, 0)) }
        time("zapping, toutes") { listOfNotNull(dao.nextChannelId(sourceId, 0, "", 10)) }
        time("place dans la catégorie") { listOf(dao.indexInList(sourceId, 1, zapGroup, lastInGroup)) }
        time("films, tous", opening { dao.pageMovies(sourceId, 0, "", "") })
        time("films, page lointaine") { dao.pageMovies(sourceId, 0, "", "").load(PagingSource.LoadParams.Append(movies / 2, 60, false)) }
        time("films, une catégorie", opening { dao.pageMovies(sourceId, 1, "Films 7", "") })
        time("films, recherche", opening { dao.pageMovies(sourceId, 0, "", "numero 123") })
        time("séries, toutes", opening { dao.pageSeries(sourceId, 0, "", "") })
        time("séries, une catégorie", opening { dao.pageSeries(sourceId, 1, "Series 3", "") })
        time("séries, recherche", opening { dao.pageSeries(sourceId, 0, "", "Serie 12") })
        time("rangée de films") { dao.movieRow(sourceId, "Films 7", 40) }
        time("rangée de séries") { dao.seriesRow(sourceId, "Series 3", 40) }
        time("catégories de films") { dao.observeContentGroups(sourceId, "MOVIE").first() }
        time("catégories de séries") { dao.observeContentGroups(sourceId, "SERIES").first() }
        time("catégories de films (réglages)") { dao.observeAllGroups(sourceId, "MOVIE").first() }
    }
}
