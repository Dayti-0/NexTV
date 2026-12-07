import Foundation

/// Regroupement des versions d'une chaîne que la playlist n'écrit pas de la même façon d'une qualité à l'autre.
/// Reprise de `LiveVariants` (Android).
public enum LiveVariants {

    /// Nom lisible quand la playlist écrit les mots séparés par des points (« FR:Canal.Cinema.QHD » → « FR: Canal Cinema QHD »).
    /// Le numéro de la chaîne sur Samsung TV Plus, en tête du nom (Atlas : « 742. Faites entrer l'accusé »), est retiré,
    /// comme le nom de la catégorie répété devant celui de la chaîne (Atlas : « NEWS | BFM TV » → « BFM TV ») ; un pays qui
    /// le suit reste (« KIDS-FR | PIWI » → « FR | PIWI »).
    public static func readableName(_ written: String) -> String {
        let numbered = SERVICE_NUMBER.find(written).map { String(written[$0.range.upperBound...]) } ?? written
        let name: String
        if let tag = LEADING_TAG.find(numbered) {
            let country = tag.groupValues[1].uppercased()
            name = (country.isEmpty ? "" : "\(country) | ") + String(numbered[tag.range.upperBound...])
        } else {
            name = numbered
        }
        let prefix = DOTTED_PREFIX.find(name)
        let rest = prefix.map { String(name[$0.range.upperBound...]) } ?? name
        let dotted = rest.contains(".") && !rest.isBlank && !rest.trimmedK().contains(where: { $0.isWhitespaceK }) &&
            DOT_BETWEEN_WORDS.containsMatchIn(rest)
        let words = dotted ? rest.trimmedK().splitK(".").filter { !$0.isBlank }.joined(separator: " ") : rest
        let spaced: String
        if let prefix = prefix, dotted || prefix.value.last == ":" {
            spaced = "\(prefix.groupValues[1]): \(words.trimmedK())"
        } else if dotted {
            spaced = words
        } else {
            spaced = name
        }
        return TYPOS.reduce(spaced) { text, typo in typo.0.containsMatchIn(text) ? typo.0.replace(text, typo.1) : text }
    }

    private static let TYPOS: [(KRegex, String)] = [
        (KRegex("\\bLige1\\+\\s*", ignoreCase: true), "Ligue 1+ "),
        (KRegex("\\bLige1\\b", ignoreCase: true), "Ligue 1+"),
        (KRegex("\\bDisny\\+\\s*", ignoreCase: true), "Disney+ "),
        (KRegex("\\bDecouerte\\b", ignoreCase: true), "Decouverte"),
        (KRegex("\\bTeleTonn", ignoreCase: true), "Teletoon"),
        (KRegex("\\bCartonito\\b", ignoreCase: true), "Cartoonito"),
        (KRegex("\\bRMC Sp Live\\s*", ignoreCase: true), "RMC Sport Live "),
        (KRegex("\\bTF1\\s+(?:S\\s*F|F\\s*S)\\b", ignoreCase: true), "TF1 Series Films"),
        (KRegex("\\bL?'?Equipe\\s*21\\b", ignoreCase: true), "L'Equipe"),
        (KRegex("\\bLEquipe\\b", ignoreCase: true), "L'Equipe"),
        (KRegex("^(\\s*FR:\\s*)Planet(?=\\+|\\s|$)", ignoreCase: true), "$1Planete"),
        (KRegex("\\bSciences\\s+(?:et\\s+)?Vie\\b", ignoreCase: true), "Science et Vie"),
        (
            KRegex(
                "^(\\s*FR:\\s*)Canal(?=\\s+(?:Cinema|Docs|Kids|Box\\w*|Grand|Sport|Foot|Series|SD|HD|FHD|QHD|UHD|4K)\\b|\\s*$)",
                ignoreCase: true
            ),
            "$1Canal+"
        ),
        (KRegex("^(\\s*FR:\\s*)Novo(?=\\s+(?:SD|HD|FHD|QHD|UHD|4K)\\s*$|\\s*$)", ignoreCase: true), "$1Novo19"),
        (KRegex("^(\\s*FR:\\s*)Paris(?=\\s+(?:SD|HD|FHD|QHD|UHD|4K)\\s*$|\\s*$)", ignoreCase: true), "$1Paris Premiere"),
        (KRegex("^(\\s*FR:\\s*)Toute histoire\\b", ignoreCase: true), "$1Toute l'Histoire"),
        (KRegex("^(\\s*FR:\\s*)Canal\\+\\s*360\\b", ignoreCase: true), "$1Canal+ Sport 360"),
        (KRegex("^(\\s*FR:\\s*)Canal\\+\\s*Pre league\\b", ignoreCase: true), "$1Canal+ Premier League"),
        (KRegex("^(\\s*FR:\\s*)Canal\\+(?=[A-Za-z0-9])", ignoreCase: true), "$1Canal+ "),
        (KRegex("^(\\s*FR:\\s*)beIN\\s*Sports?\\s*(\\d{1,2})\\b", ignoreCase: true), "$1beIN Sports $2"),
        (KRegex("^(\\s*FR:.*\\b(?:Live|Events?|DAZN|Skweek|Sport))(\\d{1,2})\\b", ignoreCase: true), "$1 $2"),
    ]

