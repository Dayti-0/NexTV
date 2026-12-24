package tv.nextv.app

import tv.nextv.core.net.RequestPurpose
import android.content.Context
import tv.nextv.app.data.football.EventTurnStore
import android.os.Build
import android.util.Xml
import androidx.room.withTransaction
import java.io.File
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import tv.nextv.app.data.backup.BackupManager
import tv.nextv.app.data.catalog.MeasuredQualities
import tv.nextv.app.data.catalog.ChannelFilters
import tv.nextv.app.data.catalog.FavoritesRepository
import tv.nextv.app.data.catalog.MetadataRepository
import tv.nextv.app.data.db.NexTvDatabase
import tv.nextv.app.data.db.RoomPlaylistStore
import tv.nextv.app.data.local.AndroidDocumentAccess
import tv.nextv.app.data.local.ContentResolverOpener
import tv.nextv.app.data.progress.ProgressDatabase
import tv.nextv.app.data.progress.ProgressRepository
import tv.nextv.app.data.progress.WatchedDatabase
import tv.nextv.app.data.progress.WatchedRepository
import tv.nextv.app.data.security.EncryptedCredentialStore
import tv.nextv.app.data.security.KeystoreSecretCipher
import tv.nextv.app.data.settings.SettingsRepository
import tv.nextv.app.data.update.AppUpdater
import tv.nextv.app.player.AdMarksStore
import tv.nextv.app.player.AdPrintStore
import tv.nextv.app.player.AdMusicLibrary
import tv.nextv.app.player.removableMusicFolders
import tv.nextv.app.player.PlayerFactory
import tv.nextv.app.player.PreviewHandoffSlot
import tv.nextv.app.player.TIMESHIFT_FILE
import tv.nextv.app.player.smallMemoryDevice
import tv.nextv.app.ui.home.Category
import tv.nextv.app.ui.home.WatchedPlace
import tv.nextv.core.audio.AdPrintLibrary
import tv.nextv.core.catalog.ChannelLineup
import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.epg.EpgLoader
import tv.nextv.core.epg.HttpEpgFeedProvider
import tv.nextv.core.football.FootballDataClient
import tv.nextv.core.football.HalfTimes
import tv.nextv.core.football.LiveScoreClient
import tv.nextv.core.io.CompositeContentOpener
import tv.nextv.core.io.RemoteContentOpener
import tv.nextv.core.log.Logger
import tv.nextv.core.log.RedactingLogger
import tv.nextv.core.log.Redactor
import tv.nextv.core.meta.TmdbClient
import tv.nextv.core.meta.Translator
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.net.DnsPins
import tv.nextv.core.net.DnsProvider
import tv.nextv.core.net.HttpClientProvider
import tv.nextv.core.net.NetworkSettings
import tv.nextv.core.repository.AssembledPlaylist
import tv.nextv.core.repository.RefreshResult
import tv.nextv.core.repository.SourceRepository
import tv.nextv.core.source.M3uPlaylistLoader
import tv.nextv.core.source.PlaylistLoaderRegistry
import tv.nextv.core.source.XtreamApi
import tv.nextv.core.update.UpdateChecker

