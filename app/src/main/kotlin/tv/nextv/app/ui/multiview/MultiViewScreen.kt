package tv.nextv.app.ui.multiview

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import tv.nextv.app.R
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.theme.NexTvIcons

/**
 * Multi-écran : plusieurs directs en même temps. Flèches : écran sélectionné (on entend son son) ; OK : cet écran en
 * plein écran ; Retour : écran scindé, puis lecteur normal sur la chaîne sélectionnée ; Menu : changer la chaîne de
 * l'écran, le retirer, en ajouter un.
 */
@Composable
fun MultiViewScreen(onExit: (Long?) -> Unit) {
    val viewModel = appViewModel { container, handle -> MultiViewViewModel(container, handle) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val players by viewModel.players.collectAsStateWithLifecycle()
    // Appli en arrière-plan : connexions rendues ; au retour, chaque écran reprend le direct.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.pause()
                Lifecycle.Event.ON_START -> viewModel.resume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    MultiViewContent(
        state = state,
        players = players,
        onFocus = viewModel::focus,
        onEnlarge = viewModel::enlarge,
        onShrink = viewModel::shrink,
        onRetry = viewModel::retry,
        onRemove = viewModel::remove,
        onOpenPicker = viewModel::openPicker,
        onPickCategory = viewModel::chooseCategory,
        onPick = viewModel::pick,
        onClosePicker = viewModel::closePicker,
        onExit = { onExit(viewModel.selectedRow()) },
    )
}

/** Écran sans modèle (captures, essais). */
@Composable
fun MultiViewContent(
    state: MultiViewUi,
    players: List<Player?>,
    onFocus: (Int) -> Unit = {},
    onEnlarge: (Int) -> Unit = {},
    onShrink: () -> Unit = {},
    onRetry: (Int) -> Unit = {},
    onRemove: (Int) -> Unit = {},
    onOpenPicker: (Int?) -> Unit = {},
    onPickCategory: (PickerCategory) -> Unit = {},
    onPick: (Long) -> Unit = {},
    onClosePicker: () -> Unit = {},
    onExit: () -> Unit = {},
    // Faux dans les captures : rond de chargement figé et aide toujours affichée (sinon le test ne finit pas).
    animate: Boolean = true,
) {
    val rootFocus = remember { FocusRequester() }
    // Menu d'un écran (touche Menu) : numéro de l'écran.
    var menuFor by remember { mutableStateOf<Int?>(null) }
    val overlay = state.picker != null || menuFor != null
    var hintShown by remember { mutableStateOf(true) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        delay(HINT_MILLIS)
        hintShown = false
    }
    LaunchedEffect(overlay) { if (!overlay) rootFocus.requestFocusWhenReady() }
    // L'écran reste allumé tant que le multi-écran est affiché.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler {
        when {
            state.picker != null -> onClosePicker()
            menuFor != null -> menuFor = null
            state.fullscreen != null -> onShrink()
            else -> onExit()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { event ->
                if (overlay) return@onPreviewKeyEvent false
                if (event.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent event.key in HANDLED_KEYS
                }
                val fullscreen = state.fullscreen
                val focused = state.focused
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        when {
                            fullscreen != null -> Unit
                            focused >= state.tiles.size -> onOpenPicker(null)
                            state.tiles[focused].failed -> onRetry(focused)
                            else -> onEnlarge(focused)
                        }
                        true
                    }
                    Key.Menu -> {
                        if (focused >= state.tiles.size) onOpenPicker(null) else menuFor = fullscreen ?: focused
                        true
                    }
                    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                        if (fullscreen == null) moveFocus(focused, state.slots, event.key)?.let(onFocus)
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val rects = slotRects(state.slots, maxWidth, maxHeight)
            state.tiles.forEachIndexed { index, tile ->
                val full = state.fullscreen == index
                val rect = if (full) SlotRect(0.dp, 0.dp, maxWidth, maxHeight) else rects.getOrNull(index) ?: return@forEachIndexed
                TileView(
                    tile = tile,
                    player = players.getOrNull(index),
                    focused = state.fullscreen == null && state.focused == index,
                    audible = (state.fullscreen ?: state.audible) == index,
                    fullscreen = full,
                    animate = animate,
                    modifier = Modifier
                        .offset(rect.x, rect.y)
                        .size(rect.width, rect.height)
                        // L'écran agrandi passe par-dessus les autres, qui continuent dessous (sans le son).
                        .zIndex(if (full) 2f else 0f),
                )
            }
            if (state.canAdd && state.fullscreen == null) {
                rects.getOrNull(state.tiles.size)?.let { rect ->
                    AddSlot(focused = state.focused == state.tiles.size, modifier = Modifier.offset(rect.x, rect.y).size(rect.width, rect.height))
                }
            }
        }
        if (hintShown && state.fullscreen == null && !overlay) {
            // Aide sur un fond sombre (sinon elle se mêle au nom de la chaîne en bas à gauche), effacée après quelques secondes.
            Text(
                stringResource(R.string.multiview_hint),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .zIndex(3f)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        menuFor?.let { index ->
            TileMenu(
                canAdd = state.canAdd,
                canRemove = state.tiles.size > 1,
                fullscreen = state.fullscreen != null,
                onEnlarge = {
                    menuFor = null
                    onEnlarge(index)
                },
                onChange = {
                    menuFor = null
                    onOpenPicker(index)
                },
                onAdd = {
                    menuFor = null
                    onOpenPicker(null)
                },
                onRemove = {
                    menuFor = null
                    onRemove(index)
                },
                onDismiss = { menuFor = null },
                modifier = Modifier.align(Alignment.Center).zIndex(5f),
            )
        }
        state.picker?.let { picker ->
            ChannelPicker(
                picker = picker,
                onCategory = onPickCategory,
                onPick = onPick,
                modifier = Modifier.align(Alignment.CenterEnd).zIndex(6f),
            )
        }
    }
}

/** Durée d’affichage de l’aide en bas du multi-écran. */
private const val HINT_MILLIS = 8_000L

private val HANDLED_KEYS = setOf(
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Menu,
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
)

/** Case suivante dans la grille de deux colonnes ([slots] cases), `null` : pas de case dans cette direction. */
internal fun moveFocus(current: Int, slots: Int, key: Key): Int? {
    val target = when (key) {
        Key.DirectionLeft -> if (current % 2 == 1) current - 1 else null
        Key.DirectionRight -> if (current % 2 == 0) current + 1 else null
        Key.DirectionUp -> current - 2
        Key.DirectionDown -> if (current + 2 < slots) current + 2 else if (current / 2 < (slots - 1) / 2) slots - 1 else null
        else -> null
    }
    return target?.takeIf { it in 0 until slots }
}

/** Place d'une case (en dp, depuis le coin en haut à gauche). */
internal data class SlotRect(val x: Dp, val y: Dp, val width: Dp, val height: Dp)

/**
 * Cases de l'écran scindé : deux côte à côte (au format 16:9, centrées en hauteur) jusqu'à deux cases, sinon une grille
 * de deux sur deux.
 */
internal fun slotRects(slots: Int, width: Dp, height: Dp): List<SlotRect> {
    val gap = 6.dp
    if (slots <= 1) return listOf(SlotRect(0.dp, 0.dp, width, height))
    val cellWidth = (width - gap) / 2
    if (slots == 2) {
        val cellHeight = minOf(cellWidth * 9f / 16f, height)
        val top = (height - cellHeight) / 2
        return listOf(SlotRect(0.dp, top, cellWidth, cellHeight), SlotRect(cellWidth + gap, top, cellWidth, cellHeight))
    }
    val cellHeight = (height - gap) / 2
    return (0 until slots).map { index ->
        SlotRect(if (index % 2 == 0) 0.dp else cellWidth + gap, if (index < 2) 0.dp else cellHeight + gap, cellWidth, cellHeight)
    }
}

/** Un écran : l'image de son direct, le nom de la chaîne, et le haut-parleur sur celui qu'on entend. */
@OptIn(UnstableApi::class)
@Composable
private fun TileView(tile: MultiTile, player: Player?, focused: Boolean, audible: Boolean, fullscreen: Boolean, animate: Boolean = true, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .background(Color.Black)
            .then(if (focused) Modifier.border(4.dp, primary) else Modifier),
    ) {
        if (player != null && !tile.failed) {
            AndroidView(
                factory = { context ->
                    (LayoutInflater.from(context).inflate(R.layout.multiview_player_view, null, false) as PlayerView).apply {
                        isFocusable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    }
                },
                update = { view -> if (view.player !== player) view.player = player },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize().padding(if (focused) 4.dp else 0.dp),
            )
        }
        if (tile.failed) {
            Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White.copy(alpha = 0.8f))
                Text(stringResource(R.string.multiview_failed), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        } else if (player == null) {
            if (animate) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            } else {
                CircularProgressIndicator(progress = { 0.3f }, modifier = Modifier.align(Alignment.Center), color = Color.White)
            }
        }
        // Nom de la chaîne : toujours sur l'écran scindé, pas sur l'écran agrandi (l'image seule).
        if (!fullscreen) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tile.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    tile.programme?.let {
                        Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (audible) Icon(NexTvIcons.VolumeUp, contentDescription = stringResource(R.string.multiview_sound_here), tint = primary)
            }
        }
    }
}

