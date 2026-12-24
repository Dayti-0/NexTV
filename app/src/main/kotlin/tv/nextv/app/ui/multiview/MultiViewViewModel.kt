package tv.nextv.app.ui.multiview

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.nextv.app.AppContainer
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.data.db.providerId
import tv.nextv.app.player.PlaybackRequest
import tv.nextv.app.player.smallMemoryDevice
import tv.nextv.app.player.toStream
import tv.nextv.app.ui.player.channelStart
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamFormat
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.model.StreamSupport

/** Un écran du multi-écran : la chaîne qu'il montre. */
data class MultiTile(
    /** Chaîne choisie (ligne des listes), rouverte telle quelle en plein écran normal en quittant le multi-écran. */
    val rowId: Long,
    val title: String = "",
    val logoUrl: String? = null,
    /** Programme en cours (guide). */
    val programme: String? = null,
    /** Aucune version de la chaîne ne s'ouvre. */
    val failed: Boolean = false,
    /** Chaîne en cours d'ouverture, ou qui attend la suite du flux : rond de chargement. */
    val loading: Boolean = false,
)

/** Catégorie du choix d'une chaîne : favoris, dernières regardées ([recent]), ou catégorie de chaînes ([group] `null` : sans catégorie). */
data class PickerCategory(val favorites: Boolean, val group: String?, val count: Int, val recent: Boolean = false)

/** Choix d'une chaîne pour un écran ([target] `null` : nouvel écran). */
data class MultiPicker(
    val target: Int?,
    val categories: List<PickerCategory> = emptyList(),
    val category: PickerCategory? = null,
    val channels: List<ChannelListRow> = emptyList(),
    val loading: Boolean = true,
)

data class MultiViewUi(
    val tiles: List<MultiTile> = emptyList(),
    /** Écran sélectionné à la télécommande (son écouté). */
    val focused: Int = 0,
    /** Écran agrandi en plein écran, `null` : écran scindé. */
    val fullscreen: Int? = null,
    /** Écran dont on entend le son. */
    val audible: Int = 0,
    val picker: MultiPicker? = null,
) {
    /** Un écran de plus possible (ajouté par le menu, touche Menu). */
    val canAdd: Boolean get() = tiles.size < MAX_TILES

    companion object {
        const val MAX_TILES = 5
    }
}

/**
 * Multi-écran (options du lecteur › « Multi-écran ») : jusqu'à [MultiViewUi.MAX_TILES] directs en même temps, pour un
 * abonnement qui accepte plusieurs lectures. Chaque écran a son propre lecteur, sa propre connexion ; on n'entend que
 * celui qui est sélectionné. OK l'agrandit en plein écran (le même lecteur, rien ne se rouvre), Retour revient à l'écran
 * scindé.
 *
 * Chaque écran lit la chaîne en HD au plus (quatre images Full HD à décoder en même temps dépassent ce que savent faire
 * une Fire TV ou la box), et passe à une version plus faible quand la sienne ne s'ouvre pas.
 */
