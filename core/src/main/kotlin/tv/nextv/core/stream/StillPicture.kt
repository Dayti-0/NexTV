package tv.nextv.core.stream

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Écran d'attente d'un fournisseur à la place d'une chaîne (« Cette chaîne est momentanément indisponible » d'Atlas,
 * vu en FHD sur la télé Tokai le 9/12/2026, alors que la version HD jouait) : le flux s'ouvre et joue sans erreur, donc
 * le lecteur ne voyait rien à corriger et restait dessus.
 *
 * Reçoit une image par seconde (niveaux de gris, [width] × [height]) depuis l'ouverture d'une version ([reset]) :
 *
 * - **Écran d'attente** : du texte et des dessins qui restent exactement en place ([MIN_TEXT_BLOCKS] carrés détaillés au
 *   moins), rien d'autre de détaillé qui bouge, et le reste de l'image uni ou en dégradé. Le fond, lui, peut bouger : un
 *   fond animé suffisait à faire prendre l'écran pour une vraie chaîne (« quand c'est sur cette page, ça change pas de
 *   chaîne », 24/12/2026). [Event.STILL] au bout de [CARD_MILLIS], ou dès la deuxième image s'il a déjà été vu ([cards]).
 * - **Image fixe** quelconque : [Event.STILL] si rien n'a bougé pendant [STILL_MILLIS].
 * - Sinon, dès que l'image bouge : [Event.MOVING], cette version montre une vraie chaîne.
 *
 * Ensuite, une image toutes les [PLAYING_PERIOD_MILLIS] suffit, et seulement si un écran de fournisseur est connu
 * ([WaitingCards.isProviders]) : s'il remplace la chaîne en pleine lecture (source coupée), [Event.LOST]. Un autre écran ne
 * compte pas : une chaîne peut montrer le sien entre deux combats ou à la mi-temps.
 *
 * Mesuré sur 108 minutes d'enregistrements de télévision : la règle de l'écran d'attente n'y tient jamais plus de 10 s de
 * suite (titres, avertissements), et 8 s quatre fois. Un compte à rebours (chaîne d'un événement qui n'a pas commencé)
 * change trop de carrés détaillés pour être pris pour un écran d'attente.
 *
 * Les images noires ou unies ne comptent pas (pas encore d'image, ou copie d'écran refusée par l'appareil).
 */
class StillPicture(private val width: Int, private val height: Int, private val cards: WaitingCards = WaitingCards()) {
    enum class Event {
        /** Écran d'attente, ou image fixe, depuis l'ouverture de la version. */
        STILL,

        /** L'image bouge : la version montre une vraie chaîne. */
        MOVING,

        /** L'écran d'attente du fournisseur a remplacé la chaîne qui jouait. */
        LOST,
    }

    /** Ce que montre la version en cours, pour les infos de lecture. */
    enum class Status {
        /** Pas encore assez d'images. */
        WATCHING,
        MOVING,
        WAITING_SCREEN,

        /** Aucune image, ou que du noir, depuis l'ouverture : l'appareil ne laisse pas lire l'écran. */
        UNREADABLE,
    }

    private enum class Phase { OFF, OPENING, PLAYING, WAITING }

    private val columns = width / BLOCK
    private val rows = height / BLOCK
    private val blockCount = columns * rows

    /** Une image et ce qui la décrit, carré par carré ; il y en a deux, qui servent à tour de rôle. */
    private inner class Shot {
        val pixels = ByteArray(width * height)
        val sum = IntArray(blockCount)

        /** Somme des carrés des écarts à la moyenne : grande là où il y a du texte ou un dessin. */
        val energy = IntArray(blockCount)
        val detailed = BooleanArray(blockCount)
        var details = 0
        var at = 0L

        fun read(gray: ByteArray, now: Long) {
            gray.copyInto(pixels, endIndex = pixels.size)
            at = now
            details = 0
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    var total = 0
                    var squares = 0
                    for (y in row * BLOCK until (row + 1) * BLOCK) {
                        val line = y * width
                        for (x in column * BLOCK until (column + 1) * BLOCK) {
                            val value = pixels[line + x].toInt() and 0xFF
                            total += value
                            squares += value * value
                        }
                    }
                    val index = row * columns + column
                    sum[index] = total
                    energy[index] = squares - total * total / POINTS
                    val detail = energy[index] >= DETAIL_ENERGY
                    detailed[index] = detail
                    if (detail) details++
                }
            }
        }

        /** Image assez claire et pas unie, ou du texte même sur fond noir : ni un écran noir ni une copie vide. */
        fun hasContent(): Boolean {
            if (details >= MIN_TEXT_BLOCKS) return true
            val mean = sum.average() / POINTS
            if (mean < MIN_MEAN) return false
            var gaps = 0.0
            for (total in sum) (total.toDouble() / POINTS - mean).let { gaps += it * it }
            return sqrt(gaps / blockCount) >= MIN_DEVIATION
        }
    }

    private var current = Shot()
    private var previous = Shot()
    private var hasPrevious = false

    /** Carrés détaillés restés les mêmes entre les deux dernières images : le texte de l'écran d'attente. */
    private val steady = BooleanArray(blockCount)
    private var steadyCount = 0
    private var movingCount = 0

    private var phase = Phase.OFF
    private var channel = ""
    private var openedAt = 0L

    /** Une vraie image (ni noire ni unie) a été vue depuis l'ouverture. */
    private var seen = false
    private var analysedAt = NEVER
    private var stillSince = 0L
    private var cardSince = NEVER

    /** Écran d'attente signalé par le dernier [Event.STILL] ou [Event.LOST] ([WaitingCards.learn]) ; `null` : image fixe quelconque. */
    var card: String? = null
        @Synchronized get
        private set

    /** Images utiles à [now] : chaque seconde après l'ouverture, puis de temps en temps. */
    @Synchronized
    fun wants(now: Long): Boolean = when {
        phase == Phase.OFF -> false
        // L'appareil ne donne pas d'image : inutile d'insister.
        !seen && now - openedAt > WATCH_MILLIS -> false
        phase == Phase.PLAYING && !cards.hasProviders -> false
        else -> analysedAt == NEVER || now - analysedAt >= period()
    }

    /** Nouvelle version (ou flux rouvert) de la chaîne [channel] (son nom) à [now] : tout repart de zéro. */
    @Synchronized
    fun reset(now: Long, channel: String = "") {
        this.channel = channel
        phase = Phase.OPENING
        openedAt = now
        seen = false
        analysedAt = NEVER
        card = null
        forgetPictures()
    }

    /** Image arrêtée pour une autre raison (chargement, pause) : le compte de l'image fixe repart de la suivante. */
    @Synchronized
    fun interrupt() = forgetPictures()

    /** Plus rien à suivre pour ce flux (chaîne quittée, radio, autre moteur). */
    @Synchronized
    fun stop() {
        phase = Phase.OFF
        card = null
        forgetPictures()
    }

    /** Ce que montre la version à [now] ; `null` : rien n'est suivi. */
    @Synchronized
    fun status(now: Long): Status? = when {
        phase == Phase.OFF -> null
        !seen -> if (now - openedAt > UNREADABLE_MILLIS) Status.UNREADABLE else Status.WATCHING
        phase == Phase.WAITING -> Status.WAITING_SCREEN
        phase == Phase.PLAYING -> Status.MOVING
        else -> Status.WATCHING
    }

    /** Image vue à [now] (millisecondes, même horloge que [reset]). @return l'évènement à traiter, sinon `null`. */
    @Synchronized
    fun frame(gray: ByteArray, now: Long): Event? {
        if (phase == Phase.OFF || gray.size < width * height) return null
        // Images rapprochées de « baisser le son des pubs » : d'une seconde à l'autre, sinon rien n'a l'air de bouger.
        if (hasPrevious && now - previous.at < period()) return null
        analysedAt = now
        if (phase == Phase.OPENING && now - openedAt > WATCH_MILLIS) phase = Phase.PLAYING
        current.read(gray, now)
        if (!current.hasContent()) {
            // Noire ou unie : ni fixe ni mouvement, on attend une vraie image.
            forgetPictures()
            return null
        }
        seen = true
        val before = previous
        previous = current
        current = before
        if (!hasPrevious) {
            hasPrevious = true
            stillSince = now
            return null
        }
        val changed = compare(before, previous)
        val waiting = isWaitingScreen()
        if (!waiting) cardSince = NEVER else if (cardSince == NEVER) cardSince = before.at
        return when (phase) {
            Phase.OPENING -> opening(waiting, changed, now)
            Phase.PLAYING -> {
                val shown = if (waiting && now - cardSince >= LOST_MILLIS) cards.find(steady, columns, channel) else null
                if (shown == null || !cards.isProviders(shown)) null else waitOn(shown, Event.LOST)
            }
            // L'écran d'attente a laissé la place à la chaîne.
            Phase.WAITING -> if (waiting || changed < MOVING_BLOCKS) null else moves()
            Phase.OFF -> null
        }
    }

    private fun opening(waiting: Boolean, changed: Int, now: Long): Event? = when {
        waiting -> {
            val shown = if (now - cardSince >= CARD_MILLIS) cards.learn(steady, columns, channel) else cards.find(steady, columns, channel)
            shown?.let { waitOn(it, Event.STILL) }
        }
        changed >= MOVING_BLOCKS -> moves()
        now - stillSince >= STILL_MILLIS -> waitOn(null, Event.STILL)
        else -> null
    }

    private fun waitOn(shown: String?, event: Event): Event {
        card = shown
        phase = Phase.WAITING
        return event
    }

    private fun moves(): Event {
        card = null
        phase = Phase.PLAYING
        return Event.MOVING
    }

    /**
     * Compare deux images de suite : [steady], et le nombre de carrés détaillés restés les mêmes ou non. Un carré détaillé
     * est le même si son dessin l'est, quels que soient la luminosité et le fond derrière lui (corrélation).
     *
     * @return carrés dont la luminosité a changé nettement.
     */
    private fun compare(before: Shot, after: Shot): Int {
        var changed = 0
        steadyCount = 0
        movingCount = 0
        for (index in 0 until blockCount) {
            if (abs(after.sum[index] / POINTS - before.sum[index] / POINTS) > CHANGE_LEVEL) changed++
            steady[index] = false
            if (!after.detailed[index] && !before.detailed[index]) continue
            var products = 0
            val top = index / columns * BLOCK
            val left = index % columns * BLOCK
            for (y in top until top + BLOCK) {
                val line = y * width
                for (x in left until left + BLOCK) {
                    products += (after.pixels[line + x].toInt() and 0xFF) * (before.pixels[line + x].toInt() and 0xFF)
                }
            }
            val common = products - after.sum[index].toDouble() * before.sum[index] / POINTS
            val scale = sqrt(after.energy[index].coerceAtLeast(1).toDouble() * before.energy[index].coerceAtLeast(1))
            if (common >= SAME_DRAWING * scale) {
                steady[index] = true
                steadyCount++
            } else {
                movingCount++
            }
        }
        return changed
    }

    /** Texte en place sur un fond uni ou en dégradé, et rien d'autre de détaillé qui bouge. */
    private fun isWaitingScreen(): Boolean = steadyCount >= MIN_TEXT_BLOCKS &&
        movingCount <= maxOf(MAX_MOVING_TEXT, steadyCount / 50) &&
        previous.details <= blockCount * MAX_DETAILED_SHARE

    private fun forgetPictures() {
        hasPrevious = false
        cardSince = NEVER
    }

    private fun period(): Long = if (phase == Phase.OPENING) OPENING_PERIOD_MILLIS else PLAYING_PERIOD_MILLIS

    companion object {
        const val BLOCK = 8
        private const val POINTS = BLOCK * BLOCK
        private const val NEVER = Long.MIN_VALUE

        /** Image fixe d'affilée qui fait passer à une autre version. */
        const val STILL_MILLIS = 12_000L

        /** Écran d'attente (texte en place, fond uni ou mouvant) d'affilée depuis l'ouverture, la première fois qu'il est vu. */
        const val CARD_MILLIS = 8_000L

        /** Écran d'attente du fournisseur, d'affilée, qui a remplacé la chaîne en pleine lecture. */
        const val LOST_MILLIS = 5_000L

        /** Suivi serré après l'ouverture d'une version. */
        const val WATCH_MILLIS = 45_000L

        /** Temps entre deux images comparées, après l'ouverture puis en pleine lecture. */
        const val OPENING_PERIOD_MILLIS = 900L
        const val PLAYING_PERIOD_MILLIS = 2_900L

        /** Aucune vraie image si longtemps après l'ouverture : l'appareil ne laisse pas lire l'écran. */
        const val UNREADABLE_MILLIS = 15_000L

        /** Écart de luminosité d'un carré qui compte comme un changement (sur 255). */
        const val CHANGE_LEVEL = 8

        /** Carrés changés qui font une image qui bouge. */
        const val MOVING_BLOCKS = 3

        /** Carré détaillé (texte, dessin) : écart de 12 environ autour de sa luminosité moyenne. */
        private const val DETAIL_ENERGY = POINTS * 150

        /** Corrélation de deux carrés qui montrent le même dessin. */
        private const val SAME_DRAWING = 0.75

        /** Carrés détaillés d'un écran d'attente : au moins ceux d'une ou deux lignes de texte, plus qu'un logo de chaîne. */
        const val MIN_TEXT_BLOCKS = 60

        /** Carrés détaillés qui peuvent bouger (compression) ; 2 % au-delà d'une centaine de carrés en place. */
        private const val MAX_MOVING_TEXT = 2

        /** Part de l'image qui peut être détaillée : un plan de télévision l'est bien plus qu'un écran d'attente. */
        private const val MAX_DETAILED_SHARE = 0.35
        const val MIN_MEAN = 16.0
        const val MIN_DEVIATION = 6.0
    }
}
