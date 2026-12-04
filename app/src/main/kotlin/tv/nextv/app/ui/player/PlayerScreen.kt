package tv.nextv.app.ui.player

import tv.nextv.app.ui.common.noProgrammeText
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import tv.nextv.app.player.AdWatch
import tv.nextv.app.player.VideoFrameSampler
import tv.nextv.app.player.VideoViews
import tv.nextv.app.R
import org.videolan.libvlc.util.VLCVideoLayout
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.data.db.GroupRow
import tv.nextv.app.data.settings.AspectMode
import tv.nextv.app.data.settings.RadioVisual
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.components.edgeFade
import tv.nextv.app.ui.components.Badge
import tv.nextv.app.ui.components.ChannelLogo
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.app.ui.components.IconAction
import tv.nextv.app.ui.components.LiveProgress
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.StatusPill
import tv.nextv.app.ui.components.rememberWindowInfo
import tv.nextv.app.ui.guide.ProgrammeArt
import tv.nextv.app.ui.guide.ProgrammeSheet
import tv.nextv.app.ui.guide.formatDuration
import tv.nextv.app.ui.home.Category
import tv.nextv.app.ui.home.qualityLabel
import tv.nextv.app.ui.settings.qualityTargetLabel
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.audio.AdOpening
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.stream.QualityTarget
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import androidx.annotation.OptIn as AndroidXOptIn

@AndroidXOptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    /** L'écran d'avant est l'accueil : son aperçu peut continuer sur le direct en cours. */
    backToHome: () -> Boolean = { false },
    /** Ouvert par le lanceur NixTV Home : sur un direct, « Retour » ferme le lecteur au lieu d'ouvrir le menu des chaînes. */
    backLeaves: Boolean = false,
) {
    val context = LocalContext.current.applicationContext
    val viewModel = appViewModel { container, handle -> PlayerViewModel(container, handle, context) }
    // Retour à l'accueil sur un direct : l'aperçu continue sur ce flux, sans le rouvrir.
    val leave: () -> Unit = {
        if (backToHome()) viewModel.keepStreamForHome()
        onBack()
    }
    // Appui long sur « Retour » (retour direct à l'accueil) : l'aperçu reprend aussi le flux. Ce raccourci passait à
    // côté : l'aperçu restait noir 2 s le temps de rouvrir la chaîne (vu sur la box le 25/11/2026).
    val activity = androidx.activity.compose.LocalActivity.current as? tv.nextv.app.MainActivity
    DisposableEffect(activity, viewModel) {
        val toHome = activity?.onLongBack
        activity?.onLongBack = toHome?.let { home -> { viewModel.keepStreamForHome(); home() } }
        onDispose { if (activity != null && toHome != null) activity.onLongBack = toHome }
    }
    val player by viewModel.player.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val menu by viewModel.menu.collectAsStateWithLifecycle()
    val menuGroups by viewModel.menuGroups.collectAsStateWithLifecycle()
    val menuFavorites by viewModel.menuFavorites.collectAsStateWithLifecycle()
    val menuMatches by viewModel.menuMatches.collectAsStateWithLifecycle()
    val menuMatchRows by viewModel.menuMatchRows.collectAsStateWithLifecycle()
    val menuChannels = viewModel.menuChannels.collectAsLazyPagingItems()
    val programmeSheet by viewModel.programmeSheet.collectAsStateWithLifecycle()
    val menuProgramme by viewModel.menuProgramme.collectAsStateWithLifecycle()
    val window = rememberWindowInfo()
    // Film (ou dernier épisode) terminé : retour à l'écran d'où il a été lancé.
    LaunchedEffect(state.finished) { if (state.finished) leave() }
    var bannerTrigger by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(true) }
    var infoVisible by rememberSaveable { mutableStateOf(false) }
    var optionsVisible by rememberSaveable { mutableStateOf(false) }
    // Arrêt programmé (options) : une minute avant, un message (OK continue) ; à l'heure, le lecteur se ferme et l'appli
    // passe derrière l'écran d'accueil de la télé, qui peut se mettre en veille.
    val sleepStore = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? tv.nextv.app.NexTvApplication)?.container?.sleepAt
    val sleepAt by (sleepStore ?: remember { kotlinx.coroutines.flow.MutableStateFlow<Long?>(null) }).collectAsState()
    var sleepLeft by remember { mutableStateOf<Long?>(null) }
    val currentOnBack by rememberUpdatedState(onBack)
    LaunchedEffect(sleepAt) {
        val at = sleepAt
        if (at == null) {
            sleepLeft = null
            return@LaunchedEffect
        }
        while (true) {
            val left = at - System.currentTimeMillis()
            if (left <= 0) {
                sleepLeft = null
                sleepStore?.value = null
                activity?.moveTaskToBack(true)
                currentOnBack()
                break
            }
            sleepLeft = left.takeIf { it <= SLEEP_WARNING_MILLIS }
            delay(1_000)
        }
    }
    // Moteur VLC (son ou vidéo que le lecteur de l'appli ne sait pas lire) : même écran, même commandes.
    val vlc by viewModel.vlcPlayback.collectAsStateWithLifecycle()
    val activePlayer: Player? = vlc?.player ?: player
    val aspect by viewModel.aspectMode.collectAsStateWithLifecycle()
    val qualityTarget by viewModel.qualityTarget.collectAsStateWithLifecycle()
    val radioVisual by viewModel.radioVisual.collectAsStateWithLifecycle()
    val lowPower = remember { tv.nextv.app.player.smallMemoryDevice(context) }
    val rootFocus = remember { FocusRequester() }
    // Pendant une pause du direct, chaque seconde (retard sur le direct affiché) ; sinon toutes les 5 s.
    val now by produceState(System.currentTimeMillis(), state.paused) {
        while (true) {
            value = System.currentTimeMillis()
            delay(if (state.paused) 1_000 else 5_000)
        }
    }

    // Bandeau et touches du lecteur : direct, et replay (programme lu depuis l'enregistrement du serveur).
    val bannerMode = state.isLive || state.replay != null

    // Écran pendant les pubs : la pub en petit dans un coin, le reste autour. OK : le bandeau, comme d'habitude ; Retour :
    // « ce n'est pas une pub ». Écran en largeur seulement (télé, tablette couchée).
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val boardShown = state.adBoard != null && landscape && !menu.open

    // Lecture en pause (direct, replay, film…) : icône au centre de l'écran.
    var playWhenReady by remember(activePlayer) { mutableStateOf(activePlayer?.playWhenReady ?: true) }
    DisposableEffect(activePlayer) {
        val current = activePlayer
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) {
                playWhenReady = ready
            }
        }
        current?.addListener(listener)
        // Relu une fois l'écoute en place : un lecteur tout juste créé (changement de chaîne de l'enregistrement
        // automatique, flux rouvert) passe en lecture avant que l'écoute n'existe, et l'écran restait sur « en pause »
        // (gros symbole pause sur l'écran des pubs alors que le direct avançait, Fire TV, 29/11/2026).
        playWhenReady = current?.playWhenReady ?: true
        onDispose { current?.removeListener(listener) }
    }
    // Écran maintenu allumé pendant la lecture, et pendant la pause d'un direct (son différé continue). Film mis en
    // pause, ou erreur affichée : l'économiseur d'écran du système peut se lancer (pause oubliée sur une télé).
    // Enregistrement automatique (toute la nuit) : l'écran reste allumé même sur une chaîne en erreur, le temps de passer à la suivante.
    val keepScreenOn = (state.error == null && (playWhenReady || (state.isLive && state.paused))) || state.autoRecordingChannels != null
    // Film ou épisode : commandes NixTV (titre, progression, boutons), affichées au départ puis masquées.
    val film = !bannerMode && !state.isLive
    var filmControls by remember { mutableStateOf(true) }
    var filmTouch by remember { mutableIntStateOf(0) }
    // Saut de quelques secondes avec ← → (commandes masquées), affiché au centre.
    var filmJump by remember { mutableIntStateOf(0) }
    LaunchedEffect(filmJump) {
        if (filmJump != 0) {
            delay(FILM_JUMP_DISPLAY_MILLIS)
            filmJump = 0
        }
    }
    // Replay, « Depuis le début » ou direct en pause / différé : OK maintenu (ou les options) ramène au direct.
    val canGoLive = state.replay != null || (state.isLive && (state.seekable || state.paused || state.liveDelayMs > 0))
    val press = remember { HeldKey() }

    LifecycleStartEffect(viewModel) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }

    // Commandes du film : masquées 5 s après le dernier appui, pendant la lecture.
    LaunchedEffect(film, filmControls, filmTouch, playWhenReady, optionsVisible) {
        if (film && filmControls && playWhenReady && !optionsVisible) {
            delay(BANNER_DURATION_MILLIS)
            filmControls = false
        }
    }
    // Commandes masquées : le lecteur reprend les touches de la télécommande.
    LaunchedEffect(film, filmControls) {
        if (film && !filmControls) runCatching { rootFocus.requestFocus() }
    }

    // Bandeau : 5 s après un changement de chaîne ou un appui sur OK.
    LaunchedEffect(state.channelVersion, bannerTrigger) {
        bannerVisible = true
        delay(BANNER_DURATION_MILLIS)
        bannerVisible = false
    }
    // Le lecteur garde le focus quand le menu est fermé : les touches de la télécommande lui parviennent.
    LaunchedEffect(menu.open, bannerMode) {
        if (!menu.open && bannerMode) runCatching { rootFocus.requestFocus() }
    }

    // Premier « Retour » : menu des chaînes (sans interrompre la lecture) ; second : fermeture du menu.
    BackHandler(enabled = menu.open) { viewModel.closeMenu() }
    BackHandler(enabled = !menu.open && state.isLive && !backLeaves) { viewModel.openMenu() }
    // Écran des pubs affiché : « Retour » dit que ce n'est pas une pub (le son et l'image reviennent).
    BackHandler(enabled = boardShown) { viewModel.dismissAdBreak() }
    // Film : « Retour » masque d'abord les commandes.
    BackHandler(enabled = film && filmControls && !optionsVisible && !menu.open && state.upNext == null) { filmControls = false }
    // Déclaré en dernier : prioritaire, « Retour » ferme d'abord le panneau d'infos.
    BackHandler(enabled = infoVisible && !menu.open) { infoVisible = false }
    // Options de lecture (touche Menu) : fermées en premier.
    BackHandler(enabled = optionsVisible) { optionsVisible = false }
    // Options refermées : le lecteur reprend les touches de la télécommande.
    LaunchedEffect(optionsVisible) {
        if (!optionsVisible && !menu.open && bannerMode) runCatching { rootFocus.requestFocus() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                // Arrêt programmé imminent : OK (ou toute touche de la croix) le retire, on continue à regarder.
                if (sleepLeft != null && event.type == KeyEventType.KeyDown) {
                    sleepStore?.value = null
                    return@onPreviewKeyEvent true
                }
                if (menu.open || optionsVisible || state.resumePrompt != null || state.upNext != null) {
                    press.key = null
                    return@onPreviewKeyEvent false
                }
                // Film, commandes affichées : les touches vont aux boutons et à la barre, et les gardent à l'écran.
                if (film && filmControls) {
                    if (event.type == KeyEventType.KeyDown) filmTouch++
                    return@onPreviewKeyEvent when (event.key) {
                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> (event.type == KeyEventType.KeyDown).also { if (it) mediaKey(viewModel, event.key) }
                        else -> false
                    }
                }
                // Film, commandes masquées : OK, haut ou bas les affichent.
                if (film && event.type == KeyEventType.KeyDown && event.key in FILM_SHOW_KEYS) {
                    filmControls = true
                    filmTouch++
                    return@onPreviewKeyEvent true
                }
                val repeat = event.nativeKeyEvent.repeatCount
                // OK, ← → : l'appui court agit au relâchement, l'appui long tant que la touche est maintenue.
                // Seulement pour un appui commencé ici (pas le relâchement de la touche qui a lancé la chaîne).
                if (event.type == KeyEventType.KeyUp) {
                    if (press.key != event.key) return@onPreviewKeyEvent false
                    val long = press.long
                    val consumed = press.consumed
                    press.key = null
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> when {
                            long -> {
                                viewModel.stopFastSeek()
                                bannerTrigger++
                            }
                            state.seekable -> {
                                viewModel.jump(if (event.key == Key.DirectionRight) +1 else -1)
                                bannerTrigger++
                            }
                            // Film : 10 s en arrière ou en avant, affichés au centre.
                            film -> {
                                val step = if (event.key == Key.DirectionRight) FILM_STEP_SECONDS else -FILM_STEP_SECONDS
                                viewModel.seekBy(step * 1_000L)
                                filmJump += step
                            }
                        }
                        else -> if (!long) {
                            when {
                                state.error != null -> viewModel.retry()
                                bannerVisible || state.paused -> {
                                    viewModel.togglePause()
                                    bannerTrigger++
                                }
                                else -> bannerTrigger++
                            }
                        }
                    }
                    return@onPreviewKeyEvent long || consumed
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val delayed = state.paused || state.liveDelayMs > 0
                // Touche maintenue : répétitions (voir PlayerViewModel.zap).
                val held = event.nativeKeyEvent.repeatCount > 0
                when (event.key) {
                    Key.ChannelUp -> true.also { viewModel.zap(+1, held) }
                    Key.ChannelDown -> true.also { viewModel.zap(-1, held) }
                    Key.DirectionUp -> state.isLive.also { if (it) viewModel.zap(+1, held) }
                    Key.DirectionDown -> state.isLive.also { if (it) viewModel.zap(-1, held) }
                    // OK : bandeau, puis pause / lecture (en erreur : nouvel essai). Maintenu : retour au direct.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> when {
                        !bannerMode -> false
                        repeat == 0 -> true.also { press.start(event.key, consumed = true) }
                        press.key == event.key && repeat >= LONG_PRESS_REPEATS && !press.long && canGoLive -> true.also {
                            press.long = true
                            viewModel.backToLive()
                        }
                        else -> true
                    }
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> true.also {
                        mediaKey(viewModel, event.key)
                        if (bannerMode) bannerTrigger++
                    }
                    // Replay, « Depuis le début », film : ← → reculent / avancent (passer la pub) ; maintenus, retour
                    // ou avance rapide x2. Film : un appui affiche les commandes, comme avant.
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val direction = if (event.key == Key.DirectionRight) 1 else -1
                        when {
                            state.seekable -> true.also {
                                if (repeat == 0) {
                                    press.start(event.key, consumed = true)
                                } else if (press.key == event.key && repeat >= FAST_SEEK_REPEATS) {
                                    if (!press.long) bannerTrigger++
                                    press.long = true
                                    viewModel.fastSeek(direction)
                                }
                            }
                            // Film, commandes masquées : appui court, 10 s ; maintenu, avance ou retour rapide.
                            film -> true.also {
                                if (repeat == 0) {
                                    press.start(event.key, consumed = true)
                                } else if (press.key == event.key && repeat >= FAST_SEEK_REPEATS) {
                                    press.long = true
                                    viewModel.fastSeek(direction)
                                }
                            }
                            // Direct : ← recule de 10 s (maintenu : 10 s de plus régulièrement). Le retour au direct se fait
                            // seulement par OK maintenu (→ ne fait rien : il ramenait au direct par mégarde).
                            direction < 0 && state.isLive -> true.also {
                                if (repeat == 0 || repeat % LIVE_REWIND_REPEATS == 0) {
                                    if (viewModel.rewindLive(LIVE_REWIND_SECONDS)) {
                                        filmJump -= LIVE_REWIND_SECONDS
                                        bannerTrigger++
                                    }
                                }
                            }
                            else -> false
                        }
                    }
                    Key.MediaFastForward -> when {
                        film -> true.also {
                            viewModel.seekBy(FILM_MEDIA_STEP_MILLIS)
                            filmJump += (FILM_MEDIA_STEP_MILLIS / 1_000).toInt()
                        }
                        state.seekable && !state.isLive -> true.also {
                            viewModel.jump(+5)
                            bannerTrigger++
                        }
                        else -> (state.isLive && delayed).also { if (it) viewModel.backToLive() }
                    }
                    Key.Info -> true.also { infoVisible = !infoVisible }
                    Key.Menu -> true.also { optionsVisible = true }
                    Key.MediaRewind -> when {
                        film -> true.also {
                            viewModel.seekBy(-FILM_MEDIA_STEP_MILLIS)
                            filmJump -= (FILM_MEDIA_STEP_MILLIS / 1_000).toInt()
                        }
                        state.seekable && !state.isLive -> true.also {
                            viewModel.jump(-5)
                            bannerTrigger++
                        }
                        // Chaîne regardée juste avant.
                        else -> state.isLive.also { if (it) viewModel.previousChannel() }
                    }
                    Key.LastChannel -> state.isLive.also { if (it) viewModel.previousChannel() }
                    Key.Guide -> true.also { bannerTrigger++ }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable()
            // Toucher l'image : bandeau du direct, ou commandes du film affichées / masquées.
            .pointerInput(state.isLive, film) {
                detectTapGestures(onTap = {
                    if (film) {
                        filmControls = !filmControls
                        filmTouch++
                    } else {
                        bannerTrigger++
                    }
                })
            },
    ) {
        var playerView by remember { mutableStateOf<PlayerView?>(null) }
        // « Baisser le son des pubs » : une image par seconde pour suivre le logo de la chaîne, qui disparaît pendant
        // les pubs et revient avec le programme ; et des images rapprochées pendant un silence, pour voir s'il sépare
        // deux pubs (l'image change de plan) ou si c'est une pause du programme. Chaînes en direct et leurs replays,
        // lecteur de l'appli seulement.
        val watchPicture = state.lowerAdVolume && (state.isLive || state.replay != null) && vlc == null
        LaunchedEffect(watchPicture, playerView) {
            val view = playerView ?: return@LaunchedEffect
            if (!watchPicture) return@LaunchedEffect
            val sampler = VideoFrameSampler()
            try {
                var sampledAt = 0L
                while (true) {
                    delay(AD_FRAME_MILLIS)
                    val now = SystemClock.elapsedRealtime()
                    if (!viewModel.adFramesWanted && now - sampledAt < AD_IDLE_FRAME_MILLIS) continue
                    sampledAt = now
                    val surface = VideoViews.frameSurface(view) ?: continue
                    sampler.sample(surface)?.let { frame -> withContext(Dispatchers.Default) { viewModel.onVideoFrame(frame) } }
                }
            } finally {
                sampler.release()
            }
        }
        // Image du direct : en plein écran, ou réduite à la place de la pub sur l'écran des pubs (la même vue, seulement plus
        // petite : jamais une autre surface donnée au décodeur).
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val boardWindow = AdBoardLayout.window(maxWidth, maxHeight)
            AndroidView(
                factory = { viewContext ->
                    VideoViews.create(viewContext).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        // Commandes dessinées par NixTV (direct, replay, films) : jamais celles de Media3.
                        useController = false
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        playerView = this
                    }
                },
                update = { view ->
                    // Pause, différé, saut dans un replay : la dernière image reste affichée pendant le changement de flux.
                    view.setKeepContentOnPlayerReset(state.paused || state.liveDelayMs > 0 || state.seekable)
                    view.keepScreenOn = keepScreenOn
                    // Direct rendu à l'accueil (retour) : son image reste ici jusqu'à ce que l'aperçu la prenne.
                    VideoViews.bind(view, player)
                    view.resizeMode = when (aspect) {
                        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                },
                onRelease = { view -> VideoViews.release(view) },
                modifier = if (boardShown) {
                    Modifier
                        .offset(x = boardWindow.left, y = boardWindow.top)
                        .size(boardWindow.right - boardWindow.left, boardWindow.bottom - boardWindow.top)
                } else {
                    Modifier.fillMaxSize()
                },
            )
        }

        // Moteur VLC : son image, par-dessus (le lecteur de l'appli est arrêté).
        vlc?.let { playback ->
            AndroidView(
                factory = { viewContext ->
                    VLCVideoLayout(viewContext).apply {
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { layout ->
                    layout.keepScreenOn = keepScreenOn
                    playback.attach(layout)
                    playback.setScale(fill = aspect == AspectMode.FILL, zoom = aspect == AspectMode.ZOOM)
                },
                onRelease = { layout -> playback.detach(layout) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Radio ou Web radio (son sans image) : animation à la place de l'écran noir (réglage « Animation des radios »).
        if (state.audioOnly && !film && radioVisual != RadioVisual.OFF && state.error == null) {
            val streamTrack = remember(state.radioTitle) { state.radioTitle?.let(tv.nextv.core.audio.NowPlaying::fromStreamTitle) }
            RadioVisualizer(
                visual = radioVisual,
                analyzer = viewModel.spectrum,
                name = state.channelName,
                logoUrl = state.logoUrl,
                genre = remember(state.channelName) { tv.nextv.core.catalog.InternetRadios.byName(state.channelName)?.genre },
                // Titre du flux (« Artiste - Titre ») séparé ; sinon titre et artiste donnés à part par le service de la radio.
                title = streamTrack?.title ?: state.radioTitle ?: state.nowPlayingSong,
                artist = if (state.radioTitle != null) streamTrack?.artist else state.nowPlayingArtist,
                cover = state.nowPlayingCover.takeIf { state.radioTitle == null },
                lowPower = lowPower,
            )
            // Émission filmée en direct (Skyrock, Planète Rap) : sa vidéo par-dessus l'animation, avec son propre son
            // (celui de la radio est coupé le temps de la vidéo : les deux ne sont pas calés). Vidéo qui ne démarre pas ou
            // direct terminé : l'animation et le son de la radio reviennent.
            state.radioVideo?.let { video ->
                var endedVideo by remember { mutableStateOf<String?>(null) }
                if (video != endedVideo) {
                    tv.nextv.app.ui.home.TrailerBackdrop(
                        key = video,
                        language = "fr",
                        modifier = Modifier.fillMaxSize(),
                        delayMillis = 0,
                        // Qualité d'un écran 1080p (720p sur une petite Fire TV).
                        renderScale = if (lowPower) 1.34f else 2f,
                        // Moteur VLC : son de la radio gardé, vidéo muette.
                        muted = state.engineVlc,
                        onShown = { shown -> viewModel.radioVideoShown(shown && !state.engineVlc) },
                        onFinished = { endedVideo = video },
                        onFailed = { endedVideo = video },
                        onQuality = viewModel::radioVideoQuality,
                    )
                    DisposableEffect(video) { onDispose { viewModel.radioVideoShown(false) } }
                }
            }
        }

        // Écran pendant les pubs, autour de l'image réduite (gardé le temps de son fondu de sortie).
        var lastBoard by remember { mutableStateOf<AdBoard?>(null) }
        state.adBoard?.let { lastBoard = it }
        AnimatedVisibility(visible = boardShown, enter = fadeIn(), exit = fadeOut()) {
            lastBoard?.let { board ->
                // Bandeau affiché (OK) : l'écran s'efface en dessous, pour qu'il se lise bien.
                AdBoardScreen(
                    board, state.channelName, state.logoUrl, viewModel.adMusicSpectrum, lowPower,
                    dimmed = bannerVisible,
                    buffering = state.buffering && state.error == null,
                )
            }
        }

        // Film ou épisode : commandes NixTV.
        if (film) {
            FilmControls(
                player = activePlayer,
                state = state,
                visible = filmControls && !menu.open && !optionsVisible && state.resumePrompt == null && state.upNext == null && state.error == null,
                onInteraction = { filmTouch++ },
                onSeekBy = viewModel::seekBy,
                onSeekTo = viewModel::seekTo,
                onPlayPause = viewModel::togglePause,
                onNextEpisode = state.vod?.next?.let { { viewModel.playNextEpisode() } },
                onOptions = { optionsVisible = true },
                onBack = leave,
            )
        }

        PlayerOverlay(
            state = state,
            now = now,
            // Film : le bandeau du direct n'apparaît pas (ses commandes le remplacent), sauf en cas d'erreur.
            visible = (bannerVisible || state.error != null || state.paused || (state.fastSeek != 0 && bannerMode)) &&
                !menu.open && state.resumePrompt == null && (bannerMode || state.error != null),
            showTouchControls = !window.isTv,
            onBack = leave,
            onZap = viewModel::zap,
            onRetry = viewModel::retry,
            onOpenMenu = viewModel::openMenu,
            onInfo = { infoVisible = !infoVisible },
            onBackToLive = if (canGoLive) viewModel::backToLive else null,
            centerSpinner = !boardShown,
        )

        // Saut en cours (« +30 s »), avance / retour rapide ou pause : en grand au centre de l'écran (film avec ses
        // commandes affichées : leur bouton de lecture suffit).
        val filmControlsShown = film && filmControls
        CenterIndicator(
            jumpSeconds = state.pendingJumpSeconds + filmJump,
            fastSeek = state.fastSeek,
            // Vidéo du direct de la radio affichée : la radio en sourdine dessous peut être mise en pause par Android
            // (la page YouTube prend le son) ; ce n'est pas une pause à montrer.
            paused = (state.paused || !playWhenReady) && state.error == null && state.resumePrompt == null && !filmControlsShown &&
                state.upNext == null && !state.radioVideoOnScreen,
            visible = !menu.open,
            modifier = Modifier.align(Alignment.Center),
        )

        // Épisode suivant : proposé 40 s avant la fin (il démarre à la fin), ou à la fin avec un décompte.
        state.upNext?.let { next ->
            UpNextCard(
                next,
                onPlay = viewModel::playNextEpisode,
                onDismiss = viewModel::dismissUpNext,
                modifier = Modifier.align(Alignment.BottomEnd).padding(36.dp),
                remainingSeconds = state.upNextSeconds,
            )
        }

        sleepLeft?.let { left ->
            Surface(
                color = Color.Black.copy(alpha = 0.85f),
                contentColor = Color.White,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 32.dp),
            ) {
                Text(
                    stringResource(R.string.player_sleep_warning, ((left + 999) / 1_000).toInt()),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                )
            }
        }

        PlaybackInfoPanel(
            state = state,
            visible = infoVisible && !menu.open && !optionsVisible,
            modifier = Modifier.align(Alignment.TopEnd),
        )

        PlayerOptionsPanel(
            sleepMinutes = sleepAt?.let { ((it - System.currentTimeMillis() + 59_999) / 60_000).toInt().coerceAtLeast(1) },
            onSleep = sleepStore?.let { store -> { minutes: Int? -> store.value = minutes?.let { System.currentTimeMillis() + it * 60_000L } } },
            visible = optionsVisible && !menu.open,
            tracks = state.tracks,
            aspect = aspect,
            isLive = state.isLive,
            infoVisible = infoVisible,
            onAudio = viewModel::selectAudio,
            onSubtitles = viewModel::selectSubtitles,
            onAspect = viewModel::setAspectMode,
            radioVisual = radioVisual.takeIf { state.audioOnly && !film },
            onRadioVisual = viewModel::setRadioVisual,
            onPreviousChannel = {
                optionsVisible = false
                viewModel.previousChannel()
            },
            onToggleInfo = {
                infoVisible = !infoVisible
                optionsVisible = false
            },
            onDismiss = { optionsVisible = false },
            modifier = Modifier.align(Alignment.TopEnd),
            onVlc = {
                optionsVisible = false
                if (vlc == null) viewModel.useVlc() else viewModel.useAppPlayer()
            },
            vlcActive = vlc != null,
            lowerAdVolume = state.lowerAdVolume,
            onLowerAdVolume = viewModel::setLowerAdVolume,
            adRecordingMinutes = state.adRecordingMinutes,
            onNotAnAd = viewModel::dismissAdBreak.takeIf { state.adMuted },
            autoRecordingChannels = state.autoRecordingChannels,
            onAutoRecording = viewModel::toggleAutoRecording.takeIf { state.lowerAdVolume && state.isLive && vlc == null },
            onAdRecording = viewModel::toggleAdRecording.takeIf { state.lowerAdVolume && state.isLive && vlc == null },
            qualityTarget = qualityTarget,
            playingQuality = state.quality,
            onQuality = viewModel::chooseQuality,
            qualityVersions = state.qualityVersions,
            lockedQuality = state.lockedQuality,
            soundVersions = state.soundVersions,
            soundVersion = state.soundVersion,
            onSoundVersion = {
                optionsVisible = false
                viewModel.setSoundVersion(it)
            },
            onBackToLive = if (canGoLive) {
                {
                    optionsVisible = false
                    viewModel.backToLive()
                }
            } else {
                null
            },
        )

        // Pub détectée : son baissé, signalé discrètement en haut à gauche.
        AnimatedVisibility(
            visible = state.adMuted && !menu.open && !boardShown,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).padding(24.dp),
        ) {
            StatusPill(
                // Radio (ou votre musique) et son morceau en cours, quand il est connu.
                state.adMusic?.let { name -> stringResource(R.string.player_ad_music_playing, listOfNotNull(name, state.adMusicTrack?.label).joinToString("  ·  ")) }
                    ?: stringResource(R.string.player_ad_muted),
                NexTvColors.Warning,
            )
        }

        // Image sans son : dit clairement pourquoi, en haut à droite, quelques secondes puis avec le bandeau.
        val audioProblem = state.audioProblem
        var audioNoticeShown by remember(audioProblem, state.channelVersion) { mutableStateOf(audioProblem != null) }
        LaunchedEffect(audioProblem, state.channelVersion) {
            if (audioProblem != null) {
                delay(AUDIO_NOTICE_MILLIS)
                audioNoticeShown = false
            }
        }
        AnimatedVisibility(
            visible = audioProblem != null && (audioNoticeShown || bannerVisible) && !menu.open,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(24.dp),
        ) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(
                    when {
                        audioProblem != AudioProblem.UNSUPPORTED -> stringResource(R.string.player_no_audio)
                        state.unsupportedAudio != null -> stringResource(R.string.player_audio_unsupported_codec, state.unsupportedAudio.orEmpty())
                        else -> stringResource(R.string.player_audio_unsupported)
                    },
                    NexTvColors.Warning,
                )
            }
        }

        // Moteur VLC : dit quelques secondes que c'est lui qui lit (le son, illisible autrement, revient).
        var vlcNoticeShown by remember(state.engineVlc, state.channelVersion) { mutableStateOf(state.engineVlc) }
        LaunchedEffect(state.engineVlc, state.channelVersion) {
            if (state.engineVlc) {
                delay(AUDIO_NOTICE_MILLIS)
                vlcNoticeShown = false
            }
        }
        AnimatedVisibility(
            visible = state.engineVlc && state.audioProblem == null && (vlcNoticeShown || bannerVisible) && !menu.open,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(24.dp),
        ) {
            StatusPill(stringResource(R.string.player_vlc_engine), NexTvColors.Primary)
        }

        state.resumePrompt?.let { prompt ->
            ResumePromptCard(prompt, onAnswer = viewModel::answerResume, modifier = Modifier.align(Alignment.Center))
        }

        ChannelMenu(
            menu = menu,
            groups = menuGroups,
            channels = menuChannels,
            favorites = menuFavorites,
            now = now,
            onCategory = viewModel::selectMenuCategory,
            matches = menuMatches,
            matchRows = menuMatchRows,
            onPlay = viewModel::playFromMenu,
            onProgramme = viewModel::showProgramme,
            programme = menuProgramme,
            onFocusChannel = viewModel::focusMenuChannel,
        )

        programmeSheet?.let { sheet ->
            ProgrammeSheet(
                channel = sheet.channel,
                programme = sheet.programme,
                now = now,
                onWatch = {
                    viewModel.hideProgramme()
                    viewModel.playFromMenu(sheet.channel.id)
                },
                onDismiss = viewModel::hideProgramme,
            )
        }
    }
}

