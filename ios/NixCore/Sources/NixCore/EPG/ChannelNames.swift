import Foundation

/// Rapprochement souple des noms de chaînes de la playlist et du guide (« FR| LIGUE 1+ MATCH 05 FHD » et
/// « Ligue 1+ 5 »). Reprise de `ChannelNames` (Android).
public enum ChannelNames {

    private static let lock = NSLock()
    private nonisolated(unsafe) static var tokenCache: [String: [String]] = [:]
    private nonisolated(unsafe) static var keyCache: [String: String?] = [:]
    private static let MAX_REMEMBERED = 60_000

    /// Mots d'un nom : minuscules sans accents, « + » → « plus », lettres et chiffres séparés, zéros de tête et pluriels
    /// retirés ; précisions entre parenthèses ignorées.
    public static func tokens(_ name: String) -> [String] {
        lock.lock()
        if let cached = tokenCache[name] { lock.unlock(); return cached }
        lock.unlock()
        let computed = computeTokens(name)
        lock.lock()
        if tokenCache.count > MAX_REMEMBERED { tokenCache.removeAll() }
        tokenCache[name] = computed
        lock.unlock()
        return computed
    }

    private static func computeTokens(_ name: String) -> [String] {
        let withoutDetails = QUALITY_PLUS.replace(ROUND_THE_CLOCK.replace(BRACKETED.replace(name, " "), " "), "$1")
        let spelled = withoutDetails.lowercased().replacingOccurrences(of: "+", with: " plus ").replacingOccurrences(of: "&", with: " et ")
        let folded = TextFold.removeMarks(spelled)
        return NON_ALPHANUMERIC.split(folded)
            .flatMap { LETTER_DIGIT.split($0) }
            .filter { !$0.isEmpty }
            .map { token in
                if token.allSatisfy({ $0.isDigitK }) { return token.trimStartChars(["0"]).ifEmpty("0") }
                return token.removeSuffixK("s").ifEmpty(token)
            }
    }

    /// Nom « collé » : les mots à la suite, sans les mots passe-partout ; `nil` pour un nom trop court pour être sûr.
    public static func key(_ name: String) -> String? {
        lock.lock()
        if let cached = keyCache[name] { lock.unlock(); return cached }
        lock.unlock()
        let computed = computeKey(name)
        lock.lock()
        if keyCache.count > MAX_REMEMBERED { keyCache.removeAll() }
        keyCache[name] = .some(computed)
        lock.unlock()
        return computed
    }

    private static func isNumber(_ word: String) -> Bool { word.allSatisfy { $0.isDigitK } }

    private static func computeKey(_ name: String) -> String? {
        let all = tokens(CAMEL_CASE.replace(name, " "))
        let words = all.filter { !GENERIC.contains($0) }
        let letters = words.reduce(0) { $0 + (isNumber($1) ? 0 : $1.count) }
        let numbered = words.contains(where: isNumber)
        let shortened = words.count < all.count
        if letters < MIN_KEY_LETTERS || (shortened && !numbered && letters < MIN_SHORTENED_LETTERS) { return nil }
        return words.map { isNumber($0) ? "#\($0)#" : $0 }.joined()
    }

    /// Le nom d'une chaîne contredit-il tous les noms d'une chaîne du guide ? (identifiant recopié par erreur)
    public static func contradicts(_ channelName: String, _ guideNames: [String]) -> Bool {
        let own = identityWords(COUNTRY_TAG.replace(channelName, " "))
        if own.isEmpty || guideNames.isEmpty { return false }
        let ownJoined = own.joined()
        let ownDigits = Set(tokens(COUNTRY_TAG.replace(channelName, " ")).filter(isNumber))
        let ownSet = Set(own)
        return guideNames.allSatisfy { guideName in
            let guide = identityWords(CAMEL_CASE.replace(guideName, " "))
            if guide.isEmpty { return false }
            let guideJoined = guide.joined()
            let shared = ownSet.intersection(guide)
            let sameWord = shared.contains { isNumber($0) ? ownDigits.contains($0) : !GROUP_WORDS.contains($0) }
            let glued = min(ownJoined.count, guideJoined.count) >= 2 && (guideJoined.contains(ownJoined) || ownJoined.contains(guideJoined))
            return !sameWord && !glued
        }
    }

    private static func identityWords(_ name: String) -> [String] {
        tokens(name).map { NUMBER_WORDS[$0] ?? $0 }.filter { !NOISE.contains($0) && !GENERIC.contains($0) && !TECHNICAL.contains($0) }
    }

