package tv.nextv.app.ui.editor

import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.nextv.app.AppContainer
import tv.nextv.app.Atlas
import tv.nextv.app.AtlasActivation
import tv.nextv.app.R
import tv.nextv.app.IntegratedProvider
import tv.nextv.app.Iron
import tv.nextv.app.King
import tv.nextv.app.integratedProviderOf
import tv.nextv.core.error.InvalidUrlReason
import tv.nextv.core.error.SourceError
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.EpgSettings
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.CredentialsChange
import tv.nextv.core.repository.InvalidSourceInputException
import tv.nextv.core.repository.SourceInput
import tv.nextv.core.repository.SourceInputField
import tv.nextv.core.net.RequestPurpose
import tv.nextv.core.net.UserAgents
import tv.nextv.core.source.XtreamAccount

/**
 * Lien de playlist, compte Xtream Codes (serveur, identifiant, mot de passe), compte King ou Iron TV (identifiant et mot
 * de passe, serveurs intégrés à l'application) ou fichier.
 */
enum class LocationMode { URL, XTREAM, KING, IRON, ATLAS, FILE }

/** Fournisseur intégré de l'onglet (King, Iron, Atlas), `null` pour les autres façons d'ajouter une playlist. */
val LocationMode.provider: IntegratedProvider?
    get() = when (this) {
        LocationMode.KING -> King
        LocationMode.IRON -> Iron
        LocationMode.ATLAS -> Atlas
        else -> null
    }

/** Onglet d'un fournisseur intégré. */
fun IntegratedProvider.mode(): LocationMode = when (this) {
    Iron -> LocationMode.IRON
    Atlas -> LocationMode.ATLAS
    else -> LocationMode.KING
}

/** Suite à donner à l'enregistrement. */
enum class SaveOutcome {
    /** Playlist active (nouvelle ou modifiée) : la recharger avec l'écran de démarrage. */
    RELOAD,

    /** Retour à l'écran précédent (une éventuelle actualisation continue en arrière-plan). */
    CLOSE,
}

data class EditorState(
    val loading: Boolean = false,
    val sourceId: Long? = null,
    val name: String = "",
    val mode: LocationMode = LocationMode.URL,
    val url: String = "",
    val document: SourceLocation.LocalDocument? = null,
    /** Compte Xtream Codes : le lien de la playlist est construit à l'enregistrement. */
    val server: String = "",
    val xtreamUsername: String = "",
    val xtreamPassword: String = "",
    /**
     * Serveurs de secours, un par champ : en ajouter un ne touche pas aux autres (le clavier de la Fire TV
     * sélectionne tout le texte d'un champ à son ouverture, et la première lettre tapée l'effaçait).
     */
    val mirrors: List<String> = emptyList(),
    val documentPersisted: Boolean = true,
    val username: String = "",
    val password: String = "",
    val hasStoredCredentials: Boolean = false,
    val removeStoredCredentials: Boolean = false,
    val userAgent: String = "",
    /** User-Agent saisi à la main (et non automatique, VLC ou navigateur). */
    val customUserAgent: Boolean = false,
    val errors: Map<SourceInputField, SourceError> = emptyMap(),
    val saving: Boolean = false,
    val saved: SaveOutcome? = null,
    /** Prérempli par une commande adb : il ne reste qu'à confirmer. */
    val imported: Boolean = false,
    /** Onglet Atlas : code d'activation à convertir en identifiant et mot de passe. */
    val atlasCode: String = "",
    /** Conversion du code Atlas en cours. */
    val activating: Boolean = false,
    /** Message d'échec de la conversion du code Atlas (`null` : aucun). */
    val activationError: String? = null,
) {
    val isNew get() = sourceId == null
}

/** Adresse du serveur Xtream vide, ou seulement son début écrit d'office (« http://www. »). */
val EditorState.serverMissing: Boolean get() = server.isBlank() || server.trim().equals(AddressPrefix.DEFAULT, ignoreCase = true)