/**
 * Options de lecture (touche Menu) : piste audio, sous-titres, format de l'image, qualité visée
 * (chaînes en direct), chaîne précédente et infos de lecture.
 */
@Composable
fun PlayerOptionsPanel(
    visible: Boolean,
    tracks: PlayerTracks,
    aspect: AspectMode,
    isLive: Boolean,
    infoVisible: Boolean,
    onAudio: (TrackChoice) -> Unit,
    onSubtitles: (TrackChoice?) -> Unit,
    onAspect: (AspectMode) -> Unit,
    onPreviousChannel: () -> Unit,
    onToggleInfo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    lowerAdVolume: Boolean = false,
    onLowerAdVolume: (Boolean) -> Unit = {},
    /** Enregistrement pour l'analyse des pubs en cours : minutes enregistrées ; `null` sans enregistrement. */
    adRecordingMinutes: Int? = null,
    /** Page de pubs détectée en ce moment : « Ce n'est pas une pub » remet le son ; `null` : pas de page de pubs. */
    onNotAnAd: (() -> Unit)? = null,
    /** Enregistrement automatique en cours : chaînes parcourues ; `null` sinon. */
    autoRecordingChannels: Int? = null,
    /** Commence ou arrête l'enregistrement automatique (essais) ; `null` : pas proposé. */
    onAutoRecording: (() -> Unit)? = null,
    /** Commence ou arrête l'enregistrement pour l'analyse des pubs ; `null` : pas proposé. */
    onAdRecording: (() -> Unit)? = null,
    onBackToLive: (() -> Unit)? = null,
    /**
     * « Lire avec le moteur VLC » (son ou image que le lecteur de l'appli lit mal), ou, [vlcActive], « Lire avec
     * le lecteur de l'appli » pour revenir au lecteur de base.
     */
    onVlc: (() -> Unit)? = null,
    vlcActive: Boolean = false,
    qualityTarget: QualityTarget = QualityTarget.BEST,
    playingQuality: String? = null,
    /** Qualité choisie : qualité visée (toutes les chaînes), ou version de la chaîne (non nulle) à garder. */
    onQuality: ((QualityTarget, String?) -> Unit)? = null,
    /** Qualités de la chaîne (noms de StreamQuality, "" : sans mention), vide : une seule version. */
    qualityVersions: List<String> = emptyList(),
    /** Qualité choisie à la main pour la chaîne, `null` : automatique. */
    lockedQuality: String? = null,
    /** Versions du son de la chaîne (chaînes rassemblées : normal, Dolby Digital, double audio), vide : une seule. */
    soundVersions: List<Int> = emptyList(),
    soundVersion: Int = 0,
    onSoundVersion: ((Int) -> Unit)? = null,
    /** Radio ou Web radio (son sans image) : animation affichée, choisie ici ; `null` : pas une radio. */
    radioVisual: RadioVisual? = null,
    onRadioVisual: (RadioVisual) -> Unit = {},
    /** Arrêt programmé : minutes restantes, `null` sans arrêt. */
    sleepMinutes: Int? = null,
    /** Choix de l'arrêt programmé (minutes, `null` : désactivé) ; `null` : pas proposé. */
    onSleep: ((Int?) -> Unit)? = null,
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(50)
            runCatching { firstFocus.requestFocus() }
        }
        Surface(
            color = Color.Black.copy(alpha = 0.85f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .statusBarsPadding()
                .padding(24.dp)
                .width(420.dp)
                .onPreviewKeyEvent { event ->
                    // Menu referme les options, comme Retour.
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) true.also { onDismiss() } else false
                },
        ) {
            Column(
                Modifier.padding(vertical = 16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(stringResource(R.string.player_options), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))

                // Replay, « Depuis le début », différé : le retour au direct en premier.
                onBackToLive?.let { backToLive ->
                    OptionRow(
                        stringResource(R.string.player_back_to_live),
                        selected = false,
                        modifier = Modifier.focusRequester(firstFocus),
                        leading = { LiveDot() },
                        onClick = backToLive,
                    )
                }
                // Première ligne qui prend le focus : la première des sections qui proposent un choix.
                val showSounds = isLive && onSoundVersion != null && soundVersions.size > 1
                // Radio : l'animation d'abord (le reste sert peu sans image).
                val visualFirst = onBackToLive == null && radioVisual != null
                if (radioVisual != null) {
                    OptionsSection(stringResource(R.string.settings_radio_visual))
                    RadioVisual.entries.forEach { visual ->
                        OptionRow(
                            stringResource(visual.labelRes()),
                            selected = visual == radioVisual,
                            modifier = if (visual == radioVisual && visualFirst) Modifier.focusRequester(firstFocus) else Modifier,
                        ) { onRadioVisual(visual) }
                    }
                }
                val audioFirst = onBackToLive == null && !visualFirst && tracks.audio.size > 1
                val soundFirst = onBackToLive == null && !visualFirst && !audioFirst && showSounds
                val subtitlesFirst = onBackToLive == null && !visualFirst && !audioFirst && !soundFirst && tracks.subtitles.isNotEmpty()
                val aspectFirst = onBackToLive == null && !visualFirst && !audioFirst && !soundFirst && !subtitlesFirst

                OptionsSection(stringResource(R.string.player_audio))
                if (tracks.audio.size <= 1) {
                    OptionsNote(tracks.audio.firstOrNull()?.label ?: stringResource(R.string.player_single_track))
                } else {
                    tracks.audio.forEachIndexed { index, track ->
                        OptionRow(
                            track.label,
                            selected = track.selected,
                            modifier = if (index == 0 && audioFirst) Modifier.focusRequester(firstFocus) else Modifier,
                        ) { onAudio(track) }
                    }
                }

                // Chaînes rassemblées : la même chaîne en son normal, Dolby Digital ou double audio, retenu pour elle.
                if (showSounds && onSoundVersion != null) {
                    OptionsSection(stringResource(R.string.player_sound_version))
                    soundVersions.forEachIndexed { index, sound ->
                        OptionRow(
                            soundVersionLabel(sound),
                            selected = sound == soundVersion,
                            modifier = if (index == 0 && soundFirst) Modifier.focusRequester(firstFocus) else Modifier,
                        ) { onSoundVersion(sound) }
                    }
                }

                OptionsSection(stringResource(R.string.player_subtitles))
                if (tracks.subtitles.isEmpty()) {
                    OptionsNote(stringResource(R.string.player_no_subtitles))
                } else {
                    OptionRow(
                        stringResource(R.string.player_subtitles_off),
                        selected = tracks.subtitlesOff,
                        modifier = if (subtitlesFirst) Modifier.focusRequester(firstFocus) else Modifier,
                    ) { onSubtitles(null) }
                    tracks.subtitles.forEach { track -> OptionRow(track.label, selected = track.selected) { onSubtitles(track) } }
                }

                OptionsSection(stringResource(R.string.player_aspect))
                AspectMode.entries.forEachIndexed { index, mode ->
                    val label = when (mode) {
                        AspectMode.FIT -> R.string.player_aspect_fit
                        AspectMode.FILL -> R.string.player_aspect_fill
                        AspectMode.ZOOM -> R.string.player_aspect_zoom
                    }
                    val first = index == 0 && aspectFirst
                    OptionRow(
                        stringResource(label),
                        selected = mode == aspect,
                        modifier = if (first) Modifier.focusRequester(firstFocus) else Modifier,
                    ) { onAspect(mode) }
                }

                // Qualité : une seule ligne, chaque appui passe au mode suivant (meilleure, HD maximum, économie, puis
                // les versions de la chaîne) ; appliquée 2 s après le dernier appui.
                if (isLive && onQuality != null) {
                    OptionsSection(
                        playingQuality?.let { stringResource(R.string.player_quality_playing, it) }
                            ?: stringResource(R.string.player_quality),
                    )
                    QualityCycleRow(qualityTarget, lockedQuality, qualityVersions.takeIf { it.size > 1 }.orEmpty(), onQuality)
                }

                OptionsSection(stringResource(R.string.player_more))
                if (isLive) OptionRow(stringResource(R.string.player_last_channel), selected = false, onClick = onPreviousChannel)
                if (isLive) OptionRow(stringResource(R.string.player_lower_ads), selected = lowerAdVolume) { onLowerAdVolume(!lowerAdVolume) }
                // Détection trompée (son baissé ou musique sur le programme) : le son revient tout de suite.
                onNotAnAd?.let { OptionRow(stringResource(R.string.player_not_an_ad), selected = false, onClick = it) }
                // Enregistrement pour l'analyse des pubs (son, petites images, décisions), récupéré depuis Réglages.
                onAdRecording?.let { toggle ->
                    OptionRow(
                        if (adRecordingMinutes != null) {
                            stringResource(
                                R.string.player_ad_recording_stop,
                                if (adRecordingMinutes < 60) {
                                    stringResource(R.string.player_ad_recording_minutes, adRecordingMinutes)
                                } else {
                                    stringResource(R.string.player_ad_recording_hours, adRecordingMinutes / 60, adRecordingMinutes % 60)
                                },
                            )
                        } else {
                            stringResource(R.string.player_ad_recording_start)
                        },
                        selected = adRecordingMinutes != null,
                        onClick = toggle,
                    )
                }
                // Essais : enregistrement qui change de chaîne tout seul (toute la nuit), dans la liste d'où la chaîne a été ouverte.
                onAutoRecording?.let { toggle ->
                    OptionRow(
                        if (autoRecordingChannels != null) {
                            stringResource(R.string.player_auto_recording_stop, autoRecordingChannels)
                        } else {
                            stringResource(R.string.player_auto_recording_start)
                        },
                        selected = autoRecordingChannels != null,
                        onClick = toggle,
                    )
                }
                // Arrêt programmé : chaque appui passe à la durée suivante (30 min, 1 h, 1 h 30, 2 h, puis désactivé).
                onSleep?.let { choose ->
                    OptionRow(
                        if (sleepMinutes == null) {
                            stringResource(R.string.player_sleep_off)
                        } else {
                            stringResource(R.string.player_sleep_in, formatDuration(sleepMinutes * 60_000L))
                        },
                        selected = sleepMinutes != null,
                    ) {
                        val next = SLEEP_CHOICES.firstOrNull { it > (sleepMinutes ?: 0) + 1 }
                        choose(next)
                    }
                }
                OptionRow(stringResource(R.string.player_info_title), selected = infoVisible, onClick = onToggleInfo)
                onVlc?.let {
                    OptionRow(stringResource(if (vlcActive) R.string.player_use_app_player else R.string.player_use_vlc), selected = false, onClick = it)
                }
            }
        }
    }
}

