package tv.nextv.core.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Télés reliées : liaison par code, puis favoris, effacements et réglages qui passent d'une télé à l'autre. */
class TvSyncEngineTest {

    /** Page filebin en mémoire. */
    private class FakeRelay : SyncRelay {
        val bins = HashMap<String, HashMap<String, ByteArray>>()
        val closed = HashSet<String>()
        var offline = false

        /** Tout ce qui a été déposé (page, fichier, contenu), même effacé depuis. */
        val written = ArrayList<Triple<String, String, ByteArray>>()

        private fun check() {
            if (offline) throw IOException("hors ligne")
        }

        override suspend fun list(bin: String): Map<String, String> {
            check()
            return bins[bin].orEmpty().mapValues { (_, bytes) -> bytes.contentHashCode().toString() }
        }

        override suspend fun read(bin: String, name: String): ByteArray? {
            check()
            return bins[bin]?.get(name)
        }

        override suspend fun write(bin: String, name: String, bytes: ByteArray) {
            check()
            if (bin in closed) throw SyncBinClosedException()
            bins.getOrPut(bin) { HashMap() }[name] = bytes
            written += Triple(bin, name, bytes)
        }

        override suspend fun deleteFile(bin: String, name: String) {
            check()
            bins[bin]?.remove(name)
        }

        override suspend fun deleteBin(bin: String) {
            check()
            bins.remove(bin)
            closed += bin
        }
    }

    /** Télé en mémoire : ses éléments, et les portées de ses playlists. */
    private class FakeTv : SyncLocal {
        val values = HashMap<String, String>()
        val scopes = HashSet<String>()

        /** Base de la télé illisible. */
        var broken = false

        override suspend fun snapshot(): SyncSnapshot {
            check(!broken) { "base illisible" }
            return SyncSnapshot(HashMap(values), HashSet(scopes))
        }

        override suspend fun apply(target: Map<String, String>, current: SyncSnapshot, ignoredScopes: Set<String>): SyncApplied {
            var added = 0
            for ((key, _) in target) {
                if (!SyncKeys.isPlaylist(key)) continue
                val scope = SyncKeys.parts(key)[1]
                if (scope !in scopes && scope !in ignoredScopes) {
                    scopes += scope
                    values[key] = target.getValue(key)
                    added++
                }
            }
            var changes = 0
            fun applies(key: String) = SyncKeys.scopeOf(key)?.let { it in scopes } ?: !SyncKeys.isPlaylist(key)
            for ((key, value) in target) {
                if (applies(key) && values[key] != value) {
                    values[key] = value
                    changes++
                }
            }
            for (key in values.keys.toList()) {
                if (applies(key) && key !in target) {
                    values.remove(key)
                    changes++
                }
            }
            return SyncApplied(changes, added)
        }
    }

    private class MemoryStore : SyncStateStore {
        var text: String? = null
        override fun load() = text?.let(SyncStateCodec::decode)
        override fun save(state: SyncState) {
            text = SyncStateCodec.encode(state)
        }
    }

    private var now = 1_000_000L
    private val DAY = 24 * 60 * 60_000L
    private val relay = FakeRelay()

    private fun engine(tv: FakeTv, name: String, store: MemoryStore = MemoryStore()) =
        TvSyncEngine(relay, tv, store, { name }, "test", clock = { now++ }, pollMillis = 1)

    private val scope = "provider.example"
    private val playlist = SyncKeys.playlist(scope)
    private fun fav(key: String) = SyncKeys.favorite(scope, "LIVE", key)
    private val theme = SyncKeys.setting("theme_style")

    private fun tvWithPlaylist() = FakeTv().apply {
        scopes += scope
        values[playlist] = """{"name":"Ma playlist"}"""
    }

    /** Code affiché lors de la dernière liaison. */
    private var lastCode = ""

