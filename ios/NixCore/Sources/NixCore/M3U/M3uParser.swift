import Foundation

/// Entrée brute d'une playlist M3U, avant résolution de l'adresse du flux.
public struct M3uEntry: Equatable, Sendable {
    public var title: String?
    public var url: String
    public var duration: Double?
    /// Attributs de `#EXTINF` (`tvg-id`, `tvg-logo`, `group-title`…), clés en minuscules.
    public var attributes: [String: String]
    public var group: String?
    public var headers: [String: String]
    public var drmProtected: Bool
    public var hasExtInf: Bool
}

public struct M3uPlaylist: Equatable, Sendable {
    public var headerAttributes: [String: String]
    public var entries: [M3uEntry]
    public var hasHeader: Bool
    public var truncated: Bool
    public var isHlsMedia: Bool

    /// Guides XMLTV annoncés par l'en-tête (`url-tvg`, `x-tvg-url`, `tvg-url`), séparés par des virgules.
    public var epgUrls: [String] {
        var result: [String] = []
        for key in ["url-tvg", "x-tvg-url", "tvg-url"] {
            guard let value = headerAttributes[key] else { continue }
            for part in value.splitK(",") {
                let trimmed = part.trimmedK()
                if !trimmed.isEmpty && !result.contains(trimmed) { result.append(trimmed) }
            }
        }
        return result
    }
}

/// Analyseur M3U / M3U8 tolérant (`#EXTM3U`, `#EXTINF` et ses attributs, `#EXTGRP`, `#EXTVLCOPT`, `#EXTHTTP`, `#KODIPROP`,
/// listes d'adresses sans `#EXTINF`, fins de ligne Unix / Windows / Mac). Reprise de `M3uParser` (Android).
public struct M3uParser {
    public var maxEntries: Int
    public var maxLineLength: Int

    public init(maxEntries: Int = 250_000, maxLineLength: Int = 64 * 1024) {
        self.maxEntries = maxEntries
        self.maxLineLength = maxLineLength
    }

    public enum ParseError: Error { case lineTooLong }

    public func parse(_ text: String) throws -> M3uPlaylist {
        var entries: [M3uEntry] = []
        var playlist = try parse(text) { entry, _ in entries.append(entry) }
        playlist.entries = entries
        return playlist
    }

    /// Lecture entrée par entrée : [onEntry] reçoit chaque entrée et vrai si l'en-tête `#EXTM3U` a déjà été lu.
    public func parse(_ text: String, onEntry: (M3uEntry, Bool) throws -> Void) throws -> M3uPlaylist {
        var entryCount = 0
        var header: [String: String] = [:]
        var headerSeen = false
        var pending: ExtInf?
        var pendingGroup: String?
        var pendingHeaders: [String: String] = [:]
        var pendingDrm = false
        var truncated = false
        var first = true

        var result: M3uPlaylist?
        try forEachLine(text) { raw in
            var lineText = raw
            if first {
                first = false
                if lineText.hasPrefix("\u{FEFF}") { lineText.removeFirst() }
            }
            if lineText.count > maxLineLength { throw ParseError.lineTooLong }
            let line = lineText.trimmedK()
            if line.isEmpty { return true }
            if line.hasPrefix("#") {
                if line.startsWithIgnoringCase("#EXTM3U") {
                    if !headerSeen {
                        headerSeen = true
                        header = AttributeParser.parse(String(line.dropFirst(7))).attributes
                    }
                } else if line.startsWithIgnoringCase("#EXTINF:") {
                    pending = ExtInf.parse(String(line.dropFirst(8)))
                } else if line.startsWithIgnoringCase("#EXTGRP:") {
                    let group = String(line.dropFirst(8)).trimmedK()
                    pendingGroup = group.isEmpty ? nil : group
                } else if line.startsWithIgnoringCase("#EXTVLCOPT:") {
                    if let (key, value) = parseVlcOption(String(line.dropFirst(11))) { pendingHeaders[key] = value }
                } else if line.startsWithIgnoringCase("#EXTHTTP:") {
                    for (key, value) in parseJsonHeaders(String(line.dropFirst(9))) { pendingHeaders[key] = value }
                } else if line.startsWithIgnoringCase("#KODIPROP:") {
                    if let (key, value) = splitKeyValue(String(line.dropFirst(10))) {
                        switch key.lowercased() {
                        case "inputstream.adaptive.license_type", "inputstream.adaptive.license_key",
                             "inputstream.adaptive.drm", "inputstream.adaptive.drm_legacy":
                            pendingDrm = true
                        case "inputstream.adaptive.stream_headers", "inputstream.adaptive.manifest_headers":
                            for (k, v) in HttpHeaderValues.parseKodi(value) { pendingHeaders[k] = v }
                        default:
                            break
                        }
                    }
                } else if entryCount == 0 && Self.HLS_TAGS.contains(where: { line.startsWithIgnoringCase($0) }) {
                    result = M3uPlaylist(headerAttributes: header, entries: [], hasHeader: headerSeen, truncated: false, isHlsMedia: true)
                    return false
                }
                return true
            }
            if entryCount >= maxEntries {
                truncated = true
                return false
            }
            let info = pending
            entryCount += 1
            let groupTitle = info?.attributes["group-title"]?.trimmedK()
            let entry = M3uEntry(
                title: info?.title,
                url: line,
                duration: info?.duration,
                attributes: info?.attributes ?? [:],
                group: (groupTitle?.isEmpty == false ? groupTitle : nil) ?? pendingGroup,
                headers: HttpHeaderValues.sanitize(pendingHeaders),
                drmProtected: pendingDrm,
                hasExtInf: info != nil
            )
            try onEntry(entry, headerSeen)
            pending = nil
            pendingGroup = nil
            pendingHeaders = [:]
            pendingDrm = false
            return true
        }
        return result ?? M3uPlaylist(headerAttributes: header, entries: [], hasHeader: headerSeen, truncated: truncated, isHlsMedia: false)
    }

