package tv.nextv.app.ui.home

import tv.nextv.app.ui.common.noProgrammeText
import android.os.Build

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import tv.nextv.app.R
import tv.nextv.app.data.db.GroupRow
import tv.nextv.app.ui.components.Badge
import tv.nextv.app.ui.components.ChannelLogo
import tv.nextv.app.ui.components.LiveProgress
import tv.nextv.app.ui.components.WindowInfo
import tv.nextv.app.ui.components.bottomFade
import tv.nextv.app.ui.guide.GuideProgramme
import tv.nextv.app.ui.theme.NexTvColors

/**
 * Interface « Live Center » (écran large) : catégories à gauche (favoris, récentes, toutes, groupes),
 * liste au centre, et à droite le volet de la sélection : aperçu vidéo, chaîne, programme en cours
 * avec sa progression et les suivants (chaînes), ou visuel, détails et résumé (films, séries).
 */
@Composable
internal fun LiveCenterSection(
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
    /** Colonne des catégories à gauche (`false` : elles sont dans le volet, Streaming). */
    showRail: Boolean = true,
    action: (@Composable () -> Unit)? = null,
    hint: (@Composable () -> Unit)? = null,
    /** Touche ☰ vers le volet et retour (pas pendant la réorganisation des favoris). */
    paneShortcut: Boolean = true,
    /**
     * Streaming et Classique : catégories et volet en panneaux translucides aux coins arrondis,
     * espacés, sur un fond légèrement teinté (au lieu des colonnes pleines de Live Center).
     */
    glass: Boolean = false,
    /** Focus sur la liste au premier affichage. */
    initialFocus: Boolean = false,
    /**
     * Bandeau horizontal au-dessus de la liste, à la place du volet de droite (mosaïque des chaînes de
     * Streaming et Classique : la mosaïque prend toute la largeur, le nom de la chaîne s'affiche en grand).
     */
    banner: (@Composable (Modifier) -> Unit)? = null,
    pane: @Composable (Modifier) -> Unit,
    body: @Composable () -> Unit,
) {
    val tv = section == HomeSection.TV
    val paneFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var paneFocused by remember { mutableStateOf(false) }
    var listFocused by remember { mutableStateOf(false) }
    var railFocused by remember { mutableStateOf(false) }
    // ← depuis la liste : la sélection va sur la catégorie choisie, pas sur la plus proche à l'écran.
    val selectedCategory = remember { FocusRequester() }
    var initialFocusDone by rememberSaveable { mutableStateOf(false) }
    if (initialFocus && !initialFocusDone) {
        LaunchedEffect(Unit) {
            // Les chaînes arrivent parfois quelques images plus tard : on réessaie.
            repeat(30) {
                if (listFocused) return@repeat
                runCatching { listFocus.requestFocus() }
                withFrameNanos { }
            }
            initialFocusDone = true
        }
    }
    val colors = MaterialTheme.colorScheme
    val panel = LIVE_PANEL_SHAPE
    // Aperçu en bandeau : à droite des premières catégories, il n'y a que lui (pas sélectionnable) et les onglets
    // au-dessus. → depuis les catégories va donc dans la mosaïque (sur la dernière chaîne choisie), pas aux onglets.
    // Après les touches du champ de recherche (curseur pendant la saisie).
    val railRight = if (banner != null) {
        Modifier.onKeyEvent { event ->
            if (event.key != Key.DirectionRight) return@onKeyEvent false
            // Touche toujours prise : la mosaïque pas encore prête ne laisse pas la sélection partir vers les onglets.
            if (event.type == KeyEventType.KeyDown) runCatching { listFocus.requestFocus() }
            true
        }
    } else {
        Modifier
    }
    Row(
        modifier
            .fillMaxSize()
            .then(
                if (glass) {
                    // Lueur de la couleur du thème en bas à droite, éteinte avant les bords haut et gauche (pas de cassure).
                    Modifier
                        .drawBehind {
                            drawRect(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.14f), Color.Transparent), center = Offset(size.width, size.height), radius = size.height * 0.95f))
                        }
                        .padding(start = 4.dp, end = 20.dp, top = 0.dp, bottom = 20.dp)
                } else {
                    Modifier
                },
            )
            .then(if (paneShortcut) Modifier.onPreviewKeyEvent { menuKey(it, paneFocused, focusManager, paneFocus) } else Modifier)
            .onPreviewKeyEvent { event ->
                if (!showRail || event.key != Key.DirectionLeft || event.type != KeyEventType.KeyDown || !listFocused) return@onPreviewKeyEvent false
                if (focusManager.moveFocus(FocusDirection.Left) && railFocused) runCatching { selectedCategory.requestFocus() }
                true
            },
        horizontalArrangement = Arrangement.spacedBy(if (glass) 10.dp else 0.dp),
    ) {
        if (!showRail) {
            Unit
        } else if (glass) {
            CategoryRail(
                section, window, groups, recentCount, allCount, category, query, favoritesCount, resumeCount, actions,
                Modifier.width(264.dp).clip(panel).background(colors.surfaceContainerLow.copy(alpha = 0.62f)).padding(top = 6.dp).onFocusChanged { railFocused = it.hasFocus }.then(railRight),
                dense = true,
                containerColor = Color.Transparent,
                startPadding = 6.dp,
                selectedFocus = selectedCategory,
            )
        } else {
            CategoryRail(
                section, window, groups, recentCount, allCount, category, query, favoritesCount, resumeCount, actions,
                Modifier.width(230.dp).onFocusChanged { railFocused = it.hasFocus }.then(railRight),
                dense = true,
                selectedFocus = selectedCategory,
            )
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            banner?.invoke(
                Modifier
                    .fillMaxWidth()
                    // Live Center (colonnes pleines) : le bandeau s'aligne sur la mosaïque, à distance du bord.
                    .then(if (glass) Modifier else Modifier.padding(start = 22.dp, end = LIVE_CENTER_BANNER_END - 6.dp, top = 10.dp))
                    .height(LIVE_BANNER_HEIGHT)
                    .clip(panel),
            )
            // Pas de titre au-dessus de la liste : la catégorie et son nombre sont déjà dans la colonne de gauche.
            if (action != null) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.End) {
                    action()
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
            hint?.invoke()
            // Retour depuis le volet (gauche) : sur l'élément choisi, pas sur le plus proche.
            // Nouvelle catégorie : la liste repart du haut, sans reprendre la chaîne choisie dans la précédente
            // (elle restait défilée sur elle, comme si l'ancienne catégorie était encore affichée).
            androidx.compose.runtime.key(category) {
                Box(
                    Modifier
                        .weight(1f)
                        .onFocusChanged { listFocused = it.hasFocus }
                        .focusRequester(listFocus)
                        .focusRestorer(),
                ) { body() }
            }
        }
        if (banner == null) {
            pane(
                Modifier
                    .weight(if (tv) 0.82f else 0.62f)
                    .fillMaxHeight()
                    .then(if (glass) Modifier.clip(panel) else Modifier)
                    .focusRequester(paneFocus)
                    .onFocusChanged { paneFocused = it.hasFocus },
            )
        }
    }
}

