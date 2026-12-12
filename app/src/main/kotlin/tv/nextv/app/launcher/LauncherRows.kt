package tv.nextv.app.launcher

import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import tv.nextv.app.AppContainer
import tv.nextv.app.ui.football.FootballMatch
import tv.nextv.app.ui.football.FootballMatchesFeed
import tv.nextv.core.model.ContentKind

/**
 * Rangées de l'accueil du lanceur NixTV Home (`tv.nixtv.launcher`) : chaînes favorites avec leur programme, matchs en
 * direct, dernières chaînes regardées, « Reprendre ». Contrat : `docs/CONTRAT-NIXTV.md` du dépôt du lanceur, lu par
 * [LauncherRowsProvider].
 *
 * Seulement des noms, titres, horaires, l'avancement, des images servies par NixTV et un identifiant opaque
 * (« chaine:12 », « film:34 », « episode:56 ») : jamais d'adresse de flux, d'identifiant ni d'adresse de logo (celles
 * d'une playlist Xtream contiennent souvent le compte).
 */
class LauncherRows(private val container: AppContainer) {

    /** Une ligne du fournisseur, dans l'ordre de [COLUMNS]. */
    data class Row(
        val id: Long,
        val kind: String,
        val title: String,
        val subtitle: String? = null,
        val description: String? = null,
        val next: String? = null,
        val image: String? = null,
        val backdrop: String? = null,
        val startMs: Long? = null,
        val endMs: Long? = null,
        val positionMs: Long? = null,
        val durationMs: Long? = null,
        val target: String,
        /**
         * Adresse locale de l'aperçu vidéo (contrat version 2) : chaînes favorites, dernières chaînes, et chaîne d'un match
         * en direct (3.0.69).
         */
        val preview: String? = null,
    ) {
        fun values(): Array<Any?> = arrayOf(id, kind, title, subtitle, description, next, image, backdrop, startMs, endMs, positionMs, durationMs, target, preview)
    }

    /** Matchs du calcul de la section Foot (relu seulement tant que le lanceur demande ses rangées). */
    private val matches = MutableStateFlow<List<FootballMatch>>(emptyList())
    val liveMatches: StateFlow<List<FootballMatch>> get() = matches

    /** Matchs donnés tels quels, sans calcul (tests). */
    @androidx.annotation.VisibleForTesting
    internal fun showMatches(list: List<FootballMatch>) {
        matches.value = list
    }

    @Volatile private var askedAt = 0L
    private var liveJob: Job? = null

    /** Chaînes favorites (meilleure version de chacune), avec le programme en cours et le suivant du guide. */
    suspend fun channels(now: Long = System.currentTimeMillis()): List<Row> {
        val sourceId = container.settings.activePlaylistId.first() ?: return emptyList()
        val favorites = container.channelDao.observeFavoriteChannels(sourceId, now).first().distinctBy { it.itemKey }.take(MAX_ROWS)
        return favorites.map { channelRow(it, now) }
    }

    /**
     * Chaînes regardées dernièrement dans NixTV (contrat version 3), la plus récente en premier, sans les favorites
     * (déjà dans leur rangée) : comme la catégorie « Récentes » de NixTV.
     */
    suspend fun recent(now: Long = System.currentTimeMillis()): List<Row> {
        val sourceId = container.settings.activePlaylistId.first() ?: return emptyList()
        return recentChannels(sourceId, now).map { channelRow(it, now) }
    }

    private suspend fun recentChannels(sourceId: Long, now: Long): List<tv.nextv.app.data.db.ChannelListRow> {
        val favorites = container.favoriteDao.observeKeys(sourceId, ContentKind.LIVE.name).first().toSet()
        val keys = container.settings.recentChannels(sourceId).first().filter { it !in favorites }.take(MAX_RECENT)
        if (keys.isEmpty()) return emptyList()
        return container.channelDao.observeChannelsByKey(sourceId, keys, now).first()
            .distinctBy { it.itemKey }.sortedBy { keys.indexOf(it.itemKey) }
    }

