import Foundation

/// Adresse d'un flux telle qu'écrite dans la playlist : adresse relative résolue, en-têtes Kodi (`url|User-Agent=…`)
/// séparés, format deviné. Reprise simplifiée de `StreamUrlInspector`.
public enum StreamUrlInspector {
    private static let SCHEME = KRegex("^([a-zA-Z][a-zA-Z0-9+.\\-]*):")
    private static let HINT_PARAMETERS = ["output", "type", "format", "extension"]
    private static let HLS_EXTENSIONS: Set<String> = ["m3u8", "m3u"]
    private static let PROGRESSIVE_EXTENSIONS: Set<String> = [
        "mts", "m2ts", "mp4", "m4v", "mkv", "webm", "mov", "flv", "avi", "mp3", "aac", "m4a", "ogg", "opus", "flac", "wav",
    ]

    public static func inspect(_ rawUrl: String, baseUrl: String?, declaredHeaders: [String: String] = [:], drmProtected: Bool = false) -> StreamDescriptor {
        let (urlPart, kodiHeaders) = splitKodiHeaders(rawUrl.trimmedK())
        var merged = declaredHeaders
        for (key, value) in kodiHeaders { merged[key] = value }
        let headers = merged.isEmpty ? [:] : HttpHeaderValues.sanitize(merged)
        var scheme = SCHEME.find(urlPart)?.groupValues[1].lowercased()
        if let found = scheme {
            let chars = Array(urlPart)
            if chars.count > found.count + 1 && chars[found.count + 1].isDigitK && !urlPart.contains("://") { scheme = nil }
        }
        guard let scheme = scheme else {
            guard let base = baseUrl.flatMap(URL.init(string:)), let resolved = URL(string: urlPart, relativeTo: base)?.absoluteURL else {
                return StreamDescriptor(urlPart, headers: headers, format: .UNKNOWN, support: .UNSUPPORTED)
            }
            return http(resolved.absoluteString, headers, drmProtected)
        }
        switch scheme {
        case "http", "https":
            guard URL(string: urlPart) != nil else { return StreamDescriptor(urlPart, headers: headers, format: .UNKNOWN, support: .UNSUPPORTED) }
            return http(urlPart, headers, drmProtected)
        case "rtsp", "rtsps", "udp", "rtmp", "rtmps", "mms":
            // Lus par VLC seulement.
            return StreamDescriptor(urlPart, headers: headers, format: scheme == "udp" ? .UDP : .RTSP, support: drmProtected ? .UNSUPPORTED : .LIMITED)
        default:
            return StreamDescriptor(urlPart, headers: headers, format: .UNKNOWN, support: .UNSUPPORTED)
        }
    }

    /// Format probable d'après le chemin et les paramètres usuels (`output=m3u8`, `type=hls`…).
    public static func guessFormat(_ url: String) -> StreamFormat {
        guard let components = URLComponents(string: url) else { return .UNKNOWN }
        let path = components.path.lowercased()
        let lastSegment = path.substringAfterLast("/")
        let ext = lastSegment.contains(".") ? lastSegment.substringAfterLast(".") : ""
        let hints = (components.queryItems ?? []).filter { HINT_PARAMETERS.contains($0.name) }.compactMap { $0.value?.lowercased() }
        if HLS_EXTENSIONS.contains(ext) || hints.contains(where: { $0 == "m3u8" || $0 == "hls" }) { return .HLS }
        if ext == "mpd" || hints.contains(where: { $0 == "mpd" || $0 == "dash" }) { return .DASH }
        if ext == "ism" || ext == "isml" || (path.hasSuffix("/manifest") && path.contains(".ism")) { return .SMOOTH_STREAMING }
        if ext == "ts" || hints.contains(where: { $0 == "ts" || $0 == "mpegts" }) { return .MPEG_TS }
        if PROGRESSIVE_EXTENSIONS.contains(ext) { return .PROGRESSIVE }
        return .UNKNOWN
    }

