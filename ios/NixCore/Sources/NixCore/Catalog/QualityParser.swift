import Foundation

/// Repère la qualité annoncée dans le nom d'une chaîne (« TF1 FHD », « TF1 ᴴᴰ », « TF1 (720p) ») et en déduit une clé
/// commune aux différentes versions de la même chaîne. Reprise de `QualityParser` (Android).
public enum QualityParser {

    public struct Result: Equatable {
        /// Nom sans les mentions de qualité ni de codec.
        public let baseName: String
        public let quality: StreamQuality?
        /// Clé normalisée commune aux versions d'une même chaîne.
        public let variantKey: String
        /// Son annoncé par le nom : [AUDIO_MULTI], [AUDIO_DOLBY], sinon 0.
        public let audioRank: Int
    }

    /// Version en Dolby Digital (« DOLBY DIGITAL », « AC3 »).
    public static let AUDIO_DOLBY = 1
    /// Version en double audio (« DOUBLE AUDIO », « MULTI AUDIO »).
    public static let AUDIO_MULTI = 2

    private static let MULTI_AUDIO_PREFIXES: Set<String> = ["DOUBLE", "DUAL", "MULTI"]
    private static let DOLBY_TOKENS: Set<String> = ["DOLBY", "AC3", "EAC3", "DD+"]
    private static let DOLBY_SUFFIXES: Set<String> = ["DIGITAL", "PLUS", "ATMOS", "AUDIO"]

    private static let QUALITY_TOKENS: [String: StreamQuality] = {
        var map: [String: StreamQuality] = [:]
        for token in ["4K", "UHD", "2160P", "2160", "8K", "4K+", "UHD+", "HDR", "HDR10", "HDR10+", "HLG", "DOLBYVISION"] { map[token] = .UHD }
        for token in ["FHD", "FULLHD", "1080P", "1080I", "1080", "FHD+"] { map[token] = .FHD }
        for token in ["HD", "720P", "720", "HDTV", "HD+", "QHD"] { map[token] = .HD }
        for token in ["SD", "576P", "576", "480P", "480", "QSD"] { map[token] = .SD }
        for token in ["LOW", "LQ", "LD", "360P", "240P", "MOBILE"] { map[token] = .LOW }
        return map
    }()

    private static let CODEC_TOKENS: Set<String> = [
        "HEVC", "H265", "H264", "X265", "X264", "AVC", "50FPS", "60FPS", "FPS", "SDR",
        "EXCLUS", "EXCLU", "EXCLUSIF", "EXCLUSIVE", "EXCLUSIVITE",
    ]

    private static let DESCRIPTIVE_TOKENS: Set<String> = ["RESOLUTION", "QUALITE", "QUALITY", "REEL", "REELLE", "NATIVE", "NATIF", "DEFINITION"]
    private static let QUALIFIER_TOKENS: Set<String> = ["TRES", "HAUTE"]
    private static let DESCRIPTIVE_NOUNS: Set<String> = ["RESOLUTION", "QUALITE", "QUALITY", "DEFINITION"]
    private static let BACKUP_TOKEN = KRegex("(?i)(?:BKP|BACKUP)\\d*")
    private static let SEPARATE_FEEDS: Set<String> = ["fifa+"]

    private static let SUPERSCRIPTS: [Character: Character] = {
        var map: [Character: Character] = [:]
        for (s, c) in zip("ᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂ", "ABDEGHIJKLMNOPRTUVW") { map[s] = c }
        for (s, c) in zip("ᵃᵇᶜᵈᵉᶠᵍʰⁱʲᵏˡᵐⁿᵒᵖʳˢᵗᵘᵛʷˣʸᶻ", "abcdefghijklmnoprstuvwxyz") { map[s] = c }
        for (s, c) in zip("⁰¹²³⁴⁵⁶⁷⁸⁹", "0123456789") { map[s] = c }
        map["ᶠ"] = "F"
        return map
    }()

    private static let TOKEN = KRegex("[\\p{L}\\p{Nd}+]+")

