package tv.nextv.app.data.trial

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.nextv.app.data.settings.SettingsRepository
import tv.nextv.core.io.PreloadedPlaylists
import tv.nextv.core.log.Logger
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.EpgSettings
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.CredentialsChange
import tv.nextv.core.repository.InvalidSourceInputException
import tv.nextv.core.repository.PlaylistStore
import tv.nextv.core.repository.SourceInput
import tv.nextv.core.repository.SourceRepository
import tv.nextv.core.sync.ClockReading
import tv.nextv.core.sync.GivenTrial
import tv.nextv.core.sync.ReceivedTrial
import tv.nextv.core.sync.RemotePlaylist
import tv.nextv.core.sync.TrialCode
import tv.nextv.core.sync.TrialCodeState
import tv.nextv.core.sync.TrialCodes
import tv.nextv.core.sync.TrialEndReason
import tv.nextv.core.sync.TrialRedeem
import tv.nextv.core.sync.TrialUsage
import tv.nextv.core.sync.TrialsState
import java.io.IOException

/** Résultat de la saisie d'un code d'essai, pour l'écran. */
sealed interface RedeemOutcome {
    /** Playlist d'essai ajoutée et choisie : elle se charge. */
    data class Installed(val sourceId: Long, val durationMillis: Long) : RedeemOutcome
    data object UnknownCode : RedeemOutcome
    data object AlreadyUsed : RedeemOutcome
    data object Expired : RedeemOutcome
    data object Offline : RedeemOutcome

    /** Adresse de la playlist refusée par l'appli (ne devrait pas arriver : elle marche chez l'ami). */
    data object Refused : RedeemOutcome
}

/** Fin d'un essai reçu : pourquoi, et si c'était la playlist affichée (l'appli repart alors de l'écran de démarrage). */
data class TrialEnd(val reason: TrialEndReason, val wasActive: Boolean)

/**
 * Codes d'essai (Réglages › Configuration et sauvegarde) : prêter son abonnement à un ami pour quelques heures, sans
 * qu'il voie l'adresse de la playlist ni ses identifiants ; ou, sur la télé de l'ami, l'essai reçu.
 *
 * Télé qui prête : [createCode], [refreshCodes] (où en est chaque code), [stopCode] (arrêter un essai, annuler un code).
 * Télé de l'ami : [redeem] ajoute la playlist d'essai (nom [TRIAL_PLAYLIST_NAME]) et la choisit ; [check], toutes les
 * minutes tant que l'appli tourne et au démarrage, compte le temps passé ([TrialUsage] : reculer l'heure de la télé ne
 * rallonge rien) et retire la playlist à la fin de l'essai, ou dès que la télé qui l'a prêtée l'arrête (vérifié toutes
 * les [STOP_CHECK_MILLIS]). Une playlist d'essai n'est jamais montrée, modifiée, sauvegardée, partagée avec les télés
 * reliées ni envoyée ailleurs ([isTrial]).
 */
