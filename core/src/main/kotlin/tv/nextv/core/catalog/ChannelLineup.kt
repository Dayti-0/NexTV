package tv.nextv.core.catalog

import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.epg.TntChannels
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import java.text.Normalizer

/**
 * Ordre « rangé » des chaînes en direct (réglage « Rassembler les chaînes »), comme sur une télé : la TNT dans l'ordre
 * des numéros (l'édition régionale de France 3 juste après France 3), puis Canal+, le cinéma, les séries et le
 * divertissement, le sport, la découverte, la jeunesse, la musique, l'info et les radios ; ensuite les chaînes
 * régionales et d'outre-mer, les chaînes « événement » (matchs en direct seulement), les autres chaînes françaises, et enfin les
 * autres pays, dans l'ordre de la playlist.
 *
 * La rubrique d'une chaîne vient, dans l'ordre : de son nom (radios, TNT, Canal+, chaînes connues, chaînes « événement »,
 * programmes connus des services gratuits, « cinéma » ou « film » dans le nom), de la rubrique de la playlist où elle
 * est rangée (séparateur « ▀▄ FR ▀▄ CINEMA ▄▀ » ou « ▀▄ PLUTO TV ▀▄ DOCUMENTAIRE ▄▀▄ » qui la précède dans sa catégorie),
 * du nom de sa catégorie (« FR SPORTS »), puis des mots de son nom (« MYSPORTS 1 »). Dans une rubrique, les chaînes connues d'abord, dans l'ordre d'un
 * bouquet, puis les autres dans l'ordre de la playlist. Les versions d'une chaîne (même clé) restent ensemble.
 */
object ChannelLineup {

    /**
     * Rubriques, dans l'ordre des listes, et nom de la catégorie qui les montre quand les chaînes sont rassemblées
     * ([title] ; il sert aussi à masquer la catégorie : ne pas le changer). [GENERAL] : autres chaînes françaises
     * (chaînes religieuses, chaînes sans rubrique connue) ; [OTHER] : autres pays et séparateurs,
     * qui gardent la catégorie de la playlist.
     */
    enum class Section(val title: String?) {
        TNT("TNT"),
        CANAL("Canal+"),
        CINEMA("Cinéma"),
        SERIES("Séries et divertissement"),
        SPORT("Sport"),
        DECOUVERTE("Découverte"),
        JEUNESSE("Jeunesse"),
        MUSIQUE("Musique"),
        INFO("Info"),
        RADIO("Radios"),
        WEBRADIO(InternetRadios.GROUP),
        REGIONAL("Régions"),
        OUTREMER("Outre-mer"),
        EVENTS("Matchs en direct"),
        GENERAL("Autres chaînes"),
        OTHER(null),
    }

    /**
     * Ce que l'ordre rangé donne à une chaîne : son rang ([lineup]), sa catégorie par thème ([theme], `null` : celle de
     * la playlist) et son nom propre ([name] : « Ciné+ Frisson » pour « FR| CINE FRISSON » ; `null` : celui de la
     * playlist), et si elle est française ([french] : faux pour les autres pays, les séparateurs de la playlist et la
     * catégorie « Autres chaînes », masqués par « Contenus français seulement »).
     */
    data class Arrangement(val lineup: Int, val theme: String?, val name: String?, val french: Boolean = true)

    /**
     * Version des règles de [arrange] : l'augmenter fait recalculer au lancement le rang, la catégorie, le nom et la
     * nationalité des chaînes déjà enregistrées, sans attendre une relecture de la playlist.
     */
    const val VERSION = 10

    /** Place d'une chaîne : sa rubrique, puis son rang dans la rubrique ([UNRANKED] : ordre de la playlist). */
    data class Placement(val section: Section, val rank: Int = UNRANKED) : Comparable<Placement> {
        override fun compareTo(other: Placement): Int =
            compareValuesBy(this, other, { it.section.ordinal }, { it.rank })
    }

    /** Rang des chaînes d'une rubrique qui ne sont pas connues par leur nom : après les autres, dans l'ordre de la playlist. */
    const val UNRANKED = 10_000

    /**
     * Séparateur de la playlist, faux nom de chaîne qui annonce une rubrique (« ▀▄ FR ▀▄▀▄ CINEMA ▄▀▄▀▄ »,
     * « ------▼|FR|-SPORTS-|FR|▼------ », « ##### FRANCE ##### », « ★★★ SPORT ★★★ ») : au moins deux symboles de
     * décoration à la suite, ou une longue suite de tirets, de « = », de « # »…
     */
    fun isSeparator(name: String): Boolean = DECORATION.containsMatchIn(name) || FRAMED.matches(name)

    /**
     * Rang, catégorie par thème et nom propre de chaque chaîne en direct, par place dans la playlist ([Channel.position]).
     * Les clés de version ([Channel.variantKey]) doivent déjà être celles des chaînes rassemblées : les versions d'une
     * chaîne ont la même place, la même catégorie, et restent ensemble.
     */
    fun arrange(channels: List<Channel>): Map<Int, Arrangement> = arrangeTogether(listOf(channels))

    /** Chaînes en direct d'une playlist, dans son ordre, avec les repères que donne l'ensemble de ses catégories. */
    private class Lineup(channels: List<Channel>) {
        val live = channels.filter { it.kind == ContentKind.LIVE }.sortedBy { it.position }
        val names = live.associateWith { namesOf(it) }
        val frenchGroups = frenchGroups(live, names)
        private val sections = playlistSections(live)
        private val families = numberedFamilies(live, names, frenchGroups)

        /** Place de chaque chaîne (par clé) : la meilleure des places de ses versions. */
        val placements: Map<String, Placement> = HashMap<String, Placement>().also { byKey ->
            for (channel in live) {
                val placement = placementOf(channel, names.getValue(channel), frenchGroups, sections[channel.position], families)
                byKey.merge(groupKey(channel), placement) { a, b -> minOf(a, b) }
            }
        }
    }

    /**
     * Comme [arrange], pour des playlists réunies en une seule liste (« King » et « Atlas »), la principale d'abord. Chacune
     * est lue comme si elle était seule (catégories françaises, séparateurs, chaînes « événement »). Une chaîne présente chez
     * plusieurs fournisseurs (même clé, voir [keysIn]) garde la place que lui donne la première playlist qui lui connaît
     * une rubrique : réunir une playlist ne change pas l'ordre des chaînes déjà là. Les places ([Channel.position]) sont uniques
     * d'une playlist à l'autre, celles de la principale d'abord.
     */
    fun arrangeTogether(playlists: List<List<Channel>>): Map<Int, Arrangement> {
        val lineups = playlists.map(::Lineup).filter { it.live.isNotEmpty() }
        if (lineups.isEmpty()) return emptyMap()

        // Place de chaque chaîne, et sa première apparition.
        val byKey = HashMap<String, Placement>()
        val firstPosition = HashMap<String, Int>()
        for (lineup in lineups) {
            for ((key, placement) in lineup.placements) {
                val known = byKey[key]
                if (known == null || (known.section >= Section.GENERAL && placement < known)) byKey[key] = placement
            }
            for (channel in lineup.live) firstPosition.merge(groupKey(channel), channel.position, ::minOf)
        }
        for (lineup in lineups) themeFromNeighbours(lineup.live, lineup.names, lineup.frenchGroups, byKey)
        val ordered = lineups.flatMap { it.live }.sortedWith(
            compareBy<Channel> { byKey.getValue(groupKey(it)) }
                .thenBy { firstPosition.getValue(groupKey(it)) }
                .thenBy { it.position },
        )
        val ranks = HashMap<Int, Int>(ordered.size)
        ordered.forEachIndexed { index, channel -> ranks[channel.position] = index }
        val result = HashMap<Int, Arrangement>(ordered.size)
        for (lineup in lineups) {
            val leftovers = groupsOfLeftovers(lineup.live, byKey)
            for (channel in lineup.live) {
                val section = byKey.getValue(groupKey(channel)).section
                val separator = LiveVariants.isSeparatorKey(channel.variantKey)
                val theme = when {
                    separator -> null
                    // Chaîne sans thème : dans « Autres chaînes » si sa catégorie est presque toute rangée par thème
                    // (« FR TV HD » : KTO, NHK World), sinon elle garde la sienne (« PLUTO TV », « BELGES »).
                    section == Section.GENERAL || section == Section.OTHER ->
                        Section.GENERAL.title.takeIf { channel.groupTitle.orEmpty() in leftovers }
                    else -> section.title
                }
                val names = lineup.names.getValue(channel)
                val name = if (section == Section.OTHER || separator) null else properName(channel, names, radio = section == Section.RADIO)
                // « Autres chaînes » (KTO, Daystar, NHK World…) : masquées aussi par « Contenus français seulement ». Une chaîne
                // française sans thème dans une catégorie gardée telle quelle reste française (« FR: » de « FRANCE VIP », noms
                // sans pays de « FRANCE HD » chez Atlas).
                val french = when (section) {
                    Section.OTHER -> false
                    Section.GENERAL -> theme == null
                    else -> true
                }
                result[channel.position] = Arrangement(ranks.getValue(channel.position), theme, name, french = french)
            }
        }
        return result
    }

