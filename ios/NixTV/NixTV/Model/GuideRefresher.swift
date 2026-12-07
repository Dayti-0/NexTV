import Foundation
import NixCore

/// Guide des programmes : les mêmes sources que sur la télé, dans le même ordre (le premier guide qui a une chaîne
/// l'emporte) : xmltvfr.fr, Pluto TV, Plex, Samsung TV Plus, epgshare01 France et Rakuten, puis le guide du fournisseur
/// (compte Xtream) et ceux annoncés par la playlist.
enum GuideRefresher {
    static let frenchGuide = "https://xmltvfr.fr/xmltv/xmltv.xml.gz"
    static let extraGuides = [
        "https://i.mjh.nz/PlutoTV/fr.xml.gz",
        "https://i.mjh.nz/Plex/fr.xml.gz",
        "https://i.mjh.nz/SamsungTVPlus/fr.xml.gz",
        "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz",
        "https://epgshare01.online/epgshare01/epg_ripper_RAKUTEN1.xml.gz",
    ]

    /// Guide gardé 12 h avant d'être retéléchargé.
    static let maxAge: TimeInterval = 12 * 3600

    /// Sur le téléphone : 6 h de programmes passés et 3 jours à venir (mémoire et place).
    static let options = EpgImportOptions(pastWindowMillis: 6 * 3_600_000, futureWindowMillis: 3 * 24 * 3_600_000)

    struct Progress {
        let step: Int
        let total: Int
        let label: String
    }

    /// Télécharge et lit tous les guides pour les chaînes de [channels] ; une source en panne est sautée.
    static func refresh(
        channels: [Channel],
        config: PlaylistConfig?,
        headerUrls: [String],
        progress: @escaping @Sendable (Progress) -> Void
    ) async -> GuideData {
        var sources: [(label: String, url: String)] = [("xmltvfr.fr", frenchGuide)]
        sources += extraGuides.map { (URL(string: $0)?.host ?? "guide", $0) }
        if let provider = config?.providerGuideUrl { sources.append(("guide du fournisseur", provider)) }
        for url in headerUrls where !sources.contains(where: { $0.url == url }) { sources.append(("guide de la playlist", url)) }

        let refs = channels.filter { $0.kind == .LIVE && !ChannelLineup.isSeparator($0.name) }.map {
            EpgChannelRef(
                channelId: $0.position, tvgId: $0.tvgId, tvgName: $0.tvgName, name: $0.name,
                // Radio : par son nom, ou par sa catégorie (Atlas : « FR | France Info » dans « Radio »).
                radio: ChannelLineup.isRadioName($0.name) || ChannelLineup.isRadioGroup($0.groupTitle)
            )
        }
        var guide = GuideData()
        var covered = Set<String>()
        for (index, source) in sources.enumerated() {
            if Task.isCancelled { break }
            progress(Progress(step: index + 1, total: sources.count, label: source.label))
            let remaining = refs.filter { guide.mapping[$0.channelId] == nil }
            if remaining.isEmpty { break }
            guard let url = URL(string: source.url) else { continue }
            do {
                let file = try await Network.downloadFile(url, name: "guide\(index)")
                defer { Storage.remove(file) }
                let excluded = covered
                let result = try await Task.detached(priority: .utility) { () throws -> EpgImportResult in
                    let importer = EpgImporter(options: options)
                    guard let stream = InputStream(url: file) else { throw UserFacingError(message: "Guide illisible.") }
                    var first = try importer.importGuide(stream: stream, channels: remaining, excludedEpgIds: excluded)
                    // Guides qui déclarent chaque chaîne juste avant ses programmes : second passage pour elles.
                    if !first.lateChannels.isEmpty, let again = InputStream(url: file) {
                        let late = try importer.importGuide(stream: again, channels: remaining.filter { first.mapping[$0.channelId] == nil },
                                                            excludedEpgIds: excluded.union(first.coveredEpgIds), declared: first.lateChannels)
                        first = EpgImportResult(
                            mapping: first.mapping.merging(late.mapping) { a, _ in a },
                            programmes: first.programmes + late.programmes,
                            skippedProgrammes: first.skippedProgrammes + late.skippedProgrammes,
                            coveredEpgIds: first.coveredEpgIds.union(late.coveredEpgIds),
                            lateChannels: []
                        )
                    }
                    return first
                }.value
                guide.add(result)
                covered.formUnion(result.coveredEpgIds)
            } catch {
                // Source indisponible : les suivantes complètent.
                continue
            }
        }
        guide.updatedAtMillis = Int64(Date().timeIntervalSince1970 * 1000)
        return guide
    }
}
