package tv.nextv.app.ui.home

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import tv.nextv.app.ui.common.appContainer
import java.util.Date
import java.text.DateFormat
import androidx.compose.runtime.produceState
import tv.nextv.app.ui.components.FadingBottom
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import kotlinx.coroutines.delay
import tv.nextv.app.R
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.app.data.settings.GridColumns
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.data.db.GroupRow
import tv.nextv.app.data.db.MovieRow
import tv.nextv.app.data.db.SeriesRow
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.common.channelCount
import tv.nextv.app.ui.components.LocalSideMenuStart
import tv.nextv.app.ui.components.LocalTabsFocused
import tv.nextv.app.ui.components.ignoreHeldOk
import tv.nextv.app.ui.components.BrandMark
import tv.nextv.app.ui.components.EmptyState
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.Frosted
import tv.nextv.app.ui.components.fieldKeyboardOptions
import tv.nextv.app.ui.components.RemoteTextField
import tv.nextv.app.ui.components.openKeyboardOnOk
import tv.nextv.app.ui.components.IconAction
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.CurrentTime
import tv.nextv.app.ui.components.WindowInfo
import tv.nextv.app.ui.components.rememberWindowInfo
import tv.nextv.app.ui.football.FootballScreen
import tv.nextv.app.ui.guide.GuideScreen
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.model.ContentKind
import tv.nextv.app.ui.components.rememberDoneThisRun

/** Actions de l'accueil, regroupées pour alléger les signatures. */
class HomeActions(
    val onSection: (HomeSection) -> Unit = {},
    val onCategory: (Category) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onPlayChannel: (Long) -> Unit = {},
    /** Chaîne ouverte depuis les favoris : le lecteur reste dans les favoris (menu, haut/bas). */
    val onPlayFavoriteChannel: (Long) -> Unit = onPlayChannel,
    /** Chaîne ouverte depuis une catégorie ([String] vide : sans groupe) : haut/bas zappe dans cette catégorie. */
    val onPlayGroupChannel: (Long, String) -> Unit = { id, _ -> onPlayChannel(id) },
    val onOpenMovie: (Long) -> Unit = {},
    val onOpenSeries: (Long) -> Unit = {},
    val onToggleFavorite: (ContentKind, String, String, String?) -> Unit = { _, _, _, _ -> },
    val onToggleReorder: () -> Unit = {},
    val onPick: (String) -> Unit = {},
    val onMove: (ContentKind, String, Int) -> Unit = { _, _, _ -> },
    val onSettings: () -> Unit = {},
    /** Reprendre un film ou un épisode commencé (sans question). */
    val onResume: (Long) -> Unit = {},
    val onClearProgress: (String) -> Unit = {},
    /** Appui long sur une catégorie de chaînes : proposer de la masquer ([String] vide : sans groupe). */
    val onHideCategory: (String) -> Unit = {},
    /** Chaîne sélectionnée dans la grille : aperçu et programme dans le panneau du haut. */
    val onChannelFocus: (ChannelListRow) -> Unit = {},
    /** Film ou série sélectionné : bannière, volet ou fond plein écran de l'interface. */
    val onPosterFocus: (PosterItem) -> Unit = {},
)