class Trials(
    private val codes: TrialCodes,
    private val file: TrialStateFile,
    private val playlistStore: PlaylistStore,
    private val sources: SourceRepository,
    private val settings: SettingsRepository,
    private val clock: () -> ClockReading,
    private val logger: Logger? = null,
    /** Où garder la playlist jointe à un code reçu (premier chargement sans le serveur du fournisseur). */
    private val preloaded: PreloadedPlaylists? = null,
    /** Télécharge et compresse une playlist à prêter, pour la joindre au code ([TrialCodes.attachList]). */
    private val packList: (suspend (PlaylistSource, Credentials?) -> ByteArray?)? = null,
) {
    private val mutex = Mutex()

    /** État lu dans le fichier (`null` : pas encore lu) ; seulement sous [mutex]. */
    private var loaded: TrialsState? = null

    private val mutableState = MutableStateFlow(TrialsState())

    /** Codes créés ici, essais reçus et fin d'essai à annoncer (vide tant que le fichier n'est pas lu). */
    val state: StateFlow<TrialsState> = mutableState.asStateFlow()

    private val mutableActiveRemoved = MutableStateFlow(false)

    /**
     * Vrai quand la playlist affichée vient d'être retirée (essai fini ou arrêté) : l'appli doit repartir de l'écran de
     * démarrage. Gardé jusqu'à [activeRemovedHandled], même si aucun écran n'écoutait à ce moment-là (essai fini pendant
     * que l'appli était fermée, vu à son lancement alors qu'Android la rouvre sur l'écran où elle était).
     */
    val activeRemoved: StateFlow<Boolean> = mutableActiveRemoved.asStateFlow()

    fun activeRemovedHandled() {
        mutableActiveRemoved.value = false
    }

    private val mutableLocked = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Playlists de cette télé prêtées par un code qui sert encore (pas encore saisi, ou essai en cours) : verrouillées
     * ici, pour ne pas regarder en même temps que l'ami sur le même abonnement. Les déverrouiller ([unlock]) arrête
     * l'essai. Remis à jour à chaque changement et toutes les minutes ([start]) : un essai fini les déverrouille seul.
     */
    val locked: StateFlow<Set<Long>> = mutableLocked.asStateFlow()

    private suspend fun publishLocks(state: TrialsState) {
        mutableLocked.value = lockedIn(state)
    }

    /** Playlists que prête un code qui sert encore, et les playlists réunies qui se servent du même abonnement. */
    private suspend fun lockedIn(state: TrialsState): Set<Long> {
        val lent = state.lockedSources(clock().wall)
        if (lent.isEmpty()) return lent
        return lent + playlistStore.getSources().filter { source -> source.members.any { it in lent } }.map { it.id }
    }

    private suspend fun current(): TrialsState = loaded ?: withContext(Dispatchers.IO) { file.load() }.also {
        loaded = it
        mutableState.value = it
        publishLocks(it)
    }

    /** Nouvel état, enregistré (rien n'est écrit s'il n'a pas changé). */
    private suspend fun commit(state: TrialsState) {
        if (state == loaded) return
        loaded = state
        mutableState.value = state
        publishLocks(state)
        withContext(Dispatchers.IO) { file.save(state) }
    }

    /** Playlists verrouillées, état lu dans le fichier si besoin. */
    suspend fun lockedIds(): Set<Long> = mutex.withLock { lockedIn(current()) }

    /** Vrai si [sourceId] est une playlist d'essai reçue : son adresse ne se montre ni ne part nulle part. */
    suspend fun isTrial(sourceId: Long): Boolean = mutex.withLock { current().received.any { it.sourceId == sourceId } }

    /** Numéros des playlists d'essai reçues. */
    suspend fun trialIds(): Set<Long> = mutex.withLock { current().received.mapTo(HashSet()) { it.sourceId } }

    /**
     * Vérifications régulières, tant que l'appli tourne (la première tout de suite) : essais reçus (temps passé, arrêt),
     * et codes créés ici qui verrouillent une playlist (saisis, finis : relus au plus toutes les [STOP_CHECK_MILLIS]).
     */
    fun start(scope: CoroutineScope) {
        scope.launch {
            var codesCheckedAt = 0L
            while (true) {
                try {
                    check()
                    val now = clock().wall
                    val state = mutex.withLock { current().also { publishLocks(it) } }
                    if (state.given.any { it.code.sourceId > 0 && it.live(now) } && now - codesCheckedAt !in 0 until STOP_CHECK_MILLIS) {
                        codesCheckedAt = now
                        refreshCodes()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger?.warn(TAG, "Vérification des essais : échec", e)
                }
                delay(CHECK_MILLIS)
            }
        }
    }

    // --- Télé de l'ami ---------------------------------------------------------------------------------------------

    /** Saisie d'un code d'essai : la playlist prêtée est ajoutée (adresse cachée) et choisie. */
    suspend fun redeem(input: String): RedeemOutcome {
        val granted = when (val result = codes.redeem(input)) {
            is TrialRedeem.Granted -> result
            TrialRedeem.UnknownCode -> return RedeemOutcome.UnknownCode
            TrialRedeem.AlreadyUsed -> return RedeemOutcome.AlreadyUsed
            TrialRedeem.Expired -> return RedeemOutcome.Expired
            TrialRedeem.Offline -> return RedeemOutcome.Offline
        }
        // Le code est pris, et ne sert qu'une fois : la playlist est ajoutée même si l'écran vient d'être quitté.
        return withContext(NonCancellable) { install(granted) }
    }

    /** Ajoute et choisit la playlist d'un code accepté. */
    private suspend fun install(granted: TrialRedeem.Granted): RedeemOutcome {
        val playlist = granted.playlist
        val input = SourceInput(
            name = playlist.name.ifBlank { TRIAL_PLAYLIST_NAME },
            location = SourceLocation.Remote(playlist.url),
            // Le guide des programmes est commun à toutes les playlists (comme à l'ajout d'une playlist).
            epg = EpgSettings(location = null, useHeaderUrls = false),
            userAgent = playlist.userAgent,
            credentials = playlist.username?.let { user -> playlist.password?.let { CredentialsChange.Replace(Credentials(user, it)) } }
                ?: CredentialsChange.Remove,
            mirrors = playlist.mirrors,
        )
        // Ajout et inscription d'un seul tenant : rien (sauvegarde, télés reliées) ne voit la playlist avant qu'elle soit
        // connue comme essai.
        return mutex.withLock {
            val state = current()
            // Même abonnement déjà prêté à cette télé (nouveau code) : sa playlist d'essai est reprise.
            val existing = state.received.firstNotNullOfOrNull { trial ->
                playlistStore.getSource(trial.sourceId)?.takeIf { (it.location as? SourceLocation.Remote)?.url == playlist.url }
            }
            val id = try {
                if (existing != null) {
                    sources.update(existing.id, input)
                    existing.id
                } else {
                    sources.add(input)
                }
            } catch (e: InvalidSourceInputException) {
                logger?.warn(TAG, "Playlist d'essai refusée", e)
                return@withLock RedeemOutcome.Refused
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Base pleine ou abîmée : rien d'ajouté.
                logger?.warn(TAG, "Playlist d'essai non ajoutée", e)
                return@withLock RedeemOutcome.Refused
            }
            // Playlist jointe au code : le premier chargement la lit ici, sans attendre le serveur du fournisseur.
            granted.list?.let { list ->
                val url = (playlistStore.getSource(id)?.location as? SourceLocation.Remote)?.url ?: playlist.url
                try {
                    withContext(Dispatchers.IO) { preloaded?.put(url, list) }
                } catch (e: IOException) {
                    logger?.warn(TAG, "Liste jointe au code non enregistrée", e)
                }
            }
            val now = clock()
            val trial = ReceivedTrial(id, granted.code, granted.durationMillis, granted.startedAt, TrialUsage.start(now), checkedAt = now.wall)
            commit(state.copy(received = state.received.filter { it.sourceId != id } + trial, ended = null))
            settings.setActivePlaylist(id)
            logger?.info(TAG, "Essai reçu : playlist $id, ${granted.durationMillis / 60_000} min")
            RedeemOutcome.Installed(id, granted.durationMillis)
        }
    }

    /**
     * Compte le temps passé par les essais reçus et retire ceux qui sont finis ; avec [remote], retire aussi ceux que la
     * télé qui les a prêtés a arrêtés (filebin, au plus une fois toutes les [STOP_CHECK_MILLIS] par essai).
     * @param announce faire repartir l'appli de l'écran de démarrage si la playlist affichée est retirée ([activeRemoved]) ;
     *   pas depuis l'écran de démarrage, qui choisit lui-même où aller.
     */
    suspend fun check(remote: Boolean = true, announce: Boolean = true): List<TrialEnd> {
        val ends = mutableListOf<TrialEnd>()
        val toAsk = mutex.withLock {
            val state = current()
            if (state.received.isEmpty()) return emptyList()
            val now = clock()
            val (over, running) = state.received.map { it.copy(usage = it.usage.advance(now)) }.partition { it.over }
            for (trial in over) ends += removePlaylist(trial, TrialEndReason.EXPIRED)
            commit(state.copy(received = running, ended = if (over.isNotEmpty()) TrialEndReason.EXPIRED else state.ended))
            if (remote) running.filter { now.wall - it.checkedAt !in 0 until STOP_CHECK_MILLIS } else emptyList()
        }
        for (trial in toAsk) {
            val stopped = codes.stopped(trial.code) ?: continue
            mutex.withLock {
                val state = current()
                val still = state.received.firstOrNull { it.sourceId == trial.sourceId } ?: return@withLock
                if (stopped) {
                    ends += removePlaylist(still, TrialEndReason.STOPPED)
                    commit(state.copy(received = state.received - still, ended = TrialEndReason.STOPPED))
                } else {
                    val at = clock().wall
                    commit(state.copy(received = state.received.map { if (it.sourceId == still.sourceId) it.copy(checkedAt = at) else it }))
                }
            }
        }
        if (announce && ends.any { it.wasActive }) mutableActiveRemoved.value = true
        return ends
    }

    /** Fin d'essai annoncée à l'écran (« OK ») : plus affichée. */
    suspend fun dismissEnded() = mutex.withLock {
        val state = current()
        if (state.ended != null) commit(state.copy(ended = null))
    }

    /** Arrête tout de suite l'essai reçu sur [sourceId] (playlist supprimée par l'ami) ; rien s'il n'est pas un essai. */
    suspend fun leave(sourceId: Long): Boolean = mutex.withLock {
        val state = current()
        val trial = state.received.firstOrNull { it.sourceId == sourceId } ?: return@withLock false
        removePlaylist(trial, TrialEndReason.EXPIRED)
        commit(state.copy(received = state.received - trial))
        true
    }

    /** Playlist d'un essai fini retirée ; la playlist affichée est rechoisie au démarrage suivant. */
    private suspend fun removePlaylist(trial: ReceivedTrial, reason: TrialEndReason): TrialEnd {
        val wasActive = settings.activePlaylistId.first() == trial.sourceId
        try {
            sources.delete(trial.sourceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger?.warn(TAG, "Playlist d'essai non supprimée", e)
        }
        if (wasActive) settings.setActivePlaylist(null)
        logger?.info(TAG, "Essai terminé (${reason.name.lowercase()}) : playlist ${trial.sourceId} retirée")
        return TrialEnd(reason, wasActive)
    }

    // --- Télé qui prête --------------------------------------------------------------------------------------------

    /** Playlists que cette télé peut prêter : les siennes en ligne (ni fichier de l'appareil, ni essai reçu). */
    suspend fun lendable(): List<PlaylistSource> {
        val trials = trialIds()
        return playlistStore.getSources().filter { it.location is SourceLocation.Remote && it.id !in trials }
    }

    /**
     * Nouveau code pour prêter la playlist [sourceId] pendant [durationMillis].
     * @throws IOException sans réseau, ou playlist qui ne peut pas être prêtée.
     */
    suspend fun createCode(sourceId: Long, durationMillis: Long, onListAttached: (Boolean) -> Unit = {}): TrialCode {
        val source = lendable().firstOrNull { it.id == sourceId } ?: throw IOException("Playlist à prêter introuvable")
        val credentials = if (source.hasCredentials) sources.credentialsFor(sourceId) else null
        val playlist = RemotePlaylist(
            name = TRIAL_PLAYLIST_NAME,
            url = (source.location as SourceLocation.Remote).url,
            username = credentials?.username,
            password = credentials?.password,
            userAgent = source.userAgent,
            mirrors = source.mirrors,
        )
        // La playlist elle-même, téléchargée ici (où elle charge) et jointe au code : l'ami n'a plus à la demander au
        // serveur du fournisseur (chez un ami, le 10/12/2026, il coupait la connexion avant d'envoyer quoi que ce soit).
        // Sans elle, le code marche quand même : l'ami la charge depuis le serveur.
        val list = packList?.let { pack ->
            try {
                withContext(Dispatchers.IO) { pack(source, credentials) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger?.warn(TAG, "Playlist à joindre au code non téléchargée", e)
                null
            }
        }
        val code = codes.create(playlist, durationMillis).copy(playlistName = source.name, sourceId = source.id)
        var attached = false
        if (list != null) {
            try {
                codes.attachList(code.code, list)
                attached = true
                logger?.info(TAG, "Playlist jointe au code : ${list.size / 1024} Ko")
            } catch (e: IOException) {
                logger?.warn(TAG, "Playlist non jointe au code", e)
            }
        }
        onListAttached(attached)
        mutex.withLock {
            val state = current()
            commit(state.copy(given = listOf(GivenTrial(code)) + state.given))
        }
        logger?.info(TAG, "Code d'essai créé : ${durationMillis / 60_000} min")
        return code
    }

    /**
     * Relit où en est chaque code créé ici (pas encore saisi, en cours) ; un code expiré sans avoir servi est retiré de
     * filebin, et les codes finis depuis plus de [KEEP_MILLIS] disparaissent de la liste.
     * @return faux si filebin n'a pas pu être lu (états d'avant gardés, le temps passé compté).
     */
    suspend fun refreshCodes(): Boolean {
        val given = mutex.withLock { current().given }
        val now = clock().wall
        var online = true
        val updated = given.map { item ->
            val live = item.state == TrialCodeState.Waiting || item.state is TrialCodeState.InUse
            val page = if (live) {
                try {
                    codes.read(item.code.code)
                } catch (e: IOException) {
                    online = false
                    null
                }
            } else {
                null
            }
            val state = TrialCodes.stateOf(item.code, page, item.state, now)
            // Code jamais saisi : la playlist (chiffrée) ne reste pas en ligne jusqu'à ce que filebin l'efface.
            if (item.state == TrialCodeState.Waiting && state == TrialCodeState.Expired) {
                try {
                    codes.stop(item.code.code)
                } catch (e: IOException) {
                    online = false
                }
            }
            item.code.code to state
        }.toMap()
        mutex.withLock {
            val state = current()
            commit(
                state.copy(
                    given = state.given
                        .map { item -> updated[item.code.code]?.let { item.copy(state = it) } ?: item }
                        .filterNot { item -> item.state.final && now - item.code.createdAt > KEEP_MILLIS },
                ),
            )
        }
        return online
    }

    /**
     * Arrête l'essai en cours sous [code], ou annule le code s'il n'a pas encore servi (il disparaît alors de la liste).
     * @throws IOException sans réseau.
     */
    suspend fun stopCode(code: String) {
        codes.stop(code)
        mutex.withLock {
            val state = current()
            val now = clock().wall
            commit(
                state.copy(
                    given = state.given.mapNotNull { item ->
                        when {
                            item.code.code != code -> item
                            item.state == TrialCodeState.Waiting -> null
                            else -> item.copy(state = TrialCodeState.Stopped(now))
                        }
                    },
                ),
            )
        }
    }

    /**
     * Déverrouille la playlist [sourceId] : arrête les essais en cours qu'elle prête et annule ses codes pas encore
     * utilisés (la télé de l'ami retire la playlist d'essai dans les 5 minutes). Playlists réunies : ceux de chacune des siennes.
     * @throws IOException sans réseau : la playlist reste verrouillée (l'essai continuerait chez l'ami).
     */
    suspend fun unlock(sourceId: Long) {
        val now = clock().wall
        val lent = playlistStore.getSource(sourceId)?.members.orEmpty() + sourceId
        val live = mutex.withLock { current().given.filter { it.code.sourceId in lent && it.live(now) } }
        for (item in live) stopCode(item.code.code)
        logger?.info(TAG, "Playlist $sourceId déverrouillée : ${live.size} code(s) arrêté(s)")
    }

    /** Retire de la liste un code qui ne sert plus (fini, arrêté, expiré). */
    suspend fun forgetCode(code: String) = mutex.withLock {
        val state = current()
        commit(state.copy(given = state.given.filterNot { it.code.code == code && it.state.final }))
    }

    companion object {
        /** Nom de la playlist d'essai sur la télé de l'ami. */
        const val TRIAL_PLAYLIST_NAME = "Essai NixTV"
        const val CHECK_MILLIS = 60_000L

        /** Arrêt par la télé qui a prêté l'abonnement : vu au plus tard après ce délai (appli ouverte). */
        const val STOP_CHECK_MILLIS = 5 * 60_000L

        /** Codes finis gardés dans la liste. */
        const val KEEP_MILLIS = 14 * 24 * 60 * 60_000L
        private const val TAG = "NixTV/Essais"

        /** État où le code ne bougera plus. */
        val TrialCodeState.final: Boolean
            get() = this !is TrialCodeState.Waiting && this !is TrialCodeState.InUse
    }
}
