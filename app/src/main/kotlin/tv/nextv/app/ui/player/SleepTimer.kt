package tv.nextv.app.ui.player

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import tv.nextv.app.R
import kotlin.math.abs

/** Arrêt programmé : message une minute avant. */
private const val SLEEP_WARNING_MILLIS = 60_000L

/** « À la fin du programme » : un peu après l'heure du guide, les programmes finissent souvent en retard. */
internal const val PROGRAMME_END_MARGIN_MILLIS = 5 * 60_000L

/** Durées proposées pour l'arrêt programmé, en minutes. */
private val SLEEP_CHOICES = listOf(30, 60, 90, 120)

/** Durée après [minutesLeft] (30 min, 1 h, 1 h 30, 2 h) ; `null` : désactivé. */
internal fun nextSleepMinutes(minutesLeft: Int?): Int? = SLEEP_CHOICES.firstOrNull { it > (minutesLeft ?: 0) + 1 }

/** Fin du programme en cours sur ce direct (retard du différé compris) ; `null` : inconnue, passée, ou pas un direct. */
internal fun programmeEndOf(state: PlayerUiState, now: Long): Long? =
    state.now?.takeIf { state.isLive && state.replay == null }?.let { it.stopMillis + state.liveDelayMs }?.takeIf { it > now }

/** L'arrêt [sleepAt] est celui de la fin du programme ([wanted]) ; en différé, cette fin bouge de quelques millisecondes. */
internal fun isSleepAt(sleepAt: Long?, wanted: Long?): Boolean = sleepAt != null && wanted != null && abs(sleepAt - wanted) < 30_000

/**
 * Suit l'arrêt programmé [store] (heure de l'arrêt) tant qu'un écran de lecture est affiché (lecteur, multi-écran) :
 * [onSleep] à l'heure dite. @return le temps restant pendant la dernière minute (message à l'écran), `null` avant.
 *
 * Heure passée pendant qu'aucune lecture n'était à l'écran (guide, films…) : l'arrêt est oublié. Sinon, la chaîne
 * ouverte ensuite se refermait aussitôt et NixTV passait derrière l'accueil de la télé.
 */
@Composable
internal fun rememberSleepTimer(
    store: MutableStateFlow<Long?>,
    clock: () -> Long = System::currentTimeMillis,
    onSleep: () -> Unit,
): Long? {
    val at by store.collectAsState()
    var warning by remember { mutableStateOf<Long?>(null) }
    val currentOnSleep by rememberUpdatedState(onSleep)
    LaunchedEffect(at) {
        warning = null
        val end = at ?: return@LaunchedEffect
        if (end <= clock()) {
            store.value = null
            return@LaunchedEffect
        }
        while (true) {
            val left = end - clock()
            if (left <= 0) {
                warning = null
                store.value = null
                currentOnSleep()
                break
            }
            warning = left.takeIf { it <= SLEEP_WARNING_MILLIS }
            delay(1_000)
        }
    }
    return warning
}

/** « Mise en veille dans 42 s · appuyez sur OK pour continuer ». */
@Composable
internal fun SleepWarning(leftMillis: Long, modifier: Modifier = Modifier) {
    Surface(
        color = Color.Black.copy(alpha = 0.85f),
        contentColor = Color.White,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.statusBarsPadding().padding(top = 32.dp),
    ) {
        Text(
            stringResource(R.string.player_sleep_warning, ((leftMillis + 999) / 1_000).toInt()),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
        )
    }
}
