import NixCore
import SwiftUI

/// Films : catégories, recherche, une affiche par film (ses copies rassemblées).
struct MoviesView: View {
    @EnvironmentObject private var model: AppModel
    @State private var category: String?
    @State private var query = ""

    private let columns = [GridItem(.adaptive(minimum: 108, maximum: 170), spacing: 12)]

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                CategoryBar(categories: model.library.movieCategories.map(\.name), selection: $category)
                if movies.isEmpty {
                    EmptyState(icon: "film", title: query.isEmpty ? "Aucun film" : "Aucun film trouvé",
                               message: query.isEmpty ? "La playlist ne contient pas de films." : nil)
                } else {
                    ScrollView {
                        if query.isEmpty && category == nil && !started.isEmpty {
                            ResumeRow(title: "À reprendre") {
                                ForEach(started) { movie in
                                    NavigationLink(value: movie) {
                                        ResumeCard(posterUrl: movie.posterUrl, title: movie.title, fraction: model.resumePoint(movie.id)?.fraction ?? 0)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        LazyVGrid(columns: columns, spacing: 16) {
                            ForEach(movies) { movie in
                                NavigationLink(value: movie) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        PosterView(url: movie.posterUrl, title: movie.title)
                                        if let point = model.resumePoint(movie.id), point.resumable {
                                            ThinProgress(value: point.fraction)
                                        }
                                        Text(movie.title).font(.caption).lineLimit(2).foregroundStyle(.primary)
                                        if let year = movie.year {
                                            Text(String(year)).font(.caption2).foregroundStyle(.secondary)
                                        }
                                    }
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("movie-\(movie.title)")
                            }
                        }
                        .padding()
                    }
                }
            }
            .navigationTitle("Films")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Rechercher un film")
            .navigationDestination(for: Movie.self) { movie in
                MovieDetailView(movie: movie)
            }
        }
    }

    /// Films commencés, du plus récent au plus ancien (10 au plus).
    private var started: [Movie] {
        let keys = model.continueWatching.map { $0.key }
        guard !keys.isEmpty else { return [] }
        let byId = Dictionary(model.library.movies.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        return Array(keys.compactMap { byId[$0] }.prefix(10))
    }

    private var movies: [Movie] {
        let words = SearchMatcher.words(query)
        if !words.isEmpty { return model.library.movies.filter { SearchMatcher.matches($0.title, words) } }
        guard let category = category else { return model.library.movies }
        return model.library.movies.filter { $0.category == category }
    }
}

/// Fiche d'un film : affiche, version (langue, qualité), lecture ou reprise.
struct MovieDetailView: View {
    @EnvironmentObject private var model: AppModel
    let movie: Movie
    @State private var copyIndex = 0
    @State private var playing: PlaybackRequest?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(alignment: .top, spacing: 16) {
                    PosterView(url: movie.posterUrl, title: movie.title).frame(width: 130)
                    VStack(alignment: .leading, spacing: 8) {
                        Text(movie.title).font(.title2.bold())
                        if let year = movie.year { Text(String(year)).foregroundStyle(.secondary) }
                        Text(movie.category).font(.subheadline).foregroundStyle(.secondary)
                        QualityBadge(quality: copy.quality)
                    }
                }
                if movie.copies.count > 1 {
                    Picker("Version", selection: $copyIndex) {
                        ForEach(Array(movie.copies.enumerated()), id: \.offset) { index, copy in
                            Text(versionLabel(copy)).tag(index)
                        }
                    }
                    .pickerStyle(.menu)
                }
                let point = model.resumePoint(movie.id)
                if let point = point, point.resumable {
                    Button {
                        playing = .movie(movie, copy: copy)
                    } label: {
                        Label("Reprendre à \(TimeText.position(point.positionMillis))", systemImage: "play.fill").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    ThinProgress(value: point.fraction)
                    Button {
                        model.saveResume(movie.id, position: 1, duration: point.durationMillis)
                        playing = .movie(movie, copy: copy)
                    } label: {
                        Label("Lire depuis le début", systemImage: "arrow.counterclockwise").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                } else {
                    Button {
                        playing = .movie(movie, copy: copy)
                    } label: {
                        Label("Lire", systemImage: "play.fill").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("playMovie")
                }
            }
            .padding()
        }
        .navigationTitle(movie.title)
        .navigationBarTitleDisplayMode(.inline)
        .fullScreenCover(item: $playing) { request in
            PlayerView(request: request)
        }
    }

    private var copy: Channel { movie.copies[min(copyIndex, movie.copies.count - 1)] }

    private func versionLabel(_ copy: Channel) -> String {
        let version = ContentClassifier.versionOf(copy.name, copy.title).tag ?? "VF"
        let quality = copy.quality?.label
        return [version, quality].compactMap { $0 }.joined(separator: " · ")
    }
}

/// Rangée qui défile de côté, avec un titre.
struct ResumeRow<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.headline).padding(.horizontal)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) { content() }.padding(.horizontal)
            }
        }
        .padding(.top, 8)
    }
}

/// Affiche réduite avec l'avancement de la lecture.
struct ResumeCard: View {
    let posterUrl: String?
    let title: String
    let fraction: Double

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            PosterView(url: posterUrl, title: title).frame(width: 96)
            ThinProgress(value: fraction).frame(width: 96)
            Text(title).font(.caption2).lineLimit(1).frame(width: 96, alignment: .leading)
        }
    }
}
