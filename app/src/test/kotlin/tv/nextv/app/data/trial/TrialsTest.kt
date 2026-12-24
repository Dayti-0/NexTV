package tv.nextv.app.data.trial

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.data.backup.BackupManager
import tv.nextv.app.data.db.NexTvDatabase
import tv.nextv.app.data.db.RoomPlaylistStore
import tv.nextv.app.data.progress.ProgressDatabase
import tv.nextv.app.data.progress.ProgressRepository
import tv.nextv.app.data.progress.WatchedDatabase
import tv.nextv.app.data.progress.WatchedRepository
import tv.nextv.app.data.security.KeystoreSecretCipher
import tv.nextv.app.data.settings.SettingsRepository
import tv.nextv.app.data.sync.RemoteSetupApplier
import tv.nextv.app.data.sync.RoomSyncLocal
import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.epg.EpgLoader
import tv.nextv.core.io.CompositeContentOpener
import tv.nextv.core.log.Redactor
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.EpgSettings
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.repository.CredentialStore
import tv.nextv.core.repository.CredentialsChange
import tv.nextv.core.repository.SourceInput
import tv.nextv.core.repository.SourceRepository
import tv.nextv.core.source.PlaylistLoaderRegistry
import tv.nextv.core.sync.ClockReading
import tv.nextv.core.sync.RemoteConfig
import tv.nextv.core.sync.RemotePlaylist
import tv.nextv.core.sync.SyncBinClosedException
import tv.nextv.core.sync.SyncRelay
import tv.nextv.core.sync.TrialCodeState
import tv.nextv.core.sync.TrialCodes
import tv.nextv.core.sync.TrialEndReason
import tv.nextv.core.sync.TrialsState
import java.io.File

