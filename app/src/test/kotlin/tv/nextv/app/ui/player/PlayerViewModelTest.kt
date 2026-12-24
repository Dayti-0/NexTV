package tv.nextv.app.ui.player

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import tv.nextv.app.data.db.ChannelEntity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer
import tv.nextv.app.data.db.ProgrammeEntity
import tv.nextv.app.player.ChannelPreviewPlayer
import tv.nextv.app.ui.home.Category
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput
import tv.nextv.core.stream.StillPicture

/**
 * Écran du lecteur, de son ouverture à sa fermeture : il doit s'ouvrir sur un film comme sur une chaîne (une
 * variable utilisée avant d'être prête faisait planter l'application à chaque ouverture), puis traverser la mise
 * en veille et le retour sans erreur.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlayerViewModelTest {

    private val application: Application = RuntimeEnvironment.getApplication()
    private val container = AppContainer(application)

    private fun idle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** Playlist d'une chaîne et d'un film ; rend leurs identifiants (chaîne, film). */
    private fun playlist(liveUrl: String = "http://127.0.0.1:9/live/1.ts"): Pair<Long, Long> = runBlocking {
        val sourceId = container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u")))
        container.playlistStore.replaceChannels(
            sourceId,
            listOf(
                Channel(position = 0, name = "TF1", stream = StreamDescriptor(liveUrl), kind = ContentKind.LIVE, title = "TF1"),
                Channel(position = 1, name = "Le Film (2020)", stream = StreamDescriptor("http://127.0.0.1:9/movie/2.mkv"), kind = ContentKind.MOVIE, title = "Le Film", year = 2020),
            ),
        )
        val live = checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1"))
        val movie = container.channelDao.moviesByKey(sourceId, listOf("movie:le film:2020")).single().id
        live to movie
    }

    /**
     * Attend (au plus quelques secondes réelles) que le lecteur passe à une autre chaîne que [before] : le zapping et
     * l'ouverture de la chaîne lisent la base hors du fil principal (plus lents sur la CI qu'un temps d'attente fixe).
     */
    private fun awaitOtherChannel(viewModel: PlayerViewModel, before: String?) {
        val deadline = System.nanoTime() + 8_000_000_000L
        do idle() while (viewModel.state.value.channelName == before && System.nanoTime() < deadline)
    }

    /**
     * Serveur local qui accepte les connexions sans jamais répondre : un flux qui ne démarre pas, sans erreur (comme
     * DAZN PPV 1, noire pendant un match). Le port 9 refuse au contraire tout de suite (erreur immédiate).
     */
    private val silentServer: java.net.ServerSocket by lazy {
        java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).also { server ->
            val held = java.util.Collections.synchronizedList(mutableListOf<java.net.Socket>())
            Thread {
                while (!server.isClosed) runCatching { held += server.accept() }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun silentUrl(index: Int) = "http://127.0.0.1:${silentServer.localPort}/live/$index.ts"

    /**
     * Serveur local qui envoie autre chose qu'une vidéo : erreur immédiate, sans nouvelles tentatives du lecteur (un 404,
     * lui, est redemandé pendant ~15 s avant d'être signalé).
     */
    private val garbageServer: java.net.ServerSocket by lazy {
        java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).also { server ->
            Thread {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: continue
                    Thread {
                        client.use {
                            runCatching {
                                it.getInputStream().bufferedReader().readLine()
                                val body = "ceci n'est pas une vidéo ".repeat(400).toByteArray()
                                it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                                it.getOutputStream().flush()
                            }
                        }
                    }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun open(channelId: Long): Pair<PlayerViewModel, ViewModelStore> {
        val viewModel = PlayerViewModel(container, SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to channelId)), application)
        // Fermeture de l'écran : comme le fait la navigation.
        val store = ViewModelStore().apply { put("player", viewModel) }
        return viewModel to store
    }

    /**
     * Chaîne refusée par le serveur (403) d'un abonnement terminé : le message dit pourquoi, d'après l'état de
     * l'abonnement (`player_api.php`), au lieu du seul « accès refusé ».
     */
    @Test
    fun aRefusedChannelSaysTheSubscriptionHasEnded() {
        val server = mockwebserver3.MockWebServer()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse =
                if (request.url.encodedPath == "/player_api.php") {
                    mockwebserver3.MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
                        .body("""{"user_info":{"auth":1,"status":"Expired","exp_date":"1764547200","active_cons":"0","max_connections":"1"}}""")
                        .build()
                } else {
                    mockwebserver3.MockResponse.Builder().code(403).build()
                }
        }
        server.start()
        try {
            val root = server.url("/").toString().trimEnd('/')
            val live = runBlocking {
                val sourceId = container.sourceRepository.add(
                    SourceInput(name = "Xtream", location = SourceLocation.Remote("$root/get.php?username=u&password=p&type=m3u_plus")),
                )
                container.playlistStore.replaceChannels(
                    sourceId,
                    listOf(Channel(position = 0, name = "TF1", stream = StreamDescriptor("$root/live/u/p/1.ts"), kind = ContentKind.LIVE, title = "TF1")),
                )
                checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1"))
            }
            val (viewModel, store) = open(live)
            viewModel.onStart()
            // ExoPlayer réessaie un refus quelques fois (1 s, 2 s…) avant de le signaler : le temps avance pas à pas.
            val deadline = System.nanoTime() + 60_000_000_000L
            do {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
                Thread.sleep(20)
            } while (viewModel.state.value.error?.contains("Abonnement terminé") != true && System.nanoTime() < deadline)
            val error = checkNotNull(viewModel.state.value.error)
            assertTrue(error, error.startsWith("Accès au flux refusé"))
            assertTrue(error, error.contains("Abonnement terminé le "))
            store.clear()
            idle()
        } finally {
            server.close()
        }
    }

    /** Match déjà passé dans le guide : badge « Rediffusion » dans le bandeau ; un journal qui repasse n'en a pas. */
    @Test
    fun aMatchShownEarlierIsMarkedAsARebroadcast() {
        val (live, _) = playlist()
        val now = System.currentTimeMillis()
        val hour = 60 * 60_000L
        // Équipes inventées : un vrai match à la même heure (scores en direct lus pendant l'essai) en ferait le direct
        // (Fenerbahçe en jeu le 5/12/2026 pendant la CI).
        val match = "Football : Ligue imaginaire | Bourg-Lointain / Val-Perdu"
        runBlocking {
            container.channelDao.setEpg(live, "tf1.fr")
            val sourceId = checkNotNull(container.channelDao.get(live)).sourceId
            fun programme(title: String, start: Long) =
                ProgrammeEntity(sourceId = sourceId, generation = 0, epgChannelId = "tf1.fr", startMillis = start, stopMillis = start + 2 * hour, title = title, subtitle = null, description = null, category = null)
            container.programmeDao.insertAll(listOf(programme(match, now - 20 * hour), programme(match, now - 30 * 60_000L), programme("Journal", now + 90 * 60_000L)))
        }
        val (viewModel, store) = open(live)
        viewModel.onStart()
        val deadline = System.nanoTime() + 8_000_000_000L
        do idle() while (viewModel.state.value.now == null && System.nanoTime() < deadline)
        val shown = checkNotNull(viewModel.state.value.now)
        assertEquals(match, shown.title)
        assertTrue(shown.rebroadcast)
        assertEquals("Journal", viewModel.state.value.next?.title)
        store.clear()
        idle()
    }

    /**
     * Même match commencé plus d'une heure avant sur une autre chaîne (antenne ouverte tôt sous le titre du match) et
     * encore en cours : ce n'est pas une rediffusion (« Brentford / Everton » en direct sur Canal+, le 23/11/2026).
     */
    @Test
    fun aMatchStillOnAirElsewhereIsNotARebroadcast() {
        val (live, _) = playlist()
        val now = System.currentTimeMillis()
        val minute = 60_000L
        val match = "Brentford / Everton"
        runBlocking {
            container.channelDao.setEpg(live, "tf1.fr")
            val sourceId = checkNotNull(container.channelDao.get(live)).sourceId
            fun programme(channel: String, start: Long, stop: Long) =
                ProgrammeEntity(sourceId = sourceId, generation = 0, epgChannelId = channel, startMillis = start, stopMillis = stop, title = match, subtitle = null, description = null, category = null)
            container.programmeDao.insertAll(
                listOf(programme("autre.fr", now - 80 * minute, now + 60 * minute), programme("tf1.fr", now - 10 * minute, now + 110 * minute)),
            )
        }
        val (viewModel, store) = open(live)
        viewModel.onStart()
        val deadline = System.nanoTime() + 8_000_000_000L
        do idle() while (viewModel.state.value.now == null && System.nanoTime() < deadline)
        val shown = checkNotNull(viewModel.state.value.now)
        assertEquals(match, shown.title)
        assertTrue(!shown.rebroadcast)
        store.clear()
        idle()
    }

    @Test
    fun opensAMovieAndClosesIt() {
        val (_, movie) = playlist()
        assertTrue(!container.playbackOpen.value)
        val (viewModel, store) = open(movie)
        viewModel.onStart()
        idle()
        assertEquals("Le Film", viewModel.state.value.channelName)
        assertTrue(!viewModel.state.value.isLive)
        // Lecteur ouvert : les actualisations automatiques de la playlist et du guide attendent sa fermeture.
        assertTrue(container.playbackOpen.value)
        // Mise en veille puis retour : un film est mis en pause et reprend.
        viewModel.onStop()
        idle()
        viewModel.onStart()
        idle()
        store.clear()
        idle()
        assertTrue(!container.playbackOpen.value)
    }

    private fun awaitActive(active: Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (container.playbackActive.value != active && System.nanoTime() < deadline) idle()
        assertEquals(active, container.playbackActive.value)
    }

    /**
     * Touche Accueil (vers le lanceur NixTV Home) ou veille pendant un direct : le flux est fermé et le lecteur, resté
     * ouvert derrière, ne compte plus comme une lecture (le lanceur peut montrer ses aperçus) ; il recompte dès son
     * retour à l'écran. Un film mis en pause peut garder sa connexion : il compte toujours.
     */
    @Test
    fun aLiveLeftInTheBackgroundGivesItsConnectionBack() {
        val (live, movie) = playlist(silentUrl(1))
        assertFalse(container.playbackActive.value)
        val (viewModel, store) = open(live)
        viewModel.onStart()
        awaitActive(true)
        viewModel.onStop()
        awaitActive(false)
        assertTrue("toujours ouvert, derrière", container.playbackOpen.value)
        viewModel.onStart()
        awaitActive(true)
        store.clear()
        awaitActive(false)

        val (film, filmStore) = open(movie)
        film.onStart()
        awaitActive(true)
        // Film vraiment ouvert (lecteur créé) avant la mise en pause : sinon rien n'est encore connecté.
        val deadline = System.nanoTime() + 8_000_000_000L
        while (film.player.value == null && System.nanoTime() < deadline) idle()
        assertNotNull(film.player.value)
        film.onStop()
        idle()
        assertTrue("film en pause : connexion gardée", container.playbackActive.value)
        filmStore.clear()
        awaitActive(false)
        assertFalse(container.playbackOpen.value)
    }

    /**
     * Carte du lanceur choisie alors qu'un direct est resté derrière (touche Accueil). Android rend la main à NixTV dans
     * cet ordre : onStart, carte remise (onNewIntent), onResume. Le lecteur ne rouvre donc sa chaîne qu'au premier plan,
     * et pas du tout si une carte arrive (elle va le remplacer ; une seule connexion par abonnement). Si la carte ne le
     * remplace pas (chaîne introuvable), la lecture reprend une seconde plus tard.
     */
    @Test
    fun aLiveLeftBehindWaitsForTheLauncherCard() {
        val (live, _) = playlist(silentUrl(1))
        val (viewModel, store) = open(live)
        viewModel.onStart()
        awaitActive(true)
        awaitPlayer(viewModel)
        val looper = shadowOf(Looper.getMainLooper())
        fun leave() {
            container.activityResumed.value = false
            viewModel.onStop()
            awaitActive(false)
            assertNull("direct fermé", viewModel.player.value)
        }
        fun card() = tv.nextv.app.launcher.LauncherOpen(tv.nextv.app.launcher.LauncherRows.KIND_CHANNEL, live)

        // Retour par une carte : rien n'est rouvert ; la carte remplace le lecteur, qui s'arrête.
        leave()
        viewModel.onStart()
        idle()
        assertNull("pas avant le premier plan", viewModel.player.value)
        container.launcherOpen.value = card()
        container.activityResumed.value = true
        idle()
        assertNull("carte en route : rien de rouvert", viewModel.player.value)
        container.launcherOpen.value = null
        viewModel.onStop()
        looper.idleFor(java.time.Duration.ofSeconds(3))
        idle()
        assertNull(viewModel.player.value)
        assertFalse(container.playbackActive.value)

        // Carte sans suite : l'écran reste, la chaîne reprend une seconde après.
        container.activityResumed.value = false
        viewModel.onStart()
        container.launcherOpen.value = card()
        container.activityResumed.value = true
        idle()
        container.launcherOpen.value = null
        idle()
        assertNull("pas tout de suite", viewModel.player.value)
        looper.idleFor(java.time.Duration.ofMillis(1_100))
        awaitPlayer(viewModel)

        // Retour ordinaire (veille, autre appli) : la chaîne est rouverte au premier plan.
        leave()
        viewModel.onStart()
        idle()
        assertNull(viewModel.player.value)
        container.activityResumed.value = true
        awaitPlayer(viewModel)
        store.clear()
        awaitActive(false)
    }

    private fun awaitPlayer(viewModel: PlayerViewModel) {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (viewModel.player.value == null && System.nanoTime() < deadline) idle()
        assertNotNull("lecteur ouvert", viewModel.player.value)
    }

    @Test
    fun aChannelOpenedFromItsPreviewKeepsThePreviewStream() {
        // Serveur qui accepte la connexion sans répondre : le flux reste « en chargement », sans erreur.
        java.net.ServerSocket(0).use { server ->
            val (live, _) = playlist("http://127.0.0.1:${server.localPort}/live/1.ts")
            val previewer = ChannelPreviewPlayer(container.playerFactory, container.sourceRepository, container.settings)
            previewer.volume = 0.2f
            runBlocking { previewer.show(checkNotNull(container.channelDao.get(live))) }
            val shown = checkNotNull(previewer.player.value)
            // Une autre chaîne que celle de l'aperçu : rien n'est confié.
            assertNull(previewer.handOff(live + 1000))
            // OK sur la chaîne de l'aperçu : son lecteur est confié au plein écran, l'aperçu ne l'a plus.
            val handoff = checkNotNull(previewer.handOff(live))
            assertTrue(handoff.buffer.preview)
            container.previewHandoff.offer(handoff)
            assertNull(previewer.player.value)
            previewer.release()

            val (viewModel, store) = open(live)
            // Montré dès l'ouverture de l'écran, avant le chargement de la chaîne : pas d'image noire entre les deux.
            assertSame(shown, viewModel.player.value)
            assertNull(container.previewHandoff.waiting.value)
            viewModel.onStart()
            idle()
            // Le plein écran continue sur le même lecteur (même connexion), au son normal.
            assertSame(shown, viewModel.player.value)
            assertEquals(1f, shown.volume, 0.001f)
            assertEquals(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE, shown.audioAttributes.contentType)
            assertEquals("TF1", viewModel.state.value.channelName)
            // Mémoire tampon et reprises du plein écran (celles de l'aperçu faisaient croire à une connexion lente).
            assertTrue(!handoff.buffer.preview)
            assertTrue(!handoff.taps.preview)
            assertNull(container.previewHandoff.take())
            // Mise en veille puis retour : le flux est rouvert sur un lecteur du plein écran.
            viewModel.onStop()
            idle()
            viewModel.onStart()
            idle()
            assertNotNull(viewModel.player.value)
            assertNotSame(shown, viewModel.player.value)
            store.clear()
        }
    }

    @Test
    fun aPreviewOfAnotherStreamIsClosedBeforePlaying() {
        java.net.ServerSocket(0).use { server ->
            val (live, _) = playlist()
            val other = tv.nextv.app.player.PlaybackRequest(StreamDescriptor("http://127.0.0.1:${server.localPort}/other.ts"), null, null, null)
            val buffer = container.playerFactory.liveLoadControl(preview = true)
            val player = container.playerFactory.create(preview = true, liveBuffer = buffer)
            container.previewHandoff.offer(
                tv.nextv.app.player.PreviewHandoff(player, other, tv.nextv.app.player.StreamTaps(), buffer, tv.nextv.app.player.AdVolumeControl(), setOf(live), toPreview = false),
            )
            val (viewModel, store) = open(live)
            viewModel.onStart()
            idle()
            assertNotNull(viewModel.player.value)
            assertNotSame(player, viewModel.player.value)
            assertNull(container.previewHandoff.take())
            store.clear()
        }
    }

    /**
     * Chaîne en plusieurs versions, qualité visée HD, « Baisser le son des pubs » activé : l'aperçu joue la version
     * que le plein écran ouvrira (HD), et lui confie son lecteur. Avant, il jouait la meilleure version (FHD) et
     * n'avait rien à confier avec ce réglage : le plein écran rouvrait le flux (« Connexion lente »).
     */
    @Test
    fun aChannelInSeveralVersionsIsPreviewedInTheVersionTheFullScreenOpens() {
        java.net.ServerSocket(0).use { server ->
            runBlocking {
                container.settings.setQualityTarget(tv.nextv.core.stream.QualityTarget.HD)
                container.settings.setLowerAdVolume(true)
            }
            val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
            fun live(name: String, n: Int): Channel {
                val parsed = tv.nextv.core.catalog.QualityParser.parse(name)
                return Channel(
                    position = n, name = name, stream = StreamDescriptor("http://127.0.0.1:${server.localPort}/live/$n.ts"), kind = ContentKind.LIVE,
                    title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
                )
            }
            runBlocking { container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(listOf(live("FR| TF1 FHD", 0), live("FR| TF1 HD", 1)))) }
            val key = tv.nextv.core.catalog.LiveVariants.key(tv.nextv.core.catalog.QualityParser.parse("FR| TF1 FHD").variantKey)
            val versions = runBlocking { container.channelDao.variants(sourceId, key) }
            val fhd = checkNotNull(runBlocking { container.channelDao.get(versions.first { it.quality == "FHD" }.id) })
            val hd = checkNotNull(runBlocking { container.channelDao.get(versions.first { it.quality == "HD" }.id) })
            // Qualité visée HD : le plein écran ouvrira la version HD de la chaîne choisie (la FHD dans l'accueil).
            assertEquals(hd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
            val previewer = ChannelPreviewPlayer(container.playerFactory, container.sourceRepository, container.settings)
            runBlocking { previewer.show(hd, rowId = fhd.id) }
            val shown = checkNotNull(previewer.player.value)
            container.previewHandoff.offer(checkNotNull(previewer.handOff(fhd.id)))
            previewer.release()

            val (viewModel, store) = open(fhd.id)
            viewModel.onStart()
            idle()
            assertSame(shown, viewModel.player.value)
            assertEquals(PreviewStart.TAKEN, viewModel.state.value.info.previewStart)
            store.clear()
        }
    }

    /**
     * Chaîne rassemblée en double audio et en son normal : les options du lecteur proposent les deux versions du son.
     * Le son normal choisi, la chaîne repart tout de suite sur sa version, et s'ouvre ensuite directement sur elle.
     */
    @Test
    fun theSoundVersionChosenInTheOptionsIsPlayedAndRemembered() {
        java.net.ServerSocket(0).use { server ->
            val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
            fun live(name: String, n: Int): Channel {
                val parsed = tv.nextv.core.catalog.QualityParser.parse(name)
                return Channel(
                    position = n, name = name, stream = StreamDescriptor("http://127.0.0.1:${server.localPort}/live/$n.ts"), kind = ContentKind.LIVE,
                    title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
                    audio = parsed.audioRank,
                )
            }
            runBlocking {
                container.settings.setMergeChannels(true)
                container.playlistStore.replaceChannels(
                    sourceId,
                    tv.nextv.core.catalog.LiveVariants.unify(listOf(live("FR| CANAL+ FHD (DOUBLE AUDIO)", 0), live("FR| CANAL+ FHD", 1))),
                )
            }
            val listed = checkNotNull(runBlocking { container.channelDao.primaryIdByKey(sourceId, "live:fr canal+") })
            val (viewModel, store) = open(listed)
            viewModel.onStart()
            // Base et réglages lus en arrière-plan : plus lents quand toute la série d'essais tourne (CI).
            val opened = System.nanoTime() + 8_000_000_000L
            do idle() while (viewModel.state.value.soundVersions.size < 2 && System.nanoTime() < opened)
            // Sans choix : la version double audio (ouverte avant le son normal).
            assertEquals(listOf(0, tv.nextv.core.catalog.QualityParser.AUDIO_MULTI), viewModel.state.value.soundVersions)
            assertEquals(tv.nextv.core.catalog.QualityParser.AUDIO_MULTI, viewModel.state.value.soundVersion)

            viewModel.setSoundVersion(0)
            val chosen = System.nanoTime() + 8_000_000_000L
            do idle() while (viewModel.state.value.soundVersion != 0 && System.nanoTime() < chosen)
            assertEquals(0, viewModel.state.value.soundVersion)
            assertEquals(listOf(0, tv.nextv.core.catalog.QualityParser.AUDIO_MULTI), viewModel.state.value.soundVersions)
            assertEquals(0, runBlocking { container.settings.channelSound(sourceId, "live:fr canal+") })
            // Prochaine ouverture (plein écran ou aperçu de l'accueil) : directement la version au son normal.
            val primary = checkNotNull(runBlocking { container.channelDao.get(listed) })
            val start = runBlocking { channelStart(container, primary, primary, isLive = true) }
            assertEquals("FR| CANAL+ FHD", runBlocking { container.channelDao.get(start.startId) }?.name)
            store.clear()
        }
    }

    /**
     * Qualité choisie dans les options (« SD ») : la chaîne repart tout de suite dans cette version, sans qualité
     * automatique, et s'y rouvre (plein écran comme aperçu) jusqu'à la fermeture de l'application. « Automatique » rend
     * la main à la qualité automatique.
     */
    @Test
    fun aQualityChosenInTheOptionsIsKeptForTheChannel() {
        java.net.ServerSocket(0).use { server ->
            val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
            fun live(name: String, n: Int): Channel {
                val parsed = tv.nextv.core.catalog.QualityParser.parse(name)
                return Channel(
                    position = n, name = name, stream = StreamDescriptor("http://127.0.0.1:${server.localPort}/live/$n.ts"), kind = ContentKind.LIVE,
                    title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
                )
            }
            val names = listOf("FR| W9 FHD", "FR| W9 HD", "FR| W9 SD")
            runBlocking {
                container.settings.setAutoQuality(true)
                container.settings.setQualityTarget(tv.nextv.core.stream.QualityTarget.BEST)
                container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(names.mapIndexed { n, name -> live(name, n) }))
            }
            val key = tv.nextv.core.catalog.LiveVariants.key(tv.nextv.core.catalog.QualityParser.parse(names.first()).variantKey)
            val versions = runBlocking { container.channelDao.variants(sourceId, key) }
            val fhd = checkNotNull(runBlocking { container.channelDao.get(versions.first { it.quality == "FHD" }.id) })
            val sd = versions.first { it.quality == "SD" }.id

            val (viewModel, store) = open(fhd.id)
            viewModel.onStart()
            idle()
            assertEquals(listOf("FHD", "HD", "SD"), viewModel.state.value.qualityVersions)
            assertNull(viewModel.state.value.lockedQuality)
            assertEquals("FHD", viewModel.state.value.quality)

            viewModel.lockQuality("SD")
            val deadline = System.nanoTime() + 8_000_000_000L
            do idle() while (viewModel.state.value.quality != "SD" && System.nanoTime() < deadline)
            assertEquals("SD", viewModel.state.value.quality)
            assertEquals("SD", viewModel.state.value.lockedQuality)
            // Prochaine ouverture : directement en SD, sans qualité automatique.
            val start = runBlocking { channelStart(container, fhd, fhd, isLive = true) }
            assertEquals(sd, start.startId)
            assertEquals(false, start.autoQuality)
            assertEquals("SD", start.lockedQuality)
            store.clear()

            val (again, againStore) = open(fhd.id)
            again.onStart()
            idle()
            assertEquals("SD", again.state.value.quality)
            assertEquals("SD", again.state.value.lockedQuality)
            again.lockQuality(null)
            val back = System.nanoTime() + 8_000_000_000L
            do idle() while (again.state.value.quality != "FHD" && System.nanoTime() < back)
            assertEquals("FHD", again.state.value.quality)
            assertNull(again.state.value.lockedQuality)
            assertEquals(fhd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
            againStore.clear()
        }
    }

    /**
     * Autre qualité de la même chaîne : la détection des pubs continue telle quelle, sans repartir de zéro comme pour une
     * autre chaîne.
     */
    @Test
    fun anotherQualityOfTheSameChannelKeepsTheAdDetection() {
        java.net.ServerSocket(0).use { server ->
            runBlocking { container.settings.setLowerAdVolume(true) }
            val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
            fun live(name: String, n: Int): Channel {
                val parsed = tv.nextv.core.catalog.QualityParser.parse(name)
                return Channel(
                    position = n, name = name, stream = StreamDescriptor("http://127.0.0.1:${server.localPort}/live/$n.ts"), kind = ContentKind.LIVE,
                    title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
                )
            }
            val names = listOf("FR| W9 FHD", "FR| W9 HD", "FR| W9 SD")
            runBlocking {
                container.settings.setQualityTarget(tv.nextv.core.stream.QualityTarget.BEST)
                container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(names.mapIndexed { n, name -> live(name, n) }))
            }
            val key = tv.nextv.core.catalog.LiveVariants.key(tv.nextv.core.catalog.QualityParser.parse(names.first()).variantKey)
            val fhd = runBlocking { container.channelDao.variants(sourceId, key) }.first { it.quality == "FHD" }.id
            val (viewModel, store) = open(fhd)
            viewModel.onStart()
            idle()
            val guard = viewModel.engine.adVolume.guard
            viewModel.lockQuality("SD")
            val deadline = System.nanoTime() + 8_000_000_000L
            do idle() while (viewModel.state.value.quality != "SD" && System.nanoTime() < deadline)
            assertEquals("SD", viewModel.state.value.quality)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
            idle()
            // Pas de nouveau départ de la détection : c'est la même chaîne.
            assertTrue(viewModel.engine.adVolume.enabled)
            assertSame(guard, viewModel.engine.adVolume.guard)
            store.clear()
        }
    }

    /**
     * Radio (son sans image) : la détection des pubs s'arrête. Sans image, elle prenait le silence entre deux morceaux
     * pour une coupure et baissait la musique, de nouveau à chaque changement de radio.
     */
    @Test
    fun aRadioStreamStopsTheAdDetection() {
        runBlocking { container.settings.setLowerAdVolume(true) }
        val (live, _) = playlist()
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        assertTrue(viewModel.engine.adVolume.enabled)
        // Pistes du flux : du son seulement.
        viewModel.engine.radioStream()
        idle()
        assertFalse(viewModel.engine.adVolume.enabled)
        assertFalse(viewModel.engine.adVolume.attenuating)
        store.clear()
    }

    /**
     * Dernière qualité qui a fonctionné (ici SD, les versions FHD et HD en panne) : la chaîne repart d'elle juste après,
     * mais plus quelques heures plus tard : de la meilleure version. Elle repartait de SD, puis remontait peu à peu.
     */
    @Test
    fun theRememberedQualityIsUsedForAnHourOnly() {
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Test", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
        fun live(name: String, n: Int): Channel {
            val parsed = tv.nextv.core.catalog.QualityParser.parse(name)
            return Channel(
                position = n, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$n.ts"), kind = ContentKind.LIVE,
                title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
            )
        }
        val names = listOf("FR| RMC SPORT 1 FHD", "FR| RMC SPORT 1 HD", "FR| RMC SPORT 1 SD")
        runBlocking {
            container.settings.setAutoQuality(true)
            container.settings.setQualityTarget(tv.nextv.core.stream.QualityTarget.BEST)
            container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(names.mapIndexed { n, name -> live(name, n) }))
        }
        val key = tv.nextv.core.catalog.LiveVariants.key(tv.nextv.core.catalog.QualityParser.parse(names.first()).variantKey)
        val versions = runBlocking { container.channelDao.variants(sourceId, key) }
        val fhd = checkNotNull(runBlocking { container.channelDao.get(versions.first { it.quality == "FHD" }.id) })
        val sd = versions.first { it.quality == "SD" }.id
        fun start() = runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId
        // SD a joué une minute sans problème cet après-midi : juste après, la chaîne repart de SD.
        runBlocking { container.settings.rememberWorkingQuality(sourceId, key, "SD") }
        assertEquals(sd, start())
        // Trois heures plus tard : de la meilleure version.
        runBlocking { container.settings.rememberWorkingQuality(sourceId, key, "SD", now = System.currentTimeMillis() - 3 * 60 * 60_000L) }
        assertEquals(fhd.id, start())
    }

    /** Aperçu qui n'a rien pu confier : le plein écran le dit dans ses infos de lecture (rouvert, et pourquoi). */
    @Test
    fun theInfoPanelTellsWhyThePreviewStreamWasReopened() {
        val (live, _) = playlist()
        container.previewHandoff.missed(live, tv.nextv.app.player.HandoffMiss.OTHER_CHANNEL)
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        assertEquals(PreviewStart.OTHER_CHANNEL, viewModel.state.value.info.previewStart)
        store.clear()
    }

    @Test
    fun backToHomeTheChannelStreamGoesToThePreview() {
        java.net.ServerSocket(0).use { server ->
            val (live, _) = playlist("http://127.0.0.1:${server.localPort}/live/1.ts")
            val (viewModel, store) = open(live)
            viewModel.onStart()
            idle()
            val playing = checkNotNull(viewModel.player.value)
            // Retour à l'accueil : le lecteur en marche est confié à l'aperçu de la chaîne, réglé pour lui.
            viewModel.keepStreamForHome()
            val handoff = checkNotNull(container.previewHandoff.waiting.value)
            assertSame(playing, handoff.player)
            // Sa couche vidéo part avec lui : le décodeur ne change pas de destination en passant dans l'aperçu.
            assertTrue(tv.nextv.app.player.VideoLayers.has(playing))
            assertTrue(handoff.toPreview)
            assertTrue(live in handoff.channelIds)
            assertTrue(handoff.buffer.preview)
            assertTrue(handoff.taps.preview)
            assertNull(handoff.taps.listener)
            assertNull(handoff.taps.recording)
            assertNull(viewModel.player.value)
            // Fermeture de l'écran : ce lecteur n'est pas libéré, l'aperçu le reprend.
            viewModel.onStop()
            store.clear()
            idle()
            val previewer = ChannelPreviewPlayer(container.playerFactory, container.sourceRepository, container.settings)
            previewer.adopt(checkNotNull(container.previewHandoff.takeFor(live, toPreview = true)), live)
            assertSame(playing, previewer.player.value)
            assertEquals(androidx.media3.common.Player.STATE_BUFFERING, playing.playbackState)
            previewer.release()
        }
    }

    @Test
    fun withoutSmoothSwitchingTheStreamIsClosedBackToHome() {
        java.net.ServerSocket(0).use { server ->
            kotlinx.coroutines.runBlocking { container.settings.setPreviewHandoff(false) }
            val (live, _) = playlist("http://127.0.0.1:${server.localPort}/live/1.ts")
            val (viewModel, store) = open(live)
            viewModel.onStart()
            idle()
            val playing = checkNotNull(viewModel.player.value)
            // Réglage coupé : pas de couche vidéo, le direct n'est pas confié à l'aperçu (fermé puis rouvert, comme avant).
            assertTrue(!tv.nextv.app.player.VideoLayers.has(playing))
            viewModel.keepStreamForHome()
            assertNull(container.previewHandoff.waiting.value)
            store.clear()
            kotlinx.coroutines.runBlocking { container.settings.setPreviewHandoff(true) }
        }
    }

    @Test
    fun aMovieIsNotHandedToThePreview() {
        val (_, movie) = playlist()
        val (viewModel, store) = open(movie)
        viewModel.onStart()
        idle()
        // Film : rien n'est confié à l'aperçu (seul un direct peut continuer dans l'accueil).
        viewModel.keepStreamForHome()
        assertNull(container.previewHandoff.waiting.value)
        store.clear()
    }

    @Test
    fun opensAChannelAndReopensItAfterStandby() {
        val (live, _) = playlist()
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        assertTrue(viewModel.state.value.isLive)
        assertNotNull(viewModel.player.value)
        // Mise en veille : le flux du direct est fermé (connexion et décodeur rendus)…
        viewModel.onStop()
        idle()
        assertNull(viewModel.player.value)
        // … et la chaîne est rouverte au retour.
        viewModel.onStart()
        idle()
        assertNotNull(viewModel.player.value)
        assertEquals("TF1", viewModel.state.value.channelName)
        store.clear()
    }

    @Test
    fun theRemoteKeysOfALiveChannelNeverCrash() {
        val (live, _) = playlist()
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        // Pause (différé), reprise, retour en arrière, retour au direct, zapping, menu, nouvel essai : le flux
        // de test ne répond pas, chaque commande doit le supporter.
        viewModel.togglePause()
        idle()
        viewModel.togglePause()
        idle()
        viewModel.rewindLive(10)
        idle()
        viewModel.backToLive()
        idle()
        viewModel.zap(1)
        viewModel.zap(-1)
        viewModel.previousChannel()
        idle()
        viewModel.openMenu()
        viewModel.closeMenu()
        viewModel.retry()
        idle()
        viewModel.onStop()
        viewModel.onStart()
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        store.clear()
    }

    /**
     * Pause, reprise, pause, reprise sur un direct continu (aussi très vite) : la lecture reprend chaque fois depuis le
     * direct gardé, sur la même connexion. La seconde pause arrêtait le lecteur et ouvrait une autre connexion ; la
     * reprise relançait un lecteur arrêté (image figée jusqu'au changement de chaîne).
     */
    @Test
    fun pausingALiveChannelAgainKeepsItPlaying() {
        val server = mockwebserver3.MockWebServer()
        // Flux MPEG-TS sans fin (paquets vides) : la connexion reste ouverte comme celle d'un vrai direct.
        val packet = ByteArray(188).also {
            it[0] = 0x47
            it[1] = 0x1F
            it[2] = 0xFF.toByte()
            it[3] = 0x10
        }
        val body = okio.Buffer().apply { repeat(20_000) { write(packet) } }
        server.enqueue(mockwebserver3.MockResponse.Builder().body(body).throttleBody(188L * 100, 100, java.util.concurrent.TimeUnit.MILLISECONDS).build())
        server.start()
        try {
            val (live, _) = playlist(server.url("/live/1.ts").toString())
            val (viewModel, store) = open(live)
            viewModel.onStart()
            idle()
            fun assertPlaying(step: String) {
                val player = checkNotNull(viewModel.player.value)
                assertTrue("$step : lecteur arrêté", player.playbackState != androidx.media3.common.Player.STATE_IDLE)
                assertTrue("$step : pas en lecture", player.playWhenReady)
                assertTrue("$step : encore en pause", !viewModel.state.value.paused)
            }
            repeat(2) { round ->
                viewModel.togglePause()
                idle()
                assertTrue(viewModel.state.value.paused)
                viewModel.togglePause()
                idle()
                assertPlaying("reprise ${round + 1}")
            }
            // Très vite, sans attendre entre les appuis.
            repeat(4) { viewModel.togglePause() }
            idle()
            assertPlaying("appuis rapides")
            // Touche « Lecture » seule (envoyée par la télé en HDMI) : jamais de pause ; « Pause » seule : jamais de reprise.
            viewModel.mediaKey(play = true)
            idle()
            assertPlaying("« Lecture » pendant la lecture")
            viewModel.mediaKey(play = false)
            idle()
            assertTrue(viewModel.state.value.paused)
            viewModel.mediaKey(play = false)
            idle()
            assertTrue(viewModel.state.value.paused)
            viewModel.mediaKey(play = true)
            idle()
            assertPlaying("« Lecture » pendant la pause")
            // Toujours la connexion du départ : pas de seconde connexion (souvent refusée par l'abonnement).
            assertEquals(1, server.requestCount)
            store.clear()
        } finally {
            server.close()
        }
    }

    /**
     * Vidéo du direct d'une radio (Skyrock) : la page YouTube prend le son et Android met la radio en pause dessous.
     * Pas d'icône de pause à montrer pendant la vidéo ; la radio repart quand la vidéo s'en va.
     */
    @Test
    fun theRadioPausedUnderItsLiveVideoPlaysAgainAfterIt() {
        val (live, _) = playlist()
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        val player = checkNotNull(viewModel.player.value)
        viewModel.radioVideoShown(true)
        assertTrue(viewModel.state.value.radioVideoOnScreen)
        viewModel.radioVideoQuality("hd1080")
        assertEquals("1080p", viewModel.state.value.radioVideoQuality)
        // Son pris par la vidéo : Android met la radio en pause.
        player.playWhenReady = false
        idle()
        viewModel.radioVideoShown(false)
        idle()
        assertTrue(!viewModel.state.value.radioVideoOnScreen)
        assertNull(viewModel.state.value.radioVideoQuality)
        assertTrue("radio pas repartie", checkNotNull(viewModel.player.value).playWhenReady)
        assertEquals(1f, checkNotNull(viewModel.player.value).volume)
        store.clear()
    }

    /**
     * Chaîne ouverte depuis les favoris : haut/bas zappe dans les favoris (dans leur ordre, en boucle) et « Retour »
     * ouvre le menu sur les favoris ; ouverte d'ailleurs, le menu reste sur sa catégorie.
     */
    @Test
    fun aChannelOpenedFromTheFavoritesStaysInTheFavorites() {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Favoris", location = SourceLocation.Remote("http://127.0.0.1:9/fav.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf("TF1" to "TNT", "France 2" to "TNT", "M6" to "TNT", "Arte" to "TNT").mapIndexed { index, (name, group) ->
                    Channel(position = index, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$index.ts"), groupTitle = group, title = name)
                },
            )
            // Favoris dans l'ordre choisi : Arte, puis TF1 (France 2 et M6 n'en sont pas).
            listOf("live:arte", "live:tf1").forEach { key -> container.favorites.toggle(id, ContentKind.LIVE, key, key, null) }
            id
        }
        val tf1 = runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:tf1")) }
        val viewModel = PlayerViewModel(
            container,
            SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to tf1, PlayerViewModel.ARG_FAVORITES to true)),
            application,
        )
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        // Ouverte depuis l'accueil : aucune catégorie du menu à suivre au retour.
        assertEquals(null, container.lastLiveCategory.value)
        // Bas depuis TF1 (dernière favorite) : retour à Arte, pas France 2.
        viewModel.zap(1)
        idle()
        assertEquals("Arte", viewModel.state.value.channelName)
        viewModel.zap(-1)
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        viewModel.openMenu()
        idle()
        assertEquals(Category.Favorites, viewModel.menu.value.category)
        assertEquals(1, viewModel.menu.value.initialIndex)
        // Chaîne choisie dans une autre catégorie du menu : zapping dans toute la playlist.
        viewModel.selectMenuCategory(Category.Group("TNT"))
        viewModel.playFromMenu(runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:france 2")) })
        idle()
        assertEquals("France 2", viewModel.state.value.channelName)
        // Au retour, l'accueil passera à cette catégorie, sur la chaîne regardée.
        assertEquals(Category.Group("TNT"), container.lastLiveCategory.value)
        assertEquals("live:france 2", container.lastLiveChannel.value)
        viewModel.zap(1)
        idle()
        assertEquals("M6", viewModel.state.value.channelName)
        viewModel.openMenu()
        idle()
        assertEquals(Category.Group("TNT"), viewModel.menu.value.category)
        store.clear()
    }

    /**
     * Chaîne ouverte depuis une catégorie (accueil, guide) : haut/bas reste dans cette catégorie, en boucle. Depuis la
     * première chaîne de « CANAL+ », « bas » va à la dernière de « CANAL+ », et non à la chaîne d'avant dans toute la
     * playlist (France 2). Une chaîne choisie ensuite dans le menu zappe dans la catégorie du menu où elle a été choisie.
     */
    @Test
    fun aChannelOpenedFromACategoryZapsInThatCategory() {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Catégories", location = SourceLocation.Remote("http://127.0.0.1:9/groups.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf(
                    "TF1" to "TNT", "France 2" to "TNT",
                    "Canal+" to "CANAL+", "Canal+ Sport" to "CANAL+", "Canal+ Cinéma" to "CANAL+",
                    "beIN Sports 1" to "SPORT",
                ).mapIndexed { index, (name, group) ->
                    Channel(position = index, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$index.ts"), groupTitle = group, title = name)
                },
            )
            id
        }
        fun idOf(key: String) = runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, key)) }
        val viewModel = PlayerViewModel(
            container,
            SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to idOf("live:canal"), PlayerViewModel.ARG_GROUP to "CANAL+")),
            application,
        )
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        idle()
        assertEquals("Canal+", viewModel.state.value.channelName)
        fun zap(direction: Int): String? {
            val before = viewModel.state.value.channelName
            viewModel.zap(direction)
            awaitOtherChannel(viewModel, before)
            return viewModel.state.value.channelName
        }
        fun pick(category: Category, key: String) {
            val before = viewModel.state.value.channelName
            viewModel.selectMenuCategory(category)
            viewModel.playFromMenu(idOf(key))
            awaitOtherChannel(viewModel, before)
        }
        // Bas depuis la première chaîne de la catégorie : la dernière de la catégorie.
        assertEquals("Canal+ Cinéma", zap(-1))
        // Haut depuis la dernière : retour à la première, pas beIN Sports 1 (catégorie suivante).
        assertEquals("Canal+", zap(1))
        assertEquals("Canal+ Sport", zap(1))
        assertEquals("Canal+", zap(-1))
        // « Retour » : le menu s'ouvre sur cette catégorie.
        viewModel.openMenu()
        idle()
        assertEquals(Category.Group("CANAL+"), viewModel.menu.value.category)

        // Chaîne choisie dans « Toutes les chaînes » du menu : haut/bas parcourt toute la playlist.
        pick(Category.All, "live:bein sports 1")
        assertEquals("beIN Sports 1", viewModel.state.value.channelName)
        assertEquals("TF1", zap(1))

        // Chaîne choisie dans une autre catégorie du menu : le zapping reste dans celle-ci.
        viewModel.openMenu()
        idle()
        pick(Category.Group("TNT"), "live:france 2")
        assertEquals("France 2", viewModel.state.value.channelName)
        assertEquals("TF1", zap(1))
        assertEquals("France 2", zap(1))
        store.clear()
    }

    /**
     * Appuis rapides sur haut/bas (ou touche maintenue) : chacun avance d'une chaîne, depuis celle que l'appui précédent a
     * demandée, même pas encore chargée. Avant, ils partaient tous de la chaîne qui jouait : deux appuis rouvraient la
     * même voisine.
     */
    @Test
    fun quickZapsMoveOneChannelEach() {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Zapping", location = SourceLocation.Remote("http://127.0.0.1:9/zap.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf("TF1", "France 2", "France 3", "France 4", "France 5", "M6").mapIndexed { index, name ->
                    Channel(position = index, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$index.ts"), groupTitle = "TNT", title = name)
                },
            )
            id
        }
        fun idOf(key: String) = runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, key)) }
        val viewModel = PlayerViewModel(container, SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to idOf("live:tf1"))), application)
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        fun settle(expected: String) {
            val deadline = System.nanoTime() + 8_000_000_000L
            do idle() while (viewModel.state.value.channelName != expected && System.nanoTime() < deadline)
            assertEquals(expected, viewModel.state.value.channelName)
        }
        viewModel.zap(1)
        viewModel.zap(1)
        settle("France 3")
        viewModel.zap(1)
        viewModel.zap(1)
        viewModel.zap(1)
        settle("M6")
        // En arrière, en passant le début de la liste (en boucle).
        viewModel.zap(-1)
        viewModel.zap(-1)
        viewModel.zap(-1)
        viewModel.zap(-1)
        viewModel.zap(-1)
        viewModel.zap(-1)
        viewModel.zap(-1)
        settle("France 5")
        // Touche maintenue : une répétition arrivée pendant le zapping d'avant est ignorée (sinon, sur un appareil lent,
        // les chaînes défilaient encore après le relâchement).
        viewModel.zap(1)
        viewModel.zap(1, held = true)
        settle("M6")
        idle()
        assertEquals("M6", viewModel.state.value.channelName)
        store.clear()
    }

    /**
     * Match choisi dans la section Foot : haut/bas passent d'une de ses chaînes à l'autre (dans l'ordre du match, en
     * boucle), « Retour » ouvre le menu sur sa catégorie, et une chaîne choisie ailleurs dans le menu rend le zapping
     * habituel.
     */
    @Test
    fun aMatchChosenInTheFootballSectionZapsThroughItsChannels() {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Match", location = SourceLocation.Remote("http://127.0.0.1:9/match.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf(
                    "TF1" to "TNT", "Canal+" to "CANAL+", "Canal+ Sport 2" to "CANAL+", "Canal+ Live 1" to "CANAL+", "DAZN 1" to "SPORT",
                ).mapIndexed { index, (name, group) ->
                    // Flux muets : une erreur ferait passer le lecteur tout seul à la chaîne suivante du match.
                    Channel(position = index, name = name, stream = StreamDescriptor(silentUrl(index)), groupTitle = group, title = name)
                },
            )
            id
        }
        fun idOf(key: String) = runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, key)) }
        val match = MenuMatch(
            Category.Match("CHAMPIONS_LEAGUE-1-PSG – Roma", "PSG – Roma"),
            listOf(idOf("live:canal sport 2"), idOf("live:canal live 1"), idOf("live:dazn 1")),
        )
        container.pendingMatch.value = match
        val viewModel = PlayerViewModel(container, SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to idOf("live:canal sport 2"))), application)
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        idle()
        assertEquals("Canal+ Sport 2", viewModel.state.value.channelName)
        assertEquals(null, container.pendingMatch.value)
        fun zap(direction: Int): String? {
            val before = viewModel.state.value.channelName
            viewModel.zap(direction)
            awaitOtherChannel(viewModel, before)
            return viewModel.state.value.channelName
        }
        // La première chaîne du match n'est pas la bonne : haut, la suivante du match, puis DAZN 1 (autre catégorie de la
        // playlist, mais chaîne du match), puis retour à la première ; bas : la dernière.
        assertEquals("Canal+ Live 1", zap(1))
        assertEquals(MatchPosition(2, 3), viewModel.state.value.matchPosition)
        assertEquals("DAZN 1", zap(1))
        assertEquals("Canal+ Sport 2", zap(1))
        assertEquals("DAZN 1", zap(-1))
        // « Retour » : le menu s'ouvre sur la catégorie du match, avec ses chaînes.
        viewModel.openMenu()
        idle()
        assertEquals(match.category, viewModel.menu.value.category)
        assertEquals(match.category, viewModel.menuMatches.value.first().category)
        // Chaîne choisie dans une autre catégorie : zapping habituel dans celle-ci.
        val before = viewModel.state.value.channelName
        viewModel.selectMenuCategory(Category.Group("TNT"))
        viewModel.playFromMenu(idOf("live:tf1"))
        awaitOtherChannel(viewModel, before)
        assertEquals("TF1", viewModel.state.value.channelName)
        assertEquals(null, viewModel.state.value.matchPosition)
        store.clear()
    }

    /** Match sur trois chaînes (la première refuse la connexion, les autres sont muettes) : identifiants et magasin. */
    private fun matchPlaylist(firstUrl: String): Pair<MenuMatch, Map<String, Long>> {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Match", location = SourceLocation.Remote("http://127.0.0.1:9/match2.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf("DAZN PPV 1", "DAZN LALIGA 2", "ESPN Deportes").mapIndexed { index, name ->
                    Channel(position = index, name = name, stream = StreamDescriptor(if (index == 0) firstUrl else silentUrl(10 + index)), groupTitle = "SPORT", title = name)
                },
            )
            id
        }
        val ids = listOf("live:dazn ppv 1", "live:dazn laliga 2", "live:espn deportes").associateWith { key ->
            runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, key)) }
        }
        return MenuMatch(Category.Match("LA_LIGA-1-Barcelona – Atlético", "Barcelona – Atlético"), ids.values.toList()) to ids
    }

    /** Versions d'une chaîne (TF1 FHD / HD / SD) aux adresses données, dans la playlist [sourceId] : FHD, HD, SD. */
    private fun versions(sourceId: Long, urls: List<String>): List<ChannelEntity> {
        val names = listOf("FR| TF1 FHD", "FR| TF1 HD", "FR| TF1 SD")
        val channels = urls.mapIndexed { n, url ->
            val parsed = tv.nextv.core.catalog.QualityParser.parse(names[n])
            Channel(
                position = n, name = names[n], stream = StreamDescriptor(url), kind = ContentKind.LIVE,
                title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
            )
        }
        runBlocking { container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(channels)) }
        val key = tv.nextv.core.catalog.LiveVariants.key(tv.nextv.core.catalog.QualityParser.parse(names[0]).variantKey)
        val found = runBlocking { container.channelDao.variants(sourceId, key) }
        return listOf("FHD", "HD", "SD").take(urls.size).map { q -> checkNotNull(runBlocking { container.channelDao.get(found.first { it.quality == q }.id) }) }
    }

    /** Fournisseurs de [combined], par nom. */
    private val providers = HashMap<String, Long>()

    /** Playlists de [urls] (nom, puis adresses de TF1 FHD, HD, SD) réunies dans cet ordre ; ses lignes par fournisseur et qualité. */
    private fun combined(vararg urls: Pair<String, List<String>>, mirrors: Map<String, String> = emptyMap()): Map<Pair<String, String>, ChannelEntity> {
        for ((name, streams) in urls) {
            val id = runBlocking {
                container.sourceRepository.add(
                    SourceInput(
                        name = name, location = SourceLocation.Remote(streams.first().substringBefore("/live/") + "/get.php?username=$name&password=p&type=m3u_plus"),
                        mirrors = listOfNotNull(mirrors[name]),
                    ),
                )
            }
            versions(id, streams)
            providers[name] = id
        }
        val rows = unite(urls.map { it.first })
        // Réglages communs aux tests : qualité visée remise à la meilleure, et celle qu'un autre a retenue pour cette chaîne oubliée.
        runBlocking {
            container.settings.setAutoQuality(true)
            container.settings.setQualityTarget(tv.nextv.core.stream.QualityTarget.BEST)
            container.settings.rememberWorkingQuality(rows, "fr tf1", "FHD", now = 0)
        }
        val names = providers.entries.associate { it.value to it.key }
        return runBlocking { container.channelDao.variants(rows, "fr tf1").map { checkNotNull(container.channelDao.get(it.id)) } }
            .associateBy { names.getValue(it.originId) to it.quality.orEmpty() }
    }

    /** Réunit les playlists [names] de [providers], qui ont déjà leurs chaînes. @return la playlist réunie. */
    private fun unite(names: List<String>): Long = runBlocking {
        for (name in names) {
            container.playlistStore.updateStatus(
                providers.getValue(name), tv.nextv.core.model.SourceStatus(lastAttemptAtMillis = 1, lastSuccessAtMillis = 1, channelCount = 1),
            )
        }
        val list = checkNotNull(container.sourceRepository.combine(names.map(providers::getValue)))
        assertTrue(container.sourceRepository.refresh(list, includeEpg = false) is tv.nextv.core.repository.RefreshResult.Success)
        list
    }

    /** Le temps avance d'une seconde à la fois jusqu'à ce que [until] soit vrai (une minute réelle au plus). */
    private fun awaitPlayer(until: () -> Boolean) {
        val deadline = System.nanoTime() + 60_000_000_000L
        while (!until() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            Thread.sleep(20)
        }
    }

    private fun garbageUrl(index: Int) = "http://127.0.0.1:${garbageServer.localPort}/live/u/p/$index.ts"

    /**
     * Playlists réunies (demande du 24/12/2026 : « une chaîne FHD ne fonctionne pas, ça teste l'autre fournisseur avant de
     * descendre ») : la FHD de King ne s'ouvre pas, celle d'Atlas est lue, avec le compte d'Atlas.
     */
    @Test
    fun aVersionThatDoesNotOpenIsReadAtTheOtherProviderFirst() {
        val rows = combined("King" to listOf(garbageUrl(301), silentUrl(302)), "Atlas" to listOf(silentUrl(401), silentUrl(402)))
        val fhd = rows.getValue("King" to "FHD")
        // À qualité égale, la première playlist d'abord ; l'autre reste à portée quand la qualité ne doit pas changer.
        val start = runBlocking { channelStart(container, fhd, fhd, isLive = true) }
        assertEquals(fhd.id, start.startId)
        assertEquals(providers.getValue("King"), start.options.first { it.channelId == fhd.id }.provider)

        val (viewModel, store) = open(fhd.id)
        viewModel.onStart()
        awaitPlayer { viewModel.state.value.provider == "Atlas" }
        assertEquals("Atlas", viewModel.state.value.provider)
        assertEquals("FHD", viewModel.state.value.quality)
        assertEquals("King ne répond pas : lecture par Atlas", viewModel.state.value.qualityNotice)
        assertNull(viewModel.state.value.error)
        store.clear()
        idle()
    }

    /** Qualité choisie à la main : elle ne change pas, mais l'autre fournisseur est essayé quand même. */
    @Test
    fun aQualityChosenByHandIsStillLookedForAtTheOtherProvider() {
        val rows = combined("King" to listOf(silentUrl(311), garbageUrl(312)), "Atlas" to listOf(silentUrl(411), silentUrl(412)))
        val (viewModel, store) = open(rows.getValue("King" to "FHD").id)
        viewModel.onStart()
        idle()
        assertEquals(listOf("FHD", "HD"), viewModel.state.value.qualityVersions)
        viewModel.lockQuality("HD")
        awaitPlayer { viewModel.state.value.provider == "Atlas" }
        assertEquals("Atlas", viewModel.state.value.provider)
        assertEquals("HD", viewModel.state.value.quality)
        assertEquals("HD", viewModel.state.value.lockedQuality)
        viewModel.lockQuality(null)
        idle()
        store.clear()
        idle()
    }

    /** Écran « momentanément indisponible » chez l'un : la même qualité chez l'autre ; il n'est écarté que pour la soirée. */
    @Test
    fun aWaitingScreenAtOneProviderIsLeftForTheOther() {
        val rows = combined("King" to listOf(silentUrl(321), silentUrl(322)), "Atlas" to listOf(silentUrl(421), silentUrl(422)))
        val fhd = rows.getValue("King" to "FHD")
        val (viewModel, store) = open(fhd.id)
        viewModel.onStart()
        idle()
        assertEquals("King", viewModel.state.value.provider)
        val images = { _: String?, second: Int -> if (viewModel.state.value.provider == "Atlas") television(second) else waitingScreen(second) }
        watch(viewModel, 20, { viewModel.state.value.provider == "Atlas" }, images)
        assertEquals("Atlas", viewModel.state.value.provider)
        assertEquals("FHD", viewModel.state.value.quality)
        assertEquals("Indisponible chez King : lecture par Atlas", viewModel.state.value.qualityNotice)
        watch(viewModel, 6, image = images)
        fun start() = runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId
        val deadline = System.nanoTime() + 5_000_000_000L
        do idle() while (start() == fhd.id && System.nanoTime() < deadline)
        assertEquals(rows.getValue("Atlas" to "FHD").id, start())
        store.clear()
        idle()
    }

    /** Fournisseur qui n'ouvre plus rien (serveur en panne, abonnement pris ailleurs) : les chaînes suivantes commencent par l'autre. */
    @Test
    fun aProviderThatOpensNothingIsNoLongerTriedFirst() {
        val rows = combined("King" to listOf(silentUrl(331), silentUrl(332)), "Atlas" to listOf(silentUrl(431)))
        val fhd = rows.getValue("King" to "FHD")
        fun start() = runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId
        assertEquals(fhd.id, start())
        container.providerTroubles.failed(providers.getValue("King"), "fr m6")
        container.providerTroubles.failed(providers.getValue("King"), "fr w9")
        assertEquals(rows.getValue("Atlas" to "FHD").id, start())
        container.providerTroubles.played(providers.getValue("King"))
        assertEquals(fhd.id, start())
    }

    /** Plus aucune version nulle part : le serveur de secours de l'autre fournisseur est essayé aussi. */
    @Test
    fun theBackupServerOfTheOtherProviderIsTriedToo() {
        val refusing = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = mockwebserver3.MockResponse.Builder().code(404).build()
        }
        val servers = List(3) { mockwebserver3.MockWebServer().apply { dispatcher = refusing; start() } }
        try {
            val (king, atlas, backup) = servers.map { it.url("/").toString().trimEnd('/') }
            val rows = combined("King" to listOf("$king/live/u/p/341.ts"), "Atlas" to listOf("$atlas/live/u/p/441.ts"), mirrors = mapOf("King" to backup))
            val (viewModel, store) = open(rows.getValue("King" to "FHD").id)
            viewModel.onStart()
            awaitPlayer { servers[2].requestCount > 0 || viewModel.state.value.error != null }
            assertTrue(servers[1].requestCount > 0)
            assertTrue(servers[2].requestCount > 0)
            assertEquals("King", viewModel.state.value.provider)
            store.clear()
            idle()
        } finally {
            servers.forEach { it.close() }
        }
    }

    /** Film que King ne donne pas : sa copie chez Atlas, au même endroit. */
    @Test
    fun aFilmThatDoesNotOpenIsReadAtTheOtherProvider() {
        for ((name, url) in listOf("King" to garbageUrl(351).replace("/live/", "/movie/"), "Atlas" to silentUrl(451).replace("/live/", "/movie/"))) {
            providers[name] = runBlocking {
                val id = container.sourceRepository.add(SourceInput(name = name, location = SourceLocation.Remote("http://127.0.0.1:9/$name.m3u")))
                container.playlistStore.replaceChannels(
                    id, listOf(Channel(position = 0, name = "Le Film (2020)", stream = StreamDescriptor(url), kind = ContentKind.MOVIE, title = "Le Film", year = 2020)),
                )
                id
            }
        }
        val list = unite(listOf("King", "Atlas"))
        // Une seule affiche, avec les copies des deux.
        val film = runBlocking { container.channelDao.moviesByKey(list, listOf("movie:le film:2020")) }.also { assertEquals(2, it.size) }.first()
        val (viewModel, store) = open(film.id)
        viewModel.onStart()
        awaitPlayer { viewModel.state.value.provider == "Atlas" }
        assertEquals("Atlas", viewModel.state.value.provider)
        assertEquals("King ne répond pas : lecture par Atlas", viewModel.state.value.qualityNotice)
        assertNull(viewModel.state.value.error)
        store.clear()
        idle()
    }

    /**
     * Version notée en panne (FHD morte sur Iron TV, 5/12/2026) : la chaîne commence par la meilleure qui marche, et la
     * qualité automatique n'y remonte pas. Toutes en panne : rien n'est écarté.
     */
    @Test
    fun aBrokenVersionIsNotWhereTheChannelStarts() {
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Iron", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
        val (fhd, hd, sd) = versions(sourceId, listOf("http://127.0.0.1:9/live/u/p/101.ts", "http://127.0.0.1:9/live/u/p/102.ts", "http://127.0.0.1:9/live/u/p/103.ts"))
        assertEquals(fhd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)

        runBlocking { container.settings.markBrokenVersions(sourceId, listOf(brokenVersionKey(fhd)), broken = true) }
        val start = runBlocking { channelStart(container, fhd, fhd, isLive = true) }
        assertEquals(hd.id, start.startId)
        assertEquals(setOf(fhd.id), start.broken)

        runBlocking { container.settings.markBrokenVersions(sourceId, listOf(brokenVersionKey(hd), brokenVersionKey(sd)), broken = true) }
        assertEquals(fhd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)

        // De nouveau en marche : plus écartée.
        runBlocking { container.settings.markBrokenVersions(sourceId, listOf(brokenVersionKey(hd), brokenVersionKey(sd)), broken = false) }
        assertEquals(hd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
        runBlocking { container.settings.markBrokenVersions(sourceId, listOf(brokenVersionKey(fhd)), broken = false) }
        assertEquals(fhd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
    }

    /**
     * Image d'attente du fournisseur (« Cette chaîne est momentanément indisponible » d'Atlas en FHD, 9/12/2026) : le
     * flux joue sans erreur, mais l'image ne bouge pas depuis l'ouverture. La chaîne passe en HD ; quand l'image de la HD
     * bouge, la FHD est notée en panne (la chaîne commencera par la HD).
     */
    @Test
    fun aWaitingScreenInsteadOfTheChannelStepsDownToTheNextQuality() {
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Atlas", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
        val (fhd, hd) = versions(sourceId, listOf(silentUrl(201), silentUrl(202)))
        val (viewModel, store) = open(fhd.id)
        viewModel.onStart()
        idle()
        assertEquals("FHD", viewModel.state.value.quality)
        val width = tv.nextv.app.player.AdVolumeControl.FRAME_WIDTH
        val height = tv.nextv.app.player.AdVolumeControl.FRAME_HEIGHT
        // Fond bleu, cadre et texte clairs : toujours la même image.
        val slate = ByteArray(width * height) { i -> if (i % width in 120..200 && i / width in 90..180) 200.toByte() else 70.toByte() }
        assertTrue(viewModel.framesWanted)
        var seconds = 0
        while (viewModel.state.value.quality != "HD" && seconds < 30) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            viewModel.onVideoFrame(slate)
            idle()
            seconds++
        }
        assertEquals("HD", viewModel.state.value.quality)
        assertTrue("$seconds s", seconds >= 12)
        // L'image de la HD bouge : la FHD est notée en panne.
        val moving = slate.copyOf().also { frame -> for (y in 20 until 60) for (x in 300 until 360) frame[y * width + x] = 160.toByte() }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        viewModel.onVideoFrame(slate)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        viewModel.onVideoFrame(moving)
        val deadline = System.nanoTime() + 5_000_000_000L
        do idle() while (runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId != hd.id && System.nanoTime() < deadline)
        assertEquals(hd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
        store.clear()
        idle()
    }

    private val frameWidth = tv.nextv.app.player.AdVolumeControl.FRAME_WIDTH
    private val frameHeight = tv.nextv.app.player.AdVolumeControl.FRAME_HEIGHT

    /**
     * Écran d'attente d'un fournisseur (photo du 24/12/2026, Atlas) : lignes de texte clair en place, sur un fond qui ondule d'une
     * seconde à l'autre. [shift] : texte ailleurs dans l'image, donc un autre écran.
     */
    private fun waitingScreen(second: Int, shift: Int = 0) = ByteArray(frameWidth * frameHeight) { i ->
        val x = i % frameWidth
        val y = i / frameWidth
        val line = (y - 90 - shift) / 14
        val inText = x in 120..370 && y >= 90 + shift && line < 6 && (y - 90 - shift) % 14 < 7
        if (inText && (x * (line + 3) / 5) % 5 < 2) 215.toByte() else (70 + 25 * kotlin.math.sin(x / 60.0 + second * 1.1)).toInt().toByte()
    }

    /** Plan de télévision, différent à chaque seconde. */
    private fun television(second: Int) = ByteArray(frameWidth * frameHeight) { i ->
        (60 + ((i % frameWidth + second * 11) / 6 * 31 + i / frameWidth / 6 * 17) % 120).toByte()
    }

    private var second = 0

    /**
     * [seconds] secondes de lecture, une image par seconde ([image] : la chaîne à l'écran et la seconde), jusqu'à ce que [until] soit
     * vrai. Les flux des essais ne démarrent jamais : ils sont tenus pour lus, sinon une chaîne d'un match est quittée au bout de 10 s
     * et un direct figé est rouvert au bout de 20 s.
     */
    private fun watch(viewModel: PlayerViewModel, seconds: Int, until: () -> Boolean = { false }, image: (String?, Int) -> ByteArray): Int {
        val retries = PlayerViewModel::class.java.getDeclaredField("liveRetries").apply { isAccessible = true }.get(viewModel) as LiveRetries
        val stall = PlayerViewModel::class.java.getDeclaredField("liveStall").apply { isAccessible = true }.get(viewModel) as LiveStallWatch
        for (passed in 0 until seconds) {
            if (until()) return passed
            retries.playing()
            stall.reset()
            second++
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            if (viewModel.framesWanted) viewModel.onVideoFrame(image(viewModel.state.value.channelName, second))
            idle()
        }
        return seconds
    }

    private fun openMatch(match: MenuMatch, channelId: Long): Pair<PlayerViewModel, ViewModelStore> {
        container.pendingMatch.value = match
        val (viewModel, store) = open(channelId)
        viewModel.onStart()
        awaitOtherChannel(viewModel, null)
        return viewModel to store
    }

    /**
     * Combat du 24/12/2026, playlist Atlas : la chaîne montre « Cette chaîne est momentanément indisponible » (« quand c'est sur cette
     * page, ça change pas de chaîne »). La suivante s'ouvre toute seule, et ainsi de suite jusqu'à celle qui montre le combat.
     */
    @Test
    fun aWaitingScreenOnAChannelOfTheMatchOpensTheNextOne() {
        val (match, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val (viewModel, store) = openMatch(match, ids.getValue("live:dazn ppv 1"))
        assertEquals("DAZN PPV 1", viewModel.state.value.channelName)
        fun name() = viewModel.state.value.channelName
        val images = { channel: String?, second: Int -> if (channel == "ESPN Deportes") television(second) else waitingScreen(second) }
        val first = watch(viewModel, 20, { name() != "DAZN PPV 1" }, images)
        assertEquals("DAZN LALIGA 2", name())
        assertTrue("$first s", first in 8..11)
        assertTrue(viewModel.state.value.qualityNotice.orEmpty(), viewModel.state.value.qualityNotice.orEmpty().startsWith("DAZN PPV 1 est indisponible"))
        // Le même écran sur la chaîne suivante : reconnu aussitôt.
        val next = watch(viewModel, 20, { name() != "DAZN LALIGA 2" }, images)
        assertEquals("ESPN Deportes", name())
        assertTrue("$next s", next <= 4)
        // Celle-là montre le combat : on y reste.
        watch(viewModel, 15, image = images)
        assertEquals("ESPN Deportes", name())
        assertEquals(tv.nextv.core.stream.StillPicture.Status.MOVING, viewModel.state.value.picture)
        store.clear()
        idle()
    }

    /** Aucune chaîne du match ne diffuse : retour à celle qui avait été choisie, et on y reste jusqu'au zapping suivant. */
    @Test
    fun everyChannelOfTheMatchOnAWaitingScreenGoesBackToTheChosenOne() {
        val (match, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val (viewModel, store) = openMatch(match, ids.getValue("live:dazn laliga 2"))
        fun name() = viewModel.state.value.channelName
        val seen = LinkedHashSet<String?>()
        watch(viewModel, 40, { seen += name(); seen.size == 3 && name() == "DAZN LALIGA 2" }) { _, second -> waitingScreen(second) }
        assertEquals(listOf("DAZN LALIGA 2", "ESPN Deportes", "DAZN PPV 1"), seen.toList())
        assertEquals("DAZN LALIGA 2", name())
        assertTrue(viewModel.state.value.qualityNotice.orEmpty(), viewModel.state.value.qualityNotice.orEmpty().startsWith("Aucune de ces chaînes"))
        watch(viewModel, 15) { _, second -> waitingScreen(second) }
        assertEquals("DAZN LALIGA 2", name())
        assertEquals(tv.nextv.core.stream.StillPicture.Status.WAITING_SCREEN, viewModel.state.value.picture)
        // Nouvelle recherche en zappant.
        viewModel.zap(1)
        awaitOtherChannel(viewModel, "DAZN LALIGA 2")
        assertEquals("ESPN Deportes", name())
        watch(viewModel, 10, { name() != "ESPN Deportes" }) { _, second -> waitingScreen(second) }
        assertEquals("DAZN PPV 1", name())
        store.clear()
        idle()
    }

    /** Zapping vers le bas sur une chaîne indisponible : la recherche continue dans ce sens, sans revenir à la chaîne quittée. */
    @Test
    fun theSearchGoesOnInTheDirectionOfTheZapping() {
        val (match, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val (viewModel, store) = openMatch(match, ids.getValue("live:dazn ppv 1"))
        fun name() = viewModel.state.value.channelName
        val images = { channel: String?, second: Int -> if (channel == "ESPN Deportes") waitingScreen(second) else television(second) }
        watch(viewModel, 5, image = images)
        assertEquals("DAZN PPV 1", name())
        viewModel.zap(-1)
        awaitOtherChannel(viewModel, "DAZN PPV 1")
        assertEquals("ESPN Deportes", name())
        watch(viewModel, 20, { name() != "ESPN Deportes" }, images)
        assertEquals("DAZN LALIGA 2", name())
        // Il revient sur la chaîne quittée (« le combat commence bientôt ») : c'est voulu, on y reste.
        viewModel.zap(1)
        awaitOtherChannel(viewModel, "DAZN LALIGA 2")
        assertEquals("ESPN Deportes", name())
        watch(viewModel, 15, image = images)
        assertEquals("ESPN Deportes", name())
        store.clear()
        idle()
    }

    /** L'écran d'une chaîne n'est pas celui des autres (« le combat commence bientôt ») : c'est là qu'on attend. */
    @Test
    fun theChannelWithItsOwnWaitingScreenIsTheLikeliest() {
        val (match, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val (viewModel, store) = openMatch(match, ids.getValue("live:dazn ppv 1"))
        val seen = LinkedHashSet<String?>()
        fun name() = viewModel.state.value.channelName
        val images = { channel: String?, second: Int -> waitingScreen(second, shift = if (channel == "DAZN LALIGA 2") -70 else 0) }
        watch(viewModel, 45, { seen += name(); seen.size == 3 && name() != "ESPN Deportes" }, images)
        assertEquals("DAZN LALIGA 2", name())
        watch(viewModel, 15, image = images)
        assertEquals("DAZN LALIGA 2", name())
        store.clear()
        idle()
    }

    /**
     * Playlist Atlas, 24/12/2026 : seules les chaînes qui annoncent le combat sont essayées toutes seules, pas les autres DAZN (un
     * autre match peut y jouer). Rien avant l'heure : on attend sur celle du combat, même si les préliminaires ont leur propre
     * écran. Elle est rouverte de temps en temps, le fournisseur envoyant son écran pour toute la connexion.
     */
    @Test
    fun theSearchEndsOnTheChannelThatAnnouncesTheFightAndReopensIt() {
        val (all, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val (fight, prelims) = ids.values.toList()
        val (viewModel, store) = openMatch(all.copy(searchedIds = listOf(fight, prelims), announcedId = fight), fight)
        fun name() = viewModel.state.value.channelName
        fun picture() = viewModel.state.value.picture
        val before = { channel: String?, second: Int -> waitingScreen(second, shift = if (channel == "DAZN LALIGA 2") -70 else 0) }
        val seen = LinkedHashSet<String?>()
        watch(viewModel, 40, { seen += name(); seen.size > 1 && name() == "DAZN PPV 1" }, before)
        assertEquals(listOf("DAZN PPV 1", "DAZN LALIGA 2"), seen.toList())
        assertEquals("DAZN PPV 1", name())
        watch(viewModel, 6, image = before)
        assertEquals(StillPicture.Status.WAITING_SCREEN, picture())
        val waited = watch(viewModel, 90, { picture() == StillPicture.Status.WATCHING }, before)
        assertTrue("rouverte après $waited s", waited in 45..60)
        assertEquals("DAZN PPV 1", name())
        // Le combat a commencé : plus rien n'est rouvert.
        watch(viewModel, 4) { _, second -> television(second) }
        assertEquals(StillPicture.Status.MOVING, picture())
        assertEquals(80, watch(viewModel, 80, { picture() != StillPicture.Status.MOVING }) { _, second -> television(second) })
        assertEquals("DAZN PPV 1", name())
        store.clear()
        idle()
    }

    /** Il va voir ailleurs (▲ ▼) : la recherche continue à partir de là, sans le ramener tout de suite à la chaîne du combat. */
    @Test
    fun zappingOutOfTheAnnouncedChannelsSearchesFromThere() {
        val (all, ids) = matchPlaylist(firstUrl = silentUrl(0))
        val fight = ids.values.first()
        val (viewModel, store) = openMatch(all.copy(searchedIds = listOf(fight), announcedId = fight), fight)
        fun name() = viewModel.state.value.channelName
        val images = { channel: String?, second: Int -> if (channel == "ESPN Deportes") television(second) else waitingScreen(second) }
        // Seule chaîne à annoncer le combat : on y reste, malgré son écran d'attente.
        watch(viewModel, 20, image = images)
        assertEquals("DAZN PPV 1", name())
        viewModel.zap(1)
        awaitOtherChannel(viewModel, "DAZN PPV 1")
        assertEquals("DAZN LALIGA 2", name())
        watch(viewModel, 20, { name() != "DAZN LALIGA 2" }, images)
        assertEquals("ESPN Deportes", name())
        store.clear()
        idle()
    }

    /** Hors de la page MMA : une chaîne d'évènement est rouverte aussi, jamais une chaîne à l'image fixe (radio). */
    @Test
    fun onlyAnEventChannelIsReopenedOutsideAMatch() {
        val names = listOf("DAZN FR 10|  Cedric Doumbè vs. Jake Paul | Paul vs. Doumbe (2026-12-24 20:00:00)", "NOSTALGIE")
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Atlas", location = SourceLocation.Remote("http://127.0.0.1:9/event.m3u"))) }
        val channels = names.mapIndexed { n, name ->
            Channel(position = n, name = name, stream = StreamDescriptor(silentUrl(320 + n)), kind = ContentKind.LIVE, title = name, variantKey = "event test $n")
        }
        runBlocking { container.playlistStore.replaceChannels(sourceId, channels) }
        for ((n, reopened) in listOf(0 to true, 1 to false)) {
            val id = runBlocking { container.channelDao.variants(sourceId, "event test $n") }.single().id
            val (viewModel, store) = open(id)
            viewModel.onStart()
            idle()
            // Chacune son écran : le même sur ces deux chaînes serait celui du fournisseur, rouvert partout.
            watch(viewModel, 15) { _, second -> waitingScreen(second, shift = -70 * n) }
            assertEquals(names[n], StillPicture.Status.WAITING_SCREEN, viewModel.state.value.picture)
            val waited = watch(viewModel, 80, { viewModel.state.value.picture == StillPicture.Status.WATCHING }) { _, second ->
                waitingScreen(second, shift = -70 * n)
            }
            assertEquals("${names[n]} : $waited s", reopened, waited < 80)
            store.clear()
            idle()
        }
    }

    /** Dernière chaîne du match en panne, les autres sur un écran d'attente : retour à celle choisie, sans message d'erreur. */
    @Test
    fun aDeadChannelAtTheEndOfTheSearchDoesNotEndOnItsError() {
        val (match, ids) = matchPlaylist(firstUrl = "http://127.0.0.1:${garbageServer.localPort}/live/dead.ts")
        val (viewModel, store) = openMatch(match, ids.getValue("live:dazn laliga 2"))
        fun name() = viewModel.state.value.channelName
        val seen = LinkedHashSet<String?>()
        watch(viewModel, 40, { seen += name(); seen.size > 1 && name() == "DAZN LALIGA 2" }) { _, second -> waitingScreen(second) }
        assertEquals("DAZN LALIGA 2", name())
        assertTrue(seen.toString(), "ESPN Deportes" in seen)
        assertNull(viewModel.state.value.error)
        watch(viewModel, 10) { _, second -> waitingScreen(second) }
        assertEquals("DAZN LALIGA 2", name())
        store.clear()
        idle()
    }

    /** Chaînes en deux versions, toutes sur le même écran : les deux versions de la première sont essayées, puis une par chaîne. */
    @Test
    fun theSameScreenOnTwoVersionsSkipsTheOtherVersionsOfTheNextChannels() {
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Atlas", location = SourceLocation.Remote("http://127.0.0.1:9/dazn.m3u"))) }
        val channels = (1..3).flatMap { n -> listOf("FHD", "HD").map { n to it } }.mapIndexed { index, (n, quality) ->
            val parsed = tv.nextv.core.catalog.QualityParser.parse("FR| DAZN $n $quality")
            Channel(
                position = index, name = "FR| DAZN $n $quality", stream = StreamDescriptor(silentUrl(300 + index)), kind = ContentKind.LIVE,
                title = parsed.baseName, variantKey = tv.nextv.core.catalog.LiveVariants.key(parsed.variantKey), quality = parsed.quality,
            )
        }
        runBlocking { container.playlistStore.replaceChannels(sourceId, tv.nextv.core.catalog.LiveVariants.unify(channels)) }
        val ids = (0..2).map { n -> runBlocking { container.channelDao.variants(sourceId, channels[n * 2].variantKey) }.first { it.quality == "FHD" }.id }
        val (viewModel, store) = openMatch(MenuMatch(Category.Match("ufc-1", "Jake Paul – Cédric Doumbè"), ids), ids[0])
        val seen = ArrayList<Pair<String?, String?>>()
        watch(viewModel, 40, {
            val now = viewModel.state.value.channelName to viewModel.state.value.quality
            if (seen.lastOrNull() != now) seen += now
            seen.size == 5
        }) { _, second -> waitingScreen(second) }
        assertEquals(
            listOf("FR| DAZN 1" to "FHD", "FR| DAZN 1" to "HD", "FR| DAZN 2" to "FHD", "FR| DAZN 3" to "FHD", "FR| DAZN 1" to "FHD"), seen,
        )
        store.clear()
        idle()
    }

    /** Hors d'un match : les autres versions sont essayées, puis la chaîne reste dans sa qualité, prête à reprendre. */
    @Test
    fun everyVersionOnAWaitingScreenGoesBackToTheFirstOne() {
        val sourceId = runBlocking { container.sourceRepository.add(SourceInput(name = "Atlas", location = SourceLocation.Remote("http://127.0.0.1:9/list.m3u"))) }
        val (fhd, hd) = versions(sourceId, listOf(silentUrl(211), silentUrl(212)))
        val (viewModel, store) = open(fhd.id)
        viewModel.onStart()
        idle()
        fun quality() = viewModel.state.value.quality
        assertEquals("FHD", quality())
        watch(viewModel, 20, { quality() == "HD" }) { _, second -> waitingScreen(second) }
        assertEquals("HD", quality())
        assertTrue(viewModel.state.value.qualityNotice.orEmpty(), viewModel.state.value.qualityNotice.orEmpty().startsWith("Version indisponible"))
        val back = watch(viewModel, 20, { quality() == "FHD" }) { _, second -> waitingScreen(second) }
        assertEquals("FHD", quality())
        assertTrue("$back s", back <= 4)
        watch(viewModel, 15) { _, second -> waitingScreen(second) }
        assertEquals("FHD", quality())
        // Rien n'est noté en panne : c'est la chaîne qui est arrêtée, pas une version.
        assertEquals(fhd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
        // Une seule des deux est en panne : elle ne l'est que pour la soirée.
        watch(viewModel, 3) { _, second -> television(second) }
        runBlocking { container.settings.markBrokenVersions(sourceId, listOf(brokenVersionKey(fhd)), broken = true, forMillis = 12 * 60 * 60_000L) }
        assertEquals(hd.id, runBlocking { channelStart(container, fhd, fhd, isLive = true) }.startId)
        assertTrue(runBlocking { container.settings.brokenVersions(sourceId, System.currentTimeMillis() + 11 * 60 * 60_000L) }.isNotEmpty())
        assertTrue(runBlocking { container.settings.brokenVersions(sourceId, System.currentTimeMillis() + 13 * 60 * 60_000L) }.isEmpty())
        store.clear()
        idle()
    }

    /**
     * Version FHD morte (404) sur une playlist qui a un serveur de secours : la qualité baisse d'abord (HD), sans passer
     * par le serveur de secours (demande du 5/12/2026 ; avant, le serveur de secours était essayé en premier).
     */
    @Test
    fun aDeadVersionStepsDownBeforeTheBackupServer() {
        val server = mockwebserver3.MockWebServer()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = mockwebserver3.MockResponse.Builder().code(404).build()
        }
        server.start()
        // Serveur de secours : il ne doit pas être appelé (la version HD existe).
        val backup = mockwebserver3.MockWebServer()
        backup.dispatcher = server.dispatcher
        backup.start()
        try {
            val root = server.url("/").toString().trimEnd('/')
            val sourceId = runBlocking {
                container.sourceRepository.add(
                    SourceInput(
                        name = "Iron", location = SourceLocation.Remote("$root/get.php?username=u&password=p&type=m3u_plus"),
                        mirrors = listOf(backup.url("/").toString().trimEnd('/')),
                    ),
                )
            }
            val (fhd, _) = versions(sourceId, listOf("$root/live/u/p/101.ts", silentUrl(102)))
            val (viewModel, store) = open(fhd.id)
            viewModel.onStart()
            // ExoPlayer réessaie un 404 quelques fois avant de le signaler : le temps avance pas à pas.
            val deadline = System.nanoTime() + 60_000_000_000L
            do {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
                Thread.sleep(20)
            } while (viewModel.state.value.quality != "HD" && viewModel.state.value.error == null && System.nanoTime() < deadline)
            assertEquals("HD", viewModel.state.value.quality)
            assertFalse(viewModel.state.value.qualityNotice.orEmpty(), viewModel.state.value.qualityNotice.orEmpty().contains("secours"))
            assertEquals(0, backup.requestCount)
            store.clear()
            idle()
        } finally {
            server.close()
            backup.close()
        }
    }

    /**
     * Serveur donné par le DNS de l'appareil à une fausse adresse (DNS du fournisseur d'accès qui le détourne vers une
     * page de blocage : rien ne se lit) : un autre DNS le donne ailleurs, et la chaîne est rouverte tout de suite avec
     * lui, retenu pour ce serveur (« j'ai changé le DNS, ça a fonctionné direct », 7/12/2026).
     */
    @Test
    fun aServerSentToAWrongAddressIsReopenedWithAnotherDns() {
        val server = mockwebserver3.MockWebServer()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = mockwebserver3.MockResponse.Builder().code(404).build()
        }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        // Page de blocage : même porte, autre adresse de la machine, et autre chose qu'une vidéo.
        val blockPage = java.net.ServerSocket(server.port, 50, java.net.InetAddress.getByName("127.0.0.2"))
        Thread {
            while (!blockPage.isClosed) {
                val client = runCatching { blockPage.accept() }.getOrNull() ?: continue
                client.use {
                    runCatching {
                        it.getInputStream().bufferedReader().readLine()
                        val body = "<html><body>Ce site est bloqué</body></html>".repeat(100).toByteArray()
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                        it.getOutputStream().flush()
                    }
                }
            }
        }.apply { isDaemon = true }.start()
        try {
            val wrong = java.net.InetAddress.getByAddress("tv.localhost", byteArrayOf(127, 0, 0, 2))
            val right = java.net.InetAddress.getByAddress("tv.localhost", byteArrayOf(127, 0, 0, 1))
            container.httpClients.useResolvers { dns -> okhttp3.Dns { if (dns == tv.nextv.core.net.DnsProvider.SYSTEM) listOf(wrong) else listOf(right) } }
            val (live, _) = playlist(liveUrl = "http://tv.localhost:${server.port}/live/1.ts")
            val (viewModel, store) = open(live)
            viewModel.onStart()
            var notice: String? = null
            val deadline = System.nanoTime() + 30_000_000_000L
            do {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
                Thread.sleep(20)
                viewModel.state.value.qualityNotice?.takeIf { "DNS" in it }?.let { notice = it }
            } while (server.requestCount == 0 && System.nanoTime() < deadline)
            assertTrue("le bon serveur n'a pas été appelé", server.requestCount > 0)
            assertEquals("Serveur injoignable : nouvel essai avec le DNS Cloudflare", notice)
            assertEquals(tv.nextv.core.net.DnsProvider.CLOUDFLARE, container.httpClients.dnsPins.of("tv.localhost"))
            store.clear()
            idle()
        } finally {
            server.close()
            blockPage.close()
        }
    }

    /** Chaîne d'un match illisible avant d'avoir rien montré : la suivante du match s'ouvre tout de suite. */
    @Test
    fun aMatchChannelThatFailsOpensTheNextChannelOfTheMatch() {
        val (match, ids) = matchPlaylist(firstUrl = "http://127.0.0.1:${garbageServer.localPort}/live/dead.ts")
        container.pendingMatch.value = match
        val viewModel = PlayerViewModel(container, SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to ids.getValue("live:dazn ppv 1"))), application)
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        awaitOtherChannel(viewModel, null)
        // Le lecteur n'avance qu'avec l'horloge : par pas de 200 ms, moins de 10 s en tout (avant le délai sans image).
        var waited = 0L
        while (viewModel.state.value.channelName == "DAZN PPV 1" && waited < 6_000) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            Thread.sleep(30)
            waited += 200
        }
        idle()
        assertEquals("DAZN LALIGA 2", viewModel.state.value.channelName)
        assertTrue(viewModel.state.value.qualityNotice.orEmpty(), viewModel.state.value.qualityNotice.orEmpty().contains("DAZN PPV 1"))
        assertNull(viewModel.state.value.error)
        store.clear()
    }

    /** Chaîne d'un match qui ne montre rien, sans erreur : au bout de 10 s, la suivante du match. */
    @Test
    fun aMatchChannelThatShowsNothingOpensTheNextChannelAfterAWhile() {
        val (match, ids) = matchPlaylist(firstUrl = silentUrl(0))
        container.pendingMatch.value = match
        val viewModel = PlayerViewModel(container, SavedStateHandle(mapOf(PlayerViewModel.ARG_CHANNEL_ID to ids.getValue("live:dazn ppv 1"))), application)
        val store = ViewModelStore().apply { put("player", viewModel) }
        viewModel.onStart()
        awaitOtherChannel(viewModel, null)
        assertEquals("DAZN PPV 1", viewModel.state.value.channelName)
        // Pas encore : un démarrage lent n'est pas un échec.
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(7))
        idle()
        assertEquals("DAZN PPV 1", viewModel.state.value.channelName)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        awaitOtherChannel(viewModel, "DAZN PPV 1")
        assertEquals("DAZN LALIGA 2", viewModel.state.value.channelName)
        store.clear()
    }

    /** Chaîne ouverte d'ailleurs (« Toutes les chaînes », recherche, chaînes récentes) : haut/bas parcourt toute la playlist. */
    @Test
    fun aChannelOpenedFromAllChannelsZapsThroughThePlaylist() {
        val sourceId = runBlocking {
            val id = container.sourceRepository.add(SourceInput(name = "Toutes", location = SourceLocation.Remote("http://127.0.0.1:9/all.m3u")))
            container.playlistStore.replaceChannels(
                id,
                listOf("TF1" to "TNT", "France 2" to "TNT", "Canal+" to "CANAL+").mapIndexed { index, (name, group) ->
                    Channel(position = index, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$index.ts"), groupTitle = group, title = name)
                },
            )
            id
        }
        val france2 = runBlocking { checkNotNull(container.channelDao.primaryIdByKey(sourceId, "live:france 2")) }
        val (viewModel, store) = open(france2)
        viewModel.onStart()
        idle()
        assertEquals("France 2", viewModel.state.value.channelName)
        viewModel.zap(1)
        awaitOtherChannel(viewModel, "France 2")
        assertEquals("Canal+", viewModel.state.value.channelName)
        viewModel.zap(1)
        awaitOtherChannel(viewModel, "Canal+")
        assertEquals("TF1", viewModel.state.value.channelName)
        store.clear()
    }

    /** Radio à la place des pubs : l'écran s'ouvre, « ce n'est pas une pub » et la fermeture ne plantent pas. */
    @Test
    fun radioInsteadOfAdsOpensAndClosesCleanly() {
        runBlocking {
            container.settings.setLowerAdVolume(true)
            container.settings.setAdSound(tv.nextv.app.data.settings.AdSound.RADIO)
        }
        val (live, _) = playlist()
        val (viewModel, store) = open(live)
        viewModel.onStart()
        idle()
        assertEquals("TF1", viewModel.state.value.channelName)
        viewModel.dismissAdBreak()
        idle()
        assertTrue(!viewModel.state.value.adMuted)
        assertNull(viewModel.state.value.adMusic)
        store.clear()
    }

    @Test
    fun theRemoteKeysOfAMovieNeverCrash() {
        val (_, movie) = playlist()
        val (viewModel, store) = open(movie)
        viewModel.onStart()
        idle()
        viewModel.togglePause()
        viewModel.seekBy(10_000)
        viewModel.seekTo(60_000)
        viewModel.fastSeek(1)
        viewModel.stopFastSeek()
        viewModel.jump(1)
        viewModel.togglePause()
        viewModel.retry()
        idle()
        viewModel.onStop()
        idle()
        store.clear()
    }

    @Test
    fun aMovieResumesEvenWhenItsRowNumberChanged() {
        val (_, movie) = playlist()
        runBlocking {
            val entity = checkNotNull(container.channelDao.get(movie))
            // Reprise enregistrée avant une actualisation de la playlist : elle vise un numéro de ligne qui n'existe plus.
            container.progress.save(
                tv.nextv.app.data.progress.ProgressEntity(entity.sourceId, entity.itemKey, entity.kind, 424_242L, "Le Film", null, null, 600_000, 3_600_000, 1),
            )
        }
        val (viewModel, store) = open(movie)
        viewModel.onStart()
        idle()
        // La question « reprendre / recommencer » est posée pour ce film…
        assertNotNull(viewModel.state.value.resumePrompt)
        viewModel.answerResume(true)
        idle()
        // … et « Reprendre » lit ce film, au lieu d'ouvrir un titre introuvable.
        assertNull(viewModel.state.value.resumePrompt)
        assertEquals("Le Film", viewModel.state.value.channelName)
        assertTrue(viewModel.state.value.error != application.getString(tv.nextv.app.R.string.player_channel_missing))
        store.clear()
    }

    @Test
    fun aSeriesResumesItsEpisodeEvenWhenItsRowNumberChanged() {
        val (first, second) = runBlocking {
            val sourceId = container.sourceRepository.add(SourceInput(name = "Séries", location = SourceLocation.Remote("http://127.0.0.1:9/series.m3u")))
            container.playlistStore.replaceChannels(
                sourceId,
                listOf(1, 2).map { number ->
                    Channel(
                        position = number,
                        name = "Lupin S01 E0$number",
                        stream = StreamDescriptor("http://127.0.0.1:9/series/$number.mkv"),
                        kind = ContentKind.SERIES,
                        title = "Lupin",
                        episode = tv.nextv.core.model.EpisodeInfo("Lupin", 1, number),
                    )
                },
            )
            val one = checkNotNull(container.channelDao.episodeIdByKey(sourceId, "series:lupin", 1, 1))
            val two = checkNotNull(container.channelDao.episodeIdByKey(sourceId, "series:lupin", 1, 2))
            // Épisode 2 en cours, noté sous un numéro de ligne qui n'existe plus (playlist actualisée depuis).
            container.progress.save(
                tv.nextv.app.data.progress.ProgressEntity(sourceId, "series:lupin", ContentKind.SERIES.name, 424_242L, "Lupin", "S01E02", null, 600_000, 3_000_000, 1),
            )
            one to two
        }
        // La série est ouverte par son premier épisode : l'épisode en cours est retrouvé par sa saison et son numéro.
        val (viewModel, store) = open(first)
        viewModel.onStart()
        idle()
        val prompt = checkNotNull(viewModel.state.value.resumePrompt)
        assertEquals("S01E02", prompt.resumeLabel)
        viewModel.answerResume(true)
        idle()
        assertEquals(second, runBlocking { container.progress.get(checkNotNull(container.channelDao.get(second)).sourceId, "series:lupin") }?.channelId)
        assertTrue(viewModel.state.value.error != application.getString(tv.nextv.app.R.string.player_channel_missing))
        assertTrue(viewModel.state.value.vod?.subtitle.orEmpty().startsWith("S01E02"))
        store.clear()
    }

    /**
     * Série dont le fournisseur a deux copies de chaque épisode (« Épisode 1, Épisode 1, Épisode 2… », vu sur la box) :
     * l'épisode suivant est le vrai suivant (épisode 2), pas l'autre copie de celui qu'on vient de voir, dans la copie
     * que la fiche propose (version française).
     */
    @Test
    fun theNextEpisodeIsNotAnotherCopyOfTheSameOne() {
        val ids = runBlocking {
            val sourceId = container.sourceRepository.add(SourceInput(name = "Séries", location = SourceLocation.Remote("http://127.0.0.1:9/series.m3u")))
            container.playlistStore.replaceChannels(
                sourceId,
                listOf(1, 2).flatMap { number -> listOf("", " (VOSTFR)").map { number to it } }.mapIndexed { position, (number, version) ->
                    Channel(
                        position = position,
                        name = "Lupin$version S01 E0$number",
                        stream = StreamDescriptor("http://127.0.0.1:9/series/$position.mkv"),
                        kind = ContentKind.SERIES,
                        title = "Lupin",
                        episode = tv.nextv.core.model.EpisodeInfo("Lupin", 1, number),
                    )
                },
            )
            container.channelDao.episodes(sourceId, "series:lupin").map { it.id to it.name }
        }
        fun id(episode: String, vostfr: Boolean) = ids.first { (_, name) -> ("VOSTFR" in name) == vostfr && episode in name }.first
        // Lecture de l'épisode 1 (version française) : le suivant est l'épisode 2, pas la copie VOSTFR de l'épisode 1.
        val (viewModel, store) = open(id("E01", vostfr = false))
        viewModel.onStart()
        idle()
        assertEquals(id("E02", vostfr = false), viewModel.state.value.vod?.next?.id)
        store.clear()
        // Copie VOSTFR : l'épisode 2, dans la version de la fiche.
        val rows = runBlocking { container.channelDao.episodes(checkNotNull(container.channelDao.get(id("E01", vostfr = true))).sourceId, "series:lupin") }
        assertEquals(id("E02", vostfr = false), nextEpisode(rows, id("E01", vostfr = true))?.id)
        // Dernier épisode : aucun suivant.
        assertNull(nextEpisode(rows, id("E02", vostfr = false)))
        assertNull(nextEpisode(rows, id("E02", vostfr = true)))
    }

    @Test
    fun aMissingChannelShowsAMessage() {
        val (viewModel, store) = open(987_654L)
        viewModel.onStart()
        idle()
        assertNotNull(viewModel.state.value.error)
        store.clear()
    }
}
