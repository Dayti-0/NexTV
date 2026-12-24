package tv.nextv.core.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Codes d'essai : abonnement prêté à un ami par un code, une seule fois, arrêté à distance, temps compté sur sa télé. */
class TrialCodesTest {

    /** Pages filebin en mémoire (une page supprimée ne reprend plus rien, comme sur filebin). */
    private class FakeRelay : SyncRelay {
        val bins = HashMap<String, HashMap<String, ByteArray>>()
        val closed = HashSet<String>()
        var offline = false

        /** Appelé avant de lire ou d'écrire un fichier (son nom) : réseau lent. */
        var slow: suspend (String) -> Unit = {}

        private fun check() {
            if (offline) throw IOException("hors ligne")
        }

        override suspend fun list(bin: String): Map<String, String> {
            check()
            return bins[bin].orEmpty().mapValues { (_, bytes) -> bytes.contentHashCode().toString() }
        }

        override suspend fun read(bin: String, name: String): ByteArray? {
            slow(name)
            check()
            return bins[bin]?.get(name)
        }

        override suspend fun write(bin: String, name: String, bytes: ByteArray) {
            slow(name)
            check()
            if (bin in closed) throw SyncBinClosedException()
            bins.getOrPut(bin) { HashMap() }[name] = bytes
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

    private val playlist = RemotePlaylist(
        "Essai NixTV",
        "http://fournisseur.test:8080/get.php?username=moi&password=secret&type=m3u_plus",
        userAgent = "NixTV/1.0",
        mirrors = listOf("http://secours.test:8080"),
    )
    private val day = 24 * 60 * 60_000L

    @Test
    fun `a friend redeems the code once and gets the playlist for the chosen time`() = runBlocking {
        val relay = FakeRelay()
        var now = 1_000_000L
        val owner = TrialCodes(relay, clock = { now })
        val code = owner.create(playlist, durationMillis = day)
        assertEquals(TrialCodes.DIGITS, code.code.length)
        assertEquals(now + TrialCodes.VALID_MILLIS, code.redeemBefore)
        assertEquals(TrialPage.Waiting, owner.read(code.code))

        now += 3_600_000L
        val friend = TrialCodes(relay, clock = { now })
        // Code saisi avec l'espace affiché au milieu.
        val granted = friend.redeem(SyncPairing.display(code.code)) as TrialRedeem.Granted
        assertEquals(playlist, granted.playlist)
        assertEquals(day, granted.durationMillis)
        assertEquals(now, granted.startedAt)
        assertEquals(code.code, granted.code)

        // La télé qui prête voit l'essai commencer ; l'offre (la playlist) n'est plus en ligne.
        assertEquals(TrialPage.Taken(now, now + day), owner.read(code.code))
        assertFalse(TrialCodes.OFFER_FILE in relay.bins.getValue(TrialCodes.binOf(code.code)))
        // Une seule fois : ni une autre télé, ni la même ne peuvent le reprendre.
        assertEquals(TrialRedeem.AlreadyUsed, TrialCodes(relay).redeem(code.code))
        assertEquals(false, friend.stopped(code.code))
    }

    /** Écran quitté pendant la vérification : le code ne sert qu'une fois, il n'est jamais pris pour rien. */
    @Test
    fun `leaving in the middle either gives the playlist or leaves the code unused`() = runBlocking {
        suspend fun redeemLeftDuring(file: String): Pair<TrialRedeem?, Map<String, ByteArray>> {
            val relay = FakeRelay()
            val code = TrialCodes(relay).create(playlist, day)
            val reached = CompletableDeferred<Unit>()
            relay.slow = { name ->
                if (name == file) {
                    reached.complete(Unit)
                    repeat(3) { yield() }
                }
            }
            var result: TrialRedeem? = null
            val redeeming = launch { result = TrialCodes(relay).redeem(code.code) }
            reached.await()
            redeeming.cancel()
            redeeming.join()
            return result to relay.bins.getValue(TrialCodes.binOf(code.code))
        }

        // Quitté pendant la lecture de l'offre : code intact.
        val (nothing, untouched) = redeemLeftDuring(TrialCodes.OFFER_FILE)
        assertNull(nothing)
        assertEquals(setOf(TrialCodes.OFFER_FILE), untouched.keys)

        // Quitté pendant que la saisie s'enregistre : la playlist est bien rendue.
        val (granted, taken) = redeemLeftDuring(TrialCodes.TAKEN_FILE)
        assertEquals(playlist, (granted as TrialRedeem.Granted).playlist)
        assertEquals(setOf(TrialCodes.TAKEN_FILE), taken.keys)
    }

    /** Playlist jointe au code par la télé qui prête : chiffrée, rendue à l'ami, retirée de la page à la saisie. */
    @Test
    fun `the playlist attached to a code reaches the friend and leaves the page`() = runBlocking {
        val relay = FakeRelay()
        val owner = TrialCodes(relay)
        val code = owner.create(playlist, day)
        val list = "#EXTM3U\nhttp://fournisseur.test:8080/moi/secret/1\n".toByteArray()
        owner.attachList(code.code, list)
        val stored = relay.bins.getValue(TrialCodes.binOf(code.code)).getValue(TrialCodes.LIST_FILE)
        assertFalse(String(stored, Charsets.ISO_8859_1).contains("secret"))

        val granted = TrialCodes(relay).redeem(code.code) as TrialRedeem.Granted
        assertTrue(list.contentEquals(granted.list))
        assertFalse(TrialCodes.LIST_FILE in relay.bins.getValue(TrialCodes.binOf(code.code)))

        // Sans liste jointe : l'essai est accordé quand même, l'ami charge depuis le serveur.
        val plain = owner.create(playlist, day)
        assertNull((TrialCodes(relay).redeem(plain.code) as TrialRedeem.Granted).list)
    }

    @Test
    fun `nothing on the page is readable without the code`() = runBlocking {
        val relay = FakeRelay()
        val code = TrialCodes(relay).create(playlist, day)
        val stored = relay.bins.getValue(TrialCodes.binOf(code.code)).getValue(TrialCodes.OFFER_FILE)
        val text = String(stored, Charsets.ISO_8859_1)
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("fournisseur"))
        // Autre code : aucun essai.
        val other = if (code.code == "00000000") "11111111" else "00000000"
        assertEquals(TrialRedeem.UnknownCode, TrialCodes(relay).redeem(other))
        // Code mal tapé (7 chiffres, lettres) : refusé sans rien demander à filebin.
        relay.offline = true
        assertEquals(TrialRedeem.UnknownCode, TrialCodes(relay).redeem("1234567"))
        assertEquals(TrialRedeem.UnknownCode, TrialCodes(relay).redeem("1234abcd"))
    }

