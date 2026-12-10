package tv.nextv.core.io

import okio.ByteString.Companion.encodeUtf8
import tv.nextv.core.error.SourceException
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.RequestPurpose
import tv.nextv.core.source.Mirrors
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPOutputStream

/**
 * Playlists déjà reçues sous une autre forme que par leur serveur (code d'essai : liste jointe par la télé qui prête),
 * gardées compressées (gzip) dans [directory] sous une empreinte de leur adresse. Lues une fois à la place du serveur
 * ([PreloadedContentOpener]) ; une liste lue jusqu'au bout est effacée (les actualisations suivantes passent par le
 * serveur), une liste plus vieille que [maxAgeMillis] aussi.
 */
class PreloadedPlaylists(
    private val directory: File,
    private val maxAgeMillis: Long = MAX_AGE_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Synchronized
    fun put(url: String, gzipped: ByteArray) {
        purge()
        directory.mkdirs()
        val file = fileOf(url)
        val temp = File(directory, file.name + ".part")
        temp.writeBytes(gzipped)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Liste non enregistrée")
        }
    }

    /** Liste gardée pour [url], encore valable ; `null` sinon. */
    @Synchronized
    fun find(url: String): File? {
        purge()
        return fileOf(url).takeIf { it.isFile }
    }

    @Synchronized
    fun remove(url: String) {
        fileOf(url).delete()
    }

    private fun purge() {
        val now = clock()
        directory.listFiles()?.forEach { if (now - it.lastModified() > maxAgeMillis) it.delete() }
    }

    private fun fileOf(url: String) = File(directory, url.encodeUtf8().sha256().hex().take(32) + ".m3u.gz")

    companion object {
        /** Un essai dure au plus 3 jours ; la liste n'est utile qu'au premier chargement. */
        const val MAX_AGE_MILLIS = 2 * 24 * 60 * 60 * 1000L

        /** Playlist trop grosse pour être jointe (compressée) : l'ami la chargera depuis le serveur. */
        const val MAX_PACKED_BYTES = 40L * 1024 * 1024

        /** Taille au plus du texte lu pour la joindre. */
        const val MAX_RAW_BYTES = 400L * 1024 * 1024

        /**
         * Télécharge la playlist [source] (son serveur, puis ses serveurs de secours) et la rend compressée en gzip, pour
         * la joindre à un code d'essai ; `null` si ce n'est pas une playlist M3U ou si elle est trop grosse.
         * @throws IOException ou [SourceException] si aucun serveur ne l'a donnée.
         */
        suspend fun pack(opener: ContentOpener, source: PlaylistSource, credentials: Credentials?): ByteArray? {
            var firstError: Exception? = null
            for (location in Mirrors.locations(source.location, source.mirrors)) {
                if (location !is SourceLocation.Remote) return null
                val request = OpenRequest(RequestPurpose.PLAYLIST, credentials, userAgent = source.userAgent)
                try {
                    return opener.open(location, request).use { content -> compress(content.stream) }
                } catch (e: SourceException) {
                    if (firstError == null) firstError = e
                } catch (e: IOException) {
                    if (firstError == null) firstError = e
                }
            }
            throw firstError ?: IOException("Playlist introuvable")
        }

        /** Texte de playlist (éventuellement déjà en gzip) → gzip ; `null` si ce n'est pas une playlist M3U ou trop gros. */
        fun compress(input: InputStream): ByteArray? {
            val text = Streams.buffered(LimitedInputStream(Streams.decompressIfGzip(input), MAX_RAW_BYTES))
            text.mark(HEAD_BYTES)
            val head = ByteArray(HEAD_BYTES)
            var read = 0
            while (read < HEAD_BYTES) {
                val n = text.read(head, read, HEAD_BYTES - read)
                if (n < 0) break
                read += n
            }
            text.reset()
            if (!String(head, 0, read, Charsets.UTF_8).trimStart('﻿', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")) return null
            val out = ByteArrayOutputStream(1 shl 20)
            GZIPOutputStream(out, 1 shl 16).use { gzip ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = text.read(buffer)
                    if (n < 0) break
                    gzip.write(buffer, 0, n)
                    if (out.size() > MAX_PACKED_BYTES) return null
                }
            }
            return out.toByteArray()
        }

        private const val HEAD_BYTES = 64
    }
}

/**
 * Ouvre une playlist depuis [preloaded] quand elle y est (code d'essai), sinon par [inner]. La liste gardée est effacée
 * une fois lue jusqu'au bout.
 */
class PreloadedContentOpener(
    private val inner: ContentOpener,
    private val preloaded: PreloadedPlaylists,
) : ContentOpener {

    override fun supports(location: SourceLocation) = inner.supports(location)

    override suspend fun open(location: SourceLocation, request: OpenRequest): OpenedContent {
        val url = (location as? SourceLocation.Remote)?.url
        val file = if (request.purpose == RequestPurpose.PLAYLIST && url != null) preloaded.find(url) else null
        file ?: return inner.open(location, request)
        val stream = ReadToEnd(FileInputStream(file))
        return OpenedContent(
            stream = stream,
            effectiveUrl = url,
            contentLength = file.length(),
            onClose = { if (stream.ended) preloaded.remove(url!!) },
        )
    }

    /** Retient si le flux a été lu jusqu'au bout. */
    private class ReadToEnd(input: InputStream) : FilterInputStream(input) {
        @Volatile var ended = false

        override fun read(): Int = super.read().also { if (it < 0) ended = true }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it < 0) ended = true }
    }
}