/** Nom d'une qualité de la chaîne dans les options (« FHD », « 4K » ; version sans mention : « qualité standard »). */
@Composable
private fun qualityVersionLabel(key: String): String =
    StreamQuality.entries.firstOrNull { it.name == key }?.label ?: stringResource(R.string.player_quality_unknown)

/** Nom d'une version du son (son annoncé par le nom de la chaîne, voir QualityParser). */
@Composable
private fun soundVersionLabel(sound: Int): String = stringResource(
    when (sound) {
        QualityParser.AUDIO_MULTI -> R.string.player_sound_multi
        QualityParser.AUDIO_DOLBY -> R.string.player_sound_dolby
        else -> R.string.player_sound_normal
    },
)

@Composable
private fun OptionsSection(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = NexTvColors.Primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp),
    )
}

/**
 * Ligne de la qualité : OK passe au mode suivant, appliqué [QUALITY_APPLY_DELAY_MILLIS] après le dernier appui
 * (on peut faire défiler sans relancer la chaîne à chaque fois), ou à la fermeture des options.
 */
@Composable
private fun QualityCycleRow(
    target: QualityTarget,
    locked: String?,
    versions: List<String>,
    onQuality: (QualityTarget, String?) -> Unit,
) {
    // Modes : qualités visées, puis versions de la chaîne (null : pas de version).
    val modes: List<Pair<QualityTarget, String?>> = QualityTarget.entries.map { it to null } + versions.map { target to it }
    val applied = modes.indexOfFirst { (t, key) -> if (locked != null) key == locked else key == null && t == target }.coerceAtLeast(0)
    var pending by remember { mutableStateOf<Int?>(null) }
    val apply by rememberUpdatedState { index: Int -> modes.getOrNull(index)?.let { (t, key) -> onQuality(t, key) } }
    LaunchedEffect(pending) {
        val index = pending ?: return@LaunchedEffect
        delay(QUALITY_APPLY_DELAY_MILLIS)
        pending = null
        if (index != applied) apply(index)
    }
    DisposableEffect(Unit) {
        onDispose { pending?.takeIf { it != applied }?.let { apply(it) } }
    }
    val shown = pending ?: applied
    val (t, key) = modes[shown]
    OptionRow(
        if (key != null) qualityVersionLabel(key) else qualityTargetLabel(t),
        selected = pending == null,
    ) { pending = (shown + 1) % modes.size }
}

