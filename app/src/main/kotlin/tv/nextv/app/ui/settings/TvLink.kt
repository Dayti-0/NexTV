package tv.nextv.app.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.app.R
import tv.nextv.app.data.sync.TvSync
import tv.nextv.app.ui.common.relativeTime
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.editor.NexTvTextField
import tv.nextv.app.ui.editor.SectionCard
import tv.nextv.core.sync.JoinResult
import tv.nextv.core.sync.PairRequest
import tv.nextv.core.sync.SyncInvite
import tv.nextv.core.sync.SyncPairing
import tv.nextv.core.sync.SyncStatus
import java.util.Date

/** Dernier résultat affiché sur la page « Télés reliées ». */
sealed interface TvLinkMessage {
    /** La demande de l'autre télé a été acceptée ici : elle est reliée. */
    data class Linked(val name: String) : TvLinkMessage

    /** Cette télé a rejoint celle qui affichait le code. */
    data class Joined(val from: String, val playlistsAdded: Int, val synced: Boolean) : TvLinkMessage

    /** Demande de [name] refusée ici. */
    data class Declined(val name: String) : TvLinkMessage

    /** Code affiché ici et arrivé au bout de ses 10 minutes sans demande acceptée. */
    data object CodeExpired : TvLinkMessage

    /** Demande faite d'ici et refusée sur l'autre télé. */
    data object Refused : TvLinkMessage

    /** Demande faite d'ici restée sans réponse : code expiré ou fermé sur l'autre télé. */
    data object Expired : TvLinkMessage
    data object UnknownCode : TvLinkMessage
    data object InvalidCode : TvLinkMessage
    data object AlreadyLinked : TvLinkMessage
    data object Offline : TvLinkMessage
    data class Synced(val changes: Int) : TvLinkMessage
    data object Unlinked : TvLinkMessage
}

/**
 * Page « Télés reliées » : état de la synchronisation, code affiché, demande à accepter, attente de l'accord de l'autre
 * télé (avec le nombre de vérification), opération en cours, dernier résultat.
 */
data class TvLinkUi(
    val status: SyncStatus = SyncStatus(),
    val invite: SyncInvite? = null,
    val busy: Boolean = false,
    val message: TvLinkMessage? = null,
    /** Télé qui a saisi le code affiché ici, en attente d'« Accepter » ou « Refuser ». */
    val request: PairRequest? = null,
    /** Nombre de vérification pendant que cette télé attend l'accord de celle qui affiche le code. */
    val waiting: String? = null,
)

/** Actions de la page « Télés reliées » (dans le ViewModel des réglages). */
class TvLinkController(private val scope: CoroutineScope, private val sync: TvSync) {
    private data class Local(
        val invite: SyncInvite? = null,
        val busy: Boolean = false,
        val message: TvLinkMessage? = null,
        val request: PairRequest? = null,
        val waiting: String? = null,
    )

    private val local = MutableStateFlow(Local())
    private var inviteJob: Job? = null
    private var joinJob: Job? = null

    /** Réponse à la demande affichée (« Accepter » : vrai). */
    private var decision: CompletableDeferred<Boolean>? = null

    private val mutableReload = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Playlist venue de l'autre télé, choisie parce que celle-ci n'en avait pas : l'accueil est à recharger. */
    val reload: SharedFlow<Unit> = mutableReload

    val state: StateFlow<TvLinkUi> = combine(sync.status, local) { status, local ->
        TvLinkUi(status, local.invite, local.busy, local.message, local.request, local.waiting)
    }.stateIn(scope, SharingStarted.Eagerly, TvLinkUi(sync.status.value))

