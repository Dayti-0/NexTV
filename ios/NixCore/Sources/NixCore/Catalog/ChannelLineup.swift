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

    public static let VERSION = 9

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
        let names = live.map { Names($0.name) }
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
            case .GENERAL: french = channelNames.prefix.map { FRENCH_CODES.contains($0) } == true && theme == nil
            default: french = true
            }
            result[channel.position] = Arrangement(lineup: rank, theme: theme, name: name, french: french)
        }
        return result
    }

    /// Versions d'une même chaîne écrites autrement d'une qualité ou d'une catégorie à l'autre : même clé, celle que
    /// portent le plus de versions (à égalité, la première de la playlist).
    public static func mergeVersions(_ channels: [Channel]) -> [Channel] {
        let live = channels.filter { $0.kind == .LIVE && !$0.variantKey.isEmpty && !LiveVariants.isSeparatorKey($0.variantKey) }
        if live.isEmpty { return channels }
        let names = live.map { Names($0.name) }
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
                let french: Bool
                if let prefix = channelNames.prefix {
                    french = FRENCH_CODES.contains(prefix)
                } else {
                    french = frenchGroups.contains(channel.groupTitle ?? "")
                }
                identity = self.identity(channelNames, french, channel.variantKey)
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
        if renamed.isEmpty { return channels }
        return channels.map { channel in
            guard let key = renamed[channel.variantKey], channel.kind == .LIVE else { return channel }
            return channel.with { $0.variantKey = key }
        }
    }

    /// Identité d'une chaîne enregistrée sous une clé de version : la même pour toutes les clés que [mergeVersions] rassemble.
    public static func keyIdentity(_ variantKey: String) -> String? {
        if variantKey.isEmpty || LiveVariants.isSeparatorKey(variantKey) { return nil }
        let first = variantKey.substringBefore(" ")
        let french = FRENCH_CODES.contains(first.uppercased())
        let name = french ? "FR: " + variantKey.substringAfter(" ") : variantKey
        let names = Names(name)
        if names.region != nil || names.glued.isEmpty { return nil }
        return identity(names, french || names.tnt != nil, variantKey)
    }

    private static func identity(_ names: Names, _ french: Bool, _ variantKey: String) -> String {
        let radio = isRadio(names) ? "radio:" : ""
        let first = variantKey.substringBefore(" ")
        let withoutCountry = FRENCH_CODES.contains(first.uppercased()) ? variantKey.substringAfter(" ") : variantKey
        let glued = EpgImporter.normalizeName(withoutCountry)
        if !french { return "\(radio)\(names.prefix ?? ""):\(glued)" }
        if radio.isEmpty {
            if let tnt = names.tnt { return "tnt:\(tnt)" }
            if let known = KNOWN_NAMES[names.glued] { return "fr:\(known)" }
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
        if let known = KNOWN_NAMES[names.glued] { return known }
        if let canal = CANAL_NAMES[names.glued] { return canal }
        let title = channel.title
        var withoutCountry = title
        if let prefix = COUNTRY_PREFIX.find(title),
           FRENCH_CODES.contains(prefix.groupValues[1].uppercased()) || isOverseasGroup(channel.groupTitle) {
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
        let names = Names(name)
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
        if !(names.prefix.map { FRENCH_CODES.contains($0) } ?? false) && isOverseasGroup(channel.groupTitle) {
            return isRadio(names) ? Placement(.RADIO) : Placement(.OUTREMER)
        }
        let french: Bool
        if let prefix = names.prefix {
            french = FRENCH_CODES.contains(prefix)
        } else {
            french = frenchGroups.contains(channel.groupTitle ?? "") || names.tnt != nil || KNOWN[names.glued] != nil ||
                names.glued.hasPrefix(CANAL_PLUS)
        }
        if !french { return Placement(.OTHER) }
        if isRadio(names) { return Placement(.RADIO) }
        if names.region != nil { return Placement(.TNT, FRANCE_3 * TNT_STEP + 1) }
        if let tnt = names.tnt { return Placement(.TNT, tnt * TNT_STEP) }
        if EVENT_WORDS.containsMatchIn(names.folded) { return Placement(.EVENTS) }
        if let known = KNOWN[names.glued] { return known }
        if let show = NAMED_SHOWS[names.glued] { return Placement(show) }
        if inFamily(channel.variantKey, families) { return Placement(.EVENTS) }
        if names.glued.hasPrefix(CANAL_PLUS) && !NOT_METROPOLITAN.contains(where: { names.glued.contains($0) }) {
            return Placement(.CANAL, CANAL_RANKS[names.glued] ?? CANAL_OTHER)
        }
        if ROUND_THE_CLOCK.containsMatchIn(channel.name) { return Placement(.SERIES) }
        if names.words.contains(where: { CINEMA_WORDS.contains($0) }) { return Placement(.CINEMA) }
        if names.glued.hasPrefix("bfm") { return Placement(.REGIONAL) }
        if let section = section { return Placement(section) }
        if let section = groupSection(channel.groupTitle) { return Placement(section) }
        if OVERSEAS.contains(where: { names.glued.contains($0) }) { return Placement(.OUTREMER) }
        if let section = groupSection(words: names.words) { return Placement(section) }
        if names.glued.contains("sport") { return Placement(.SPORT) }
        return Placement(.GENERAL)
    }

    /// Écritures d'un nom utiles au classement, calculées une fois par chaîne.
    private struct Names {
        let prefix: String?
        let glued: String
        let folded: String
        let words: [String]
        let tnt: Int?
        let region: FranceRegions.Region?

        init(_ name: String) {
            let found = COUNTRY_PREFIX.find(name)?.groupValues[1].uppercased()
            prefix = found.flatMap { QualityParser.isTechnical($0) ? nil : $0 }
            let cleaned = BRACKETS.replace(ContentClassifier.cleanTitle(name), " ")
            glued = EpgImporter.normalizeName(cleaned)
            folded = ChannelLineup.fold(name)
            words = ChannelLineup.words(cleaned)
            tnt = TntChannels.numberOfNormalized(glued)
            region = FRANCE_3_HINT.containsMatchIn(folded) ? FranceRegions.regionOf(name) : nil
        }
    }

    private static func frenchGroups(_ live: [Channel], _ names: [Names]) -> Set<String> {
        var groups = Set<String>()
        var checked = Set<String>()
        for channel in live {
            let group = channel.groupTitle ?? ""
            if checked.insert(group).inserted && frenchMarker(group) { groups.insert(group) }
        }
        for (index, channel) in live.enumerated() {
            let group = channel.groupTitle ?? ""
            let channelNames = names[index]
            if !groups.contains(group) && channelNames.prefix == nil && channelNames.tnt != nil { groups.insert(group) }
        }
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
    private static let COUNTRY_PREFIX = KRegex("^\\s*[\\[(|]?\\s*([A-Za-z][A-Za-z0-9+]{1,4})\\s*(?:[\\])|:]|\\s[-–]\\s)")
    private static let FRENCH_CODES: Set<String> = ["FR", "FRA", "VF", "VFF"]
    private static let FRENCH_WORDS: Set<String> = ["fr", "fra", "france", "francais", "francaise", "french", "vf", "vff"]
    private static let EVENT_WORDS = KRegex(
        "\\b(?:live|direct)\\s*(?:only|uniquement)\\b|\\b(?:event|match)s?\\s*only\\b|\\blive\\s*(?:event|match)\\b|\\bppv\\b|" +
            "\\bonboard\\b|\\bmultiplex\\b|\\b(?:live|event|evenement|match)\\s*\\d+\\b"
    )
    private static let MIN_FAMILY = 4
    private static let MAX_FAMILY_NUMBER = 99
    private static let ROUND_THE_CLOCK = KRegex("\\b24\\s*[hH]?\\s*/\\s*24\\b")
    private static let CINEMA_WORDS: Set<String> = ["cinema", "cinemas", "cine", "film", "films", "movie", "movies"]
    private static let RADIO_WORDS: Set<String> = ["radio", "fm"]
    private static let RADIOS: Set<String> = ["nrj", "rtl", "rtl2", "rmc", "nostalgie", "skyrock", "cheriefm", "funradio", "franceinter", "mouv"]

    private static let NAMED_SHOWS: [String: Section] = {
        var map: [String: Section] = [:]
        for name in [
            "lesanges", "lesmarseillais", "ungarsunefille", "leszamours", "quiveutgagnerdesmillions", "turbo",
            "zoneinterdite", "teenmom", "catfishtv", "catfish", "ridiculousness", "failarmy", "justepourriregags", "plutotvdating",
            "plutotvreality", "yaquelaveritequicompte", "yaquelaveritequicomptelachaine", "incroyablestransformations", "adjugevendu",
            "lemeilleurdelatvrealite", "motuslachaine", "lemeilleurdarthur",
        ] { map[name] = .SERIES }
        map["mtvclassics"] = .MUSIQUE
        return map
    }()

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
        add(.CINEMA, "Action", "action")
        add(.CINEMA, "Polar+", "polarplus", "polar")
        add(.CINEMA, "Warner TV", "warnertv", "warnerbrostv", "warnerbros")
        add(.CINEMA, "Eurochannel", "eurochannel")
        add(.CINEMA, "Émotion'L", "emotionl", "emotionlplus")
        add(.SERIES, "Paris Première", "parispremiere")
        add(.SERIES, "Téva", "teva")
        add(.SERIES, "13e Rue", "13emerue", "13erue", "treiziemerue")
        add(.SERIES, "Série Club", "serieclub")
        add(.SERIES, "Syfy", "syfy")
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
        add(.DECOUVERTE, "Discovery Channel", "discoverychannel", "discovery")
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
        add(.JEUNESSE, "Boomerang", "boomerang")
        add(.JEUNESSE, "Boomerang +1", "boomerangplus1")
        add(.JEUNESSE, "Cartoon Network", "cartoonnetwork")
        add(.JEUNESSE, "Cartoonito", "cartoonito")
        add(.JEUNESSE, "Disney Channel", "disneychannel")
        add(.JEUNESSE, "Disney Channel +1", "disneychannelplus1")
        add(.JEUNESSE, "Disney Junior", "disneyjunior")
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
        add(.INFO, "BFM Business", "bfmbusiness")
        add(.INFO, "BFM 2", "bfm2")
        add(.INFO, "CNews Prime", "cnewsprime")
        add(.INFO, "France 24", "france24")
        add(.INFO, "Euronews", "euronews")
        add(.INFO, "i24News", "i24news", "i24")
        add(.INFO, "TV5Monde", "tv5monde", "tv5")
        add(.INFO, "TV5Monde Info", "tv5news", "tv5mondeinfo", "tv5info")
        add(.INFO, "La Chaîne Météo", "lachainemeteo")
        add(.INFO, "Le Figaro TV", "lefigarotv", "lefigaro")
        add(.INFO, "Europe 1", "europe1", "europe1tv")
        add(.INFO, "RMC Talk Info", "rmctalkinfo")
        add(.INFO, "B Smart", "bsmart", "bsmarttv", "bsmart4change")
        add(.INFO, "CGTN France", "cgtnfrance")
        add(.INFO, "CGTN", "cgtn")
        add(.INFO, "Tech&Co", "techetco", "techco")
        add(.REGIONAL, "TV8 Mont-Blanc", "tv8montblanc")
        add(.REGIONAL, "Le Figaro TV Île-de-France", "lefigaroidf", "lefigarotvidf")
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
        return map
    }()

    private static let KNOWN: [String: Placement] = KNOWN_CHANNELS.mapValues { $0.placement }
    private static let KNOWN_NAMES: [String: String] = KNOWN_CHANNELS.mapValues { $0.title }
}