    /// Sépare `url|Nom=valeur&Nom2=valeur2` en adresse et en-têtes.
    public static func splitKodiHeaders(_ raw: String) -> (String, [String: String]) {
        guard let pipe = raw.firstIndex(of: "|") else { return (raw, [:]) }
        let spec = String(raw[raw.index(after: pipe)...])
        if !spec.contains("=") { return (String(raw[..<pipe]), [:]) }
        return (String(raw[..<pipe]).trimmedK(), HttpHeaderValues.parseKodi(spec))
    }

    private static func http(_ url: String, _ headers: [String: String], _ drmProtected: Bool) -> StreamDescriptor {
        StreamDescriptor(url, headers: headers, format: guessFormat(url), support: drmProtected ? .UNSUPPORTED : .SUPPORTED)
    }
}

public enum PlaylistError: Error, Equatable {
    case empty
    case htmlInsteadOfPlaylist
    case notAPlaylist
    case noChannels
}

/// Playlist lue et rangée : chaînes, films et épisodes, guides annoncés par l'en-tête.
public struct LoadedPlaylist: Codable, Sendable {
    public var channels: [Channel]
    public var epgUrls: [String]
    public var truncated: Bool

    public init(channels: [Channel], epgUrls: [String], truncated: Bool) {
        self.channels = channels
        self.epgUrls = epgUrls
        self.truncated = truncated
    }
}

/// Conversion d'une playlist M3U en chaînes rangées, comme `M3uPlaylistLoader.read` d'Android (sans le réseau).
public enum PlaylistBuilder {

    /// [text] : contenu de la playlist ; [baseUrl] : adresse effective (après redirections) pour les adresses relatives.
    public static func build(text: String, baseUrl: String?, parser: M3uParser = M3uParser()) throws -> LoadedPlaylist {
        let head = String(text.prefix(512)).trimmedK().lowercased()
        if head.isEmpty { throw PlaylistError.empty }
        if head.hasPrefix("<!doctype html") || head.hasPrefix("<html") { throw PlaylistError.htmlInsteadOfPlaylist }
        if head.hasPrefix("<?xml") || head.hasPrefix("<tv") || head.hasPrefix("{") || head.hasPrefix("[") { throw PlaylistError.notAPlaylist }

        var entries: [M3uEntry] = []
        let playlist: M3uPlaylist
        do {
            playlist = try parser.parse(text) { entry, headerSeen in
                if !headerSeen && !entry.hasExtInf && !entry.url.contains("://") { return }
                entries.append(entry)
            }
        } catch {
            throw PlaylistError.notAPlaylist
        }
        let channels = convert(entries, baseUrl: baseUrl)
        if playlist.isHlsMedia, let base = baseUrl {
            let stream = StreamUrlInspector.inspect(base, baseUrl: nil)
            let single = Channel(position: 0, name: "Flux", stream: stream.format == .UNKNOWN ? StreamDescriptor(base, format: .HLS) : stream)
            return LoadedPlaylist(channels: [single], epgUrls: [], truncated: false)
        }
        if channels.isEmpty { throw playlist.hasHeader ? PlaylistError.noChannels : PlaylistError.notAPlaylist }
        return LoadedPlaylist(channels: arrange(channels), epgUrls: playlist.epgUrls, truncated: playlist.truncated)
    }

