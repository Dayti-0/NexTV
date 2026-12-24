package tv.nextv.app.data.db

import tv.nextv.core.catalog.ChannelLineup
import tv.nextv.core.catalog.InternetRadios
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.model.StreamSupport

/**
 * Playlists réunies en une nouvelle (deux abonnements, « King + Atlas »). Une chaîne, un film ou une série présents chez les deux
 * fournisseurs ne s'affichent qu'une fois : les versions de l'un s'ajoutent à celles de l'autre, et le lecteur essaie l'autre
 * fournisseur avant de baisser la qualité.
 *
 * La liste réunie est une playlist comme une autre ([ChannelEntity.sourceId]), dont les lignes sont des copies de celles de ses
 * playlists ([RoomPlaylistStore.assemble]) : listes, recherche, zapping, guide et favoris n'ont rien à savoir de la réunion.
 * [ChannelEntity.originId] garde le fournisseur (compte, serveurs, replay). La première playlist est la principale : l'ordre et
 * les clés sont les siens, et à qualité égale ses versions passent d'abord.
 */
internal object CombinedPlaylists {

    /** Places réservées à chaque playlist réunie, à la suite (une playlist a 250 000 entrées au plus, voir M3uParser). */
    const val BLOCK = 1_000_000

    private const val LIVE_PREFIX = "live:"

    /** Catégories des radios que l'appli ajoute elle-même à chaque playlist. */
    private val APP_RADIOS = setOf(InternetRadios.GROUP, InternetRadios.FORMER_GROUP, InternetRadios.FRENCH_GROUP)

    /** Numéro de la copie de la ligne [id] dans la playlist réunie [listId] : même calcul que [ChannelDao.copyTitles]. */
    fun copyId(id: Long, listId: Long): Long = -(id * COPY_FACTOR + listId % COPY_FACTOR)

    /** Numéro de la ligne dont [copyId] est la copie ; elle-même si ce n'en est pas une. */
    fun originalId(copyId: Long): Long = if (copyId < 0) -copyId / COPY_FACTOR else copyId

    private const val COPY_FACTOR = 1_000L

    /** Playlist réunie : ses chaînes en direct, et le décalage de ses places dans la liste. */
    class Part(val origin: Long, val offset: Int, val live: List<LiveToCombineRow>)

    /**
     * Chaînes en direct de la liste réunie.
     *
     * @property places place de chaque ligne, par numéro de la ligne copiée ; absente : la ligne n'est pas reprise.
     * @property keys pour chaque playlist, clés stables qui changent dans la liste (la sienne → celle de la même chaîne).
     */
    class LiveList(val places: Map<Long, LivePlace>, val keys: Map<Long, Map<String, String>>)

    /** Ce qui, dans la liste réunie, diffère de la ligne copiée. */
    data class LivePlace(
        val position: Int,
        val itemKey: String,
        val variantKey: String,
        val title: String,
        val lineup: Int,
        val listOrder: Int,
        val theme: String?,
        val listGroup: String?,
        val niceTitle: String?,
        val french: Boolean,
        val isPrimary: Boolean,
        val variantCount: Int,
        val logoUrl: String?,
    ) {
        fun applyTo(row: ChannelEntity): ChannelEntity = row.copy(
            position = position,
            itemKey = itemKey,
            variantKey = variantKey,
            title = title,
            lineup = lineup,
            listOrder = listOrder,
            theme = theme,
            listGroup = listGroup,
            niceTitle = niceTitle,
            french = french,
            isPrimary = isPrimary,
            variantCount = variantCount,
            logoUrl = logoUrl,
        )
    }

