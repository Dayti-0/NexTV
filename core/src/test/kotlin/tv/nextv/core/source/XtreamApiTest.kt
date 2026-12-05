package tv.nextv.core.source

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.HttpClientProvider
import tv.nextv.core.net.NetworkSettings

class XtreamApiTest {

    private val primary = MockWebServer()
    private val backup = MockWebServer()
    private val api = XtreamApi(HttpClientProvider(networkSettings = NetworkSettings(connectTimeoutMillis = 2_000, readTimeoutMillis = 2_000)))

    @Before
    fun setUp() {
        primary.start()
        backup.start()
    }

    @After
    fun tearDown() {
        primary.close()
        backup.close()
    }

    private val active = """
        {"user_info":{"username":"u","password":"p","auth":1,"status":"Active","exp_date":"1798761600","is_trial":"0",
        "active_cons":"1","max_connections":"2"},"server_info":{"timezone":"Europe/Paris","timestamp_now":1700000000}}
    """.trimIndent()

    @Test
    fun `account details are read from player_api`() {
        val info = XtreamApi.parseAccountInfo(active)!!

        assertTrue(info.active)
        assertEquals(1_798_761_600_000L, info.expiresAtMillis)
        assertFalse(info.trial)
        assertEquals(1, info.activeConnections)
        assertEquals(2, info.maxConnections)
        assertEquals("Europe/Paris", info.serverTimeZone)
    }

    @Test
    fun `refused or expired accounts are not active`() {
        val refused = XtreamApi.parseAccountInfo("""{"user_info":{"auth":0}}""")!!
        assertFalse(refused.authenticated)
        assertFalse(refused.active)

        val expired = XtreamApi.parseAccountInfo("""{"user_info":{"auth":1,"status":"Expired","exp_date":null,"is_trial":1}}""")!!
        assertFalse(expired.active)
        assertNull(expired.expiresAtMillis)
        assertTrue(expired.trial)

        assertNull(XtreamApi.parseAccountInfo("<html>Erreur</html>"))
    }

    @Test
    fun `the backup server answers when the main one fails`() = runBlocking {
        primary.enqueue(MockResponse.Builder().code(503).build())
        backup.enqueue(MockResponse.Builder().code(200).body(active).build())
        val source = PlaylistSource(
            name = "Test",
            location = SourceLocation.Remote(primary.url("/get.php?username=u&password=p&type=m3u_plus").toString()),
            mirrors = listOf(backup.url("/").toString().trimEnd('/')),
        )

        val info = api.accountInfo(source)

        assertEquals(2, info?.maxConnections)
        val request = backup.takeRequest()
        assertEquals("/player_api.php", request.url.encodedPath)
        assertEquals("u", request.url.queryParameter("username"))
        assertEquals("p", request.url.queryParameter("password"))
    }

    @Test
    fun `replay days are read from the list of live streams`() {
        val streams = """
            [{"num":1,"name":"TF1 \"HD\"","stream_type":"live","stream_id":101,"category_ids":[1,2],"tv_archive":1,
              "direct_source":"","tv_archive_duration":"7"},
             {"num":2,"name":"France 2","stream_id":"102","tv_archive":0,"tv_archive_duration":0},
             {"num":3,"name":"M6 {replay}","stream_id":103,"tv_archive":"1","tv_archive_duration":3,"extra":{"a":[{"b":"]"}]}},
             {"num":4,"stream_id":104,"tv_archive":1,"tv_archive_duration":null}]
        """.trimIndent()

        assertEquals(mapOf("101" to 7, "103" to 3), XtreamApi.readArchiveDays(streams.reader()))
        assertEquals(emptyMap<String, Int>(), XtreamApi.readArchiveDays("[]".reader()))
        assertNull(XtreamApi.readArchiveDays("""{"user_info":{"auth":0}}""".reader()))
    }

    @Test
    fun `replay days are requested with the live streams action`() = runBlocking {
        primary.enqueue(MockResponse.Builder().code(200).body("""[{"stream_id":5,"tv_archive":1,"tv_archive_duration":"2"}]""").build())
        val source = PlaylistSource(
            name = "Test",
            location = SourceLocation.Remote(primary.url("/get.php?username=u&password=p&type=m3u_plus").toString()),
        )

        assertEquals(mapOf("5" to 2), api.archiveDays(source))
        assertEquals("get_live_streams", primary.takeRequest().url.queryParameter("action"))
    }

