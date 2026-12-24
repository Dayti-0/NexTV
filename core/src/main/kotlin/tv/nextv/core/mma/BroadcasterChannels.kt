package tv.nextv.core.mma

import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.football.FootballText

/**
 * Chaînes de la playlist à essayer pour une soirée qu'aucun programme du guide n'annonce, quand son diffuseur est connu
 * ([MmaEvent.broadcasterName], « DAZN »). Le nom de la bonne chaîne change d'une playlist à l'autre (« |FR| DAZN PPV 1 FHD »
 * chez King, « FR:DAZN.Events1.HD » chez Iron, « DAZN FR 14| Venise vs. Sassuolo | Serie A (2026-12-07 18:30:00) » chez
 * Atlas) : toutes les chaînes françaises du diffuseur sont proposées, de la plus probable à la moins probable (demande de
 * l'utilisateur du 24/12/2026).
 */
object BroadcasterChannels {

    /**
     * Chaînes d'une soirée, la plus probable d'abord.
     *
     * @property searched celles où le combat peut être : le lecteur les essaie tout seul quand l'une ne montre rien. Celles dont
     * le nom l'annonce, s'il y en a ; sinon toutes, sauf celles d'une autre compétition.
     * @property announced le nom de la première annonce le combat : c'est elle qui le diffuse.
     */
    class Found<T>(val channels: List<T>, val searched: List<T>, val announced: Boolean)

    /**
     * Chaînes françaises du diffuseur de [event] parmi [channels] : d'abord celle dont le nom annonce le combat, puis celles
     * de ses préliminaires (« DAZN FR 01| Cedric Doumbè vs. Jake Paul : combats préliminaires », ouverte à la place de « DAZN
     * FR 10| Cedric Doumbè vs. Jake Paul » sur la liste d'Atlas du 24/12/2026), celles d'une autre langue qui l'annoncent, les
     * chaînes « événement » (EVENT, PPV), les chaînes ordinaires (« DAZN 1 »), enfin celles d'une autre compétition (« DAZN
     * LALIGA 2 ») ; dans l'ordre de leurs numéros. Une chaîne sans aucun pays (ni dans son nom, ni dans sa catégorie) est
     * gardée, après les françaises du même genre ; celles d'un autre pays sont écartées. Une chaîne sans le nom du diffuseur
     * compte aussi si son nom annonce le combat, ou si elle n'a qu'un numéro dans une catégorie du diffuseur (« EVENT 3 »
     * dans « FR DAZN »).
     *
     * Écartées : celles dont le nom annonce un autre match (« DAZN FR 14| Venise vs. Sassuolo »), ou la pesée, la conférence de
     * presse ou la rediffusion du combat ; et, quand une chaîne l'annonce, celles d'une autre compétition.
     *
     * @param name nom tel que la playlist l'écrit ; [group] : sa catégorie ; [french] : dite française par le rangement.
     */
    fun <T> find(channels: List<T>, event: MmaEvent, name: (T) -> String, group: (T) -> String?, french: (T) -> Boolean): Found<T> {
        val broadcaster = event.broadcasterName?.let(FootballText::fold) ?: return Found(emptyList(), emptyList(), announced = false)
        val reader = Reader(broadcaster, surnames(event))
        val ranked = channels.mapNotNull { channel -> reader.rank(channel, name(channel), group(channel).orEmpty(), french(channel)) }
            .sortedWith(compareBy({ it.kind }, { it.language }, { it.number }))
        val announced = ranked.any { it.kind == ANNOUNCED }
        val kept = if (announced) ranked.filter { it.kind != OTHER_PROGRAMME } else ranked
        return Found(
            channels = kept.map { it.channel },
            searched = kept.filter { if (announced) it.kind <= ANNOUNCED_ABROAD else it.kind != OTHER_PROGRAMME }.map { it.channel },
            announced = announced,
        )
    }

    /** Le nom [name] d'une chaîne annonce le combat principal de [event] : c'est elle qui le diffuse. */
    fun announces(event: MmaEvent, name: String): Boolean = cites(words(FootballText.fold(name)), surnames(event))

    /** Noms de famille du combat principal, sans accents (« paul », « doumbe »). */
    fun surnames(event: MmaEvent): Set<String> =
        event.mainEvent?.fighters.orEmpty().map { FootballText.fold(it.name).substringAfterLast(' ') }.filter { it.isNotEmpty() }.toSet()

