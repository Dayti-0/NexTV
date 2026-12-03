package tv.nextv.app.ui.home

import tv.nextv.app.ui.common.isRadio
import tv.nextv.app.ui.common.noProgrammeText
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import tv.nextv.app.R
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.ui.components.Badge
import tv.nextv.app.ui.components.ChannelLogo
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.LiveProgress
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.model.StreamSupport

/** Contour signalant l'élément en cours de déplacement (réorganisation des favoris). */
private fun Modifier.movingOutline(moving: Boolean) =
    if (moving) border(3.dp, NexTvColors.Warning, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) else this

@Composable
fun FavoriteStar(modifier: Modifier = Modifier) {
    Box(
        modifier.size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Star, contentDescription = null, tint = NexTvColors.Warning, modifier = Modifier.fillMaxSize(0.68f))
    }
}

/** Libellé de qualité (« FHD », « 4K »…). */
fun qualityLabel(quality: String?): String? = StreamQuality.entries.firstOrNull { it.name == quality }?.label

/** Taille d'une vignette de chaîne, selon sa largeur (nombre de chaînes par ligne). */
enum class CardSize {
    /** Logo, numéro, qualité, programme en cours et progression. */
    LARGE,

    /** Logo réduit, mêmes informations. */
    MEDIUM,

    /** Logo, nom et programme en cours, avec la progression. */
    SMALL,
    ;

    companion object {
        fun of(width: Dp): CardSize = when {
            width >= 150.dp -> LARGE
            width >= 100.dp -> MEDIUM
            else -> SMALL
        }
    }
}

@Composable
fun ChannelCard(
    channel: ChannelListRow,
    now: Long,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    moving: Boolean = false,
    size: CardSize = CardSize.LARGE,
) {
    val small = size == CardSize.SMALL
    // Vignette sélectionnée : nom et programme défilent s'ils ne tiennent pas en entier.
    var focused by remember { mutableStateOf(false) }
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.movingOutline(moving).onFocusChanged { focused = it.hasFocus },
        shape = MaterialTheme.shapes.medium,
        focusScale = if (small) 1.1f else 1.06f,
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    // Moyenne : moins haute que 16:9, mais assez pour le favori et le badge empilés.
                    .aspectRatio(if (size == CardSize.MEDIUM) 2f else 16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                when (size) {
                    CardSize.LARGE -> {
                        ChannelLogo(channel.logoUrl, channel.title, Modifier.size(64.dp), monogramSize = 22.dp)
                        Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            channel.channelNumber?.let { Badge(it) }
                            qualityLabel(channel.quality)?.let { Badge(it, color = NexTvColors.Primary) }
                        }
                        Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SupportBadge(channel.streamSupport)
                            if (isFavorite) FavoriteStar()
                        }
                    }
                    // Logo à gauche, favori et qualité (ou lecture limitée) à droite : rien ne se chevauche.
                    CardSize.MEDIUM -> Row(
                        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelLogo(channel.logoUrl, channel.title, Modifier.size(34.dp), monogramSize = 13.dp)
                        Spacer(Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isFavorite) FavoriteStar(Modifier.size(18.dp))
                            if (channel.streamSupport != StreamSupport.SUPPORTED.name) {
                                SupportBadge(channel.streamSupport)
                            } else {
                                qualityLabel(channel.quality)?.let { Badge(it, color = NexTvColors.Primary) }
                            }
                        }
                    }
                    CardSize.SMALL -> {
                        ChannelLogo(channel.logoUrl, channel.title, Modifier.fillMaxHeight(0.6f).aspectRatio(1f), monogramSize = 10.dp)
                        if (isFavorite) FavoriteStar(Modifier.align(Alignment.TopEnd).padding(3.dp).size(14.dp))
                    }
                }
            }
            Column(
                Modifier.padding(horizontal = if (size == CardSize.LARGE) 10.dp else 6.dp, vertical = if (small) 5.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    // Numéro devant le nom quand il n'a pas sa place sur le logo.
                    if (size == CardSize.MEDIUM) {
                        channel.channelNumber?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                    }
                    // Nom sur deux lignes (hauteur fixe : vignettes alignées) ; sélectionné, sur une ligne qui défile.
                    val nameStyle = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleSmall
                    if (focused) {
                        val twoLines = with(LocalDensity.current) { (nameStyle.lineHeight * 2).toDp() }
                        ScrollingText(channel.title, nameStyle, Modifier.alignByBaseline().heightIn(min = twoLines))
                    } else {
                        Text(
                            channel.title,
                            style = nameStyle,
                            maxLines = 2,
                            minLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
                // Programme en cours, quelle que soit la taille de la vignette.
                ScrollingText(
                    channel.nowTitle ?: noProgrammeText(channel.name, channel.groupTitle),
                    if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    color = if (channel.nowTitle != null) MaterialTheme.colorScheme.onSurfaceVariant else NexTvColors.TextMuted,
                    scrolling = focused,
                )
                val start = channel.nowStart
                val stop = channel.nowStop
                if (start != null && stop != null) {
                    Spacer(Modifier.height(if (small) 1.dp else 4.dp))
                    LiveProgress(start, stop, now)
                } else {
                    Spacer(Modifier.height(if (small) 4.dp else 7.dp))
                }
            }
        }
    }
}

