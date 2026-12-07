import Foundation

/// Chaîne en direct telle que les listes la montrent : toutes ses versions (qualités, son) rassemblées.
public struct LiveChannel: Identifiable, Hashable, Sendable {
    /// Clé de la chaîne (clé de version, ou place dans la playlist pour une chaîne sans nom exploitable).
    public let id: String
    public let name: String
    public let logoUrl: String?
    /// Catégorie affichée (thème quand les chaînes sont rassemblées, sinon celle de la playlist).
    public let category: String
    /// Rang dans l'ordre rangé.
    public let order: Int
    /// Versions, de la meilleure qualité à la moins bonne.
    public let versions: [Channel]
    public let french: Bool
    /// Édition régionale de France 3, `nil` pour les autres chaînes.
    public let region: FranceRegions.Region?

    public var best: Channel { versions[0] }
    public var qualities: [StreamQuality?] { versions.map(\.quality) }
}

/// Film : toutes ses copies (versions de langue, qualités) sous une seule affiche.
public struct Movie: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let year: Int?
    public let posterUrl: String?
    public let category: String
    /// Copies, de la préférée (version française, meilleure qualité) à la moins bonne.
    public let copies: [Channel]
    public let french: Bool

    public var best: Channel { copies[0] }
}

/// Série : ses épisodes rangés par saison.
public struct Series: Identifiable, Hashable, Sendable {
    public let id: String
    public let title: String
    public let year: Int?
    public let posterUrl: String?
    public let category: String
    public let seasons: [Season]
    public let french: Bool

    public var episodeCount: Int { seasons.reduce(0) { $0 + $1.episodes.count } }
}

public struct Season: Identifiable, Hashable, Sendable {
    public var id: Int { number }
    /// Numéro de la saison (0 : sans numéro).
    public let number: Int
    public let episodes: [Episode]
}

public struct Episode: Identifiable, Hashable, Sendable {
    public var id: String { key }
    /// Clé de reprise (« série|saison|épisode »).
    public let key: String
    public let number: Int?
    public let channel: Channel

    /// Titre propre de l'épisode (calculé à l'affichage : coûteux pour les 60 000 épisodes d'une grosse playlist).
    public var title: String? { ContentClassifier.episodeTitle(channel.name) }
}

/// Réglages qui changent les listes.
public struct LibraryOptions: Equatable, Sendable {
    /// « Rassembler les chaînes » : catégories par thème et noms propres (activé d'office, comme sur la télé).
    public var mergeChannels: Bool
    /// « Contenus français seulement ».
    public var frenchOnly: Bool
    /// Édition régionale de France 3 gardée (clé d'antenne), `nil` : aucune.
    public var franceRegion: String?

    public init(mergeChannels: Bool = true, frenchOnly: Bool = false, franceRegion: String? = nil) {
        self.mergeChannels = mergeChannels
        self.frenchOnly = frenchOnly
        self.franceRegion = franceRegion
    }
}

/// Catégorie d'une liste (chaînes, films ou séries), dans l'ordre d'affichage.
public struct LibraryCategory: Identifiable, Hashable, Sendable {
    public var id: String { name }
    public let name: String
    public let count: Int
}

/// Contenu d'une playlist prêt pour l'affichage : chaînes rassemblées, films regroupés, séries par saison.
public struct Library: Sendable {
    public let channels: [LiveChannel]
    public let channelCategories: [LibraryCategory]
    public let movies: [Movie]
    public let movieCategories: [LibraryCategory]
    public let series: [Series]
    public let seriesCategories: [LibraryCategory]
    /// Éditions régionales de France 3 présentes dans la playlist (pour le réglage).
    public let regions: [FranceRegions.Region]

    public static let empty = Library(channels: [], channelCategories: [], movies: [], movieCategories: [], series: [], seriesCategories: [], regions: [])

    public init(channels: [LiveChannel], channelCategories: [LibraryCategory], movies: [Movie], movieCategories: [LibraryCategory],
                series: [Series], seriesCategories: [LibraryCategory], regions: [FranceRegions.Region]) {
        self.channels = channels
        self.channelCategories = channelCategories
        self.movies = movies
        self.movieCategories = movieCategories
        self.series = series
        self.seriesCategories = seriesCategories
        self.regions = regions
    }

    /// Catégorie « Autres » des contenus sans catégorie.
    public static let uncategorized = "Autres"

