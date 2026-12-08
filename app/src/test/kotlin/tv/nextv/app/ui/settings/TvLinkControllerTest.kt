package tv.nextv.app.ui.settings

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.data.sync.TvSync
import tv.nextv.core.log.Logger
import tv.nextv.core.sync.SyncApplied
import tv.nextv.core.sync.SyncBinClosedException
import tv.nextv.core.sync.SyncLocal
import tv.nextv.core.sync.SyncRelay
import tv.nextv.core.sync.SyncSnapshot
import tv.nextv.core.sync.SyncState
import tv.nextv.core.sync.SyncStateStore
import tv.nextv.core.sync.TvSyncEngine

/**
 * Page « Télés reliées » de deux télés à la fois : l'une affiche le code, l'autre le saisit ; rien n'est relié avant
 * « Accepter » sur la première, qui voit le même nombre de vérification que la seconde. Le code est fermé ensuite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TvLinkControllerTest {

    /** Pages filebin en mémoire, partagées par les deux télés. */
    private class MemoryRelay : SyncRelay {
        val bins = HashMap<String, HashMap<String, ByteArray>>()
        val closed = HashSet<String>()

        override suspend fun list(bin: String): Map<String, String> = synchronized(this) {
            bins[bin].orEmpty().mapValues { (_, bytes) -> bytes.contentHashCode().toString() }
        }

        override suspend fun read(bin: String, name: String): ByteArray? = synchronized(this) { bins[bin]?.get(name) }

        override suspend fun write(bin: String, name: String, bytes: ByteArray) = synchronized(this) {
            if (bin in closed) throw SyncBinClosedException()
            bins.getOrPut(bin) { HashMap() }[name] = bytes
        }

        override suspend fun deleteFile(bin: String, name: String) {
            synchronized(this) { bins[bin]?.remove(name) }
        }

        override suspend fun deleteBin(bin: String) = synchronized(this) {
            bins.remove(bin)
            closed += bin
        }

        fun pairPages(): Set<String> = synchronized(this) { bins.keys.filter { it.startsWith("nixtv-pair-") }.toSet() }
    }

    /** Télé sans rien à partager : seule la liaison compte ici. */
    private class EmptyTv : SyncLocal {
        override suspend fun snapshot() = SyncSnapshot()
        override suspend fun apply(target: Map<String, String>, current: SyncSnapshot, ignoredScopes: Set<String>) = SyncApplied()
    }

    private class MemoryStore : SyncStateStore {
        private var state: SyncState? = null
        override fun load() = state
        override fun save(state: SyncState) {
            this.state = state
        }
    }

    private val relay = MemoryRelay()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

    private fun controller(name: String): TvLinkController {
        val engine = TvSyncEngine(relay, EmptyTv(), MemoryStore(), { name }, "test", pollMillis = 5)
        return TvLinkController(scope, TvSync(engine, scope, MutableStateFlow(false), emptyFlow(), Logger.None))
    }

    private fun TvLinkController.await(what: String, test: (TvLinkUi) -> Boolean): TvLinkUi = runBlocking {
        withTimeout(10_000) { state.first(test) }.also { assertTrue(what, test(it)) }
    }

    @Test
    fun `the code links one tv once accepted, then closes`() {
        val salon = controller("Salon")
        val chambre = controller("Chambre")
        salon.showCode()
        val code = salon.await("code affiché") { it.invite != null }.invite!!.code
        assertTrue(salon.state.value.invite!!.expiresAt - System.currentTimeMillis() in 9 * 60_000L..10 * 60_000L)
        assertEquals(1, relay.pairPages().size)

        chambre.join(code)
        val waiting = chambre.await("attente de l'accord") { it.waiting != null }.waiting
        val asked = salon.await("demande affichée") { it.request != null }.request!!
        assertEquals("Chambre", asked.name)
        assertEquals(waiting, asked.check)
        // Rien n'est relié tant que la demande n'est pas acceptée.
        assertFalse(chambre.state.value.status.linked)

        salon.answer(true)
        val joined = chambre.await("reliée") { it.message is TvLinkMessage.Joined }.message as TvLinkMessage.Joined
        assertEquals("Salon", joined.from)
        assertNull(chambre.state.value.waiting)
        assertTrue(chambre.state.value.status.linked)
        assertEquals(TvLinkMessage.Linked("Chambre"), salon.await("annoncée") { it.message is TvLinkMessage.Linked }.message)
        assertNull(salon.state.value.invite)
        assertTrue(relay.pairPages().isEmpty())

        // Le même code ne sert plus.
        val autre = controller("Bureau")
        autre.join(code)
        assertEquals(TvLinkMessage.UnknownCode, autre.await("code usé") { it.message != null && !it.busy }.message)
    }

    @Test
    fun `a refused or cancelled request links nothing`() {
        val salon = controller("Salon")
        val chambre = controller("Chambre")
        salon.showCode()
        val code = salon.await("code affiché") { it.invite != null }.invite!!.code
        chambre.join(code)
        salon.await("demande affichée") { it.request != null }
        salon.answer(false)
        assertEquals(TvLinkMessage.Refused, chambre.await("refusée") { it.message != null && !it.busy && it.waiting == null }.message)
        assertEquals(TvLinkMessage.Declined("Chambre"), salon.await("refus noté") { it.message is TvLinkMessage.Declined }.message)
        assertFalse(chambre.state.value.status.linked)
        assertTrue(relay.pairPages().isEmpty())

        // « Annuler » sur la télé qui attend, puis « Fermer le code » : plus rien sur filebin.
        salon.showCode()
        val second = salon.await("nouveau code") { it.invite != null && it.invite!!.code != code }.invite!!.code
        chambre.join(second)
        chambre.await("attente de l'accord") { it.waiting != null }
        chambre.cancelJoin()
        chambre.await("attente annulée") { it.waiting == null && !it.busy }
        salon.hideCode()
        runBlocking { withTimeout(10_000) { while (relay.pairPages().isNotEmpty()) kotlinx.coroutines.delay(10) } }
        assertFalse(chambre.state.value.status.linked)
    }
}