    private static let COUNTRY_TAG = KRegex("^\\s*\\|[^|]{1,24}\\||^[\\s|\\[(]*[A-Z]{2,3}\\s*[|:\\])]|\\b(UK|BE|CH|PT|CA|DE|FR)\\s*$")
    private static let TECHNICAL: Set<String> = [
        "dolby", "digital", "atmo", "4", "k", "hdr", "uhd", "resolution", "tre", "haute", "exclu", "pt", "uk", "be", "ch", "ca", "de",
    ]
    private static let GROUP_WORDS: Set<String> = [
        "rmc", "canal", "plus", "bein", "sport", "france", "tf1", "m6", "cine", "rts", "voo", "bbc", "dazn", "eurosport",
        "rtl", "tele", "c", "w9", "paramount", "disney", "national", "pluto", "samsung", "rakuten", "planete", "ocs", "multisport",
    ]
    private static let NUMBER_WORDS: [String: String] = [
        "un": "1", "une": "1", "deux": "2", "zwei": "2", "trois": "3", "drei": "3", "one": "1", "two": "2", "three": "3", "four": "4",
    ]

    /// Index des chaînes du guide, pour [find] : mêmes mots et numéros, puis même nom collé, puis autre appellation.
    public final class Index {
        private let byNumbers: [String: [(Set<String>, String)]]
        private let byKey: [String: [String]]

        public init(names: [String: [String]], formerNames: [String: [String]] = [:]) {
            var numbers: [String: [(Set<String>, String)]] = [:]
            for (id, displayNames) in names {
                for name in displayNames {
                    let words = Set(ChannelNames.tokens(name))
                    if !words.contains(where: { !ChannelNames.isNumber($0) }) { continue }
                    numbers[ChannelNames.numbersKey(words), default: []].append((words, id))
                }
            }
            byNumbers = numbers
            var keys: [String: [String]] = [:]
            for (id, displayNames) in names.map({ ($0.key, $0.value) }) + formerNames.map({ ($0.key, $0.value) }) {
                for name in displayNames {
                    guard let key = ChannelNames.key(name) else { continue }
                    if !(keys[key]?.contains(id) ?? false) { keys[key, default: []].append(id) }
                }
            }
            byKey = keys
        }

        public func find(_ name: String) -> String? {
            if let found = byWords(name) { return found }
            guard let key = ChannelNames.key(name) else { return nil }
            if let found = byKey(key) { return found }
            return ChannelNames.ALIASES[key]?.lazy.compactMap { self.byKey($0) }.first
        }

        private func byWords(_ name: String) -> String? {
            let words = Set(ChannelNames.tokens(name))
            if words.isEmpty { return nil }
            guard let candidates = byNumbers[ChannelNames.numbersKey(words)] else { return nil }
            let fitting = candidates.filter { guideWords, _ in
                words.isSuperset(of: guideWords) && words.subtracting(guideWords).allSatisfy { ChannelNames.NOISE.contains($0) }
            }
            if fitting.isEmpty { return nil }
            let precision = fitting.map { $0.0.count }.max()!
            var ids: [String] = []
            for (words, id) in fitting where words.count == precision && !ids.contains(id) { ids.append(id) }
            return single(ids)
        }

        private func byKey(_ key: String) -> String? { byKey[key].flatMap(single) }

        private func single(_ ids: [String]) -> String? {
            if ids.count == 1 { return ids[0] }
            let french = ids.filter { $0.lowercased().hasSuffix(".fr") }
            return french.count == 1 ? french[0] : nil
        }
    }

    private static func numbersKey(_ words: Set<String>) -> String { words.filter(isNumber).sorted().joined(separator: ",") }

