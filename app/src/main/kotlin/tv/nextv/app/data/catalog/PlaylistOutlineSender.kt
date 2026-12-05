package tv.nextv.app.data.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.source.PlaylistOutline
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Envoi de la liste d'une playlist pour analyse ([PlaylistOutline] : noms et catégories, sans adresse ni identifiant)
 * sur la page filebin d'un code tiré au hasard, que l'utilisateur donne ensuite à Claude. La playlist est retéléchargée
 * (aucune vidéo ouverte : la connexion de l'abonnement reste libre) et écrite compressée dans le cache, puis envoyée et
 * effacée.
 *
 * @param base adresse du service (changée pour les tests).
 */
class PlaylistOutlineSender(
    private val opener: ContentOpener,
    client: OkHttpClient,
    private val cacheDir: File,
    private val base: String = "https://filebin.net",
) {
    private val client = client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.MINUTES)
        .readTimeout(2, TimeUnit.MINUTES)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    /** Résultat : le code à donner, et le nombre d'entrées de la liste. */
    data class Sent(val code: String, val entries: Int)

    /**
     * @throws tv.nextv.core.error.SourceException playlist injoignable.
     * @throws IOException envoi refusé ou coupé.
     */
    suspend fun send(source: PlaylistSource, credentials: Credentials?): Sent = withContext(Dispatchers.IO) {
        val file = File(cacheDir, PlaylistOutline.FILE_NAME)
        try {
            val entries = file.outputStream().buffered().use { PlaylistOutline.download(opener, source, credentials, it) }
            if (entries == 0) throw IOException("Playlist vide")
            val code = PlaylistOutline.newCode()
            val request = Request.Builder()
                .url("$base/${PlaylistOutline.bin(code)}/${PlaylistOutline.FILE_NAME}")
                .post(file.asRequestBody("application/gzip".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("filebin ${response.code}")
            }
            Sent(code, entries)
        } finally {
            file.delete()
        }
    }
}