    /**
     * Nom de famille le plus long du combat principal, pour chercher dans la base les chaînes qui l'annoncent, avec ou sans
     * accent (« Doumb_ », où `_` remplace n'importe quelle lettre dans un LIKE) ; `null` sans combat principal.
     */
    fun searchPattern(event: MmaEvent): String? = event.mainEvent?.fighters.orEmpty()
        .map { it.name.substringAfterLast(' ') }.maxByOrNull { it.length }?.takeIf { it.isNotEmpty() }
        ?.map { if (it.code < 0x80) it else '_' }?.joinToString("")

    /** Les deux combattants, ou un seul au nom assez long pour ne désigner que lui (« Doumbè », pas « Paul »). */
    private fun cites(words: List<String>, surnames: Set<String>): Boolean =
        surnames.isNotEmpty() && (surnames.all { it in words } || surnames.any { it.length >= DISTINCTIVE_LENGTH && it in words })

    private class Ranked<T>(val channel: T, val kind: Int, val language: Int, val number: Int)

    private class Reader(private val broadcaster: String, private val surnames: Set<String>) {
        private val escaped = Regex.escape(broadcaster)

        /** Numéro ou mot collé au précédent : « DAZN3 », « DAZN.Events1 » (Iron). */
        private val glued = Regex("""\b(?:$escaped(?=[a-z0-9])|(?:events?|ppv|boxing|boxe)(?=[0-9]))""")
        private val numberAfter = Regex("""\b$escaped\b[^0-9]*?([0-9]{1,3})\b""")

        /** Pays écrit après le diffuseur : « DAZN DE 3 », « DAZN 5 (UK) ». */
        private val countryAfter = Regex("""\b$escaped[^a-z0-9]+(?:[0-9]{1,3}[^a-z0-9]+)?([a-z]{2,3})\b""")

        fun <T> rank(channel: T, name: String, group: String, french: Boolean): Ranked<T>? {
            val text = glued.replace(FootballText.fold(name)) { it.value + " " }
            val words = words(text)
            val groupText = FootballText.fold(group)
            val named = broadcaster in words
            val announced = cites(words, surnames)
            if (!named && !announced && !ownsGroup(groupText)) return null
            val language = language(text, words, words(groupText), french)
            if (language == FOREIGN) return null
            val rest = rest(words)
            val kind = when {
                announced && ASIDE.containsMatchIn(text) -> return null
                announced && language != FRENCH -> ANNOUNCED_ABROAD
                announced -> if (PRELIMS.containsMatchIn(text)) PRELIMINARY else ANNOUNCED
                rest.isEmpty() -> ORDINARY
                rest.all { it in EVENT_WORDS } -> EVENT
                named && !OTHER_MATCH.containsMatchIn(text) -> OTHER_PROGRAMME
                else -> return null
            }
            val number = if (named) numberAfter.find(text)?.groupValues?.get(1)?.toIntOrNull() else words.firstNotNullOfOrNull { it.toIntOrNull() }
            // Le diffuseur d'abord : « DAZN FR 01 » avant « PRIME FR 01 » pour les mêmes préliminaires.
            val outside = if (announced && !named) OUTSIDE_BROADCASTER else 0
            return Ranked(channel, kind, language, outside + (number ?: if (kind == OTHER_PROGRAMME) Int.MAX_VALUE else 0))
        }

        /** Catégorie du diffuseur seul (« FR DAZN », « DAZN PPV »), pas une catégorie mêlée (« DAZN DISNEY+ »). */
        private fun ownsGroup(group: String): Boolean = broadcaster in words(group) && rest(words(group)).all { it in EVENT_WORDS }

        /** Ce que le nom dit en plus du diffuseur, du pays, du numéro et de la qualité (« laliga », « event »). */
        private fun rest(words: List<String>): List<String> = words.filter {
            it != broadcaster && it !in FRENCH_WORDS && it !in NOISE && it.toIntOrNull() == null && !QualityParser.isTechnical(it.uppercase())
        }

        /** Langue d'après le nom d'abord (« |FR| », « DAZN DE 3 »), puis la catégorie (« DAZN FRANCE », « DAZN SPAIN »). */
        private fun language(text: String, words: List<String>, group: List<String>, french: Boolean): Int = when {
            words.any { it in FRENCH_WORDS } -> FRENCH
            PREFIX.find(text)?.groupValues?.get(1) in COUNTRY_CODES || countryAfter.find(text)?.groupValues?.get(1) in COUNTRY_CODES -> FOREIGN
            words.any { it in OTHER_COUNTRIES } -> FOREIGN
            group.any { it in FRENCH_WORDS } -> FRENCH
            group.firstOrNull() in COUNTRY_CODES || group.any { it in OTHER_COUNTRIES } -> FOREIGN
            french -> LIKELY_FRENCH
            else -> UNKNOWN
        }
    }

