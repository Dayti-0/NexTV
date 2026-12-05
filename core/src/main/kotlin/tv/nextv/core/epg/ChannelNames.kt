package tv.nextv.core.epg

import java.text.Normalizer

/**
 * Rapprochement souple des noms de chaînes de la playlist et du guide, quand les noms exacts
 * diffèrent : « FR| LIGUE 1+ MATCH 05 FHD » et « Ligue 1+ 5 » ont les mêmes mots et les mêmes
 * numéros, à des mentions sans importance près (match, event, multi, backup…).
 */
object ChannelNames {

    /**
     * Mots et noms « collés » déjà calculés : les mêmes milliers de noms (playlist et guides) reviennent pour chacun des
     * six guides, à chaque actualisation. Sur Android, chaque expression régulière réserve de la mémoire native : sans
     * cette mémoire, l'association du guide prenait près de la moitié du processeur de la box (mesuré le 25/11/2026).
     */
    private val tokenCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, Optional>()

    private class Optional(val value: String?)

    private inline fun <T : Any> remembered(cache: java.util.concurrent.ConcurrentHashMap<String, T>, name: String, compute: (String) -> T): T {
        cache[name]?.let { return it }
        if (cache.size > MAX_REMEMBERED) cache.clear()
        return compute(name).also { cache[name] = it }
    }

    private const val MAX_REMEMBERED = 60_000


    /**
     * Mots d'un nom : minuscules sans accents, « + » → « plus », lettres et chiffres séparés, zéros de
     * tête et pluriels retirés, « & » → « et ». Les précisions entre parenthèses ou crochets sont
     * ignorées (« MATCH 4 (1 AUDIO StadiumFX) » : ni « audio », ni son « 1 »), comme « 24/24 ».
     */
    fun tokens(name: String): List<String> = remembered(tokenCache, name) { computeTokens(it) }

    private fun computeTokens(name: String): List<String> {
        // « FHD+ », « HD+ » : mention de qualité, pas le « + » d'un nom (« Canal+ »).
        val withoutDetails = QUALITY_PLUS.replace(ROUND_THE_CLOCK.replace(BRACKETED.replace(name, " "), " "), "$1")
        val spelled = withoutDetails.lowercase().replace("+", " plus ").replace("&", " et ")
        val folded = MARKS.replace(Normalizer.normalize(spelled, Normalizer.Form.NFD), "")
        return folded.split(NON_ALPHANUMERIC)
            .flatMap { it.split(LETTER_DIGIT) }
            .filter { it.isNotEmpty() }
            .map { token ->
                if (token.all(Char::isDigit)) token.trimStart('0').ifEmpty { "0" } else token.removeSuffix("s").ifEmpty { token }
            }
    }

    /**
     * Nom « collé » : les mots à la suite, sans les mots passe-partout ([GENERIC]) et quelle que soit la
     * façon de les couper. « FRANCE INFO TV » et « franceinfo: », « L'EQUIPE » et « La chaine l'Équipe »,
     * « B SMART » et « BSmartTV », « EUROPE 1 » et « Europe 1 TV » donnent le même. Les numéros restent
     * séparés (« France 2 4K » n'est pas « France 24 »).
     *
     * `null` : nom trop court pour être sûr. Une fois ses mots passe-partout retirés, un nom sans numéro
     * doit garder un vrai mot : « LA CHAINE INFO » (« info ») ne désigne pas « Info TV ».
     */
    fun key(name: String): String? = remembered(keyCache, name) { Optional(computeKey(it)) }.value

    private fun computeKey(name: String): String? {
        val all = tokens(CAMEL_CASE.replace(name, " "))
        val words = all.filter { it !in GENERIC }
        val letters = words.sumOf { word -> if (word.all(Char::isDigit)) 0 else word.length }
        val numbered = words.any { word -> word.all(Char::isDigit) }
        val shortened = words.size < all.size
        if (letters < MIN_KEY_LETTERS || (shortened && !numbered && letters < MIN_SHORTENED_LETTERS)) return null
        return words.joinToString("") { word -> if (word.all(Char::isDigit)) "#$word#" else word }
    }