/** Case « Ajouter une chaîne ». */
@Composable
private fun AddSlot(focused: Boolean, modifier: Modifier = Modifier) {
    val color = if (focused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f)
    Box(
        modifier
            .background(Color.White.copy(alpha = if (focused) 0.10f else 0.04f))
            .border(if (focused) 4.dp else 2.dp, color),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = color, modifier = Modifier.size(48.dp))
            Text(stringResource(R.string.multiview_add), color = color, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Menu d'un écran (touche Menu). */
@Composable
private fun TileMenu(
    canAdd: Boolean,
    canRemove: Boolean,
    fullscreen: Boolean,
    onEnlarge: () -> Unit,
    onChange: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    Surface(
        color = Color.Black.copy(alpha = 0.9f),
        contentColor = Color.White,
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .width(360.dp)
            .onPreviewKeyEvent { event ->
                // Menu referme le menu, comme Retour.
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) true.also { onDismiss() } else false
            },
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(stringResource(R.string.multiview_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            MenuRow(stringResource(R.string.multiview_change), onChange, Modifier.focusRequester(first))
            if (!fullscreen) MenuRow(stringResource(R.string.multiview_enlarge), onEnlarge)
            if (canAdd) MenuRow(stringResource(R.string.multiview_add), onAdd)
            if (canRemove) MenuRow(stringResource(R.string.multiview_remove), onRemove)
        }
    }
}

@Composable
private fun MenuRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusedColor = Color.White.copy(alpha = 0.18f),
        contentColor = Color.White,
        focusScale = 1f,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
    }
}

