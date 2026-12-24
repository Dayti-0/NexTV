package tv.nextv.core.mma

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Galas ajoutés à la main à la section MMA : soirées où combat un nom du MMA, mais qu'aucune source ne donne (la boxe
 * n'est ni dans le calendrier d'ESPN, ni sur Sherdog, ni annoncée par le guide). Affichés même quand le calendrier ne répond
 * pas. Un gala passé disparaît de la liste tout seul ; le retirer d'ici à une version suivante.
 */
object MmaExtraEvents {

    /** Galas ajoutés, dits terminés une fois leur fin estimée passée (leurs résultats ne sont pas connus). */
    fun at(now: Long): List<MmaEvent> = EVENTS.map { if (it.endMillis <= now) it.copy(finished = true) else it }

    private val EVENTS = listOf(paulDoumbe())

    /**
     * Jake Paul – Cédric Doumbè, Dubaï, 24/12/2026. Carte principale à 20:00 et entrée sur le ring vers 23:00 (heure de
     * Paris) : horaires annoncés par DAZN. Préliminaires (l'après-midi) non repris. Palmarès de boxe ; photos de Sherdog.
     */
    private fun paulDoumbe(): MmaEvent {
        val start = paris("2026-12-24 20:00")
        return MmaEvent(
            id = "extra-paul-doumbe",
            promotion = MmaPromotion.BOXING,
            name = "Paul vs. Doumbè",
            startMillis = start,
            mainCardMillis = null,
            fights = listOf(
                fight(
                    "Poids lourds-légers",
                    paris("2026-12-24 23:00"),
                    fighter("Jake Paul", "États-Unis", "us", "12-2", sherdog = "20210507010323_jake.JPG"),
                    fighter("Cédric Doumbè", "France", "fr", "1-0", sherdog = "20240306102923_2bb2421fa5ae3184f1f310ccce9df0d8.PNG"),
                ),
                fight(
                    "Poids super-welters",
                    start,
                    fighter("Chantelle Cameron", "Angleterre", "gb-eng", "23-1"),
                    fighter("Mikaela Mayer", "États-Unis", "us", "22-3"),
                ),
                fight(
                    "Poids lourds",
                    start,
                    fighter("Alistair Overeem", "Pays-Bas", "nl", "0-0", sherdog = "20220325082659_Alistair_Overeem_ff.JPG"),
                    fighter("Errol Zimmerman", "Pays-Bas", "nl", sherdog = "1739992044errolzimmerman.jpeg"),
                ),
                fight(
                    "Poids moyens",
                    start,
                    fighter("Tamm Thibeault", "Canada", "ca", "5-0"),
                    fighter("Melinda Watpool", "Canada", "ca", "9-1"),
                ),
                fight(
                    "Poids légers",
                    start,
                    fighter("Jahmal Harvey", "États-Unis", "us", "5-0"),
                    MmaFighter("Craig Morgan", record = "15-1-1"),
                ),
            ),
            venue = "Coca-Cola Arena, Dubaï",
            broadcaster = "DAZN, en paiement à la séance",
        )
    }

    private fun fight(weightClass: String, startMillis: Long, one: MmaFighter, two: MmaFighter) =
        MmaFight(weightClass, listOf(one, two), startMillis, mainCard = true)

    private fun fighter(name: String, country: String, flag: String, record: String? = null, sherdog: String? = null) = MmaFighter(
        name = name,
        country = country,
        flagUrl = "https://flagcdn.com/w80/$flag.png",
        record = record,
        photo = sherdog?.let { "https://www.sherdog.com/image_crop/200/200/_images/fighter/$it" },
    )

    /** « 2026-12-24 20:00 », heure de Paris. */
    private fun paris(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("Europe/Paris") }.parse(text)!!.time
}
