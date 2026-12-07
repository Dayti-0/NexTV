import NixCore
import SwiftUI

/// Séries : catégories, recherche, une affiche par série.
struct SeriesView: View {
    @EnvironmentObject private var model: AppModel
    @State private var category: String?
    @State private var query = ""

    private let columns = [GridItem(.adaptive(minimum: 108, maximum: 170), spacing: 12)]

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                CategoryBar(categories: model.library.seriesCategories.map(\.name), selection: $category)
                if series.isEmpty {
                    EmptyState(icon: "rectangle.stack", title: query.isEmpty ? "Aucune série" : "Aucune série trouvée",
                               message: query.isEmpty ? "La playlist ne contient pas de séries." : nil)
                } else {
                    ScrollView {
                        if query.isEmpty && category == nil && !started.isEmpty {
                            ResumeRow(title: "À reprendre") {
                                ForEach(started) { entry in
                                    NavigationLink(value: entry.show) {
                                        ResumeCard(posterUrl: entry.show.posterUrl, title: entry.show.title, fraction: entry.point.fraction)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        LazyVGrid(columns: columns, spacing: 16) {
                            ForEach(series) { show in
                                NavigationLink(value: show) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        PosterView(url: show.posterUrl, title: show.title)
                                        Text(show.title).font(.caption).lineLimit(2).foregroundStyle(.primary)
                                        Text(show.seasons.count > 1 ? "\(show.seasons.count) saisons" : "\(show.episodeCount) épisode\(show.episodeCount > 1 ? "s" : "")")
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("series-\(show.title)")
                            }
                        }
                        .padding()
                    }
                }
            }
            .navigationTitle("Séries")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Rechercher une série")
            .navigationDestination(for: Series.self) { show in
                SeriesDetailView(series: show)
            }
        }
    }

    /// Séries dont un épisode est commencé, de la plus récente à la plus ancienne (10 au plus).
    private var started: [StartedSeries] {
        let points = model.continueWatching
        guard !points.isEmpty else { return [] }
        let byId = Dictionary(model.library.series.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        var seen = Set<String>()
        var result: [StartedSeries] = []
        for (key, point) in points {
            // Clé d'un épisode : « série|saison|épisode ».
            let seriesId = String(key.split(separator: "|", maxSplits: 1, omittingEmptySubsequences: false).first ?? "")
            guard let show = byId[seriesId], seen.insert(seriesId).inserted else { continue }
            result.append(StartedSeries(show: show, point: point))
            if result.count == 10 { break }
        }
        return result
    }

    private var series: [Series] {
        let words = SearchMatcher.words(query)
        if !words.isEmpty { return model.library.series.filter { SearchMatcher.matches($0.title, words) } }
        guard let category = category else { return model.library.series }
        return model.library.series.filter { $0.category == category }
    }
}

/// Fiche d'une série : saisons, épisodes, reprise de l'épisode commencé.
struct SeriesDetailView: View {
    @EnvironmentObject private var model: AppModel
    let series: Series
    @State private var seasonNumber: Int?
    @State private var playing: PlaybackRequest?

    var body: some View {
        List {
            Section {
                HStack(alignment: .top, spacing: 16) {
                    PosterView(url: series.posterUrl, title: series.title).frame(width: 110)
                    VStack(alignment: .leading, spacing: 6) {
                        Text(series.title).font(.title3.bold())
                        if let year = series.year { Text(String(year)).foregroundStyle(.secondary) }
                        Text(series.category).font(.subheadline).foregroundStyle(.secondary)
                        if let next = nextEpisode {
                            Button {
                                playing = .episode(series, next)
                            } label: {
                                Label(label(for: next), systemImage: "play.fill")
                            }
                            .buttonStyle(.borderedProminent)
                            .padding(.top, 6)
                        }
                    }
                }
                .listRowBackground(Color.clear)
            }
            if series.seasons.count > 1 {
                Section {
                    Picker("Saison", selection: Binding(get: { currentSeason.number }, set: { seasonNumber = $0 })) {
                        ForEach(series.seasons) { season in
                            Text(season.number == 0 ? "Autres" : "Saison \(season.number)").tag(season.number)
                        }
                    }
                    .pickerStyle(.menu)
                }
            }
            Section(currentSeason.number == 0 ? "Épisodes" : "Saison \(currentSeason.number)") {
                ForEach(currentSeason.episodes) { episode in
                    Button {
                        playing = .episode(series, episode)
                    } label: {
                        EpisodeRow(episode: episode, point: model.resumePoint(episode.key))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(series.title)
        .navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(item: $playing) { request in
            PlayerView(request: request)
        }
    }

    private var currentSeason: Season {
        if let number = seasonNumber, let season = series.seasons.first(where: { $0.number == number }) { return season }
        // Saison de l'épisode commencé le plus récemment, sinon la première.
        if let started = startedEpisode, let season = series.seasons.first(where: { $0.episodes.contains(started) }) { return season }
        return series.seasons[0]
    }

    private var allEpisodes: [Episode] { series.seasons.flatMap(\.episodes) }

    private var startedEpisode: Episode? {
        allEpisodes.compactMap { episode in model.resumePoint(episode.key).map { (episode, $0) } }
            .max { $0.1.updatedAt < $1.1.updatedAt }?.0
    }

    /// Épisode à lancer : celui commencé, ou le suivant du dernier terminé, sinon le premier.
    private var nextEpisode: Episode? {
        guard let started = startedEpisode, let point = model.resumePoint(started.key) else { return allEpisodes.first }
        if !point.finished { return started }
        guard let index = allEpisodes.firstIndex(of: started), index + 1 < allEpisodes.count else { return started }
        return allEpisodes[index + 1]
    }

    private func label(for episode: Episode) -> String {
        let point = model.resumePoint(episode.key)
        let name = shortName(episode)
        if let point = point, point.resumable { return "Reprendre \(name)" }
        return "Lire \(name)"
    }

    private func shortName(_ episode: Episode) -> String {
        let season = series.seasons.first { $0.episodes.contains(episode) }?.number ?? 0
        guard let number = episode.number else { return "l'épisode" }
        return season > 0 ? "S\(season) É\(number)" : "épisode \(number)"
    }
}

struct EpisodeRow: View {
    let episode: Episode
    let point: ResumePoint?

    var body: some View {
        HStack(spacing: 12) {
            Text(episode.number.map { "\($0)" } ?? "•")
                .font(.headline.monospacedDigit())
                .frame(width: 34)
                .foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 4) {
                Text(episode.title ?? (episode.number.map { "Épisode \($0)" } ?? episode.channel.title)).lineLimit(2)
                if let point = point, point.positionMillis > 0 {
                    if point.finished {
                        Label("Vu", systemImage: "checkmark").font(.caption).foregroundStyle(.secondary)
                    } else {
                        ThinProgress(value: point.fraction)
                    }
                }
            }
            Spacer()
            QualityBadge(quality: episode.channel.quality)
            Image(systemName: "play.circle").foregroundStyle(.secondary)
        }
        .contentShape(Rectangle())
    }
}

/// Série commencée et l'avancement de son dernier épisode.
struct StartedSeries: Identifiable {
    let show: Series
    let point: ResumePoint
    var id: String { show.id }
}