@Composable
fun HomeScreen(
    onPlay: (Long) -> Unit,
    onMovie: (Long) -> Unit,
    onSeries: (Long) -> Unit,
    onSettings: () -> Unit,
    onResume: (Long) -> Unit = onPlay,
    /** Programme passé d'une chaîne avec replay (chaîne, début, fin). */
    onReplay: (Long, Long, Long) -> Unit = { _, _, _ -> },
    /** Chaîne ouverte depuis les favoris (le lecteur reste dans les favoris). */
    onPlayFavorite: (Long) -> Unit = onPlay,
    /** Chaîne ouverte depuis une catégorie ([String] vide : sans groupe) : le zapping reste dans cette catégorie. */
    onPlayInGroup: (Long, String) -> Unit = { id, _ -> onPlay(id) },
) {
    val resources = LocalContext.current.resources
    val viewModel = appViewModel { container, _ -> HomeViewModel(container, resources) }
    val section by viewModel.section.collectAsStateWithLifecycle()
    // Rubrique désactivée dans les réglages pendant qu'elle était affichée : retour aux chaînes.
    val hiddenSections = LocalHiddenSections.current
    LaunchedEffect(section, hiddenSections) { if (section in hiddenSections) viewModel.selectSection(HomeSection.TV) }
    val sourceId by viewModel.sourceId.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val category by viewModel.category.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val reorder by viewModel.reorder.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
    val favoriteChannels by viewModel.favoriteChannels.collectAsStateWithLifecycle()
    val favoriteMovies by viewModel.favoriteMovies.collectAsStateWithLifecycle()
    val favoriteSeries by viewModel.favoriteSeries.collectAsStateWithLifecycle()
    val continueMovies by viewModel.continueMovies.collectAsStateWithLifecycle()
    val continueSeries by viewModel.continueSeries.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val gridColumns by viewModel.gridColumns.collectAsStateWithLifecycle()
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val channelCount by viewModel.channelCount.collectAsStateWithLifecycle()
    val menuCounts by viewModel.menuCounts.collectAsStateWithLifecycle()
    val trailers by viewModel.trailers.collectAsStateWithLifecycle()
    val recentChannels by viewModel.recentChannels.collectAsStateWithLifecycle()
    val previewEnabled by viewModel.previewEnabled.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val previewPlayer by viewModel.previewPlayer.collectAsStateWithLifecycle()
    val spotlight by viewModel.spotlight.collectAsStateWithLifecycle()
    // Les deux suivies en permanence : en changeant de rubrique, l'état gardait une image de plus les rangées de
    // l'autre (Top 10 des films sous « Séries »), et la vedette prise dans ces rangées restait (« L'Odyssée » en Séries).
    val movieDiscover by viewModel.movieDiscover.collectAsStateWithLifecycle()
    val seriesDiscover by viewModel.seriesDiscover.collectAsStateWithLifecycle()
    val discover = if (section == HomeSection.SERIES) seriesDiscover else movieDiscover
    val channels = viewModel.channels.collectAsLazyPagingItems()
    val movies = viewModel.movies.collectAsLazyPagingItems()
    val series = viewModel.series.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    var pendingHide by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }
    KeepProgrammesCurrent(channels)
    // « Retour » depuis l'accueil : « Appuyer à nouveau pour quitter », l'application ne se ferme qu'au second appui.
    // Déclaré en premier : les autres usages de « Retour » à l'accueil passent avant.
    val activity = LocalActivity.current
    BackTwiceToExit(onExit = { activity?.finish() })
    // Classique : menu d'accueil (grandes tuiles) au lieu des onglets ; « Retour » depuis une section y ramène.
    var premiumMenu by rememberSaveable { mutableStateOf(true) }
    val showMenu = layout == HomeLayout.PREMIUM && premiumMenu
    // Écran « Reprendre la lecture » ouvert depuis le menu de Classique (gardé au retour du lecteur).
    var resumeOpen by rememberSaveable { mutableStateOf(false) }
    // Fenêtre « Favoris » ouverte depuis le menu de Classique (gardée au retour d'une fiche ou du lecteur).
    var favoritesOpen by rememberSaveable { mutableStateOf(false) }
    // Bouton du menu de Classique d'où l'on est parti (Favoris, Reprendre, Recherche, Réglages) : il reprend la sélection
    // au retour ; une tuile choisie l'efface.
    var menuReturn by rememberSaveable { mutableStateOf<MenuButton?>(null) }
    BackHandler(enabled = layout == HomeLayout.PREMIUM && !premiumMenu) { premiumMenu = true }
    // Interfaces à rangées : « Retour » ramène d'une catégorie ou d'une recherche aux rangées.
    BackHandler(enabled = layout != HomeLayout.LIVE_CENTER && section.kind() != null && (category != Category.All || query.isNotEmpty())) {
        viewModel.showRows()
    }
    // Déclaré après : pendant la réorganisation des favoris, « Retour » la termine d'abord.
    BackHandler(enabled = reorder.active) { viewModel.toggleReorder() }
    // Recherche de partout (menu Premium, barre du haut) : « Retour » la ferme d'abord.
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val openSearch = {
        searchText = ""
        viewModel.searchEverywhere("")
        searching = true
    }
    val closeSearch = {
        searching = false
        viewModel.closeSearchEverywhere()
    }
    BackHandler(enabled = searching) { closeSearch() }
    // Aperçu seulement quand l'accueil est affiché (arrêté en arrière-plan et à l'ouverture d'un autre écran).
    // Menu d'accueil de Classique et recherche de partout : pas d'aperçu en direct (stream arrêté).
    LifecycleStartEffect(viewModel, showMenu, searching) {
        viewModel.setPreviewActive(!showMenu && !searching)
        onStopOrDispose { viewModel.setPreviewActive(false) }
    }

    // Chaîne de l'aperçu : le plein écran reprend son flux. Sinon, sa connexion est libérée avant la lecture.
    val playChannel: (Long) -> Unit = {
        viewModel.openFromPreview(it)
        onPlay(it)
    }
    val playFavorite: (Long) -> Unit = {
        viewModel.openFromPreview(it)
        onPlayFavorite(it)
    }
    val playInGroup: (Long, String) -> Unit = { id, group ->
        viewModel.openFromPreview(id)
        onPlayInGroup(id, group)
    }

    val actions = HomeActions(
        onSection = viewModel::selectSection,
        onCategory = viewModel::selectCategory,
        onQuery = viewModel::setQuery,
        onPlayChannel = playChannel,
        onPlayFavoriteChannel = playFavorite,
        onPlayGroupChannel = playInGroup,
        onOpenMovie = onMovie,
        onOpenSeries = onSeries,
        onToggleFavorite = viewModel::toggleFavorite,
        onToggleReorder = viewModel::toggleReorder,
        onPick = viewModel::pick,
        onMove = viewModel::moveFavorite,
        onSettings = onSettings,
        onResume = onResume,
        onClearProgress = viewModel::clearProgress,
        onHideCategory = { pendingHide = it },
        onChannelFocus = viewModel::onChannelFocused,
        onPosterFocus = viewModel::onPosterFocused,
    )

    // Films et épisodes déjà vus : badge « Déjà vu » sur leurs affiches.
    val watchedKeys by viewModel.watchedKeys.collectAsStateWithLifecycle()
    // Chaîne regardée en dernier en plein écran : la sélection revient sur elle (sa place dans la liste, même pas chargée).
    val lastLiveChannel by viewModel.lastLiveChannel.collectAsStateWithLifecycle()
    val watchedPlace by viewModel.watchedPlace.collectAsStateWithLifecycle()
    // Affiches TMDB (celles des fiches) dans les rangées.
    val posters by viewModel.posters.collectAsStateWithLifecycle()
    val requestPoster = remember(viewModel) { { item: PosterItem -> viewModel.requestPoster(item) } }
    val requestQuality = remember(viewModel) { { item: PosterItem -> viewModel.requestQuality(item) } }
    val posterArt = remember(posters) { PosterArt(posters.first, posters.second, requestPoster, requestQuality) }

    if (searching) {
        // Recherche de partout : mêmes pastilles « Déjà vu » et affiches que dans les rangées.
        CompositionLocalProvider(LocalWatchedKeys provides watchedKeys, LocalPosterArt provides posterArt) {
            GlobalSearch(
                query = searchText,
                onQuery = {
                    searchText = it
                    viewModel.searchEverywhere(it)
                },
                onClose = closeSearch,
                channels = channels,
                movies = movies,
                series = series,
                content = ShelfContent(
                    section = HomeSection.TV,
                    groups = emptyList(),
                    rows = viewModel.rows,
                    favoriteChannels = favoriteChannels,
                    recentChannels = recentChannels,
                    favoriteMovies = favoriteMovies,
                    favoriteSeries = favoriteSeries,
                    continueItems = emptyList(),
                    discover = Discover(),
                    favoriteKeys = favoriteKeys,
                    now = now,
                ),
                lastOpened = rememberLastOpened(),
                actions = actions,
            )
        }
        return
    }

    if (showMenu && resumeOpen) {
        // « Reprendre la lecture » du menu de Classique : films et séries en cours, Retour ramène au menu.
        PremiumResume(
            movies = continueMovies,
            series = continueSeries,
            onResume = actions.onResume,
            onClear = actions.onClearProgress,
            onBack = { resumeOpen = false },
        )
        return
    }

    if (showMenu && favoritesOpen) {
        // « Favoris » du menu de Classique : films, séries et chaînes TV, Retour ramène au menu.
        PremiumFavorites(
            movies = favoriteMovies,
            series = favoriteSeries,
            channels = favoriteChannels,
            now = now,
            actions = actions,
            onBack = { favoritesOpen = false },
        )
        return
    }

    if (showMenu) {
        val container = appContainer()
        val subscription by produceState<String?>(null, sourceId) {
            val source = sourceId?.let { container.playlistStore.getSource(it) } ?: return@produceState
            val dates = DateFormat.getDateInstance(DateFormat.LONG)
            value = if (source.isCombined) {
                // Playlists réunies : la date de chacune, « King : 3 mars 2027 · Atlas : 12 juin 2027 ».
                container.sourceRepository.providersOf(source).mapNotNull { provider ->
                    container.xtreamApi.accountInfo(provider)?.expiresAtMillis?.let { "${provider.name} : ${dates.format(Date(it))}" }
                }.joinToString(" · ").ifEmpty { null }
            } else {
                container.xtreamApi.accountInfo(source)?.expiresAtMillis?.let { resources.getString(R.string.menu_subscription, dates.format(Date(it))) }
            }
        }
        PremiumMenu(
            current = section,
            onSection = { target ->
                menuReturn = null
                viewModel.selectSection(target)
                premiumMenu = false
            },
            onFavorites = {
                menuReturn = MenuButton.FAVORITES
                favoritesOpen = true
            },
            onContinue = {
                menuReturn = MenuButton.CONTINUE
                resumeOpen = true
            },
            onSettings = {
                menuReturn = MenuButton.SETTINGS
                onSettings()
            },
            onSearch = {
                menuReturn = MenuButton.SEARCH
                openSearch()
            },
            counts = menuCounts,
            subscription = subscription,
            returnTo = menuReturn,
        )
        return
    }

    CompositionLocalProvider(
        LocalWatchedKeys provides watchedKeys,
        LocalPosterArt provides posterArt,
        LocalLastLiveChannel provides lastLiveChannel,
        LocalWatchedPlace provides watchedPlace,
    ) {
        HomeContent(
            onMenu = if (layout == HomeLayout.PREMIUM) ({ premiumMenu = true }) else null,
            section = section,
            groups = groups,
            category = category,
            query = query,
            channels = channels,
            favoriteChannels = favoriteChannels,
            movies = movies,
            favoriteMovies = favoriteMovies,
            series = series,
            favoriteSeries = favoriteSeries,
            favoriteKeys = favoriteKeys,
            reorder = reorder,
            now = now,
            snackbarHostState = snackbar,
            actions = actions,
            onSearch = openSearch,
            trailers = trailers,
            guide = { modifier ->
                sourceId?.let {
                    GuideScreen(it, playChannel, modifier, onPlayFavorite = playFavorite, onPlayInGroup = playInGroup, onReplay = { channelId, start, stop ->
                        viewModel.setPreviewActive(false)
                        onReplay(channelId, start, stop)
                    })
                }
            },
            football = { modifier -> sourceId?.let { FootballScreen(it, playChannel, modifier) } },
            mma = { modifier -> sourceId?.let { tv.nextv.app.ui.mma.MmaScreen(it, playChannel, modifier) } },
            continueMovies = continueMovies,
            continueSeries = continueSeries,
            gridColumns = gridColumns,
            channelCount = channelCount,
            recentChannels = recentChannels,
            showPreview = previewEnabled,
            preview = preview,
            previewPlayer = previewPlayer,
            layout = layout,
            rows = viewModel.rows,
            discover = discover,
            spotlight = spotlight,
        )
    }


    pendingHide?.let { title ->
        val name = title.ifEmpty { stringResource(R.string.channels_no_group) }
        AlertDialog(
            onDismissRequest = { pendingHide = null },
            title = { Text(stringResource(R.string.category_hide_title, name)) },
            text = { Text(stringResource(R.string.category_hide_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.hideGroup(title)
                    pendingHide = null
                }) { Text(stringResource(R.string.category_hide)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingHide = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.ignoreHeldOk(),
        )
    }
}

/** Accueil : sections TV, Films, Séries, Guide TV et Foot. Sans dépendance au ViewModel (captures d'écran). */
@Composable
fun HomeContent(
    section: HomeSection,
    groups: List<GroupRow>,
    category: Category,
    query: String,
    channels: LazyPagingItems<ChannelListRow>,
    favoriteChannels: List<ChannelListRow>,
    movies: LazyPagingItems<MovieRow>,
    favoriteMovies: List<MovieRow>,
    series: LazyPagingItems<SeriesRow>,
    favoriteSeries: List<SeriesRow>,
    favoriteKeys: Set<String>,
    reorder: ReorderState,
    now: Long,
    snackbarHostState: SnackbarHostState,
    actions: HomeActions,
    guide: @Composable (Modifier) -> Unit,
    /** Section « Foot » : matchs à venir, d'après le guide. */
    football: @Composable (Modifier) -> Unit = {},
    /** Section « MMA » : galas à venir (ESPN) et leurs chaînes (guide). */
    mma: @Composable (Modifier) -> Unit = {},
    continueMovies: List<ProgressEntity> = emptyList(),
    continueSeries: List<ProgressEntity> = emptyList(),
    gridColumns: GridColumns = GridColumns(),
    /** Chaînes de la liste « Toutes » (une ligne par chaîne) ; `null` : somme des catégories. */
    channelCount: Int? = null,
    /** Chaînes regardées récemment (catégorie « Récentes »). */
    recentChannels: List<ChannelListRow> = emptyList(),
    /** Aperçu vidéo de la chaîne sélectionnée (réglages). */
    showPreview: Boolean = false,
    preview: ChannelPreview? = null,
    previewPlayer: Player? = null,
    /** Interface choisie dans les réglages (Apparence). */
    layout: HomeLayout = HomeLayout.DEFAULT,
    /** Contenu des rangées (interfaces Streaming et Classique). */
    rows: HomeRows = HomeRows(),
    /** Tendances, nouveautés et recommandations de la section affichée. */
    discover: Discover = Discover(),
    /** Film ou série sélectionné, avec sa fiche TMDB. */
    spotlight: Spotlight? = null,
    /** Classique : retour au menu d'accueil ; pas d'onglets des sections, un bouton « Menu » à la place. */
    onMenu: (() -> Unit)? = null,
    /** Recherche de partout (chaînes, films et séries), bouton de la barre du haut. */
    onSearch: (() -> Unit)? = null,
    /** Bande-annonce en fond de la grande affiche de Streaming (réglages). */
    trailers: TrailerSettings = TrailerSettings(),
) {
    val window = rememberWindowInfo()
    // Dernier élément ouvert : sa liste revient à sa place et il reprend le focus au retour sur l'accueil.
    rememberHomeVisit()
    val lastOpened = rememberLastOpened()
    // Vignette sélectionnée : son nom complet s'affiche en haut à droite (les vignettes le tronquent).
    val focused = remember(section, category) { mutableStateOf<FocusedItem?>(null) }
    // Onglets sélectionnés : les sections qui s'ouvrent leur laissent le focus.
    val tabsFocused = remember { mutableStateOf(false) }
    val player = previewPlayer.takeIf { showPreview }
    val catalog = section.kind() != null
    // Vedette d'une autre rubrique (film encore choisi juste après le passage à Séries) : pas affichée.
    val sectionSpotlight = spotlight?.takeIf { it.item.kind == section.kind() }
    val resumeItems = when (section) {
        HomeSection.MOVIES -> continueMovies
        HomeSection.SERIES -> continueSeries
        else -> null
    }
    val shelfContent = ShelfContent(
        section = section,
        groups = groups,
        rows = rows,
        favoriteChannels = favoriteChannels,
        recentChannels = recentChannels,
        favoriteMovies = favoriteMovies,
        favoriteSeries = favoriteSeries,
        continueItems = resumeItems.orEmpty(),
        discover = discover,
        favoriteKeys = favoriteKeys,
        now = now,
    )
    // Volet des catégories des interfaces à rangées : toutes les catégories de la section, à un appui sur ←
    // (Streaming : bouton « Catégories » du menu de gauche).
    val drawerOpen = rememberSaveable(section) { mutableStateOf(false) }
    val rowJump = remember(section) { RowJump() }
    // Catégorie choisie dans le volet des chaînes de Streaming : la nouvelle liste referme le volet et prend la sélection.
    val categoryPicked = remember { ListFocusHandoff { drawerOpen.value = false } }
    // Section affichée dans le menu de gauche de Streaming (← depuis le volet des catégories).
    val navFocus = remember { FocusRequester() }
    // Contenu du volet des catégories : → depuis le menu de gauche y revient sur l'élément qui avait la sélection.
    val drawerContentFocus = remember { FocusRequester() }
    // Section choisie dans le menu de gauche : la sélection quitte le menu (→) dès que le contenu est là.
    var navPicked by remember { mutableIntStateOf(0) }
    var navTarget by remember { mutableStateOf<HomeSection?>(null) }
    val navFocusManager = LocalFocusManager.current
    // Rangées de films ou de séries (Streaming) : la sélection va sur la première affiche de la première rangée. Par →,
    // elle tombait sur l'affiche la plus proche du menu (souvent « Reprendre la lecture », 2e rangée) : la page
    // s'affichait sur son Top 10 puis glissait jusqu'à elle (vu en vidéo sur l'appareil).
    val rowsEntry = remember { FocusRequester() }
    val currentSection by rememberUpdatedState(section)
    val entersRows by rememberUpdatedState(layout == HomeLayout.STREAMING && category == Category.All && (section == HomeSection.MOVIES || section == HomeSection.SERIES))
    LaunchedEffect(navPicked) {
        if (navPicked == 0) return@LaunchedEffect
        val target = navTarget
        for (attempt in 1..40) {
            withFrameNanos { }
            if (!tabsFocused.value) break
            // La rubrique choisie doit être affichée (sinon la sélection irait dans l'ancienne page).
            if (target != null && currentSection != target && attempt < 20) continue
            val moved = if (entersRows && attempt < 30) {
                runCatching { rowsEntry.requestFocus() }.getOrDefault(false)
            } else {
                navFocusManager.moveFocus(FocusDirection.Right)
            }
            if (moved && !tabsFocused.value) break
        }
    }
    // Accueil à rangées : Streaming et Classique, sauf les chaînes sur grand écran (liste avec aperçu).
    val rowsHome = layout != HomeLayout.LIVE_CENTER && !(section == HomeSection.TV && window.isWide)
    val drawerRail: @Composable (Modifier, FocusRequester) -> Unit = { railModifier, selectedFocus ->
        CategoryRail(
            section = section,
            window = window,
            groups = groups,
            recentCount = recentChannels.size.takeIf { section == HomeSection.TV },
            allCount = channelCount ?: groups.sumOf { it.count },
            // Accueil à rangées : la catégorie de la rangée où est la sélection (un choix dans le volet ne fait que
            // descendre à sa rangée, la page reste « Tous »).
            category = if (rowsHome && category == Category.All) rowJump.focusedCategory ?: category else category,
            query = query,
            favoritesCount = when (section) {
                HomeSection.TV -> favoriteChannels.size
                HomeSection.MOVIES -> favoriteMovies.size
                else -> favoriteSeries.size
            },
            resumeCount = resumeItems?.size,
            actions = actions,
            modifier = railModifier,
            dense = true,
            containerColor = Color.Transparent,
            selectedFocus = selectedFocus,
            // Recherche validée : le volet se referme sur la liste filtrée (elle n'apparaissait qu'en le quittant).
            onSearchSubmit = { drawerOpen.value = false },
            // Une catégorie choisie referme le volet (sinon il se rouvrait au retour, le focus resté derrière).
            // Accueil à rangées (Streaming, Classique) : saut à la rangée de la catégorie, toutes les
            // autres restent ; ailleurs, la catégorie s'ouvre.
            onCategory = { chosen ->
                // Catégorie choisie : un élément ouvert avant (sélection à lui rendre, restée en attente) ne la reprend plus.
                lastOpened.value = null
                if (rowsHome && category == Category.All) {
                    drawerOpen.value = false
                    rowJump.target = chosen
                } else if (chosen != category && section == HomeSection.TV && window.isWide && layout == HomeLayout.STREAMING) {
                    // Chaînes de Streaming (liste avec volet) : le volet reste ouvert, la sélection dessus, le temps
                    // que la nouvelle liste arrive ; elle le referme alors et prend la sélection (TakeFocusOnNewList).
                    // Refermé avant, la sélection n'avait plus où aller : Android la donnait au menu de gauche.
                    categoryPicked.start(channels.itemSnapshotList.items)
                    actions.onCategory(chosen)
                } else {
                    // Même catégorie choisie de nouveau : la sélection revient dans la liste, là où elle était.
                    drawerOpen.value = false
                    actions.onCategory(chosen)
                }
            },
        )
    }
    // Barre des onglets de l'interface choisie, la même dans toutes les sections (Guide TV et Foot compris).
    val topBar: @Composable () -> Unit = {
        if (onMenu != null) {
            MenuTopBar(section, window, onMenu, actions.onSettings)
        } else {
            HomeTopBar(section, window, actions, onTabsFocused = { tabsFocused.value = it }, style = layout, onSearch = onSearch)
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        CompositionLocalProvider(
            LocalTabsFocused provides { tabsFocused.value },
            LocalRowJump provides rowJump,
            LocalTakeListFocus provides categoryPicked,
            LocalDrawerContentFocus provides drawerContentFocus,
        ) {
            // Classique : la sélection occupe tout l'écran, onglets compris.
            // Streaming et Classique sur grand écran : les chaînes en liste avec l'aperçu (comme Live Center),
            // pas en rangées : « Toutes les chaînes » en tête des catégories, ↑ ↓ pour changer de chaîne.
            val liveList = section == HomeSection.TV && window.isWide && layout != HomeLayout.LIVE_CENTER
            // Classique : la touche ☰ de la télécommande ouvre le volet des catégories, ou le referme. Avant le
            // contenu (onPreviewKeyEvent), d'où que soit la sélection (onglets, rangées, volet).
            val classicMenu = if (catalog && layout == HomeLayout.PREMIUM && !liveList) {
                Modifier.onPreviewKeyEvent { event ->
                    if (event.key != Key.Menu) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) drawerOpen.value = !drawerOpen.value
                    true
                }
            } else {
                Modifier
            }
            if (catalog && layout == HomeLayout.PREMIUM && category == Category.All && !liveList) {
                CategoryDrawer(drawerRail, Modifier.padding(padding).then(classicMenu), drawerOpen) {
                PremiumHome(
                    content = shelfContent,
                    window = window,
                    query = query,
                    channels = channels,
                    movies = movies,
                    series = series,
                    preview = preview,
                    previewPlayer = player,
                    spotlight = sectionSpotlight,
                    lastOpened = lastOpened,
                    actions = actions,
                    topBar = topBar,
                )
                }
                return@CompositionLocalProvider
            }
            // Streaming sur la télé : menu de gauche (façon Netflix) au lieu des onglets du haut.
            val streamingNav = layout == HomeLayout.STREAMING && window.isWide && onMenu == null
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .then(classicMenu)
                    // Touche ☰ de la télécommande : ouvre le menu de gauche, ou le referme si on y est déjà. Avant le
                    // contenu (onPreviewKeyEvent) : la liste des chaînes s'en servait pour son volet et la gardait.
                    .then(
                        if (!streamingNav) Modifier else Modifier.onPreviewKeyEvent { event ->
                            if (event.key != Key.Menu) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                if (tabsFocused.value) navFocusManager.moveFocus(FocusDirection.Right) else runCatching { navFocus.requestFocus() }
                            }
                            true
                        },
                    ),
            ) {
            // Menu de gauche ouvert : le contenu est légèrement flouté sous lui (pas le reste de l'écran).
            Frosted(streamingNav && tabsFocused.value, STREAMING_NAV_OPEN_WIDTH, Modifier.fillMaxSize(), contentKey = section) {
            Column(Modifier.fillMaxSize().padding(start = if (streamingNav) STREAMING_NAV_WIDTH else 0.dp)) {
                if (!streamingNav) topBar()
                when {
                    // Guide à côté du menu de gauche : pas de grande marge en plus (place vide inutile).
                    section == HomeSection.GUIDE -> CompositionLocalProvider(LocalSideMenuStart provides if (streamingNav) SIDE_MENU_CONTENT_START else null) {
                        guide(Modifier.weight(1f))
                    }
                    section == HomeSection.FOOTBALL -> football(Modifier.weight(1f))
                    section == HomeSection.MMA -> mma(Modifier.weight(1f))
                    layout == HomeLayout.STREAMING && category == Category.All && !liveList -> CategoryDrawer(
                        drawerRail,
                        Modifier.weight(1f),
                        drawerOpen,
                        initialFocus = streamingNav && window.isTv,
                        onExitLeft = if (streamingNav) ({ runCatching { navFocus.requestFocus() } }) else null,
                        leftOpensDrawer = streamingNav,
                    ) {
                        StreamingHome(
                        content = shelfContent,
                        window = window,
                        query = query,
                        channels = channels,
                        movies = movies,
                        series = series,
                        preview = preview,
                        previewPlayer = player,
                        spotlight = sectionSpotlight,
                        lastOpened = lastOpened,
                        actions = actions,
                        trailers = trailers,
                        entryFocus = rowsEntry,
                        )
                    }
                    else -> CatalogBody(
                        section = section,
                        window = window,
                        layout = layout,
                        groups = groups,
                        category = category,
                        query = query,
                        channels = channels,
                        favoriteChannels = favoriteChannels,
                        movies = movies,
                        favoriteMovies = favoriteMovies,
                        series = series,
                        favoriteSeries = favoriteSeries,
                        favoriteKeys = favoriteKeys,
                        reorder = reorder,
                        now = now,
                        actions = actions,
                        resumeItems = resumeItems,
                        gridColumns = gridColumns,
                        channelCount = channelCount,
                        recentChannels = recentChannels,
                        showPreview = showPreview,
                        preview = preview,
                        previewPlayer = player,
                        spotlight = sectionSpotlight,
                        lastOpened = lastOpened,
                        focused = focused,
                        modifier = Modifier.weight(1f),
                        // Streaming et Classique : catégories dans le volet (←, ou « Catégories » du menu),
                        // comme sur l'accueil, au lieu d'une colonne fixe.
                        // Chaînes de Streaming : les catégories dans le volet (comme films et séries), pas en colonne fixe.
                        drawerRail = drawerRail.takeIf { layout != HomeLayout.LIVE_CENTER && (!liveList || layout == HomeLayout.STREAMING) },
                        onDrawerExitLeft = if (streamingNav) ({ runCatching { navFocus.requestFocus() } }) else null,
                        categoryPicked = categoryPicked,
                        drawerOpen = drawerOpen,
                        liveList = liveList,
                        // Classique aussi : la sélection va sur la liste des chaînes (elle restait sur « Menu », l'aperçu
                        // noir tant qu'aucune chaîne n'était choisie, vu sur la Fire TV le 28/11/2026).
                        initialFocus = liveList && (streamingNav || layout == HomeLayout.PREMIUM) && window.isTv,
                    )
                }
            }
            }
            if (streamingNav) {
                // Menu ouvert : le contenu s'assombrit derrière lui, vers la gauche.
                AnimatedVisibility(tabsFocused.value, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.55f to Color.Black.copy(alpha = 0.25f), 1f to Color.Transparent)))
                }
                StreamingNav(
                    section = section,
                    window = window,
                    // Section choisie : le menu se referme, la sélection passe au contenu de la section.
                    onSection = { target ->
                        // Un élément ouvert avant (film repris, puis retour du lecteur sur une autre rubrique) gardait sa
                        // sélection en attente : il la reprenait à l'arrivée sur sa rubrique, et la page glissait de la
                        // première rangée jusqu'à lui (vu sur la box en 0.2.215). La rubrique choisie l'emporte.
                        lastOpened.value = null
                        actions.onSection(target)
                        navTarget = target
                        navPicked++
                    },
                    onSearch = onSearch,
                    onCategories = if (catalog && !(liveList && layout == HomeLayout.PREMIUM)) ({ drawerOpen.value = true }) else null,
                    onSettings = actions.onSettings,
                    onFocusChange = { tabsFocused.value = it },
                    modifier = Modifier.align(Alignment.CenterStart),
                    current = navFocus,
                    // → : d'abord la rangée qui avait la sélection (elle la rend à l'affiche quittée) ; sinon le contenu,
                    // qui ne retient que son premier niveau (la sélection allait sur l'affiche la plus à gauche, celle de
                    // « Reprendre la lecture » au lieu de la n°1 du Top 10, vu sur la box le 1/12/2026).
                    onExitRight = {
                        val row = rowJump.focusedRow?.let { rowJump.rows[it] }
                        (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) ||
                            runCatching { drawerContentFocus.requestFocus() }.getOrDefault(false)
                    },
                )
            }
            }
        }
    }
}

