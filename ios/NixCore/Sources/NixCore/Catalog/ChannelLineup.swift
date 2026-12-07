import Foundation

/// Ordre « rangé » des chaînes en direct, comme sur une télé : la TNT dans l'ordre des numéros, puis Canal+, le cinéma,
/// les séries, le sport, la découverte, la jeunesse, la musique, l'info, les radios, les régions, l'outre-mer, les
/// chaînes « événement », les autres chaînes françaises, puis les autres pays. Reprise de `ChannelLineup` (Android).
public enum ChannelLineup {

    /// Rubriques, dans l'ordre des listes, et nom de la catégorie qui les montre ([title]).
    public enum Section: Int, Comparable, CaseIterable, Sendable {
        case TNT, CANAL, CINEMA, SERIES, SPORT, DECOUVERTE, JEUNESSE, MUSIQUE, INFO, RADIO, WEBRADIO, REGIONAL, OUTREMER, EVENTS, GENERAL, OTHER

        public var title: String? {
            switch self {
            case .TNT: return "TNT"
            case .CANAL: return "Canal+"
            case .CINEMA: return "Cinéma"
            case .SERIES: return "Séries et divertissement"
            case .SPORT: return "Sport"
            case .DECOUVERTE: return "Découverte"
            case .JEUNESSE: return "Jeunesse"
            case .MUSIQUE: return "Musique"
            case .INFO: return "Info"
            case .RADIO: return "Radios"
            case .WEBRADIO: return InternetRadios.GROUP
            case .REGIONAL: return "Régions"
            case .OUTREMER: return "Outre-mer"
            case .EVENTS: return "Matchs en direct"
            case .GENERAL: return "Autres chaînes"
            case .OTHER: return nil
            }
        }

        public static func < (lhs: Section, rhs: Section) -> Bool { lhs.rawValue < rhs.rawValue }
    }

    /// Ce que l'ordre rangé donne à une chaîne : rang, catégorie par thème, nom propre, chaîne française.
    public struct Arrangement: Equatable, Sendable {
        public let lineup: Int
        public let theme: String?
        public let name: String?
        public let french: Bool
    }

    public static let VERSION = 10

    /// Place d'une chaîne : sa rubrique, puis son rang dans la rubrique ([UNRANKED] : ordre de la playlist).
    public struct Placement: Comparable, Equatable, Sendable {
        public let section: Section
        public let rank: Int
        public init(_ section: Section, _ rank: Int = ChannelLineup.UNRANKED) {
            self.section = section
            self.rank = rank
        }
        public static func < (lhs: Placement, rhs: Placement) -> Bool {
            lhs.section != rhs.section ? lhs.section < rhs.section : lhs.rank < rhs.rank
        }
    }

    public static let UNRANKED = 10_000

    /// Séparateur de la playlist, faux nom de chaîne qui annonce une rubrique (« ▀▄ FR ▀▄ CINEMA ▄▀ »).
    public static func isSeparator(_ name: String) -> Bool { DECORATION.containsMatchIn(name) || FRAMED.matches(name) }

    /// Rang, catégorie par thème et nom propre de chaque chaîne en direct, par place dans la playlist.
    public static func arrange(_ channels: [Channel]) -> [Int: Arrangement] {
        let live = channels.filter { $0.kind == .LIVE }.sorted { $0.position < $1.position }
        if live.isEmpty { return [:] }
        let names = live.map { namesOf($0) }
        let frenchGroups = frenchGroups(live, names)
        let sections = playlistSections(live)
        let families = numberedFamilies(live, names, frenchGroups)

        var byKey: [String: Placement] = [:]
        var firstPosition: [String: Int] = [:]
        for (index, channel) in live.enumerated() {
            let placement = placementOf(channel, names[index], frenchGroups, sections[channel.position], families)
            let key = groupKey(channel)
            byKey[key] = byKey[key].map { min($0, placement) } ?? placement
            firstPosition[key] = firstPosition[key].map { min($0, channel.position) } ?? channel.position
        }
        themeFromNeighbours(live, names, frenchGroups, &byKey)
        let indexed = Array(live.enumerated())
        let ordered = indexed.sorted { lhs, rhs in
            let a = lhs.element, b = rhs.element
            let pa = byKey[groupKey(a)]!, pb = byKey[groupKey(b)]!
            if pa != pb { return pa < pb }
            let fa = firstPosition[groupKey(a)]!, fb = firstPosition[groupKey(b)]!
            if fa != fb { return fa < fb }
            return a.position < b.position
        }
        let leftovers = groupsOfLeftovers(live, byKey)
        var result: [Int: Arrangement] = [:]
        result.reserveCapacity(ordered.count)
        for (rank, entry) in ordered.enumerated() {
            let channel = entry.element
            let channelNames = names[entry.offset]
            let section = byKey[groupKey(channel)]!.section
            let separator = LiveVariants.isSeparatorKey(channel.variantKey)
            let theme: String?
            if separator {
                theme = nil
            } else if section == .GENERAL || section == .OTHER {
                theme = leftovers.contains(channel.groupTitle ?? "") ? Section.GENERAL.title : nil
            } else {
                theme = section.title
            }
            let name = (section == .OTHER || separator) ? nil : properName(channel, channelNames, radio: section == .RADIO)
            let french: Bool
            switch section {
            case .OTHER: french = false
            // Chaîne française sans thème dans une catégorie gardée telle quelle : reste française (« FR: » de « FRANCE
            // VIP », noms sans pays de « FRANCE HD » chez Atlas) ; « Autres chaînes » (KTO, NHK World…) : non.
            case .GENERAL: french = theme == nil
            default: french = true
            }
            result[channel.position] = Arrangement(lineup: rank, theme: theme, name: name, french: french)
        }
        return result
    }

    /// Versions d'une même chaîne écrites autrement d'une qualité ou d'une catégorie à l'autre : même clé, celle que
    /// portent le plus de versions (à égalité, la première de la playlist). Les radios d'une catégorie de radios ne sont
    /// jamais une version d'une chaîne de télé ([separateRadios]).
    public static func mergeVersions(_ channels: [Channel]) -> [Channel] {
        let separated = separateRadios(channels)
        let live = separated.filter { $0.kind == .LIVE && !$0.variantKey.isEmpty && !LiveVariants.isSeparatorKey($0.variantKey) }
        if live.isEmpty { return separated }
        let names = live.map { namesOf($0) }
        let frenchGroups = frenchGroups(live, names)
        var keysOf: [String: [(key: String, count: Int)]] = [:]
        var identityOfKey: [String: String] = [:]
        for (index, channel) in live.enumerated() {
            if let group = channel.groupTitle, APP_RADIO_GROUPS.contains(group) { continue }
            let channelNames = names[index]
            if channelNames.region != nil || channelNames.glued.isEmpty { continue }
            let identity: String
            if let known = identityOfKey[channel.variantKey] {
                identity = known
            } else {
                let french = isFrench(channel, channelNames, frenchGroups)
                identity = self.identity(channelNames, french, channel.variantKey, radioGroup: channelNames.radioGroup)
                identityOfKey[channel.variantKey] = identity
            }
            var keys = keysOf[identity] ?? []
            if let at = keys.firstIndex(where: { $0.key == channel.variantKey }) {
                keys[at].count += 1
            } else {
                keys.append((channel.variantKey, 1))
            }
            keysOf[identity] = keys
        }
        var renamed: [String: String] = [:]
        for keys in keysOf.values where keys.count >= 2 {
            var target = keys[0]
            for candidate in keys.dropFirst() where candidate.count > target.count { target = candidate }
            for entry in keys where entry.key != target.key { renamed[entry.key] = target.key }
        }
        if renamed.isEmpty { return separated }
        return separated.map { channel in
            guard let key = renamed[channel.variantKey], channel.kind == .LIVE else { return channel }
            return channel.with { $0.variantKey = key }
        }
    }

