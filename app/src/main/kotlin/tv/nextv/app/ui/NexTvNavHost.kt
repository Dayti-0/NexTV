package tv.nextv.app.ui

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.nextv.app.MainActivity
import tv.nextv.app.ui.common.appContainer
import tv.nextv.app.ui.detail.DetailScreen
import tv.nextv.app.ui.editor.SourceEditorScreen
import tv.nextv.app.ui.editor.SourceEditorViewModel
import tv.nextv.app.ui.home.HomeScreen
import tv.nextv.app.ui.phonesetup.PhoneSetupScreen
import tv.nextv.app.ui.player.PlayerScreen
import tv.nextv.app.ui.player.PlayerViewModel
import tv.nextv.app.ui.settings.ChannelGroupsScreen
import tv.nextv.app.ui.settings.ProxySettingsScreen
import tv.nextv.app.ui.settings.QuickSetupScreen
import tv.nextv.app.ui.settings.RemoteReceiveScreen
import tv.nextv.app.ui.settings.rememberRemoteSetupCode
import tv.nextv.app.ui.settings.RemoteSendScreen
import tv.nextv.app.ui.settings.SettingsScreen
import tv.nextv.app.ui.sources.SourcesScreen
import tv.nextv.app.ui.settings.AppearanceScreen
import tv.nextv.app.ui.startup.StartupScreen
import tv.nextv.app.ui.theme.VideoTheme
import tv.nextv.app.ui.startup.StartupViewModel
import tv.nextv.app.ui.startup.WelcomeScreen
import tv.nextv.core.model.ContentKind

internal object Routes {
    const val STARTUP = "startup?${StartupViewModel.ARG_RELOAD}={${StartupViewModel.ARG_RELOAD}}"
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val PLAYLISTS = "playlists"
    const val EDITOR = "editor?${SourceEditorViewModel.ARG_SOURCE_ID}={${SourceEditorViewModel.ARG_SOURCE_ID}}"
    const val PLAYER = "player/{${PlayerViewModel.ARG_CHANNEL_ID}}?${PlayerViewModel.ARG_RESUME}={${PlayerViewModel.ARG_RESUME}}" +
        "&${PlayerViewModel.ARG_REPLAY_START}={${PlayerViewModel.ARG_REPLAY_START}}&${PlayerViewModel.ARG_REPLAY_STOP}={${PlayerViewModel.ARG_REPLAY_STOP}}" +
        "&${PlayerViewModel.ARG_FAVORITES}={${PlayerViewModel.ARG_FAVORITES}}&${PlayerViewModel.ARG_GROUP}={${PlayerViewModel.ARG_GROUP}}"
    const val MOVIE = "movie/{$ARG_ITEM}"
    const val SERIES = "series/{$ARG_ITEM}"
    const val SETTINGS = "settings"
    const val APPEARANCE = "appearance"
    const val SETUP = "setup"
    const val PROXY = "proxy"
    const val GROUPS = "groups/{$ARG_KIND}"
    const val PHONE_SETUP = "phone-setup"
    const val REMOTE_SEND = "remote-send"
    const val REMOTE_RECEIVE = "remote-receive"
    const val TRIAL_CODES = "trial-codes"
    const val TRIAL_REDEEM = "trial-redeem"
    const val MULTIVIEW = "multiview/{${tv.nextv.app.ui.multiview.MultiViewViewModel.ARG_CHANNEL_ID}}"

    fun startup(reload: Boolean = false) = "startup?${StartupViewModel.ARG_RELOAD}=$reload"
    fun multiview(channelId: Long) = "multiview/$channelId"
    fun editor(sourceId: Long? = null) = "editor?${SourceEditorViewModel.ARG_SOURCE_ID}=${sourceId ?: -1}"
    fun player(channelId: Long, resume: String = PlayerViewModel.RESUME_ASK) = "player/$channelId?${PlayerViewModel.ARG_RESUME}=$resume"