/** Change de mode en reprenant ce qui est déjà saisi (lien Xtream ↔ serveur et identifiants). */
fun EditorState.withMode(target: LocationMode): EditorState = when {
    target == LocationMode.XTREAM && server.isBlank() ->
        XtreamAccount.parse(url)?.let { copy(mode = target, server = it.server, xtreamUsername = it.username, xtreamPassword = it.password) }
            ?: copy(mode = target)
    // King, Iron : identifiant et mot de passe repris d'un compte Xtream ou d'un lien déjà saisis.
    target.provider != null && xtreamUsername.isBlank() ->
        XtreamAccount.parse(url)?.let { copy(mode = target, xtreamUsername = it.username, xtreamPassword = it.password) }
            ?: copy(mode = target)
    target == LocationMode.URL && url.isBlank() && mode.provider != null && xtreamUsername.isNotBlank() ->
        copy(mode = target, url = mode.provider?.playlistUrl(xtreamUsername.trim(), xtreamPassword.trim()).orEmpty())
    target == LocationMode.URL && url.isBlank() && !serverMissing ->
        copy(mode = target, url = XtreamAccount(server, xtreamUsername.trim(), xtreamPassword.trim()).playlistUrl().orEmpty())
    else -> copy(mode = target)
}

class SourceEditorViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {

    private val repository = container.sourceRepository
    private val documents = container.documentAccess
    private val pickedDocuments = mutableSetOf<SourceLocation.LocalDocument>()

    private val mutableState = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = mutableState.asStateFlow()

    init {
        val id = handle.get<Long>(ARG_SOURCE_ID)?.takeIf { it > 0 }
        if (id != null) {
            load(id)
        } else {
            container.playlistImport.getAndUpdate { null }?.let { import ->
                // Compte King, Iron ou Atlas envoyé du téléphone : il s'ouvre dans l'onglet du fournisseur.
                val provider = integratedProviderOf(import.url)
                val king = XtreamAccount.parse(import.url)?.takeIf { provider != null }
                mutableState.update {
                    it.copy(
                        name = import.name ?: provider?.defaultName ?: Uri.parse(import.url).host.orEmpty(),
                        mode = if (king != null && provider != null) provider.mode() else LocationMode.URL,
                        url = import.url,
                        xtreamUsername = king?.username.orEmpty(),
                        xtreamPassword = king?.password.orEmpty(),
                        username = import.username.orEmpty(),
                        password = import.password.orEmpty(),
                        mirrors = import.mirrors,
                        imported = true,
                    )
                }
            }
        }
    }

    private fun load(id: Long) {
        mutableState.update { it.copy(loading = true, sourceId = id) }
        viewModelScope.launch {
            // Playlist d'essai (code d'essai) : son adresse et ses identifiants ne s'affichent jamais.
            val source = repository.getSource(id)?.takeUnless { container.trials.isTrial(id) }
            if (source == null) {
                mutableState.update { it.copy(loading = false, sourceId = null) }
                return@launch
            }
            val url = (source.location as? SourceLocation.Remote)?.url
            // Lien Xtream (get.php) : affiché comme serveur, identifiant et mot de passe.
            val account = url?.let(XtreamAccount::parse)?.takeIf { !source.hasCredentials }
            mutableState.update {
                it.copy(
                    loading = false,
                    name = source.name,
                    mode = when {
                        account != null && integratedProviderOf(url) != null -> integratedProviderOf(url)!!.mode()
                        account != null -> LocationMode.XTREAM
                        url != null -> LocationMode.URL
                        else -> LocationMode.FILE
                    },
                    url = url.orEmpty(),
                    server = account?.server.orEmpty(),
                    xtreamUsername = account?.username.orEmpty(),
                    xtreamPassword = account?.password.orEmpty(),
                    mirrors = source.mirrors,
                    document = source.location as? SourceLocation.LocalDocument,
                    hasStoredCredentials = source.hasCredentials,
                    userAgent = source.userAgent.orEmpty(),
                    customUserAgent = source.userAgent.let { !it.isNullOrBlank() && it != UserAgents.VLC && it != UserAgents.BROWSER },
                )
            }
        }
    }

