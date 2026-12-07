import Foundation

/// Nature d'une entrée de playlist : chaîne en direct, film ou épisode de série.
public enum ContentKind: String, Codable, Sendable {
    case LIVE, MOVIE, SERIES
}

/// Qualité déclarée par le nom de l'entrée (« TF1 FHD », « TF1 HD »…) ; [rank] : ordre de préférence.
public enum StreamQuality: String, Codable, CaseIterable, Sendable {
    case LOW, SD, HD, FHD, UHD

    public var rank: Int {
        switch self {
        case .LOW: return 0
        case .SD: return 1
        case .HD: return 3
        case .FHD: return 4
        case .UHD: return 5
        }
    }

    public var label: String { self == .UHD ? "4K" : rawValue }

    /// Rang d'une version sans mention de qualité : entre SD et HD.
    public static let unknownRank = 2

    public static func rankOf(_ quality: StreamQuality?) -> Int { quality?.rank ?? unknownRank }

    /// Qualité d'une image de [width] × [height] pixels : la largeur compte autant que la hauteur.
    public static func fromSize(_ width: Int?, _ height: Int?) -> StreamQuality? {
        let w = width ?? 0
        let h = height ?? 0
        if w <= 0 && h <= 0 { return nil }
        if w >= 3200 || h >= 1800 { return .UHD }
        if w >= 1800 || h >= 1000 { return .FHD }
        if w >= 1200 || h >= 700 { return .HD }
        if w >= 600 || h >= 400 { return .SD }
        return .LOW
    }
}

/// Épisode d'une série, d'après le nom de l'entrée (« Série S01 E02 »).
public struct EpisodeInfo: Codable, Hashable, Sendable {
    public var seriesName: String
    public var season: Int?
    public var episode: Int?

    public init(_ seriesName: String, _ season: Int?, _ episode: Int?) {
        self.seriesName = seriesName
        self.season = season
        self.episode = episode
    }
}

/// Format de flux déduit de l'adresse : indice pour le choix du lecteur, jamais une garantie.
public enum StreamFormat: String, Codable, Sendable {
    case HLS, DASH, SMOOTH_STREAMING, PROGRESSIVE, MPEG_TS, RTSP, UDP, UNKNOWN
}

public enum StreamSupport: String, Codable, Sendable {
    case SUPPORTED, LIMITED, UNSUPPORTED
}

/// Flux d'une chaîne : adresse absolue et en-têtes HTTP déclarés par la playlist (User-Agent, Referer…).
public struct StreamDescriptor: Codable, Hashable, Sendable {
    public var url: String
    public var headers: [String: String]
    public var format: StreamFormat
    public var support: StreamSupport

    public init(_ url: String, headers: [String: String] = [:], format: StreamFormat = .UNKNOWN, support: StreamSupport = .SUPPORTED) {
        self.url = url
        self.headers = headers
        self.format = format
        self.support = support
    }
}

/// Chaîne (ou film, ou épisode) d'une playlist. Mêmes champs que `tv.nextv.core.model.Channel` d'Android.
public struct Channel: Codable, Hashable, Sendable {
    /// Ordre d'apparition dans la playlist.
    public var position: Int
    public var name: String
    public var stream: StreamDescriptor
    public var groupTitle: String?
    public var logoUrl: String?
    public var tvgId: String?
    public var tvgName: String?
    public var channelNumber: String?
    public var kind: ContentKind
    /// Titre nettoyé (sans pays, qualité ni année).
    public var title: String
    /// Clé commune aux versions d'une même chaîne.
    public var variantKey: String
    public var quality: StreamQuality?
    public var year: Int?
    public var episode: EpisodeInfo?
    public var catchupDays: Int
    /// Son annoncé par le nom (double audio, Dolby), 0 sinon.
    public var audio: Int
    /// Rang dans l'ordre « rangé » (TNT, Canal+, cinéma…), `nil` : celui de la playlist.
    public var lineup: Int?
    /// Catégorie par thème quand les chaînes sont rassemblées (« Cinéma »).
    public var theme: String?
    /// Nom propre quand les chaînes sont rassemblées (« Ciné+ Frisson »).
    public var niceTitle: String?
    /// Chaîne ou contenu français (réglage « Contenus français seulement »).
    public var french: Bool

    public init(
        position: Int,
        name: String,
        stream: StreamDescriptor,
        groupTitle: String? = nil,
        logoUrl: String? = nil,
        tvgId: String? = nil,
        tvgName: String? = nil,
        channelNumber: String? = nil,
        kind: ContentKind = .LIVE,
        title: String? = nil,
        variantKey: String = "",
        quality: StreamQuality? = nil,
        year: Int? = nil,
        episode: EpisodeInfo? = nil,
        catchupDays: Int = 0,
        audio: Int = 0,
        lineup: Int? = nil,
        theme: String? = nil,
        niceTitle: String? = nil,
        french: Bool = true
    ) {
        self.position = position
        self.name = name
        self.stream = stream
        self.groupTitle = groupTitle
        self.logoUrl = logoUrl
        self.tvgId = tvgId
        self.tvgName = tvgName
        self.channelNumber = channelNumber
        self.kind = kind
        self.title = title ?? name
        self.variantKey = variantKey
        self.quality = quality
        self.year = year
        self.episode = episode
        self.catchupDays = catchupDays
        self.audio = audio
        self.lineup = lineup
        self.theme = theme
        self.niceTitle = niceTitle
        self.french = french
    }

    /// Copie modifiée (équivalent de `copy(...)` en Kotlin).
    public func with(_ change: (inout Channel) -> Void) -> Channel {
        var copy = self
        change(&copy)
        return copy
    }
}

/// Programme d'un guide, horaires en millisecondes depuis 1970 (UTC).
public struct Programme: Codable, Hashable, Sendable {
    public var epgChannelId: String
    public var startMillis: Int64
    public var stopMillis: Int64
    public var title: String
    public var subtitle: String?
    public var description: String?
    public var category: String?
    public var year: Int?
    public var imageUrl: String?

    public init(
        epgChannelId: String,
        startMillis: Int64,
        stopMillis: Int64,
        title: String,
        subtitle: String? = nil,
        description: String? = nil,
        category: String? = nil,
        year: Int? = nil,
        imageUrl: String? = nil
    ) {
        self.epgChannelId = epgChannelId
        self.startMillis = startMillis
        self.stopMillis = stopMillis
        self.title = title
        self.subtitle = subtitle
        self.description = description
        self.category = category
        self.year = year
        self.imageUrl = imageUrl
    }
}