    /**
     * Le nom d'une chaîne contredit-il tous les noms d'une chaîne du guide ([guideNames], identifiant sans domaine
     * compris) ? Oui quand ils n'ont en commun ni numéro, ni vrai mot (un nom de groupe comme « RMC », « Canal+ » ou
     * « beIN » ne suffit pas), et qu'aucun n'est l'autre écrit collé (« CANAL Z » / « CANALZ », « AMI-TV » / « AMITV »).
     * « RMC ALERTE SECOURS FHD » n'est pas « RMC Sport 2 », « DAZN LE MAG (PAS DE MATCH) » n'est pas « RMC Sport 1 » :
     * sert à écarter l'identifiant de guide recopié par erreur par un fournisseur.
     */
    fun contradicts(channelName: String, guideNames: Collection<String>): Boolean {
        val own = identityWords(COUNTRY_TAG.replace(channelName, " "))
        if (own.isEmpty() || guideNames.isEmpty()) return false
        val ownJoined = own.joinToString("")
        // Numéros écrits en chiffres dans le nom : « Game One » ne partage pas le « 1 » de « 01TV » (Tech&Co).
        val ownDigits = tokens(COUNTRY_TAG.replace(channelName, " ")).filter { it.all(Char::isDigit) }.toSet()
        return guideNames.all { guideName ->
            val guide = identityWords(CAMEL_CASE.replace(guideName, " "))
            if (guide.isEmpty()) return@all false
            val guideJoined = guide.joinToString("")
            val shared = own.intersect(guide.toSet())
            val sameWord = shared.any { if (it.all(Char::isDigit)) it in ownDigits else it !in GROUP_WORDS }
            val glued = minOf(ownJoined.length, guideJoined.length) >= 2 && (ownJoined in guideJoined || guideJoined in ownJoined)
            !sameWord && !glued
        }
    }

    /** Mots qui font l'identité d'une chaîne : sans mentions de qualité ni mots passe-partout, numéros écrits en chiffres. */
    private fun identityWords(name: String): List<String> =
        tokens(name).map { NUMBER_WORDS[it] ?: it }.filterNot { it in NOISE || it in GENERIC || it in TECHNICAL }

    /** Pays ou rubrique en tête de nom (« |BE| », « |LIGUE 1| »), pays en fin (« UK ») : rien sur la chaîne elle-même. */
    private val COUNTRY_TAG = Regex("""^\s*\|[^|]{1,24}\||^[\s|\[(]*[A-Z]{2,3}\s*[|:\])]|\b(UK|BE|CH|PT|CA|DE|FR)\s*$""")

    /** Mentions techniques en plus de [NOISE] (« FHD DOLBY DIGITAL », « 4K HDR »). */
    private val TECHNICAL = setOf("dolby", "digital", "atmo", "4", "k", "hdr", "uhd", "resolution", "tre", "haute", "exclu", "pt", "uk", "be", "ch", "ca", "de")

    /** Noms de groupe portés par plusieurs chaînes différentes : en commun, ils ne prouvent rien. */
    private val GROUP_WORDS = setOf(
        "rmc", "canal", "plus", "bein", "sport", "france", "tf1", "m6", "cine", "rts", "voo", "bbc", "dazn", "eurosport",
        "rtl", "tele", "c", "w9", "paramount", "disney", "national", "pluto", "samsung", "rakuten", "planete", "ocs", "multisport",
    )

    private val NUMBER_WORDS = mapOf("un" to "1", "une" to "1", "deux" to "2", "zwei" to "2", "trois" to "3", "drei" to "3", "one" to "1", "two" to "2", "three" to "3", "four" to "4")

    /**
     * Index des chaînes du guide ([names] : identifiant → noms affichés ; [formerNames] : identifiant →
     * autres noms sûrs, comme l'identifiant sans son domaine, qui garde souvent l'ancien nom de la
     * chaîne). [find] rend, dans l'ordre :
     * 1. la chaîne du guide dont tous les mots figurent dans le nom donné, avec exactement les mêmes
     *    numéros et sans autre mot que des mentions sans importance (la plus précise) ;
     * 2. celle qui a le même nom « collé » ([key]), parmi ses noms affichés et ses autres noms ;
     * 3. celle que ce nom désigne sous une autre appellation ([ALIASES] : « TV5 NEWS » → « TV5 Monde Info »).
     *
     * Même nom dans plusieurs pays : la chaîne française. `null` en cas de doute.
     */
    class Index(names: Map<String, List<String>>, formerNames: Map<String, List<String>> = emptyMap()) {
        private val byNumbers: Map<String, List<Pair<Set<String>, String>>> = names
            .flatMap { (id, displayNames) -> displayNames.map { tokens(it).toSet() to id } }
            .filter { (words, _) -> words.any { word -> !word.all(Char::isDigit) } }
            .groupBy { (words, _) -> numbers(words) }

