package tv.nextv.core.stream

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Image d'attente d'un fournisseur à la place d'une chaîne (« Cette chaîne est momentanément indisponible » d'Atlas,
 * vu en FHD sur la télé Tokai le 9/12/2026, alors que la version HD jouait) : le flux s'ouvre et joue sans erreur, mais
 * l'image ne bouge pas. Le lecteur ne voyait donc rien à corriger et restait sur cette version.
 *
 * Reçoit une image par seconde (niveaux de gris, [width] × [height]) depuis l'ouverture d'une version
 * ([reset]) : si elle reste fixe [STILL_MILLIS] d'affilée sans avoir jamais bougé, c'est [Event.STILL] (passer à une
 * autre version) ; la première fois qu'elle bouge, [Event.MOVING] (cette version montre une vraie chaîne). Rien n'est
 * suivi au-delà de [WATCH_MILLIS] après l'ouverture : une image fixe plus tard (pause, mire de la nuit) n'est pas une
 * image d'attente. Les images noires ou unies ne comptent pas (pas encore d'image, ou copie d'écran refusée par
 * l'appareil).
 *
 * Mouvement : une partie de l'image (au moins [MOVING_BLOCKS] carrés de 8 × 8 points) a changé nettement depuis la
 * seconde d'avant ; une présentatrice de journal suffit, le bruit de compression d'une image fixe ne suffit pas.
 */
class StillPicture(private val width: Int, private val height: Int) {
    enum class Event { STILL, MOVING }

    private val columns = width / BLOCK
    private val rows = height / BLOCK
    private var previous: IntArray? = null
    private var openedAt = 0L
    private var stillSince = -1L
    private var done = true

    /** Images encore utiles : version ouverte depuis moins de [WATCH_MILLIS], ni bougée ni signalée fixe. */
    val watching: Boolean
        @Synchronized get() = !done

    /** Nouvelle version (ou flux rouvert) à [now] : tout repart de zéro. */
    @Synchronized
    fun reset(now: Long) {
        previous = null
        openedAt = now
        stillSince = -1L
        done = false
    }

    /** Image arrêtée pour une autre raison (chargement, pause) : le compte de l'image fixe repart de la suivante. */
    @Synchronized
    fun interrupt() {
        previous = null
        stillSince = -1L
    }

    /** Plus rien à suivre pour ce flux (chaîne quittée, radio, autre moteur). */
    @Synchronized
    fun stop() {
        done = true
        previous = null
    }

    /** Image vue à [now] (millisecondes, même horloge que [reset]). @return l'évènement à traiter, sinon `null`. */
    @Synchronized
    fun frame(gray: ByteArray, now: Long): Event? {
        if (done || gray.size < width * height) return null
        if (now - openedAt > WATCH_MILLIS) {
            done = true
            return null
        }
        val blocks = blocksOf(gray)
        if (!hasContent(blocks)) {
            // Noire ou unie : ni fixe ni mouvement, on attend une vraie image.
            previous = null
            stillSince = -1L
            return null
        }
        val before = previous
        previous = blocks
        if (before == null) {
            stillSince = now
            return null
        }
        val changed = blocks.indices.count { abs(blocks[it] - before[it]) > CHANGE_LEVEL }
        if (changed >= MOVING_BLOCKS) {
            done = true
            return Event.MOVING
        }
        if (stillSince < 0) stillSince = now
        if (now - stillSince >= STILL_MILLIS) {
            done = true
            return Event.STILL
        }
        return null
    }

    /** Moyenne de chaque carré de [BLOCK] × [BLOCK] points. */
    private fun blocksOf(gray: ByteArray): IntArray {
        val out = IntArray(columns * rows)
        for (by in 0 until rows) {
            for (bx in 0 until columns) {
                var sum = 0
                for (y in by * BLOCK until (by + 1) * BLOCK) {
                    val line = y * width
                    for (x in bx * BLOCK until (bx + 1) * BLOCK) sum += gray[line + x].toInt() and 0xFF
                }
                out[by * columns + bx] = sum / (BLOCK * BLOCK)
            }
        }
        return out
    }

    /** Image assez claire et pas unie (texte, dessin) : ce n'est ni un écran noir ni une copie vide. */
    private fun hasContent(blocks: IntArray): Boolean {
        val mean = blocks.average()
        if (mean < MIN_MEAN) return false
        val deviation = sqrt(blocks.sumOf { (it - mean) * (it - mean) } / blocks.size)
        return deviation >= MIN_DEVIATION
    }

    companion object {
        const val BLOCK = 8
        /** Image fixe d'affilée qui fait passer à une autre version. */
        const val STILL_MILLIS = 12_000L
        /** Suivi après l'ouverture d'une version. */
        const val WATCH_MILLIS = 45_000L
        /** Écart de luminosité d'un carré qui compte comme un changement (sur 255). */
        const val CHANGE_LEVEL = 8
        /** Carrés changés qui font une image qui bouge. */
        const val MOVING_BLOCKS = 3
        const val MIN_MEAN = 16.0
        const val MIN_DEVIATION = 6.0
    }
}
