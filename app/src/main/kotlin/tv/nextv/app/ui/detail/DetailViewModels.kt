package tv.nextv.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import tv.nextv.app.ui.home.toPoster
import tv.nextv.app.ui.home.PosterItem
import tv.nextv.app.ui.home.HomeLayout
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.app.AppContainer
import tv.nextv.app.R
import tv.nextv.app.data.catalog.MetadataState
import tv.nextv.app.data.catalog.ServerSeries
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.app.data.db.EpisodeRow
import tv.nextv.app.data.db.providerId
import tv.nextv.app.data.db.MovieVersionRow
import tv.nextv.app.ui.home.qualityLabel
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.catalog.ContentClassifier
import tv.nextv.core.meta.CastMember
import tv.nextv.core.meta.MediaType
import tv.nextv.app.data.db.ItemKeys
import tv.nextv.app.data.db.METADATA_CACHE_PREFIX
import tv.nextv.core.meta.MediaDetails
import tv.nextv.core.meta.TmdbError
import tv.nextv.core.model.ContentKind

/** Ce que la playlist elle-même dit du film ou de la série. */
data class PlaylistItem(
    val sourceId: Long,
    val firstId: Long,
    val title: String,
    val year: Int?,
    val logoUrl: String?,
    val itemKey: String,
    /** Qualité annoncée par la playlist ([tv.nextv.core.model.StreamQuality]), si elle l'indique. */
    val quality: String? = null,
)

data class Season(val number: Int?, val episodes: List<EpisodeRow>)

/**
 * Épisodes d'une série, un seul par numéro : le fournisseur en a parfois deux copies (« Épisode 1, Épisode 1,
 * Épisode 2… », vu sur la box le 28/11/2026). La même copie rangée deux fois ne compte qu'une fois ; entre deux copies
 * d'un même épisode, la version française passe avant une version multilingue ou sous-titrée, puis la première de la
 * playlist ([rows] dans son ordre). Les épisodes sans numéro restent tous.
 */
internal fun distinctEpisodes(rows: List<EpisodeRow>): List<EpisodeRow> {
    val copies = rows.distinctBy { it.streamUrl.ifEmpty { "id:" + it.id } }
    val best = HashMap<Pair<Int?, Int>, EpisodeRow>()
    for (row in copies) {
        val key = row.season to (row.episode ?: continue)
        val kept = best[key]
        if (kept == null || ContentClassifier.versionOf(row.name).rank > ContentClassifier.versionOf(kept.name).rank) best[key] = row
    }
    return copies.filter { row -> row.episode == null || best[row.season to row.episode] === row }
}

/** Rang de la saison qui contient l'épisode [episodeId] ; -1 si aucune. */
internal fun seasonIndexOf(seasons: List<Season>, episodeId: Long?): Int =
    if (episodeId == null) -1 else seasons.indexOfFirst { season -> season.episodes.any { it.id == episodeId } }

/**
 * Épisode de la fiche à reprendre : celui de la reprise ([episodeId]), ou, si c'est une autre copie que celle que la
 * fiche montre ([distinctEpisodes]), la copie montrée (même saison, même numéro) ; [all] : tous les épisodes.
 */
internal fun shownEpisode(seasons: List<Season>, all: List<EpisodeRow>, episodeId: Long?): EpisodeRow? {
    if (episodeId == null) return null
    val shown = seasons.flatMap { it.episodes }
    shown.firstOrNull { it.id == episodeId }?.let { return it }
    val row = all.firstOrNull { it.id == episodeId }?.takeIf { it.episode != null } ?: return null
    return shown.firstOrNull { it.season == row.season && it.episode == row.episode }
}

/**
 * Version d'un film : une de ses copies dans la playlist (« Truefrench », « FR », « VOSTFR », 4K…).
 *
 * @property label ce qui la distingue des autres (« TRUEFRENCH », « VOSTFR · 4K », sinon son titre quand le film est
 *   sous deux titres, sinon son fournisseur (playlists réunies), sinon sa catégorie) ; vide si rien ne la distingue (la fiche affiche
 *   alors son rang, « Version 2/3 »).
 */