/**
 * Catégorie de chaînes, films ou séries : en Live Center (écran large), colonnes des catégories, de
 * la liste et du volet de la sélection ; sinon (catégorie ouverte depuis les rangées, téléphone),
 * catégories et grille, avec l'aperçu du direct en haut pour les chaînes.
 */
@Composable
private fun CatalogBody(
    section: HomeSection,
    window: WindowInfo,
    layout: HomeLayout,
    groups: List<GroupRow>,
    category: Category,
    query: String,
    channels: LazyPagingItems<ChannelListRow>,
    favoriteChannels: List<ChannelListRow>,
    movies: LazyPagingItems<MovieRow>,
    favoriteMovies: List<MovieRow>,
    series: LazyPagingItems<SeriesRow>,
    favoriteSeries: List<SeriesRow>,
    favoriteKeys: Set<String>,
    reorder: ReorderState,
    now: Long,
    actions: HomeActions,
    resumeItems: List<ProgressEntity>?,
    gridColumns: GridColumns,
    channelCount: Int?,
    recentChannels: List<ChannelListRow>,
    showPreview: Boolean,
    preview: ChannelPreview?,
    previewPlayer: Player?,
    spotlight: Spotlight?,
    lastOpened: MutableState<OpenedItem?>,
    focused: MutableState<FocusedItem?>,
    modifier: Modifier,
    /** Volet des catégories (écran large) ; `null` : colonne des catégories fixe. */
    drawerRail: (@Composable (Modifier, FocusRequester) -> Unit)? = null,
    drawerOpen: MutableState<Boolean>? = null,
    /** ← dans le volet des catégories : le menu de gauche (Streaming). */
    onDrawerExitLeft: (() -> Unit)? = null,
    /** Catégorie choisie dans le volet (la nouvelle liste prend la sélection, pas le volet). */
    categoryPicked: ListFocusHandoff? = null,
    /** Chaînes de Streaming / Classique : catégories, liste et aperçu, en panneaux translucides. */
    liveList: Boolean = false,
    /** Focus de départ sur la liste (Streaming sur la télé : pas d'onglets pour le prendre). */
    initialFocus: Boolean = false,
) {
    val favoritesCount = when (section) {
        HomeSection.TV -> favoriteChannels.size
        HomeSection.MOVIES -> favoriteMovies.size
        else -> favoriteSeries.size
    }
    // Une chaîne peut figurer dans plusieurs catégories (une par qualité) : compte à part.
    val allCount = channelCount ?: groups.sumOf { it.count }
    val body: @Composable (GridLayout) -> Unit = { grid ->
        if (resumeItems != null && category == Category.ContinueWatching) {
            ContinueBody(resumeItems, grid, window, lastOpened, actions, focused)
        } else when (section) {
            HomeSection.TV -> TvBody(channels, favoriteChannels, recentChannels, category, favoriteKeys, reorder, now, grid, window, lastOpened, actions, focused)
            HomeSection.MOVIES -> MoviesBody(movies, favoriteMovies, category, favoriteKeys, reorder, grid, window, lastOpened, actions, focused)
            else -> SeriesBody(series, favoriteSeries, category, favoriteKeys, reorder, grid, window, lastOpened, actions, focused)
        }
    }
    val reorderButton: (@Composable () -> Unit)? = if (category == Category.Favorites && favoritesCount > 1) {
        {
            PillButton(
                stringResource(if (reorder.active) R.string.favorites_reorder_done else R.string.favorites_reorder),
                actions.onToggleReorder,
                icon = if (reorder.active) Icons.Filled.Check else Icons.Filled.Edit,
            )
        }
    } else {
        null
    }
    if ((layout == HomeLayout.LIVE_CENTER || liveList) && window.isWide) {
        // Chaînes de Streaming : catégories dans le volet (← au bord de la liste), comme films et séries.
        val drawer = liveList && drawerRail != null && drawerOpen != null
        val live: @Composable (Modifier) -> Unit = { liveModifier ->
        LiveCenterSection(
            section = section,
            window = window,
            groups = groups,
            recentCount = recentChannels.size.takeIf { section == HomeSection.TV },
            allCount = allCount,
            category = category,
            query = query,
            favoritesCount = favoritesCount,
            resumeCount = resumeItems?.size,
            actions = actions,
            modifier = liveModifier,
            showRail = !drawer,
            action = reorderButton,
            hint = if (reorder.active) {
                { ReorderHint(reorder, window) }
            } else {
                null
            },
            paneShortcut = !reorder.active,
            glass = liveList,
            initialFocus = initialFocus,
            // Mosaïque des chaînes (toutes les interfaces) : aperçu en bandeau au-dessus, mosaïque en pleine largeur
            // (à côté du volet, les vignettes étaient trop étroites pour lire le nom des chaînes).
            banner = if (section == HomeSection.TV && gridColumns.liveCenterMosaic) {
                { bannerModifier -> LiveBanner(preview, previewPlayer, now, bannerModifier) }
            } else {
                null
            },
            pane = { paneModifier ->
                if (section == HomeSection.TV) LivePane(preview, previewPlayer, now, paneModifier, glass = liveList) else SpotlightPane(spotlight, paneModifier)
            },
        ) {
            // Chaînes : une par ligne avec leur programme, ou en mosaïque (réglages) ; films et séries : affiches.
            val channelList = section == HomeSection.TV && !gridColumns.liveCenterMosaic
            // Live Center en mosaïque : pas de volet à droite, la marge du bord de l'écran revient.
            val bannerOnTop = section == HomeSection.TV && gridColumns.liveCenterMosaic
            // Volet à droite : pas de marge de bord d'écran de ce côté, la place va aux vignettes.
            // Chaînes de Streaming / Classique : marges réduites entre les panneaux, la place va aux chaînes.
            CatalogGrid(
                section, window, gridColumns.perRow, list = channelList,
                endPadding = if (liveList) LIVE_LIST_GAP else if (bannerOnTop) LIVE_CENTER_BANNER_END else LIVE_CENTER_GRID_END,
                startPadding = if (liveList) LIVE_LIST_GAP else null,
                body = body,
            )
        }
        }
        if (drawer) {
            CategoryDrawer(
                drawerRail!!,
                modifier,
                drawerOpen!!,
                onExitLeft = onDrawerExitLeft,
                leftOpensDrawer = onDrawerExitLeft != null,
                consumePick = { categoryPicked?.pending == true },
            ) { live(Modifier) }
        } else {
            live(modifier)
        }
        return
    }
    CatalogSection(
        section = section,
        window = window,
        groups = groups,
        recentCount = recentChannels.size.takeIf { section == HomeSection.TV },
        hero = if (section == HomeSection.TV && window.isWide && showPreview) {
            { title, count, action -> ChannelHero(title, count, action, preview, previewPlayer, now, window) }
        } else {
            null
        },
        allCount = allCount,
        category = category,
        query = query,
        favoritesCount = favoritesCount,
        resumeCount = resumeItems?.size,
        reorder = reorder,
        actions = actions,
        modifier = modifier,
        gridColumns = gridColumns,
        focusedItem = focused.value,
        body = body,
        drawerRail = drawerRail,
        drawerOpen = drawerOpen,
        onDrawerExitLeft = onDrawerExitLeft,
    )
}

