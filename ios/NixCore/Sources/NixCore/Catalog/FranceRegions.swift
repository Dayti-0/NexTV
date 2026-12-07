import Foundation

/// Éditions régionales de France 3 : toutes les écritures d'une région ramenées au nom de son antenne. Reprise de
/// `FranceRegions` (Android).
public enum FranceRegions {

    /// Édition régionale : [key] sans accents ni ponctuation, [label] à afficher.
    public struct Region: Equatable, Hashable, Sendable {
        public let key: String
        public let label: String
    }

    private final class Antenna {
        let label: String
        let key: String
        let forms: [[String]]
        init(_ label: String, _ forms: String...) {
            self.label = label
            self.key = forms[0]
            self.forms = forms.map { $0.splitK(" ") }
        }
    }

    private static let ANTENNAS: [Antenna] = [
        Antenna("Alpes", "alpes", "grenoble"),
        Antenna("Alsace", "alsace", "strasbourg"),
        Antenna("Aquitaine", "aquitaine", "bordeaux"),
        Antenna("Auvergne", "auvergne", "clermont ferrand", "clermont"),
        Antenna("Basse-Normandie", "basse normandie", "caen"),
        Antenna("Bourgogne", "bourgogne", "dijon"),
        Antenna("Bretagne", "bretagne", "rennes"),
        Antenna("Centre", "centre", "centre val de loire", "orleans"),
        Antenna("Champagne-Ardenne", "champagne ardenne", "reims"),
        Antenna("Corse ViaStella", "corse via stella", "corse viastella", "corse", "via stella", "viastella", "ajaccio"),
        Antenna("Côte d'Azur", "cote d azur", "nice"),
        Antenna("Franche-Comté", "franche comte", "besancon"),
        Antenna("Haute-Normandie", "haute normandie", "rouen"),
        Antenna("Languedoc-Roussillon", "languedoc roussillon", "montpellier"),
        Antenna("Limousin", "limousin", "limoges"),
        Antenna("Lorraine", "lorraine", "nancy"),
        Antenna("Midi-Pyrénées", "midi pyrenees", "toulouse"),
        Antenna("NoA", "noa", "nouvelle aquitaine"),
        Antenna("Nord-Pas-de-Calais", "nord pas de calais", "lille"),
        Antenna("Paris Île-de-France", "paris ile de france", "ile de france"),
        Antenna("Pays de la Loire", "pays de la loire", "nantes"),
        Antenna("Picardie", "picardie", "amiens"),
        Antenna("Poitou-Charentes", "poitou charentes", "poitiers"),
        Antenna("Provence-Alpes", "provence alpes", "marseille"),
        Antenna("Rhône-Alpes", "rhone alpes", "lyon"),
    ]

    private static let BY_FORM: [String: Antenna] = {
        var map: [String: Antenna] = [:]
        for antenna in ANTENNAS {
            for form in antenna.forms { map[form.joined(separator: " ")] = antenna }
        }
        return map
    }()

    private static let CITIES: Set<String> = [
        "grenoble", "strasbourg", "bordeaux", "clermont ferrand", "clermont", "caen", "dijon", "rennes", "orleans", "reims",
        "ajaccio", "nice", "besancon", "rouen", "montpellier", "limoges", "nancy", "toulouse", "lille", "nantes", "amiens",
        "poitiers", "marseille", "lyon",
    ]
    private static let BY_CITY: [String: Antenna] = BY_FORM.filter { CITIES.contains($0.key) }

    private static let VOCABULARY: [String] = {
        var seen = Set<String>()
        var words: [String] = []
        for antenna in ANTENNAS {
            for form in antenna.forms {
                for word in form where word.count >= MIN_CORRECTED_LENGTH && seen.insert(word).inserted { words.append(word) }
            }
        }
        return words
    }()

    private static let LINKS: Set<String> = ["de", "la", "d", "du", "le", "et"]

