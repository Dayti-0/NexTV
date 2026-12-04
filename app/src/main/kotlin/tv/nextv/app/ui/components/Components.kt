package tv.nextv.app.ui.components

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import tv.nextv.app.R
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.catalog.ContentClassifier
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

// --- Disposition adaptative -------------------------------------------------------------------

/** Contexte d'affichage : TV (télécommande, vue de loin) ou écran tactile, étroit ou large. */
@Immutable
data class WindowInfo(val isTv: Boolean, val widthDp: Int) {
    /** Deux volets (groupes + grille) : TV et tablettes. */
    val isWide: Boolean get() = isTv || widthDp >= 840

    /** Marges latérales : zone de sécurité « overscan » sur TV. */
    val horizontalPadding: Dp get() = if (isTv) 48.dp else if (widthDp >= 600) 24.dp else 16.dp

    /**
     * Marge du haut des écrans. Sur TV, zone de sécurité « overscan » (27 dp) : beaucoup de
     * téléviseurs rognent les bords de l'image, et une Fire TV ne le compense pas.
     */
    val topPadding: Dp get() = if (isTv) 27.dp else 12.dp
}

@Composable
fun rememberWindowInfo(): WindowInfo {
    val configuration = LocalConfiguration.current
    val isTv = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    return remember(isTv, configuration.screenWidthDp) { WindowInfo(isTv, configuration.screenWidthDp) }
}

// --- Champs de saisie à la télécommande -------------------------------------------------------------

/**
 * Navigation à la télécommande : TV, appareil sans écran tactile, ou dernière action faite avec des
 * touches (une box qui se déclare tactile, comme un Raspberry Pi, pilotée à la télécommande). Le
 * clavier ne s'ouvre alors qu'avec OK, jamais en passant simplement sur un champ.
 */
@Composable
fun rememberKeyboardOnOkOnly(): Boolean {
    val context = LocalContext.current
    val isTv = rememberWindowInfo().isTv
    val noTouch = remember(isTv) { isTv || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) }
    return noTouch || LocalInputModeManager.current.inputMode == InputMode.Keyboard
}

/**
 * Champ de saisie à la télécommande : en naviguant, le focus s'arrête sur le champ sans l'activer
 * (il s'affiche sélectionné, le clavier reste fermé) ; OK l'active et ouvre le clavier. Au toucher,
 * le champ se comporte normalement.
 *
 * [field] reçoit le modificateur et la source d'interactions à donner au champ.
 */
@Composable
fun RemoteTextField(
    modifier: Modifier = Modifier,
    field: @Composable (fieldModifier: Modifier, interactionSource: MutableInteractionSource) -> Unit,
) {
    val remote = rememberKeyboardOnOkOnly()
    val interactionSource = remember { MutableInteractionSource() }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(false) }
    var frameFocused by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }

    // Cadre sélectionné : le champ prend l'apparence sélectionnée, sans recevoir le focus.
    LaunchedEffect(frameFocused) {
        if (!frameFocused) return@LaunchedEffect
        val focus = FocusInteraction.Focus()
        interactionSource.emit(focus)
        try {
            awaitCancellation()
        } finally {
            interactionSource.tryEmit(FocusInteraction.Unfocus(focus))
        }
    }
    LaunchedEffect(editing) {
        if (!editing) return@LaunchedEffect
        runCatching { fieldFocus.requestFocus() }
        keyboard?.show()
    }
    val focusManager = LocalFocusManager.current
    val frameFocus = remember { FocusRequester() }
    Box(
        modifier
            .focusRequester(frameFocus)
            .onFocusChanged { frameFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!frameFocused || !isOk) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) editing = true
                true
            }
            .focusable(enabled = remote),
    ) {
        field(
            Modifier
                .onFocusChanged { state ->
                    // Le champ quitté (navigation vers un autre élément) redevient inactif.
                    if (fieldFocused && !state.isFocused) editing = false
                    fieldFocused = state.isFocused
                }
                .focusRequester(fieldFocus)
                .focusProperties { canFocus = !remote || editing }
                .onPreviewKeyEvent { event ->
                    // Texte tapé, clavier fermé : haut / bas quittent le champ (le champ les gardait pour son
                    // curseur, et on ne pouvait plus descendre vers les résultats), et « Retour » rend la main au
                    // cadre au lieu de fermer l'écran.
                    if (!remote || !editing) return@onPreviewKeyEvent false
                    val direction = when (event.key) {
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionUp -> FocusDirection.Up
                        Key.Back -> null
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        if (direction != null) {
                            if (!focusManager.moveFocus(direction)) return@onPreviewKeyEvent true
                        } else {
                            editing = false
                            runCatching { frameFocus.requestFocus() }
                        }
                    }
                    true
                },
            interactionSource,
        )
    }
}

