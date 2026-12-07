import Foundation

/// Classe les entrées d'une playlist en chaînes en direct, films et épisodes de séries, d'après les indices présents
/// (`tvg-type`, chemin `/movie/`, `/series/`, `/live/` des serveurs Xtream, groupe, « S01E02 », extension). Reprise de
/// `ContentClassifier` (Android).
public enum ContentClassifier {

    public struct Result: Equatable {
        public let kind: ContentKind
        /// Titre nettoyé : sans préfixe de langue, mention de qualité, année ni numéro d'épisode.
        public let title: String
        public let year: Int?
        public let episode: EpisodeInfo?
    }

    private static let XTREAM_STREAM = KRegex("\\d+(\\.(ts|m3u8))?")
    private static let VOD_EXTENSIONS: Set<String> = ["mp4", "mkv", "avi", "mov", "m4v", "wmv", "mpg", "mpeg", "webm"]
    private static let MOVIE_GROUP_WORDS: [String] = ["VOD", "FILM", "FILMS", "MOVIE", "MOVIES", "CINEMAS VOD"]
    private static let SERIES_GROUP_WORDS: [String] = ["SERIE", "SERIES", "TVSHOWS", "TV SHOWS", "SHOWS"]

    private static let EPISODE = KRegex(
        "(?i)[\\s._\\-:|]*(?:S(\\d{1,2})[\\s._\\-]*E(\\d{1,3})|(\\d{1,2})x(\\d{2,3})|saison\\s*(\\d{1,2})[\\s._\\-,]*(?:é|e)pisode\\s*(\\d{1,3}))\\b"
    )
    private static let YEAR = KRegex("[(\\[]?\\b((?:19|20)\\d{2})\\b[)\\]]?")
    private static let LANGUAGE_PREFIX = KRegex("^\\s*[\\[|]?\\s*((?:[A-Z]{2,3}|VOSTFR|MULTI))\\s*[\\]|]?\\s*[:|\\-–]\\s+")
    private static let VERSION_TAGS =
        "vostfr|vost|stfr|vf|vff|vfq|vfi|vf2|vo|multi|multi-?subs?|true\\s?french|true\\s?fr|subfrench|french|dual"
    private static let TRAILING_NOISE = KRegex("(?i)[\\s\\-|:(\\[]+(?:\(VERSION_TAGS))\\s*[)\\]]?\\s*$")
    private static let BRACKET = KRegex("\\s*[(\\[]([^()\\[\\]]*)[)\\]]")
    private static let MOVIE_COUNTRY = KRegex("(?i)\\s*[(\\[]\\s*FR\\s*[)\\]]|\\s+[\\-|:]\\s*FR\\s*$")

    private static let VERSION_WORDS: Set<String> = [
        "VOSTFR", "VOST", "STFR", "VF", "VFF", "VFQ", "VFI", "VF2", "VO", "MULTI", "MULTISUB", "MULTISUBS", "TRUEFRENCH",
        "TRUEFR", "SUBFRENCH", "FRENCH", "DUAL",
    ]
    private static let RELEASE_WORDS: Set<String> = [
        "HDLIGHT", "LIGHT", "BLURAY", "BDRIP", "BRRIP", "WEBRIP", "WEBDL", "WEB", "DL", "DVDRIP", "HDRIP", "REMUX", "CAM", "HDCAM",
        "TS", "HDTS", "MD", "AC3", "DTS", "AAC", "10BIT", "TRUE", "VISION", "DOLBY",
    ]
    private static let RELEASE_ONLY_WORDS: Set<String> = [
        "HDLIGHT", "BLURAY", "BDRIP", "BRRIP", "WEBRIP", "WEBDL", "DVDRIP", "HDRIP", "REMUX", "HDCAM", "HDTS", "VISION",
    ]

    private static let DANGLING_SEPARATOR = KRegex("\\s+[\\-–|:]+(?=\\s*(?:\\((?:19|20)\\d{2}\\))?\\s*$)")
    private static let WORD = KRegex("[\\p{L}\\p{Nd}+]+")
    private static let YEAR_WORD = KRegex("(?:19|20)\\d{2}")
    private static let FOREIGN_PREFIXES: Set<String> = [
        "EN", "ENG", "US", "UK", "GB", "DE", "GER", "ES", "ESP", "IT", "ITA", "PT", "BR", "AR", "ARA", "TR", "TUR", "NL", "PL", "RU",
        "RO", "GR", "SE", "DK", "NO", "FI", "IN", "HI", "JP", "KR", "CN", "AL", "VO",
    ]
    private static let NON_WORD = KRegex("[^A-Z0-9]+")

