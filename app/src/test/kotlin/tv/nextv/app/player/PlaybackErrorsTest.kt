package tv.nextv.app.player

import android.app.Application
import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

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

    @Test
    fun knownStatusesKeepTheirMessage() {
        assertEquals("Accès au flux refusé (abonnement, nombre de connexions, zone géographique…).", message(403))
        assertEquals("Flux introuvable sur le serveur.", message(404))
        assertEquals("Le serveur du flux a répondu par une erreur HTTP 418.", message(418))
    }
}