/** Options de clavier d'un champ : à la télécommande, pas d'ouverture automatique quand il reçoit le focus. */
@Composable
fun fieldKeyboardOptions(keyboardType: KeyboardType = KeyboardType.Text): KeyboardOptions =
    KeyboardOptions(keyboardType = keyboardType, showKeyboardOnFocus = !rememberKeyboardOnOkOnly())

/** À la télécommande, OK (centre de la croix ou Entrée) ouvre le clavier du champ qui a le focus. */
@Composable
fun Modifier.openKeyboardOnOk(): Modifier {
    if (!rememberKeyboardOnOkOnly()) return this
    val keyboard = LocalSoftwareKeyboardController.current
    return onPreviewKeyEvent { event ->
        val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (isOk && event.type == KeyEventType.KeyUp) keyboard?.show()
        isOk
    }
}

// --- Surfaces sensibles au focus (télécommande) ---------------------------------------------------

/**
 * Surface cliquable dont le focus est bien visible : agrandissement, contour et fond plus clair.
 * Indispensable à la navigation à la télécommande ; sans effet gênant au toucher.
 *
 * [onLongClick] répond à l'appui long au toucher comme à l'appui long sur OK de la télécommande ;
 * avec la télécommande, il est appelé au relâchement de la touche. Sinon la fenêtre qu'il ouvre
 * (fiche, confirmation) recevrait ce relâchement, et la surface, qui ne le verrait pas, ignorerait
 * le clic suivant.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    focusedColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    selected: Boolean = false,
    focusScale: Float = 1.03f,
    enabled: Boolean = true,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    if (onFocusChange != null) {
        LaunchedEffect(focused) { onFocusChange(focused) }
    }
    // OK appuyé sur cette surface (première pression) : seul son relâchement, ou ses répétitions, y agissent.
    val pressedHere = remember { BooleanArray(1) }
    LaunchedEffect(focused) { if (!focused) pressedHere[0] = false }
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    // Appui long : action dès qu'il est reconnu, OK encore tenu ; le menu qu'elle ouvre ignore la fin de l'appui.
    val longClick: (() -> Unit)? = onLongClick?.let {
        {
            if (HeldOk.held) HeldOk.armed = true
            currentOnLongClick?.invoke()
        }
    }
    val scale by animateFloatAsState(if (focused) focusScale else 1f, label = "focusScale")
    val border = when {
        focused -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        selected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        else -> null
    }
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            // Agrandissement au dessin seulement : la taille vue par les listes ne change pas, elles ne
            // le suivent donc pas en défilant (sinon la rangée tremble à chaque gauche / droite).
            .drawWithContent { if (scale == 1f) drawContent() else scale(scale) { this@drawWithContent.drawContent() } }
            // Ombre douce tout autour (et non portée vers le bas comme l'élévation), agrandie avec l'élément.
            .then(if (focused) Modifier.dropShadow(shape, FocusShadow) else Modifier)
            .clip(shape)
            .background(if (focused) focusedColor else color)
            .then(if (border != null) Modifier.border(border, shape) else Modifier)
            .onPreviewKeyEvent { event ->
                if (event.key !in OK_KEYS) return@onPreviewKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        HeldOk.held = true
                        if (event.nativeKeyEvent.repeatCount == 0) pressedHere[0] = true
                        // Suite d'un appui commencé ailleurs (appui long qui a retiré un favori, la sélection est
                        // passée à l'élément suivant) : ignorée, sinon son relâchement ouvrirait cet élément.
                        !pressedHere[0]
                    }
                    KeyEventType.KeyUp -> {
                        HeldOk.held = false
                        HeldOk.armed = false
                        val foreign = !pressedHere[0]
                        pressedHere[0] = false
                        foreign
                    }
                    else -> false
                }
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onLongClick = longClick,
                onClick = onClick,
            ),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

/** Ombre de l'élément choisi : courte, pour tenir dans la place laissée autour des listes. */
private val FocusShadow = Shadow(radius = 6.dp, color = Color.Black, alpha = 0.45f)