    /**
     * Relie [b] au groupe de [a] : [a] affiche un code, [b] le saisit, [a] voit sa demande (avec le même nombre de
     * vérification que [b]) et l'accepte, ou la refuse si [accept] est faux.
     */
    private fun link(a: TvSyncEngine, b: TvSyncEngine, accept: Boolean = true): JoinResult = runBlocking {
        val known = a.peerIds()
        val invite = a.createInvite()
        lastCode = invite.code
        assertEquals(SyncPairing.LINK_DIGITS, invite.code.length)
        val host = async {
            val request = a.awaitRequest(invite)!!
            assertTrue(a.answer(invite, request, accept))
            request
        }
        var shown: String? = null
        val result = b.join(invite.code) { shown = it }
        val request = host.await()
        assertEquals(SyncPairing.CHECK_DIGITS, request.check.length)
        assertEquals(request.check, shown)
        if (result is JoinResult.Joined) assertEquals(request.name, a.awaitNewTv(known))
        // Code utilisé : sa page est supprimée de filebin.
        assertTrue(relay.bins.keys.none { it.startsWith("nixtv-pair-") })
        result
    }

    @Test
    fun `a second tv joins with the code, gets the favourites and keeps the first tv settings`() = runBlocking {
        val tvA = tvWithPlaylist().apply {
            values[fav("tf1")] = "1"
            values[theme] = "s:DARK"
        }
        val tvB = tvWithPlaylist().apply {
            values[fav("m6")] = "1"
            values[theme] = "s:LIGHT"
        }
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        val result = link(a, b)
        assertTrue(result is JoinResult.Joined)
        assertEquals("A", (result as JoinResult.Joined).from)
        // B a les favoris de A et les siens ; le réglage de A l'emporte (B vient d'arriver).
        assertEquals("1", tvB.values[fav("tf1")])
        assertEquals("1", tvB.values[fav("m6")])
        assertEquals("s:DARK", tvB.values[theme])
        a.sync()
        assertEquals("1", tvA.values[fav("m6")])
        assertEquals("s:DARK", tvA.values[theme])
        assertEquals(listOf("B"), a.status.value.peers.map { it.name })
        assertEquals(listOf("A"), b.status.value.peers.map { it.name })
        // Le code ne sert qu'une fois.
        assertEquals(JoinResult.UnknownCode, engine(FakeTv(), "C").join(lastCode))
    }

    @Test
    fun `changes and removals travel, even to a tv that was off`() = runBlocking {
        val tvA = tvWithPlaylist().apply { values[fav("tf1")] = "1" }
        val tvB = tvWithPlaylist()
        val tvC = FakeTv()
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        val c = engine(tvC, "C")
        link(a, b)
        assertTrue(link(b, c) is JoinResult.Joined)
        // C n'avait aucune playlist : celle du groupe lui est ajoutée, avec ses favoris.
        assertTrue(scope in tvC.scopes)
        assertEquals("1", tvC.values[fav("tf1")])

        // B retire le favori et change le thème pendant que A et C sont éteintes.
        tvB.values.remove(fav("tf1"))
        tvB.values[theme] = "s:LIGHT"
        b.sync()
        a.sync()
        c.sync()
        assertNull(tvA.values[fav("tf1")])
        assertNull(tvC.values[fav("tf1")])
        assertEquals("s:LIGHT", tvA.values[theme])
        assertEquals("s:LIGHT", tvC.values[theme])

        // Changement le plus récent gagnant, quel que soit l'ordre des passages.
        tvA.values[theme] = "s:DARK"
        a.sync()
        tvC.values[theme] = "s:BLUE"
        c.sync()
        b.sync()
        a.sync()
        assertEquals("s:BLUE", tvA.values[theme])
        assertEquals("s:BLUE", tvB.values[theme])
    }

    @Test
    fun `a playlist removed from one tv is not put back, and its favourites stay on the others`() = runBlocking {
        val tvA = tvWithPlaylist().apply { values[fav("tf1")] = "1" }
        val tvB = tvWithPlaylist()
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        link(a, b)
        assertEquals("1", tvB.values[fav("tf1")])
        // B retire sa playlist (et donc ses favoris).
        tvB.scopes.clear()
        tvB.values.keys.removeAll { SyncKeys.scopeOf(it) != null || SyncKeys.isPlaylist(it) }
        b.sync()
        a.sync()
        b.sync()
        assertFalse(scope in tvB.scopes)
        assertEquals("1", tvA.values[fav("tf1")])
    }