@Composable
fun ChannelListItem(
    channel: ChannelListRow,
    now: Long,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    moving: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().movingOutline(moving).onFocusChanged { focused = it.hasFocus },
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusScale = 1.01f,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ChannelLogo(channel.logoUrl, channel.title, Modifier.size(width = 72.dp, height = 48.dp), monogramSize = 16.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScrollingText(
                        listOfNotNull(channel.channelNumber, channel.title).joinToString("  "),
                        MaterialTheme.typography.titleSmall,
                        Modifier.weight(1f, fill = false),
                        scrolling = focused,
                    )
                    qualityLabel(channel.quality)?.let { Badge(it, color = NexTvColors.Primary) }
                    if (isFavorite) Icon(Icons.Filled.Star, contentDescription = null, tint = NexTvColors.Warning, modifier = Modifier.size(16.dp))
                }
                // Programme en cours ; pour une radio, le morceau qu'elle passe (ou son genre).
                val radioSong = if (channel.nowTitle == null && isRadio(channel.name, channel.groupTitle)) {
                    noProgrammeText(channel.name, channel.groupTitle).takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                channel.nowTitle?.let {
                    ScrollingText(it, MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, scrolling = focused)
                } ?: radioSong?.let { ScrollingText(it, MaterialTheme.typography.bodySmall, color = NexTvColors.TextMuted, scrolling = focused) }
                val start = channel.nowStart
                val stop = channel.nowStop
                if (start != null && stop != null) LiveProgress(start, stop, now, Modifier.padding(top = 4.dp))
            }
            SupportBadge(channel.streamSupport)
        }
    }
}

/**
 * Texte sur une ligne : coupé par « … » au repos, il défile en entier quand [scrolling] (vignette
 * sélectionnée) s'il ne tient pas dans la place disponible.
 */
@Composable
fun ScrollingText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    scrolling: Boolean = true,
) {
    Text(
        text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = if (scrolling) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = if (scrolling) {
            modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = MARQUEE_DELAY_MILLIS, repeatDelayMillis = MARQUEE_DELAY_MILLIS)
        } else {
            modifier
        },
    )
}

private const val MARQUEE_DELAY_MILLIS = 800

/** Plus petite police de la ligne sous le titre d'une affiche (« S01E08 · reste 37 min » sur une affiche étroite). */
private val SUBTITLE_MIN_FONT_SIZE = 9.sp

@Composable
fun SupportBadge(streamSupport: String, modifier: Modifier = Modifier) {
    when (StreamSupport.entries.firstOrNull { it.name == streamSupport } ?: StreamSupport.SUPPORTED) {
        StreamSupport.SUPPORTED -> Unit
        StreamSupport.LIMITED -> Badge(stringResource(R.string.stream_limited), modifier, color = NexTvColors.Warning)
        StreamSupport.UNSUPPORTED -> Badge(stringResource(R.string.stream_unsupported_short), modifier, color = NexTvColors.Error)
    }
}

