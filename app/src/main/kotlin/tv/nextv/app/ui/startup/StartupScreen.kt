package tv.nextv.app.ui.startup

import android.text.format.Formatter
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import tv.nextv.app.ui.components.NixTvLogo
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.nextv.app.R
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.theme.NexTvColors
import tv.nextv.app.ui.theme.NexTvIcons

@Composable
fun StartupScreen(
    onHome: () -> Unit,
    onWelcome: () -> Unit,
    onChoosePlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onTrialCodes: () -> Unit = {},
) {
    val resources = LocalContext.current.resources
    val viewModel = appViewModel { container, handle ->
        StartupViewModel(container, resources, forceRefresh = handle.get<Boolean>(StartupViewModel.ARG_RELOAD) ?: false)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val destination by viewModel.destination.collectAsStateWithLifecycle()

    // Pendant le chargement, l'écran reste allumé (téléphone) : en veille, Android coupe le réseau de l'appli.
    val view = LocalView.current
    val loading = state.error == null && state.locked == null
    DisposableEffect(view, loading) {
        if (loading) view.keepScreenOn = true
        onDispose { if (loading) view.keepScreenOn = false }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForeground() }

    LaunchedEffect(destination) {
        when (destination) {
            StartupDestination.HOME -> onHome()
            StartupDestination.WELCOME -> onWelcome()
            null -> Unit
        }
    }

    StartupContent(
        state = state,
        onRetry = viewModel::retry,
        onContinue = viewModel::continueWithCache,
        onChoosePlaylist = onChoosePlaylist,
        onOpenSettings = onOpenSettings,
        onUnlock = viewModel::unlock,
        onTrialCodes = onTrialCodes,
    )
}

/** Écran de démarrage plein écran : logo animé, progression réelle, étape en cours, erreur éventuelle. */
@Composable
fun StartupContent(
    state: StartupUiState,
    onRetry: () -> Unit,
    onContinue: () -> Unit,
    onChoosePlaylist: () -> Unit,
    onOpenSettings: () -> Unit = {},
    animate: Boolean = true,
    onUnlock: () -> Unit = {},
    onTrialCodes: () -> Unit = {},
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(screenBackground()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            // Défilable : sur un petit écran TV, les boutons d'erreur restent atteignables.
            modifier = Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(32.dp),
        ) {
            AnimatedLogo(animate = animate && state.error == null && state.locked == null)
            Spacer(Modifier.height(12.dp))
            state.playlistName?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(if (state.error == null) 40.dp else 24.dp))
            val error = state.error
            val locked = state.locked
            if (locked != null) {
                LockedPlaylistPanel(locked, onUnlock, onTrialCodes, onChoosePlaylist, onOpenSettings)
            } else if (error == null) {
                LoadingProgress(state)
            } else {
                StartupErrorPanel(error, onRetry, onContinue, onChoosePlaylist, onOpenSettings)
            }
        }
    }
}

/** Fond des écrans d'accueil : dégradé discret de la palette (claire ou sombre). */
@Composable
internal fun screenBackground(): Brush {
    val background = MaterialTheme.colorScheme.background
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = if (NexTvColors.isLight) 0.06f else 0.08f)
    return Brush.verticalGradient(listOf(tint.compositeOver(background), background, background))
}

/**
 * Logo NixTV avec un halo aux couleurs du « TV » (magenta, bleu) qui respire doucement pendant le
 * chargement, et une barre lumineuse qui le parcourt.
 */
@Composable
internal fun AnimatedLogo(animate: Boolean) {
    // Animation infinie créée seulement si elle est jouée (captures d'écran : image fixe, sans attente infinie).
    var glow = 1f
    var sweep = 0.5f
    if (animate) {
        val transition = rememberInfiniteTransition(label = "logo")
        glow = transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(tween(1_800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "glow",
        ).value
        sweep = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_600, easing = LinearEasing)),
            label = "sweep",
        ).value
    }
    Box(Modifier.width(420.dp).height(150.dp), contentAlignment = Alignment.Center) {
        // Halo derrière le logo.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    // Rayon contenu dans la colonne défilante (sinon le halo serait coupé net).
                    val radius = size.height * 0.62f * glow
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(LOGO_MAGENTA.copy(alpha = 0.28f), Color.Transparent),
                            center = Offset(size.width * 0.62f, size.height / 2),
                            radius = radius,
                        ),
                        radius = radius,
                        center = Offset(size.width * 0.62f, size.height / 2),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(LOGO_BLUE.copy(alpha = 0.26f), Color.Transparent),
                            center = Offset(size.width * 0.82f, size.height / 2),
                            radius = radius,
                        ),
                        radius = radius,
                        center = Offset(size.width * 0.82f, size.height / 2),
                    )
                },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            NixTvLogo(height = 64.dp)
            Spacer(Modifier.height(18.dp))
            // Trait lumineux qui parcourt la largeur du logo.
            Box(Modifier.width(220.dp).height(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth()
                        .drawBehind {
                            val center = size.width * sweep
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, LOGO_MAGENTA, LOGO_BLUE, Color.Transparent),
                                    startX = center - size.width * 0.35f,
                                    endX = center + size.width * 0.35f,
                                ),
                            )
                        },
                )
            }
        }
    }
}

/** Couleurs du « TV » du logo. */
private val LOGO_MAGENTA = Color(0xFFB000F0)
private val LOGO_BLUE = Color(0xFF00A8F0)