/**
 * Touche OK de la télécommande tenue. Un appui long agit sans attendre le relâchement ([armed]) :
 * le menu qu'il ouvre ignore la suite de cet appui (répétitions, relâchement), sans quoi elle
 * activerait son premier bouton.
 */
private object HeldOk {
    var held = false
    var armed = false
}

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * Pose la sélection sur l'élément de ce [androidx.compose.ui.focus.FocusRequester] dès qu'il existe : le contenu d'une
 * fenêtre (`Dialog`) ou d'une liste paresseuse n'est composé qu'une image plus tard, et une demande faite trop tôt
 * échoue sans erreur (Compose 1.9 : `requestFocus` rend faux au lieu de lever une exception). Essaie à chaque image,
 * [frames] au plus. @return vrai si la sélection a été posée.
 */
suspend fun androidx.compose.ui.focus.FocusRequester.requestFocusWhenReady(frames: Int = FOCUS_READY_FRAMES): Boolean {
    repeat(frames) { frame ->
        if (frame > 0) androidx.compose.runtime.withFrameNanos { }
        if (runCatching { requestFocus() }.getOrDefault(false)) return true
    }
    return false
}

/** Images attendues au plus pour qu'un élément à sélectionner apparaisse (~200 ms). */
private const val FOCUS_READY_FRAMES = 12

/**
 * Sélection de départ d'un écran dont le contenu peut arriver tard (liste lue dans la base : démarrage d'une petite
 * Fire TV, appli rouverte par Android après l'avoir fermée en arrière-plan) : [request] est refaite à chaque image tant
 * que [placed] est faux, [INITIAL_FOCUS_MILLIS] au plus, et plus du tout après une touche (l'utilisateur est allé
 * ailleurs). Avant, au bout de 30 images (~0,5 s), une liste plus lente restait sans sélection : le premier appui la
 * donnait au premier élément en haut à gauche (en Streaming, le menu, qui s'ouvrait).
 */
suspend fun holdInitialFocus(placed: () -> Boolean, request: () -> Unit) {
    val keys = tv.nextv.app.StillWatching.inputCount
    var start = -1L
    while (!placed() && tv.nextv.app.StillWatching.inputCount == keys) {
        request()
        val now = androidx.compose.runtime.withFrameNanos { it }
        if (start < 0) start = now
        if (now - start >= INITIAL_FOCUS_MILLIS * 1_000_000L) return
    }
}

/** Temps laissé au contenu pour arriver et prendre la sélection de départ. */
private const val INITIAL_FOCUS_MILLIS = 8_000L

/**
 * « Déjà fait » d'un écran (sélection de départ…) : gardé avec son état (retour du lecteur : pas refait), mais pas repris
 * quand Android rouvre l'appli qu'il avait fermée en arrière-plan. L'écran revient alors avec son état enregistré mais
 * sans sélection : il faut la reposer, sinon le premier appui la donnait au premier élément en haut à gauche.
 */
@Composable
fun rememberDoneThisRun(vararg inputs: Any?): androidx.compose.runtime.MutableState<Boolean> {
    val run = androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current
        ?.let { androidx.lifecycle.viewmodel.compose.viewModel<ScreenRun>(it).id } ?: 1L
    val saved = androidx.compose.runtime.saveable.rememberSaveable(*inputs) { androidx.compose.runtime.mutableLongStateOf(0L) }
    return remember(saved, run) { DoneThisRun(saved, run) }
}