/** Affiche de film ou de série (2:3), avec un visuel de remplacement tant que l'image n'est pas chargée. */
@Composable
fun PosterCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    moving: Boolean = false,
    /** Part déjà regardée (reprise de lecture), barre en bas de l'affiche. */
    progress: Float? = null,
    /** Affiche étroite (nombreuses par ligne) : titre sur trois lignes, sans sous-titre. */
    compact: Boolean = false,
    /** Déjà vu jusqu'au bout : badge en haut à gauche. */
    watched: Boolean = false,
    /** Qualité annoncée par la playlist ([StreamQuality]), en haut à gauche. */
    quality: String? = null,
) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.movingOutline(moving),
        shape = MaterialTheme.shapes.medium,
        focusScale = 1.07f,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                PosterImage(title, imageUrl, Modifier.fillMaxSize(), compact)
                val inset = if (compact) 4.dp else 8.dp
                if (isFavorite) FavoriteStar(Modifier.align(Alignment.TopEnd).padding(inset).then(if (compact) Modifier.size(16.dp) else Modifier))
                PosterBadges(quality, watched, Modifier.align(Alignment.TopStart).padding(inset), compact)
                progress?.let { LiveProgress(0, 1_000, (it * 1_000).toLong(), Modifier.align(Alignment.BottomCenter).padding(inset)) }
            }
            if (compact) {
                // Affiche étroite : titre sur trois lignes (une seule coupait presque tous les titres), sans
                // espacement entre les lettres ; trois lignes réservées pour que les affiches restent alignées.
                // Police réduite si un mot ne tient pas sur la largeur (« Les Faussaire / s »).
                val style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 0.sp,
                    lineHeight = 15.sp,
                    color = androidx.compose.material3.LocalContentColor.current,
                )
                WholeWordsText(
                    title,
                    style = style,
                    maxLines = 3,
                    minFontSize = 9.sp,
                    modifier = Modifier
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .height(with(LocalDensity.current) { (15.sp * 3).toDp() }),
                )
            } else {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    subtitle?.let {
                        // Deux lignes au plus, police réduite si un groupe insécable (« reste 37 min ») ne tient pas sur la
                        // largeur : sur une ligne, « S01E08 · reste 37 min » s'arrêtait net à « S01E08 · ».
                        val style = MaterialTheme.typography.bodySmall
                        BasicText(
                            it,
                            style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(minFontSize = SUBTITLE_MIN_FONT_SIZE, maxFontSize = style.fontSize, stepSize = 0.5.sp),
                        )
                    }
                }
            }
        }
    }
}