@Composable
private fun LoadingProgress(state: StartupUiState) {
    val context = LocalContext.current
    val animatedPercent by animateFloatAsState(state.percent / 100f, animationSpec = tween(400), label = "progress")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                stepLabel(state.step),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${state.percent} %",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animatedPercent)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(NexTvColors.Primary, NexTvColors.Accent))),
            )
        }
        Spacer(Modifier.height(12.dp))
        val detail = when {
            state.summary != null -> stringResource(
                R.string.startup_summary,
                state.summary.channels,
                state.summary.movies,
                state.summary.series,
            )
            // Serveur qui tarde à répondre : l'attente est dite, avec sa durée.
            state.waitingSeconds != null && state.waitingSeconds >= WAIT_SHOWN_SECONDS -> stringResource(
                R.string.startup_waiting_server,
                waitDuration(state.waitingSeconds),
            )
            state.bytesReceived != null && state.bytesTotal != null -> {
                val received = stringResource(
                    R.string.startup_bytes_of_total,
                    Formatter.formatShortFileSize(context, state.bytesReceived),
                    Formatter.formatShortFileSize(context, state.bytesTotal),
                )
                state.bytesPerSecond?.let { stringResource(R.string.startup_bytes_speed, received, Formatter.formatShortFileSize(context, it)) } ?: received
            }
            state.bytesReceived != null -> {
                val received = stringResource(R.string.startup_bytes_received, Formatter.formatShortFileSize(context, state.bytesReceived))
                state.bytesPerSecond?.let { stringResource(R.string.startup_bytes_speed, received, Formatter.formatShortFileSize(context, it)) } ?: received
            }
            else -> ""
        }
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        StepList(state.step)
    }
}

/** Attente du serveur affichée à partir de cette durée (en dessous, rien d'anormal). */
private const val WAIT_SHOWN_SECONDS = 5

/** « 45 s », « 2 min 05 s ». */
private fun waitDuration(seconds: Int): String =
    if (seconds < 60) "$seconds s" else "${seconds / 60} min ${(seconds % 60).toString().padStart(2, '0')} s"

/** Les étapes, avec celle en cours mise en valeur. */
@Composable
private fun StepList(current: StartupStep) {
    // Le guide se charge après l'ouverture de l'accueil : plus une étape de cet écran.
    val steps = listOf(StartupStep.PLAYLIST, StartupStep.SAVING)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { index, step ->
            val done = current.ordinal > step.ordinal
            val active = current == step
            Box(
                Modifier
                    .size(if (active) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            done -> NexTvColors.Live
                            active -> NexTvColors.Primary
                            else -> MaterialTheme.colorScheme.outline
                        },
                    ),
            )
            if (index < steps.lastIndex) {
                Box(Modifier.width(28.dp).height(2.dp).background(if (done) NexTvColors.Live else MaterialTheme.colorScheme.outlineVariant))
            }
        }
    }
}

@Composable
private fun stepLabel(step: StartupStep): String = stringResource(
    when (step) {
        StartupStep.PREPARING -> R.string.startup_step_preparing
        StartupStep.PLAYLIST -> R.string.startup_step_playlist
        StartupStep.SAVING -> R.string.startup_step_saving
        StartupStep.EPG_DOWNLOAD -> R.string.startup_step_epg_download
        StartupStep.EPG_IMPORT -> R.string.startup_step_epg_import
        StartupStep.READY -> R.string.startup_step_ready
    },
)

/**
 * Toutes les playlists de la télé sont prêtées par un code d'essai : verrouillées pendant l'essai. « Déverrouiller »
 * arrête l'essai chez l'ami.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockedPlaylistPanel(
    locked: LockedPlaylist,
    onUnlock: () -> Unit,
    onTrialCodes: () -> Unit,
    onChoosePlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(locked.id) { focusRequester.requestFocusWhenReady() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.startup_locked_title), style = MaterialTheme.typography.titleLarge)
        }
        Text(
            stringResource(R.string.startup_locked_message, locked.name),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (locked.unlockFailed) {
            Text(
                stringResource(R.string.trial_unlock_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillButton(
                stringResource(if (locked.unlocking) R.string.trial_unlocking else R.string.trial_unlock),
                onUnlock,
                icon = NexTvIcons.LockOpen,
                style = PillStyle.Primary,
                modifier = Modifier.focusRequester(focusRequester),
            )
            PillButton(stringResource(R.string.trial_lend), onTrialCodes, icon = NexTvIcons.Gift)
            PillButton(stringResource(R.string.startup_choose_playlist), onChoosePlaylist, style = PillStyle.Ghost)
            PillButton(stringResource(R.string.startup_open_settings), onOpenSettings, icon = Icons.Filled.Settings, style = PillStyle.Ghost)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartupErrorPanel(
    error: StartupError,
    onRetry: () -> Unit,
    onContinue: () -> Unit,
    onChoosePlaylist: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(error) { focusRequester.requestFocusWhenReady() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = NexTvColors.Warning)
            Text(stringResource(R.string.startup_error_title), style = MaterialTheme.typography.titleLarge)
        }
        Text(
            error.message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillButton(
                stringResource(R.string.action_retry),
                onRetry,
                icon = Icons.Filled.Refresh,
                style = PillStyle.Primary,
                modifier = Modifier.focusRequester(focusRequester),
            )
            if (error.canContinue) PillButton(stringResource(R.string.startup_continue_cached), onContinue)
            PillButton(stringResource(R.string.startup_choose_playlist), onChoosePlaylist, style = PillStyle.Ghost)
            // Accès aux Réglages (DNS, diagnostic du serveur…) même quand aucune playlist ne charge.
            PillButton(stringResource(R.string.startup_open_settings), onOpenSettings, icon = Icons.Filled.Settings, style = PillStyle.Ghost)
        }
    }
}
