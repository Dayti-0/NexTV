package tv.nextv.app

import android.os.SystemClock

/** Touches de la télécommande (et appuis sur l'écran) : la dernière, et combien depuis le lancement. */
object RemoteInput {

    /**
     * Dernière touche de la télécommande (ou appui sur l'écran), horloge depuis le démarrage de l'appareil ; le lancement
     * de l'appli compte comme une touche ([noteInput] dans `NexTvApplication.onCreate`).
     */
    @Volatile
    var lastInputAt: Long = 0L
        private set

    /** Touches (et appuis sur l'écran) depuis le lancement : une sélection de départ qui attend son contenu s'arrête à la première. */
    @Volatile
    var inputCount = 0
        private set

    fun noteInput() {
        lastInputAt = SystemClock.elapsedRealtime()
        inputCount++
    }
}
