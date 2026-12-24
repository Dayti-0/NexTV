package tv.nextv.app.ui.sources

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.nextv.app.R
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.common.describe
import tv.nextv.app.ui.common.relativeTime
import tv.nextv.app.ui.components.ignoreHeldOk
import tv.nextv.app.ui.components.EmptyState
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.IconAction
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.ScreenHeader
import tv.nextv.app.ui.components.StatusPill
import tv.nextv.app.ui.components.contentPadding
import tv.nextv.app.ui.components.monogram
import tv.nextv.app.ui.components.rememberWindowInfo
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.app.ui.trial.trialDuration
import tv.nextv.core.log.Redactor
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceWarning
import tv.nextv.core.repository.RefreshResult

@Composable
fun SourcesScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onAddFromPhone: () -> Unit = {},
    onEdit: (Long) -> Unit,
    onReload: () -> Unit,
) {
    val viewModel = appViewModel { container, _ -> SourcesViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    var pendingDelete by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingUnlock by rememberSaveable { mutableStateOf<Long?>(null) }
    var combining by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel) {
        viewModel.unlockFailed.collect { snackbar.showSnackbar(resources.getString(R.string.trial_unlock_failed)) }
    }

    LaunchedEffect(viewModel) {
        viewModel.reload.collect { onReload() }
    }
    LaunchedEffect(viewModel) {
        viewModel.refreshEvents.collect { event ->
            val name = viewModel.sourceName(event.sourceId) ?: return@collect
            val message = when (val result = event.result) {
                is RefreshResult.Success -> if (event.epgOnly) {
                    resources.getString(R.string.refresh_epg_success, name, result.epg.programmeCount)
                } else {
                    resources.getString(R.string.refresh_success, name, result.channelCount)
                }
                is RefreshResult.Failure -> resources.getString(R.string.refresh_failure, name, resources.describe(result.error))
                RefreshResult.NotFound -> return@collect
            }
            snackbar.showSnackbar(message)
        }
    }

    SourcesContent(
        state = state,
        redactor = viewModel.redactor,
        snackbarHostState = snackbar,
        onBack = onBack,
        onAdd = onAdd,
        onAddFromPhone = onAddFromPhone,
        // Playlist prêtée par un code d'essai : la déverrouiller (l'essai s'arrête chez l'ami) avant de l'ouvrir.
        onActivate = { id -> if (state.items.firstOrNull { it.source.id == id }?.locked == true) pendingUnlock = id else viewModel.activate(id) },
        onRefresh = viewModel::refresh,
        onRefreshAll = viewModel::refreshAll,
        onEdit = onEdit,
        onDelete = { pendingDelete = it },
        onCombine = { combining = true },
    )

    if (combining) {
        CombinePlaylistsDialog(
            playlists = state.combinable.map { it.source },
            activeId = state.activeId,
            onConfirm = { ids ->
                combining = false
                viewModel.unite(ids)
            },
            onDismiss = { combining = false },
        )
    }

    pendingUnlock?.let { id ->
        UnlockPlaylistDialog(
            name = viewModel.sourceName(id).orEmpty(),
            onConfirm = {
                viewModel.unlockAndActivate(id)
                pendingUnlock = null
            },
            onDismiss = { pendingUnlock = null },
        )
    }

    pendingDelete?.let { id ->
        val item = state.items.firstOrNull { it.source.id == id }
        DeletePlaylistDialog(
            name = item?.source?.name.orEmpty(),
            parts = item?.parts.orEmpty(),
            combined = state.combinedWith(id),
            onConfirm = {
                viewModel.delete(id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/** Déverrouiller une playlist prêtée : « Annuler » sélectionné à l'ouverture (un OK de trop n'arrête pas l'essai). */
@Composable
internal fun UnlockPlaylistDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trial_unlock_title, name)) },
        text = { Text(stringResource(R.string.trial_unlock_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.trial_unlock), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.ignoreHeldOk(),
    )
}

/**
 * Suppression d'une playlist : « Annuler » sélectionné à l'ouverture (un OK de trop ne supprime rien).
 *
 * @param parts playlists réunies par celle-ci : elles restent.
 * @param combined réunions dont elle fait partie : refaites sans elle, ou supprimées aussi s'il n'en reste qu'une.
 */
@Composable
internal fun DeletePlaylistDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    parts: List<String> = emptyList(),
    combined: List<SourceItem> = emptyList(),
) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
    val lines = buildList {
        if (parts.isEmpty()) add(stringResource(R.string.delete_message, name))
        else add(stringResource(R.string.delete_combined_message, name, parts.joinToString(", ")))
        for (item in combined) {
            add(stringResource(if (item.source.members.size > 2) R.string.delete_member_rebuilt else R.string.delete_member_removed, item.source.name))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(lines.joinToString("\n\n")) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.ignoreHeldOk(),
    )
}

/**
 * Réunir des playlists en une nouvelle (« King + Atlas ») : elles sont choisies dans l'ordre, la première passe d'abord à
 * qualité égale. Quand il n'y en a que deux, elles sont déjà choisies et « Réunir » est sélectionné.
 */
@Composable
internal fun CombinePlaylistsDialog(playlists: List<PlaylistSource>, activeId: Long?, onConfirm: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    // La playlist affichée d'abord : c'est la principale tant que la personne n'en décide pas autrement.
    val ordered = remember(playlists) { playlists.sortedBy { if (it.id == activeId) 0 else 1 } }
    var chosen by remember { mutableStateOf(if (ordered.size <= 2) ordered.map { it.id } else ordered.take(1).map { it.id }) }
    val opening = remember { FocusRequester() }
    val ready = chosen.size >= 2
    val confirmFirst = remember { ready }
    LaunchedEffect(Unit) { opening.requestFocusWhenReady() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.combine_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.combine_message), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                ordered.forEachIndexed { index, playlist ->
                    CombineRow(
                        name = playlist.name,
                        rank = chosen.indexOf(playlist.id) + 1,
                        onClick = { chosen = if (playlist.id in chosen) chosen - playlist.id else chosen + playlist.id },
                        modifier = if (index == 0 && !confirmFirst) Modifier.focusRequester(opening) else Modifier,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.combine_order),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (ready) onConfirm(chosen) },
                enabled = ready,
                modifier = if (confirmFirst) Modifier.focusRequester(opening) else Modifier,
            ) { Text(stringResource(R.string.combine_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.ignoreHeldOk(),
    )
}

/** Playlist de « Réunir » : son rang (1 : la première) dans un rond, vide si elle n'est pas choisie. */
@Composable
private fun CombineRow(name: String, rank: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val chosen = rank > 0
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { selected = chosen },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        focusScale = 1f,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .background(if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                    .border(1.5.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) Text("$rank", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
            }
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Gestion des playlists : choix de la playlist active, ajout, modification, suppression, actualisation, réunion de plusieurs.
 * Sans dépendance au ViewModel (aperçus, captures d'écran).
 */
@Composable
fun SourcesContent(
    state: SourcesUiState,
    redactor: Redactor,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onAddFromPhone: () -> Unit = {},
    onActivate: (Long) -> Unit,
    onRefresh: (Long) -> Unit,
    onRefreshAll: () -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onCombine: () -> Unit = {},
    now: Long = System.currentTimeMillis(),
) {
    val window = rememberWindowInfo()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScreenHeader(
                title = stringResource(R.string.sources_title),
                subtitle = stringResource(R.string.sources_subtitle),
                modifier = Modifier.padding(start = window.horizontalPadding - 12.dp, end = window.horizontalPadding, top = window.topPadding, bottom = 8.dp),
                navigation = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), onBack) },
                actions = {
                    if (state.items.isNotEmpty()) {
                        if (window.isWide) {
                            PillButton(stringResource(R.string.action_refresh_all), onRefreshAll, icon = Icons.Filled.Refresh)
                        } else {
                            IconAction(Icons.Filled.Refresh, stringResource(R.string.action_refresh_all), onRefreshAll)
                        }
                    }
                    if (state.combinable.size >= 2) {
                        if (window.isWide) {
                            PillButton(stringResource(R.string.combine_confirm), onCombine, icon = NexTvIcons.Link)
                        } else {
                            IconAction(NexTvIcons.Link, stringResource(R.string.combine_title), onCombine)
                        }
                    }
                    if (window.isWide) {
                        PillButton(stringResource(R.string.action_add_from_phone), onAddFromPhone, icon = Icons.Filled.Phone)
                        PillButton(stringResource(R.string.action_add_source), onAdd, icon = Icons.Filled.Add, style = PillStyle.Primary)
                    } else {
                        IconAction(Icons.Filled.Add, stringResource(R.string.action_add_source), onAdd, tint = MaterialTheme.colorScheme.primary)
                    }
                },
            )

            // Sélection à l'ouverture : la playlist d'où l'on revient (modification), sinon l'active, sinon la première ;
            // sans playlist, « Ajouter ». Reposée quand la liste change (playlist supprimée : sa carte n'existe plus).
            var lastFocused by rememberSaveable { mutableStateOf<Long?>(null) }
            val ids = state.items.map { it.source.id }
            val target = lastFocused?.takeIf { it in ids } ?: state.activeId?.takeIf { it in ids } ?: ids.firstOrNull()
            val opening = remember { FocusRequester() }
            LaunchedEffect(state.loaded, ids) { if (state.loaded) opening.requestFocusWhenReady() }
            if (state.loaded && state.items.isEmpty()) {
                EmptyState(
                    icon = NexTvIcons.Tv,
                    title = stringResource(R.string.sources_empty_title),
                    message = stringResource(R.string.sources_empty_message),
                    action = {
                        PillButton(
                            stringResource(R.string.action_add_first_source),
                            onAdd,
                            modifier = Modifier.focusRequester(opening),
                            icon = Icons.Filled.Add,
                            style = PillStyle.Primary,
                        )
                    },
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = if (window.isTv) 300.dp else 320.dp),
                    contentPadding = window.contentPadding(top = 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.items, key = { it.source.id }) { item ->
                        PlaylistCard(
                            item = item,
                            active = item.source.id == state.activeId,
                            redactor = redactor,
                            now = now,
                            onOpen = { onActivate(item.source.id) },
                            onRefresh = { onRefresh(item.source.id) },
                            onEdit = { onEdit(item.source.id) },
                            onDelete = { onDelete(item.source.id) },
                            modifier = Modifier
                                .then(if (item.source.id == target) Modifier.focusRequester(opening) else Modifier)
                                .onFocusChanged { if (it.hasFocus) lastFocused = item.source.id },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(
    item: SourceItem,
    active: Boolean,
    redactor: Redactor,
    now: Long,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    /** Posé sur la partie principale de la carte : sélection à l'ouverture, dernière carte sélectionnée. */
    modifier: Modifier = Modifier,
) {
    val source = item.source
    val resources = LocalContext.current.resources
    val (start, end) = NexTvColors.swatchFor(source.name)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (active) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column {
            FocusSurface(
                modifier = modifier,
                onClick = onOpen,
                shape = MaterialTheme.shapes.large,
                color = Color.Transparent,
                focusedColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusScale = 1f,
            ) {
                Column {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .background(Brush.linearGradient(listOf(start, end))),
                    ) {
                        Text(
                            monogram(if (source.isCombined) item.parts.joinToString(" ") else source.name),
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp),
                            color = Color.White.copy(alpha = 0.22f),
                            fontSize = 64.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            Modifier.align(Alignment.BottomStart).padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (active) StatusPill(stringResource(R.string.sources_active), Color.White)
                            if (item.locked) StatusPill(stringResource(R.string.sources_locked), Color.White)
                            SourceStatusPill(item)
                        }
                    }
                    if (item.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = NexTvColors.Live)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(source.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val trialLeft = item.trialRemainingMillis
                        if (item.locked) {
                            Text(
                                stringResource(R.string.sources_locked_detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (trialLeft != null) {
                            // Playlist prêtée par un code d'essai : le temps qui reste, jamais son adresse.
                            Text(
                                stringResource(R.string.trial_remaining, trialDuration(trialLeft)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                if (source.isCombined) {
                                    // Playlists réunies : lesquelles, la principale d'abord.
                                    stringResource(R.string.location_kind_combined) + " · " + item.parts.joinToString(", ")
                                } else {
                                    stringResource(
                                        if (source.location is SourceLocation.Remote) R.string.location_kind_remote else R.string.location_kind_local,
                                    ) + " · " + resources.describe(source.location, redactor)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SourceStats(source, now)
                        SourceMessages(source)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconAction(Icons.Filled.Refresh, stringResource(R.string.action_refresh), onRefresh, enabled = !item.refreshing)
                Spacer(Modifier.weight(1f))
                // Playlist d'essai : rien à modifier (son adresse et ses identifiants restent cachés). Playlists réunies : tout vient
                // des siennes.
                if (item.trialRemainingMillis == null && !source.isCombined) IconAction(Icons.Filled.Edit, stringResource(R.string.action_edit), onEdit)
                IconAction(Icons.Filled.Delete, stringResource(R.string.action_delete), onDelete)
            }
        }
    }
}

@Composable
private fun SourceStatusPill(item: SourceItem) {
    val status = item.source.status
    when {
        item.refreshing -> StatusPill(stringResource(R.string.status_refreshing_short), Color.White)
        status.lastAttemptAtMillis == null -> StatusPill(stringResource(R.string.status_never_loaded), Color.White)
        status.error != null -> StatusPill(stringResource(R.string.status_error), Color(0xFFFFD6D6))
        else -> StatusPill(stringResource(R.string.status_ok), Color.White)
    }
}

@Composable
private fun SourceStats(source: PlaylistSource, now: Long) {
    val status = source.status
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Stat(value = java.text.NumberFormat.getIntegerInstance().format(status.channelCount), label = stringResource(R.string.stat_items))
        Stat(
            value = if (status.epg.programmeCount > 0) status.epg.matchedChannelCount.toString() else "—",
            label = stringResource(R.string.stat_guide),
        )
        Stat(
            value = status.lastSuccessAtMillis?.let { relativeTime(it, now) } ?: "—",
            label = stringResource(R.string.stat_updated),
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SourceMessages(source: PlaylistSource) {
    val resources = LocalContext.current.resources
    val status = source.status
    status.error?.let {
        Text(
            resources.describe(it),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    status.epg.error?.let {
        Text(
            stringResource(R.string.status_epg_error, resources.describe(it)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    status.warnings.forEach { warning ->
        Text(
            stringResource(
                when (warning) {
                    SourceWarning.TRUNCATED -> R.string.warning_truncated
                    SourceWarning.SINGLE_STREAM -> R.string.warning_single_stream
                    SourceWarning.UNSUPPORTED_STREAMS -> R.string.warning_unsupported_streams
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