    private static let BRACKETED = KRegex("\\([^)]*\\)?|\\[[^\\]]*]?")
    private static let NON_ALPHANUMERIC = KRegex("[^a-z0-9]+")
    private static let LETTER_DIGIT = KRegex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])")
    private static let ROUND_THE_CLOCK = KRegex("\\b24\\s*[hH]?\\s*/\\s*24\\b")
    private static let QUALITY_PLUS = KRegex("(?i)\\b((?:F|U)?HD)\\+")
    private static let CAMEL_CASE = KRegex("(?<=[a-z])(?=[A-Z])")
    private static let MIN_KEY_LETTERS = 3
    private static let MIN_SHORTENED_LETTERS = 5
    private static let GENERIC: Set<String> = ["tv", "la", "le", "chaine", "channel", "fr", "hd", "fhd", "sd", "uhd", "hevc"]
    static let NOISE: Set<String> = [
        "fr", "hd", "fhd", "sd", "uhd", "hdr", "hevc", "h265", "h264", "fp", "low", "high", "raw", "backup", "bkp",
        "live", "direct", "match", "event", "evenement", "multi", "vf", "vo", "vostfr", "ppv", "exclusive", "exclusif",
        "only", "tv", "channel", "chaine", "la", "officiel", "official", "k", "p", "du", "dimanche", "samedi", "soir",
        "rtbf",
    ]

    static let ALIASES: [String: [String]] = {
        let table: [(String, [String])] = [
            ("TV5 News", ["TV5 Monde Info"]),
            ("TV5 Info", ["TV5 Monde Info"]),
            ("TV5 Monde News", ["TV5 Monde Info"]),
            ("TV5 Monde FBS", ["TV5 Monde"]),
            ("TV5 Monde Style", ["TV5 Style"]),
            ("Nat Geo", ["National Geographic"]),
            ("National Geo", ["National Geographic"]),
            ("National Geographic Wild", ["NatGeoWild", "Nat Geo Wild"]),
            ("Planete+ CI", ["PlaneteJustice", "Planète+ Crime Investigation"]),
            ("Planete+ Crime", ["PlaneteJustice", "Planète+ Crime Investigation"]),
            ("Planete+ A&E", ["PlaneteAction", "Planete+ Aventure"]),
            ("Planete+ Aventure Experience", ["PlaneteAction", "Planete+ Aventure"]),
            ("Nickelodeon Jr", ["Nickelodeon Junior"]),
            ("Nick Junior", ["Nickelodeon Junior"]),
            ("Nick Teen", ["Nickelodeon4Teen", "Nickelodeon Teen"]),
            ("TMC Monte Carlo", ["TMC"]),
            ("Tele Monte Carlo", ["TMC"]),
            ("LCP Assemblee Nationale", ["LaChaineParlementaire", "LCP"]),
            ("LCP AN", ["LaChaineParlementaire", "LCP"]),
            ("LCP Public Senat", ["LaChaineParlementaire", "LCP"]),
            ("CStar Hits", ["CStar Hits France"]),
            ("Europe 2 Pop", ["CStar Hits France"]),
            ("Europe 2 Pop TV", ["CStar Hits France"]),
            ("Cine+ OCS", ["CinePlusPremier", "OCS"]),
            ("Ginx Esports", ["Ginx"]),
            ("ABXplore", ["ABXploreFR", "ABX"]),
            ("France 3 NOA", ["France 3 Nouvelle Aquitaine"]),
            ("Les Marseillais", ["LesMarseillais2424"]),
            ("Le Figaro IDF", ["Le Figaro TV Ile-de-France", "Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"]),
            ("Le Figaro Ile-de-France", ["Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"]),
            ("BFM Marseille", ["BFM Marseille Provence"]),
            ("BFM Nice", ["BFM Nice Cote d'Azur"]),
            ("BFM Toulon", ["BFM Toulon Var"]),
            ("BFM Dici Alpes", ["BFM DICI Alpes du Sud"]),
            ("Cine Family", ["Ciné+ Family"]),
            ("Cine Festival", ["Ciné+ Festival"]),
            ("Cine Classic", ["Ciné+ Classic"]),
            ("Cine Frisson", ["Ciné+ Frisson"]),
            ("Cine Emotion", ["Ciné+ Emotion"]),
            ("Cine Premier", ["CinePlusPremier", "OCS"]),
            ("Cine OCS", ["CinePlusPremier"]),
            ("Stangray Classica", ["StingrayClassica"]),
            ("National Geo Wild", ["NatGeoWild", "Nat Geo Wild"]),
            ("BBC Earth France", ["BBC Earth"]),
            ("CGTN France", ["CGTN"]),
            ("TVPI Basque", ["TVPI"]),
            ("Tele Melody", ["Melody TV"]),
            ("Myzen Nature", ["My Zen TV"]),
            ("Trace Urban DOM", ["Trace Urban"]),
            ("RMC Sport Live 4", ["RMCSport4"]),
            ("Guadeloupe Premiere", ["Guadeloupe 1ère"]),
            ("Martinique Premiere", ["Martinique 1ère"]),
            ("Guyane Premiere", ["Guyane 1ère"]),
            ("Reunion Premiere", ["Reunion 1ère"]),
            ("Mayotte Premiere", ["Mayotte 1ère"]),
            ("Polynesie Premiere", ["Polynesie 1ère"]),
            ("Nouvelle Caledonie Premiere", ["Nouvelle Caledonie 1ère"]),
            ("Wallis et Futuna Premiere", ["Wallis et Futuna 1ère"]),
            ("Saint Pierre et Miquelon Premiere", ["Saint Pierre et Miquelon 1ère"]),
            ("Infosport", ["InfosportPlus", "Infosport+"]),
            ("Teletoon", ["TeleToonPlus", "TéléToon+"]),
            ("Nick4teens", ["Nickelodeon4Teen", "Nickelodeon Teen"]),
            ("Sport en FR", ["Sport en France"]),
            ("Le Figaro Paris", ["Le Figaro TV Ile-de-France", "Le Figaro TV", "BFM Paris Ile-de-France", "BFM Paris"]),
        ]
        var map: [String: [String]] = [:]
        for (alias, targets) in table {
            guard let key = computeKey(alias) else { continue }
            map[key] = targets.compactMap(computeKey)
        }
        return map
    }()
}