    @Test
    fun `wrong or used codes are refused, and nothing is lost offline`() = runBlocking {
        val tvA = tvWithPlaylist()
        val tvB = FakeTv()
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        assertEquals(JoinResult.UnknownCode, b.join("00000000"))
        link(a, b)
        relay.offline = true
        tvA.values[fav("canal")] = "1"
        a.sync()
        assertTrue(a.status.value.failedAt > 0)
        relay.offline = false
        a.sync()
        assertEquals(0L, a.status.value.failedAt)
        b.sync()
        assertEquals("1", tvB.values[fav("canal")])
    }

    @Test
    fun `a closed page is replaced by the next one on every tv`() = runBlocking {
        val tvA = tvWithPlaylist()
        val tvB = tvWithPlaylist()
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        link(a, b)
        // Filebin ferme la page (7 jours sans dépôt) : chaque télé passe à la suivante en voulant déposer.
        val page = relay.bins.keys.single { it.startsWith(SyncGroup.BIN_PREFIX) }
        relay.bins.remove(page)
        relay.closed += page
        tvA.values[fav("arte")] = "1"
        a.sync()
        b.sync()
        b.sync()
        assertEquals("1", tvB.values[fav("arte")])
        assertEquals(listOf("A"), b.status.value.peers.map { it.name })
    }

    @Test
    fun `a refused tv gets nothing, and the code is closed`() = runBlocking {
        val tvA = tvWithPlaylist().apply { values[fav("tf1")] = "1" }
        val tvB = FakeTv()
        val a = engine(tvA, "A")
        val b = engine(tvB, "B")
        assertEquals(JoinResult.Refused, link(a, b, accept = false))
        assertFalse(b.status.value.linked)
        assertTrue(tvB.values.isEmpty())
        assertEquals(JoinResult.UnknownCode, b.join(lastCode))
        a.sync()
        assertTrue(a.status.value.peers.isEmpty())
    }

    @Test
    fun `a code lasts ten minutes`() = runBlocking {
        val a = engine(tvWithPlaylist(), "A")
        val b = engine(FakeTv(), "B")
        // Personne ne le saisit : il expire et sa page est supprimée.
        val first = a.createInvite()
        now += SyncPairing.VALID_MILLIS
        assertNull(a.awaitRequest(first))
        a.closeInvite(first)
        assertEquals(JoinResult.UnknownCode, b.join(first.code))
        // Télé éteinte avant de le fermer : l'offre est encore là, mais trop vieille.
        val second = a.createInvite()
        now += SyncPairing.VALID_MILLIS + TvSyncEngine.CLOCK_TOLERANCE_MILLIS
        assertEquals(JoinResult.UnknownCode, b.join(second.code))
        // Un nouveau code ferme le précédent.
        val third = a.createInvite()
        val fourth = a.createInvite()
        assertFalse(SyncPairing.pairBin(third.code) in relay.bins)
        assertNull(a.awaitRequest(third))
        assertTrue(SyncPairing.pairBin(fourth.code) in relay.bins)
    }

    @Test
    fun `a request without an answer gives up and is withdrawn`() = runBlocking {
        val a = engine(tvWithPlaylist(), "A")
        val b = engine(FakeTv(), "B")
        val invite = a.createInvite()
        val page = SyncPairing.pairBin(invite.code)
        // Pas de réponse pendant toute la durée du code.
        val result = b.join(invite.code) {
            assertEquals(1, relay.bins.getValue(page).keys.count { it.startsWith(SyncPairing.REQUEST_PREFIX) })
            now += SyncPairing.VALID_MILLIS
        }
        assertEquals(JoinResult.Expired, result)
        assertTrue(relay.bins.getValue(page).keys.none { it.startsWith(SyncPairing.REQUEST_PREFIX) })
        assertFalse(b.status.value.linked)

        // « Annuler » : la demande est retirée aussi.
        val waiting = launch { b.join(invite.code) { } }
        while (relay.bins.getValue(page).keys.none { it.startsWith(SyncPairing.REQUEST_PREFIX) }) yield()
        waiting.cancelAndJoin()
        assertTrue(relay.bins.getValue(page).keys.none { it.startsWith(SyncPairing.REQUEST_PREFIX) })

        // Code fermé sur l'autre télé pendant l'attente.
        val closed = async { b.join(invite.code) }
        while (relay.bins.getValue(page).keys.none { it.startsWith(SyncPairing.REQUEST_PREFIX) }) yield()
        a.closeInvite(invite)
        assertEquals(JoinResult.Expired, closed.await())
    }

