package tv.nextv.app.screenshots

import tv.nextv.app.ui.football.FootballMatch
import tv.nextv.app.ui.home.ChannelPreview
import tv.nextv.app.ui.home.HomeRows
import tv.nextv.app.ui.home.Discover
import tv.nextv.app.ui.home.Spotlight
import tv.nextv.app.ui.home.toPoster
import tv.nextv.app.ui.football.FootballUiState
import tv.nextv.core.football.Competition
import tv.nextv.core.football.MatchStatus
import tv.nextv.core.football.ScheduledMatch
import tv.nextv.core.football.Standing
import tv.nextv.core.football.TeamMatches
import tv.nextv.app.ui.football.TeamMatchesState
import tv.nextv.core.football.Team
import tv.nextv.app.data.catalog.MetadataState
import tv.nextv.app.data.progress.ProgressEntity
import tv.nextv.app.data.db.ChannelListRow
import tv.nextv.app.data.db.EpisodeRow
import tv.nextv.app.data.db.GroupRow
import tv.nextv.app.data.db.MovieRow
import tv.nextv.app.data.db.SeriesRow
import tv.nextv.app.ui.detail.DetailUiState
import tv.nextv.app.ui.detail.PlaylistItem
import tv.nextv.app.ui.detail.Season
import tv.nextv.app.ui.editor.EditorState
import tv.nextv.app.ui.editor.LocationMode
import tv.nextv.app.ui.guide.GuideChannel
import tv.nextv.app.ui.guide.GuideProgramme
import tv.nextv.app.ui.guide.GuideUiState
import tv.nextv.app.ui.guide.TonightRow
import tv.nextv.app.ui.guide.TonightUiState
import tv.nextv.app.ui.player.ChannelMenuState
import tv.nextv.app.ui.player.PlaybackInfo
import tv.nextv.app.ui.player.PlayerProgramme
import tv.nextv.app.ui.player.PlayerUiState
import tv.nextv.app.ui.settings.ProxyFormState
import tv.nextv.app.ui.settings.SettingsUiState
import tv.nextv.app.ui.sources.SourceItem
import tv.nextv.app.ui.sources.SourcesUiState
import tv.nextv.app.ui.startup.ContentSummary
import tv.nextv.app.ui.startup.StartupError
import tv.nextv.app.ui.startup.StartupStep
import tv.nextv.app.ui.startup.StartupUiState
import tv.nextv.core.error.InvalidUrlReason
import tv.nextv.core.error.SourceError
import tv.nextv.core.meta.MediaDetails
import tv.nextv.core.meta.MediaType
import tv.nextv.core.meta.TmdbError
import tv.nextv.core.model.EpgStatus
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceStatus
import tv.nextv.core.model.SourceWarning
import tv.nextv.core.model.StreamIssue
import tv.nextv.core.model.StreamSupport
import tv.nextv.core.net.ProxyScope
import tv.nextv.core.net.ProxyType
import tv.nextv.core.repository.SourceInputField

/** Données fictives des captures d'écran (noms de chaînes inventés). */
object SampleData {

    /** 29 octobre 2026, 20 h 47 (heure de Paris). */
    const val NOW = 1_793_303_220_000L
    private const val MINUTE = 60_000L

    val sources = SourcesUiState(
        loaded = true,
        activeId = 1,
        items = listOf(
            SourceItem(
                PlaylistSource(
                    id = 1,
                    name = "Bouquet Maison",
                    location = SourceLocation.Remote("https://iptv.example.com/get.php?username=alice&password=s3cret&type=m3u_plus"),
                    hasCredentials = true,
                    status = SourceStatus(
                        lastAttemptAtMillis = NOW - 12 * MINUTE,
                        lastSuccessAtMillis = NOW - 12 * MINUTE,
                        channelCount = 248,
                        epg = EpgStatus(
                            lastAttemptAtMillis = NOW - 12 * MINUTE,
                            lastSuccessAtMillis = NOW - 12 * MINUTE,
                            programmeCount = 3_412,
                            matchedChannelCount = 186,
                        ),
                    ),
                ),
                refreshing = false,
            ),
            SourceItem(
                PlaylistSource(
                    id = 2,
                    name = "Sport Live",
                    location = SourceLocation.Remote("https://sport.example.net/live.m3u8"),
                    status = SourceStatus(
                        lastAttemptAtMillis = NOW - 3 * 60 * MINUTE,
                        lastSuccessAtMillis = NOW - 3 * 60 * MINUTE,
                        channelCount = 42,
                    ),
                ),
                refreshing = false, // Barre de chargement indéterminée : animation infinie, la capture ne se terminerait pas.
            ),
            SourceItem(
                PlaylistSource(
                    id = 3,
                    name = "Serveur du salon",
                    location = SourceLocation.Remote("http://192.168.1.20:8080/tv.m3u"),
                    status = SourceStatus(
                        lastAttemptAtMillis = NOW - 5 * MINUTE,
                        lastSuccessAtMillis = NOW - 2 * 24 * 60 * MINUTE,
                        channelCount = 64,
                        error = SourceError.ConnectionFailed,
                        warnings = setOf(SourceWarning.UNSUPPORTED_STREAMS),
                    ),
                ),
                refreshing = false,
            ),
            SourceItem(
                PlaylistSource(
                    id = 4,
                    name = "Chaînes locales",
                    location = SourceLocation.LocalDocument("content://docs/chaines.m3u", "chaines.m3u"),
                ),
                refreshing = false,
            ),
        ),
    )