    /**
     * Range ensemble les chaînes en direct des [playlists] (la principale d'abord) : la même chaîne a la même clé chez tous,
     * et la meilleure version, quel que soit son fournisseur, est celle qu'affichent les listes.
     *
     * Les radios que l'appli ajoute à chaque playlist (InternetRadios) n'y sont qu'une fois.
     *
     * @param merge réglage « Rassembler les chaînes » : mêmes règles qu'à l'enregistrement d'une playlist seule
     *   (RoomPlaylistStore.toEntity, ChannelDao.applyGrouping).
     */
    fun live(playlists: List<Part>, merge: Boolean): LiveList {
        val radios = HashSet<Pair<String?, String>>()
        val parts = playlists.map { part ->
            Part(part.origin, part.offset, part.live.filter { it.groupTitle !in APP_RADIOS || radios.add(it.groupTitle to it.name) })
        }
        // Clé de chaque ligne dans la liste : celle de la même chaîne dans une playlist précédente, sinon la sienne.
        val placed = ArrayList<List<Channel>>(parts.size)
        for (part in parts) {
            val own = part.live.map { channelOf(it, part.offset) }
            val keys = if (placed.all { it.isEmpty() }) emptyMap() else ChannelLineup.keysIn(placed.flatten(), own)
            placed += if (keys.isEmpty()) own else own.map { channel -> keys[channel.variantKey]?.let { channel.copy(variantKey = it) } ?: channel }
        }
        val arrangements = ChannelLineup.arrangeTogether(placed)

        val rows = parts.flatMapIndexed { index, part -> part.live.mapIndexed { i, row -> Placed(row, part, placed[index][i]) } }
        val versions = rows.filter { it.versionKey(merge).isNotEmpty() }.groupBy { it.versionKey(merge) }
        val best = HashSet<Long>()
        for (group in versions.values) {
            best += group.maxWith(compareBy<Placed> { it.row.qualityRank }.thenByDescending { it.position }).row.id
        }
        // Chaîne sans logo chez un fournisseur : celui de la même chaîne chez l'autre.
        val logos = HashMap<String, String>()
        for (placedRow in rows) placedRow.row.logoUrl?.let { logos.putIfAbsent(placedRow.key, it) }

        val places = HashMap<Long, LivePlace>(rows.size)
        val keys = parts.associate { it.origin to HashMap<String, String>() }
        for (placedRow in rows) {
            val row = placedRow.row
            val itemKey = if (placedRow.key.isEmpty()) row.itemKey else LIVE_PREFIX + placedRow.key
            if (itemKey != row.itemKey) keys.getValue(placedRow.part.origin)[row.itemKey] = itemKey
            val versionKey = placedRow.versionKey(merge)
            val arrangement = arrangements.getValue(placedRow.position)
            places[row.id] = LivePlace(
                position = placedRow.position,
                itemKey = itemKey,
                variantKey = versionKey,
                title = when {
                    row.baseTitle == null -> row.title
                    merge -> arrangement.name ?: row.baseTitle
                    else -> row.baseTitle
                },
                lineup = arrangement.lineup,
                listOrder = if (merge) arrangement.lineup else placedRow.position,
                theme = arrangement.theme,
                listGroup = if (merge) arrangement.theme ?: row.groupTitle else row.groupTitle,
                niceTitle = arrangement.name,
                french = arrangement.french,
                isPrimary = versionKey.isEmpty() || row.id in best,
                variantCount = versions[versionKey]?.size ?: 1,
                logoUrl = row.logoUrl ?: logos[placedRow.key]?.takeIf { placedRow.key.isNotEmpty() },
            )
        }
        return LiveList(places, keys)
    }

    /** Ligne [row] de la playlist [part], et la chaîne qu'elle est dans la liste réunie. */
    private class Placed(val row: LiveToCombineRow, val part: Part, channel: Channel) {
        val position = channel.position

        /** Clé de la chaîne, sans « live: » ; vide : chaîne sans versions. */
        val key = channel.variantKey

        /** Clé de version enregistrée : les versions de son sont à part si les chaînes ne sont pas rassemblées. */
        fun versionKey(merge: Boolean): String = if (merge) key else LiveVariants.splitKey(key, row.audio)
    }

    /** Chaîne telle que sa playlist l'a donnée à ChannelLineup : son nom à elle, et la clé des chaînes rassemblées. */
    private fun channelOf(row: LiveToCombineRow, offset: Int) = Channel(
        position = row.position + offset,
        name = row.name,
        stream = NO_STREAM,
        groupTitle = row.groupTitle,
        kind = ContentKind.LIVE,
        title = row.baseTitle ?: row.title,
        variantKey = if (row.variantKey.isEmpty()) "" else row.itemKey.removePrefix(LIVE_PREFIX),
    )