@Composable
private fun OptionsNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        focusedColor = Color.White.copy(alpha = 0.16f),
        contentColor = Color.White,
        focusScale = 1f,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            leading?.invoke()
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = NexTvColors.Primary, modifier = Modifier.size(20.dp))
        }
    }
}

/** Bandeau d'information, indicateur de chargement et carte d'erreur, sans dépendance au lecteur. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerOverlay(
    state: PlayerUiState,
    now: Long,
    visible: Boolean,
    showTouchControls: Boolean,
    onBack: () -> Unit,
    onZap: (Int) -> Unit,
    onRetry: () -> Unit,
    onOpenMenu: () -> Unit = {},
    onInfo: () -> Unit = {},
    onBackToLive: (() -> Unit)? = null,
    /** Rond de chargement au centre de l'écran (pendant l'écran des pubs, il est dans la fenêtre de la pub). */
    centerSpinner: Boolean = true,
) {
    val window = rememberWindowInfo()
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomStart)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    // Fond assez sombre dès la première ligne du texte : sur une image claire (TF1 Séries Films, vu
                    // sur la Fire TV le 28/11/2026), le nom de la chaîne en blanc devenait illisible.
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.22f to Color.Black.copy(alpha = 0.55f),
                            0.55f to Color.Black.copy(alpha = 0.8f),
                            1f to Color.Black.copy(alpha = 0.92f),
                        ),
                    )
                    .padding(start = window.horizontalPadding, end = window.horizontalPadding, top = 72.dp, bottom = if (window.isTv) 36.dp else 24.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
                    ChannelLogo(
                        state.logoUrl,
                        state.channelName.ifEmpty { "?" },
                        Modifier.size(width = if (window.isWide) 128.dp else 88.dp, height = if (window.isWide) 84.dp else 58.dp),
                        monogramSize = 24.dp,
                    )
                    ChannelInfo(state, now, Modifier.weight(1f))
                    // Heure actuelle.
                    Text(
                        timeOf(now),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Top),
                    )
                    if (showTouchControls && state.isLive) {
                        Column {
                            IconAction(Icons.Filled.KeyboardArrowUp, stringResource(R.string.player_next_channel), { onZap(+1) }, tint = Color.White)
                            IconAction(Icons.AutoMirrored.Filled.List, stringResource(R.string.player_channel_list), onOpenMenu, tint = Color.White)
                            IconAction(Icons.Filled.KeyboardArrowDown, stringResource(R.string.player_previous_channel), { onZap(-1) }, tint = Color.White)
                        }
                    }
                }
            }
        }

        if (showTouchControls && visible) {
            Row(
                Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), onBack, tint = Color.White)
                onBackToLive?.let { PillButton(stringResource(R.string.player_back_to_live), it, style = PillStyle.Primary) }
            }
            Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) {
                IconAction(Icons.Filled.Info, stringResource(R.string.player_info_title), onInfo, tint = Color.White)
            }
        }

        if (state.buffering && state.error == null && centerSpinner) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = NexTvColors.Primary, strokeWidth = 4.dp)
        }

        state.error?.let { message ->
            Surface(
                modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 560.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            ) {
                Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = NexTvColors.Warning)
                        Text(stringResource(R.string.player_error_title), style = MaterialTheme.typography.titleLarge)
                    }
                    Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (window.isTv) {
                        // Télécommande : les touches du lecteur agissent (OK, ↑, Retour) ; des boutons qu'on ne peut pas
                        // sélectionner laissaient croire que « Chaîne suivante » ne marchait pas (vu sur la box le 23/11/2026).
                        Text(
                            stringResource(if (state.isLive) R.string.player_error_keys_live else R.string.player_error_keys),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton(stringResource(R.string.action_retry), onRetry, icon = Icons.Filled.Refresh, style = PillStyle.Primary)
                            if (state.isLive) PillButton(stringResource(R.string.player_next_channel), { onZap(+1) }, icon = Icons.Filled.KeyboardArrowUp)
                            PillButton(stringResource(R.string.action_back), onBack, style = PillStyle.Ghost)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelInfo(state: PlayerUiState, now: Long, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Nom puis pastilles ; sur un écran étroit, les pastilles passent à la ligne.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.align(Alignment.CenterVertically),
            ) {
                state.channelNumber?.let { Badge(it, color = Color.White) }
                Text(
                    state.channelName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.isLive) {
                val delay = liveDelay(state, now)
                if (state.paused) StatusPill(stringResource(R.string.player_paused), NexTvColors.Warning, Modifier.align(Alignment.CenterVertically))
                if (delay >= 1_000) {
                    StatusPill(stringResource(R.string.player_delay, formatClock(delay)), NexTvColors.Warning, Modifier.align(Alignment.CenterVertically))
                }
            }
            if (state.replay != null) StatusPill(stringResource(R.string.player_replay), NexTvColors.Primary, Modifier.align(Alignment.CenterVertically))
            state.quality?.let { Badge(it, Modifier.align(Alignment.CenterVertically), color = NexTvColors.Primary) }
            state.shownMbps?.let { SpeedLabel(it, Modifier.align(Alignment.CenterVertically)) }
        }
        state.replay?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        state.now?.let { programme ->
            // En différé (pause, « Depuis le début ») et en replay : la progression de ce qui est à l'écran.
            val watched = state.watchedAt ?: if (state.isLive) now - liveDelay(state, now) else now
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (programme.rebroadcast) StatusPill(stringResource(R.string.player_rebroadcast), NexTvColors.Warning)
                Text(programme.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            state.match?.let { MatchScore(it, now) }
            state.matchPosition?.let { MatchChannelsHint(it) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.widthIn(max = 640.dp)) {
                Text(timeOf(programme.startMillis), style = MaterialTheme.typography.labelLarge, color = Color.White)
                LiveProgress(programme.startMillis, programme.stopMillis, watched, Modifier.weight(1f))
                Text(timeOf(programme.stopMillis), style = MaterialTheme.typography.labelLarge, color = Color.White)
                Text(
                    stringResource(R.string.player_remaining, formatDuration((programme.stopMillis - watched).coerceAtLeast(0))),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
        // Chaîne « événement » (DAZN LALIGA… LIVE MATCH) : pas de programme dans le guide, le match seul.
        if (state.now == null) {
            state.match?.let { MatchScore(it, now) }
            state.matchPosition?.let { MatchChannelsHint(it) }
        }
        state.next?.let { programme ->
            Text(
                stringResource(R.string.player_next, timeOf(programme.startMillis), programme.title),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // En pause ou en différé : comment rattraper le direct. Sous le programme et non à côté du nom : dans la
        // ligne des pastilles, il repoussait le débit et la qualité sur une deuxième ligne.
        if (state.isLive && (state.paused || liveDelay(state, now) >= 1_000)) {
            Text(
                stringResource(R.string.player_hold_ok_for_live),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.8f),
            )
        }
        state.qualityNotice?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = NexTvColors.Warning)
        }
        state.notices.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = NexTvColors.Warning)
        }
    }
}

/** Match en cours sur la chaîne : écussons, équipes et score (football-data.org). */
@Composable
private fun MatchScore(match: PlayerMatch, now: Long) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        match.homeCrest?.let { ChannelLogo(it, match.home, Modifier.size(32.dp), monogramSize = 11.dp) }
        Text(match.home, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
        Text(
            match.score ?: "–",
            style = MaterialTheme.typography.titleLarge,
            color = if (match.live) NexTvColors.Live else Color.White,
        )
        Text(match.away, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
        match.awayCrest?.let { ChannelLogo(it, match.away, Modifier.size(32.dp), monogramSize = 11.dp) }
        // Minute de jeu ou mi-temps.
        val minute = if (match.halfTime) stringResource(R.string.football_half_time) else match.clock
        minute?.let { StatusPill(it, NexTvColors.Live) }
        // Mi-temps : temps estimé avant la reprise (minute entamée comptée), rien une fois l'heure passée.
        match.resumeAtMillis?.takeIf { match.halfTime && it > now }?.let { resumeAt ->
            val minutes = (resumeAt - now + 59_999) / 60_000
            Text(
                stringResource(R.string.player_half_time_resume, formatDuration(minutes * 60_000)),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
            )
        }
    }
}

/** Match sur plusieurs chaînes : « Chaîne 2 sur 4 du match · ▲ ▼ autres chaînes · Retour : autres matchs ». */
@Composable
private fun MatchChannelsHint(position: MatchPosition) {
    Text(
        stringResource(R.string.player_match_channels, position.index, position.count),
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.8f),
        maxLines = 1,
    )
}

