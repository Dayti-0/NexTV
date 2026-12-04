package tv.nextv.app.ui.detail

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextAlign
import tv.nextv.core.catalog.ContentClassifier
import tv.nextv.core.meta.CastMember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.nextv.app.R
import tv.nextv.app.ui.home.openTrailerWithoutAds
import tv.nextv.app.data.catalog.MetadataState
import tv.nextv.app.data.db.EpisodeRow
import tv.nextv.app.data.progress.WatchedRepository
import tv.nextv.app.ui.components.ButtonRow
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.WindowInfo
import tv.nextv.app.ui.guide.formatDuration
import tv.nextv.app.ui.home.PosterImage
import tv.nextv.app.ui.home.QualityBadge
import tv.nextv.app.ui.home.PosterItem
import tv.nextv.app.ui.home.StreamingPoster
import tv.nextv.app.ui.home.TrailerFullScreen
import tv.nextv.app.ui.home.WatchedBadge
import tv.nextv.app.ui.player.formatClock
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.model.ContentKind
import java.text.NumberFormat

/**
 * Fiche d'un film ou d'une série de l'interface Streaming, sur grand écran : grand visuel TMDB en haut à
 * droite (sa bande-annonce y démarre selon les réglages, muette ou non, bouton « Son »), fondu dans le
 * fond ; à gauche l'affiche, le titre, la note, l'année, les genres, la durée, l'accroche et le résumé,
 * puis « Reprendre » / « Regarder », « Depuis le début » et « Favoris ». Série : les saisons et leurs épisodes en
 * vignettes (déjà vus, en cours) ; puis les titres similaires (appui long : ajoutés aux favoris ou retirés), et tout
 * en bas la bande-annonce.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StreamingDetailContent(
    state: DetailUiState,
    kind: ContentKind,
    window: WindowInfo,
    onPlay: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRestart: (Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onOpenItem: (PosterItem) -> Unit,
    /** Autres bandes-annonces du titre, essayées si celle choisie ne se lit pas. */
    trailerAlternatives: suspend () -> List<Pair<String, String?>> = { emptyList() },
    /** Film en plusieurs versions : passe à la suivante. */
    onNextVersion: () -> Unit = {},
    /** Appui long sur un titre similaire : ajouté aux favoris ou retiré. */
    onToggleSimilarFavorite: (PosterItem) -> Unit = {},
    /** Messages de la fiche (titre similaire ajouté aux favoris…), en bas de l'écran. */
    snackbarHostState: SnackbarHostState? = null,
) {
    val colors = MaterialTheme.colorScheme
    val background = colors.background
    val item = state.item
    val details = (state.metadata as? MetadataState.Available)?.details
    val title = details?.title?.takeIf { it.isNotBlank() } ?: item?.title.orEmpty()
    val padding = if (window.isWide) 48.dp else window.horizontalPadding
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val playFocus = remember { FocusRequester() }
    // Sélection dans le haut de la fiche (boutons) : la fiche reste tout en haut, titre compris. Aucun autre
    // défilement pendant ce temps : la télé place sinon le bouton choisi au tiers de l'écran, et le haut de la fiche
    // montait puis redescendait à chaque bouton (titre coupé, impossible de remonter).
    val headerFocused = remember { mutableStateOf(false) }
    val defaultSpec = LocalBringIntoViewSpec.current
    val headerSpec = remember(defaultSpec) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec get() = defaultSpec.scrollAnimationSpec
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (headerFocused.value) 0f else defaultSpec.calculateScrollDistance(offset, size, containerSize)
        }
    }
    var focusDone by remember { mutableStateOf(false) }
    // La sélection sur « Reprendre » (connu juste après la fiche) ou « Regarder ».
    LaunchedEffect(item != null, state.progress != null) {
        if (item == null || focusDone) return@LaunchedEffect
        for (attempt in 1..20) {
            withFrameNanos { }
            if (runCatching { playFocus.requestFocus() }.getOrDefault(false)) break
        }
        focusDone = true
    }
    // Bande-annonce : en bas de la fiche, ouverte en plein écran en y descendant (ou avec le bouton, sans SmartTube).
    var fullTrailer by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Refermée (« Retour ») : la fiche revient en haut, sur « Regarder » (pas sur la grande image du bas).
    BackToSheetTop(fullTrailer, listState, playFocus = { playFocus })
    // Descendu dans les épisodes ou les titres similaires : le visuel s'efface un peu (lisibilité).
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val dim by animateFloatAsState(if (scrolled) 0.55f else 0f, tween(300), label = "dim")
    val frameHeight = 360.dp

    Box(Modifier.fillMaxSize().background(background)) {
        Box(Modifier.align(Alignment.TopEnd).height(frameHeight).aspectRatio(16f / 9f)) {
            val image = details?.backdropUrl ?: details?.posterUrl ?: item?.logoUrl
            Crossfade(image, animationSpec = tween(600), label = "detailImage", modifier = Modifier.fillMaxSize()) { url ->
                if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
            }
            // Texte de la fiche lisible sur toutes les images : le visuel reste sombre derrière lui, et ne s'éclaire
            // qu'à droite (le résumé passait sur les parties claires de l'image).
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to background, 0.4f to background.copy(alpha = 0.82f), 0.62f to background.copy(alpha = 0.45f), 0.88f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to background.copy(alpha = 0.3f), 0.2f to Color.Transparent, 0.65f to Color.Transparent, 1f to background)))
            Box(Modifier.fillMaxSize().background(background.copy(alpha = dim)))
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides headerSpec) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "header") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = frameHeight - 20.dp)
                        // Boutons choisis (à l'ouverture, ou en remontant) : tout le haut de la fiche est montré.
                        .onFocusChanged {
                            headerFocused.value = it.hasFocus
                            if (it.hasFocus) scope.launch { listState.animateScrollToItem(0) }
                        }
                        .padding(start = padding, end = padding, top = window.topPadding),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PosterImage(
                        title = title,
                        imageUrl = details?.posterUrl ?: item?.logoUrl,
                        modifier = Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (kind == ContentKind.MOVIE && item != null && item.itemKey in state.watched) WatchedBadge()
                        Text(title, style = MaterialTheme.typography.displaySmall.copy(shadow = TEXT_SHADOW), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = TEXT_MAX_WIDTH))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            details?.rating?.takeIf { details.voteCount > 0 }?.let { rating ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Filled.Star, contentDescription = null, tint = NexTvColors.Warning, modifier = Modifier.size(18.dp))
                                    Text(NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(rating), style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            QualityBadge(item?.quality, large = true)
                            DetailMeta(state, kind)
                        }
                        details?.tagline?.let {
                            Text(it, style = MaterialTheme.typography.titleSmall.copy(shadow = TEXT_SHADOW), fontStyle = FontStyle.Italic, color = colors.onSurface.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        (details?.overview)?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium.copy(shadow = TEXT_SHADOW), color = colors.onSurface.copy(alpha = 0.92f), maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = TEXT_MAX_WIDTH))
                        }
                        // Les têtes d'affiche, sous le résumé (la distribution complète est plus bas).
                        CastLine(state.cast)
                        DetailButtons(
                            state, kind, playFocus,
                            trailerKey = state.trailer?.first,
                            onPlay = onPlay,
                            onResume = onResume,
                            onRestart = onRestart,
                            onToggleFavorite = onToggleFavorite,
                            // Dans SmartTube (sans publicité) s'il est installé, sinon dans l'appli.
                            onTrailer = { key -> if (!openTrailerWithoutAds(context, key)) fullTrailer = true },
                            onNextVersion = onNextVersion,
                        )
                    }
                }
            }
            if (kind == ContentKind.SERIES && state.seasons.isNotEmpty()) {
                item(key = "seasons") {
                    // En arrivant sur les saisons : sur celle affichée, pas sur la plus proche.
                    val selectedFocus = remember { FocusRequester() }
                    val seasonRow = rememberLazyListState()
                    ShowSelected(seasonRow, state.selectedSeason)
                    LazyRow(
                        state = seasonRow,
                        modifier = Modifier.focusRestorer(selectedFocus),
                        contentPadding = PaddingValues(horizontal = padding, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(state.seasons) { index, season ->
                            val selected = index == state.selectedSeason
                            SeasonTab(season, selected, if (selected) Modifier.focusRequester(selectedFocus) else Modifier) { onSelectSeason(index) }
                        }
                    }
                }
                item(key = "episodes") {
                    val episodes = state.seasons.getOrNull(state.selectedSeason)?.episodes.orEmpty()
                    val seriesKey = item?.itemKey.orEmpty()
                    // L'épisode en cours (ou le suivant) est à l'écran, précédé du précédent, et choisi en arrivant
                    // sur la rangée : avant, elle montrait toujours le début de la saison (12 appuis pour l'épisode 13).
                    val currentIndex = episodes.indexOfFirst { it.id == state.progress?.channelId }
                    val currentFocus = remember { FocusRequester() }
                    val rowState = remember(state.selectedSeason, currentIndex) { LazyListState((currentIndex - 1).coerceAtLeast(0)) }
                    LazyRow(
                        state = rowState,
                        modifier = Modifier.focusRestorer(currentFocus),
                        contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(episodes, key = { _, it -> it.id }) { _, episode ->
                            val current = state.progress?.channelId == episode.id
                            EpisodeCard(
                                episode = episode,
                                fallbackImage = details?.backdropUrl,
                                watched = WatchedRepository.episodeKey(seriesKey, episode.season, episode.episode, episode.name) in state.watched,
                                progress = state.progress?.takeIf { current && it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs },
                                minutes = state.episodeMinutes(episode),
                                current = current,
                                onClick = { if (current) onResume(episode.id) else onPlay(episode.id) },
                                focusModifier = if (current) Modifier.focusRequester(currentFocus) else Modifier,
                            )
                        }
                    }
                }
            }
            // Rangée juste au-dessus de la bande-annonce : choisie, le haut de la bande-annonce se voit dessous.
            val hasTrailer = state.trailer != null
            if (state.cast.isNotEmpty()) {
                item(key = "cast") {
                    Column(
                        Modifier.padding(top = 16.dp).revealBelow(listState, "cast", enabled = hasTrailer && state.similar.isEmpty()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.detail_cast), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = padding))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(state.cast, key = { index, person -> "$index:${person.name}" }) { _, person -> CastCard(person) }
                        }
                    }
                }
            }
            if (state.similar.isNotEmpty()) {
                item(key = "similar") {
                    Column(
                        Modifier.padding(top = 16.dp).revealBelow(listState, "similar", enabled = hasTrailer),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.detail_similar), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = padding))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = padding, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(state.similar, key = { _, it -> it.itemKey }) { _, similar ->
                                StreamingPoster(
                                    similar.title,
                                    similar.imageUrl,
                                    isFavorite = similar.itemKey in state.favoriteKeys,
                                    onClick = { onOpenItem(similar) },
                                    // OK tenu (ou appui long au toucher) : ajouté aux favoris ou retiré, comme à l'accueil.
                                    onLongClick = { onToggleSimilarFavorite(similar) },
                                    modifier = Modifier,
                                    width = 120.dp,
                                    watched = similar.kind == ContentKind.MOVIE && similar.itemKey in state.watched,
                                )
                            }
                        }
                    }
                }
            }
            // Bande-annonce, tout en bas, sur toute la largeur : y arriver la met en plein écran (série : celle de la
            // saison choisie si TMDB en a une).
            val trailerKey = state.trailer?.first
            if (trailerKey != null) {
                item(key = "trailer") {
                    DetailTrailerSection(
                        trailerKey = trailerKey,
                        imageUrl = details?.backdropUrl,
                        opened = fullTrailer,
                        onOpen = { fullTrailer = true },
                        horizontalPadding = padding,
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }
        }
        }
        snackbarHostState?.let { SnackbarHost(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) }
    }
    if (fullTrailer) {
        // Série : bande-annonce de la saison choisie si TMDB en a une.
        state.trailer?.let { (key, language) -> TrailerFullScreen(key, language, onClose = { fullTrailer = false }, alternatives = trailerAlternatives) }
    }
}