/** Ouverture d'un écran (une par entrée de la navigation) : perdue quand Android ferme l'appli, pas au retour du lecteur. */
class ScreenRun : androidx.lifecycle.ViewModel() {
    val id: Long = kotlin.random.Random.nextLong().takeIf { it != 0L } ?: 1L
}

private class DoneThisRun(
    private val saved: androidx.compose.runtime.MutableLongState,
    private val run: Long,
) : androidx.compose.runtime.MutableState<Boolean> {
    override var value: Boolean
        get() = saved.longValue == run
        set(done) {
            saved.longValue = if (done) run else 0L
        }

    override fun component1(): Boolean = value

    override fun component2(): (Boolean) -> Unit = { value = it }
}

/**
 * À placer sur le contenu d'une boîte de dialogue ou d'un menu : la touche OK n'y agit qu'après un
 * nouvel appui. La suite de l'appui long qui l'a ouvert (répétitions, relâchement) est ignorée, quel
 * que soit l'ordre dans lequel le système la distribue : il faut relâcher OK, puis appuyer de nouveau.
 */
fun Modifier.ignoreHeldOk(): Modifier = composed {
    // Appui commencé dans ce menu (première pression, sans répétition) : le relâchement qui suit agit.
    val pressedHere = remember { BooleanArray(1) }
    onPreviewKeyEvent { event ->
        if (event.key !in OK_KEYS) return@onPreviewKeyEvent false
        val native = event.nativeKeyEvent
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (native.repeatCount == 0) {
                    pressedHere[0] = true
                    HeldOk.armed = false
                }
                !pressedHere[0]
            }
            KeyEventType.KeyUp -> {
                val ignore = !pressedHere[0]
                pressedHere[0] = false
                if (ignore) {
                    HeldOk.armed = false
                    HeldOk.held = false
                }
                ignore
            }
            else -> false
        }
    }
}

/** Bouton icône rond, utilisable au toucher comme à la télécommande. */
@Composable
fun IconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = Color.Transparent,
        enabled = enabled,
        focusScale = 1.1f,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.padding(10.dp).size(22.dp),
        )
    }
}

enum class PillStyle { Primary, Secondary, Ghost }

/** Bouton « pilule » avec icône et libellé. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.Secondary,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when (style) {
        PillStyle.Primary -> colors.primary to colors.onPrimary
        PillStyle.Secondary -> colors.surfaceContainerHigh to colors.onSurface
        PillStyle.Ghost -> Color.Transparent to colors.onSurface
    }
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = background,
        focusedColor = if (style == PillStyle.Primary) colors.primary else colors.surfaceContainerHighest,
        contentColor = foreground,
        enabled = enabled,
        focusScale = 1.06f,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

// --- Éléments d'information ----------------------------------------------------------------------

/** Logo de chaîne, avec monogramme coloré tant que l'image n'est pas chargée (ou en l'absence de logo). */
@Composable
fun ChannelLogo(
    url: String?,
    name: String,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    monogramSize: Dp = 18.dp,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    val (start, end) = NexTvColors.swatchFor(name)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (loaded) {
                    Brush.linearGradient(listOf(Color(0xFF2A3546), Color(0xFF1C2532)))
                } else {
                    Brush.linearGradient(listOf(start.copy(alpha = 0.85f), end.copy(alpha = 0.85f)))
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            val letters = remember(name) { monogram(name) }
            Text(
                letters,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                // Sigles de 3 ou 4 caractères (« BFM », « TV78 ») un peu plus petits pour tenir dans la pastille.
                fontSize = (monogramSize.value * if (letters.length <= 2) 1f else if (letters.length == 3) 0.85f else 0.7f).sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        }
    }
}

/**
 * Pastille d'une chaîne sans logo, d'après son nom sans préfixe de pays ni mention de qualité
 * (« FR| BFM NICE FHD » → « BFM ») : sigle court gardé tel quel (« TF1 », « M6 », « TV78 »),
 * sinon initiales (« Télé Nantes » → « TN », « France 2 » → « F2 »).
 */