    @Test
    fun `nothing readable is left with the code alone`() = runBlocking {
        val tvA = tvWithPlaylist()
        val a = engine(tvA, "A")
        val invite = a.createInvite()
        val page = SyncPairing.pairBin(invite.code)
        val host = async {
            val request = a.awaitRequest(invite)!!
            // Réponse déposée, pas encore lue : quelqu'un qui connaît le code ne peut pas l'ouvrir.
            val reading = async { a.answer(invite, request, accept = true) }
            // Réponse prise au dépôt : l'autre télé peut l'avoir déjà lue, et la page supprimée (sinon attente sans fin).
            fun deposited(name: (String) -> Boolean) = relay.written.lastOrNull { it.first == page && name(it.second) }?.third
            while (deposited { it.startsWith(SyncPairing.ANSWER_PREFIX) } == null) yield()
            val answer = deposited { it.startsWith(SyncPairing.ANSWER_PREFIX) }!!
            assertNull(SyncPairing.decodeAnswer(answer, SyncPairing.pairKey(invite.code)))
            val spy = SyncPairing.newKeyPair()
            val offer = SyncPairing.decodeOffer(deposited { it == SyncPairing.OFFER_FILE }!!, invite.code)!!
            val guess = SyncPairing.sharedKey(spy, offer.publicKey, offer.publicKey, spy.public.encoded)
            assertNull(SyncPairing.decodeAnswer(answer, guess))
            reading.await()
        }
        assertTrue(engine(FakeTv(), "B").join(invite.code) is JoinResult.Joined)
        assertTrue(host.await())
    }

    @Test
    fun `the former permanent invitation is removed from filebin`() = runBlocking {
        val tvA = tvWithPlaylist()
        val group = SyncGroup.create()
        val store = MemoryStore().apply { save(SyncState(deviceId = "a", group = group, inviteGeneration = 1)) }
        val legacyCode = SyncPairing.legacyCode(group)
        for (page in listOf(SyncPairing.legacyInviteBin(legacyCode, 0), SyncPairing.legacyInviteBin(legacyCode, 1))) {
            relay.bins[page] = hashMapOf("invitation.bin" to byteArrayOf(1))
        }
        val a = engine(tvA, "A", store)
        a.sync()
        assertTrue(relay.bins.keys.none { it.startsWith("nixtv-link-") })
        assertTrue(store.load()!!.legacyInviteRemoved)
        // Une seule fois : plus rien n'est demandé à filebin pour elle.
        relay.bins[SyncPairing.legacyInviteBin(legacyCode, 0)] = hashMapOf("invitation.bin" to byteArrayOf(1))
        a.sync()
        assertTrue(SyncPairing.legacyInviteBin(legacyCode, 0) in relay.bins)
    }

    @Test
    fun `a tv whose own data cannot be read stops showing a running synchronisation`() = runBlocking {
        val tv = tvWithPlaylist()
        val engine = engine(tv, "Salon")
        val other = engine(FakeTv(), "Chambre")
        link(engine, other)
        tv.broken = true
        assertTrue(runCatching { engine.sync() }.exceptionOrNull() is IllegalStateException)
        assertFalse(engine.status.value.running)
        assertTrue(engine.status.value.failedAt > 0)
        tv.broken = false
        engine.sync()
        assertEquals(0L, engine.status.value.failedAt)
    }

    @Test
    fun `the state survives a restart`() = runBlocking {
        val tvA = tvWithPlaylist().apply { values[fav("tf1")] = "1" }
        val tvB = tvWithPlaylist()
        val storeB = MemoryStore()
        val a = engine(tvA, "A")
        link(a, engine(tvB, "B", storeB))
        // B relancée : même groupe, même document ; un effacement fait avant le relancement part bien.
        tvB.values.remove(fav("tf1"))
        val restarted = engine(tvB, "B", storeB)
        restarted.sync()
        a.sync()
        assertNull(tvA.values[fav("tf1")])
        assertTrue(restarted.status.value.linked)
        restarted.leave()
        assertFalse(restarted.status.value.linked)
        a.sync()
        assertTrue(a.status.value.peers.isEmpty())
    }
}
