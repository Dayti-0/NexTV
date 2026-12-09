package tv.nextv.app.ui.settings

import tv.nextv.app.player.AdRadios
import tv.nextv.app.data.settings.AdSound
import tv.nextv.app.player.allFilesAccessIntents
import tv.nextv.app.player.usbMusicNeedsAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tv.nextv.app.player.AdMusicShare
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import tv.nextv.app.AppContainer
import tv.nextv.app.BuildConfig
import tv.nextv.app.ProviderHosts
import tv.nextv.app.integratedProviders
import tv.nextv.app.CrashLog
import tv.nextv.app.RefreshController
import tv.nextv.app.data.backup.RestoreResult
import tv.nextv.app.data.settings.GridColumns
import tv.nextv.app.data.settings.PlaylistRefresh
import tv.nextv.app.data.settings.PreviewVolume
import tv.nextv.app.data.update.UpdateState
import tv.nextv.app.ui.home.HomeLayout
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.stream.QualityTarget
import tv.nextv.core.catalog.FranceRegions
import tv.nextv.app.player.DecoderOption
import tv.nextv.app.player.VideoDecoders
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.DnsProvider
import tv.nextv.core.net.ProxySettings
import tv.nextv.core.source.PlaylistOutline
import tv.nextv.core.source.XtreamAccount
import tv.nextv.core.source.XtreamAccountInfo
import tv.nextv.core.update.AppRelease

/** Rubriques de sport de l'accueil affichées. */
data class SportSections(val football: Boolean = true, val mma: Boolean = true)

/** Carte « Recherche du serveur » (Réglages › Réseau) : où en est la recherche automatique de chaque fournisseur. */
data class ServerLookupUi(val lines: List<ServerLookupLine> = emptyList(), val checking: Boolean = false)

/** Une ligne de la carte : un fournisseur intégré, son serveur actuel et le résultat de sa dernière recherche. */
data class ServerLookupLine(
    val providerName: String,
    /** Serveur de la playlist en cours (sans `http://`), `null` si aucun serveur connu. */
    val currentServer: String?,
    val result: ProviderHosts.LookupResult?,
)