@Composable
private fun ReorderHint(reorder: ReorderState, window: WindowInfo) {
    Text(
        stringResource(if (reorder.movingKey == null) R.string.favorites_reorder_hint_pick else R.string.favorites_reorder_hint_move),
        style = MaterialTheme.typography.bodyMedium,
        color = NexTvColors.Warning,
        modifier = Modifier.padding(start = if (window.isWide) 24.dp else window.horizontalPadding, bottom = 8.dp),
    )
}

@Composable
private fun HomeTopBar(
    section: HomeSection,
    window: WindowInfo,
    actions: HomeActions,
    onTabsFocused: (Boolean) -> Unit = {},
    /**
     * Interface choisie : Live Center, onglets avec icône ; Streaming, onglets en texte soulignés
     * (sélection) ; Classique, onglets discrets sans icône dans une capsule translucide.
     */
    style: HomeLayout = HomeLayout.LIVE_CENTER,
    onSearch: (() -> Unit)? = null,
) {
    val minimal = style == HomeLayout.PREMIUM
    val underlined = style == HomeLayout.STREAMING
    val initialFocus = remember { FocusRequester() }
    // Focus initial sur les onglets au premier affichage seulement (pas au retour d'un autre écran).
    var initialFocusDone by rememberDoneThisRun()
    if (window.isTv && !initialFocusDone) {
        LaunchedEffect(Unit) {
            runCatching { initialFocus.requestFocus() }
            initialFocusDone = true
        }
    }
    // Écran étroit (téléphone) : l'onglet choisi, agrandi avec son nom, est ramené dans la rangée défilante (il restait
    // caché sous l'heure). Position notée à sa mise en place, dans la rangée, marge de l'agrandissement comprise.
    val tabsScroll = rememberScrollState()
    var selectedTabSpan by remember { mutableStateOf(IntRange.EMPTY) }
    LaunchedEffect(selectedTabSpan, tabsScroll.viewportSize) {
        val viewport = tabsScroll.viewportSize
        if (selectedTabSpan.isEmpty() || viewport <= 0) return@LaunchedEffect
        val target = when {
            selectedTabSpan.first < tabsScroll.value -> selectedTabSpan.first
            selectedTabSpan.last > tabsScroll.value + viewport -> selectedTabSpan.last - viewport
            else -> return@LaunchedEffect
        }
        tabsScroll.animateScrollTo(target)
    }
    Row(
        Modifier.fillMaxWidth().padding(start = window.horizontalPadding, end = window.horizontalPadding, top = window.topPadding, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Logo NixTV ; écran étroit : onglets réduits à leur icône, pour que les sections restent visibles.
        BrandMark(compact = true, showName = window.isWide)
        // Place laissée dans la rangée défilante (ci-dessous) à l'onglet agrandi : retirée ici.
        val tabRoom = if (minimal) PREMIUM_TAB_FOCUS_ROOM else TAB_FOCUS_ROOM
        val tabRoomPx = with(LocalDensity.current) { tabRoom.roundToPx() }
        Spacer(Modifier.width((if (window.isWide) 32.dp else 12.dp) - tabRoom))
        val tabs = HomeSection.entries.filterNot { it in LocalHiddenSections.current }
        Row(
            Modifier
                .weight(1f)
                .then(
                    if (minimal) {
                        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = PREMIUM_BAR_ALPHA)).padding(4.dp)
                    } else {
                        Modifier
                    },
                )
                .onFocusChanged { onTabsFocused(it.hasFocus) }
                // En remontant vers les onglets : celui de la section affichée (pas le plus proche, qui en changerait).
                .focusProperties { onEnter = { runCatching { initialFocus.requestFocus() } } }
                .focusGroup()
                .horizontalScroll(tabsScroll)
                // Le premier et le dernier onglet, agrandis au focus, ne sont pas coupés par le bord de la rangée.
                .padding(horizontal = tabRoom),
            horizontalArrangement = Arrangement.spacedBy(if (tabs.size > 5) 2.dp else 6.dp),
        ) {
            tabs.forEach { target ->
                SectionTab(
                    icon = sectionIcon(target).takeUnless { (minimal || underlined) && window.isWide },
                    label = sectionLabel(target),
                    showLabel = window.isWide || target == section,
                    selected = target == section,
                    underlined = underlined,
                    // Six onglets (Foot et MMA affichés) : plus serrés, pour tenir à côté de l'heure.
                    tight = tabs.size > 5,
                    onClick = { actions.onSection(target) },
                    // Télécommande : la section s'affiche dès que l'onglet est sélectionné, sans OK ni attente.
                    onFocused = { actions.onSection(target) },
                    modifier = if (target == section) {
                        Modifier.focusRequester(initialFocus).onPlaced { tab ->
                            val start = tab.positionInParent().x.roundToInt()
                            selectedTabSpan = start..(start + tab.size.width + 2 * tabRoomPx)
                        }
                    } else {
                        Modifier
                    },
                )
            }
        }
        // Heure actuelle, visible depuis toutes les sections.
        CurrentTime(Modifier.padding(horizontal = 12.dp))
        if (minimal) {
            // Sur l'image ou le direct (souvent clairs) : même fond translucide que les onglets, pour rester visible.
            Spacer(Modifier.width(10.dp))
            Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = PREMIUM_BAR_ALPHA))) {
                IconAction(Icons.Filled.Settings, stringResource(R.string.settings_title), actions.onSettings)
            }
        } else {
            onSearch?.let { IconAction(Icons.Filled.Search, stringResource(R.string.search_everywhere), it) }
            IconAction(Icons.Filled.Settings, stringResource(R.string.settings_title), actions.onSettings)
        }
    }
}

/**
 * Barre du haut d'une section ouverte depuis le menu d'accueil de Classique : « Menu » (comme
 * « Retour »), le nom de la section et les réglages. « Menu » a le focus à l'ouverture de la section.
 */
