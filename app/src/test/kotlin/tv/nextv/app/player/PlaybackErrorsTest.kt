package tv.nextv.app.player

import android.app.Application
import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.core.source.XtreamAccountInfo

/** Messages d'erreur du lecteur : une réponse du serveur du flux dite simplement, sans le seul numéro d'erreur. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaybackErrorsTest {

    private val resources = RuntimeEnvironment.getApplication().resources

    private fun httpError(status: Int): PlaybackException = PlaybackException(
        "Response code: $status",
        HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), DataSpec(Uri.parse("http://flux.example/1.ts")), ByteArray(0)),
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    )

    private fun message(status: Int) = resources.describePlaybackError(httpError(status), viaProxy = false)

    @Test
    fun theProviderRefusingTheConnectionIsExplained() {
        // Réponse du fournisseur depuis une machine hors de France.
        assertTrue(message(511), message(511).contains("refuse la lecture depuis cette connexion"))
    }

    @Test
    fun rateLimitsAndServerErrorsSayWhatToDo() {
        assertTrue(message(429), message(429).contains("attendez quelques secondes"))
        assertTrue(message(502), message(502).contains("erreur 502") && message(502).contains("réessayez dans un moment"))
        assertTrue(message(503), message(503).contains("erreur 503"))
    }

    /** Refus du serveur expliqué par l'état de l'abonnement Xtream ; rien quand il n'explique pas le refus. */
    @Test
    fun theSubscriptionStateExplainsARefusal() {
        val now = 1_765_000_000_000L
        val day = 24 * 60 * 60_000L
        fun account(auth: Boolean = true, status: String? = "Active", end: Long? = now + day, active: Int? = 0, max: Int? = 1) =
            XtreamAccountInfo(authenticated = auth, status = status, expiresAtMillis = end, trial = false, activeConnections = active, maxConnections = max, serverTimeZone = null)
        fun reason(account: XtreamAccountInfo) = resources.describeAccountRefusal(account, now)
        assertTrue(reason(account(auth = false))!!.contains("refuse son identifiant ou son mot de passe"))
        assertTrue(reason(account(end = now - day))!!.startsWith("Abonnement terminé le "))
        assertEquals("Abonnement terminé : à renouveler auprès du fournisseur.", reason(account(status = "Expired", end = null)))
        assertEquals("Abonnement suspendu par le fournisseur.", reason(account(status = "Banned")))
        assertEquals("Abonnement suspendu par le fournisseur.", reason(account(status = "Disabled", end = null)))
        assertTrue(reason(account(active = 1, max = 1))!!.contains("(1 sur 1)"))
        // Abonnement actif, connexions libres ou sans limite : le refus vient d'ailleurs.
        assertNull(reason(account()))
        assertNull(reason(account(active = 3, max = 0)))
        assertNull(reason(account(end = null, active = null, max = null)))
    }

    @Test
    fun onlyServerRefusalsAskTheSubscription() {
        assertEquals(403, refusalStatus(httpError(403)))
        assertEquals(401, refusalStatus(httpError(401)))
        assertEquals(509, refusalStatus(httpError(509)))
        assertNull(refusalStatus(httpError(407)))
        assertNull(refusalStatus(httpError(502)))
        assertNull(refusalStatus(PlaybackException("coupure", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)))
    }

    @Test
    fun knownStatusesKeepTheirMessage() {
        assertEquals("Accès au flux refusé (abonnement, nombre de connexions, zone géographique…).", message(403))
        assertEquals("Flux introuvable sur le serveur.", message(404))
        assertEquals("Le serveur du flux a répondu par une erreur HTTP 418.", message(418))
    }
}