        private val byKey: Map<String, List<String>> = (names.entries + formerNames.entries)
            .flatMap { (id, displayNames) -> displayNames.mapNotNull { name -> key(name)?.let { it to id } } }
            .groupBy({ it.first }) { it.second }
            .mapValues { (_, ids) -> ids.distinct() }

        fun find(name: String): String? = byWords(name) ?: key(name)?.let { key -> byKey(key) ?: ALIASES[key]?.firstNotNullOfOrNull(::byKey) }

        private fun byWords(name: String): String? {
            val words = tokens(name).toSet()
            if (words.isEmpty()) return null
            val candidates = byNumbers[numbers(words)] ?: return null
            val fitting = candidates.filter { (guideWords, _) -> words.containsAll(guideWords) && (words - guideWords).all { it in NOISE } }
            if (fitting.isEmpty()) return null
            val precision = fitting.maxOf { it.first.size }
            return single(fitting.filter { it.first.size == precision }.map { it.second }.distinct())
        }

        private fun byKey(key: String): String? = byKey[key]?.let(::single)

        /** Une seule chaîne, ou la seule française parmi plusieurs (« Canal+ Cinéma » français et suisse). */
        private fun single(ids: List<String>): String? =
            ids.singleOrNull() ?: ids.filter { it.endsWith(".fr", ignoreCase = true) }.singleOrNull()