    /** Deux playlists, et celle qui les réunit, affichée à l'accueil. */
    val combinedSources = SourcesUiState(
        loaded = true,
        activeId = 5,
        items = listOf(
            SourceItem(
                PlaylistSource(
                    id = 5,
                    name = "Bouquet Maison + Sport Live",
                    location = SourceLocation.Combined(listOf(1, 2)),
                    status = SourceStatus(
                        lastAttemptAtMillis = NOW - 12 * MINUTE,
                        lastSuccessAtMillis = NOW - 12 * MINUTE,
                        channelCount = 290,
                        epg = EpgStatus(lastAttemptAtMillis = NOW, lastSuccessAtMillis = NOW, programmeCount = 3_900, matchedChannelCount = 201),
                    ),
                ),
                refreshing = false,
                parts = listOf("Bouquet Maison", "Sport Live"),
            ),
        ) + sources.items.take(2),
    )

    val groups = listOf(
        GroupRow("Information", 4),
        GroupRow("Sport", 3),
        GroupRow("Cinéma", 3),
        GroupRow("Découverte", 3),
        GroupRow("Jeunesse", 2),
        GroupRow("Musique", 2),
        GroupRow(null, 1),
    )

    private data class SampleChannel(
        val name: String,
        val group: String?,
        val now: String?,
        val startedMinutesAgo: Int = 30,
        val durationMinutes: Int = 60,
        val support: StreamSupport = StreamSupport.SUPPORTED,
        val issues: Set<StreamIssue> = emptySet(),
        val quality: String? = null,
        val variants: Int = 1,
    )

    private val sampleChannels = listOf(
        SampleChannel("Info 24", "Information", "Le journal du soir", 17, 45, quality = "FHD", variants = 3),
        SampleChannel("Monde Actu", "Information", "Grand reportage : les océans", 47, 90, quality = "HD", variants = 2),
        SampleChannel("Éco Direct", "Information", "La bourse en clair", 5, 30),
        SampleChannel("Météo Live", "Information", "Prévisions du week-end", 2, 15),
        SampleChannel("Sport+ 1", "Sport", "Ligue des champions : avant-match", 20, 40, quality = "FHD", variants = 4),
        SampleChannel("Sport+ 2", "Sport", "Rugby : le magazine", 35, 60),
        SampleChannel("Moto Arena", "Sport", null, support = StreamSupport.LIMITED, issues = setOf(StreamIssue.PROXY_NOT_APPLICABLE)),
        SampleChannel("Ciné Club", "Cinéma", "Le Grand Voyage", 40, 120, quality = "HD", variants = 2),
        SampleChannel("Séries Max", "Cinéma", "Enquêtes en série – S2E4", 12, 50),
        SampleChannel("Comédie !", "Cinéma", "Stand-up : la relève", 28, 60),
        SampleChannel("Docu Planète", "Découverte", "Les grands fauves", 15, 55),
        SampleChannel("Histoire TV", "Découverte", "Secrets de châteaux", 44, 52),
        SampleChannel("Voyage Monde", "Découverte", "Carnets d'Islande", 8, 30),
        SampleChannel("Jeunesse TV", "Jeunesse", "Les aventures de Pixel", 6, 25),
        SampleChannel("Mini Kids", "Jeunesse", null),
        SampleChannel("Musique Hits", "Musique", "Top 50 en direct", 33, 60),
        SampleChannel("Jazz Lounge", "Musique", null, support = StreamSupport.UNSUPPORTED, issues = setOf(StreamIssue.UNSUPPORTED_SCHEME)),
        SampleChannel("Chaîne test", null, null),
    )

    val channels: List<ChannelListRow> = sampleChannels.mapIndexed { index, channel ->
        val start = NOW - channel.startedMinutesAgo * MINUTE
        ChannelListRow(
            id = index + 1L,
            name = channel.name,
            title = channel.name,
            groupTitle = channel.group,
            logoUrl = null,
            channelNumber = (index + 1).toString(),
            streamSupport = channel.support.name,
            streamIssues = channel.issues.joinToString(",") { it.name },
            quality = channel.quality,
            variantCount = channel.variants,
            itemKey = "live:${channel.name.lowercase()}",
            nowTitle = channel.now,
            nowStart = channel.now?.let { start },
            nowStop = channel.now?.let { start + channel.durationMinutes * MINUTE },
        )
    }