/** Année, genres, durée (film) ou nombre de saisons (série). */
@Composable
private fun DetailMeta(state: DetailUiState, kind: ContentKind) {
    val details = (state.metadata as? MetadataState.Available)?.details
    val resources = LocalContext.current.resources
    val parts = buildList {
        (details?.year ?: state.item?.year)?.let { add(it.toString()) }
        details?.genres?.takeIf { it.isNotEmpty() }?.let { add(it.take(3).joinToString(", ")) }
        if (kind == ContentKind.SERIES) {
            // Saisons proposées par la playlist d'abord : TMDB en compte parfois moins (Lupin : 3 au lieu de 4).
            val seasons = state.seasons.count { it.number != null }.takeIf { it > 0 } ?: details?.seasonCount
            seasons?.let { add(resources.getQuantityString(R.plurals.seasons_count, it, it)) }
        } else {
            details?.runtimeMinutes?.let { add(formatDuration(it * 60_000L)) }
        }
    }
    if (parts.isNotEmpty()) {
        Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.titleSmall.copy(shadow = TEXT_SHADOW), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailButtons(
    state: DetailUiState,
    kind: ContentKind,
    playFocus: FocusRequester,
    trailerKey: String?,
    onPlay: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRestart: (Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onTrailer: (String) -> Unit,
    onNextVersion: () -> Unit,
) {
    val progress = state.progress
    val firstEpisode = state.seasons.getOrNull(state.selectedSeason)?.episodes?.firstOrNull()
    val playTarget = if (kind == ContentKind.SERIES) firstEpisode?.id else state.item?.firstId
    // Sur une ligne : libellés courts (« Lire S4 E1 »), favoris en étoile dont le texte n'apparaît que sélectionnée.
    // Retour à la ligne seulement s'ils ne tiennent pas (« Reprendre S02E03 à 12:30 » sur un petit écran), jamais un
    // bouton seul sur la dernière ligne.
    ButtonRow(Modifier.padding(top = 8.dp)) {
        if (progress != null) {
            PillButton(
                when {
                    progress.episodeLabel == null -> stringResource(R.string.player_resume_at, formatClock(progress.positionMs))
                    progress.positionMs > 0 -> stringResource(R.string.player_resume_episode_at, progress.episodeLabel, formatClock(progress.positionMs))
                    else -> stringResource(R.string.player_resume_next_episode, progress.episodeLabel)
                },
                // Film en plusieurs versions : la reprise se fait dans celle qui est choisie.
                { onResume(playTarget?.takeIf { state.versions.isNotEmpty() } ?: progress.channelId) },
                icon = Icons.Filled.PlayArrow,
                style = PillStyle.Primary,
                modifier = Modifier.focusRequester(playFocus),
            )
        }
        // Film commencé : « Depuis le début ». Série : premier épisode de la saison choisie.
        val restartMovie = progress != null && kind == ContentKind.MOVIE
        val episodeNumbers = firstEpisode?.let { episode -> episode.season?.let { season -> episode.episode?.let { season to it } } }
        PillButton(
            when {
                restartMovie -> stringResource(R.string.player_restart)
                kind == ContentKind.SERIES && episodeNumbers != null -> stringResource(R.string.detail_play_season_episode, episodeNumbers.first, episodeNumbers.second)
                kind == ContentKind.SERIES -> stringResource(R.string.detail_play_episode)
                else -> stringResource(R.string.hero_watch)
            },
            { playTarget?.let(if (restartMovie) onRestart else onPlay) },
            icon = if (restartMovie) Icons.Filled.Refresh else Icons.Filled.PlayArrow,
            style = if (progress == null) PillStyle.Primary else PillStyle.Secondary,
            enabled = playTarget != null,
            modifier = if (progress == null) Modifier.focusRequester(playFocus) else Modifier,
        )
        VersionButton(state, onNextVersion)
        trailerKey?.let { key -> PillButton(stringResource(R.string.detail_trailer), { onTrailer(key) }, icon = NexTvIcons.Movie) }
        FavoriteButton(state.isFavorite, onToggleFavorite)
    }
}

/**
 * Favoris : une étoile (pleine et dorée si le titre est en favori, vide sinon) ; sélectionnée, elle dit ce
 * que fait OK (« Ajouter aux favoris », « Retirer des favoris »).
 */
@Composable
internal fun FavoriteButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    /** Libellé à côté de l'étoile quand elle est choisie (faux : jamais, la ligne de boutons ne bouge pas). */
    labelOnFocus: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(if (isFavorite) R.string.detail_unfavorite else R.string.detail_favorite)
    FocusSurface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusScale = 1.06f,
        onFocusChange = { focused = it },
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 10.dp).animateContentSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (isFavorite) Icons.Filled.Star else NexTvIcons.StarBorder,
                contentDescription = label,
                tint = if (isFavorite) NexTvColors.Warning else LocalContentColor.current,
                modifier = Modifier.size(20.dp),
            )
            if (focused && labelOnFocus) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 8.dp, end = 6.dp))
            }
        }
    }
}