    /** Chaîne ouverte depuis les favoris : menu des chaînes et zapping restent dans les favoris. */
    fun favoritePlayer(channelId: Long) = "player/$channelId?${PlayerViewModel.ARG_FAVORITES}=true"

    /** Chaîne ouverte depuis une catégorie ([group] vide : sans groupe) : le zapping reste dans cette catégorie. */
    fun groupPlayer(channelId: Long, group: String) = "player/$channelId?${PlayerViewModel.ARG_GROUP}=${Uri.encode(group)}"

    /** Programme passé d'une chaîne avec replay. */
    fun replay(channelId: Long, startMillis: Long, stopMillis: Long) =
        "player/$channelId?${PlayerViewModel.ARG_REPLAY_START}=$startMillis&${PlayerViewModel.ARG_REPLAY_STOP}=$stopMillis"
    fun groups(kind: ContentKind) = "groups/${kind.name}"
    fun movie(channelId: Long) = "movie/$channelId"
    fun series(channelId: Long) = "series/$channelId"
}

private const val ARG_ITEM = "itemId"

/** Arguments de l'écran du lecteur ([Routes.PLAYER]) et leurs valeurs par défaut. */
internal val playerArguments = listOf(
    navArgument(PlayerViewModel.ARG_CHANNEL_ID) { type = NavType.LongType },
    navArgument(PlayerViewModel.ARG_RESUME) {
        type = NavType.StringType
        defaultValue = PlayerViewModel.RESUME_ASK
    },
    navArgument(PlayerViewModel.ARG_REPLAY_START) {
        type = NavType.LongType
        defaultValue = 0L
    },
    navArgument(PlayerViewModel.ARG_REPLAY_STOP) {
        type = NavType.LongType
        defaultValue = 0L
    },
    navArgument(PlayerViewModel.ARG_FAVORITES) {
        type = NavType.BoolType
        defaultValue = false
    },
    navArgument(PlayerViewModel.ARG_GROUP) {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    },
)

/** Fondu d'entrée et de sortie des écrans. */
private const val PAGE_FADE_IN_MILLIS = 240
private const val PAGE_FADE_OUT_MILLIS = 160
private const val ARG_KIND = "kind"

/**
 * Démarrage → accueil (ou bienvenue sans playlist). Changer de playlist active repasse par
 * l'écran de démarrage, qui charge son contenu avec une progression réelle.
 */