data class SettingsUiState(
    val loaded: Boolean = false,
    /** Playlist affichée à l'accueil. */
    val playlist: PlaylistSource? = null,
    val playlistCount: Int = 0,
    val refreshing: Boolean = false,
    val autoQuality: Boolean = true,
    /** Clé TMDB saisie dans les réglages (jamais affichée). */
    val tmdbKeySaved: Boolean = false,
    /** Clé TMDB fournie à la compilation, utilisée à défaut de clé saisie. */
    val tmdbBuiltIn: Boolean = false,
    /** Clé football-data.org saisie dans les réglages (jamais affichée), ou fournie à la compilation. */
    val footballKeySaved: Boolean = false,
    val footballBuiltIn: Boolean = false,
    /** Dernier téléchargement du guide commun (xmltvfr.fr). */
    val guideDownloadedAt: Long? = null,
    val proxyEnabled: Boolean = false,
    val proxyAddress: String? = null,
    val version: String = "",
    /** Décodeurs vidéo proposés par l'appareil et choix de l'utilisateur, par codec. */
    val decoders: List<DecoderChoice> = emptyList(),
    /** Chaînes et affiches par ligne à l'accueil. */
    val gridColumns: GridColumns = GridColumns(),
    val dns: DnsProvider = DnsProvider.SYSTEM,
    /** Catégories masquées dans la playlist active, par type de contenu. */
    val hiddenGroups: Map<ContentKind, Int> = emptyMap(),
    /** Aperçu vidéo de la chaîne sélectionnée à l'accueil. */
    val channelPreview: Boolean = true,
    /** Passage sans coupure de l'aperçu au plein écran, et retour (Android 10 et plus). */
    val previewHandoff: Boolean = true,
    /** Bande-annonce en fond de la grande affiche (Streaming). */
    val trailerAutoplay: Boolean = true,
    /** Bande-annonce avec le son dès son lancement. */
    val trailerSound: Boolean = false,
    /** Délai avant la bande-annonce, en secondes. */
    val trailerDelaySeconds: Int = 3,
    /** Lecture directe de la dernière chaîne regardée à l'ouverture. */
    val startOnLastChannel: Boolean = false,
    /** Son baissé pendant les publicités. */
    val lowerAdVolume: Boolean = true,
    /** Thème de l'interface. */
    val theme: ThemeStyle = ThemeStyle.NIGHT,
    /** Interface de l'accueil. */
    val homeLayout: HomeLayout = HomeLayout.DEFAULT,
    /** Qualité visée à l'ouverture d'une chaîne. */
    val qualityTarget: QualityTarget = QualityTarget.BEST,
    /** Son de l'aperçu vidéo de l'accueil. */
    val previewVolume: PreviewVolume = PreviewVolume.LOW,
    /** Fréquence de mise à jour automatique de la playlist. */
    val playlistRefresh: PlaylistRefresh = PlaylistRefresh.HOURS_12,
    /** Dernier plantage de l'application, à signaler. */
    val lastCrash: CrashLog.Entry? = null,
    /** Chaînes 4K masquées. */
    val hideUhd: Boolean = false,
    /** Son Dolby / DTS envoyé tel quel à l'ampli (sinon décodé par l'appareil). */
    val audioPassthrough: Boolean = false,
    /** Région de France 3 gardée (clé), `null` : toutes (France 3 seule si les chaînes sont rassemblées). */
    val france3Region: String? = null,
    /** « Rassembler les chaînes » : une ligne par chaîne, listes rangées comme sur une télé. */
    val mergeChannels: Boolean = true,
    val frenchOnly: Boolean = false,
    /** Éditions régionales de France 3 de la playlist active. */
    val france3Regions: List<FranceRegions.Region> = emptyList(),
)

/** Abonnement Xtream de la playlist active. */
sealed interface AccountState {
    data object Loading : AccountState

    data class Loaded(val info: XtreamAccountInfo) : AccountState

    /** Le serveur n'a pas répondu. */
    data object Unavailable : AccountState
}

/** Envoi de la liste de la playlist active pour analyse (Réglages › Playlist). */
sealed interface OutlineState {
    data object Idle : OutlineState

    data object Sending : OutlineState

    /** Liste envoyée : code à donner (« K7M2-P9XQ »), nombre d'entrées. */
    data class Sent(val code: String, val entries: Int) : OutlineState

    /** Playlist injoignable ou envoi refusé. */
    data object Failed : OutlineState
}

/** @property selected décodeur choisi, `null` : automatique. */
data class DecoderChoice(val mimeType: String, val options: List<DecoderOption>, val selected: String?)