@Composable
private fun SeasonTab(season: Season, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = if (selected) colors.primary.copy(alpha = 0.22f) else Color.Transparent,
        focusedColor = colors.primary.copy(alpha = 0.4f),
        contentColor = if (selected) colors.primary else colors.onSurface,
        focusScale = 1.05f,
        // Saison sélectionnée sans OK : ses épisodes s'affichent dès qu'on passe dessus.
        onFocusChange = { if (it && !selected) onClick() },
    ) {
        Text(
            season.number?.let { stringResource(R.string.detail_season, it) } ?: stringResource(R.string.detail_episodes),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

/**
 * Vignette d'un épisode : image (ou visuel de la série), numéro et titre, déjà vu, durée ([minutes]) en bas à droite,
 * progression s'il est en cours.
 */
@Composable
private fun EpisodeCard(
    episode: EpisodeRow,
    fallbackImage: String?,
    watched: Boolean,
    progress: Float?,
    minutes: Int?,
    current: Boolean,
    onClick: () -> Unit,
    focusModifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(EPISODE_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusSurface(
            onClick = onClick,
            modifier = focusModifier.width(EPISODE_WIDTH).aspectRatio(16f / 9f),
            shape = RoundedCornerShape(10.dp),
            color = colors.surfaceContainer,
            focusScale = 1.06f,
        ) {
            Box(Modifier.fillMaxSize()) {
                val image = episode.logoUrl ?: fallbackImage
                if (image != null) {
                    AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(34.dp))
                if (watched) WatchedBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
                if (minutes != null) {
                    EpisodeDuration(minutes, Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = if (progress != null) 10.dp else 6.dp))
                }
                if (progress != null) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.45f))) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(colors.primary))
                    }
                }
            }
        }
        Text(
            listOfNotNull(episode.episode?.let { stringResource(R.string.detail_episode, it) }, if (current) stringResource(R.string.detail_episode_current) else null)
                .joinToString("  ·  ").ifEmpty { episode.name },
            style = MaterialTheme.typography.labelLarge,
            color = if (current) colors.primary else colors.onSurface,
            maxLines = 1,
        )
        // Titre propre à l'épisode seulement (pas le nom brut de la playlist : série, « (MULTI) FHD S01 E01 »).
        (if (episode.episode != null) ContentClassifier.episodeTitle(episode.name) else null)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(2.dp))
    }
}