    /** Mots d'un nom sans accents ; « No Event » (créneau libre d'Atlas) n'en dit rien. */
    private fun words(text: String): List<String> = text.replace("no event", " ").split(NON_WORD).filter { it.isNotEmpty() }

    private const val DISTINCTIVE_LENGTH = 6

    private const val ANNOUNCED = 0
    private const val PRELIMINARY = 1

    /** Annoncé par une chaîne qui ne se dit pas française (« LIVE EVENT 01 - 7:30am Paul v Doumbe »). */
    private const val ANNOUNCED_ABROAD = 2
    private const val EVENT = 3
    private const val ORDINARY = 4
    private const val OTHER_PROGRAMME = 5

    private const val FRENCH = 0

    /** Sans pays dans son nom ni sa catégorie, mais dite française par le rangement des chaînes. */
    private const val LIKELY_FRENCH = 1
    private const val UNKNOWN = 2
    private const val FOREIGN = 3

    private const val OUTSIDE_BROADCASTER = 1_000

    /** Combats d'avant la carte principale, dans les langues des chaînes DAZN et Prime Video. */
    private val PRELIMS = Regex("""\b(?:pre-?lim[a-z]*|undercard|avant-combats?)\b""")

    /** Autour du combat, mais pas lui. */
    private val ASIDE = Regex(
        """\b(?:conference|conferencia|conferenza|persconferentie|pressekonferenz|weigh|weigh-?ins?|pesee|pesaje|pesagem|wiegen|workout|""" +
            """entrainement|face-?off|countdown|replay|rediffusion|redif|resume|highlights|docu[a-z]*)\b""",
    )

    /** Autre rencontre écrite dans le nom : « Venise vs. Sassuolo », « Texans @ Eagles ». */
    private val OTHER_MATCH = Regex("""\p{L}.* (?:vs?\.?|@) .*\p{L}""")

    private val NON_WORD = Regex("""[^\p{L}\p{Nd}]+""")

    /** Pays en tête du nom : « DE| », « ES: », « [IT] », « UK - ». */
    private val PREFIX = Regex("""^[^a-z0-9]*([a-z]{2,3})\s*[|:\]\-–]""")

    private val FRENCH_WORDS = setOf("fr", "fra", "france", "francais", "francaise", "francaises", "french", "vf")

    /** Mentions des chaînes de soirées à part. */
    private val EVENT_WORDS = setOf("event", "events", "evenement", "evenements", "ppv", "pay", "per", "view", "boxe", "boxing")

    /** Mots qui ne disent rien du programme (« LIVE ONLY », « LIVE MATCH ONLY », « MULTI AUDIO »). */
    private val NOISE = setOf(
        "live", "only", "match", "matchs", "direct", "en", "uniquement", "tv", "channel", "chaine", "audio", "multi", "backup", "secours",
        "vip", "sport", "sports",
    )

    private val COUNTRY_CODES = setOf(
        "de", "ger", "deu", "es", "esp", "it", "ita", "uk", "gb", "eng", "us", "usa", "pt", "por", "be", "bel", "nl", "ned", "at", "aut",
        "ch", "sui", "ca", "can", "jp", "jpn", "pl", "pol", "br", "bra", "mx", "mex", "ar", "ara", "tr", "tur", "dk", "se", "gr", "ro",
        "bg", "hr", "rs", "al", "ie", "au",
    )

    private val OTHER_COUNTRIES = setOf(
        "uk", "usa", "england", "english", "british", "anglais", "anglaise", "anglaises", "america", "american", "americaines",
        "germany", "german", "deutsch", "deutschland", "allemagne", "allemand", "allemande", "allemandes",
        "spain", "spanish", "espana", "espanol", "espagne", "espagnol", "espagnole", "espagnoles",
        "italy", "italian", "italia", "italiano", "italie", "italienne", "italiennes",
        "portugal", "portuguese", "portugues", "portugais", "portugaise", "portugaises",
        "belgium", "belgian", "belgie", "belgique", "belge", "belges", "netherlands", "nederland", "dutch", "holland", "hollande",
        "austria", "osterreich", "autriche", "swiss", "switzerland", "schweiz", "suisse", "canada", "japan", "japon", "poland", "polska",
        "polonaises", "brazil", "brasil", "bresil", "turkey", "turquie", "arabic", "arabe", "arabes", "latino", "mexico",
    )
}