    @Test
    fun `the lending tv stops a trial or cancels a code not yet used`() = runBlocking {
        val relay = FakeRelay()
        var now = 5_000L
        val owner = TrialCodes(relay, clock = { now })
        val friend = TrialCodes(relay, clock = { now })

        // Essai en cours, arrêté : la télé de l'ami le voit, la télé qui prête aussi.
        val used = owner.create(playlist, day)
        friend.redeem(used.code) as TrialRedeem.Granted
        now += 60_000L
        owner.stop(used.code)
        assertEquals(true, friend.stopped(used.code))
        assertEquals(TrialPage.Stopped(now), owner.read(used.code))

        // Code pas encore saisi, annulé : il ne donne plus rien, et la playlist n'est plus en ligne.
        val waiting = owner.create(playlist, day)
        owner.stop(waiting.code)
        assertEquals(TrialRedeem.UnknownCode, friend.redeem(waiting.code))
        assertFalse(TrialCodes.OFFER_FILE in relay.bins.getValue(TrialCodes.binOf(waiting.code)))

        // Un arrêt déposé par quelqu'un qui n'a pas le code (fichier illisible) ne compte pas.
        val other = owner.create(playlist, day)
        friend.redeem(other.code) as TrialRedeem.Granted
        relay.bins.getValue(TrialCodes.binOf(other.code))[TrialCodes.STOP_FILE] = "faux".toByteArray()
        assertEquals(false, friend.stopped(other.code))

        // Sans réseau : on ne sait pas (l'essai continue).
        relay.offline = true
        assertNull(friend.stopped(used.code))
    }

    @Test
    fun `an expired code, a vanished page and no network are told apart`() = runBlocking {
        val relay = FakeRelay()
        var now = 0L
        val owner = TrialCodes(relay, clock = { now })
        val code = owner.create(playlist, day, validMillis = day)
        now = code.redeemBefore + 1
        assertEquals(TrialRedeem.Expired, TrialCodes(relay, clock = { now }).redeem(code.code))

        relay.offline = true
        val fresh = TrialCodes(relay)
        assertEquals(TrialRedeem.Offline, fresh.redeem("12345678"))
        relay.offline = false

        // Page effacée par filebin : code inconnu, et l'arrêt d'un essai déjà fini n'y dépose rien.
        relay.deleteBin(TrialCodes.binOf(code.code))
        assertEquals(TrialRedeem.UnknownCode, fresh.redeem(code.code))
        owner.stop(code.code)
        assertEquals(TrialPage.Gone, owner.read(code.code))
    }

    @Test
    fun `the lending tv follows each code, also offline`() {
        val code = TrialCode("12345678", createdAt = 0, redeemBefore = 1_000, durationMillis = 500, playlistName = "Atlas")
        // Pas encore saisi, puis date limite passée.
        assertEquals(TrialCodeState.Waiting, TrialCodes.stateOf(code, TrialPage.Waiting, null, now = 10))
        assertEquals(TrialCodeState.Expired, TrialCodes.stateOf(code, TrialPage.Waiting, null, now = 1_000))
        // Saisi : en cours, puis fini, même sans réseau.
        val inUse = TrialCodes.stateOf(code, TrialPage.Taken(100, 600), TrialCodeState.Waiting, now = 200)
        assertEquals(TrialCodeState.InUse(100, 600), inUse)
        assertEquals(TrialCodeState.InUse(100, 600), TrialCodes.stateOf(code, null, inUse, now = 300))
        assertEquals(TrialCodeState.Finished(600), TrialCodes.stateOf(code, null, inUse, now = 600))
        // Page effacée après la saisie : fini ; jamais vue saisie : expirée.
        assertEquals(TrialCodeState.Finished(600), TrialCodes.stateOf(code, TrialPage.Gone, inUse, now = 300))
        assertEquals(TrialCodeState.Expired, TrialCodes.stateOf(code, TrialPage.Gone, TrialCodeState.Waiting, now = 300))
        // Arrêté : le reste.
        val stopped = TrialCodes.stateOf(code, TrialPage.Stopped(250), inUse, now = 260)
        assertEquals(TrialCodeState.Stopped(250), stopped)
        assertEquals(stopped, TrialCodes.stateOf(code, TrialPage.Gone, stopped, now = 2_000))
    }