    /** « Espanyol vs. Deportivo de La Coruña » en base64, comme le renvoient les serveurs. */
    private val espanyol = java.util.Base64.getEncoder().encodeToString("Espanyol vs. Deportivo de La Coruña".toByteArray())

    @Test
    fun `the provider guide of a channel is read with its titles decoded`() = runBlocking {
        primary.enqueue(
            MockResponse.Builder().code(200).body(
                """{"epg_listings":[
                  {"id":"1","title":"$espanyol","description":"","start":"2026-11-07 16:15:00","end":"2026-11-07 18:15:00",
                   "start_timestamp":"1762528500","stop_timestamp":"1762535700"},
                  {"id":"2","title":"Valencia vs. Real Madrid","start_timestamp":1762545600,"stop_timestamp":1762552800},
                  {"id":"3","title":"","start_timestamp":"1762560000","stop_timestamp":"1762567200"}
                ]}""",
            ).build(),
        )
        val source = PlaylistSource(
            name = "Test",
            location = SourceLocation.Remote(primary.url("/get.php?username=u&password=p&type=m3u_plus").toString()),
        )
        val programmes = api.shortEpg(source, "4321")!!
        assertEquals(listOf("Espanyol vs. Deportivo de La Coruña", "Valencia vs. Real Madrid"), programmes.map { it.title })
        assertEquals(1762528500_000L, programmes[0].startMillis)
        assertEquals(1762535700_000L, programmes[0].stopMillis)
        val request = primary.takeRequest().url
        assertEquals("get_short_epg", request.queryParameter("action"))
        assertEquals("4321", request.queryParameter("stream_id"))
    }

    @Test
    fun `titles sent in clear stay as they are`() {
        assertEquals("Valencia vs. Real Madrid", XtreamApi.plainText("Valencia vs. Real Madrid"))
        assertEquals("Live", XtreamApi.plainText("TGl2ZQ=="))
        // Mot qui ressemble à du base64 sans en être (texte illisible une fois décodé).
        assertEquals("DAZN", XtreamApi.plainText("DAZN"))
        assertNull(XtreamApi.parseShortEpg("<html>"))
        assertEquals(emptyList<XtreamProgramme>(), XtreamApi.parseShortEpg("""{"epg_listings":[]}"""))
    }

    @Test
    fun `playlists that are not Xtream accounts have no account details`() = runBlocking {
        assertNull(api.accountInfo(PlaylistSource(name = "M3U", location = SourceLocation.Remote(primary.url("/liste.m3u").toString()))))
    }

