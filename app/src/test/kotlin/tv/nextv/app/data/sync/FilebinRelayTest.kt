package tv.nextv.app.data.sync

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class FilebinRelayTest {

    private val server = MockWebServer()
    private lateinit var relay: FilebinRelay

    @Before
    fun setUp() {
        server.start()
        relay = FilebinRelay(OkHttpClient(), base = server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() = server.close()

    private fun warning(cookie: String) = MockResponse.Builder()
        .code(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .addHeader("Set-Cookie", "$cookie; Path=/; HttpOnly; Secure")
        .body("<html>Heads up! Proceed to download</html>")
        .build()

    private fun file(bytes: ByteArray) = MockResponse.Builder()
        .code(200)
        .setHeader("Content-Type", "application/octet-stream")
        .body(okio.Buffer().write(bytes))
        .build()

    @Test
    fun `the file is asked with the cookie that skips filebin's warning`() = runBlocking {
        server.enqueue(file(byteArrayOf(1, 2, 3)))

        assertArrayEquals(byteArrayOf(1, 2, 3), relay.read("nixtv-setup-x", "attente.bin"))
        assertEquals(FilebinRelay.VERIFIED_COOKIE, server.takeRequest().headers["Cookie"])
    }

    /** Page d'avertissement « Heads up! » (5/12/2026) : le cookie qu'elle pose est renvoyé, jamais la page comme fichier. */
    @Test
    fun `a warning page asking another cookie is passed with that cookie`() = runBlocking {
        server.enqueue(warning("verified=2027-01-01"))
        server.enqueue(file(byteArrayOf(9)))

        assertArrayEquals(byteArrayOf(9), relay.read("nixtv-setup-x", "attente.bin"))
        server.takeRequest()
        assertEquals("verified=2027-01-01", server.takeRequest().headers["Cookie"])
    }

    @Test
    fun `a warning page that stays is an error, not the file`() = runBlocking {
        server.enqueue(warning("verified=2027-01-01"))
        server.enqueue(warning("verified=2027-01-01"))

        val failure = runCatching { relay.read("nixtv-setup-x", "attente.bin") }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
    }

    @Test
    fun `a missing file is null`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(404).build())

        assertNull(relay.read("nixtv-setup-x", "attente.bin"))
    }
}
