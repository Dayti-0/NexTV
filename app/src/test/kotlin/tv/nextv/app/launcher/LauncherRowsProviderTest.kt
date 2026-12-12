package tv.nextv.app.launcher

import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Looper
import coil3.SingletonImageLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.NexTvApplication
import tv.nextv.app.data.db.FavoriteEntity
import tv.nextv.app.data.db.ProgrammeEntity
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.app.ui.football.FootballMatch
import tv.nextv.app.ui.guide.GuideChannel
import tv.nextv.core.football.Competition
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Fournisseur des rangées du lanceur NixTV Home, interrogé pour de vrai (`contentResolver.query`) sur la vraie base de
 * l'application : chaînes favorites avec leur programme, « Reprendre », matchs, images ; jamais une adresse de flux, un
 * identifiant ou l'adresse du fournisseur (logos Xtream compris).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NexTvApplication::class)
class LauncherRowsProviderTest {

    private val application = RuntimeEnvironment.getApplication() as NexTvApplication
    private val container get() = application.container
    private val resolver get() = application.contentResolver

    /** Adresses du fournisseur (fictif), avec le compte dedans, comme une playlist Xtream. */
    private val host = "fournisseur.example"
    private val account = "username=jean&password=secret"

    private fun idle() {
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private data class Ids(val sourceId: Long, val tf1: Long, val france2: Long, val movie: Long, val episode: Long)

    private fun playlist(): Ids = runBlocking {
        val sourceId = container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://$host:8080/get.php?$account")))
        container.playlistStore.replaceChannels(
            sourceId,
            listOf(
                Channel(
                    position = 0, name = "TF1", stream = StreamDescriptor("http://$host:8080/live/jean/secret/1.ts"), kind = ContentKind.LIVE,
                    title = "TF1", logoUrl = "http://$host:8080/images/tf1.png?$account",
                ),
                Channel(
                    position = 1, name = "France 2", stream = StreamDescriptor("http://$host:8080/live/jean/secret/2.ts"), kind = ContentKind.LIVE,
                    title = "France 2", logoUrl = "https://logos.example.org/france2.png",
                ),
                Channel(
                    position = 2, name = "Le Film (2020)", stream = StreamDescriptor("http://$host:8080/movie/jean/secret/3.mkv"), kind = ContentKind.MOVIE,
                    title = "Le Film", year = 2020, logoUrl = "http://$host:8080/images/film.jpg?$account",
                ),
                Channel(
                    position = 3, name = "La Série S01 E02", stream = StreamDescriptor("http://$host:8080/series/jean/secret/4.mkv"), kind = ContentKind.SERIES,
                    title = "La Série", episode = tv.nextv.core.model.EpisodeInfo(seriesName = "La Série", season = 1, episode = 2),
                ),
            ),
        ) {}
        container.settings.setActivePlaylist(sourceId)
        val tf1 = checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1"))
        val france2 = checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:france 2"))
        val movieEntity = container.channelDao.moviesByKey(sourceId, listOf("movie:le film:2020")).single()
        val episode = container.channelDao.seriesRow(sourceId, null, 10).single().id
        Ids(sourceId, tf1, france2, movieEntity.id, episode)
    }

    private fun Cursor.rows(): List<Map<String, Any?>> = use { c ->
        val out = ArrayList<Map<String, Any?>>()
        while (c.moveToNext()) {
            out += (0 until c.columnCount).associate { i ->
                c.getColumnName(i) to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    else -> c.getString(i)
                }
            }
        }
        out
    }

    private fun query(path: String): Cursor = checkNotNull(resolver.query(Uri.parse("content://tv.nextv.app.launcher/$path"), null, null, null, null))

