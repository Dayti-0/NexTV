import Foundation
import NixCore

/// Contenu de démonstration (essais automatiques et captures du simulateur, argument de lancement `-NixTVDemo`) :
/// une petite playlist écrite comme celles des fournisseurs, avec deux directs publics officiels (RMC Story, Euronews)
/// pour vérifier la lecture, et un guide inventé autour de l'heure actuelle.
enum Demo {
    static var isEnabled: Bool { ProcessInfo.processInfo.arguments.contains("-NixTVDemo") }

    /// Premier lancement sans playlist (écran d'accueil).
    static var startsEmpty: Bool { ProcessInfo.processInfo.arguments.contains("-NixTVEmpty") }

    /// Lecteur forcé pour l'essai (`-NixTVEngine vlc` ou `apple`).
    static var forcedEngine: EngineChoice? {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "-NixTVEngine"), index + 1 < arguments.count else { return nil }
        return EngineChoice(rawValue: arguments[index + 1])
    }

    static let rmcStory = "https://d15aro46bnpfm8.cloudfront.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-fqkqiax1078up/RMC_Story_FR.m3u8"
    static let euronews = "https://2f6c5bf4.wurl.com/master/f36d25e7e52f1ba8d7e56eb859c636563214f541/UmxheHhUVi1ldV9FdXJvbmV3c0ZyYW5jYWlzX0hMUw/playlist.m3u8"

    static let config = PlaylistConfig.m3u(name: "Démonstration", url: "https://exemple.invalid/playlist.m3u")

    static var playlistText: String {
        var lines = ["#EXTM3U"]
        func live(_ name: String, _ group: String, _ url: String, id: String? = nil) {
            lines.append("#EXTINF:-1\(id.map { " tvg-id=\"\($0)\"" } ?? "") group-title=\"\(group)\",\(name)")
            lines.append(url)
        }
        let fake = "http://exemple.invalid/live/demo/demo"
        live("|FR| RMC STORY FHD", "FR TV FULL HD", rmcStory, id: "RMCStory.fr")
        live("|FR| RMC STORY HD", "FR TV HD", rmcStory, id: "RMCStory.fr")
        for (index, name) in ["TF1", "FRANCE 2", "FRANCE 3", "FRANCE 5", "M6", "ARTE", "W9", "TMC", "BFM TV", "CNEWS", "LCI", "FRANCE INFO", "6TER"].enumerated() {
            live("|FR| \(name) FHD", "FR TV FULL HD", "\(fake)/\(index + 10).ts", id: "\(name.replacingOccurrences(of: " ", with: "")).fr")
            live("|FR| \(name) HD", "FR TV HD", "\(fake)/\(index + 40).ts", id: "\(name.replacingOccurrences(of: " ", with: "")).fr")
        }
        live("▀▄ FR ▀▄▀▄ CINEMA ▄▀▄▀", "FR TV FULL HD", "\(fake)/90.ts")
        live("|FR| CANAL+ FHD", "FR TV FULL HD", "\(fake)/91.ts", id: "CanalPlus.fr")
        live("|FR| CINE FRISSON FHD", "FR TV FULL HD", "\(fake)/92.ts", id: "CinePlusFrisson.fr")
        live("|FR| PARIS PREMIERE HD", "FR TV HD", "\(fake)/93.ts", id: "ParisPremiere.fr")
        live("|FR| BEIN SPORTS 1 FHD", "FR TV FULL HD", "\(fake)/94.ts", id: "BeinSports1.fr")
        live("|FR| EURONEWS HD", "FR TV HD", euronews, id: "Euronews.fr")
        live("|FR| CANAL J HD", "FR TV HD", "\(fake)/96.ts", id: "CanalJ.fr")
        live("|FR| FRANCE 3 ALPES HD", "FR TV HD", "\(fake)/97.ts")
        for (index, film) in ["À la dérive (Truefrench) (2018)", "Le Grand Voyage (2019)", "Dune (2021) 4K", "Les Choristes (2004)", "Intouchables (2011) FHD", "OSS 117 (2006)"].enumerated() {
            lines.append("#EXTINF:-1 group-title=\"VOD | COMEDIE\",\(film)")
            lines.append("http://exemple.invalid/movie/demo/demo/\(200 + index).mkv")
        }
        for season in 1...2 {
            for episode in 1...4 {
                lines.append("#EXTINF:-1 group-title=\"SERIES FR\",Lupin S0\(season) E0\(episode)")
                lines.append("http://exemple.invalid/series/demo/demo/\(300 + season * 10 + episode).mkv")
            }
        }
        lines.append("#EXTINF:-1 group-title=\"SERIES FR\",Dix pour cent S01 E01")
        lines.append("http://exemple.invalid/series/demo/demo/400.mkv")
        return lines.joined(separator: "\n") + "\n"
    }

    static func playlist() -> LoadedPlaylist {
        (try? PlaylistBuilder.build(text: playlistText, baseUrl: nil)) ?? LoadedPlaylist(channels: [], epgUrls: [], truncated: false)
    }

    /// Guide inventé : un programme par demi-heure ou heure, de 3 h avant à 9 h après maintenant.
    static func guide(for playlist: LoadedPlaylist) -> GuideData {
        let titles = ["Journal", "Météo", "Le grand film", "Magazine", "Série inédite", "Documentaire", "Jeu", "Talk-show", "Sport", "Dessins animés"]
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let halfHour: Int64 = 30 * 60_000
        let start = now - now % halfHour - 6 * halfHour
        var mapping: [Int: String] = [:]
        var programmes: [Programme] = []
        var seen = Set<String>()
        for channel in playlist.channels where channel.kind == .LIVE {
            guard let id = channel.tvgId?.lowercased() else { continue }
            mapping[channel.position] = id
            if !seen.insert(id).inserted { continue }
            var time = start
            var index = id.unicodeScalars.reduce(0) { $0 + Int($1.value) } % titles.count
            while time < now + 18 * halfHour {
                let length = halfHour * Int64(1 + index % 3)
                programmes.append(Programme(
                    epgChannelId: id, startMillis: time, stopMillis: time + length, title: titles[index % titles.count],
                    description: "Programme de démonstration.", category: index % 2 == 0 ? "Magazine" : "Divertissement"
                ))
                time += length
                index += 1
            }
        }
        var guide = GuideData(updatedAtMillis: now)
        guide.add(EpgImportResult(mapping: mapping, programmes: programmes, skippedProgrammes: 0, coveredEpgIds: seen, lateChannels: []))
        return guide
    }
}