    /// Lignes séparées par `\n`, `\r\n` ou `\r` ; [body] rend faux pour arrêter. Parcours des octets UTF-8 (bien plus
    /// rapide que les caractères pour une playlist de 100 Mo) : les fins de ligne sont des octets ASCII.
    private func forEachLine(_ text: String, _ body: (String) throws -> Bool) throws {
        let bytes = text.utf8
        var start = bytes.startIndex
        var index = bytes.startIndex
        while index < bytes.endIndex {
            let byte = bytes[index]
            if byte == 0x0A || byte == 0x0D {
                if try !body(String(text[start..<index])) { return }
                var next = bytes.index(after: index)
                if byte == 0x0D && next < bytes.endIndex && bytes[next] == 0x0A { next = bytes.index(after: next) }
                index = next
                start = next
            } else {
                index = bytes.index(after: index)
            }
        }
        if start < bytes.endIndex { _ = try body(String(text[start...])) }
    }

    private func parseVlcOption(_ option: String) -> (String, String)? {
        guard let (key, value) = splitKeyValue(option) else { return nil }
        let header: String
        switch key.lowercased() {
        case "http-user-agent": header = "User-Agent"
        case "http-referrer", "http-referer": header = "Referer"
        case "http-origin": header = "Origin"
        case "http-cookie": header = "Cookie"
        default: return nil
        }
        return (header, value.trimmedK().trimChars(["\""]))
    }

    private func splitKeyValue(_ text: String) -> (String, String)? {
        guard let separator = text.firstIndex(of: "="), separator > text.startIndex else { return nil }
        return (String(text[..<separator]).trimmedK(), String(text[text.index(after: separator)...]).trimmedK())
    }

    private func parseJsonHeaders(_ json: String) -> [String: String] {
        var result: [String: String] = [:]
        for match in Self.JSON_STRING_PAIR.findAll(json) {
            result[HttpHeaderValues.canonicalName(unescapeJson(match.groupValues[1]))] = unescapeJson(match.groupValues[2])
        }
        return result
    }

    private func unescapeJson(_ value: String) -> String {
        if !value.contains("\\") { return value }
        let chars = Array(value)
        var out = ""
        var i = 0
        while i < chars.count {
            let c = chars[i]
            if c != "\\" || i + 1 >= chars.count {
                out.append(c)
                i += 1
                continue
            }
            let next = chars[i + 1]
            switch next {
            case "n": out.append("\n")
            case "t": out.append("\t")
            case "r": out.append("\r")
            case "u":
                let end = min(i + 6, chars.count)
                if let code = UInt32(String(chars[(i + 2)..<max(i + 2, end)]), radix: 16), let scalar = Unicode.Scalar(code) {
                    out.append(Character(scalar))
                    i += 6
                    continue
                }
                out.append(next)
            default: out.append(next)
            }
            i += 2
        }
        return out
    }

    private static let HLS_TAGS = [
        "#EXT-X-TARGETDURATION", "#EXT-X-STREAM-INF", "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-MEDIA:", "#EXT-X-PLAYLIST-TYPE",
        "#EXT-X-I-FRAME-STREAM-INF", "#EXT-X-KEY", "#EXT-X-MAP", "#EXT-X-ENDLIST",
    ]

    private static let JSON_STRING_PAIR = KRegex("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
}

/// Contenu d'une ligne `#EXTINF:<durée> <attributs>,<titre>`.
struct ExtInf {
    let duration: Double?
    let attributes: [String: String]
    let title: String?