    /** Favoris : quelques chaînes, dans l'ordre choisi. */
    val favoriteChannels: List<ChannelListRow> get() = listOf(channels[7], channels[0], channels[4], channels[10])

    val favoriteKeys: Set<String> get() = favoriteChannels.map { it.itemKey }.toSet() + movies[0].itemKey + movies[5].itemKey + series[0].itemKey

    private val movieTitles = listOf(
        "Le Grand Voyage" to 2023, "Nuit blanche à Lisbonne" to 2021, "Les Gardiens du phare" to 2019, "Opération Mistral" to 2024,
        "La Dernière Escale" to 2018, "Horizon 2080" to 2025, "Un été à Collioure" to 2022, "Le Chant des glaciers" to 2020,
        "Midi pile" to 2017, "Les Faussaires" to 2023, "Cap au nord" to 2016, "Les Ailes de papier" to 2024,
    )

    val movies: List<MovieRow> = movieTitles.mapIndexed { index, (title, year) ->
        MovieRow(
            id = 1_000L + index,
            title = title,
            year = year,
            logoUrl = null,
            groupTitle = if (index % 3 == 0) "Films | Aventure" else "Films | Drame",
            itemKey = "movie:${title.lowercase()}",
            streamSupport = "SUPPORTED",
            quality = listOf("UHD", "FHD", null, "HD")[index % 4],
        )
    }

    val movieGroups = listOf(GroupRow("Films | Aventure", 4), GroupRow("Films | Drame", 8), GroupRow("Films | Comédie", 12))

    private val seriesTitles = listOf(
        "Enquêtes en série" to 2022, "Les Héritiers" to 2020, "Station Orbitale" to 2024, "Brigade du port" to 2019,
        "La Maison d'en face" to 2021, "Code Atlas" to 2023, "Les Saisons de Marie" to 2018, "Frontières" to 2025,
    )

    val series: List<SeriesRow> = seriesTitles.mapIndexed { index, (title, year) ->
        SeriesRow(
            id = 2_000L + index * 100,
            title = title,
            year = year,
            logoUrl = null,
            groupTitle = "Séries | Policier",
            itemKey = "series:${title.lowercase()}",
            episodeCount = 6 + index * 3,
            quality = listOf("FHD", null, "UHD")[index % 3],
        )
    }

    val seriesGroups = listOf(GroupRow("Séries | Policier", 8), GroupRow("Séries | Science-fiction", 5))

    val movieDetail = DetailUiState(
        item = PlaylistItem(sourceId = 1, firstId = 1_000, title = "Le Grand Voyage", year = 2023, logoUrl = null, itemKey = "movie:le grand voyage", quality = "UHD"),
        metadata = MetadataState.Available(
            MediaDetails(
                tmdbId = 1,
                type = MediaType.MOVIE,
                title = "Le Grand Voyage",
                overview = "Trois amis d'enfance traversent l'Europe à bord d'un vieux combi pour tenir une promesse faite vingt ans plus tôt. " +
                    "Entre pannes, rencontres inattendues et secrets enfouis, le voyage les oblige à regarder en face ce qu'ils sont devenus.",
                tagline = "Certaines promesses ne connaissent pas de frontières.",
                year = 2023,
                rating = 7.6,
                voteCount = 1_842,
                genres = listOf("Aventure", "Comédie dramatique"),
                trailerYoutubeKey = "trailer",
                runtimeMinutes = 118,
            ),
        ),
        isFavorite = true,
    )

    val seriesDetail = DetailUiState(
        item = PlaylistItem(sourceId = 1, firstId = 2_000, title = "Enquêtes en série", year = 2022, logoUrl = null, itemKey = "series:enquetes en serie", quality = "FHD"),
        metadata = MetadataState.Unavailable(TmdbError.MISSING_KEY),
        seasons = listOf(1, 2).map { season ->
            Season(
                number = season,
                episodes = (1..(if (season == 1) 8 else 6)).map { episode ->
                    EpisodeRow(
                        id = 2_000L + season * 10 + episode,
                        name = "Enquêtes en série S0${season}E0$episode",
                        season = season,
                        episode = episode,
                        logoUrl = null,
                        streamSupport = "SUPPORTED",
                    )
                },
            )
        },
        selectedSeason = 1,
        // Durées lues sur TMDB pour la saison affichée (la dernière n'y figure pas : vignette sans durée).
        seasonRuntimes = mapOf(2 to mapOf(1 to 52, 2 to 47, 3 to 49, 4 to 61, 5 to 45)),
    )