@Composable
fun NexTvNavHost() {
    val navController = rememberNavController()
    // Appui long sur « Retour » : retour direct à l'accueil, depuis n'importe quel écran.
    val activity = LocalActivity.current as? MainActivity
    DisposableEffect(activity, navController) {
        activity?.onLongBack = { navController.popBackStack(Routes.HOME, inclusive = false) }
        onDispose { activity?.onLongBack = null }
    }
    // Playlist transmise par adb : éditeur prérempli, après l'écran de démarrage (qui remplace la pile).
    val container = appContainer()
    // Écran affiché (modèle de la route, sans numéro de chaîne) : noté pour « Dernier incident ».
    DisposableEffect(navController, container) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ -> container.crashLog?.screen(destination.route) }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    val playlistImport by container.playlistImport.collectAsState()
    LaunchedEffect(playlistImport) {
        if (playlistImport == null) return@LaunchedEffect
        navController.currentBackStackEntryFlow.first { it.destination.route != Routes.STARTUP }
        navController.navigate(Routes.editor())
    }
    // Carte choisie dans le lanceur NixTV Home : lecteur ouvert directement sur la chaîne (zapping dans les favoris
    // quand elle en est un), ou film / épisode repris à sa position, par-dessus l'accueil de NixTV. Ensuite, tout se
    // passe comme dans NixTV : « Retour » reste dans l'appli (menu des chaînes sur un direct, accueil de NixTV en
    // quittant le lecteur) ; seule la touche Accueil ramène au lanceur (demande de l'utilisateur, 8/12/2026).
    val launcherOpen by container.launcherOpen.collectAsState()
    LaunchedEffect(launcherOpen) {
        val open = launcherOpen ?: return@LaunchedEffect
        val entry = navController.currentBackStackEntryFlow.first { it.destination.route != Routes.STARTUP }
        val route = if (entry.destination.route == Routes.WELCOME) null else launcherRoute(container, open)
        container.launcherOpen.compareAndSet(open, null)
        if (route == null) return@LaunchedEffect
        navController.navigate(route) { popUpTo(Routes.HOME) { inclusive = false } }
    }
    AppNavHost(navController)
    // Rappel d'un programme qui commence (fiche du guide › « Me rappeler ») : par-dessus l'écran affiché. « Regarder »
    // remplace le lecteur ouvert (un seul flux à la fois : l'abonnement n'a qu'une connexion).
    // Plusieurs rappels à la même heure : l'un après l'autre.
    val dueReminders by container.dueReminders.collectAsState()
    dueReminders.firstOrNull()?.let { reminder ->
        tv.nextv.app.ui.guide.ReminderDialog(
            reminder,
            onWatch = {
                container.closeReminder(reminder)
                navController.navigate(Routes.player(reminder.channelId)) { popUpTo(Routes.PLAYER) { inclusive = true } }
            },
            onDismiss = { container.closeReminder(reminder) },
        )
    }
    // Essai reçu (code d'essai) fini ou arrêté : sa playlist est déjà retirée ; annoncé par-dessus l'écran affiché.
    // Seulement la fin à annoncer : l'état change chaque minute pendant un essai (temps compté).
    val trials = container.trials.state.collectAsState()
    val trialEnded by remember { derivedStateOf { trials.value.ended } }
    trialEnded?.let { reason ->
        tv.nextv.app.ui.trial.TrialEndedDialog(reason, onDismiss = { container.applicationScope.launch { container.trials.dismissEnded() } })
    }
}


