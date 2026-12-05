package tv.nextv.app.ui.update

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tv.nextv.app.BuildConfig
import tv.nextv.app.R
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.components.BrandMark
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.ignoreHeldOk
import tv.nextv.app.ui.theme.NexTvColors

/**
 * « Nouveautés de NixTV 3.0 » : montré une fois, au premier lancement d'une version 3 (mise à jour depuis une 0.2, ou
 * première installation d'une 3). Rien en debug (tests, captures) : la version y est « 0.2.0 ».
 */
@Composable
fun WhatsNewOnce() {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(shouldShowWhatsNew(context, BuildConfig.VERSION_NAME)) }
    if (!shown) return
    WhatsNewDialog(onDismiss = {
        markWhatsNewSeen(context, BuildConfig.VERSION_NAME)
        shown = false
    })
}

/** Version majeure (« 3 ») pas encore présentée sur cet appareil. */
internal fun shouldShowWhatsNew(context: Context, version: String): Boolean {
    val major = version.substringBefore('.').toIntOrNull() ?: return false
    if (major < WHATS_NEW_MAJOR) return false
    return prefs(context).getInt(KEY_SEEN_MAJOR, 0) < major
}

internal fun markWhatsNewSeen(context: Context, version: String) {
    val major = version.substringBefore('.').toIntOrNull() ?: return
    prefs(context).edit().putInt(KEY_SEEN_MAJOR, major).apply()
}

private fun prefs(context: Context) = context.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

@Composable
fun WhatsNewDialog(onDismiss: () -> Unit) {
    val okFocus = remember { FocusRequester() }
    val preview = LocalInspectionMode.current
    LaunchedEffect(Unit) { if (!preview) okFocus.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        WhatsNewCard(onDismiss, okFocus)
    }
}

/** Contenu de la fenêtre « Nouveautés » (seul dans les captures : la fenêtre n'y était pas toujours trouvée). */
@Composable
internal fun WhatsNewCard(onDismiss: () -> Unit, okFocus: FocusRequester = remember { FocusRequester() }) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.padding(24.dp).widthIn(max = 720.dp).ignoreHeldOk(),
    ) {
        Column(Modifier.padding(horizontal = 32.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BrandMark(showName = true)
                Text(stringResource(R.string.whats_new_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(R.string.whats_new_intro), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stringArrayResource(R.array.whats_new_items).forEach { item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = NexTvColors.Live, modifier = Modifier.size(22.dp))
                        Text(item, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            PillButton(
                stringResource(R.string.whats_new_ok),
                onDismiss,
                style = PillStyle.Primary,
                modifier = Modifier.focusRequester(okFocus),
            )
        }
    }
}

/** Première version présentée par cet écran. */
private const val WHATS_NEW_MAJOR = 3

private const val KEY_SEEN_MAJOR = "seen_major"
