package tv.nextv.app.ui.editor

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.nextv.app.Atlas
import tv.nextv.app.Iron
import tv.nextv.app.King
import tv.nextv.app.R
import tv.nextv.app.ui.common.appViewModel
import tv.nextv.app.ui.common.describe
import tv.nextv.app.ui.components.FocusSurface
import tv.nextv.core.net.UserAgents
import tv.nextv.app.ui.components.fieldKeyboardOptions
import tv.nextv.app.ui.components.RemoteTextField
import tv.nextv.app.ui.components.openKeyboardOnOk
import tv.nextv.app.ui.components.IconAction
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.components.ScreenHeader
import tv.nextv.app.ui.components.rememberWindowInfo
import tv.nextv.app.ui.theme.NexTvIcons
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.SourceInputField

@Composable
fun SourceEditorScreen(onClose: () -> Unit, onReload: () -> Unit) {
    val viewModel = appViewModel { container, handle -> SourceEditorViewModel(container, handle) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalContext.current.resources
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.onDocumentPicked(uri)
    }

    LaunchedEffect(state.saved) {
        when (state.saved) {
            SaveOutcome.RELOAD -> onReload()
            SaveOutcome.CLOSE -> onClose()
            null -> Unit
        }
    }

    SourceEditorContent(
        state = state,
        snackbarHostState = snackbar,
        onEdit = viewModel::edit,
        onPick = {
            try {
                // Le type MIME des .m3u / .xml.gz varie selon les fournisseurs : le contenu est vérifié au chargement.
                picker.launch(arrayOf("*/*"))
            } catch (e: ActivityNotFoundException) {
                scope.launch { snackbar.showSnackbar(resources.getString(R.string.editor_no_picker)) }
            }
        },
        onSave = viewModel::save,
        onBack = onClose,
        onActivate = viewModel::activateAtlasCode,
    )
}