data class MovieVersion(val id: Long, val label: String, val quality: String?)

/**
 * Versions d'un film à partir de ses copies ([rows], dans l'ordre de la playlist) : celle qui est ouverte
 * ([openedId]) en premier, une seule par flux (la même copie rangée dans deux catégories ne compte qu'une fois).
 * Avec [avoidUhd] (réglage « Masquer les chaînes 4K »), les versions 4K passent après les autres : la fiche
 * propose d'abord une version HD ou Full HD, la 4K reste au choix.
 *
 * @param providers playlists réunies : nom de chaque fournisseur ([MovieVersionRow.originId]).
 */
internal fun movieVersions(
    rows: List<MovieVersionRow>,
    openedId: Long,
    avoidUhd: Boolean = false,
    providers: Map<Long, String> = emptyMap(),
): List<MovieVersion> {
    val opened = rows.sortedByDescending { it.id == openedId }.distinctBy { it.streamUrl }
    val copies = if (avoidUhd) opened.sortedBy { it.quality == StreamQuality.UHD.name } else opened
    val base = copies.map { row ->
        listOfNotNull(ContentClassifier.versionOf(row.name).tag, qualityLabel(row.quality)).joinToString(" · ")
    }
    // Film sous deux titres (« Le Virtuose » et « The Virtuoso ») : le titre de chaque copie la distingue aussi.
    val titles = copies.map { ContentClassifier.movieTitle(it.name) }
    val named = if (titles.map(ItemKeys::normalize).distinct().size > 1) {
        base.mapIndexed { index, label -> listOf(label, titles[index]).filter { it.isNotEmpty() }.joinToString(" · ") }
    } else {
        base
    }
    // Même version chez deux fournisseurs : le nom de chacun.
    val provided = copies.mapIndexed { index, row -> listOfNotNull(named[index].ifEmpty { null }, providers[row.originId]).joinToString(" · ") }
    fun unique(labels: List<String>, index: Int) = labels[index].isNotEmpty() && labels.count { it == labels[index] } == 1
    return copies.mapIndexed { index, row ->
        val label = when {
            unique(base, index) -> base[index]
            unique(named, index) -> named[index]
            unique(provided, index) -> provided[index]
            // Même langue, même qualité et même titre (ou rien d'écrit) : la catégorie les distingue.
            else -> listOfNotNull(provided[index].ifEmpty { null }, row.groupTitle?.trim()?.ifEmpty { null }).joinToString(" · ")
        }
        MovieVersion(row.id, label, row.quality)
    }
}