/** Assemblage manuel des dépendances de l'application. */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /** Dernier plantage enregistré (absent hors de l'application, dans les tests). */
    val crashLog: CrashLog? get() = (appContext as? NexTvApplication)?.crashLog

    /**
     * Tâche de fond en erreur (stockage plein, base illisible…) : notée dans le journal et dans « Dernier
     * incident », sans fermer l'application (une actualisation automatique ne doit pas interrompre un film).
     */
    private val backgroundErrors = CoroutineExceptionHandler { _, error ->
        runCatching { logger.error("App", "Tâche de fond interrompue", error) }
        crashLog?.record(error, fatal = false)
    }

    /** Portée des tâches qui doivent survivre à la navigation (actualisations). */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + backgroundErrors)

    val redactor = Redactor()
    val logger: Logger = RedactingLogger(AndroidLogger(verbose = BuildConfig.DEBUG), redactor)

    val httpClients = HttpClientProvider(
        baseClient = OkHttpClient(),
        logger = logger,
        networkSettings = NetworkSettings(
            defaultUserAgent = "NixTV/${BuildConfig.VERSION_NAME} (Linux; Android ${Build.VERSION.RELEASE})",
        ),
        // DNS de secours retenus par serveur (lecture impossible à l'adresse donnée par le DNS habituel), gardés d'un
        // lancement à l'autre ; fichier lu à la première résolution, hors du fil principal.
        dnsPins = DnsPins { File(appContext.filesDir, "dns/serveurs.tsv") },
    )

    /** Serveurs du moment de King, Iron TV et Atlas, demandés au fournisseur comme son application ([ProviderHosts]). */
    val providerHosts: ProviderHosts by lazy {
        ProviderHosts(
            File(appContext.filesDir, "providers"),
            { httpClients.client(RequestPurpose.PLAYLIST) },
            // Atlas cherche les serveurs du compte enregistré : son identifiant vient de sa playlist, s'il y en a une.
            accountUsername = { provider ->
                playlistStore.getSources().asSequence()
                    .mapNotNull { (it.location as? tv.nextv.core.model.SourceLocation.Remote)?.url }
                    .filter(provider::owns)
                    .mapNotNull { tv.nextv.core.source.XtreamAccount.parse(it)?.username }
                    .firstOrNull()
            },
        )
    }

    private val database = NexTvDatabase.create(appContext)
    // Lu à chaque enregistrement d'une playlist (après la création des réglages, plus bas).
    val playlistStore = RoomPlaylistStore(database) { settings.mergeChannels.first() }
    val channelDao = database.channelDao()
    val favoriteDao = database.favoriteDao()
    val programmeDao = database.programmeDao()
    val hiddenGroupDao = database.hiddenGroupDao()
    val guideOnlyChannelDao = database.guideOnlyChannelDao()
    val tmdbDao = database.tmdbDao()

    private val cipher = KeystoreSecretCipher()
    val settings = SettingsRepository(appContext, cipher)
    val documentAccess = AndroidDocumentAccess(appContext.contentResolver, logger)

    private val networkOpener = CompositeContentOpener(
        listOf(
            RemoteContentOpener(httpClients, logger),
            ContentResolverOpener(appContext.contentResolver, logger),
        ),
    )

    /** Playlists d'essai jointes au code par la télé qui prête : premier chargement sans le serveur du fournisseur. */
    val preloadedPlaylists = tv.nextv.core.io.PreloadedPlaylists(File(appContext.filesDir, "listes_essai"))

    private val contentOpener = tv.nextv.core.io.PreloadedContentOpener(networkOpener, preloadedPlaylists)

    /** Guide des programmes commun à toutes les playlists, mis en cache sur l'appareil. */
    val epgFeed = HttpEpgFeedProvider(
        clients = httpClients,
        url = HttpEpgFeedProvider.XMLTV_FR_URL.toHttpUrl(),
        directory = File(appContext.filesDir, "epg"),
        logger = logger,
    )

    /** Guides des fournisseurs (comptes Xtream), un par playlist, gardés pour leur cache et leur verrou. */
    private val providerGuides = java.util.concurrent.ConcurrentHashMap<String, HttpEpgFeedProvider>()

    /** Guide du fournisseur d'une playlist Xtream (`xmltv.php`, mêmes identifiants que ses chaînes), `null` pour une autre playlist. */
    private fun providerGuide(source: tv.nextv.core.model.PlaylistSource): HttpEpgFeedProvider? {
        val url = (source.location as? tv.nextv.core.model.SourceLocation.Remote)?.url
            ?.let(tv.nextv.core.source.XtreamAccount::parse)?.xmltvUrl()?.toHttpUrlOrNull() ?: return null
        return providerGuides.getOrPut("${source.id}|$url") {
            HttpEpgFeedProvider(
                clients = httpClients,
                url = url,
                directory = File(appContext.filesDir, "epg_source_${source.id}"),
                logger = logger,
                label = "du fournisseur",
                userAgent = source.userAgent,
            )
        }
    }

    /** Guides d'appoint (Pluto TV, Plex, Samsung TV Plus, epgshare) pour les chaînes que le guide français ne couvre pas. */
    private val extraEpgFeeds = HttpEpgFeedProvider.EXTRA_GUIDES.map { (folder, url) ->
        HttpEpgFeedProvider(
            clients = httpClients,
            url = url.toHttpUrl(),
            directory = File(appContext.filesDir, "epg_$folder"),
            maxAgeMillis = HttpEpgFeedProvider.EXTRA_GUIDE_MAX_AGE_MILLIS[folder] ?: HttpEpgFeedProvider.DEFAULT_MAX_AGE_MILLIS,
            logger = logger,
        )
    }

    /** Comptes Xtream Codes : abonnement (date de fin, connexions simultanées) et chaînes avec replay. */
    val xtreamApi = XtreamApi(httpClients, logger)

    /** Qualité des films et épisodes sans mention dans leur nom : mesurée à la lecture, ou lue sur le serveur. */
    val measuredQualities = MeasuredQualities(channelDao, { playlistStore.getSource(it) }, xtreamApi::vodVideo)

    /** Durée des épisodes d'après le serveur Xtream (fiche d'une série). */
    val episodeDurations = tv.nextv.app.data.catalog.EpisodeDurations(
        source = { playlistStore.getSource(it) },
        categories = xtreamApi::seriesCategories,
        series = xtreamApi::series,
        info = xtreamApi::seriesInfo,
        wholeCatalog = !smallMemoryDevice(appContext),
    )

    /** Section Foot : tour des chaînes « événement » (LALIGA 1 à 5…) retenu d'un jour à l'autre. */
    val eventTurns = EventTurnStore(appContext.getSharedPreferences("event_turns", Context.MODE_PRIVATE))

    /** Lecteur : écrans d'attente des fournisseurs déjà vus (« chaîne momentanément indisponible »), reconnus aussitôt. */
    val waitingCards by lazy {
        val saved = appContext.getSharedPreferences("waiting_cards", Context.MODE_PRIVATE)
        tv.nextv.core.stream.WaitingCards(saved.getString("cards", null).orEmpty().split('\n')) { cards ->
            saved.edit().putString("cards", cards.joinToString("\n")).apply()
        }
    }

    val sourceRepository = SourceRepository(
        store = playlistStore,
        credentialStore = EncryptedCredentialStore(database.credentialDao(), cipher, logger),
        loaders = PlaylistLoaderRegistry(
            listOf(
                M3uPlaylistLoader(
                    contentOpener, ioDispatcher = LoadingThreads.dispatcher, usesProxy = httpClients::usesProxy, internetRadios = true,
                    // Playlist injoignable ou page de blocage à sa place : redemandée avec un autre DNS s'il la trouve ailleurs.
                    rescueDns = { host -> httpClients.rescueDns(host, RequestPurpose.PLAYLIST) != null },
                ),
            ),
        ),
        epgLoader = EpgLoader(
            opener = contentOpener,
            importer = EpgImporter(parserFactory = { Xml.newPullParser() }),
            ioDispatcher = LoadingThreads.dispatcher,
            usesProxy = httpClients::usesProxy,
        ),
        redactor = redactor,
        logger = logger,
        documentAccess = documentAccess,
        epgFeed = epgFeed,
        extraEpgFeeds = extraEpgFeeds,
        sourceEpgFeed = ::providerGuide,
        catchupDays = xtreamApi::archiveDays,
        onCombined = ::adoptHistory,
    )

    /**
     * Playlists réunies pour la première fois : reprises de lecture, « Déjà vu » et chaînes récentes de chacune, repris dans la
     * nouvelle liste sous la clé que leur film, leur série ou leur chaîne y a. Le plus récent l'emporte.
     */
    private suspend fun adoptHistory(combined: PlaylistSource, assembled: AssembledPlaylist) {
        val list = combined.id
        for (member in combined.members) {
            val keys = assembled.keys[member].orEmpty()
            fun key(own: String) = keys[own] ?: own
            // Le titre est retrouvé par sa clé (ProgressRepository.relink).
            for (row in progress.all(member)) progress.restore(row.copy(sourceId = list, itemKey = key(row.itemKey), channelId = 0))
            // Épisode vu : la clé de sa série, puis son numéro (WatchedRepository.episodeKey).
            for (row in watched.all(member)) {
                val title = row.itemKey.substringBefore('|')
                watched.restore(list, key(title) + row.itemKey.removePrefix(title), row.watchedAt)
            }
        }
        progress.relink(list, channelDao)
        // Celles de la première playlist en tête : ajoutées en dernier.
        for (member in combined.members.reversed()) {
            val keys = assembled.keys[member].orEmpty()
            for (channel in settings.recentChannels(member).first().reversed()) settings.addRecentChannel(list, keys[channel] ?: channel)
        }
    }

    /** Playlists réunies : fournisseurs qui n'ouvrent plus rien en ce moment (les chaînes commencent par l'autre). */
    val providerTroubles = tv.nextv.core.stream.ProviderTroubles()

    /** Lecteurs plein écran ouverts (un seul en pratique ; deux le temps de passer d'un titre à l'autre). */
    private val openPlayers = MutableStateFlow(0)

    /** Vrai tant qu'un film ou une chaîne se lit en plein écran : les actualisations automatiques attendent. */
    val playbackOpen: StateFlow<Boolean> = openPlayers.map { it > 0 }.stateIn(applicationScope, SharingStarted.Eagerly, false)

    fun playerOpened() = openPlayers.update { it + 1 }

    fun playerClosed() = openPlayers.update { (it - 1).coerceAtLeast(0) }

    /**
     * Lecteurs qui lisent ou gardent leur flux ouvert : tous les lecteurs ouverts, sauf un direct que la sortie de
     * l'écran a fermé (touche Accueil vers le lanceur, veille, autre appli) et pas encore rouvert.
     */
    private val activePlayers = MutableStateFlow(0)

    /**
     * Vrai tant qu'un lecteur de NixTV lit, ou garde sa connexion au fournisseur (une seule par abonnement) : les aperçus
     * du lanceur NixTV Home attendent, et le calcul de ses matchs s'arrête. Un direct resté derrière NixTV passé en
     * arrière-plan a fermé son flux : il ne compte plus, et le lanceur retrouve ses aperçus.
     */
    val playbackActive: StateFlow<Boolean> = activePlayers.map { it > 0 }.stateIn(applicationScope, SharingStarted.Eagerly, false)

    /** Un lecteur ouvert commence ([active]) ou cesse de lire et de garder son flux. */
    fun playerActive(active: Boolean) = activePlayers.update { if (active) it + 1 else (it - 1).coerceAtLeast(0) }

    val refreshController = RefreshController(applicationScope, sourceRepository, BackgroundWork(playbackOpen))

    val playerFactory = PlayerFactory(appContext, httpClients)

    /** « Baisser le son des pubs » : logo et carton de chaque chaîne, appris une fois et gardés sur l'appareil. */
    val adMarks = AdMarksStore(File(appContext.filesDir, "ad_marks"), applicationScope)

    private val readingUsb = AtomicBoolean(false)

    /**
     * Relit les clés USB en arrière-plan (musique des pubs), prête quand une pub commencera. Rien si une lecture est déjà
     * en cours (clé lente).
     */
    fun refreshAdPlacesInBackground() {
        if (!readingUsb.compareAndSet(false, true)) return
        applicationScope.launch(Dispatchers.IO) {
            try {
                adMusic.refresh()
            } finally {
                readingUsb.set(false)
            }
        }
    }

    /** Musique jouée pendant les pubs : envoyée depuis le téléphone (Réglages › Son), ou dossier « NixTV/musique » d'une clé USB. */
    val adMusic by lazy {
        AdMusicLibrary(File(appContext.filesDir, "ad_music")) { removableMusicFolders(appContext) }.also { music ->
            applicationScope.launch(Dispatchers.IO) { music.refresh() }
        }
    }

    /** « Baisser le son des pubs » : pubs déjà entendues (empreintes du son), reconnues sur toutes les chaînes. */
    val adPrints by lazy {
        AdPrintStore(
            File(appContext.filesDir, "ad_prints/library.bin"),
            applicationScope,
            // Appareil d'environ 1 Go (Fire TV d'entrée de gamme) : moitié moins de pubs gardées (~2 Mo en mémoire).
            if (smallMemoryDevice(appContext)) AdPrintLibrary.DEFAULT_MAX_PRINTS / 2 else AdPrintLibrary.DEFAULT_MAX_PRINTS,
            seed = { runCatching { appContext.assets.open(AdPrintStore.SEED_ASSET) }.getOrNull() },
        )
    }

    /** Aperçu de l'accueil confié au lecteur plein écran, quand on ouvre la chaîne de l'aperçu. */
    val previewHandoff = PreviewHandoffSlot(applicationScope)

    /**
     * Clé de la dernière chaîne lue en plein écran (après un zapping, celle sur laquelle on s'est arrêté) : au retour,
     * l'accueil se place sur elle plutôt que sur celle ouverte au départ.
     */
    val lastLiveChannel = MutableStateFlow<String?>(null)

    /**
     * Carte choisie dans le lanceur NixTV Home (extras `nixtv_ouvrir_type` / `nixtv_ouvrir_id`, voir `MainActivity`) :
     * `NexTvNavHost` ouvre la chaîne ou reprend le film, puis la remet à `null`.
     */
    val launcherOpen = MutableStateFlow<tv.nextv.app.launcher.LauncherOpen?>(null)

    /**
     * Activité de NixTV au premier plan (entre `onResume` et `onPause` ; vrai par défaut, essais sans activité). Android
     * remet une carte du lanceur ([launcherOpen], `onNewIntent`) après `onStart`, juste avant `onResume` : un lecteur
     * resté derrière attend ce moment avant de rouvrir sa chaîne (`PlayerViewModel.onStart`).
     */
    val activityResumed = MutableStateFlow(true)

    /** Rangées données au lanceur NixTV Home (fournisseur `tv.nextv.app.launcher`). */
    val launcherRows: tv.nextv.app.launcher.LauncherRows by lazy { tv.nextv.app.launcher.LauncherRows(this) }

    /** Aperçu vidéo des chaînes favorites dans le lanceur, relayé par NixTV sur la machine elle-même (contrat version 2). */
    val launcherPreview: tv.nextv.app.launcher.LauncherPreview by lazy { tv.nextv.app.launcher.LauncherPreview(this) }

    /**
     * Catégorie du menu des chaînes du lecteur où la chaîne regardée a été choisie (`null` : aucune, ouverte depuis
     * l'accueil ou atteinte en zappant) : l'accueil y passe pour que le retour tombe sur elle.
     */
    val lastLiveCategory = MutableStateFlow<Category?>(null)

    /**
     * Match choisi dans la section Foot, pris par le lecteur qui s'ouvre sur l'une de ses chaînes : ▲ ▼ passent d'une
     * chaîne du match à l'autre, et le menu des chaînes s'ouvre sur sa catégorie.
     */
    val pendingMatch = MutableStateFlow<tv.nextv.app.ui.player.MenuMatch?>(null)

    /**
     * Place de la chaîne regardée ([lastLiveChannel]) dans la liste des chaînes que l'accueil montrera au retour
     * (catégorie et rang, lus dans la base par HomeViewModel.followWatchedChannel) : la liste se charge jusqu'à elle.
     */
    val lastLivePlace = MutableStateFlow<WatchedPlace?>(null)

    /**
     * Qualité choisie à la main pour une chaîne dans les options du lecteur (nom de StreamQuality, "" : version sans
     * mention de qualité), par chaîne ([lockedQualityKey]). Gardée en mémoire seulement : jusqu'à la fermeture de
     * l'application, la chaîne s'ouvre dans cette qualité, sans qualité automatique.
     */
    val lockedQualities = ConcurrentHashMap<String, String>()

    fun lockedQualityKey(sourceId: Long, itemKey: String) = "$sourceId|$itemKey"

    /** Clé TMDB : celle saisie dans les réglages, sinon celle fournie à la compilation (secret CI). */
    private val tmdbKey: StateFlow<String?> = settings.tmdbApiKey
        .stateIn(applicationScope, SharingStarted.Eagerly, null)

    /** Traduction des résumés TMDB en anglais et des descriptions du guide dans une autre langue. */
    val translator = Translator(httpClients, logger)

    val metadata = MetadataRepository(
        database = database,
        client = TmdbClient(
            clients = httpClients,
            apiKey = { tmdbKey.value ?: BuildConfig.TMDB_API_KEY.takeIf { it.isNotBlank() } },
            logger = logger,
            fallbackApiKey = { BuildConfig.TMDB_API_KEY.takeIf { it.isNotBlank() } },
            translator = translator,
        ),
    )

    /** Clé football-data.org : celle saisie dans les réglages, sinon celle fournie à la compilation (secret CI). */
    private val footballKey: StateFlow<String?> = settings.footballApiKey
        .stateIn(applicationScope, SharingStarted.Eagerly, null)

    /** Scores et minute de jeu en direct (tableau des scores public d'ESPN), partagés par la section Foot et le lecteur. */
    val liveScores = LiveScoreClient(httpClients, logger = logger)

    /** Début des mi-temps vues (temps restant avant la reprise dans le bandeau du lecteur). */
    val halfTimes = HalfTimes()

    /** Météo de l'écran des pubs (Open-Meteo, sans clé). */
    val weather = tv.nextv.core.weather.WeatherClient(httpClients, logger = logger)

    /** Durée habituelle des pubs de chaque chaîne (« Fin prévue dans… » de l'écran des pubs), gardée sur l'appareil. */
    val adBreakDurations: tv.nextv.core.audio.AdBreakDurations by lazy {
        tv.nextv.core.audio.AdBreakDurations.decode(adBreakPrefs.getString(AD_BREAKS_KEY, null))
    }

    private val adBreakPrefs by lazy { appContext.getSharedPreferences("ad_breaks", Context.MODE_PRIVATE) }

    /** Page de pub terminée sur [channel] : sa durée compte pour la durée habituelle de la chaîne. */
    fun noteAdBreak(channel: String, millis: Long) {
        if (adBreakDurations.add(channel, millis)) adBreakPrefs.edit().putString(AD_BREAKS_KEY, adBreakDurations.encode()).apply()
    }

    /** Arrêt programmé (options du lecteur) : heure de l'arrêt, `null` sans arrêt. Gardé d'une chaîne à l'autre. */
    val sleepAt = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)

    /** Rappels des programmes du guide (« Me rappeler »), et ceux qui arrivent (fenêtre « C'est l'heure ! », une à la fois). */
    val reminders = tv.nextv.app.data.reminders.ProgrammeReminders(appContext.getSharedPreferences("reminders", Context.MODE_PRIVATE))
    val dueReminders = MutableStateFlow<List<tv.nextv.app.data.reminders.ProgrammeReminder>>(emptyList())

    /** Rappel fermé (« Regarder » ou « Fermer ») : le suivant s'affiche. */
    fun closeReminder(reminder: tv.nextv.app.data.reminders.ProgrammeReminder) =
        dueReminders.update { list -> list.filterNot { it.key == reminder.key } }

    /** Galas de la section MMA (calendrier public d'ESPN : UFC, PFL, Cage Warriors). */
    val mmaSchedule = tv.nextv.core.mma.MmaScheduleClient(httpClients, logger = logger)

    /** Matchs à venir de la section Foot (football-data.org, résultats gardés 30 min). */
    val footballData = FootballDataClient(
        clients = httpClients,
        apiKey = { footballKey.value ?: BuildConfig.FOOTBALL_API_KEY.takeIf { it.isNotBlank() } },
        logger = logger,
        liveScores = liveScores,
    )

    val favorites = FavoritesRepository(database)

    /** Filtres des réglages appliqués aux listes de chaînes (4K masquée, région de France 3). */
    val channelFilters = ChannelFilters(channelDao, hiddenGroupDao)

    /** Reprise de lecture des films et séries (base distincte, sans migration de celle des playlists). */
    private val progressDatabase = ProgressDatabase.create(appContext)
    val progress = ProgressRepository(progressDatabase)

    /** Films et épisodes regardés jusqu'au bout (badge « Déjà vu »). */
    private val watchedDatabase = WatchedDatabase.create(appContext)
    val watched = WatchedRepository(watchedDatabase)

    /** Favoris, reprises, « Déjà vu » et chaînes récentes dont la clé a changé (versions regroupées sous un autre nom). */
    val itemKeyRelinker = tv.nextv.app.data.catalog.ItemKeyRelinker(database, progress, watched, settings)

    /** Sauvegarde et restauration des playlists, favoris, catégories masquées, reprises, « Déjà vu » et réglages. */
    val backup = BackupManager(
        playlistStore = playlistStore,
        sources = sourceRepository,
        favoriteDao = database.favoriteDao(),
        hiddenGroupDao = hiddenGroupDao,
        settings = settings,
        progress = progress,
        watched = watched,
        channelDao = channelDao,
        inTransaction = { block -> database.withTransaction { block() } },
        isTrial = { id -> trials.isTrial(id) },
    )

    /**
     * Télés reliées (Réglages › Télés reliées) : favoris, « Déjà vu », reprises, catégories masquées et réglages
     * partagés par un document chiffré déposé sur filebin, liaison par un code à 6 chiffres.
     */
    val tvSync: tv.nextv.app.data.sync.TvSync by lazy {
        val engine = tv.nextv.core.sync.TvSyncEngine(
            relay = tv.nextv.app.data.sync.FilebinRelay(httpClients.client(RequestPurpose.METADATA)),
            local = tv.nextv.app.data.sync.RoomSyncLocal(
                playlistStore = playlistStore,
                sources = sourceRepository,
                favoriteDao = database.favoriteDao(),
                hiddenGroupDao = hiddenGroupDao,
                settings = settings,
                progress = progress,
                watched = watched,
                channelDao = channelDao,
                inTransaction = { block -> database.withTransaction { block() } },
                isTrial = { id -> trials.isTrial(id) },
            ),
            store = tv.nextv.app.data.sync.EncryptedSyncStateStore(java.io.File(appContext.filesDir, "sync"), cipher::encrypt, cipher::decrypt),
            deviceName = { deviceName() },
            appVersion = BuildConfig.VERSION_NAME,
            logger = logger,
        )
        val changes = kotlinx.coroutines.flow.merge(
            database.invalidationTracker.createFlow("favorites", "hidden_groups", "sources", emitInitialState = false).map { },
            watchedDatabase.invalidationTracker.createFlow("watched", emitInitialState = false).map { },
            progressDatabase.invalidationTracker.createFlow("progress", emitInitialState = false).map { },
            settings.syncedChanges,
        )
        tv.nextv.app.data.sync.TvSync(engine, applicationScope, playbackOpen, changes, logger) { id ->
            // Télé sans playlist : celle venue d'une autre télé est chargée tout de suite.
            refreshController.refresh(id, background = true)
        }
    }

    /**
     * Codes d'essai (Réglages › Configuration et sauvegarde) : prêter son abonnement quelques heures à un ami, sans lui
     * montrer l'adresse de la playlist ; sur la télé de l'ami, playlist d'essai retirée seule à la fin.
     */
    val trials: tv.nextv.app.data.trial.Trials by lazy {
        tv.nextv.app.data.trial.Trials(
            codes = tv.nextv.core.sync.TrialCodes(tv.nextv.app.data.sync.FilebinRelay(httpClients.client(RequestPurpose.METADATA))),
            file = tv.nextv.app.data.trial.EncryptedTrialStore(File(appContext.filesDir, "essais"), cipher::encrypt, cipher::decrypt),
            playlistStore = playlistStore,
            sources = sourceRepository,
            settings = settings,
            preloaded = preloadedPlaylists,
            packList = { source, credentials -> tv.nextv.core.io.PreloadedPlaylists.pack(networkOpener, source, credentials) },
            // Temps compté depuis le démarrage de l'appareil : changer l'heure de la télé ne rallonge pas un essai.
            clock = {
                tv.nextv.core.sync.ClockReading(
                    wall = System.currentTimeMillis(),
                    sinceBoot = android.os.SystemClock.elapsedRealtime(),
                    boot = SystemExits.bootCount(appContext),
                )
            },
            logger = logger,
        )
    }

    /** Liste d'une playlist envoyée pour analyse (Réglages › Playlist) : noms et catégories, sans adresse ni identifiant. */
    val playlistOutlineSender: tv.nextv.app.data.catalog.PlaylistOutlineSender by lazy {
        tv.nextv.app.data.catalog.PlaylistOutlineSender(contentOpener, httpClients.client(RequestPurpose.METADATA), appContext.cacheDir)
    }

    /** Configuration à distance : code affiché sur une télé, configuration envoyée par une autre (filebin, chiffrée). */
    val remoteSetupLink: tv.nextv.core.sync.RemoteSetupLink by lazy {
        tv.nextv.core.sync.RemoteSetupLink(tv.nextv.app.data.sync.FilebinRelay(httpClients.client(RequestPurpose.METADATA)), { deviceName() })
    }

    /** Configuration reçue d'une autre télé : playlist, réglages, clés et catégories masquées installés sur celle-ci. */
    val remoteSetupApplier: tv.nextv.app.data.sync.RemoteSetupApplier by lazy {
        tv.nextv.app.data.sync.RemoteSetupApplier(playlistStore, sourceRepository, hiddenGroupDao, settings, isTrial = { id -> trials.isTrial(id) })
    }

    /** Code de configuration à distance de cette télé (écran de bienvenue, réglages). Rien n'est déposé pendant les tests. */
    val remoteSetupReceiver: tv.nextv.app.data.sync.RemoteSetupReceiver by lazy {
        tv.nextv.app.data.sync.RemoteSetupReceiver(
            link = remoteSetupLink,
            install = { config -> remoteSetupApplier.apply(config) },
            scope = applicationScope,
            logger = logger,
            enabled = Build.FINGERPRINT != "robolectric",
        )
    }

    /** Nom de la télé montré aux autres télés reliées : celui donné dans les paramètres de l'appareil, sinon son modèle. */
    private fun deviceName(): String {
        val named = runCatching { android.provider.Settings.Global.getString(appContext.contentResolver, "device_name") }.getOrNull()
        return named?.takeIf { it.isNotBlank() } ?: listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.distinct().joinToString(" ")
    }

    /** Mises à jour de l'application (versions publiées sur GitHub). */
    val updater = AppUpdater(
        appContext,
        // APK du processeur de l'appareil (deux fois plus léger que l'APK universel) quand il est publié.
        UpdateChecker(httpClients, BuildConfig.UPDATE_REPOSITORY, logger = logger, supportedAbis = android.os.Build.SUPPORTED_ABIS.toList()),
        applicationScope,
        logger,
    )

    /** Playlist transmise par adb, en attente de confirmation dans l'éditeur. */
    val playlistImport = MutableStateFlow<PlaylistImport?>(null)

    fun hasTmdbKey(): Boolean = tmdbKey.value != null || BuildConfig.TMDB_API_KEY.isNotBlank()

    /** La dernière chaîne a déjà été relancée à l'ouverture (une seule fois par lancement). */
    private var lastChannelResumed = false

    /**
     * Dernière chaîne regardée, à relancer à l'ouverture de l'application si le réglage est actif
     * (une seule fois par lancement : pas après le rechargement d'une playlist).
     */
    suspend fun lastChannelToResume(): Long? {
        if (lastChannelResumed) return null
        lastChannelResumed = true
        if (!settings.startOnLastChannel.first()) return null
        val sourceId = settings.activePlaylistId.first() ?: return null
        val key = settings.recentChannels(sourceId).first().firstOrNull() ?: return null
        return channelDao.primaryIdByKey(sourceId, key)
    }

    private val serverTimeZones = ConcurrentHashMap<Long, TimeZone>()

    /**
     * Fuseau horaire du serveur Xtream d'une playlist, dans lequel s'expriment les heures du replay ;
     * celui de l'appareil si le serveur ne l'indique pas.
     */
    suspend fun serverTimeZone(source: PlaylistSource): TimeZone {
        serverTimeZones[source.id]?.let { return it }
        val id = xtreamApi.accountInfo(source)?.serverTimeZone ?: return TimeZone.getDefault()
        // Identifiant inconnu : TimeZone le remplace par GMT.
        val zone = TimeZone.getTimeZone(id).takeIf { it.id == id } ?: return TimeZone.getDefault()
        serverTimeZones[source.id] = zone
        return zone
    }

    /** Applique les réglages enregistrés, prépare le masquage des secrets et les actualisations périodiques. */
    fun start() {
        tvSync.start()
        // Essai reçu (code d'essai) : temps compté et playlist retirée à la fin, ou dès que la télé qui l'a prêté l'arrête.
        trials.start(applicationScope)
        // Enregistrements d'analyse des pubs (retirés en 3.0.55) : ce qui en restait sur l'appareil est effacé.
        applicationScope.launch(Dispatchers.IO) {
            settings.forgetAdRecordings()
            File(appContext.filesDir, "ad_recordings").deleteRecursively()
            File(appContext.filesDir, "ad_tested.tsv").delete()
        }
        // Lanceur NixTV Home : prévenu quand ses rangées changent (favoris, reprises, guide, matchs).
        launcherRows.start()
        // Rappels des programmes : vérifiés toutes les 15 s tant que l'appli tourne ; plusieurs à la même heure
        // s'affichent l'un après l'autre.
        applicationScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val arrived = reminders.takeDue(now)
                dueReminders.update { tv.nextv.app.data.reminders.queueReminders(it, arrived, now) }
                kotlinx.coroutines.delay(REMINDER_CHECK_MILLIS)
            }
        }
        applicationScope.launch {
            var dnsBefore: DnsProvider? = null
            combine(settings.proxySettings, settings.dnsProvider, ::Pair).collect { (proxy, dns) ->
                proxy.credentials?.let {
                    redactor.registerSecret(it.username)
                    redactor.registerSecret(it.password)
                }
                // Autre DNS choisi dans les réglages : le choix de l'utilisateur vaut de nouveau pour tous les serveurs
                // (DNS de secours oubliés). Pas au lancement : c'est le réglage enregistré, pas un changement.
                if (dnsBefore != null && dnsBefore != dns) httpClients.dnsPins.clear()
                dnsBefore = dns
                httpClients.update(proxySettings = proxy, networkSettings = httpClients.networkSettings.copy(dns = dns))
            }
        }
        applicationScope.launch {
            settings.tmdbApiKey.collect { redactor.registerSecret(it) }
        }
        redactor.registerSecret(BuildConfig.TMDB_API_KEY.takeIf { it.isNotBlank() })
        // Clé football-data.org : masquée dans les journaux comme les autres secrets.
        applicationScope.launch {
            settings.footballApiKey.collect { redactor.registerSecret(it) }
        }
        redactor.registerSecret(BuildConfig.FOOTBALL_API_KEY.takeIf { it.isNotBlank() })
        // Clé AudD (reconnaissance des morceaux des radios) : masquée de même.
        applicationScope.launch {
            settings.auddApiKey.collect { redactor.registerSecret(it) }
        }
        redactor.registerSecret(BuildConfig.AUDD_API_KEY.takeIf { it.isNotBlank() })
        // Différé resté sur le disque (application fermée pendant une pause du direct) : jusqu'à plusieurs Go.
        applicationScope.launch(Dispatchers.IO) {
            runCatching { File(appContext.cacheDir, TIMESHIFT_FILE).delete() }
            // Fichier d'une mise à jour déjà installée (ou d'un téléchargement abandonné) : plusieurs dizaines de Mo.
            runCatching { File(appContext.cacheDir, AppUpdater.DOWNLOAD_FOLDER).listFiles()?.forEach { it.delete() } }
            safely("Cache des fiches") { metadata.purge() }
        }
        applicationScope.launch {
            safely("Masquage des identifiants") { sourceRepository.registerStoredSecrets() }
            safely("Noms des playlists") { sourceRepository.cleanStoredNames() }
        }

        // Filtres des réglages (4K masquée, région de France 3, chaînes rassemblées, chaînes françaises seulement) : à
        // chaque changement, et après chaque mise à jour d'une playlist (nouvelles chaînes).
        applicationScope.launch {
            combine(
                settings.hideUhd,
                settings.france3Region,
                settings.mergeChannels,
                settings.frenchOnly,
                sourceRepository.sources.map { sources -> sources.map { it.id to it.status?.lastSuccessAtMillis } }.distinctUntilChanged(),
            ) { hideUhd, region, merge, frenchOnly, sources -> ChannelFilters.Settings(hideUhd, region, merge, frenchOnly) to sources }
                .collectLatest { (filters, sources) ->
                    // Nouvelles règles de rangement (catégories par thème, chaînes françaises) : appliquées tout de suite aux
                    // chaînes enregistrées, sans attendre la relecture de la playlist.
                    safely("Rangement des chaînes") {
                        if (settings.lineupVersion.first() < ChannelLineup.VERSION && sources.isNotEmpty()) {
                            sources.forEach { (id, _) -> channelFilters.rearrange(id) }
                            settings.setLineupVersion(ChannelLineup.VERSION)
                        }
                    }
                    // Une écriture impossible (stockage plein) n'arrête pas la surveillance : nouvel essai au changement suivant.
                    safely("Filtres des chaînes") { sources.forEach { (id, _) -> channelFilters.apply(id, filters) } }
                }
        }

        // Films et séries déjà vus (et pas en cours) : copiés dans la base des chaînes, qui les range en fin de liste.
        applicationScope.launch {
            val seen = database.seenTitleDao()
            settings.activePlaylistId.distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                combine(
                    watched.observeKeys(id),
                    progress.observeAll(id, tv.nextv.core.model.ContentKind.MOVIE.name),
                    progress.observeAll(id, tv.nextv.core.model.ContentKind.SERIES.name),
                ) { keys, movies, series -> tv.nextv.app.data.progress.SeenTitles.of(keys, (movies + series).map { it.itemKey }) }
                    .distinctUntilChanged()
                    .collect { keys ->
                        // Écrit seulement ce qui change : chaque écriture fait recharger les listes de films et de séries.
                        safely("Déjà vu en fin de liste") { if (seen.keys(id).toSet() != keys) seen.replace(id, keys) }
                    }
            }
        }

        // Reprises de lecture : rattachées à leurs films et épisodes au lancement et après chaque mise à jour d'une
        // playlist (leur numéro de ligne change quand l'adresse du flux change).
        applicationScope.launch {
            sourceRepository.sources.map { sources -> sources.map { it.id to it.status?.lastSuccessAtMillis } }.distinctUntilChanged()
                .collect { sources ->
                    sources.forEach { (id, _) ->
                        // D'abord les clés des titres renommés par un meilleur nettoyage (favoris, reprises, « Déjà vu »).
                        safely("Favoris et reprises des titres renommés") { itemKeyRelinker.relink(id) }
                        safely("Reprises de lecture") { progress.relink(id, channelDao) }
                    }
                }
        }

        // Actualisations automatiques tant que l'application tourne (les TV restent souvent allumées) :
        // la playlist selon la fréquence choisie dans les réglages, le guide dès qu'il a vieilli.
        applicationScope.launch {
            while (true) {
                delay(PERIODIC_CHECK_MILLIS)
                safely("Actualisation périodique") {
                    val active = settings.activePlaylistId.firstOrNull()?.let { sourceRepository.getSource(it) } ?: return@safely
                    val frequency = settings.playlistRefresh.first()
                    val now = System.currentTimeMillis()
                    // Playlists réunies : chacune des siennes a sa propre date.
                    val due: (PlaylistSource) -> Boolean = { frequency.dueWhileRunning(it.status.lastSuccessAtMillis, now) }
                    if (sourceRepository.providersOf(active).any(due)) {
                        // Playlist puis guide.
                        refreshController.refresh(active.id, background = true, due = due)
                    } else {
                        // Ne retélécharge le guide que s'il a vieilli.
                        refreshController.refreshEpg(active.id, background = true)
                    }
                }
            }
        }
    }

    /** Étape d'une tâche de fond permanente : une erreur est notée, la tâche continue. */
    private suspend fun safely(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("App", "$what : échec", e)
        }
    }

    private companion object {
        const val AD_BREAKS_KEY = "durations"
        const val HOUR = 60 * 60_000L
        const val PERIODIC_CHECK_MILLIS = 3 * HOUR
    }
}