    val startup = StartupUiState(
        percent = 68,
        step = StartupStep.EPG_DOWNLOAD,
        bytesReceived = 7_340_032,
        playlistName = "Bouquet Maison",
    )

    val startupError = StartupUiState(
        percent = 12,
        step = StartupStep.PLAYLIST,
        playlistName = "Bouquet Maison",
        error = StartupError("Le serveur ne répond pas (délai dépassé).", canContinue = true),
    )

    val startupSummary = ContentSummary(channels = 248, movies = 1_312, series = 186)

    val settings = SettingsUiState(
        loaded = true,
        playlist = sources.items.first().source,
        playlistCount = 4,
        autoQuality = true,
        tmdbKeySaved = true,
        guideDownloadedAt = NOW - 95 * MINUTE,
        proxyEnabled = false,
        version = "0.2.0",
    )

    val continueSeries = listOf(
        ProgressEntity(1, "series:enquêtes en série", "SERIES", 2_018, "Enquêtes en série", "S01E08", null, 754_000, 2_700_000, NOW),
        ProgressEntity(1, "series:les héritiers", "SERIES", 2_109, "Les Héritiers", "S02E03", null, 0, 0, NOW - 3_600_000),
        ProgressEntity(1, "series:code atlas", "SERIES", 2_501, "Code Atlas", "S01E02", null, 1_800_000, 3_000_000, NOW - 86_400_000),
    )

    val movieProgress = ProgressEntity(1, "movie:le grand voyage", "MOVIE", 1_000, "Le Grand Voyage", null, null, 2_530_000, 7_080_000, NOW)

    val playbackInfo = PlaybackInfo(
        videoMimeType = "video/hevc",
        width = 3840,
        height = 2160,
        frameRate = 50f,
        videoDecoder = "c2.example.hevc.decoder",
        hardwareDecoder = true,
        audioMimeType = "audio/eac3",
        audioChannels = 6,
        audioDecoder = "c2.android.eac3.decoder",
        droppedFrames = 37,
    )

    val menu = ChannelMenuState(open = true, currentChannelId = 8, initialIndex = 7)

    val guide: GuideUiState = run {
        val windowStart = NOW - NOW % (30 * MINUTE)
        val windowEnd = windowStart + 6 * 60 * MINUTE
        val titles = listOf(
            "Le journal du soir", "Débat de l'actualité", "Grand reportage", "Les grands fauves", "Le Grand Voyage",
            "Ligue des champions", "Enquêtes en série", "Top 50 en direct", "Secrets de châteaux", "Carnets d'Islande",
            "Météo", "Stand-up : la relève", "La bourse en clair", "Cuisine du monde", "Rétro foot", "Concert privé",
        )
        val durations = listOf(45, 30, 90, 55, 120, 60, 50, 35, 25, 75, 15, 40)
        val channels = sampleChannels.take(10).mapIndexed { index, channel ->
            var t = windowStart - ((index * 17L) % 50) * MINUTE
            var k = index
            val programmes = mutableListOf<GuideProgramme>()
            while (t < windowEnd) {
                val duration = durations[k % durations.size] * MINUTE
                programmes += GuideProgramme(
                    title = titles[(index * 3 + k) % titles.size],
                    startMillis = t,
                    stopMillis = t + duration,
                    description = "Un programme fictif utilisé pour les captures d'écran de NexTV, avec un résumé sur deux lignes.",
                    category = channel.group,
                )
                t += duration
                k++
            }
            GuideChannel(id = index + 1L, name = channel.name, number = (index + 1).toString(), logoUrl = null, programmes = programmes)
        }
        GuideUiState(loading = false, windowStart = windowStart, windowEnd = windowEnd, now = NOW, channels = channels)
    }

    val player = PlayerUiState(
        channelName = "Ciné Club",
        channelNumber = "8",
        sourceName = "Bouquet Maison",
        buffering = false,
        quality = "HD",
        qualityNotice = "Connexion lente : passage en HD",
        bandwidthMbps = 9.4,
        now = PlayerProgramme("Le Grand Voyage", NOW - 40 * MINUTE, NOW + 80 * MINUTE),
        next = PlayerProgramme("Court-métrages de minuit", NOW + 80 * MINUTE, NOW + 140 * MINUTE),
        channelVersion = 1,
    )

    val playerError = player.copy(
        channelName = "Sport+ 2",
        channelNumber = "6",
        now = null,
        next = null,
        quality = null,
        qualityNotice = null,
        bandwidthMbps = null,
        error = "Le serveur du flux ne répond pas (délai dépassé).\nLa lecture passe par le proxy configuré : vérifiez qu’il est joignable.",
    )