/** Réglages : playlist active, lecture, guide TV, fiches TMDB et réseau. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val settings = container.settings
    private val repository = container.sourceRepository

    /** Catégories masquées de la playlist active, par type de contenu. */
    private val hiddenGroups: Flow<Map<ContentKind, Int>> = settings.activePlaylistId.flatMapLatest { id ->
        if (id == null) {
            flowOf(emptyMap())
        } else {
            val dao = container.hiddenGroupDao
            combine(
                dao.observeCount(id, ContentKind.LIVE.name),
                dao.observeCount(id, ContentKind.MOVIE.name),
                dao.observeCount(id, ContentKind.SERIES.name),
            ) { live, movies, series -> mapOf(ContentKind.LIVE to live, ContentKind.MOVIE to movies, ContentKind.SERIES to series) }
        }
    }

    /** Playlist active, nombre de playlists et catégories masquées. */
    private val activePlaylist: Flow<Triple<PlaylistSource?, Int, Map<ContentKind, Int>>> =
        combine(repository.sources, settings.activePlaylistId, hiddenGroups) { sources, id, hidden ->
            Triple(sources.firstOrNull { it.id == id }, sources.size, hidden)
        }

    /** Relu à chaque fin d'actualisation : le fichier du guide a pu être retéléchargé. */
    private val guideDownloadedAt: Flow<Long?> = repository.refreshing
        .map { container.epgFeed.cached()?.fetchedAtMillis }
        .flowOn(Dispatchers.IO)

    /** Liste des décodeurs (interroge le système une fois, hors du fil principal). */
    private val availableDecoders: Flow<Map<String, List<DecoderOption>>> =
        flow { emit(VideoDecoders.CHOOSABLE.associateWith { VideoDecoders.list(it) }) }.flowOn(Dispatchers.IO)

    private val decoderChoices: Flow<List<DecoderChoice>> =
        combine(availableDecoders, settings.preferredDecoders) { available, preferred ->
            VideoDecoders.CHOOSABLE.map { mime -> DecoderChoice(mime, available[mime].orEmpty(), preferred[mime]) }
        }

    private data class Preferences(
        val autoQuality: Boolean,
        val channelPreview: Boolean,
        val startOnLastChannel: Boolean,
        val tmdbKeySaved: Boolean,
        val footballKeySaved: Boolean,
        val proxy: ProxySettings,
        val grid: GridColumns,
        val dns: DnsProvider,
        val lowerAdVolume: Boolean,
        val theme: ThemeStyle,
        val homeLayout: HomeLayout,
        val qualityTarget: QualityTarget,
    )

    private val preferences = combine(
        combine(settings.autoQuality, settings.channelPreview, settings.startOnLastChannel, settings.qualityTarget) { autoQuality, preview, startLast, target ->
            Triple(autoQuality, preview, startLast) to target
        },
        combine(settings.tmdbApiKey, settings.footballApiKey, settings.lowerAdVolume) { tmdb, football, ads -> Triple(tmdb != null, football != null, ads) },
        settings.proxySettings,
        settings.gridColumns,
        combine(settings.dnsProvider, settings.themeStyle, settings.homeLayout, ::Triple),
    ) { (playback, target), (tmdbKey, footballKey, ads), proxy, grid, (dns, theme, layout) ->
        val (autoQuality, preview, startLast) = playback
        Preferences(autoQuality, preview, startLast, tmdbKey, footballKey, proxy, grid, dns, ads, theme, layout, target)
    }

    private val lastCrash = MutableStateFlow(container.crashLog?.last())

    /** Éditions régionales de France 3 de la playlist active, relues après chaque mise à jour. */
    private val france3Regions: Flow<List<FranceRegions.Region>> = combine(
        settings.activePlaylistId,
        repository.sources.map { sources -> sources.map { it.id to it.status?.lastSuccessAtMillis } }.distinctUntilChanged(),
        ::Pair,
    ).mapLatest { (id, _) -> id?.let { container.channelFilters.france3Regions(it) }.orEmpty() }

    private data class Extras(
        val previewVolume: PreviewVolume,
        val playlistRefresh: PlaylistRefresh,
        val crash: CrashLog.Entry?,
        val hideUhd: Boolean,
        val audioPassthrough: Boolean,
        val france3Region: String?,
        val france3Regions: List<FranceRegions.Region>,
        val trailerAutoplay: Boolean,
        val trailerSound: Boolean,
        val trailerDelaySeconds: Int,
        val previewHandoff: Boolean,
        val mergeChannels: Boolean,
        val frenchOnly: Boolean,
    )

    private data class Toggles(
        val hideUhd: Boolean,
        val audioPassthrough: Boolean,
        val trailerAutoplay: Boolean,
        val mergeChannels: Boolean,
        val frenchOnly: Boolean,
    )

    /** Réglages ajoutés depuis : son de l'aperçu, fréquence de mise à jour, dernier plantage, filtres des chaînes. */
    private val extras = combine(
        combine(settings.previewVolume, settings.playlistRefresh, lastCrash, ::Triple),
        combine(settings.hideUhd, settings.audioPassthrough, settings.trailerAutoplay, settings.mergeChannels, settings.frenchOnly, ::Toggles),
        combine(settings.france3Region, france3Regions, settings.trailerSound, settings.trailerDelaySeconds, settings.previewHandoff) { region, regions, sound, delay, handoff ->
            listOf(region, regions, sound, delay, handoff)
        },
    ) { (volume, refresh, crash), toggles, more ->
        @Suppress("UNCHECKED_CAST")
        Extras(
            volume, refresh, crash, toggles.hideUhd, toggles.audioPassthrough, more[0] as String?, more[1] as List<FranceRegions.Region>,
            toggles.trailerAutoplay, more[2] as Boolean, more[3] as Int, more[4] as Boolean, toggles.mergeChannels,
            toggles.frenchOnly,
        )
    }

    val state: StateFlow<SettingsUiState> = combine(
        combine(activePlaylist, extras, ::Pair),
        repository.refreshing,
        guideDownloadedAt,
        preferences,
        decoderChoices,
    ) { (active, extra), refreshing, downloadedAt, prefs, decoders ->
        val (playlist, count, hidden) = active
        val proxy = prefs.proxy
        SettingsUiState(
            loaded = true,
            playlist = playlist,
            playlistCount = count,
            refreshing = playlist != null && playlist.id in refreshing,
            autoQuality = prefs.autoQuality,
            tmdbKeySaved = prefs.tmdbKeySaved,
            tmdbBuiltIn = BuildConfig.TMDB_API_KEY.isNotBlank(),
            footballKeySaved = prefs.footballKeySaved,
            footballBuiltIn = BuildConfig.FOOTBALL_API_KEY.isNotBlank(),
            guideDownloadedAt = downloadedAt,
            proxyEnabled = proxy.enabled,
            proxyAddress = proxy.host.takeIf { proxy.enabled && it.isNotBlank() }?.let { "$it:${proxy.port}" },
            version = BuildConfig.VERSION_NAME,
            decoders = decoders,
            gridColumns = prefs.grid,
            dns = prefs.dns,
            hiddenGroups = hidden,
            channelPreview = prefs.channelPreview,
            startOnLastChannel = prefs.startOnLastChannel,
            lowerAdVolume = prefs.lowerAdVolume,
            theme = prefs.theme,
            homeLayout = prefs.homeLayout,
            qualityTarget = prefs.qualityTarget,
            previewVolume = extra.previewVolume,
            playlistRefresh = extra.playlistRefresh,
            lastCrash = extra.crash,
            hideUhd = extra.hideUhd,
            audioPassthrough = extra.audioPassthrough,
            france3Region = extra.france3Region,
            france3Regions = extra.france3Regions,
            mergeChannels = extra.mergeChannels,
            frenchOnly = extra.frenchOnly,
            trailerAutoplay = extra.trailerAutoplay,
            trailerSound = extra.trailerSound,
            trailerDelaySeconds = extra.trailerDelaySeconds,
            previewHandoff = extra.previewHandoff,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** Avancement de la mise à jour de la playlist active (étape, part faite), `null` hors mise à jour ; lu 4 fois par seconde. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val refreshProgress: StateFlow<tv.nextv.core.io.LoadProgress?> = combine(activePlaylist, repository.progress) { (playlist, _, _), progress ->
        playlist?.let { progress[it.id] }
    }
        .sample(250)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Temps qui reste à l'essai quand la playlist active est une playlist d'essai (code d'essai), sinon `null`. */
    val trialRemaining: StateFlow<Long?> = combine(container.settings.activePlaylistId, container.trials.state) { id, trials ->
        trials.received.firstOrNull { it.sourceId == id }?.remainingMillis
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Abonnement de la playlist active si c'est un compte Xtream, demandé au serveur à l'ouverture des réglages (pas pour
     * une playlist d'essai : l'abonnement est celui de la personne qui l'a prêté).
     */
    val account: StateFlow<AccountState?> = activePlaylist
        .map { (playlist, _, _) ->
            playlist?.takeIf { (it.location as? SourceLocation.Remote)?.url?.let(XtreamAccount::parse) != null && !container.trials.isTrial(it.id) }
        }
        .distinctUntilChanged { old, new -> old?.id == new?.id && old?.location == new?.location && old?.mirrors == new?.mirrors }
        .transformLatest { playlist ->
            if (playlist == null) {
                emit(null)
            } else {
                emit(AccountState.Loading)
                emit(container.xtreamApi.accountInfo(playlist)?.let(AccountState::Loaded) ?: AccountState.Unavailable)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Mise à jour de l'application. */
    val update: StateFlow<UpdateState> = container.updater.state

    private val mutableUsbNeedsAccess = MutableStateFlow(false)

    /** Clé USB branchée que l'appli ne peut pas lire (« Accès à tous les fichiers » à donner) : sa musique est ignorée. */
    val usbNeedsAccess: StateFlow<Boolean> = mutableUsbNeedsAccess

    /** Relit la musique des clés USB (branchée ou retirée, autorisation accordée), en arrière-plan. */
    private val vpnApps = MutableStateFlow(emptyList<VpnApp>() to VpnSettings.VPN as VpnSettings?)

    /** VPN de la télé (Réglages › Réseau) : suivi en direct tant que les réglages sont affichés. */
    val vpn: StateFlow<VpnState> = combine(Vpn.active(container.appContext), vpnApps) { active, (apps, settings) -> VpnState(active, apps, settings) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VpnState())

    fun refreshVpnApps() {
        viewModelScope.launch {
            vpnApps.value = withContext(Dispatchers.IO) { Vpn.apps(container.appContext) to Vpn.systemSettings(container.appContext) }
        }
    }

    // --- Recherche automatique du serveur des fournisseurs intégrés (King, Iron, Atlas) : Réglages › Réseau. ---

    private val mutableServerLookup = MutableStateFlow(ServerLookupUi(lines = serverLookupLines()))

    /** Carte « Recherche du serveur » (Réseau) : une ligne par fournisseur suivi, et un essai en cours. */
    val serverLookup: StateFlow<ServerLookupUi> = mutableServerLookup

    private fun serverLookupLines(): List<ServerLookupLine> =
        container.providerHosts.followed.map { provider ->
            ServerLookupLine(
                providerName = provider.defaultName,
                currentServer = provider.servers.firstOrNull()?.let(::hostOf),
                result = container.providerHosts.lastResult(provider),
            )
        }

    /** Adresse d'un serveur sans le `http://` (jamais d'identifiants : ces adresses n'en portent pas). */
    private fun hostOf(server: String): String = server.substringAfter("://").trimEnd('/')

    /**
     * Relance la recherche des serveurs de tous les fournisseurs suivis, à la demande (bouton « Vérifier maintenant »),
     * et affiche le résultat. Une playlist dont le serveur a changé passe sur le nouveau (relue au prochain chargement).
     */
    fun checkServers() {
        if (mutableServerLookup.value.checking) return
        mutableServerLookup.value = mutableServerLookup.value.copy(checking = true)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { container.providerHosts.refresh() }
                for (provider in integratedProviders) runCatching { provider.syncMirrors(container.playlistStore) }
            }
            mutableServerLookup.value = ServerLookupUi(lines = serverLookupLines(), checking = false)
        }
    }

    fun refreshAdPlaces() {
        viewModelScope.launch {
            mutableUsbNeedsAccess.value = withContext(Dispatchers.IO) {
                container.adMusic.refresh()
                usbMusicNeedsAccess(container.appContext)
            }
        }
    }

    /** Page du réseau de la maison pour envoyer de la musique depuis le téléphone, tant qu'elle n'est pas fermée ; `null` sans réseau. */
    fun shareAdMusic(): AdMusicShare? = AdMusicShare.open(container.adMusic)

    /** Clé AudD enregistrée (reconnaissance des morceaux des radios). */
    val auddKeySaved: StateFlow<Boolean> = settings.auddApiKey.map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun saveAuddKey(key: String) {
        viewModelScope.launch { settings.setAuddApiKey(key) }
    }

    fun clearAuddKey() {
        viewModelScope.launch { settings.setAuddApiKey(null) }
    }

    /** Animation des radios (son sans image). */
    val radioVisual: StateFlow<tv.nextv.app.data.settings.RadioVisual> = settings.radioVisual
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), tv.nextv.app.data.settings.RadioVisual.DEFAULT)

    fun setRadioVisual(visual: tv.nextv.app.data.settings.RadioVisual) {
        viewModelScope.launch { settings.setRadioVisual(visual) }
    }

    /** Pendant les pubs : mode, radio choisie, morceaux sur l'appareil. */
    val adSound: StateFlow<AdSoundUi> = combine(settings.adSound, settings.adRadio, container.adMusic.count, settings.adMusicLevel) { mode, radio, tracks, level ->
        AdSoundUi(mode, AdRadios.of(radio).name, tracks, AdRadios.of(radio).key, level)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AdSoundUi())

    /** Son baissé, puis une radio, puis la musique de l'appareil. */
    fun cycleAdSound() {
        viewModelScope.launch {
            val modes = listOf(AdSound.LOWER, AdSound.RADIO, AdSound.MUSIC)
            val next = modes[(modes.indexOf(settings.adSound.first()).coerceAtLeast(0) + 1) % modes.size]
            settings.setAdSound(next)
            withContext(Dispatchers.IO) { container.adMusic.refresh() }
        }
    }

    /** Volume de la musique des pubs : niveau suivant (10, 20, 35, 60 %, puis 10 %). */
    fun cycleAdMusicLevel() {
        viewModelScope.launch { settings.setAdMusicLevel(tv.nextv.app.data.settings.AdMusicLevel.next(settings.adMusicLevel.first())) }
    }

    /** Radio choisie dans la liste (Radio France et Web radios). */
    fun setAdRadio(key: String) {
        viewModelScope.launch { settings.setAdRadio(AdRadios.of(key).key) }
    }

    /** Supprime la musique envoyée depuis le téléphone. */
    fun deleteAdMusic() {
        viewModelScope.launch(Dispatchers.IO) { container.adMusic.deleteUploads() }
    }

    fun checkUpdate() = container.updater.check()

    fun installUpdate(release: AppRelease) = container.updater.install(release)

    fun installPermissionIntent(): Intent? = container.updater.permissionIntent()

    /** Résultats des actualisations de la playlist active. */
    val refreshEvents: Flow<RefreshController.Event> = container.refreshController.events
        .filter { it.sourceId == state.value.playlist?.id }

    fun refreshPlaylist() {
        state.value.playlist?.let { container.refreshController.refresh(it.id) }
    }

    private val mutableOutline = MutableStateFlow<OutlineState>(OutlineState.Idle)

    /** Envoi de la liste de la playlist active pour analyse. */
    val outline: StateFlow<OutlineState> = mutableOutline

    /** Envoie la liste de la playlist active (noms et catégories, sans adresse ni identifiant) et donne son code. */
    fun sendPlaylistOutline() {
        val playlist = state.value.playlist ?: return
        if (mutableOutline.value == OutlineState.Sending) return
        mutableOutline.value = OutlineState.Sending
        viewModelScope.launch {
            // Playlist d'essai : prêtée, sa liste n'est pas envoyée (la carte n'est pas affichée).
            if (container.trials.isTrial(playlist.id)) {
                mutableOutline.value = OutlineState.Idle
                return@launch
            }
            mutableOutline.value = try {
                val sent = container.playlistOutlineSender.send(playlist, repository.credentialsFor(playlist.id))
                OutlineState.Sent(PlaylistOutline.display(sent.code), sent.entries)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                container.logger.warn("Settings", "Liste de la playlist non envoyée : ${e.javaClass.simpleName}")
                OutlineState.Failed
            }
        }
    }

    /** Retélécharge le guide même s'il est récent. */
    fun refreshGuide() {
        state.value.playlist?.let { container.refreshController.refreshEpg(it.id, force = true) }
    }

    fun setHideUhd(enabled: Boolean) {
        viewModelScope.launch { settings.setHideUhd(enabled) }
    }

    fun setAudioPassthrough(enabled: Boolean) {
        viewModelScope.launch { settings.setAudioPassthrough(enabled) }
    }

    fun setFrance3Region(region: String?) {
        viewModelScope.launch { settings.setFrance3Region(region) }
    }

    fun setMergeChannels(enabled: Boolean) {
        viewModelScope.launch { settings.setMergeChannels(enabled) }
    }

    fun setFrenchOnly(enabled: Boolean) {
        viewModelScope.launch { settings.setFrenchOnly(enabled) }
    }

    fun setAutoQuality(enabled: Boolean) {
        viewModelScope.launch { settings.setAutoQuality(enabled) }
    }

    /** Passe au décodeur suivant pour ce codec : automatique, puis chaque décodeur proposé. */
    fun cycleDecoder(mimeType: String) {
        val choice = state.value.decoders.firstOrNull { it.mimeType == mimeType } ?: return
        val values = listOf<String?>(null) + choice.options.map { it.name }
        val next = values[(values.indexOf(choice.selected).coerceAtLeast(0) + 1) % values.size]
        viewModelScope.launch { settings.setPreferredDecoder(mimeType, next) }
    }

    /** Passe au résolveur suivant : système, Quad9, Cloudflare, Google. */
    fun cycleDns() {
        val values = DnsProvider.entries
        val next = values[(values.indexOf(state.value.dns) + 1) % values.size]
        viewModelScope.launch { settings.setDnsProvider(next) }
    }

    /** Page « Télés reliées ». */
    val tvLink = TvLinkController(viewModelScope, container.tvSync)

    /** Contenu du fichier de sauvegarde. */
    suspend fun exportBackup(): String = container.backup.export()

    /** @throws tv.nextv.core.backup.BackupFormatException si ce n'est pas une sauvegarde NexTV. */
    suspend fun restoreBackup(text: String): RestoreResult = container.backup.restore(text)

    /** Son de l'aperçu suivant : coupé, faible, moyen. */
    fun cyclePreviewVolume() {
        val values = PreviewVolume.entries
        val next = values[(values.indexOf(state.value.previewVolume) + 1) % values.size]
        viewModelScope.launch { settings.setPreviewVolume(next) }
    }

    /** Fréquence de mise à jour suivante : à chaque démarrage, 12 h, 24 h, 2 à 7 jours. */
    fun cyclePlaylistRefresh() {
        val values = PlaylistRefresh.entries
        val next = values[(values.indexOf(state.value.playlistRefresh) + 1) % values.size]
        viewModelScope.launch { settings.setPlaylistRefresh(next) }
    }

    fun clearCrash() {
        container.crashLog?.clear()
        lastCrash.value = null
    }

    fun cycleQualityTarget() {
        val values = QualityTarget.entries
        val next = values[(values.indexOf(state.value.qualityTarget) + 1) % values.size]
        viewModelScope.launch { settings.setQualityTarget(next) }
    }

    /** Chaînes de l'accueil en mosaïque ou en liste. */
    fun toggleChannelList() {
        val grid = state.value.gridColumns
        viewModelScope.launch { settings.setGridColumns(grid.copy(channelList = !grid.channelList)) }
    }

    fun setLowerAdVolume(enabled: Boolean) {
        viewModelScope.launch { settings.setLowerAdVolume(enabled) }
    }

    /** Écran pendant les pubs (programme, foot, radio, météo autour de la pub en petit). */
    val adScreen: StateFlow<Boolean> = settings.adScreen.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setAdScreen(enabled: Boolean) {
        viewModelScope.launch { settings.setAdScreen(enabled) }
    }

    /** Ville de la météo de l'écran des pubs. */
    val weatherPlace: StateFlow<tv.nextv.core.weather.WeatherPlace?> =
        settings.weatherPlace.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Villes trouvées pour [name] ; `null` : service injoignable. */
    suspend fun searchWeatherPlaces(name: String): List<tv.nextv.core.weather.WeatherPlace>? = container.weather.search(name)

    fun setWeatherPlace(place: tv.nextv.core.weather.WeatherPlace) {
        viewModelScope.launch { settings.setWeatherPlace(place) }
    }

    fun setStartOnLastChannel(enabled: Boolean) {
        viewModelScope.launch { settings.setStartOnLastChannel(enabled) }
    }

    /** Rubriques Foot et MMA affichées à l'accueil. */
    /** Marges de l'écran (en %), et le passage à la valeur suivante : 0, 2, 3, 4, 5, 6, puis 0. */
    val screenMargin: StateFlow<Int> = settings.screenMargin.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    fun cycleScreenMargin() {
        val next = SCREEN_MARGINS.firstOrNull { it > screenMargin.value } ?: 0
        viewModelScope.launch { settings.setScreenMargin(next) }
    }

    val sportSections: StateFlow<SportSections> = combine(settings.footballSection, settings.mmaSection, ::SportSections)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportSections())

    fun setFootballSection(enabled: Boolean) {
        viewModelScope.launch { settings.setFootballSection(enabled) }
    }

    fun setMmaSection(enabled: Boolean) {
        viewModelScope.launch { settings.setMmaSection(enabled) }
    }

    fun setChannelPreview(enabled: Boolean) {
        viewModelScope.launch { settings.setChannelPreview(enabled) }
    }

    fun setPreviewHandoff(enabled: Boolean) {
        viewModelScope.launch { settings.setPreviewHandoff(enabled) }
    }

    fun setTrailerAutoplay(enabled: Boolean) {
        viewModelScope.launch { settings.setTrailerAutoplay(enabled) }
    }

    fun setTrailerSound(enabled: Boolean) {
        viewModelScope.launch { settings.setTrailerSound(enabled) }
    }

    fun cycleTrailerDelay() {
        viewModelScope.launch { settings.cycleTrailerDelay() }
    }


    fun saveFootballKey(key: String) {
        viewModelScope.launch { settings.setFootballApiKey(key) }
    }

    fun clearFootballKey() {
        viewModelScope.launch { settings.setFootballApiKey(null) }
    }

    fun saveTmdbKey(key: String) {
        viewModelScope.launch { settings.setTmdbApiKey(key) }
    }

    fun clearTmdbKey() {
        viewModelScope.launch { settings.setTmdbApiKey(null) }
    }
}

/** Écran du système qui accorde l'accès aux clés USB (« Accès à tous les fichiers »), s'il existe. */
fun SettingsViewModel.allFilesAccess(context: android.content.Context): List<android.content.Intent> = allFilesAccessIntents(context)

/**
 * Pendant les pubs (Réglages › Son) : son baissé, radio ou musique de l'appareil.
 * @property radio nom de la radio choisie ; @property tracks morceaux de musique sur l'appareil.
 */
data class AdSoundUi(
    val mode: String = AdSound.LOWER,
    val radio: String = AdRadios.all.first().name,
    val tracks: Int = 0,
    /** Clé de la radio choisie (voir AdRadios). */
    val radioKey: String = AdRadios.all.first().key,
    /** Volume de la musique, en pourcentage (voir AdMusicLevel). */
    val level: Int = tv.nextv.app.data.settings.AdMusicLevel.DEFAULT,
)

/** Valeurs proposées pour les marges de l'écran (en %). */
internal val SCREEN_MARGINS = listOf(0, 2, 3, 4, 5, 6)