    @Test
    fun theLauncherReadsFavoritesProgrammesAndResumeWithoutAnyAddress() {
        Robolectric.setupContentProvider(LauncherRowsProvider::class.java, LauncherRows.AUTHORITY)
        val ids = playlist()
        val now = System.currentTimeMillis()
        val minute = 60_000L
        runBlocking {
            val favorites = container.favoriteDao
            favorites.insert(FavoriteEntity(sourceId = ids.sourceId, kind = "LIVE", itemKey = "live:france 2", title = "France 2", logoUrl = null, position = 0))
            favorites.insert(FavoriteEntity(sourceId = ids.sourceId, kind = "LIVE", itemKey = "live:tf1", title = "TF1", logoUrl = null, position = 1))
            container.channelDao.setEpg(ids.tf1, "tf1.fr")
            fun programme(title: String, start: Long, stop: Long, description: String? = null, image: String? = null) = ProgrammeEntity(
                sourceId = ids.sourceId, generation = 0, epgChannelId = "tf1.fr", startMillis = start, stopMillis = stop,
                title = title, subtitle = null, description = description, category = null, imageUrl = image,
            )
            container.programmeDao.insertAll(
                listOf(
                    programme("Le Journal", now - 70 * minute, now - 10 * minute),
                    programme("Koh-Lanta", now - 10 * minute, now + 50 * minute, "Les aventuriers arrivent sur l'île.", "https://guide.example.org/koh-lanta.jpg"),
                    programme("Esprits criminels", now + 50 * minute, now + 100 * minute),
                ),
            )
            val movie = checkNotNull(container.channelDao.get(ids.movie))
            // Fiche TMDB déjà lue par la fiche du film.
            container.tmdbDao.put(
                tv.nextv.app.data.db.TmdbCacheEntity(
                    cacheKey = tv.nextv.app.data.db.METADATA_CACHE_PREFIX + movie.itemKey, found = true, fetchedAt = now, tmdbId = 7,
                    title = "Le Film", overview = "Un film en cache.", year = 2020, rating = 7.08, voteCount = 900,
                    posterUrl = "https://image.tmdb.org/t/p/w500/affiche.jpg", backdropUrl = "https://image.tmdb.org/t/p/w1280/fond.jpg",
                ),
            )
            container.progress.save(ProgressEntity(ids.sourceId, movie.itemKey, "MOVIE", ids.movie, "Le Film", null, movie.logoUrl, 600_000, 3_600_000, 0))
            val episode = checkNotNull(container.channelDao.get(ids.episode))
            container.progress.save(ProgressEntity(ids.sourceId, episode.itemKey, "SERIES", ids.episode, "La Série", "S01E02", null, 300_000, 2_400_000, 0))
        }

        val info = query("info").rows()
        assertEquals(3L, info.single()["version"])

        val channels = query("channels")
        assertArrayEquals(LauncherRows.COLUMNS, channels.columnNames)
        val channelRows = channels.rows()
        println("Chaînes : $channelRows")
        assertEquals(listOf("France 2", "TF1"), channelRows.map { it["title"] })
        val tf1 = channelRows[1]
        assertEquals("chaine", tf1["kind"])
        assertEquals("chaine:${ids.tf1}", tf1["target"])
        assertEquals("Koh-Lanta", tf1["subtitle"])
        assertEquals("Les aventuriers arrivent sur l'île.", tf1["description"])
        assertEquals("Esprits criminels", tf1["next"])
        assertEquals(now - 10 * minute, tf1["start_ms"])
        assertEquals(now + 50 * minute, tf1["end_ms"])
        assertEquals("content://tv.nextv.app.launcher/image/logo/${ids.tf1}", tf1["image"])
        assertTrue("Fond : ${tf1["backdrop"]}", (tf1["backdrop"] as String).startsWith("content://tv.nextv.app.launcher/image/programme/"))
        // Sans guide : la chaîne est là, sans programme.
        assertEquals(null, channelRows[0]["subtitle"])

        val resume = query("resume").rows()
        println("Reprendre : $resume")
        assertEquals(2, resume.size)
        val film = resume.single { it["kind"] == "film" }
        assertEquals("film:${ids.movie}", film["target"])
        assertEquals("Le Film", film["title"])
        assertEquals(600_000L, film["position_ms"])
        assertEquals(3_600_000L, film["duration_ms"])
        assertEquals("content://tv.nextv.app.launcher/image/affiche/${ids.movie}", film["image"])
        assertEquals("content://tv.nextv.app.launcher/image/fond/${ids.movie}", film["backdrop"])
        assertEquals("Un film en cache.", film["description"])
        assertEquals("2020 · ★ 7,1", film["subtitle"])
        runBlocking {
            val rows = container.launcherRows
            assertEquals("https://image.tmdb.org/t/p/w1280/fond.jpg", rows.imageAddress(LauncherRows.IMAGE_BACKDROP, ids.movie))
            val programmeId = (tf1["backdrop"] as String).substringAfterLast('/').toLong()
            assertEquals("https://guide.example.org/koh-lanta.jpg", rows.imageAddress(LauncherRows.IMAGE_PROGRAMME, programmeId))
        }
        val episode = resume.single { it["kind"] == "episode" }
        assertEquals("episode:${ids.episode}", episode["target"])
        assertEquals("S01 E02", episode["subtitle"])

        // Pas de match connu ici (calendrier hors ligne) : rangée vide, sans erreur.
        val live = query("live")
        assertArrayEquals(LauncherRows.COLUMNS, live.columnNames)
        assertEquals(0, live.rows().size)

        // Jamais d'adresse : ni flux, ni compte, ni serveur du fournisseur, ni http.
        // Aperçu : une adresse locale (NixTV relaie le flux), jamais celle du fournisseur.
        assertTrue("Aperçu : ${tf1["preview"]}", (tf1["preview"] as String).startsWith("http://127.0.0.1:"))
        val everything = (channelRows + resume + info).flatMap { row -> row.filterKeys { it != "preview" }.values }.mapNotNull { it?.toString() } +
            channelRows.mapNotNull { (it["preview"] as String?)?.removePrefix("http://127.0.0.1") }
        for (forbidden in listOf("http://", "https://", "username=", "password=", host, "secret", "jean")) {
            assertFalse("« $forbidden » donné au lanceur : $everything", everything.any { it.contains(forbidden) })
        }
    }