/**
 * Lance les actualisations dans la portée de l'application : quitter un écran ne les interrompt pas.
 * Les résultats sont diffusés pour être signalés à l'utilisateur.
 */
class RefreshController(
    private val scope: CoroutineScope,
    private val repository: SourceRepository,
    /** Actualisations automatiques : jamais pendant une lecture ([BackgroundWork]). */
    private val background: BackgroundWork? = null,
) {
    data class Event(val sourceId: Long, val result: RefreshResult, val epgOnly: Boolean = false)

    private val mutableEvents = MutableSharedFlow<Event>(extraBufferCapacity = 16)
    val events: SharedFlow<Event> = mutableEvents.asSharedFlow()

    /**
     * @param background actualisation automatique (au lancement, périodique) et non demandée à l'instant : elle
     *   attend la fin d'une lecture en cours.
     * @param due playlists réunies : celles à recharger ([SourceRepository.refresh]).
     * @param onResult appelé avec le résultat, avant qu'il ne soit diffusé (suites à donner à une réussite).
     */
    fun refresh(
        sourceId: Long,
        background: Boolean = false,
        due: (PlaylistSource) -> Boolean = { true },
        onResult: suspend (RefreshResult) -> Unit = {},
    ) {
        scope.launch {
            val result = quietly(background) { repository.refresh(sourceId, due = due) }
            onResult(result)
            mutableEvents.emit(Event(sourceId, result))
        }
    }

    fun refreshEpg(sourceId: Long, force: Boolean = false, background: Boolean = false, onResult: suspend (RefreshResult) -> Unit = {}) {
        scope.launch {
            val result = quietly(background) { repository.refreshEpg(sourceId, force) }
            onResult(result)
            mutableEvents.emit(Event(sourceId, result, epgOnly = true))
        }
    }

    fun refreshAll() {
        scope.launch {
            repository.refreshAll().forEach { (id, result) -> mutableEvents.emit(Event(id, result)) }
        }
    }

    private suspend fun quietly(wait: Boolean, block: suspend () -> RefreshResult): RefreshResult =
        if (wait && background != null) background.run(block) else block()
}

/** Rappels des programmes vérifiés toutes les 15 s. */
private const val REMINDER_CHECK_MILLIS = 15_000L