        private fun numbers(words: Collection<String>) = words.filter { word -> word.all(Char::isDigit) }.sorted().joinToString(",")
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val BRACKETED = Regex("""\([^)]*\)?|\[[^\]]*]?""")
    private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
    private val LETTER_DIGIT = Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])")

    /** « 24/24 », « 24h/24 » : chaînes à thème unique du guide (« Turbo 24/24 »). */
    private val ROUND_THE_CLOCK = Regex("""\b24\s*[hH]?\s*/\s*24\b""")

    private val QUALITY_PLUS = Regex("""(?i)\b((?:F|U)?HD)\+""")

    /** Coupure entre deux mots écrits à la suite (« MotorVision », « BSmartTV », « LaChaineMeteo »). */
    private val CAMEL_CASE = Regex("(?<=[a-z])(?=[A-Z])")

    /** Lettres qu'un nom « collé » doit compter au moins (« LCI », « TF1 »). */
    private const val MIN_KEY_LETTERS = 3

    /** Lettres qu'il doit garder une fois ses mots passe-partout retirés, s'il n'a pas de numéro. */
    private const val MIN_SHORTENED_LETTERS = 5

    /** Mots passe-partout, ajoutés ou omis d'un nom à l'autre sans changer de chaîne. */
    private val GENERIC = setOf("tv", "la", "le", "chaine", "channel", "fr", "hd", "fhd", "sd", "uhd", "hevc")

    /**
     * Mentions ajoutées par les fournisseurs, sans rapport avec l'identité de la chaîne (au singulier,
     * comme [tokens]). « Match du dimanche soir » : l'affiche du dimanche, diffusée par la chaîne
     * principale (« LIGUE 1+| MATCH DU DIMANCHE SOIR » → « Ligue 1+ »).
     */
    private val NOISE = setOf(
        "fr", "hd", "fhd", "sd", "uhd", "hdr", "hevc", "h265", "h264", "fp", "low", "high", "raw", "backup", "bkp",
        "live", "direct", "match", "event", "evenement", "multi", "vf", "vo", "vostfr", "ppv", "exclusive", "exclusif",
        "only", "tv", "channel", "chaine", "la", "officiel", "official", "k", "p", "du", "dimanche", "samedi", "soir",
        "rtbf",
    )

    /**
     * Chaînes que les fournisseurs nomment autrement que le guide : appellation → nom ou identifiant
     * du guide (plusieurs : le premier présent dans le guide). Les noms sont comparés « collés » ([key]).
     */
    private val ALIASES: Map<String, List<String>> = listOf(
        "TV5 News" to listOf("TV5 Monde Info"),
        "TV5 Info" to listOf("TV5 Monde Info"),
        "TV5 Monde News" to listOf("TV5 Monde Info"),
        "TV5 Monde FBS" to listOf("TV5 Monde"),
        "TV5 Monde Style" to listOf("TV5 Style"),
        "Nat Geo" to listOf("National Geographic"),
        "National Geo" to listOf("National Geographic"),
        "National Geographic Wild" to listOf("NatGeoWild", "Nat Geo Wild"),
        "Planete+ CI" to listOf("PlaneteJustice", "Planète+ Crime Investigation"),
        "Planete+ Crime" to listOf("PlaneteJustice", "Planète+ Crime Investigation"),
        "Planete+ A&E" to listOf("PlaneteAction", "Planete+ Aventure"),
        "Planete+ Aventure Experience" to listOf("PlaneteAction", "Planete+ Aventure"),
        "Nickelodeon Jr" to listOf("Nickelodeon Junior"),
        "Nick Junior" to listOf("Nickelodeon Junior"),
        "Nick Teen" to listOf("Nickelodeon4Teen", "Nickelodeon Teen"),
        "TMC Monte Carlo" to listOf("TMC"),
        "Tele Monte Carlo" to listOf("TMC"),
        "LCP Assemblee Nationale" to listOf("LaChaineParlementaire", "LCP"),
        "LCP AN" to listOf("LaChaineParlementaire", "LCP"),
        "LCP Public Senat" to listOf("LaChaineParlementaire", "LCP"),
        "CStar Hits" to listOf("CStar Hits France"),
        // Nouveau nom de CStar Hits France (le guide garde l'ancien).
        "Europe 2 Pop" to listOf("CStar Hits France"),
        "Europe 2 Pop TV" to listOf("CStar Hits France"),
        "Cine+ OCS" to listOf("CinePlusPremier", "OCS"),
        "Ginx Esports" to listOf("Ginx"),
        "ABXplore" to listOf("ABXploreFR", "ABX"),
        "France 3 NOA" to listOf("France 3 Nouvelle Aquitaine"),
        "Les Marseillais" to listOf("LesMarseillais2424"),
        // Ancienne BFM Paris Île-de-France.
        "Le Figaro IDF" to listOf("Le Figaro TV Ile-de-France", "Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"),
        "Le Figaro Ile-de-France" to listOf("Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"),
        // BFM régionales : nom complet de l'antenne dans le guide.
        "BFM Marseille" to listOf("BFM Marseille Provence"),
        "BFM Nice" to listOf("BFM Nice Cote d'Azur"),
        "BFM Toulon" to listOf("BFM Toulon Var"),
        "BFM Dici Alpes" to listOf("BFM DICI Alpes du Sud"),
        // Ciné+ sans son « + ».
        "Cine Family" to listOf("Ciné+ Family"),
        "Cine Festival" to listOf("Ciné+ Festival"),
        "Cine Classic" to listOf("Ciné+ Classic"),
        "Cine Frisson" to listOf("Ciné+ Frisson"),
        "Cine Emotion" to listOf("Ciné+ Emotion"),
        "Cine Premier" to listOf("CinePlusPremier", "OCS"),
        "Cine OCS" to listOf("CinePlusPremier"),
        "Stangray Classica" to listOf("StingrayClassica"),
        "National Geo Wild" to listOf("NatGeoWild", "Nat Geo Wild"),
        "BBC Earth France" to listOf("BBC Earth"),
        "CGTN France" to listOf("CGTN"),
        "TVPI Basque" to listOf("TVPI"),
        "Tele Melody" to listOf("Melody TV"),
        "Myzen Nature" to listOf("My Zen TV"),
        "Trace Urban DOM" to listOf("Trace Urban"),
        "RMC Sport Live 4" to listOf("RMCSport4"),
        // Outre-mer La 1ère, écrite « Première ».
        "Guadeloupe Premiere" to listOf("Guadeloupe 1ère"),
        "Martinique Premiere" to listOf("Martinique 1ère"),
        "Guyane Premiere" to listOf("Guyane 1ère"),
        "Reunion Premiere" to listOf("Reunion 1ère"),
        "Mayotte Premiere" to listOf("Mayotte 1ère"),
        "Polynesie Premiere" to listOf("Polynesie 1ère"),
        "Nouvelle Caledonie Premiere" to listOf("Nouvelle Caledonie 1ère"),
        "Wallis et Futuna Premiere" to listOf("Wallis et Futuna 1ère"),
        "Saint Pierre et Miquelon Premiere" to listOf("Saint Pierre et Miquelon 1ère"),
        // Iron TV : chaînes écrites sans leur « + ».
        "Infosport" to listOf("InfosportPlus", "Infosport+"),
        "Teletoon" to listOf("TeleToonPlus", "TéléToon+"),
        "Nick4teens" to listOf("Nickelodeon4Teen", "Nickelodeon Teen"),
        "Sport en FR" to listOf("Sport en France"),
        "Le Figaro Paris" to listOf("Le Figaro TV Ile-de-France", "Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"),
    ).mapNotNull { (alias, targets) -> key(alias)?.let { it to targets.mapNotNull(::key) } }.toMap()
}