    public static func build(_ playlist: [Channel], options: LibraryOptions = LibraryOptions()) -> Library {
        var live: [Channel] = []
        var movies: [Channel] = []
        var episodes: [Channel] = []
        for channel in playlist {
            switch channel.kind {
            case .LIVE: live.append(channel)
            case .MOVIE: movies.append(channel)
            case .SERIES: episodes.append(channel)
            }
        }
        let (channels, regions) = liveChannels(live, options)
        let movieList = groupMovies(movies, options)
        let seriesList = groupSeries(episodes, options)
        return Library(
            channels: channels,
            channelCategories: categories(channels.map(\.category)),
            movies: movieList,
            movieCategories: categories(movieList.map(\.category)),
            series: seriesList,
            seriesCategories: categories(seriesList.map(\.category)),
            regions: regions
        )
    }

    /// Catégories dans l'ordre de leur première apparition.
    private static func categories(_ names: [String]) -> [LibraryCategory] {
        var counts: [String: Int] = [:]
        var order: [String] = []
        for name in names {
            if counts[name] == nil { order.append(name) }
            counts[name, default: 0] += 1
        }
        return order.map { LibraryCategory(name: $0, count: counts[$0]!) }
    }

    private static func liveChannels(_ live: [Channel], _ options: LibraryOptions) -> ([LiveChannel], [FranceRegions.Region]) {
        var groups: [String: [Channel]] = [:]
        var order: [String] = []
        for channel in live {
            if LiveVariants.isSeparatorKey(channel.variantKey) || ChannelLineup.isSeparator(channel.name) { continue }
            if channel.stream.support == .UNSUPPORTED { continue }
            let key = channel.variantKey.isEmpty ? "#\(channel.position)" : channel.variantKey
            if groups[key] == nil { order.append(key) }
            groups[key, default: []].append(channel)
        }
        var regions: [FranceRegions.Region] = []
        var result: [LiveChannel] = []
        result.reserveCapacity(order.count)
        for key in order {
            let versions = groups[key]!.sorted { a, b in
                let ra = StreamQuality.rankOf(a.quality), rb = StreamQuality.rankOf(b.quality)
                return ra != rb ? ra > rb : a.position < b.position
            }
            let first = versions.min { $0.position < $1.position }!
            let region = ChannelLineup.fold(first.name).contains("3") ? FranceRegions.regionOf(first.name) : nil
            if let region = region, !regions.contains(region) { regions.append(region) }
            if let region = region, region.key != options.franceRegion { continue }
            let french = versions.contains { $0.french }
            if options.frenchOnly && !french { continue }
            let name: String
            let category: String
            if options.mergeChannels {
                name = first.niceTitle ?? first.title
                category = first.theme ?? first.groupTitle ?? uncategorized
            } else {
                name = first.title
                category = first.groupTitle ?? uncategorized
            }
            let logo = versions.lazy.compactMap(\.logoUrl).first
            let rank = options.mergeChannels ? (versions.compactMap(\.lineup).min() ?? first.position) : first.position
            result.append(LiveChannel(id: key, name: name, logoUrl: logo, category: category, order: rank, versions: versions, french: french, region: region))
        }
        result.sort { $0.order < $1.order }
        return (result, regions.sorted { $0.label < $1.label })
    }

    private static func groupMovies(_ movies: [Channel], _ options: LibraryOptions) -> [Movie] {
        var groups: [String: [Channel]] = [:]
        var order: [String] = []
        for movie in movies {
            if options.frenchOnly && !movie.french { continue }
            let key = movieKey(movie)
            if groups[key] == nil { order.append(key) }
            groups[key, default: []].append(movie)
        }
        return order.map { key in
            let copies = groups[key]!.map { ($0, ContentClassifier.versionOf($0.name, $0.title)) }.sorted { a, b in
                if a.1.rank != b.1.rank { return a.1.rank > b.1.rank }
                let qa = StreamQuality.rankOf(a.0.quality), qb = StreamQuality.rankOf(b.0.quality)
                return qa != qb ? qa > qb : a.0.position < b.0.position
            }.map(\.0)
            let first = copies[0]
            return Movie(
                id: key, title: first.title, year: copies.lazy.compactMap(\.year).first, posterUrl: copies.lazy.compactMap(\.logoUrl).first,
                category: first.groupTitle ?? uncategorized, copies: copies, french: copies.contains { $0.french }
            )
        }
    }