@Composable
private fun MenuTopBar(section: HomeSection, window: WindowInfo, onMenu: () -> Unit, onSettings: () -> Unit) {
    val menuFocus = remember { FocusRequester() }
    var focusDone by rememberDoneThisRun(section)
    // Chaînes sur grand écran : la liste prend la sélection elle-même (sur sa première chaîne).
    if (window.isTv && !focusDone && !(section == HomeSection.TV && window.isWide)) {
        LaunchedEffect(section) {
            runCatching { menuFocus.requestFocus() }
            focusDone = true
        }
    }
    Row(
        // Peu d'espace dessous : le contenu (aperçu du direct, catégories) remonte au plus près de la barre.
        Modifier.fillMaxWidth().padding(start = window.horizontalPadding, end = window.horizontalPadding, top = window.topPadding, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MenuBackButton(onMenu, Modifier.focusRequester(menuFocus))
        Icon(sectionIcon(section), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(sectionLabel(section), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        CurrentTime()
        Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = PREMIUM_BAR_ALPHA))) {
            IconAction(Icons.Filled.Settings, stringResource(R.string.settings_title), onSettings)
        }
    }
}

/**
 * Retour au menu d'accueil (Classique) : un rond discret avec sa flèche, comme le bouton des réglages en face.
 * Sélectionné, il s'éclaire et dit où il mène (« Menu »).
 */
@Composable
private fun MenuBackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val label = stringResource(R.string.menu_back)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = label },
        shape = CircleShape,
        color = colors.surface.copy(alpha = PREMIUM_BAR_ALPHA),
        focusedColor = colors.onSurface,
        contentColor = if (focused) colors.surface else colors.onSurface,
        focusScale = 1.08f,
        onFocusChange = { focused = it },
    ) {
        Row(
            Modifier.animateContentSize().padding(horizontal = if (focused) 14.dp else 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(22.dp))
            if (focused) {
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 8.dp, end = 2.dp))
            }
        }
    }
}

/** Fond des onglets et du bouton des réglages de Classique, lisible sur une image claire. */
private const val PREMIUM_BAR_ALPHA = 0.72f

/** Marge de part et d'autre des onglets pour l'onglet agrandi au focus (×1,06) ; Premium : en plus de celle de la capsule. */
private val TAB_FOCUS_ROOM = 10.dp
private val PREMIUM_TAB_FOCUS_ROOM = 2.dp

@Composable
private fun SectionTab(
    icon: ImageVector?,
    label: String,
    showLabel: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** Streaming : sélection en texte appuyé souligné de la couleur d'accent, sans pastille. */
    underlined: Boolean = false,
    /** Marges réduites (beaucoup d'onglets). */
    tight: Boolean = false,
) {
    // La section s'affiche dès que l'onglet reçoit le focus (sans attente : la télécommande répond aussitôt).
    val currentSelected by rememberUpdatedState(selected)
    val currentOnFocused by rememberUpdatedState(onFocused)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { if (it.hasFocus && !currentSelected) currentOnFocused() },
        shape = CircleShape,
        color = if (selected && !underlined) MaterialTheme.colorScheme.primary else Color.Transparent,
        focusedColor = if (selected && !underlined) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = when {
            selected && !underlined -> MaterialTheme.colorScheme.onPrimary
            underlined && !selected -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurface
        },
        focusScale = 1.06f,
    ) {
        Column(
            Modifier.padding(horizontal = if (showLabel && !tight) 18.dp else 12.dp, vertical = if (underlined) 8.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon != null) Icon(icon, contentDescription = if (showLabel) null else label, modifier = Modifier.size(20.dp))
                if (showLabel) {
                    Text(
                        label,
                        style = if (underlined && selected) MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                }
            }
            if (underlined) {
                // Trait d'accent sous l'onglet affiché (place gardée sous les autres : rien ne bouge).
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(width = 22.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                )
            }
        }
    }
}

@Composable
internal fun sectionLabel(section: HomeSection) = stringResource(
    when (section) {
        HomeSection.TV -> R.string.home_tv
        HomeSection.MOVIES -> R.string.home_movies
        HomeSection.SERIES -> R.string.home_series
        HomeSection.GUIDE -> R.string.home_guide
        HomeSection.FOOTBALL -> R.string.home_football
        HomeSection.MMA -> R.string.home_mma
    },
)

internal fun sectionIcon(section: HomeSection): ImageVector = when (section) {
    HomeSection.TV -> NexTvIcons.Tv
    HomeSection.MOVIES -> NexTvIcons.Movie
    HomeSection.SERIES -> NexTvIcons.Series
    HomeSection.GUIDE -> NexTvIcons.Guide
    HomeSection.FOOTBALL -> NexTvIcons.Football
    HomeSection.MMA -> NexTvIcons.Mma
}

@Composable
private fun CatalogSection(
    section: HomeSection,
    window: WindowInfo,
    groups: List<GroupRow>,
    /** Chaînes récentes ; `null` : pas de catégorie « Récentes » (films, séries). */
    recentCount: Int?,
    hero: HeroSlot?,
    allCount: Int,
    category: Category,
    query: String,
    favoritesCount: Int,
    /** Films ou séries en cours ; `null` : pas de catégorie « Reprendre la lecture » (chaînes). */
    resumeCount: Int?,
    reorder: ReorderState,
    actions: HomeActions,
    modifier: Modifier,
    gridColumns: GridColumns,
    focusedItem: FocusedItem?,
    body: @Composable (grid: GridLayout) -> Unit,
    drawerRail: (@Composable (Modifier, FocusRequester) -> Unit)? = null,
    drawerOpen: MutableState<Boolean>? = null,
    onDrawerExitLeft: (() -> Unit)? = null,
) {
    // Chaînes : appui long sur une catégorie pour la masquer.
    val hide: (String) -> (() -> Unit)? = { title -> if (section.kind() != null) ({ actions.onHideCategory(title) }) else null }
    if (window.isWide && drawerRail != null && drawerOpen != null) {
        // Toute la largeur pour la grille ; les catégories s'ouvrent par-dessus (← au bord gauche).
        CategoryDrawer(drawerRail, modifier, drawerOpen, initialFocus = window.isTv, onExitLeft = onDrawerExitLeft, leftOpensDrawer = onDrawerExitLeft != null) {
            SectionBody(section, category, query, groups, allCount, favoritesCount, resumeCount ?: 0, recentCount ?: 0, hero, reorder, window, actions, Modifier.fillMaxSize(), gridColumns, focusedItem, body)
        }
    } else if (window.isWide) {
        Row(modifier.fillMaxSize()) {
            CategoryRail(section, window, groups, recentCount, allCount, category, query, favoritesCount, resumeCount, actions, Modifier.width(290.dp))
            SectionBody(section, category, query, groups, allCount, favoritesCount, resumeCount ?: 0, recentCount ?: 0, hero, reorder, window, actions, Modifier.weight(1f), gridColumns, focusedItem, body)
        }
    } else {
        Column(modifier.fillMaxSize()) {
            SearchField(query, searchHint(section), actions.onQuery, Modifier.padding(horizontal = window.horizontalPadding))
            LazyRow(
                contentPadding = PaddingValues(horizontal = window.horizontalPadding, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { CategoryChip(stringResource(R.string.home_favorites), category == Category.Favorites, star = true) { actions.onCategory(Category.Favorites) } }
                if (recentCount != null) {
                    item { CategoryChip(stringResource(R.string.home_recent), category == Category.Recent) { actions.onCategory(Category.Recent) } }
                }
                if (resumeCount != null) {
                    item {
                        CategoryChip(stringResource(R.string.home_continue), category == Category.ContinueWatching) {
                            actions.onCategory(Category.ContinueWatching)
                        }
                    }
                }
                item { CategoryChip(stringResource(R.string.channels_all_short), category == Category.All) { actions.onCategory(Category.All) } }
                items(groups, key = { it.title ?: NO_GROUP_KEY }) { group ->
                    val title = group.title.orEmpty()
                    CategoryChip(group.title ?: stringResource(R.string.channels_no_group), category == Category.Group(title), onLongClick = hide(title)) {
                        actions.onCategory(Category.Group(title))
                    }
                }
            }
            SectionBody(section, category, query, groups, allCount, favoritesCount, resumeCount ?: 0, recentCount ?: 0, hero, reorder, window, actions, Modifier.weight(1f), gridColumns, focusedItem, body)
        }
    }
}

/** Colonne des catégories (écran large) : recherche, favoris, récentes, reprise, toutes et groupes. */
@Composable
internal fun CategoryRail(
    section: HomeSection,
    window: WindowInfo,
    groups: List<GroupRow>,
    recentCount: Int?,
    allCount: Int,
    category: Category,
    query: String,
    favoritesCount: Int,
    resumeCount: Int?,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    /** Catégories plus serrées (interface « Box TV ») : davantage visibles à la fois. */
    dense: Boolean = false,
    /** Fond de la colonne ; transparent dans le volet, qui dessine le sien (translucide). */
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    /** Choix d'une catégorie (le volet se referme en plus). */
    onCategory: (Category) -> Unit = actions.onCategory,
    /** Marge de gauche des catégories (`null` : d'après celle de l'écran). */
    startPadding: Dp? = null,
    /** Catégorie choisie, pour y poser la sélection de l'extérieur (← depuis la liste). */
    selectedFocus: FocusRequester = remember { FocusRequester() },
    /** Recherche validée au clavier (volet : il se referme sur les résultats). */
    onSearchSubmit: (() -> Unit)? = null,
) {
    fun Modifier.selectedHere(selected: Boolean) = if (selected) focusRequester(selectedFocus) else this
    // Appui long sur une catégorie pour la masquer.
    val hide: (String) -> (() -> Unit)? = { title -> if (section.kind() != null) ({ actions.onHideCategory(title) }) else null }
    // L'ombre de la catégorie choisie déborde un peu : la liste (coupée à ses bords par les fondus) lui laisse
    // RAIL_FOCUS_ROOM de chaque côté, retirés des marges autour pour que rien ne bouge.
    Column(
        modifier
            .fillMaxHeight()
            .background(containerColor)
            .padding(start = startPadding ?: (window.horizontalPadding - 16.dp - RAIL_FOCUS_ROOM).coerceAtLeast(0.dp), end = 12.dp - RAIL_FOCUS_ROOM, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp - RAIL_FOCUS_ROOM),
    ) {
        SearchField(query, searchHint(section), actions.onQuery, Modifier.padding(horizontal = RAIL_FOCUS_ROOM), onSubmit = onSearchSubmit)
        // La liste s'ouvre déjà sur la catégorie choisie : une catégorie plus bas (« Autres chaînes ») n'existait pas
        // encore à l'ouverture du volet, et la sélection allait à la recherche, en haut, au lieu d'elle.
        val railState = rememberLazyListState(
            initialFirstVisibleItemIndex = (railIndexOf(category, groups, recentCount != null, resumeCount != null) - RAIL_ITEMS_ABOVE).coerceAtLeast(0),
        )
        FadingBottom({ railState.canScrollForward }, { railState.canScrollBackward }) { fade ->
            LazyColumn(
                state = railState,
                contentPadding = PaddingValues(start = RAIL_FOCUS_ROOM, end = RAIL_FOCUS_ROOM, top = RAIL_FOCUS_ROOM, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = fade,
            ) {
                item {
                    CategoryItem(stringResource(R.string.home_favorites), favoritesCount, category == Category.Favorites, star = true, dense = dense, modifier = Modifier.selectedHere(category == Category.Favorites)) {
                        onCategory(Category.Favorites)
                    }
                }
                if (recentCount != null) {
                    item {
                        CategoryItem(stringResource(R.string.home_recent), recentCount, category == Category.Recent, dense = dense, modifier = Modifier.selectedHere(category == Category.Recent)) {
                            onCategory(Category.Recent)
                        }
                    }
                }
                if (resumeCount != null) {
                    item {
                        CategoryItem(stringResource(R.string.home_continue), resumeCount, category == Category.ContinueWatching, dense = dense, modifier = Modifier.selectedHere(category == Category.ContinueWatching)) {
                            onCategory(Category.ContinueWatching)
                        }
                    }
                }
                item { CategoryItem(allLabel(section), allCount, category == Category.All, dense = dense, modifier = Modifier.selectedHere(category == Category.All)) { onCategory(Category.All) } }
                items(groups, key = { it.title ?: NO_GROUP_KEY }) { group ->
                    val title = group.title.orEmpty()
                    CategoryItem(
                        group.title ?: stringResource(R.string.channels_no_group),
                        group.count,
                        category == Category.Group(title),
                        onLongClick = hide(title),
                        dense = dense,
                        modifier = Modifier.selectedHere(category == Category.Group(title)),
                    ) {
                        onCategory(Category.Group(title))
                    }
                }
            }
        }
    }
}

/** Place de [category] dans la colonne des catégories (favoris, récentes, reprise, toutes, puis les groupes). */
internal fun railIndexOf(category: Category, groups: List<GroupRow>, recent: Boolean, resume: Boolean): Int {
    val beforeAll = 1 + (if (recent) 1 else 0) + (if (resume) 1 else 0)
    return when (category) {
        Category.Favorites -> 0
        Category.Recent -> 1
        Category.ContinueWatching -> if (recent) 2 else 1
        Category.All -> beforeAll
        is Category.Group -> groups.indexOfFirst { it.title.orEmpty() == category.title }.let { if (it < 0) 0 else beforeAll + 1 + it }
        // Catégorie d'un match : menu du lecteur seulement.
        is Category.Match -> 0
    }
}

/** Catégories laissées visibles au-dessus de la catégorie choisie à l'ouverture de la colonne. */
private const val RAIL_ITEMS_ABOVE = 3

@Composable
private fun SectionBody(
    section: HomeSection,
    category: Category,
    query: String,
    groups: List<GroupRow>,
    allCount: Int,
    favoritesCount: Int,
    resumeCount: Int,
    recentCount: Int,
    hero: HeroSlot?,
    reorder: ReorderState,
    window: WindowInfo,
    actions: HomeActions,
    modifier: Modifier,
    gridColumns: GridColumns,
    focusedItem: FocusedItem?,
    body: @Composable (grid: GridLayout) -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        // Recherche en cours : elle est dite en titre (lancée depuis le volet des catégories, rien n'indiquait que la
        // liste était filtrée, vu sur la box le 28/11/2026).
        val title = if (query.isNotBlank()) stringResource(R.string.search_results_title, query.trim()) else categoryTitle(section, category)
        val count = itemCount(
            section,
            when (category) {
                Category.Favorites -> favoritesCount
                Category.ContinueWatching -> resumeCount
                Category.Recent -> recentCount
                Category.All -> allCount
                is Category.Group -> groups.firstOrNull { it.title.orEmpty() == category.title }?.count ?: 0
                is Category.Match -> 0
            },
        )
        val reorderButton: (@Composable () -> Unit)? = if (category == Category.Favorites && favoritesCount > 1) {
            {
                PillButton(
                    stringResource(if (reorder.active) R.string.favorites_reorder_done else R.string.favorites_reorder),
                    actions.onToggleReorder,
                    icon = if (reorder.active) Icons.Filled.Check else Icons.Filled.Edit,
                )
            }
        } else {
            null
        }
        if (hero != null) {
            hero(title, count, reorderButton)
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = if (window.isWide) 28.dp else window.horizontalPadding, end = window.horizontalPadding, top = 4.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(count, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (window.isWide && focusedItem != null) FocusedItemLabel(focusedItem, Modifier.weight(1.5f).padding(start = 24.dp, end = 8.dp))
                reorderButton?.invoke()
            }
        }
        if (reorder.active) {
            Text(
                stringResource(if (reorder.movingKey == null) R.string.favorites_reorder_hint_pick else R.string.favorites_reorder_hint_move),
                style = MaterialTheme.typography.bodyMedium,
                color = NexTvColors.Warning,
                modifier = Modifier.padding(start = if (window.isWide) 28.dp else window.horizontalPadding, bottom = 8.dp),
            )
        }
        CatalogGrid(section, window, gridColumns.perRow, list = section == HomeSection.TV && gridColumns.channelList, body = body)
    }
}

/**
 * Grille de l'accueil : colonnes selon la largeur et le réglage (chaînes, films et séries : le même
 * nombre par ligne) ; [list] : une chaîne par ligne.
 */
@Composable
internal fun CatalogGrid(
    section: HomeSection,
    window: WindowInfo,
    perRow: Int,
    list: Boolean,
    endPadding: Dp = window.horizontalPadding,
    /** Marge de gauche (`null` : celle de l'écran). */
    startPadding: Dp? = null,
    body: @Composable (grid: GridLayout) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val start = startPadding ?: if (window.isWide) 28.dp else window.horizontalPadding
        val usable = maxWidth - start - endPadding
        val columns = if (list) {
            // Disposition « liste » (réglages) : une chaîne par ligne avec son programme.
            1
        } else if (window.isWide) {
            // TV, tablette : exactement le nombre choisi (sauf écran trop étroit pour lui).
            val fitting = ((usable + gridSpacing(perRow)) / (MIN_CELL + gridSpacing(perRow))).toInt()
            perRow.coerceAtMost(fitting).coerceAtLeast(1)
        } else {
            // Téléphone : liste des chaînes, affiches d'au moins 108 dp.
            val minCell = if (section == HomeSection.TV) usable else 108.dp
            maxOf(1, ((usable + GRID_SPACING) / (minCell + GRID_SPACING)).toInt())
        }
        val spacing = gridSpacing(columns)
        body(GridLayout(columns, (usable - spacing * (columns - 1)) / columns, spacing, gridPadding(window, endPadding, startPadding)))
    }
}

