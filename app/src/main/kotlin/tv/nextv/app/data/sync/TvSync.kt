package tv.nextv.app.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.core.log.Logger
import tv.nextv.core.sync.JoinResult
import tv.nextv.core.sync.PairRequest
import tv.nextv.core.sync.SyncApplied
import tv.nextv.core.sync.SyncInvite
import tv.nextv.core.sync.SyncStatus
import tv.nextv.core.sync.TvSyncEngine

/**
 * Télés reliées (Réglages › Télés reliées) : quand synchroniser. Quelques secondes après un changement sur la télé
 * (favori, « Déjà vu », réglage…), à la fermeture du lecteur (reprise de lecture), au retour dans l'appli, et toutes
 * les [PERIOD_MILLIS] pour voir arriver ce que les autres ont changé. Jamais pendant une lecture : rien ne doit gêner
 * le lecteur, surtout sur une petite Fire TV.
 *
 * @param changes émet à chaque changement d'un élément partagé sur la télé.
 * @param onPlaylistActivated playlist venue d'une autre télé, choisie parce que celle-ci n'en avait aucune.
 */
class TvSync(
    private val engine: TvSyncEngine,
    private val scope: CoroutineScope,
    private val playing: StateFlow<Boolean>,
    private val changes: Flow<Unit>,
    private val logger: Logger,
    private val onPlaylistActivated: (Long) -> Unit = {},
) {
    val status: StateFlow<SyncStatus> = engine.status

    /** Délai avant la prochaine synchronisation demandée (les demandes rapprochées n'en font qu'une). */
    private val requests = Channel<Long>(Channel.CONFLATED)

    fun start() {
        scope.launch(Dispatchers.IO) {
            engine.load()
            launch { changes.collect { request(CHANGE_DELAY_MILLIS) } }
            launch { playing.drop(1).filter { !it }.collect { request(AFTER_PLAYBACK_DELAY_MILLIS) } }
            request(START_DELAY_MILLIS)
            while (isActive) {
                val wait = withTimeoutOrNull(PERIOD_MILLIS) { requests.receive() } ?: 0L
                delay(wait)
                requests.tryReceive()
                if (!engine.isLinked) continue
                playing.first { !it }
                runSync()
                // Demandes nées des écritures de la synchronisation elle-même.
                delay(SETTLE_MILLIS)
                requests.tryReceive()
            }
        }
    }

    /** Synchronisation dans [delayMillis] (retour dans l'appli, changement). */
    fun request(delayMillis: Long = CHANGE_DELAY_MILLIS) {
        requests.trySend(delayMillis)
    }

    private suspend fun runSync(): SyncApplied? = try {
        engine.sync()?.also { applied -> applied.activatedPlaylist?.let(onPlaylistActivated) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Base ou réglages illisibles : réessayé au prochain passage, sans faire planter l'appli.
        logger.warn(TAG, "Synchronisation des télés reliées interrompue", e)
        null
    }

    /** « Synchroniser maintenant ». */
    suspend fun syncNow(): SyncApplied? = runSync()

    /** Nouveau code, valable 10 minutes et pour une seule télé. */
    suspend fun createInvite(): SyncInvite = engine.createInvite()

    /** Demande de la télé qui a saisi le code, ou `null` quand le code a expiré ou a été fermé. */
    suspend fun awaitRequest(invite: SyncInvite): PairRequest? = engine.awaitRequest(invite)

    suspend fun answer(invite: SyncInvite, request: PairRequest, accept: Boolean): Boolean = engine.answer(invite, request, accept)

    suspend fun closeInvite(invite: SyncInvite) = engine.closeInvite(invite)

    /** Autres télés du groupe connues en ce moment, pour [awaitNewTv]. */
    suspend fun peerIds(): Set<String> = engine.peerIds()

    /** Nom de la prochaine télé qui rejoint le groupe (hors [known]). */
    suspend fun awaitNewTv(known: Set<String>): String = engine.awaitNewTv(known) { runSync() }

    /** Rejoint la télé qui affiche [code] ; [onWaiting] reçoit le nombre de vérification pendant l'attente de l'accord. */
    suspend fun join(code: String, onWaiting: suspend (String) -> Unit = {}): JoinResult = engine.join(code, onWaiting)

    suspend fun leave() = engine.leave()

    companion object {
        private const val TAG = "NixTV/Sync"
        const val START_DELAY_MILLIS = 20_000L
        const val CHANGE_DELAY_MILLIS = 5_000L
        const val AFTER_PLAYBACK_DELAY_MILLIS = 3_000L
        const val RESUME_DELAY_MILLIS = 2_000L

        const val SETTLE_MILLIS = 2_000L
        const val PERIOD_MILLIS = 5 * 60_000L
    }
}