data class DetailUiState(
    val item: PlaylistItem? = null,
    val metadata: MetadataState = MetadataState.Loading,
    val isFavorite: Boolean = false,
    /** Favoris de la playlist (clés) : étoile des titres similaires, ajoutés ou retirés d'un appui long. */
    val favoriteKeys: Set<String> = emptySet(),
    val seasons: List<Season> = emptyList(),
    val selectedSeason: Int = 0,
    val missing: Boolean = false,
    /** Lecture en cours (film commencé, épisode en cours de la série). */
    val progress: ProgressEntity? = null,
    /** Épisode de la fiche qui correspond à la reprise (voir [currentEpisode]). */
    val currentEpisodeId: Long? = null,
    /** Films et épisodes déjà vus (clés, voir [tv.nextv.app.data.progress.WatchedRepository]). */
    val watched: Set<String> = emptySet(),
    /** Titres de la même catégorie (fiche Streaming). */
    val similar: List<PosterItem> = emptyList(),
    /** Distribution (TMDB), par ordre d'importance. */
    val cast: List<CastMember> = emptyList(),
    /** Bandes-annonces des saisons lues sur TMDB (numéro de saison → identifiant YouTube, langue ; `null` : aucune). */
    val seasonTrailers: Map<Int, Pair<String, String>?> = emptyMap(),
    /** Durées des épisodes des saisons lues sur TMDB (numéro de saison → numéro d'épisode → minutes ; vide : aucune). */
    val seasonRuntimes: Map<Int, Map<Int, Int>> = emptyMap(),
    /** Durées des épisodes données par le serveur Xtream (identifiant de l'épisode → secondes). */
    val episodeSeconds: Map<Long, Int> = emptyMap(),
    /** Versions du film quand la playlist en a plusieurs (vide sinon) ; [PlaylistItem.firstId] est celle choisie. */
    val versions: List<MovieVersion> = emptyList(),
    val selectedVersion: Int = 0,
) {
    /**
     * Durée d'un épisode, en minutes : celle mesurée pendant sa lecture, sinon celle du fichier d'après le serveur
     * Xtream, sinon celle que TMDB donne pour lui, sinon la durée habituelle des épisodes de la série (numérotation de
     * la playlist différente de celle de TMDB, épisode sans saison). `null` tant que sa saison n'est pas lue sur TMDB
     * (et que le serveur ne l'a pas donnée), ou si rien ne la donne.
     */
    fun episodeMinutes(episode: EpisodeRow): Int? {
        progress?.takeIf { it.channelId == episode.id && it.durationMs >= 60_000 }?.let { return ((it.durationMs + 30_000) / 60_000).toInt() }
        episodeSeconds[episode.id]?.takeIf { it >= 60 }?.let { return (it + 30) / 60 }
        val average = (metadata as? MetadataState.Available)?.details?.runtimeMinutes
        val season = episode.season ?: return average
        val runtimes = seasonRuntimes[season] ?: return null
        return episode.episode?.let { runtimes[it] } ?: average
    }

    /** Épisode marqué « En cours » : celui de la reprise, ou sa copie montrée par la fiche. */
    val currentEpisode: Long? get() = currentEpisodeId ?: progress?.channelId

    /** Bande-annonce du bouton : celle de la saison choisie si TMDB en a une, sinon celle du film ou de la série. */
    val trailer: Pair<String, String?>?
        get() {
            val season = seasons.getOrNull(selectedSeason)?.number
            seasonTrailers[season]?.let { return it }
            val details = (metadata as? MetadataState.Available)?.details ?: return null
            return details.trailerYoutubeKey?.let { it to details.trailerLanguage }
        }
}