@Composable
private fun AppNavHost(navController: NavHostController) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    // Transitions courtes entre les écrans (0,7 s par défaut : l'appli paraissait lente à réagir). Le lecteur
    // s'ouvre et se ferme sans fondu (image noire tout de suite, retour immédiat à l'écran d'avant).
    // Configuration reçue d'une autre télé (code affiché ici) : sa playlist se charge, puis l'accueil.
    LaunchedEffect(container) {
        container.remoteSetupReceiver.installed.collect { navController.restartAt(Routes.startup(reload = true)) }
    }
    // Essai reçu fini ou arrêté alors que sa playlist était affichée (déjà retirée) : l'appli repart de l'écran de
    // démarrage (autre playlist de la télé, ou écran de bienvenue), lecteur fermé ; aussi quand l'essai a pris fin
    // pendant que l'appli était fermée et qu'Android la rouvre sur l'écran où elle était.
    val trialPlaylistRemoved by container.trials.activeRemoved.collectAsState()
    LaunchedEffect(trialPlaylistRemoved) {
        if (trialPlaylistRemoved) {
            container.trials.activeRemovedHandled()
            navController.restartAt(Routes.startup())
        }
    }
    // Playlist affichée prêtée par un code d'essai : verrouillée sur cette télé tant que le code sert. L'appli repart de
    // l'écran de démarrage (autre playlist, ou « Playlist verrouillée ») dès que l'on quitte l'écran des codes (le code
    // créé reste affiché tant qu'on y est).
    val lockedPlaylists by container.trials.locked.collectAsState()
    val activePlaylist by container.settings.activePlaylistId.collectAsState(initial = null)
    val currentEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentEntry?.destination?.route
    LaunchedEffect(lockedPlaylists, activePlaylist, currentRoute) {
        val id = activePlaylist ?: return@LaunchedEffect
        if (currentRoute == null || currentRoute == Routes.STARTUP || currentRoute == Routes.TRIAL_CODES) return@LaunchedEffect
        if (id in lockedPlaylists) navController.restartAt(Routes.startup())
    }
    // Marges de l'écran (Réglages › Affichage) : télé qui coupe le tour de l'image (télé Tokai, 9/12/2026 : bord gauche
    // coupé). Toute l'appli est rentrée d'autant, sauf la vidéo en plein écran (lecteur, multi-écran).
    val margin by container.settings.screenMargin.collectAsState(initial = 0)
    val fullVideo = currentRoute == Routes.PLAYER || currentRoute == Routes.MULTIVIEW
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val share = if (fullVideo) 0f else margin / 100f
    NavHost(
        modifier = Modifier.padding(horizontal = maxWidth * share, vertical = maxHeight * share),
        navController = navController,
        startDestination = Routes.STARTUP,
        enterTransition = { if (targetState.destination.route == Routes.PLAYER) EnterTransition.None else fadeIn(tween(PAGE_FADE_IN_MILLIS)) },
        exitTransition = { if (targetState.destination.route == Routes.PLAYER) ExitTransition.None else fadeOut(tween(PAGE_FADE_OUT_MILLIS)) },
        popEnterTransition = { if (initialState.destination.route == Routes.PLAYER) EnterTransition.None else fadeIn(tween(PAGE_FADE_IN_MILLIS)) },
        popExitTransition = { if (initialState.destination.route == Routes.PLAYER) ExitTransition.None else fadeOut(tween(PAGE_FADE_OUT_MILLIS)) },
    ) {
        composable(
            Routes.STARTUP,
            arguments = listOf(
                navArgument(StartupViewModel.ARG_RELOAD) {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) {
            StartupScreen(
                onHome = {
                    navController.restartAt(Routes.HOME)
                    scope.launch {
                        // Configuration rapide pas encore proposée : par-dessus l'accueil, une seule fois.
                        if (!container.settings.quickSetupDone.first()) {
                            navController.navigate(Routes.SETUP)
                        } else {
                            // Réglage « Démarrer sur la dernière chaîne » : lecture directe, l'accueil reste derrière (sauf
                            // ouverture demandée par le lanceur NixTV Home, qui choisit lui-même quoi lire).
                            if (container.launcherOpen.value == null) container.lastChannelToResume()?.let { navController.navigate(Routes.player(it)) }
                        }
                    }
                },
                onWelcome = {
                    // Première ouverture : d'abord les chaînes (playlist, téléphone ou code de configuration à distance) ;
                    // la configuration rapide vient une fois la playlist chargée (onHome), sauf installation à distance.
                    navController.restartAt(Routes.WELCOME)
                },
                onChoosePlaylist = { navController.navigate(Routes.PLAYLISTS) },
                // Même quand aucune playlist ne charge : atteindre les Réglages (DNS, diagnostic du serveur).
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                // Toutes les playlists prêtées par un code d'essai : la liste des codes (arrêter un essai).
                onTrialCodes = { navController.navigate(Routes.TRIAL_CODES) },
            )
        }
        composable(Routes.WELCOME) {
            WelcomeScreen(
                onAdd = { navController.navigate(Routes.editor()) },
                onAddFromPhone = { navController.navigate(Routes.PHONE_SETUP) },
                // Code de configuration à distance : la personne qui a donné l'appli installe tout de chez elle.
                remote = rememberRemoteSetupCode(),
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onTrialCode = { navController.navigate(Routes.TRIAL_REDEEM) },
            )
        }
        composable(Routes.HOME) {
            // Première ouverture d'une version 3 : ses nouveautés, une seule fois.
            tv.nextv.app.ui.update.WhatsNewOnce()
            HomeScreen(
                onPlay = { navController.navigate(Routes.player(it)) },
                onPlayFavorite = { navController.navigate(Routes.favoritePlayer(it)) },
                onPlayInGroup = { id, group -> navController.navigate(Routes.groupPlayer(id, group)) },
                onMovie = { navController.navigate(Routes.movie(it)) },
                onSeries = { navController.navigate(Routes.series(it)) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onResume = { navController.navigate(Routes.player(it, PlayerViewModel.RESUME_YES)) },
                onReplay = { channelId, start, stop -> navController.navigate(Routes.replay(channelId, start, stop)) },
            )
        }
        composable(
            Routes.MOVIE,
            arguments = listOf(navArgument(ARG_ITEM) { type = NavType.LongType }),
        ) { entry ->
            DetailScreen(
                channelId = entry.arguments?.getLong(ARG_ITEM) ?: -1,
                kind = ContentKind.MOVIE,
                onPlay = { navController.navigate(Routes.player(it)) },
                onBack = { navController.popBackStack() },
                onResume = { navController.navigate(Routes.player(it, PlayerViewModel.RESUME_YES)) },
                onRestart = { navController.navigate(Routes.player(it, PlayerViewModel.RESUME_NO)) },
                onOpenItem = { id, kind -> navController.navigate(if (kind == ContentKind.SERIES) Routes.series(id) else Routes.movie(id)) },
            )
        }
        composable(
            Routes.SERIES,
            arguments = listOf(navArgument(ARG_ITEM) { type = NavType.LongType }),
        ) { entry ->
            DetailScreen(
                channelId = entry.arguments?.getLong(ARG_ITEM) ?: -1,
                kind = ContentKind.SERIES,
                onPlay = { navController.navigate(Routes.player(it)) },
                onBack = { navController.popBackStack() },
                onResume = { navController.navigate(Routes.player(it, PlayerViewModel.RESUME_YES)) },
                onRestart = { navController.navigate(Routes.player(it, PlayerViewModel.RESUME_NO)) },
                onOpenItem = { id, kind -> navController.navigate(if (kind == ContentKind.SERIES) Routes.series(id) else Routes.movie(id)) },
            )
        }
        composable(Routes.PLAYER, arguments = playerArguments) {
            // Interface sur l'image : toujours sombre, même avec une palette claire.
            VideoTheme {
                PlayerScreen(
                    onBack = { navController.popBackStack() },
                    backToHome = { navController.previousBackStackEntry?.destination?.route == Routes.HOME },
                    // Options › « Multi-écran » : le lecteur se ferme, la chaîne regardée est le premier écran.
                    onMultiView = { id -> navController.navigate(Routes.multiview(id)) { popUpTo(Routes.PLAYER) { inclusive = true } } },
                )
            }
        }
        composable(
            Routes.MULTIVIEW,
            arguments = listOf(navArgument(tv.nextv.app.ui.multiview.MultiViewViewModel.ARG_CHANNEL_ID) { type = NavType.LongType }),
        ) {
            VideoTheme {
                // Retour depuis l'écran scindé : lecteur normal sur la chaîne de l'écran sélectionné.
                tv.nextv.app.ui.multiview.MultiViewScreen(
                    onExit = { id ->
                        if (id == null) {
                            navController.popBackStack()
                        } else {
                            navController.navigate(Routes.player(id, PlayerViewModel.RESUME_NO)) { popUpTo(Routes.MULTIVIEW) { inclusive = true } }
                        }
                    },
                )
            }
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onPlaylists = { navController.navigate(Routes.PLAYLISTS) },
                onProxy = { navController.navigate(Routes.PROXY) },
                onGroups = { navController.navigate(Routes.groups(it)) },
                onRestored = { navController.restartAt(Routes.startup(reload = true)) },
                onAppearance = { navController.navigate(Routes.APPEARANCE) },
                onQuickSetup = { navController.navigate(Routes.SETUP) },
                onRemoteSend = { navController.navigate(Routes.REMOTE_SEND) },
                onRemoteReceive = { navController.navigate(Routes.REMOTE_RECEIVE) },
                onTrialCodes = { navController.navigate(Routes.TRIAL_CODES) },
                onTrialRedeem = { navController.navigate(Routes.TRIAL_REDEEM) },
            )
        }
        composable(Routes.REMOTE_SEND) {
            RemoteSendScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.TRIAL_CODES) {
            tv.nextv.app.ui.trial.TrialCodesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.TRIAL_REDEEM) {
            // Code accepté : la playlist d'essai, choisie, se charge avec l'écran de démarrage, puis l'accueil.
            tv.nextv.app.ui.trial.TrialRedeemScreen(
                onBack = { navController.popBackStack() },
                onInstalled = { navController.restartAt(Routes.startup(reload = true)) },
            )
        }
        composable(Routes.REMOTE_RECEIVE) {
            RemoteReceiveScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SETUP) {
            QuickSetupScreen(onDone = { navController.popBackStack() })
        }
        composable(Routes.APPEARANCE) {
            AppearanceScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PLAYLISTS) {
            SourcesScreen(
                onBack = { navController.popBackStack() },
                onAdd = { navController.navigate(Routes.editor()) },
                onAddFromPhone = { navController.navigate(Routes.PHONE_SETUP) },
                onEdit = { navController.navigate(Routes.editor(it)) },
                onReload = { navController.restartAt(Routes.startup()) },
            )
        }
        composable(
            Routes.EDITOR,
            arguments = listOf(
                navArgument(SourceEditorViewModel.ARG_SOURCE_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                },
            ),
        ) {
            SourceEditorScreen(
                onClose = { navController.popBackStack() },
                onReload = { navController.restartAt(Routes.startup(reload = true)) },
            )
        }
        composable(Routes.PHONE_SETUP) {
            PhoneSetupScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PROXY) {
            ProxySettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.GROUPS, arguments = listOf(navArgument(ARG_KIND) { type = NavType.StringType })) { entry ->
            val kind = ContentKind.entries.firstOrNull { it.name == entry.arguments?.getString(ARG_KIND) } ?: ContentKind.LIVE
            ChannelGroupsScreen(kind = kind, onBack = { navController.popBackStack() })
        }
    }
    }
}

