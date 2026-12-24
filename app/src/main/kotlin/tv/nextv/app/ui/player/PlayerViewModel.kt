package tv.nextv.app.ui.player

import tv.nextv.app.data.settings.AdSound
import tv.nextv.app.player.AdRadios
import android.content.Context
import android.net.wifi.WifiManager
import androidx.annotation.OptIn
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import android.os.SystemClock
import tv.nextv.core.catalog.ContentClassifier
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.stream.StillPicture
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.app.player.AdVolumeControl
import tv.nextv.app.player.CodecFailure
import tv.nextv.app.player.HandoffMiss
import tv.nextv.app.player.VlcPlayback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.nextv.app.player.describeCodecFailure
import androidx.media3.common.C
import androidx.media3.common.Player
import tv.nextv.app.AppContainer
import tv.nextv.app.ui.football.eventMatchOnAir
import tv.nextv.app.R
import tv.nextv.app.data.db.ChannelEntity
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.data.db.GroupRow
import tv.nextv.app.data.db.ProgrammeEntity
import tv.nextv.app.data.db.providerId
import tv.nextv.app.data.db.displayTitle
import tv.nextv.app.data.settings.AspectMode
import tv.nextv.app.player.PlaybackRequest
import tv.nextv.app.player.toStream
import tv.nextv.app.player.describeAccountRefusal
import tv.nextv.app.player.describePlaybackError
import tv.nextv.app.player.refusalStatus
import tv.nextv.app.ui.common.describe
import tv.nextv.app.ui.home.Category
import tv.nextv.core.audio.NowPlaying
import tv.nextv.core.epg.Rebroadcast
import tv.nextv.core.football.Broadcast
import tv.nextv.core.football.BroadcastFinder
import tv.nextv.core.football.FootballDataResult
import tv.nextv.core.football.FootballMatches
import tv.nextv.core.football.MatchStatus
import tv.nextv.core.football.ScheduledMatch
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamFormat
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.model.StreamSupport
import tv.nextv.core.net.DnsProvider
import tv.nextv.core.net.RequestPurpose
import tv.nextv.core.source.Mirrors
import tv.nextv.core.stream.QualityTarget

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(
    private val container: AppContainer,
    private val handle: SavedStateHandle,
    context: Context,
) : ViewModel() {

    /** Contexte de l'application : ce modèle survit à l'activité, qu'il ne doit pas retenir. */
    private val context: Context = context.applicationContext

    private var channelId: Long = checkNotNull(handle.get<Long>(ARG_CHANNEL_ID))

    /** Un zapping à la fois (voir [zap]). Déclaré avant `init`. */
    private val zapLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Chaîne ouverte depuis les favoris (accueil, guide ou menu des chaînes) : « Retour » ouvre le menu sur les
     * favoris et haut/bas zappe dans les favoris. Déclaré avant `init` (utilisé par `load()`).
     */
    private var fromFavorites: Boolean = handle.get<Boolean>(ARG_FAVORITES) ?: false

    /**
     * Catégorie d'où la chaîne a été ouverte (accueil, guide ou menu des chaînes ; `""` : sans groupe) : haut/bas
     * zappe dans cette catégorie, en boucle. `null` : ouverte depuis « Toutes les chaînes », une recherche… : haut/bas
     * parcourt toutes les chaînes.
     */
    private var zapGroup: String? = handle.get<String>(ARG_GROUP)

    private val resources = context.resources

    /** Chaîne, version et flux en cours, partagés par les parties du lecteur. */
    private val session = PlaybackSession()

    private val mutableState = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = mutableState.asStateFlow()

    private val sourceId = MutableStateFlow<Long?>(null)

    /**
     * Match dont les chaînes se suivent au zapping (▲ ▼), choisi dans la section Foot ou dans le menu des chaînes ; à
     * défaut, le match en direct sur la chaîne regardée ([activeMatch]).
     */
    private var zapMatch: MenuMatch? = container.pendingMatch.value?.takeIf { channelId in it.channelIds }
        .also { container.pendingMatch.value = null }

    // Menu des chaînes (« Retour ») : catégories (dont les matchs en direct), liste, programme de la chaîne sélectionnée.
    private val channelMenu = ChannelMenuController(
        container, viewModelScope, sourceId,
        watchingMatch = mutableState.map { it.match != null }.distinctUntilChanged(),
    )

    init {
        zapMatch?.let(channelMenu::pin)
    }

    /** Matchs en direct (catégories en tête du menu des chaînes) et chaînes de celui affiché. */
    val menuMatches: StateFlow<List<MenuMatch>> = channelMenu.matches
    val menuMatchRows: StateFlow<MatchRows?> = channelMenu.matchRows
    val menu: StateFlow<ChannelMenuState> = channelMenu.menu
    val programmeSheet: StateFlow<ProgrammeSheetState?> = channelMenu.programmeSheet
    val menuProgramme: StateFlow<MenuProgramme?> = channelMenu.menuProgramme
    val menuGroups: StateFlow<List<GroupRow>> = channelMenu.groups
    val menuChannels: Flow<PagingData<MenuChannel>> = channelMenu.channels
    val menuFavorites: StateFlow<List<ChannelListRow>> = channelMenu.favorites

    /** Chaîne sélectionnée dans le menu : son programme s'affiche à côté. */
    fun focusMenuChannel(row: ChannelListRow) = channelMenu.focus(row)

    private var resumeOnStart = true

    /** Moteur VLC (son ou image que le lecteur de l'appli ne sait pas lire), pour le titre en cours. */
    private var vlc: VlcPlayback? = null
    private val mutableVlc = MutableStateFlow<VlcPlayback?>(null)
    val vlcPlayback: StateFlow<VlcPlayback?> = mutableVlc.asStateFlow()

    /** VLC déjà essayé pour ce titre (pas de nouvel essai s'il échoue lui aussi). */
    private var vlcTried = false

    /** Lecteur qui lit : celui de l'appli, ou le moteur VLC. */
    private fun currentPlayer(): Player? = vlc?.player ?: engine.current
    private var multicastLock: WifiManager.MulticastLock? = null
    private var loadJob: Job? = null

    // Tout ce dont se servent l'ouverture de la chaîne et les surveillances lancées à la création (bloc `init`,
    // plus bas) est déclaré ici, au-dessus : une propriété déclarée après lui serait encore vide à ce moment-là.

    /** Écran du lecteur affiché (ni veille, ni autre application au premier plan). */
    private val started = MutableStateFlow(false)

    /**
     * Ce lecteur est compté dans `AppContainer.playbackActive` : il lit, ou garde son flux ouvert. Un direct fermé en
     * quittant l'écran (touche Accueil vers le lanceur NixTV Home, veille) ne l'est plus : le lanceur peut alors
     * montrer ses aperçus, même si le lecteur reste derrière, prêt à reprendre au retour.
     */
    private var countedActive = false

    private fun markActive(active: Boolean) {
        if (active == countedActive) return
        countedActive = active
        container.playerActive(active)
    }

    /** Reprise de la lecture au retour sur l'écran, pas encore faite ([onStart]). */
    private var launcherWait: Job? = null

    /** L'écran a déjà été affiché : ensuite, « pas affiché » veut dire quitté (et non pas encore ouvert). */
    private var shownOnce = false

    /** Flux à ouvrir au retour sur l'écran (son ouverture est arrivée pendant qu'il était quitté) : repli HLS ou non. */
    private var startWhenShown: Boolean? = null

    /** Relances du direct interrompu : combien, et après quelle attente. */
    private val liveRetries = LiveRetries()
    private var liveRetryJob: Job? = null

    /**
     * Écran d'attente du fournisseur à la place de la chaîne (« momentanément indisponible » d'Atlas, en FHD, quand la HD
     * jouait : 9/12/2026) : le flux joue sans erreur mais ne montre pas la chaîne → autre version, puis chaîne suivante du
     * match ([onWaitingScreen]).
     */
    private val stillPicture = StillPicture(AdVolumeControl.FRAME_WIDTH, AdVolumeControl.FRAME_HEIGHT, container.waitingCards)
    private var liveStableJob: Job? = null

    /** Direct figé sans erreur (plus d'images ni de position depuis 20 s) : rouvert comme une coupure. */
    private val liveStall = LiveStallWatch()

    /**
     * Match regardé sur plusieurs chaînes : celles essayées sans qu'aucune image n'arrive, depuis le dernier choix de
     * l'utilisateur. La suivante du match est ouverte toute seule ([nextMatchChannel]).
     */
    private val matchChannelsFailed = HashSet<Long>()
    private var matchStartJob: Job? = null

    /** Écran d'attente montré par chaque chaîne du match depuis le dernier choix de l'utilisateur ([StillPicture.card]). */
    private val matchWaitingScreens = LinkedHashMap<Long, String?>()

    /** Écrans d'attente vus sur deux versions d'une même chaîne : inutile d'essayer les autres versions des chaînes suivantes. */
    private val wholeChannelScreens = HashSet<String>()

    /** Chaîne choisie en dernier par l'utilisateur, d'où part la recherche dans les chaînes du match. */
    private var searchedFrom = channelId

    /** Sens de la recherche : celui du dernier zapping (▲ ne doit pas ramener à la chaîne qu'on vient de quitter). */
    private var matchDirection = 1

    /** Chaînes quittées par le lecteur sur un écran d'attente ; la dernière, et quand. */
    private val leftOnWaitingScreen = HashSet<Long>()
    private var lastLeftOnWaitingScreen: Pair<Long, Long>? = null

    /** On reste sur la chaîne malgré son écran d'attente : l'utilisateur y est revenu, ou aucune autre ne montre d'image. */
    private var stayOnWaitingScreen = false

    /** Dernière ouverture du flux en cours ([reopenWaitingScreen]). */
    private var openedAt = 0L

    /** Message montré avec la prochaine chaîne ouverte (bascule automatique vers une autre chaîne du match). */
    private var nextLoadNotice: String? = null

    /** Direct fermé en quittant l'écran (veille, autre application) : à rouvrir au retour. */
    private var reopenLiveOnStart = false

    /** Arrêt programmé (options) : heure de l'arrêt, gardée d'une chaîne à l'autre. */
    val sleepAt: MutableStateFlow<Long?> = container.sleepAt

    /** Qualité visée (réglage commun à toutes les chaînes), modifiable depuis les options. */
    val qualityTarget: StateFlow<QualityTarget> = container.settings.qualityTarget
        .stateIn(viewModelScope, SharingStarted.Eagerly, QualityTarget.BEST)

    /** Animation des radios (son sans image), à la place de l'écran noir. */
    val radioVisual: StateFlow<tv.nextv.app.data.settings.RadioVisual> = container.settings.radioVisual
        .stateIn(viewModelScope, SharingStarted.Eagerly, tv.nextv.app.data.settings.RadioVisual.DEFAULT)

    /** Animation des radios choisie dans les options du lecteur (enregistrée pour toutes les radios). */
    fun setRadioVisual(visual: tv.nextv.app.data.settings.RadioVisual) {
        viewModelScope.launch { container.settings.setRadioVisual(visual) }
    }

    /** Spectre du son pour l'animation des radios (commun aux lecteurs de l'appli). */
    val spectrum: tv.nextv.core.audio.SpectrumAnalyzer get() = container.playerFactory.spectrum

    /** Format de l'image (réglage commun à toutes les lectures). */
    val aspectMode: StateFlow<AspectMode> = container.settings.aspectMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, AspectMode.FIT)

    /** Dernier serveur qui a répondu (racine), par playlist : les chaînes suivantes commencent par lui. */
    private val workingServers = HashMap<Long, String>()

    /** Serveurs des fournisseurs essayés pour la chaîne en cours (plusieurs : playlists réunies), par playlist. */
    private val providerServers = HashMap<Long, List<String>>()

    /** Serveurs déjà essayés pour la chaîne en cours (remis à zéro quand un flux joue ou à un choix de l'utilisateur). */
    private val serversTried = mutableSetOf<String>()

    /**
     * DNS de secours ([checkOtherDns]) : serveurs déjà vérifiés dans cet écran, et serveurs qui y ont joué (leur adresse
     * est bonne, rien à vérifier).
     */
    private val dnsChecked = mutableSetOf<String>()
    private val hostsPlayed = mutableSetOf<String>()
    private var dnsJob: Job? = null

    // Lecteur ExoPlayer : lecture, pistes, infos techniques (lu aussi par les tests).
    internal val engine: PlayerEngine = PlayerEngine(
        container = container,
        scope = viewModelScope,
        state = mutableState,
        resources = resources,
        events = object : PlayerEngine.Events {
            override fun onBuffering() {
                // Pause, différé, retour en arrière : chargements voulus, pas une connexion qui faiblit.
                if (delayed.recording || state.value.paused || state.value.liveDelayMs > 0) return
                quality.onBufferingStarted()
            }
            override fun onReady() {
                session.retryAfterPreview = false
                serversTried.clear()
                session.request?.let(::hostOf)?.let(hostsPlayed::add)
                quality.onReady()
                rememberServer()
                liveIsPlaying()
            }
            override fun onEnded() = this@PlayerViewModel.onEnded()
            override fun onError(error: PlaybackException) = handleError(error)

            // Aperçu repris : le changement d'écran n'est pas une connexion qui faiblit.
            override fun onContinued() = quality.onUserRestart()
        },
    )
    val player: StateFlow<ExoPlayer?> = engine.player

    // Pause, différé, replay, sauts et avance rapide.
    private val delayed: DelayedPlaybackController = DelayedPlaybackController(
        container = container,
        context = context,
        scope = viewModelScope,
        state = mutableState,
        session = session,
        engine = engine,
        handle = handle,
        host = object : DelayedPlaybackController.Host {
            override fun start(forceHls: Boolean) = this@PlayerViewModel.start(forceHls)
            override fun reload() = load(channelId)
            override suspend fun refreshProgrammes() = this@PlayerViewModel.refreshProgrammes()
            override fun showPlaylist(sourceId: Long) {
                this@PlayerViewModel.sourceId.value = sourceId
            }

            override fun restartedByUser() {
                quality.onUserRestart()
            }
        },
    )

    // Qualité automatique (versions SD, HD, FHD, 4K d'une même chaîne).
    private val quality: AutoQualityController = AutoQualityController(
        container = container,
        scope = viewModelScope,
        state = mutableState,
        session = session,
        resources = resources,
        host = object : AutoQualityController.Host {
            override suspend fun playVariant(variant: ChannelEntity, notice: String?) = this@PlayerViewModel.playVariant(variant, notice)
        },
    )

    // Reprise de lecture des films et épisodes.
    private val resume = ResumeController(
        container = container,
        scope = viewModelScope,
        state = mutableState,
        session = session,
        initialMode = handle.get<String>(ARG_RESUME) ?: RESUME_ASK,
        player = { currentPlayer() },
        host = object : ResumeController.Host {
            override suspend fun playVariant(variant: ChannelEntity) = this@PlayerViewModel.playVariant(variant, notice = null)
            override fun load(id: Long) = this@PlayerViewModel.load(id)
        },
    )

    /** Passages de la surveillance depuis la dernière sauvegarde de ce que « baisser le son des pubs » a appris. */
    private var adMarksChecks = 0

    /** Musique pendant les pubs (réglage « Pendant les pubs ») : radio ou morceaux de l'appareil, à la place du son baissé. */
    private val adMusic = tv.nextv.app.player.AdMusicPlayer(context.applicationContext)
    private var adSoundMode = AdSound.LOWER
    private var adRadioKey: String? = null

    /** Écran pendant les pubs (réglage, activé d'office). */
    private var adScreenEnabled = true

    /** Morceau en cours de la radio des pubs (services des radios), relu tant qu'elle joue. */
    private val adRadioTitles = RadioTitleService({ container.httpClients.client(tv.nextv.core.net.RequestPurpose.METADATA) }, container.logger)
    private var adTrackJob: kotlinx.coroutines.Job? = null

    /** Écran pendant les pubs : programme, matchs, radio et météo autour de la pub réduite dans un coin. */
    private val adBoard = AdBoardController(
        scope = viewModelScope,
        container = container,
        state = mutableState,
        programmes = {
            val current = session.channel
            if (current == null || current.kind != ContentKind.LIVE.name) {
                emptyList()
            } else {
                container.programmeDao.upcoming(current.id, System.currentTimeMillis(), limit = 2)
            }
        },
    )

    /** Son de la radio des pubs, pour les barres de l'écran des pubs. */
    val adMusicSpectrum: tv.nextv.core.audio.SpectrumAnalyzer get() = adMusic.spectrum

    init {
        // Attention : rien de ce qui est déclaré plus bas dans la classe n'est encore prêt ici.
        // Pendant les pubs : son baissé, radio ou musique de l'appareil (réglages, suivis pendant la lecture).
        viewModelScope.launch { container.settings.adSound.collect { adSoundMode = it } }
        viewModelScope.launch { container.settings.adRadio.collect { adRadioKey = it } }
        viewModelScope.launch { container.settings.adMusicLevel.collect { adMusic.level = it / 100f } }
        viewModelScope.launch { container.settings.adScreen.collect { adScreenEnabled = it } }
        viewModelScope.launch { channelMenu.matches.collect { updateMatchPosition() } }
        // Lecteur ouvert : les actualisations automatiques de la playlist et du guide attendent sa fermeture.
        container.playerOpened()
        // Et il va lire : plus d'aperçu du lanceur NixTV Home (une seule connexion par abonnement).
        markActive(true)
        // Chaîne ouverte depuis l'accueil : aucune catégorie choisie dans le menu des chaînes pour l'instant.
        container.lastLiveCategory.value = null
        // Chaîne ouverte depuis son aperçu : son image et son son continuent tout de suite, pendant le chargement.
        engine.showPreviewHandoff(channelId)
        load(channelId)
        // Ces surveillances s'arrêtent quand l'écran n'est plus affiché (veille, autre application).
        viewModelScope.launch {
            while (true) {
                awaitStarted()
                refreshProgrammes()
                // Match en cours dans le bandeau : score relu plus souvent (un but s'affiche vite).
                delay(if (state.value.match?.live == true) MATCH_REFRESH_MILLIS else PROGRAMME_REFRESH_MILLIS)
            }
        }
        // Surveillance de la lecture (2 fois par seconde) : blocage, images perdues, retour à une meilleure qualité.
        viewModelScope.launch {
            while (true) {
                delay(QUALITY_CHECK_MILLIS)
                awaitStarted()
                delayed.updateWatchedAt()
                // Épisode : le suivant est proposé 40 s avant la fin.
                resume.checkUpNext()
                if (vlc == null) engine.updateAdCues()
                checkLiveStall()
                val adMuted = engine.adVolume.enabled && engine.adVolume.attenuating
                updateAdMusic(adMuted)
                // Écran pendant les pubs : direct lu par le lecteur de l'appli, avec une image (pas une radio), sans erreur.
                val shown = state.value
                adBoard.update(
                    open = adMuted && adScreenEnabled && shown.isLive && delayed.replay == null && vlc == null && shown.error == null && !shown.audioOnly,
                    channelName = shown.channelName,
                    channelVersion = shown.channelVersion,
                    music = adBoardMusic(),
                    cueRemainingMillis = if (adMuted) engine.adCueRemainingMillis() else null,
                )
                val adWatch = if (vlc == null) engine.adVolume.watch() else null
                val adDetails = if (vlc == null) engine.adDetails() else null
                if (state.value.adMuted != adMuted || state.value.adWatch != adWatch || state.value.adDetails != adDetails) {
                    mutableState.update { it.copy(adMuted = adMuted, adWatch = adWatch, adDetails = adDetails) }
                }
                val picture = if (vlc == null && liveRetries.hasPlayed) stillPicture.status(SystemClock.elapsedRealtime()) else null
                if (state.value.picture != picture) mutableState.update { it.copy(picture = picture) }
                // Logo de la chaîne appris pendant cette lecture : gardé chaque minute, pas seulement à la sortie.
                if (++adMarksChecks >= AD_MARKS_SAVE_CHECKS) {
                    adMarksChecks = 0
                    engine.saveAdMarks()
                }
                val dropped = engine.newDroppedFrames()
                // Pause ou différé : changer de version ramènerait au direct. Moteur VLC : le lecteur de l'appli est arrêté.
                if (vlc != null || delayed.recording || state.value.paused || state.value.liveDelayMs > 0) continue
                quality.check(dropped)
                reopenWaitingScreen()
            }
        }
        // Message du bandeau (« Connexion lente : passage en HD », serveur de secours…) : effacé au bout de quelques
        // secondes (il restait affiché jusqu'à la chaîne suivante).
        viewModelScope.launch {
            mutableState.map { it.qualityNotice }.distinctUntilChanged().collectLatest { notice ->
                if (notice == null) return@collectLatest
                delay(QUALITY_NOTICE_MILLIS)
                mutableState.update { if (it.qualityNotice == notice) it.copy(qualityNotice = null) else it }
            }
        }
        // Son illisible par le lecteur de l'appli (ou introuvable dans un film) : le moteur VLC prend la suite.
        viewModelScope.launch {
            mutableState.map { it.audioProblem to it.isLive }.distinctUntilChanged().collect { (problem, live) ->
                if (problem == AudioProblem.UNSUPPORTED || (problem == AudioProblem.NO_TRACK && !live)) switchToVlc()
            }
        }
        // Film ou épisode dont le nom n'annonce pas de qualité : la taille de l'image lue donne son badge.
        viewModelScope.launch {
            mutableState.map { it.info.width to it.info.height }.distinctUntilChanged().collect { (width, height) ->
                val playing = session.playing ?: return@collect
                if (width == null && height == null) return@collect
                runCatching {
                    if (container.measuredQualities.recordPlayback(playing, width, height)) {
                        session.playing = playing.copy(quality = StreamQuality.fromSize(width, height)?.name)
                    }
                }
            }
        }
        // Position des films et épisodes, pour la reprise de lecture.
        viewModelScope.launch {
            while (true) {
                delay(PROGRESS_SAVE_MILLIS)
                awaitStarted()
                resume.save()
            }
        }
    }

    private suspend fun awaitStarted() {
        if (!started.value) started.first { it }
    }

    fun selectAudio(choice: TrackChoice) {
        val playback = vlc ?: return engine.selectAudio(choice)
        playback.selectAudio(choice.trackIndex)
        mutableState.update { it.copy(tracks = vlcTracks(playback)) }
    }

    /** [choice] `null` : sous-titres désactivés. */
    fun selectSubtitles(choice: TrackChoice?) {
        val playback = vlc ?: return engine.selectSubtitles(choice)
        playback.selectSubtitles(choice?.trackIndex ?: -1)
        mutableState.update { it.copy(tracks = vlcTracks(playback)) }
    }

    // --- Moteur VLC ---------------------------------------------------------------------------------

    /** Vidéo du direct d'une radio affichée (avec son propre son) : la radio, cachée dessous, est en sourdine. */
    private var radioVideoOn = false

    /**
     * Vidéo du direct d'une radio affichée avec son propre son : celui de la radio est coupé le temps de la vidéo. La
     * radio reste au direct : mise en pause dessous (OK), elle gardait le bandeau affiché (« En pause », « Différé »).
     */
    fun radioVideoShown(shown: Boolean) {
        if (shown == radioVideoOn) return
        radioVideoOn = shown
        mutableState.update { it.copy(radioVideoOnScreen = shown, radioVideoQuality = it.radioVideoQuality.takeIf { shown }) }
        val player = engine.current
        player?.volume = if (shown) 0f else 1f
        if (state.value.paused || state.value.liveDelayMs > 0) {
            backToLive()
        } else if (!shown && player != null && !player.playWhenReady) {
            // Le son de la vidéo (page YouTube) prend la main sur le son : Android met alors la radio en pause
            // (icône de pause au milieu de la vidéo). Vidéo partie : la radio repart, au direct.
            player.seekToDefaultPosition()
            player.playWhenReady = true
        }
    }

    /** Qualité de la vidéo du direct de la radio, lue dans la page YouTube (« hd1080 »). */
    fun radioVideoQuality(quality: String) {
        val label = youtubeQualityLabel(quality) ?: return
        if (label != state.value.radioVideoQuality) mutableState.update { it.copy(radioVideoQuality = label) }
    }

    /** « Lire avec le moteur VLC » (options du lecteur). */
    fun useVlc() {
        vlcTried = false
        switchToVlc()
    }

    /**
     * « Lire avec le lecteur de l'appli » (options, moteur VLC en cours) : retour au lecteur de base, au même
     * endroit (film) ou au direct. Choix de l'utilisateur : VLC n'est plus repris tout seul pour ce titre.
     */
    fun useAppPlayer() {
        val playback = vlc ?: return
        val live = state.value.isLive
        if (!live) session.startPositionMs = playback.player.currentPosition.coerceAtLeast(0)
        releaseVlc()
        vlcTried = true
        container.logger.info(TAG, "Moteur VLC quitté : lecteur de l'appli")
        mutableState.update { it.copy(error = null, audioProblem = null, unsupportedAudio = null, buffering = true) }
        start(session.playingAsHls)
    }

    /**
     * Le moteur VLC lit le titre en cours, au même endroit, dans le même écran : le lecteur de l'appli s'arrête
     * (une seule connexion au fournisseur). @return faux s'il lit déjà, ou s'il a déjà échoué sur ce titre.
     */
    private fun switchToVlc(): Boolean {
        if (vlc != null || vlcTried) return false
        val request = session.request ?: return false
        vlcTried = true
        val live = state.value.isLive
        val position = if (live) 0L else (engine.current?.currentPosition?.takeIf { it > 0 } ?: session.startPositionMs).coerceAtLeast(0)
        container.logger.info(TAG, "Moteur VLC : son ${state.value.unsupportedAudio ?: "?"}, problème ${state.value.audioProblem}")
        val playback = try {
            VlcPlayback(context, vlcListener)
        } catch (e: Throwable) {
            // Bibliothèque absente pour ce processeur : le lecteur de l'appli continue, avec le message habituel.
            container.logger.warn(TAG, "Moteur VLC indisponible", e)
            return false
        }
        engine.stop()
        delayed.stopTimeshift()
        vlc = playback
        mutableVlc.value = playback
        mutableState.update {
            it.copy(engineVlc = true, audioProblem = null, unsupportedAudio = null, error = null, buffering = true, paused = false, tracks = PlayerTracks(emptyList(), emptyList()))
        }
        playback.play(urlWithCredentials(request), request.userAgent, position, film = !state.value.isLive)
        watchVlcFiles()
        return true
    }

    /**
     * Pendant la lecture par VLC : fichiers et connexions ouverts surveillés. Au-delà de 1024, VLC arrête toute l'appli
     * (box Pi 5, 28/11/2026 : « FD_SET: file descriptor 1308 >= FD_SETSIZE 1024 » après 2 min) ; avant ce seuil, VLC est
     * arrêté proprement avec un message, et le détail est noté pour trouver ce qui ne se referme pas.
     */
    private var vlcFilesWatch: Job? = null

    private fun watchVlcFiles() {
        vlcFilesWatch?.cancel()
        vlcFilesWatch = viewModelScope.launch {
            while (vlc != null) {
                delay(VLC_FILES_CHECK_MILLIS)
                val open = withContext(Dispatchers.IO) { java.io.File("/proc/self/fd").list()?.size } ?: continue
                if (open < VLC_FILES_LIMIT) continue
                val detail = withContext(Dispatchers.IO) { runCatching { tv.nextv.app.CrashLog.openFiles() }.getOrNull() }
                container.logger.warn(TAG, "Moteur VLC arrêté : $detail fichiers ouverts (limite de VLC : 1024)")
                releaseVlc()
                mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.player_error_vlc_files)) }
                break
            }
        }
    }

    private fun releaseVlc() {
        vlcFilesWatch?.cancel()
        vlcFilesWatch = null
        val playback = vlc ?: return
        vlc = null
        mutableVlc.value = null
        playback.release()
        mutableState.update { it.copy(engineVlc = false) }
    }

    private val vlcListener = object : VlcPlayback.Listener {
        override fun onPlaying() {
            mutableState.update { it.copy(buffering = false, error = null) }
            // Le direct joue (dans VLC) : il n'est plus « une chaîne de match qui ne montre rien ».
            liveIsPlaying()
        }

        override fun onBuffering(buffering: Boolean) {
            if (state.value.buffering != buffering) mutableState.update { it.copy(buffering = buffering) }
        }

        override fun onEnded() = this@PlayerViewModel.onEnded()

        override fun onError() {
            container.logger.warn(TAG, "Moteur VLC : lecture impossible")
            // Chaîne d'un match illisible même avec VLC : la suivante du match plutôt que le message d'erreur.
            if (nextMatchChannel("moteur VLC")) return
            mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.player_error_vlc)) }
        }

        override fun onTracksChanged() {
            val playback = vlc ?: return
            mutableState.update { it.copy(tracks = vlcTracks(playback)) }
        }
    }

    /** Pistes son et sous-titres lues par VLC, pour le menu des options. */
    private fun vlcTracks(playback: VlcPlayback): PlayerTracks {
        val audio = playback.audioTracks().map { (id, name) -> TrackChoice(-1, id, name, null, id == playback.audioTrack) }
        val subtitles = playback.subtitleTracks().map { (id, name) -> TrackChoice(-1, id, name, null, id == playback.subtitleTrack) }
        return PlayerTracks(audio, subtitles)
    }

    /** Adresse du flux, identifiants compris s'il en faut (le moteur VLC n'a pas l'authentification du lecteur). */
    private fun urlWithCredentials(request: PlaybackRequest): String {
        val credentials = request.credentials ?: return request.stream.url
        return request.stream.url.toHttpUrlOrNull()?.newBuilder()?.username(credentials.username)?.password(credentials.password)?.build()?.toString()
            ?: request.stream.url
    }

    /**
     * Image affichée par le lecteur (réduite, en niveaux de gris), pour « baisser le son des pubs » : le logo de la
     * chaîne, et le changement de plan qui sépare deux pubs.
     */
    fun onVideoFrame(gray: ByteArray) {
        val now = state.value
        if (now.lowerAdVolume) engine.adVolume.frame(gray)
        if (!stillPicture.wants(SystemClock.elapsedRealtime())) return
        if (!now.isLive || delayed.replay != null || vlc != null || now.paused || now.error != null || now.liveDelayMs > 0 ||
            now.audioOnly
        ) {
            // Pause, différé, erreur : l'image arrêtée n'est pas celle du flux. (Un flux qui ne démarre pas ne donne pas
            // d'image : il ne compte pas comme une image fixe.)
            stillPicture.interrupt()
            return
        }
        val shown = session.playing
        val event = stillPicture.frame(gray, SystemClock.elapsedRealtime()) ?: return
        val waitingScreen = stillPicture.card
        viewModelScope.launch {
            // Autre chaîne ou autre version ouverte entre-temps : cette image n'est plus la sienne.
            if (session.playing !== shown) return@launch
            if (event == StillPicture.Event.MOVING) {
                stayOnWaitingScreen = false
                quality.onPictureMoves(shown)
            } else {
                onWaitingScreen(waitingScreen)
            }
        }
    }

    /** Images du lecteur demandées : « baisser le son des pubs », ou recherche d'un écran d'attente ([stillPicture]). */
    val framesWanted: Boolean get() = state.value.lowerAdVolume || stillPicture.wants(SystemClock.elapsedRealtime())

    /**
     * La version en cours montre un écran d'attente du fournisseur, pas la chaîne : une autre version (celle-ci est notée en
     * panne pour la soirée si l'autre montre une image qui bouge), puis la chaîne suivante du match ou du combat. Sans rien
     * d'autre à essayer, retour à la version du départ, et on y reste jusqu'à ce que l'image bouge.
     */
    private fun onWaitingScreen(card: String?) {
        if (!watchingLive || vlc != null || stayOnWaitingScreen) return
        val listed = session.listed ?: return
        val playing = session.playing
        container.logger.info(TAG, "Écran d'attente à la place de la chaîne (${state.value.channelName}, ${playing?.quality ?: "?"})")
        quality.noteStill(playing)
        val severalVersions = quality.waitingVersions >= 2
        if (severalVersions && card != null && matchWaitingScreens[listed.id] == card) wholeChannelScreens += card
        matchWaitingScreens[listed.id] = card
        // Playlists réunies : la même chaîne chez l'autre fournisseur, avant toute autre version et toute autre chaîne du match.
        if (quality.onWaitingScreen(sameQuality = true)) return
        // Deux versions de la chaîne sur un écran d'attente, ou un écran déjà vu sur deux versions d'une autre : la chaîne
        // suivante du match, sans essayer toutes les versions.
        val nextFirst = if (card in wholeChannelScreens) {
            activeMatch(listed)?.let(::searchedInstead)?.any { it != listed.id } == true
        } else {
            severalVersions && untriedMatchChannel(listed.id) != null
        }
        if (!nextFirst && quality.onWaitingScreen()) return
        if (nextMatchChannel("écran d'attente", waitingScreen = true)) return
        stayOnWaitingScreen = true
        quality.returnToFirstVersion()
    }

    /**
     * Resté sur un écran d'attente faute de mieux (combat pas encore commencé) : le flux est rouvert toutes les
     * [WAITING_SCREEN_REOPEN_MILLIS]. Un fournisseur envoie son écran à la place de la chaîne pour toute la connexion : ouverte
     * avant l'heure, elle ne montrerait jamais le combat. Seulement pour un match, une chaîne d'évènement ou l'écran connu du
     * fournisseur : une radio à l'image fixe n'est pas coupée.
     */
    private fun reopenWaitingScreen() {
        if (!stayOnWaitingScreen || !watchingLive || liveRetryJob?.isActive == true || state.value.error != null) return
        if (state.value.picture != StillPicture.Status.WAITING_SCREEN) return
        if (SystemClock.elapsedRealtime() - openedAt < WAITING_SCREEN_REOPEN_MILLIS) return
        val listed = session.listed ?: return
        val providers = stillPicture.card?.let(container.waitingCards::isProviders) == true
        if (!providers && activeMatch(listed) == null && LiveVariants.eventSlot(listed.name) == null) return
        container.logger.info(TAG, "Toujours l'écran d'attente : ${state.value.channelName} rouverte")
        quality.onUserRestart()
        start(forceHls = session.playingAsHls)
    }

    /** Images rapprochées demandées (un silence est en cours) au lieu d'une par seconde. */
    val adFramesWanted: Boolean get() = engine.adVolume.wantsFrames

    /**
     * Musique des pubs : elle monte quand la page de pubs commence (son de la chaîne coupé), s'efface quand le programme
     * reprend. Rien en pause, ni avec le moteur VLC (la détection n'y tourne pas).
     */
    private fun updateAdMusic(adMuted: Boolean) {
        val wanted = adMuted && adSoundMode != AdSound.LOWER && !state.value.paused && vlc == null
        if (wanted && !adMusic.playing) {
            val label: String?
            val source = when (adSoundMode) {
                AdSound.RADIO -> AdRadios.of(adRadioKey).let { radio ->
                    label = radio.name
                    tv.nextv.app.player.AdMusicPlayer.Source.Radio(radio)
                }
                // Morceaux relevés en arrière-plan : lire une clé USB ici pourrait figer l'image (fil principal).
                else -> container.adMusic.knownTracks.takeIf { it.isNotEmpty() }.let { files ->
                    label = files?.let { resources.getString(R.string.player_ad_music_own) }
                    files?.let { tv.nextv.app.player.AdMusicPlayer.Source.Tracks(it) }
                }
            }
            if (source != null) {
                adMusic.start(source)
                mutableState.update { it.copy(adMusic = label) }
                followAdMusicTrack(source)
            }
        } else if (!wanted && adMusic.playing) {
            adMusic.stop()
            followAdMusicTrack(null)
            mutableState.update { it.copy(adMusic = null) }
        }
        // Son de la chaîne coupé (et non baissé) seulement quand la musique joue vraiment.
        engine.adVolume.muteAds = adMusic.playing && !adMusic.failed
    }

    /**
     * Morceau en cours de la musique des pubs, avec ou sans l'écran des pubs : titre donné par le flux de la radio, sinon
     * par son service (Radio France, Nova…) ; nom du fichier pour « votre musique ». Relu toutes les 10 s.
     */
    private fun followAdMusicTrack(source: tv.nextv.app.player.AdMusicPlayer.Source?) {
        adTrackJob?.cancel()
        adTrackJob = null
        if (source == null) {
            if (state.value.adMusicTrack != null) mutableState.update { it.copy(adMusicTrack = null) }
            return
        }
        val service = (source as? tv.nextv.app.player.AdMusicPlayer.Source.Radio)?.let { tv.nextv.core.catalog.InternetRadios.titlesFor(it.radio.name) }
        adTrackJob = viewModelScope.launch {
            while (true) {
                val track = when (source) {
                    is tv.nextv.app.player.AdMusicPlayer.Source.Tracks -> adMusic.currentTrack?.let { NowPlaying(artist = null, title = it) }
                    is tv.nextv.app.player.AdMusicPlayer.Source.Radio -> adMusic.streamTitle?.let { NowPlaying.fromStreamTitle(it) ?: NowPlaying(null, it) }
                        ?: service?.let { adRadioTitles.cached(it) }
                }
                if (state.value.adMusicTrack != track) mutableState.update { it.copy(adMusicTrack = track) }
                delay(AD_TRACK_REFRESH_MILLIS)
            }
        }
    }

    /** Musique jouée pendant la pub et son morceau, pour l'écran des pubs. */
    private fun adBoardMusic(): AdBoardController.Music? {
        if (!adMusic.playing || adMusic.failed) return null
        val name = if (adSoundMode == AdSound.RADIO) AdRadios.of(adRadioKey).name else resources.getString(R.string.player_ad_music_own)
        val track = state.value.adMusicTrack
        return AdBoardController.Music(name, track?.title, track?.artist, track?.cover)
    }

    /**
     * Options › « Ce n'est pas une pub » (ou Retour sur l'écran des pubs) : le son de la chaîne revient tout de suite, la
     * musique s'arrête, l'image reprend tout l'écran.
     */
    fun dismissAdBreak() {
        adBoard.dismiss()
        engine.adVolume.dismissBreak()
        if (adMusic.playing) adMusic.stop()
        followAdMusicTrack(null)
        engine.adVolume.muteAds = false
        mutableState.update { it.copy(adMuted = false, adMusic = null) }
    }

    fun setLowerAdVolume(enabled: Boolean) {
        viewModelScope.launch { container.settings.setLowerAdVolume(enabled) }
    }

    fun setAspectMode(mode: AspectMode) {
        viewModelScope.launch { container.settings.setAspectMode(mode) }
    }

    /**
     * Qualité visée choisie dans les options : enregistrée pour toutes les chaînes, et appliquée tout
     * de suite à celle-ci quand elle existe dans une autre version (sauf en pause, différé ou replay).
     */
    fun setQualityTarget(target: QualityTarget) {
        viewModelScope.launch {
            container.settings.setQualityTarget(target)
            if (delayed.recording || delayed.replay != null || state.value.paused || state.value.liveDelayMs > 0) return@launch
            val primary = session.channel ?: return@launch
            if (quality.changesVersion(target, session.playing?.id)) load(primary.id)
        }
    }

    /**
     * Version du son choisie dans les options (chaînes rassemblées : son normal, Dolby Digital, double audio) :
     * retenue pour cette chaîne, qui repart tout de suite sur une version de ce son (retour au direct après une
     * pause ou un différé). Pendant un replay, elle s'applique à la prochaine ouverture de la chaîne.
     */
    fun setSoundVersion(audio: Int) {
        viewModelScope.launch {
            val primary = session.channel ?: return@launch
            if (primary.kind != ContentKind.LIVE.name) return@launch
            container.settings.rememberChannelSound(primary.sourceId, primary.itemKey, audio)
            if (delayed.replay != null || session.playing?.audio == audio) return@launch
            // Même chaîne, ouverte de la même façon : seule sa version change.
            load(channelId)
        }
    }

    /**
     * Qualité choisie dans les options pour cette chaîne ([key] : nom de StreamQuality, "" version sans mention ;
     * `null` : automatique) : gardée jusqu'à la fermeture de l'application, la chaîne ne change plus de qualité d'elle-même.
     * Elle repart tout de suite sur la version choisie (retour au direct après une pause ou un différé) ; pendant un
     * replay, à la prochaine ouverture de la chaîne.
     */
    fun lockQuality(key: String?) {
        viewModelScope.launch {
            val primary = session.channel ?: return@launch
            if (primary.kind != ContentKind.LIVE.name || primary.variantKey.isEmpty()) return@launch
            val reopen = quality.lock(primary, key, session.playing)
            mutableState.update { it.copy(lockedQuality = key) }
            if (delayed.replay != null || !reopen) return@launch
            load(channelId)
        }
    }

    /**
     * Qualité choisie sur la ligne « Qualité » des options : une version de la chaîne ([key], gardée pour elle), ou
     * une qualité visée pour toutes les chaînes (la version gardée est alors abandonnée).
     */
    fun chooseQuality(target: QualityTarget, key: String?) {
        when {
            key != null -> lockQuality(key)
            state.value.lockedQuality != null -> viewModelScope.launch {
                container.settings.setQualityTarget(target)
                lockQuality(null)
            }
            else -> setQualityTarget(target)
        }
    }

    /** Chaîne regardée juste avant celle-ci (touche « chaîne précédente », ⏪). */
    fun previousChannel() {
        val current = session.listed ?: return
        if (current.kind != ContentKind.LIVE.name) return
        viewModelScope.launch {
            val key = container.settings.recentChannels(current.sourceId).first().firstOrNull { it != current.itemKey } ?: return@launch
            val id = container.channelDao.primaryIdByKey(current.sourceId, key) ?: return@launch
            load(id)
        }
    }

    /**
     * Chaîne suivante (+1) ou précédente (-1), en boucle, dans la liste d'où la chaîne a été ouverte : les favoris, sa
     * catégorie (depuis la première chaîne, « bas » va à la dernière de la catégorie), sinon toutes les chaînes.
     *
     * [held] : répétition d'une touche maintenue, ignorée tant que le zapping d'avant n'est pas fini ; sinon, sur un
     * appareil lent, les répétitions en attente faisaient encore défiler les chaînes après le relâchement.
     */
    fun zap(direction: Int, held: Boolean = false) {
        val listed = session.listed ?: return
        if (listed.kind != ContentKind.LIVE.name) return
        if (held && zapLock.isLocked) return
        // Appuis rapides : traités l'un après l'autre, chacun depuis la chaîne demandée par le précédent, même pas encore
        // chargée (avant, ils partaient tous de celle qui jouait : deux appuis rouvraient la même voisine).
        viewModelScope.launch { zapLock.withLock { zapFrom(listed, direction) } }
    }

    private suspend fun zapFrom(listed: ChannelEntity, direction: Int) {
        val dao = container.channelDao
        val current = session.listed?.takeIf { it.id == channelId } ?: listed.takeIf { it.id == channelId } ?: dao.get(channelId) ?: return
        if (current.kind != ContentKind.LIVE.name) return
        // Match regardé sur plusieurs chaînes : ▲ ▼ passent de l'une à l'autre (la première n'est pas toujours la bonne).
        activeMatch(current)?.takeIf { it.channelIds.size > 1 }?.let { match ->
            val index = match.channelIds.indexOf(current.id)
            val target = match.channelIds[(index + direction + match.channelIds.size) % match.channelIds.size]
            matchDirection = direction
            if (target != current.id) load(target)
            return
        }
        if (fromFavorites) {
            val favorites = dao.observeFavoriteChannels(current.sourceId, System.currentTimeMillis()).first()
            val target = FavoriteZapping.next(favorites, current.itemKey, direction)
            if (target != null) {
                if (target.id != current.id) load(target.id)
                return
            }
            // Chaîne retirée des favoris entre-temps : zapping dans toute la playlist.
        }
        // Catégorie sans autre chaîne lisible (vide entre-temps) : zapping dans toute la playlist.
        val target = zapGroup?.let { neighbourChannel(current, filterGroup = 1, group = it, direction) }
            ?: neighbourChannel(current, filterGroup = 0, group = "", direction)
        if (target != null && target != current.id) load(target)
    }

    /**
     * Chaîne voisine de [current] dans la liste de la catégorie [group] ([filterGroup] 1) ou de « Toutes » (0), dans son
     * ordre (rangé si les chaînes sont rassemblées), en boucle ; `null` si la liste n'a aucune chaîne lisible. Départ :
     * la place de la chaîne en cours dans cette liste (sa version que la liste affiche) ; une chaîne qui n'y est pas
     * (chaîne précédente d'une autre catégorie) part de son rang, la voisine restant dans la liste.
     */
    private suspend fun neighbourChannel(current: ChannelEntity, filterGroup: Int, group: String, direction: Int): Long? {
        val dao = container.channelDao
        val order = current.variantKey.takeIf { it.isNotEmpty() }
            ?.let { dao.listedOrder(current.sourceId, filterGroup, group, it) }
            ?: current.listOrder
        return if (direction > 0) {
            dao.nextChannelId(current.sourceId, filterGroup, group, order) ?: dao.nextChannelId(current.sourceId, filterGroup, group, Int.MIN_VALUE)
        } else {
            dao.previousChannelId(current.sourceId, filterGroup, group, order) ?: dao.previousChannelId(current.sourceId, filterGroup, group, Int.MAX_VALUE)
        }
    }

    fun openMenu() {
        val current = session.listed ?: return
        channelMenu.open(current, fromFavorites)
    }

    /**
     * Match dont les chaînes se suivent au zapping pour la chaîne [current] : celui choisi (section Foot, menu), sinon le
     * match en direct sur cette chaîne ; `null` : zapping habituel.
     */
    private fun activeMatch(current: ChannelEntity): MenuMatch? =
        zapMatch?.takeIf { current.id in it.channelIds } ?: channelMenu.matches.value.firstOrNull { current.id in it.channelIds }

    /** Place de la chaîne regardée parmi celles de son match, pour le bandeau (« Chaîne 2 sur 4 du match »). */
    private fun updateMatchPosition() {
        val current = session.listed
        val match = current?.let(::activeMatch)?.takeIf { it.channelIds.size > 1 }
        val position = match?.let { MatchPosition(it.channelIds.indexOf(current.id) + 1, it.channelIds.size) }
        if (state.value.matchPosition != position) mutableState.update { it.copy(matchPosition = position) }
    }

    fun closeMenu() = channelMenu.close()

    fun selectMenuCategory(category: Category) = channelMenu.selectCategory(category)

    /** Programme en cours (ou le prochain) d'une chaîne du menu, avec sa description. */
    fun showProgramme(row: ChannelListRow) = channelMenu.showProgramme(row)

    fun hideProgramme() = channelMenu.hideProgramme()

    fun playFromMenu(id: Long) {
        // Haut/bas zappe ensuite dans la catégorie du menu où la chaîne a été choisie : un match, les favoris, une
        // catégorie, ou toutes les chaînes.
        val category = channelMenu.menu.value.category
        if (category is Category.Match) {
            zapMatch = channelMenu.matches.value.firstOrNull { it.category.key == category.key }
            zapMatch?.let(channelMenu::pin)
            fromFavorites = false
            handle[ARG_FAVORITES] = false
            zapGroup = null
            handle[ARG_GROUP] = null
            closeMenu()
            matchDirection = 1
            if (id != session.listed?.id) load(id, chosen = true)
            return
        }
        zapMatch = null
        channelMenu.pin(null)
        val favorites = category == Category.Favorites
        // Au retour, l'accueil montre la catégorie où elle a été choisie (et la sélection se pose sur elle).
        container.lastLiveCategory.value = category
        fromFavorites = favorites
        handle[ARG_FAVORITES] = favorites
        zapGroup = (category as? Category.Group)?.title
        handle[ARG_GROUP] = zapGroup
        closeMenu()
        if (id != session.listed?.id) load(id)
    }

    /**
     * @param automatic chaîne ouverte par le lecteur lui-même (bascule vers une autre chaîne du match), pas par l'utilisateur.
     * @param chosen chaîne prise dans la liste du match, et non rencontrée en zappant.
     */
    private fun load(id: Long, automatic: Boolean = false, chosen: Boolean = false) {
        matchStartJob?.cancel()
        dnsJob?.cancel()
        if (!automatic) {
            // Choix de l'utilisateur (zapping, menu…) : toutes les chaînes du match peuvent de nouveau être essayées.
            matchChannelsFailed.clear()
            serversTried.clear()
            providerServers.clear()
            matchWaitingScreens.clear()
            wholeChannelScreens.clear()
            searchedFrom = id
            // Il revient à la chaîne que le lecteur vient de quitter (« le combat commence bientôt ») : il la veut, on y reste.
            stayOnWaitingScreen = (chosen && id in leftOnWaitingScreen) || lastLeftOnWaitingScreen?.let { (left, at) ->
                left == id && SystemClock.elapsedRealtime() - at < BACK_ON_WAITING_SCREEN_MILLIS
            } == true
        }
        // Autre titre (ou nouvel essai) : de nouveau le lecteur de l'appli, VLC seulement s'il le faut.
        releaseVlc()
        vlcTried = false
        resetLiveRetries()
        reopenLiveOnStart = false
        startWhenShown = null
        delayed.beforeLoad(otherChannel = id != channelId)
        // Nouveau titre : les essais après un échec de décodage repartent de zéro.
        codecTries = CodecTries()
        engine.resetExcludedDecoders()
        engine.startZapTimer()
        channelId = id
        handle[ARG_CHANNEL_ID] = id
        loadJob?.cancel()
        loadJob = viewModelScope.launch { loadChannel(id) }
        // Chaîne d'un match qui ne montre toujours rien, sans erreur, quelques secondes après son ouverture (toutes
        // versions et nouveaux essais compris) : la suivante du match (DAZN PPV 1 restait noire pendant que DAZN LALIGA 2
        // diffusait le match, vidéo du 3/12/2026).
        matchStartJob = viewModelScope.launch {
            delay(MATCH_START_TIMEOUT_MILLIS)
            // Moteur VLC en cours (pris pour un format que le lecteur de l'appli ne lit pas) : il a ses propres erreurs.
            if (vlc == null && !liveRetries.hasPlayed && state.value.error == null && started.value) {
                nextMatchChannel("aucune image après ${MATCH_START_TIMEOUT_MILLIS / 1_000} s")
            }
        }
    }

    private suspend fun loadChannel(id: Long) {
        val dao = container.channelDao
        val requested = dao.get(id)
        if (requested == null) {
            engine.stop()
            mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.player_channel_missing)) }
            return
        }
        val isLive = requested.kind == ContentKind.LIVE.name
        // Pour l'affichage et le zapping : la meilleure version de la chaîne.
        val primary = if (isLive && requested.variantKey.isNotEmpty()) dao.primaryOf(requested.sourceId, requested.variantKey) ?: requested else requested
        session.channel = primary
        session.listed = requested
        // Retour à l'accueil : il se place sur la chaîne regardée en dernier.
        if (isLive) container.lastLiveChannel.value = primary.itemKey
        val replayed = delayed.replay
        if (replayed != null && isLive) {
            // Programme encore en cours : « Depuis le début », avec le bandeau du direct. Pas de qualité automatique.
            quality.reset()
            mutableState.update { it.copy(soundVersions = emptyList(), qualityVersions = emptyList(), lockedQuality = null) }
            delayed.playReplay(requested, primary, replayed)
            return
        }
        delayed.playingLive()
        // Chaînes récentes de l'accueil.
        if (isLive) container.settings.addRecentChannel(primary.sourceId, primary.itemKey)
        sourceId.value = primary.sourceId
        val source = container.sourceRepository.getSource(primary.sourceId)

        val startId = quality.prepare(requested, primary, isLive)

        mutableState.update {
            it.copy(
                channelName = primary.displayTitle(),
                channelNumber = primary.channelNumber,
                logoUrl = primary.logoUrl,
                sourceName = source?.name.orEmpty(),
                isLive = isLive,
                now = null,
                next = null,
                match = null,
                error = null,
                qualityNotice = null,
                soundVersions = quality.soundVersions,
                qualityVersions = quality.qualityVersions,
                lockedQuality = quality.lockedQuality,
                buffering = true,
                channelVersion = it.channelVersion + 1,
            )
        }
        refreshProgrammes()
        if (!isLive) mutableState.update { it.copy(vod = resume.vodInfo(requested), upNext = null, upNextSeconds = null) }
        if (isLive) session.startPositionMs = 0
        if (!isLive && resume.handle(requested)) {
            // Question « reprendre / recommencer » : pas d'image attendue avant la réponse.
            if (state.value.resumePrompt != null) engine.cancelZapTimer()
            return
        }
        val firstId = quality.currentChannelId ?: startId
        val variant = if (firstId == requested.id) requested else dao.get(firstId) ?: requested
        playVariant(variant, notice = nextLoadNotice.also { nextLoadNotice = null })
    }

    /** Lance la lecture d'une version précise de la chaîne. */
    private suspend fun playVariant(variant: ChannelEntity, notice: String?) {
        delayed.stopTimeshift()
        session.playing = variant
        quality.rememberWhenStable(variant)
        val stream = variant.toStream()
        mutableState.update {
            it.copy(
                notices = stream.issues.map { issue -> resources.describe(issue) },
                quality = StreamQuality.entries.firstOrNull { q -> q.name == variant.quality }?.label,
                qualityNotice = notice,
                soundVersion = variant.audio,
                error = null,
            )
        }
        if (stream.support == StreamSupport.UNSUPPORTED) {
            engine.stop()
            mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.stream_unsupported)) }
            return
        }
        // Playlists réunies : le compte, l'agent et les serveurs du fournisseur de cette version.
        val source = container.sourceRepository.getSource(variant.providerId)
        mutableState.update { it.copy(provider = source?.name?.takeIf { variant.originId != 0L }) }
        session.serverRoots = source?.let(::serverRootsOf).orEmpty()
        providerServers[variant.providerId] = session.serverRoots
        val url = workingServers[variant.providerId]
            ?.let { root -> stream.url.takeIf { Mirrors.alternatives(it, session.serverRoots).isNotEmpty() }?.let { Mirrors.rewrite(it, root) } }
            ?: stream.url
        session.backupUrls = Mirrors.alternatives(url, session.serverRoots)
        session.request = PlaybackRequest(
            stream = stream.copy(url = url),
            userAgent = source?.userAgent,
            credentials = container.sourceRepository.credentialsFor(variant.providerId),
            credentialsOrigin = (source?.location as? SourceLocation.Remote)?.url,
        )
        if (stream.format == StreamFormat.UDP) acquireMulticastLock() else releaseMulticastLock()
        session.triedHlsFallback = false
        start(forceHls = false)
    }

    private suspend fun refreshProgrammes() {
        val current = session.channel ?: return
        if (current.kind != ContentKind.LIVE.name || delayed.replayingPast) return
        // En différé : le programme à l'écran, pas celui du direct.
        val shown = state.value
        val now = System.currentTimeMillis() - shown.liveDelayMs - (shown.pausedAtMillis?.let { System.currentTimeMillis() - it } ?: 0)
        val programmes = container.programmeDao.upcoming(current.id, now, limit = 2)
        // Autre chaîne ouverte pendant la lecture de la base : ce programme n'est plus le sien.
        if (session.channel?.id != current.id) return
        val upcoming = programmes.map { PlayerProgramme(it.title, it.startMillis, it.stopMillis) }
        val live = upcoming.firstOrNull()?.takeIf { it.startMillis <= now }?.let { it.copy(rebroadcast = isRebroadcast(programmes.first())) }
        if (session.channel?.id != current.id) return
        mutableState.update { it.copy(now = live, next = upcoming.firstOrNull { p -> p.startMillis != live?.startMillis }) }
        // Chaîne « événement » (LALIGA 2 LIVE MATCH…) sans programme du guide : le match qu'elle diffuse.
        val found = if (live != null) matchOnAir(programmes.first(), now) else null
        // Coup d'envoi pendant ce programme (scores en direct) : c'est le direct, jamais une rediffusion, même si le guide
        // a déjà eu ce titre plus tôt (avant-match sous le titre du match : PSG – Roma marqué « Rediffusion », sans score, en
        // pleine seconde période sur la box le 25/11/2026).
        // (Une rediffusion annoncée par le guide, « en différé », le reste.)
        val direct = live != null && found?.kickoffMillis?.let { it >= live.startMillis - LIVE_MATCH_EARLY_MILLIS && it < live.stopMillis } == true &&
            !Rebroadcast.announced(programmes.first().title, programmes.first().subtitle)
        val onScreen = if (direct) live?.copy(rebroadcast = false) else live
        val match = found
            // Rediffusion : jamais le score final (il gâcherait le match).
            ?.let { if (onScreen?.rebroadcast == true) it.copy(score = null, live = false, clock = null, halfTime = false, resumeAtMillis = null) else it }
            ?: eventMatchOnAir(container, current.sourceId, current.name, now)?.let(::playerMatchOf)
        if (session.channel?.id == current.id) {
            mutableState.update { if (it.now == live && onScreen != live) it.copy(match = match, now = onScreen) else it.copy(match = match) }
        }
        updateMatchPosition()
    }

    /** Réponse gardée pour le programme en cours (la base n'est relue qu'à chaque nouveau programme). */
    private var rebroadcastChecked: Pair<ProgrammeKey, Boolean>? = null

    private data class ProgrammeKey(val sourceId: Long, val title: String, val startMillis: Long)

    /** Rediffusion : annoncée par le guide, ou match dont le même titre est déjà passé plus tôt (`Rebroadcast`). */
    private suspend fun isRebroadcast(programme: ProgrammeEntity): Boolean {
        val key = ProgrammeKey(programme.sourceId, programme.title, programme.startMillis)
        rebroadcastChecked?.takeIf { it.first == key }?.let { return it.second }
        val window = Rebroadcast.earlierWindow(programme.startMillis)
        val answer = Rebroadcast.isRebroadcast(programme.title, programme.subtitle) {
            container.programmeDao.airedBetween(programme.sourceId, programme.title, window.first, window.last, programme.startMillis)
        }
        rebroadcastChecked = key to answer
        return answer
    }

    /**
     * Match que diffuse le programme en cours de la chaîne, avec son score : celui de football-data.org
     * (réponse partagée avec la section Foot), sinon l'affiche du guide (coupes d'Europe, titre sans
     * compétition) avec le score en direct.
     */
    private suspend fun matchOnAir(programme: ProgrammeEntity, now: Long): PlayerMatch? {
        val result = container.footballData.matches(now, now + FOOTBALL_WINDOW_MILLIS) as? FootballDataResult.Success
        val broadcast = Broadcast(Unit, programme.title, programme.subtitle, programme.category, programme.description, programme.startMillis, programme.stopMillis)
        val match = result?.let { BroadcastFinder.assign(it.matches, listOf(broadcast)).keys.firstOrNull() }
        if (match != null) {
            val live = match.status == MatchStatus.LIVE
            return PlayerMatch(
                home = match.home.displayName,
                away = match.away.displayName,
                homeCrest = match.home.crestUrl,
                awayCrest = match.away.crestUrl,
                score = if (match.homeScore != null && match.awayScore != null && (live || match.status == MatchStatus.FINISHED)) {
                    "${match.homeScore} – ${match.awayScore}"
                } else {
                    null
                },
                live = live,
                clock = match.clock.takeIf { live },
                halfTime = live && match.halfTime,
                resumeAtMillis = resumeAt(match.home.displayName, match.away.displayName, match.kickoffMillis, live, live && match.halfTime, match.clock),
                kickoffMillis = match.kickoffMillis,
            )
        }
        val fixture = FootballMatches.fixtureOf(programme.title, programme.subtitle, programme.category, programme.description)
        val (home, away) = fixture?.let { it.home to it.away }
            ?: FootballMatches.teamsOf(programme.title, programme.subtitle, programme.category)
            ?: return null
        val score = container.liveScores.find(fixture?.competition, home, away, programme.startMillis, programme.stopMillis)
            ?.takeIf { it.inPlay || it.finished }
        val crest = result?.let { BroadcastFinder.crests(it.matches.flatMap { scheduled -> listOf(scheduled.home, scheduled.away) }) }
        return PlayerMatch(
            home = home,
            away = away,
            homeCrest = crest?.invoke(home),
            awayCrest = crest?.invoke(away),
            score = score?.let { if (it.homeScore != null && it.awayScore != null) "${it.homeScore} – ${it.awayScore}" else null },
            live = score?.inPlay == true,
            clock = score?.clock,
            halfTime = score?.halfTime == true,
            resumeAtMillis = score?.let { resumeAt(home, away, it.kickoffMillis, it.inPlay, it.halfTime, it.clock) },
            kickoffMillis = score?.kickoffMillis,
        )
    }

    /** Match du calendrier (ESPN) pour le bandeau : équipes, écussons et score en direct. */
    private fun playerMatchOf(match: ScheduledMatch): PlayerMatch {
        val live = match.status == MatchStatus.LIVE
        return PlayerMatch(
            home = match.home.displayName,
            away = match.away.displayName,
            homeCrest = match.home.crestUrl,
            awayCrest = match.away.crestUrl,
            score = if (match.homeScore != null && match.awayScore != null && (live || match.status == MatchStatus.FINISHED)) {
                "${match.homeScore} – ${match.awayScore}"
            } else {
                null
            },
            live = live,
            clock = match.clock.takeIf { live },
            halfTime = live && match.halfTime,
            resumeAtMillis = resumeAt(match.home.displayName, match.away.displayName, match.kickoffMillis, live, live && match.halfTime, match.clock),
            kickoffMillis = match.kickoffMillis,
        )
    }

    /** Mi-temps : heure estimée de la reprise (début de la pause noté pour toute l'application) ; `null` sinon. */
    private fun resumeAt(home: String, away: String, kickoffMillis: Long, inPlay: Boolean, halfTime: Boolean, minute: String?): Long? =
        container.halfTimes.resumeAt("$home|$away|$kickoffMillis", kickoffMillis, inPlay, halfTime, minute)

    private fun start(forceHls: Boolean) {
        val playbackRequest = session.request ?: return
        // Écran quitté pendant l'ouverture (veille, autre application) : rien ne joue en arrière-plan, le flux
        // sera ouvert au retour.
        if (shownOnce && !started.value) {
            startWhenShown = forceHls
            return
        }
        session.playingAsHls = forceHls || playbackRequest.stream.format == StreamFormat.HLS
        // Position de départ seulement pour une reprise : un direct démarre au plus près du direct.
        // Direct : les dernières secondes sont gardées pour revenir en arrière (←).
        val live = state.value.isLive && delayed.replay == null && !delayed.restarting
        openedAt = SystemClock.elapsedRealtime()
        if (live) stillPicture.reset(openedAt, channel = waitingScreenName()) else stillPicture.stop()
        // Avant l'ouverture : un aperçu repris joue déjà, il annonce aussitôt que le chargement est fini.
        mutableState.update { it.copy(buffering = true) }
        val fromPreview = engine.play(
            playbackRequest, forceHls, session.startPositionMs, record = live, film = !state.value.isLive, replay = delayed.replay != null,
            // Chaîne choisie (toutes versions confondues) : un changement de qualité ne remet pas à zéro la détection des pubs.
            channelKey = session.listed?.let { it.variantKey.ifEmpty { it.itemKey } },
            adFree = tv.nextv.core.audio.AdFreeChannels.isAdFree(session.listed?.baseTitle ?: state.value.channelName),
        )
        // Chaîne ouverte depuis l'aperçu : flux repris, ou rouvert (et pourquoi), affiché dans les infos de lecture.
        val previewStart = fromPreview ?: container.previewHandoff.takeMiss(channelId)?.let { miss ->
            when (miss) {
                HandoffMiss.NOT_SHOWN -> PreviewStart.NOT_SHOWN
                HandoffMiss.OTHER_CHANNEL -> PreviewStart.OTHER_CHANNEL
                HandoffMiss.PASSTHROUGH -> PreviewStart.PASSTHROUGH
                HandoffMiss.NOT_PLAYING -> PreviewStart.NOT_PLAYING
                HandoffMiss.OLD_ANDROID -> PreviewStart.OLD_ANDROID
                HandoffMiss.SETTING_OFF -> PreviewStart.SETTING_OFF
                HandoffMiss.NO_LAYER -> PreviewStart.NO_LAYER
            }
        }
        if (previewStart != null) {
            container.logger.info(TAG, "Ouverture depuis l'aperçu : $previewStart")
            engine.notePreviewStart(previewStart)
            session.retryAfterPreview = previewStart != PreviewStart.TAKEN && previewStart != PreviewStart.NOT_SHOWN
        }
    }

    /**
     * Chaîne d'un match qui ne marche pas (erreur, ou aucune image après [MATCH_START_TIMEOUT_MILLIS]) avant d'avoir
     * joué : la chaîne suivante du match pas encore essayée est ouverte tout de suite, plutôt que des relances ou un
     * écran noir. Pareil pour une chaîne sur un écran d'attente ([waitingScreen]), même si elle jouait. @return faux sans
     * autre chaîne (match sur une seule chaîne, toutes essayées, chaîne qui a déjà joué) : la suite habituelle (autre
     * qualité, message d'erreur) s'applique.
     */
    private fun nextMatchChannel(reason: String, waitingScreen: Boolean = false): Boolean {
        val current = session.listed ?: return false
        if (!watchingLive || (liveRetries.hasPlayed && !waitingScreen)) return false
        val match = activeMatch(current)?.takeIf { match -> searchedInstead(match).any { it != current.id } } ?: return false
        matchChannelsFailed += current.id
        if (waitingScreen) {
            leftOnWaitingScreen += current.id
            lastLeftOnWaitingScreen = current.id to SystemClock.elapsedRealtime()
        }
        val next = untriedMatchChannel(current.id)
        if (next == null) {
            val back = likeliestMatchChannel(match)
            if (back == null || back == current.id) return false
            container.logger.info(TAG, "Aucune chaîne du match ne montre d'image : retour à la plus probable")
            lastLeftOnWaitingScreen = null
            stayOnWaitingScreen = true
            nextLoadNotice = resources.getString(R.string.player_match_no_picture)
            load(back, automatic = true)
            return true
        }
        container.logger.info(TAG, "Chaîne du match sans image ($reason) : ${state.value.channelName} → chaîne suivante du match")
        nextLoadNotice = resources.getString(
            if (waitingScreen) R.string.player_match_waiting_screen else R.string.player_match_next_channel, state.value.channelName,
        )
        load(next, automatic = true)
        return true
    }

    /**
     * Nom de la chaîne pour ses écrans d'attente ([tv.nextv.core.stream.WaitingCards]), avec son match : les chaînes d'un même
     * match montrent parfois toutes l'écran du diffuseur (« reprise dans un instant »), ce n'est pas celui du fournisseur.
     */
    private fun waitingScreenName(): String {
        val listed = session.listed ?: return ""
        return listOfNotNull(listed.title, activeMatch(listed)?.category?.label).joinToString(" ")
    }

    /**
     * Chaînes de [match] à essayer à la place de celle en cours : celles où il peut être. L'utilisateur parti d'une autre
     * (▲ ▼) les passe toutes en revue : il cherche ailleurs, le ramener aux premières l'en empêcherait.
     */
    private fun searchedInstead(match: MenuMatch): List<Long> = if (searchedFrom in match.searchedIds) match.searchedIds else match.channelIds

    /** Chaîne du match pas encore essayée depuis le dernier choix de l'utilisateur, la suivante de [currentId] dans le sens du zapping. */
    private fun untriedMatchChannel(currentId: Long): Long? {
        val ids = session.listed?.let(::activeMatch)?.let(::searchedInstead) ?: return null
        val index = ids.indexOf(currentId)
        return (1 until ids.size).map { ids[(index + it * matchDirection).mod(ids.size)] }.firstOrNull { it !in matchChannelsFailed && it != currentId }
    }

    /**
     * Aucune chaîne du match ne diffuse : celle dont le nom l'annonce, sinon celle dont l'écran d'attente n'est pas le même que
     * les autres (« le combat commence bientôt », et non « chaîne indisponible »), sinon celle que l'utilisateur avait choisie,
     * sinon la première qui s'ouvrait. `null` : aucune n'a montré d'écran d'attente (elles sont en panne).
     */
    private fun likeliestMatchChannel(match: MenuMatch): Long? {
        val shown = matchWaitingScreens.filterKeys { it in match.channelIds }
        match.announcedId?.takeIf { it in shown }?.let { return it }
        val own = shown.entries.filter { (_, card) -> card == null || shown.values.count { it == card } == 1 }
        return own.singleOrNull()?.takeIf { shown.size > 2 }?.key ?: searchedFrom.takeIf { it in shown } ?: shown.keys.firstOrNull()
    }

    private fun handleError(error: PlaybackException) {
        val player = engine.current ?: return
        val playbackRequest = session.request ?: return
        // Différé interrompu, replay HLS refusé, direct sorti de la fenêtre du serveur.
        if (delayed.handleError(error, player)) return
        val format = playbackRequest.stream.format
        if (!session.triedHlsFallback && format in HLS_FALLBACK_FORMATS && error.errorCode in HLS_FALLBACK_ERRORS) {
            // Beaucoup d'URL IPTV sans extension servent en réalité du HLS.
            session.triedHlsFallback = true
            container.logger.info(TAG, "Format non reconnu, nouvelle tentative en HLS")
            start(forceHls = true)
            return
        }
        // Radio de l'appli illisible, même lue en HLS (Fun Radio sur la box : son passé par un serveur qui insère des pubs,
        // parfois dans un autre format) : le moteur VLC, plus tolérant, la lit à la place.
        if ((session.triedHlsFallback || format !in HLS_FALLBACK_FORMATS) && error.errorCode in UNREADABLE_STREAM_ERRORS &&
            tv.nextv.core.catalog.InternetRadios.byUrl(playbackRequest.stream.url) != null
        ) {
            container.logger.info(TAG, "Radio illisible (${error.errorCodeName}) : moteur VLC")
            if (switchToVlc()) return
        }
        container.logger.warn(TAG, "Lecture impossible (${error.errorCodeName}) : ${playbackRequest.stream.url}", error)
        // Décodage impossible : autre piste son, sans sous-titres, autre décodeur ou autre copie du titre.
        val failure = CodecFailure.of(error)
        // Rouvert juste après la fermeture de l'aperçu : la connexion est souvent refusée un instant (une seule permise
        // par abonnement). Même version, une fois, avant de baisser la qualité (« Connexion lente »).
        if (failure == null && session.retryAfterPreview && error.errorCode in RETRIABLE_LIVE_ERRORS) {
            session.retryAfterPreview = false
            container.logger.info(TAG, "Ouverture refusée juste après l'aperçu (${error.errorCodeName}) : nouvel essai")
            mutableState.update { it.copy(buffering = true, error = null) }
            liveRetryJob?.cancel()
            liveRetryJob = viewModelScope.launch {
                delay(PREVIEW_RETRY_MILLIS)
                start(forceHls = session.playingAsHls)
            }
            return
        }
        if (failure != null && recoverFromCodecFailure(failure, player)) return
        // Rien n'a encore joué sur ce serveur : son adresse est peut-être fausse (DNS du fournisseur d'accès qui le détourne ;
        // « j'ai changé le DNS, ça a fonctionné direct », 7/12/2026). Un autre DNS qui le donne ailleurs est essayé tout de
        // suite, avant les autres qualités et serveurs de secours (sur ce même serveur, elles échoueraient de même).
        if (failure == null && checkOtherDns(playbackRequest, error)) return
        afterStreamError(error, playbackRequest, failure)
    }

    /**
     * Suite d'une erreur de lecture : autre fournisseur (playlists réunies), chaîne suivante du match, nouvel essai du direct,
     * qualité inférieure, serveur de secours, sinon le message d'erreur.
     */
    private fun afterStreamError(error: PlaybackException, playbackRequest: PlaybackRequest, failure: CodecFailure?) {
        // Playlists réunies : chaîne qui ne s'ouvre pas, la même chez l'autre fournisseur.
        if (!liveRetries.hasPlayed && quality.onProviderFailure()) return
        // Chaîne d'un match qui n'a encore rien montré : la suivante du match, sans attendre (demande de l'utilisateur).
        if (nextMatchChannel(error.errorCodeName)) return
        // Direct qui jouait, coupé (réseau, serveur) : d'abord rouvert dans la même qualité (deux fois). Une coupure
        // passagère du fournisseur faisait descendre la qualité aussitôt, et elle y restait.
        if (failure == null && error.errorCode in RETRIABLE_LIVE_ERRORS && liveRetries.hasPlayed &&
            liveRetries.done < SAME_QUALITY_RETRIES && retryLive(error.errorCodeName)
        ) {
            return
        }
        // Autre version de la même chaîne, de qualité inférieure, si elle existe : avant un autre serveur (demande du
        // 5/12/2026 : sur Iron TV, beaucoup de versions FHD sont mortes sur tous les serveurs, et la chaîne passait d'abord
        // par le serveur de secours). Version qui ne s'est pas ouverte : notée en panne si la suivante joue.
        if (!liveRetries.hasPlayed) quality.noteOpenFailure(session.playing)
        if (quality.onError()) return
        // Playlists réunies : film ou épisode qui ne se lit pas, sa copie chez l'autre fournisseur.
        if (failure == null && playElsewhere { afterEveryVersion(error, playbackRequest, failure = null) }) return
        afterEveryVersion(error, playbackRequest, failure)
    }

    /** Aucune version du titre ne se lit : serveur de secours, nouvel essai du direct, sinon le message d'erreur. */
    private fun afterEveryVersion(error: PlaybackException, playbackRequest: PlaybackRequest, failure: CodecFailure?) {
        val format = playbackRequest.stream.format
        // Aucune qualité ne passe : serveur de secours de la playlist, en repartant de la meilleure version de la chaîne.
        if (error.errorCode in SERVER_ERRORS && switchServer(playbackRequest, error)) return
        // Direct qui jouait, coupé (réseau, serveur) : rouvert quelques fois avant d'afficher l'erreur.
        if (failure == null && error.errorCode in RETRIABLE_LIVE_ERRORS && retryLive(error.errorCodeName)) return
        val viaProxy = container.httpClients.usesProxy(RequestPurpose.STREAM) &&
            format != StreamFormat.RTSP && format != StreamFormat.UDP
        val message = failure?.let { resources.describeCodecFailure(it) } ?: resources.describePlaybackError(error, viaProxy)
        mutableState.update { it.copy(buffering = false, error = message) }
        if (failure == null) explainRefusal(error, message)
    }

    /**
     * DNS de secours : le flux n'a rien donné, et rien n'a encore joué sur son serveur dans cet écran. Les autres DNS
     * sont interrogés hors du fil principal ([tv.nextv.core.net.HttpClientProvider.rescueDns]) ; si l'un d'eux donne une
     * autre adresse, il est retenu pour ce serveur (aussi aux lancements suivants) et le flux est rouvert avec lui. Sinon,
     * la suite habituelle ([afterStreamError]). @return faux sans vérification à faire (erreur qui ne vient pas de
     * l'adresse, serveur déjà vérifié ou qui a joué, adresse IP, réseau local, proxy, moteur VLC).
     */
    private fun checkOtherDns(request: PlaybackRequest, error: PlaybackException): Boolean {
        if (error.errorCode !in DNS_SUSPECT_ERRORS || vlc != null) return false
        val host = hostOf(request) ?: return false
        if (host in hostsPlayed || !container.httpClients.mayRescueDns(host) || !dnsChecked.add(host)) return false
        container.logger.info(TAG, "Lecture impossible (${error.errorCodeName}) : adresse du serveur comparée avec les autres DNS")
        mutableState.update { it.copy(buffering = true, error = null) }
        dnsJob?.cancel()
        dnsJob = viewModelScope.launch {
            val other = withContext(Dispatchers.IO) { runCatching { container.httpClients.rescueDns(host) }.getOrNull() }
            // Autre titre ou autre version ouverts entre-temps : plus rien à faire ici.
            if (session.request !== request) return@launch
            if (other == null) {
                afterStreamError(error, request, failure = null)
                return@launch
            }
            container.logger.info(TAG, "Autre adresse du serveur donnée par le DNS $other : nouvel essai")
            // Même version, dans son format d'origine (une page reçue à la place du flux a pu faire essayer le HLS).
            session.triedHlsFallback = false
            quality.onUserRestart()
            mutableState.update { it.copy(qualityNotice = resources.getString(R.string.player_other_dns, dnsName(other))) }
            start(forceHls = false)
        }
        return true
    }

    /** Serveur du flux (nom ou adresse) ; `null` hors HTTP (RTSP, multicast). */
    private fun hostOf(request: PlaybackRequest): String? = request.stream.url.toHttpUrlOrNull()?.host

    /** Nom d'un DNS dans les messages du lecteur. */
    private fun dnsName(provider: DnsProvider): String = when (provider) {
        DnsProvider.SYSTEM -> resources.getString(R.string.player_dns_device)
        DnsProvider.QUAD9 -> "Quad9"
        DnsProvider.CLOUDFLARE -> "Cloudflare"
        DnsProvider.GOOGLE -> "Google"
    }

    /**
     * Lecture refusée par le serveur (403…) : l'état de l'abonnement dit souvent pourquoi (terminé, suspendu, toutes
     * les connexions prises). Ajouté au message dès qu'il est connu, tant que ce message est affiché.
     */
    private fun explainRefusal(error: PlaybackException, message: String) {
        if (refusalStatus(error) == null) return
        val provider = session.playing?.providerId ?: return
        viewModelScope.launch {
            val source = container.playlistStore.getSource(provider) ?: return@launch
            val account = runCatching { container.xtreamApi.accountInfo(source) }.getOrNull() ?: return@launch
            val reason = resources.describeAccountRefusal(account, System.currentTimeMillis()) ?: return@launch
            mutableState.update { if (it.error == message) it.copy(error = message + "\n" + reason) else it }
        }
    }

    /**
     * Playlists réunies : film ou épisode que son fournisseur ne donne pas, lu chez l'autre au même endroit (la même langue
     * d'abord). [otherwise] : aucune copie ailleurs. @return faux si ce n'est pas un film ou un épisode de playlists réunies.
     */
    private fun playElsewhere(otherwise: () -> Unit): Boolean {
        val playing = session.playing ?: return false
        if (playing.originId == 0L || playing.kind == ContentKind.LIVE.name || codecTries.copies.size >= MAX_COPY_TRIES) return false
        codecTries.copies += playing.id
        val restartAt = engine.current?.currentPosition?.takeIf { it > 0 } ?: session.startPositionMs
        viewModelScope.launch {
            val dao = container.channelDao
            if (playing.kind == ContentKind.SERIES.name) dao.loadEpisodes(playing.sourceId, playing.itemKey)
            val language = ContentClassifier.versionOf(playing.name).rank
            val copy = dao.copiesElsewhere(
                playing.sourceId, playing.originId, playing.kind, playing.itemKey, playing.season, playing.episode, playing.qualityRank,
            ).filter { it.id !in codecTries.copies }.minByOrNull { if (ContentClassifier.versionOf(it.name).rank == language) 0 else 1 }
            // Autre titre ou autre version ouverts entre-temps.
            if (session.playing !== playing) return@launch
            if (copy == null) {
                otherwise()
                return@launch
            }
            val from = container.sourceRepository.getSource(playing.providerId)?.name.orEmpty()
            val to = container.sourceRepository.getSource(copy.providerId)?.name.orEmpty()
            container.logger.info(TAG, "Titre lu chez l'autre fournisseur : ${copy.id}")
            session.startPositionMs = restartAt
            playVariant(copy, resources.getString(R.string.player_provider_down, from, to))
        }
        return true
    }

    /** Essais faits sur le titre en cours après des échecs de décodage. */
    private class CodecTries {
        var audio = 0
        var subtitles = false
        var decoders = 0
        val copies = mutableSetOf<Long>()
    }

    private var codecTries = CodecTries()

    /**
     * Reprise après un échec de décodage, sans quitter le lecteur :
     * - son illisible : autre piste son, sinon l'image sans le son ;
     * - sous-titres illisibles : coupés ;
     * - vidéo illisible : autre décodeur de l'appareil (logiciel compris), puis autre copie du même titre
     *   dans la playlist (version HD d'un film 4K…).
     * @return vrai si une reprise est lancée (sinon le message d'erreur s'affiche).
     */
    private fun recoverFromCodecFailure(failure: CodecFailure, player: ExoPlayer): Boolean {
        val format = failure.format
        container.logger.warn(TAG, "Décodage impossible : ${failure.trackType} ${format?.sampleMimeType} ${format?.codecs} ${format?.width}x${format?.height} (${failure.decoderName})")
        when (failure.trackType) {
            C.TRACK_TYPE_AUDIO -> {
                // D'abord le son décodé par l'appli (MP2, FFmpeg) au même endroit, puis une autre piste son.
                if (engine.preferSoftwareAudio()) {
                    session.startPositionMs = if (state.value.isLive) 0L else player.currentPosition.coerceAtLeast(0)
                    start(forceHls = session.playingAsHls)
                    return true
                }
                if (codecTries.audio < MAX_AUDIO_TRIES) {
                    codecTries.audio++
                    engine.skipAudioTrack(format)
                    player.prepare()
                    return true
                }
            }
            C.TRACK_TYPE_TEXT -> if (!codecTries.subtitles) {
                codecTries.subtitles = true
                engine.disableSubtitles()
                player.prepare()
                return true
            }
            else -> {
                val restartAt = if (state.value.isLive) 0L else player.currentPosition.coerceAtLeast(0)
                // Autre décodeur (pas quand aucun n'a pu démarrer : le lecteur les a déjà tous essayés).
                if (!failure.initFailed && codecTries.decoders < MAX_DECODER_TRIES && engine.excludeDecoder(format?.sampleMimeType, failure.decoderName) != null) {
                    codecTries.decoders++
                    session.startPositionMs = restartAt
                    mutableState.update { it.copy(qualityNotice = resources.getString(R.string.player_other_decoder)) }
                    start(forceHls = session.playingAsHls)
                    return true
                }
                // Autre copie du titre (film en double dans la playlist, autre qualité).
                val playing = session.playing ?: return false
                if (playing.kind == ContentKind.LIVE.name || codecTries.copies.size >= MAX_COPY_TRIES) return switchToVlc()
                codecTries.copies += playing.id
                viewModelScope.launch {
                    if (playing.kind == ContentKind.SERIES.name) container.channelDao.loadEpisodes(playing.sourceId, playing.itemKey)
                    val copy = container.channelDao.otherCopies(
                        playing.sourceId, playing.kind, playing.itemKey, playing.season, playing.episode, playing.id, playing.streamUrl, playing.qualityRank,
                    ).firstOrNull { it.id !in codecTries.copies }
                    if (copy == null) {
                        // Aucune autre version : le moteur VLC essaie avant le message.
                        if (switchToVlc()) return@launch
                        val message = resources.describeCodecFailure(failure) ?: resources.getString(R.string.player_error_codec)
                        mutableState.update { it.copy(buffering = false, error = message) }
                        return@launch
                    }
                    container.logger.info(TAG, "Autre copie du titre essayée : ${copy.id}")
                    engine.resetExcludedDecoders()
                    session.startPositionMs = restartAt
                    playVariant(copy, resources.getString(R.string.player_other_copy))
                }
                return true
            }
        }
        return false
    }

    /**
     * Toutes les qualités de la chaîne ont échoué : la chaîne est rouverte sur un serveur de secours pas encore essayé,
     * depuis sa version de départ (la qualité automatique redescend au besoin sur ce serveur). Sans version à essayer
     * ailleurs (une seule), le même flux sur le serveur de secours. Playlists réunies : les serveurs de secours du fournisseur de la
     * dernière version essayée, puis ceux des autres. @return faux sans serveur de secours.
     */
    private fun switchServer(playbackRequest: PlaybackRequest, error: PlaybackException): Boolean {
        val variant = session.playing ?: return false
        Mirrors.normalize(playbackRequest.stream.url)?.let(serversTried::add)
        val backup = session.backupUrls.firstOrNull { url -> Mirrors.normalize(url).let { it == null || it !in serversTried } }
            ?: return switchOtherServer(variant, error)
        val root = Mirrors.normalize(backup) ?: return false
        serversTried += root
        container.logger.info(TAG, "Aucune qualité ne passe (${error.errorCodeName}), essai d'un serveur de secours")
        quality.forgetOpenFailures()
        workingServers[variant.providerId] = root
        if (quality.hasVersions) {
            nextLoadNotice = resources.getString(R.string.player_backup_server)
            load(channelId, automatic = true)
        } else {
            session.request = playbackRequest.copy(stream = playbackRequest.stream.copy(url = backup))
            session.backupUrls = session.backupUrls.filter { it != backup }
            mutableState.update { it.copy(qualityNotice = resources.getString(R.string.player_backup_server)) }
            start(forceHls = session.playingAsHls)
        }
        return true
    }

    /** Playlists réunies : chaîne rouverte sur un serveur de secours d'un autre fournisseur que celui de [variant]. */
    private fun switchOtherServer(variant: ChannelEntity, error: PlaybackException): Boolean {
        if (!quality.hasVersions) return false
        for ((provider, roots) in providerServers) {
            if (provider == variant.providerId) continue
            // Le serveur d'où venaient ses versions : déjà essayé.
            (workingServers[provider] ?: roots.firstOrNull())?.let(serversTried::add)
            val root = roots.firstOrNull { it !in serversTried } ?: continue
            serversTried += root
            container.logger.info(TAG, "Aucune qualité ne passe (${error.errorCodeName}), essai d'un serveur de secours de l'autre fournisseur")
            quality.forgetOpenFailures()
            workingServers[provider] = root
            nextLoadNotice = resources.getString(R.string.player_backup_server)
            load(channelId, automatic = true)
            return true
        }
        return false
    }

    /** Le flux joue : son serveur sert de départ aux chaînes suivantes de la playlist. */
    private fun rememberServer() {
        val variant = session.playing ?: return
        if (session.serverRoots.isEmpty() || delayed.playingTimeshift) return
        val url = session.request?.stream?.url ?: return
        if (Mirrors.alternatives(url, session.serverRoots).isEmpty()) return
        Mirrors.normalize(url)?.let { workingServers[variant.providerId] = it }
    }

    fun retry() {
        session.triedHlsFallback = false
        val variant = session.playing
        if (session.request == null || variant == null) {
            load(channelId)
        } else {
            // Nouvel essai complet : toutes les versions redeviennent candidates.
            load(session.listed?.id ?: variant.id)
        }
    }

    fun onStart() {
        started.value = true
        markActive(true)
        liveStall.reset()
        shownOnce = true
        launcherWait?.cancel()
        launcherWait = viewModelScope.launch {
            // Retour par une carte du lanceur NixTV Home : Android la remet (onNewIntent) après onStart, juste avant
            // onResume. On attend ce moment (1 s au plus) : ce lecteur, resté derrière (touche Accueil), va alors être
            // remplacé par elle, et le rouvrir prendrait la connexion (une seule par abonnement) juste avant la
            // nouvelle chaîne. Si la carte ne le remplace pas (chaîne introuvable), la lecture reprend peu après.
            withTimeoutOrNull(RESUME_WAIT_MILLIS) { container.activityResumed.first { it } }
            if (container.launcherOpen.value != null) {
                container.launcherOpen.first { it == null }
                delay(LAUNCHER_REPLACE_MILLIS)
            }
            resumeOnScreen()
        }
    }

    /** Écran de nouveau affiché : direct rouvert, flux en attente ouvert, lecture reprise. */
    private fun resumeOnScreen() {
        if (reopenLiveOnStart) {
            // Direct fermé à la sortie (veille…) : la chaîne est rouverte, au direct.
            reopenLiveOnStart = false
            load(session.listed?.id ?: channelId)
            return
        }
        startWhenShown?.let { forceHls ->
            startWhenShown = null
            start(forceHls)
            return
        }
        vlc?.let { playback ->
            if (resumeOnStart) playback.player.play()
            return
        }
        val player = engine.current ?: return
        if (resumeOnStart) {
            // Flux en direct : on reprend au direct plutôt qu'à la position mise en pause.
            if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
            player.play()
        }
    }

    fun onStop() {
        started.value = false
        // Reprise pas encore faite (attente du premier plan ou d'une carte du lanceur) : rien n'a été rouvert ni relancé.
        val resumePending = launcherWait?.isActive == true
        launcherWait?.cancel()
        // Rien d'ouvert : aucune connexion gardée.
        val player = currentPlayer() ?: return markActive(false)
        if (vlc == null && watchingLive && state.value.error == null) {
            // Direct : le flux est fermé plutôt que mis en pause. La connexion au fournisseur (souvent une seule
            // permise) et le décodeur sont rendus pendant la veille ; mis en pause, le lecteur rejouait au retour
            // d'anciennes images avant de tomber en erreur. Un différé en cours s'arrête aussi (plus d'enregistrement
            // en arrière-plan). La chaîne est rouverte au retour.
            reopenLiveOnStart = true
            liveRetryJob?.cancel()
            liveStableJob?.cancel()
            delayed.stopTimeshift()
            engine.stop()
            // Flux fermé, connexion rendue : le lanceur peut montrer ses aperçus pendant ce temps.
            markActive(false)
            return
        }
        // Film pas encore relancé à ce retour : il le sera au suivant.
        if (!resumePending) resumeOnStart = player.playWhenReady
        player.pause()
        viewModelScope.launch { resume.save() }
    }

    /** Chaîne regardée (ligne choisie, suivie au zapping) : premier écran du multi-écran. */
    fun currentChannelId(): Long = channelId

    /**
     * Retour à l'accueil depuis une chaîne en direct : l'aperçu de l'accueil continue sur ce flux (même lecteur,
     * même connexion) au lieu de le fermer puis de le rouvrir. Pas en différé, en pause ni avec le moteur VLC.
     */
    fun keepStreamForHome() {
        if (vlc != null || !watchingLive || delayed.recording || !started.value) return
        val shown = state.value
        if (shown.paused || shown.liveDelayMs > 0 || shown.error != null) return
        val ids = setOfNotNull(channelId, session.listed?.id, session.channel?.id, session.playing?.id)
        engine.handBack(ids, session.playing?.id)?.let(container.previewHandoff::offer)
    }

    /** Pause / lecture. En direct, la pause crée un différé ; le retard sur le direct est affiché. */
    fun togglePause() {
        // Vidéo du direct de la radio affichée : rien à mettre en pause dessous (la radio est en sourdine).
        if (radioVideoOn) return
        vlc?.let { playback ->
            val player = playback.player
            player.playWhenReady = !player.playWhenReady
            // Direct : « Pause » affichée dans le bandeau.
            if (state.value.isLive) mutableState.update { it.copy(paused = !player.playWhenReady) }
            return
        }
        quality.onUserRestart()
        // Lecture suspendue par le système (une autre application a pris le son, casque débranché) et non par
        // la télécommande : la touche la reprend, au lieu de mettre le direct « en pause » une seconde fois.
        val player = engine.current
        if (player != null && !player.playWhenReady && !state.value.paused && state.value.isLive) {
            player.play()
            return
        }
        delayed.togglePause()
    }

    /**
     * Touche « Lecture » ([play] vrai) ou « Pause » seule, pas « Lecture/Pause » : elle ne fait que lancer ou arrêter la
     * lecture, jamais l'inverse. Une télé reliée en HDMI envoie « Lecture » quand elle passe sur la Fire TV : traitée comme
     * « Lecture/Pause », elle mettait le direct en pause (nuit d'analyse du 30/11 : Fire TV en pause sur TF1 pendant 3 h 40,
     * puis de nouveau dès l'ordre « start » du Pi à 5 h).
     */
    fun mediaKey(play: Boolean) {
        val playWhenReady = vlc?.player?.playWhenReady ?: engine.current?.playWhenReady ?: return
        val playing = playWhenReady && !state.value.paused
        if (playing != play) togglePause()
    }

    /** Retour au direct : fin du différé, de « Depuis le début » ou du replay. */
    fun backToLive() = delayed.backToLive()

    /** ← en direct : recule de [seconds]. @return faux si ce n'est pas possible sur cette chaîne. */
    fun rewindLive(seconds: Int): Boolean {
        quality.onUserRestart()
        return delayed.rewindLive(seconds)
    }

    /** Replay ou « Depuis le début » : recule ou avance de [steps] pas (voir [DelayedPlaybackController.jump]). */
    fun jump(steps: Int) {
        quality.onUserRestart()
        delayed.jump(steps)
    }

    /** ← → maintenu : avance ([direction] 1) ou retour (−1) rapide x2, à rappeler tant que la touche reste enfoncée. */
    fun fastSeek(direction: Int) {
        quality.onUserRestart()
        delayed.fastSeek(direction)
    }

    /** Touche relâchée : lecture normale à l'endroit atteint. */
    fun stopFastSeek() {
        quality.onUserRestart()
        delayed.stopFastSeek()
    }

    private fun onEnded() {
        if (delayed.onEnded()) return
        if (!state.value.isLive) {
            resume.onVodEnded()
            return
        }
        // Direct fermé par le serveur (flux continu qui se termine) : rouvert, sinon l'image resterait figée
        // sans un mot. Moteur VLC : il se reconnecte lui-même.
        if (vlc != null || !watchingLive) return
        if (!retryLive("flux terminé")) {
            mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.player_error_stream_ended)) }
        }
    }

    // --- Relance du direct et veille ----------------------------------------------------------------

    /** Direct proprement dit : ni replay ni « Depuis le début » (enregistrements du serveur, qui ont une fin). */
    private val watchingLive: Boolean get() = state.value.isLive && delayed.replay == null && !delayed.restarting

    private fun resetLiveRetries() {
        liveRetryJob?.cancel()
        liveStableJob?.cancel()
        liveRetries.newChannel()
        liveStall.reset()
    }

    /**
     * Direct qui se croit en lecture mais dont plus rien n'avance depuis 20 s ([LiveStallWatch]) : rouvert comme une
     * coupure ([retryLive]). Sans cela, l'écran restait noir ou figé toute la nuit, jusqu'au changement de chaîne.
     * Relances épuisées : le flux est arrêté et l'erreur s'affiche (bouton « Réessayer »). Une chaîne qui n'a encore
     * jamais joué n'est pas concernée (démarrage lent).
     */
    private fun checkLiveStall() {
        val watched = vlc == null && watchingLive && !delayed.playingTimeshift && liveRetryJob?.isActive != true &&
            state.value.error == null && !state.value.paused && state.value.liveDelayMs == 0L
        val progress = if (watched) engine.liveProgress() else null
        if (!liveStall.check(SystemClock.elapsedRealtime(), progress)) return
        if (!liveRetries.hasPlayed) return
        container.logger.warn(TAG, "Direct figé (rien de neuf depuis ${LiveStallWatch.DEFAULT_LIMIT_MILLIS / 1_000} s) : ${state.value.channelName}")
        if (retryLive("image figée")) return
        engine.stop()
        mutableState.update { it.copy(buffering = false, error = resources.getString(R.string.player_error_stream_frozen)) }
    }

    /** Le flux joue : après [LIVE_STABLE_MILLIS] sans coupure, les relances repartent de zéro. */
    private fun liveIsPlaying() {
        if (!watchingLive || delayed.playingTimeshift) return
        liveRetries.playing()
        if (liveStableJob?.isActive == true) return
        liveStableJob = viewModelScope.launch {
            delay(LIVE_STABLE_MILLIS)
            liveRetries.stable()
        }
    }

    /**
     * Le direct qui jouait s'est arrêté (coupure du réseau, flux fermé par le serveur) : il est rouvert après une
     * courte attente, quelques fois au plus tant qu'il n'a pas rejoué sans coupure ([LiveRetries]). Une chaîne qui
     * ne démarre pas du tout n'est pas concernée : son erreur s'affiche tout de suite.
     *
     * @return faux quand ce n'est pas le cas, ou que les essais sont épuisés (le message d'erreur s'affiche).
     */
    private fun retryLive(reason: String): Boolean {
        if (!watchingLive || vlc != null || session.request == null) return false
        val wait = liveRetries.next() ?: return false
        liveStableJob?.cancel()
        container.logger.info(TAG, "Direct interrompu ($reason) : relance ${liveRetries.done}")
        mutableState.update { it.copy(buffering = true, error = null) }
        liveRetryJob?.cancel()
        liveRetryJob = viewModelScope.launch {
            delay(wait)
            // Écran quitté entre-temps : la chaîne sera rouverte au retour.
            if (!started.value) {
                reopenLiveOnStart = true
                return@launch
            }
            // Le chargement qui suit n'est pas une connexion qui faiblit (qualité automatique).
            quality.onUserRestart()
            start(forceHls = session.playingAsHls)
        }
        return true
    }

    /** Choix fait dans la question « reprendre / recommencer ». */
    fun answerResume(resume: Boolean) = this.resume.answer(resume)

    /** Film ou épisode : avance ou recul de [deltaMs] dans la vidéo. */
    fun seekBy(deltaMs: Long) {
        val player = currentPlayer() ?: return
        if (state.value.isLive) return
        val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        quality.onUserRestart()
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, duration))
    }

    /** Film ou épisode : position choisie sur la barre de progression. */
    fun seekTo(positionMs: Long) {
        val player = currentPlayer() ?: return
        if (state.value.isLive) return
        quality.onUserRestart()
        player.seekTo(positionMs.coerceAtLeast(0))
    }

    /** Épisode suivant de la série, depuis son début. */
    fun playNextEpisode() = resume.playNextEpisode()

    fun dismissUpNext() = resume.dismissUpNext()

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        multicastLock = wifi.createMulticastLock("nextv-udp").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseMulticastLock() {
        multicastLock?.takeIf { it.isHeld }?.release()
        multicastLock = null
    }

    override fun onCleared() {
        adMusic.release()
        container.playerClosed()
        markActive(false)
        resume.saveBeforeClose()
        releaseVlc()
        delayed.stopTimeshift()
        engine.release()
        releaseMulticastLock()
    }


    /** Morceau en cours des radios affichées (service de Radio France, reconnaissance à l'écoute). */
    private val radioNowPlaying = RadioNowPlaying(
        scope = viewModelScope,
        state = mutableState,
        client = { container.httpClients.client(tv.nextv.core.net.RequestPurpose.METADATA) },
        snippet = container.playerFactory.snippet,
        // Clé saisie dans les réglages, sinon celle intégrée à l'appli (secret de publication).
        auddKey = { container.settings.auddApiKey.first() ?: tv.nextv.app.BuildConfig.AUDD_API_KEY.takeIf { it.isNotBlank() } },
        logger = container.logger,
    )

    init {
        // Bloc placé en dernier : tout ce qu'il utilise est déjà créé. Radio affichée avec son animation : son morceau en cours.
        viewModelScope.launch {
            combine(mutableState, radioVisual) { current, visual ->
                (current.audioOnly && visual != tv.nextv.app.data.settings.RadioVisual.OFF && current.error == null) to current.channelName
            }.distinctUntilChanged().collect { (active, name) -> radioNowPlaying.follow(active, name) }
        }
    }

    companion object {
        const val ARG_CHANNEL_ID = "channelId"
        const val ARG_RESUME = "resume"

        /** Replay : début et fin du programme passé (millisecondes), 0 pour une lecture normale. */
        const val ARG_REPLAY_START = "replayStart"
        const val ARG_REPLAY_STOP = "replayStop"

        /** Chaîne ouverte depuis les favoris : menu des chaînes et zapping restent dans les favoris. */
        const val ARG_FAVORITES = "favorites"

        /** Catégorie d'où la chaîne a été ouverte (`""` : sans groupe ; absente : toutes les chaînes) : le zapping y reste. */
        const val ARG_GROUP = "group"

        /** Demander s'il faut reprendre un film ou un épisode commencé. */
        const val RESUME_ASK = "ask"

        /** Reprendre sans demander (catégorie « Reprendre la lecture », bouton « Reprendre »). */
        const val RESUME_YES = "yes"

        /** Depuis le début, sans demander. */
        const val RESUME_NO = "no"

        private const val PROGRESS_SAVE_MILLIS = 10_000L

        /** Retour sur l'écran : attente du premier plan (carte du lanceur remise juste avant), au plus. */
        private const val RESUME_WAIT_MILLIS = 1_000L

        /** Carte du lanceur arrivée sans remplacer ce lecteur (introuvable) : attente avant de reprendre la lecture. */
        private const val LAUNCHER_REPLACE_MILLIS = 1_000L

        /** Attente avant de rouvrir un flux refusé juste après la fermeture de l'aperçu. */
        private const val PREVIEW_RETRY_MILLIS = 1_500L
        /** Fichiers ouverts vérifiés toutes les 5 s pendant la lecture par VLC ; arrêt avant sa limite de 1024. */
        private const val VLC_FILES_CHECK_MILLIS = 5_000L
        private const val VLC_FILES_LIMIT = 900

        private const val TAG = "Player"
        private const val PROGRAMME_REFRESH_MILLIS = 30_000L
        private const val MATCH_REFRESH_MILLIS = 15_000L

        /** Échecs de décodage : pistes son, décodeurs vidéo et copies du titre essayés au plus. */
        private const val MAX_AUDIO_TRIES = 3
        private const val MAX_DECODER_TRIES = 2
        private const val MAX_COPY_TRIES = 3

        /** Coupures d'un direct rouvert dans la même qualité avant d'essayer une version inférieure. */
        private const val SAME_QUALITY_RETRIES = 2

        /** Lecture sans coupure pendant ce temps : les relances repartent de zéro. */
        private const val LIVE_STABLE_MILLIS = 30_000L

        /**
         * Chaîne d'un match qui ne montre toujours rien après ce délai : la chaîne suivante du match (si elle existe). Même
         * seuil que la qualité automatique pour un chargement trop long ; une connexion refusée n'est signalée en erreur
         * par le lecteur qu'après ~15 s de nouvelles tentatives.
         */
        private const val MATCH_START_TIMEOUT_MILLIS = 10_000L

        /** Retour de l'utilisateur, aussi vite, à une chaîne que le lecteur a quittée sur un écran d'attente : c'est voulu. */
        private const val BACK_ON_WAITING_SCREEN_MILLIS = 60_000L

        /** Temps entre deux ouvertures d'une chaîne restée sur un écran d'attente. */
        private const val WAITING_SCREEN_REOPEN_MILLIS = 60_000L

        /** Erreurs d'un direct qu'une réouverture peut régler : réseau, serveur, flux abîmé. Pas le décodage. */
        private val RETRIABLE_LIVE_ERRORS = setOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )

        /** Même période que la section Foot : la réponse de football-data.org est partagée. */
        private const val FOOTBALL_WINDOW_MILLIS = 8 * 24 * 60 * 60_000L

        /** Morceau de la radio des pubs relu toutes les 10 s (le service garde sa réponse 20 s). */
        private const val AD_TRACK_REFRESH_MILLIS = 10_000L

        /** Un programme de match commence souvent par l'avant-match : coup d'envoi jusqu'à 45 min avant lui compris. */
        private const val LIVE_MATCH_EARLY_MILLIS = 45 * 60_000L
        private const val QUALITY_CHECK_MILLIS = 500L

        /** Durée d'affichage d'un message de qualité dans le bandeau. */
        internal const val QUALITY_NOTICE_MILLIS = 8_000L

        /** Une sauvegarde par minute (surveillance deux fois par seconde). */
        private const val AD_MARKS_SAVE_CHECKS = 120
        private val HLS_FALLBACK_FORMATS = setOf(StreamFormat.UNKNOWN, StreamFormat.PROGRESSIVE)
        private val HLS_FALLBACK_ERRORS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )

        /** Flux qu'on ne sait pas lire (abîmé, ou dans un format inattendu). */
        private val UNREADABLE_STREAM_ERRORS = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        )

        /** Erreurs qui peuvent venir du serveur (injoignable, en panne, bloqué) : un serveur de secours peut répondre. */
        private val SERVER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_TIMEOUT,
        )

        /**
         * Erreurs qu'une fausse adresse du serveur peut donner (DNS de secours) : serveur injoignable, refus, page reçue
         * à la place du flux.
         */
        private val DNS_SUSPECT_ERRORS = SERVER_ERRORS + UNREADABLE_STREAM_ERRORS
    }
}

/** « hd1080 » → « 1080p » ; `null` pour une qualité encore inconnue. */
internal fun youtubeQualityLabel(quality: String): String? = when (quality) {
    "tiny" -> "144p"
    "small" -> "240p"
    "medium" -> "360p"
    "large" -> "480p"
    "hd720" -> "720p"
    "hd1080" -> "1080p"
    "hd1440" -> "1440p"
    "hd2160", "highres" -> "2160p"
    "", "unknown", "auto" -> null
    else -> quality
}
