package tv.nextv.app.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow
import tv.nextv.core.catalog.LiveVariants
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.model.ContentKind

/*
 * Une chaîne peut exister en plusieurs versions (FHD, HD, SD…), souvent rangées dans des catégories
 * différentes. Une catégorie affiche chacune de ses chaînes (sa meilleure version dans la catégorie) ;
 * « Toutes », la recherche, le zapping et le guide n'affichent qu'une ligne par chaîne : sa meilleure
 * version hors catégories masquées. Fragments SQL partagés, la ligne examinée étant `c`.
 */

/** Films et séries déjà vus (et pas en cours) en fin de liste : clé de tri à mettre avant l'ordre de la playlist. */
private const val SEEN_LAST = "EXISTS (SELECT 1 FROM seen_titles s WHERE s.sourceId = c.sourceId AND s.itemKey = c.itemKey)"

/** Même chose pour les requêtes de séries écrites sans alias (`channels`). */
private const val SERIES_SEEN_LAST = "EXISTS (SELECT 1 FROM seen_titles s WHERE s.sourceId = channels.sourceId AND s.itemKey = channels.itemKey)"

/*
 * Filtres des réglages, rangés avec les catégories masquées (sans nouvelle table) :
 * - [HIDDEN_ITEM] : chaîne masquée avec toutes ses versions (France 3 des autres régions), par sa clé ;
 * - [HIDDEN_UHD] : versions 4K masquées (rang de qualité 5, voir StreamQuality.UHD) ;
 * - [HIDDEN_FOREIGN] : chaînes des autres pays masquées (réglage « Chaînes françaises seulement », colonne `french`).
 */
internal const val HIDDEN_ITEM = "LIVE_ITEM"
internal const val HIDDEN_UHD = "LIVE_UHD"
internal const val HIDDEN_FOREIGN = "LIVE_FOREIGN"

/** Chaînes des autres pays masquées dans les réglages. */
private const val FOREIGN_HIDDEN = "EXISTS (SELECT 1 FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = '$HIDDEN_FOREIGN')"

/** 4K masquée dans les réglages. */
private const val UHD_HIDDEN = "EXISTS (SELECT 1 FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = '$HIDDEN_UHD')"

/**
 * `c` : ni chaîne masquée par les réglages, ni version 4K masquée, ni chaîne d'un autre pays masquée. La section Foot
 * garde toutes les chaînes (elle place seulement celles-ci en dernier).
 */
private const val VISIBLE_VERSION =
    "c.itemKey NOT IN (SELECT h.title FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = '$HIDDEN_ITEM') " +
        "AND NOT (c.qualityRank = 5 AND $UHD_HIDDEN) AND NOT (c.french = 0 AND $FOREIGN_HIDDEN)"

/** Catégories de chaînes masquées (sous-requête). */
private const val HIDDEN_LIVE_GROUPS = "(SELECT h.title FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = 'LIVE')"

/**
 * Catégorie de `c` non masquée : ni celle de la playlist (masquée avant que les chaînes soient rassemblées, elle le
 * reste), ni celle où elle est rangée (catégorie par thème, voir ChannelEntity.listGroup).
 */
private const val GROUP_SHOWN =
    "IFNULL(c.groupTitle, '') NOT IN $HIDDEN_LIVE_GROUPS AND IFNULL(c.listGroup, '') NOT IN $HIDDEN_LIVE_GROUPS"

/** Groupe de `c` non masqué, et `c` ni masquée ni 4K masquée. */
private const val NOT_HIDDEN = "$GROUP_SHOWN AND $VISIBLE_VERSION"

/**
 * `c` : version affichée de la chaîne (favoris, chaînes récentes, guide des favoris) : la meilleure version
 * (`isPrimary`), sauf si c'est une 4K masquée dans les réglages : alors la meilleure des autres, avec son logo.
 * Une chaîne qui n'existe qu'en 4K garde sa version 4K.
 */
private const val SHOWN_VERSION =
    "c.id = (SELECT v.id FROM channels v WHERE v.sourceId = c.sourceId AND v.kind = 'LIVE' AND v.itemKey = c.itemKey " +
        "ORDER BY (v.qualityRank = 5 AND $UHD_HIDDEN), v.isPrimary DESC, v.qualityRank DESC, v.position LIMIT 1)"

/**
 * `b` : autre version visible de la même chaîne, mieux classée que `c` (qualité, puis ordre de la playlist). Chaîne
 * sans clé de version (nom fait de symboles, « FHD » seul) : aucune, sans rien parcourir (`c.variantKey`, vu une fois
 * pour toutes ; vu sur `b`, chacune parcourait tous les films et séries, qui n'ont pas de clé).
 */
private const val BETTER_VERSION =
    "b.sourceId = c.sourceId AND b.kind = 'LIVE' AND b.variantKey = c.variantKey AND c.variantKey != '' " +
        "AND (b.qualityRank > c.qualityRank OR (b.qualityRank = c.qualityRank AND b.position < c.position)) " +
        "AND NOT (b.qualityRank = 5 AND $UHD_HIDDEN)"

/**
 * `c` : meilleure version de la chaîne dans sa catégorie (celle où elle est rangée). Chaînes rassemblées : ses versions
 * viennent de plusieurs catégories de la playlist, celles des catégories masquées ne comptent pas.
 */
private const val BEST_IN_GROUP =
    "NOT EXISTS (SELECT 1 FROM channels b WHERE $BETTER_VERSION AND IFNULL(b.listGroup, '') = IFNULL(c.listGroup, '') " +
        "AND IFNULL(b.groupTitle, '') NOT IN $HIDDEN_LIVE_GROUPS)"

/** `c` : meilleure version de la chaîne hors catégories masquées. */
private const val BEST_VISIBLE =
    "NOT EXISTS (SELECT 1 FROM channels b WHERE $BETTER_VERSION " +
        "AND IFNULL(b.groupTitle, '') NOT IN $HIDDEN_LIVE_GROUPS AND IFNULL(b.listGroup, '') NOT IN $HIDDEN_LIVE_GROUPS)"

/*
 * « Rassembler les chaînes » (réglages) : activé, une chaîne n'a qu'une clé de version, celle de sa clé stable
 * (`itemKey` sans « live: »), et les listes suivent l'ordre rangé (`lineup`) ; coupé, ses versions double audio et
 * Dolby (`audio`) ont chacune leur clé et les listes suivent la playlist (`position`). `listOrder` porte l'ordre en
 * vigueur, recalculé à chaque changement du réglage (ChannelDao.applyGrouping).
 */

/** Clé de version de `channels` selon `:merge` (1 : chaînes rassemblées ; voir LiveVariants.splitKey). */
private const val GROUPED_KEY =
    "CASE WHEN :merge = 1 OR audio = 0 THEN substr(itemKey, 6) " +
        "WHEN audio = ${QualityParser.AUDIO_MULTI} THEN substr(itemKey, 6) || '${LiveVariants.MULTI_AUDIO_SUFFIX}' " +
        "ELSE substr(itemKey, 6) || '${LiveVariants.DOLBY_SUFFIX}' END"

/** Rang dans les listes de `channels` selon `:merge`. */
private const val GROUPED_ORDER = "CASE WHEN :merge = 1 THEN lineup ELSE position END"

/** Catégorie de `channels` dans les listes selon `:merge` : par thème, ou celle de la playlist. */
private const val GROUPED_LIST_GROUP = "CASE WHEN :merge = 1 THEN IFNULL(theme, groupTitle) ELSE groupTitle END"

/** Nom affiché de `channels` selon `:merge` : son nom propre, ou celui de la playlist. */
private const val GROUPED_TITLE = "CASE WHEN :merge = 1 THEN IFNULL(niceTitle, baseTitle) ELSE baseTitle END"

/** Fin du nom affiché d'une version double audio, quand les chaînes ne sont pas rassemblées. */
internal const val MULTI_AUDIO_LABEL = " (Double audio)"

/** Fin du nom affiché d'une version Dolby Digital, quand les chaînes ne sont pas rassemblées. */
internal const val DOLBY_LABEL = " (Dolby)"

/**
 * Nom affiché de la chaîne `c` : chaînes non rassemblées, une version double audio ou Dolby le dit (« CANAL+ (Dolby) »),
 * sinon on ne saurait pas la distinguer de la chaîne au son ordinaire (voir [displayTitle]).
 */
private const val LIVE_TITLE =
    "c.title || CASE WHEN c.audio = 0 OR c.variantKey = substr(c.itemKey, 6) THEN '' " +
        "WHEN c.audio = ${QualityParser.AUDIO_MULTI} THEN '$MULTI_AUDIO_LABEL' ELSE '$DOLBY_LABEL' END AS title"

/** Nom affiché d'une chaîne (lecteur), comme dans les listes ([LIVE_TITLE]). */
fun ChannelEntity.displayTitle(): String {
    val shown = title.ifBlank { name }
    if (audio == 0 || variantKey.isEmpty() || variantKey == itemKey.removePrefix("live:")) return shown
    return shown + if (audio == QualityParser.AUDIO_MULTI) MULTI_AUDIO_LABEL else DOLBY_LABEL
}

/** Jours de replay de `c` : ceux de la version qui en a le plus (toutes ne sont pas forcément enregistrées). */
private const val CATCHUP_DAYS =
    "MAX(c.catchupDays, IFNULL((SELECT MAX(v.catchupDays) FROM channels v " +
        "WHERE v.sourceId = c.sourceId AND v.variantKey = c.variantKey AND c.variantKey != ''), 0)) AS catchupDays"

/*
 * Un film peut exister en plusieurs copies (« À la dérive (Truefrench) » et « À la dérive (FR) », la même en 4K,
 * la même dans une autre catégorie) : elles ont la même clé. Une seule s'affiche : la copie choisie à l'import
 * (`isPrimary`, voir MovieCopies.best) si elle est dans la liste, sinon la première de la liste. Les autres se
 * choisissent sur la fiche du film. Un film en une seule copie est sa propre copie choisie : rien n'est cherché
 * pour lui (le cas de presque tous les films).
 */

/**
 * Catégories de films ou de séries d'autres pays (films arabes, séries turques… colonne `french`), masquées comme les
 * catégories choisies quand « Contenus français seulement » est activé. Le réglage est lu avant les chaînes : désactivé,
 * rien n'est parcouru.
 */
private const val FOREIGN_MOVIE_GROUPS =
    "SELECT IFNULL(f.groupTitle, '') FROM channels f WHERE $FOREIGN_HIDDEN AND f.sourceId = :sourceId AND f.kind = 'MOVIE' AND f.french = 0"
private const val FOREIGN_SERIES_GROUPS =
    "SELECT IFNULL(f.groupTitle, '') FROM channels f WHERE $FOREIGN_HIDDEN AND f.sourceId = :sourceId AND f.kind = 'SERIES' AND f.french = 0"
private const val FOREIGN_KIND_GROUPS =
    "SELECT IFNULL(f.groupTitle, '') FROM channels f WHERE $FOREIGN_HIDDEN AND f.sourceId = :sourceId AND f.kind = :kind AND f.french = 0"

/** Catégories de films masquées (sous-requête), avec celles d'autres pays (voir FOREIGN_MOVIE_GROUPS). */
private const val HIDDEN_MOVIE_GROUPS =
    "(SELECT h.title FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = 'MOVIE' UNION $FOREIGN_MOVIE_GROUPS)"

/** Catégories de séries masquées, avec celles d'autres pays. */
private const val HIDDEN_SERIES_GROUPS =
    "(SELECT h.title FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = 'SERIES' UNION $FOREIGN_SERIES_GROUPS)"

/** Catégories de films ou de séries ([kind]) masquées, avec celles d'autres pays. */
private const val HIDDEN_KIND_GROUPS =
    "(SELECT h.title FROM hidden_groups h WHERE h.sourceId = :sourceId AND h.kind = :kind UNION $FOREIGN_KIND_GROUPS)"

