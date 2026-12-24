package tv.nextv.app.ui.startup

import android.content.res.Resources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.app.ProviderHosts
import tv.nextv.app.integratedProviders
import tv.nextv.app.AppContainer
import tv.nextv.app.ui.common.describe
import tv.nextv.app.R
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.error.SourceError
import tv.nextv.core.io.LoadProgress
import tv.nextv.core.io.LoadStep
import tv.nextv.core.io.ProgressListener
import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.repository.RefreshResult
import tv.nextv.core.source.Mirrors

enum class StartupStep { PREPARING, PLAYLIST, SAVING, EPG_DOWNLOAD, EPG_IMPORT, READY }

data class StartupError(val message: String, val canContinue: Boolean)

data class StartupUiState(
    val percent: Int = 0,
    val step: StartupStep = StartupStep.PREPARING,
    /** Octets de la playlist reçus (téléchargement en cours). */
    val bytesReceived: Long? = null,
    /** Taille de la playlist annoncée par le serveur (`null` : inconnue). */
    val bytesTotal: Long? = null,
    /** Vitesse du téléchargement de la playlist, octets par seconde (`null` : pas encore mesurée). */
    val bytesPerSecond: Long? = null,
    /**
     * Secondes passées à attendre la réponse du serveur de la playlist, sans encore rien recevoir (`null` : pas en
     * attente). Montré à l'écran : « 2 % » pendant de longues minutes ne disait pas ce qui bloquait.
     */
    val waitingSeconds: Int? = null,
    val playlistName: String? = null,
    val summary: ContentSummary? = null,
    val error: StartupError? = null,
    /** Toutes les playlists de la télé sont prêtées par un code d'essai : verrouillées (la première, à déverrouiller). */
    val locked: LockedPlaylist? = null,
)

/** Playlist prêtée par un code d'essai, verrouillée sur cette télé ([unlockFailed] : arrêt de l'essai impossible, sans réseau). */
data class LockedPlaylist(val id: Long, val name: String, val unlocking: Boolean = false, val unlockFailed: Boolean = false)

data class ContentSummary(val channels: Int, val movies: Int, val series: Int)

enum class StartupDestination { HOME, WELCOME }

/**
 * Démarrage : ouvre la dernière playlist utilisée. Si elle est déjà enregistrée, l'accueil s'ouvre
 * aussitôt et l'actualisation se fait en arrière-plan ; sinon (premier chargement, adresse modifiée),
 * la playlist puis le guide sont chargés en publiant l'avancement réel de chaque étape.
 *
 * @param forceRefresh recharger la playlist même si elle est récente (adresse modifiée…).
 */
