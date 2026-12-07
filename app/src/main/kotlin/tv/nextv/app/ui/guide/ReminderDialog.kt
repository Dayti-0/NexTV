package tv.nextv.app.ui.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import tv.nextv.app.R
import tv.nextv.app.data.reminders.ProgrammeReminder
import tv.nextv.app.ui.components.requestFocusWhenReady
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.ignoreHeldOk

/**
 * Rappel d'un programme qui commence (« Me rappeler » dans sa fiche du guide) : par-dessus l'écran affiché, avec
 * « Regarder » (sa chaîne, sélectionné d'office) et « Fermer ».
 */
@Composable
fun ReminderDialog(reminder: ProgrammeReminder, onWatch: () -> Unit, onDismiss: () -> Unit) {
    val watchFocus = remember { FocusRequester() }
    LaunchedEffect(reminder.key) { watchFocus.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss) {
        ReminderCard(reminder, onWatch, onDismiss, watchFocus)
    }
}

/** Contenu de la fenêtre de rappel (seul dans les captures : la fenêtre n'y était pas toujours trouvée, CI du 7/12/2026). */
@Composable
internal fun ReminderCard(
    reminder: ProgrammeReminder,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
    watchFocus: FocusRequester = remember { FocusRequester() },
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp).ignoreHeldOk(),
    ) {
        Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.titleLarge)
            }
            Text(
                stringResource(R.string.reminder_text, reminder.title, reminder.channelName),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    stringResource(R.string.reminder_watch),
                    onWatch,
                    icon = Icons.Filled.PlayArrow,
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(watchFocus),
                )
                PillButton(stringResource(R.string.action_close), onDismiss, style = PillStyle.Ghost)
            }
        }
    }
}