/** Fiche d'un film ou d'une série : données de la playlist, enrichies par TMDB si possible. */
class DetailViewModel(
    private val container: AppContainer,
    private val channelId: Long,
    private val kind: ContentKind,
) : ViewModel() {

    private val mutableState = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = mutableState.asStateFlow()

    private val mutableMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Messages brefs de la fiche (titre similaire ajouté aux favoris ou retiré). */
    val messages: SharedFlow<String> = mutableMessages.asSharedFlow()

    /** Vrai dès qu'une version a été choisie sur la fiche : la reprise en cours ne la change plus. */
    private var versionChosen = false

    /** Vrai dès qu'une saison a été choisie sur la fiche : l'épisode en cours ne la change plus. */
    private var seasonChosen = false

    /** Tous les épisodes de la série, copies comprises (la fiche n'en montre qu'une par numéro). */
    private var allEpisodes: List<EpisodeRow> = emptyList()

    /** Série retrouvée sur le serveur Xtream (durées des épisodes, identifiant TMDB) ; `null` pour un film. */
    private var serverSeries: Deferred<ServerSeries?>? = null

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val entity = container.channelDao.get(channelId)
        if (entity == null) {
            mutableState.update { it.copy(missing = true, metadata = MetadataState.NotFound) }
            return
        }
        val rawTitle = if (kind == ContentKind.SERIES) entity.seriesName ?: entity.title else entity.title
        // Nettoyé à nouveau : les titres importés avant une amélioration du nettoyage (« … (MULTI ») en profitent.
        val title = ContentClassifier.cleanTitle(rawTitle).ifBlank { rawTitle }
        val item = PlaylistItem(entity.sourceId, entity.id, title, entity.year, entity.logoUrl, entity.itemKey, entity.quality)
        mutableState.update { it.copy(item = item) }
        // Film sans qualité dans son nom : sa fiche sur le serveur Xtream la donne souvent (badge de la fiche et des affiches).
        if (kind == ContentKind.MOVIE && entity.quality == null) {
            viewModelScope.launch {
                val quality = runCatching { container.measuredQualities.probe(entity) }.getOrNull() ?: return@launch
                mutableState.update { state -> state.copy(item = state.item?.copy(quality = quality.name)) }
            }
        }

        if (kind == ContentKind.SERIES) {
            allEpisodes = container.channelDao.episodes(entity.sourceId, entity.itemKey)
            val seasons = distinctEpisodes(allEpisodes)
                .groupBy { it.season }
                .map { (number, episodes) -> Season(number, episodes) }
                .sortedBy { it.number ?: 0 }
            mutableState.update { it.copy(seasons = seasons) }
            // La série sur le serveur Xtream : durée de chaque épisode (sans attendre TMDB, et même sans fiche TMDB) et
            // identifiant TMDB (la bonne fiche parmi les séries du même nom).
            val episodes = seasons.flatMap { it.episodes }
            serverSeries = viewModelScope.async {
                runCatching {
                    // Playlists réunies : demandée au fournisseur de la ligne ouverte, pour ses épisodes à lui.
                    val urls = episodes.filter { it.originId == entity.originId }.map { it.streamUrl }
                    container.episodeDurations.find(entity.providerId, entity.itemKey.removePrefix("series:"), entity.groupTitle, urls)
                }.getOrNull()
            }
            viewModelScope.launch {
                val seconds = serverSeries?.await()?.durations.orEmpty()
                if (seconds.isEmpty()) return@launch
                val byId = episodes.mapNotNull { episode -> seconds[episode.streamUrl]?.let { episode.id to it } }.toMap()
                mutableState.update { it.copy(episodeSeconds = byId) }
            }
        }

        if (kind == ContentKind.MOVIE) {
            val avoidUhd = container.settings.hideUhd.first()
            // 4K masquée dans les réglages : ses copies restent proposées, mais en dernier.
            val copies = container.channelDao.movieVersions(entity.sourceId, entity.itemKey, entity.id)
            val providers = copies.map { it.originId }.distinct().filter { it != 0L }
                .mapNotNull { id -> container.sourceRepository.getSource(id)?.let { id to it.name } }.toMap()
            val versions = movieVersions(copies, entity.id, avoidUhd, providers)
            // La première version (hors 4K si elle est masquée) est celle que « Regarder » lit.
            if (versions.size > 1) mutableState.update { it.copy(versions = versions).withVersion(0) }
        }

        viewModelScope.launch {
            container.progress.observe(entity.sourceId, entity.itemKey).collect { progress ->
                val shownSeason = state.value.selectedSeason
                mutableState.update { state ->
                    // Film commencé dans une autre version : c'est elle que la fiche propose, tant qu'aucune n'a été choisie.
                    val watching = state.versions.indexOfFirst { it.id == progress?.channelId }
                    // Série : la saison de l'épisode en cours (ou du suivant), tant qu'aucune n'a été choisie.
                    val episode = shownEpisode(state.seasons, allEpisodes, progress?.channelId)
                    val season = if (seasonChosen) -1 else seasonIndexOf(state.seasons, episode?.id)
                    val current = state.copy(
                        progress = progress,
                        currentEpisodeId = episode?.id,
                        selectedSeason = if (season >= 0) season else state.selectedSeason,
                    )
                    if (watching >= 0 && !versionChosen) current.withVersion(watching) else current
                }
                if (state.value.selectedSeason != shownSeason) loadSeasonTrailer(state.value.selectedSeason)
            }
        }
        viewModelScope.launch {
            container.watched.observeKeys(entity.sourceId).collect { keys ->
                mutableState.update { it.copy(watched = keys) }
            }
        }
        viewModelScope.launch {
            container.favorites.observeKeys(entity.sourceId).collect { keys ->
                val favorites = keys.toSet()
                mutableState.update { it.copy(isFavorite = entity.itemKey in favorites, favoriteKeys = favorites) }
            }
        }

        val metadata = if (!container.hasTmdbKey()) {
            MetadataState.Unavailable(TmdbError.MISSING_KEY)
        } else {
            // Série : identifiant TMDB et année d'après le serveur, attendus quelques secondes au plus (sinon, par le titre).
            val server = serverSeries?.let { withTimeoutOrNull(SERVER_SERIES_WAIT_MILLIS) { it.await() } }
            container.metadata.details(
                // Version de la recherche : les « introuvables » enregistrés avant son amélioration sont ignorés.
                cacheKey = metadataCacheKey(entity.itemKey),
                type = if (kind == ContentKind.SERIES) MediaType.SERIES else MediaType.MOVIE,
                title = title,
                year = entity.year ?: server?.year,
                tmdbId = server?.tmdbId,
            )
        }
        mutableState.update { it.copy(metadata = metadata) }
        // Distribution et titres similaires : lus après la fiche (ils ne retardent ni le titre ni le résumé).
        (metadata as? MetadataState.Available)?.details?.let { details ->
            viewModelScope.launch {
                val similar = runCatching { similarInPlaylist(entity.sourceId, entity.itemKey, details) }.getOrDefault(emptyList())
                mutableState.update { it.copy(similar = similar) }
            }
            loadSeasonTrailer(state.value.selectedSeason)
            val cast = runCatching { container.metadata.credits(details) }.getOrDefault(emptyList())
            mutableState.update { it.copy(cast = cast) }
        }
    }

    /** Série : bande-annonce et durées des épisodes de la saison [index] (une fois par saison). */
    private fun loadSeasonTrailer(index: Int) {
        if (kind != ContentKind.SERIES) return
        val details = (state.value.metadata as? MetadataState.Available)?.details ?: return
        val number = state.value.seasons.getOrNull(index)?.number ?: return
        if (number !in state.value.seasonRuntimes) {
            viewModelScope.launch {
                val runtimes = runCatching { container.metadata.seasonRuntimes(details, number) }.getOrDefault(emptyMap())
                mutableState.update { it.copy(seasonRuntimes = it.seasonRuntimes + (number to runtimes)) }
            }
        }
        if (number in state.value.seasonTrailers) return
        viewModelScope.launch {
            val trailer = runCatching { container.metadata.seasonTrailer(details, number) }.getOrNull()
            mutableState.update { it.copy(seasonTrailers = it.seasonTrailers + (number to trailer)) }
        }
    }

    /** Interface choisie (la fiche Streaming a sa propre présentation). */
    val layout: StateFlow<HomeLayout> = container.settings.homeLayout
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout.DEFAULT)

    private suspend fun similarInPlaylist(sourceId: Long, itemKey: String, details: MediaDetails): List<PosterItem> =
        recommendedInPlaylist(container, sourceId, kind, itemKey, details, SIMILAR_COUNT)

    /** Autres bandes-annonces du titre (TMDB), essayées quand celle choisie ne se lit pas. */
    suspend fun trailerAlternatives(): List<Pair<String, String?>> {
        val details = (state.value.metadata as? MetadataState.Available)?.details ?: return emptyList()
        return runCatching { container.metadata.trailers(details) }.getOrDefault(emptyList())
    }

    /** Version suivante du film (le bouton « Version » fait le tour des versions). */
    fun nextVersion() {
        versionChosen = true
        mutableState.update { if (it.versions.size > 1) it.withVersion((it.selectedVersion + 1) % it.versions.size) else it }
    }

    private fun DetailUiState.withVersion(index: Int): DetailUiState {
        val version = versions.getOrNull(index) ?: return this
        return copy(selectedVersion = index, item = item?.copy(firstId = version.id, quality = version.quality))
    }

    fun selectSeason(index: Int) {
        seasonChosen = true
        mutableState.update { it.copy(selectedSeason = index) }
        loadSeasonTrailer(index)
    }



    fun toggleFavorite() {
        val item = state.value.item ?: return
        viewModelScope.launch {
            container.favorites.toggle(item.sourceId, kind, item.itemKey, item.title, item.logoUrl)
        }
    }

    /** Titre similaire ajouté aux favoris ou retiré (appui long sur son affiche), annoncé comme à l'accueil. */
    fun toggleSimilarFavorite(similar: PosterItem) {
        val sourceId = state.value.item?.sourceId ?: return
        viewModelScope.launch {
            val added = container.favorites.toggle(sourceId, similar.kind, similar.itemKey, similar.title, similar.imageUrl)
            mutableMessages.emit(container.appContext.getString(if (added) R.string.favorite_added else R.string.favorite_removed, similar.title))
        }
    }
}