    fun edit(transform: (EditorState) -> EditorState) {
        mutableState.update { current -> transform(current).copy(errors = emptyMap()) }
    }

    /**
     * Onglet Atlas : convertit le code d'activation saisi en identifiant et mot de passe (panneau du fournisseur, comme
     * l'application Atlas). En cas de succès, remplit les champs ; l'utilisateur n'a plus qu'à enregistrer (le serveur
     * est intégré à l'application). Le code peut être lié au premier appareil qui l'active (ANDROID_ID).
     */
    fun activateAtlasCode() {
        val code = state.value.atlasCode.trim()
        if (code.isBlank() || state.value.activating) {
            if (code.isBlank()) mutableState.update { it.copy(activationError = container.appContext.getString(R.string.editor_atlas_code_missing)) }
            return
        }
        mutableState.update { it.copy(activating = true, activationError = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val deviceId = Settings.Secure.getString(container.appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
                AtlasActivation.activate(container.httpClients.client(RequestPurpose.PLAYLIST), code, deviceId)
            }
            mutableState.update { current ->
                when (result) {
                    is AtlasActivation.Result.Ok -> current.copy(
                        activating = false,
                        activationError = null,
                        atlasCode = "",
                        xtreamUsername = result.username,
                        xtreamPassword = result.password,
                    )
                    is AtlasActivation.Result.Failed -> current.copy(
                        activating = false,
                        activationError = result.message ?: container.appContext.getString(R.string.editor_atlas_activate_error),
                    )
                }
            }
        }
    }

    /** Document choisi avec le sélecteur du système : autorisation persistante et nom d'affichage. */
    fun onDocumentPicked(uri: Uri) {
        viewModelScope.launch {
            val (persisted, name) = withContext(Dispatchers.IO) { documents.persist(uri) to documents.displayName(uri) }
            val document = SourceLocation.LocalDocument(uri.toString(), name)
            pickedDocuments += document
            mutableState.update { state ->
                state.copy(
                    document = document,
                    documentPersisted = persisted,
                    name = state.name.ifBlank { name?.substringBeforeLast('.').orEmpty() },
                    errors = emptyMap(),
                )
            }
        }
    }

    fun save() {
        val current = state.value
        if (current.saving) return
        val location = when (current.mode) {
            LocationMode.URL -> SourceLocation.Remote(current.url)
            LocationMode.XTREAM -> {
                val problems = xtreamProblems(current)
                if (problems.isNotEmpty()) {
                    mutableState.update { it.copy(errors = problems) }
                    return
                }
                val link = XtreamAccount(current.server, current.xtreamUsername.trim(), current.xtreamPassword.trim()).playlistUrl().orEmpty()
                // Compte inchangé : lien d'origine conservé (pas de rechargement inutile).
                SourceLocation.Remote(current.url.takeIf { XtreamAccount.parse(it) == XtreamAccount.parse(link) } ?: link)
            }
            LocationMode.KING, LocationMode.IRON, LocationMode.ATLAS -> {
                val provider = current.mode.provider!!
                if (current.xtreamUsername.isBlank()) {
                    mutableState.update { it.copy(errors = mapOf(SourceInputField.USERNAME to SourceError.InvalidUrl(InvalidUrlReason.EMPTY))) }
                    return
                }
                val link = provider.playlistUrl(current.xtreamUsername.trim(), current.xtreamPassword.trim()).orEmpty()
                // Compte inchangé : lien d'origine conservé (il peut être sur un serveur de secours qui marche).
                SourceLocation.Remote(current.url.takeIf { provider.owns(it) && XtreamAccount.parse(it)?.let { a -> a.username to a.password } == XtreamAccount.parse(link)?.let { a -> a.username to a.password } } ?: link)
            }
            LocationMode.FILE -> current.document ?: SourceLocation.LocalDocument("")
        }
        val credentials = when {
            // Identifiants Xtream dans le lien : pas d'authentification HTTP en plus.
            current.mode != LocationMode.URL -> if (current.hasStoredCredentials) CredentialsChange.Remove else CredentialsChange.Keep
            current.username.isNotBlank() || current.password.isNotEmpty() ->
                CredentialsChange.Replace(Credentials(current.username.trim(), current.password))
            current.removeStoredCredentials -> CredentialsChange.Remove
            else -> CredentialsChange.Keep
        }
        val input = SourceInput(
            name = current.name.ifBlank { current.mode.provider?.defaultName ?: current.name },
            location = location,
            // Le guide des programmes est commun à toutes les playlists (xmltvfr.fr).
            epg = EpgSettings(location = null, useHeaderUrls = false),
            userAgent = current.userAgent,
            credentials = credentials,
            mirrors = when (current.mode) {
                LocationMode.FILE -> emptyList()
                // King, Iron, Atlas : les autres serveurs du fournisseur, intégrés à l'application.
                LocationMode.KING, LocationMode.IRON, LocationMode.ATLAS -> current.mode.provider!!.mirrorsFor((location as SourceLocation.Remote).url)
                else -> current.mirrors.flatMap { it.split(',', ';', ' ', '\n') }.filter { it.isNotBlank() }
            },
        )

        mutableState.update { it.copy(saving = true, errors = emptyMap()) }
        viewModelScope.launch {
            try {
                val id = current.sourceId
                val outcome = if (id == null) {
                    // Une playlist ajoutée devient la playlist active et se charge aussitôt.
                    container.settings.setActivePlaylist(repository.add(input))
                    SaveOutcome.RELOAD
                } else {
                    val changed = repository.update(id, input)
                    val active = container.settings.activePlaylistId.first()
                    when {
                        changed && id == active -> SaveOutcome.RELOAD
                        changed -> {
                            // Playlists réunies affichées, dont elle fait partie : leur liste est refaite avec elle.
                            val combined = active?.let { repository.getSource(it) }?.takeIf { id in it.members }
                            if (combined != null) container.refreshController.refresh(combined.id, due = { it.id == id })
                            else container.refreshController.refresh(id)
                            SaveOutcome.CLOSE
                        }
                        else -> SaveOutcome.CLOSE
                    }
                }
                mutableState.update { it.copy(saving = false, saved = outcome) }
            } catch (e: InvalidSourceInputException) {
                mutableState.update { state -> state.copy(saving = false, errors = e.problems.associate { it.field to it.error }) }
            }
        }
    }

    private fun xtreamProblems(state: EditorState): Map<SourceInputField, SourceError> = buildMap {
        when {
            state.serverMissing -> put(SourceInputField.LOCATION, SourceError.InvalidUrl(InvalidUrlReason.EMPTY))
            XtreamAccount.serverUrl(state.server) == null -> put(SourceInputField.LOCATION, SourceError.InvalidUrl(InvalidUrlReason.MALFORMED))
        }
        if (state.xtreamUsername.isBlank()) put(SourceInputField.USERNAME, SourceError.InvalidUrl(InvalidUrlReason.EMPTY))
    }

    override fun onCleared() {
        // Documents choisis puis abandonnés : on rend leur autorisation s'ils ne servent à aucune source.
        if (pickedDocuments.isEmpty()) return
        val picked = pickedDocuments.toList()
        container.applicationScope.launch {
            val inUse = container.playlistStore.getSources()
                .flatMap { listOfNotNull(it.location, it.epg.location) }
                .filterIsInstance<SourceLocation.LocalDocument>()
                .map { it.uri }
                .toSet()
            picked.filter { it.uri !in inUse }.forEach(documents::release)
        }
    }

    companion object {
        const val ARG_SOURCE_ID = "sourceId"
    }
}