    /// Radios d'une catégorie de radios dont la clé est aussi celle d'une chaîne de télé d'une autre catégorie (Atlas :
    /// « NRJ HITS » dans « Radio » et « NRJ HITS HD » dans « FRANCE HD ») : la radio prend une clé à elle (« nrj hits
    /// radio »), sinon elle serait une version de la chaîne de télé. Les autres clés ne changent pas.
    private static func separateRadios(_ channels: [Channel]) -> [Channel] {
        var radioKeys = Set<String>()
        var televisionKeys = Set<String>()
        for channel in channels {
            if channel.kind != .LIVE || channel.variantKey.isEmpty || LiveVariants.isSeparatorKey(channel.variantKey) { continue }
            if let group = channel.groupTitle, APP_RADIO_GROUPS.contains(group) { continue }
            if isRadioGroup(channel.groupTitle) { radioKeys.insert(channel.variantKey) } else { televisionKeys.insert(channel.variantKey) }
        }
        radioKeys.formIntersection(televisionKeys)
        if radioKeys.isEmpty { return channels }
        return channels.map { channel in
            guard channel.kind == .LIVE, radioKeys.contains(channel.variantKey), isRadioGroup(channel.groupTitle) else { return channel }
            return channel.with { $0.variantKey = "\(channel.variantKey) \(RADIO_KEY_WORD)" }
        }
    }

    /// Mot ajouté à la clé d'une radio qui porte le nom d'une chaîne de télé ([separateRadios]).
    private static let RADIO_KEY_WORD = "radio"

    /// Catégorie de radios de la playlist (« Radio », « FR RADIOS », « WEBRADIOS ») : toutes ses chaînes sont des radios,
    /// même sans « radio » ni « FM » dans leur nom (Atlas : « FR | France Info », « NRJ HITS »). Une catégorie de télés et de
    /// radios (« TV & RADIO ») n'en est pas une.
    public static func isRadioGroup(_ groupTitle: String?) -> Bool {
        guard let groupTitle = groupTitle, !groupTitle.isBlank else { return false }
        let words = words(groupTitle)
        return words.contains(where: { RADIO_GROUP_WORDS.contains($0) }) && !words.contains(where: { TELEVISION_WORDS.contains($0) })
    }

    /// Catégorie dont les chaînes peuvent être des radios : une catégorie de radios ([isRadioGroup]), ou aucune (les radios
    /// de King n'ont pas de catégorie). Un nom « ICI » y est celui d'une radio (ex-France Bleu), jamais l'édition régionale
    /// de France 3 du même nom.
    public static func mayHoldRadios(_ groupTitle: String?) -> Bool {
        guard let groupTitle = groupTitle, !groupTitle.isBlank else { return true }
        return isRadioGroup(groupTitle)
    }

    /// Écritures du nom d'une chaîne, selon sa catégorie (radios).
    private static func namesOf(_ channel: Channel) -> Names {
        Names(channel.name, radioGroup: isRadioGroup(channel.groupTitle), radioNames: mayHoldRadios(channel.groupTitle))
    }

    /// Chaîne française : pays français en tête du nom ; sans pays, dans une catégorie française, ou connue par son nom
    /// (« beIN Sports 1 » dans « Sport », « BFM TV » dans « NEWS »).
    private static func isFrench(_ channel: Channel, _ names: Names, _ frenchGroups: Set<String>) -> Bool {
        if let prefix = names.prefix { return FRENCH_CODES.contains(prefix) }
        return frenchGroups.contains(channel.groupTitle ?? "") || names.tnt != nil || names.known != nil || names.glued.hasPrefix(CANAL_PLUS)
    }

    /// Identité d'une chaîne enregistrée sous une clé de version : la même pour toutes les clés que [mergeVersions] rassemble.
    public static func keyIdentity(_ variantKey: String) -> String? {
        if variantKey.isEmpty || LiveVariants.isSeparatorKey(variantKey) { return nil }
        let first = variantKey.substringBefore(" ")
        let french = FRENCH_CODES.contains(first.uppercased())
        let name = french ? "FR: " + variantKey.substringAfter(" ") : variantKey
        let names = Names(name)
        if names.region != nil || names.glued.isEmpty { return nil }
        let known = names.tnt != nil || names.known != nil || names.glued.hasPrefix(CANAL_PLUS)
        return identity(names, french || known, variantKey)
    }

    private static func identity(_ names: Names, _ french: Bool, _ variantKey: String, radioGroup: Bool = false) -> String {
        let radio = radioGroup || isRadio(names) ? "radio:" : ""
        let first = variantKey.substringBefore(" ")
        let withoutCountry = FRENCH_CODES.contains(first.uppercased()) ? variantKey.substringAfter(" ") : variantKey
        let glued = EpgImporter.normalizeName(withoutCountry)
        if !french { return "\(radio)\(names.prefix ?? ""):\(glued)" }
        if radio.isEmpty {
            if let tnt = names.tnt { return "tnt:\(tnt)" }
            if let known = names.known, let title = KNOWN_NAMES[known] { return "fr:\(title)" }
            if let canal = CANAL_NAMES[names.glued] { return "fr:\(canal)" }
        }
        return "\(radio)fr:\(glued)"
    }

    private static let APP_RADIO_GROUPS: Set<String> = [InternetRadios.GROUP, InternetRadios.FORMER_GROUP, InternetRadios.FRENCH_GROUP]

    /// Rang de chaque chaîne en direct dans l'ordre rangé, par place dans la playlist.
    public static func compute(_ channels: [Channel]) -> [Int: Int] { arrange(channels).mapValues { $0.lineup } }

    private static func groupsOfLeftovers(_ live: [Channel], _ byKey: [String: Placement]) -> Set<String> {
        var all: [String: Int] = [:]
        var themed: [String: Int] = [:]
        for channel in live where !LiveVariants.isSeparatorKey(channel.variantKey) {
            let section = byKey[groupKey(channel)]!.section
            let group = channel.groupTitle ?? ""
            all[group, default: 0] += 1
            if section != .GENERAL && section != .OTHER { themed[group, default: 0] += 1 }
        }
        return Set(all.filter { (themed[$0.key] ?? 0) * 2 >= $0.value }.keys)
    }

    private static func properName(_ channel: Channel, _ names: Names, radio: Bool = false) -> String? {
        if radio, let name = InternetRadios.properName(channel.title) { return name }
        if let region = names.region { return "France 3 \(region.label)" }
        if let tnt = names.tnt, let name = TNT_NAMES[tnt] { return name }
        if let known = names.known, let title = KNOWN_NAMES[known] { return title }
        if let canal = CANAL_NAMES[names.glued] { return canal }
        let title = channel.title
        var withoutCountry = title
        if let prefix = COUNTRY_PREFIX.find(title),
           FRENCH_CODES.contains(countryOf(prefix).uppercased()) || isOverseasGroup(channel.groupTitle) {
            let rest = String(title[prefix.range.upperBound...]).trimmedK()
            if !rest.isEmpty { withoutCountry = rest }
        }
        if radio { return radioCase(withoutCountry) }
        return LEAGUE_BAR.replaceFirst(withoutCountry, "$1 ")
    }