    /// Numéro de chaîne d'un service gratuit écrit en tête du nom (« 742. », « 1979. ») : trois ou quatre chiffres et un
    /// point, suivis d'un nom. Les numéros à deux chiffres restent (« 01. Rugby | No Event », chaînes « événement »).
    private static let SERVICE_NUMBER = KRegex("^\\s*\\d{3,4}\\.\\s+(?=\\S*\\p{L})")

    /// Nom de la catégorie écrit devant celui de la chaîne (« NEWS | », « KIDS-FR | », « DAZN | »), avec le pays qui suit.
    private static let LEADING_TAG = KRegex("^\\s*(?:NEWS|KIDS|DAZN)(?:\\s*-\\s*([A-Za-z]{2,3}))?\\s*\\|\\s*(?=\\S)", ignoreCase: true)

    /// Créneau d'une chaîne « événement » qui écrit dans son nom le programme du moment (Atlas : « DAZN FR 14|  Venise vs.
    /// Sassuolo | Serie A Enilive (2026-12-07 18:30:00) », « AFL 01 | No Event ») : son nom fixe (« DAZN FR 14 »), qui donne
    /// la clé de la chaîne (sinon une nouvelle chaîne chaque jour). `nil` pour un autre nom.
    public static func eventSlot(_ name: String) -> String? {
        guard let found = EVENT_SLOT.find(name), EVENT_TEXT.containsMatchIn(found.groupValues[2]) else { return nil }
        return found.groupValues[1].trimmedK()
    }

    /// Nom affiché d'une chaîne « événement » ([eventSlot]) : « DAZN FR 14 · Venise vs. Sassuolo · Serie A Enilive (07/12
    /// 18:30) ». `nil` pour un autre nom.
    public static func eventTitle(_ name: String) -> String? {
        guard let slot = eventSlot(name), let found = EVENT_SLOT.find(name) else { return nil }
        let programme = EVENT_DATE.replace(found.groupValues[2]) { date in
            "(\(date.groupValues[3])/\(date.groupValues[2]) \(date.groupValues[4]):\(date.groupValues[5]))"
        }
        let parts = programme.splitK("|").map { SPACES.replace($0.trimmedK(), " ") }.filter { !$0.isEmpty }
        return ([SPACES.replace(slot, " ")] + parts).joined(separator: " · ")
    }

    /// Créneau (lettres puis numéro, « DAZN FR 14 », « D+ CL 001 », « US (BTN+ 01) »), barre, puis le programme.
    private static let EVENT_SLOT = KRegex("^\\s*([^|]{1,24}?\\d{1,3}\\)?)\\s*\\|\\s*(\\S.*)$")

    /// Programme du moment écrit après le créneau : date et heure, « vs », « @ », ou « No Event ».
    private static let EVENT_TEXT = KRegex("\\(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}|\\bno event\\b|\\bvs?\\.?\\s|\\s@\\s", ignoreCase: true)

    /// Date et heure du programme (« (2026-12-07 18:30:00) »).
    private static let EVENT_DATE = KRegex("\\((\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2})(?::\\d{2})?\\)")

    private static let SPACES = KRegex("\\s+")

    private static let DOTTED_PREFIX = KRegex("^\\s*([A-Za-z][A-Za-z0-9]{1,5})\\s*:\\s*")
    private static let DOT_BETWEEN_WORDS = KRegex("[\\p{L}\\p{Nd}+'&]\\.+[\\p{L}\\p{Nd}]")
    private static let GENERIC = "tv"
    private static let MIN_KEY_LENGTH = 4

    /// Clé de version : une édition régionale de France 3 porte le nom de son antenne (« ICI Alsace » aussi, sauf pour une
    /// radio : [radio], les radios « ICI » ex-France Bleu portent les mêmes noms) ; les autres noms sont ramenés à une
    /// seule écriture ([spelling]).
    public static func key(_ variantKey: String, radio: Bool = false) -> String {
        if let region = FranceRegions.variantKey(variantKey) { return region }
        if !radio, let ici = FranceRegions.iciVariantKey(variantKey) { return ici }
        return spelling(variantKey)
    }