/**
 * Codes d'essai avec les vraies bases de l'appli, deux télés et un filebin en mémoire : la télé qui prête crée un code,
 * celle de l'ami y gagne la playlist (adresse et identifiants jamais montrés, ni sauvegardés, ni partagés), qui est
 * retirée seule à la fin de l'essai (même en reculant l'heure de la télé) ou dès que la télé qui l'a prêtée l'arrête.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TrialsTest {

    private class MemoryRelay : SyncRelay {
        val bins = HashMap<String, HashMap<String, ByteArray>>()
        val closed = HashSet<String>()

        /** Plus de réseau : chaque demande échoue. */
        var offline = false

        /** Appelé une fois chaque fichier écrit (réponse lente). */
        var afterWrite: (suspend (String) -> Unit)? = null

        override suspend fun list(bin: String) = synchronized(this) {
            if (offline) throw java.io.IOException("hors ligne")
            bins[bin].orEmpty().mapValues { it.value.contentHashCode().toString() }
        }

        override suspend fun read(bin: String, name: String) = synchronized(this) { bins[bin]?.get(name) }

        override suspend fun write(bin: String, name: String, bytes: ByteArray) {
            synchronized(this) {
                if (offline) throw java.io.IOException("hors ligne")
                if (bin in closed) throw SyncBinClosedException()
                bins.getOrPut(bin) { HashMap() }[name] = bytes
            }
            afterWrite?.invoke(name)
        }

        override suspend fun deleteFile(bin: String, name: String) {
            synchronized(this) { bins[bin]?.remove(name) }
        }

        override suspend fun deleteBin(bin: String) = synchronized(this) {
            bins.remove(bin)
            closed += bin
            Unit
        }

        fun everything(): List<ByteArray> = synchronized(this) { bins.values.flatMap { it.values } }
    }

    private class MemoryCredentials : CredentialStore {
        val map = HashMap<Long, Credentials>()
        override suspend fun get(sourceId: Long) = map[sourceId]
        override suspend fun put(sourceId: Long, credentials: Credentials) {
            map[sourceId] = credentials
        }
        override suspend fun delete(sourceId: Long) {
            map.remove(sourceId)
        }
    }

    private class MemoryFile : TrialStateFile {
        var state = TrialsState()
        override fun load() = state
        override fun save(state: TrialsState) {
            this.state = state
        }
    }

    private inner class Tv {
        val db: NexTvDatabase = Room.inMemoryDatabaseBuilder(context, NexTvDatabase::class.java).allowMainThreadQueries().build()
        val progressDb: ProgressDatabase = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
        val watchedDb: WatchedDatabase = Room.inMemoryDatabaseBuilder(context, WatchedDatabase::class.java).allowMainThreadQueries().build()
        val store = RoomPlaylistStore(db)
        val sources = SourceRepository(
            store = store,
            credentialStore = MemoryCredentials(),
            loaders = PlaylistLoaderRegistry(emptyList()),
            epgLoader = EpgLoader(CompositeContentOpener(emptyList()), EpgImporter({ error("pas de guide") })),
            redactor = Redactor(),
        )
        var clock = ClockReading(wall = START, sinceBoot = 90_000, boot = 4)
        val file = MemoryFile()
        val preloaded = tv.nextv.core.io.PreloadedPlaylists(
            java.io.File(context.cacheDir, "listes-${System.nanoTime()}").also { it.deleteRecursively() },
        )
        val trials = Trials(
            TrialCodes(relay, clock = { clock.wall }), file, store, sources, settings, clock = { clock },
            preloaded = preloaded,
            packList = { _, credentials -> lentList?.takeIf { credentials == Credentials("moi", PASSWORD) } },
        )

        /** Temps qui passe, sans redémarrage ni changement d'heure. */
        fun later(millis: Long) {
            clock = clock.copy(wall = clock.wall + millis, sinceBoot = clock.sinceBoot + millis)
        }

        fun close() {
            db.close()
            progressDb.close()
            watchedDb.close()
        }
    }

    private val context = RuntimeEnvironment.getApplication()
    private val relay = MemoryRelay()
    private val settings = SettingsRepository(context, KeystoreSecretCipher())
    private val tvs = mutableListOf<Tv>()

    /** Playlist téléchargée par la télé qui prête pour la joindre au code (`null` : pas de liste jointe). */
    private var lentList: ByteArray? = null

    private fun tv() = Tv().also { tvs += it }

    @Before
    fun noActivePlaylist() = runBlocking { settings.setActivePlaylist(null) }

    @After
    fun tearDown() = tvs.forEach { it.close() }

    /** L'abonnement de la télé qui prête. */
    private suspend fun Tv.subscription(): Long = sources.add(
        SourceInput(
            name = "Mon abonnement",
            location = SourceLocation.Remote(LENT_URL),
            epg = EpgSettings(location = null, useHeaderUrls = false),
            credentials = CredentialsChange.Replace(Credentials("moi", PASSWORD)),
            mirrors = listOf(MIRROR),
        ),
    )

    @Test
    fun `a code lends the playlist without showing it and takes it back at the end`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), TrialCodes.DEFAULT_DURATION)
        assertEquals("Mon abonnement", code.playlistName)
        // Sur filebin : rien de lisible sans le code.
        relay.everything().forEach { bytes ->
            val text = String(bytes, Charsets.ISO_8859_1)
            assertFalse("serveur.exemple" in text)
            assertFalse(PASSWORD in text)
        }

        val installed = friend.trials.redeem(code.code) as RedeemOutcome.Installed
        assertEquals(TrialCodes.DEFAULT_DURATION, installed.durationMillis)
        val lent = friend.store.getSource(installed.sourceId)!!
        assertEquals(Trials.TRIAL_PLAYLIST_NAME, lent.name)
        assertEquals(SourceLocation.Remote(LENT_URL), lent.location)
        assertEquals(listOf(MIRROR), lent.mirrors)
        assertEquals(Credentials("moi", PASSWORD), friend.sources.credentialsFor(installed.sourceId))
        assertEquals(installed.sourceId, settings.activePlaylistId.first())
        assertTrue(friend.trials.isTrial(installed.sourceId))
        // La playlist (chiffrée) n'est plus sur filebin, et le code ne sert qu'une fois.
        assertTrue(relay.bins.values.none { TrialCodes.OFFER_FILE in it })
        assertEquals(RedeemOutcome.AlreadyUsed, friend.trials.redeem(code.code))
        assertEquals(RedeemOutcome.AlreadyUsed, tv().trials.redeem(code.code))

        // La télé qui prête voit l'essai en cours.
        assertTrue(owner.trials.refreshCodes())
        assertTrue(owner.trials.state.value.given.single().state is TrialCodeState.InUse)

        // 23 h plus tard, l'heure de la télé reculée de 10 h entre-temps : le temps compté est celui écoulé depuis le
        // démarrage de l'appareil.
        friend.clock = friend.clock.copy(wall = friend.clock.wall - 10 * HOUR, sinceBoot = friend.clock.sinceBoot + 23 * HOUR)
        assertEquals(emptyList<TrialEnd>(), friend.trials.check(remote = false))
        assertNotNull(friend.store.getSource(installed.sourceId))
        assertEquals(HOUR, friend.trials.state.value.received.single().remainingMillis)

        // Fin de l'essai : playlist et identifiants retirés, plus de playlist affichée, fin annoncée.
        friend.later(HOUR)
        assertEquals(listOf(TrialEnd(TrialEndReason.EXPIRED, wasActive = true)), friend.trials.check(remote = false))
        assertNull(friend.store.getSource(installed.sourceId))
        assertNull(friend.sources.credentialsFor(installed.sourceId))
        assertNull(settings.activePlaylistId.first())
        assertFalse(friend.trials.isTrial(installed.sourceId))
        assertEquals(TrialEndReason.EXPIRED, friend.trials.state.value.ended)
        friend.trials.dismissEnded()
        assertNull(friend.trials.state.value.ended)
        // L'état est enregistré (rechargé au prochain lancement).
        assertEquals(friend.trials.state.value, friend.file.state)

        // Côté télé qui prête, une fois l'heure passée : essai terminé.
        owner.later(25 * HOUR)
        owner.trials.refreshCodes()
        assertTrue(owner.trials.state.value.given.single().state is TrialCodeState.Finished)
    }

    /** Écran quitté pendant que le code est pris : il ne sert qu'une fois, la playlist est ajoutée quand même. */
    @Test
    fun `leaving the screen while the code is being taken still installs the playlist`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), TrialCodes.DEFAULT_DURATION)
        val taken = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        relay.afterWrite = { name ->
            if (name == TrialCodes.TAKEN_FILE) {
                taken.complete(Unit)
                answer.await()
            }
        }
        val screen = launch(Dispatchers.Default) { friend.trials.redeem(code.code) }
        taken.await()
        screen.cancel()
        answer.complete(Unit)
        screen.join()
        val trial = friend.trials.state.value.received.single()
        assertNotNull(friend.store.getSource(trial.sourceId))
        assertEquals(trial.sourceId, settings.activePlaylistId.first())
    }

    /** La playlist jointe au code est gardée sur l'appareil de l'ami pour le premier chargement, sans le serveur. */
    @Test
    fun `the playlist attached to the code is kept for the first load`() = runBlocking {
        lentList = tv.nextv.core.io.PreloadedPlaylists.compress("#EXTM3U\n#EXTINF:-1,TF1\nhttp://x.test/1\n".byteInputStream())
        val owner = tv()
        val friend = tv()
        var attached: Boolean? = null
        val code = owner.trials.createCode(owner.subscription(), TrialCodes.DEFAULT_DURATION) { attached = it }
        assertEquals(true, attached)
        assertTrue(relay.bins.values.any { TrialCodes.LIST_FILE in it })
        relay.everything().forEach { bytes -> assertFalse(PASSWORD in String(bytes, Charsets.ISO_8859_1)) }

        assertNull(friend.preloaded.find(LENT_URL))
        friend.trials.redeem(code.code) as RedeemOutcome.Installed
        val kept = friend.preloaded.find(LENT_URL)
        assertNotNull(kept)
        assertTrue(lentList!!.contentEquals(kept!!.readBytes()))
        assertTrue(relay.bins.values.none { TrialCodes.LIST_FILE in it })

        // Sans liste (téléchargement impossible) : le code est créé quand même.
        lentList = null
        assertNotNull(owner.trials.createCode(owner.subscription(), TrialCodes.DEFAULT_DURATION) { attached = it })
        assertEquals(false, attached)
    }

    @Test
    fun `a restart in the middle keeps counting with the clock of the tv`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), 12 * HOUR)
        val id = (friend.trials.redeem(code.code) as RedeemOutcome.Installed).sourceId
        friend.later(5 * HOUR)
        friend.trials.check(remote = false)
        // Télé redémarrée (autre démarrage, compteur repris à zéro) 8 h plus tard : ces 8 h comptent aussi.
        friend.clock = ClockReading(wall = friend.clock.wall + 8 * HOUR, sinceBoot = 30_000, boot = 5)
        assertEquals(listOf(TrialEnd(TrialEndReason.EXPIRED, wasActive = true)), friend.trials.check(remote = false, announce = false))
        assertNull(friend.store.getSource(id))
        // Vu par l'écran de démarrage (sans annonce) : il choisit lui-même où aller.
        assertFalse(friend.trials.activeRemoved.value)
    }

    @Test
    fun `the lending tv can stop the trial`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), 12 * HOUR)
        val id = (friend.trials.redeem(code.code) as RedeemOutcome.Installed).sourceId
        owner.trials.refreshCodes()
        owner.trials.stopCode(code.code)
        assertTrue(owner.trials.state.value.given.single().state is TrialCodeState.Stopped)

        // Arrêt vérifié au plus toutes les 5 min : rien juste après la saisie.
        assertEquals(emptyList<TrialEnd>(), friend.trials.check())
        assertNotNull(friend.store.getSource(id))
        assertFalse(friend.trials.activeRemoved.value)
        friend.later(Trials.STOP_CHECK_MILLIS)
        assertEquals(listOf(TrialEnd(TrialEndReason.STOPPED, wasActive = true)), friend.trials.check())
        // Playlist affichée retirée : l'appli repartira de l'écran de démarrage, même si aucun écran n'écoutait.
        assertTrue(friend.trials.activeRemoved.value)
        friend.trials.activeRemovedHandled()
        assertFalse(friend.trials.activeRemoved.value)
        assertNull(friend.store.getSource(id))
        assertNull(settings.activePlaylistId.first())
        assertEquals(TrialEndReason.STOPPED, friend.trials.state.value.ended)
    }

    @Test
    fun `the lent playlist is locked on the lending tv until it is unlocked, which stops the trial`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val lent = owner.subscription()
        assertEquals(emptySet<Long>(), owner.trials.lockedIds())
        val code = owner.trials.createCode(lent, 12 * HOUR)
        assertEquals(lent, code.sourceId)
        // Verrouillée dès la création du code, puis pendant l'essai.
        assertEquals(setOf(lent), owner.trials.locked.value)
        val id = (friend.trials.redeem(code.code) as RedeemOutcome.Installed).sourceId
        owner.trials.refreshCodes()
        assertEquals(setOf(lent), owner.trials.lockedIds())

        // Sans réseau : l'essai ne peut pas être arrêté, la playlist reste verrouillée.
        relay.offline = true
        assertTrue(runCatching { owner.trials.unlock(lent) }.isFailure)
        assertEquals(setOf(lent), owner.trials.locked.value)
        relay.offline = false

        owner.trials.unlock(lent)
        assertEquals(emptySet<Long>(), owner.trials.locked.value)
        assertTrue(owner.trials.state.value.given.single().state is TrialCodeState.Stopped)
        // La télé de l'ami retire l'essai à sa vérification suivante.
        friend.later(Trials.STOP_CHECK_MILLIS)
        assertEquals(listOf(TrialEnd(TrialEndReason.STOPPED, wasActive = true)), friend.trials.check())
        assertNull(friend.store.getSource(id))
    }

    /** Playlists réunies : elles se servent du même abonnement, déjà pris par l'ami pendant l'essai. */
    @Test
    fun `playlists combined with the lent one are locked too and unlock it`() = runBlocking {
        val owner = tv()
        val lent = owner.subscription()
        val other = owner.sources.add(SourceInput(name = "Atlas", location = SourceLocation.Remote("http://autre.exemple/liste.m3u")))
        val list = checkNotNull(owner.sources.combine(listOf(other, lent)))
        owner.trials.createCode(lent, 12 * HOUR)
        assertEquals(setOf(lent, list), owner.trials.locked.value)
        assertEquals(setOf(lent, list), owner.trials.lockedIds())

        owner.trials.unlock(list)
        assertEquals(emptySet<Long>(), owner.trials.locked.value)
        // Réunie elle-même, elle ne se prête pas : elle n'a pas d'adresse.
        assertTrue(runCatching { owner.trials.createCode(list, 12 * HOUR) }.isFailure)
    }

    @Test
    fun `the lock ends by itself with the trial`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val lent = owner.subscription()
        val code = owner.trials.createCode(lent, 12 * HOUR)
        friend.trials.redeem(code.code)
        owner.trials.refreshCodes()
        owner.later(11 * HOUR)
        assertEquals(setOf(lent), owner.trials.lockedIds())
        // Essai fini : déverrouillée, même sans relire filebin.
        owner.later(2 * HOUR)
        assertEquals(emptySet<Long>(), owner.trials.lockedIds())
    }

    @Test
    fun `a cancelled code gives nothing and leaves the list`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), 12 * HOUR)
        owner.trials.stopCode(code.code)
        assertTrue(owner.trials.state.value.given.isEmpty())
        assertEquals(RedeemOutcome.UnknownCode, friend.trials.redeem(code.code))
        assertTrue(friend.store.getSources().isEmpty())
    }

    @Test
    fun `an unused code expires and its playlist leaves filebin`() = runBlocking {
        val owner = tv()
        val code = owner.trials.createCode(owner.subscription(), 12 * HOUR)
        owner.later(TrialCodes.VALID_MILLIS + HOUR)
        owner.trials.refreshCodes()
        assertEquals(TrialCodeState.Expired, owner.trials.state.value.given.single().state)
        assertTrue(relay.bins.values.none { TrialCodes.OFFER_FILE in it })
        assertEquals(RedeemOutcome.UnknownCode, tv().trials.redeem(code.code))
        // Retiré de la liste à la demande.
        owner.trials.forgetCode(code.code)
        assertTrue(owner.trials.state.value.given.isEmpty())
    }

    @Test
    fun `a trial playlist is never saved, shared with linked tvs nor taken for another subscription`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val own = friend.sources.add(
            SourceInput(
                name = "Sa playlist",
                location = SourceLocation.Remote("http://autre.exemple:8080/liste.m3u"),
                epg = EpgSettings(location = null, useHeaderUrls = false),
            ),
        )
        val code = owner.trials.createCode(owner.subscription(), 24 * HOUR)
        val trial = (friend.trials.redeem(code.code) as RedeemOutcome.Installed).sourceId

        val backup = BackupManager(
            playlistStore = friend.store,
            sources = friend.sources,
            favoriteDao = friend.db.favoriteDao(),
            hiddenGroupDao = friend.db.hiddenGroupDao(),
            settings = settings,
            progress = ProgressRepository(friend.progressDb),
            watched = WatchedRepository(friend.watchedDb),
            channelDao = friend.db.channelDao(),
            isTrial = friend.trials::isTrial,
        ).export()
        assertTrue("autre.exemple" in backup)
        assertFalse("serveur.exemple" in backup)
        assertFalse(PASSWORD in backup)

        val shared = RoomSyncLocal(
            playlistStore = friend.store,
            sources = friend.sources,
            favoriteDao = friend.db.favoriteDao(),
            hiddenGroupDao = friend.db.hiddenGroupDao(),
            settings = settings,
            progress = ProgressRepository(friend.progressDb),
            watched = WatchedRepository(friend.watchedDb),
            channelDao = friend.db.channelDao(),
            inTransaction = { block -> friend.db.withTransaction { block() } },
            isTrial = friend.trials::isTrial,
        ).snapshot()
        assertTrue(shared.values.values.any { "autre.exemple" in it })
        assertTrue(shared.values.values.none { "serveur.exemple" in it || PASSWORD in it })

        // Abonnement du même fournisseur installé ensuite à distance : une nouvelle playlist, l'essai reste tel quel
        // (et sera retiré à sa fin sans emporter le nouvel abonnement).
        val installed = RemoteSetupApplier(friend.store, friend.sources, friend.db.hiddenGroupDao(), settings, isTrial = friend.trials::isTrial)
            .apply(RemoteConfig(playlist = RemotePlaylist("NixTV", "http://serveur.exemple:8080/get.php", "ami", "sonmotdepasse")))
        assertNotEquals(trial, installed)
        assertNotEquals(own, installed)
        assertEquals(Credentials("moi", PASSWORD), friend.sources.credentialsFor(trial))
        assertEquals(Credentials("ami", "sonmotdepasse"), friend.sources.credentialsFor(installed))
    }

    @Test
    fun `deleting the trial playlist ends the trial`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val code = owner.trials.createCode(owner.subscription(), 24 * HOUR)
        val id = (friend.trials.redeem(code.code) as RedeemOutcome.Installed).sourceId
        assertTrue(friend.trials.leave(id))
        assertNull(friend.store.getSource(id))
        assertFalse(friend.trials.isTrial(id))
        assertTrue(friend.trials.state.value.received.isEmpty())
        // Une playlist ordinaire n'est pas un essai.
        assertFalse(friend.trials.leave(owner.subscription()))
    }

    @Test
    fun `a trial whose saved state no longer reads is taken back instead of staying`() = runBlocking {
        val owner = tv()
        val friend = tv()
        val folder = File(context.filesDir, "essais-essai").apply { deleteRecursively() }
        var keystoreReset = false
        val file = EncryptedTrialStore(folder, protect = { it }, unprotect = { if (keystoreReset) null else it })
        fun app() = Trials(TrialCodes(relay, clock = { friend.clock.wall }), file, friend.store, friend.sources, settings, clock = { friend.clock })
        val code = owner.trials.createCode(owner.subscription(), 24 * HOUR)
        val first = app()
        val id = (first.redeem(code.code) as RedeemOutcome.Installed).sourceId
        // Relu tel quel au lancement suivant.
        assertEquals(first.state.value.received, file.load().received)
        assertTrue(app().isTrial(id))

        // Trousseau de l'appareil réinitialisé : l'état chiffré ne se lit plus. La playlist reste un essai (adresse
        // cachée) et elle est retirée au passage suivant, plutôt que de rester pour toujours.
        keystoreReset = true
        val restarted = app()
        assertTrue(restarted.isTrial(id))
        assertEquals(listOf(TrialEnd(TrialEndReason.EXPIRED, wasActive = true)), restarted.check(remote = false, announce = false))
        assertNull(friend.store.getSource(id))
        assertFalse(restarted.isTrial(id))
        assertTrue(file.load().received.isEmpty())
        folder.deleteRecursively()
        Unit
    }

    @Test
    fun `wrong or unknown codes install nothing`() = runBlocking {
        val friend = tv()
        assertEquals(RedeemOutcome.UnknownCode, friend.trials.redeem("12345678"))
        assertEquals(RedeemOutcome.UnknownCode, friend.trials.redeem("1234"))
        assertTrue(friend.store.getSources().isEmpty())
        assertTrue(friend.trials.state.value.received.isEmpty())
    }

    private companion object {
        const val HOUR = 60 * 60_000L
        const val START = 1_765_000_000_000L
        const val LENT_URL = "http://serveur.exemple:8080/get.php"
        const val MIRROR = "http://secours.exemple:8080"
        const val PASSWORD = "motdepasse-secret"
    }
}