    private static func radioCase(_ name: String) -> String {
        name.splitK(" ").map { word in
            let shouting = word.contains(where: { $0.isLetterK }) && !word.contains(where: { $0.isLowerCaseK })
            if !shouting || word.count <= 3 || word.contains(where: { $0.isDigitK }) { return word }
            return word.lowercased().capitalizedFirst()
        }.joined(separator: " ")
    }

    /// Rubrique et rang d'une chaîne d'après son seul nom et sa catégorie.
    public static func placementOf(_ name: String, groupTitle: String? = nil) -> Placement {
        let channel = Channel(position: 0, name: name, stream: StreamDescriptor(""), groupTitle: groupTitle)
        let names = namesOf(channel)
        let french: Bool
        if let prefix = names.prefix {
            french = FRENCH_CODES.contains(prefix)
        } else {
            french = groupTitle == nil || frenchMarker(groupTitle!) || names.tnt != nil
        }
        let frenchGroups: Set<String> = french ? [groupTitle ?? ""] : []
        return placementOf(channel, names, frenchGroups, nil, [])
    }

    private static func groupKey(_ channel: Channel) -> String { channel.variantKey.ifEmpty("\u{0000}\(channel.position)") }

    private static func placementOf(_ channel: Channel, _ names: Names, _ frenchGroups: Set<String>, _ section: Section?, _ families: Set<String>) -> Placement {
        if LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name) { return Placement(.OTHER) }
        if channel.groupTitle == InternetRadios.GROUP || channel.groupTitle == InternetRadios.FORMER_GROUP { return Placement(.WEBRADIO) }
        if channel.groupTitle == InternetRadios.FRENCH_GROUP { return Placement(.RADIO) }
        // Radio : son nom (« RFM RADIO », « NRJ »), ou sa catégorie (« FR | France Info » dans « Radio »).
        let radio = names.radioGroup || isRadio(names)
        if !(names.prefix.map { FRENCH_CODES.contains($0) } ?? false) && isOverseasGroup(channel.groupTitle) {
            return radio ? Placement(.RADIO) : Placement(.OUTREMER)
        }
        if !isFrench(channel, names, frenchGroups) { return Placement(.OTHER) }
        if radio { return Placement(.RADIO) }
        if names.region != nil { return Placement(.TNT, FRANCE_3 * TNT_STEP + 1) }
        if let tnt = names.tnt { return Placement(.TNT, tnt * TNT_STEP) }
        if EVENT_WORDS.containsMatchIn(names.folded) { return Placement(.EVENTS) }
        if let known = names.known, let placement = KNOWN[known] { return placement }
        if let show = namedShow(names.glued) { return Placement(show) }
        if inFamily(channel.variantKey, families) { return Placement(.EVENTS) }
        if names.glued.hasPrefix(CANAL_PLUS) && !NOT_METROPOLITAN.contains(where: { names.glued.contains($0) }) {
            return Placement(.CANAL, CANAL_RANKS[names.glued] ?? CANAL_OTHER)
        }
        if ROUND_THE_CLOCK.containsMatchIn(channel.name) { return Placement(.SERIES) }
        if names.words.contains(where: { CINEMA_WORDS.contains($0) }) { return Placement(.CINEMA) }
        if names.glued.hasPrefix("bfm") { return Placement(.REGIONAL) }
        if let section = section { return Placement(section) }
        if let section = groupSection(channel.groupTitle) { return Placement(section) }
        // Autre chaîne d'une famille connue (« TRACE LATINA » comme Trace Urban, « MYZEN NATURE »), ou mots du nom qui
        // disent le thème (« BOX OFFICE DRAMA », « Comédies - Rakuten TV », « HOMICIDE TV ») : playlists sans rubriques.
        if let section = nameSection(names) { return Placement(section) }
        if let section = familySection(names) { return Placement(section) }
        if OVERSEAS.contains(where: { names.glued.contains($0) }) { return Placement(.OUTREMER) }
        if let section = groupSection(words: names.words) { return Placement(section) }
        if names.glued.contains("sport") { return Placement(.SPORT) }
        return Placement(.GENERAL)
    }

    /// Rubrique d'une chaîne au nom d'une chaîne connue suivi d'autres mots (« TRACE LATINA », « STINGRAY ICONCERT »,
    /// « MYZEN FIT ») : celle de la chaîne connue la plus longue par laquelle il commence (au moins [MIN_FAMILY_NAME]
    /// lettres : « action » ne fait pas d'« ACTION TOTALE » une chaîne Action, mais du cinéma quand même).
    private static func familySection(_ names: Names) -> Section? {
        let letters = Array(names.glued)
        if letters.count < MIN_FAMILY_NAME { return nil }
        for length in stride(from: letters.count, through: MIN_FAMILY_NAME, by: -1) {
            let start = String(letters[0..<length])
            if let section = FAMILY_SECTIONS[start] { return section }
            if length < letters.count, let known = KNOWN[start] { return THEMES.contains(known.section) ? known.section : nil }
        }
        return nil
    }

    /// Rubrique désignée par les mots du nom d'une chaîne seulement ([NAME_SECTIONS], [NAME_PARTS]).
    private static func nameSection(_ names: Names) -> Section? {
        if let found = NAME_PARTS.first(where: { entry in entry.1.contains(where: { names.glued.contains($0) }) }) { return found.0 }
        return NAME_SECTIONS.first(where: { entry in entry.1.contains(where: { names.words.contains($0) }) })?.0
    }

    /// Chaînes françaises sans thème (ni nom connu, ni rubrique, ni mot du nom) d'une catégorie rangée par thème comme un
    /// bouquet (Atlas : « FRANCE HD », sans séparateurs) : le thème des chaînes qui les entourent dans la catégorie, quand
    /// la dernière chaîne rangée avant elles et la première après ont le même (« HOMICIDE TV » entre Crime District et
    /// National Geographic : Découverte). Seules les chaînes rangées par leur nom, leur rubrique ou leur catégorie servent
    /// de repère ; un séparateur interrompt la suite.
    private static func themeFromNeighbours(
        _ live: [Channel],
        _ names: [Names],
        _ frenchGroups: Set<String>,
        _ byKey: inout [String: Placement]
    ) {
        // Chaînes (par place dans `live`) de chaque catégorie française, dans l'ordre de la playlist.
        var order: [String] = []
        var byGroup: [String: [Int]] = [:]
        for (index, channel) in live.enumerated() {
            let group = channel.groupTitle ?? ""
            guard frenchGroups.contains(group) else { continue }
            if byGroup[group] == nil { order.append(group) }
            byGroup[group, default: []].append(index)
        }
        var inferred: [String: Placement] = [:]
        for group in order {
            let members = byGroup[group]!
            // Thème de repère de chaque chaîne de la catégorie (`nil` : aucun, séparateur : SEPARATOR_MARK).
            let marks: [Section?] = members.map { index in
                let channel = live[index]
                if LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name) { return SEPARATOR_MARK }
                if names[index].region != nil { return .REGIONAL }
                let section = byKey[groupKey(channel)]!.section
                return THEMES.contains(section) ? section : nil
            }
            var previous: Section?
            var start = -1
            for position in members.indices {
                guard let mark = marks[position] else {
                    if start < 0 { start = position }
                    continue
                }
                if start >= 0 && mark != SEPARATOR_MARK && mark == previous {
                    for between in start..<position {
                        let key = groupKey(live[members[between]])
                        let placement = byKey[key]!
                        if placement.section == .GENERAL && placement.rank == UNRANKED {
                            let found = Placement(mark)
                            inferred[key] = inferred[key].map { min($0, found) } ?? found
                        }
                    }
                }
                previous = mark == SEPARATOR_MARK ? nil : mark
                start = -1
            }
        }
        for (key, placement) in inferred { byKey[key] = placement }
    }

    /// Marque d'un séparateur dans [themeFromNeighbours] (rubrique qui n'est jamais un thème).
    private static let SEPARATOR_MARK = Section.OTHER

    /// Rubriques par thème qui peuvent servir de repère ([themeFromNeighbours]) ou venir d'une famille ([familySection]).
    private static let THEMES: Set<Section> = [.CINEMA, .SERIES, .SPORT, .DECOUVERTE, .JEUNESSE, .MUSIQUE, .INFO, .REGIONAL, .OUTREMER]

    /// Lettres que doit compter le nom d'une chaîne connue pour donner sa rubrique aux noms qui commencent par lui.
    private static let MIN_FAMILY_NAME = 4

    /// Écritures d'un nom utiles au classement, calculées une fois par chaîne. [radioGroup] : chaîne d'une catégorie de
    /// radios ([isRadioGroup]) ; [radioNames] : d'une catégorie qui peut contenir des radios ([mayHoldRadios]), où « ICI
    /// Alsace » est la radio et non France 3 Alsace.
    private struct Names {
        let radioGroup: Bool
        let prefix: String?
        let glued: String
        let folded: String
        let words: [String]
        let tnt: Int?
        /// Chaîne connue ([KNOWN]) : son nom collé, `nil` si elle n'en est pas une ([knownName]).
        let known: String?
        let region: FranceRegions.Region?

        init(_ name: String, radioGroup: Bool = false, radioNames: Bool = false) {
            self.radioGroup = radioGroup
            // Nom sans la qualité écrite en tête (Atlas : « 4K | [AR] EVENT 2 » → « [AR] EVENT 2 »).
            let body: String
            if let tag = QUALITY_TAG.find(name) { body = String(name[tag.range.upperBound...]) } else { body = name }
            let found = COUNTRY_PREFIX.find(body).map { ChannelLineup.countryOf($0).uppercased() }
            prefix = found.flatMap { QualityParser.isTechnical($0) ? nil : $0 }
            let cleaned = BRACKETS.replace(ContentClassifier.cleanTitle(name), " ")
            glued = EpgImporter.normalizeName(cleaned)
            folded = ChannelLineup.fold(name)
            words = ChannelLineup.words(cleaned)
            tnt = TntChannels.numberOfNormalized(glued)
            known = ChannelLineup.knownName(glued)
            if radioGroup {
                region = nil
            } else if FRANCE_3_HINT.containsMatchIn(folded) {
                region = FranceRegions.regionOf(name)
            } else if !radioNames && ICI_HINT.containsMatchIn(folded) {
                region = FranceRegions.regionOfIci(name)
            } else {
                region = nil
            }
        }
    }

    /// Nom collé d'une chaîne connue : le nom lui-même, ou sans le pays, « TV » ou « la chaîne » écrits après (Atlas :
    /// « FRANCE 24 FRANCE », « i24 News FR », « MELODY TV », « AUTOMOTO LA CHAINE ») ; `nil` sinon.
    private static func knownName(_ glued: String) -> String? {
        if KNOWN[glued] != nil { return glued }
        for suffix in KNOWN_SUFFIXES {
            if glued.count <= suffix.count + 1 || !glued.hasSuffix(suffix) { continue }
            let base = String(glued.dropLast(suffix.count))
            if KNOWN[base] != nil { return base }
        }
        return nil
    }

    /// Mots qui peuvent suivre le nom d'une chaîne connue sans en faire une autre ([knownName]).
    private static let KNOWN_SUFFIXES = ["lachaine", "channel", "france", "francais", "french", "tv", "fr", "vf"]

    /// Qualité écrite en tête du nom, avant le pays (Atlas : « 4K | [AR] EVENT 2 », « 4K | TF1 »).
    private static let QUALITY_TAG = KRegex("^\\s*(?:4K|8K|UHD|FHD|QHD|HD|SD)\\s*\\|\\s*", ignoreCase: true)

    /// « ICI » en tête du nom, après un éventuel pays (« ICI Alsace », « FR | Ici Alsace ») : nouveau nom de France 3 régions.
    private static let ICI_HINT = KRegex("(?:^|[\\s|:\\]])ici\\s")

    private static func frenchGroups(_ live: [Channel], _ names: [Names]) -> Set<String> {
        var groups = Set<String>()
        var checked = Set<String>()
        for channel in live {
            let group = channel.groupTitle ?? ""
            if checked.insert(group).inserted && frenchMarker(group) { groups.insert(group) }
        }
        // Catégorie avec une chaîne de la TNT écrite sans pays, si au moins la moitié de ses chaînes sans pays sont des
        // chaînes françaises connues (pas « NEWS » ni « 4K UHD » chez Atlas, où BFM TV et TF1 côtoient CNN, Sky…).
        var unprefixed: [String: Int] = [:]
        var recognized: [String: Int] = [:]
        var withTnt = Set<String>()
        for (index, channel) in live.enumerated() {
            let group = channel.groupTitle ?? ""
            let channelNames = names[index]
            if groups.contains(group) || channelNames.prefix != nil || channelNames.glued.isEmpty { continue }
            if LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name) { continue }
            unprefixed[group, default: 0] += 1
            if channelNames.tnt != nil { withTnt.insert(group) }
            let french = channelNames.tnt != nil || channelNames.known != nil || channelNames.region != nil ||
                channelNames.glued.hasPrefix(CANAL_PLUS)
            if french { recognized[group, default: 0] += 1 }
        }
        for group in withTnt where (recognized[group] ?? 0) * 2 >= unprefixed[group]! { groups.insert(group) }
        return groups
    }

    /// Nom de chaîne qui est celui d'une radio (« |FR| RFM RADIO », « |FR| NRJ »).
    public static func isRadioName(_ name: String) -> Bool { isRadio(Names(name)) }

    private static func isRadio(_ names: Names) -> Bool {
        names.words.contains(where: { RADIO_WORDS.contains($0) }) || RADIOS.contains(names.glued) || names.glued.hasPrefix("hotmixradio")
    }

    private static func frenchMarker(_ groupTitle: String) -> Bool { words(groupTitle).contains(where: { FRENCH_WORDS.contains($0) }) }

    private static func isOverseasGroup(_ groupTitle: String?) -> Bool {
        guard let groupTitle = groupTitle, !groupTitle.isBlank else { return false }
        let folded = fold(groupTitle)
        return OVERSEAS.contains(where: { folded.contains($0) })
    }

    private static func playlistSections(_ live: [Channel]) -> [Int: Section] {
        var current: [String: Section?] = [:]
        var result: [Int: Section] = [:]
        for channel in live {
            let group = channel.groupTitle ?? ""
            if LiveVariants.isSeparatorKey(channel.variantKey) || isSeparator(channel.name) {
                current[group] = .some(separatorSection(channel.name))
                continue
            }
            if let entry = current[group], let section = entry { result[channel.position] = section }
        }
        return result
    }

    private static func separatorSection(_ name: String) -> Section? {
        var found: Section?
        for word in words(name) where !SECTION_NOISE.contains(word) {
            guard let section = SECTION_WORDS[word] else { continue }
            if let found = found, found != section { return nil }
            found = section
        }
        return found
    }

    private static func groupSection(_ groupTitle: String?) -> Section? {
        guard let groupTitle = groupTitle, !groupTitle.isBlank else { return nil }
        return groupSection(words: words(groupTitle))
    }

    private static func groupSection(words: [String]) -> Section? {
        if words.isEmpty { return nil }
        let set = Set(words)
        return GROUP_SECTIONS.first(where: { !$0.1.isDisjoint(with: set) })?.0
    }

    private static func numberedFamilies(_ live: [Channel], _ names: [Names], _ frenchGroups: Set<String>) -> Set<String> {
        var numbers: [String: Set<Int>] = [:]
        for (index, channel) in live.enumerated() {
            let prefix = names[index].prefix
            let french = prefix == nil ? frenchGroups.contains(channel.groupTitle ?? "") : FRENCH_CODES.contains(prefix!)
            if !french { continue }
            let key = channel.variantKey
            guard let number = Int(key.substringAfterLast(" ", missing: "")) else { continue }
            if number > MAX_FAMILY_NUMBER { continue }
            numbers[familyOf(key), default: []].insert(number)
        }
        return Set(numbers.filter { $0.value.count >= MIN_FAMILY }.keys)
    }

    private static func familyOf(_ variantKey: String) -> String { variantKey.substringBeforeLast(" ", missing: "") }

    private static func inFamily(_ variantKey: String, _ families: Set<String>) -> Bool {
        guard let number = Int(variantKey.substringAfterLast(" ", missing: "")) else { return false }
        return number <= MAX_FAMILY_NUMBER && families.contains(familyOf(variantKey))
    }

    static func words(_ text: String) -> [String] { NON_WORD.split(fold(text)).filter { !$0.isEmpty } }

    static func fold(_ text: String) -> String { TextFold.removeMarks(text.lowercased()) }

    private static let TNT_STEP = 10
    private static let FRANCE_3 = 3
    private static let FRANCE_3_HINT = KRegex("france\\s*3|\\bf3\\b")
    private static let CANAL_PLUS = "canalplus"
    private static let CANAL_OTHER = 50

    private static let CANAL_CHANNELS: [(String, [String])] = [
        ("Canal+", ["canalplus"]),
        ("Canal+ Cinéma(s)", ["canalpluscinema", "canalpluscinemas"]),
        ("Canal+ Sport", ["canalplussport"]),
        ("Canal+ Foot", ["canalplusfoot"]),
        ("Canal+ Sport 360", ["canalplussport360"]),
        ("Canal+ Grand Écran", ["canalplusgrandecran"]),
        ("Canal+ Box Office", ["canalplusboxoffice"]),
        ("Canal+ Séries", ["canalplusseries"]),
        ("Canal+ Kids", ["canalpluskids"]),
        ("Canal+ Docs", ["canalplusdocs", "canalplusdocumentaires"]),
        ("Canal+ Premier League", ["canalpluspremierleague"]),
        ("Canal+ Ligue 1", ["canalplusligue1"]),
        ("Canal+ Événement", ["canalplusevenement"]),
    ]

    private static let CANAL_RANKS: [String: Int] = {
        var map: [String: Int] = [:]
        for (rank, entry) in CANAL_CHANNELS.enumerated() { for name in entry.1 { map[name] = rank } }
        return map
    }()

    private static let CANAL_NAMES: [String: String] = {
        var map: [String: String] = [:]
        for (title, names) in CANAL_CHANNELS { for name in names { map[name] = title } }
        return map
    }()

    private static let TNT_NAMES: [Int: String] = [
        1: "TF1", 2: "France 2", 3: "France 3", 4: "France 4", 5: "France 5", 6: "M6", 7: "Arte", 8: "LCP",
        9: "W9", 10: "TMC", 11: "TFX", 12: "Gulli", 13: "BFMTV", 14: "CNews", 15: "LCI", 16: "franceinfo",
        17: "CStar", 18: "T18", 19: "Novo19", 20: "TF1 Séries Films", 21: "L'Équipe", 22: "6ter", 23: "RMC Story",
        24: "RMC Découverte", 25: "RMC Life",
    ]

    private static let OVERSEAS = [
        "caraibe", "antille", "martinique", "guadeloupe", "guyane", "reunion", "mayotte", "polynesie", "caledonie", "tahiti",
        "wallis", "miquelon",
    ]
    private static let NOT_METROPOLITAN = OVERSEAS + ["afrique", "africa", "madagascar", "maurice", "ocean"]
    private static let LEAGUE_BAR = KRegex("^([^|]{1,12}?)\\s*\\|\\s*")
    /// Pays écrit en tête du nom (« |FR| », « FR: », « [FR] », « FR - », « |C+AF| ») ; pas « LIGUE 1+| » ni « TF1 HD ».
    /// Devant un tiret, seulement en majuscules et court (Atlas : « Crime - Rakuten TV » n'est pas un pays « CRIME »).
    private static let COUNTRY_PREFIX = KRegex("^\\s*(?:[\\[(|]?\\s*([A-Za-z][A-Za-z0-9+]{1,4})\\s*[\\])|:]|([A-Z][A-Z0-9+]{1,3})\\s[-–]\\s)")

    /// Pays trouvé par [COUNTRY_PREFIX] (l'une ou l'autre écriture).
    private static func countryOf(_ found: KMatch) -> String { found.groupValues[1].ifEmpty(found.groupValues[2]) }
    private static let FRENCH_CODES: Set<String> = ["FR", "FRA", "VF", "VFF"]
    private static let FRENCH_WORDS: Set<String> = ["fr", "fra", "france", "francais", "francaise", "french", "vf", "vff"]
    private static let EVENT_WORDS = KRegex(
        "\\b(?:live|direct)\\s*(?:only|uniquement)\\b|\\b(?:event|match)s?\\s*only\\b|\\blive\\s*(?:event|match)\\b|\\bppv\\b|" +
            "\\bonboard\\b|\\bmultiplex\\b|\\b(?:live|event|evenement|match)\\s*\\d+\\b|" +
            // Programme du moment écrit dans le nom (Atlas : « DAZN FR 14|  Venise vs. Sassuolo | Serie A (2026-12-07 18:30:00) »,
            // « AFL 01 | No Event »).
            "\\bno\\s*event\\b|\\(\\d{4}-\\d{2}-\\d{2}[ t]\\d{2}:\\d{2}|\\bvs\\.?\\s"
    )
    private static let MIN_FAMILY = 4
    private static let MAX_FAMILY_NUMBER = 99
    private static let ROUND_THE_CLOCK = KRegex("\\b24\\s*[hH]?\\s*/\\s*24\\b")
    private static let CINEMA_WORDS: Set<String> = ["cinema", "cinemas", "cine", "film", "films", "movie", "movies"]
    private static let RADIO_WORDS: Set<String> = ["radio", "fm"]
    /// Mots d'une catégorie de radios ([isRadioGroup]).
    private static let RADIO_GROUP_WORDS: Set<String> = ["radio", "radios", "webradio", "webradios"]
    /// Mots d'une catégorie qui mêle télés et radios (« TV & RADIO ») : pas une catégorie de radios.
    private static let TELEVISION_WORDS: Set<String> = ["tv", "tele", "television", "televisions", "chaine", "chaines", "video", "videos"]
    private static let RADIOS: Set<String> = ["nrj", "rtl", "rtl2", "rmc", "nostalgie", "skyrock", "cheriefm", "funradio", "franceinter", "mouv"]

    private static let NAMED_SHOWS: [String: Section] = {
        var map: [String: Section] = [:]
        for name in [
            "lesanges", "lesmarseillais", "ungarsunefille", "leszamours", "quiveutgagnerdesmillions", "turbo",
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
        ] { map[name] = .SERIES }
        for name in ["taken", "festivaldecannes", "plutotvfrenchcollection"] { map[name] = .CINEMA }
        for name in [
            "mtvclassics", "lesenfoires", "lesrestosducœur", "plutotvhitsfrance", "plutotvclassichiphop", "vh1plusrock",
            "plutotvlovesongs", "vh1plusclassics", "kpopbycjenm",
        ] { map[name] = .MUSIQUE }
        for name in [
            "naruto", "inazumaeleven", "borutonarutonextgen", "lemondedelittleangel", "bouleetbill", "cedric",
            "lemarsupilami", "lesschtroumpfs", "lespyjamasques", "robocarpoli", "crybabiesbff", "milo", "lepetitspirou", "mightyexpress",
            "pocoyo", "garfield", "xilam", "leslapinscretinsinvasion", "mrbeananimated", "charlotteauxfraises", "supertoons", "bobleponge",
            "icarly", "daria", "onepiece", "yugioh", "digimonadventure", "beyblade", "tortuesninja", "angelaanaconda",
            "mesparrainssontmagiques", "breadwinners", "victorious", "zoey101", "mggfast",
        ] { map[name] = .JEUNESSE }
        for name in [
            "faitesentrerlaccuse", "rmcalertesecours", "rmcmystere", "rmcmecanic", "rmcgrandreportages",
            "leffetpapillon", "mieux", "topgear", "vendu", "pecheahautrisque", "plutotvinside", "rmcwow", "forensicfiles",
        ] { map[name] = .DECOUVERTE }
        map["lcp100"] = .INFO
        for name in ["olplay", "fifaplus", "realmadridtv", "wpt"] { map[name] = .SPORT }
        return map
    }()

    /// Programme connu ([NAMED_SHOWS]) : son nom collé, ou sans « TV » ou « la chaîne » écrits après (« NARUTO TV »).
    private static func namedShow(_ glued: String) -> Section? {
        if let section = NAMED_SHOWS[glued] { return section }
        for suffix in SHOW_SUFFIXES where glued.count > suffix.count + 1 && glued.hasSuffix(suffix) {
            if let section = NAMED_SHOWS[String(glued.dropLast(suffix.count))] { return section }
        }
        return nil
    }

    private static let SHOW_SUFFIXES = ["lachaine", "tv"]

    /// Débuts de nom d'une famille de chaînes qui ne sont pas des chaînes connues ([familySection]) : « TRACE LATINA »,
    /// « BBLACK! CLASSIK », « STINGRAY ICONCERT », « MYZEN FIT », « SONY ONE THRILLER », « FILMRISE BINGE ».
    private static let FAMILY_SECTIONS: [String: Section] = [
        "trace": .MUSIQUE, "bblack": .MUSIQUE, "stingray": .MUSIQUE, "vevo": .MUSIQUE, "clubbing": .MUSIQUE, "myzen": .DECOUVERTE,
        "sonyone": .SERIES, "filmrise": .SERIES,
    ]

    /// Morceaux d'un nom collé qui disent le thème de la chaîne (« BOX OFFICE DRAMA », « Comédies - Rakuten TV », « K-DRAMA+ »).
    private static let NAME_PARTS: [(Section, [String])] = [
        (.CINEMA, ["boxoffice", "rakutentv", "allocine"]),
        (.SERIES, ["drama", "sitcom"]),
    ]

    /// Mots du nom d'une chaîne qui disent son thème, dans une playlist sans rubriques (« THRILLER FICTION », « HOMICIDE
    /// TV », « MARMITON TV », « CHEVAL TV ») : la première rubrique trouvée dans cet ordre.
    private static let NAME_SECTIONS: [(Section, Set<String>)] = [
        (.SERIES, [
            "fiction", "fictions", "saga", "novela", "novelas", "telenovela", "telenovelas", "realite", "reality", "telerealite",
            "comedie", "comedies", "comedy", "humour", "rire", "jeux",
        ]),
        (.CINEMA, ["action", "thriller", "thrillers", "western", "westerns", "nanar", "trailer", "trailers", "horreur", "horror"]),
        (.DECOUVERTE, [
            "crime", "crimes", "homicide", "enquete", "enquetes", "investigation", "justice", "nature", "planet", "travel", "voyage",
            "voyages", "nautical", "chef", "cuisine", "marmiton", "epicurieux", "luxe", "maison", "sante", "zen", "histoire", "histoires",
            "history", "doc", "wild", "animal", "animals", "science", "sciences", "mystere", "mysteres", "reportage", "reportages",
        ]),
        (.JEUNESSE, ["toons", "toon", "junior", "jr", "teen", "teens", "manga", "dessin"]),
        (.MUSIQUE, ["trace", "bblack", "clubbing", "stingray", "vevo", "concert", "iconcert", "rap", "rnb", "jazz", "opera"]),
        (.SPORT, ["snooker", "billard", "billiard", "poker", "cheval", "equitation", "ski", "surf", "fight", "mma", "catch"]),
        (.INFO, ["meteo", "finance", "economie", "bourse", "parlement"]),
        (.REGIONAL, ["idf"]),
    ]

    private static let BRACKETS = KRegex("\\([^)]*\\)?|\\[[^\\]]*]?")
    private static let NON_WORD = KRegex("[^a-z0-9+]+")
    private static let DECORATION = KRegex("[\\u2500-\\u27BF\\u2B00-\\u2BFF]{2,}|[«»]{2,}|-{4,}|[=*#~_]{3,}")
    private static let FRAMED = KRegex("\\s*[\\u2500-\\u27BF\\u2B00-\\u2BFF].*[\\u2500-\\u27BF\\u2B00-\\u2BFF]\\s*")

    private static let SECTION_NOISE: Set<String> = [
        "fr", "fra", "france", "francais", "francaise", "french", "chaine", "chaines", "tv", "les", "des", "et", "de", "la", "le",
        "hd", "fhd", "sd", "uhd", "4k", "vip", "premium", "live", "pluto", "rakuten",
    ]

    private static let SECTION_WORDS: [String: Section] = {
        var map: [String: Section] = [:]
        func add(_ section: Section, _ words: String...) { for word in words { map[word] = section } }
        add(.CANAL, "canal+", "canalplus")
        add(.CINEMA, "cinema", "cinemas", "cine", "films", "film", "movies", "movie", "box", "office")
        add(.SERIES, "divertissement", "divertissements", "series", "serie", "entertainment", "fiction", "fictions")
        add(.SPORT, "sport", "sports", "foot", "football")
        add(.DECOUVERTE, "decouverte", "decouvertes", "documentaire", "documentaires", "docs", "doc", "documentary", "nature",
            "culture", "lifestyle", "deco")
        add(.JEUNESSE, "jeunesse", "enfants", "enfant", "kids", "junior", "dessins", "animes")
        add(.MUSIQUE, "musique", "musiques", "music", "clips")
        add(.INFO, "info", "infos", "information", "informations", "news", "actualite", "actualites")
        add(.GENERAL, "generaliste", "generalistes", "tnt", "nationale", "nationales", "spiritualite", "religion")
        add(.REGIONAL, "regionales", "regionale", "regional", "regions", "region", "locales", "locale", "local")
        add(.OUTREMER, "outre", "mer", "outremer", "dom", "tom", "ultramarines")
        return map
    }()

    private static let GROUP_SECTIONS: [(Section, Set<String>)] = [
        (.SPORT, [
            "sport", "sports", "foot", "football", "ligue", "liga", "laliga", "dazn", "bein", "nba", "rugby", "tennis", "f1", "golf",
            "basket", "euroleague", "lnb", "ufc", "wwe", "boxe",
        ]),
        (.JEUNESSE, ["jeunesse", "enfant", "enfants", "kids", "cartoon", "cartoons", "anime", "animes", "dessins"]),
        (.MUSIQUE, ["musique", "musiques", "music", "clips", "concerts"]),
        (.INFO, ["info", "infos", "information", "informations", "news", "actualite", "actualites"]),
        (.DECOUVERTE, ["decouverte", "documentaire", "documentaires", "docs", "documentary"]),
        (.CINEMA, ["cinema", "cinemas", "cine", "films", "film", "movies", "movie"]),
        (.SERIES, ["series", "serie", "divertissement", "entertainment"]),
        (.REGIONAL, ["regional", "regionales", "regions", "locales", "local"]),
        (.OUTREMER, ["outremer", "dom", "antilles"]),
    ]

    private struct Known {
        let placement: Placement
        let title: String
    }

    private static let KNOWN_CHANNELS: [String: Known] = {
        var map: [String: Known] = [:]
        var rank = 0
        func add(_ section: Section, _ title: String, _ names: String...) {
            rank += 1
            let known = Known(placement: Placement(section, rank), title: title)
            for name in names where map[name] == nil { map[name] = known }
        }
        add(.CINEMA, "Ciné+ OCS", "cineplusocs", "cineocs")
        add(.CINEMA, "Ciné+ Premier", "cinepluspremier", "cinepremier")
        add(.CINEMA, "OCS", "ocs", "ocsmax")
        add(.CINEMA, "Ciné+ Frisson", "cineplusfrisson", "cinefrisson")
        add(.CINEMA, "Ciné+ Émotion", "cineplusemotion", "cineemotion")
        add(.CINEMA, "Ciné+ Family", "cineplusfamily", "cinefamily")
        add(.CINEMA, "Ciné+ Famiz", "cineplusfamiz", "cinefamiz")
        add(.CINEMA, "Ciné+ Classic", "cineplusclassic", "cineclassic")
        add(.CINEMA, "Ciné+ Festival", "cineplusfestival", "cinefestival")
        add(.CINEMA, "Ciné+ Club", "cineplusclub", "cineclub")
        add(.CINEMA, "OCS City", "ocscity")
        add(.CINEMA, "OCS Choc", "ocschoc")
        add(.CINEMA, "OCS Géants", "ocsgeants")
        add(.CINEMA, "TCM Cinéma", "tcmcinema", "tcm")
        add(.CINEMA, "Paramount Channel", "paramountchannel", "paramount", "paramountnetwork")
        add(.CINEMA, "Paramount Channel Décalé", "paramountchanneldecale", "paramountdecale")
        add(.CINEMA, "Action", "action")
        add(.CINEMA, "Polar+", "polarplus", "polar")
        add(.CINEMA, "Warner TV", "warnertv", "warnerbrostv", "warnerbros")
        add(.CINEMA, "Eurochannel", "eurochannel")
        add(.CINEMA, "Émotion'L", "emotionl", "emotionlplus")
        add(.SERIES, "Paris Première", "parispremiere")
        add(.SERIES, "Téva", "teva")
        add(.SERIES, "13e Rue", "13emerue", "13erue", "treiziemerue")
        add(.SERIES, "Série Club", "serieclub")
        add(.SERIES, "Syfy", "syfy", "scifi")
        add(.SERIES, "Comédie+", "comedieplus", "comedie")
        add(.SERIES, "Comedy Central", "comedycentral", "comedycentralfrance")
        add(.SERIES, "RTL9", "rtl9")
        add(.SERIES, "AB1", "ab1")
        add(.SERIES, "AB3", "ab3")
        add(.SERIES, "TV Breizh", "tvbreizh")
        add(.SERIES, "E!", "e", "eentertainment")
        add(.SERIES, "Novelas TV", "novelas", "novelastv")
        add(.SERIES, "France TV Séries", "francetvseries")
        add(.SERIES, "Star Academy", "staracademy")
        add(.SERIES, "MCM", "mcm")
        add(.SERIES, "NRJ 12", "nrj12")
        add(.SERIES, "Bravo", "bravo")
        add(.SPORT, "beIN Sports 1", "beinsports1", "beinsport1")
        add(.SPORT, "beIN Sports 2", "beinsports2", "beinsport2")
        add(.SPORT, "beIN Sports 3", "beinsports3", "beinsport3")
        add(.SPORT, "RMC Sport 1", "rmcsport1")
        add(.SPORT, "RMC Sport 2", "rmcsport2")
        add(.SPORT, "Eurosport 1", "eurosport1", "eurosport")
        add(.SPORT, "Eurosport 2", "eurosport2")
        add(.SPORT, "Infosport+", "infosportplus", "infosport")
        add(.SPORT, "Ligue 1+", "ligue1pluslachaine", "ligue1plus")
        add(.SPORT, "Equidia", "equidia", "equidialive")
        add(.SPORT, "Golf+", "golfplus")
        add(.SPORT, "Automoto", "automoto")
        add(.SPORT, "Sport en France", "sportenfrance", "sportenfr")
        add(.SPORT, "Auto Plus", "autoplus")
        add(.DECOUVERTE, "Planète+", "planeteplus", "planete")
        add(.DECOUVERTE, "Planète+ Aventure", "planeteplusaventure", "planeteplusae", "planeteplusaventureexperience", "planeteae",
            "planeteaete", "planeteplusaete")
        add(.DECOUVERTE, "Planète+ Crime Investigation", "planetepluscrimeinvestigation", "planeteplusci", "planetepluscrime", "planeteci")
        add(.DECOUVERTE, "National Geographic", "nationalgeographic", "nationalgeo", "natgeo")
        add(.DECOUVERTE, "Nat Geo Wild", "nationalgeographicwild", "nationalgeowild", "natgeowild")
        add(.DECOUVERTE, "Discovery Channel", "discoverychannel", "discovery", "discoverych")
        add(.DECOUVERTE, "Discovery Investigation", "discoveryinvestigation", "discoveryinvestigations", "investigationdiscovery")
        add(.DECOUVERTE, "TLC", "tlc")
        add(.DECOUVERTE, "Ushuaïa TV", "ushuaiatv", "ushuaia")
        add(.DECOUVERTE, "Histoire TV", "histoiretv", "histoire")
        add(.DECOUVERTE, "Toute l'Histoire", "toutelhistoire")
        add(.DECOUVERTE, "Science & Vie TV", "scienceetvie", "scienceetvietv", "sciencevie")
        add(.DECOUVERTE, "Animaux", "animaux")
        add(.DECOUVERTE, "Seasons", "seasons", "season")
        add(.DECOUVERTE, "Chasse & Pêche", "chasseetpeche")
        add(.DECOUVERTE, "Trek", "trek")
        add(.DECOUVERTE, "Museum TV", "museumtv", "museumchannel")
        add(.DECOUVERTE, "Museum 4K", "museum")
        add(.DECOUVERTE, "Crime District", "crimedistrict")
        add(.DECOUVERTE, "Love Nature", "lovenature")
        add(.DECOUVERTE, "BBC Earth", "bbcearth", "bbcearthfrance")
        add(.DECOUVERTE, "France TV Docs", "francetvdocs", "francedoc", "francedocs")
        add(.DECOUVERTE, "ABXplore", "abxplore", "abx")
        add(.DECOUVERTE, "BFM Grands Reportages", "bfmgrandsreportages")
        add(.JEUNESSE, "Canal J", "canalj")
        add(.JEUNESSE, "TiJi", "tiji")
        add(.JEUNESSE, "Piwi+", "piwiplus", "piwi")
        add(.JEUNESSE, "Télétoon+", "teletoonplus", "teletoon")
        add(.JEUNESSE, "Télétoon+1", "teletoonplus1")
        add(.JEUNESSE, "Boomerang", "boomerang", "boomrang")
        add(.JEUNESSE, "Boomerang +1", "boomerangplus1")
        add(.JEUNESSE, "Cartoon Network", "cartoonnetwork")
        add(.JEUNESSE, "Cartoonito", "cartoonito")
        add(.JEUNESSE, "Disney Channel", "disneychannel")
        add(.JEUNESSE, "Disney Channel +1", "disneychannelplus1")
        add(.JEUNESSE, "Disney Junior", "disneyjunior", "disneyjr")
        add(.JEUNESSE, "Nickelodeon", "nickelodeon")
        add(.JEUNESSE, "Nickelodeon +1", "nickelodeonplus1")
        add(.JEUNESSE, "Nickelodeon Junior", "nickelodeonjunior", "nickelodeonjr", "nickjunior", "nickjr")
        add(.JEUNESSE, "Nickelodeon Teen", "nickelodeon4teen", "nickelodeonteen", "nickteen", "nick4teen", "nick4teens")
        add(.JEUNESSE, "DreamWorks", "dreamworks")
        add(.JEUNESSE, "Mangas", "mangas")
        add(.JEUNESSE, "Game One", "gameone")
        add(.JEUNESSE, "J-One", "jone")
        add(.JEUNESSE, "Baby TV", "babytv")
        add(.JEUNESSE, "Boing", "boing")
        add(.JEUNESSE, "Warner TV Next", "warnertvnext", "toonami")
        add(.JEUNESSE, "ADN", "adn")
        add(.JEUNESSE, "MGG TV", "mggtv", "mgg")
        add(.JEUNESSE, "Gong", "gong")
        add(.MUSIQUE, "M6 Music", "m6music")
        add(.MUSIQUE, "MTV", "mtv", "mtvfrance")
        add(.MUSIQUE, "MTV Live", "mtvlive")
        add(.MUSIQUE, "NRJ Hits", "nrjhits")
        add(.MUSIQUE, "CStar Hits", "cstarhits", "cstarhitsfrance")
        add(.MUSIQUE, "RFM TV", "rfmtv")
        add(.MUSIQUE, "Trace Urban", "traceurban")
        add(.MUSIQUE, "MCM Top", "mcmtop")
        add(.MUSIQUE, "MCM Pop", "mcmpop")
        add(.MUSIQUE, "Mélody", "melody", "telemelody")
        add(.MUSIQUE, "Mezzo", "mezzo")
        add(.MUSIQUE, "Mezzo Live", "mezzolive")
        add(.MUSIQUE, "Djazz", "djazz", "djazztv")
        add(.MUSIQUE, "Stingray Classica", "stingrayclassica")
        add(.MUSIQUE, "Europe 2 Pop TV", "europe2poptv", "europe2pop")
        add(.MUSIQUE, "Bel Air", "belair")
        add(.INFO, "BFM Business", "bfmbusiness")
        add(.INFO, "BFM 2", "bfm2", "bfmtv2")
        add(.INFO, "CNews Prime", "cnewsprime")
        add(.INFO, "France 24", "france24")
        add(.INFO, "Euronews", "euronews")
        add(.INFO, "i24News", "i24news", "i24")
        add(.INFO, "TV5Monde", "tv5monde", "tv5", "tv5mondefbs", "tv5mondefbsm")
        add(.INFO, "TV5Monde Info", "tv5news", "tv5mondeinfo", "tv5info")
        add(.INFO, "La Chaîne Météo", "lachainemeteo")
        add(.INFO, "Le Figaro TV", "lefigarotv", "lefigaro")
        add(.INFO, "Europe 1", "europe1", "europe1tv")
        add(.INFO, "RMC Talk Info", "rmctalkinfo")
        add(.INFO, "B Smart", "bsmart", "bsmarttv", "bsmart4change")
        add(.INFO, "CGTN France", "cgtnfrance", "cgtnfrancais")
        add(.INFO, "CGTN", "cgtn")
        add(.INFO, "Tech&Co", "techetco", "techco", "bfmtechetco")
        add(.REGIONAL, "TV8 Mont-Blanc", "tv8montblanc")
        add(.REGIONAL, "Le Figaro TV Île-de-France", "lefigaroidf", "lefigarotvidf", "figarotvidf", "figaroidf")
        add(.REGIONAL, "Monaco Info", "monacoinfo")
        add(.REGIONAL, "IDF1", "idf1")
        add(.REGIONAL, "TV Monaco", "tvmonaco")
        add(.REGIONAL, "TVPI", "tvpi", "tvpibasque")
        add(.REGIONAL, "Canal 32", "canal32")
        add(.REGIONAL, "Puissance TV", "puissancetv")
        add(.REGIONAL, "BFM Paris Île-de-France", "bfmparis", "bfmparisidf", "bfmparisiledefrance")
        add(.REGIONAL, "BFM Lyon", "bfmlyon")
        add(.REGIONAL, "BFM Marseille Provence", "bfmmarseille", "bfmmarseilleprovence")
        add(.REGIONAL, "BFM DICI Haute-Provence", "bfmdicihauteprovence")
        add(.REGIONAL, "BFM Nice Côte d'Azur", "bfmnice", "bfmnicecotedazur")
        add(.REGIONAL, "BFM DICI Alpes du Sud", "bfmdicialpes", "bfmdicialpesdusud")
        add(.REGIONAL, "BFM Toulon Var", "bfmtoulon", "bfmtoulonvar")
        add(.REGIONAL, "BFM Grand Lille", "bfmgrandlille", "bfmgrandlilletv")
        add(.REGIONAL, "BFM Grand Littoral", "bfmgrandlittoral", "bfmlittoral")
        add(.REGIONAL, "BFM Normandie", "bfmnormandie")
        add(.REGIONAL, "BFM Alsace", "bfmalsace")
        // Chaînes religieuses : « Autres chaînes » (et jamais le thème des chaînes voisines).
        add(.GENERAL, "KTO", "kto", "ktotv")
        add(.GENERAL, "Daystar", "daystar", "daystartv")
        return map
    }()

    private static let KNOWN: [String: Placement] = KNOWN_CHANNELS.mapValues { $0.placement }
    private static let KNOWN_NAMES: [String: String] = KNOWN_CHANNELS.mapValues { $0.title }
}