    /// Entrées converties en chaînes, films et épisodes, par morceaux sur tous les cœurs du processeur (une grosse
    /// playlist compte 100 000 entrées) ; l'ordre de la playlist est gardé.
    static func convert(_ entries: [M3uEntry], baseUrl: String?) -> [Channel] {
        let count = entries.count
        if count == 0 { return [] }
        let chunkSize = 2_000
        let chunks = (count + chunkSize - 1) / chunkSize
        var results = [[Channel]](repeating: [], count: chunks)
        let lock = NSLock()
        DispatchQueue.concurrentPerform(iterations: chunks) { chunk in
            let start = chunk * chunkSize
            let end = min(count, start + chunkSize)
            var groupQualities: [String: StreamQuality?] = [:]
            var converted: [Channel] = []
            converted.reserveCapacity(end - start)
            for index in start..<end { converted.append(toChannel(index, entries[index], baseUrl, &groupQualities)) }
            lock.lock()
            results[chunk] = converted
            lock.unlock()
        }
        return results.flatMap { $0 }
    }

    /// Versions regroupées, ordre rangé, catégorie par thème et nom propre de chaque chaîne.
    public static func arrange(_ channels: [Channel]) -> [Channel] {
        let grouped = LiveVariants.preferBetterAudio(ChannelLineup.mergeVersions(LiveVariants.unify(channels)))
        let arrangements = ChannelLineup.arrange(grouped)
        if arrangements.isEmpty { return grouped }
        return grouped.map { channel in
            guard let arrangement = arrangements[channel.position] else { return channel }
            return channel.with {
                $0.lineup = arrangement.lineup
                $0.theme = arrangement.theme
                $0.niceTitle = arrangement.name
                $0.french = arrangement.french
            }
        }
    }

    static func toChannel(_ position: Int, _ entry: M3uEntry, _ baseUrl: String?, _ groupQualities: inout [String: StreamQuality?]) -> Channel {
        let stream = StreamUrlInspector.inspect(entry.url, baseUrl: baseUrl, declaredHeaders: entry.headers, drmProtected: entry.drmProtected)
        let attributes = entry.attributes
        let fallbackName = stream.url.substringBefore("?").trimEndChars(["/"]).substringAfterLast("/")
        let name = entry.title
            ?? attributes["tvg-name"].flatMap { $0.isBlank ? nil : $0 }
            ?? (fallbackName.isBlank ? nil : fallbackName)
            ?? "#\(position + 1)"
        let classified = ContentClassifier.classify(name, stream.url, entry.group, attributes)
        let readable = classified.kind == .LIVE ? LiveVariants.readableName(name) : name
        let classification = readable == name ? classified : ContentClassifier.classify(readable, stream.url, entry.group, attributes)
        let live = classification.kind == .LIVE
        let quality = live ? QualityParser.parse(readable) : nil
        // Chaîne « événement » qui écrit le programme du moment dans son nom (« DAZN FR 14|  Venise vs. Sassuolo | … ») :
        // clé tirée de son créneau, la même chaque jour.
        let slot = live ? LiveVariants.eventSlot(readable) : nil
        let variantKey = slot.map { QualityParser.parse($0).variantKey } ?? quality?.variantKey
        // Radios « ICI » (ex-France Bleu) : jamais rassemblées avec l'édition régionale de France 3 du même nom.
        let key = variantKey.map { LiveVariants.key($0, radio: ChannelLineup.mayHoldRadios(entry.group)) } ?? ""
        var logo: String?
        if let raw = attributes["tvg-logo"], !raw.isBlank {
            if (raw.startsWithIgnoringCase("https://") || raw.startsWithIgnoringCase("http://")) && !raw.contains(where: { $0.isWhitespaceK }) {
                logo = raw
            } else {
                let inspected = StreamUrlInspector.inspect(raw, baseUrl: baseUrl)
                logo = inspected.support == .SUPPORTED ? inspected.url : nil
            }
        }
        func nonBlank(_ value: String?) -> String? { value.flatMap { $0.isBlank ? nil : $0 } }
        return Channel(
            position: position,
            name: live ? readable : name,
            stream: stream,
            groupTitle: live ? entry.group : VodCategories.properName(entry.group),
            logoUrl: logo,
            tvgId: nonBlank(attributes["tvg-id"]),
            tvgName: nonBlank(attributes["tvg-name"]),
            channelNumber: nonBlank(attributes["tvg-chno"]),
            kind: classification.kind,
            title: slot.flatMap { _ in LiveVariants.eventTitle(readable) } ?? quality?.baseName ?? classification.title,
            variantKey: live && ChannelLineup.isSeparator(name) ? LiveVariants.separatorKey(key) : key,
            quality: live ? quality?.quality : vodQuality(name, entry.group, &groupQualities),
            year: classification.year,
            episode: classification.episode,
            audio: quality?.audioRank ?? 0,
            french: live || VodCategories.isFrench(entry.group)
        )
    }