fun monogram(name: String): String {
    val words = ContentClassifier.cleanTitle(name).split(MONOGRAM_SEPARATORS).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    val first = words[0]
    val second = words.getOrNull(1)
    val letters = when {
        first.length <= 3 -> first + second?.takeIf { it.all(Char::isDigit) && first.length + it.length <= 4 }.orEmpty()
        second == null -> if (first.length <= 4) first else first.take(2)
        second.all(Char::isDigit) -> first.take(1) + second.take(2)
        else -> "${first.first()}${second.first()}"
    }
    return letters.uppercase()
}

private val MONOGRAM_SEPARATORS = Regex("[\\s\\-_.|:]+")

/** Pastille d'état : point coloré + libellé. */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/** Petit badge texte (numéro de chaîne, « Limité »…). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            // Palette claire : fond teinté de la couleur du texte (le gris foncé la rendrait illisible).
            .background(if (NexTvColors.isLight) color.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = if (NexTvColors.isLight) NexTvColors.readable(color) else color,
        maxLines = 1,
    )
}

/** Progression du programme en cours. */
@Composable
fun LiveProgress(startMillis: Long, stopMillis: Long, now: Long, modifier: Modifier = Modifier) {
    val fraction = if (stopMillis > startMillis) ((now - startMillis).toFloat() / (stopMillis - startMillis)).coerceIn(0f, 1f) else 0f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(NexTvColors.Live),
        )
    }
}

/**
 * Logo NixTV, dans ses proportions d'origine : lettres blanches sur une palette sombre, graphite sur
 * une palette claire (le « TV » garde son dégradé). [compact] : hauteur de barre d'onglets.
 * [showName] faux : écran étroit, logo réduit.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, compact: Boolean = false, showName: Boolean = true) {
    NixTvLogo(modifier, height = when {
        !showName -> 18.dp
        compact -> 24.dp
        else -> 32.dp
    })
}

/** Logo NixTV à la hauteur [height] (largeur selon ses proportions). */
@Composable
fun NixTvLogo(modifier: Modifier = Modifier, height: Dp = 32.dp) {
    Image(
        painter = painterResource(if (NexTvColors.isLight) R.drawable.logo_nixtv_dark else R.drawable.logo_nixtv),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Fit,
        modifier = modifier.height(height).aspectRatio(LOGO_RATIO),
    )
}

/** Largeur / hauteur du logo (image recadrée). */
private const val LOGO_RATIO = 1078f / 228f

/**
 * En-tête d'écran : navigation, titre (et sous-titre), actions alignées à droite.
 * Remplace la barre d'application pour un rendu identique sur téléphone et TV.
 */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigation: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        navigation?.invoke()
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            if (title.isNotEmpty()) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** État vide ou d'erreur, centré. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(NexTvColors.Primary.copy(alpha = 0.25f), NexTvColors.Accent.copy(alpha = 0.25f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 440.dp),
        )
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

/** Marges de contenu standard d'un écran. */
fun WindowInfo.contentPadding(top: Dp = 8.dp, bottom: Dp = 24.dp) =
    PaddingValues(start = horizontalPadding, end = horizontalPadding, top = top, bottom = bottom)

/**
 * Le focus est sur les onglets du haut de l'accueil (on y passe d'une section à l'autre) : une
 * section qui s'ouvre ne doit pas leur prendre le focus.
 */
val LocalTabsFocused = compositionLocalOf<() -> Boolean> { { false } }

/**
 * Marge de gauche d'une section affichée à côté du menu de gauche de Streaming (le menu fait déjà la
 * séparation avec le bord de l'écran) ; `null` : marge habituelle ([WindowInfo.horizontalPadding]).
 */
val LocalSideMenuStart = compositionLocalOf<Dp?> { null }

/** Marge de gauche du contenu : réduite à côté du menu de gauche de Streaming. */
val WindowInfo.startPadding: Dp
    @Composable get() = LocalSideMenuStart.current ?: horizontalPadding

/** Hauteur du fondu en bas des listes. */
val BottomFadeLength: Dp = 56.dp

