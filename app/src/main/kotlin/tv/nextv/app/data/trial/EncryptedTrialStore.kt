package tv.nextv.app.data.trial

import android.util.Log
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString
import tv.nextv.core.sync.ClockReading
import tv.nextv.core.sync.ReceivedTrial
import tv.nextv.core.sync.SyncCodec
import tv.nextv.core.sync.SyncFormatException
import tv.nextv.core.sync.TrialUsage
import tv.nextv.core.sync.TrialsState
import tv.nextv.core.sync.TrialsStateCodec
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/** Où sont gardés les essais de cette télé (codes créés ici, essais reçus). */
interface TrialStateFile {
    /** État vide s'il n'y a rien (ou rien de lisible). */
    fun load(): TrialsState

    fun save(state: TrialsState)
}

/**
 * Essais gardés sur l'appareil, chiffrés : ils contiennent les codes (qui ouvrent l'abonnement prêté). Comme l'état des
 * télés reliées, le fichier est chiffré par une clé à lui, elle-même protégée par le trousseau de l'appareil.
 *
 * Les numéros des playlists d'essai reçues sont aussi notés en clair à côté ([playlistsFile], rien de secret) : si l'état
 * chiffré ne se lit plus (trousseau réinitialisé, fichier abîmé), ces playlists sont rendues comme des essais finis,
 * retirés au passage suivant, plutôt que de rester pour toujours sur la télé de l'ami, adresse visible.
 */
class EncryptedTrialStore(
    private val folder: File,
    private val protect: (String) -> String,
    private val unprotect: (String) -> String?,
) : TrialStateFile {
    private val stateFile = File(folder, "essais.bin")
    private val keyFile = File(folder, "key")
    private val playlistsFile = File(folder, "playlists.txt")

    private fun key(create: Boolean): ByteArray? {
        if (keyFile.exists()) {
            val key = runCatching { unprotect(keyFile.readText())?.decodeHex()?.toByteArray() }.getOrNull()
            if (key != null && key.size == KEY_BYTES) return key
            // Trousseau réinitialisé : l'ancien état ne peut plus être lu.
            Log.w(TAG, "Clé des essais illisible")
        }
        if (!create) return null
        val key = ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes)
        writeAtomically(keyFile, protect(key.toByteString().hex()).toByteArray())
        return key
    }

    override fun load(): TrialsState = readState() ?: orphanTrials()

    /** `null` si l'état manque ou ne se lit plus. */
    private fun readState(): TrialsState? {
        if (!stateFile.exists()) return null
        val key = key(create = false) ?: return null
        return try {
            TrialsStateCodec.decode(String(SyncCodec.decrypt(stateFile.readBytes(), key), Charsets.UTF_8))
        } catch (e: SyncFormatException) {
            Log.w(TAG, "Essais illisibles", e)
            null
        } catch (e: IOException) {
            null
        }
    }

    /** Playlists d'essai notées en clair, rendues comme des essais finis (durée nulle) : retirées au passage suivant. */
    private fun orphanTrials(): TrialsState {
        val ids = try {
            if (playlistsFile.exists()) playlistsFile.readLines().mapNotNull { it.trim().toLongOrNull() }.filter { it > 0 } else emptyList()
        } catch (e: IOException) {
            emptyList()
        }
        if (ids.isNotEmpty()) Log.w(TAG, "Essais illisibles : ${ids.size} playlist(s) d'essai à retirer")
        val never = ClockReading(wall = 0, sinceBoot = 0, boot = 0)
        return TrialsState(received = ids.distinct().map { ReceivedTrial(it, code = "", durationMillis = 0, startedAt = 0, usage = TrialUsage.start(never)) })
    }

    override fun save(state: TrialsState) {
        try {
            // Numéros des playlists d'essai d'abord : même si l'état chiffré ne s'écrit pas, elles restent connues.
            writeAtomically(playlistsFile, state.received.joinToString("\n") { it.sourceId.toString() }.toByteArray())
            val key = key(create = true) ?: return
            writeAtomically(stateFile, SyncCodec.encrypt(TrialsStateCodec.encode(state).toByteArray(Charsets.UTF_8), key))
        } catch (e: Exception) {
            // Stockage plein, trousseau en panne : l'état reste en mémoire, réécrit au changement suivant.
            Log.w(TAG, "Essais non enregistrés", e)
        }
    }

    private fun writeAtomically(file: File, bytes: ByteArray) {
        folder.mkdirs()
        val temporary = File(folder, file.name + ".tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) {
            file.delete()
            if (!temporary.renameTo(file)) throw IOException("Écriture impossible : ${file.name}")
        }
    }

    private companion object {
        const val TAG = "NixTV/Essais"
        const val KEY_BYTES = 32
    }
}