    private enum GroupHint { case SERIES, MOVIE, NONE }

    private static let hintLock = NSLock()
    private nonisolated(unsafe) static var groupHints: [String: GroupHint] = [:]
    private static let MAX_CACHED_GROUPS = 10_000

    public static func classify(_ name: String, _ url: String, _ groupTitle: String?, _ attributes: [String: String] = [:]) -> Result {
        var cleanedCache: String?
        let cleanedTitle: () -> String = {
            if let cached = cleanedCache { return cached }
            let value = cleanTitle(name)
            cleanedCache = value
            return value
        }
        let kind = detectKind(url, groupTitle, attributes, cleanedTitle)
        if kind == .LIVE { return Result(kind: .LIVE, title: name.trimmedK(), year: nil, episode: nil) }

        let cleaned = cleanedTitle()
        let episodeMatch = EPISODE.find(cleaned)
        if kind == .SERIES || episodeMatch != nil {
            if let match = episodeMatch {
                let groups = match.groupValues
                let season = Int(groups[1].ifEmpty(groups[3]).ifEmpty(groups[5]))
                let episode = Int(groups[2].ifEmpty(groups[4]).ifEmpty(groups[6]))
                let (seriesTitle, year) = extractYear(String(cleaned[..<match.range.lowerBound]))
                let seriesName = seriesTitle.ifBlank(cleaned)
                return Result(kind: .SERIES, title: seriesName, year: year, episode: EpisodeInfo(seriesName, season, episode))
            }
            let (title, year) = extractYear(cleaned)
            return Result(kind: .SERIES, title: title, year: year, episode: EpisodeInfo(title, nil, nil))
        }
        let (title, year) = movieTitleAndYear(cleaned)
        return Result(kind: .MOVIE, title: title, year: year, episode: nil)
    }

    /// Titre d'une série d'après son nom (celui que donnent ses épisodes, avant « S01 E01 »).
    public static func seriesTitle(_ name: String) -> String {
        let cleaned = cleanTitle(name)
        let before = EPISODE.find(cleaned).map { String(cleaned[..<$0.range.lowerBound]) } ?? cleaned
        return extractYear(before).0.ifBlank(cleaned)
    }

    /// Titre propre à un épisode (« Série S01 E03 - Le retour » → « Le retour »), `nil` quand il n'en a pas.
    public static func episodeTitle(_ name: String) -> String? {
        let cleaned = cleanTitle(name)
        guard let episode = EPISODE.find(cleaned) else {
            if cleaned == seriesTitle(name) || cleaned.isBlank { return nil }
            return cleaned
        }
        let after = String(cleaned[episode.range.upperBound...]).trimmedK().trimStartChars(["-", ":", "·", "|", ".", ","]).trimmedK()
        return after.count >= 2 && after != seriesTitle(name) ? after : nil
    }

    /// Titre d'un film (« FR: The Virtuoso (2021) FHD » → « The Virtuoso »).
    public static func movieTitle(_ name: String) -> String { movieTitleAndYear(cleanTitle(name)).0 }

    private static func movieTitleAndYear(_ cleaned: String) -> (String, Int?) {
        extractYear(MOVIE_COUNTRY.replace(cleaned, "").ifBlank(cleaned))
    }

    private static func detectKind(_ url: String, _ groupTitle: String?, _ attributes: [String: String], _ cleaned: () -> String) -> ContentKind {
        switch (attributes["tvg-type"] ?? attributes["type"])?.lowercased() {
        case "movie", "movies", "vod", "film": return .MOVIE
        case "series", "serie", "show": return .SERIES
        case "live", "channel", "stream": return .LIVE
        default: break
        }
        let segments = pathSegments(url)
        if segments.contains(where: { $0 == "movie" || $0 == "movies" || $0 == "vod" }) { return .MOVIE }
        if segments.contains(where: { $0 == "series" || $0 == "serie" }) { return .SERIES }
        if segments.contains("live") { return .LIVE }
        if segments.count == 3 && XTREAM_STREAM.matches(segments[2]) { return .LIVE }

        switch groupHint(groupTitle) {
        case .SERIES: return .SERIES
        case .MOVIE: return EPISODE.containsMatchIn(cleaned()) ? .SERIES : .MOVIE
        case .NONE: break
        }
        let last = segments.last ?? ""
        let extension_ = last.contains(".") ? last.substringAfterLast(".") : ""
        if VOD_EXTENSIONS.contains(extension_) {
            return EPISODE.containsMatchIn(cleaned()) ? .SERIES : .MOVIE
        }
        return .LIVE
    }

