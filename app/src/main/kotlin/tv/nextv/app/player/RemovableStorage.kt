package tv.nextv.app.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import java.io.File

/** Dossiers « NixTV/musique » des clés USB branchées, quand l'appli peut les lire (musique jouée pendant les pubs). */
fun removableMusicFolders(context: Context): List<File> {
    val storage = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
    return try {
        storage.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }
            .mapNotNull { rootOf(it)?.let { root -> File(root, "NixTV/musique") } }
            .filter { it.isDirectory && it.canRead() }
    } catch (e: RuntimeException) {
        emptyList()
    }
}

/**
 * Clé USB branchée que l'appli ne peut pas lire faute de l'autorisation « Accès à tous les fichiers » (Android 11 et
 * plus) : son dossier « NixTV/musique » ne serait pas lu. Jamais sur le fil principal (lecture des clés).
 */
fun usbMusicNeedsAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()) return false
    val storage = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return false
    return try {
        storage.storageVolumes.any { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }
    } catch (e: RuntimeException) {
        false
    }
}

/**
 * Écrans des réglages du système pour accorder « Accès à tous les fichiers » à l'application (Android 11 et plus), du
 * plus précis au plus général : les ouvrir dans l'ordre jusqu'au premier qui existe. Pas de `resolveActivity` : depuis
 * Android 11, il répond « aucun » pour une appli de réglages que NixTV ne voit pas (réglages d'Android TV), même présente.
 */
fun allFilesAccessIntents(context: Context): List<Intent> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
    return listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
    )
}

/** Racine d'une clé (« /storage/1234-ABCD ») ; avant Android 11, par la méthode cachée du système. */
private fun rootOf(volume: StorageVolume): File? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return volume.directory
    return try {
        volume.javaClass.getMethod("getPathFile").invoke(volume) as? File
    } catch (e: ReflectiveOperationException) {
        try {
            (volume.javaClass.getMethod("getPath").invoke(volume) as? String)?.let(::File)
        } catch (e: ReflectiveOperationException) {
            null
        }
    } catch (e: RuntimeException) {
        null
    }
}