/** Catégorie du film `c` non masquée. */
private const val MOVIE_GROUP_VISIBLE = "IFNULL(c.groupTitle, '') NOT IN $HIDDEN_MOVIE_GROUPS"

/** `b` : autre copie du film `c`, affichée à sa place. */
private const val PREFERRED_COPY =
    "b.sourceId = c.sourceId AND b.kind = 'MOVIE' AND b.itemKey = c.itemKey AND (b.isPrimary = 1 OR b.position < c.position)"

/** Autre copie du film `c`, dans la même catégorie, affichée à sa place. */
private const val COPY_SHOWN_IN_GROUP =
    "EXISTS (SELECT 1 FROM channels b WHERE $PREFERRED_COPY AND IFNULL(b.groupTitle, '') = IFNULL(c.groupTitle, ''))"

/** Film `c` affiché dans sa catégorie : une ligne par film de la catégorie. */
private const val MOVIE_IN_GROUP = "(c.isPrimary = 1 OR NOT $COPY_SHOWN_IN_GROUP)"

/**
 * Catégories de films ou de séries (`:kind`) : une ligne par film ([MOVIE_IN_GROUP]), par série (son premier épisode).
 * Pas de `CASE :kind` : dans un CASE, SQLite calcule les deux côtés d'un OR pour chaque ligne, et cherchait les copies de
 * chacun des films (liste des catégories de films 3 à 4 fois plus lente).
 */
private const val SHOWN_IN_KIND_GROUP = "(c.isPrimary = 1 OR (:kind = 'MOVIE' AND NOT $COPY_SHOWN_IN_GROUP))"

/**
 * Film `c` affiché hors catégories masquées (« Tous les films », recherche, nouveautés) : une ligne par film.
 * Sans catégorie de films masquée (le cas courant), c'est la copie choisie, sans rien chercher ; sinon, une autre
 * copie la remplace quand elle est dans une catégorie masquée.
 */
private const val MOVIE_VISIBLE =
    "(c.isPrimary = 1 OR (EXISTS $HIDDEN_MOVIE_GROUPS AND NOT EXISTS (SELECT 1 FROM channels b WHERE $PREFERRED_COPY " +
        "AND IFNULL(b.groupTitle, '') NOT IN $HIDDEN_MOVIE_GROUPS)))"

/**
 * Qualité affichée sur l'affiche du film `c` : la sienne ; copie 4K avec la 4K masquée dans les réglages, celle de sa
 * meilleure autre copie (la fiche lit alors celle-là). Un film qui n'existe qu'en 4K garde son badge.
 */
private const val MOVIE_QUALITY =
    "CASE WHEN c.qualityRank = 5 AND $UHD_HIDDEN THEN IFNULL((SELECT b.quality FROM channels b WHERE b.sourceId = c.sourceId " +
        "AND b.kind = 'MOVIE' AND b.itemKey = c.itemKey AND b.qualityRank < 5 ORDER BY b.qualityRank DESC, b.position LIMIT 1), c.quality) " +
        "ELSE c.quality END AS quality"

/**
 * Film `c` trouvé par la recherche `:query` : dans son titre, sans accents dans sa clé (`:key`), ou dans son nom ou
 * celui d'une de ses copies. Les autres copies ne sont cherchées que pour un film qui en a (`variantCount`) : sinon la
 * recherche fouillait les copies de chacun des films.
 */
private const val MOVIE_MATCHES =
    """(:query = '' OR c.title LIKE '%' || :query || '%' ESCAPE '\' OR c.name LIKE '%' || :query || '%' ESCAPE '\'
        OR (:key != '' AND c.itemKey LIKE 'movie:%' || :key || '%')
        OR (c.variantCount > 1 AND EXISTS (SELECT 1 FROM channels o WHERE o.sourceId = c.sourceId AND o.kind = 'MOVIE'
          AND o.itemKey = c.itemKey AND o.name LIKE '%' || :query || '%' ESCAPE '\')))"""

/** Colonnes d'un film dans les listes ([MovieRow]). */
private const val MOVIE_COLUMNS = "c.id, c.title, c.year, c.logoUrl, c.groupTitle, c.itemKey, c.streamSupport, $MOVIE_QUALITY"

/*
 * Favoris : `favorites f CROSS JOIN channels c` fait lire les quelques favoris d'abord, puis leur
 * ligne par l'index des clés (sans statistiques, SQLite parcourrait sinon toutes les chaînes).
 */

/**
 * `c` affichée dans la liste : catégorie `:group` si `:filterGroup` vaut 1, sinon toutes. Pas de CASE : SQLite y calcule
 * les deux côtés d'un AND, et cherchait la meilleure version de chaque chaîne, même hors de la catégorie (zapping et menu
 * d'une catégorie : toutes les chaînes de la playlist examinées).
 */
private const val LISTED =
    "$NOT_HIDDEN AND (:filterGroup = 1 AND IFNULL(c.listGroup, '') = :group AND $BEST_IN_GROUP OR :filterGroup != 1 AND $BEST_VISIBLE)"

/**
 * Programme en cours (`p`) de la chaîne `c` à l'heure `:now`, dans le guide en vigueur de sa playlist ; absent
 * si le guide n'en connaît pas. Écrit une seule fois pour les trois listes de chaînes qui l'affichent.
 */
private const val NOW_PROGRAMME =
    "LEFT JOIN programmes p ON p.id = (" +
        "SELECT p2.id FROM programmes p2 JOIN sources s ON s.id = p2.sourceId " +
        "WHERE p2.sourceId = c.sourceId AND p2.generation = s.epgGeneration AND p2.epgChannelId = c.epgChannelId " +
        "AND p2.startMillis <= :now AND p2.stopMillis > :now " +
        "ORDER BY p2.startMillis DESC LIMIT 1)"

/**
 * Liste des chaînes avec le programme en cours ([ChannelDao.pageChannels]). Requête brute : les
 * paramètres nommés deviennent des paramètres numérotés (`?1`… dans l'ordre de [PAGE_CHANNELS_PARAMETERS]).
 */
private val PAGE_CHANNELS_PARAMETERS = listOf("sourceId", "filterGroup", "group", "query", "now", "key")

internal val PAGE_CHANNELS: String = numberParameters(
    """
    SELECT c.id, c.name, $LIVE_TITLE, c.groupTitle, c.logoUrl, c.channelNumber, c.streamSupport, c.streamIssues,
        c.quality, c.variantCount, c.itemKey,
        p.title AS nowTitle, p.startMillis AS nowStart, p.stopMillis AS nowStop
    FROM channels c
    $NOW_PROGRAMME
    WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND $LISTED
      AND (:query = '' OR c.name LIKE '%' || :query || '%' ESCAPE '\' OR c.title LIKE '%' || :query || '%' ESCAPE '\'
        OR (:key != '' AND c.itemKey LIKE 'live:%' || :key || '%'))
    ORDER BY c.listOrder
    """.trimIndent(),
    PAGE_CHANNELS_PARAMETERS,
)

/** Numéro de la copie d'une ligne dans la playlist réunie `:listId` (même calcul que [CombinedPlaylists.copyId]). */
private const val COPY_ID = "-(id * 1000 + :listId % 1000)"

/** Colonnes copiées telles quelles : toutes, sauf le numéro, la playlist, les places et la chaîne du guide (chaque liste a les siennes). */
private const val COPIED_COLUMNS =
    "name, groupTitle, logoUrl, tvgId, tvgName, channelNumber, streamUrl, streamHeaders, streamFormat, streamSupport, streamIssues, " +
        "kind, title, variantKey, quality, year, seriesName, season, episode, qualityRank, isPrimary, variantCount, itemKey, catchupDays, " +
        "audio, theme, listGroup, niceTitle, baseTitle, french"

/**
 * Copie de lignes de la playlist `:origin` dans la playlist réunie `:listId`, leurs places décalées de `:offset` ; suit la
 * condition qui les choisit. Une ligne déjà copiée reste telle quelle. Une nouvelle colonne de [ChannelEntity] doit être ajoutée
 * à [COPIED_COLUMNS] (vérifié par CombinedPlaylistsStoreTest).
 */
private const val COPY_ROWS =
    "INSERT OR IGNORE INTO channels (id, sourceId, originId, position, listOrder, lineup, $COPIED_COLUMNS) " +
        "SELECT $COPY_ID, :listId, sourceId, position + :offset, listOrder + :offset, lineup + :offset, $COPIED_COLUMNS " +
        "FROM channels WHERE sourceId = :origin"

/**
 * Texte recherché tel qu'il est écrit dans les clés des titres ([ItemKeys.normalize]) : minuscules, sans
 * accents, mots séparés par une espace. Ne contient ni `%` ni `_` (rien à échapper pour LIKE).
 */
internal fun searchKey(query: String): String = ItemKeys.normalize(query)

/** Remplace `:nom` par `?n`, n étant la place du nom dans [names] (à partir de 1). */
internal fun numberParameters(sql: String, names: List<String>): String =
    Regex(":(\\w+)").replace(sql) { match ->
        val index = names.indexOf(match.groupValues[1])
        require(index >= 0) { "Paramètre inconnu : ${match.value}" }
        "?${index + 1}"
    }

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources WHERE id = :id")
    fun observe(id: Long): Flow<SourceEntity?>

    @Query("SELECT * FROM sources ORDER BY id")
    suspend fun getAll(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun get(id: Long): SourceEntity?

    @Insert
    suspend fun insert(source: SourceEntity): Long

    @Update
    suspend fun update(source: SourceEntity)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        """
        UPDATE sources SET
            lastAttemptAt = :lastAttemptAt, lastSuccessAt = :lastSuccessAt, channelCount = :channelCount,
            errorCode = :errorCode, errorDetail = :errorDetail, warnings = :warnings, headerEpgUrls = :headerEpgUrls,
            epgLastAttemptAt = :epgLastAttemptAt, epgLastSuccessAt = :epgLastSuccessAt,
            epgProgrammeCount = :epgProgrammeCount, epgMatchedCount = :epgMatchedCount,
            epgErrorCode = :epgErrorCode, epgErrorDetail = :epgErrorDetail
        WHERE id = :id
        """,
    )
    suspend fun updateStatus(
        id: Long,
        lastAttemptAt: Long?,
        lastSuccessAt: Long?,
        channelCount: Int,
        errorCode: String?,
        errorDetail: String?,
        warnings: String,
        headerEpgUrls: String,
        epgLastAttemptAt: Long?,
        epgLastSuccessAt: Long?,
        epgProgrammeCount: Int,
        epgMatchedCount: Int,
        epgErrorCode: String?,
        epgErrorDetail: String?,
    )

    @Query("UPDATE sources SET epgGeneration = :generation WHERE id = :id")
    suspend fun setEpgGeneration(id: Long, generation: Long)
}

data class EpgAssignmentRow(val tvgId: String?, val name: String, val epgChannelId: String)

data class EpgRefRow(val id: Long, val tvgId: String?, val tvgName: String?, val name: String, val theme: String? = null, val groupTitle: String? = null)

data class GroupRow(val title: String?, val count: Int)

/** Clé et nom d'une version de chaîne. */
data class ItemNameRow(val itemKey: String, val name: String)

/** Groupe d'une playlist, masqué ou non (réglages). */
data class GroupVisibilityRow(val title: String?, val count: Int, val hidden: Boolean)

data class ChannelUrlRow(val id: Long, val streamUrl: String)

/** Identité d'une ligne : sa playlist, son type et sa clé stable (voir [ItemKeys]). */
data class ChannelIdentityRow(val id: Long, val sourceId: Long, val kind: String, val itemKey: String)