/** Ouvre [route] en vidant la pile : « Retour » quitte alors l'application. */
private fun NavHostController.restartAt(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Écran du lecteur pour une carte du lanceur NixTV Home, ou `null` si elle n'est plus dans la playlist active (playlist
 * changée ou actualisée depuis que le lanceur a lu ses rangées).
 */
internal suspend fun launcherRoute(container: tv.nextv.app.AppContainer, open: tv.nextv.app.launcher.LauncherOpen): String? {
    val sourceId = container.settings.activePlaylistId.first() ?: return null
    val channel = runCatching { container.channelDao.get(open.id) }.getOrNull() ?: return null
    if (channel.sourceId != sourceId) return null
    return when (open.kind) {
        tv.nextv.app.launcher.LauncherRows.KIND_CHANNEL -> {
            if (channel.kind != ContentKind.LIVE.name) return null
            // Carte d'un match (même cible que sa première chaîne) : le lecteur reçoit toutes ses chaînes, comme depuis la
            // section Foot (▲ ▼ de l'une à l'autre, et la suivante tout de suite si celle-ci ne montre rien).
            container.pendingMatch.value = container.launcherRows.liveMatches.value
                .firstOrNull { it.channels.firstOrNull()?.id == channel.id && it.channels.size > 1 }
                ?.let { tv.nextv.app.ui.player.menuMatchesOf(listOf(it), it.kickoffMillis).firstOrNull() }
            val favorite = runCatching { container.favoriteDao.list(sourceId, ContentKind.LIVE.name) }.getOrDefault(emptyList())
                .any { it.itemKey == channel.itemKey }
            if (favorite) Routes.favoritePlayer(channel.id) else Routes.player(channel.id)
        }
        else -> {
            if (channel.kind == ContentKind.LIVE.name) return null
            Routes.player(channel.id, PlayerViewModel.RESUME_YES)
        }
    }
}