    /** Image d'une chaîne : servie depuis le cache d'images de NixTV, sans son adresse (qui contient le compte). */
    @Test
    fun aLogoIsServedFromTheImageCache() {
        Robolectric.setupContentProvider(LauncherRowsProvider::class.java, LauncherRows.AUTHORITY)
        val ids = playlist()
        val address = "http://$host:8080/images/tf1.png?$account"
        val bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val cache = checkNotNull(SingletonImageLoader.get(application).diskCache)
        checkNotNull(cache.openEditor(address)).apply {
            cache.fileSystem.write(data) { write(bytes) }
            cache.fileSystem.write(metadata) { writeUtf8("") }
            commit()
        }
        val provider = LauncherRowsProvider().apply { attachInfo(application, null) }
        val read = provider.openFile(Uri.parse("content://tv.nextv.app.launcher/image/logo/${ids.tf1}"), "r")!!
            .let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes() } }
        assertArrayEquals(bytes, read)
        // Écriture refusée : lecture seule.
        assertTrue(runCatching { provider.openFile(Uri.parse("content://tv.nextv.app.launcher/image/logo/${ids.tf1}"), "w") }.isFailure)
        assertTrue(runCatching { provider.openFile(Uri.parse("content://tv.nextv.app.launcher/image/inconnu/${ids.tf1}"), "r") }.isFailure)
    }

    /** Favori ajouté : le lanceur est prévenu (il relit alors ses rangées). */
    @Test
    fun aNewFavoriteNotifiesTheLauncher() {
        val ids = playlist()
        var changes = 0
        resolver.registerContentObserver(LauncherRows.BASE_URI, true, object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                changes++
            }
        })
        // Notifications du changement de playlist active passées.
        Thread.sleep(2_500)
        idle()
        val before = changes
        runBlocking {
            container.favoriteDao.insert(FavoriteEntity(sourceId = ids.sourceId, kind = "LIVE", itemKey = "live:tf1", title = "TF1", logoUrl = null, position = 0))
        }
        val deadline = System.nanoTime() + 8_000_000_000L
        while (changes == before && System.nanoTime() < deadline) idle()
        assertTrue("Notifications : $before → $changes", changes > before)
    }

    /**
     * Dernières chaînes regardées (contrat version 3) : la plus récente en premier, avec leur logo et leur aperçu, sans
     * les favorites (déjà dans leur rangée) ; une chaîne regardée prévient le lanceur.
     */
    @Test
    fun recentChannelsComeNewestFirstWithoutFavorites() {
        Robolectric.setupContentProvider(LauncherRowsProvider::class.java, LauncherRows.AUTHORITY)
        val ids = playlist()
        var changes = 0
        resolver.registerContentObserver(LauncherRows.BASE_URI, true, object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                changes++
            }
        })
        // Notifications du changement de playlist active passées.
        Thread.sleep(2_500)
        idle()
        assertArrayEquals(LauncherRows.COLUMNS, query("recent").columnNames)
        // Les réglages (DataStore) restent d'un essai à l'autre dans la même machine Java : la liste peut déjà contenir
        // ces chaînes ; seul l'ordre après les deux ajouts compte.
        val before = changes
        runBlocking {
            container.settings.addRecentChannel(ids.sourceId, "live:france 2")
            container.settings.addRecentChannel(ids.sourceId, "live:tf1")
        }
        val deadline = System.nanoTime() + 8_000_000_000L
        while (changes == before && System.nanoTime() < deadline) idle()
        assertTrue("Chaîne regardée : lanceur prévenu ($before → $changes)", changes > before)
        val recent = query("recent").rows()
        println("Dernières chaînes : $recent")
        assertEquals(listOf("TF1", "France 2"), recent.map { it["title"] })
        val tf1 = recent.first()
        assertEquals("chaine", tf1["kind"])
        assertEquals("chaine:${ids.tf1}", tf1["target"])
        assertEquals("content://tv.nextv.app.launcher/image/logo/${ids.tf1}", tf1["image"])
        assertTrue("Aperçu : ${tf1["preview"]}", (tf1["preview"] as String).startsWith("http://127.0.0.1:"))
        // France 2 devient favorite : elle n'est plus que dans « Chaînes favorites ».
        runBlocking {
            container.favoriteDao.insert(FavoriteEntity(sourceId = ids.sourceId, kind = "LIVE", itemKey = "live:france 2", title = "France 2", logoUrl = null, position = 0))
        }
        assertEquals(listOf("TF1"), query("recent").rows().map { it["title"] })
        for (forbidden in listOf("username=", "password=", host, "secret", "jean")) {
            assertFalse(recent.flatMap { it.values }.any { it?.toString()?.contains(forbidden) == true })
        }
    }

    /**
     * Carte d'un match en direct (3.0.69) : l'aperçu vidéo de la chaîne qu'elle ouvre, adresse locale de NixTV comme pour
     * une chaîne favorite, jamais celle du fournisseur.
     */
    @Test
    fun liveMatchesCarryThePreviewOfTheirChannel() {
        val ids = playlist()
        val now = System.currentTimeMillis()
        val minute = 60_000L
        val tf1 = GuideChannel(id = ids.tf1, name = "TF1", number = null, logoUrl = null, programmes = emptyList())
        val rows = container.launcherRows
        rows.showMatches(
            listOf(
                FootballMatch(
                    competition = Competition.LIGUE_1, home = "Lyon", away = "Marseille", kickoffMillis = now - 30 * minute,
                    endMillis = now + 90 * minute, channel = tf1, channels = listOf(tf1), homeScore = 0, awayScore = 1, clock = "30'",
                    finished = false,
                ),
            ),
        )
        val live = runBlocking { rows.live(now) }.single()
        assertEquals("chaine:${ids.tf1}", live.target)
        val preview = checkNotNull(live.preview)
        assertTrue("Aperçu : $preview", preview.startsWith("http://127.0.0.1:") && preview.endsWith("/${ids.tf1}"))
        for (forbidden in listOf("username=", "password=", host, "secret", "jean")) assertFalse(preview.contains(forbidden))
    }

    /** Matchs : en cours ou dans moins de 30 min, avec une chaîne de la playlist ; ni fini, ni demain, ni sans chaîne. */
    @Test
    fun liveRowsKeepOnlyCurrentMatchesWithAChannel() {
        val now = 1_800_000_000_000L
        val minute = 60_000L
        val channel = GuideChannel(id = 42, name = "Canal+ Sport", number = null, logoUrl = "http://$host/logo.png?$account", programmes = emptyList())
        fun match(home: String, kickoff: Long, channels: List<GuideChannel> = listOf(channel), finished: Boolean = false) = FootballMatch(
            competition = Competition.LIGUE_1, home = home, away = "Marseille", kickoffMillis = kickoff, endMillis = kickoff + 120 * minute,
            channel = channels.firstOrNull(), channels = channels, homeScore = 1, awayScore = 0, clock = "63'", finished = finished,
        )
        val rows = LauncherRows.liveRowsOf(
            listOf(
                match("Lyon", now - 63 * minute),
                match("Lens", now + 20 * minute),
                match("Nice", now + 24 * 60 * minute),
                match("Brest", now - 10 * minute, channels = emptyList()),
                match("Rennes", now - 100 * minute, finished = true),
            ),
            now,
        )
        assertEquals(listOf("Lyon – Marseille", "Lens – Marseille"), rows.map { it.title })
        val lyon = rows.first()
        assertEquals("match", lyon.kind)
        assertEquals("chaine:42", lyon.target)
        assertEquals("Canal+ Sport", lyon.next)
        assertEquals("Ligue 1 · 1 – 0 · 63'", lyon.subtitle)
        assertEquals("content://tv.nextv.app.launcher/image/logo/42", lyon.image)
        assertEquals("Ligue 1", rows[1].subtitle)
    }
}