    /// [word] (en majuscules) est une mention de qualité ou de codec (« FHD », « 1080P », « HEVC »).
    static func isTechnical(_ word: String) -> Bool { QUALITY_TOKENS[word] != nil || CODEC_TOKENS.contains(word) }

    public static func parse(_ name: String) -> Result {
        let normalized = normalizeSuperscripts(name)
        var best: StreamQuality?
        var kept: [String] = []
        var descriptive = 0
        var nouns = 0
        var backup = false
        var audio = 0
        let tokens = TOKEN.findAll(normalized).flatMap { splitGluedQuality($0.value) }
        var i = 0
        while i < tokens.count {
            let token = tokens[i]
            let upper = token.uppercased()
            if upper == "FULL" && i + 1 < tokens.count && tokens[i + 1].uppercased() == "HD" {
                best = maxQuality(best, .FHD)
                i += 2
                continue
            }
            if MULTI_AUDIO_PREFIXES.contains(upper) && i + 1 < tokens.count && tokens[i + 1].uppercased() == "AUDIO" {
                audio = max(audio, AUDIO_MULTI)
                i += 2
                continue
            }
            if upper == "MULTIAUDIO" {
                audio = max(audio, AUDIO_MULTI)
                i += 1
                continue
            }
            if DOLBY_TOKENS.contains(upper) {
                audio = max(audio, AUDIO_DOLBY)
                i += 1
                while upper == "DOLBY" && i < tokens.count && DOLBY_SUFFIXES.contains(tokens[i].uppercased()) { i += 1 }
                continue
            }
            let quality = QUALITY_TOKENS[upper] ?? (upper.hasSuffix("+") ? QUALITY_TOKENS[upper.trimEndChars(["+"])] : nil)
            if let quality = quality {
                best = maxQuality(best, quality)
            } else if CODEC_TOKENS.contains(upper) || CODEC_TOKENS.contains(upper.trimEndChars(["+"])) {
                // Mention technique : retirée.
            } else if BACKUP_TOKEN.matches(upper) {
                backup = true
            } else {
                kept.append(token)
                let folded = foldAccents(upper)
                if DESCRIPTIVE_TOKENS.contains(folded) { descriptive += 1 }
                if DESCRIPTIVE_NOUNS.contains(folded) { nouns += 1 }
            }
            i += 1
        }
        let dropDescriptive = best != nil && descriptive > 0
        let dropQualifiers = best != nil && nouns > 0
        if dropDescriptive {
            kept.removeAll { word in
                let folded = foldAccents(word.uppercased())
                return DESCRIPTIVE_TOKENS.contains(folded) || (dropQualifiers && QUALIFIER_TOKENS.contains(folded))
            }
        }
        let baseName = stripTokens(
            normalized, hasTokens: kept.count != tokens.count, dropDescriptive: dropDescriptive, dropQualifiers: dropQualifiers,
            backup: backup, audio: audio != 0
        ).ifBlank(name.trimmedK())
        let words = kept.map { foldAccents($0.lowercased()) }
        let shared = words.joined(separator: " ")
        let key: String
        if let best = best, words.contains(where: { SEPARATE_FEEDS.contains($0) }) {
            key = "\(shared) \(best.label.lowercased())"
        } else {
            key = shared
        }
        return Result(baseName: baseName, quality: best, variantKey: key, audioRank: audio)
    }

    /// Qualité collée au nom par un « + » (« POLAR+SD ») : deux mots ; « CANAL+ » ou « FHD+ » restent tels quels.
    private static func splitGluedQuality(_ token: String) -> [String] {
        let chars = Array(token)
        guard chars.count >= 2 else { return [token] }
        var plus = -1
        var index = chars.count - 2
        while index >= 0 {
            if chars[index] == "+" { plus = index; break }
            index -= 1
        }
        if plus <= 0 { return [token] }
        let tail = String(chars[(plus + 1)...])
        let upper = tail.uppercased()
        if QUALITY_TOKENS[upper] == nil && QUALITY_TOKENS[upper.trimEndChars(["+"])] == nil { return [token] }
        return [String(chars[0...plus]), tail]
    }