/** Hauteur du fondu en haut des listes, quand on peut remonter. */
val TopFadeLength: Dp = 48.dp

/**
 * Fondu en bas d'une zone qui défile, tant qu'il reste du contenu plus bas : le contenu s'estompe
 * vers la transparence (quel que soit le fond : image, dégradé) et le fondu disparaît en fin de liste.
 * [maxPx] : hauteur à ne pas dépasser (place libre sous l'élément choisi, qui ne s'estompe jamais).
 * [top] : intensité du même fondu en haut (0 : aucun, 1 : entier), quand on peut remonter.
 */
fun Modifier.bottomFade(
    canScrollDown: () -> Boolean,
    length: Dp = BottomFadeLength,
    maxPx: (() -> Float)? = null,
    top: () -> Float = { 0f },
    topLength: Dp = TopFadeLength,
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val topStrength = top().coerceIn(0f, 1f)
        val topFade = topLength.toPx().coerceAtMost(size.height / 2)
        if (topStrength > 0f && topFade > 0f) {
            drawRect(
                brush = Brush.verticalGradient(0f to Color.Black.copy(alpha = 1f - topStrength), 1f to Color.Black, startY = 0f, endY = topFade),
                size = Size(size.width, topFade),
                blendMode = BlendMode.DstIn,
            )
        }
        if (!canScrollDown()) return@drawWithContent
        val fade = minOf(length.toPx(), maxPx?.invoke() ?: Float.MAX_VALUE).coerceAtMost(size.height)
        if (fade <= 0f) return@drawWithContent
        val bottom = size.height - fade
        drawRect(
            brush = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = bottom, endY = size.height),
            topLeft = Offset(0f, bottom),
            size = Size(size.width, fade),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * Liste parcourue à la télécommande avec le fondu du bas, et celui du haut si [canScrollUp] est donné :
 * [content] reçoit le modificateur des fondus, et l'élément choisi ne s'arrête jamais dedans (la liste
 * défile un peu plus). [ends] : zone qui défile dont les deux bouts ne se choisissent pas (titre d'une
 * carte en haut, mentions en bas) ; un élément qui tient à l'écran tout en haut ou tout en bas y amène
 * la liste jusqu'au bout.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FadingBottom(
    canScrollDown: () -> Boolean,
    canScrollUp: (() -> Boolean)? = null,
    ends: ScrollState? = null,
    content: @Composable (fade: Modifier) -> Unit,
) {
    val parent = LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    val bottom = with(density) { BottomFadeLength.toPx() }
    val top = if (canScrollUp != null) with(density) { TopFadeLength.toPx() } else 0f
    // Le fondu du haut apparaît et disparaît en douceur.
    val topStrength = animateFloatAsState(if (canScrollUp?.invoke() == true) 1f else 0f, tween(EDGE_FADE_MILLIS), label = "top-fade")
    val spec = remember(parent, top, bottom, ends) { FadeMarginsBringIntoViewSpec(parent, top, bottom, ends) }
    val fade = remember(canScrollDown, topStrength) { Modifier.bottomFade(canScrollDown, top = { topStrength.value }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        content(fade)
    }
}

/**
 * Élément amené à l'écran entre les fondus du haut ([top]) et du bas ([bottom]) ; en remontant, comme
 * d'habitude (télé : vers le tiers de l'écran). Avec [ends], jusqu'au bout de la liste quand l'élément y
 * tient entier.
 */
@OptIn(ExperimentalFoundationApi::class)
private class FadeMarginsBringIntoViewSpec(
    private val parent: BringIntoViewSpec,
    private val top: Float,
    private val bottom: Float,
    private val ends: ScrollState?,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = containerSize - bottom
        val distance = when {
            size > end - top -> parent.calculateScrollDistance(offset, size, containerSize)
            offset < top -> minOf(parent.calculateScrollDistance(offset, size, containerSize), offset - top)
            offset + size > end -> offset + size - end
            else -> 0f
        }
        val scroll = ends ?: return distance
        // Une autre zone qui défile (rangée dans la liste) : rien de plus.
        if (scroll.viewportSize.toFloat() != containerSize || scroll.maxValue == Int.MAX_VALUE) return distance
        val position = scroll.value.toFloat()
        val max = scroll.maxValue.toFloat()
        // Place de l'élément dans tout le contenu.
        val leading = position + offset
        return when {
            leading + size <= end -> -position
            leading - max >= top -> max - position
            else -> distance
        }
    }
}