    /** Carte d'une chaîne : programme en cours et suivant du guide, logo, image du programme, aperçu vidéo. */
    private suspend fun channelRow(channel: tv.nextv.app.data.db.ChannelListRow, now: Long): Row {
        val programmes = runCatching { container.programmeDao.upcoming(channel.id, now, 2) }.getOrDefault(emptyList())
        val current = programmes.firstOrNull { it.startMillis <= now && it.stopMillis > now }
        val following = programmes.firstOrNull { it.startMillis > now }
        return Row(
            id = channel.id,
            kind = KIND_CHANNEL,
            title = channel.title,
            subtitle = current?.title,
            description = current?.description?.takeIf { it.isNotBlank() },
            next = following?.title,
            image = channel.logoUrl?.takeIf(::isImageAddress)?.let { imageUri(IMAGE_LOGO, channel.id) },
            // Image du programme en cours donnée par le guide, en grand dans le lanceur.
            backdrop = current?.takeIf { it.imageUrl?.let(::isImageAddress) == true }?.let { imageUri(IMAGE_PROGRAMME, it.id) },
            startMs = current?.startMillis,
            endMs = current?.stopMillis,
            target = "$KIND_CHANNEL:${channel.id}",
            preview = previewOf(channel.id),
        )
    }

    /** Aperçu vidéo de la chaîne : relayé par NixTV, jamais l'adresse du flux (`null` si le flux ne s'y prête pas). */
    private suspend fun previewOf(channelId: Long): String? {
        val entity = runCatching { container.channelDao.get(channelId) }.getOrNull() ?: return null
        val preview = container.launcherPreview
        return if (preview.canPreview(entity)) preview.addressOf(channelId) else null
    }

    /** Films et épisodes commencés (et épisode suivant d'une série à commencer), du plus récent au plus ancien. */
    suspend fun resume(): List<Row> {
        val sourceId = container.settings.activePlaylistId.first() ?: return emptyList()
        val rows = (
            container.progress.observeAll(sourceId, ContentKind.MOVIE.name).first() +
                container.progress.observeAll(sourceId, ContentKind.SERIES.name).first()
            ).sortedByDescending { it.updatedAt }
        if (rows.isEmpty()) return emptyList()
        // Titre retiré par le fournisseur : rien à reprendre (comme « Reprendre la lecture » de l'accueil).
        val present = rows.map { it.channelId }.distinct().chunked(SQL_VARIABLES).flatMap { container.channelDao.identities(it) }.associateBy { it.id }
        return rows.filter { row -> present[row.channelId]?.let { it.sourceId == row.sourceId && it.itemKey == row.itemKey } == true }
            .take(MAX_ROWS)
            .map { row ->
                val episode = row.kind == ContentKind.SERIES.name
                // Fiche TMDB déjà lue par la fiche du film ou de la série (cache seulement : pas de réseau ici).
                val details = tmdbDetails(row.itemKey)
                Row(
                    id = row.channelId,
                    kind = if (episode) KIND_EPISODE else KIND_MOVIE,
                    title = row.title,
                    subtitle = if (episode) row.episodeLabel?.let(::episodeLabel) else movieSubtitle(details?.year, details?.rating),
                    description = details?.overview?.takeIf { it.isNotBlank() },
                    image = (row.logoUrl ?: details?.posterUrl)?.takeIf(::isImageAddress)?.let { imageUri(IMAGE_POSTER, row.channelId) },
                    backdrop = details?.backdropUrl?.takeIf(::isImageAddress)?.let { imageUri(IMAGE_BACKDROP, row.channelId) },
                    positionMs = row.positionMs,
                    durationMs = row.durationMs,
                    target = "${if (episode) KIND_EPISODE else KIND_MOVIE}:${row.channelId}",
                )
            }
    }

    /**
     * Matchs en direct ou qui commencent dans moins de [SOON_MILLIS], diffusés par une chaîne de la playlist, avec l'aperçu
     * vidéo de la chaîne que la carte ouvre (3.0.69, demande du 12/12/2026 : l'aperçu ne marchait que sur les chaînes
     * favorites). Le calcul (réseau : calendrier d'ESPN) tourne à part ; ici, seulement le dernier résultat.
     */
    suspend fun live(now: Long = System.currentTimeMillis()): List<Row> = liveRowsOf(matches.value, now).map { row ->
        row.copy(preview = row.target.removePrefix("$KIND_CHANNEL:").toLongOrNull()?.let { previewOf(it) })
    }

