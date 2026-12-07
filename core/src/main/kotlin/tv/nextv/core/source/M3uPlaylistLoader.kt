package tv.nextv.core.source

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.nextv.core.catalog.ChannelLineup
import tv.nextv.core.catalog.InternetRadios
import tv.nextv.core.catalog.ContentClassifier
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.catalog.VodCategories
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.error.SourceError
import tv.nextv.core.error.SourceException
import tv.nextv.core.io.DetectedContent
import tv.nextv.core.io.LoadProgress
import tv.nextv.core.io.LoadStep
import tv.nextv.core.io.ProgressListener
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.io.ContentSniffer
import tv.nextv.core.io.OpenRequest
import tv.nextv.core.io.OpenedContent
import tv.nextv.core.io.Streams
import tv.nextv.core.io.TextCharsets
import tv.nextv.core.m3u.LineTooLongException
import tv.nextv.core.m3u.M3uEntry
import tv.nextv.core.m3u.M3uParser
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind as ModelContentKind
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceType
import tv.nextv.core.model.SourceWarning
import tv.nextv.core.model.StreamFormat
import tv.nextv.core.model.StreamSupport
import tv.nextv.core.net.RequestPurpose
import tv.nextv.core.stream.StreamUrlInspector
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.coroutineContext

/**
 * Chargeur des playlists M3U / M3U8, distantes ou locales.
 *
 * Le contenu reçu est vérifié avant analyse : une page HTML, une réponse JSON ou un fichier
 * binaire produisent une erreur explicite. Si une URL distante désigne directement un flux
 * (manifeste HLS, `video/mp2t`…), la source est traitée comme une chaîne unique.
 */