    /** Fiche d'un film : taille de l'image quand le serveur la donne, inconnue sinon (« video »: [] chez certains). */
    @Test
    fun vodVideoSize() {
        assertEquals(
            VodVideo(1920, 800),
            XtreamApi.parseVodVideo("""{"info":{"name":"Film","video":{"index":0,"codec_name":"h264","width":1920,"height":800}},"movie_data":{"stream_id":12}}"""),
        )
        assertEquals(VodVideo(3840, 2160), XtreamApi.parseVodVideo("""{"info":{"video":{"width":"3840","height":"2160"}}}"""))
        assertTrue(XtreamApi.parseVodVideo("""{"info":{"name":"Film","video":[]},"movie_data":{}}""")!!.unknown)
        assertTrue(XtreamApi.parseVodVideo("""{"info":[],"movie_data":{}}""")!!.unknown)
        assertNull(XtreamApi.parseVodVideo("<html>"))
    }
    @Test
    fun `series categories, series and episode durations are read`() {
        assertEquals(
            mapOf("12" to "Séries VF", "13" to "K-Drama"),
            XtreamApi.parseCategories("""[{"category_id":"12","category_name":"Séries VF","parent_id":0},{"category_id":13,"category_name":"K-Drama"}]"""),
        )
        assertEquals(
            listOf(XtreamSeries("345", "L'impératrice remariée (MULTI) FHD"), XtreamSeries("346", "Autre")),
            XtreamApi.readSeries("""[{"num":1,"name":"L'impératrice remariée (MULTI) FHD","series_id":345},{"name":"Autre","series_id":"346"},{"name":"Sans numéro"}]""".reader()),
        )
        // Fiche complète d'un vrai serveur : résumé, images, distribution et catégories en tableaux, texte échappé.
        assertEquals(
            listOf(XtreamSeries("4336", "Prisoner \"Le Retour\" (MULTI)", tmdbId = 311858, year = 2026), XtreamSeries("4337", "Suite")),
            XtreamApi.readSeries(
                """[{"num":1,"name":"Prisoner \"Le Retour\" (MULTI)","series_id":4336,"cover":"http:\/\/img\/a.jpg",
                "plot":"Un {faux} [texte], avec : des \u00e9l\u00e9ments","cast":"A, B","backdrop_path":["http:\/\/img\/b.jpg"],
                "category_ids":[12,13],"rating_5based":3.5,"releaseDate":"2026-04-30","tmdb":"311858","youtube_trailer":null},
                {"name":"  Suite ","series_id":"4337","info":{"tmdb":"1"},"tmdb":""}]""".reader(),
            ),
        )
        assertEquals(emptyList<XtreamSeries>(), XtreamApi.readSeries("[]".reader()))
        assertNull(XtreamApi.readSeries("""{"user_info":{"auth":0}}""".reader()))
        // Saisons en objet, durée en secondes ou en « hh:mm:ss » ; épisode sans durée : absent.
        val byObject = XtreamApi.parseEpisodeDurations(
            """{"seasons":[],"info":{"name":"S"},"episodes":{"1":[
              {"id":"1001","episode_num":1,"season":1,"info":{"duration_secs":3120,"duration":"00:52:00"}},
              {"id":"1002","episode_num":2,"season":1,"info":{"duration":"00:47:30"}},
              {"id":"1003","episode_num":3,"season":1,"info":{}}],
              "2":[{"id":1004,"episode_num":1,"info":{"duration_secs":"2700"}}]}}""",
        )
        assertEquals(mapOf("1001" to 3120, "1002" to 2850, "1004" to 2700), byObject)
        // Certains serveurs : un tableau de saisons.
        assertEquals(mapOf("7" to 1440), XtreamApi.parseEpisodeDurations("""{"episodes":[[{"id":"7","info":{"duration_secs":1440}}]]}"""))
        assertEquals(emptyMap<String, Int>(), XtreamApi.parseEpisodeDurations("""{"episodes":[]}"""))
        assertNull(XtreamApi.parseEpisodeDurations("<html>Erreur</html>"))
    }

    /** Identifiant TMDB et année d'une série, dans la liste des séries et dans sa fiche (quand le serveur les donne). */
    @Test
    fun readsTheTmdbIdAndYearOfASeries() {
        assertEquals(
            listOf(
                XtreamSeries("4336", "Prisoner (MULTI) FHD", tmdbId = 311858, year = 2026),
                XtreamSeries("12", "Sans fiche"),
                XtreamSeries("13", "Année seule", year = 1979),
            ),
            XtreamApi.readSeries(
                """[{"name":"Prisoner (MULTI) FHD","series_id":4336,"releaseDate":"2026-04-30","tmdb":"311858"},
                {"name":"Sans fiche","series_id":12,"tmdb":"0","releaseDate":""},
                {"name":"Année seule","series_id":13,"tmdb_id":null,"year":"1979"}]""".reader(),
            ),
        )
        val info = XtreamApi.parseSeriesInfo(
            """{"info":{"name":"Prisoner (MULTI) FHD","release_date":"2026-04-30","tmdb":311858},
            "episodes":{"1":[{"id":"1001","info":{"duration_secs":2700}}]}}""",
        )
        assertEquals(XtreamSeriesInfo(mapOf("1001" to 2700), tmdbId = 311858, year = 2026), info)
        assertEquals(XtreamSeriesInfo(emptyMap()), XtreamApi.parseSeriesInfo("""{"info":[],"episodes":[]}"""))
        assertNull(XtreamApi.parseSeriesInfo("<html>Erreur</html>"))
    }
}
