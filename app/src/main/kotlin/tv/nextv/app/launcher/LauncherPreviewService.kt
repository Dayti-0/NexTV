package tv.nextv.app.launcher

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import tv.nextv.app.NexTvApplication

/**
 * Service lié par le lanceur NixTV Home tant que l'aperçu vidéo joue (contrat version 2.1, action `tv.nextv.app.PREVIEW`).
 *
 * Sans lui, Android gèle NixTV dès qu'il est en arrière-plan (« cached app freezer », Android 12+ : vu sur la box Pi 5
 * sous Android 15, 0,7 s après le début de l'aperçu) et le relais de [LauncherPreview] ne répond plus. Un processus lié
 * par l'appli affichée n'est pas gelé. Quand le lanceur se délie, les aperçus en cours s'arrêtent.
 * Ne donne rien d'autre : aucune donnée ne passe par la liaison.
 */
class LauncherPreviewService : Service() {

    private val binder = Binder()

    private val preview: LauncherPreview?
        get() = (application as? NexTvApplication)?.let { app -> runCatching { app.container.launcherPreview }.getOrNull() }

    override fun onBind(intent: Intent?): IBinder {
        preview?.bound(true)
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        preview?.bound(false)
        // Liaison suivante : onBind à nouveau (pas onRebind).
        return false
    }

    companion object {
        const val ACTION = "tv.nextv.app.PREVIEW"
    }
}