    /**
     * Versions d'une même chaîne écrites de plusieurs façons d'une qualité ou d'une catégorie à l'autre, que
     * [LiveVariants.spelling] ne rapproche pas (Iron TV : « FR: BFMTV SD » et « FR: BFM TV HD », « FR: Cine+Frisson HD » et
     * « FR: Cinéfrisson SD », « FR: OCS Max HD » et « FR: OCS SD », « FR: M6 » et « M6 » dans une autre catégorie
     * française) : elles prennent la même clé, celle que portent le plus de versions (à égalité, la première de la
     * playlist). Une chaîne française est reconnue par son numéro TNT, son nom de chaîne connue ou de Canal+, sinon par
     * son nom collé (« 13 Eme Rue » et « 13eme rue ») ; les autres, par leur pays et leur nom collé. Les éditions
     * régionales de France 3 ont déjà la clé de leur antenne. Les radios d'une catégorie de radios ne sont jamais une version
     * d'une chaîne de télé ([separateRadios]).
     */
    fun mergeVersions(channels: List<Channel>): List<Channel> {
        val separated = separateRadios(channels)
        val live = separated.filter { it.kind == ContentKind.LIVE && it.variantKey.isNotEmpty() && !LiveVariants.isSeparatorKey(it.variantKey) }
        if (live.isEmpty()) return separated
        val names = live.associateWith { namesOf(it) }
        val frenchGroups = frenchGroups(live, names)
        // Identité → nombre de versions par clé (dans l'ordre de la playlist).
        val keysOf = HashMap<String, LinkedHashMap<String, Int>>()
        val identityOfKey = HashMap<String, String>()
        for (channel in live) {
            // Radios ajoutées par l'appli (« franceinfo », « BFM Business ») : jamais une version d'une chaîne de télé.
            if (channel.groupTitle in APP_RADIO_GROUPS) continue
            val channelNames = names.getValue(channel)
            if (channelNames.region != null || channelNames.glued.isEmpty()) continue
            // Une clé compte pour une seule identité : celle de sa première version.
            val identity = identityOfKey.getOrPut(channel.variantKey) {
                identity(channelNames, isFrench(channel, channelNames, frenchGroups), channel.variantKey, channelNames.radioGroup)
            }
            keysOf.getOrPut(identity) { LinkedHashMap() }.merge(channel.variantKey, 1, Int::plus)
        }
        val renamed = HashMap<String, String>()
        for (keys in keysOf.values) {
            if (keys.size < 2) continue
            // Le plus grand nombre de versions ; à égalité, la première rencontrée (ordre de la LinkedHashMap).
            val target = keys.entries.maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { keys.keys.indexOf(it.key) }).key
            for (key in keys.keys) if (key != target) renamed[key] = target
        }
        if (renamed.isEmpty()) return separated
        return separated.map { channel ->
            val key = renamed[channel.variantKey]
            if (key != null && channel.kind == ContentKind.LIVE) channel.copy(variantKey = key) else channel
        }
    }

    /**
     * Radios d'une catégorie de radios dont la clé est aussi celle d'une chaîne de télé d'une autre catégorie (Atlas :
     * « NRJ HITS » dans « Radio » et « NRJ HITS HD » dans « FRANCE HD », « BE | Tipik » et « BE | TIPIK ») : la radio prend
     * une clé à elle (« nrj hits radio »), sinon elle serait une version de la chaîne de télé (ouverte à sa place, ou en
     * secours). Les autres clés ne changent pas.
     */
    private fun separateRadios(channels: List<Channel>): List<Channel> {
        val radioKeys = HashSet<String>()
        val televisionKeys = HashSet<String>()
        for (channel in channels) {
            if (channel.kind != ContentKind.LIVE || channel.variantKey.isEmpty() || LiveVariants.isSeparatorKey(channel.variantKey)) continue
            if (channel.groupTitle in APP_RADIO_GROUPS) continue
            if (isRadioGroup(channel.groupTitle)) radioKeys += channel.variantKey else televisionKeys += channel.variantKey
        }
        radioKeys.retainAll(televisionKeys)
        if (radioKeys.isEmpty()) return channels
        return channels.map { channel ->
            if (channel.kind == ContentKind.LIVE && channel.variantKey in radioKeys && isRadioGroup(channel.groupTitle)) {
                channel.copy(variantKey = "${channel.variantKey} $RADIO_KEY_WORD")
            } else {
                channel
            }
        }
    }

    /** Mot ajouté à la clé d'une radio qui porte le nom d'une chaîne de télé ([separateRadios]). */
    private const val RADIO_KEY_WORD = "radio"

    /** Mot ajouté à la clé d'une chaîne de télé qui porte le nom d'une radio d'une autre playlist ([keysIn]). */
    private const val TELEVISION_KEY_WORD = "tele"

    /**
     * Playlists réunies en une seule liste (« King » et « Atlas ») : clés que prennent les chaînes de [other] pour devenir
     * des versions de celles de [main], et ne pas s'afficher deux fois. Les deux listes ont déjà leurs propres versions
     * rassemblées ([mergeVersions]). Celles de [main] ne changent jamais de clé (favoris, chaînes récentes, ordre des listes).
     *
     * Une chaîne est la même si elle a la même clé, la même identité ([identity] : « FR| TURBO » et « TURBO » dans une
     * catégorie française, « FR: BFMTV » et « FR| BFM TV »), ou un nom qui ne diffère que par « TV » ([LiveVariants.unify]).
     * Une radio n'est jamais la chaîne de télé du même nom : celle des deux qui est dans [other] prend alors une clé à elle.
     *
     * @return clé de [other] → clé à prendre ; les clés qui ne changent pas n'y sont pas.
     */
    fun keysIn(main: List<Channel>, other: List<Channel>): Map<String, String> {
        val known = Keys(main)
        val added = Keys(other)
        if (known.first.isEmpty() || added.first.isEmpty()) return emptyMap()
        val byIdentity = HashMap<String, String>()
        val withoutTv = HashMap<String, String>()
        for ((key, owner) in known.first) {
            owner.identity?.let { byIdentity.putIfAbsent(it, key) }
            LiveVariants.withoutGeneric(key)?.let { withoutTv.putIfAbsent(it, key) }
        }
        val result = HashMap<String, String>()
        for ((key, owner) in added.first) {
            fun sameKind(target: String?): String? = target?.takeIf { known.first[it]?.radio == owner.radio }
            val target = sameKind(key)
                ?: owner.identity?.let(byIdentity::get)
                // Radio qui a une clé à elle dans la playlist principale, à côté de la chaîne de télé du même nom.
                ?: sameKind("$key $RADIO_KEY_WORD").takeIf { owner.radio }
                ?: sameKind(withoutTv[key])
                ?: LiveVariants.withoutGeneric(key)?.let { sameKind(it) ?: sameKind(withoutTv[it]) }
                ?: if (key in known.first) "$key ${if (owner.radio) RADIO_KEY_WORD else TELEVISION_KEY_WORD}" else key
            if (target != key) result[key] = target
        }
        return result
    }

    /** Clés de version d'une playlist, chacune décrite par sa première chaîne ([keysIn]). */
    private class Keys(channels: List<Channel>) {
        class Owner(val identity: String?, val radio: Boolean)

        val first = LinkedHashMap<String, Owner>()

        init {
            val live = channels.filter { it.kind == ContentKind.LIVE && it.variantKey.isNotEmpty() && !LiveVariants.isSeparatorKey(it.variantKey) }
                .sortedBy { it.position }
            val names = live.associateWith { namesOf(it) }
            val frenchGroups = frenchGroups(live, names)
            for (channel in live) {
                if (channel.variantKey in first) continue
                val channelNames = names.getValue(channel)
                val app = channel.groupTitle in APP_RADIO_GROUPS
                val radio = app || channelNames.radioGroup || isRadio(channelNames)
                val region = channelNames.region
                first[channel.variantKey] = Owner(
                    identity = when {
                        channelNames.glued.isEmpty() -> null
                        // Édition régionale de France 3 : son antenne (« fr france 3 alpes » chez King, « france 3 alpes » chez Atlas).
                        region != null -> "france 3:${region.key}"
                        // Radio : ajoutée par l'appli (« RTL2 ») ou celle du fournisseur (« FR | RTL2 »), avec ou sans « FM » ; le mot
                        // ajouté à sa clé par [separateRadios] ne compte pas.
                        radio -> identity(
                            channelNames,
                            app || isFrench(channel, channelNames, frenchGroups),
                            channel.variantKey.removeSuffix(" $RADIO_KEY_WORD"),
                            radioGroup = true,
                        ).removeSuffix("fm")
                        else -> identity(channelNames, isFrench(channel, channelNames, frenchGroups), channel.variantKey)
                    },
                    radio = radio,
                )
            }
        }
    }

    /**
     * Catégorie de radios de la playlist (« Radio », « FR RADIOS », « WEBRADIOS ») : toutes ses chaînes sont des radios,
     * même sans « radio » ni « FM » dans leur nom (Atlas : « FR | France Info », « FR | Europe 1 », « NRJ HITS »). Une
     * catégorie de télés et de radios (« TV & RADIO ») n'en est pas une.
     */
    fun isRadioGroup(groupTitle: String?): Boolean {
        if (groupTitle.isNullOrBlank()) return false
        val words = words(groupTitle)
        return words.any { it in RADIO_GROUP_WORDS } && words.none { it in TELEVISION_WORDS }
    }

    /**
     * Catégorie dont les chaînes peuvent être des radios : une catégorie de radios ([isRadioGroup]), ou aucune (les radios
     * de King n'ont pas de catégorie). Un nom « ICI » y est celui d'une radio (ex-France Bleu), jamais l'édition
     * régionale de France 3 du même nom.
     */
    fun mayHoldRadios(groupTitle: String?): Boolean = groupTitle.isNullOrBlank() || isRadioGroup(groupTitle)

    /** Écritures du nom d'une chaîne, selon sa catégorie (radios). */
    private fun namesOf(channel: Channel) = Names(channel.name, isRadioGroup(channel.groupTitle), mayHoldRadios(channel.groupTitle))

    /**
     * Chaîne française : pays français en tête du nom ; sans pays, dans une catégorie française, ou connue par son nom
     * (« beIN Sports 1 » dans « Sport », « BFM TV » dans « NEWS »).
     */
    private fun isFrench(channel: Channel, names: Names, frenchGroups: Set<String>): Boolean = when (val prefix = names.prefix) {
        null -> channel.groupTitle.orEmpty() in frenchGroups || names.tnt != null || names.known != null || names.glued.startsWith(CANAL_PLUS)
        else -> prefix in FRENCH_CODES
    }

    /**
     * Identité d'une chaîne enregistrée sous une clé de version ([Channel.variantKey], « fr ocs max ») : la même pour
     * toutes les clés que [mergeVersions] rassemble (« fr ocs »). Sert à retrouver les favoris d'une ancienne clé.
     */
    fun keyIdentity(variantKey: String): String? {
        if (variantKey.isEmpty() || LiveVariants.isSeparatorKey(variantKey)) return null
        val first = variantKey.substringBefore(' ')
        val french = first.uppercase() in FRENCH_CODES
        val name = if (french) "FR: " + variantKey.substringAfter(' ') else variantKey
        val names = Names(name)
        if (names.region != null || names.glued.isEmpty()) return null
        val known = names.tnt != null || names.known != null || names.glued.startsWith(CANAL_PLUS)
        return identity(names, french || known, variantKey)
    }

    /**
     * Identité d'une chaîne : numéro TNT, chaîne connue ou Canal+ (nom sans parenthèses), sinon sa clé sans espaces (les
     * parenthèses comptent : « DRAGON BALL KAI (SAGA BOUBOU) » n'est pas « … (SAGA FREEZER/CELL) »). Une radio n'est
     * jamais la chaîne de télé du même nom.
     */
    private fun identity(names: Names, french: Boolean, variantKey: String, radioGroup: Boolean = false): String {
        val radio = if (radioGroup || isRadio(names)) "radio:" else ""
        val first = variantKey.substringBefore(' ')
        val withoutCountry = if (first.uppercase() in FRENCH_CODES) variantKey.substringAfter(' ') else variantKey
        val glued = EpgImporter.normalizeName(withoutCountry)
        if (!french) return "$radio${names.prefix.orEmpty()}:$glued"
        if (radio.isEmpty()) {
            names.tnt?.let { return "tnt:$it" }
            names.known?.let { return "fr:${KNOWN_NAMES.getValue(it)}" }
            CANAL_NAMES[names.glued]?.let { return "fr:$it" }
        }
        return "${radio}fr:$glued"
    }

    /** Catégories des radios ajoutées par l'appli. */
    private val APP_RADIO_GROUPS = setOf(InternetRadios.GROUP, InternetRadios.FORMER_GROUP, InternetRadios.FRENCH_GROUP)

    /** Rang de chaque chaîne en direct dans l'ordre rangé, par place dans la playlist (voir [arrange]). */
    fun compute(channels: List<Channel>): Map<Int, Int> = arrange(channels).mapValues { it.value.lineup }

    /**
     * Catégories de la playlist dont les chaînes sont pour la plupart rangées par thème : celles qui restent (« Autres
     * chaînes ») ne justifient pas de garder la catégorie pour elles.
     */
    private fun groupsOfLeftovers(live: List<Channel>, byKey: Map<String, Placement>): Set<String> {
        val all = HashMap<String, Int>()
        val themed = HashMap<String, Int>()
        for (channel in live) {
            if (LiveVariants.isSeparatorKey(channel.variantKey)) continue
            val section = byKey.getValue(groupKey(channel)).section
            val group = channel.groupTitle.orEmpty()
            all.merge(group, 1, Int::plus)
            if (section != Section.GENERAL && section != Section.OTHER) themed.merge(group, 1, Int::plus)
        }
        return all.filter { (group, count) -> (themed[group] ?: 0) * 2 >= count }.keys
    }

    /**
     * Nom propre d'une chaîne française : celui de la chaîne connue (« Canal+ Cinéma(s) », « France 3 Alpes »), sinon le
     * nom de la playlist sans le pays (« FR| TURBO 24/24 » → « TURBO 24/24 »).
     */
    private fun properName(channel: Channel, names: Names, radio: Boolean = false): String? {
        if (radio) InternetRadios.properName(channel.title)?.let { return it }
        names.region?.let { return "France 3 ${it.label}" }
        names.tnt?.let { number -> TNT_NAMES[number]?.let { return it } }
        names.known?.let { return KNOWN_NAMES.getValue(it) }
        CANAL_NAMES[names.glued]?.let { return it }
        val title = channel.title
        val prefix = COUNTRY_PREFIX.find(title)
            ?.takeIf { countryOf(it).uppercase() in FRENCH_CODES || isOverseasGroup(channel.groupTitle) }
        val withoutCountry = prefix?.let { title.substring(it.range.last + 1).trim() }?.ifEmpty { null } ?: title
        // Radio inconnue avec des mots en majuscules (« HOTMIXRADIO HITS », « HOTMIXRADIO Dance ») : écriture normale,
        // sigles gardés (« FG »).
        if (radio) return radioCase(withoutCountry)
        // « LIGUE 1+| MATCH 1 » : la barre qui suit le nom du championnat.
        return LEAGUE_BAR.replaceFirst(withoutCountry, "$1 ")
    }

    /**
     * « HOTMIXRADIO HITS » → « Hotmixradio Hits » : seuls les mots tout en majuscules changent ; mots de trois lettres ou
     * moins et mots avec chiffres inchangés.
     */
    private fun radioCase(name: String): String = name.split(' ').joinToString(" ") { word ->
        val shouting = word.any { it.isLetter() } && word.none { it.isLowerCase() }
        if (!shouting || word.length <= 3 || word.any { it.isDigit() }) word else word.lowercase().replaceFirstChar { it.titlecase() }
    }

    /** Rubrique et rang d'une chaîne d'après son seul nom et sa catégorie (sans les rubriques de la playlist). */
    fun placementOf(name: String, groupTitle: String? = null): Placement {
        val channel = Channel(position = 0, name = name, stream = tv.nextv.core.model.StreamDescriptor(""), groupTitle = groupTitle)
        val names = namesOf(channel)
        val french = names.prefix?.let { it in FRENCH_CODES } ?: (groupTitle == null || frenchMarker(groupTitle) || names.tnt != null)
        val frenchGroups = if (french) setOf(groupTitle.orEmpty()) else emptySet()
        return placementOf(channel, names, frenchGroups, null, emptySet())
    }

    private fun groupKey(channel: Channel) = channel.variantKey.ifEmpty { "\u0000${channel.position}" }

    private fun placementOf(
        channel: Channel,
        names: Names,
        frenchGroups: Set<String>,
        section: Section?,
        families: Set<String>,
    ): Placement {
        if (LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name)) return Placement(Section.OTHER)
        // Web radios ajoutées par l'appli : leur propre catégorie, après les radios de la playlist.
        if (channel.groupTitle == InternetRadios.GROUP || channel.groupTitle == InternetRadios.FORMER_GROUP) return Placement(Section.WEBRADIO)
        // Radios françaises ajoutées par l'appli : avec les radios de la playlist.
        if (channel.groupTitle == InternetRadios.FRENCH_GROUP) return Placement(Section.RADIO)
        // Radio : son nom (« RFM RADIO », « NRJ »), ou sa catégorie (« FR | France Info » dans « Radio »).
        val radio = names.radioGroup || isRadio(names)
        // Catégorie d'outre-mer dont les chaînes portent un autre code que « FR » (« CANAL+ CARAIBE », « CR: Martinique
        // 1Ère », « CR: TF1-5h ») : chaînes françaises d'outre-mer.
        if (names.prefix !in FRENCH_CODES && isOverseasGroup(channel.groupTitle)) {
            return if (radio) Placement(Section.RADIO) else Placement(Section.OUTREMER)
        }
        // Sans pays : catégorie française, ou chaîne française connue par son nom (« beIN Sports 1 » dans « Sport »).
        if (!isFrench(channel, names, frenchGroups)) return Placement(Section.OTHER)
        if (radio) return Placement(Section.RADIO)
        // Édition régionale de France 3 : juste après France 3 (une seule reste visible, celle des réglages).
        if (names.region != null) return Placement(Section.TNT, FRANCE_3 * TNT_STEP + 1)
        names.tnt?.let { return Placement(Section.TNT, it * TNT_STEP) }
        if (EVENT_WORDS.containsMatchIn(names.folded)) return Placement(Section.EVENTS)
        names.known?.let { return KNOWN.getValue(it) }
        namedShow(names.glued)?.let { return Placement(it) }
        if (inFamily(channel.variantKey, families)) return Placement(Section.EVENTS)
        if (names.glued.startsWith(CANAL_PLUS) && NOT_METROPOLITAN.none { it in names.glued }) {
            return Placement(Section.CANAL, CANAL_RANKS[names.glued] ?: CANAL_OTHER)
        }
        if (ROUND_THE_CLOCK.containsMatchIn(channel.name)) return Placement(Section.SERIES)
        // « L'EQUIPE CINEMA », « BOUYGUES CINEMA », « MYTIME MOVIE NETWORK » : du cinéma, même sous « DIVERTISSEMENT ».
        if (names.words.any { it in CINEMA_WORDS }) return Placement(Section.CINEMA)
        // BFM locales (BFM Marseille, BFM DICI…) : les BFM nationales sont dans la TNT ou parmi les chaînes connues.
        if (names.glued.startsWith("bfm")) return Placement(Section.REGIONAL)
        section?.let { return Placement(it) }
        groupSection(channel.groupTitle)?.let { return Placement(it) }
        // Autre chaîne d'une famille connue (« TRACE LATINA » comme Trace Urban, « MYZEN NATURE »), ou mots du nom qui
        // disent le thème (« BOX OFFICE DRAMA », « Comédies - Rakuten TV », « HOMICIDE TV ») : playlists sans rubriques.
        nameSection(names)?.let { return Placement(it) }
        familySection(names)?.let { return Placement(it) }
        if (OVERSEAS.any { it in names.glued }) return Placement(Section.OUTREMER)
        // Ni rubrique ni catégorie connues : les mots du nom (« MYSPORTS 1 » dans « SUISSES »).
        groupSection(names.words)?.let { return Placement(it) }
        if ("sport" in names.glued) return Placement(Section.SPORT)
        return Placement(Section.GENERAL)
    }

    /**
     * Rubrique d'une chaîne au nom d'une chaîne connue suivi d'autres mots (« TRACE LATINA », « STINGRAY ICONCERT »,
     * « MYZEN FIT ») : celle de la chaîne connue la plus longue par laquelle il commence (au moins [MIN_FAMILY_NAME]
     * lettres : « action » ne fait pas d'« ACTION TOTALE » une chaîne Action, mais du cinéma quand même).
     */
    private fun familySection(names: Names): Section? {
        val glued = names.glued
        for (length in glued.length downTo MIN_FAMILY_NAME) {
            val start = glued.substring(0, length)
            FAMILY_SECTIONS[start]?.let { return it }
            if (length < glued.length) KNOWN[start]?.let { return it.section.takeIf { section -> section in THEMES } }
        }
        return null
    }

    /** Rubrique désignée par les mots du nom d'une chaîne seulement ([NAME_SECTIONS], [NAME_PARTS]). */
    private fun nameSection(names: Names): Section? {
        NAME_PARTS.firstOrNull { (_, parts) -> parts.any { it in names.glued } }?.let { return it.first }
        return NAME_SECTIONS.firstOrNull { (_, keywords) -> keywords.any { it in names.words } }?.first
    }

    /**
     * Chaînes françaises sans thème (ni nom connu, ni rubrique, ni mot du nom) d'une catégorie rangée par thème comme un
     * bouquet (Atlas : « FRANCE HD », sans séparateurs) : le thème des chaînes qui les entourent dans la catégorie, quand
     * la dernière chaîne rangée avant elles et la première après ont le même (« HOMICIDE TV » entre Crime District et
     * National Geographic : Découverte ; « TV VENDÉE » entre deux télés locales : Régions). Seules les chaînes rangées par
     * leur nom, leur rubrique ou leur catégorie servent de repère ; un séparateur interrompt la suite.
     */
    private fun themeFromNeighbours(
        live: List<Channel>,
        names: Map<Channel, Names>,
        frenchGroups: Set<String>,
        byKey: MutableMap<String, Placement>,
    ) {
        // Chaînes de chaque catégorie française, dans l'ordre de la playlist.
        val byGroup = LinkedHashMap<String, MutableList<Channel>>()
        for (channel in live) {
            val group = channel.groupTitle.orEmpty()
            if (group in frenchGroups) byGroup.getOrPut(group) { ArrayList() } += channel
        }
        val inferred = HashMap<String, Placement>()
        for (channels in byGroup.values) {
            // Thème de repère de chaque chaîne de la catégorie (`null` : aucun, séparateur : SEPARATOR_MARK).
            val marks = channels.map { channel ->
                when {
                    LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name) -> SEPARATOR_MARK
                    names.getValue(channel).region != null -> Section.REGIONAL
                    else -> byKey.getValue(groupKey(channel)).section.takeIf { it in THEMES }
                }
            }
            var previous: Section? = null
            var start = -1
            for (index in channels.indices) {
                val mark = marks[index]
                if (mark == null) {
                    if (start < 0) start = index
                    continue
                }
                if (start >= 0 && mark != SEPARATOR_MARK && mark == previous) {
                    for (between in start until index) {
                        val key = groupKey(channels[between])
                        val placement = byKey.getValue(key)
                        if (placement.section == Section.GENERAL && placement.rank == UNRANKED) {
                            inferred.merge(key, Placement(mark), ::minOf)
                        }
                    }
                }
                previous = mark.takeUnless { it == SEPARATOR_MARK }
                start = -1
            }
        }
        for ((key, placement) in inferred) byKey[key] = placement
    }

    /** Marque d'un séparateur dans [themeFromNeighbours] (rubrique qui n'est jamais un thème). */
    private val SEPARATOR_MARK = Section.OTHER

    /** Rubriques par thème qui peuvent servir de repère ([themeFromNeighbours]) ou venir d'une famille ([familySection]). */
    private val THEMES = setOf(
        Section.CINEMA, Section.SERIES, Section.SPORT, Section.DECOUVERTE, Section.JEUNESSE, Section.MUSIQUE, Section.INFO,
        Section.REGIONAL, Section.OUTREMER,
    )

    /** Lettres que doit compter le nom d'une chaîne connue pour donner sa rubrique aux noms qui commencent par lui. */
    private const val MIN_FAMILY_NAME = 4

    /**
     * Écritures d'un nom utiles au classement, calculées une fois par chaîne. [radioGroup] : chaîne d'une catégorie de
     * radios ([isRadioGroup]) ; [radioNames] : d'une catégorie qui peut contenir des radios ([mayHoldRadios]), où « ICI
     * Alsace » est la radio et non France 3 Alsace.
     */
    private class Names(name: String, val radioGroup: Boolean = false, radioNames: Boolean = false) {
        /** Nom sans la qualité écrite en tête (Atlas : « 4K | [AR] EVENT 2 » → « [AR] EVENT 2 »). */
        private val body: String = QUALITY_TAG.find(name)?.let { name.substring(it.range.last + 1) } ?: name

        /** Pays en tête du nom (« |FR| », « FR: », « [BE] »), en majuscules ; `null` sans pays. */
        val prefix: String? = COUNTRY_PREFIX.find(body)?.let(::countryOf)?.uppercase()?.takeUnless { QualityParser.isTechnical(it) }

        /** Nom sans pays ni mentions de qualité ou de son, sans parenthèses, en minuscules sans accents ni espaces. */
        val glued: String = EpgImporter.normalizeName(BRACKETS.replace(ContentClassifier.cleanTitle(name), " "))

        /** Nom complet en minuscules sans accents (mentions « LIVE ONLY », « PPV » comprises). */
        val folded: String = fold(name)

        /** Mots du nom sans pays, mentions de qualité ni parenthèses, en minuscules sans accents. */
        val words: List<String> = words(BRACKETS.replace(ContentClassifier.cleanTitle(name), " "))

        /** Numéro TNT de la chaîne (« FR| FRANCE 2 FHD » → 2), `null` hors de la TNT. */
        val tnt: Int? = TntChannels.numberOfNormalized(glued)

        /** Chaîne connue ([KNOWN]) : son nom collé, `null` si elle n'en est pas une ([knownName]). */
        val known: String? = knownName(glued)

        /**
         * Édition régionale de France 3 (« FRANCE 3 PARIS IDF » → Paris Île-de-France, « ICI Alsace » d'une catégorie de
         * télés → Alsace), `null` sinon (et toujours pour une radio).
         */
        val region: FranceRegions.Region? = when {
            radioGroup -> null
            FRANCE_3_HINT.containsMatchIn(folded) -> FranceRegions.regionOf(name)
            !radioNames && ICI_HINT.containsMatchIn(folded) -> FranceRegions.regionOfIci(name)
            else -> null
        }
    }

    /**
     * Nom collé d'une chaîne connue : le nom lui-même, ou sans le pays, « TV » ou « la chaîne » écrits après
     * (Atlas : « FRANCE 24 FRANCE », « i24 News FR », « MELODY TV », « AUTOMOTO LA CHAINE ») ; `null` sinon.
     */
    private fun knownName(glued: String): String? {
        if (glued in KNOWN) return glued
        for (suffix in KNOWN_SUFFIXES) {
            if (glued.length <= suffix.length + 1 || !glued.endsWith(suffix)) continue
            val base = glued.substring(0, glued.length - suffix.length)
            if (base in KNOWN) return base
        }
        return null
    }

    /** Mots qui peuvent suivre le nom d'une chaîne connue sans en faire une autre ([knownName]). */
    private val KNOWN_SUFFIXES = listOf("lachaine", "channel", "france", "francais", "french", "tv", "fr", "vf")

    /** Qualité écrite en tête du nom, avant le pays (Atlas : « 4K | [AR] EVENT 2 », « 4K | TF1 »). */
    private val QUALITY_TAG = Regex("""^\s*(?:4K|8K|UHD|FHD|QHD|HD|SD)\s*\|\s*""", RegexOption.IGNORE_CASE)

    /** « ICI » en tête du nom, après un éventuel pays (« ICI Alsace », « FR | Ici Alsace ») : nouveau nom de France 3 régions. */
    private val ICI_HINT = Regex("""(?:^|[\s|:\]])ici\s""")

    /**
     * Catégories françaises sans pays dans le nom des chaînes : celles dont le nom le dit (« FR », « FRANCE »), et celles
     * qui contiennent une chaîne de la TNT écrite sans pays si au moins la moitié de leurs chaînes sans pays sont des
     * chaînes françaises connues (« Généralistes » : TF1, France 2… ; pas « NEWS » ni « 4K UHD » chez Atlas, où BFM TV et
     * TF1 côtoient CNN, Sky et des dizaines d'autres chaînes étrangères sans pays).
     */
    private fun frenchGroups(live: List<Channel>, names: Map<Channel, Names>): Set<String> {
        val groups = HashSet<String>()
        val checked = HashSet<String>()
        for (channel in live) {
            val group = channel.groupTitle.orEmpty()
            if (checked.add(group) && frenchMarker(group)) groups += group
        }
        val unprefixed = HashMap<String, Int>()
        val recognized = HashMap<String, Int>()
        val withTnt = HashSet<String>()
        for (channel in live) {
            val group = channel.groupTitle.orEmpty()
            val channelNames = names.getValue(channel)
            if (group in groups || channelNames.prefix != null || channelNames.glued.isEmpty()) continue
            if (LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name)) continue
            unprefixed.merge(group, 1, Int::plus)
            if (channelNames.tnt != null) withTnt += group
            val french = channelNames.tnt != null || channelNames.known != null || channelNames.region != null ||
                channelNames.glued.startsWith(CANAL_PLUS)
            if (french) recognized.merge(group, 1, Int::plus)
        }
        for (group in withTnt) if ((recognized[group] ?: 0) * 2 >= unprefixed.getValue(group)) groups += group
        return groups
    }

    /** Nom de chaîne qui est celui d'une radio (« |FR| RFM RADIO », « |FR| NRJ ») : même règle que la rubrique Radios. */
    fun isRadioName(name: String): Boolean = isRadio(Names(name))

    /** Radio (« |FR| RFM RADIO », « |FR| SkyRock FM », « |FR| NRJ ») : rubrique Radios, avant tout autre classement. */
    private fun isRadio(names: Names): Boolean =
        names.words.any { it in RADIO_WORDS } || names.glued in RADIOS || names.glued.startsWith("hotmixradio")

    private fun frenchMarker(groupTitle: String): Boolean = words(groupTitle).any { it in FRENCH_WORDS }

    /** Catégorie d'outre-mer (« CANAL+ CARAIBE », « ANTILLES ») d'après les lieux de son nom. */
    private fun isOverseasGroup(groupTitle: String?): Boolean {
        if (groupTitle.isNullOrBlank()) return false
        val folded = fold(groupTitle)
        return OVERSEAS.any { it in folded }
    }

    /**
     * Rubrique de la playlist de chaque chaîne : celle du dernier séparateur qui la précède dans sa catégorie, s'il
     * annonce une rubrique connue (« CINEMA », « JEUNESSE »… ; « PLUTO TV FILMS » n'est pas une rubrique de la
     * playlist, mais celle d'un service à part).
     */
    private fun playlistSections(live: List<Channel>): Map<Int, Section> {
        val current = HashMap<String, Section?>()
        val result = HashMap<Int, Section>()
        for (channel in live) {
            val group = channel.groupTitle.orEmpty()
            if (LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name)) {
                current[group] = separatorSection(channel.name)
                continue
            }
            current[group]?.let { result[channel.position] = it }
        }
        return result
    }

    /**
     * Rubrique annoncée par un séparateur : tous ses mots connus (hors pays et mots passe-partout) désignent la même
     * rubrique (« ▀▄ RAKUTEN ▀▄ CINÉMA (ACTION, DRAME, COMÉDIE) ▄▀▄ » : cinéma ; « ▀▄ BE ▀▄ BE TV ▄▀▄ » : aucune).
     */
    private fun separatorSection(name: String): Section? {
        var found: Section? = null
        for (word in words(name)) {
            if (word in SECTION_NOISE) continue
            val section = SECTION_WORDS[word] ?: continue
            if (found != null && found != section) return null
            found = section
        }
        return found
    }

    /** Rubrique désignée par le nom d'une catégorie (« FR SPORTS », « FR | CINEMA », « JEUNESSE »). */
    private fun groupSection(groupTitle: String?): Section? {
        if (groupTitle.isNullOrBlank()) return null
        return groupSection(words(groupTitle))
    }

    /** Rubrique désignée par l'un des mots donnés (nom d'une catégorie ou d'une chaîne). */
    private fun groupSection(words: Collection<String>): Section? {
        if (words.isEmpty()) return null
        return GROUP_SECTIONS.firstOrNull { (_, keywords) -> keywords.any { it in words } }?.first
    }

    /**
     * Familles de chaînes « événement » numérotées : au moins [MIN_FAMILY] chaînes françaises au même nom suivi d'un
     * numéro (« EUROSPORT 360 1 » à « 26 », « LNB TV 1 » à « 10 »). Les numéros au-delà de 99 n'en font pas partie
     * (« CANAL+ SPORT 360 » n'est pas la 360e « CANAL+ SPORT »).
     */
    private fun numberedFamilies(live: List<Channel>, names: Map<Channel, Names>, frenchGroups: Set<String>): Set<String> {
        val numbers = HashMap<String, MutableSet<Int>>()
        for (channel in live) {
            val prefix = names.getValue(channel).prefix
            val french = if (prefix == null) channel.groupTitle.orEmpty() in frenchGroups else prefix in FRENCH_CODES
            if (!french) continue
            val key = channel.variantKey
            val number = key.substringAfterLast(' ', "").toIntOrNull() ?: continue
            if (number > MAX_FAMILY_NUMBER) continue
            numbers.getOrPut(familyOf(key)) { HashSet() } += number
        }
        return numbers.filterValues { it.size >= MIN_FAMILY }.keys
    }

    private fun familyOf(variantKey: String): String = variantKey.substringBeforeLast(' ', "")

    /** Chaîne d'une famille numérotée : son numéro (jusqu'à 99) suit le nom de la famille. */
    private fun inFamily(variantKey: String, families: Set<String>): Boolean {
        val number = variantKey.substringAfterLast(' ', "").toIntOrNull() ?: return false
        return number <= MAX_FAMILY_NUMBER && familyOf(variantKey) in families
    }

    private fun words(text: String): List<String> = fold(text).split(NON_WORD).filter { it.isNotEmpty() }

    private fun fold(text: String): String {
        val lower = text.lowercase()
        return if (lower.all { it.code < 0x80 }) lower else MARKS.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
    }

    private const val TNT_STEP = 10
    private const val FRANCE_3 = 3

    /** « France 3 », « France3 », « F3 » dans un nom : seule une telle chaîne peut être une édition régionale. */
    private val FRANCE_3_HINT = Regex("""france\s*3|\bf3\b""")

    /** Début du nom des chaînes Canal+ (« canalplus… » : « + » écrit « plus »). */
    private const val CANAL_PLUS = "canalplus"
    private const val CANAL_OTHER = 50

    /** Chaînes Canal+ dans leur ordre, avec leur nom (les autres viennent ensuite, dans l'ordre de la playlist). */
    private val CANAL_CHANNELS: List<Pair<String, List<String>>> = listOf(
        "Canal+" to listOf("canalplus"),
        "Canal+ Cinéma(s)" to listOf("canalpluscinema", "canalpluscinemas"),
        "Canal+ Sport" to listOf("canalplussport"),
        "Canal+ Foot" to listOf("canalplusfoot"),
        "Canal+ Sport 360" to listOf("canalplussport360"),
        "Canal+ Grand Écran" to listOf("canalplusgrandecran"),
        "Canal+ Box Office" to listOf("canalplusboxoffice"),
        "Canal+ Séries" to listOf("canalplusseries"),
        "Canal+ Kids" to listOf("canalpluskids"),
        "Canal+ Docs" to listOf("canalplusdocs", "canalplusdocumentaires"),
        "Canal+ Premier League" to listOf("canalpluspremierleague"),
        "Canal+ Ligue 1" to listOf("canalplusligue1"),
        "Canal+ Événement" to listOf("canalplusevenement"),
    )

    private val CANAL_RANKS: Map<String, Int> =
        CANAL_CHANNELS.flatMapIndexed { rank, (_, names) -> names.map { it to rank } }.toMap()

    private val CANAL_NAMES: Map<String, String> =
        CANAL_CHANNELS.flatMap { (title, names) -> names.map { it to title } }.toMap()

    /** Nom des chaînes de la TNT, par numéro. */
    private val TNT_NAMES: Map<Int, String> = mapOf(
        1 to "TF1", 2 to "France 2", 3 to "France 3", 4 to "France 4", 5 to "France 5", 6 to "M6", 7 to "Arte", 8 to "LCP",
        9 to "W9", 10 to "TMC", 11 to "TFX", 12 to "Gulli", 13 to "BFMTV", 14 to "CNews", 15 to "LCI", 16 to "franceinfo",
        17 to "CStar", 18 to "T18", 19 to "Novo19", 20 to "TF1 Séries Films", 21 to "L'Équipe", 22 to "6ter", 23 to "RMC Story",
        24 to "RMC Découverte", 25 to "RMC Life",
    )

    /** Lieux d'outre-mer dans un nom (« MARTINIQUE 1ERE », « CANAL+ CARAIBES ») : rubrique Outre-mer. */
    private val OVERSEAS = listOf(
        "caraibe", "antille", "martinique", "guadeloupe", "guyane", "reunion", "mayotte", "polynesie", "caledonie", "tahiti",
        "wallis", "miquelon",
    )

    /** Canal+ d'outre-mer ou d'Afrique (« CANAL+ CARAIBES », « CANAL+ AFRIQUE ») : pas le Canal+ de métropole. */
    private val NOT_METROPOLITAN = OVERSEAS + listOf("afrique", "africa", "madagascar", "maurice", "ocean")

    /** Nom de championnat suivi d'une barre (« LIGUE 1+| MATCH 1 ») : la barre devient une espace. */
    private val LEAGUE_BAR = Regex("""^([^|]{1,12}?)\s*\|\s*""")

    /**
     * Pays écrit en tête du nom (« |FR| », « FR: », « [FR] », « FR - », « |C+AF| ») ; pas « LIGUE 1+| » ni « TF1 HD ». Devant
     * un tiret, seulement en majuscules et court (Atlas : « Crime - Rakuten TV » n'est pas un pays « CRIME »).
     */
    private val COUNTRY_PREFIX = Regex("""^\s*(?:[\[(|]?\s*([A-Za-z][A-Za-z0-9+]{1,4})\s*[\])|:]|([A-Z][A-Z0-9+]{1,3})\s[-–]\s)""")

    /** Pays trouvé par [COUNTRY_PREFIX] (l'une ou l'autre écriture). */
    private fun countryOf(found: MatchResult): String = found.groupValues[1].ifEmpty { found.groupValues[2] }

    private val FRENCH_CODES = setOf("FR", "FRA", "VF", "VFF")

    /** Mots qui désignent une catégorie française (« FR TV HD », « PLUTO TV (FRANCE) »). */
    private val FRENCH_WORDS = setOf("fr", "fra", "france", "francais", "francaise", "french", "vf", "vff")

    /**
     * Chaînes « événement » d'après leur nom : un match ou une épreuve en direct seulement, l'écran est noir le reste du
     * temps (« CANAL+ LIVE 1 », « LIGUE 1+ MATCH 3 », « DAZN PPV 2 », « … (LIVE ONLY) », « F1TV ONBOARD 4 »).
     */
    private val EVENT_WORDS = Regex(
        """\b(?:live|direct)\s*(?:only|uniquement)\b|\b(?:event|match)s?\s*only\b|\blive\s*(?:event|match)\b|\bppv\b|""" +
            """\bonboard\b|\bmultiplex\b|\b(?:live|event|evenement|match)\s*\d+\b|""" +
            // Programme du moment écrit dans le nom (Atlas : « DAZN FR 14|  Venise vs. Sassuolo | Serie A (2026-12-07 18:30:00) »,
            // « AFL 01 | No Event »).
            """\bno\s*event\b|\(\d{4}-\d{2}-\d{2}[ t]\d{2}:\d{2}|\bvs\.?\s""",
    )

    /** Au moins ce nombre de chaînes numérotées au même nom : une famille de chaînes « événement ». */
    private const val MIN_FAMILY = 4
    private const val MAX_FAMILY_NUMBER = 99

    /** Chaîne qui diffuse un seul programme en boucle (« TURBO 24/24 », « ZONE INTERDITE 24H/24 ») : divertissement. */
    private val ROUND_THE_CLOCK = Regex("""\b24\s*[hH]?\s*/\s*24\b""")

    /** Mots d'un nom de chaîne qui en font une chaîne de cinéma (« L'EQUIPE CINEMA », « MYTIME MOVIE NETWORK »). */
    private val CINEMA_WORDS = setOf("cinema", "cinemas", "cine", "film", "films", "movie", "movies")

    /** Mots d'un nom de radio (« RFM RADIO », « Vibration FM »). */
    private val RADIO_WORDS = setOf("radio", "fm")

    /** Mots d'une catégorie de radios ([isRadioGroup]). */
    private val RADIO_GROUP_WORDS = setOf("radio", "radios", "webradio", "webradios")

    /** Mots d'une catégorie qui mêle télés et radios (« TV & RADIO ») : pas une catégorie de radios. */
    private val TELEVISION_WORDS = setOf("tv", "tele", "television", "televisions", "chaine", "chaines", "video", "videos")

    /** Radios écrites sans « radio » ni « FM », par nom collé (« |FR| NRJ », « |FR| RTL »). */
    private val RADIOS = setOf("nrj", "rtl", "rtl2", "rmc", "nostalgie", "skyrock", "cheriefm", "funradio", "franceinter", "mouv")

    /**
     * Programmes des services gratuits (Pluto TV, Rakuten TV) rangés par la playlist dans une rubrique qui n'est pas la
     * leur (« LES MARSEILLAIS » ou « ZONE INTERDITE » sous « DOCUMENTAIRE »), par nom collé : leur rubrique.
     */
    private val NAMED_SHOWS: Map<String, Section> = buildMap {
        fun add(section: Section, vararg names: String) = names.forEach { put(it, section) }
        add(
            Section.SERIES, "lesanges", "lesmarseillais", "ungarsunefille", "leszamours", "quiveutgagnerdesmillions", "turbo",
            "zoneinterdite", "teenmom", "catfishtv", "catfish", "ridiculousness", "failarmy", "justepourriregags", "plutotvdating",
            "plutotvreality", "yaquelaveritequicompte", "yaquelaveritequicomptelachaine", "incroyablestransformations", "adjugevendu",
            "lemeilleurdelatvrealite", "motuslachaine", "lemeilleurdarthur",
            // Chaînes d'un seul programme de TF1+, de Samsung TV Plus… (Atlas, sans rubriques).
            "les30histoires", "coeuravif", "palmashow", "rispolicescientifique", "mamansetcelebres", "souslesoleil", "nashville",
            "foudre", "pourtoujoursplusunjour", "chante", "secondechance", "hartleycoeuravif", "ledestindelisa", "lavilladescœursbrises",
            "labatailledescouples", "francoisdamiens", "danseaveclesstars", "labatailledesclans", "lolywood", "angegardien",
            "josephineangegardien", "babyboom", "lesbraceletsrouges", "leomattei", "familledaccueil", "jetepromets", "balthazar",
            "lesplusbellesvacances", "munch", "alicenevers", "supernanny", "sectionderecherches", "noschersvoisins", "icitoutcommence",
            "profilage", "campingparadis", "sam", "demainnousappartient", "plusbellelavie", "unefamilleformidable", "secretstory",
            "inaardivision", "ardivision", "lemeilleurdesjeuxtv", "motus", "famillesenscene", "justpourrire", "justepourrire",
            "peopleareawesome", "pacificblue", "flynncarsonettheoutpost", "znation", "flashpoint", "bluebloods", "walkertexasranger",
            "alertecobra", "starskyethutch", "dianefemmeflic", "lescordier", "jag", "missionimpossible", "macgyver", "mtvcatfish",
            "telefilmsromance", "plutotvpolar", "plutotvbrigadecriminelle",
        )
        add(Section.CINEMA, "taken", "festivaldecannes", "plutotvfrenchcollection")
        add(
            Section.MUSIQUE, "mtvclassics", "lesenfoires", "lesrestosducœur", "plutotvhitsfrance", "plutotvclassichiphop", "vh1plusrock",
            "plutotvlovesongs", "vh1plusclassics", "kpopbycjenm",
        )
        add(
            Section.JEUNESSE, "naruto", "inazumaeleven", "borutonarutonextgen", "lemondedelittleangel", "bouleetbill", "cedric",
            "lemarsupilami", "lesschtroumpfs", "lespyjamasques", "robocarpoli", "crybabiesbff", "milo", "lepetitspirou", "mightyexpress",
            "pocoyo", "garfield", "xilam", "leslapinscretinsinvasion", "mrbeananimated", "charlotteauxfraises", "supertoons", "bobleponge",
            "icarly", "daria", "onepiece", "yugioh", "digimonadventure", "beyblade", "tortuesninja", "angelaanaconda",
            "mesparrainssontmagiques", "breadwinners", "victorious", "zoey101", "mggfast",
        )
        add(
            Section.DECOUVERTE, "faitesentrerlaccuse", "rmcalertesecours", "rmcmystere", "rmcmecanic", "rmcgrandreportages",
            "leffetpapillon", "mieux", "topgear", "vendu", "pecheahautrisque", "plutotvinside", "rmcwow", "forensicfiles",
        )
        add(Section.INFO, "lcp100")
        add(Section.SPORT, "olplay", "fifaplus", "realmadridtv", "wpt")
    }

    /** Programme connu ([NAMED_SHOWS]) : son nom collé, ou sans « TV » ou « la chaîne » écrits après (« NARUTO TV »). */
    private fun namedShow(glued: String): Section? =
        NAMED_SHOWS[glued] ?: SHOW_SUFFIXES.firstNotNullOfOrNull { suffix ->
            if (glued.length > suffix.length + 1 && glued.endsWith(suffix)) NAMED_SHOWS[glued.substring(0, glued.length - suffix.length)] else null
        }

    private val SHOW_SUFFIXES = listOf("lachaine", "tv")

    /**
     * Débuts de nom d'une famille de chaînes qui ne sont pas des chaînes connues ([familySection]) : « TRACE LATINA »,
     * « BBLACK! CLASSIK », « STINGRAY ICONCERT », « MYZEN FIT », « SONY ONE THRILLER », « FILMRISE BINGE ».
     */
    private val FAMILY_SECTIONS: Map<String, Section> = mapOf(
        "trace" to Section.MUSIQUE, "bblack" to Section.MUSIQUE, "stingray" to Section.MUSIQUE, "vevo" to Section.MUSIQUE,
        "clubbing" to Section.MUSIQUE, "myzen" to Section.DECOUVERTE, "sonyone" to Section.SERIES, "filmrise" to Section.SERIES,
    )

    /** Morceaux d'un nom collé qui disent le thème de la chaîne (« BOX OFFICE DRAMA », « Comédies - Rakuten TV », « K-DRAMA+ »). */
    private val NAME_PARTS: List<Pair<Section, Set<String>>> = listOf(
        Section.CINEMA to setOf("boxoffice", "rakutentv", "allocine"),
        Section.SERIES to setOf("drama", "sitcom"),
    )

    /**
     * Mots du nom d'une chaîne qui disent son thème, dans une playlist sans rubriques (« THRILLER FICTION », « HOMICIDE TV »,
     * « MARMITON TV », « CHEVAL TV ») : la première rubrique trouvée dans cet ordre.
     */
    private val NAME_SECTIONS: List<Pair<Section, Set<String>>> = listOf(
        Section.SERIES to setOf(
            "fiction", "fictions", "saga", "novela", "novelas", "telenovela", "telenovelas", "realite", "reality", "telerealite",
            "comedie", "comedies", "comedy", "humour", "rire", "jeux",
        ),
        Section.CINEMA to setOf("action", "thriller", "thrillers", "western", "westerns", "nanar", "trailer", "trailers", "horreur", "horror"),
        Section.DECOUVERTE to setOf(
            "crime", "crimes", "homicide", "enquete", "enquetes", "investigation", "justice", "nature", "planet", "travel", "voyage",
            "voyages", "nautical", "chef", "cuisine", "marmiton", "epicurieux", "luxe", "maison", "sante", "zen", "histoire", "histoires",
            "history", "doc", "wild", "animal", "animals", "science", "sciences", "mystere", "mysteres", "reportage", "reportages",
        ),
        Section.JEUNESSE to setOf("toons", "toon", "junior", "jr", "teen", "teens", "manga", "dessin"),
        Section.MUSIQUE to setOf("trace", "bblack", "clubbing", "stingray", "vevo", "concert", "iconcert", "rap", "rnb", "jazz", "opera"),
        Section.SPORT to setOf("snooker", "billard", "billiard", "poker", "cheval", "equitation", "ski", "surf", "fight", "mma", "catch"),
        Section.INFO to setOf("meteo", "finance", "economie", "bourse", "parlement"),
        Section.REGIONAL to setOf("idf"),
    )

    private val BRACKETS = Regex("""\([^)]*\)?|\[[^\]]*]?""")
    private val NON_WORD = Regex("[^a-z0-9+]+")
    private val MARKS = Regex("\\p{Mn}+")

    /** Décoration d'un séparateur : symboles graphiques à la suite (cadres, blocs, formes, étoiles, flèches), ou tirets… */
    private val DECORATION = Regex("""[─-➿⬀-⯿]{2,}|[«»]{2,}|-{4,}|[=*#~_]{3,}""")

    /** Nom encadré de symboles (« ▼|FR|BASKET LIGUE NATIONAL|FR|▼ ») : un séparateur aussi. */
    private val FRAMED = Regex("""\s*[─-➿⬀-⯿].*[─-➿⬀-⯿]\s*""")

    /** Mots passe-partout d'un séparateur (« ▀▄ FR ▀▄ CHAINES CINEMA HD ▄▀ »). */
    private val SECTION_NOISE = setOf(
        "fr", "fra", "france", "francais", "francaise", "french", "chaine", "chaines", "tv", "les", "des", "et", "de", "la", "le",
        "hd", "fhd", "sd", "uhd", "4k", "vip", "premium", "live",
        // Services gratuits dont la playlist donne les rubriques (« ▀▄ PLUTO TV ▀▄ DOCUMENTAIRE ▄▀▄ »).
        "pluto", "rakuten",
    )

    /** Mots d'un séparateur et rubrique qu'ils annoncent. */
    private val SECTION_WORDS: Map<String, Section> = buildMap {
        fun add(section: Section, vararg words: String) = words.forEach { put(it, section) }
        add(Section.CANAL, "canal+", "canalplus")
        add(Section.CINEMA, "cinema", "cinemas", "cine", "films", "film", "movies", "movie", "box", "office")
        add(Section.SERIES, "divertissement", "divertissements", "series", "serie", "entertainment", "fiction", "fictions")
        add(Section.SPORT, "sport", "sports", "foot", "football")
        add(
            Section.DECOUVERTE, "decouverte", "decouvertes", "documentaire", "documentaires", "docs", "doc", "documentary", "nature",
            "culture", "lifestyle", "deco",
        )
        add(Section.JEUNESSE, "jeunesse", "enfants", "enfant", "kids", "junior", "dessins", "animes")
        add(Section.MUSIQUE, "musique", "musiques", "music", "clips")
        add(Section.INFO, "info", "infos", "information", "informations", "news", "actualite", "actualites")
        add(Section.GENERAL, "generaliste", "generalistes", "tnt", "nationale", "nationales", "spiritualite", "religion")
        add(Section.REGIONAL, "regionales", "regionale", "regional", "regions", "region", "locales", "locale", "local")
        add(Section.OUTREMER, "outre", "mer", "outremer", "dom", "tom", "ultramarines")
    }

    /** Rubrique désignée par un mot du nom d'une catégorie, la première trouvée dans cet ordre. */
    private val GROUP_SECTIONS: List<Pair<Section, Set<String>>> = listOf(
        Section.SPORT to setOf(
            "sport", "sports", "foot", "football", "ligue", "liga", "laliga", "dazn", "bein", "nba", "rugby", "tennis", "f1", "golf",
            "basket", "euroleague", "lnb", "ufc", "wwe", "boxe",
        ),
        Section.JEUNESSE to setOf("jeunesse", "enfant", "enfants", "kids", "cartoon", "cartoons", "anime", "animes", "dessins"),
        Section.MUSIQUE to setOf("musique", "musiques", "music", "clips", "concerts"),
        Section.INFO to setOf("info", "infos", "information", "informations", "news", "actualite", "actualites"),
        Section.DECOUVERTE to setOf("decouverte", "documentaire", "documentaires", "docs", "documentary"),
        Section.CINEMA to setOf("cinema", "cinemas", "cine", "films", "film", "movies", "movie"),
        Section.SERIES to setOf("series", "serie", "divertissement", "entertainment"),
        Section.REGIONAL to setOf("regional", "regionales", "regions", "locales", "local"),
        Section.OUTREMER to setOf("outremer", "dom", "antilles"),
    )

    /** Chaîne française connue hors TNT et Canal+ : sa place, et son nom tel que la chaîne l'écrit. */
    private class Known(val placement: Placement, val title: String)

    /**
     * Chaînes françaises connues hors TNT et Canal+, par nom « collé » (sans pays, qualité ni parenthèses, « + » écrit
     * « plus », « & » écrit « et »), dans l'ordre d'un bouquet.
     */
    private val KNOWN_CHANNELS: Map<String, Known> = buildMap {
        var rank = 0
        fun add(section: Section, title: String, vararg names: String) {
            rank++
            val known = Known(Placement(section, rank), title)
            names.forEach { putIfAbsent(it, known) }
        }
        // Cinéma.
        add(Section.CINEMA, "Ciné+ OCS", "cineplusocs", "cineocs")
        add(Section.CINEMA, "Ciné+ Premier", "cinepluspremier", "cinepremier")
        add(Section.CINEMA, "OCS", "ocs", "ocsmax")
        add(Section.CINEMA, "Ciné+ Frisson", "cineplusfrisson", "cinefrisson")
        add(Section.CINEMA, "Ciné+ Émotion", "cineplusemotion", "cineemotion")
        add(Section.CINEMA, "Ciné+ Family", "cineplusfamily", "cinefamily")
        add(Section.CINEMA, "Ciné+ Famiz", "cineplusfamiz", "cinefamiz")
        add(Section.CINEMA, "Ciné+ Classic", "cineplusclassic", "cineclassic")
        add(Section.CINEMA, "Ciné+ Festival", "cineplusfestival", "cinefestival")
        add(Section.CINEMA, "Ciné+ Club", "cineplusclub", "cineclub")
        add(Section.CINEMA, "OCS City", "ocscity")
        add(Section.CINEMA, "OCS Choc", "ocschoc")
        add(Section.CINEMA, "OCS Géants", "ocsgeants")
        add(Section.CINEMA, "TCM Cinéma", "tcmcinema", "tcm")
        add(Section.CINEMA, "Paramount Channel", "paramountchannel", "paramount", "paramountnetwork")
        add(Section.CINEMA, "Paramount Channel Décalé", "paramountchanneldecale", "paramountdecale")
        add(Section.CINEMA, "Action", "action")
        add(Section.CINEMA, "Polar+", "polarplus", "polar")
        add(Section.CINEMA, "Warner TV", "warnertv", "warnerbrostv", "warnerbros")
        add(Section.CINEMA, "Eurochannel", "eurochannel")
        add(Section.CINEMA, "Émotion'L", "emotionl", "emotionlplus")
        // Séries et divertissement.
        add(Section.SERIES, "Paris Première", "parispremiere")
        add(Section.SERIES, "Téva", "teva")
        add(Section.SERIES, "13e Rue", "13emerue", "13erue", "treiziemerue")
        add(Section.SERIES, "Série Club", "serieclub")
        add(Section.SERIES, "Syfy", "syfy", "scifi")
        add(Section.SERIES, "Comédie+", "comedieplus", "comedie")
        add(Section.SERIES, "Comedy Central", "comedycentral", "comedycentralfrance")
        add(Section.SERIES, "RTL9", "rtl9")
        add(Section.SERIES, "AB1", "ab1")
        add(Section.SERIES, "AB3", "ab3")
        add(Section.SERIES, "TV Breizh", "tvbreizh")
        add(Section.SERIES, "E!", "e", "eentertainment")
        add(Section.SERIES, "Novelas TV", "novelas", "novelastv")
        add(Section.SERIES, "France TV Séries", "francetvseries")
        add(Section.SERIES, "Star Academy", "staracademy")
        add(Section.SERIES, "MCM", "mcm")
        add(Section.SERIES, "NRJ 12", "nrj12")
        add(Section.SERIES, "Bravo", "bravo")
        // Sport.
        add(Section.SPORT, "beIN Sports 1", "beinsports1", "beinsport1")
        add(Section.SPORT, "beIN Sports 2", "beinsports2", "beinsport2")
        add(Section.SPORT, "beIN Sports 3", "beinsports3", "beinsport3")
        add(Section.SPORT, "RMC Sport 1", "rmcsport1")
        add(Section.SPORT, "RMC Sport 2", "rmcsport2")
        add(Section.SPORT, "Eurosport 1", "eurosport1", "eurosport")
        add(Section.SPORT, "Eurosport 2", "eurosport2")
        add(Section.SPORT, "Infosport+", "infosportplus", "infosport")
        add(Section.SPORT, "Ligue 1+", "ligue1pluslachaine", "ligue1plus")
        add(Section.SPORT, "Equidia", "equidia", "equidialive")
        add(Section.SPORT, "Golf+", "golfplus")
        add(Section.SPORT, "Automoto", "automoto")
        add(Section.SPORT, "Sport en France", "sportenfrance", "sportenfr")
        add(Section.SPORT, "Auto Plus", "autoplus")
        // Découverte.
        add(Section.DECOUVERTE, "Planète+", "planeteplus", "planete")
        add(
            Section.DECOUVERTE, "Planète+ Aventure", "planeteplusaventure", "planeteplusae", "planeteplusaventureexperience", "planeteae",
            "planeteaete", "planeteplusaete",
        )
        add(Section.DECOUVERTE, "Planète+ Crime Investigation", "planetepluscrimeinvestigation", "planeteplusci", "planetepluscrime", "planeteci")
        add(Section.DECOUVERTE, "National Geographic", "nationalgeographic", "nationalgeo", "natgeo")
        add(Section.DECOUVERTE, "Nat Geo Wild", "nationalgeographicwild", "nationalgeowild", "natgeowild")
        add(Section.DECOUVERTE, "Discovery Channel", "discoverychannel", "discovery", "discoverych")
        add(Section.DECOUVERTE, "Discovery Investigation", "discoveryinvestigation", "discoveryinvestigations", "investigationdiscovery")
        add(Section.DECOUVERTE, "TLC", "tlc")
        add(Section.DECOUVERTE, "Ushuaïa TV", "ushuaiatv", "ushuaia")
        add(Section.DECOUVERTE, "Histoire TV", "histoiretv", "histoire")
        add(Section.DECOUVERTE, "Toute l'Histoire", "toutelhistoire")
        add(Section.DECOUVERTE, "Science & Vie TV", "scienceetvie", "scienceetvietv", "sciencevie")
        add(Section.DECOUVERTE, "Animaux", "animaux")
        add(Section.DECOUVERTE, "Seasons", "seasons", "season")
        add(Section.DECOUVERTE, "Chasse & Pêche", "chasseetpeche")
        add(Section.DECOUVERTE, "Trek", "trek")
        add(Section.DECOUVERTE, "Museum TV", "museumtv", "museumchannel")
        add(Section.DECOUVERTE, "Museum 4K", "museum")
        add(Section.DECOUVERTE, "Crime District", "crimedistrict")
        add(Section.DECOUVERTE, "Love Nature", "lovenature")
        add(Section.DECOUVERTE, "BBC Earth", "bbcearth", "bbcearthfrance")
        add(Section.DECOUVERTE, "France TV Docs", "francetvdocs", "francedoc", "francedocs")
        add(Section.DECOUVERTE, "ABXplore", "abxplore", "abx")
        add(Section.DECOUVERTE, "BFM Grands Reportages", "bfmgrandsreportages")
        // Jeunesse.
        add(Section.JEUNESSE, "Canal J", "canalj")
        add(Section.JEUNESSE, "TiJi", "tiji")
        add(Section.JEUNESSE, "Piwi+", "piwiplus", "piwi")
        add(Section.JEUNESSE, "Télétoon+", "teletoonplus", "teletoon")
        add(Section.JEUNESSE, "Télétoon+1", "teletoonplus1")
        add(Section.JEUNESSE, "Boomerang", "boomerang", "boomrang")
        add(Section.JEUNESSE, "Boomerang +1", "boomerangplus1")
        add(Section.JEUNESSE, "Cartoon Network", "cartoonnetwork")
        add(Section.JEUNESSE, "Cartoonito", "cartoonito")
        add(Section.JEUNESSE, "Disney Channel", "disneychannel")
        add(Section.JEUNESSE, "Disney Channel +1", "disneychannelplus1")
        add(Section.JEUNESSE, "Disney Junior", "disneyjunior", "disneyjr")
        add(Section.JEUNESSE, "Nickelodeon", "nickelodeon")
        add(Section.JEUNESSE, "Nickelodeon +1", "nickelodeonplus1")
        add(Section.JEUNESSE, "Nickelodeon Junior", "nickelodeonjunior", "nickelodeonjr", "nickjunior", "nickjr")
        add(Section.JEUNESSE, "Nickelodeon Teen", "nickelodeon4teen", "nickelodeonteen", "nickteen", "nick4teen", "nick4teens")
        add(Section.JEUNESSE, "DreamWorks", "dreamworks")
        add(Section.JEUNESSE, "Mangas", "mangas")
        add(Section.JEUNESSE, "Game One", "gameone")
        add(Section.JEUNESSE, "J-One", "jone")
        add(Section.JEUNESSE, "Baby TV", "babytv")
        add(Section.JEUNESSE, "Boing", "boing")
        add(Section.JEUNESSE, "Warner TV Next", "warnertvnext", "toonami")
        add(Section.JEUNESSE, "ADN", "adn")
        add(Section.JEUNESSE, "MGG TV", "mggtv", "mgg")
        add(Section.JEUNESSE, "Gong", "gong")
        // Musique.
        add(Section.MUSIQUE, "M6 Music", "m6music")
        add(Section.MUSIQUE, "MTV", "mtv", "mtvfrance")
        add(Section.MUSIQUE, "MTV Live", "mtvlive")
        add(Section.MUSIQUE, "NRJ Hits", "nrjhits")
        add(Section.MUSIQUE, "CStar Hits", "cstarhits", "cstarhitsfrance")
        add(Section.MUSIQUE, "RFM TV", "rfmtv")
        add(Section.MUSIQUE, "Trace Urban", "traceurban")
        add(Section.MUSIQUE, "MCM Top", "mcmtop")
        add(Section.MUSIQUE, "MCM Pop", "mcmpop")
        add(Section.MUSIQUE, "Mélody", "melody", "telemelody")
        add(Section.MUSIQUE, "Mezzo", "mezzo")
        add(Section.MUSIQUE, "Mezzo Live", "mezzolive")
        add(Section.MUSIQUE, "Djazz", "djazz", "djazztv")
        add(Section.MUSIQUE, "Stingray Classica", "stingrayclassica")
        add(Section.MUSIQUE, "Europe 2 Pop TV", "europe2poptv", "europe2pop")
        add(Section.MUSIQUE, "Bel Air", "belair")
        // Info (les chaînes d'info de la TNT sont dans la TNT).
        add(Section.INFO, "BFM Business", "bfmbusiness")
        add(Section.INFO, "BFM 2", "bfm2", "bfmtv2")
        add(Section.INFO, "CNews Prime", "cnewsprime")
        add(Section.INFO, "France 24", "france24")
        add(Section.INFO, "Euronews", "euronews")
        add(Section.INFO, "i24News", "i24news", "i24")
        add(Section.INFO, "TV5Monde", "tv5monde", "tv5", "tv5mondefbs", "tv5mondefbsm")
        add(Section.INFO, "TV5Monde Info", "tv5news", "tv5mondeinfo", "tv5info")
        add(Section.INFO, "La Chaîne Météo", "lachainemeteo")
        add(Section.INFO, "Le Figaro TV", "lefigarotv", "lefigaro")
        add(Section.INFO, "Europe 1", "europe1", "europe1tv")
        add(Section.INFO, "RMC Talk Info", "rmctalkinfo")
        add(Section.INFO, "B Smart", "bsmart", "bsmarttv", "bsmart4change")
        add(Section.INFO, "CGTN France", "cgtnfrance", "cgtnfrancais")
        add(Section.INFO, "CGTN", "cgtn")
        add(Section.INFO, "Tech&Co", "techetco", "techco", "bfmtechetco")
        // Chaînes locales.
        add(Section.REGIONAL, "TV8 Mont-Blanc", "tv8montblanc")
        add(Section.REGIONAL, "Le Figaro TV Île-de-France", "lefigaroidf", "lefigarotvidf", "figarotvidf", "figaroidf")
        add(Section.REGIONAL, "Monaco Info", "monacoinfo")
        add(Section.REGIONAL, "IDF1", "idf1")
        add(Section.REGIONAL, "TV Monaco", "tvmonaco")
        add(Section.REGIONAL, "TVPI", "tvpi", "tvpibasque")
        add(Section.REGIONAL, "Canal 32", "canal32")
        add(Section.REGIONAL, "Puissance TV", "puissancetv")
        add(Section.REGIONAL, "BFM Paris Île-de-France", "bfmparis", "bfmparisidf", "bfmparisiledefrance")
        add(Section.REGIONAL, "BFM Lyon", "bfmlyon")
        add(Section.REGIONAL, "BFM Marseille Provence", "bfmmarseille", "bfmmarseilleprovence")
        add(Section.REGIONAL, "BFM DICI Haute-Provence", "bfmdicihauteprovence")
        add(Section.REGIONAL, "BFM Nice Côte d'Azur", "bfmnice", "bfmnicecotedazur")
        add(Section.REGIONAL, "BFM DICI Alpes du Sud", "bfmdicialpes", "bfmdicialpesdusud")
        add(Section.REGIONAL, "BFM Toulon Var", "bfmtoulon", "bfmtoulonvar")
        add(Section.REGIONAL, "BFM Grand Lille", "bfmgrandlille", "bfmgrandlilletv")
        add(Section.REGIONAL, "BFM Grand Littoral", "bfmgrandlittoral", "bfmlittoral")
        add(Section.REGIONAL, "BFM Normandie", "bfmnormandie")
        add(Section.REGIONAL, "BFM Alsace", "bfmalsace")
        // Chaînes religieuses : « Autres chaînes » (et jamais le thème des chaînes voisines).
        add(Section.GENERAL, "KTO", "kto", "ktotv")
        add(Section.GENERAL, "Daystar", "daystar", "daystartv")
    }

    private val KNOWN: Map<String, Placement> = KNOWN_CHANNELS.mapValues { it.value.placement }

    private val KNOWN_NAMES: Map<String, String> = KNOWN_CHANNELS.mapValues { it.value.title }
}