@Composable
internal fun categoryTitle(section: HomeSection, category: Category): String = when (category) {
    Category.Favorites -> stringResource(R.string.home_favorites)
    Category.ContinueWatching -> stringResource(R.string.home_continue)
    Category.Recent -> stringResource(R.string.home_recent)
    Category.All -> allLabel(section)
    is Category.Group -> category.title.ifEmpty { stringResource(R.string.channels_no_group) }
    is Category.Match -> category.label
}

@Composable
internal fun allLabel(section: HomeSection) = stringResource(
    when (section) {
        HomeSection.MOVIES -> R.string.home_all_movies
        HomeSection.SERIES -> R.string.home_all_series
        else -> R.string.channels_all_title
    },
)

@Composable
internal fun itemCount(section: HomeSection, count: Int): String = when (section) {
    HomeSection.MOVIES -> LocalContext.current.resources.getQuantityString(R.plurals.movies_count, count, count)
    HomeSection.SERIES -> LocalContext.current.resources.getQuantityString(R.plurals.series_count, count, count)
    else -> channelCount(count)
}

@Composable
internal fun searchHint(section: HomeSection) = stringResource(
    when (section) {
        HomeSection.MOVIES -> R.string.home_search_movies
        HomeSection.SERIES -> R.string.home_search_series
        else -> R.string.channels_search
    },
)

/** Déplacement de l'élément « soulevé » avec les flèches (réorganisation des favoris). */
private fun Modifier.reorderKeys(active: Boolean, columns: Int, onMove: (Int) -> Unit): Modifier =
    if (!active) {
        this
    } else {
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val offset = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                Key.DirectionUp -> -columns
                Key.DirectionDown -> columns
                else -> 0
            }
            if (offset != 0) onMove(offset)
            offset != 0
        }
    }

/**
 * Catégorie choisie dans le volet ([LocalTakeListFocus]) : une fois sa liste réellement affichée (et non plus
 * l'ancienne, encore là un instant), le volet se referme et la sélection va sur son premier élément ([first]). Posée
 * plus tôt, elle était sur une chaîne de l'ancienne liste et disparaissait avec elle ; et volet refermé avant, elle
 * n'avait plus où aller (Android la donnait au menu de gauche). [items] : la liste paginée (`null` : liste déjà
 * prête, favoris ou récentes).
 */
@Composable
private fun TakeFocusOnNewList(state: LazyGridState, category: Category, first: FocusRequester, items: () -> List<Any>?) {
    val handoff = LocalTakeListFocus.current ?: return
    LaunchedEffect(category) {
        if (!handoff.pending) return@LaunchedEffect
        if (items() != null) {
            val before = handoff.previous
            withTimeoutOrNull(NEW_LIST_WAIT_MILLIS) { snapshotFlow { items() }.first { it !== before && !it.isNullOrEmpty() } }
        }
        runCatching { state.scrollToItem(0) }
        // Le volet se referme (la sélection ne peut pas en sortir tant qu'il est ouvert) ; elle passe à la première
        // chaîne pendant qu'il disparaît.
        handoff.closeDrawer()
        for (attempt in 1..30) {
            withFrameNanos { }
            if (runCatching { first.requestFocus() }.getOrDefault(false)) break
        }
        handoff.finish()
    }
}

/**
 * Catégorie choisie dans le volet des chaînes de Streaming : le volet reste ouvert, la sélection dessus, jusqu'à ce
 * que la nouvelle liste soit affichée ; elle le referme alors ([closeDrawer]) et prend la sélection
 * ([TakeFocusOnNewList]). [previous] : la liste affichée au moment du choix (la nouvelle est celle qui la remplace).
 */
internal class ListFocusHandoff(val closeDrawer: () -> Unit) {
    /** Une liste doit prendre la sélection. */
    var pending = false
        private set
    var previous: List<Any>? = null
        private set

    fun start(previous: List<Any>?) {
        this.previous = previous
        pending = true
    }

    fun finish() {
        pending = false
        previous = null
    }
}

/** Catégorie choisie : la sélection est à poser sur sa nouvelle liste (voir [TakeFocusOnNewList]). */
internal val LocalTakeListFocus = staticCompositionLocalOf<ListFocusHandoff?> { null }

/** Liste de la catégorie choisie vide aussi longtemps : elle est vraiment vide (pas une liste encore en lecture). */
private const val EMPTY_LIST_CONFIRM_MILLIS = 1_500L

/** Attente de la nouvelle liste, volet ouvert (box lentes : la requête peut prendre plus d'une seconde). */
private const val NEW_LIST_WAIT_MILLIS = 5_000L

/**
 * Nouvelle catégorie : la grille repart du haut quand sa liste arrive. Pendant la lecture, l'ancienne liste reste
 * un instant affichée ; à l'arrivée de la nouvelle, la grille se recalait sur une chaîne de l'ancienne, loin dans
 * la liste (« Toutes les chaînes » semblait garder la catégorie précédente). Pas au retour du lecteur
 * ([lastOpened] : la grille y revient sur l'élément ouvert).
 *
 * Ni quand la sélection est dans la grille ([listFocus]) : c'est alors la même liste, relue (programmes toutes les
 * 5 minutes, guide ou playlist actualisés) à partir de l'élément affiché, et son premier élément a changé. La grille
 * remontait en haut, la sélection restée loin en bas, hors de l'écran.
 */
@Composable
private fun TopOnNewList(state: LazyGridState, category: Category, firstKey: Any?, lastOpened: MutableState<OpenedItem?>, listFocus: HeldFocus) {
    LaunchedEffect(category, firstKey) {
        if (firstKey != null && lastOpened.value == null && !listFocus.held && state.firstVisibleItemIndex > 0) state.scrollToItem(0)
    }
}