    private static func maxQuality(_ a: StreamQuality?, _ b: StreamQuality) -> StreamQuality {
        guard let a = a else { return b }
        return b.rank > a.rank ? b : a
    }

    private static let STRIP: KRegex = {
        let tokens = (Array(QUALITY_TOKENS.keys) + Array(CODEC_TOKENS)).sorted { lhs, rhs in
            lhs.count != rhs.count ? lhs.count > rhs.count : lhs < rhs
        }
        return KRegex("(?i)(?<![\\p{L}\\p{Nd}])(?:full\\s*hd|" + tokens.map(KRegex.escape).joined(separator: "|") + ")\\+*(?![\\p{L}\\p{Nd}])")
    }()

    private static let AUDIO = KRegex(
        "(?i)(?<![\\p{L}\\p{Nd}])(?:(?:double|dual|multi)[\\s_-]*audio|dolby(?:\\s+(?:digital|plus|atmos|audio))*|e?ac3|dd\\+)(?![\\p{L}\\p{Nd}+])"
    )
    private static let BACKUP = KRegex("(?i)(?<![\\p{L}\\p{Nd}])(?:bkp|backup)\\d*(?![\\p{L}\\p{Nd}])")
    private static let EXCLUSIVE_CHANNEL = KRegex("(?i)(?<![\\p{L}\\p{Nd}])cha[iî]ne(?=\\s+exclu)")
    private static let DESCRIPTIVE = KRegex(
        "(?i)(?<![\\p{L}\\p{Nd}])(?:r[eé]solution|qualit[eé]|quality|r[eé]el(?:le)?|nati(?:ve|f)|d[eé]finition)(?![\\p{L}\\p{Nd}])"
    )
    private static let QUALIFIERS = KRegex("(?i)(?<![\\p{L}\\p{Nd}])(?:tr[eèé]s|haute)(?![\\p{L}\\p{Nd}])")
    private static let EMPTY_BRACKETS = KRegex("[\\[(][\\s:.,;|/_-]*[\\])]")
    private static let OPENING_SPACES = KRegex("([\\[(])\\s+")
    private static let CLOSING_SPACES = KRegex("\\s+([\\])])")
    private static let SPACES = KRegex("\\s{2,}")

    private static func stripTokens(
        _ name: String, hasTokens: Bool, dropDescriptive: Bool, dropQualifiers: Bool, backup: Bool, audio: Bool
    ) -> String {
        let withoutQuality = hasTokens ? STRIP.replace(EXCLUSIVE_CHANNEL.replace(name, " "), " ") : name
        let withoutAudio = audio ? AUDIO.replace(withoutQuality, " ") : withoutQuality
        let stripped = backup ? BACKUP.replace(withoutAudio, " ") : withoutAudio
        let described = dropDescriptive ? DESCRIPTIVE.replace(stripped, " ") : stripped
        var text = dropQualifiers ? QUALIFIERS.replace(described, " ") : described
        text = EMPTY_BRACKETS.replace(text, " ")
        text = OPENING_SPACES.replace(text, "$1")
        text = CLOSING_SPACES.replace(text, "$1")
        text = SPACES.replace(text, " ")
        return text.trimmedK().trimChars(["-", "|", ":", "_", ".", "/", " "]).trimmedK()
    }

    private static func normalizeSuperscripts(_ text: String) -> String {
        if !text.contains(where: { SUPERSCRIPTS[$0] != nil }) { return text }
        var out = ""
        var previousWasSuperscript = false
        for c in text {
            if let mapped = SUPERSCRIPTS[c] {
                if !previousWasSuperscript, let last = out.last, last.isLetterOrDigitK { out.append(" ") }
                out += String(mapped).uppercased()
                previousWasSuperscript = true
            } else {
                if previousWasSuperscript && c.isLetterOrDigitK { out.append(" ") }
                out.append(c)
                previousWasSuperscript = false
            }
        }
        return out
    }

    private static func foldAccents(_ text: String) -> String { TextFold.removeMarks(text) }
}
