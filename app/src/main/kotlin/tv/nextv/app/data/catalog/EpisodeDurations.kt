package tv.nextv.app.data.catalog

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.nextv.app.data.db.ItemKeys
import tv.nextv.core.catalog.ContentClassifier
import tv.nextv.core.catalog.VodCategories
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.source.Catchup
import tv.nextv.core.source.XtreamSeries
import tv.nextv.core.source.XtreamSeriesInfo

/**
 * Série de la playlist retrouvée sur le serveur Xtream : durée de chaque épisode (secondes, par adresse de flux) et,
 * si le serveur les donne, identifiant TMDB et année de sortie (la bonne fiche parmi les séries du même nom).
 */
data class ServerSeries(val durations: Map<String, Int>, val tmdbId: Long? = null, val year: Int? = null)

/**
 * Série de la playlist sur le serveur Xtream : durée des épisodes, celle de chaque fichier, que le serveur connaît
 * (`get_series_info`), même pour une série trop récente pour que TMDB la donne ; identifiant TMDB de la série.
 *
 * La playlist ne dit pas quelle série du serveur est la sienne : elle est retrouvée par sa catégorie (le groupe de la
 * playlist, `get_series_categories`), puis par son titre parmi les séries de cette catégorie (`get_series`, tout le
 * catalogue si la catégorie n'y est pas), et retenue si ses épisodes sont bien ceux de la playlist (mêmes identifiants
 * de flux). Résultats gardés en mémoire pendant la session : la fiche rouverte ne redemande rien.
 *
 * @param wholeCatalog faux : jamais tout le catalogue (plusieurs dizaines de Mo à lire d'un coup, de quoi faire fermer
 * l'appli par le système sur une Fire TV de 1 Go).
 */