class M3uPlaylistLoader(
    private val opener: ContentOpener,
    private val parser: M3uParser = M3uParser(),
    private val limits: ContentLimits = ContentLimits.PLAYLIST,
    private val usesProxy: (RequestPurpose) -> Boolean = { false },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Ajoute les radios Internet ([InternetRadios]) aux chaînes en direct d'une playlist qui en a. */
    private val internetRadios: Boolean = false,
    /**
     * DNS de secours ([tv.nextv.core.net.HttpClientProvider.rescueDns]) : vrai si un autre DNS donne une autre adresse à
     * ce serveur (il est alors retenu pour lui). Bloquant.
     */
    private val rescueDns: (host: String) -> Boolean = { false },
) : PlaylistLoader {

    override val type = SourceType.M3U

    /**
     * Charge la playlist depuis son adresse, puis, si ce serveur ne répond pas, depuis chacun de ses
     * serveurs de secours ([PlaylistSource.mirrors]). En cas d'échec partout, l'erreur du premier
     * serveur est signalée.
     */
    override suspend fun load(source: PlaylistSource, credentials: Credentials?, progress: ProgressListener?): LoadedPlaylist =
        withContext(ioDispatcher) {
            var firstError: SourceException? = null
            for (location in Mirrors.locations(source.location, source.mirrors)) {
                try {
                    return@withContext loadOrRescue(source, location, credentials, progress)
                } catch (e: SourceException) {
                    if (!Mirrors.isServerProblem(e.error)) throw e
                    if (firstError == null) firstError = e
                }
            }
            throw checkNotNull(firstError)
        }

    /**
     * [loadFrom] ; serveur qui ne donne rien de lisible (injoignable, page de blocage à la place de la playlist) : un autre
     * DNS qui le donne à une autre adresse ([rescueDns] ; « j'ai changé le DNS, ça a fonctionné direct », 7/12/2026), et la
     * playlist y est redemandée une fois.
     */
    private suspend fun loadOrRescue(
        source: PlaylistSource,
        location: SourceLocation,
        credentials: Credentials?,
        progress: ProgressListener?,
    ): LoadedPlaylist = try {
        loadFrom(source, location, credentials, progress)
    } catch (e: SourceException) {
        val host = (location as? SourceLocation.Remote)?.url?.toHttpUrlOrNull()?.host
        if (host == null || !Mirrors.isServerProblem(e.error) || !rescueDns(host)) throw e
        loadFrom(source, location, credentials, progress)
    }

    private suspend fun loadFrom(
        source: PlaylistSource,
        location: SourceLocation,
        credentials: Credentials?,
        progress: ProgressListener?,
    ): LoadedPlaylist {
        val context = coroutineContext
        val request = OpenRequest(RequestPurpose.PLAYLIST, credentials, userAgent = source.userAgent)
        progress?.onProgress(LoadProgress(LoadStep.PLAYLIST, 0, null))
        return opener.open(location, request).use { content ->
            ContentPipeline.mapReadErrors(usesProxy(RequestPurpose.PLAYLIST)) {
                read(source, location, content, progress) { context.ensureActive() }
            }.copy(userAgent = content.userAgent)
        }
    }

    private fun read(
        source: PlaylistSource,
        location: SourceLocation,
        content: OpenedContent,
        progress: ProgressListener?,
        checkCancelled: () -> Unit,
    ): LoadedPlaylist {
        val remote = location as? SourceLocation.Remote
        if (remote != null && ContentSniffer.isMediaContentType(content.contentType)) {
            return singleStream(source, remote, formatFromContentType(content.contentType))
        }

        val total = content.contentLength
        val input = ContentPipeline.prepare(content, limits, progress?.let { listener ->
            { bytes: Long -> listener.onProgress(LoadProgress(LoadStep.PLAYLIST, bytes, total)) }
        })
        val head = Streams.peek(input, ContentSniffer.SNIFF_SIZE)
        val charset = TextCharsets.detect(head, content.contentType)
        when (ContentSniffer.sniff(head, charset)) {
            DetectedContent.EMPTY -> throw SourceException(SourceError.EmptyContent)
            DetectedContent.HTML -> throw SourceException(SourceError.HtmlInsteadOfContent)
            DetectedContent.XML, DetectedContent.JSON, DetectedContent.BINARY -> throw SourceException(SourceError.NotAPlaylist)
            DetectedContent.MEDIA -> return singleStream(source, remote ?: throw SourceException(SourceError.NotAPlaylist), StreamFormat.PROGRESSIVE)
            DetectedContent.TEXT -> Unit
        }

        val decoder = charset.charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        // Chaque entrée est convertie dès sa lecture : la liste des entrées brutes n'existe jamais.
        val base = content.effectiveUrl
        val channels = ArrayList<Channel>()
        val strings = HashMap<String, String>()
        val groupQualities = HashMap<String, StreamQuality?>()
        var unsupported = false
        val playlist = try {
            parser.parse(InputStreamReader(input, decoder), checkCancelled) { entry, headerSeen ->
                // Sans en-tête ni #EXTINF, seule une liste d'URL absolues est acceptée : un fichier texte
                // quelconque ne doit pas devenir une liste de « chaînes ».
                if (!headerSeen && !entry.hasExtInf && "://" !in entry.url) return@parse
                val channel = toChannel(channels.size, entry, base, strings, groupQualities)
                if (channel.stream.support == StreamSupport.UNSUPPORTED) unsupported = true
                channels += channel
            }
        } catch (e: LineTooLongException) {
            throw SourceException(SourceError.NotAPlaylist, e)
        }

        if (playlist.isHlsMedia) {
            return singleStream(source, remote ?: throw SourceException(SourceError.NotAPlaylist), StreamFormat.HLS)
        }
        if (channels.isEmpty()) {
            throw SourceException(if (playlist.hasHeader) SourceError.NoChannels else SourceError.NotAPlaylist)
        }
        if (internetRadios && channels.any { it.kind == ModelContentKind.LIVE }) {
            // Radios de la playlist (sans catégorie, ou dans une catégorie de radios) : leurs noms écartent les radios
            // françaises qu'elle a déjà ; et elles reçoivent le vrai logo des radios connues, à la place de l'image de la
            // playlist (souvent un simple drapeau : SkyRock FM). Les autres chaînes sans image le reçoivent aussi.
            val radios = channels.filter { channel ->
                channel.kind == ModelContentKind.LIVE &&
                    (channel.groupTitle.isNullOrBlank() || channel.groupTitle!!.contains("radio", ignoreCase = true) || RADIO_NAME.containsMatchIn(channel.name) ||
                        channel.name.contains("hotmix", ignoreCase = true))
            }
            val radioSet = radios.toHashSet()
            for (index in channels.indices) {
                val channel = channels[index]
                if (channel.kind != ModelContentKind.LIVE || (!channel.logoUrl.isNullOrBlank() && channel !in radioSet)) continue
                InternetRadios.logoFor(channel.name)?.let { channels[index] = channel.copy(logoUrl = it) }
            }
            channels += InternetRadios.channels(channels.size, radios.map { it.name })
        }
        channels.trimToSize()

        val warnings = buildSet {
            if (playlist.truncated) add(SourceWarning.TRUNCATED)
            if (unsupported) add(SourceWarning.UNSUPPORTED_STREAMS)
        }
        // Versions d'une chaîne écrites différemment d'une qualité à l'autre (« … TV IDF » et « … IDF ») : regroupées.
        // Même chaîne écrite autrement selon la qualité (« BFMTV » / « BFM TV », « Cinéfrisson » / « Cine+Frisson ») : regroupée.
        // Versions « Double audio » ou « Dolby Digital » d'une chaîne : ouvertes avant la version au son ordinaire.
        val grouped = LiveVariants.preferBetterAudio(ChannelLineup.mergeVersions(LiveVariants.unify(channels)))
        // Ordre rangé (TNT, Canal+, cinéma…), catégorie par thème et nom propre de chaque chaîne, utilisés quand les
        // chaînes sont rassemblées (réglages).
        val arrangements = ChannelLineup.arrange(grouped)
        val arranged = if (arrangements.isEmpty()) {
            grouped
        } else {
            grouped.map { channel ->
                arrangements[channel.position]?.let { channel.copy(lineup = it.lineup, theme = it.theme, niceTitle = it.name, french = it.french) } ?: channel
            }
        }
        return LoadedPlaylist(arranged, playlist.epgUrls, warnings)
    }

    /** @param strings textes déjà rencontrés (groupes…) : une seule copie en mémoire pour des milliers d'entrées. */
    private fun toChannel(
        position: Int,
        entry: M3uEntry,
        baseUrl: String?,
        strings: MutableMap<String, String>,
        groupQualities: MutableMap<String, StreamQuality?>,
    ): Channel {
        val stream = StreamUrlInspector.inspect(entry.url, baseUrl, entry.headers, entry.drmProtected)
        val attributes = entry.attributes
        val name = entry.title
            ?: attributes["tvg-name"]?.takeIf { it.isNotBlank() }
            ?: stream.url.substringBefore('?').trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: "#${position + 1}"
        val classified = ContentClassifier.classify(name, stream.url, entry.group, attributes)
        // Chaîne au nom écrit avec des points (« FR:Canal.Cinema.QHD ») : lu avec des espaces, comme les autres.
        val readable = if (classified.kind == ModelContentKind.LIVE) LiveVariants.readableName(name) else name
        val classification = if (readable == name) classified else ContentClassifier.classify(readable, stream.url, entry.group, attributes)
        val live = classification.kind == ModelContentKind.LIVE
        val quality = if (live) QualityParser.parse(readable) else null
        // Chaîne « événement » qui écrit le programme du moment dans son nom (« DAZN FR 14|  Venise vs. Sassuolo | … ») : clé
        // tirée de son créneau, la même chaque jour.
        val slot = if (live) LiveVariants.eventSlot(readable) else null
        val variantKey = slot?.let { QualityParser.parse(it).variantKey } ?: quality?.variantKey
        // Radios « ICI » (ex-France Bleu) : jamais rassemblées avec l'édition régionale de France 3 du même nom.
        val key = variantKey?.let { LiveVariants.key(it, radio = ChannelLineup.mayHoldRadios(entry.group)) }.orEmpty()
        return Channel(
            position = position,
            name = if (live) readable else name,
            stream = stream,
            // Films et séries : nom propre de la catégorie (« SC FICTION | HORREUR » → « Science-fiction et horreur »).
            groupTitle = (if (live) entry.group else VodCategories.properName(entry.group))?.let { strings.getOrPut(it) { it } },
            logoUrl = attributes["tvg-logo"]?.takeIf { it.isNotBlank() }?.let { resolveLogo(it, baseUrl) },
            tvgId = attributes["tvg-id"]?.takeIf { it.isNotBlank() },
            tvgName = attributes["tvg-name"]?.takeIf { it.isNotBlank() },
            channelNumber = attributes["tvg-chno"]?.takeIf { it.isNotBlank() },
            kind = classification.kind,
            title = slot?.let { LiveVariants.eventTitle(readable) } ?: quality?.baseName ?: classification.title,
            // Séparateur de la playlist (« ▀▄ FR ▀▄ CANAL+ ▄▀ ») : jamais une version de la chaîne qu'il annonce.
            variantKey = if (live && ChannelLineup.isSeparator(name)) LiveVariants.separatorKey(key) else key,
            quality = if (live) quality?.quality else vodQuality(name, entry.group, groupQualities),
            year = classification.year,
            episode = classification.episode,
            audio = quality?.audioRank ?: 0,
            // Films et séries d'autres pays (arabes, turcs…) : masqués par « Contenus français seulement ».
            french = live || VodCategories.isFrench(entry.group),
        )
    }

    /**
     * Qualité d'un film ou d'un épisode : celle de son nom (« Avatar 4K »), sinon celle de sa catégorie
     * (« FILMS 4K »). Elle est seulement affichée : le titre et le regroupement n'en dépendent pas.
     */
    private fun vodQuality(name: String, group: String?, groupQualities: MutableMap<String, StreamQuality?>): StreamQuality? =
        QualityParser.parse(name).quality ?: group?.let {
            // Catégorie sans qualité : retenue aussi (« null »), pour ne pas la relire à chaque entrée.
            if (it !in groupQualities) groupQualities[it] = QualityParser.parse(it).quality?.takeIf { q -> q != StreamQuality.LOW }
            groupQualities[it]
        }

    private fun resolveLogo(logo: String, baseUrl: String?): String? {
        // Cas courant : URL absolue HTTP(S) sans espace, utilisable telle quelle (analyse complète évitée).
        if ((logo.startsWith("https://", ignoreCase = true) || logo.startsWith("http://", ignoreCase = true)) && logo.none { it.isWhitespace() }) {
            return logo
        }
        val inspected = StreamUrlInspector.inspect(logo, baseUrl)
        return inspected.url.takeIf { inspected.support == StreamSupport.SUPPORTED }
    }

    private fun singleStream(source: PlaylistSource, location: SourceLocation.Remote, format: StreamFormat): LoadedPlaylist {
        val stream = StreamUrlInspector.inspect(location.url, baseUrl = null)
        val channel = Channel(
            position = 0,
            name = source.name,
            stream = if (stream.format == StreamFormat.UNKNOWN) stream.copy(format = format) else stream,
            variantKey = QualityParser.parse(source.name).variantKey,
        )
        return LoadedPlaylist(listOf(channel), warnings = setOf(SourceWarning.SINGLE_STREAM))
    }

    private fun formatFromContentType(contentType: String?): StreamFormat {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return when (mime) {
            "application/dash+xml" -> StreamFormat.DASH
            "application/vnd.ms-sstr+xml" -> StreamFormat.SMOOTH_STREAMING
            else -> StreamFormat.PROGRESSIVE
        }
    }
}

/** Nom d'une radio de la playlist (« RFM RADIO », « SkyRock FM »). */
private val RADIO_NAME = Regex("""\b(radio|fm)\b""", RegexOption.IGNORE_CASE)
