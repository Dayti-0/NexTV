import NixCore
import SwiftUI

/// Ce que le lecteur ouvre : une chaîne (avec la liste où zapper), un film ou un épisode.
enum PlaybackRequest: Identifiable {
    case live(LiveChannel, list: [LiveChannel])
    case movie(Movie, copy: Channel)
    case episode(Series, Episode)

    var id: String {
        switch self {
        case .live(let channel, _): return "live:\(channel.id)"
        case .movie(let movie, let copy): return "movie:\(movie.id):\(copy.position)"
        case .episode(_, let episode): return "episode:\(episode.key)"
        }
    }
}

/// Chaînes en direct : catégories (comme sur la télé), favoris, recherche, programme en cours.
struct LiveView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var settings: Settings
    @State private var category: String?
    @State private var query = ""
    @State private var playing: PlaybackRequest?

    private static let favoritesCategory = "★ Favoris"

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                CategoryBar(categories: categoryNames, selection: $category)
                if channels.isEmpty {
                    if category == Self.favoritesCategory {
                        EmptyState(icon: "star", title: "Aucun favori", message: "Touchez longuement une chaîne pour l'ajouter aux favoris.")
                    } else {
                        EmptyState(icon: "tv", title: query.isEmpty ? "Aucune chaîne" : "Aucune chaîne trouvée")
                    }
                } else {
                    TimelineView(.periodic(from: .now, by: 30)) { context in
                        List(channels) { channel in
                            Button {
                                playing = .live(channel, list: channels)
                            } label: {
                                ChannelRow(channel: channel, now: context.date)
                            }
                            .buttonStyle(.plain)
                            .listRowBackground(Color.clear)
                            .contextMenu { favoriteButton(channel) }
                            .swipeActions(edge: .trailing) { favoriteButton(channel).tint(.yellow) }
                            .accessibilityIdentifier("channel-\(channel.name)")
                        }
                        .listStyle(.plain)
                    }
                }
            }
            .navigationTitle("Direct")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .automatic), prompt: "Rechercher une chaîne")
            .refreshable { await model.refresh() }
        }
        .fullScreenCover(item: $playing) { request in
            PlayerView(request: request)
        }
    }

    private var categoryNames: [String] {
        (settings.favorites.isEmpty ? [] : [Self.favoritesCategory]) + model.library.channelCategories.map(\.name)
    }

    private var channels: [LiveChannel] {
        let words = SearchMatcher.words(query)
        let base: [LiveChannel]
        if category == Self.favoritesCategory {
            base = model.favoriteChannels
        } else if let category = category, words.isEmpty {
            base = model.library.channels.filter { $0.category == category }
        } else {
            base = model.library.channels
        }
        return words.isEmpty ? base : base.filter { SearchMatcher.matches($0.name, words) }
    }

    private func favoriteButton(_ channel: LiveChannel) -> some View {
        let favorite = settings.isFavorite(channel.id)
        return Button {
            settings.toggleFavorite(channel.id)
        } label: {
            Label(favorite ? "Retirer des favoris" : "Ajouter aux favoris", systemImage: favorite ? "star.slash" : "star")
        }
    }
}

/// Ligne d'une chaîne : logo, nom, programme en cours (avec son avancement) et suivant.
struct ChannelRow: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var settings: Settings
    let channel: LiveChannel
    let now: Date

    var body: some View {
        let programmes = model.nowAndNext(channel, at: now)
        HStack(spacing: 12) {
            ChannelLogo(url: channel.logoUrl, name: channel.name, size: 44)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(channel.name).font(.headline).lineLimit(1)
                    if settings.isFavorite(channel.id) {
                        Image(systemName: "star.fill").font(.caption2).foregroundStyle(.yellow)
                    }
                    Spacer(minLength: 4)
                    QualityBadge(quality: channel.best.quality)
                }
                if let current = programmes.current {
                    Text("\(TimeText.hour(current.startMillis))  \(current.title)")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                    ThinProgress(value: programmeProgress(current, at: Int64(now.timeIntervalSince1970 * 1000)))
                    if let next = programmes.next {
                        Text("\(TimeText.hour(next.startMillis))  \(next.title)")
                            .font(.caption)
                            .foregroundStyle(.tertiary)
                            .lineLimit(1)
                    }
                } else {
                    Text(channel.category).font(.caption).foregroundStyle(.tertiary).lineLimit(1)
                }
            }
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
    }
}