    /**
     * Le lanceur affiche son accueil : le calcul des matchs tourne (ou repart) jusqu'à [LIVE_IDLE_MILLIS] après sa
     * dernière demande, jamais pendant une lecture dans NixTV (la Fire TV a peu de mémoire).
     */
    @Synchronized
    fun asked() {
        askedAt = SystemClock.elapsedRealtime()
        if (liveJob?.isActive == true) return
        liveJob = container.applicationScope.launch {
            val feed = launch {
                combine(container.settings.activePlaylistId, container.settings.footballSection, ::Pair).distinctUntilChanged()
                    .collectLatest { (sourceId, football) ->
                        if (sourceId == null || !football) {
                            matches.value = emptyList()
                            return@collectLatest
                        }
                        kotlinx.coroutines.coroutineScope {
                            FootballMatchesFeed(container, sourceId, this, horizonMillis = FootballMatchesFeed.LIVE_HORIZON_MILLIS).state
                                .collect { state -> if (!state.loading) matches.value = state.matches }
                        }
                    }
            }
            while (SystemClock.elapsedRealtime() - askedAt < LIVE_IDLE_MILLIS && !container.playbackActive.value) delay(LIVE_CHECK_MILLIS)
            feed.cancel()
        }
    }

    /**
     * Prévient le lanceur (`notifyChange`) après un changement : favori, reprise, playlist ou guide relus, matchs, et
     * à chaque changement de programme d'une chaîne favorite. Il regroupe lui-même les notifications rapprochées.
     */
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start() {
        container.applicationScope.launch {
            container.settings.activePlaylistId.distinctUntilChanged().collectLatest { sourceId ->
                notifyLauncher()
                if (sourceId == null) return@collectLatest
                merge(
                    container.favoriteDao.observeKeys(sourceId, ContentKind.LIVE.name).distinctUntilChanged().drop(1).map { },
                    // Chaîne regardée : la rangée « Dernières chaînes » change.
                    container.settings.recentChannels(sourceId).map { it.take(MAX_RECENT + MAX_ROWS) }.distinctUntilChanged().drop(1).map { },
                    container.progress.observeAll(sourceId, ContentKind.MOVIE.name).map(::progressSignature).distinctUntilChanged().drop(1).map { },
                    container.progress.observeAll(sourceId, ContentKind.SERIES.name).map(::progressSignature).distinctUntilChanged().drop(1).map { },
                    container.playlistStore.observeSource(sourceId)
                        .map { it?.status?.lastSuccessAtMillis to it?.status?.epg?.lastSuccessAtMillis }.distinctUntilChanged().drop(1).map { },
                    matches.map { list -> list.map { Triple(it.key, it.score, it.channels.map { c -> c.id }) } }.distinctUntilChanged().drop(1).map { },
                    programmeChanges(sourceId),
                )
                    .debounce(NOTIFY_DEBOUNCE_MILLIS)
                    .collect { notifyLauncher() }
            }
        }
    }

    /** Un signal à la fin du programme en cours de chaque chaîne du lanceur (au plus tard toutes les 30 min). */
    private fun programmeChanges(sourceId: Long) = flow {
        while (true) {
            val now = System.currentTimeMillis()
            val shown = runCatching { container.channelDao.observeFavoriteChannels(sourceId, now).first() }.getOrDefault(emptyList()) +
                runCatching { recentChannels(sourceId, now) }.getOrDefault(emptyList())
            val nextEnd = shown.mapNotNull { it.nowStop }.filter { it > now }.minOrNull()
            delay(((nextEnd ?: (now + PROGRAMME_CHECK_MILLIS)) - now + 1_000).coerceIn(MIN_PROGRAMME_WAIT_MILLIS, PROGRAMME_CHECK_MILLIS))
            emit(Unit)
        }
    }

