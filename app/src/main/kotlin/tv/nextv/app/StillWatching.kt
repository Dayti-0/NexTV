package tv.nextv.app

import android.os.Build
import android.os.SystemClock

/**
 * Écran « Vous regardez toujours ? » des Fire TV : au bout d'environ 4 h sans aucune touche, Amazon l'affiche par-dessus
 * NixTV, puis renvoie à son accueil 3 min plus tard et met l'appareil en veille 20 min après. Les enregistrements
 * d'analyse des pubs (nuit, journée sans personne devant) s'arrêtaient ainsi au bout de 4 h (29/11/2026 à 2 h 15 et
 * 11 h 51), et le réglage n'existe pas sur la Fire TV.
 *
 * Pendant un enregistrement d'analyse, si NixTV est renvoyé à l'arrière-plan alors que personne n'a touché la
 * télécommande depuis [IDLE_MILLIS], ce n'est pas l'utilisateur qui l'a quitté : NixTV revient au premier plan
 * [COME_BACK_DELAY_MILLIS] plus tard (le lecteur rouvre le direct, l'enregistrement continue). Android 9 et avant
 * seulement (Fire OS 7) : les versions suivantes interdisent d'ouvrir un écran depuis l'arrière-plan.
 */
object StillWatching {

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

    /**
     * NixTV doit-il revenir au premier plan ? Enregistrement d'analyse en cours, écran allumé (pas une veille demandée),
     * aucune touche depuis [IDLE_MILLIS] (sinon c'est l'utilisateur qui est parti), Android 9 ou avant.
     */
    fun shouldComeBack(sdk: Int, recording: Boolean, screenOn: Boolean, idleMillis: Long): Boolean =
        sdk < Build.VERSION_CODES.Q && recording && screenOn && idleMillis >= IDLE_MILLIS

    /** Sans touche depuis ce temps, un départ à l'arrière-plan vient d'Amazon, pas de l'utilisateur (Amazon : ~4 h). */
    const val IDLE_MILLIS = 3 * 60 * 60_000L

    /** Délai avant de revenir : l'accueil d'Amazon a fini de s'ouvrir. */
    const val COME_BACK_DELAY_MILLIS = 5_000L
}