    private static let PATTERN = KRegex("(?i)(?<![\\p{L}\\p{Nd}])(?:france\\s*3|f3)(?![\\p{L}\\p{Nd}])[\\s:|\\-–]*(.*)$")
    private static let KEY_PATTERN = KRegex("^(.*?)(?<![a-z0-9])(?:france ?3|f3) (.+)$")
    /// « ICI » en tête du nom (après un éventuel pays : « FR| ICI Alsace »), puis le nom de la région.
    private static let ICI_PATTERN = KRegex("(?i)^\\s*(?:[\\[(|]?\\s*[A-Za-z]{2,3}\\s*[\\])|:]\\s*)?ici\\s+(.+)$")
    /// La même chose dans une clé de version (« ici alsace », « fr ici alsace »).
    private static let ICI_KEY_PATTERN = KRegex("^((?:[a-z]{2,3} )?)ici (.+)$")
    /// Lettres que doit compter un nom d'antenne raccourci après « ICI » (« ICI Pays de Savoie » n'est pas une antenne).
    private static let MIN_ICI_LENGTH = 6
    private static let GLUED_WORDS = KRegex("(?<=[a-z])(?=[A-Z0-9])|(?<=[0-9])(?=[A-Za-z])")

    private static let NOT_REGIONS: Set<String> = [
        "+1", "1", "backup", "bkp", "secours", "national", "nationale", "nat", "france", "fr", "direct", "live", "tv",
        "regions", "region", "test", "vip", "multi", "eu",
    ]

    private static let WORD_START = KRegex("(?<![\\p{L}'’])\\p{L}")
    private static let NON_WORD = KRegex("[^a-z0-9+]+")
    private static let MIN_CORRECTED_LENGTH = 5
    private static let MIN_ABBREVIATION = 3

    public static func regionOf(_ channelName: String) -> Region? {
        let base = QualityParser.parse(channelName).baseName
        guard let match = PATTERN.find(base) else { return nil }
        let rest = match.groupValues[1].trimmedK().trimChars(["-", "|", ":", "(", ")", "[", "]", " "])
        let key = NON_WORD.replace(TextFold.removeMarks(rest.lowercased()), " ").trimmedK()
        if !isRegion(key) { return nil }
        if let antenna = antennaOf(key) { return Region(key: antenna.key, label: antenna.label) }
        let label = rest == rest.uppercased() ? WORD_START.replace(rest.lowercased()) { $0.value.uppercased() } : rest
        return Region(key: key, label: label)
    }

    /// Édition régionale de France 3 sous son nouveau nom, « ICI » (Atlas : « ICI Alpes », « ICI Corse ViaStella ») :
    /// seulement quand le reste du nom est celui d'une antenne connue (« ICI TOUT COMMENCE » n'en est pas une). Les radios
    /// « ICI » (ex-France Bleu) portent les mêmes noms (« ICI Alsace ») : à ne jamais demander pour une radio.
    public static func regionOfIci(_ channelName: String) -> Region? {
        let base = QualityParser.parse(channelName).baseName
        guard let match = ICI_PATTERN.matchEntire(base) else { return nil }
        let key = NON_WORD.replace(TextFold.removeMarks(match.groupValues[1].lowercased()), " ").trimmedK()
        guard let antenna = iciAntenna(key) else { return nil }
        return Region(key: antenna.key, label: antenna.label)
    }

    /// Clé de version d'une édition « ICI » de France 3 ([regionOfIci]) : « ici alsace » → « france 3 alsace », comme les
    /// autres écritures de l'antenne. `nil` pour une autre clé ; à ne jamais demander pour une radio.
    public static func iciVariantKey(_ variantKey: String) -> String? {
        guard let match = ICI_KEY_PATTERN.matchEntire(variantKey), let antenna = iciAntenna(match.groupValues[2]) else { return nil }
        return match.groupValues[1] + "france 3 " + antenna.key
    }

    /// Antenne désignée par le nom écrit après « ICI » : nom exact, ou nom approché assez long ([MIN_ICI_LENGTH]).
    private static func iciAntenna(_ key: String) -> Antenna? {
        if !isRegion(key) { return nil }
        if let antenna = BY_FORM[key] { return antenna }
        guard let antenna = antennaOf(key), key.replacingOccurrences(of: " ", with: "").count >= MIN_ICI_LENGTH else { return nil }
        return antenna
    }

    /// Région désignée par une clé de version (« france 3 alsace », « fr france 3 paris ile de france ») : celle des
    /// éditions « ICI » ([iciVariantKey]) dont le nom ne dit pas « France 3 ». `nil` pour une autre clé.
    public static func regionOfKey(_ variantKey: String) -> Region? {
        guard let match = KEY_PATTERN.matchEntire(variantKey), let antenna = BY_FORM[match.groupValues[2]] else { return nil }
        return Region(key: antenna.key, label: antenna.label)
    }

