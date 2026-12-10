package tv.nextv.app.ui.trial

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.nextv.app.AppContainer
import tv.nextv.app.R
import tv.nextv.app.data.trial.RedeemOutcome
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.IconAction
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.ScreenHeader
import tv.nextv.app.ui.components.ignoreHeldOk
import tv.nextv.app.ui.components.rememberWindowInfo
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.editor.NexTvTextField
import tv.nextv.app.ui.editor.SectionCard
import tv.nextv.app.ui.settings.Choice
import tv.nextv.app.ui.settings.ChoiceDialog
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.sync.GivenTrial
import tv.nextv.core.sync.SyncPairing
import tv.nextv.core.sync.TrialCode
import tv.nextv.core.sync.TrialCodeState
import tv.nextv.core.sync.TrialCodes
import tv.nextv.core.sync.TrialEndReason
import java.util.Date

// ---------------------------------------------------------------------------------------------------------------
// Textes communs.
// ---------------------------------------------------------------------------------------------------------------

private const val MINUTE_MILLIS = 60_000L
private const val HOUR_MILLIS = 60 * MINUTE_MILLIS

/** Temps qui reste : « 23 h 05 min », « 45 min », « moins d'une minute ». */
@Composable
fun trialDuration(millis: Long): String {
    val minutes = (millis.coerceAtLeast(0) / MINUTE_MILLIS).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.trial_less_than_minute)
        minutes < 60 -> stringResource(R.string.trial_minutes, minutes)
        else -> stringResource(R.string.trial_hours_minutes, minutes / 60, minutes % 60)
    }
}

/** Durée choisie pour un essai : « 24 heures ». */
@Composable
private fun trialLength(millis: Long): String {
    val hours = (millis / HOUR_MILLIS).toInt()
    return pluralStringResource(R.plurals.trial_hours, hours, hours)
}