class EpisodeDurations(
    private val source: suspend (Long) -> PlaylistSource?,
    private val categories: suspend (PlaylistSource) -> Map<String, String>?,
    private val series: suspend (PlaylistSource, String?) -> List<XtreamSeries>?,
    private val info: suspend (PlaylistSource, String) -> XtreamSeriesInfo?,
    private val wholeCatalog: Boolean = true,
) {
    private val lock = Mutex()

    /** Séries trouvées (durées par identifiant de flux, TMDB), par série de la playlist. */
    private val found = HashMap<String, XtreamSeriesInfo>()

    /** Catégories de séries, puis catalogue entier, par playlist. */
    private val categoriesBySource = HashMap<Long, Map<String, String>>()
    private val catalogBySource = HashMap<Long, List<XtreamSeries>>()

    /**
     * Durée de chaque épisode, en secondes, par adresse de flux ([episodeUrls]) ; vide si ce n'est pas une playlist
     * Xtream, si la série n'est pas retrouvée sur le serveur ou s'il ne répond pas.
     */
    suspend fun of(sourceId: Long, seriesKey: String, group: String?, episodeUrls: List<String>): Map<String, Int> =
        find(sourceId, seriesKey, group, episodeUrls)?.durations.orEmpty()

    /**
     * La série sur le serveur : durées par adresse de flux ([episodeUrls]), identifiant TMDB et année ; `null` si ce
     * n'est pas une playlist Xtream, si la série n'est pas retrouvée sur le serveur ou s'il ne répond pas.
     *
     * @param seriesKey clé de la série sans « series: » (titre en minuscules, voir [ItemKeys.normalize]).
     * @param group groupe de la playlist où la série est rangée.
     */
    suspend fun find(sourceId: Long, seriesKey: String, group: String?, episodeUrls: List<String>): ServerSeries? {
        // Épisodes servis par le serveur Xtream (« …/series/identifiant/mot de passe/12345.mkv »).
        val ids = episodeUrls.mapNotNull { url -> if ("/series/" in url) Catchup.streamId(url)?.let { it to url } else null }.toMap()
        if (ids.isEmpty() || seriesKey.isEmpty()) return null
        val cacheKey = "$sourceId|$seriesKey|${group.orEmpty()}"
        val known = lock.withLock { found[cacheKey] } ?: lookUp(sourceId, seriesKey, group, ids.keys)?.also { result ->
            lock.withLock { found[cacheKey] = result }
        } ?: return null
        val durations = ids.mapNotNull { (id, url) -> known.durations[id]?.let { url to it } }.toMap()
        return ServerSeries(durations, known.tmdbId, known.year)
    }

    private suspend fun lookUp(sourceId: Long, seriesKey: String, group: String?, ids: Set<String>): XtreamSeriesInfo? {
        val playlist = source(sourceId) ?: return null
        // Séries de la catégorie, puis, si la série n'y est pas, tout le catalogue.
        for (categoryId in categoryIds(sourceId, playlist, group)) {
            val inCategory = series(playlist, categoryId) ?: return null
            matching(playlist, inCategory, seriesKey, ids)?.let { return it }
        }
        if (!wholeCatalog) return NOT_FOUND
        val catalog = lock.withLock { catalogBySource[sourceId] } ?: series(playlist, null)?.also { lock.withLock { catalogBySource[sourceId] = it } } ?: return null
        return matching(playlist, catalog, seriesKey, ids) ?: NOT_FOUND
    }

    /**
     * Catégories du serveur qui portent le groupe de la série ([group]). La playlist lui donne un nom propre
     * ([VodCategories.properName] : « COREENNE | KOREA SERIES » → « Séries coréennes ») : le nom du serveur est comparé
     * tel quel et sous ce nom-là, sinon la catégorie n'était presque jamais trouvée (tout le catalogue lu à chaque fois).
     */
    private suspend fun categoryIds(sourceId: Long, playlist: PlaylistSource, group: String?): List<String> {
        val wanted = ItemKeys.normalize(group.orEmpty())
        if (wanted.isEmpty()) return emptyList()
        val all = lock.withLock { categoriesBySource[sourceId] }
            ?: categories(playlist)?.also { lock.withLock { categoriesBySource[sourceId] = it } }
            ?: return emptyList()
        return all.filterValues { name ->
            ItemKeys.normalize(name) == wanted || VodCategories.properName(name)?.let(ItemKeys::normalize) == wanted
        }.keys.take(MAX_CATEGORIES)
    }

    /** Fiche de la série de [list] qui porte ce titre et contient ces épisodes (la même en VF et en VOSTFR : la bonne). */
    private suspend fun matching(playlist: PlaylistSource, list: List<XtreamSeries>, seriesKey: String, ids: Set<String>): XtreamSeriesInfo? {
        val candidates = list.filter { titleKey(it.name) == seriesKey }.take(MAX_CANDIDATES)
        for (candidate in candidates) {
            val sheet = info(playlist, candidate.id) ?: continue
            // TMDB et année : ceux de la fiche, sinon ceux de la liste des séries.
            if (sheet.durations.keys.any { it in ids }) {
                return sheet.copy(tmdbId = sheet.tmdbId ?: candidate.tmdbId, year = sheet.year ?: candidate.year)
            }
        }
        return null
    }

    private companion object {
        /** Séries du même titre essayées (versions VF, VOSTFR, 4K…). */
        const val MAX_CANDIDATES = 4

        /** Catégories du serveur du même nom propre essayées (« DRAME » et « DRAME ( NETFLIX | PRIME ) » : « Drame »). */
        const val MAX_CATEGORIES = 3

        /** Série absente du serveur : gardée ainsi, la fiche rouverte ne redemande rien. */
        val NOT_FOUND = XtreamSeriesInfo(emptyMap())

        /** Clé du titre d'une série telle que le serveur l'écrit (« L'impératrice remariée (MULTI) FHD »). */
        fun titleKey(name: String): String = ItemKeys.normalize(ContentClassifier.seriesTitle(name))
    }
}