/** Chaîne affichée dans les listes (meilleure version), avec le programme en cours s'il est connu. */
data class ChannelListRow(
    val id: Long,
    val name: String,
    val title: String,
    val groupTitle: String?,
    val logoUrl: String?,
    val channelNumber: String?,
    val streamSupport: String,
    val streamIssues: String,
    val quality: String?,
    val variantCount: Int,
    val itemKey: String,
    val nowTitle: String?,
    val nowStart: Long?,
    val nowStop: Long?,
)

/** Film d'une playlist. */
data class MovieRow(
    val id: Long,
    val title: String,
    val year: Int?,
    val logoUrl: String?,
    val groupTitle: String?,
    val itemKey: String,
    val streamSupport: String,
    /** Qualité annoncée par la playlist ([tv.nextv.core.model.StreamQuality]), si elle l'indique. */
    val quality: String? = null,
)

/** Copie d'un film dans la playlist (une de ses versions). */
data class MovieVersionRow(
    val id: Long,
    val name: String,
    val groupTitle: String?,
    val quality: String?,
    val streamUrl: String,
    val isPrimary: Boolean,
    /** Playlists réunies : fournisseur de cette copie ([ChannelEntity.originId]). */
    val originId: Long = 0,
)

/** Série (regroupement de ses épisodes). [id] : premier épisode. */
data class SeriesRow(
    val id: Long,
    val title: String,
    val year: Int?,
    val logoUrl: String?,
    val groupTitle: String?,
    val itemKey: String,
    val episodeCount: Int,
    /** Qualité annoncée pour son premier épisode. */
    val quality: String? = null,
)

data class EpisodeRow(
    val id: Long,
    val name: String,
    val season: Int?,
    val episode: Int?,
    val logoUrl: String?,
    val streamSupport: String,
    /** Adresse du flux (identifiant de l'épisode sur un serveur Xtream : sa durée y est connue). */
    val streamUrl: String = "",
    /** Playlists réunies : fournisseur de cet épisode ([ChannelEntity.originId]). */
    val originId: Long = 0,
)

/** Programme de la grille du guide : tout sauf la description, lue à la demande ([ProgrammeDao.description]). */
data class GridProgrammeRow(
    val id: Long,
    val epgChannelId: String,
    val startMillis: Long,
    val stopMillis: Long,
    val title: String,
    val subtitle: String?,
    val category: String?,
    val year: Int?,
    val imageUrl: String?,
)

/** Programme du guide susceptible de diffuser un match (section Foot). */
data class FootballProgrammeRow(
    val epgChannelId: String,
    val title: String,
    val subtitle: String?,
    val description: String?,
    val category: String?,
    val year: Int?,
    val startMillis: Long,
    val stopMillis: Long,
)

/** Chaîne en direct enregistrée, telle que ChannelLineup.arrange la range (voir ChannelDao.rearrange). */
data class LineupRow(
    val position: Int,
    val name: String,
    val title: String,
    val baseTitle: String?,
    val groupTitle: String?,
    val variantKey: String,
    val itemKey: String,
    /** Playlists réunies : celle d'où elle vient ([ChannelEntity.originId]). Chacune est rangée d'après ses propres catégories. */
    val originId: Long = 0,
)

/** Chaîne en direct d'une playlist à réunir à d'autres : ce qui décide de sa clé et de sa place ([CombinedPlaylists.live]). */
data class LiveToCombineRow(
    val id: Long,
    val position: Int,
    val name: String,
    val title: String,
    val baseTitle: String?,
    val groupTitle: String?,
    val variantKey: String,
    val itemKey: String,
    val qualityRank: Int,
    val audio: Int,
    val logoUrl: String?,
)

/** Clé d'un film ou d'une série, avec la première et la dernière place de ses lignes : de quelles playlists réunies elles viennent. */
data class KeySpanRow(val itemKey: String, val lowest: Int, val highest: Int)

/** Copie d'un film : ce qui dit laquelle afficher ([MovieCopies.best]). */
data class CopyRow(
    val id: Long,
    val itemKey: String,
    val name: String,
    val title: String,
    val quality: String?,
    val streamSupport: String,
    val position: Int,
    val isPrimary: Boolean,
    val variantCount: Int,
)

/** Épisode qui représente sa série dans les listes, avec le nombre d'épisodes de sa playlist. */
data class SeriesHeadRow(val id: Long, val itemKey: String, val position: Int, val isPrimary: Boolean, val variantCount: Int)

/** Playlist réunie qui a une série, et le décalage de ses places dans la liste ([ChannelDao.loadEpisodes]). */
data class SeriesPartRow(val originId: Long, val positionOffset: Int)

/** Ligne affichée (ou non) pour son film ou sa série, et nombre de copies ou d'épisodes. */
data class PrimaryUpdate(val id: Long, val isPrimary: Boolean, val variantCount: Int)

/** Chaîne du guide d'une ligne. */
data class GuideOfRow(val id: Long, val epgChannelId: String)

/** Chaîne visible associée au guide (section Foot). */
data class EpgChannelRow(val epgChannelId: String?, val id: Long, val name: String, val title: String, val logoUrl: String?)

/** Chaîne qui peut être au diffuseur d'une soirée (section MMA) : son nom et sa catégorie disent laquelle, et de quel pays. */
data class BroadcasterChannelRow(
    val id: Long,
    val name: String,
    val title: String,
    val logoUrl: String?,
    val groupTitle: String?,
    val french: Boolean,
)

/** Chaîne qui peut être une chaîne « événement » (section Foot) ; [hasGuide] : elle a des programmes dans le guide. */
data class EventChannelRow(
    val id: Long,
    val name: String,
    val title: String,
    val logoUrl: String?,
    val hasGuide: Boolean,
    /** Adresse du flux : son identifiant Xtream sert à lire le guide du fournisseur. */
    val streamUrl: String = "",
    /** Playlists réunies : fournisseur de la chaîne ([ChannelEntity.originId]). */
    val originId: Long = 0,
)

/** Version d'une chaîne : qualité, et son annoncé par le nom ([audio] : 2 double audio, 1 Dolby Digital, 0 sinon). */
data class VariantRow(
    val id: Long,
    val quality: String?,
    val position: Int,
    val streamSupport: String,
    val audio: Int = 0,
    val streamUrl: String = "",
    /** Playlists réunies : fournisseur de cette version ([ChannelEntity.originId]). */
    val originId: Long = 0,
)

/** Version d'une chaîne associée au guide (« L'essentiel », « Ce soir » : une ligne par chaîne du guide). */
data class GuideVersionRow(
    val id: Long,
    val name: String,
    val title: String,
    val logoUrl: String?,
    val epgChannelId: String,
    /** Rang dans les listes ([ChannelEntity.listOrder]). */
    val listOrder: Int,
    val catchupDays: Int,
    val itemKey: String,
)

/** Chaîne affichée dans la grille du guide. */
data class GuideChannelRow(
    val id: Long,
    val name: String,
    val title: String,
    val logoUrl: String?,
    val channelNumber: String?,
    val epgChannelId: String,
    val catchupDays: Int,
    val itemKey: String,
)

