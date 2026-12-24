package tv.nextv.app.screenshots

import coil3.asImage
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.nextv.app.data.settings.AspectMode
import tv.nextv.app.ui.player.PlayerTracks
import tv.nextv.app.ui.player.PlayerOptionsPanel
import tv.nextv.app.CrashLog
import tv.nextv.app.data.db.GroupVisibilityRow
import tv.nextv.app.data.settings.GridColumns
import tv.nextv.app.data.update.UpdateState
import tv.nextv.app.ui.detail.DetailContent
import tv.nextv.app.ui.editor.SourceEditorContent
import tv.nextv.app.ui.guide.GuideContent
import tv.nextv.app.ui.guide.GuideViewModel
import tv.nextv.app.ui.guide.ProgrammeSheetContent
import tv.nextv.app.ui.home.Category
import tv.nextv.app.ui.home.HomeActions
import tv.nextv.app.ui.home.HomeContent
import tv.nextv.app.ui.home.PremiumFavorites
import tv.nextv.app.ui.home.HomeLayout
import tv.nextv.app.ui.home.PremiumResume
import tv.nextv.core.stream.QualityTarget
import tv.nextv.app.ui.player.NextEpisode
import tv.nextv.app.ui.player.VodInfo
import tv.nextv.app.ui.player.UpNextCard
import tv.nextv.app.ui.player.FilmControls
import tv.nextv.app.ui.settings.AppearanceContent
import tv.nextv.app.ui.home.HomeSection
import tv.nextv.app.ui.home.PremiumMenu
import tv.nextv.app.ui.home.ReorderState
import tv.nextv.app.ui.player.MenuChannel
import tv.nextv.app.ui.player.ChannelMenu
import tv.nextv.app.ui.player.MenuProgramme
import tv.nextv.app.ui.player.PlaybackInfoPanel
import tv.nextv.app.ui.player.ResumePrompt
import tv.nextv.app.ui.player.ResumePromptCard
import tv.nextv.app.ui.player.PlayerOverlay
import tv.nextv.app.ui.football.FootballContent
import tv.nextv.app.ui.football.StandingsState
import tv.nextv.app.ui.football.TeamSheetContent
import tv.nextv.app.ui.guide.GuideProgramme
import tv.nextv.app.ui.update.UpdateDialog
import tv.nextv.core.football.Competition
import tv.nextv.app.ui.settings.ChannelGroupsContent
import tv.nextv.app.ui.settings.ProxySettingsContent
import tv.nextv.app.ui.settings.SettingsContent
import tv.nextv.app.ui.settings.SettingsPage
import tv.nextv.app.ui.settings.QuickSetupContent
import tv.nextv.app.ui.settings.QuickSetupStep
import tv.nextv.app.ui.sources.SourcesContent
import tv.nextv.app.ui.startup.StartupContent
import tv.nextv.app.ui.startup.StartupStep
import tv.nextv.app.ui.startup.WelcomeScreen
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.app.ui.player.CenterIndicator
import tv.nextv.app.ui.player.PlayerMatch
import tv.nextv.app.ui.player.PlayerProgramme
import tv.nextv.core.log.Redactor
import tv.nextv.core.model.ContentKind
import java.util.TimeZone
import tv.nextv.core.update.AppRelease

/**
 * Captures d'écran des écrans principaux, générées par `./gradlew :app:recordRoborazziDebug`
 * dans `app/build/screenshots/`. Les écrans sont rendus avec des données fictives ([SampleData]).
 */