/** Choix d'une chaîne : catégories à gauche (favoris d'abord), chaînes de la catégorie à droite. */
@Composable
private fun ChannelPicker(
    picker: MultiPicker,
    onCategory: (PickerCategory) -> Unit,
    onPick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstCategory = remember { FocusRequester() }
    val firstChannel = remember { FocusRequester() }
    // Une seule fois, dès que la première catégorie est prête : sélection sur sa première chaîne (sinon sur les
    // catégories). Pas à chaque catégorie parcourue : la sélection doit rester dans la colonne des catégories.
    var placed by remember { mutableStateOf(false) }
    val ready = !picker.loading && picker.categories.isNotEmpty()
    LaunchedEffect(ready) {
        if (!ready || placed) return@LaunchedEffect
        placed = true
        if (picker.channels.isNotEmpty()) firstChannel.requestFocusWhenReady() else firstCategory.requestFocusWhenReady()
    }
    Surface(
        color = Color.Black.copy(alpha = 0.92f),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        modifier = modifier.fillMaxHeight().fillMaxWidth(0.62f),
    ) {
        Column(Modifier.padding(top = 20.dp, start = 16.dp, end = 16.dp)) {
            Text(
                stringResource(if (picker.target == null) R.string.multiview_add else R.string.multiview_change),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            if (picker.categories.isEmpty() && !picker.loading) {
                Text(stringResource(R.string.multiview_no_channel), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LazyColumn(Modifier.weight(0.42f).fillMaxHeight(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    itemsIndexed(picker.categories) { index, category ->
                        PickerRow(
                            text = if (category.favorites) stringResource(R.string.multiview_favorites) else category.group ?: stringResource(R.string.channels_no_group),
                            selected = category == picker.category,
                            onClick = { onCategory(category) },
                            onFocused = { onCategory(category) },
                            modifier = if (index == 0) Modifier.focusRequester(firstCategory) else Modifier,
                        )
                    }
                }
                Box(Modifier.weight(0.58f).fillMaxHeight()) {
                    if (picker.loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(picker.channels, key = { _, row -> row.id }) { index, row ->
                            ChannelPickRow(row, onClick = { onPick(row.id) }, modifier = if (index == 0) Modifier.focusRequester(firstChannel) else Modifier)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(text: String, selected: Boolean, onClick: () -> Unit, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) Color.White.copy(alpha = 0.10f) else Color.Transparent,
        focusedColor = Color.White.copy(alpha = 0.22f),
        contentColor = Color.White,
        focusScale = 1f,
        onFocusChange = { if (it) onFocused() },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
            color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ChannelPickRow(row: ChannelListRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusedColor = Color.White.copy(alpha = 0.22f),
        contentColor = Color.White,
        focusScale = 1f,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            row.nowTitle?.let {
                Spacer(Modifier.size(2.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