/** Formulaire d'ajout / de modification d'une playlist, sans dépendance au ViewModel. */
@Composable
fun SourceEditorContent(
    state: EditorState,
    snackbarHostState: SnackbarHostState,
    onEdit: ((EditorState) -> EditorState) -> Unit,
    onPick: () -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
    onActivate: () -> Unit = {},
) {
    val window = rememberWindowInfo()
    val resources = LocalContext.current.resources
    fun errorText(field: SourceInputField): String? = state.errors[field]?.let(resources::describe)

    // Playlist transmise par adb : le bouton d'enregistrement est sélectionné, il reste à confirmer.
    val saveFocus = remember { FocusRequester() }
    LaunchedEffect(state.imported) {
        if (!state.imported) return@LaunchedEffect
        // Le bouton peut ne pas être encore placé à la première image.
        repeat(5) {
            if (runCatching { saveFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(100)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScreenHeader(
                title = stringResource(if (state.isNew) R.string.editor_title_new else R.string.editor_title_edit),
                modifier = Modifier.padding(start = window.horizontalPadding - 12.dp, end = window.horizontalPadding, top = window.topPadding, bottom = 8.dp),
                navigation = { IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), onBack) },
                actions = {
                    PillButton(
                        stringResource(if (state.isNew) R.string.editor_save_and_load else R.string.action_save),
                        onSave,
                        icon = Icons.Filled.Check,
                        style = PillStyle.Primary,
                        enabled = !state.saving && !state.loading,
                        modifier = Modifier.focusRequester(saveFocus),
                    )
                },
            )
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                Box(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = window.horizontalPadding, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        SectionCard(stringResource(R.string.editor_section_source)) {
                            NexTvTextField(
                                value = state.name,
                                onValueChange = { value -> onEdit { it.copy(name = value) } },
                                label = stringResource(R.string.editor_name),
                                placeholder = stringResource(R.string.editor_name_hint),
                            )
                            // Façon d'ajouter la playlist ; sur un écran étroit (téléphone), deux par ligne.
                            val modes = buildList {
                                add(ModeChoice(LocationMode.URL, NexTvIcons.Link, R.string.editor_mode_url_short, R.string.editor_mode_url_hint))
                                add(ModeChoice(LocationMode.XTREAM, Icons.Filled.Person, R.string.editor_mode_xtream_short, R.string.editor_mode_xtream_hint))
                                if (King.available || state.mode == LocationMode.KING) {
                                    add(ModeChoice(LocationMode.KING, Icons.Filled.Star, R.string.editor_mode_king_short, R.string.editor_mode_king_hint))
                                }
                                if (Iron.available || state.mode == LocationMode.IRON) {
                                    add(ModeChoice(LocationMode.IRON, Icons.Filled.Star, R.string.editor_mode_iron_short, R.string.editor_mode_king_hint))
                                }
                                if (Atlas.available || state.mode == LocationMode.ATLAS) {
                                    add(ModeChoice(LocationMode.ATLAS, Icons.Filled.Star, R.string.editor_mode_atlas_short, R.string.editor_mode_king_hint))
                                }
                                add(ModeChoice(LocationMode.FILE, NexTvIcons.Folder, R.string.editor_mode_file_short, R.string.editor_mode_file_hint))
                            }
                            val perRow = if (window.widthDp < 600 && modes.size > 3) 2 else modes.size
                            for (row in modes.chunked(perRow)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    for (choice in row) {
                                        ChoiceTile(
                                            icon = choice.icon,
                                            title = stringResource(choice.title),
                                            subtitle = stringResource(choice.hint),
                                            selected = state.mode == choice.mode,
                                            onClick = { onEdit { it.withMode(choice.mode) } },
                                        )
                                    }
                                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            when (state.mode) {
                                LocationMode.URL -> AddressField(
                                    value = state.url,
                                    onValueChange = { value -> onEdit { it.copy(url = value) } },
                                    label = stringResource(R.string.editor_url),
                                    error = errorText(SourceInputField.LOCATION),
                                    help = stringResource(R.string.editor_url_help),
                                )
                                LocationMode.XTREAM -> XtreamFields(
                                    state = state,
                                    onEdit = onEdit,
                                    serverError = errorText(SourceInputField.LOCATION),
                                    usernameMissing = state.errors.containsKey(SourceInputField.USERNAME),
                                )
                                LocationMode.KING, LocationMode.IRON -> KingFields(
                                    help = stringResource(if (state.mode == LocationMode.IRON) R.string.editor_iron_help else R.string.editor_king_help),
                                    state = state,
                                    onEdit = onEdit,
                                    usernameMissing = state.errors.containsKey(SourceInputField.USERNAME),
                                )
                                LocationMode.ATLAS -> AtlasFields(
                                    state = state,
                                    onEdit = onEdit,
                                    onActivate = onActivate,
                                    usernameMissing = state.errors.containsKey(SourceInputField.USERNAME),
                                )
                                LocationMode.FILE -> DocumentField(
                                    document = state.document,
                                    persisted = state.documentPersisted,
                                    error = errorText(SourceInputField.LOCATION),
                                    help = stringResource(R.string.editor_file_help),
                                    onPick = onPick,
                                )
                            }
                        }

                        if (state.mode == LocationMode.URL) {
                            SectionCard(
                                stringResource(R.string.editor_section_credentials),
                                subtitle = stringResource(
                                    if (state.hasStoredCredentials && !state.removeStoredCredentials) {
                                        R.string.editor_credentials_stored
                                    } else {
                                        R.string.editor_credentials_help
                                    },
                                ),
                                icon = Icons.Filled.Lock,
                            ) {
                                CredentialsFields(state, onEdit, errorText(SourceInputField.USERNAME))
                                UserAgentFields(state, onEdit, errorText(SourceInputField.USER_AGENT))
                            }
                        }
                        if (state.mode == LocationMode.XTREAM || state.mode.provider != null) {
                            SectionCard(stringResource(R.string.editor_section_connection), icon = Icons.Filled.Lock) {
                                UserAgentFields(state, onEdit, errorText(SourceInputField.USER_AGENT))
                            }
                        }
                        // King, Iron : serveurs de secours intégrés, rien à saisir.
                        if (state.mode != LocationMode.FILE && state.mode.provider == null) {
                            SectionCard(
                                stringResource(R.string.editor_section_mirrors),
                                subtitle = stringResource(R.string.editor_mirrors_help),
                                icon = NexTvIcons.Cloud,
                            ) {
                                MirrorFields(state, onEdit, errorText(SourceInputField.MIRRORS))
                            }
                        }

                        PillButton(
                            stringResource(if (state.isNew) R.string.editor_save_and_load else R.string.action_save),
                            onSave,
                            icon = Icons.Filled.Check,
                            style = PillStyle.Primary,
                            enabled = !state.saving,
                            modifier = Modifier.align(Alignment.End).padding(bottom = 24.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Serveurs de secours : un champ par serveur, avec « Retirer », et « Ajouter un serveur » qui ouvre un champ
 * vide. Ajouter un serveur ne fait jamais retaper les autres.
 */
@Composable
private fun MirrorFields(state: EditorState, onEdit: ((EditorState) -> EditorState) -> Unit, error: String?) {
    // Sans serveur enregistré, un champ vide est proposé d'office.
    val entries = state.mirrors.ifEmpty { listOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.forEachIndexed { index, value ->
            key(index) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexTvTextField(
                        value = value,
                        onValueChange = { text -> onEdit { it.copy(mirrors = it.mirrors.ifEmpty { listOf("") }.withIndex().map { (i, old) -> if (i == index) text else old }) } },
                        label = stringResource(R.string.editor_mirror_n, index + 1),
                        placeholder = "http://serveur2.com:8080",
                        error = error.takeIf { index == entries.lastIndex },
                        keyboardType = KeyboardType.Uri,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.mirrors.isNotEmpty()) {
                        PillButton(
                            stringResource(R.string.editor_mirror_remove),
                            { onEdit { it.copy(mirrors = it.mirrors.filterIndexed { i, _ -> i != index }) } },
                            icon = Icons.Filled.Close,
                            style = PillStyle.Ghost,
                        )
                    }
                }
            }
        }
        PillButton(
            stringResource(R.string.editor_mirror_add),
            { onEdit { it.copy(mirrors = it.mirrors.ifEmpty { listOf("") } + "") } },
            icon = Icons.Filled.Add,
        )
    }
}

private enum class UserAgentChoice { AUTO, VLC, BROWSER, CUSTOM }

/** Identité annoncée au serveur : automatique, VLC, navigateur, ou saisie libre. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserAgentFields(state: EditorState, onEdit: ((EditorState) -> EditorState) -> Unit, error: String?) {
    val choice = when {
        state.customUserAgent -> UserAgentChoice.CUSTOM
        state.userAgent.isBlank() -> UserAgentChoice.AUTO
        state.userAgent == UserAgents.VLC -> UserAgentChoice.VLC
        state.userAgent == UserAgents.BROWSER -> UserAgentChoice.BROWSER
        else -> UserAgentChoice.CUSTOM
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.editor_user_agent), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UserAgentChoice.entries.forEach { option ->
                val label = when (option) {
                    UserAgentChoice.AUTO -> R.string.editor_user_agent_auto
                    UserAgentChoice.VLC -> R.string.editor_user_agent_vlc
                    UserAgentChoice.BROWSER -> R.string.editor_user_agent_browser
                    UserAgentChoice.CUSTOM -> R.string.editor_user_agent_custom
                }
                ChoiceChip(stringResource(label), selected = option == choice) {
                    onEdit {
                        when (option) {
                            UserAgentChoice.AUTO -> it.copy(userAgent = "", customUserAgent = false)
                            UserAgentChoice.VLC -> it.copy(userAgent = UserAgents.VLC, customUserAgent = false)
                            UserAgentChoice.BROWSER -> it.copy(userAgent = UserAgents.BROWSER, customUserAgent = false)
                            UserAgentChoice.CUSTOM -> it.copy(customUserAgent = true)
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.editor_user_agent_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (choice == UserAgentChoice.CUSTOM) {
            NexTvTextField(
                value = state.userAgent,
                onValueChange = { value -> onEdit { it.copy(userAgent = value) } },
                label = stringResource(R.string.editor_user_agent_custom_field),
                error = error,
            )
        }
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        selected = selected,
        focusScale = 1.05f,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
    }
}

/**
 * Adresse avec son début écrit d'office (« http://www. ») et, dessous, le choix de ce début : « https:// »,
 * sans « www. », ou aucun (adresse tapée en entier).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddressField(value: String, onValueChange: (String) -> Unit, label: String, error: String?, help: String) {
    var prefix by rememberSaveable { mutableStateOf(AddressPrefix.of(value) ?: if (value.isBlank()) AddressPrefix.DEFAULT else "") }
    NexTvTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        error = error,
        help = help,
        keyboardType = KeyboardType.Uri,
        addressPrefix = prefix,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        AddressPrefix.CHOICES.forEach { choice ->
            ChoiceChip(choice.ifEmpty { stringResource(R.string.editor_address_start_none) }, selected = choice == prefix) {
                // Ce qui est déjà tapé reste, avec le nouveau début.
                val typed = AddressPrefix.typed(value, prefix)
                prefix = choice
                onValueChange(AddressPrefix.full(typed, choice))
            }
        }
    }
}

/** Compte Xtream Codes : adresse du serveur, identifiant et mot de passe. */
@Composable
private fun XtreamFields(
    state: EditorState,
    onEdit: ((EditorState) -> EditorState) -> Unit,
    serverError: String?,
    usernameMissing: Boolean,
) {
    AddressField(
        value = state.server,
        onValueChange = { value -> onEdit { it.copy(server = value) } },
        label = stringResource(R.string.editor_xtream_server),
        error = serverError,
        help = stringResource(R.string.editor_xtream_server_help),
    )
    NexTvTextField(
        value = state.xtreamUsername,
        onValueChange = { value -> onEdit { it.copy(xtreamUsername = value) } },
        label = stringResource(R.string.editor_xtream_username),
        error = if (usernameMissing) stringResource(R.string.editor_xtream_username_missing) else null,
    )
    NexTvTextField(
        value = state.xtreamPassword,
        onValueChange = { value -> onEdit { it.copy(xtreamPassword = value) } },
        // Toujours en clair : on voit ce qu'on tape à la télécommande.
        label = stringResource(R.string.editor_password),
    )
}

/**
 * Compte Atlas : un code d'activation (converti en identifiant et mot de passe par le panneau du fournisseur, comme
 * l'application Atlas), ou directement l'identifiant et le mot de passe. Les serveurs sont dans l'application.
 */
@Composable
private fun AtlasFields(
    state: EditorState,
    onEdit: ((EditorState) -> EditorState) -> Unit,
    onActivate: () -> Unit,
    usernameMissing: Boolean,
) {
    Text(
        stringResource(R.string.editor_atlas_help),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Conversion d'un code : seulement si cette version connaît l'adresse du panneau (secrets de la CI).
    if (Atlas.canActivate) {
        NexTvTextField(
            value = state.atlasCode,
            onValueChange = { value -> onEdit { it.copy(atlasCode = value, activationError = null) } },
            label = stringResource(R.string.editor_atlas_code),
            error = state.activationError,
        )
        PillButton(
            text = stringResource(if (state.activating) R.string.editor_atlas_activating else R.string.editor_atlas_activate),
            onClick = onActivate,
            enabled = !state.activating && state.atlasCode.isNotBlank(),
            style = PillStyle.Primary,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.editor_atlas_or),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    NexTvTextField(
        value = state.xtreamUsername,
        onValueChange = { value -> onEdit { it.copy(xtreamUsername = value) } },
        label = stringResource(R.string.editor_xtream_username),
        error = if (usernameMissing) stringResource(R.string.editor_xtream_username_missing) else null,
    )
    NexTvTextField(
        value = state.xtreamPassword,
        onValueChange = { value -> onEdit { it.copy(xtreamPassword = value) } },
        // Toujours en clair : on voit ce qu'on tape à la télécommande.
        label = stringResource(R.string.editor_password),
    )
}

private class ModeChoice(val mode: LocationMode, val icon: ImageVector, val title: Int, val hint: Int)

/** Compte King ou Iron : identifiant et mot de passe seulement, les serveurs sont dans l'application. */
@Composable
private fun KingFields(help: String, state: EditorState, onEdit: ((EditorState) -> EditorState) -> Unit, usernameMissing: Boolean) {
    Text(
        help,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    NexTvTextField(
        value = state.xtreamUsername,
        onValueChange = { value -> onEdit { it.copy(xtreamUsername = value) } },
        label = stringResource(R.string.editor_xtream_username),
        error = if (usernameMissing) stringResource(R.string.editor_xtream_username_missing) else null,
    )
    NexTvTextField(
        value = state.xtreamPassword,
        onValueChange = { value -> onEdit { it.copy(xtreamPassword = value) } },
        // Toujours en clair : on voit ce qu'on tape à la télécommande.
        label = stringResource(R.string.editor_password),
    )
}

@Composable
private fun CredentialsFields(state: EditorState, onEdit: ((EditorState) -> EditorState) -> Unit, usernameError: String?) {
    NexTvTextField(
        value = state.username,
        onValueChange = { value -> onEdit { it.copy(username = value) } },
        label = stringResource(R.string.editor_username),
        error = usernameError,
    )
    NexTvTextField(
        value = state.password,
        onValueChange = { value -> onEdit { it.copy(password = value) } },
        // Toujours en clair : on voit ce qu'on tape à la télécommande.
        label = stringResource(R.string.editor_password),
    )
    if (state.hasStoredCredentials) {
        CheckRow(stringResource(R.string.editor_credentials_remove), state.removeStoredCredentials) { checked ->
            onEdit { it.copy(removeStoredCredentials = checked, username = "", password = "") }
        }
    }
}

@Composable
private fun DocumentField(
    document: SourceLocation.LocalDocument?,
    persisted: Boolean,
    error: String?,
    help: String,
    onPick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FocusSurface(
            onClick = onPick,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusScale = 1.01f,
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(NexTvIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        document?.let { it.displayName ?: stringResource(R.string.location_local_file) }
                            ?: stringResource(R.string.editor_no_file),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.editor_pick_file), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        when {
            error != null -> Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            document != null && !persisted ->
                Text(stringResource(R.string.editor_file_not_persisted), color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Carte de section du formulaire. */
@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (icon != null) Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

/** Grande tuile de choix exclusif. */
@Composable
private fun RowScope.ChoiceTile(
    icon: ImageVector,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        selected = selected,
        focusScale = 1.03f,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

/** Champ de saisie aux couleurs de l'application. */
@Composable
fun NexTvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    help: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
    /**
     * Adresse : ce début (« http://www. ») est affiché d'office devant le texte tapé, sans en faire partie
     * (voir [AddressPrefix]) ; [value] et [onValueChange] portent l'adresse complète. `null` : champ ordinaire.
     */
    addressPrefix: String? = null,
) {
    val typedOf: (String) -> String = if (addressPrefix != null) { full -> AddressPrefix.typed(full, addressPrefix) } else { text -> text }
    val fullOf: (String) -> String = if (addressPrefix != null) { typed -> AddressPrefix.full(typed, addressPrefix) } else { text -> text }
    // Texte tapé et curseur. Une valeur donnée de l'extérieur (adresse d'une playlist existante) met le
    // curseur à la fin : la saisie la complète au lieu de s'écrire devant.
    var field by remember { mutableStateOf(typedOf(value).let { TextFieldValue(it, TextRange(it.length)) }) }
    val shown = if (fullOf(field.text) == value) field else typedOf(value).let { TextFieldValue(it, TextRange(it.length)) }
    RemoteTextField(modifier.fillMaxWidth()) { fieldModifier, interactionSource ->
        OutlinedTextField(
            value = shown,
            onValueChange = { new ->
                field = new
                val full = fullOf(new.text)
                if (full != value) onValueChange(full)
            },
            label = { Text(label) },
            placeholder = placeholder?.let { text -> @Composable { Text(text) } },
            singleLine = true,
            isError = error != null,
            supportingText = (error ?: help)?.let { text -> @Composable { Text(text) } },
            keyboardOptions = fieldKeyboardOptions(keyboardType),
            visualTransformation = when {
                addressPrefix == null -> visualTransformation
                // Adresse venue d'ailleurs, sans ce début (import) : affichée telle quelle, comme elle sera lue.
                fullOf(shown.text) != value -> VisualTransformation.None
                else -> PrefixTransformation(AddressPrefix.shown(shown.text, addressPrefix))
            },
            trailingIcon = trailing,
            shape = MaterialTheme.shapes.medium,
            colors = nexTvTextFieldColors(),
            interactionSource = interactionSource,
            modifier = fieldModifier.fillMaxWidth().openKeyboardOnOk(),
        )
    }
}

@Composable
fun nexTvTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedBorderColor = Color.Transparent,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    FocusSurface(
        onClick = { onChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        focusScale = 1f,
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, end = 12.dp))
        }
    }
}

/** Option activable : toute la ligne prend le focus et bascule l'interrupteur (télécommande). */
@Composable
fun ToggleRow(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    FocusSurface(
        onClick = { onChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        focusedColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        focusScale = 1f,
        enabled = enabled,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(start = 16.dp))
        }
    }
}