/** Débit mesuré, en Mbit/s. */
@Composable
private fun SpeedLabel(mbps: Double, modifier: Modifier = Modifier) {
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 1 } }
    Row(
        modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(NexTvIcons.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.player_speed, format.format(mbps)), style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

/**
 * Menu latéral des chaînes : gauche/droite change de catégorie, haut/bas parcourt les chaînes,
 * OK lance la chaîne. Le focus reste dans la liste (en-tête et catégories : toucher seulement).
 * La lecture continue derrière.
 */
@Composable
fun ChannelMenu(
    menu: ChannelMenuState,
    groups: List<GroupRow>,
    channels: LazyPagingItems<MenuChannel>,
    favorites: List<ChannelListRow>,
    now: Long,
    onCategory: (Category) -> Unit,
    onPlay: (Long) -> Unit,
    /** Appui long sur OK : fiche du programme de la chaîne. */
    onProgramme: (ChannelListRow) -> Unit = {},
    /** Programme de la chaîne sélectionnée, montré en grand à côté de la liste (écran large). */
    programme: MenuProgramme? = null,
    onFocusChannel: (ChannelListRow) -> Unit = {},
    /** Matchs en direct : une catégorie chacun, en tête (◀ ▶ de l'un à l'autre), avec les chaînes du match affiché. */
    matches: List<MenuMatch> = emptyList(),
    matchRows: MatchRows? = null,
) {
    val window = rememberWindowInfo()
    val listState = rememberLazyListState()
    val currentFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val chipsState = rememberLazyListState()
    val favoritesMode = menu.category == Category.Favorites
    val matchMode = menu.category is Category.Match
    // Liste fixe (pas de pages) : favoris, ou chaînes d'un match.
    val fixedMode = favoritesMode || matchMode
    val fixedRows = when {
        favoritesMode -> favorites
        matchMode -> matchRows?.takeIf { it.category == menu.category }?.rows.orEmpty()
        else -> emptyList()
    }
    val categories = remember(groups, matches) {
        matches.map { it.category } + listOf(Category.Favorites, Category.All) + groups.map { Category.Group(it.title.orEmpty()) }
    }
    var categoryChanges by remember { mutableIntStateOf(0) }
    var focusPlaced by remember { mutableStateOf(false) }
    var panelFocused by remember { mutableStateOf(false) }

    /** Vrai quand la liste affichée est celle de la catégorie choisie (et pas encore la précédente). */
    fun listReady(category: Category): Boolean = when (category) {
        Category.Favorites -> true
        is Category.Match -> matchRows?.category == category
        else -> channels.itemCount > 0 && channels.peek(0)?.category == category
    }

    // À l'ouverture : chaîne en cours visible et sélectionnée.
    LaunchedEffect(menu.open) {
        focusPlaced = false
        if (!menu.open) return@LaunchedEffect
        val category = menu.category
        chipsState.pinToStart(categories.indexOf(category))
        withTimeoutOrNull(LIST_WAIT_MILLIS) { snapshotFlow { listReady(category) }.first { it } }
        runCatching { listState.scrollToItem(menu.initialIndex) }
        delay(50)
        // La ligne de la chaîne en cours peut n'être placée qu'une image plus tard ; absente de la liste (autre
        // catégorie) : la première chaîne, sinon le panneau. Une demande trop tôt échoue sans erreur.
        if (!currentFocus.requestFocusWhenReady() && !runCatching { firstFocus.requestFocus() }.getOrDefault(false)) {
            runCatching { panelFocus.requestFocus() }
        }
        focusPlaced = true
    }
    // Programmes en cours de la liste : lus dans la base avec l'heure de son chargement. Une fois l'un d'eux
    // terminé (minuit…), la ligne restait sans programme : la liste est relue dès qu'un programme affiché
    // est fini (aussi à l'ouverture, liste chargée plus tôt), et de temps en temps pour ceux qui commencent.
    LaunchedEffect(menu.open, focusPlaced, fixedMode) {
        if (!menu.open || !focusPlaced || fixedMode) return@LaunchedEffect
        var lastRefresh = System.currentTimeMillis()
        while (true) {
            val clock = System.currentTimeMillis()
            val ended = channels.itemSnapshotList.items.any { item -> item.row.nowStop?.let { it <= clock } == true }
            if (ended || clock - lastRefresh >= MENU_REFRESH_MILLIS) {
                channels.refresh()
                lastRefresh = clock
            }
            delay(MENU_PROGRAMME_CHECK_MILLIS)
        }
    }
    // Chaîne sélectionnée retirée par le rechargement de la liste : le focus revient dans le menu.
    LaunchedEffect(menu.open, focusPlaced, panelFocused) {
        if (!menu.open || !focusPlaced || panelFocused) return@LaunchedEffect
        delay(FOCUS_RECOVERY_MILLIS)
        if (!runCatching { firstFocus.requestFocus() }.getOrDefault(false)) runCatching { panelFocus.requestFocus() }
    }
    // Catégorie changée (gauche/droite) : un seul déplacement, une fois la nouvelle liste prête.
    // En attendant, le focus reste sur le panneau : aucune ligne de l'ancienne liste en surbrillance,
    // et la catégorie choisie se cale tout à gauche de sa rangée.
    LaunchedEffect(categoryChanges) {
        if (categoryChanges == 0) return@LaunchedEffect
        val category = menu.category
        runCatching { panelFocus.requestFocus() }
        chipsState.pinToStart(categories.indexOf(category))
        withTimeoutOrNull(LIST_WAIT_MILLIS) { snapshotFlow { listReady(category) }.first { it } } ?: return@LaunchedEffect
        runCatching { listState.scrollToItem(0) }
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = menu.open,
        enter = slideInHorizontally { -it } + fadeIn(),
        exit = slideOutHorizontally { -it } + fadeOut(),
    ) {
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .then(if (window.isWide) Modifier.width(480.dp) else Modifier.fillMaxWidth(0.88f))
                    .fillMaxHeight()
                    .background(Color(0xF20A0E14))
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val step = when (event.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> return@onPreviewKeyEvent false
                        }
                        val index = categories.indexOf(menu.category).coerceAtLeast(0)
                        onCategory(categories[(index + step + categories.size) % categories.size])
                        categoryChanges++
                        true
                    }
                    .onFocusChanged { panelFocused = it.hasFocus }
                    // Repli si la catégorie est vide : gauche/droite continuent de fonctionner.
                    .focusRequester(panelFocus)
                    .focusable()
                    .statusBarsPadding()
                    .padding(top = if (window.isTv) window.topPadding else 20.dp),
            ) {
                // Catégories et heure sur une seule ligne. Catégories : gauche/droite depuis la liste (pas
                // de focus ici), toucher sur écran tactile ; elles s'estompent sur les bords où il en reste.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(
                        state = chipsState,
                        contentPadding = PaddingValues(start = 24.dp, end = CHIPS_FADE, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .edgeFade(
                                start = { if (chipsState.canScrollBackward) 1f else 0f },
                                end = { if (chipsState.canScrollForward) 1f else 0f },
                                length = CHIPS_EDGE,
                            ),
                    ) {
                        // Matchs en direct : « ⚽ PSG – Roma · 2 – 2 ».
                        items(matches, key = { "match:" + it.category.key }) { match ->
                            MenuChip(
                                listOfNotNull("⚽ " + match.category.label, match.score, match.minute).joinToString("  ·  "),
                                menu.category == match.category,
                            ) { onCategory(match.category) }
                        }
                        item { MenuChip(stringResource(R.string.home_favorites), favoritesMode, star = true) { onCategory(Category.Favorites) } }
                        item { MenuChip(stringResource(R.string.channels_all_short), menu.category == Category.All) { onCategory(Category.All) } }
                        items(groups, key = { it.title ?: "\u0000" }) { group ->
                            val title = group.title.orEmpty()
                            MenuChip(group.title ?: stringResource(R.string.channels_no_group), menu.category == Category.Group(title)) {
                                onCategory(Category.Group(title))
                            }
                        }
                    }
                    // Heure actuelle, séparée des catégories (une catégorie coupée par le bord semblait passer sous
                    // l'heure, vu sur la box et la Fire TV le 28/11/2026).
                    Text(timeOf(now), style = MaterialTheme.typography.titleLarge, maxLines = 1, modifier = Modifier.padding(start = 16.dp, end = 24.dp))
                }
                val rowFor: @Composable (Int, ChannelListRow) -> Unit = { index, channel ->
                    val current = channel.id == menu.currentChannelId || channel.itemKey == menu.currentItemKey
                    MenuChannelRow(
                        channel = channel,
                        current = current,
                        now = now,
                        onClick = { onPlay(channel.id) },
                        onLongClick = { onProgramme(channel) },
                        modifier = Modifier
                            .onFocusChanged { if (it.isFocused) onFocusChannel(channel) }
                            .then(if (current) Modifier.focusRequester(currentFocus) else Modifier)
                            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier),
                    )
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (fixedMode) {
                        if (fixedRows.isEmpty() && (favoritesMode || matchRows?.category == menu.category)) {
                            item {
                                Text(
                                    stringResource(if (matchMode) R.string.player_match_no_channel else R.string.favorites_empty_channels),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                        items(fixedRows.size, key = { fixedRows[it].id }) { index -> rowFor(index, fixedRows[index]) }
                    } else {
                        items(count = channels.itemCount, key = channels.itemKey { it.row.id }) { index ->
                            channels[index]?.let { rowFor(index, it.row) }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))),
            ) {
                // Programme de la chaîne sélectionnée, en grand : sa description sans passer par le guide.
                if (window.isWide) {
                    programme?.let {
                        MenuProgrammePanel(
                            it,
                            now,
                            Modifier.align(Alignment.TopStart).padding(start = 28.dp, end = 40.dp, top = window.topPadding + 12.dp, bottom = 24.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Volet du menu des chaînes : programme en cours (titre, horaires, description complète) et suivant. */
@Composable
fun MenuProgrammePanel(info: MenuProgramme, now: Long, modifier: Modifier = Modifier) {
    val channel = info.channel
    Column(
        modifier
            .widthIn(max = 620.dp)
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
            .padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ChannelLogo(channel.logoUrl, channel.title.ifBlank { channel.name }, Modifier.size(width = 72.dp, height = 48.dp), monogramSize = 16.dp)
            channel.channelNumber?.let { Badge(it, color = Color.White) }
            Text(channel.title.ifBlank { channel.name }, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val current = info.now
        if (current == null) {
            noProgrammeText(channel.name, channel.groupTitle).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f)) }
        } else {
            // Image du programme (guide, sinon TMDB pour un film ou une série) ; sans image, le texte prend toute la place.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ProgrammeArt(current, Modifier.width(MENU_ART_WIDTH).aspectRatio(16f / 9f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.box_now).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    // Titre en entier : plus petit quand il est long (« Les visages du crime en région »).
                    Text(
                        current.title,
                        style = if (current.title.length > LONG_TITLE) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${timeOf(current.startMillis)} – ${timeOf(current.stopMillis)}", style = MaterialTheme.typography.titleMedium, color = Color.White)
                LiveProgress(current.startMillis, current.stopMillis, now, Modifier.weight(1f))
                Text(
                    stringResource(R.string.player_remaining, formatDuration((current.stopMillis - now).coerceAtLeast(0))),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
            listOfNotNull(current.subtitle, current.category, current.year?.toString()).takeIf { it.isNotEmpty() }?.let { details ->
                Text(details.joinToString("  ·  "), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Description entière ; coupée seulement si elle dépasse la hauteur de l'écran (« Plus tard » reste visible).
            current.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.9f),
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        info.next?.let { next ->
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.box_later).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text("${timeOf(next.startMillis)}  ${next.title}", style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


/** Au-delà, le titre du programme du volet est écrit plus petit pour tenir en entier. */
private const val LONG_TITLE = 20

/** Largeur de l'image du programme dans le volet du menu des chaînes. */
private val MENU_ART_WIDTH = 176.dp

/** Fondu sur les bords de la rangée des catégories du menu des chaînes. */
private val CHIPS_FADE = 28.dp

/** Fondu des bords de la rangée des catégories : moins que la marge de gauche (24 dp), la catégorie calée à gauche reste nette. */
private val CHIPS_EDGE = 20.dp

@Composable
private fun MenuChip(name: String, selected: Boolean, star: Boolean = false, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        // Jamais de focus : les catégories se changent avec gauche/droite depuis la liste.
        modifier = Modifier.focusProperties { canFocus = false },
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        focusScale = 1.05f,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (star) Icon(Icons.Filled.Star, contentDescription = null, tint = NexTvColors.Warning, modifier = Modifier.size(16.dp).padding(end = 2.dp))
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun MenuChannelRow(
    channel: ChannelListRow,
    current: Boolean,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (current) NexTvColors.PrimaryContainer.copy(alpha = 0.6f) else Color.Transparent,
        focusScale = 1.02f,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                channel.channelNumber ?: "",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp),
            )
            ChannelLogo(channel.logoUrl, channel.title, Modifier.size(width = 56.dp, height = 38.dp), monogramSize = 13.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        channel.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    qualityLabel(channel.quality)?.let { Badge(it, color = NexTvColors.Primary) }
                    if (current) Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = NexTvColors.Live, modifier = Modifier.size(18.dp))
                }
                val start = channel.nowStart
                val stop = channel.nowStop
                if (channel.nowTitle != null && start != null && stop != null && stop > now) {
                    Text(channel.nowTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LiveProgress(start, stop, now, Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

private const val BANNER_DURATION_MILLIS = 5_000L

/** « Baisser le son des pubs » : une image par seconde, et une tous les dixièmes de seconde pendant un silence. */
private const val AD_IDLE_FRAME_MILLIS = 1_000L
private const val AD_FRAME_MILLIS = 100L

/** Film : pas d'un appui sur ← → (commandes masquées), et des touches avance / retour rapide de la télécommande. */
private const val FILM_STEP_SECONDS = 10
private const val FILM_MEDIA_STEP_MILLIS = 30_000L
private const val FILM_JUMP_DISPLAY_MILLIS = 1_200L

/** Touches qui affichent les commandes d'un film. */
private val FILM_SHOW_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.DirectionDown)

/** Message « Aucun son » affiché seul, avant de ne plus apparaître qu'avec le bandeau. */
private const val AUDIO_NOTICE_MILLIS = 8_000L

private fun timeOf(millis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

/** Panneau « Infos de lecture » : ce que le lecteur décode réellement (formats, décodeurs, images perdues). */
@Composable
fun PlaybackInfoPanel(state: PlayerUiState, visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val info = state.info
        val unknown = stringResource(R.string.player_info_unknown)
        val video = listOfNotNull(
            codecLabel(info.videoMimeType),
            if (info.width != null && info.height != null) "${info.width}×${info.height}" else null,
            info.frameRate?.let { stringResource(R.string.player_info_fps, formatDecimal(it.toDouble())) },
        ).joinToString(" · ").ifEmpty { unknown }
        val decoder = info.videoDecoder?.let { name ->
            when (info.hardwareDecoder) {
                true -> stringResource(R.string.settings_decoder_hardware, name)
                false -> stringResource(R.string.settings_decoder_software, name)
                null -> name
            }
        } ?: unknown
        val audio = listOfNotNull(codecLabel(info.audioMimeType), info.audioChannels?.let { channelsLabel(it) })
            .joinToString(" · ").ifEmpty { unknown }
        Surface(
            color = Color.Black.copy(alpha = 0.78f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.statusBarsPadding().padding(24.dp).widthIn(max = 460.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.player_info_title), style = MaterialTheme.typography.titleMedium)
                InfoLine(stringResource(R.string.player_info_video), video)
                InfoLine(stringResource(R.string.player_info_decoder), decoder)
                InfoLine(stringResource(R.string.player_info_audio), audio)
                info.audioDecoder?.let { InfoLine(stringResource(R.string.player_info_audio_decoder), it) }
                // Reçu : ce qui arrive du réseau pour ce flux (toujours mesuré, même en flux continu).
                InfoLine(
                    stringResource(R.string.player_info_received),
                    state.receivedMbps?.let { stringResource(R.string.player_speed, formatDecimal(it)) } ?: unknown,
                )
                // Connexion : vitesse des téléchargements des morceaux du flux, seulement en HLS.
                state.bandwidthMbps?.let { InfoLine(stringResource(R.string.player_info_bitrate), stringResource(R.string.player_speed, formatDecimal(it))) }
                InfoLine(stringResource(R.string.player_info_dropped), info.droppedFrames.toString(), warning = info.droppedFrames > 0)
                InfoLine(stringResource(R.string.player_info_version), state.quality ?: unknown)
                // Vidéo du direct de la radio (YouTube) : qualité qu'elle a choisie.
                if (state.radioVideoOnScreen) {
                    InfoLine(stringResource(R.string.player_info_radio_video), state.radioVideoQuality ?: unknown)
                }
                // « Baisser le son des pubs » : ce que la détection arrive à observer sur cet appareil.
                state.adWatch?.let { watch ->
                    // Page de pub : ce qui l'a ouverte (à demander en photo quand elle se trompe).
                    val openedBy = state.adDetails?.openedBy?.let { adOpeningText(it) }
                    val text = if (watch == AdWatch.LOWERED && openedBy != null) {
                        stringResource(R.string.player_info_ads_lowered_by, openedBy)
                    } else {
                        stringResource(
                            when (watch) {
                                AdWatch.NO_SOUND -> R.string.player_info_ads_no_sound
                                AdWatch.NO_PICTURE -> R.string.player_info_ads_no_picture
                                AdWatch.LEARNING -> R.string.player_info_ads_learning
                                AdWatch.LOGO_VISIBLE -> R.string.player_info_ads_logo_visible
                                AdWatch.LOGO_HIDDEN -> R.string.player_info_ads_logo_hidden
                                AdWatch.LOWERED -> R.string.player_info_ads_lowered
                            },
                        )
                    }
                    InfoLine(stringResource(R.string.player_info_ads), text, warning = watch == AdWatch.NO_SOUND || watch == AdWatch.NO_PICTURE)
                }
                // Renforts : repères de pub du flux (vérité de la régie, quand le fournisseur les laisse), pubs déjà apprises.
                state.adDetails?.let { details ->
                    val cues = when {
                        details.cues == 0 -> stringResource(R.string.player_info_ad_cues_none)
                        details.cueBreak -> stringResource(R.string.player_info_ad_cues_break, details.cues)
                        else -> stringResource(R.string.player_info_ad_cues_seen, details.cues)
                    } + (if (details.unreadableCues > 0) stringResource(R.string.player_info_ad_cues_unreadable, details.unreadableCues) else "")
                    InfoLine(stringResource(R.string.player_info_ad_cues), cues)
                    val minutes = (details.knownSeconds + 30) / 60
                    InfoLine(
                        stringResource(R.string.player_info_ad_prints),
                        if (details.recognized) {
                            stringResource(R.string.player_info_ad_prints_now, minutes)
                        } else {
                            stringResource(R.string.player_info_ad_prints_value, minutes, details.recognizedCount)
                        },
                    )
                }
                // Chaîne ouverte depuis l'aperçu : son flux repris, ou rouvert (et pourquoi).
                info.previewStart?.let { start ->
                    val text = stringResource(
                        when (start) {
                            PreviewStart.TAKEN -> R.string.player_info_preview_taken
                            PreviewStart.OTHER_VERSION -> R.string.player_info_preview_other_version
                            PreviewStart.NOT_SHOWN -> R.string.player_info_preview_not_shown
                            PreviewStart.OTHER_CHANNEL -> R.string.player_info_preview_other_channel
                            PreviewStart.PASSTHROUGH -> R.string.player_info_preview_passthrough
                            PreviewStart.NOT_PLAYING -> R.string.player_info_preview_not_playing
                            PreviewStart.OLD_ANDROID -> R.string.player_info_preview_old_android
                            PreviewStart.SETTING_OFF -> R.string.player_info_preview_setting_off
                            PreviewStart.NO_LAYER -> R.string.player_info_preview_no_layer
                        },
                    )
                    InfoLine(stringResource(R.string.player_info_preview), text, warning = start != PreviewStart.TAKEN)
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, warning: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.width(140.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = if (warning) NexTvColors.Warning else Color.White)
    }
}

private fun formatDecimal(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

/** Nom lisible d'un format (types MIME de Media3). */
private fun codecLabel(mimeType: String?): String? = when (mimeType) {
    null -> null
    "video/hevc" -> "HEVC (H.265)"
    "video/avc" -> "H.264 (AVC)"
    "video/av01" -> "AV1"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/mpeg2" -> "MPEG-2"
    "audio/ac3" -> "Dolby Digital (AC-3)"
    "audio/eac3" -> "Dolby Digital Plus (E-AC-3)"
    "audio/ac4" -> "AC-4"
    "audio/mp4a-latm" -> "AAC"
    "audio/mpeg" -> "MP3"
    "audio/mpeg-L2" -> "MPEG audio"
    "audio/opus" -> "Opus"
    "audio/vnd.dts" -> "DTS"
    else -> mimeType.substringAfter('/')
}

@Composable
private fun channelsLabel(count: Int): String = when (count) {
    1 -> stringResource(R.string.player_info_mono)
    2 -> stringResource(R.string.player_info_stereo)
    6 -> "5.1"
    8 -> "7.1"
    else -> stringResource(R.string.player_info_channels, count)
}

/**
 * Indicateur au centre de l'écran : saut demandé dans un replay (« +30 s », flèches d'avance ou de
 * retour), sinon icône de pause quand la lecture est en pause.
 */
@Composable
fun CenterIndicator(jumpSeconds: Int, paused: Boolean, visible: Boolean, modifier: Modifier = Modifier, fastSeek: Int = 0) {
    AnimatedVisibility(
        visible = visible && (fastSeek != 0 || jumpSeconds != 0 || paused),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        if (fastSeek != 0 || jumpSeconds != 0) {
            val forward = if (fastSeek != 0) fastSeek > 0 else jumpSeconds > 0
            val jump = if (jumpSeconds != 0) {
                stringResource(if (jumpSeconds > 0) R.string.player_jump_forward else R.string.player_jump_back, jumpLabel(abs(jumpSeconds)))
            } else {
                null
            }
            // Avance / retour rapide : « x2 » (et le recul additionné, appliqué au relâchement).
            val label = if (fastSeek != 0) listOfNotNull(stringResource(R.string.player_fast_speed), jump).joinToString("  ·  ") else jump.orEmpty()
            Row(
                Modifier
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 32.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    if (forward) NexTvIcons.FastForward else NexTvIcons.FastRewind,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        } else {
            Box(
                Modifier.size(112.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(NexTvIcons.Pause, contentDescription = stringResource(R.string.player_paused), tint = Color.White, modifier = Modifier.size(64.dp))
            }
        }
    }
}

/** « Lecture/Pause » bascule ; « Lecture » et « Pause » seules ne font que ce qu'elles disent ([PlayerViewModel.mediaKey]). */
private fun mediaKey(viewModel: PlayerViewModel, key: Key) = when (key) {
    Key.MediaPlay -> viewModel.mediaKey(play = true)
    Key.MediaPause -> viewModel.mediaKey(play = false)
    else -> viewModel.togglePause()
}

/** « 30 s », « 1 min », « 2 min 30 s ». */
private fun jumpLabel(seconds: Int): String = when {
    seconds < 60 -> "$seconds s"
    seconds % 60 == 0 -> "${seconds / 60} min"
    else -> "${seconds / 60} min ${seconds % 60} s"
}

/** ← → maintenu un peu plus d'une demi-seconde : avance ou retour rapide. */
private const val FAST_SEEK_REPEATS = 3

/** OK maintenu environ une seconde : retour au direct. */
private const val LONG_PRESS_REPEATS = 12

/** Touche enfoncée dans le lecteur : l'appui court agit au relâchement, l'appui long pendant l'appui. */
private class HeldKey {
    var key: Key? = null
    var long = false
    /** L'appui est traité ici (sinon, il va aussi aux commandes du film). */
    var consumed = false

    fun start(key: Key, consumed: Boolean) {
        this.key = key
        this.long = false
        this.consumed = consumed
    }
}

/** Point rouge du direct. */
@Composable
private fun LiveDot() {
    Box(Modifier.size(10.dp).background(NexTvColors.Live, CircleShape))
}

/** Retard sur le direct, pause en cours comprise. */
private fun liveDelay(state: PlayerUiState, now: Long): Long =
    state.liveDelayMs + (state.pausedAtMillis?.let { (now - it).coerceAtLeast(0) } ?: 0)

/** « 4:05 », « 1:02:03 ». */
fun formatClock(millis: Long): String {
    val total = millis / 1_000
    val hours = total / 3_600
    val minutes = total % 3_600 / 60
    val seconds = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/** Film ou épisode déjà commencé : reprendre (épisode en cours pour une série) ou recommencer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResumePromptCard(prompt: ResumePrompt, onAnswer: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val resumeFocus = remember { FocusRequester() }
    LaunchedEffect(prompt) { resumeFocus.requestFocusWhenReady() }
    val resumeText = when {
        prompt.resumeLabel == null -> stringResource(R.string.player_resume_at, formatClock(prompt.positionMs))
        prompt.positionMs > 0 -> stringResource(R.string.player_resume_episode_at, prompt.resumeLabel, formatClock(prompt.positionMs))
        else -> stringResource(R.string.player_resume_next_episode, prompt.resumeLabel)
    }
    val restartText = prompt.startLabel?.let { stringResource(R.string.player_restart_episode, it) }
        ?: stringResource(R.string.player_restart)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.padding(24.dp).widthIn(max = 620.dp),
    ) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.player_resume_title), style = MaterialTheme.typography.titleLarge)
            Text(prompt.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(
                    resumeText,
                    { onAnswer(true) },
                    icon = Icons.Filled.PlayArrow,
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(resumeFocus),
                )
                PillButton(restartText, { onAnswer(false) }, icon = Icons.Filled.Refresh)
            }
        }
    }
}

/** Attente maximale de la liste d'une catégorie avant de placer le focus. */
private const val LIST_WAIT_MILLIS = 3_000L
private const val FOCUS_RECOVERY_MILLIS = 150L

/** Options : délai avant d'appliquer la qualité choisie (plusieurs appuis de suite sans relancer la chaîne). */
private const val QUALITY_APPLY_DELAY_MILLIS = 2_000L

/** Menu des chaînes : vérification des programmes finis, et relecture complète de la liste. */
private const val MENU_PROGRAMME_CHECK_MILLIS = 15_000L
private const val MENU_REFRESH_MILLIS = 5 * 60_000L

/**
 * Cale l'élément [index] tout à gauche de la rangée (après sa marge), sans animation : la catégorie choisie
 * est toujours au même endroit, à l'ouverture comme en allant à gauche ou à droite (vers la droite, elle
 * restait au bord droit). En fin de rangée, les dernières restent simplement visibles.
 */
private suspend fun LazyListState.pinToStart(index: Int) {
    if (index < 0) return
    runCatching { scrollToItem(index) }
}

/** ← en direct : recul de 10 s par appui. */
private const val LIVE_REWIND_SECONDS = 10

/** ← maintenu en direct : 10 s de plus toutes les … répétitions de la touche (environ une demi-seconde). */
private const val LIVE_REWIND_REPEATS = 10

/** Ce qui a ouvert la page de pubs, en clair ; `null` hors d'une page. */
@Composable
private fun adOpeningText(opening: AdOpening): String? = when (opening) {
    AdOpening.NONE -> null
    AdOpening.CUE -> stringResource(R.string.player_info_ads_by_cue)
    AdOpening.CARD -> stringResource(R.string.player_info_ads_by_card)
    AdOpening.LOGO -> stringResource(R.string.player_info_ads_by_logo)
    AdOpening.PRINT -> stringResource(R.string.player_info_ads_by_print)
    AdOpening.LOGO_ONLY -> stringResource(R.string.player_info_ads_by_logo_only)
    AdOpening.LOGO_AGAIN -> stringResource(R.string.player_info_ads_by_logo_again)
    AdOpening.SPOTS -> stringResource(R.string.player_info_ads_by_spots)
}

/** Arrêt programmé : message une minute avant. */
private const val SLEEP_WARNING_MILLIS = 60_000L

/** Durées proposées pour l'arrêt programmé, en minutes. */
private val SLEEP_CHOICES = listOf(30, 60, 90, 120)
