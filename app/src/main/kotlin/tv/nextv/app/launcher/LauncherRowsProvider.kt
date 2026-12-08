package tv.nextv.app.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import tv.nextv.app.AppContainer
import tv.nextv.app.NexTvApplication
import java.io.File
import java.io.FileNotFoundException

/**
 * Rangées de l'accueil NixTV Home, en lecture seule (voir [LauncherRows]) : `info`, `channels`, `live`, `recent`, `resume`, et
 * les images `image/logo/<chaîne>` / `image/affiche/<film ou épisode>` servies depuis le cache d'images de NixTV.
 *
 * Rapide : aucune requête réseau pendant `query` (les matchs viennent du dernier calcul), et sans erreur si la base
 * n'est pas prête (rangées vides).
 */
class LauncherRowsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    /** Conteneur de l'application (créé dans `Application.onCreate`, toujours avant la première demande). */
    private val container: AppContainer?
        get() = (context?.applicationContext as? NexTvApplication)?.let { app -> runCatching { app.container }.getOrNull() }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val path = uri.pathSegments.firstOrNull()
        if (path == PATH_INFO) return MatrixCursor(arrayOf("version")).apply { addRow(arrayOf<Any>(LauncherRows.VERSION)) }
        if (path !in ROW_PATHS) return null
        val cursor = MatrixCursor(LauncherRows.COLUMNS)
        val rows = container?.launcherRows ?: return cursor
        if (path == PATH_LIVE) rows.asked()
        val list = try {
            runBlocking {
                withTimeoutOrNull(QUERY_TIMEOUT_MILLIS) {
                    when (path) {
                        PATH_CHANNELS -> rows.channels()
                        PATH_RECENT -> rows.recent()
                        PATH_RESUME -> rows.resume()
                        else -> rows.live()
                    }
                }
            }.orEmpty()
        } catch (e: Exception) {
            // Base pas encore prête, migration en cours… : rangée vide, le lanceur relira à la notification suivante.
            container?.logger?.warn("Lanceur", "rangée $path illisible", e)
            emptyList()
        }
        list.forEach { cursor.addRow(it.values()) }
        context?.contentResolver?.let { cursor.setNotificationUri(it, LauncherRows.BASE_URI) }
        return cursor
    }

    /** Image du cache de NixTV (téléchargée dans le cache si elle n'y est pas encore) : jamais son adresse d'origine. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("lecture seule")
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != PATH_IMAGE) throw FileNotFoundException(uri.toString())
        val id = segments[2].toLongOrNull() ?: throw FileNotFoundException(uri.toString())
        val context = context ?: throw FileNotFoundException(uri.toString())
        val rows = container?.launcherRows ?: throw FileNotFoundException(uri.toString())
        val file = runCatching {
            runBlocking {
                val address = rows.imageAddress(segments[1], id) ?: return@runBlocking null
                val loader = SingletonImageLoader.get(context)
                cachedFile(loader, address) ?: run {
                    // Pas encore dans le cache : téléchargée par le chargeur d'images de l'appli (même client, même proxy).
                    withTimeoutOrNull(IMAGE_TIMEOUT_MILLIS) {
                        loader.execute(ImageRequest.Builder(context).data(address).memoryCachePolicy(CachePolicy.DISABLED).build())
                    }
                    cachedFile(loader, address)
                }
            }
        }.getOrNull() ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun cachedFile(loader: coil3.ImageLoader, address: String): File? =
        loader.diskCache?.openSnapshot(address)?.use { snapshot -> snapshot.data.toFile().takeIf { it.isFile && it.length() > 0 } }

    override fun getType(uri: Uri): String? = null

    // Lecture seule.
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        const val PATH_INFO = "info"
        const val PATH_CHANNELS = "channels"
        const val PATH_LIVE = "live"
        const val PATH_RESUME = "resume"
        const val PATH_RECENT = "recent"
        const val PATH_IMAGE = "image"
        private val ROW_PATHS = setOf(PATH_CHANNELS, PATH_LIVE, PATH_RESUME, PATH_RECENT)
        private const val QUERY_TIMEOUT_MILLIS = 3_000L
        private const val IMAGE_TIMEOUT_MILLIS = 10_000L
    }
}