    private static func vodQuality(_ name: String, _ group: String?, _ groupQualities: inout [String: StreamQuality?]) -> StreamQuality? {
        if let quality = QualityParser.parse(name).quality { return quality }
        guard let group = group else { return nil }
        if let known = groupQualities[group] { return known }
        let quality = QualityParser.parse(group).quality
        let kept: StreamQuality? = quality == .LOW ? nil : quality
        groupQualities[group] = .some(kept)
        return kept
    }
}

/// Compte Xtream Codes : serveur, identifiant et mot de passe donnés par le fournisseur. Reprise de `XtreamAccount`.
public struct XtreamAccount: Equatable, Codable, Sendable, CustomStringConvertible {
    public let server: String
    public let username: String
    public let password: String

    public init(server: String, username: String, password: String) {
        self.server = server
        self.username = username
        self.password = password
    }

    /// Ne révèle jamais les identifiants (journaux).
    public var description: String { "XtreamAccount(***)" }

    /// Lien de la playlist M3U du compte (`get.php`, `m3u_plus`, sortie `ts`), `nil` si le serveur est invalide.
    public func playlistUrl() -> String? { url(path: "get.php", extra: [("type", "m3u_plus"), ("output", "ts")]) }

    /// Guide du fournisseur (`xmltv.php`).
    public func xmltvUrl() -> String? { url(path: "xmltv.php", extra: []) }

    private func url(path: String, extra: [(String, String)]) -> String? {
        guard let root = Self.serverUrl(server) else { return nil }
        var query = [("username", username), ("password", password)] + extra
        query = query.map { ($0.0, Self.encode($0.1)) }
        return root + path + "?" + query.map { "\($0.0)=\($0.1)" }.joined(separator: "&")
    }

    private static func encode(_ value: String) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        return value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
    }

    /// Racine du serveur (« http://hôte:port/ ») : `http://` ajouté s'il manque ; chemin, paramètres et identifiants ignorés.
    public static func serverUrl(_ input: String) -> String? {
        let trimmed = input.trimmedK()
        if trimmed.isEmpty || trimmed.contains(where: { $0 == " " || $0.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }) }) {
            return nil
        }
        let text = trimmed.contains("://") ? trimmed : "http://\(trimmed)"
        guard let components = URLComponents(string: text), let scheme = components.scheme?.lowercased(),
              scheme == "http" || scheme == "https", let host = components.host, !host.isEmpty else { return nil }
        var root = "\(scheme)://\(host.lowercased())"
        if let port = components.port { root += ":\(port)" }
        return root + "/"
    }

    /// Compte d'un lien de playlist Xtream (`…/get.php?username=…&password=…`), sinon `nil`.
    public static func parse(_ url: String) -> XtreamAccount? {
        guard let components = URLComponents(string: url.trimmedK()), components.path.split(separator: "/").last == "get.php",
              let username = components.queryItems?.first(where: { $0.name == "username" })?.value, !username.isEmpty,
              let password = components.queryItems?.first(where: { $0.name == "password" })?.value,
              let root = serverUrl(url.trimmedK()) else { return nil }
        return XtreamAccount(server: root.trimEndChars(["/"]), username: username, password: password)
    }
}

extension XtreamAccount {
    public init(_ server: String, _ username: String, _ password: String) {
        self.init(server: server, username: username, password: password)
    }
}