    val channelPreview = ChannelPreview(
        channel = channels[0],
        current = GuideProgramme(
            "Le 20h",
            NOW - 15 * MINUTE,
            NOW + 25 * MINUTE,
            description = "Toute l’actualité du jour en France et dans le monde, avec les invités du journal et la météo.",
        ),
        next = GuideProgramme("Météo", NOW + 25 * MINUTE, NOW + 30 * MINUTE),
        later = listOf(
            GuideProgramme("Grand débat : l’Europe en question", NOW + 30 * MINUTE, NOW + 95 * MINUTE),
            GuideProgramme("Le club de l’éco", NOW + 95 * MINUTE, NOW + 125 * MINUTE),
            GuideProgramme("Journal de la nuit", NOW + 125 * MINUTE, NOW + 140 * MINUTE),
        ),
    )

    /** « Ce soir » : programme du soir des chaînes de la TNT puis des autres. */
    val tonight: TonightUiState = run {
        val evening = java.util.Calendar.getInstance().apply {
            timeInMillis = NOW
            set(java.util.Calendar.HOUR_OF_DAY, 21)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        fun p(title: String, start: Int, minutes: Int, category: String, description: String? = null) =
            GuideProgramme(title, evening + start * MINUTE, evening + (start + minutes) * MINUTE, description = description, category = category)
        val lines = listOf(
            Triple("1", "TF1", p("Le Grand Voyage", 10, 115, "Film", "Un explorateur part sur les traces de son grand-père, disparu dans le Grand Nord il y a cinquante ans.") to p("Esprits criminels", 125, 50, "Série policière")),
            Triple("2", "France 2", p("Envoyé spécial", 10, 110, "Magazine") to p("Complément d’enquête", 120, 60, "Magazine")),
            Triple("3", "France 3", p("Meurtres à Collioure", 5, 95, "Téléfilm policier") to p("Le monde en face", 105, 70, "Documentaire")),
            Triple("4", "France 4", p("Le Lac des cygnes", 0, 140, "Spectacle") to null),
            Triple("5", "France 5", p("La Grande Librairie", 0, 90, "Magazine littéraire") to p("C dans l’air", 95, 65, "Débat")),
            Triple("6", "M6", p("Zone interdite", 10, 125, "Magazine") to p("Enquête exclusive", 135, 70, "Magazine")),
            Triple("7", "Arte", p("Les Gardiens du phare", -5, 105, "Film") to p("Court-circuit", 100, 45, "Courts métrages")),
            Triple(null, "Ciné Club", p("Nuit blanche à Lisbonne", 0, 100, "Film") to p("Les Faussaires", 105, 110, "Film")),
        )
        TonightUiState(
            loading = false,
            day = 0,
            evenings = (0 until 7).map { evening + it * 24 * 60 * MINUTE },
            rows = lines.mapIndexed { index, (number, name, programmes) ->
                TonightRow(GuideChannel(500L + index, name, number, null, emptyList()), programmes.first, programmes.second)
            },
            now = NOW,
        )
    }

    /** Rangées de l'interface « Streaming » : éléments de chaque catégorie. */
    val rows = HomeRows(
        channels = { group, limit -> channels.filter { it.groupTitle.orEmpty() == group }.take(limit) },
        movies = { group, limit -> movies.filter { it.groupTitle == group }.ifEmpty { movies.reversed() }.take(limit) },
        series = { group, limit -> series.filter { it.groupTitle == group }.ifEmpty { series.reversed() }.take(limit) },
    )

    val movieDiscover = Discover(
        trending = movies.take(6).map { it.toPoster().copy(rating = 7.8) },
        newest = movies.drop(4).take(6).map { it.toPoster() },
        recommended = movies.drop(2).take(5).map { it.toPoster() },
        recommendedFrom = movies[1].title,
    )

    val seriesDiscover = Discover(
        trending = series.take(5).map { it.toPoster() },
        newest = series.drop(3).map { it.toPoster() },
    )

    val spotlight = Spotlight(
        movies[0].toPoster(),
        MediaDetails(
            tmdbId = 1,
            type = MediaType.MOVIE,
            title = movies[0].title,
            overview = "Une enquêtrice reprend une affaire classée depuis vingt ans et découvre que le principal témoin vit toujours dans le village, sous un autre nom.",
            tagline = "Certaines vérités refont surface.",
            year = movies[0].year,
            rating = 7.6,
            voteCount = 1200,
            genres = listOf("Thriller", "Drame"),
            runtimeMinutes = 118,
        ),
    )

    val seriesSpotlight = Spotlight(
        series[0].toPoster(),
        MediaDetails(
            tmdbId = 2,
            type = MediaType.SERIES,
            title = series[0].title,
            overview = "Une brigade de police judiciaire enchaîne les affaires dans une ville portuaire où chacun a quelque chose à cacher.",
            year = series[0].year,
            rating = 8.1,
            voteCount = 800,
            genres = listOf("Policier"),
            seasonCount = 3,
        ),
    )

    private fun mmaFight(a: String, aCountry: String, b: String, bCountry: String, weight: String, start: Long, main: Boolean, winner: Int? = null) =
        tv.nextv.core.mma.MmaFight(
            weightClass = weight,
            fighters = listOf(
                tv.nextv.core.mma.MmaFighter(a, country = aCountry, record = "19-3-0", espnId = "1"),
                tv.nextv.core.mma.MmaFighter(b, country = bCountry, record = "14-2-0", espnId = "2"),
            ),
            startMillis = start,
            mainCard = main,
            result = winner?.let { tv.nextv.core.mma.MmaResult(it, 3, "5:00", decision = true) },
        )

    val mma = tv.nextv.app.ui.mma.MmaUiState(
        loading = false,
        now = NOW,
        cards = listOf(
            tv.nextv.app.ui.mma.MmaCard(
                tv.nextv.core.mma.MmaPromotion.UFC, "UFC Fight Night: Adesanya vs Magomedov", NOW - 2 * 60 * MINUTE, NOW - 30 * MINUTE, NOW + 3 * 60 * MINUTE,
                event = tv.nextv.core.mma.MmaEvent(
                    "1", tv.nextv.core.mma.MmaPromotion.UFC, "UFC Fight Night: Adesanya vs Magomedov", NOW - 2 * 60 * MINUTE, NOW - 30 * MINUTE,
                    listOf(
                        mmaFight("Israel Adesanya", "Nigeria", "Shara Magomedov", "Russie", "Poids moyens", NOW - 30 * MINUTE, true),
                        mmaFight("Ian Machado Garry", "Irlande", "Yaroslav Amosov", "Ukraine", "Poids mi-moyens", NOW - 30 * MINUTE, true, winner = 0),
                        mmaFight("Serghei Spivac", "Moldavie", "Mario Pinto", "Portugal", "Poids lourds", NOW - 30 * MINUTE, true, winner = 1),
                        mmaFight("Levan Chokheli", "Géorgie", "Islam Dulatov", "Allemagne", "Poids mi-moyens", NOW - 30 * MINUTE, true),
                        mmaFight("Mairon Santos", "Brésil", "Akbar Abdullaev", "Ouzbékistan", "Poids légers", NOW - 30 * MINUTE, true),
                        mmaFight("Magomed Tuchalov", "Russie", "Ion Cutelaba", "Moldavie", "Poids mi-lourds", NOW - 30 * MINUTE, true),
                        mmaFight("Zakaria Bouchemla", "France", "Amine Hadjouti", "France", "Poids coqs", NOW - 2 * 60 * MINUTE, false, winner = 1),
                        mmaFight("Lorenzo Mackenzie", "Écosse", "Steve Kowalski", "Allemagne", "Poids plumes", NOW - 2 * 60 * MINUTE, false, winner = 0),
                        mmaFight("Ali Kaya", "Turquie", "Ben Ford", "Angleterre", "Poids plumes", NOW - 2 * 60 * MINUTE, false, winner = 1),
                        mmaFight("Shoaib Yousaf", "Angleterre", "John Mitchell", "Irlande", "Poids légers", NOW - 2 * 60 * MINUTE, false, winner = 1),
                        mmaFight("Diyar Nurgozhay", "Kazakhstan", "Alik Lorenz", "États-Unis", "Poids mi-lourds", NOW - 2 * 60 * MINUTE, false),
                        mmaFight("Nikolas Motta", "États-Unis", "Dom Mar Fan", "Australie", "Poids légers", NOW - 2 * 60 * MINUTE, false),
                        mmaFight("Valter Walker", "Brésil", "Kennedy Nzechukwu", "Nigeria", "Poids lourds", NOW - 2 * 60 * MINUTE, false),
                    ),
                    venue = "Paris, Accor Arena",
                ),
                channels = listOf(GuideChannel(301L, "RMC Sport 1", null, null, emptyList()), GuideChannel(302L, "RMC Sport 1 FHD", null, null, emptyList())),
                programme = tv.nextv.app.ui.guide.GuideProgramme("MMA : UFC", NOW - 30 * MINUTE, NOW + 2 * 60 * MINUTE, "Dupont / Silva", null, "Sports de combat", null),
            ),
            tv.nextv.app.ui.mma.MmaCard(
                tv.nextv.core.mma.MmaPromotion.CAGE_WARRIORS, "Cage Warriors", NOW + 26 * 60 * MINUTE, null, NOW + 29 * 60 * MINUTE,
                channels = listOf(GuideChannel(301L, "RMC Sport 1", null, null, emptyList())),
                programme = tv.nextv.app.ui.guide.GuideProgramme("MMA : Cage Warriors", NOW + 26 * 60 * MINUTE, NOW + 29 * 60 * MINUTE, null, null, null, null),
            ),
            tv.nextv.app.ui.mma.MmaCard(
                tv.nextv.core.mma.MmaPromotion.PFL, "PFL Lyon : Lapilus – McKee", NOW + 50 * 60 * MINUTE, NOW + 54 * 60 * MINUTE, NOW + 58 * 60 * MINUTE,
                event = tv.nextv.core.mma.MmaEvent(
                    "2", tv.nextv.core.mma.MmaPromotion.PFL, "PFL Lyon : Lapilus – McKee", NOW + 50 * 60 * MINUTE, NOW + 54 * 60 * MINUTE,
                    listOf(mmaFight("Taylor Lapilus", "France", "Mitch McKee", "États-Unis", "Poids coqs", NOW + 54 * 60 * MINUTE, true)),
                ),
                channels = listOf(GuideChannel(301L, "RMC Sport 1", null, null, emptyList())),
                usualChannel = true,
            ),
            tv.nextv.app.ui.mma.MmaCard(
                tv.nextv.core.mma.MmaPromotion.KSW, "KSW 124: Pawlak vs. Kuberski", NOW + 51 * 60 * MINUTE, null, NOW + 57 * 60 * MINUTE,
                event = tv.nextv.core.mma.MmaEvent(
                    "3", tv.nextv.core.mma.MmaPromotion.KSW, "KSW 124: Pawlak vs. Kuberski", NOW + 51 * 60 * MINUTE, null,
                    listOf(mmaFight("Pawel Pawlak", "Pologne", "Piotr Kuberski", "Pologne", "Poids moyens · ceinture", NOW + 51 * 60 * MINUTE, true)),
                    timeKnown = false,
                ),
                channels = listOf(GuideChannel(301L, "RMC Sport 1", null, null, emptyList())),
                usualChannel = true,
                timeKnown = false,
            ),
            tv.nextv.app.ui.mma.MmaCard(
                tv.nextv.core.mma.MmaPromotion.ARES, "ARES 45", NOW + 52 * 60 * MINUTE, null, NOW + 55 * 60 * MINUTE,
                channels = listOf(GuideChannel(401L, "Canal+ Sport 360", null, null, emptyList()), GuideChannel(402L, "CANAL+ SPORT 3", null, null, emptyList())),
                airings = listOf(
                    tv.nextv.app.ui.mma.MmaAiring("Canal+ Sport 360", NOW + 52 * 60 * MINUTE, NOW + 53 * 60 * MINUTE + 45 * MINUTE, "MMA : ARES Fighting Championship"),
                    tv.nextv.app.ui.mma.MmaAiring("Canal+ Sport 360", NOW + 53 * 60 * MINUTE + 45 * MINUTE, NOW + 55 * 60 * MINUTE, "MMA : ARES Fighting Championship"),
                    tv.nextv.app.ui.mma.MmaAiring("CANAL+ SPORT 3", NOW + 52 * 60 * MINUTE, NOW + 53 * 60 * MINUTE + 45 * MINUTE, "ARES 45. 1re partie"),
                    tv.nextv.app.ui.mma.MmaAiring("CANAL+ SPORT 3", NOW + 53 * 60 * MINUTE + 45 * MINUTE, NOW + 55 * 60 * MINUTE, "Partie 2"),
                ),
                programme = tv.nextv.app.ui.guide.GuideProgramme("ARES 45. 1re partie", NOW + 52 * 60 * MINUTE, NOW + 55 * 60 * MINUTE, "ARES Fighting Championship", null, null, null),
            ),
        ),
    )

    val football = FootballUiState(
        loading = false,
        now = NOW,
        matches = listOf(
            Triple(Competition.LIGUE_1, "Canal+ Sport", "PSG / Marseille") to (NOW - 40 * MINUTE),
            Triple(Competition.PREMIER_LEAGUE, "FR| CANAL+ HDR (Résolution Exclusive)", "Chelsea / Man United") to (NOW + 75 * MINUTE),
            // Absents du guide.
            Triple(Competition.SERIE_A, null, "Cagliari / Frosinone") to (NOW + 75 * MINUTE),
            Triple(Competition.SERIE_A, null, "Torino / Lecce") to (NOW + 75 * MINUTE),
            Triple(Competition.LA_LIGA, null, "Málaga / Racing") to (NOW + 90 * MINUTE),
            Triple(Competition.LA_LIGA, null, "Real Madrid / Barça") to (NOW + 3 * 60 * MINUTE),
            Triple(Competition.CHAMPIONS_LEAGUE, "beIN Sports 1", "Bayern / Inter") to (NOW + 26 * 60 * MINUTE),
            Triple(Competition.EUROPA_LEAGUE, "Canal+ Live 2", "Lyon / AS Rome") to (NOW + 27 * 60 * MINUTE),
            Triple(Competition.LIGUE_1, "Ligue 1+", "Lens / Lille") to (NOW + 50 * 60 * MINUTE),
        ).mapIndexed { index, (match, start) ->
            val (competition, channel, teams) = match
            val (home, away) = teams.split(" / ")
            FootballMatch(
                competition = competition,
                home = home,
                away = away,
                kickoffMillis = start,
                endMillis = start + 115 * MINUTE,
                channel = channel?.let { GuideChannel(100L + index, it, null, null, emptyList()) },
                programme = channel?.let {
                    GuideProgramme("Football : ${competition.label}", start, start + 115 * MINUTE, teams, "Match de ${competition.label}.", "Football")
                },
                // Chaîne connue du guide mais absente de la playlist.
                guideChannel = if (teams == "Real Madrid / Barça") "DAZN 1" else null,
                otherChannels = if (index == 0) 2 else 0,
                homeScore = if (index == 0) 1 else null,
                clock = if (index == 0) "67'" else null,
                awayScore = if (index == 0) 0 else null,
            )
        },
    )

    /** Fiche du PSG : trois derniers matchs et deux prochains. */
    val teamMatches: TeamMatchesState = run {
        val psg = Team("Paris Saint-Germain FC", "PSG", "PSG", null, id = 524)
        fun match(id: Long, competition: Competition, home: Team, away: Team, days: Int, score: Pair<Int, Int>?) = ScheduledMatch(
            id = id,
            competition = competition,
            kickoffMillis = NOW + days * 24 * 60 * MINUTE,
            status = if (score != null) MatchStatus.FINISHED else MatchStatus.SCHEDULED,
            home = home,
            away = away,
            homeScore = score?.first,
            awayScore = score?.second,
        )
        val om = Team("Olympique de Marseille", "Marseille", "OM", null, id = 516)
        val monaco = Team("AS Monaco FC", "Monaco", "ASM", null, id = 548)
        val bayern = Team("FC Bayern München", "Bayern", "FCB", null, id = 5)
        val lens = Team("Racing Club de Lens", "Lens", "RCL", null, id = 546)
        TeamMatchesState.Loaded(
            psg,
            TeamMatches(
                last = listOf(
                    match(1, Competition.LIGUE_1, monaco, psg, -4, 1 to 1),
                    match(2, Competition.CHAMPIONS_LEAGUE, psg, bayern, -8, 2 to 1),
                    match(3, Competition.LIGUE_1, om, psg, -12, 1 to 0),
                ),
                next = listOf(
                    match(4, Competition.LIGUE_1, psg, lens, 3, null),
                    match(5, Competition.CHAMPIONS_LEAGUE, bayern, psg, 7, null),
                ),
            ),
        )
    }

    /** Classement de Ligue 1. */
    val standings = listOf(
        "Paris Saint-Germain FC" to "PSG",
        "Olympique de Marseille" to "Marseille",
        "AS Monaco FC" to "Monaco",
        "Lille OSC" to "Lille",
        "Racing Club de Lens" to "Lens",
        "Olympique Lyonnais" to "Lyon",
        "OGC Nice" to "Nice",
        "Stade Rennais FC 1901" to "Rennes",
    ).mapIndexed { index, (name, short) ->
        val won = 8 - index
        val draw = index % 3
        Standing(
            position = index + 1,
            team = Team(name, short, null, null),
            played = 10,
            won = won,
            draw = draw,
            lost = 10 - won - draw,
            goalDifference = 16 - 4 * index,
            points = 3 * won + draw,
        )
    }

    val editor = EditorState(
        name = "Bouquet Maison",
        mode = LocationMode.URL,
        url = "https://iptv.example.com/get.php?type=m3u_plus",
        username = "alice",
        password = "s3cret",
    )

    val editorXtream = EditorState(
        name = "Bouquet Maison",
        mode = LocationMode.XTREAM,
        server = "http://iptv.example.com:8080",
        xtreamUsername = "alice",
        xtreamPassword = "s3cret",
    )

    val editorWithErrors = EditorState(
        name = "",
        mode = LocationMode.URL,
        url = "iptv.example.com/liste.m3u",
        errors = mapOf(SourceInputField.LOCATION to SourceError.InvalidUrl(InvalidUrlReason.MISSING_SCHEME)),
    )

    val proxy = ProxyFormState(
        loading = false,
        enabled = true,
        type = ProxyType.HTTP,
        host = "proxy.example.com",
        port = "3128",
        username = "salon",
        password = "motdepasse",
        scopes = setOf(ProxyScope.PLAYLISTS, ProxyScope.EPG, ProxyScope.STREAMS),
        bypassLocal = true,
    )
}