@OptIn(UnstableApi::class)
class MultiViewViewModel(private val container: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val dao = container.channelDao
    private val factory = container.playerFactory
    private val mutableState = MutableStateFlow(MultiViewUi())
    val state: StateFlow<MultiViewUi> = mutableState.asStateFlow()

    /** Lecteur de chaque écran, dans l'ordre des écrans (`null` : pas encore créé). */
    private val mutablePlayers = MutableStateFlow<List<ExoPlayer?>>(emptyList())
    val players: StateFlow<List<ExoPlayer?>> = mutablePlayers.asStateFlow()

    private val tiles = mutableListOf<TilePlayer>()
    private var sourceId: Long? = null

    /** Arrêt programmé choisi dans les options du lecteur : il vaut aussi pour le multi-écran. */
    val sleepAt: MutableStateFlow<Long?> = container.sleepAt

    /** Écrans en lecture (faux : appli passée en arrière-plan, connexions rendues). */
    private var running = true
    private var released = false
    private val small = smallMemoryDevice(container.appContext)

    /** Un écran : son lecteur et les versions de sa chaîne, de la meilleure permise à la plus faible. */
    private inner class TilePlayer(var rowId: Long) {
        var player: ExoPlayer? = null
        var versions: List<Long> = emptyList()
        var version = 0
        var retries = 0

        /** Première image de l'ouverture en cours (`elapsedRealtime`), `null` tant qu'elle n'a rien joué. */
        var playingSince: Long? = null

        /** Ouverture ou relance en cours (une seule à la fois par écran, voir [launchFor]). */
        var job: Job? = null

        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val player = player ?: return
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                interrupted()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Un direct n'a pas de fin : le serveur a fermé la connexion (l'image restait figée, sans erreur).
                when (playbackState) {
                    Player.STATE_ENDED -> interrupted()
                    Player.STATE_BUFFERING -> setLoading(this@TilePlayer, true)
                    Player.STATE_READY -> setLoading(this@TilePlayer, false)
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && playingSince == null) playingSince = SystemClock.elapsedRealtime()
            }
        }

        private fun interrupted() {
            // Une autre chaîne s'ouvre déjà sur cet écran : la coupure de l'ancienne ne compte pas.
            if (job?.isActive == true) return
            launchFor(this) { recover(this) }
        }
    }

    init {
        container.playerOpened()
        container.playerActive(true)
        val first = handle.get<Long>(ARG_CHANNEL_ID)
        viewModelScope.launch {
            if (first != null) {
                sourceId = dao.get(first)?.sourceId
                add(first)
                // « Multi-écran » choisi pour regarder une autre chaîne à côté : son choix s'ouvre tout de suite
                // (Retour le referme, la chaîne de départ reste seule).
                openPicker(null)
            }
        }
        // Programme en cours de chaque écran : relu toutes les minutes.
        viewModelScope.launch {
            while (true) {
                delay(PROGRAMME_REFRESH_MILLIS)
                refreshTitles()
            }
        }
    }

    // --- Écrans ---------------------------------------------------------------------------------------------------

    /** Ajoute un écran sur la chaîne [rowId] (sélectionné, et donc écouté). */
    fun add(rowId: Long) {
        if (tiles.size >= MultiViewUi.MAX_TILES) return
        val tile = TilePlayer(rowId)
        tiles += tile
        val index = tiles.lastIndex
        mutableState.update { it.copy(tiles = it.tiles + MultiTile(rowId), focused = index, audible = index) }
        publishPlayers()
        launchFor(tile) { open(tile) }
    }

    /** Change la chaîne de l'écran [index]. */
    fun replace(index: Int, rowId: Long) {
        val tile = tiles.getOrNull(index) ?: return
        tile.rowId = rowId
        mutableState.update { ui -> ui.copy(tiles = ui.tiles.mapIndexed { i, t -> if (i == index) MultiTile(rowId) else t }, focused = index, audible = index) }
        launchFor(tile) { open(tile) }
    }

    /** Retire l'écran [index] (il en reste toujours un). */
    fun remove(index: Int) {
        if (tiles.size <= 1) return
        val tile = tiles.getOrNull(index) ?: return
        close(tile)
        tiles.removeAt(index)
        mutableState.update { ui ->
            val left = ui.tiles.filterIndexed { i, _ -> i != index }
            val focused = index.coerceAtMost(left.lastIndex)
            ui.copy(tiles = left, focused = focused, audible = focused, fullscreen = null)
        }
        publishPlayers()
        applyVolumes()
    }

    /** Sélection posée sur l'écran [index] : il devient celui qu'on entend. */
    fun focus(index: Int) {
        mutableState.update { ui ->
            val tile = index.coerceIn(0, (ui.tiles.size - 1).coerceAtLeast(0))
            ui.copy(focused = tile, audible = tile)
        }
        applyVolumes()
    }

    /** OK sur un écran : il passe en plein écran (même lecteur, l'image continue). */
    fun enlarge(index: Int) {
        if (index !in tiles.indices) return
        mutableState.update { it.copy(fullscreen = index, focused = index, audible = index) }
        applyVolumes()
    }

    /** Retour depuis le plein écran : l'écran scindé revient, sélection sur l'écran qui était agrandi. */
    fun shrink() {
        mutableState.update { it.copy(fullscreen = null) }
    }

    /** Chaîne de l'écran sélectionné (ou écouté), ouverte dans le lecteur normal en quittant le multi-écran. */
    fun selectedRow(): Long? {
        val ui = mutableState.value
        return (ui.tiles.getOrNull(ui.focused) ?: ui.tiles.getOrNull(ui.audible) ?: ui.tiles.firstOrNull())?.rowId
    }

    private fun applyVolumes() {
        val audible = mutableState.value.let { it.fullscreen ?: it.audible }
        tiles.forEachIndexed { index, tile -> tile.player?.volume = if (index == audible) 1f else 0f }
    }

    private fun publishPlayers() {
        mutablePlayers.value = tiles.map { it.player }
    }

    /** Nom, logo et programme de l'écran [tile] (à sa place du moment : un écran d'avant a pu être retiré entre-temps). */
    private suspend fun describe(tile: TilePlayer) {
        val rowId = tile.rowId
        val row = runCatching { dao.channelRowsById(listOf(rowId), System.currentTimeMillis()).firstOrNull() }.getOrNull()
        val name = row?.title ?: dao.get(rowId)?.name.orEmpty()
        val index = tiles.indexOf(tile)
        mutableState.update { ui ->
            ui.copy(
                tiles = ui.tiles.mapIndexed { i, t ->
                    if (i == index && t.rowId == rowId) t.copy(title = name, logoUrl = row?.logoUrl, programme = row?.nowTitle) else t
                },
            )
        }
    }

    private suspend fun refreshTitles() {
        tiles.toList().forEach { describe(it) }
    }

    // --- Lecture --------------------------------------------------------------------------------------------------

    /**
     * Lance [work] pour [tile], à la place de ce qu'il faisait : deux ouvertures en même temps pouvaient finir dans le
     * désordre (mauvaise chaîne à l'image), ou ouvrir un lecteur pour un écran déjà retiré.
     */
    private fun launchFor(tile: TilePlayer, work: suspend () -> Unit) {
        tile.job?.cancel()
        tile.job = viewModelScope.launch { work() }
    }

    /** Ouvre la chaîne de [tile] depuis sa première version (lecteur créé au premier passage). */
    private suspend fun open(tile: TilePlayer) {
        if (released) return
        setFailed(tile, false)
        setLoading(tile, true)
        describe(tile)
        tile.versions = versionsOf(tile.rowId)
        tile.version = 0
        tile.retries = 0
        if (running) play(tile)
    }

    /**
     * Versions à essayer, la première d'abord : celle par laquelle le lecteur normal ouvrirait la chaîne (même qualité
     * retenue, même son), ramenée à la HD au plus ; puis les autres, de la meilleure à la plus faible.
     */
    private suspend fun versionsOf(rowId: Long): List<Long> {
        val listed = dao.get(rowId) ?: return emptyList()
        if (listed.kind != ContentKind.LIVE.name) return listOf(listed.id)
        val primary = if (listed.variantKey.isNotEmpty()) dao.primaryOf(listed.sourceId, listed.variantKey) ?: listed else listed
        val start = runCatching { channelStart(container, listed, primary, isLive = true) }.getOrNull() ?: return listOf(listed.id)
        if (start.options.size <= 1) return listOf(start.startId)
        val rank = { id: Long -> StreamQuality.rankOf(start.options.firstOrNull { it.channelId == id }?.quality) }
        val byQuality = start.options.sortedByDescending { StreamQuality.rankOf(it.quality) }.map { it.channelId }
        val allowed = byQuality.filter { rank(it) <= MAX_RANK }.ifEmpty { byQuality.takeLast(1) }
        val first = start.startId.takeIf { rank(it) <= MAX_RANK } ?: allowed.first()
        // Versions notées en panne : en dernier.
        val ordered = (listOf(first) + allowed.filter { it != first }).sortedBy { it in start.broken }
        return ordered + byQuality.filter { it !in ordered }
    }

    private suspend fun play(tile: TilePlayer) {
        val id = tile.versions.getOrNull(tile.version) ?: return setFailed(tile, true)
        val channel = dao.get(id) ?: return next(tile)
        val stream = channel.toStream()
        if (stream.support == StreamSupport.UNSUPPORTED || stream.format == StreamFormat.UDP) return next(tile)
        val sources = container.sourceRepository
        val source = sources.getSource(channel.providerId)
        val request = PlaybackRequest(
            stream = stream,
            userAgent = source?.userAgent,
            credentials = sources.credentialsFor(channel.providerId),
            credentialsOrigin = (source?.location as? SourceLocation.Remote)?.url,
        )
        if (released || !running) return
        val player = tile.player ?: createPlayer().also {
            it.addListener(tile.listener)
            tile.player = it
            publishPlayers()
        }
        tile.playingSince = null
        player.setMediaSource(factory.mediaSource(request))
        player.playWhenReady = true
        player.prepare()
        applyVolumes()
    }

    /**
     * Lecteur d'un écran : le son n'est pas pris au système (chaque écran en prendrait la main et mettrait les autres
     * en pause) ; petite mémoire tampon sur un appareil d'environ 1 Go.
     */
    private suspend fun createPlayer(): ExoPlayer = factory.create(
        preferredDecoders = container.settings.preferredDecoders.first(),
        preview = true,
        liveBuffer = factory.liveLoadControl(preview = small),
    )

    /**
     * Flux coupé ou en erreur : relancé une fois, puis version plus faible, puis écran « indisponible ». Les essais ne
     * repartent de zéro que si le flux a tenu [STABLE_MILLIS] : sur un abonnement à une seule lecture, deux écrans se
     * coupaient sinon l'un l'autre sans fin.
     */
    private suspend fun recover(tile: TilePlayer) {
        setLoading(tile, true)
        val playedSince = tile.playingSince
        if (playedSince != null && SystemClock.elapsedRealtime() - playedSince >= STABLE_MILLIS) tile.retries = 0
        if (tile.retries < RETRIES) {
            tile.retries++
            delay(RETRY_DELAY_MILLIS)
            if (running) play(tile)
        } else {
            next(tile)
        }
    }

    private suspend fun next(tile: TilePlayer) {
        tile.retries = 0
        tile.version++
        if (tile.version < tile.versions.size) play(tile) else setFailed(tile, true)
    }

    private fun setFailed(tile: TilePlayer, failed: Boolean) {
        val index = tiles.indexOf(tile)
        if (index < 0) return
        if (failed) tile.player?.stop()
        mutableState.update { ui ->
            ui.copy(tiles = ui.tiles.mapIndexed { i, t -> if (i == index) t.copy(failed = failed, loading = t.loading && !failed) else t })
        }
    }

    private fun setLoading(tile: TilePlayer, loading: Boolean) {
        val index = tiles.indexOf(tile)
        val shown = mutableState.value.tiles.getOrNull(index) ?: return
        if (shown.loading == loading) return
        mutableState.update { ui -> ui.copy(tiles = ui.tiles.mapIndexed { i, t -> if (i == index) t.copy(loading = loading) else t }) }
    }

    /** OK sur un écran « indisponible » : nouvel essai. */
    fun retry(index: Int) {
        val tile = tiles.getOrNull(index) ?: return
        launchFor(tile) { open(tile) }
    }

    /** Appli passée en arrière-plan (touche Accueil, veille) : connexions rendues au fournisseur. */
    fun pause() {
        if (!running || released) return
        running = false
        tiles.forEach {
            it.job?.cancel()
            it.player?.stop()
        }
        container.playerActive(false)
    }

    /** Retour dans l'appli : chaque écran reprend le direct. */
    fun resume() {
        if (running || released) return
        running = true
        container.playerActive(true)
        tiles.forEach { tile -> launchFor(tile) { open(tile) } }
    }

    // --- Choix d'une chaîne ---------------------------------------------------------------------------------------

    /** Ouvre le choix d'une chaîne pour l'écran [target] (`null` : nouvel écran). */
    fun openPicker(target: Int?) {
        if (target == null && !mutableState.value.canAdd) return
        mutableState.update { it.copy(picker = MultiPicker(target)) }
        viewModelScope.launch {
            val id = sourceId ?: container.settings.activePlaylistId.first() ?: return@launch
            val now = System.currentTimeMillis()
            val favorites = runCatching { dao.observeFavoriteChannels(id, now).first() }.getOrDefault(emptyList())
            val recents = recentChannels(id, now)
            val groups = runCatching { dao.observeLiveGroups(id).first() }.getOrDefault(emptyList())
            val categories = buildList {
                if (favorites.isNotEmpty()) add(PickerCategory(favorites = true, group = null, count = favorites.size))
                if (recents.isNotEmpty()) add(PickerCategory(favorites = false, group = null, count = recents.size, recent = true))
                groups.forEach { add(PickerCategory(favorites = false, group = it.title, count = it.count)) }
            }
            val first = categories.firstOrNull()
            // Favoris et dernières regardées : déjà lus.
            val known = when {
                first?.favorites == true -> favorites
                first?.recent == true -> recents
                else -> null
            }
            mutableState.update { ui ->
                ui.picker?.takeIf { it.target == target }?.let { picker ->
                    ui.copy(picker = picker.copy(categories = categories, category = first, channels = known.orEmpty(), loading = first != null && known == null))
                } ?: ui
            }
            if (first != null && known == null) loadCategory(first)
        }
    }

    fun chooseCategory(category: PickerCategory) {
        val picker = mutableState.value.picker ?: return
        if (picker.category == category) return
        mutableState.update { it.copy(picker = picker.copy(category = category, channels = emptyList(), loading = true)) }
        viewModelScope.launch { loadCategory(category) }
    }

    /** Dernières chaînes regardées, la plus récente d'abord, sans celles déjà à l'écran. */
    private suspend fun recentChannels(sourceId: Long, now: Long): List<ChannelListRow> = runCatching {
        val shown = tiles.toList().mapNotNull { tile ->
            dao.get(tile.rowId)?.let { row -> (if (row.variantKey.isNotEmpty()) dao.primaryOf(row.sourceId, row.variantKey) else null) ?: row }?.itemKey
        }
        val keys = container.settings.recentChannels(sourceId).first() - shown.toSet()
        if (keys.isEmpty()) emptyList() else dao.observeChannelsByKey(sourceId, keys, now).first().sortedBy { keys.indexOf(it.itemKey) }
    }.getOrDefault(emptyList())

    private suspend fun loadCategory(category: PickerCategory) {
        val id = sourceId ?: container.settings.activePlaylistId.first() ?: return
        val now = System.currentTimeMillis()
        val channels = runCatching {
            when {
                category.favorites -> dao.observeFavoriteChannels(id, now).first()
                category.recent -> recentChannels(id, now)
                else -> dao.channelRow(id, category.group.orEmpty(), now, PICKER_LIMIT)
            }
        }.getOrDefault(emptyList())
        mutableState.update { ui ->
            val picker = ui.picker?.takeIf { it.category == category } ?: return@update ui
            ui.copy(picker = picker.copy(channels = channels, loading = false))
        }
    }

    /** Chaîne choisie : nouvel écran, ou nouvelle chaîne de l'écran visé. */
    fun pick(rowId: Long) {
        val picker = mutableState.value.picker ?: return
        mutableState.update { it.copy(picker = null) }
        if (picker.target == null) add(rowId) else replace(picker.target, rowId)
    }

    fun closePicker() {
        mutableState.update { it.copy(picker = null) }
    }

    // --- Fin ------------------------------------------------------------------------------------------------------

    /** Écran retiré ou multi-écran quitté : plus rien ne s'ouvre pour lui, son lecteur et sa connexion sont rendus. */
    private fun close(tile: TilePlayer) {
        tile.job?.cancel()
        tile.player?.let {
            it.removeListener(tile.listener)
            it.stop()
            it.release()
        }
        tile.player = null
    }

    override fun onCleared() {
        released = true
        tiles.forEach(::close)
        tiles.clear()
        if (running) container.playerActive(false)
        container.playerClosed()
    }

    companion object {
        const val ARG_CHANNEL_ID = "channelId"

        /** Qualité la plus haute lue dans un écran : HD (voir la classe). */
        private val MAX_RANK = StreamQuality.HD.rank
        private const val RETRIES = 1
        private const val RETRY_DELAY_MILLIS = 2_000L

        /** Un flux qui a tenu ce temps marchait : sa coupure est relancée comme la première. */
        private const val STABLE_MILLIS = 15_000L
        private const val PROGRAMME_REFRESH_MILLIS = 60_000L
        private const val PICKER_LIMIT = 500
    }
}