    static func parse(_ content: String) -> ExtInf {
        let chars = Array(content)
        var i = 0
        while i < chars.count && chars[i].isWhitespaceK { i += 1 }
        let durationStart = i
        while i < chars.count && !chars[i].isWhitespaceK && chars[i] != "," { i += 1 }
        let duration = Double(String(chars[durationStart..<i]))
        let parsed = AttributeParser.parse(chars, start: i)
        let title = parsed.title?.trimmedK()
        return ExtInf(duration: duration, attributes: parsed.attributes, title: title?.isEmpty == false ? title : nil)
    }
}

/// Attributs `clé="valeur"`, `clé='valeur'` ou `clé=valeur`, éventuellement suivis de `,titre`.
enum AttributeParser {
    struct Parsed {
        let attributes: [String: String]
        let title: String?
    }

    static func parse(_ text: String) -> Parsed { parse(Array(text), start: 0) }

    static func parse(_ text: [Character], start: Int) -> Parsed {
        var attributes: [String: String] = [:]
        var i = start
        let n = text.count
        while i < n {
            while i < n && text[i].isWhitespaceK { i += 1 }
            if i >= n { break }
            if text[i] == "," { return Parsed(attributes: attributes, title: String(text[(i + 1)...])) }
            let keyStart = i
            while i < n && text[i] != "=" && text[i] != "," && !text[i].isWhitespaceK { i += 1 }
            let key = String(text[keyStart..<i])
            if i >= n || text[i] != "=" { continue }
            i += 1
            let value: String
            if i < n && (text[i] == "\"" || text[i] == "'") {
                let quote = text[i]
                if let close = text[(i + 1)...].firstIndex(of: quote) {
                    value = String(text[(i + 1)..<close])
                    i = close + 1
                } else {
                    value = String(text[(i + 1)...])
                    i = n
                }
            } else {
                let valueStart = i
                while i < n && !text[i].isWhitespaceK && text[i] != "," { i += 1 }
                value = String(text[valueStart..<i])
            }
            if !key.isEmpty { attributes[key.lowercased()] = value.trimmedK() }
        }
        return Parsed(attributes: attributes, title: nil)
    }
}

/// En-têtes HTTP déclarés dans une playlist : on écarte ce qui casserait la requête.
public enum HttpHeaderValues {
    private static let TOKEN = KRegex("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$")
    private static let FORBIDDEN: Set<String> = ["host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer"]
    private static let CANONICAL: [String: String] = [
        "user-agent": "User-Agent", "referer": "Referer", "referrer": "Referer", "origin": "Origin", "cookie": "Cookie",
        "authorization": "Authorization", "accept": "Accept",
    ]

    public static func canonicalName(_ name: String) -> String {
        let trimmed = name.trimmedK()
        return CANONICAL[trimmed.lowercased()] ?? trimmed
    }

    public static func sanitize(_ headers: [String: String]) -> [String: String] {
        var result: [String: String] = [:]
        for (rawName, rawValue) in headers {
            let name = canonicalName(rawName)
            if !TOKEN.matches(name) || FORBIDDEN.contains(name.lowercased()) { continue }
            let value = rawValue.trimmedK()
            if value.isEmpty || value.unicodeScalars.contains(where: { !(0x20...0x7e).contains($0.value) && $0 != "\t" }) { continue }
            result[name] = value
        }
        return result
    }

    /// En-têtes au format Kodi : `User-Agent=xxx&Referer=yyy`, valeurs encodées en URL.
    public static func parseKodi(_ spec: String) -> [String: String] {
        var result: [String: String] = [:]
        for part in spec.splitK("&") {
            guard let separator = part.firstIndex(of: "="), separator > part.startIndex else { continue }
            let name = percentDecode(String(part[..<separator]))
            let value = percentDecode(String(part[part.index(after: separator)...]))
            result[canonicalName(name)] = value
        }
        return result
    }

    /// Décodage `%XX` sans transformer `+`.
    public static func percentDecode(_ value: String) -> String {
        if !value.contains("%") { return value }
        let utf8 = Array(value.utf8)
        var bytes: [UInt8] = []
        var i = 0
        while i < utf8.count {
            if utf8[i] == UInt8(ascii: "%") && i + 2 < utf8.count,
               let hex = UInt8(String(decoding: utf8[(i + 1)...(i + 2)], as: UTF8.self), radix: 16) {
                bytes.append(hex)
                i += 3
                continue
            }
            bytes.append(utf8[i])
            i += 1
        }
        return String(decoding: bytes, as: UTF8.self)
    }
}