/** Bandeau de l'aperçu, assez bas pour laisser voir deux rangées de chaînes entières. */
private val LIVE_BANNER_HEIGHT = 128.dp

/** Coins des panneaux translucides (Streaming, Classique). */
private val LIVE_PANEL_SHAPE = RoundedCornerShape(22.dp)

/**
 * Bandeau du direct, à l'horizontale (mosaïque) : la vidéo à gauche ; à côté, en grand, le numéro et le
 * nom de la chaîne, le programme en cours avec ses horaires et sa progression, puis le suivant.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LiveBanner(preview: ChannelPreview?, player: Player?, now: Long, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.background(colors.surfaceContainerLow.copy(alpha = 0.62f)).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            preview?.channel?.let { ChannelLogo(it.logoUrl, it.title, Modifier.fillMaxWidth(0.4f).aspectRatio(16f / 9f), monogramSize = 18.dp) }
            if (player != null) PreviewVideo(player, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (preview == null) return@Column
            val channel = preview.channel
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                channel.channelNumber?.let { Text(it, style = MaterialTheme.typography.titleLarge, color = colors.primary, fontWeight = FontWeight.Bold) }
                Text(channel.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false).basicMarquee())
                qualityLabel(channel.quality)?.let { Badge(it, color = colors.secondary) }
            }
            val current = preview.current
            if (current == null) {
                noProgrammeText(channel.name, channel.groupTitle).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = NexTvColors.TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            } else {
                Text(current.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${shortTime(current.startMillis)} – ${shortTime(current.stopMillis)}", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    LiveProgress(current.startMillis, current.stopMillis, now, Modifier.weight(1f))
                    val left = ((current.stopMillis - now) / 60_000L).coerceAtLeast(0)
                    Text(stringResource(R.string.live_remaining, left), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            preview.next?.let { next ->
                Text(
                    stringResource(R.string.preview_next, shortTime(next.startMillis), next.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Volet du direct : vidéo, chaîne, programme en cours (progression, description), puis les suivants. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LivePane(
    preview: ChannelPreview?,
    player: Player?,
    now: Long,
    modifier: Modifier,
    /** Panneau translucide (Streaming, Classique). */
    glass: Boolean = false,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerLow.let { if (glass) it.copy(alpha = 0.62f) else it }
    ScrollingPane(preview?.channel?.id, modifier, container, shape = if (glass) LIVE_PANEL_SHAPE else RectangleShape) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            preview?.channel?.let { ChannelLogo(it.logoUrl, it.title, Modifier.fillMaxWidth(0.4f).aspectRatio(16f / 9f), monogramSize = 30.dp) }
            if (player != null) PreviewVideo(player, Modifier.fillMaxSize())
        }
        if (preview == null) return@ScrollingPane
        val channel = preview.channel
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            channel.channelNumber?.let { Text(it, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
            Text(channel.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false).basicMarquee())
            qualityLabel(channel.quality)?.let { Badge(it, color = MaterialTheme.colorScheme.secondary) }
        }
        val current = preview.current
        if (current == null) {
            noProgrammeText(channel.name, channel.groupTitle).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = NexTvColors.TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        } else {
            Text(current.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Horaires et temps restant, puis la progression sur toute la largeur (lisible même si le volet est étroit).
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${shortTime(current.startMillis)} – ${shortTime(current.stopMillis)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                val left = ((current.stopMillis - now) / 60_000L).coerceAtLeast(0)
                Text(stringResource(R.string.live_remaining, left), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LiveProgress(current.startMillis, current.stopMillis, now, Modifier.fillMaxWidth())
            // Description entière : le volet défile (haut / bas une fois dedans).
            current.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        preview.next?.let { next ->
            PaneLabel(stringResource(R.string.box_next))
            UpcomingLine(next, highlight = true)
        }
        if (preview.later.isNotEmpty()) {
            PaneLabel(stringResource(R.string.box_later))
            preview.later.take(3).forEach { UpcomingLine(it) }
        }
    }
}

/**
 * Volet de droite, que la télécommande peut faire défiler quand il dépasse : ☰, ou « droite » depuis
 * la liste, y entre (cadre de sélection), haut / bas le font défiler, ☰ ou « gauche » revient à la liste.
 * Il repart du haut à chaque nouvelle sélection ([resetKey]).
 */
@Composable
private fun ScrollingPane(
    resetKey: Any?,
    modifier: Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    /** Forme du volet : le cadre de sélection la suit (coins arrondis des panneaux, pas coupés). */
    shape: Shape = RectangleShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(resetKey) { scroll.scrollTo(0) }
    val step = with(LocalDensity.current) { PANE_SCROLL_STEP.toPx() }
    Column(
        modifier
            .background(container)
            .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event -> event.type == KeyEventType.KeyDown && scrollPane(scroll, event.key, step) { scope.launch { it() } } }
            .focusable(enabled = scroll.maxValue > 0)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .then(if (paneFadeKeepsVideo()) Modifier.bottomFade({ scroll.canScrollForward }) else Modifier)
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/**
 * Le fondu du bas du volet laisse voir la vidéo de l'aperçu qu'il contient. Il dessine le volet à part avant de le
 * poser à l'écran ; avant Android 12, la vidéo (affichée sous la fenêtre, à travers un « trou » du volet) restait alors
 * cachée : sur la Fire TV, le son de l'aperçu passait, l'image jamais. Sur ces appareils, le volet n'a pas de fondu.
 */
internal fun paneFadeKeepsVideo(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.S

/**
 * Touche ☰ (menu) de la télécommande : volet de droite de l'élément choisi, sans en changer (dans la
 * mosaïque, « droite » passe à la chaîne suivante) ; dans le volet, retour à l'élément choisi.
 */
private fun menuKey(event: KeyEvent, paneFocused: Boolean, focusManager: FocusManager, pane: FocusRequester): Boolean {
    if (event.key != Key.Menu) return false
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
        if (paneFocused) focusManager.moveFocus(FocusDirection.Left) else runCatching { pane.requestFocus() }
    }
    return true
}

/** Haut / bas dans le volet : défilement d'un pas ; en haut, « haut » laisse le focus monter (onglets). */
private fun scrollPane(scroll: ScrollState, key: Key, step: Float, launch: (suspend () -> Unit) -> Unit): Boolean = when (key) {
    Key.DirectionDown -> {
        launch { scroll.animateScrollBy(step) }
        true
    }
    Key.DirectionUp -> scroll.canScrollBackward.also { if (it) launch { scroll.animateScrollBy(-step) } }
    else -> false
}

private val PANE_SCROLL_STEP = 120.dp

@Composable
private fun PaneLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

@Composable
private fun UpcomingLine(programme: GuideProgramme, highlight: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(shortTime(programme.startMillis), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(52.dp))
        Text(
            programme.title,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Volet d'un film ou d'une série : visuel, titre, année, genres, note et résumé (TMDB). */
@Composable
internal fun SpotlightPane(spotlight: Spotlight?, modifier: Modifier) {
    ScrollingPane(spotlight?.item?.itemKey, modifier) {
        // Aucun titre choisi (sélection dans les catégories) : une phrase plutôt qu'un cadre gris vide (vu sur la box
        // le 23/11/2026).
        if (spotlight == null) {
            Text(
                stringResource(R.string.home_pane_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 24.dp),
            )
            return@ScrollingPane
        }
        val image = spotlightImage(spotlight)
        Crossfade(image, animationSpec = tween(400), label = "pane", modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large)) { url ->
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (url != null) {
                    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)))))
                }
            }
        }
        Text(spotlight.item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        MetaLine(spotlight)
        spotlight.details?.tagline?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, maxLines = 2)
        }
        // Résumé entier : le volet défile (haut / bas une fois dedans).
        spotlight.overview?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