/** « 15 décembre à 18:00 » (format de l'appareil, 12 ou 24 h). */
@Composable
private fun dateTime(millis: Long): String {
    val context = LocalContext.current
    return remember(millis) {
        val date = Date(millis)
        context.getString(
            R.string.trial_date_time,
            java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(date),
            DateFormat.getTimeFormat(context).format(date),
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Réglages › Configuration et sauvegarde : la carte.
// ---------------------------------------------------------------------------------------------------------------

/** Carte « Codes d'essai » : créer un code d'essai, ou saisir un code reçu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrialCodesCard(onCodes: () -> Unit, onRedeem: () -> Unit) {
    SectionCard(stringResource(R.string.trial_card), icon = NexTvIcons.Gift) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(R.string.trial_lend), onCodes, icon = NexTvIcons.Gift, style = PillStyle.Primary)
            PillButton(stringResource(R.string.trial_redeem_open), onRedeem, icon = Icons.Filled.Check)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Télé qui prête : « Créer un code d'essai ».
// ---------------------------------------------------------------------------------------------------------------

/** Playlist qui peut être prêtée (nom seulement : l'adresse ne s'affiche pas). */
data class LendablePlaylist(val id: Long, val name: String)

data class TrialCodesUi(
    val loaded: Boolean = false,
    val playlists: List<LendablePlaylist> = emptyList(),
    val playlistId: Long? = null,
    val durationMillis: Long = TrialCodes.DEFAULT_DURATION,
    val creating: Boolean = false,
    /** Dernier code créé, affiché en grand. */
    val created: TrialCode? = null,
    /** La playlist a été jointe au dernier code créé (`null` : pas encore su). */
    val listAttached: Boolean? = null,
    /** Code pas créé (pas de réseau). */
    val failed: Boolean = false,
    /** États des codes pas relus (pas de réseau) : ceux de la dernière vérification. */
    val offline: Boolean = false,
    /** Arrêt ou annulation impossible (pas de réseau). */
    val stopFailed: Boolean = false,
    val codes: List<GivenTrial> = emptyList(),
)

class TrialCodesViewModel(private val container: AppContainer) : ViewModel() {
    private val trials = container.trials
    private val form = MutableStateFlow(TrialCodesUi())

    val state: StateFlow<TrialCodesUi> = combine(form, trials.state) { form, trials -> form.copy(codes = trials.given) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrialCodesUi())

    init {
        viewModelScope.launch {
            val lendable = trials.lendable()
            val active = container.settings.activePlaylistId.first()
            form.update { ui ->
                ui.copy(
                    loaded = true,
                    playlists = lendable.map { LendablePlaylist(it.id, it.name) },
                    playlistId = (lendable.firstOrNull { it.id == active } ?: lendable.firstOrNull())?.id,
                )
            }
        }
        // Où en est chaque code (saisi, fini, expiré) : à l'ouverture, puis toutes les 30 s tant que l'écran est ouvert.
        viewModelScope.launch {
            while (true) {
                val online = try {
                    trials.refreshCodes()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                form.update { it.copy(offline = !online) }
                delay(REFRESH_MILLIS)
            }
        }
    }

    fun choosePlaylist(id: Long) = form.update { it.copy(playlistId = id) }

    fun chooseDuration(millis: Long) = form.update { it.copy(durationMillis = millis) }

    fun create() {
        val ui = form.value
        val id = ui.playlistId ?: return
        if (ui.creating) return
        form.update { it.copy(creating = true, failed = false) }
        viewModelScope.launch {
            var attached: Boolean? = null
            val code = try {
                trials.createCode(id, ui.durationMillis) { attached = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Sans réseau (IOException), ou identifiants de la playlist illisibles.
                null
            }
            form.update {
                it.copy(
                    creating = false,
                    created = code ?: it.created,
                    listAttached = if (code != null) attached else it.listAttached,
                    failed = code == null,
                )
            }
        }
    }

    /** Arrête l'essai en cours, ou annule le code pas encore utilisé. */
    fun stop(code: String) {
        form.update { it.copy(stopFailed = false) }
        viewModelScope.launch {
            val done = try {
                trials.stopCode(code)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            form.update { ui -> ui.copy(stopFailed = !done, created = ui.created?.takeUnless { done && it.code == code }) }
        }
    }

    fun forget(code: String) {
        viewModelScope.launch { trials.forgetCode(code) }
    }

    private companion object {
        const val REFRESH_MILLIS = 30_000L
    }
}

/** Réglages › Configuration et sauvegarde › « Créer un code d'essai ». */
@Composable
fun TrialCodesScreen(onBack: () -> Unit) {
    val viewModel = appViewModel { container, _ -> TrialCodesViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Temps qui reste aux essais en cours : remis à jour toutes les 30 s.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    TrialCodesContent(
        state = state,
        now = now,
        onBack = onBack,
        onPlaylist = viewModel::choosePlaylist,
        onDuration = viewModel::chooseDuration,
        onCreate = viewModel::create,
        onStop = viewModel::stop,
        onForget = viewModel::forget,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrialCodesContent(
    state: TrialCodesUi,
    onBack: () -> Unit,
    onPlaylist: (Long) -> Unit = {},
    onDuration: (Long) -> Unit = {},
    onCreate: () -> Unit = {},
    onStop: (String) -> Unit = {},
    onForget: (String) -> Unit = {},
    now: Long = System.currentTimeMillis(),
) {
    val window = rememberWindowInfo()
    val createButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { createButton.requestFocusWhenReady() }
    var choosingPlaylist by remember { mutableStateOf(false) }
    var choosingDuration by remember { mutableStateOf(false) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScreenHeader(
                title = stringResource(R.string.trial_lend_title),
                modifier = Modifier.padding(start = window.horizontalPadding - 12.dp, end = window.horizontalPadding, top = window.topPadding, bottom = 8.dp),
                navigation = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), onBack) },
            )
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = window.horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SectionCard(stringResource(R.string.trial_new), subtitle = stringResource(R.string.trial_new_help), icon = NexTvIcons.Gift) {
                        val playlist = state.playlists.firstOrNull { it.id == state.playlistId }
                        if (state.loaded && playlist == null) {
                            Text(stringResource(R.string.trial_no_playlist), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                        if (playlist != null) {
                            ChoiceRow(
                                title = stringResource(R.string.trial_playlist),
                                value = playlist.name,
                                onClick = { choosingPlaylist = true },
                                enabled = state.playlists.size > 1,
                            )
                        }
                        ChoiceRow(
                            title = stringResource(R.string.trial_duration),
                            value = trialLength(state.durationMillis),
                            onClick = { choosingDuration = true },
                        )
                        // Jamais grisé : un bouton grisé sous la sélection la perdrait (elle partirait en haut à gauche) ; sans
                        // playlist à prêter, ou pendant la création, il ne fait rien.
                        PillButton(
                            stringResource(if (state.creating) R.string.trial_creating else R.string.trial_create),
                            onCreate,
                            modifier = Modifier.focusRequester(createButton),
                            icon = NexTvIcons.Gift,
                            style = PillStyle.Primary,
                        )
                        if (state.creating) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (state.failed) Text(stringResource(R.string.trial_create_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    state.created?.let { code -> CreatedCode(code, state.listAttached) }
                    if (state.codes.isNotEmpty()) {
                        SectionCard(stringResource(R.string.trial_codes)) {
                            state.codes.forEach { item ->
                                // Code retiré de la liste (annulé, retiré) : la sélection revient sur « Créer un code ».
                                key(item.code.code) { GivenCode(item, now, onStop, onForget, keepFocus = { createButton.requestFocus() }) }
                            }
                            if (state.offline) {
                                Text(stringResource(R.string.trial_codes_offline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (state.stopFailed) {
                                Text(stringResource(R.string.trial_stop_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    SectionCard(stringResource(R.string.trial_notes), icon = Icons.Filled.Info) {
                        listOf(R.string.trial_note_once, R.string.trial_note_connection, R.string.trial_note_filebin, R.string.trial_note_trust).forEach {
                            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (choosingPlaylist) {
        ChoiceDialog(
            title = stringResource(R.string.trial_playlist),
            choices = state.playlists.map { Choice(it.id.toString(), it.name) },
            selected = state.playlistId?.toString(),
            onSelect = { key ->
                choosingPlaylist = false
                key?.toLongOrNull()?.let(onPlaylist)
            },
            onDismiss = { choosingPlaylist = false },
        )
    }
    if (choosingDuration) {
        ChoiceDialog(
            title = stringResource(R.string.trial_duration),
            choices = TrialCodes.DURATIONS.map { Choice(it.toString(), trialLength(it)) },
            selected = state.durationMillis.toString(),
            onSelect = { key ->
                choosingDuration = false
                key?.toLongOrNull()?.let(onDuration)
            },
            onDismiss = { choosingDuration = false },
        )
    }
}

/** Ligne « titre … valeur » qui ouvre un choix (comme celles des réglages). */
@Composable
private fun ChoiceRow(title: String, value: String, onClick: () -> Unit, enabled: Boolean = true) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        focusScale = 1f,
        enabled = enabled,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Code qui vient d'être créé : à donner à l'ami. */
@Composable
private fun CreatedCode(code: TrialCode, listAttached: Boolean? = null) {
    SectionCard(stringResource(R.string.trial_created)) {
        Text(
            SyncPairing.display(code.code),
            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(R.string.trial_created_valid, dateTime(code.redeemBefore), trialLength(code.durationMillis)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(stringResource(R.string.trial_created_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listAttached?.let { attached ->
            Text(
                stringResource(if (attached) R.string.trial_created_list else R.string.trial_created_no_list),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (code.sourceId > 0) LockedNote(stringResource(R.string.trial_locked_note, code.playlistName))
    }
}

/** La playlist prêtée est verrouillée sur cette télé tant que le code sert. */
@Composable
private fun LockedNote(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * Un code de la liste : où il en est, et ce qu'on peut en faire. Un seul bouton, dont le texte suit l'état : la sélection
 * y reste quand l'essai arrêté passe à « Retirer de la liste » ; [keepFocus] la place ailleurs avant que le code
 * disparaisse de la liste.
 */
@Composable
private fun GivenCode(item: GivenTrial, now: Long, onStop: (String) -> Unit, onForget: (String) -> Unit, keepFocus: () -> Unit) {
    val code = item.code
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            stringResource(R.string.trial_code_line, SyncPairing.display(code.code), code.playlistName, trialLength(code.durationMillis)),
            style = MaterialTheme.typography.titleSmall,
        )
        val (text, color) = when (val state = item.state) {
            TrialCodeState.Waiting -> stringResource(R.string.trial_state_waiting, dateTime(code.redeemBefore)) to MaterialTheme.colorScheme.onSurfaceVariant
            is TrialCodeState.InUse -> stringResource(R.string.trial_state_in_use, trialDuration(state.endsAt - now)) to MaterialTheme.colorScheme.primary
            is TrialCodeState.Stopped -> stringResource(R.string.trial_state_stopped) to MaterialTheme.colorScheme.onSurfaceVariant
            is TrialCodeState.Finished -> stringResource(R.string.trial_state_finished) to MaterialTheme.colorScheme.onSurfaceVariant
            TrialCodeState.Expired -> stringResource(R.string.trial_state_expired) to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
        if (code.sourceId > 0 && item.live(now)) LockedNote(stringResource(R.string.trial_locked_short))
        val state = item.state
        val running = state is TrialCodeState.InUse
        PillButton(
            stringResource(
                when (state) {
                    TrialCodeState.Waiting -> R.string.trial_cancel
                    is TrialCodeState.InUse -> R.string.trial_stop
                    else -> R.string.trial_forget
                },
            ),
            {
                when (state) {
                    // Arrêté, l'essai reste dans la liste (« Essai arrêté »).
                    is TrialCodeState.InUse -> onStop(code.code)
                    // Code annulé avant d'avoir servi : il disparaît de la liste.
                    TrialCodeState.Waiting -> {
                        keepFocus()
                        onStop(code.code)
                    }
                    else -> {
                        keepFocus()
                        onForget(code.code)
                    }
                }
            },
            icon = if (running || state == TrialCodeState.Waiting) Icons.Filled.Close else Icons.Filled.Delete,
            style = if (running) PillStyle.Secondary else PillStyle.Ghost,
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Télé de l'ami : « J'ai un code d'essai ».
// ---------------------------------------------------------------------------------------------------------------

sealed interface RedeemPhase {
    data object Idle : RedeemPhase
    data object Checking : RedeemPhase
    data object InvalidCode : RedeemPhase
    data class Failed(val outcome: RedeemOutcome) : RedeemPhase
}

class TrialRedeemViewModel(private val container: AppContainer) : ViewModel() {
    private val mutablePhase = MutableStateFlow<RedeemPhase>(RedeemPhase.Idle)
    val phase: StateFlow<RedeemPhase> = mutablePhase

    /** Code accepté : la playlist d'essai est ajoutée et choisie, à charger. */
    private val mutableInstalled = MutableStateFlow<RedeemOutcome.Installed?>(null)
    val installed: StateFlow<RedeemOutcome.Installed?> = mutableInstalled

    fun redeem(input: String) {
        if (mutablePhase.value == RedeemPhase.Checking) return
        if (SyncPairing.normalize(input, TrialCodes.DIGITS) == null) {
            mutablePhase.value = RedeemPhase.InvalidCode
            return
        }
        mutablePhase.value = RedeemPhase.Checking
        viewModelScope.launch {
            val outcome = try {
                container.trials.redeem(input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RedeemOutcome.Refused
            }
            when (outcome) {
                is RedeemOutcome.Installed -> {
                    mutablePhase.value = RedeemPhase.Idle
                    mutableInstalled.value = outcome
                }
                else -> mutablePhase.value = RedeemPhase.Failed(outcome)
            }
        }
    }
}

/** Écran de bienvenue ou Réglages › Configuration et sauvegarde › « J'ai un code d'essai ». */
@Composable
fun TrialRedeemScreen(onBack: () -> Unit, onInstalled: () -> Unit) {
    val viewModel = appViewModel { container, _ -> TrialRedeemViewModel(container) }
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val installed by viewModel.installed.collectAsStateWithLifecycle()
    LaunchedEffect(installed) { if (installed != null) onInstalled() }
    TrialRedeemContent(phase = phase, onBack = onBack, onRedeem = viewModel::redeem)
}

@Composable
fun TrialRedeemContent(phase: RedeemPhase, onBack: () -> Unit, onRedeem: (String) -> Unit, initialCode: String = "") {
    val window = rememberWindowInfo()
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocusWhenReady() }
    var code by rememberSaveable { mutableStateOf(initialCode) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScreenHeader(
                title = stringResource(R.string.trial_redeem_title),
                modifier = Modifier.padding(start = window.horizontalPadding - 12.dp, end = window.horizontalPadding, top = window.topPadding, bottom = 8.dp),
                navigation = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), onBack) },
            )
            Box(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = window.horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SectionCard(stringResource(R.string.trial_redeem_card), subtitle = stringResource(R.string.trial_redeem_help), icon = NexTvIcons.Gift) {
                        NexTvTextField(
                            value = code,
                            onValueChange = { typed -> code = typed.filter { it.isDigit() }.take(TrialCodes.DIGITS) },
                            label = stringResource(R.string.trial_redeem_code),
                            modifier = Modifier.focusRequester(field),
                            keyboardType = KeyboardType.NumberPassword,
                        )
                        PillButton(
                            stringResource(if (phase == RedeemPhase.Checking) R.string.trial_redeem_checking else R.string.trial_redeem_button),
                            { onRedeem(code) },
                            icon = Icons.Filled.Check,
                            style = PillStyle.Primary,
                        )
                        if (phase == RedeemPhase.Checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                        redeemError(phase)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                    }
                    Text(stringResource(R.string.trial_redeem_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun redeemError(phase: RedeemPhase): String? = when (phase) {
    RedeemPhase.Idle, RedeemPhase.Checking -> null
    RedeemPhase.InvalidCode -> stringResource(R.string.trial_redeem_invalid)
    is RedeemPhase.Failed -> stringResource(
        when (phase.outcome) {
            RedeemOutcome.UnknownCode -> R.string.trial_redeem_unknown
            RedeemOutcome.AlreadyUsed -> R.string.trial_redeem_used
            RedeemOutcome.Expired -> R.string.trial_redeem_expired
            RedeemOutcome.Offline -> R.string.trial_redeem_offline
            else -> R.string.trial_redeem_refused
        },
    )
}

// ---------------------------------------------------------------------------------------------------------------
// Fin d'un essai reçu.
// ---------------------------------------------------------------------------------------------------------------

/** Essai fini ou arrêté : la playlist d'essai a été retirée. Par-dessus l'écran affiché. */
@Composable
fun TrialEndedDialog(reason: TrialEndReason, onDismiss: () -> Unit) {
    val ok = remember { FocusRequester() }
    LaunchedEffect(reason) { ok.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss) {
        TrialEndedCard(reason, onDismiss, ok)
    }
}

/** Contenu de la fenêtre de fin d'essai (seul dans les captures). */
@Composable
internal fun TrialEndedCard(reason: TrialEndReason, onDismiss: () -> Unit, ok: FocusRequester = remember { FocusRequester() }) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp).ignoreHeldOk(),
    ) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(NexTvIcons.Gift, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.trial_ended_title), style = MaterialTheme.typography.titleLarge)
            }
            Text(
                stringResource(if (reason == TrialEndReason.STOPPED) R.string.trial_ended_stopped else R.string.trial_ended_expired),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PillButton(stringResource(R.string.trial_ended_ok), onDismiss, modifier = Modifier.focusRequester(ok), icon = Icons.Filled.Check, style = PillStyle.Primary)
        }
    }
}
