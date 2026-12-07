import Foundation
import NixCore

/// Fichiers de l'appli (dossier « Application Support », hors sauvegarde iCloud) : playlist lue, guide, reprises.
enum Storage {
    static let directory: URL = {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        var url = base.appendingPathComponent("NixTV", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
        return url
    }()

    static var playlistFile: URL { directory.appendingPathComponent("playlist.json") }
    static var guideFile: URL { directory.appendingPathComponent("guide.json") }
    static var resumeFile: URL { directory.appendingPathComponent("reprises.json") }

    static func read<T: Decodable>(_ type: T.Type, from url: URL) -> T? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }

    static func write<T: Encodable>(_ value: T, to url: URL) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        try? data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    static func remove(_ url: URL) {
        try? FileManager.default.removeItem(at: url)
    }

    /// Dossier temporaire pour les téléchargements de guides.
    static var temporary: URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("NixTV", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
}

/// Playlist lue, gardée sur le téléphone avec sa date.
struct CachedPlaylist: Codable {
    var playlist: LoadedPlaylist
    var loadedAt: Date
}

/// Où reprendre un film ou un épisode.
struct ResumePoint: Codable, Equatable {
    var positionMillis: Int64
    var durationMillis: Int64
    var updatedAt: Date

    /// Vu à plus de 95 % : terminé.
    var finished: Bool { durationMillis > 0 && positionMillis * 100 / durationMillis >= 95 }
    var fraction: Double { durationMillis > 0 ? min(1, Double(positionMillis) / Double(durationMillis)) : 0 }
    /// Reprise proposée seulement après 30 s et avant la fin.
    var resumable: Bool { positionMillis >= 30_000 && !finished }
}

/// Réglages de l'appli (UserDefaults).
final class Settings: ObservableObject {
    private let defaults: UserDefaults

    @Published var mergeChannels: Bool { didSet { defaults.set(mergeChannels, forKey: "mergeChannels") } }
    @Published var frenchOnly: Bool { didSet { defaults.set(frenchOnly, forKey: "frenchOnly") } }
    @Published var franceRegion: String? { didSet { defaults.set(franceRegion, forKey: "franceRegion") } }
    @Published var allowUhd: Bool { didSet { defaults.set(allowUhd, forKey: "allowUhd") } }
    @Published var engine: EngineChoice { didSet { defaults.set(engine.rawValue, forKey: "engine") } }
    @Published var favorites: [String] { didSet { defaults.set(favorites, forKey: "favorites") } }

    /// Qualité qui a fonctionné, par chaîne (gardée une heure, comme sur la télé).
    private var workingQualities: [String: [String: Any]] {
        get { defaults.dictionary(forKey: "workingQualities") as? [String: [String: Any]] ?? [:] }
        set { defaults.set(newValue, forKey: "workingQualities") }
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        mergeChannels = defaults.object(forKey: "mergeChannels") as? Bool ?? true
        frenchOnly = defaults.bool(forKey: "frenchOnly")
        franceRegion = defaults.string(forKey: "franceRegion")
        allowUhd = defaults.bool(forKey: "allowUhd")
        engine = EngineChoice(rawValue: defaults.string(forKey: "engine") ?? "") ?? .automatic
        favorites = defaults.stringArray(forKey: "favorites") ?? []
    }

    var libraryOptions: LibraryOptions {
        LibraryOptions(mergeChannels: mergeChannels, frenchOnly: frenchOnly, franceRegion: franceRegion)
    }

    func isFavorite(_ id: String) -> Bool { favorites.contains(id) }

    func toggleFavorite(_ id: String) {
        if let index = favorites.firstIndex(of: id) { favorites.remove(at: index) } else { favorites.append(id) }
    }

    func workingQuality(for channel: String) -> StreamQuality? {
        guard let entry = workingQualities[channel], let name = entry["q"] as? String,
              let at = entry["t"] as? Double, Date().timeIntervalSince1970 - at < 3600 else { return nil }
        return StreamQuality(rawValue: name)
    }

    func rememberWorkingQuality(_ quality: StreamQuality?, for channel: String) {
        var all = workingQualities
        all[channel] = ["q": (quality ?? .HD).rawValue, "t": Date().timeIntervalSince1970]
        workingQualities = all
    }

    func resetAll() {
        for key in ["mergeChannels", "frenchOnly", "franceRegion", "allowUhd", "engine", "favorites", "workingQualities"] {
            defaults.removeObject(forKey: key)
        }
    }
}

/// Lecteur utilisé.
enum EngineChoice: String, CaseIterable, Identifiable {
    /// Lecteur d'Apple pour le HLS, VLC pour le reste (MPEG-TS, MKV…).
    case automatic
    case vlc
    case apple

    var id: String { rawValue }

    var label: String {
        switch self {
        case .automatic: return "Automatique"
        case .vlc: return "VLC"
        case .apple: return "Lecteur d'Apple"
        }
    }
}
