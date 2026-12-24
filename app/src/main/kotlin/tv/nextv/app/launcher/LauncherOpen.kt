package tv.nextv.app.launcher

import android.content.Intent

/**
 * Demande d'ouverture venue du lanceur NixTV Home : une chaîne (« chaine:12 », aussi pour un match), un film
 * (« film:34 ») ou un épisode (« episode:56 ») à reprendre à sa position.
 */
data class LauncherOpen(val kind: String, val id: Long) {
    companion object {
        const val EXTRA_KIND = "nixtv_ouvrir_type"
        const val EXTRA_TARGET = "nixtv_ouvrir_id"
        const val EXTRA_FROM = "nixtv_depuis"

        /** La demande portée par [intent], ou `null` (pas de demande, ou cible inconnue). */
        fun from(intent: Intent?): LauncherOpen? {
            val target = intent?.getStringExtra(EXTRA_TARGET)?.trim() ?: return null
            return parse(target)
        }

        /** « chaine:12 » → chaîne 12 ; « film:34 », « episode:56 ». Un match s'ouvre par sa chaîne (même cible). */
        fun parse(target: String): LauncherOpen? {
            val kind = target.substringBefore(':', "")
            val id = target.substringAfter(':', "").toLongOrNull() ?: return null
            // Numéro négatif : ligne de playlists réunies (CombinedPlaylists.copyId).
            if (id == 0L || kind !in KINDS) return null
            return LauncherOpen(kind, id)
        }

        private val KINDS = setOf(LauncherRows.KIND_CHANNEL, LauncherRows.KIND_MOVIE, LauncherRows.KIND_EPISODE)
    }
}