    /**
     * Nouveau code, valable [SyncPairing.VALID_MILLIS] et pour une seule télé : la première qui le saisit est annoncée
     * ici, et n'est reliée qu'une fois sa demande acceptée. Le code est fermé (sa page supprimée) après la réponse, à
     * son expiration, avec « Fermer le code » ou en quittant les réglages.
     */
    fun showCode() {
        if (local.value.busy) return
        cancelJoin()
        inviteJob?.cancel()
        inviteJob = scope.launch {
            local.value = Local(busy = true)
            val known = sync.peerIds()
            val invite = try {
                sync.createInvite()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Pas de réseau (ou base illisible) : jamais de plantage de l'appli pour autant.
                local.value = Local(message = TvLinkMessage.Offline)
                return@launch
            }
            try {
                local.value = Local(invite = invite)
                val request = sync.awaitRequest(invite) ?: run {
                    local.value = Local(message = TvLinkMessage.CodeExpired)
                    return@launch
                }
                val answer = CompletableDeferred<Boolean>().also { decision = it }
                local.value = Local(invite = invite, request = request)
                // Sans réponse avant la fin du code, l'autre télé abandonne : refus.
                val left = (invite.expiresAt - System.currentTimeMillis()).coerceAtLeast(MIN_DECISION_MILLIS)
                val accept = withTimeoutOrNull(left) { answer.await() } ?: run {
                    local.value = Local(message = TvLinkMessage.CodeExpired)
                    sync.answer(invite, request, accept = false)
                    return@launch
                }
                local.value = Local(busy = true)
                if (!sync.answer(invite, request, accept)) {
                    local.value = Local(message = TvLinkMessage.Offline)
                    return@launch
                }
                if (!accept) {
                    local.value = Local(message = TvLinkMessage.Declined(request.name))
                    return@launch
                }
                // L'autre télé dépose ses favoris et réglages sur la page du groupe : ils sont repris tout de suite.
                val name = withTimeoutOrNull(ARRIVAL_WAIT_MILLIS) { sync.awaitNewTv(known) } ?: request.name
                local.value = Local(message = TvLinkMessage.Linked(name))
            } finally {
                decision = null
                // Code fermé quoi qu'il arrive (même réglages quittés) : sa page disparaît de filebin.
                withContext(NonCancellable) { sync.closeInvite(invite) }
            }
        }
    }

    /** « Accepter » ou « Refuser » la demande affichée. */
    fun answer(accept: Boolean) {
        decision?.complete(accept)
    }

    /** « Fermer le code » : il ne marche plus. */
    fun hideCode() {
        inviteJob?.cancel()
        inviteJob = null
        local.update { it.copy(invite = null, request = null, busy = false) }
    }

