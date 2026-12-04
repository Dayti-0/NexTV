package tv.nextv.app.data.update

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.core.net.HttpClientProvider
import tv.nextv.core.update.AppRelease
import tv.nextv.core.update.UpdateChecker
import java.io.File
import java.security.MessageDigest

/**
 * Mise à jour intégrée : l'APK téléchargé est confié à l'installateur du système, puis supprimé tout de suite (sa place
 * sert à l'installation sur un appareil presque plein ; un nouvel essai le retélécharge).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppUpdaterTest {

    private val context = RuntimeEnvironment.getApplication()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob())

    @Before
    fun start() {
        server.start()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
    }

    @After
    fun stop() {
        scope.cancel()
        server.close()
    }

    @Test
    fun theDownloadedApkIsDeletedOnceHandedToTheInstaller() = runBlocking {
        val apk = ByteArray(300_000) { (it % 251).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        server.enqueue(MockResponse.Builder().body("$sha  NexTV-v9.9.9.apk\n").build())
        server.enqueue(MockResponse.Builder().body(Buffer().write(apk)).build())
        val release = AppRelease(
            version = "9.9.9",
            notes = null,
            apkUrl = server.url("/NexTV-v9.9.9.apk").toString(),
            apkSize = apk.size.toLong(),
            sha256Url = server.url("/NexTV-v9.9.9.apk.sha256").toString(),
        )
        val updater = AppUpdater(context, UpdateChecker(HttpClientProvider(), "proprietaire/depot"), scope, tv.nextv.core.log.Logger.None)

        updater.install(release)
        val state = withTimeout(10_000) { updater.state.first { it is UpdateState.Installing || it is UpdateState.Failed } }
        assertEquals(UpdateState.Installing(release), state)
        val folder = File(context.cacheDir, AppUpdater.DOWNLOAD_FOLDER)
        // L'installateur de Robolectric accepte la session et l'oublie aussitôt : seul l'état dit qu'elle a réussi.
        withTimeout(10_000) {
            while (folder.listFiles().orEmpty().isNotEmpty()) kotlinx.coroutines.delay(20)
        }
        assertFalse("APK supprimé du cache", File(folder, "NexTV-9.9.9.apk").exists())
        assertEquals("pas d'échec à l'installation", UpdateState.Installing(release), updater.state.value)
    }
}