    private fun notifyLauncher() {
        try {
            container.appContext.contentResolver.notifyChange(BASE_URI, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            container.logger.warn("Lanceur", "notification impossible", e)
        }
    }

    private suspend fun tmdbDetails(itemKey: String) =
        runCatching { container.tmdbDao.get(tv.nextv.app.data.db.METADATA_CACHE_PREFIX + itemKey) }.getOrNull()?.takeIf { it.found }

    /** Reprise du film ou de l'épisode [id] (numéro de ligne), dans la playlist active. */
    private suspend fun progressOf(id: Long) =
        container.settings.activePlaylistId.first()?.let { source -> container.progress.all(source).firstOrNull { it.channelId == id } }

    /** Adresse d'origine de l'image `image/<type>/<numéro>` (jamais donnée au lanceur : ses octets seulement). */
    suspend fun imageAddress(type: String, id: Long): String? {
        val url = when (type) {
            IMAGE_LOGO -> container.channelDao.get(id)?.logoUrl
            IMAGE_POSTER -> {
                val progress = progressOf(id)
                progress?.logoUrl ?: progress?.let { tmdbDetails(it.itemKey)?.posterUrl } ?: container.channelDao.get(id)?.logoUrl
            }
            IMAGE_BACKDROP -> progressOf(id)?.let { tmdbDetails(it.itemKey)?.backdropUrl }
            IMAGE_PROGRAMME -> container.programmeDao.imageUrl(id)
            else -> null
        }
        return url?.takeIf(::isImageAddress)
    }

    companion object {
        const val AUTHORITY = "tv.nextv.app.launcher"
        val BASE_URI: Uri = Uri.parse("content://$AUTHORITY")

        /** Version du contrat : 3 = rangée `recent` (chaînes regardées dernièrement), 8/12/2026. */
        const val VERSION = 3

        val COLUMNS = arrayOf(
            "_id", "kind", "title", "subtitle", "description", "next", "image", "backdrop",
            "start_ms", "end_ms", "position_ms", "duration_ms", "target", "preview",
        )

        const val KIND_CHANNEL = "chaine"
        const val KIND_MOVIE = "film"
        const val KIND_EPISODE = "episode"
        const val KIND_MATCH = "match"

        const val IMAGE_LOGO = "logo"
        const val IMAGE_POSTER = "affiche"
        const val IMAGE_BACKDROP = "fond"
        const val IMAGE_PROGRAMME = "programme"

        /** Pas plus de cartes par rangée (le lanceur n'en lit pas davantage). */
        const val MAX_ROWS = 20

        /** Dernières chaînes regardées données au lanceur. */
        const val MAX_RECENT = 10

        /** Un match est proposé un peu avant son coup d'envoi. */
        const val SOON_MILLIS = 30 * 60_000L

        private const val LIVE_IDLE_MILLIS = 10 * 60_000L
        private const val LIVE_CHECK_MILLIS = 30_000L
        private const val NOTIFY_DEBOUNCE_MILLIS = 1_000L
        private const val PROGRAMME_CHECK_MILLIS = 30 * 60_000L
        private const val MIN_PROGRAMME_WAIT_MILLIS = 30_000L
        private const val SQL_VARIABLES = 500

        fun imageUri(type: String, id: Long): String = "content://$AUTHORITY/image/$type/$id"

        /** Adresse d'image que NixTV sait télécharger (http ou https) ; elle n'est jamais donnée telle quelle. */
        fun isImageAddress(url: String): Boolean = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

        /** « 2024 · ★ 7,1 » (ce qui est connu). */
        fun movieSubtitle(year: Int?, rating: Double?): String? = listOfNotNull(
            year?.toString(),
            rating?.takeIf { it > 0 }?.let { "★ " + String.format(java.util.Locale.FRANCE, "%.1f", it) },
        ).joinToString(" · ").ifEmpty { null }

        /** « S01E08 » → « S01 E08 ». */
        fun episodeLabel(label: String): String = Regex("^(S\\d+)\\s*(E\\d+)(.*)$", RegexOption.IGNORE_CASE).find(label.trim())
            ?.let { "${it.groupValues[1]} ${it.groupValues[2]}${it.groupValues[3]}".uppercase().trim() } ?: label

        fun liveRowsOf(matches: List<FootballMatch>, now: Long): List<Row> = matches
            .filter { it.channels.isNotEmpty() && !it.finished && it.kickoffMillis <= now + SOON_MILLIS && it.endMillis > now }
            .sortedBy { it.kickoffMillis }
            .take(MAX_ROWS)
            .map { match ->
                val channel = match.channels.first()
                val live = match.kickoffMillis <= now
                val state = when {
                    !live -> null
                    match.halfTime -> listOfNotNull(match.score, "mi-temps").joinToString(" · ")
                    else -> listOfNotNull(match.score, match.clock).joinToString(" · ").ifEmpty { null }
                }
                Row(
                    id = match.key.hashCode().toLong() and 0xffffffffL,
                    kind = KIND_MATCH,
                    title = match.label,
                    subtitle = listOfNotNull(match.competition.label, state).joinToString(" · "),
                    next = channel.name,
                    image = channel.logoUrl?.takeIf(::isImageAddress)?.let { imageUri(IMAGE_LOGO, channel.id) },
                    startMs = match.kickoffMillis,
                    endMs = match.endMillis,
                    target = "$KIND_CHANNEL:${channel.id}",
                )
            }

        /** Ce qui change une carte « Reprendre » (la position à la minute près : pas une notification par sauvegarde). */
        private fun progressSignature(rows: List<tv.nextv.app.data.progress.ProgressEntity>) =
            rows.map { Triple(it.itemKey, it.channelId, it.positionMs / 60_000) }
    }
}