class StartupViewModel(
    private val container: AppContainer,
    private val resources: Resources,
    private val forceRefresh: Boolean = false,
) : ViewModel() {

    private val mutableState = MutableStateFlow(StartupUiState())
    val state: StateFlow<StartupUiState> = mutableState.asStateFlow()

    private val mutableDestination = MutableStateFlow<StartupDestination?>(null)
    val destination: StateFlow<StartupDestination?> = mutableDestination.asStateFlow()

    private var job: Job? = null
    private var activeId: Long? = null

    /** Début de la demande de la playlist (attente du serveur), et relevés pour la vitesse du téléchargement. */
    @Volatile private var playlistAskedAt = 0L
    private var speedFrom: Pair<Long, Long>? = null
    private var waitTicker: Job? = null

    /**
     * Plus grande part de la playlist reçue pendant ce chargement (tous essais et serveurs de secours confondus) et sa
     * taille : dite avec une erreur de connexion (« rien reçu » ou « coupure après 12 Mo sur 43 Mo »).
     */
    private var mostReceived = 0L
    private var receivedTotal: Long? = null

    /** Dernier signe de vie du chargement (horloge depuis le démarrage de l'appareil). */
    @Volatile private var lastProgressAt = 0L

    /** L'appli est passée en arrière-plan (écran éteint sur un téléphone…) pendant le chargement. */
    private var backgroundedWhileLoading = false
    private var failedWith: SourceError? = null

    init {
        start()
    }

    fun retry() {
        mutableState.value = StartupUiState(playlistName = mutableState.value.playlistName.takeIf { mutableState.value.locked == null })
        start()
    }

    /**
     * Déverrouille la playlist prêtée affichée : l'essai s'arrête sur la télé de l'ami (ou le code est annulé), puis la
     * playlist se charge ici. Sans réseau, elle reste verrouillée (l'essai continuerait chez l'ami).
     */
    fun unlock() {
        val locked = mutableState.value.locked ?: return
        if (locked.unlocking) return
        mutableState.update { it.copy(locked = locked.copy(unlocking = true, unlockFailed = false)) }
        viewModelScope.launch {
            val done = try {
                container.trials.unlock(locked.id)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (done) {
                container.settings.setActivePlaylist(locked.id)
                retry()
            } else {
                mutableState.update { it.copy(locked = locked.copy(unlocking = false, unlockFailed = true)) }
            }
        }
    }

    /** L'appli passe en arrière-plan (écran éteint, autre appli). */
    fun onBackground() {
        if (job?.isActive == true || failedWith != null) backgroundedWhileLoading = true
    }

    /**
     * Retour dans l'appli : un chargement coupé pendant l'absence (téléphone dont l'écran s'est éteint : Android coupe le
     * réseau des applis en veille, « connexion coupée » chez un ami le 10/12/2026), ou resté sans rien recevoir depuis
     * [STALL_MILLIS] (connexion morte pendant la veille, qui n'attendrait que la fin du délai), repart tout seul.
     */
    fun onForeground() {
        if (!backgroundedWhileLoading) return
        backgroundedWhileLoading = false
        val state = mutableState.value
        val cut = state.error != null && failedWith.let {
            it is SourceError.Network || it is SourceError.Timeout || it is SourceError.ConnectionFailed || it is SourceError.UnknownHost
        }
        val stalled = state.error == null && job?.isActive == true && state.step == StartupStep.PLAYLIST &&
            android.os.SystemClock.elapsedRealtime() - lastProgressAt >= STALL_MILLIS
        if (cut || stalled) retry()
    }

    /** Ouvre l'accueil avec les données déjà enregistrées malgré l'échec de l'actualisation. */
    fun continueWithCache() {
        val id = activeId ?: return
        mutableState.update { it.copy(error = null) }
        job = viewModelScope.launch { finish(id) }
    }

    private fun start() {
        job?.cancel()
        waitTicker?.cancel()
        playlistAskedAt = 0L
        mostReceived = 0L
        receivedTotal = null
        failedWith = null
        lastProgressAt = android.os.SystemClock.elapsedRealtime()
        job = viewModelScope.launch { run() }
    }

    private suspend fun run() {
        report(StartupStep.PREPARING, 0f)
        // Playlists King et Iron : derniers serveurs connus repris tout de suite. Le fournisseur n'est interrogé (comme son
        // application) que si aucun serveur n'est connu (réponse attendue), sinon au plus une fois par jour en arrière-plan,
        // ou quand la playlist ne charge plus (plus bas). Une playlist dont le serveur n'est plus annoncé passe sur le
        // nouveau et se relit.
        val hosts = container.providerHosts
        withContext(Dispatchers.IO) { runCatching { hosts.restore() } }
        if (hosts.mustAsk) {
            withTimeoutOrNull((ProviderHosts.LOOKUP_TIMEOUT_SECONDS + 1) * 1000) { runCatching { hosts.refresh() } }
        } else if (hosts.checkDue()) {
            container.applicationScope.launch {
                if (runCatching { hosts.refresh() }.getOrDefault(false)) {
                    for (provider in integratedProviders) runCatching { provider.syncMirrors(container.playlistStore) }
                }
            }
        }
        val moved = mutableSetOf<Long>()
        for (provider in integratedProviders) runCatching { moved += provider.syncMirrors(container.playlistStore) }
        // Essai reçu fini pendant que l'appli était fermée : sa playlist est retirée avant de choisir celle à charger (la fin
        // est annoncée par-dessus l'écran suivant).
        runCatching { container.trials.check(remote = false, announce = false) }
        val sources = container.playlistStore.getSources()
        if (sources.isEmpty()) {
            mutableDestination.value = StartupDestination.WELCOME
            return
        }
        // Playlists prêtées par un code d'essai qui sert encore : verrouillées sur cette télé (l'abonnement est chez l'ami).
        val locked = runCatching { container.trials.lockedIds() }.getOrDefault(emptySet())
        val usable = sources.filter { it.id !in locked }
        if (usable.isEmpty()) {
            val lent = sources.first()
            // Aucune playlist active : rien ne s'ouvre dessus (lanceur NixTV Home, dernière chaîne).
            container.settings.setActivePlaylist(null)
            mutableState.update { it.copy(playlistName = null, locked = LockedPlaylist(lent.id, lent.name)) }
            // Essai fini, ou arrêté depuis l'écran des codes : la playlist se charge d'elle-même.
            container.trials.locked.first { lent.id !in it }
            retry()
            return
        }
        val savedId = container.settings.activePlaylistId.first()
        val source = usable.firstOrNull { it.id == savedId } ?: usable.first()
        if (source.id != savedId) container.settings.setActivePlaylist(source.id)
        activeId = source.id
        mutableState.update { it.copy(playlistName = source.name) }

        val listener = ProgressListener { onProgress(it) }
        // Attente du serveur avant le premier octet : comptée à l'écran, seconde par seconde.
        waitTicker?.cancel()
        waitTicker = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(1_000)
                val asked = playlistAskedAt
                if (asked > 0) {
                    val seconds = ((android.os.SystemClock.elapsedRealtime() - asked) / 1_000).toInt()
                    mutableState.update { if (it.step == StartupStep.PLAYLIST && it.bytesReceived == null) it.copy(waitingSeconds = seconds) else it }
                }
            }
        }
        val lastSuccess = source.status.lastSuccessAtMillis
        val hasData = lastSuccess != null && source.status.channelCount > 0
        // Fréquence choisie dans les réglages (« à chaque démarrage », 12 h… 7 jours).
        // Mise à jour qui change le regroupement des chaînes (« TF1 (Résolution 4K) » avec TF1) : playlist relue tout de suite.
        val regroup = container.settings.catalogImportVersion.first() < QualityParser.VERSION
        // Playlists réunies : chacune des siennes a sa date et son serveur, seules celles dont c'est le moment sont relues.
        val frequency = container.settings.playlistRefresh.first()
        val startedAt = System.currentTimeMillis()
        val due: (PlaylistSource) -> Boolean = { regroup || it.id in moved || frequency.dueAtStart(it.status.lastSuccessAtMillis, startedAt) }
        val failed: (PlaylistSource) -> Boolean = { it.status.error != null }
        val stale = container.sourceRepository.providersOf(source).any(due)
        // Mise à jour qui change les règles d'import du guide (chaînes des matchs…) : réimport tout de suite.
        val reimportGuide = container.settings.epgImportVersion.first() < EpgImporter.VERSION
        // Les nouvelles règles ne sont notées comme appliquées qu'une fois la relecture réussie : hors ligne à ce
        // lancement, elle est retentée au suivant (elle était sinon perdue jusqu'à la prochaine actualisation).
        val settings = container.settings
        val recordVersions: suspend (RefreshResult, Boolean) -> Unit = { result, playlistReloaded ->
            if (result is RefreshResult.Success) {
                if (regroup && playlistReloaded) settings.setCatalogImportVersion(QualityParser.VERSION)
                if (reimportGuide && result.epg.error == null) settings.setEpgImportVersion(EpgImporter.VERSION)
            }
        }
        if (hasData && !forceRefresh) {
            // Données déjà enregistrées : accueil immédiat, actualisation (playlist ou guide) en arrière-plan.
            // Jamais pendant une lecture : lancée avant la fin de l'actualisation, celle-ci reprend après (un film
            // regardé en même temps s'arrêtait et reprenait toutes les quelques secondes).
            if (stale) {
                container.refreshController.refresh(source.id, background = true, due = due) { result ->
                    recordVersions(result, true)
                    // King / Iron qui ne charge plus : nouveau serveur demandé au fournisseur, playlist relue dessus.
                    if (result is RefreshResult.Failure && Mirrors.isServerProblem(result.error) &&
                        hosts.followMoved(container.playlistStore, source.id)
                    ) {
                        container.refreshController.refresh(source.id, background = true, due = failed) { recordVersions(it, true) }
                    }
                }
            } else {
                container.refreshController.refreshEpg(source.id, force = reimportGuide, background = true) { recordVersions(it, false) }
            }
            finish(source.id)
            return
        }
        // Premier chargement, ou adresse modifiée : la playlist seule, avec la progression à l'écran, puis l'accueil. Le guide
        // suit en arrière-plan : avec lui, une grosse playlist reçue par un code d'essai a demandé 25 min d'attente chez un
        // ami (9/12/2026) ; ~280 Mo de guides XMLTV à lire, plus celui du fournisseur, sur une petite télé.
        var result = container.sourceRepository.refresh(source.id, includeEpg = false, due = due, progress = listener)
        // King / Iron qui ne charge plus : le fournisseur a peut-être changé de serveur ; nouveau serveur demandé, un essai.
        if (result is RefreshResult.Failure && Mirrors.isServerProblem(result.error) &&
            hosts.followMoved(container.playlistStore, source.id)
        ) {
            result = container.sourceRepository.refresh(source.id, includeEpg = false, due = failed, progress = listener)
        }
        if (result is RefreshResult.Success && regroup) settings.setCatalogImportVersion(QualityParser.VERSION)
        if (result is RefreshResult.Failure) {
            waitTicker?.cancel()
            failedWith = result.error
            // Playlists réunies : celle qui n'a pas chargé est nommée, et la liste s'ouvre avec ce que les autres ont.
            val combined = container.playlistStore.getSource(source.id)?.takeIf { it.isCombined }
            val names = combined?.let { container.sourceRepository.providersOf(it) }.orEmpty().filter(failed).joinToString(", ") { it.name }
            val reason = resources.describe(result.error)
            val message = listOfNotNull(if (names.isEmpty()) reason else "$names : $reason", cutNote(result.error)).joinToString("\n")
            val canContinue = hasData || (combined?.status?.channelCount ?: 0) > 0
            mutableState.update { it.copy(error = StartupError(message, canContinue), waitingSeconds = null) }
            return
        }
        // Guide des nouvelles chaînes : jamais pendant une lecture (repris après), comme les autres actualisations.
        container.refreshController.refreshEpg(source.id, background = true) { recordVersions(it, false) }
        finish(source.id)
    }

    private suspend fun finish(sourceId: Long) {
        waitTicker?.cancel()
        val dao = container.channelDao
        val summary = ContentSummary(
            channels = dao.count(sourceId, ContentKind.LIVE.name),
            movies = dao.count(sourceId, ContentKind.MOVIE.name),
            series = dao.count(sourceId, ContentKind.SERIES.name),
        )
        mutableState.update { it.copy(summary = summary) }
        report(StartupStep.READY, 1f)
        mutableDestination.value = StartupDestination.HOME
    }

    private fun onProgress(progress: LoadProgress) {
        val step = when (progress.step) {
            LoadStep.PLAYLIST -> StartupStep.PLAYLIST
            LoadStep.SAVING -> StartupStep.SAVING
            LoadStep.EPG_DOWNLOAD -> StartupStep.EPG_DOWNLOAD
            LoadStep.EPG_IMPORT -> StartupStep.EPG_IMPORT
        }
        val fraction = progress.fraction
        val now = android.os.SystemClock.elapsedRealtime()
        lastProgressAt = now
        if (progress.step == LoadStep.PLAYLIST && progress.done > mostReceived) {
            mostReceived = progress.done
            receivedTotal = progress.total
        }
        if (progress.step == LoadStep.PLAYLIST && progress.done == 0L) {
            // Demande envoyée (ou renvoyée à un serveur de secours) : rien reçu pour l'instant.
            playlistAskedAt = now
            speedFrom = null
            mutableState.update { it.copy(bytesReceived = null, bytesTotal = null, bytesPerSecond = null, waitingSeconds = 0) }
        } else if (progress.step == LoadStep.PLAYLIST) {
            playlistAskedAt = 0L
            // Vitesse moyenne depuis le premier octet, relevé repris toutes les 5 s (elle suit les changements).
            val from = speedFrom ?: (now to progress.done).also { speedFrom = it }
            val elapsed = now - from.first
            val speed = if (elapsed >= SPEED_MIN_MILLIS) (progress.done - from.second) * 1_000 / elapsed else null
            if (elapsed >= SPEED_WINDOW_MILLIS) speedFrom = now to progress.done
            mutableState.update {
                it.copy(
                    bytesReceived = progress.done,
                    bytesTotal = progress.total,
                    bytesPerSecond = speed ?: it.bytesPerSecond,
                    waitingSeconds = null,
                )
            }
        } else {
            playlistAskedAt = 0L
            mutableState.update { it.copy(bytesReceived = null, bytesTotal = null, bytesPerSecond = null, waitingSeconds = null) }
        }
        report(step, fraction ?: 0f)
    }

    /** Connexion perdue : ce qui était arrivé de la playlist avant (rien, ou combien sur combien). */
    private fun cutNote(error: SourceError): String? {
        if (error !is SourceError.Network && error !is SourceError.Timeout) return null
        if (mostReceived == 0L) return resources.getString(R.string.startup_cut_before_data)
        val total = receivedTotal
        return if (total != null && total > 0) {
            resources.getString(R.string.startup_cut_after_of, megabytes(mostReceived), megabytes(total))
        } else {
            resources.getString(R.string.startup_cut_after, megabytes(mostReceived))
        }
    }

    private fun megabytes(bytes: Long): String =
        if (bytes < 1_000_000) "${(bytes / 1_000).coerceAtLeast(1)} Ko"
        else String.format(java.util.Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)

    /** Pourcentage global = début de l'étape + part réalisée de l'étape ; jamais en recul. */
    private fun report(step: StartupStep, fraction: Float) {
        val (start, end) = RANGES.getValue(step)
        val percent = (start + (end - start) * fraction.coerceIn(0f, 1f)).toInt()
        mutableState.update { state ->
            state.copy(
                step = if (step.ordinal >= state.step.ordinal) step else state.step,
                percent = maxOf(state.percent, percent),
            )
        }
    }

    companion object {
        const val ARG_RELOAD = "reload"
        private const val SPEED_MIN_MILLIS = 1_000L
        private const val SPEED_WINDOW_MILLIS = 5_000L

        /** Au retour dans l'appli, chargement de la playlist sans rien de neuf depuis ce temps : connexion morte, relancé. */
        private const val STALL_MILLIS = 20_000L

        private val RANGES = mapOf(
            StartupStep.PREPARING to (0 to 2),
            // Le guide n'est plus attendu ici (il se charge après l'ouverture de l'accueil).
            StartupStep.PLAYLIST to (2 to 80),
            StartupStep.SAVING to (80 to 99),
            StartupStep.EPG_DOWNLOAD to (60 to 85),
            StartupStep.EPG_IMPORT to (85 to 99),
            StartupStep.READY to (100 to 100),
        )
    }
}