    /// Clé d'un film : titre réduit à ses mots, et année.
    public static func movieKey(_ movie: Channel) -> String {
        "\(ChannelLineup.words(movie.title).joined(separator: " "))|\(movie.year.map(String.init) ?? "")"
    }

    private static func groupSeries(_ episodes: [Channel], _ options: LibraryOptions) -> [Series] {
        var groups: [String: [Channel]] = [:]
        var order: [String] = []
        for episode in episodes {
            if options.frenchOnly && !episode.french { continue }
            let key = seriesKey(episode)
            if groups[key] == nil { order.append(key) }
            groups[key, default: []].append(episode)
        }
        return order.map { key in
            let all = groups[key]!
            var bySeason: [Int: [Channel]] = [:]
            for episode in all { bySeason[episode.episode?.season ?? 0, default: []].append(episode) }
            let seasons = bySeason.keys.sorted().map { number -> Season in
                // Même épisode en plusieurs copies : la première de la playlist (meilleure qualité d'abord).
                var seen = Set<Int>()
                let sorted = bySeason[number]!.sorted { a, b in
                    let ea = a.episode?.episode ?? Int.max, eb = b.episode?.episode ?? Int.max
                    if ea != eb { return ea < eb }
                    let qa = StreamQuality.rankOf(a.quality), qb = StreamQuality.rankOf(b.quality)
                    return qa != qb ? qa > qb : a.position < b.position
                }
                let unique = sorted.filter { channel in
                    guard let number = channel.episode?.episode else { return true }
                    return seen.insert(number).inserted
                }
                return Season(number: number, episodes: unique.map { channel in
                    Episode(
                        key: "\(key)|\(number)|\(channel.episode?.episode.map(String.init) ?? "p\(channel.position)")",
                        number: channel.episode?.episode,
                        channel: channel
                    )
                })
            }
            let first = all.min { $0.position < $1.position }!
            let title = first.episode?.seriesName ?? first.title
            return Series(
                id: key, title: title, year: all.lazy.compactMap(\.year).first, posterUrl: all.lazy.compactMap(\.logoUrl).first,
                category: first.groupTitle ?? uncategorized, seasons: seasons, french: all.contains { $0.french }
            )
        }
    }

    /// Clé d'une série : son titre réduit à ses mots.
    public static func seriesKey(_ episode: Channel) -> String {
        ChannelLineup.words(episode.episode?.seriesName ?? episode.title).joined(separator: " ")
    }
}

/// Recherche dans les noms, sans accents ni casse : tous les mots cherchés doivent y être.
public enum SearchMatcher {
    public static func words(_ query: String) -> [String] {
        ChannelLineup.words(query).filter { !$0.isEmpty }
    }

    public static func matches(_ name: String, _ queryWords: [String]) -> Bool {
        if queryWords.isEmpty { return true }
        let folded = ChannelLineup.fold(name)
        return queryWords.allSatisfy { folded.contains($0) }
    }
}

/// Ordre d'essai des versions d'une chaîne : la qualité qui a fonctionné la dernière fois, sinon la meilleure (4K
/// seulement si permise), puis les qualités inférieures ; les versions notées en panne en dernier.
public enum QualityPlan {
    public static func order(_ versions: [Channel], remembered: StreamQuality? = nil, allowUhd: Bool = false, broken: Set<String> = []) -> [Channel] {
        let usable = versions.filter { $0.stream.support != .UNSUPPORTED }
        var sorted = usable.sorted { a, b in
            let ra = StreamQuality.rankOf(a.quality), rb = StreamQuality.rankOf(b.quality)
            return ra != rb ? ra > rb : a.position < b.position
        }
        if !allowUhd {
            let withoutUhd = sorted.filter { $0.quality != .UHD }
            if !withoutUhd.isEmpty { sorted = withoutUhd + sorted.filter { $0.quality == .UHD } }
        }
        if let remembered = remembered {
            let rank = StreamQuality.rankOf(remembered)
            if let start = sorted.firstIndex(where: { StreamQuality.rankOf($0.quality) <= rank }), start > 0 {
                sorted = Array(sorted[start...]) + Array(sorted[..<start])
            }
        }
        let working = sorted.filter { !broken.contains($0.stream.url) }
        let failing = sorted.filter { broken.contains($0.stream.url) }
        return working + failing
    }
}