@Composable
internal fun TvBody(
    channels: LazyPagingItems<ChannelListRow>,
    favorites: List<ChannelListRow>,
    recent: List<ChannelListRow>,
    category: Category,
    favoriteKeys: Set<String>,
    reorder: ReorderState,
    now: Long,
    grid: GridLayout,
    window: WindowInfo,
    lastOpened: MutableState<OpenedItem?>,
    actions: HomeActions,
    focused: MutableState<FocusedItem?>,
) {
    val padding = grid.padding
    // Premier élément : la sélection y va quand une catégorie choisie dans le volet est affichée.
    val firstFocus = remember { FocusRequester() }
    val favoritesMode = category == Category.Favorites
    val recentMode = category == Category.Recent
    // Catégorie choisie vide : aucune chaîne pour prendre la sélection, elle reste dans le volet (ouvert), d'où l'on
    // peut en choisir une autre. Seulement si elle le reste : sur la box, la liste de la catégorie choisie est souvent
    // vide un instant avant d'arriver ; le volet restait alors ouvert, la liste affichée derrière.
    val handoff = LocalTakeListFocus.current
    val noChannelToSelect: @Composable () -> Unit = {
        if (handoff != null) {
            LaunchedEffect(category) {
                delay(EMPTY_LIST_CONFIRM_MILLIS)
                handoff.finish()
            }
        }
    }
    if (favoritesMode && favorites.isEmpty()) {
        noChannelToSelect()
        EmptyState(Icons.Filled.Star, stringResource(R.string.favorites_empty_title), stringResource(R.string.favorites_empty_channels))
        return
    }
    if (recentMode && recent.isEmpty()) {
        noChannelToSelect()
        EmptyState(NexTvIcons.Tv, stringResource(R.string.recent_empty_title), stringResource(R.string.recent_empty_message))
        return
    }
    if (!favoritesMode && !recentMode && channels.itemCount == 0 && channels.loadState.refresh !is LoadState.Loading) {
        noChannelToSelect()
        EmptyState(NexTvIcons.Tv, stringResource(R.string.channels_empty), stringResource(R.string.home_empty_hint))
        return
    }
    val card: @Composable (ChannelListRow, Int, Boolean) -> Unit = { channel, index, inFavorites ->
        val moving = inFavorites && reorder.movingKey == channel.itemKey
        val onClick = if (inFavorites && reorder.active) {
            { actions.onPick(channel.itemKey) }
        } else {
            {
                lastOpened.value = OpenedItem(channel.itemKey, index)
                when {
                    inFavorites -> actions.onPlayFavoriteChannel(channel.id)
                    // Chaîne d'une catégorie : haut/bas reste dans cette catégorie pendant la lecture.
                    category is Category.Group -> actions.onPlayGroupChannel(channel.id, category.title)
                    else -> actions.onPlayChannel(channel.id)
                }
            }
        }
        val onLongClick = if (reorder.active) null else {
            { actions.onToggleFavorite(ContentKind.LIVE, channel.itemKey, channel.title, channel.logoUrl) }
        }
        val modifier = Modifier
            .restoreFocus(channel.itemKey, lastOpened)
            .showWhenFocused(focused, FocusedItem(listOfNotNull(channel.channelNumber, channel.title).joinToString("  "), channel.nowTitle))
            .onFocusChanged { if (it.isFocused) actions.onChannelFocus(channel) }
            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
            .reorderKeys(moving, grid.columns) { actions.onMove(ContentKind.LIVE, channel.itemKey, it) }
        if (grid.columns == 1) {
            ChannelListItem(channel, now, channel.itemKey in favoriteKeys, onClick, onLongClick, modifier, moving)
        } else {
            ChannelCard(channel, now, channel.itemKey in favoriteKeys, onClick, onLongClick, modifier, moving, CardSize.of(grid.cellWidth))
        }
    }
    // Place gardée par catégorie, y compris au retour du lecteur.
    val state = rememberSaveable(category, saver = LazyGridState.Saver) { LazyGridState() }
    val count = when {
        favoritesMode -> favorites.size
        recentMode -> recent.size
        else -> channels.itemCount
    }
    // Chaîne changée dans le lecteur : la sélection revient sur la dernière regardée (avant de composer les chaînes),
    // même si la liste ne l'a pas encore chargée (sa place, lue dans la base, concerne cette liste-ci). Attendue tant
    // que la liste n'est pas lue jusqu'à cette place ; au-delà sans l'avoir trouvée, elle n'y est plus (repli).
    val watchedIndex = LocalWatchedPlace.current
        ?.takeIf { !favoritesMode && !recentMode && it.category == category && it.key == LocalLastLiveChannel.current }
        ?.index
        ?.takeIf { channels.itemCount <= it && !channels.loadState.append.endOfPaginationReached }
    FollowLastChannel(
        lastOpened,
        watchedIndex = watchedIndex,
        fallbackKey = {
            when {
                favoritesMode -> favorites.firstOrNull()?.itemKey
                recentMode -> recent.firstOrNull()?.itemKey
                // Liste pas encore là (premières chaînes en lecture) : on attend.
                channels.itemCount == 0 -> null
                // Liste encore à lire jusqu'à la place de la chaîne attendue : on attend qu'elle y soit.
                channels.itemCount <= (lastOpened.value?.index ?: -1) && !channels.loadState.append.endOfPaginationReached -> null
                else -> channels.peek(0)?.itemKey
            }
        },
    ) { key ->
        when {
            favoritesMode -> favorites.indexOfFirst { it.itemKey == key }
            recentMode -> recent.indexOfFirst { it.itemKey == key }
            else -> channels.itemSnapshotList.indexOfFirst { it?.itemKey == key }
        }
    }
    // Chaîne à resélectionner plus loin que la partie chargée de la liste : la suite est lue jusqu'à elle (la liste ne
    // charge d'elle-même que ses premières pages, puis au défilement).
    val pendingIndex = lastOpened.value?.takeIf { it.pending() && it.row == null && !favoritesMode && !recentMode }?.index ?: -1
    LaunchedEffect(pendingIndex, channels.itemCount) {
        val loaded = channels.itemCount
        if (loaded in 1..pendingIndex) channels[loaded - 1]
    }
    RestoreScroll(state, lastOpened, count)
    // Sélection dans la grille (suivie sans recomposer) : une liste relue ne la renvoie pas en haut.
    val listFocus = remember { HeldFocus() }
    TopOnNewList(state, category, if (channels.itemCount > 0) channels.peek(0)?.id else null, lastOpened, listFocus)
    TakeFocusOnNewList(state, category, firstFocus) {
        if (favoritesMode || recentMode) null else channels.itemSnapshotList.items
    }
    FadingBottom({ state.canScrollForward }, { state.canScrollBackward }) { fade ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = state,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(grid.spacing),
            verticalArrangement = Arrangement.spacedBy(if (grid.columns == 1) 2.dp else grid.spacing),
            modifier = Modifier.fillMaxSize().then(fade).onFocusChanged {
                listFocus.held = it.hasFocus
                if (!it.hasFocus) focused.value = null
            },
        ) {
            if (favoritesMode) {
                items(favorites.size, key = { favorites[it].itemKey }) { index -> card(favorites[index], index, true) }
            } else if (recentMode) {
                items(recent.size, key = { recent[it].itemKey }) { index -> card(recent[index], index, false) }
            } else {
                items(count = channels.itemCount, key = channels.itemKey { it.id }) { index ->
                    channels[index]?.let { card(it, index, false) }
                }
            }
        }
    }
}

@Composable
private fun MoviesBody(
    movies: LazyPagingItems<MovieRow>,
    favorites: List<MovieRow>,
    category: Category,
    favoriteKeys: Set<String>,
    reorder: ReorderState,
    grid: GridLayout,
    window: WindowInfo,
    lastOpened: MutableState<OpenedItem?>,
    actions: HomeActions,
    focused: MutableState<FocusedItem?>,
) {
    val favoritesMode = category == Category.Favorites
    if (favoritesMode && favorites.isEmpty()) {
        EmptyState(Icons.Filled.Star, stringResource(R.string.favorites_empty_title), stringResource(R.string.favorites_empty_movies))
        return
    }
    if (!favoritesMode && movies.itemCount == 0 && movies.loadState.refresh !is LoadState.Loading) {
        EmptyState(NexTvIcons.Movie, stringResource(R.string.home_no_movies), stringResource(R.string.home_no_movies_hint))
        return
    }
    val poster: @Composable (MovieRow, Int, Boolean) -> Unit = { movie, index, inFavorites ->
        val moving = inFavorites && reorder.movingKey == movie.itemKey
        PosterCard(
            title = movie.title,
            subtitle = movie.year?.toString(),
            imageUrl = movie.logoUrl,
            isFavorite = movie.itemKey in favoriteKeys,
            watched = movie.itemKey in LocalWatchedKeys.current,
            quality = movie.quality,
            onClick = if (inFavorites && reorder.active) {
                { actions.onPick(movie.itemKey) }
            } else {
                {
                    lastOpened.value = OpenedItem(movie.itemKey, index)
                    actions.onOpenMovie(movie.id)
                }
            },
            onLongClick = if (reorder.active) null else {
                { actions.onToggleFavorite(ContentKind.MOVIE, movie.itemKey, movie.title, movie.logoUrl) }
            },
            modifier = Modifier
                .restoreFocus(movie.itemKey, lastOpened)
                .showWhenFocused(focused, FocusedItem(movie.title, movie.year?.toString()))
                .onFocusChanged { if (it.isFocused) actions.onPosterFocus(movie.toPoster()) }
                .reorderKeys(moving, grid.columns) { actions.onMove(ContentKind.MOVIE, movie.itemKey, it) },
            moving = moving,
            compact = grid.cellWidth < COMPACT_POSTER_WIDTH,
        )
    }
    val state = rememberSaveable(category, saver = LazyGridState.Saver) { LazyGridState() }
    RestoreScroll(state, lastOpened, if (favoritesMode) favorites.size else movies.itemCount)
    // Sélection dans la grille (suivie sans recomposer) : une liste relue ne la renvoie pas en haut.
    val listFocus = remember { HeldFocus() }
    TopOnNewList(state, category, if (movies.itemCount > 0) movies.peek(0)?.id else null, lastOpened, listFocus)
    FadingBottom({ state.canScrollForward }, { state.canScrollBackward }) { fade ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = state,
            contentPadding = grid.padding,
            horizontalArrangement = Arrangement.spacedBy(grid.spacing),
            verticalArrangement = Arrangement.spacedBy(grid.spacing),
            modifier = Modifier.fillMaxSize().then(fade).onFocusChanged {
                listFocus.held = it.hasFocus
                if (!it.hasFocus) focused.value = null
            },
        ) {
            if (favoritesMode) {
                items(favorites.size, key = { favorites[it].itemKey }) { index -> poster(favorites[index], index, true) }
            } else {
                items(count = movies.itemCount, key = movies.itemKey { it.id }) { index ->
                    movies[index]?.let { poster(it, index, false) }
                }
            }
        }
    }
}