    /// Région d'une chaîne du guide, d'après un de ses noms ou son identifiant sans domaine (« France3Alsace »).
    public static func regionOfGuide(_ name: String) -> Region? { regionOf(GLUED_WORDS.replace(name, " ")) }

    public static func keyOf(_ regionKey: String) -> String { antennaOf(regionKey)?.key ?? regionKey }

    /// Clé de version d'une édition régionale, avec le nom de son antenne ; `nil` si ce n'en est pas une connue.
    public static func variantKey(_ variantKey: String) -> String? {
        guard let match = KEY_PATTERN.matchEntire(variantKey) else { return nil }
        let region = match.groupValues[2]
        if !isRegion(region) { return nil }
        guard let antenna = antennaOf(region) else { return nil }
        return match.groupValues[1] + "france 3 " + antenna.key
    }

    private static func isRegion(_ key: String) -> Bool {
        !key.isEmpty && !NOT_REGIONS.contains(key) && !key.splitK(" ").allSatisfy { NOT_REGIONS.contains($0) }
    }

    private static func antennaOf(_ key: String) -> Antenna? {
        if let antenna = BY_FORM[key] { return antenna }
        let words = key.splitK(" ").filter { !$0.isEmpty }
        guard !words.isEmpty else { return nil }
        if let antenna = BY_CITY[words.suffix(2).joined(separator: " ")] { return antenna }
        if let antenna = BY_CITY[words.last!] { return antenna }
        return bestFit(words.joined()) ?? bestFit(words.map(corrected).joined())
    }

    private static func bestFit(_ glued: String) -> Antenna? {
        var best: Antenna?
        var bestFit = Fit.NONE
        var tied = false
        let chars = Array(glued)
        for antenna in ANTENNAS {
            let fit = antenna.forms.map { self.fit(chars, $0) }.max() ?? .NONE
            if fit == .NONE { continue }
            if fit > bestFit {
                best = antenna
                bestFit = fit
                tied = false
            } else if fit == bestFit && antenna !== best {
                tied = true
            }
        }
        return tied ? nil : best
    }

    private static func corrected(_ word: String) -> String {
        if word.count < MIN_CORRECTED_LENGTH || VOCABULARY.contains(word) { return word }
        let candidates = VOCABULARY.filter { oneLetterApart(word, $0) }
        return candidates.count == 1 ? candidates[0] : word
    }

    private static func oneLetterApart(_ a: String, _ b: String) -> Bool {
        let a = Array(a), b = Array(b)
        if abs(a.count - b.count) > 1 { return false }
        var start = 0
        while start < a.count && start < b.count && a[start] == b[start] { start += 1 }
        let restA = Array(a[start...]), restB = Array(b[start...])
        if restA.count == restB.count { return Array(restA.dropFirst()) == Array(restB.dropFirst()) }
        if restA.count > restB.count { return Array(restA.dropFirst()) == restB }
        return restA == Array(restB.dropFirst())
    }

    private enum Fit: Int, Comparable {
        case NONE = 0, START, ABBREVIATED, FULL
        static func < (lhs: Fit, rhs: Fit) -> Bool { lhs.rawValue < rhs.rawValue }
    }

    private static func fit(_ glued: [Character], _ form: [String]) -> Fit {
        let formChars = form.map { Array($0) }
        func from(_ index: Int, _ position: Int, _ abbreviated: Bool) -> Fit {
            if position == glued.count {
                if form[index...].allSatisfy({ LINKS.contains($0) }) { return abbreviated ? .ABBREVIATED : .FULL }
                if !abbreviated && index > 0 { return .START }
                return .NONE
            }
            if index == form.count { return .NONE }
            let word = formChars[index]
            var best = Fit.NONE
            if position + word.count <= glued.count && Array(glued[position..<(position + word.count)]) == word {
                best = from(index + 1, position + word.count, abbreviated)
            }
            if LINKS.contains(form[index]) { best = max(best, from(index + 1, position, abbreviated)) }
            if best == .FULL { return best }
            var length = 1
            while length < word.count {
                if position + length > glued.count || glued[position + length - 1] != word[length - 1] { break }
                best = max(best, from(index + 1, position + length, true))
                length += 1
            }
            return best
        }
        let found = from(0, 0, false)
        return found == .ABBREVIATED && glued.count < MIN_ABBREVIATION ? .NONE : found
    }
}