@Dao
interface ChannelDao {
    @Insert
    suspend fun insertAll(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId")
    suspend fun deleteForSource(sourceId: Long)

    /**
     * Identifiants et URL des chaînes, par pages (conservation des identifiants à l'actualisation).
     * `+sourceId` : parcours dans l'ordre des identifiants, sans trier toute la playlist à chaque page.
     */
    @Query("SELECT id, streamUrl FROM channels WHERE +sourceId = :sourceId AND id > :after ORDER BY id LIMIT :limit")
    suspend fun idsAndUrls(sourceId: Long, after: Long, limit: Int): List<ChannelUrlRow>

    @Query("SELECT tvgId, name, epgChannelId FROM channels WHERE sourceId = :sourceId AND epgChannelId IS NOT NULL")
    suspend fun epgAssignments(sourceId: Long): List<EpgAssignmentRow>

    /*
     * Playlists réunies (« King + Atlas ») : leurs lignes sont des copies de celles de chaque playlist, refaites d'un bloc par
     * RoomPlaylistStore.assemble. Numéro d'une copie : négatif, tiré de celui de la ligne copiée ([COPY_ID]), donc le même d'une
     * fois à l'autre tant que la ligne garde le sien, et jamais celui d'une ligne ordinaire.
     */

    /** Chaînes en direct d'une playlist. */
    @Query(
        "SELECT id, position, name, title, baseTitle, groupTitle, variantKey, itemKey, qualityRank, audio, logoUrl FROM channels " +
            "WHERE sourceId = :sourceId AND kind = 'LIVE'",
    )
    suspend fun liveToCombine(sourceId: Long): List<LiveToCombineRow>

    /** Lignes [ids], entières (au plus quelques centaines). */
    @Query("SELECT * FROM channels WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<ChannelEntity>

    /**
     * Copie dans la playlist réunie [listId] les films de la playlist [origin] aux places [from] à [until] (non compris), et un
     * épisode par série : celui qui la représente dans les listes. Les autres sont copiés à l'ouverture de la série
     * ([copyEpisodes]) : ils font presque toute la taille d'une playlist.
     */
    @Query("$COPY_ROWS AND position >= :from AND position < :until AND (kind = 'MOVIE' OR (kind = 'SERIES' AND isPrimary = 1))")
    suspend fun copyTitles(listId: Long, origin: Long, offset: Int, from: Int, until: Int)

    /** Copie dans la playlist réunie [listId] les épisodes des séries [itemKeys] de la playlist [origin] qui n'y sont pas déjà. */
    @Query("$COPY_ROWS AND kind = 'SERIES' AND itemKey IN (:itemKeys)")
    suspend fun copyEpisodes(listId: Long, origin: Long, offset: Int, itemKeys: List<String>)

    /**
     * Playlists réunies qui ont la série [itemKey] et dont tous les épisodes ne sont pas dans la liste, avec le décalage de leurs
     * places ; vide pour une playlist ordinaire.
     */
    @Query(
        """
        SELECT c.originId, MIN(c.position) / ${CombinedPlaylists.BLOCK} * ${CombinedPlaylists.BLOCK} AS positionOffset FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'SERIES' AND c.itemKey = :itemKey AND c.originId != 0
        GROUP BY c.originId
        HAVING COUNT(*) < (SELECT COUNT(*) FROM channels o WHERE o.sourceId = c.originId AND o.kind = 'SERIES' AND o.itemKey = :itemKey)
        """,
    )
    suspend fun missingEpisodes(sourceId: Long, itemKey: String): List<SeriesPartRow>

    /**
     * Playlists réunies : les épisodes de la série [itemKey] y sont copiés, s'ils n'y sont pas déjà. Fait avant toute lecture des
     * épisodes d'une série ([episodes]) ; sans effet pour une playlist ordinaire, qui les a tous.
     */
    suspend fun loadEpisodes(sourceId: Long, itemKey: String) {
        for (part in missingEpisodes(sourceId, itemKey)) copyEpisodes(sourceId, part.originId, part.positionOffset, listOf(itemKey))
    }

    /** Dernière place d'une playlist (-1 : vide). */
    @Query("SELECT IFNULL(MAX(position), -1) FROM channels WHERE sourceId = :sourceId")
    suspend fun lastPosition(sourceId: Long): Int

    /** Séries d'une playlist réunie dont les épisodes ont été copiés : elle en a plus que les épisodes qui la représentent. */
    @Query(
        """
        SELECT itemKey FROM channels WHERE sourceId = :sourceId AND kind = 'SERIES'
        GROUP BY itemKey HAVING COUNT(*) > COUNT(DISTINCT originId)
        """,
    )
    suspend fun openedSeries(sourceId: Long): List<String>

    /** Chaîne du guide de chaque ligne qui en a une. */
    @Query("SELECT id, epgChannelId FROM channels WHERE sourceId = :sourceId AND epgChannelId IS NOT NULL")
    suspend fun guideOf(sourceId: Long): List<GuideOfRow>

    /**
     * Clés des films ou des séries ([kind]) après [after], par ordre alphabétique : tout est lu dans l'index des clés, sans
     * ouvrir les lignes.
     */
    @Query(
        """
        SELECT itemKey, MIN(position) AS lowest, MAX(position) AS highest FROM channels
        WHERE sourceId = :sourceId AND kind = :kind AND itemKey > :after
        GROUP BY itemKey ORDER BY itemKey LIMIT :limit
        """,
    )
    suspend fun keySpans(sourceId: Long, kind: String, after: String, limit: Int): List<KeySpanRow>

    /** Film rangé sous la clé [from] : il prend celle du même film écrit autrement ([to]), son titre (celui de sa première copie) et son année. */
    @Query(
        """
        UPDATE channels SET itemKey = :to, year = IFNULL(year, :year), title = IFNULL(
            (SELECT t.title FROM channels t WHERE t.sourceId = :sourceId AND t.kind = 'MOVIE' AND t.itemKey = :to ORDER BY t.position LIMIT 1), title)
        WHERE sourceId = :sourceId AND kind = 'MOVIE' AND itemKey = :from
        """,
    )
    suspend fun adoptMovieKey(sourceId: Long, from: String, to: String, year: Int?)

    /** Copies des films [itemKeys]. */
    @Query(
        """
        SELECT id, itemKey, name, title, quality, streamSupport, position, isPrimary, variantCount FROM channels
        WHERE sourceId = :sourceId AND kind = 'MOVIE' AND itemKey IN (:itemKeys)
        """,
    )
    suspend fun movieCopies(sourceId: Long, itemKeys: List<String>): List<CopyRow>

    /** Épisodes qui représentent les séries [itemKeys] : un par playlist réunie. */
    @Query(
        """
        SELECT id, itemKey, position, isPrimary, variantCount FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND itemKey IN (:itemKeys) AND isPrimary = 1
        """,
    )
    suspend fun seriesHeads(sourceId: Long, itemKeys: List<String>): List<SeriesHeadRow>

    @Update(entity = ChannelEntity::class)
    suspend fun updatePrimaries(rows: List<PrimaryUpdate>)

    /** La playlist réunie [sourceId] a une ligne de cette clé venue de la playlist [originId]. */
    @Query("SELECT EXISTS (SELECT 1 FROM channels WHERE sourceId = :sourceId AND kind = :kind AND itemKey = :itemKey AND originId = :originId)")
    suspend fun originHasItem(sourceId: Long, originId: Long, kind: String, itemKey: String): Boolean

    /** La playlist [sourceId] a cette catégorie, la sienne ou par thème. */
    @Query(
        """
        SELECT EXISTS (SELECT 1 FROM channels WHERE sourceId = :sourceId AND kind = :kind
            AND (IFNULL(groupTitle, '') = :title OR IFNULL(listGroup, '') = :title))
        """,
    )
    suspend fun hasGroup(sourceId: Long, kind: String, title: String): Boolean

    @Query("SELECT id, tvgId, tvgName, name, theme, groupTitle FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE'")
    suspend fun epgRefs(sourceId: Long): List<EpgRefRow>

    @Query("UPDATE channels SET epgChannelId = NULL WHERE sourceId = :sourceId")
    suspend fun clearEpg(sourceId: Long)

    @Query("UPDATE channels SET epgChannelId = :epgChannelId WHERE id = :channelId")
    suspend fun setEpg(channelId: Long, epgChannelId: String)

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun get(id: Long): ChannelEntity?

    /**
     * Autres copies du même film (ou du même épisode) dans la playlist, avec un autre flux : essayées quand
     * celle-ci ne peut pas être décodée. Celles de qualité égale ou inférieure d'abord (une version 4K ou 10
     * bits illisible a souvent une version HD qui passe).
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE sourceId = :sourceId AND kind = :kind AND itemKey = :itemKey AND itemKey != ''
          AND IFNULL(season, -1) = IFNULL(:season, -1) AND IFNULL(episode, -1) = IFNULL(:episode, -1)
          AND id != :id AND streamUrl != :streamUrl
        ORDER BY (qualityRank > :rank), qualityRank DESC, position + 0
        LIMIT 5
        """,
    )
    suspend fun otherCopies(sourceId: Long, kind: String, itemKey: String, season: Int?, episode: Int?, id: Long, streamUrl: String, rank: Int): List<ChannelEntity>

    /**
     * Playlists réunies : copies du même film (ou du même épisode) chez les autres fournisseurs que [originId], essayées quand
     * celui-ci ne le donne pas. Celles de qualité égale ou inférieure à [rank] d'abord.
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE sourceId = :sourceId AND kind = :kind AND itemKey = :itemKey AND itemKey != ''
          AND IFNULL(season, -1) = IFNULL(:season, -1) AND IFNULL(episode, -1) = IFNULL(:episode, -1)
          AND originId != :originId AND streamSupport != 'UNSUPPORTED'
        ORDER BY (qualityRank > :rank), qualityRank DESC, position + 0
        LIMIT 20
        """,
    )
    suspend fun copiesElsewhere(sourceId: Long, originId: Long, kind: String, itemKey: String, season: Int?, episode: Int?, rank: Int): List<ChannelEntity>

    /** Chaînes, films ou séries (une ligne par série : son premier épisode). */
    @Query("SELECT COUNT(*) FROM channels WHERE sourceId = :sourceId AND kind = :kind AND isPrimary = 1")
    suspend fun count(sourceId: Long, kind: String): Int

    /**
     * Groupes visibles d'un type de contenu (chaînes : une ligne par chaîne de la catégorie ; films : une par
     * film de la catégorie ; séries : une par série). Les groupes masqués n'apparaissent pas.
     */
    fun observeGroups(sourceId: Long, kind: String): Flow<List<GroupRow>> =
        if (kind == ContentKind.LIVE.name) observeLiveGroups(sourceId) else observeContentGroups(sourceId, kind)

    /**
     * Catégories de chaînes : celles où les chaînes sont rangées (chaînes rassemblées : par thème), dans l'ordre des
     * listes, hors catégories masquées (celles de la playlist masquées avant le restent).
     */
    @Query(
        """
        SELECT c.listGroup AS title, COUNT(*) AS count
        FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND $BEST_IN_GROUP AND $VISIBLE_VERSION AND $GROUP_SHOWN
        GROUP BY c.listGroup ORDER BY MIN(c.listOrder)
        """,
    )
    fun observeLiveGroups(sourceId: Long): Flow<List<GroupRow>>

    /** Catégories de films ou de séries ([kind]), dans l'ordre de la playlist. */
    @Query(
        """
        SELECT c.groupTitle AS title, COUNT(*) AS count
        FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = :kind
          AND $SHOWN_IN_KIND_GROUP
          AND IFNULL(c.groupTitle, '') NOT IN $HIDDEN_KIND_GROUPS
        GROUP BY c.groupTitle ORDER BY MIN(c.position)
        """,
    )
    fun observeContentGroups(sourceId: Long, kind: String): Flow<List<GroupRow>>

    /** Tous les groupes d'un type de contenu, avec leur visibilité (réglages). */
    fun observeAllGroups(sourceId: Long, kind: String): Flow<List<GroupVisibilityRow>> =
        if (kind == ContentKind.LIVE.name) observeAllLiveGroups(sourceId) else observeAllContentGroups(sourceId, kind)

    /**
     * Toutes les catégories de chaînes, avec leur visibilité : celles où les chaînes sont rangées (chaînes rassemblées :
     * par thème), puis les catégories de la playlist masquées avant qu'elles soient rangées autrement, pour pouvoir les
     * remontrer.
     */
    @Query(
        """
        SELECT title, count, hidden FROM (
            SELECT c.listGroup AS title, COUNT(*) AS count,
                EXISTS (
                    SELECT 1 FROM hidden_groups h
                    WHERE h.sourceId = :sourceId AND h.kind = 'LIVE' AND h.title = IFNULL(c.listGroup, '')
                ) AS hidden,
                MIN(c.listOrder) AS groupOrder
            FROM channels c
            WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND $BEST_IN_GROUP AND NOT (c.french = 0 AND $FOREIGN_HIDDEN)
            GROUP BY c.listGroup
            UNION ALL
            SELECT h.title AS title,
                (SELECT COUNT(DISTINCT c.itemKey) FROM channels c
                    WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND IFNULL(c.groupTitle, '') = h.title) AS count,
                1 AS hidden, 2147483647 AS groupOrder
            FROM hidden_groups h
            WHERE h.sourceId = :sourceId AND h.kind = 'LIVE'
              AND EXISTS (SELECT 1 FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND IFNULL(c.groupTitle, '') = h.title)
              AND NOT EXISTS (SELECT 1 FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND IFNULL(c.listGroup, '') = h.title)
        )
        ORDER BY groupOrder
        """,
    )
    fun observeAllLiveGroups(sourceId: Long): Flow<List<GroupVisibilityRow>>

    /** Tous les groupes de films ou de séries ([kind]), avec leur visibilité (réglages). */
    @Query(
        """
        SELECT c.groupTitle AS title, COUNT(*) AS count,
            EXISTS (
                SELECT 1 FROM hidden_groups h
                WHERE h.sourceId = :sourceId AND h.kind = :kind AND h.title = IFNULL(c.groupTitle, '')
            ) AS hidden
        FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = :kind
          AND $SHOWN_IN_KIND_GROUP
          AND NOT (c.french = 0 AND $FOREIGN_HIDDEN)
        GROUP BY c.groupTitle ORDER BY MIN(c.position)
        """,
    )
    fun observeAllContentGroups(sourceId: Long, kind: String): Flow<List<GroupVisibilityRow>>

    /**
     * Chaînes en direct, hors catégories masquées : toutes les chaînes de la catégorie [group], ou
     * une ligne par chaîne (sa meilleure version visible).
     *
     * La liste ne se recharge pas à chaque lot de programmes écrit pendant l'import du guide : les
     * nouveaux programmes ne deviennent visibles qu'à la validation de l'import, qui modifie les
     * chaînes et la playlist (tables observées).
     * @param filterGroup 1 pour ne garder que [group] (`''` = sans groupe), 0 pour tout afficher.
     * @param query texte recherché, déjà échappé pour LIKE (caractère d'échappement `\`). Cherché tel
     *   quel dans le nom de la playlist et dans le nom affiché (« Ciné+ Frisson »), et sans accents ni ponctuation
     *   dans la clé de la chaîne ([searchKey]).
     */
    fun pageChannels(sourceId: Long, filterGroup: Int, group: String, query: String, now: Long): PagingSource<Int, ChannelListRow> =
        pageChannels(SimpleSQLiteQuery(PAGE_CHANNELS, arrayOf(sourceId, filterGroup, group, query, now, searchKey(query))))

    @RawQuery(observedEntities = [ChannelEntity::class, SourceEntity::class, HiddenGroupEntity::class])
    fun pageChannels(query: SupportSQLiteQuery): PagingSource<Int, ChannelListRow>

    /** Premières chaînes d'une catégorie ([group] vide : sans groupe), pour les rangées de l'interface « Streaming ». */
    suspend fun channelRow(sourceId: Long, group: String, now: Long, limit: Int): List<ChannelListRow> =
        channelRow(SimpleSQLiteQuery("$PAGE_CHANNELS LIMIT ?6", arrayOf(sourceId, 1, group, "", now, limit)))

    @RawQuery
    suspend fun channelRow(query: SupportSQLiteQuery): List<ChannelListRow>

    /**
     * Premiers films d'une catégorie ([group] `null` : sans groupe). `position + 0` : lecture par
     * l'index des catégories (et non tout l'index des positions jusqu'à trouver la catégorie).
     */
    @Query(
        """
        SELECT $MOVIE_COLUMNS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND c.groupTitle IS :group AND $MOVIE_IN_GROUP
        ORDER BY $SEEN_LAST, c.position + 0 LIMIT :limit
        """,
    )
    suspend fun movieRow(sourceId: Long, group: String?, limit: Int): List<MovieRow>

    /** Films les plus récents (année de sortie), hors catégories masquées : rangée « Nouveautés ». */
    @Query(
        """
        SELECT $MOVIE_COLUMNS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND c.year >= :minYear
          AND $MOVIE_GROUP_VISIBLE AND $MOVIE_VISIBLE
        ORDER BY c.year DESC, c.position LIMIT :limit
        """,
    )
    suspend fun newestMovies(sourceId: Long, minYear: Int, limit: Int): List<MovieRow>

    /** Séries les plus récentes : rangée « Nouveautés ». */
    @Query(
        """
        SELECT id, seriesName AS title, year, logoUrl, groupTitle, itemKey, variantCount AS episodeCount, quality FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND isPrimary = 1 AND seriesName IS NOT NULL AND year >= :minYear
          AND IFNULL(groupTitle, '') NOT IN $HIDDEN_SERIES_GROUPS
        ORDER BY year DESC, position LIMIT :limit
        """,
    )
    suspend fun newestSeries(sourceId: Long, minYear: Int, limit: Int): List<SeriesRow>

    /** Films désignés par leur clé (tendances retrouvées dans la playlist) : la copie affichée de chacun d'abord. */
    @Query(
        """
        SELECT $MOVIE_COLUMNS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND c.itemKey IN (:itemKeys)
        ORDER BY c.isPrimary DESC, c.position
        """,
    )
    suspend fun moviesByKey(sourceId: Long, itemKeys: List<String>): List<MovieRow>

    /** Séries désignées par leur clé. */
    @Query(
        """
        SELECT id, seriesName AS title, year, logoUrl, groupTitle, itemKey, variantCount AS episodeCount, quality FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND isPrimary = 1 AND seriesName IS NOT NULL AND itemKey IN (:itemKeys)
        """,
    )
    suspend fun seriesByKey(sourceId: Long, itemKeys: List<String>): List<SeriesRow>

    /** Premières séries d'une catégorie ([group] `null` : sans groupe). */
    @Query(
        """
        SELECT id, seriesName AS title, year, logoUrl, groupTitle, itemKey, variantCount AS episodeCount, quality FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND isPrimary = 1 AND seriesName IS NOT NULL AND groupTitle IS :group
        ORDER BY $SERIES_SEEN_LAST, position + 0 LIMIT :limit
        """,
    )
    suspend fun seriesRow(sourceId: Long, group: String?, limit: Int): List<SeriesRow>

    /** Chaînes favorites, dans l'ordre choisi. */
    @Query(
        """
        SELECT c.id, c.name, $LIVE_TITLE, c.groupTitle, c.logoUrl, c.channelNumber, c.streamSupport, c.streamIssues,
            c.quality, c.variantCount, c.itemKey,
            p.title AS nowTitle, p.startMillis AS nowStart, p.stopMillis AS nowStop
        FROM favorites f
        CROSS JOIN channels c ON c.sourceId = f.sourceId AND c.itemKey = f.itemKey AND c.kind = 'LIVE' AND $SHOWN_VERSION
        $NOW_PROGRAMME
        WHERE f.sourceId = :sourceId AND f.kind = 'LIVE'
        ORDER BY f.position
        """,
    )
    fun observeFavoriteChannels(sourceId: Long, now: Long): Flow<List<ChannelListRow>>

    /** Chaînes désignées par leur numéro (chaînes d'un match), avec leur programme en cours, dans le désordre. */
    @Query(
        """
        SELECT c.id, c.name, $LIVE_TITLE, c.groupTitle, c.logoUrl, c.channelNumber, c.streamSupport, c.streamIssues,
            c.quality, c.variantCount, c.itemKey,
            p.title AS nowTitle, p.startMillis AS nowStart, p.stopMillis AS nowStop
        FROM channels c
        $NOW_PROGRAMME
        WHERE c.id IN (:ids)
        """,
    )
    suspend fun channelRowsById(ids: List<Long>, now: Long): List<ChannelListRow>

    /** Chaînes désignées par leur clé (chaînes récentes), meilleure version de chacune, dans le désordre. */
    @Query(
        """
        SELECT c.id, c.name, $LIVE_TITLE, c.groupTitle, c.logoUrl, c.channelNumber, c.streamSupport, c.streamIssues,
            c.quality, c.variantCount, c.itemKey,
            p.title AS nowTitle, p.startMillis AS nowStart, p.stopMillis AS nowStop
        FROM channels c
        $NOW_PROGRAMME
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.itemKey IN (:itemKeys) AND $SHOWN_VERSION
        """,
    )
    fun observeChannelsByKey(sourceId: Long, itemKeys: List<String>, now: Long): Flow<List<ChannelListRow>>

    /**
     * Films d'une catégorie ([group] ; "" : sans catégorie). Requête à part de [pageAllMovies] : écrite ainsi, la
     * catégorie se lit dans l'index ; un seul filtre « catégorie ou tous » faisait parcourir tous les films à chaque page
     * (~30 fois plus lent pour 40 000 films).
     */
    @Query(
        """
        SELECT $MOVIE_COLUMNS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND (c.groupTitle = :group OR (:group = '' AND c.groupTitle IS NULL))
          AND $MOVIE_GROUP_VISIBLE AND $MOVIE_MATCHES AND $MOVIE_IN_GROUP
        ORDER BY $SEEN_LAST, c.position
        """,
    )
    fun pageGroupMovies(sourceId: Long, group: String, query: String, key: String): PagingSource<Int, MovieRow>

    /** Tous les films hors catégories masquées (voir [pageGroupMovies]). */
    @Query(
        """
        SELECT $MOVIE_COLUMNS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND $MOVIE_GROUP_VISIBLE AND $MOVIE_MATCHES AND $MOVIE_VISIBLE
        ORDER BY $SEEN_LAST, c.position
        """,
    )
    fun pageAllMovies(sourceId: Long, query: String, key: String): PagingSource<Int, MovieRow>

    /**
     * Films de la catégorie ([filterGroup] 1) ou tous, une ligne par film : [query] cherché dans le titre, sans accents
     * dans la clé du film (« a la derive » trouve « À la dérive »), et dans le nom de ses copies (« The Virtuoso », rangé
     * sous « Le Virtuose »).
     */
    fun pageMovies(sourceId: Long, filterGroup: Int, group: String, query: String): PagingSource<Int, MovieRow> =
        if (filterGroup == 1) pageGroupMovies(sourceId, group, query, searchKey(query)) else pageAllMovies(sourceId, query, searchKey(query))

    @Query(
        """
        SELECT c.id, c.title, c.year, c.logoUrl, c.groupTitle, c.itemKey, c.streamSupport, c.quality
        FROM favorites f JOIN channels c ON c.id = (
            SELECT c2.id FROM channels c2
            WHERE c2.sourceId = f.sourceId AND c2.itemKey = f.itemKey AND c2.kind = 'MOVIE'
            ORDER BY c2.isPrimary DESC, c2.position LIMIT 1
        )
        WHERE f.sourceId = :sourceId AND f.kind = 'MOVIE'
        ORDER BY f.position
        """,
    )
    fun observeFavoriteMovies(sourceId: Long): Flow<List<MovieRow>>

    /** Séries : la ligne de chaque série est son premier épisode, qui porte le nombre d'épisodes. */
    @Query(
        """
        SELECT id, seriesName AS title, year, logoUrl, groupTitle, itemKey, variantCount AS episodeCount, quality
        FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND isPrimary = 1 AND seriesName IS NOT NULL
          AND IFNULL(groupTitle, '') NOT IN $HIDDEN_SERIES_GROUPS
          AND (:filterGroup = 0 OR IFNULL(groupTitle, '') = :group)
          AND (:query = '' OR seriesName LIKE '%' || :query || '%' ESCAPE '\'
            OR (:key != '' AND itemKey LIKE 'series:%' || :key || '%'))
        ORDER BY $SERIES_SEEN_LAST, position
        """,
    )
    fun pageSeries(sourceId: Long, filterGroup: Int, group: String, query: String, key: String): PagingSource<Int, SeriesRow>

    /** Séries de la catégorie : [query] cherché dans le nom, et sans accents dans la clé de la série. */
    fun pageSeries(sourceId: Long, filterGroup: Int, group: String, query: String): PagingSource<Int, SeriesRow> =
        pageSeries(sourceId, filterGroup, group, query, searchKey(query))

    @Query(
        """
        SELECT c.id, c.seriesName AS title, c.year, c.logoUrl, c.groupTitle, c.itemKey, c.variantCount AS episodeCount, c.quality
        FROM favorites f
        CROSS JOIN channels c ON c.sourceId = f.sourceId AND c.itemKey = f.itemKey AND c.kind = 'SERIES' AND c.isPrimary = 1
        WHERE f.sourceId = :sourceId AND f.kind = 'SERIES'
        ORDER BY f.position
        """,
    )
    fun observeFavoriteSeries(sourceId: Long): Flow<List<SeriesRow>>

    /**
     * Saisons d'une série présentes dans la playlist (0 : épisodes sans numéro de saison) ; playlists réunies : dans celles qu'elle
     * réunit, ses épisodes n'étant copiés qu'à l'ouverture de sa fiche.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT season) FROM channels WHERE kind = 'SERIES' AND itemKey = :itemKey AND sourceId IN (
            SELECT CASE WHEN originId = 0 THEN sourceId ELSE originId END FROM channels
            WHERE sourceId = :sourceId AND kind = 'SERIES' AND itemKey = :itemKey
        )
        """,
    )
    suspend fun seasonCount(sourceId: Long, itemKey: String): Int

    /** Épisodes d'une série, dans l'ordre (playlists réunies : copiés d'abord, voir [loadEpisodes]). */
    suspend fun episodes(sourceId: Long, itemKey: String): List<EpisodeRow> {
        loadEpisodes(sourceId, itemKey)
        return episodeRows(sourceId, itemKey)
    }

    @Query(
        """
        SELECT id, name, season, episode, logoUrl, streamSupport, streamUrl, originId FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND itemKey = :itemKey
        ORDER BY IFNULL(season, 0), IFNULL(episode, 0), position
        """,
    )
    suspend fun episodeRows(sourceId: Long, itemKey: String): List<EpisodeRow>

    /** Versions (qualités, et versions du son des chaînes rassemblées) d'une chaîne, toutes lignes confondues. */
    @Query(
        """
        SELECT id, quality, position, streamSupport, audio, streamUrl, originId FROM channels
        WHERE sourceId = :sourceId AND kind = 'LIVE' AND variantKey = :variantKey AND variantKey != ''
        ORDER BY qualityRank DESC, position
        """,
    )
    suspend fun variants(sourceId: Long, variantKey: String): List<VariantRow>

    /**
     * Chaîne suivante (zapping), dans l'ordre de la liste ([ChannelEntity.listOrder]) de la catégorie [group]
     * ([filterGroup] 1, `''` : sans groupe) ou de la liste « Toutes » (0) : la chaîne telle que cette liste l'affiche
     * (sa meilleure version dans la catégorie, ou sa meilleure version visible).
     */
    @Query(
        """
        SELECT c.id FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.listOrder > :order
          AND c.streamSupport != 'UNSUPPORTED' AND $LISTED
        ORDER BY c.listOrder ASC LIMIT 1
        """,
    )
    suspend fun nextChannelId(sourceId: Long, filterGroup: Int, group: String, order: Int): Long?

    /** Chaîne précédente (zapping) dans la même liste que [nextChannelId]. */
    @Query(
        """
        SELECT c.id FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.listOrder < :order
          AND c.streamSupport != 'UNSUPPORTED' AND $LISTED
        ORDER BY c.listOrder DESC LIMIT 1
        """,
    )
    suspend fun previousChannelId(sourceId: Long, filterGroup: Int, group: String, order: Int): Long?

    /**
     * Rang d'une chaîne dans la liste de la catégorie [group] ([filterGroup] 1) ou dans « Toutes » (0) : celui de la
     * version que cette liste affiche, point de départ du zapping. `null` : la chaîne n'est pas dans cette liste.
     */
    @Query(
        """
        SELECT c.listOrder FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.variantKey = :variantKey AND $LISTED
        ORDER BY c.qualityRank DESC, c.position LIMIT 1
        """,
    )
    suspend fun listedOrder(sourceId: Long, filterGroup: Int, group: String, variantKey: String): Int?

    /** La chaîne [itemKey] est dans la liste de la catégorie [group] ([filterGroup] 1), ou dans « Toutes » (0). */
    @Query("SELECT EXISTS (SELECT 1 FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.itemKey = :itemKey AND $LISTED)")
    suspend fun isListed(sourceId: Long, filterGroup: Int, group: String, itemKey: String): Boolean

    /**
     * Rang ([ChannelEntity.listOrder]) de la chaîne [itemKey] dans la liste de la catégorie [group] ([filterGroup] 1) ou
     * de « Toutes » (0) : celui de sa première ligne dans cette liste ; `null` si elle n'y est pas.
     */
    @Query("SELECT MIN(c.listOrder) FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.itemKey = :itemKey AND $LISTED")
    suspend fun listedOrderOf(sourceId: Long, filterGroup: Int, group: String, itemKey: String): Int?

    /** Place d'une chaîne dans sa liste, d'après son rang [order] (pour placer le focus du menu des chaînes). */
    @Query(
        """
        SELECT COUNT(*) FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.listOrder < :order AND $LISTED
        """,
    )
    suspend fun indexInList(sourceId: Long, filterGroup: Int, group: String, order: Int): Int

    /**
     * Chaînes dont le nom peut désigner France 3 (éditions régionales comprises) : clé et nom de chaque version. Les
     * éditions « ICI » (« ICI Alsace ») sont trouvées par leur clé, celle de leur antenne (« live:france 3 alsace »).
     */
    @Query(
        """
        SELECT DISTINCT itemKey, name FROM channels
        WHERE sourceId = :sourceId AND kind = 'LIVE'
          AND (name LIKE '%france 3%' OR name LIKE '%france3%' OR name LIKE '%f3 %' OR name LIKE '%f3:%' OR name LIKE '%f3|%'
            OR itemKey LIKE '%france 3 %')
        """,
    )
    suspend fun franceTroisCandidates(sourceId: Long): List<ItemNameRow>

    /** Chaînes en direct d'une playlist, pour les ranger de nouveau sans la relire ([rearrange]). */
    @Query("SELECT position, name, title, baseTitle, groupTitle, variantKey, itemKey, originId FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE'")
    suspend fun lineupRows(sourceId: Long): List<LineupRow>

    @Query(
        "UPDATE channels SET lineup = :lineup, theme = :theme, niceTitle = :niceTitle, french = :french " +
            "WHERE sourceId = :sourceId AND kind = 'LIVE' AND position = :position",
    )
    suspend fun setArrangement(sourceId: Long, position: Int, lineup: Int, theme: String?, niceTitle: String?, french: Boolean)

    /**
     * Rang, catégorie par thème, nom propre et nationalité des chaînes en direct déjà enregistrées, recalculés par
     * [arrange] (nouvelles règles de ChannelLineup) sans relire la playlist. Lecture et écritures dans une même
     * transaction : une actualisation de la playlist en même temps ne se mélange pas avec elles. Les colonnes en vigueur
     * (ordre, catégorie, nom) suivent ensuite par [applyGrouping].
     */
    @Transaction
    suspend fun rearrange(sourceId: Long, arrange: (List<LineupRow>) -> Map<Int, tv.nextv.core.catalog.ChannelLineup.Arrangement>) {
        val rows = lineupRows(sourceId)
        if (rows.isEmpty()) return
        for ((position, arrangement) in arrange(rows)) {
            setArrangement(sourceId, position, arrangement.lineup, arrangement.theme, arrangement.name, arrangement.french)
        }
    }

    /** Clés des séparateurs de la playlist (« ▀▄ FR ▀▄ CINEMA ▄▀ ») : masqués quand les chaînes sont rassemblées. */
    @Query("SELECT DISTINCT itemKey FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE' AND itemKey LIKE 'live:${LiveVariants.SEPARATOR_PREFIX}%'")
    suspend fun separatorKeys(sourceId: Long): List<String>

    /**
     * Chaînes rassemblées ([merge]) ou non, selon le réglage « Rassembler les chaînes » : clé de version et rang dans les
     * listes de chaque chaîne, puis meilleure version et nombre de versions (comme à l'enregistrement de la playlist,
     * voir VariantInfo). Ne fait rien si les chaînes sont déjà rangées ainsi.
     */
    @androidx.room.Transaction
    suspend fun applyGrouping(sourceId: Long, merge: Boolean) {
        val flag = if (merge) 1 else 0
        if (!groupingOutdated(sourceId, flag)) return
        setGroupedKeys(sourceId, flag)
        setListOrder(sourceId, flag)
        refreshLiveVariants(sourceId)
    }

    /** Une chaîne n'a pas la clé, le rang, la catégorie ou le nom que demande [merge] (1 : rassemblées). */
    @Query(
        """
        SELECT EXISTS (SELECT 1 FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE'
          AND (listOrder != $GROUPED_ORDER OR (variantKey != '' AND itemKey LIKE 'live:%' AND variantKey != $GROUPED_KEY)
            OR listGroup IS NOT $GROUPED_LIST_GROUP OR (baseTitle IS NOT NULL AND title IS NOT $GROUPED_TITLE)))
        """,
    )
    suspend fun groupingOutdated(sourceId: Long, merge: Int): Boolean

    @Query("UPDATE channels SET variantKey = $GROUPED_KEY WHERE sourceId = :sourceId AND kind = 'LIVE' AND variantKey != '' AND itemKey LIKE 'live:%'")
    suspend fun setGroupedKeys(sourceId: Long, merge: Int)

    /** Rang, catégorie et nom de chaque chaîne dans les listes. */
    @Query(
        """
        UPDATE channels SET listOrder = $GROUPED_ORDER, listGroup = $GROUPED_LIST_GROUP,
            title = CASE WHEN baseTitle IS NULL THEN title ELSE $GROUPED_TITLE END
        WHERE sourceId = :sourceId AND kind = 'LIVE'
        """,
    )
    suspend fun setListOrder(sourceId: Long, merge: Int)

    /** Meilleure version (qualité, puis ordre de la playlist) et nombre de versions de chaque chaîne, d'après sa clé. */
    @Query(
        """
        UPDATE channels SET
            isPrimary = NOT EXISTS (SELECT 1 FROM channels b WHERE b.sourceId = channels.sourceId AND b.kind = 'LIVE'
                AND b.variantKey = channels.variantKey AND (b.qualityRank > channels.qualityRank
                    OR (b.qualityRank = channels.qualityRank AND b.position < channels.position))),
            variantCount = (SELECT COUNT(*) FROM channels v WHERE v.sourceId = channels.sourceId AND v.kind = 'LIVE'
                AND v.variantKey = channels.variantKey)
        WHERE sourceId = :sourceId AND kind = 'LIVE' AND variantKey != ''
        """,
    )
    suspend fun refreshLiveVariants(sourceId: Long)

    /**
     * Identité des lignes [ids] encore présentes (au plus quelques centaines) : pour vérifier qu'une reprise de
     * lecture vise toujours le bon titre après une actualisation de la playlist.
     */
    @Query("SELECT id, sourceId, kind, itemKey FROM channels WHERE id IN (:ids)")
    suspend fun identities(ids: List<Long>): List<ChannelIdentityRow>

    /** Film désigné par sa clé : la copie affichée dans les listes, sinon la première de la playlist. */
    @Query("SELECT id FROM channels WHERE sourceId = :sourceId AND kind = 'MOVIE' AND itemKey = :itemKey ORDER BY isPrimary DESC, position + 0 LIMIT 1")
    suspend fun movieIdByKey(sourceId: Long, itemKey: String): Long?

    /**
     * Versions d'un film (ses copies dans la playlist), dans l'ordre de la playlist, hors catégories masquées ;
     * la copie ouverte ([id]) y figure toujours.
     */
    @Query(
        """
        SELECT c.id, c.name, c.groupTitle, c.quality, c.streamUrl, c.isPrimary, c.originId FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND c.itemKey = :itemKey
          AND (c.id = :id OR (c.streamSupport != 'UNSUPPORTED' AND $MOVIE_GROUP_VISIBLE))
        ORDER BY c.position + 0
        LIMIT 40
        """,
    )
    suspend fun movieVersions(sourceId: Long, itemKey: String, id: Long): List<MovieVersionRow>

    /** Un film ou une série de la playlist porte cette clé. */
    @Query("SELECT EXISTS (SELECT 1 FROM channels WHERE sourceId = :sourceId AND kind = :kind AND itemKey = :itemKey)")
    suspend fun hasItem(sourceId: Long, kind: String, itemKey: String): Boolean

    /** Clés de toutes les chaînes en direct de la playlist (« live:… »). */
    @Query("SELECT DISTINCT itemKey FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE'")
    suspend fun liveItemKeys(sourceId: Long): List<String>

    /** Clés de la playlist comprises entre [from] (incluse) et [until] (exclue) : celles d'un titre, toutes années confondues. */
    @Query(
        """
        SELECT DISTINCT itemKey FROM channels
        WHERE sourceId = :sourceId AND kind = :kind AND itemKey >= :from AND itemKey < :until
        LIMIT 10
        """,
    )
    suspend fun itemKeysBetween(sourceId: Long, kind: String, from: String, until: String): List<String>

    /** Épisode d'une série désigné par sa saison ([season] `null` : épisodes sans saison) et son numéro. */
    @Query(
        """
        SELECT id FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND itemKey = :itemKey
          AND IFNULL(season, -1) = IFNULL(:season, -1) AND episode = :episode
        ORDER BY position + 0 LIMIT 1
        """,
    )
    suspend fun episodeIdByKey(sourceId: Long, itemKey: String, season: Int?, episode: Int): Long?

    /** Qualités mesurées d'une playlist (reprises à chaque actualisation). */
    @Query("SELECT * FROM measured_quality WHERE sourceId = :sourceId")
    suspend fun measuredQualities(sourceId: Long): List<MeasuredQualityEntity>

    @Query("SELECT * FROM measured_quality WHERE sourceId = :sourceId AND streamUrl = :streamUrl")
    suspend fun measuredQuality(sourceId: Long, streamUrl: String): MeasuredQualityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeasuredQuality(entity: MeasuredQualityEntity)

    /** Qualité trouvée d'une ligne qui n'en annonçait pas (son badge apparaît partout). */
    @Query("UPDATE channels SET quality = :quality, qualityRank = :rank WHERE id = :id AND quality IS NULL")
    suspend fun fillQuality(id: Long, quality: String, rank: Int)

    /** Meilleure version d'une chaîne désignée par sa clé (chaîne précédente, dernière chaîne regardée). */
    @Query(
        """
        SELECT id FROM channels WHERE sourceId = :sourceId AND kind = 'LIVE' AND isPrimary = 1 AND itemKey = :itemKey
        ORDER BY qualityRank DESC, position LIMIT 1
        """,
    )
    suspend fun primaryIdByKey(sourceId: Long, itemKey: String): Long?

    /**
     * Nombre de films de la liste « Tous les films » : une ligne par film. La somme des catégories comptait deux fois
     * un film rangé dans deux catégories (12 419 annoncés pour 11 966 listés sur la vraie playlist, le 25/11/2026).
     */
    @Query("SELECT COUNT(*) FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'MOVIE' AND $MOVIE_GROUP_VISIBLE AND $MOVIE_VISIBLE")
    fun observeVisibleMovieCount(sourceId: Long): Flow<Int>

    /** Nombre de séries de la liste « Toutes les séries », mêmes conditions que [pageSeries]. */
    @Query(
        """
        SELECT COUNT(*) FROM channels
        WHERE sourceId = :sourceId AND kind = 'SERIES' AND isPrimary = 1 AND seriesName IS NOT NULL
          AND IFNULL(groupTitle, '') NOT IN $HIDDEN_SERIES_GROUPS
        """,
    )
    fun observeVisibleSeriesCount(sourceId: Long): Flow<Int>

    /** Nombre de chaînes de la liste « Toutes ». */
    @Query("SELECT COUNT(*) FROM channels c WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND $NOT_HIDDEN AND $BEST_VISIBLE")
    fun observeListedCount(sourceId: Long): Flow<Int>

    /** Meilleure version de la chaîne que le serveur enregistre (replay). */
    @Query(
        """
        SELECT * FROM channels
        WHERE sourceId = :sourceId AND kind = 'LIVE' AND variantKey = :variantKey AND variantKey != '' AND catchupDays > 0
        ORDER BY qualityRank DESC, position LIMIT 1
        """,
    )
    suspend fun recordedVersion(sourceId: Long, variantKey: String): ChannelEntity?

    /**
     * Meilleure version de la chaîne (pour l'affichage et le zapping) ; 4K masquée dans les réglages : la meilleure
     * des autres, pour ne pas afficher le logo « 4K » sur une image FHD.
     */
    @Query(
        """
        SELECT * FROM channels
        WHERE sourceId = :sourceId AND kind = 'LIVE' AND variantKey = :variantKey
        ORDER BY (qualityRank = 5 AND $UHD_HIDDEN), isPrimary DESC, qualityRank DESC, position LIMIT 1
        """,
    )
    suspend fun primaryOf(sourceId: Long, variantKey: String): ChannelEntity?

    /**
     * Chaînes associées au guide, la meilleure version visible d'abord : la première de chaque
     * identifiant de guide est celle qui diffuse ses programmes (section Foot). Une chaîne rangée
     * dans une catégorie masquée vient en dernier : un match qu'elle seule diffuse reste visible.
     */
    @Query(
        """
        SELECT c.epgChannelId, c.id, c.name, c.title, c.logoUrl FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.epgChannelId IS NOT NULL
        ORDER BY NOT ($NOT_HIDDEN), c.qualityRank DESC, c.position
        """,
    )
    suspend fun epgChannels(sourceId: Long): List<EpgChannelRow>

    /**
     * Chaînes dont le nom cite un championnat (« FR| DAZN LALIGA 2 (LIVE MATCH) ») : chaînes « événement »
     * possibles de la section Foot, la meilleure version visible d'abord (celles des catégories masquées
     * en dernier), avec la présence de programmes du guide entre [from] et [to].
     */
    @Query(
        """
        SELECT c.id, c.name, c.title, c.logoUrl, EXISTS (
            SELECT 1 FROM programmes p JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
            WHERE p.sourceId = c.sourceId AND p.epgChannelId = c.epgChannelId AND p.stopMillis > :from AND p.startMillis < :to
        ) AS hasGuide, c.streamUrl, c.originId
        FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE'
          AND (c.name LIKE '%liga%' OR c.name LIKE '%serie a%' OR c.name LIKE '%premier league%')
        ORDER BY NOT ($NOT_HIDDEN), c.qualityRank DESC, c.position
        """,
    )
    suspend fun eventChannelCandidates(sourceId: Long, from: Long, to: Long): List<EventChannelRow>

    /**
     * Chaînes dont le nom ou la catégorie cite [broadcaster] (« DAZN »), ou dont le nom cite [fighter] : celles qui peuvent
     * montrer une soirée de la section MMA absente du guide, triées ensuite par [tv.nextv.core.mma.BroadcasterChannels].
     * Une ligne par chaîne (sa version affichée), celles des catégories masquées en dernier, sans les séparateurs.
     */
    @Query(
        """
        SELECT c.id, c.name, c.title, c.logoUrl, c.groupTitle, c.french FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE'
          AND (c.name LIKE '%' || :broadcaster || '%' OR c.groupTitle LIKE '%' || :broadcaster || '%' OR c.name LIKE '%' || :fighter || '%')
          AND c.variantKey NOT LIKE '${LiveVariants.SEPARATOR_PREFIX}%' AND $SHOWN_VERSION
        ORDER BY NOT ($NOT_HIDDEN), c.listOrder
        """,
    )
    suspend fun broadcasterCandidates(sourceId: Long, broadcaster: String, fighter: String): List<BroadcasterChannelRow>

    /** Chaînes associées au guide, pour la grille des programmes (hors catégories masquées). */
    @Query(
        """
        SELECT c.id, c.name, $LIVE_TITLE, c.logoUrl, c.channelNumber, c.epgChannelId, c.itemKey, $CATCHUP_DAYS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.epgChannelId IS NOT NULL AND $LISTED
        ORDER BY c.listOrder LIMIT :limit
        """,
    )
    suspend fun guideChannels(sourceId: Long, filterGroup: Int, group: String, limit: Int): List<GuideChannelRow>

    /**
     * Versions visibles des chaînes associées au guide, la meilleure d'abord (lisible, puis meilleure
     * qualité) : la première de chaque identifiant de guide représente la chaîne, sans ses doublons
     * SD, HD, FHD ni ceux des autres catégories.
     */
    @Query(
        """
        SELECT c.id, c.name, c.title, c.logoUrl, c.epgChannelId, c.listOrder, c.itemKey, $CATCHUP_DAYS FROM channels c
        WHERE c.sourceId = :sourceId AND c.kind = 'LIVE' AND c.epgChannelId IS NOT NULL AND $NOT_HIDDEN
        ORDER BY c.streamSupport = 'UNSUPPORTED', c.qualityRank DESC, c.position
        """,
    )
    suspend fun guideVersions(sourceId: Long): List<GuideVersionRow>

    /**
     * Chaînes choisies pour « L'essentiel » (dans l'ordre d'ajout), chacune par sa meilleure version
     * associée au guide : une seule ligne par chaîne, quelle que soit la catégorie d'où elle vient.
     */
    @Query(
        """
        SELECT c.id, c.name, c.title, c.logoUrl, c.epgChannelId, c.listOrder, c.itemKey, $CATCHUP_DAYS
        FROM favorites f
        JOIN channels c ON c.id = (
            SELECT c2.id FROM channels c2
            WHERE c2.sourceId = f.sourceId AND c2.kind = 'LIVE' AND c2.itemKey = f.itemKey AND c2.epgChannelId IS NOT NULL
            ORDER BY c2.streamSupport = 'UNSUPPORTED', c2.qualityRank DESC, c2.position LIMIT 1
        )
        WHERE f.sourceId = :sourceId AND f.kind = 'GUIDE'
        ORDER BY f.position
        """,
    )
    suspend fun guideSelection(sourceId: Long): List<GuideVersionRow>

    /** Chaînes favorites associées au guide. */
    @Query(
        """
        SELECT c.id, c.name, c.title, c.logoUrl, c.channelNumber, c.epgChannelId, c.itemKey, $CATCHUP_DAYS
        FROM favorites f
        CROSS JOIN channels c ON c.sourceId = f.sourceId AND c.itemKey = f.itemKey AND c.kind = 'LIVE' AND $SHOWN_VERSION
        WHERE f.sourceId = :sourceId AND f.kind = 'LIVE' AND c.epgChannelId IS NOT NULL
        ORDER BY f.position
        """,
    )
    suspend fun guideFavoriteChannels(sourceId: Long): List<GuideChannelRow>
}

@Dao
interface FavoriteDao {
    /** Tous les favoris d'une playlist, de tous les types (télés reliées). */
    @Query("SELECT * FROM favorites WHERE sourceId = :sourceId")
    suspend fun all(sourceId: Long): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE sourceId = :sourceId AND kind = :kind ORDER BY position")
    suspend fun list(sourceId: Long, kind: String): List<FavoriteEntity>

    /** Favoris (chaînes, films, séries), sans les chaînes de « L'essentiel » du guide. */
    @Query("SELECT itemKey FROM favorites WHERE sourceId = :sourceId AND kind != 'GUIDE'")
    fun observeKeys(sourceId: Long): Flow<List<String>>

    @Query("SELECT itemKey FROM favorites WHERE sourceId = :sourceId AND kind = :kind")
    fun observeKeys(sourceId: Long, kind: String): Flow<List<String>>

    @Query("SELECT IFNULL(MAX(position), -1) FROM favorites WHERE sourceId = :sourceId AND kind = :kind")
    suspend fun maxPosition(sourceId: Long, kind: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(favorite: FavoriteEntity): Long

    @Query("DELETE FROM favorites WHERE sourceId = :sourceId AND kind = :kind AND itemKey = :itemKey")
    suspend fun delete(sourceId: Long, kind: String, itemKey: String): Int

    @Query("UPDATE favorites SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    /** Change la clé d'un favori. @return 0 si un autre favori porte déjà cette clé (rien n'est changé). */
    @Query("UPDATE OR IGNORE favorites SET itemKey = :itemKey WHERE id = :id")
    suspend fun setKey(id: Long, itemKey: String): Int

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun deleteById(id: Long)
}

/** Films et séries déjà vus (rangés en fin de liste). */
@Dao
interface SeenTitleDao {
    @Query("SELECT itemKey FROM seen_titles WHERE sourceId = :sourceId")
    suspend fun keys(sourceId: Long): List<String>

    @Query("DELETE FROM seen_titles WHERE sourceId = :sourceId")
    suspend fun clear(sourceId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(titles: List<SeenTitleEntity>)

    /** Remplace la liste d'une playlist en une seule écriture (les listes ne se rechargent qu'une fois). */
    @androidx.room.Transaction
    suspend fun replace(sourceId: Long, keys: Collection<String>) {
        clear(sourceId)
        if (keys.isNotEmpty()) insertAll(keys.map { SeenTitleEntity(sourceId, it) })
    }
}

/** Catégories masquées (les favoris restent toujours visibles). */
@Dao
interface HiddenGroupDao {
    /** Toutes les catégories masquées d'une playlist (télés reliées). */
    @Query("SELECT * FROM hidden_groups WHERE sourceId = :sourceId")
    suspend fun all(sourceId: Long): List<HiddenGroupEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun hide(group: HiddenGroupEntity)

    @Query("DELETE FROM hidden_groups WHERE sourceId = :sourceId AND kind = :kind AND title = :title")
    suspend fun show(sourceId: Long, kind: String, title: String)

    @Query("DELETE FROM hidden_groups WHERE sourceId = :sourceId AND kind = :kind")
    suspend fun showAll(sourceId: Long, kind: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun hideAll(groups: List<HiddenGroupEntity>)

    /** Remplace les éléments masqués d'un type (filtres des réglages) en une seule écriture. */
    @androidx.room.Transaction
    suspend fun replace(sourceId: Long, kind: String, titles: Collection<String>) {
        showAll(sourceId, kind)
        if (titles.isNotEmpty()) hideAll(titles.map { HiddenGroupEntity(sourceId, kind, it) })
    }

    @Query("SELECT EXISTS (SELECT 1 FROM hidden_groups WHERE sourceId = :sourceId AND kind = :kind AND title = :title)")
    suspend fun isHidden(sourceId: Long, kind: String, title: String): Boolean

    @Query("SELECT title FROM hidden_groups WHERE sourceId = :sourceId AND kind = :kind")
    suspend fun titles(sourceId: Long, kind: String): List<String>

    @Query("SELECT title FROM hidden_groups WHERE sourceId = :sourceId AND kind = :kind")
    fun observeTitles(sourceId: Long, kind: String): Flow<List<String>>

    /** Catégories masquées encore présentes dans la playlist (ou parmi les catégories par thème des chaînes rassemblées). */
    @Query(
        """
        SELECT COUNT(*) FROM hidden_groups h
        WHERE h.sourceId = :sourceId AND h.kind = :kind AND EXISTS (
            SELECT 1 FROM channels c WHERE c.sourceId = h.sourceId AND c.kind = h.kind
              AND (IFNULL(c.groupTitle, '') = h.title OR IFNULL(c.listGroup, '') = h.title)
        )
        """,
    )
    fun observeCount(sourceId: Long, kind: String): Flow<Int>
}

/** Chaînes du guide absentes de la playlist (section Foot). */
@Dao
interface GuideOnlyChannelDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(channels: List<GuideOnlyChannelEntity>)

    @Query("DELETE FROM guide_only_channels WHERE sourceId = :sourceId")
    suspend fun deleteForSource(sourceId: Long)

    @Query("SELECT * FROM guide_only_channels WHERE sourceId = :sourceId")
    suspend fun list(sourceId: Long): List<GuideOnlyChannelEntity>
}

/** Affiche TMDB en cache d'un titre (`null` : TMDB ne le connaît pas, ou sans affiche). */
data class CachedPoster(val cacheKey: String, val posterUrl: String?)

/**
 * Fiche TMDB trouvée pour un film de la playlist : le film désigné ([tmdbId]) et ses titres, français ([title]) et
 * original, pour reconnaître deux titres du même film (« Le Virtuose » et « The Virtuoso », voir MovieCopies).
 */
data class CachedMovieTitle(val cacheKey: String, val tmdbId: Long, val title: String, val originalTitle: String?, val year: Int?)

/**
 * Début des clés du cache TMDB des fiches des films et des séries (« v3|movie:titre:année »). Version de la recherche :
 * les « introuvables » enregistrés avant son amélioration sont ignorés.
 */
internal const val METADATA_CACHE_PREFIX = "v3|"

/** Fiches en cache des films : clés de « v3|movie: » (incluse) à « v3|movie; » (exclue). */
private const val MOVIE_CACHE_KEYS = "cacheKey >= '${METADATA_CACHE_PREFIX}movie:' AND cacheKey < '${METADATA_CACHE_PREFIX}movie;'"

@Dao
interface TmdbDao {
    @Query("SELECT * FROM tmdb_cache WHERE cacheKey = :cacheKey")
    suspend fun get(cacheKey: String): TmdbCacheEntity?

    /**
     * Retire les fiches lues avant [before] (titres qui ne sont plus consultés) ; rend leur nombre. Les fiches d'un film
     * trouvé sous plusieurs titres restent : la copie rangée sous l'autre titre ne s'affiche plus, sa fiche n'est donc
     * jamais relue, et sans elle le film réapparaîtrait en double.
     */
    @Query(
        """
        DELETE FROM tmdb_cache WHERE fetchedAt < :before
          AND NOT (found = 1 AND $MOVIE_CACHE_KEYS AND tmdbId IN (
            SELECT tmdbId FROM tmdb_cache WHERE found = 1 AND $MOVIE_CACHE_KEYS GROUP BY tmdbId HAVING COUNT(*) > 1))
        """,
    )
    suspend fun deleteOlderThan(before: Long): Int

    /** Fiches trouvées des films. */
    @Query("SELECT cacheKey, tmdbId, title, originalTitle, year FROM tmdb_cache WHERE found = 1 AND tmdbId > 0 AND $MOVIE_CACHE_KEYS")
    suspend fun movieTitles(): List<CachedMovieTitle>

    /** Fiches des titres sous lesquels le film [tmdbId] a été trouvé. */
    @Query("SELECT cacheKey, tmdbId, title, originalTitle, year FROM tmdb_cache WHERE found = 1 AND tmdbId = :tmdbId AND $MOVIE_CACHE_KEYS")
    suspend fun movieTitlesOf(tmdbId: Long): List<CachedMovieTitle>

    /** Affiches des fiches en cache (et titres que TMDB ne connaît pas : [CachedPoster.posterUrl] vide). */
    @Query("SELECT cacheKey, CASE WHEN found = 1 THEN posterUrl ELSE NULL END AS posterUrl FROM tmdb_cache")
    suspend fun posters(): List<CachedPoster>

    @Upsert
    suspend fun put(entry: TmdbCacheEntity)
}

@Dao
interface ProgrammeDao {
    @Insert
    suspend fun insertAll(programmes: List<ProgrammeEntity>)

    @Query("SELECT MAX(generation) FROM programmes WHERE sourceId = :sourceId")
    suspend fun maxGeneration(sourceId: Long): Long?

    @Query("DELETE FROM programmes WHERE sourceId = :sourceId AND generation != :keep")
    suspend fun deleteOtherGenerations(sourceId: Long, keep: Long)

    @Query("DELETE FROM programmes WHERE sourceId = :sourceId AND generation = :generation")
    suspend fun deleteGeneration(sourceId: Long, generation: Long)

    @Query("DELETE FROM programmes WHERE sourceId = :sourceId")
    suspend fun deleteForSource(sourceId: Long)

    /** Programmes en cours et à venir d'une chaîne. */
    @Query(
        """
        SELECT p.* FROM programmes p
        JOIN channels c ON c.sourceId = p.sourceId AND c.epgChannelId = p.epgChannelId
        JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE c.id = :channelId AND p.stopMillis > :from
        ORDER BY p.startMillis LIMIT :limit
        """,
    )
    suspend fun upcoming(channelId: Long, from: Long, limit: Int): List<ProgrammeEntity>

    /** Image d'un programme donnée par le guide (lanceur NixTV Home). */
    @Query("SELECT imageUrl FROM programmes WHERE id = :id")
    suspend fun imageUrl(id: Long): String?

    /**
     * Le guide en vigueur d'une source a-t-il un programme de ce titre commencé entre [from] et [to], et fini au plus
     * tard à [endedBy] (rediffusions) ? Une diffusion encore en cours n'en fait pas une : une autre chaîne qui ouvre son
     * antenne plus d'une heure avant le coup d'envoi, sous le titre du match, le diffuse en même temps (« Brentford /
     * Everton » marqué « Rediffusion » en plein direct sur Canal+, le 23/11/2026).
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM programmes p
            JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
            WHERE p.sourceId = :sourceId AND p.title = :title AND p.startMillis BETWEEN :from AND :to
                AND p.stopMillis <= :endedBy
        )
        """,
    )
    suspend fun airedBetween(sourceId: Long, title: String, from: Long, to: Long, endedBy: Long): Boolean

    /** Programmes visibles d'une source dans la fenêtre [from, to[. */
    @Query(
        """
        SELECT p.* FROM programmes p
        JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.stopMillis > :from AND p.startMillis < :to
          AND p.epgChannelId IN (:epgChannelIds)
        ORDER BY p.epgChannelId, p.startMillis
        """,
    )
    suspend fun inWindow(sourceId: Long, epgChannelIds: List<String>, from: Long, to: Long): List<ProgrammeEntity>

    /**
     * Programmes de la grille du guide dans la fenêtre [from, to[ : comme [inWindow], sans la description. La
     * grille couvre deux jours de centaines de chaînes : leurs descriptions (le gros du texte) pesaient des
     * dizaines de Mo en mémoire pour n'en afficher qu'une à la fois.
     */
    @Query(
        """
        SELECT p.id, p.epgChannelId, p.startMillis, p.stopMillis, p.title, p.subtitle, p.category, p.year, p.imageUrl
        FROM programmes p
        JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.stopMillis > :from AND p.startMillis < :to
          AND p.epgChannelId IN (:epgChannelIds)
        ORDER BY p.epgChannelId, p.startMillis
        """,
    )
    suspend fun gridWindow(sourceId: Long, epgChannelIds: List<String>, from: Long, to: Long): List<GridProgrammeRow>

    /** Description d'un programme de la grille (`null` : aucune, ou programme remplacé par un nouvel import du guide). */
    @Query("SELECT description FROM programmes WHERE id = :id")
    suspend fun description(id: Long): String?

    /**
     * Programmes qui peuvent être des matchs entre [from] et [to] : genre « Football », compétition
     * citée, ou programme sportif dont le titre oppose deux équipes. Le tri fin est fait par
     * [tv.nextv.core.football.FootballMatches] et [tv.nextv.core.football.BroadcastFinder].
     */
    @Query(
        """
        SELECT p.epgChannelId, p.title, p.subtitle, p.description, p.category, p.year, p.startMillis, p.stopMillis
        FROM programmes p
        JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.stopMillis > :from AND p.startMillis < :to
          AND (p.category LIKE '%foot%'
            OR p.title LIKE '%foot%' OR p.title LIKE '%ligue%' OR p.title LIKE '%league%' OR p.title LIKE '%liga%'
            OR p.title LIKE '%serie a%' OR p.title LIKE '%uefa%' OR p.title LIKE '%coupe%' OR p.title LIKE '%euro%'
            OR p.title LIKE '%nations%'
            OR p.subtitle LIKE '%foot%' OR p.subtitle LIKE '%ligue%' OR p.subtitle LIKE '%league%' OR p.subtitle LIKE '%liga%'
            OR p.subtitle LIKE '%serie a%' OR p.subtitle LIKE '%uefa%' OR p.subtitle LIKE '%coupe%' OR p.subtitle LIKE '%euro%'
            OR p.subtitle LIKE '%nations%'
            OR (p.category LIKE '%sport%' AND (p.title LIKE '% / %' OR p.title LIKE '% vs%' OR p.subtitle LIKE '% / %')))
        """,
    )
    suspend fun footballCandidates(sourceId: Long, from: Long, to: Long): List<FootballProgrammeRow>

    /**
     * Programmes qui peuvent être des galas de MMA entre [from] et [to] (organisation ou « MMA » cités) ; le tri fin
     * (magazines, résumés, autres disciplines) est fait par [tv.nextv.core.mma.MmaGuide].
     */
    @Query(
        """
        SELECT p.epgChannelId, p.title, p.subtitle, p.description, p.category, p.year, p.startMillis, p.stopMillis
        FROM programmes p
        JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.stopMillis > :from AND p.startMillis < :to
          AND (p.title LIKE '%mma%' OR p.title LIKE '%ufc%' OR p.title LIKE '%pfl%' OR p.title LIKE '%cage warriors%'
            OR p.title LIKE '%ksw%' OR p.title LIKE '%ares%' OR p.title LIKE '%hexagone%' OR p.title LIKE '%bellator%'
            OR p.title LIKE '%one championship%' OR p.title LIKE '%arts martiaux mixtes%'
            OR p.subtitle LIKE '%ufc%' OR p.subtitle LIKE '%pfl%' OR p.subtitle LIKE '%cage warriors%' OR p.subtitle LIKE '%ksw%'
            OR p.subtitle LIKE '%ares fighting%' OR p.subtitle LIKE '%hexagone%')
        ORDER BY p.startMillis
        """,
    )
    suspend fun mmaCandidates(sourceId: Long, from: Long, to: Long): List<FootballProgrammeRow>
}

@Dao
interface CredentialDao {
    @Query("SELECT * FROM source_credentials WHERE sourceId = :sourceId")
    suspend fun get(sourceId: Long): CredentialEntity?

    @Upsert
    suspend fun put(credential: CredentialEntity)

    @Query("DELETE FROM source_credentials WHERE sourceId = :sourceId")
    suspend fun delete(sourceId: Long)
}