    @Test
    fun `turning the tv clock back does not lengthen the trial`() {
        val start = ClockReading(wall = 10_000_000, sinceBoot = 1_000, boot = 7)
        var usage = TrialUsage.start(start)
        // Une heure plus tard, l'heure de la télé reculée d'un jour : c'est le temps écoulé depuis le démarrage qui compte.
        usage = usage.advance(ClockReading(wall = 10_000_000 - day, sinceBoot = 1_000 + 3_600_000, boot = 7))
        assertEquals(3_600_000L, usage.usedMillis)
        // Appli fermée puis rouverte sans redémarrer la télé : le temps passé appli fermée compte aussi.
        usage = usage.advance(ClockReading(wall = 0, sinceBoot = 1_000 + 5 * 3_600_000, boot = 7))
        assertEquals(5 * 3_600_000L, usage.usedMillis)
        // Télé redémarrée : l'heure de la télé, sans jamais retrancher.
        usage = usage.advance(ClockReading(wall = 2 * 3_600_000, sinceBoot = 60_000, boot = 8))
        assertEquals(7 * 3_600_000L, usage.usedMillis)
        usage = usage.advance(ClockReading(wall = 3_600_000, sinceBoot = 120_000, boot = 9))
        assertEquals(7 * 3_600_000L, usage.usedMillis)
        // Numéro de démarrage inconnu : l'heure de la télé.
        usage = usage.advance(ClockReading(wall = 2 * 3_600_000, sinceBoot = 0, boot = 0))
        assertEquals(8 * 3_600_000L, usage.usedMillis)

        val trial = ReceivedTrial(sourceId = 3, code = "12345678", durationMillis = day, startedAt = 0, usage = usage)
        assertFalse(trial.over)
        assertEquals(day - 8 * 3_600_000L, trial.remainingMillis)
        assertTrue(trial.copy(usage = usage.copy(usedMillis = day)).over)
    }

    @Test
    fun `the trials kept on the device are read back as written`() {
        val state = TrialsState(
            given = listOf(
                GivenTrial(TrialCode("12345678", 1, 2, 3, "Atlas", sourceId = 7), TrialCodeState.InUse(4, 5)),
                GivenTrial(TrialCode("87654321", 6, 7, 8, "King"), TrialCodeState.Finished(null)),
                GivenTrial(TrialCode("11112222", 6, 7, 8, "King"), TrialCodeState.Stopped(9)),
                GivenTrial(TrialCode("33334444", 6, 7, 8, "King"), TrialCodeState.Expired),
                GivenTrial(TrialCode("55556666", 6, 7, 8, "King")),
            ),
            received = listOf(ReceivedTrial(42, "99998888", day, 10, TrialUsage(11, ClockReading(12, 13, 14)), checkedAt = 15)),
            ended = TrialEndReason.STOPPED,
        )
        assertEquals(state, TrialsStateCodec.decode(TrialsStateCodec.encode(state)))
        assertEquals(TrialsState(), TrialsStateCodec.decode("pas du json"))
        assertTrue(!TrialCode("12345678", 1, 2, 3, "Atlas").toString().contains("12345678"))
    }

    @Test
    fun `the lent playlist stays locked while its code can still be used or its trial runs`() {
        val waiting = GivenTrial(TrialCode("11111111", 0, redeemBefore = 100, durationMillis = 50, playlistName = "A", sourceId = 1))
        val running = GivenTrial(TrialCode("22222222", 0, 100, 50, "B", sourceId = 2), TrialCodeState.InUse(10, 60))
        val stopped = GivenTrial(TrialCode("33333333", 0, 100, 50, "C", sourceId = 3), TrialCodeState.Stopped(20))
        // Code créé avant le verrouillage (sans numéro de playlist) : rien de verrouillé.
        val old = GivenTrial(TrialCode("44444444", 0, 100, 50, "D"))
        val state = TrialsState(given = listOf(waiting, running, stopped, old))
        assertEquals(setOf(1L, 2L), state.lockedSources(30))
        // Essai fini (heure de fin passée), code plus valable : plus rien de verrouillé, même sans relire filebin.
        assertEquals(setOf(1L), state.lockedSources(70))
        assertEquals(emptySet<Long>(), state.lockedSources(100))
    }
}