/**
 * Titres que TMDB recommande pour [details] (mêmes genres, même public), retrouvés dans la playlist par leur titre
 * (et leur année pour un film), dans l'ordre de TMDB, sans [itemKey] lui-même. Aucun trouvé : liste vide (pas de
 * remplissage avec la simple catégorie de la playlist). Titres similaires des fiches, « Parce que vous avez
 * regardé » de l'accueil.
 */
internal suspend fun recommendedInPlaylist(
    container: AppContainer,
    sourceId: Long,
    kind: ContentKind,
    itemKey: String,
    details: MediaDetails,
    limit: Int,
): List<PosterItem> {
    val titles = container.metadata.recommendations(details)
    if (titles.isEmpty()) return emptyList()
    val movie = kind == ContentKind.MOVIE
    fun keyOf(title: String, year: Int?) = if (movie) "movie:${ItemKeys.normalize(title)}:${year ?: ""}" else "series:${ItemKeys.normalize(title)}"
    val rank = HashMap<String, Int>()
    titles.forEachIndexed { index, title ->
        rank.putIfAbsent(keyOf(title.title, title.year), index)
        title.originalTitle?.let { rank.putIfAbsent(keyOf(it, title.year), index) }
    }
    val poster = { key: String -> rank[key]?.let { titles[it].posterUrl } }
    val keys = rank.keys.filter { it != itemKey }
    val found = if (movie) {
        keys.chunked(KEYS_PER_QUERY).flatMap { container.channelDao.moviesByKey(sourceId, it) }.map { it.toPoster() }
    } else {
        keys.chunked(KEYS_PER_QUERY).flatMap { container.channelDao.seriesByKey(sourceId, it) }.map { it.toPoster() }
    }
    // Affiche TMDB d'abord (celles des playlists sont souvent recadrées ou floues).
    return found.distinctBy { it.itemKey }.sortedBy { rank[it.itemKey] ?: Int.MAX_VALUE }.take(limit)
        .map { item -> poster(item.itemKey)?.let { item.copy(imageUrl = it) } ?: item }
}

/** Clé de la fiche TMDB d'un film ou d'une série, partagée par la fiche, l'accueil et l'import ([METADATA_CACHE_PREFIX]). */
internal fun metadataCacheKey(itemKey: String): String = METADATA_CACHE_PREFIX + itemKey

/** Clé du titre d'une fiche en cache ([metadataCacheKey] inverse) ; `null` pour une fiche d'une ancienne version. */
internal fun itemKeyOfCache(cacheKey: String): String? = cacheKey.takeIf { it.startsWith(METADATA_CACHE_PREFIX) }?.removePrefix(METADATA_CACHE_PREFIX)

/** Attente au plus de la série sur le serveur Xtream avant la recherche TMDB par le titre seul. */
private const val SERVER_SERIES_WAIT_MILLIS = 6_000L

/** Titres similaires affichés sur la fiche Streaming. */
private const val SIMILAR_COUNT = 20

/** Clés de titres par requête SQL (limite de variables de SQLite). */
private const val KEYS_PER_QUERY = 400