abstract class ScreenshotSuite(private val device: String) {

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))
    }

    private fun capture(name: String, theme: ThemeStyle = ThemeStyle.NIGHT, content: @Composable () -> Unit) {
        val path = "build/screenshots/${device}_$name.png"
        try {
            captureRoboImage(path) { NexTvTheme(theme) { content() } }
        } catch (e: IllegalStateException) {
            // Fenêtre (`Dialog`) pas encore trouvée par Roborazzi (« Unable to find the image of the target root
            // component », CI du 3/12/2026 sur « Nouveautés ») : un second essai la trouve.
            if (e.message?.contains("target root component") != true) throw e
            captureRoboImage(path) { NexTvTheme(theme) { content() } }
        }
    }

    /** Animations des radios (son simulé : houle de remplacement, quelques secondes déjà jouées). */
    @Test
    fun radioVisuals() {
        listOf(
            tv.nextv.app.data.settings.RadioVisual.SPECTRUM, tv.nextv.app.data.settings.RadioVisual.WAVES,
            tv.nextv.app.data.settings.RadioVisual.AURORA, tv.nextv.app.data.settings.RadioVisual.PARTICLES,
            tv.nextv.app.data.settings.RadioVisual.VINYL,
        ).forEachIndexed { index, visual ->
            capture("40${index}_radio_${visual.name.lowercase()}") {
                tv.nextv.app.ui.player.RadioVisualizer(
                    visual = visual,
                    analyzer = tv.nextv.core.audio.SpectrumAnalyzer(),
                    name = listOf("FIP Hip-Hop", "Mouv'", "Tonic Ska Radio", "FIP Groove", "La Grosse Radio Reggae")[index],
                    logoUrl = null,
                    genre = listOf("Hip-hop", "Rap", "Ska", "Groove, funk, soul", "Reggae")[index],
                    title = "Titre du morceau".takeIf { index != 1 },
                    artist = "Artiste",
                    lowPower = false,
                    warmUpSeconds = 4,
                    animate = false,
                )
            }
        }
    }

    /** Vinyle avec la pochette du morceau au centre du disque (image fabriquée : pas de réseau dans les tests). */
    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    @Test
    fun radioVinylCover() {
        val art = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(0xFFE65100.toInt())
            val paint = android.graphics.Paint().apply { color = 0xFF1A237E.toInt() }
            canvas.drawRect(0f, 150f, 300f, 300f, paint)
            paint.color = 0xFFFFF176.toInt()
            canvas.drawCircle(210f, 95f, 45f, paint)
        }
        capture("405_radio_vinyl_pochette") {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalInspectionMode provides true,
                coil3.compose.LocalAsyncImagePreviewHandler provides coil3.compose.AsyncImagePreviewHandler { art.asImage() },
            ) {
                tv.nextv.app.ui.player.RadioVisualizer(
                    visual = tv.nextv.app.data.settings.RadioVisual.VINYL,
                    analyzer = tv.nextv.core.audio.SpectrumAnalyzer(),
                    name = "West Coast G-Funk",
                    logoUrl = null,
                    genre = "Hip-hop",
                    title = "The Package (Night Time Remix)",
                    artist = "Omen44, Smif-N-Wessun, Ruste Juxx, Rockness Monsta, Da Beatminerz, Sean Price",
                    cover = "https://exemple.invalid/pochette.jpg",
                    lowPower = false,
                    warmUpSeconds = 4,
                    animate = false,
                )
            }
        }
    }

    @Test
    fun startup() = capture("01_demarrage") {
        StartupContent(SampleData.startup, onRetry = {}, onContinue = {}, onChoosePlaylist = {}, animate = false)
    }

    @Test
    fun startupDone() = capture("02_demarrage_pret") {
        StartupContent(
            SampleData.startup.copy(percent = 100, step = StartupStep.READY, bytesReceived = null, summary = SampleData.startupSummary),
            onRetry = {},
            onContinue = {},
            onChoosePlaylist = {},
            animate = false,
        )
    }

    @Test
    fun startupLocked() = capture("03b_demarrage_verrouille") {
        StartupContent(
            tv.nextv.app.ui.startup.StartupUiState(locked = tv.nextv.app.ui.startup.LockedPlaylist(1, "Mon abonnement")),
            onRetry = {},
            onContinue = {},
            onChoosePlaylist = {},
            animate = false,
        )
    }

    /** Multi-écran : trois chaînes et la case « Ajouter » (sans image : pas de flux dans les captures). */
    @Test
    fun multiView() {
        val all = listOf(
            tv.nextv.app.ui.multiview.MultiTile(1, "TF1", programme = "Journal de 20h"),
            tv.nextv.app.ui.multiview.MultiTile(2, "Canal+ Sport", programme = "PSG – OM"),
            tv.nextv.app.ui.multiview.MultiTile(3, "beIN Sports 1", failed = true),
            tv.nextv.app.ui.multiview.MultiTile(4, "M6", programme = "Un jour, un doc"),
            tv.nextv.app.ui.multiview.MultiTile(5, "France 2", programme = "Affaire conclue"),
        )
        // Un écran par nombre d'écrans : 2, 3, 4 et 5 (17_multi_ecran = 3 écrans, comme avant).
        for (count in 2..5) {
            capture(if (count == 3) "17_multi_ecran" else "17_multi_ecran_$count") {
                tv.nextv.app.ui.multiview.MultiViewContent(
                    state = tv.nextv.app.ui.multiview.MultiViewUi(tiles = all.take(count), focused = 1, audible = 1),
                    players = List(count) { null },
                    animate = false,
                )
            }
        }
    }

    @Test
    fun startupError() = capture("03_demarrage_erreur") {
        StartupContent(SampleData.startupError, onRetry = {}, onContinue = {}, onChoosePlaylist = {}, animate = false)
    }

    @Test
    fun welcome() = capture("04_bienvenue") {
        WelcomeScreen(onAdd = {}, animate = false)
    }

    /** Premier lancement : le code de configuration à distance à côté de la présentation. */
    @Test
    fun welcomeRemoteCode() = capture("04b_bienvenue_code") {
        WelcomeScreen(
            onAdd = {},
            animate = false,
            onAddFromPhone = {},
            remote = tv.nextv.app.data.sync.RemoteReceiveState.Waiting(tv.nextv.core.sync.RemoteSetupOffer("482913", SampleData.NOW + 14 * 60_000L)),
            onSettings = {},
            now = SampleData.NOW,
            onTrialCode = {},
        )
    }

    /** Codes d'essai (télé qui prête) : code créé, puis un code de chaque sorte. */
    @Test
    fun trialCodes() = capture("16t_codes_essai") {
        val now = SampleData.NOW
        val hour = 60 * 60_000L
        fun code(digits: String) = tv.nextv.core.sync.TrialCode(digits, now - hour, now + 5 * 24 * hour, 24 * hour, "Mon abonnement")
        tv.nextv.app.ui.trial.TrialCodesContent(
            state = tv.nextv.app.ui.trial.TrialCodesUi(
                loaded = true,
                playlists = listOf(tv.nextv.app.ui.trial.LendablePlaylist(1, "Mon abonnement")),
                playlistId = 1,
                created = code("48291306"),
                codes = listOf(
                    tv.nextv.core.sync.GivenTrial(code("48291306")),
                    tv.nextv.core.sync.GivenTrial(code("11112222"), tv.nextv.core.sync.TrialCodeState.InUse(now - hour, now + 23 * hour)),
                    tv.nextv.core.sync.GivenTrial(code("33334444"), tv.nextv.core.sync.TrialCodeState.Finished(now - hour)),
                ),
            ),
            onBack = {},
            now = now,
        )
    }

    /**
     * Code d'essai tapé sur la télé de l'ami, pas encore vérifié (pas la vérification en cours : son indicateur tourne
     * sans fin et la capture ne finirait jamais).
     */
    @Test
    fun trialRedeem() = capture("16u_code_essai") {
        tv.nextv.app.ui.trial.TrialRedeemContent(phase = tv.nextv.app.ui.trial.RedeemPhase.Idle, onBack = {}, onRedeem = {}, initialCode = "48291306")
    }

    /** Fin d'un essai (contenu de la fenêtre seul). */
    @Test
    fun trialEnded() = capture("16v_fin_essai") {
        tv.nextv.app.ui.trial.TrialEndedCard(tv.nextv.core.sync.TrialEndReason.EXPIRED, onDismiss = {})
    }

    /** Configurer une autre télé : code, compte de l'ami, réglages et catégories, envoi réussi. */
    @Test
    fun remoteSend() = capture("16m_configurer_une_autre_tele") {
        tv.nextv.app.ui.settings.RemoteSendContent(
            form = tv.nextv.app.ui.settings.RemoteSendForm(
                code = "482913",
                server = "http://fournisseur.exemple:8080",
                username = "paul",
                password = "motdepasse",
                hidden = mapOf(tv.nextv.core.model.ContentKind.LIVE to setOf("Adultes", "Arabe"), tv.nextv.core.model.ContentKind.MOVIE to setOf("Films arabes")),
                phase = tv.nextv.app.ui.settings.RemoteSendPhase.Done("Fire TV de Paul"),
            ),
            onEdit = {},
            onPick = {},
            onSend = {},
            onBack = {},
            phoneAddress = "http://192.168.1.20:43117/k3m8p2x7qa",
        )
    }

    @Test
    fun settingsPlaylistRefresh() = capture("16m_reglages_mise_a_jour_playlist") {
        SettingsContent(
            state = SampleData.settings.copy(refreshing = true),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            refreshProgress = tv.nextv.core.io.LoadProgress(tv.nextv.core.io.LoadStep.SAVING, 6_200, 14_000),
            now = SampleData.NOW,
            initialPage = SettingsPage.PLAYLIST,
        )
    }

    @Test
    fun settingsRemote() = capture("16l_reglages_configuration_a_distance") {
        SettingsContent(
            state = SampleData.settings,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            now = SampleData.NOW,
            initialPage = SettingsPage.TRANSFER,
        )
    }

    @Test
    fun homeTv() = capture("05_accueil_live_center") {
        Home(HomeSection.TV, Category.All, preview = true)
    }

    @Test
    fun homeTvMosaic() = capture("05m_accueil_live_center_mosaique") {
        Home(HomeSection.TV, Category.All, preview = true, grid = GridColumns(liveCenterMosaic = true))
    }

    @Test
    fun homeTvPreview() = capture("05c_accueil_tout_voir") {
        Home(HomeSection.TV, Category.Group(SampleData.groups[0].title.orEmpty()), preview = true, layout = HomeLayout.STREAMING)
    }

    @Test
    fun homeTvDense() = capture("05b_accueil_tv_5_par_ligne") {
        Home(HomeSection.TV, Category.Group(SampleData.groups[0].title.orEmpty()), grid = GridColumns(perRow = 5), layout = HomeLayout.STREAMING)
    }

    @Test
    fun homeFavorites() = capture("06_accueil_favoris") {
        Home(HomeSection.TV, Category.Favorites, reorder = ReorderState(active = true, movingKey = SampleData.favoriteChannels[1].itemKey))
    }

    @Test
    fun homeMovies() = capture("07_accueil_films") {
        Home(HomeSection.MOVIES, Category.All)
    }

    @Test
    fun homeSeries() = capture("08_accueil_series") {
        Home(HomeSection.SERIES, Category.All)
    }

    @Test
    fun homeMoviesDense() = capture("07b_accueil_films_5_par_ligne") {
        Home(HomeSection.MOVIES, Category.Group(SampleData.movieGroups[0].title.orEmpty()), grid = GridColumns(perRow = 5), layout = HomeLayout.STREAMING)
    }

    @Test
    fun homeMoviesLiveCenterDense() = capture("07c_accueil_films_live_center_5_par_ligne") {
        Home(HomeSection.MOVIES, Category.All, grid = GridColumns(perRow = 5))
    }

    @Test
    fun homeContinue() = capture("08b_reprendre") {
        Home(HomeSection.SERIES, Category.ContinueWatching)
    }

    @Test
    fun homeCinema() = capture("05d_accueil_rouge", ThemeStyle.CINEMA) {
        Home(HomeSection.TV, Category.All, preview = true)
    }

    @Test
    fun homeViolet() = capture("05f_accueil_violet", ThemeStyle.VIOLET) {
        Home(HomeSection.MOVIES, Category.All)
    }

    @Test
    fun premiumMenu() = capture("05p_menu_premium") {
        PremiumMenu(
            current = HomeSection.MOVIES,
            onSection = {},
            onFavorites = {},
            onContinue = {},
            onSettings = {},
            counts = mapOf(HomeSection.TV to 1131, HomeSection.MOVIES to 2400, HomeSection.SERIES to 380),
            subscription = "Abonnement jusqu’au 10 novembre 2026",
        )
    }

    @Test
    fun homeStreaming() = capture("05g_accueil_streaming") {
        Home(HomeSection.TV, Category.All, preview = true, layout = HomeLayout.STREAMING)
    }

    @Test
    fun homeStreamingMovies() = capture("05h_accueil_streaming_films", ThemeStyle.CINEMA) {
        Home(HomeSection.MOVIES, Category.All, layout = HomeLayout.STREAMING)
    }

    @Test
    fun homePremiumMovies() = capture("05i_accueil_premium_films") {
        Home(HomeSection.MOVIES, Category.All, layout = HomeLayout.PREMIUM)
    }

    @Test
    fun homeStreamingMosaic() = capture("05r_streaming_tv_mosaique") {
        Home(HomeSection.TV, Category.All, preview = true, layout = HomeLayout.STREAMING, grid = GridColumns(liveCenterMosaic = true))
    }

    @Test
    fun premiumResume() = capture("05s_premium_reprendre") {
        PremiumResume(movies = listOf(SampleData.movieProgress), series = SampleData.continueSeries, onResume = {}, onClear = {}, onBack = {})
    }

    @Test
    fun premiumFavorites() = capture("05t_premium_favoris") {
        PremiumFavorites(
            movies = SampleData.movies.take(5),
            series = emptyList<tv.nextv.app.data.db.SeriesRow>(),
            channels = SampleData.channels.take(4),
            now = SampleData.NOW,
            actions = HomeActions(),
            onBack = {},
        )
    }

    @Test
    fun phoneSetup() = capture("17_configuration_telephone") {
        tv.nextv.app.ui.phonesetup.PhoneSetupContent(address = "http://192.168.1.20:41234/abcd23efgh", noNetwork = false, onBack = {})
    }

    @Test
    fun homePremiumTv() = capture("05j_accueil_premium_tv", ThemeStyle.MIDNIGHT) {
        Home(HomeSection.TV, Category.All, preview = true, layout = HomeLayout.PREMIUM)
    }

    @Test
    fun homeIvory() = capture("05k_palette_blanc_elegant", ThemeStyle.IVORY) {
        Home(HomeSection.TV, Category.All, preview = true)
    }

    @Test
    fun homeGlacier() = capture("05l_palette_bleu_glacier", ThemeStyle.GLACIER) {
        Home(HomeSection.MOVIES, Category.All, layout = HomeLayout.STREAMING)
    }

    @Test
    fun homePowder() = capture("05m_palette_rose_poudre", ThemeStyle.POWDER) {
        Home(HomeSection.MOVIES, Category.All)
    }

    @Test
    fun homeEmerald() = capture("05n_palette_emeraude", ThemeStyle.EMERALD) {
        Home(HomeSection.SERIES, Category.All, layout = HomeLayout.STREAMING)
    }

    @Test
    fun homeAmber() = capture("05o_palette_orange_ambre", ThemeStyle.AMBER) {
        Home(HomeSection.TV, Category.All, preview = true, layout = HomeLayout.STREAMING)
    }

    @Test
    fun appearance() = capture("16d_apparence") {
        AppearanceContent(theme = ThemeStyle.NIGHT, previous = ThemeStyle.CINEMA, layout = HomeLayout.LIVE_CENTER, onBack = {}, onTheme = {}, onLayout = {})
    }

    @Test
    fun appearanceLight() = capture("16e_apparence_claire", ThemeStyle.LAVENDER) {
        AppearanceContent(theme = ThemeStyle.LAVENDER, previous = ThemeStyle.NIGHT, layout = HomeLayout.PREMIUM, onBack = {}, onTheme = {}, onLayout = {})
    }

    @Test
    fun filmPlayer() = capture("13j_lecteur_film") {
        Box(Modifier.fillMaxSize()) {
            FakeVideo()
            FilmControls(
                player = null,
                state = SampleData.player.copy(
                    isLive = false,
                    buffering = false,
                    vod = VodInfo("Enquêtes en série", "S02E05  ·  Le Témoin", 2022, null, NextEpisode(9, "S02E06", "La Nuit du port", null)),
                ),
                visible = true,
                onInteraction = {},
                onSeekBy = {},
                onSeekTo = {},
                onPlayPause = {},
                onNextEpisode = {},
                onOptions = {},
                onBack = {},
                sample = 1_534_000L to 3_120_000L,
            )
        }
    }

    @Test
    fun filmUpNext() = capture("13k_episode_suivant") {
        Box(Modifier.fillMaxSize()) {
            FakeVideo()
            UpNextCard(NextEpisode(9, "S02E06", "La Nuit du port", null), onPlay = {}, onDismiss = {}, modifier = Modifier.align(Alignment.BottomEnd).padding(36.dp))
        }
    }

    @Test
    fun guide() = capture("09_guide") {
        Home(HomeSection.GUIDE, Category.All)
    }

    @Test
    fun football() = capture("09b_foot") {
        Home(HomeSection.FOOTBALL, Category.All)
    }

    @Test
    fun mma() = capture("09i_mma") {
        Home(HomeSection.MMA, Category.All)
    }

    @Test
    fun mmaKsw() = capture("09l_mma_ksw") {
        tv.nextv.app.ui.mma.MmaContent(SampleData.mma, promotion = tv.nextv.core.mma.MmaPromotion.KSW, onPromotion = {}, onPlay = {})
    }

    @Test
    fun mmaGuideEvent() = capture("09k_mma_fiche_guide") {
        tv.nextv.app.ui.mma.MmaContent(SampleData.mma, promotion = null, onPromotion = {}, onPlay = {}, initialDetails = SampleData.mma.cards.last())
    }

    @Test
    fun mmaEvent() {
        // Portrait factice (silhouette) : les vrais viennent d'ESPN, pas dans le dépôt.
        val portrait = android.graphics.Bitmap.createBitmap(240, 174, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint().apply { color = 0xFF8D6E63.toInt(); isAntiAlias = true }
            canvas.drawCircle(120f, 62f, 38f, paint)
            canvas.drawOval(android.graphics.RectF(40f, 110f, 200f, 260f), paint)
        }
        capture("09j_mma_fiche") {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalInspectionMode provides true,
                coil3.compose.LocalAsyncImagePreviewHandler provides coil3.compose.AsyncImagePreviewHandler { portrait.asImage() },
            ) {
                tv.nextv.app.ui.mma.MmaContent(SampleData.mma, promotion = null, onPromotion = {}, onPlay = {}, initialDetails = SampleData.mma.cards.first())
            }
        }
    }

    @Test
    fun guideStreaming() = capture("09f_guide_streaming") {
        Home(HomeSection.GUIDE, Category.All, layout = HomeLayout.STREAMING)
    }

    @Test
    fun footballPremium() = capture("09g_foot_premium") {
        Home(HomeSection.FOOTBALL, Category.All, layout = HomeLayout.PREMIUM)
    }

    @Test
    fun moviesStreamingTabs() = capture("09h_films_streaming") {
        Home(HomeSection.MOVIES, Category.All, layout = HomeLayout.STREAMING)
    }

    @Test
    fun guideTonight() = capture("09e_guide_ce_soir") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            GuideContent(
                state = SampleData.guide,
                groups = SampleData.groups,
                selectedGroup = GuideViewModel.TONIGHT,
                onSelectGroup = {},
                onPlay = {},
                tonight = SampleData.tonight,
            )
        }
    }

    @Test
    fun guideFavoritesTonight() = capture("09i_guide_favoris_ce_soir") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            GuideContent(
                state = SampleData.guide,
                groups = SampleData.groups,
                selectedGroup = GuideViewModel.FAVORITES_TONIGHT,
                onSelectGroup = {},
                onPlay = {},
                // Favoris hors TNT : aucune chaîne numérotée, pas de colonne de numéros vide.
                tonight = SampleData.tonight.copy(rows = SampleData.tonight.rows.map { it.copy(channel = it.channel.copy(number = null)) }),
            )
        }
    }

    @Test
    fun footballStandings() = capture("09c_foot_classement") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            FootballContent(
                SampleData.football,
                competition = Competition.LIGUE_1,
                onCompetition = {},
                onPlay = {},
                favoriteTeams = setOf("Olympique de Marseille"),
                standings = StandingsState.Loaded(SampleData.standings),
                showStandings = true,
            )
        }
    }

    @Test
    fun footballTeam() = capture("09d_foot_club") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Box(Modifier.padding(24.dp)) {
                TeamSheetContent(SampleData.teamMatches, SampleData.NOW, followed = true, onToggleTeam = {}, onDismiss = {})
            }
        }
    }

    @Test
    fun programmeReplay() = capture("10b_programme_replay") {
        val channel = SampleData.guide.channels[7].copy(catchupDays = 7)
        val programme = GuideProgramme(
            "Journal de 13 h",
            SampleData.NOW - 4 * 60 * 60_000L,
            SampleData.NOW - 3 * 60 * 60_000L - 20 * 60_000L,
            description = "Le point sur l'actualité de la mi-journée.",
            category = "Information",
        )
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).padding(24.dp)) {
                ProgrammeSheetContent(channel, programme, SampleData.NOW, onWatch = {}, onDismiss = {}, onReplay = {})
            }
        }
    }

    @Test
    fun programme() = capture("10_programme") {
        val channel = SampleData.guide.channels[7]
        val programme = channel.programmes.first { it.startMillis <= SampleData.NOW && it.stopMillis > SampleData.NOW }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).padding(24.dp)) {
                ProgrammeSheetContent(channel, programme, SampleData.NOW, onWatch = {}, onDismiss = {})
            }
        }
    }

    /** Programme à venir : « Me rappeler » à côté de « Regarder ». */
    @Test
    fun programmeReminder() = capture("10d_programme_rappel") {
        val channel = SampleData.guide.channels[7]
        val programme = channel.programmes.first { it.startMillis > SampleData.NOW }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 560.dp).padding(24.dp)) {
                ProgrammeSheetContent(channel, programme, SampleData.NOW, onWatch = {}, onDismiss = {}, reminded = false)
            }
        }
    }

    /** Nouveautés de la 3.0, au premier lancement après la mise à jour. */
    @Test
    fun whatsNew() = capture("00_nouveautes") {
        // Contenu seul, sur le fond assombri d'une fenêtre : la fenêtre (`Dialog`) n'était pas toujours trouvée par
        // Roborazzi sur la CI, même au second essai (5/12/2026).
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            tv.nextv.app.ui.update.WhatsNewCard(onDismiss = {})
        }
    }

    /** Rappel d'un programme qui commence, par-dessus l'écran. */
    @Test
    fun reminderDialog() = capture("10e_rappel") {
        // Contenu seul : la fenêtre (`Dialog`) n'était pas toujours trouvée par Roborazzi sur la CI, même au second essai
        // (7/12/2026, comme « Nouveautés » le 5/12/2026).
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
            tv.nextv.app.ui.guide.ReminderCard(
                tv.nextv.app.data.reminders.ProgrammeReminder(7, "Ciné Club", "Le Grand Voyage", SampleData.NOW, SampleData.NOW + 7_200_000L),
                onWatch = {},
                onDismiss = {},
            )
        }
    }

    /** Programme avec image et longue description : description entière, boutons compris. */
    @Test
    fun programmeLong() = capture("10c_programme_image") {
        val channel = SampleData.guide.channels[0]
        val programme = GuideProgramme(
            "Star Academy",
            SampleData.NOW - 30 * 60_000L,
            SampleData.NOW + 50 * 60_000L,
            description = "Les talents en herbe retenus pour cette quatorzième saison ont intégré le château de Dammarie-les-Lys, " +
                "où un nouveau directeur les a accueillis, en la personne de Mosimann, gagnant de la saison 7. A ses côtés, une équipe " +
                "de professeurs composée de Sofia Morgavi, Jonathan Jenvrin, Fanny Delaigue et Philippine Leroy-Beaulieu, qui les " +
                "accompagneront chaque semaine jusqu'aux évaluations et aux primes du samedi soir.",
            category = "Téléréalité",
            imageUrl = "https://example.com/star-academy.jpg",
        )
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            Box(Modifier.padding(24.dp)) {
                ProgrammeSheetContent(channel, programme, SampleData.NOW, onWatch = {}, onDismiss = {}, inSelection = false)
            }
        }
    }

    @Test
    fun movie() = capture("11_fiche_film") {
        DetailContent(
            state = SampleData.movieDetail,
            kind = ContentKind.MOVIE,
            snackbarHostState = remember { SnackbarHostState() },
            onPlay = {},
            onTrailer = {},
            onToggleFavorite = {},
            onSelectSeason = {},
            onBack = {},
        )
    }

    @Test
    fun movieInProgress() = capture("11b_fiche_film_reprise") {
        DetailContent(
            state = SampleData.movieDetail.copy(progress = SampleData.movieProgress),
            kind = ContentKind.MOVIE,
            snackbarHostState = remember { SnackbarHostState() },
            onPlay = {},
            onTrailer = {},
            onToggleFavorite = {},
            onSelectSeason = {},
            onBack = {},
        )
    }

    /**
     * Bande-annonce en bas de la fiche (toutes les interfaces) : grande image sur toute la largeur, bouton de lecture
     * au milieu de ce qui est à l'écran. Une image vive tient lieu de celle de la vidéo.
     */
    @Test
    fun movieTrailer() = capture("11e_fiche_film_bande_annonce") {
        tv.nextv.app.ui.detail.DetailTrailerSection(
            trailerKey = "abc",
            imageUrl = null,
            opened = false,
            onOpen = {},
            horizontalPadding = 48.dp,
            modifier = androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background).padding(top = 48.dp),
            preview = {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(androidx.compose.ui.graphics.Color(0xFFE8A33D), androidx.compose.ui.graphics.Color(0xFF3D7BE8), androidx.compose.ui.graphics.Color(0xFFF2F2F2)),
                        ),
                    ),
                )
            },
        )
    }

    /** Film que la playlist propose en plusieurs versions : bouton « Version », avec la reprise en cours. */
    private val movieVersions = SampleData.movieDetail.copy(
        progress = SampleData.movieProgress,
        versions = listOf(
            tv.nextv.app.ui.detail.MovieVersion(1_000, "TRUEFRENCH", "UHD"),
            tv.nextv.app.ui.detail.MovieVersion(1_001, "FR", null),
            tv.nextv.app.ui.detail.MovieVersion(1_002, "VOSTFR · FHD", "FHD"),
        ),
    )

    @Test
    fun movieWithVersions() = capture("11d_fiche_film_versions") {
        DetailContent(
            state = movieVersions,
            kind = ContentKind.MOVIE,
            snackbarHostState = remember { SnackbarHostState() },
            onPlay = {},
            onTrailer = {},
            onToggleFavorite = {},
            onSelectSeason = {},
            onBack = {},
        )
    }

    @Test
    fun streamingMovieWithVersions() = capture("11e_fiche_film_streaming_versions", ThemeStyle.CINEMA) {
        tv.nextv.app.ui.detail.StreamingDetailContent(
            state = movieVersions,
            kind = ContentKind.MOVIE,
            window = tv.nextv.app.ui.components.rememberWindowInfo(),
            onPlay = {}, onResume = {}, onRestart = {}, onToggleFavorite = {}, onSelectSeason = {}, onOpenItem = {},
        )
    }

    @Test
    fun series() = capture("12_fiche_serie") {
        DetailContent(
            state = SampleData.seriesDetail,
            kind = ContentKind.SERIES,
            snackbarHostState = remember { SnackbarHostState() },
            onPlay = {},
            onTrailer = {},
            onToggleFavorite = {},
            onSelectSeason = {},
            onBack = {},
        )
    }

    @Test
    fun streamingMovie() = capture("11c_fiche_film_streaming", ThemeStyle.CINEMA) {
        tv.nextv.app.ui.detail.StreamingDetailContent(
            state = SampleData.movieDetail.copy(
                progress = SampleData.movieProgress,
                watched = setOf(SampleData.movieDetail.item!!.itemKey),
                similar = SampleData.movies.take(8).map { tv.nextv.app.ui.home.PosterItem(it.id, ContentKind.MOVIE, it.itemKey, it.title, it.year, it.logoUrl) },
                cast = listOf("Camille Martin" to "Lucie", "Hugo Bernard" to "Tom", "Inès Petit" to "Sarah", "Louis Moreau" to "Le garagiste", "Jeanne Laurent" to null)
                    .map { (name, role) -> tv.nextv.core.meta.CastMember(name, role, null) },
            ),
            kind = ContentKind.MOVIE,
            window = tv.nextv.app.ui.components.rememberWindowInfo(),
            onPlay = {}, onResume = {}, onRestart = {}, onToggleFavorite = {}, onSelectSeason = {}, onOpenItem = {},
        )
    }

    @Test
    fun streamingSeries() = capture("12b_fiche_serie_streaming", ThemeStyle.EMERALD) {
        val detail = SampleData.seriesDetail
        val firstEpisode = detail.seasons.first().episodes.first()
        tv.nextv.app.ui.detail.StreamingDetailContent(
            state = detail.copy(
                watched = setOf(tv.nextv.app.data.progress.WatchedRepository.episodeKey(detail.item!!.itemKey, firstEpisode.season, firstEpisode.episode, firstEpisode.name)),
            ),
            kind = ContentKind.SERIES,
            window = tv.nextv.app.ui.components.rememberWindowInfo(),
            onPlay = {}, onResume = {}, onRestart = {}, onToggleFavorite = {}, onSelectSeason = {}, onOpenItem = {},
        )
    }

    @Test
    fun player() = capture("13_lecteur") {
        FakeVideo()
        PlayerOverlay(
            state = SampleData.player,
            now = SampleData.NOW,
            visible = true,
            showTouchControls = device == "phone",
            onBack = {},
            onZap = {},
            onRetry = {},
        )
    }

    @Test
    fun playerReplay() = capture("13g_lecteur_replay") {
        FakeVideo()
        PlayerOverlay(
            // Replay d'un programme passé : bandeau, progression et saut de 3 minutes en cours (pub avant le programme).
            state = SampleData.player.copy(
                isLive = false,
                replay = "ven. 30 oct., 20:58 – 22:50",
                seekable = true,
                now = PlayerProgramme("Le Grand Voyage", SampleData.NOW - 26 * 60 * 60_000L, SampleData.NOW - 24 * 60 * 60_000L),
                next = null,
                watchedAt = SampleData.NOW - 26 * 60 * 60_000L + 4 * 60_000L,
                pendingJumpSeconds = 90,
                jumpStepSeconds = 30,
                qualityNotice = null,
            ),
            now = SampleData.NOW,
            visible = true,
            showTouchControls = device == "phone",
            onBack = {},
            onZap = {},
            onRetry = {},
            onBackToLive = {},
        )
    }

    @Test
    fun playerJump() = capture("13h_lecteur_saut") {
        FakeVideo()
        Box(Modifier.fillMaxSize()) {
            CenterIndicator(jumpSeconds = 90, paused = false, visible = true, modifier = Modifier.align(Alignment.Center))
        }
    }

    @Test
    fun playerFastSeek() = capture("13i_lecteur_avance_rapide") {
        FakeVideo()
        Box(Modifier.fillMaxSize()) {
            CenterIndicator(jumpSeconds = 0, fastSeek = 1, paused = false, visible = true, modifier = Modifier.align(Alignment.Center))
        }
    }

    @Test
    fun playerRestart() = capture("13f_lecteur_depuis_le_debut") {
        FakeVideo()
        PlayerOverlay(
            // « Depuis le début » d'un programme commencé il y a 25 min : bandeau du direct, différé affiché.
            state = SampleData.player.copy(liveDelayMs = 25 * 60_000L + 12_000, seekable = true, qualityNotice = null),
            now = SampleData.NOW,
            visible = true,
            showTouchControls = false,
            onBack = {},
            onZap = {},
            onRetry = {},
            onBackToLive = {},
        )
    }

    @Test
    fun playerMatch() = capture("13e_lecteur_match") {
        FakeVideo()
        PlayerOverlay(
            state = SampleData.player.copy(match = PlayerMatch("PSG", "Marseille", null, null, "1 – 0", live = true, clock = "45+2'"), adMuted = true),
            now = SampleData.NOW,
            visible = true,
            showTouchControls = false,
            onBack = {},
            onZap = {},
            onRetry = {},
        )
    }

    @Test
    fun playerHalfTime() = capture("13e2_lecteur_mi_temps") {
        FakeVideo()
        PlayerOverlay(
            state = SampleData.player.copy(
                match = PlayerMatch("PSG", "Marseille", null, null, "1 – 0", live = true, halfTime = true, resumeAtMillis = SampleData.NOW + 11 * 60_000L + 20_000),
            ),
            now = SampleData.NOW,
            visible = true,
            showTouchControls = false,
            onBack = {},
            onZap = {},
            onRetry = {},
        )
    }

    /** Écran pendant les pubs : la pub (fausse image) en haut à droite, le reste autour. */
    @Test
    fun adBoard() = capture("13e3_lecteur_ecran_pubs") { AdBoardSample(bannerShown = false) }

    /** Écran pendant les pubs, bandeau du lecteur ouvert par OK : l'écran s'efface dessous. */
    @Test
    fun adBoardBanner() = capture("13e4_lecteur_ecran_pubs_bandeau") { AdBoardSample(bannerShown = true) }

    @OptIn(coil3.annotation.ExperimentalCoilApi::class)
    @Composable
    private fun AdBoardSample(bannerShown: Boolean) {
        val now = SampleData.NOW
        // Image du programme fabriquée (pas de réseau dans les tests), à la taille d'une vraie image de fond.
        val art = androidx.compose.runtime.remember {
            android.graphics.Bitmap.createBitmap(1280, 720, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = android.graphics.Canvas(bitmap)
                canvas.drawColor(0xFF1E5F74.toInt())
                val paint = android.graphics.Paint().apply { isAntiAlias = true }
                paint.color = 0xFFF2A65A.toInt()
                canvas.drawCircle(900f, 260f, 150f, paint)
                paint.color = 0xFF133B4F.toInt()
                canvas.drawRect(0f, 470f, 1280f, 720f, paint)
                paint.color = 0xFF2E7D32.toInt()
                canvas.drawCircle(300f, 560f, 220f, paint)
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalInspectionMode provides true,
            coil3.compose.LocalAsyncImagePreviewHandler provides coil3.compose.AsyncImagePreviewHandler { art.asImage() },
        ) {
            Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    val rect = tv.nextv.app.ui.player.AdBoardLayout.window(maxWidth, maxHeight)
                    Box(
                        Modifier
                            .padding(start = rect.left, top = rect.top)
                            .size(rect.right - rect.left, rect.bottom - rect.top)
                            .background(Brush.linearGradient(listOf(Color(0xFFFFD54F), Color(0xFFFF7043), Color(0xFFD81B60)))),
                    )
                }
                tv.nextv.app.ui.player.AdBoardScreen(
                    board = adBoardSampleData(now),
                    channelName = "M6",
                    logoUrl = null,
                    spectrum = tv.nextv.core.audio.SpectrumAnalyzer(),
                    lowPower = false,
                    stillAt = now,
                    dimmed = bannerShown,
                )
                if (bannerShown) {
                    PlayerOverlay(
                        state = SampleData.player.copy(adMuted = true),
                        now = now,
                        visible = true,
                        showTouchControls = false,
                        onBack = {},
                        onZap = {},
                        onRetry = {},
                        centerSpinner = false,
                    )
                }
            }
        }
    }

    private fun adBoardSampleData(now: Long) = tv.nextv.app.ui.player.AdBoard(
        sinceMillis = now - 80_000,
        endMillis = now + 70_000,
        programme = tv.nextv.app.ui.player.AdBoardProgramme(
            "Zone interdite", now - 60 * 60_000L, now + 50 * 60_000L,
            subtitle = "Vacances au camping : les nouveaux rois de l'été",
            description = "Chaque été, des milliers de familles posent leurs valises dans les campings du littoral : enquête sur un secteur en plein essor.",
            category = "magazine",
            imageUrl = "https://exemple.invalid/programme.jpg",
        ),
        next = tv.nextv.app.ui.player.AdBoardProgramme("Enquête exclusive", now + 50 * 60_000L, now + 120 * 60_000L, category = "magazine"),
        matches = listOf(
            tv.nextv.app.ui.player.AdBoardMatch(
                "PSG", "Roma", null, null, 2, 1, "67'", halfTime = false,
                goals = listOf(
                    tv.nextv.core.football.MatchGoal("12'", "L. Martin", home = true),
                    tv.nextv.core.football.MatchGoal("38'", "M. Rossi", home = false),
                    tv.nextv.core.football.MatchGoal("54'", "K. Diallo", home = true, penalty = true),
                ),
                onThisChannel = true,
            ),
            tv.nextv.app.ui.player.AdBoardMatch("Liverpool", "Bruges", null, null, 3, 0, "71'", halfTime = false, goalUntilMillis = now + 30_000),
            tv.nextv.app.ui.player.AdBoardMatch("Bayern", "Lille", null, null, 1, 1, "45+1'", halfTime = true, resumeAtMillis = now + 9 * 60_000L),
        ),
        weather = tv.nextv.core.weather.Weather(
            place = tv.nextv.core.weather.WeatherPlace("Paris", null, 48.85, 2.35),
            temperature = 6, sky = tv.nextv.core.weather.Sky.SHOWERS, day = false, todayMin = 3, todayMax = 9,
            hours = listOf(
                tv.nextv.core.weather.WeatherHour(23, 5, tv.nextv.core.weather.Sky.RAIN, false, rainChance = 65),
                tv.nextv.core.weather.WeatherHour(0, 5, tv.nextv.core.weather.Sky.SHOWERS, false, rainChance = 40),
                tv.nextv.core.weather.WeatherHour(1, 4, tv.nextv.core.weather.Sky.CLOUDY, false, rainChance = 20),
                tv.nextv.core.weather.WeatherHour(2, 4, tv.nextv.core.weather.Sky.PARTLY_CLOUDY, false, rainChance = 10),
                tv.nextv.core.weather.WeatherHour(3, 3, tv.nextv.core.weather.Sky.CLEAR, false, rainChance = 5),
            ),
            tomorrowSky = tv.nextv.core.weather.Sky.PARTLY_CLOUDY, tomorrowMin = 4, tomorrowMax = 11,
            feelsLike = 3, humidity = 94, windKmh = 18, todayRainChance = 100, tomorrowRainChance = 28,
            sunrise = "08:14", sunset = "17:00",
        ),
        radio = tv.nextv.app.ui.player.AdBoardRadio("FIP Groove", title = "Move On Up", artist = "Curtis Mayfield"),
    )

    @Test
    fun playerInfo() = capture("13b_lecteur_infos") {
        FakeVideo()
        val state = SampleData.player.copy(bandwidthMbps = 21.6, receivedMbps = 14.2, quality = "4K", info = SampleData.playbackInfo)
        PlayerOverlay(state = state, now = SampleData.NOW, visible = false, showTouchControls = false, onBack = {}, onZap = {}, onRetry = {})
        Box(Modifier.fillMaxSize()) {
            PlaybackInfoPanel(state = state, visible = true, modifier = Modifier.align(Alignment.TopEnd))
        }
    }

    @Test
    fun playerOptions() = capture("13l_lecteur_options") {
        FakeVideo()
        Box(Modifier.fillMaxSize()) {
            PlayerOptionsPanel(
                visible = true,
                tracks = PlayerTracks(),
                aspect = AspectMode.FIT,
                isLive = true,
                infoVisible = false,
                onAudio = {},
                onSubtitles = {},
                onAspect = {},
                onPreviousChannel = {},
                onToggleInfo = {},
                onDismiss = {},
                modifier = Modifier.align(Alignment.TopEnd),
                qualityTarget = QualityTarget.HD,
                playingQuality = "HD",
                onQuality = { _, _ -> },
                // Chaîne rassemblée proposée en son normal et en double audio.
                soundVersions = listOf(0, tv.nextv.core.catalog.QualityParser.AUDIO_MULTI),
                soundVersion = tv.nextv.core.catalog.QualityParser.AUDIO_MULTI,
                onSoundVersion = {},
            )
        }
    }

    @Test
    fun playerPaused() = capture("13c_lecteur_pause") {
        FakeVideo()
        val state = SampleData.player.copy(paused = true, pausedAtMillis = SampleData.NOW - 83_000, qualityNotice = null)
        PlayerOverlay(state = state, now = SampleData.NOW, visible = true, showTouchControls = device == "phone", onBack = {}, onZap = {}, onRetry = {})
        Box(Modifier.fillMaxSize()) {
            CenterIndicator(jumpSeconds = 0, paused = true, visible = true, modifier = Modifier.align(Alignment.Center))
        }
    }

    @Test
    fun resumePrompt() = capture("13d_reprise") {
        FakeVideo()
        Box(Modifier.fillMaxSize()) {
            ResumePromptCard(ResumePrompt("Enquêtes en série", "S01E08", 754_000, "S01E01"), onAnswer = {}, modifier = Modifier.align(Alignment.Center))
        }
    }

    /** Menu des chaînes pendant deux matchs : une catégorie par match en tête, celle du match regardé ouverte. */
    @Test
    fun playerMenuMatches() = capture("14b_lecteur_menu_matchs") {
        FakeVideo()
        val psg = tv.nextv.app.ui.home.Category.Match("CHAMPIONS_LEAGUE-1-PSG – Roma", "PSG – Roma")
        val lille = tv.nextv.app.ui.home.Category.Match("CHAMPIONS_LEAGUE-2-Lille – Bayern", "Lille – Bayern")
        val rows = SampleData.channels.take(3)
        val channels = remember { flowOf(PagingData.empty<MenuChannel>()) }.collectAsLazyPagingItems()
        ChannelMenu(
            menu = SampleData.menu.copy(category = psg, currentChannelId = rows[1].id, currentItemKey = rows[1].itemKey),
            groups = SampleData.groups,
            channels = channels,
            favorites = SampleData.favoriteChannels,
            now = SampleData.NOW,
            onCategory = {},
            onPlay = {},
            matches = listOf(
                tv.nextv.app.ui.player.MenuMatch(psg, rows.map { it.id }, score = "2 – 2", minute = "86'"),
                tv.nextv.app.ui.player.MenuMatch(lille, listOf(rows[0].id), score = "2 – 1", minute = "88'"),
            ),
            matchRows = tv.nextv.app.ui.player.MatchRows(psg, rows),
        )
    }

    @Test
    fun playerMenu() = capture("14_lecteur_menu") {
        FakeVideo()
        val channels = remember {
            flowOf(PagingData.from(SampleData.channels.map { MenuChannel(SampleData.menu.category, it) }))
        }.collectAsLazyPagingItems()
        ChannelMenu(
            menu = SampleData.menu,
            groups = SampleData.groups,
            channels = channels,
            favorites = SampleData.favoriteChannels,
            now = SampleData.NOW,
            onCategory = {},
            onPlay = {},
            // Volet du programme de la chaîne sélectionnée.
            programme = MenuProgramme(
                SampleData.channels[0],
                GuideProgramme(
                    // Titre long : écrit en entier, plus petit.
                    "Les visages du crime en région",
                    SampleData.NOW - 15 * 60_000L,
                    SampleData.NOW + 25 * 60_000L,
                    subtitle = "Édition spéciale",
                    description = "Toute l’actualité du jour en France et dans le monde, avec les invités du journal, " +
                        "les reportages de nos envoyés spéciaux et la météo du week-end. En seconde partie, le débat de la " +
                        "semaine avec les représentants des partis et les questions des téléspectateurs.",
                    category = "Information",
                ),
                GuideProgramme("Météo", SampleData.NOW + 25 * 60_000L, SampleData.NOW + 30 * 60_000L),
            ),
        )
    }

    @Test
    fun playerError() = capture("15_lecteur_erreur") {
        FakeVideo()
        PlayerOverlay(
            state = SampleData.playerError,
            now = SampleData.NOW,
            visible = true,
            showTouchControls = device == "phone",
            onBack = {},
            onZap = {},
            onRetry = {},
        )
    }

    @Test
    fun updatePrompt() = capture("16c_mise_a_jour") {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            UpdateDialog(
                state = UpdateState.Available(AppRelease("0.2.16", null, "https://example.invalid/NexTV.apk", 18_000_000, null)),
                onInstall = {},
                onAllow = {},
                onClose = {},
            )
        }
    }

    @Test
    fun settingsCrash() = capture("16b_reglages_incident") {
        SettingsContent(
            state = SampleData.settings.copy(
                lastCrash = CrashLog.Entry(
                    SampleData.NOW - 20 * 60_000L,
                    "0.2.15",
                    "java.lang.OutOfMemoryError: Failed to allocate a 65552 byte allocation\ntv.nextv.app.ui.player.PlayerViewModel.start(PlayerViewModel.kt:1012)",
                    "java.lang.OutOfMemoryError: Failed to allocate a 65552 byte allocation\n" +
                        "\tat androidx.media3.exoplayer.upstream.DefaultAllocator.allocate(DefaultAllocator.java:106)\n" +
                        "\tat tv.nextv.app.ui.player.PlayerViewModel.start(PlayerViewModel.kt:1012)",
                ),
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            now = SampleData.NOW,
            initialPage = SettingsPage.INCIDENT,
        )
    }

    @Test
    fun settingsPlayback() = capture("16g_reglages_lecture") {
        SettingsContent(
            state = SampleData.settings,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            now = SampleData.NOW,
            initialPage = SettingsPage.PLAYBACK,
        )
    }

    @Test
    fun settingsNetwork() = capture("16m_reglages_reseau") {
        SettingsContent(
            state = SampleData.settings.copy(dns = tv.nextv.core.net.DnsProvider.QUAD9),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            vpn = tv.nextv.app.ui.settings.VpnState(active = true, apps = listOf(tv.nextv.app.ui.settings.VpnApp("com.example.vpn", "Mon VPN"))),
            now = SampleData.NOW,
            initialPage = SettingsPage.NETWORK,
        )
    }

    @Test
    fun settingsLink() = capture("16k_reglages_teles_reliees") {
        SettingsContent(
            state = SampleData.settings,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            tvLink = tv.nextv.app.ui.settings.TvLinkUi(
                status = tv.nextv.core.sync.SyncStatus(
                    linked = true,
                    peers = listOf(tv.nextv.core.sync.SyncDevice("a", "Fire TV du salon", at = SampleData.NOW - 3 * 60_000L)),
                    lastSyncAt = SampleData.NOW - 60_000L,
                ),
                invite = tv.nextv.core.sync.SyncInvite("48291306", expiresAt = SampleData.NOW + 8 * 60_000L),
            ),
            now = SampleData.NOW,
            initialPage = SettingsPage.LINK,
        )
    }

    /** Autre télé qui a saisi le code : demande à accepter, avec le nombre de vérification. */
    @Test
    fun settingsLinkRequest() = capture("16k2_reglages_teles_reliees_demande") {
        SettingsContent(
            state = SampleData.settings,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            tvLink = tv.nextv.app.ui.settings.TvLinkUi(
                status = tv.nextv.core.sync.SyncStatus(linked = true, lastSyncAt = SampleData.NOW - 60_000L),
                invite = tv.nextv.core.sync.SyncInvite("48291306", expiresAt = SampleData.NOW + 8 * 60_000L),
                request = tv.nextv.core.sync.PairRequest("a1", "Fire TV de la chambre", "482913"),
            ),
            now = SampleData.NOW,
            initialPage = SettingsPage.LINK,
        )
    }

    @Test
    fun quickSetupInterface() = quickSetup("16h_configuration_interface", QuickSetupStep.INTERFACE)

    @Test
    fun quickSetupColors() = quickSetup("16i_configuration_couleurs", QuickSetupStep.COLORS)

    @Test
    fun quickSetupPlayback() = quickSetup("16j_configuration_lecture", QuickSetupStep.PLAYBACK)

    private fun quickSetup(name: String, step: QuickSetupStep) = capture(name) {
        QuickSetupContent(
            step = step,
            onStep = {},
            onDone = {},
            layout = HomeLayout.STREAMING,
            onLayout = {},
            theme = ThemeStyle.NIGHT,
            onTheme = {},
            quality = QualityTarget.BEST,
            onQuality = {},
            preview = true,
            onPreview = {},
            trailer = true,
            onTrailer = {},
            lastChannel = false,
            onLastChannel = {},
        )
    }

    @Test
    fun settings() = capture("16_reglages") {
        SettingsContent(
            state = SampleData.settings,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onPlaylists = {},
            onRefreshPlaylist = {},
            onRefreshGuide = {},
            onAutoQuality = {},
            onSaveTmdbKey = {},
            onClearTmdbKey = {},
            onProxy = {},
            now = SampleData.NOW,
        )
    }

    @Test
    fun playlists() = capture("17_playlists") {
        SourcesContent(
            state = SampleData.sources,
            redactor = Redactor(),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onAdd = {},
            onActivate = {},
            onRefresh = {},
            onRefreshAll = {},
            onEdit = {},
            onDelete = {},
            now = SampleData.NOW,
        )
    }

    @Test
    fun combinedPlaylists() = capture("17b_playlists_reunies") {
        SourcesContent(
            state = SampleData.combinedSources,
            redactor = Redactor(),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onAdd = {},
            onActivate = {},
            onRefresh = {},
            onRefreshAll = {},
            onEdit = {},
            onDelete = {},
            now = SampleData.NOW,
        )
    }

    @Test
    fun editor() = capture("18_edition") {
        SourceEditorContent(
            state = SampleData.editor,
            snackbarHostState = remember { SnackbarHostState() },
            onEdit = {},
            onPick = {},
            onSave = {},
            onBack = {},
        )
    }

    @Test
    fun editorXtream() = capture("18b_edition_xtream") {
        SourceEditorContent(
            state = SampleData.editorXtream,
            snackbarHostState = remember { SnackbarHostState() },
            onEdit = {},
            onPick = {},
            onSave = {},
            onBack = {},
        )
    }

    @Test
    fun editorKing() = capture("18c_edition_king") {
        SourceEditorContent(
            state = tv.nextv.app.ui.editor.EditorState(name = "King 365", mode = tv.nextv.app.ui.editor.LocationMode.KING, xtreamUsername = "exemple", xtreamPassword = "motdepasse"),
            snackbarHostState = remember { SnackbarHostState() },
            onEdit = {},
            onPick = {},
            onSave = {},
            onBack = {},
        )
    }

    @Test
    fun editorErrors() = capture("19_edition_erreur") {
        SourceEditorContent(
            state = SampleData.editorWithErrors,
            snackbarHostState = remember { SnackbarHostState() },
            onEdit = {},
            onPick = {},
            onSave = {},
            onBack = {},
        )
    }

    @Test
    fun proxy() = capture("20_proxy") {
        ProxySettingsContent(
            state = SampleData.proxy,
            snackbarHostState = remember { SnackbarHostState() },
            onEdit = {},
            onToggleScope = { _, _ -> },
            onSave = {},
            onBack = {},
        )
    }

    @Test
    fun channelGroups() = capture("21_categories_chaines") {
        ChannelGroupsContent(
            groups = SampleData.groups.mapIndexed { index, group ->
                GroupVisibilityRow(group.title, group.count, hidden = index == 2 || index == 4)
            },
            onVisibility = { _, _ -> },
            onShowAll = {},
            onBack = {},
        )
    }

    @Composable
    private fun Home(
        section: HomeSection,
        category: Category,
        reorder: ReorderState = ReorderState(),
        grid: GridColumns = GridColumns(),
        preview: Boolean = false,
        layout: HomeLayout = HomeLayout.LIVE_CENTER,
    ) {
        val channels = remember { flowOf(PagingData.from(SampleData.channels)) }.collectAsLazyPagingItems()
        val movies = remember { flowOf(PagingData.from(SampleData.movies)) }.collectAsLazyPagingItems()
        val series = remember { flowOf(PagingData.from(SampleData.series)) }.collectAsLazyPagingItems()
        HomeContent(
            // Classique : sections ouvertes depuis le menu d'accueil, bouton « Menu » au lieu des onglets.
            onMenu = if (layout == HomeLayout.PREMIUM) ({}) else null,
            section = section,
            groups = when (section) {
                HomeSection.MOVIES -> SampleData.movieGroups
                HomeSection.SERIES -> SampleData.seriesGroups
                else -> SampleData.groups
            },
            category = category,
            query = "",
            channels = channels,
            favoriteChannels = SampleData.favoriteChannels,
            movies = movies,
            favoriteMovies = listOf(SampleData.movies[0], SampleData.movies[5]),
            series = series,
            favoriteSeries = listOf(SampleData.series[0]),
            favoriteKeys = SampleData.favoriteKeys,
            reorder = reorder,
            now = SampleData.NOW,
            snackbarHostState = remember { SnackbarHostState() },
            actions = HomeActions(),
            continueSeries = SampleData.continueSeries,
            continueMovies = listOf(SampleData.movieProgress),
            gridColumns = grid,
            guide = { modifier ->
                GuideContent(
                    state = SampleData.guide,
                    groups = SampleData.groups,
                    selectedGroup = null,
                    onSelectGroup = {},
                    onPlay = {},
                    modifier = modifier,
                )
            },
            football = { modifier ->
                FootballContent(SampleData.football, competition = null, onCompetition = {}, onPlay = {}, modifier = modifier)
            },
            mma = { modifier ->
                tv.nextv.app.ui.mma.MmaContent(SampleData.mma, promotion = null, onPromotion = {}, onPlay = {}, modifier = modifier)
            },
            recentChannels = SampleData.channels.take(3),
            showPreview = preview,
            preview = SampleData.channelPreview.takeIf { preview },
            layout = layout,
            rows = SampleData.rows,
            discover = if (section == HomeSection.SERIES) SampleData.seriesDiscover else SampleData.movieDiscover,
            spotlight = SampleData.spotlight.takeIf { section == HomeSection.MOVIES } ?: SampleData.seriesSpotlight.takeIf { section == HomeSection.SERIES },
        )
    }

    /** Fond imitant une image vidéo, pour juger la lisibilité du bandeau. */
    @Composable
    private fun FakeVideo() {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(Color(0xFF3B5A7A), Color(0xFF8C6A4F), Color(0xFF1E2B22)))),
        )
    }
}

private const val SDK = 35

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SDK], application = Application::class, qualifiers = "fr-rFR-w411dp-h891dp-port-xxhdpi")
class PhoneScreenshots : ScreenshotSuite("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SDK], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class TvScreenshots : ScreenshotSuite("tv")