    private static func groupHint(_ groupTitle: String?) -> GroupHint {
        guard let groupTitle = groupTitle, !groupTitle.isEmpty else { return .NONE }
        hintLock.lock()
        let cached = groupHints[groupTitle]
        hintLock.unlock()
        if let cached = cached { return cached }
        let group = TextFold.removeMarks(groupTitle).uppercased()
        let groupWords = Set(NON_WORD.split(group).filter { !$0.isEmpty })
        let hint: GroupHint
        if SERIES_GROUP_WORDS.contains(where: { groupWords.contains($0) || ($0.contains(" ") && group.contains($0)) }) {
            hint = .SERIES
        } else if MOVIE_GROUP_WORDS.contains(where: { groupWords.contains($0) }) {
            hint = .MOVIE
        } else {
            hint = .NONE
        }
        hintLock.lock()
        if groupHints.count < MAX_CACHED_GROUPS { groupHints[groupTitle] = hint }
        hintLock.unlock()
        return hint
    }

    /// Segments du chemin d'une adresse HTTP(S), en minuscules.
    static func pathSegments(_ url: String) -> [String] {
        let schemeEnd: Int
        if url.startsWithIgnoringCase("https://") {
            schemeEnd = 8
        } else if url.startsWithIgnoringCase("http://") {
            schemeEnd = 7
        } else {
            return []
        }
        let chars = Array(url)
        guard schemeEnd <= chars.count, let pathStart = chars[schemeEnd...].firstIndex(of: "/") else { return [] }
        var end = chars.count
        for i in pathStart..<chars.count where chars[i] == "?" || chars[i] == "#" {
            end = i
            break
        }
        return String(chars[(pathStart + 1)..<end]).splitK("/").map { $0.lowercased() }
    }

    /// « FR: Avatar (2009) VOSTFR » → « Avatar (2009) ».
    public static func cleanTitle(_ name: String) -> String {
        var title = name.trimmedK()
        for _ in 0..<2 { title = LANGUAGE_PREFIX.replace(title, "") }
        title = stripVersionBrackets(title)
        if title.contains(where: { DANGLING_CHARACTERS.contains($0) }) { title = DANGLING_SEPARATOR.replace(title, "") }
        if mayEndWithVersion(title) { title = TRAILING_NOISE.replace(title, "") }
        title = QualityParser.parse(title).baseName.ifBlank(title).trimmedK()
        return (mayEndWithVersion(title) ? TRAILING_NOISE.replace(title, "") : title).ifBlank(title).trimmedK()
    }

    private static let DANGLING_CHARACTERS: Set<Character> = ["-", "–", "|", ":"]

    /// Fins possibles d'une mention de version (« … VOSTFR », « … (MULTI) ») : l'expression n'est cherchée que pour elles.
    private static let VERSION_ENDINGS = ["vostfr", "vost", "stfr", "vf", "vff", "vfq", "vfi", "vf2", "vo", "multi", "subs", "sub",
                                          "french", "fr", "dual"]

    private static func mayEndWithVersion(_ title: String) -> Bool {
        let end = String(title.suffix(12)).lowercased().trimEndChars([" ", ")", "]", "\t"])
        return VERSION_ENDINGS.contains { end.hasSuffix($0) }
    }

    private static func stripVersionBrackets(_ title: String) -> String {
        if !title.contains("(") && !title.contains("[") { return title }
        return BRACKET.replace(title) { match in
            var version = false
            var year: String?
            var previous: String?
            for found in WORD.findAll(match.groupValues[1]) {
                let word = found.value.uppercased()
                if VERSION_WORDS.contains(word) || RELEASE_ONLY_WORDS.contains(word) {
                    version = true
                } else if word == "FR" && previous == "TRUE" {
                    version = true
                } else if RELEASE_WORDS.contains(word) || QualityParser.isTechnical(word) {
                    // Mention de la copie.
                } else if year == nil && YEAR_WORD.matches(word) {
                    year = word
                } else {
                    return match.value
                }
                previous = word
            }
            if !version { return match.value }
            if let year = year { return " (\(year))" }
            return ""
        }
    }

    /// Version d'un film d'après son nom : mention à afficher et préférence (version française d'abord).
    public struct Version: Equatable {
        public let tag: String?
        public let rank: Int
    }