@Composable
private fun SeriesBody(
    series: LazyPagingItems<SeriesRow>,
    favorites: List<SeriesRow>,
    category: Category,
    favoriteKeys: Set<String>,
    reorder: ReorderState,
    grid: GridLayout,
    window: WindowInfo,
    lastOpened: MutableState<OpenedItem?>,
    actions: HomeActions,
    focused: MutableState<FocusedItem?>,
) {
    val resources = LocalContext.current.resources
    val favoritesMode = category == Category.Favorites
    if (favoritesMode && favorites.isEmpty()) {
        EmptyState(Icons.Filled.Star, stringResource(R.string.favorites_empty_title), stringResource(R.string.favorites_empty_series))
        return
    }
    if (!favoritesMode && series.itemCount == 0 && series.loadState.refresh !is LoadState.Loading) {
        EmptyState(NexTvIcons.Series, stringResource(R.string.home_no_series), stringResource(R.string.home_no_series_hint))
        return
    }
    val poster: @Composable (SeriesRow, Int, Boolean) -> Unit = { show, index, inFavorites ->
        val moving = inFavorites && reorder.movingKey == show.itemKey
        PosterCard(
            title = show.title,
            subtitle = resources.getQuantityString(R.plurals.episodes_count, show.episodeCount, show.episodeCount),
            imageUrl = show.logoUrl,
            isFavorite = show.itemKey in favoriteKeys,
            quality = show.quality,
            onClick = if (inFavorites && reorder.active) {
                { actions.onPick(show.itemKey) }
            } else {
                {
                    lastOpened.value = OpenedItem(show.itemKey, index)
                    actions.onOpenSeries(show.id)
                }
            },
            onLongClick = if (reorder.active) null else {
                { actions.onToggleFavorite(ContentKind.SERIES, show.itemKey, show.title, show.logoUrl) }
            },
            modifier = Modifier
                .restoreFocus(show.itemKey, lastOpened)
                .showWhenFocused(focused, FocusedItem(show.title, resources.getQuantityString(R.plurals.episodes_count, show.episodeCount, show.episodeCount)))
                .onFocusChanged { if (it.isFocused) actions.onPosterFocus(show.toPoster()) }
                .reorderKeys(moving, grid.columns) { actions.onMove(ContentKind.SERIES, show.itemKey, it) },
            moving = moving,
            compact = grid.cellWidth < COMPACT_POSTER_WIDTH,
        )
    }
    val state = rememberSaveable(category, saver = LazyGridState.Saver) { LazyGridState() }
    RestoreScroll(state, lastOpened, if (favoritesMode) favorites.size else series.itemCount)
    // Sélection dans la grille (suivie sans recomposer) : une liste relue ne la renvoie pas en haut.
    val listFocus = remember { HeldFocus() }
    TopOnNewList(state, category, if (series.itemCount > 0) series.peek(0)?.itemKey else null, lastOpened, listFocus)
    FadingBottom({ state.canScrollForward }, { state.canScrollBackward }) { fade ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = state,
            contentPadding = grid.padding,
            horizontalArrangement = Arrangement.spacedBy(grid.spacing),
            verticalArrangement = Arrangement.spacedBy(grid.spacing),
            modifier = Modifier.fillMaxSize().then(fade).onFocusChanged {
                listFocus.held = it.hasFocus
                if (!it.hasFocus) focused.value = null
            },
        ) {
            if (favoritesMode) {
                items(favorites.size, key = { favorites[it].itemKey }) { index -> poster(favorites[index], index, true) }
            } else {
                items(count = series.itemCount, key = series.itemKey { it.itemKey }) { index ->
                    series[index]?.let { poster(it, index, false) }
                }
            }
        }
    }
}

/** « Reprendre la lecture » : films et séries commencés. OK reprend, appui long retire de la liste. */
@Composable
private fun ContinueBody(
    items: List<ProgressEntity>,
    grid: GridLayout,
    window: WindowInfo,
    lastOpened: MutableState<OpenedItem?>,
    actions: HomeActions,
    focused: MutableState<FocusedItem?>,
) {
    if (items.isEmpty()) {
        EmptyState(Icons.Filled.PlayArrow, stringResource(R.string.home_continue_empty_title), stringResource(R.string.home_continue_empty))
        return
    }
    val state = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    RestoreScroll(state, lastOpened, items.size)
    FadingBottom({ state.canScrollForward }, { state.canScrollBackward }) { fade ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = state,
            contentPadding = grid.padding,
            horizontalArrangement = Arrangement.spacedBy(grid.spacing),
            verticalArrangement = Arrangement.spacedBy(grid.spacing),
            modifier = Modifier.fillMaxSize().then(fade).onFocusChanged { if (!it.hasFocus) focused.value = null },
        ) {
            items(items.size, key = { items[it].itemKey }) { index ->
                val item = items[index]
                val subtitle = continueDetail(item)
                PosterCard(
                    title = item.title,
                    subtitle = subtitle,
                    imageUrl = item.logoUrl,
                    isFavorite = false,
                    onClick = {
                        lastOpened.value = OpenedItem(item.itemKey, index)
                        actions.onResume(item.channelId)
                    },
                    onLongClick = { actions.onClearProgress(item.itemKey) },
                    modifier = Modifier.restoreFocus(item.itemKey, lastOpened).showWhenFocused(focused, FocusedItem(item.title, subtitle)),
                    progress = if (item.durationMs > 0) item.positionMs.toFloat() / item.durationMs else null,
                    compact = grid.cellWidth < COMPACT_POSTER_WIDTH,
                )
            }
        }
    }
}

/** Nom complet et détail de la vignette sélectionnée, affichés en haut à droite de la grille. */
@Immutable
internal data class FocusedItem(val title: String, val detail: String?)

internal fun Modifier.showWhenFocused(focused: MutableState<FocusedItem?>, item: FocusedItem): Modifier =
    onFocusChanged { if (it.isFocused) focused.value = item }

/** Nom complet (défilant s'il est trop long) et détail : programme en cours, année… */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FocusedItemLabel(item: FocusedItem, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.End) {
        Text(
            item.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.basicMarquee(),
        )
        item.detail?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Marges des grilles : en haut, de quoi voir en entier une carte de la première ligne agrandie au focus
 * (affiche ×1,07, petite vignette ×1,1) ; la grille la couperait à son bord.
 */
internal fun gridPadding(window: WindowInfo, end: Dp = window.horizontalPadding, start: Dp? = null) = PaddingValues(
    start = start ?: if (window.isWide) 28.dp else window.horizontalPadding,
    end = end,
    top = 12.dp,
    bottom = 32.dp,
)

/** Place laissée autour de la catégorie choisie (son ombre) dans la colonne des catégories. */
internal val RAIL_FOCUS_ROOM = 6.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CategoryItem(
    name: String,
    count: Int,
    selected: Boolean,
    star: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    dense: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        // Pas d'agrandissement : le texte de la catégorie choisie resterait légèrement flou.
        focusScale = 1f,
        onFocusChange = { focused = it },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = if (dense) 7.dp else 11.dp), verticalAlignment = Alignment.CenterVertically) {
            if (star) {
                Icon(Icons.Filled.Star, contentDescription = null, tint = NexTvColors.Warning, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            // Nom trop long : il défile quand la catégorie est sélectionnée, tronqué sinon.
            Text(
                name,
                style = if (dense) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).then(if (focused) Modifier.basicMarquee(initialDelayMillis = 600) else Modifier),
            )
            Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CategoryChip(name: String, selected: Boolean, star: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        focusScale = 1.05f,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (star) Icon(Icons.Filled.Star, contentDescription = null, tint = if (selected) LocalContentColor.current else NexTvColors.Warning, modifier = Modifier.size(16.dp).padding(end = 2.dp))
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
internal fun SearchField(
    query: String,
    hint: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Touche « Rechercher » du clavier : montrer les résultats (le volet des catégories se referme). */
    onSubmit: (() -> Unit)? = null,
) {
    RemoteTextField(modifier.fillMaxWidth()) { fieldModifier, interactionSource ->
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
            ),
            keyboardOptions = if (onSubmit != null) fieldKeyboardOptions().copy(imeAction = ImeAction.Search) else fieldKeyboardOptions(),
            keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }, onDone = { onSubmit?.invoke() }),
            interactionSource = interactionSource,
            modifier = fieldModifier.fillMaxWidth().openKeyboardOnOk(),
        )
    }
}

private val GRID_SPACING = 16.dp

/** Live Center : marge entre la grille et le volet de droite. */
private val LIVE_CENTER_GRID_END = 16.dp

/** Live Center en mosaïque (aperçu en bandeau, sans volet) : marge de droite de la mosaïque. */
internal val LIVE_CENTER_BANNER_END = 24.dp

/** Marge de la liste des chaînes entre ses panneaux (Streaming, Classique). */
private val LIVE_LIST_GAP = 6.dp

/** Vignette la plus étroite acceptée, quel que soit le réglage. */
private val MIN_CELL = 56.dp

/** En dessous, affiche réduite (titre sur une ligne). */
internal val COMPACT_POSTER_WIDTH = 84.dp

/** Panneau du haut : reçoit le titre de la catégorie, son nombre d'éléments et une action éventuelle. */
internal typealias HeroSlot = @Composable (title: String, count: String, action: (@Composable () -> Unit)?) -> Unit

/** Grille de l'accueil : colonnes, largeur d'une vignette et espacement. */
@Immutable
internal data class GridLayout(val columns: Int, val cellWidth: Dp, val spacing: Dp, val padding: PaddingValues = PaddingValues())

/** Espacement resserré quand les vignettes sont nombreuses. */
internal fun gridSpacing(columns: Int): Dp = when {
    columns >= 8 -> 8.dp
    columns >= 6 -> 12.dp
    else -> GRID_SPACING
}
internal const val NO_GROUP_KEY = "\u0000"
/**
 * Programmes en cours de la liste des chaînes : lus dans la base avec l'heure de son chargement, et la liste est
 * gardée par l'accueil pendant la lecture. Relue toutes les 5 minutes seulement, elle montrait au retour du lecteur
 * les programmes d'avant la lecture (des heures plus tôt), barre pleine, alors que le bandeau du haut avait le bon.
 * Elle est donc relue dès qu'un programme affiché est fini (aussi au retour, juste après la remise de la sélection),
 * et toutes les 5 minutes pour ceux qui commencent sur une chaîne sans programme ; sans vider la grille.
 */
@Composable
internal fun KeepProgrammesCurrent(channels: LazyPagingItems<ChannelListRow>) {
    LaunchedEffect(channels) {
        delay(CHANNELS_FIRST_CHECK_MILLIS)
        var lastRefresh = System.currentTimeMillis()
        while (true) {
            val clock = System.currentTimeMillis()
            val ended = channels.itemSnapshotList.items.any { item -> item.nowStop?.let { it <= clock } == true }
            if (ended || clock - lastRefresh >= CHANNELS_REFRESH_MILLIS) {
                channels.refresh()
                lastRefresh = clock
            }
            delay(CHANNELS_CHECK_MILLIS)
        }
    }
}

private const val CHANNELS_REFRESH_MILLIS = 5 * 60_000L

/** Premier coup d'œil après l'ouverture de l'accueil : laisse la sélection revenir sur la chaîne regardée. */
private const val CHANNELS_FIRST_CHECK_MILLIS = 1_500L

/** Recherche des programmes finis dans la liste affichée. */
private const val CHANNELS_CHECK_MILLIS = 20_000L

/**
 * « Retour » sur l'accueil : un premier appui affiche « Appuyer à nouveau pour quitter » pendant [EXIT_CONFIRM_MILLIS] ;
 * l'application ne se ferme ([onExit]) qu'avec un second appui pendant ce temps (pas de sortie par maladresse, et pas
 * de fenêtre à fermer). Passé ce délai, le message disparaît et le prochain appui le réaffiche.
 */
@Composable
internal fun BackTwiceToExit(onExit: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    BackHandler { if (armed) onExit() else armed = true }
    LaunchedEffect(armed) {
        if (!armed) return@LaunchedEffect
        delay(EXIT_CONFIRM_MILLIS)
        armed = false
    }
    ExitHint(visible = armed)
}

/**
 * « Appuyer à nouveau pour quitter », en bas de l'écran, après un premier « Retour » sur l'accueil : par-dessus tout,
 * sans prendre la sélection de la télécommande.
 */
@Composable
private fun ExitHint(visible: Boolean) {
    if (!visible) return
    androidx.compose.ui.window.Popup(alignment = Alignment.BottomCenter) {
        Text(
            stringResource(R.string.exit_press_again),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier
                .padding(bottom = 48.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

/** Temps laissé pour le second « Retour » qui ferme l'application. */
private const val EXIT_CONFIRM_MILLIS = 3_000L