/** Largeur des fondus sur les côtés des rangées qui défilent. */
val EdgeFadeLength: Dp = 120.dp

/**
 * Rangée qui défile de gauche à droite avec un fondu sur ses bords, du côté où il reste des éléments
 * à voir : [content] reçoit le modificateur du fondu (après celui qui fait déborder la rangée jusqu'aux
 * bords de l'écran). Le fondu apparaît et disparaît en douceur ; l'élément choisi ne s'arrête jamais
 * dedans.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FadingRow(state: ScrollableState, content: @Composable (fade: Modifier) -> Unit) {
    val start by animateFloatAsState(if (state.canScrollBackward) 1f else 0f, tween(EDGE_FADE_MILLIS), label = "row-fade-start")
    val end by animateFloatAsState(if (state.canScrollForward) 1f else 0f, tween(EDGE_FADE_MILLIS), label = "row-fade-end")
    val parent = LocalBringIntoViewSpec.current
    val margin = with(LocalDensity.current) { EdgeFadeLength.toPx() }
    val spec = remember(parent, margin) { EdgeMarginBringIntoViewSpec(parent, margin) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        content(Modifier.edgeFade(start = { start }, end = { end }))
    }
}

/**
 * Fondus sur les bords d'une rangée : le contenu s'estompe vers la transparence (quel que soit le
 * fond), avec une courbe douce. [start] et [end] : intensité de chaque fondu (0 : aucun, 1 : entier).
 */
fun Modifier.edgeFade(start: () -> Float, end: () -> Float, length: Dp = EdgeFadeLength): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = length.toPx().coerceAtMost(size.width / 2)
        if (fade <= 0f) return@drawWithContent
        val rtl = layoutDirection == LayoutDirection.Rtl
        val left = (if (rtl) end() else start()).coerceIn(0f, 1f)
        val right = (if (rtl) start() else end()).coerceIn(0f, 1f)
        // Opacité du contenu de l'intérieur (1) vers le bord : estompé surtout tout près du bord.
        fun stops(strength: Float) = arrayOf(
            0f to Color.Black,
            0.45f to Color.Black.copy(alpha = 1f - 0.3f * strength),
            0.8f to Color.Black.copy(alpha = 1f - 0.75f * strength),
            1f to Color.Black.copy(alpha = 1f - strength),
        )
        if (left > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(*stops(left), startX = fade, endX = 0f),
                size = Size(fade, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
        if (right > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(*stops(right), startX = size.width - fade, endX = size.width),
                topLeft = Offset(size.width - fade, 0f),
                size = Size(fade, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** Élément amené à l'écran hors des fondus des bords ([margin]) ; sinon comme d'habitude. */
@OptIn(ExperimentalFoundationApi::class)
private class EdgeMarginBringIntoViewSpec(private val parent: BringIntoViewSpec, private val margin: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val distance = parent.calculateScrollDistance(offset, size, containerSize)
        if (size > containerSize - 2 * margin) return distance
        // Place de l'élément une fois la rangée défilée.
        val leading = offset - distance
        val trailing = leading + size
        return when {
            leading < margin -> distance - (margin - leading)
            trailing > containerSize - margin -> distance + (trailing - (containerSize - margin))
            else -> distance
        }
    }
}

private const val EDGE_FADE_MILLIS = 250

/** Heure actuelle (« 20:47 »), mise à jour à chaque changement de minute. */
@Composable
fun CurrentTime(modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(MINUTE_MILLIS - value % MINUTE_MILLIS)
        }
    }
    Text(
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(now)),
        style = style,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        modifier = modifier,
    )
}

private const val MINUTE_MILLIS = 60_000L