    /// Écritures d'un même nom ramenées à une seule (« + » collé, « et » omis, pluriels, zéros de tête).
    public static func spelling(_ variantKey: String) -> String {
        if variantKey.isEmpty { return variantKey }
        var words: [String] = []
        for word in variantKey.splitK(" ") where !word.isEmpty {
            let chars = Array(word)
            var start = 0
            for index in chars.indices where chars[index] == "+" {
                if index > start { words.append(String(chars[start..<index])) }
                words.append("+")
                start = index + 1
            }
            if start < chars.count { words.append(String(chars[start...])) }
        }
        var kept: [String] = []
        for written in words {
            let word = (written == "plus" && !kept.isEmpty) ? "+" : written
            let previous = kept.last
            if word == "+", let previous = previous {
                kept[kept.count - 1] = previous + "+"
            } else if (word == "et" || word == "and") && previous != nil {
                // « & » omis.
            } else if word == "s", let previous = previous, previous.count >= PLURAL_MIN_LENGTH - 1, previous.last!.isLetterK {
                // « (S) » de « Cinéma(s) ».
            } else if word.allSatisfy({ $0.isDigitK }) {
                kept.append(word.trimStartChars(["0"]).ifEmpty("0"))
            } else {
                kept.append(singular(word))
            }
        }
        for (written, replacement) in ALIASES {
            guard let index = kept.windowedK(written.count).firstIndex(of: written) else { continue }
            kept.removeSubrange(index..<(index + written.count))
            kept.insert(contentsOf: replacement, at: index)
        }
        return kept.joined(separator: " ")
    }

    private static let ALIASES: [([String], [String])] = [
        (["stangray"], ["stingray"]),
        (["e", "entertainment"], ["e"]),
    ]

    private static func singular(_ word: String) -> String {
        if word.count >= PLURAL_MIN_LENGTH && word.last == "s" && word.allSatisfy({ $0.isLetterK }) &&
            !word.hasSuffix("ss") && !word.hasSuffix("is") && !word.hasSuffix("us") {
            return String(word.dropLast())
        }
        return word
    }

    private static let PLURAL_MIN_LENGTH = 5

    /// Début de la clé d'un séparateur de la playlist (« ▀▄ FR ▀▄ CINEMA ▄▀ »).
    public static let SEPARATOR_PREFIX = "--"

    public static func separatorKey(_ variantKey: String) -> String {
        variantKey.isEmpty ? SEPARATOR_PREFIX : "\(SEPARATOR_PREFIX) \(variantKey)"
    }

    public static func isSeparatorKey(_ variantKey: String) -> Bool { variantKey.hasPrefix(SEPARATOR_PREFIX) }

    /// La clé sans le mot « tv », ou `nil` si elle ne le contient pas ou ne désigne plus rien sans lui.
    public static func withoutGeneric(_ variantKey: String) -> String? {
        if !variantKey.contains(GENERIC) { return nil }
        let words = variantKey.splitK(" ")
        let kept = words.filter { $0 != GENERIC }
        if kept.count == words.count { return nil }
        let joined = kept.joined(separator: " ")
        return joined.count >= MIN_KEY_LENGTH ? joined : nil
    }

    /// Chaînes dont les noms ne diffèrent que par « TV » : même clé, celle sans « tv ».
    public static func unify(_ channels: [Channel]) -> [Channel] {
        var keys = Set<String>()
        for channel in channels where channel.kind == .LIVE && !channel.variantKey.isEmpty && !isSeparatorKey(channel.variantKey) {
            keys.insert(channel.variantKey)
        }
        var shared: [String: Set<String>] = [:]
        for key in keys {
            guard let base = withoutGeneric(key) else { continue }
            shared[base, default: []].insert(key)
        }
        var renamed: [String: String] = [:]
        for (base, written) in shared where keys.contains(base) || written.count > 1 {
            for key in written { renamed[key] = base }
        }
        if renamed.isEmpty { return channels }
        return channels.map { channel in
            guard let key = renamed[channel.variantKey], channel.kind == .LIVE else { return channel }
            return channel.with { $0.variantKey = key }
        }
    }

    private struct AudioGroupKey: Hashable {
        let variantKey: String
        let quality: StreamQuality?
        let group: String?
    }

    /// Versions de même qualité dont l'une annonce un meilleur son : elle prend la place de la première.
    public static func preferBetterAudio(_ channels: [Channel]) -> [Channel] {
        var groups: [AudioGroupKey: [Channel]] = [:]
        var order: [AudioGroupKey] = []
        for channel in channels where channel.kind == .LIVE && !channel.variantKey.isEmpty {
            let key = AudioGroupKey(variantKey: channel.variantKey, quality: channel.quality, group: channel.groupTitle)
            if groups[key] == nil { order.append(key) }
            groups[key, default: []].append(channel)
        }
        var moved: [Int: Int] = [:]
        for key in order {
            let group = groups[key]!
            if group.count < 2 { continue }
            var ranks: [Int: Int] = [:]
            for channel in group { ranks[channel.position] = QualityParser.parse(channel.name).audioRank }
            if ranks.values.allSatisfy({ $0 == 0 }) { continue }
            let places = group.map(\.position).sorted()
            let ordered = group.sorted { a, b in
                let ra = ranks[a.position]!, rb = ranks[b.position]!
                return ra != rb ? ra > rb : a.position < b.position
            }
            for (index, channel) in ordered.enumerated() where channel.position != places[index] {
                moved[channel.position] = places[index]
            }
        }
        if moved.isEmpty { return channels }
        return channels.map { channel in moved[channel.position].map { place in channel.with { $0.position = place } } ?? channel }
            .sorted { $0.position < $1.position }
    }
}