    private val NO_STREAM = StreamDescriptor("")

    /** La clé a des lignes dans plusieurs des playlists réunies. */
    fun shared(span: KeySpanRow): Boolean = span.lowest / BLOCK != span.highest / BLOCK

    private fun inMain(span: KeySpanRow): Boolean = span.lowest < BLOCK

    /** Clé que des films de la liste prennent ([to], celle de la principale), et l'année de ce film. */
    data class Adoption(val from: String, val to: String, val year: Int?)

    /**
     * Clés des films de la liste réunie, lues par ordre alphabétique ([add]) : celles que plusieurs playlists partagent, et les
     * films que l'une écrit avec leur année et l'autre sans (« À la dérive » et « À la dérive (2018) ») : même règle que
     * [MovieCopies.alignYears] pour les copies d'une playlist.
     */
    class MovieKeys {
        val shared = LinkedHashSet<String>()
        val adoptions = ArrayList<Adoption>()

        private var title: String? = null
        private val years = ArrayList<KeySpanRow>()

        fun add(span: KeySpanRow) {
            // Titre sans lettre ni chiffre : jamais regroupé (MovieCopies.groupKey).
            if (MovieCopies.isUntitled(span.itemKey)) return
            val of = span.itemKey.substringBeforeLast(':')
            if (of != title) {
                close()
                title = of
            }
            years += span
        }

        /** Dernier titre lu : à appeler une fois toutes les clés données. */
        fun close() {
            for (span in years) if (shared(span)) shared += span.itemKey
            if (years.size > 1) {
                val (undated, dated) = years.partition { yearOf(it) == null }
                val main = dated.filter(::inMain)
                val without = undated.singleOrNull()
                when {
                    without == null -> Unit
                    // Écrit sans année chez l'autre fournisseur, et une seule année chez la principale.
                    !inMain(without) -> main.singleOrNull()?.let { adopt(without, it) }
                    // Écrit sans année par la principale : le seul film de ce titre chez l'autre.
                    main.isEmpty() -> dated.singleOrNull()?.let { adopt(it, without) }
                }
            }
            years.clear()
            title = null
        }

        private fun adopt(from: KeySpanRow, to: KeySpanRow) {
            adoptions += Adoption(from.itemKey, to.itemKey, yearOf(to))
        }

        private fun yearOf(span: KeySpanRow): Int? = span.itemKey.substringAfterLast(':').toIntOrNull()
    }

    /** Copies de films ([copies], toutes celles de chaque clé) : la meilleure de chacun s'affiche. @return ce qui change. */
    fun movies(copies: List<CopyRow>): List<PrimaryUpdate> = copies.groupBy { it.itemKey }.values.flatMap { film ->
        val shown = MovieCopies.bestOf(film)
        film.mapNotNull { copy ->
            val primary = copy === shown
            PrimaryUpdate(copy.id, primary, film.size).takeIf { copy.isPrimary != primary || copy.variantCount != film.size }
        }
    }

    /**
     * Séries présentes chez plusieurs fournisseurs ([heads] : l'épisode qui représente chacune, chez chacun) : celui de la première
     * playlist la représente, avec le plus grand nombre d'épisodes annoncé. @return ce qui change.
     */
    fun series(heads: List<SeriesHeadRow>): List<PrimaryUpdate> = heads.groupBy { it.itemKey }.values.flatMap { series ->
        val shown = series.minBy { it.position }
        val episodes = series.maxOf { it.variantCount }
        series.mapNotNull { head ->
            val primary = head === shown
            val count = if (primary) episodes else head.variantCount
            PrimaryUpdate(head.id, primary, count).takeIf { head.isPrimary != primary || head.variantCount != count }
        }
    }

    /** Copie lisible par l'appli ([MovieCopies.bestOf]). */
    internal fun readable(copy: CopyRow): Boolean = copy.streamSupport != StreamSupport.UNSUPPORTED.name

    internal fun qualityRank(copy: CopyRow): Int = StreamQuality.rankOf(StreamQuality.entries.firstOrNull { it.name == copy.quality })
}
