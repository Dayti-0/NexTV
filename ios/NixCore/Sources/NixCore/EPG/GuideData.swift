import Foundation

/// Programmes gardés sur le téléphone : par identifiant de chaîne du guide, et le lien chaîne de la playlist → guide.
public struct GuideData: Codable, Sendable {
    /// Place de la chaîne dans la playlist (`Channel.position`) → identifiant du guide.
    public var mapping: [Int: String]
    /// Identifiant du guide → programmes triés par heure de début.
    public var programmes: [String: [Programme]]
    public var updatedAtMillis: Int64

    public init(mapping: [Int: String] = [:], programmes: [String: [Programme]] = [:], updatedAtMillis: Int64 = 0) {
        self.mapping = mapping
        self.programmes = programmes
        self.updatedAtMillis = updatedAtMillis
    }

    public static let empty = GuideData()

    /// Ajoute le résultat d'un guide (les chaînes déjà couvertes par un guide précédent ne sont pas remplacées).
    public mutating func add(_ result: EpgImportResult) {
        for (channel, id) in result.mapping where mapping[channel] == nil { mapping[channel] = id }
        var grouped: [String: [Programme]] = [:]
        for programme in result.programmes { grouped[programme.epgChannelId, default: []].append(programme) }
        for (id, list) in grouped where programmes[id] == nil {
            programmes[id] = list.sorted { $0.startMillis < $1.startMillis }
        }
    }

    /// Identifiant du guide d'une chaîne (la première de ses versions qui en a un).
    public func epgId(for channel: LiveChannel) -> String? {
        for version in channel.versions {
            if let id = mapping[version.position], programmes[id] != nil { return id }
        }
        return nil
    }

    public func programmes(for channel: LiveChannel) -> [Programme] {
        epgId(for: channel).flatMap { programmes[$0] } ?? []
    }

    /// Programme en cours et suivant à [time] (millisecondes).
    public func nowAndNext(for channel: LiveChannel, at time: Int64) -> (current: Programme?, next: Programme?) {
        let list = programmes(for: channel)
        guard !list.isEmpty else { return (nil, nil) }
        // Recherche dichotomique du dernier programme commencé.
        var low = 0, high = list.count - 1, found = -1
        while low <= high {
            let mid = (low + high) / 2
            if list[mid].startMillis <= time { found = mid; low = mid + 1 } else { high = mid - 1 }
        }
        if found >= 0 && list[found].stopMillis > time {
            return (list[found], found + 1 < list.count ? list[found + 1] : nil)
        }
        let next = found + 1 < list.count ? list[found + 1] : nil
        return (nil, next)
    }

    /// Programmes qui chevauchent l'intervalle [from, to).
    public func programmes(for channel: LiveChannel, from: Int64, to: Int64) -> [Programme] {
        programmes(for: channel).filter { $0.stopMillis > from && $0.startMillis < to }
    }

    /// Retire les programmes terminés avant [time] (le fichier ne grossit pas).
    public mutating func dropEnded(before time: Int64) {
        for (id, list) in programmes {
            let kept = list.filter { $0.stopMillis >= time }
            programmes[id] = kept.isEmpty ? nil : kept
        }
    }

    public var programmeCount: Int { programmes.values.reduce(0) { $0 + $1.count } }
}

/// Avancement d'un programme entre 0 et 1.
public func programmeProgress(_ programme: Programme, at time: Int64) -> Double {
    let length = Double(programme.stopMillis - programme.startMillis)
    guard length > 0 else { return 0 }
    return min(1, max(0, Double(time - programme.startMillis) / length))
}
