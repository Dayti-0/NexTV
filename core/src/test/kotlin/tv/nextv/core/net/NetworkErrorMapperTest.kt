package tv.nextv.core.net

import tv.nextv.core.error.SourceError
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import org.junit.Test
import org.junit.Assert.assertEquals

/**
 * Connexion coupée : qui l'a coupée, d'après le message du système. Le téléphone d'un ami (10/12/2026) ne disait que
 * « connexion coupée (SocketException) » : impossible de savoir si c'était le serveur, sa box ou le téléphone lui-même.
 */
class NetworkErrorMapperTest {

    @Test
    fun `a connection reset is cut on the other side`() {
        assertEquals(SourceError.Network("SocketException", SourceError.Cut.RESET), NetworkErrorMapper.map(SocketException("Connection reset")))
        assertEquals(SourceError.Cut.RESET, cut(SocketException("recvfrom failed: ECONNRESET (Connection reset by peer)")))
        assertEquals(SourceError.Cut.RESET, cut(SocketException("Broken pipe")))
    }

    @Test
    fun `a connection aborted by the device is told apart`() {
        assertEquals(SourceError.Cut.ABORTED, cut(SocketException("Software caused connection abort")))
        assertEquals(SourceError.Cut.ABORTED, cut(SocketException("recvfrom failed: ECONNABORTED (Software caused connection abort)")))
    }

    @Test
    fun `a server closing before the end is told apart`() {
        assertEquals(SourceError.Cut.CLOSED, cut(IOException("unexpected end of stream on http://example.test/...", EOFException())))
        assertEquals(SourceError.Cut.CLOSED, cut(EOFException()))
    }

    @Test
    fun `other network errors have no known cut`() {
        assertEquals(SourceError.Network("SocketException"), NetworkErrorMapper.map(SocketException("Socket closed")))
    }

    private fun cut(error: Throwable) = (NetworkErrorMapper.map(error) as SourceError.Network).cut
}