    public static func versionOf(_ name: String) -> Version { versionOf(name, MOVIE_COUNTRY.replace(cleanTitle(name), "")) }

    public static func versionOf(_ name: String, _ title: String) -> Version {
        if name == title { return Version(tag: nil, rank: RANK_FRENCH) }
        let prefix = LANGUAGE_PREFIX.find(name.trimmedK()).map { $0.groupValues[1].uppercased() }.flatMap { QualityParser.isTechnical($0) ? nil : $0 }
        var kept = WORD.findAll(title).map { $0.value.uppercased() }
        var removed: [String] = []
        for word in WORD.findAll(name).map({ $0.value.uppercased() }) {
            if let index = kept.firstIndex(of: word) { kept.remove(at: index) } else { removed.append(word) }
        }
        let pairs = zip(removed, removed.dropFirst())
        let tag: String?
        if removed.contains("TRUEFRENCH") || removed.contains("TRUEFR") || pairs.contains(where: { $0 == "TRUE" && ($1 == "FRENCH" || $1 == "FR") }) {
            tag = "TRUEFRENCH"
        } else if let found = VERSION_ORDER.first(where: { removed.contains($0) }) {
            tag = found
        } else if let prefix = prefix, prefix == "FR" || FOREIGN_PREFIXES.contains(prefix) {
            tag = prefix
        } else {
            tag = removed.contains("FR") ? "FR" : nil
        }
        let foreign = prefix != nil && FOREIGN_PREFIXES.contains(prefix!)
        let rank: Int
        switch tag {
        case "VOSTFR", "VOST", "STFR", "SUBFRENCH": rank = RANK_SUBTITLED
        case "MULTI", "MULTISUB", "MULTISUBS", "DUAL": rank = RANK_MULTI
        case "VFQ": rank = foreign ? RANK_FOREIGN : RANK_FRENCH - 1
        case nil, "TRUEFRENCH", "VFF", "VF", "VFI", "VF2", "FRENCH", "FR": rank = foreign ? RANK_FOREIGN : RANK_FRENCH
        default: rank = RANK_FOREIGN
        }
        return Version(tag: tag, rank: rank)
    }

    /// Titre réduit à ses mots en minuscules sans les mentions de version qui le terminent (« a la derive truefrench »
    /// → « a la derive ») ; [movie] : « fr » final désigne la version française.
    public static func withoutVersionWords(_ words: String, movie: Bool) -> String {
        var kept = words.splitK(" ").filter { !$0.isEmpty }
        while let last = kept.last?.uppercased() {
            let version = VERSION_WORDS.contains(last) || RELEASE_WORDS.contains(last) || QualityParser.isTechnical(last) || (movie && last == "FR")
            if !version { break }
            kept.removeLast()
        }
        return kept.joined(separator: " ")
    }

    public static let RANK_FRENCH = 4
    public static let RANK_MULTI = 2
    public static let RANK_SUBTITLED = 1
    public static let RANK_FOREIGN = 0

    private static let VERSION_ORDER = [
        "VFF", "VFQ", "VFI", "VF2", "VF", "VOSTFR", "SUBFRENCH", "STFR", "VOST", "MULTISUBS", "MULTISUB", "MULTI", "DUAL", "VO", "FRENCH",
    ]

    private static func extractYear(_ title: String) -> (String, Int?) {
        guard let match = YEAR.findAll(title).last else { return (trimSeparators(title.trimmedK()), nil) }
        let year = Int(match.groupValues[1])
        var withoutYear = title
        withoutYear.removeSubrange(match.range)
        withoutYear = QualityParser.collapseSpaces(withoutYear)
        return (trimSeparators(withoutYear).ifBlank(title.trimmedK()), year)
    }

    private static let SEPARATORS: Set<Character> = ["-", "|", ":", ".", "_", " "]

    private static func trimSeparators(_ input: String) -> String {
        var text = input.trimmedK().trimChars(SEPARATORS)
        while !text.isEmpty {
            let before = text
            let first = text.first!
            let last = text.last!
            if (first == "(" && !text.contains(")")) || (first == "[" && !text.contains("]")) || first == ")" || first == "]" {
                text = String(text.dropFirst())
            } else if (last == ")" && !text.contains("(")) || (last == "]" && !text.contains("[")) || last == "(" || last == "[" {
                text = String(text.dropLast())
            }
            text = text.trimmedK().trimChars(SEPARATORS)
            if text == before { break }
        }
        return text
    }
}
