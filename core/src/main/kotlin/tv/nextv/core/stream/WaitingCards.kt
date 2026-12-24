package tv.nextv.core.stream

/**
 * Écrans d'attente de fournisseurs déjà vus (« Cette chaîne est momentanément indisponible »), pour les reconnaître tout de
 * suite sur les chaînes suivantes : le premier demande une huitaine de secondes ([StillPicture.CARD_MILLIS]), les autres
 * une ou deux. Un combat ou un match proposé sur une vingtaine de chaînes en montre souvent le même sur la plupart.
 *
 * Un écran est retenu par la place de son texte et de ses dessins (les carrés détaillés de l'image, voir [StillPicture]),
 * jamais par son fond, qui peut bouger. Vu sur deux chaînes sans rapport (Canal+ et DAZN), c'est celui du fournisseur
 * ([isProviders]), et il est gardé sur l'appareil ; vu sur une seule, ou sur DAZN 1 et DAZN 2, il peut être celui de la chaîne
 * elle-même (« Reprise dans quelques instants » entre deux combats).
 *
 * @param saved écrans de fournisseurs gardés les fois précédentes ([onConfirmed]).
 * @param onConfirmed nouvel écran de fournisseur : toute la liste, à garder.
 */
class WaitingCards(saved: Collection<String> = emptyList(), private val onConfirmed: (List<String>) -> Unit = {}) {
    private class Shape(val blocks: BooleanArray, val near: BooleanArray, val count: Int)

    /**
     * [shape] : calculée à la première image comparée. [words] : mots du nom de la chaîne où l'écran a été vu d'abord ; `null` :
     * écran d'un fournisseur.
     */
    private class Card(val id: String, var words: Set<String>?, var shape: Shape? = null)

    private val lock = Any()
    private val cards = ArrayDeque(saved.filter { it.isNotEmpty() }.take(MAX_CARDS).map { Card(it, words = null) })

    /** Un écran de fournisseur est connu : il peut remplacer une chaîne en pleine lecture. */
    val hasProviders: Boolean get() = synchronized(lock) { cards.any { it.words == null } }

    /**
     * Écran déjà vu dont l'image de la chaîne [channel] (son nom) montre le texte aux carrés [blocks] ([columns] par ligne),
     * `null` si aucun. Vu d'abord sur une chaîne sans rapport : c'est celui du fournisseur.
     */
    fun find(blocks: BooleanArray, columns: Int, channel: String): String? {
        val card: Card
        val confirmed = synchronized(lock) {
            val shown = shapeOf(blocks, columns)
            card = cards.firstOrNull { known ->
                val shape = known.shape ?: decode(known.id, blocks.size)?.let { shapeOf(it, columns) }?.also { known.shape = it }
                shape != null && same(shape, shown)
            } ?: return null
            val first = card.words ?: return card.id
            val words = wordsOf(channel)
            if (words.isEmpty() || first.isEmpty() || words.any { it in first }) return card.id
            card.words = null
            cards.filter { it.words == null }.map { it.id }
        }
        onConfirmed(confirmed)
        return card.id
    }

    /** Écran d'attente de la chaîne [channel] : retenu. @return de quoi savoir si deux chaînes montrent le même. */
    fun learn(blocks: BooleanArray, columns: Int, channel: String): String {
        find(blocks, columns, channel)?.let { return it }
        val id = encode(blocks)
        synchronized(lock) {
            cards.addFirst(Card(id, wordsOf(channel), shapeOf(blocks, columns)))
            // Les écrans d'une seule chaîne laissent leur place avant ceux des fournisseurs.
            while (cards.size > MAX_CARDS) cards.removeAt(cards.indexOfLast { it.words != null }.takeIf { it > 0 } ?: cards.lastIndex)
        }
        return id
    }

    /** L'écran [id] est celui d'un fournisseur : vu sur des chaînes sans rapport. */
    fun isProviders(id: String): Boolean = synchronized(lock) { cards.any { it.id == id && it.words == null } }

    /** « DAZN 1 » → dazn : deux chaînes qui ont un mot en commun peuvent montrer le même écran sans qu'il soit du fournisseur. */
    private fun wordsOf(channel: String): Set<String> =
        channel.lowercase().split(NOT_LETTERS).filterTo(HashSet()) { it.length > 1 }

    private fun shapeOf(blocks: BooleanArray, columns: Int): Shape {
        val near = BooleanArray(blocks.size)
        val rows = blocks.size / columns
        for (index in blocks.indices) {
            if (!blocks[index]) continue
            val row = index / columns
            val column = index % columns
            for (y in (row - 1).coerceAtLeast(0)..(row + 1).coerceAtMost(rows - 1)) {
                for (x in (column - 1).coerceAtLeast(0)..(column + 1).coerceAtMost(columns - 1)) near[y * columns + x] = true
            }
        }
        return Shape(blocks.copyOf(), near, blocks.count { it })
    }

    /** Même texte aux mêmes places, à un carré près : l'autre qualité de la chaîne ne tombe pas toujours au même point. */
    private fun same(a: Shape, b: Shape): Boolean {
        if (a.count == 0 || b.count == 0 || a.blocks.size != b.blocks.size) return false
        var both = 0
        var any = 0
        var aNearB = 0
        var bNearA = 0
        for (index in a.blocks.indices) {
            val inA = a.blocks[index]
            val inB = b.blocks[index]
            if (inA && inB) both++
            if (inA || inB) any++
            if (inA && b.near[index]) aNearB++
            if (inB && a.near[index]) bNearA++
        }
        return both >= any * MIN_COMMON && aNearB >= a.count * MIN_NEAR && bNearA >= b.count * MIN_NEAR
    }

    private fun encode(blocks: BooleanArray): String = buildString(blocks.size / 4 + 1) {
        for (start in blocks.indices step 4) {
            var digit = 0
            for (offset in 0 until 4) if (start + offset < blocks.size && blocks[start + offset]) digit = digit or (1 shl offset)
            append(HEX[digit])
        }
    }

    private fun decode(text: String, size: Int): BooleanArray? {
        if (text.length != (size + 3) / 4) return null
        val blocks = BooleanArray(size)
        for ((position, char) in text.withIndex()) {
            val digit = HEX.indexOf(char)
            if (digit < 0) return null
            for (offset in 0 until 4) if (position * 4 + offset < size) blocks[position * 4 + offset] = digit and (1 shl offset) != 0
        }
        return blocks
    }

    companion object {
        /** Écrans gardés, les plus récents. */
        const val MAX_CARDS = 6

        /**
         * Part des carrés détaillés communs aux deux images, et part de ceux de l'une à un carré au plus de ceux de l'autre.
         * L'écran d'Atlas en FHD, HD et SD, fond fixe ou mouvant : 0,87 et 0,94 au moins ; plus de mille images de vraie
         * télévision : 0,42 et 0,75 au plus.
         */
        private const val MIN_COMMON = 0.65
        private const val MIN_NEAR = 0.88
        private val NOT_LETTERS = Regex("[^\\p{L}]+")
        private const val HEX = "0123456789abcdef"
    }
}