    fun join(input: String) {
        val code = SyncPairing.normalize(input, SyncPairing.LINK_DIGITS) ?: run {
            local.update { it.copy(message = TvLinkMessage.InvalidCode) }
            return
        }
        if (local.value.busy || local.value.waiting != null) return
        hideCode()
        joinJob = scope.launch {
            local.value = Local(busy = true)
            val result = try {
                sync.join(code) { check -> local.value = Local(waiting = check) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JoinResult.Offline
            }
            val message = when (result) {
                is JoinResult.Joined -> {
                    if (result.applied.activatedPlaylist != null) mutableReload.tryEmit(Unit)
                    TvLinkMessage.Joined(result.from, result.applied.playlistsAdded, result.synced)
                }
                JoinResult.UnknownCode -> TvLinkMessage.UnknownCode
                JoinResult.Refused -> TvLinkMessage.Refused
                JoinResult.Expired -> TvLinkMessage.Expired
                JoinResult.AlreadyLinked -> TvLinkMessage.AlreadyLinked
                JoinResult.Offline -> TvLinkMessage.Offline
            }
            local.value = Local(message = message)
        }
    }

    /** « Annuler » pendant l'attente de l'accord : la demande est retirée de la page du code. */
    fun cancelJoin() {
        val job = joinJob ?: return
        joinJob = null
        job.cancel()
        local.value = Local()
    }

    fun syncNow() {
        if (local.value.busy || local.value.waiting != null || sync.status.value.running) return
        scope.launch {
            local.value = Local(busy = true)
            val applied = sync.syncNow()
            if (applied?.activatedPlaylist != null) mutableReload.tryEmit(Unit)
            local.value = Local(message = if (sync.status.value.failedAt != 0L) TvLinkMessage.Offline else TvLinkMessage.Synced(applied?.changes ?: 0))
        }
    }

    fun unlink() {
        if (local.value.busy) return
        cancelJoin()
        hideCode()
        scope.launch {
            local.value = Local(busy = true)
            sync.leave()
            local.value = Local(message = TvLinkMessage.Unlinked)
        }
    }

    private companion object {
        /** Temps laissé au moins pour répondre à une demande arrivée juste avant la fin du code. */
        const val MIN_DECISION_MILLIS = 60_000L

        /** Attente des favoris et réglages de la télé acceptée avant d'annoncer la liaison. */
        const val ARRIVAL_WAIT_MILLIS = 2 * 60_000L
    }
}

/** Actions de la page, regroupées pour ne pas allonger la liste des paramètres des réglages. */
class TvLinkActions(
    val onShowCode: () -> Unit = {},
    val onHideCode: () -> Unit = {},
    val onAnswer: (Boolean) -> Unit = {},
    val onJoin: (String) -> Unit = {},
    val onCancelJoin: () -> Unit = {},
    val onSyncNow: () -> Unit = {},
    val onUnlink: () -> Unit = {},
)

/** Résumé sous le nom de la page : nombre d'autres télés reliées. */
@Composable
internal fun tvLinkSummary(link: TvLinkUi): String = if (link.status.linked) {
    pluralStringResource(R.plurals.settings_link_summary, link.status.peers.size, link.status.peers.size)
} else {
    stringResource(R.string.settings_link_summary_none)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvLinkPage(link: TvLinkUi, actions: TvLinkActions, now: Long) {
    val status = link.status
    val codeButton = remember { FocusRequester() }
    SectionCard(stringResource(R.string.settings_link), subtitle = stringResource(R.string.settings_link_help)) {
        val state = when {
            !status.linked -> stringResource(R.string.settings_link_none)
            status.peers.isEmpty() -> stringResource(R.string.settings_link_waiting)
            else -> stringResource(
                R.string.settings_link_peers,
                status.peers.joinToString(", ") { peer ->
                    if (peer.at > 0) "${peer.name} (${relativeTime(peer.at, now).lowercase()})" else peer.name
                },
            )
        }
        Text(state, style = MaterialTheme.typography.bodyMedium)
        if (status.linked) {
            val last = when {
                status.running -> stringResource(R.string.settings_link_running)
                status.failedAt != 0L -> stringResource(R.string.settings_link_failed)
                status.lastSyncAt > 0 -> stringResource(R.string.settings_link_last, relativeTime(status.lastSyncAt, now).lowercase())
                else -> null
            }
            last?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (link.busy) {
            Text(stringResource(R.string.settings_link_busy), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        link.message?.let { message ->
            val error = message is TvLinkMessage.UnknownCode || message is TvLinkMessage.InvalidCode || message is TvLinkMessage.Offline ||
                message is TvLinkMessage.Refused || message is TvLinkMessage.Expired || message is TvLinkMessage.CodeExpired
            Text(
                messageText(message),
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        // Boutons jamais grisés ni retirés sous la sélection : une sélection perdue partirait en haut à gauche de l'écran.
        var wasLinked by remember { mutableStateOf(status.linked) }
        LaunchedEffect(status.linked) {
            // « Ne plus relier » vient de disparaître : la sélection passe sur « Afficher un code ».
            if (wasLinked && !status.linked) codeButton.requestFocusWhenReady()
            wasLinked = status.linked
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                stringResource(R.string.settings_link_show_code),
                actions.onShowCode,
                modifier = Modifier.focusRequester(codeButton),
                icon = Icons.Filled.Share,
                style = PillStyle.Primary,
            )
            if (status.linked) {
                PillButton(stringResource(R.string.settings_link_sync_now), actions.onSyncNow, icon = Icons.Filled.Refresh)
                PillButton(stringResource(R.string.settings_link_unlink), actions.onUnlink, icon = Icons.Filled.Delete, style = PillStyle.Ghost)
            }
        }
    }

    // Carte qui disparaît sous la sélection (réponse donnée, code fermé ou expiré) : la sélection revient sur
    // « Afficher le code » au lieu de partir en haut à gauche de l'écran.
    val asking = link.request != null
    var wasAsking by remember { mutableStateOf(asking) }
    val acceptButton = remember { FocusRequester() }
    LaunchedEffect(asking) {
        if (asking) acceptButton.requestFocusWhenReady() else if (wasAsking) codeButton.requestFocusWhenReady()
        wasAsking = asking
    }
    link.invite?.let { invite ->
        val request = link.request
        if (request == null) {
            SectionCard(stringResource(R.string.settings_link_code_title)) {
                Text(
                    SyncPairing.display(invite.code),
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
                    color = MaterialTheme.colorScheme.primary,
                )
                if (invite.expiresAt != Long.MAX_VALUE) {
                    val context = LocalContext.current
                    val until = remember(invite.expiresAt) { DateFormat.getTimeFormat(context).format(Date(invite.expiresAt)) }
                    Text(stringResource(R.string.settings_link_code_valid, until), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(R.string.settings_link_code_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PillButton(
                    stringResource(R.string.settings_link_code_close),
                    {
                        // La carte disparaît avec le bouton : la sélection revient sur « Afficher un code ».
                        codeButton.requestFocus()
                        actions.onHideCode()
                    },
                    icon = Icons.Filled.Close,
                    style = PillStyle.Ghost,
                )
            }
        } else {
            SectionCard(stringResource(R.string.settings_link_request_title)) {
                Text(
                    stringResource(R.string.settings_link_request, request.name),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                Text(stringResource(R.string.settings_link_request_check), style = MaterialTheme.typography.bodyMedium)
                Text(
                    SyncPairing.display(request.check),
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(R.string.settings_link_request_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(
                        stringResource(R.string.settings_link_accept),
                        {
                            codeButton.requestFocus()
                            actions.onAnswer(true)
                        },
                        modifier = Modifier.focusRequester(acceptButton),
                        icon = Icons.Filled.Check,
                        style = PillStyle.Primary,
                    )
                    PillButton(
                        stringResource(R.string.settings_link_refuse),
                        {
                            codeButton.requestFocus()
                            actions.onAnswer(false)
                        },
                        icon = Icons.Filled.Close,
                        style = PillStyle.Ghost,
                    )
                }
            }
        }
    }

    SectionCard(stringResource(R.string.settings_link_join), subtitle = stringResource(R.string.settings_link_join_help)) {
        var code by rememberSaveable { mutableStateOf("") }
        val joinButton = remember { FocusRequester() }
        NexTvTextField(
            value = code,
            onValueChange = { typed -> code = typed.filter { it.isDigit() }.take(SyncPairing.LINK_DIGITS) },
            label = stringResource(R.string.settings_link_join_code),
            keyboardType = KeyboardType.NumberPassword,
        )
        PillButton(
            stringResource(R.string.settings_link_join_button),
            { actions.onJoin(code) },
            modifier = Modifier.focusRequester(joinButton),
            icon = Icons.Filled.Check,
        )
        val waiting = link.waiting
        var wasWaiting by remember { mutableStateOf(waiting != null) }
        LaunchedEffect(waiting != null) {
            // « Annuler » disparaît avec la réponse : la sélection revient sur « Relier ».
            if (waiting == null && wasWaiting) joinButton.requestFocusWhenReady()
            wasWaiting = waiting != null
        }
        if (waiting != null) {
            Text(stringResource(R.string.settings_link_waiting_title), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            Text(stringResource(R.string.settings_link_waiting_help), style = MaterialTheme.typography.bodyMedium)
            Text(
                SyncPairing.display(waiting),
                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
                color = MaterialTheme.colorScheme.primary,
            )
            PillButton(
                stringResource(R.string.settings_link_cancel),
                {
                    joinButton.requestFocus()
                    actions.onCancelJoin()
                },
                icon = Icons.Filled.Close,
                style = PillStyle.Ghost,
            )
        }
    }
}

@Composable
private fun messageText(message: TvLinkMessage): String = when (message) {
    is TvLinkMessage.Linked -> stringResource(R.string.settings_link_linked, message.name)
    is TvLinkMessage.Joined -> when {
        !message.synced -> stringResource(R.string.settings_link_joined_later, message.from)
        message.playlistsAdded > 0 -> stringResource(R.string.settings_link_joined_playlist, message.from)
        else -> stringResource(R.string.settings_link_joined, message.from)
    }
    is TvLinkMessage.Declined -> stringResource(R.string.settings_link_declined, message.name)
    TvLinkMessage.CodeExpired -> stringResource(R.string.settings_link_code_expired)
    TvLinkMessage.Refused -> stringResource(R.string.settings_link_refused)
    TvLinkMessage.Expired -> stringResource(R.string.settings_link_expired)
    TvLinkMessage.UnknownCode -> stringResource(R.string.settings_link_unknown_code)
    TvLinkMessage.InvalidCode -> stringResource(R.string.settings_link_invalid_code)
    TvLinkMessage.AlreadyLinked -> stringResource(R.string.settings_link_already)
    TvLinkMessage.Offline -> stringResource(R.string.settings_link_offline)
    is TvLinkMessage.Synced -> if (message.changes > 0) {
        pluralStringResource(R.plurals.settings_link_synced, message.changes, message.changes)
    } else {
        stringResource(R.string.settings_link_synced_none)
    }
    TvLinkMessage.Unlinked -> stringResource(R.string.settings_link_unlinked)
}