/** Durée d'un épisode sur sa vignette (« 24 min », « 1 h 05 »), lisible sur toutes les images. */
@Composable
internal fun EpisodeDuration(minutes: Int, modifier: Modifier = Modifier) {
    Text(
        formatDuration(minutes * 60_000L),
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        maxLines = 1,
    )
}

/** « Avec Sam Worthington, Zoe Saldana, Sigourney Weaver ». */
@Composable
internal fun CastLine(cast: List<CastMember>, modifier: Modifier = Modifier) {
    if (cast.isEmpty()) return
    Text(
        stringResource(R.string.detail_starring, cast.take(STARRING_COUNT).joinToString(", ") { it.name }),
        style = MaterialTheme.typography.bodyMedium.copy(shadow = TEXT_SHADOW),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.widthIn(max = TEXT_MAX_WIDTH),
    )
}

/**
 * Acteur ou actrice : photo ronde (ses initiales sans photo), nom et rôle. Sélectionnable sans action : la
 * télécommande parcourt la distribution, et la page défile jusqu'à elle.
 */
@Composable
internal fun CastCard(person: CastMember) {
    val colors = MaterialTheme.colorScheme
    // Photo choisie : toute la carte est montrée, nom et rôle compris (sinon seule la photo, les noms coupés en bas).
    val wholeCard = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(
        Modifier.width(CAST_WIDTH).bringIntoViewRequester(wholeCard),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FocusSurface(
            onClick = {},
            modifier = Modifier.size(CAST_PHOTO),
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
            focusScale = 1.08f,
            onFocusChange = { focused -> if (focused) scope.launch { wholeCard.bringIntoView() } },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    person.name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurfaceVariant,
                )
                person.photoUrl?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
        }
        Text(person.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        person.character?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

private val CAST_WIDTH = 110.dp
private val CAST_PHOTO = 88.dp
private const val STARRING_COUNT = 3

private val EPISODE_WIDTH = 240.dp

/** Largeur du titre et du résumé : lisibles, sans passer sous le visuel. */
private val TEXT_MAX_WIDTH = 560.dp

/** Ombre douce sous le texte posé sur le visuel du titre : lisible même sur une image claire. */
private val TEXT_SHADOW = Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 2f), blurRadius = 8f)