/** Image d'affiche, ou dégradé avec le titre si aucune image n'est disponible. */
@Composable
fun PosterImage(title: String, imageUrl: String?, modifier: Modifier = Modifier, compact: Boolean = false) {
    var loaded by remember(imageUrl) { mutableStateOf(false) }
    val (start, end) = NexTvColors.swatchFor(title)
    Box(modifier.background(Brush.linearGradient(listOf(start.copy(alpha = 0.75f), end.copy(alpha = 0.55f), Color(0xFF111827)))), contentAlignment = Alignment.Center) {
        if (!loaded) {
            val style = (if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium)
                .copy(fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, letterSpacing = 0.sp)
            WholeWordsText(
                title,
                style = style,
                maxLines = 4,
                minFontSize = if (compact) 8.sp else 11.sp,
                centerVertically = true,
                modifier = Modifier.fillMaxSize().padding(if (compact) 5.dp else 12.dp),
            )
        }
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Texte sur [maxLines] lignes dont aucun mot n'est coupé en deux au passage à la ligne (« Opérati / on ») : la police
 * rétrécit, jusqu'à [minFontSize], tant que le mot le plus long ne tient pas sur la largeur. Le texte est dessiné
 * directement, sans sous-composition (grilles d'affiches fluides sur les petites Fire TV) ; il reste lu par les
 * tests et l'accessibilité. La taille vient de [modifier] (largeur et hauteur fixées par le parent).
 */
@Composable
internal fun WholeWordsText(
    text: String,
    style: TextStyle,
    maxLines: Int,
    minFontSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    centerVertically: Boolean = false,
) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 16)
    Spacer(
        modifier
            .semantics { this.text = androidx.compose.ui.text.AnnotatedString(text) }
            .drawWithCache {
                val width = size.width.toInt()
                val layout = if (width > 0) fitWholeWords(measurer, text, style, width, maxLines, minFontSize) else null
                onDrawBehind {
                    if (layout == null) return@onDrawBehind
                    val top = if (centerVertically) ((size.height - layout.size.height) / 2f).coerceAtLeast(0f) else 0f
                    drawText(layout, topLeft = androidx.compose.ui.geometry.Offset(0f, top))
                }
            },
    )
}

/**
 * Mise en page de [text] sur [width] points : la plus grande police (de celle de [style] à [minFontSize], par pas
 * de 1 sp) où le mot le plus long tient sur une ligne, l'interligne réduit d'autant.
 */
internal fun fitWholeWords(
    measurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    style: TextStyle,
    width: Int,
    maxLines: Int,
    minFontSize: androidx.compose.ui.unit.TextUnit,
): androidx.compose.ui.text.TextLayoutResult {
    val base = if (style.fontSize.isSp) style.fontSize.value else 14f
    val min = if (minFontSize.isSp) minFontSize.value.coerceAtMost(base) else base
    fun styleAt(size: Float) = style.copy(
        fontSize = size.sp,
        lineHeight = if (style.lineHeight.isSp) (style.lineHeight.value * size / base).sp else style.lineHeight,
    )
    val words = text.split(' ', '\n').filter { it.isNotBlank() }
    var size = base
    while (size > min) {
        val current = styleAt(size)
        val widest = words.maxOfOrNull { measurer.measure(it, current, softWrap = false, maxLines = 1).size.width } ?: 0
        if (widest <= width) break
        size = (size - 1f).coerceAtLeast(min)
    }
    return measurer.measure(
        text,
        styleAt(size),
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
        constraints = androidx.compose.ui.unit.Constraints.fixedWidth(width),
    )
}

/** Films et épisodes déjà vus (clés), pour le badge « Déjà vu » des affiches de l'accueil. */
internal val LocalWatchedKeys = androidx.compose.runtime.staticCompositionLocalOf<Set<String>> { emptySet() }

/**
 * Affiches TMDB des films et séries (celles des fiches) à la place des images de la playlist, souvent des
 * images en largeur recadrées ou floues. [posters] : par clé de titre ; [missing] : titres sans affiche TMDB
 * (image de la playlist tout de suite) ; [request] : affiche à chercher pour un titre qui s'affiche.
 */
@androidx.compose.runtime.Immutable
internal data class PosterArt(
    val posters: Map<String, String>,
    val missing: Set<String>,
    val request: (PosterItem) -> Unit,
    /** Film affiché sans badge de qualité : la demander au serveur. */
    val requestQuality: (PosterItem) -> Unit = {},
)

internal val LocalPosterArt = androidx.compose.runtime.compositionLocalOf<PosterArt?> { null }

/**
 * Qualité annoncée par la playlist (« 4K », « FHD »…) sur une affiche ou une fiche ; rien si elle ne l'indique pas.
 * Sur une affiche, une petite étiquette qui laisse voir l'image ; [large] : sur la fiche, à côté de l'année.
 */
@Composable
internal fun QualityBadge(quality: String?, modifier: Modifier = Modifier, compact: Boolean = false, large: Boolean = false) {
    val label = qualityLabel(quality) ?: return
    Text(
        label,
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(if (large) 6.dp else 4.dp))
            .background(Color.Black.copy(alpha = if (large) 0.72f else 0.6f))
            .padding(horizontal = if (large) 8.dp else if (compact) 3.dp else 4.dp, vertical = if (large) 3.dp else 1.dp),
        style = if (large) {
            MaterialTheme.typography.labelLarge
        } else {
            MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 8.sp else 9.sp, lineHeight = 11.sp, letterSpacing = 0.sp)
        },
        fontWeight = FontWeight.Bold,
        color = Color.White,
        maxLines = 1,
    )
}

/** Badges du coin haut gauche d'une affiche : la qualité, puis « Déjà vu » dessous. */
@Composable
internal fun PosterBadges(quality: String?, watched: Boolean, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (!watched && qualityLabel(quality) == null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        QualityBadge(quality, compact = compact)
        if (watched) WatchedBadge(compact = compact)
    }
}

/** Badge « Déjà vu » : coche et libellé sur fond sombre, en haut à gauche d'une affiche ou d'une vignette. */
@Composable
internal fun WatchedBadge(modifier: Modifier = Modifier, compact: Boolean = false) {
    Row(
        modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(if (compact) 11.dp else 13.dp))
        if (!compact) {
            Text(androidx.compose.ui.res.stringResource(tv.nextv.app.R.string.watched_badge), style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
        }
    }
}
