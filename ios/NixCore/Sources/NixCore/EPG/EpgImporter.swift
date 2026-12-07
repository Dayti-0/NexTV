import Foundation

/// Chaîne de la playlist à associer au guide (identifiant + noms).
public struct EpgChannelRef: Equatable, Sendable {
    public let channelId: Int
    public let tvgId: String?
    public let tvgName: String?
    public let name: String
    /// Radio : jamais de guide de télévision.
    public let radio: Bool

    public init(channelId: Int, tvgId: String?, tvgName: String?, name: String, radio: Bool = false) {
        self.channelId = channelId
        self.tvgId = tvgId
        self.tvgName = tvgName
        self.name = name
        self.radio = radio
    }
}

public struct EpgImportOptions: Sendable {
    /// Programmes terminés depuis plus longtemps : ignorés.
    public var pastWindowMillis: Int64
    /// Programmes commençant au-delà : ignorés.
    public var futureWindowMillis: Int64

    public init(pastWindowMillis: Int64 = 2 * 24 * 3_600_000, futureWindowMillis: Int64 = 8 * 24 * 3_600_000) {
        self.pastWindowMillis = pastWindowMillis
        self.futureWindowMillis = futureWindowMillis
    }
}

public struct EpgImportResult: Sendable {
    /// Chaîne de la playlist → identifiant de chaîne du guide (seulement celles qui ont des programmes).
    public let mapping: [Int: String]
    public let programmes: [Programme]
    public let skippedProgrammes: Int
    public let coveredEpgIds: Set<String>
    /// Chaînes déclarées après le début des programmes : un second passage les associe (`declared`).
    public let lateChannels: [XmltvChannel]

    public var programmeCount: Int { programmes.count }

    public init(mapping: [Int: String], programmes: [Programme], skippedProgrammes: Int, coveredEpgIds: Set<String>, lateChannels: [XmltvChannel]) {
        self.mapping = mapping
        self.programmes = programmes
        self.skippedProgrammes = skippedProgrammes
        self.coveredEpgIds = coveredEpgIds
        self.lateChannels = lateChannels
    }
}

/// Importe un guide XMLTV pour les chaînes d'une playlist : `tvg-id`, puis `tvg-name` et nom de la chaîne comparés aux
/// noms du guide, puis rapprochement souple. Reprise d'`EpgImporter` (Android).
public final class EpgImporter {
    private let options: EpgImportOptions
    private let clock: () -> Int64

    public init(options: EpgImportOptions = EpgImportOptions(), clock: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }) {
        self.options = options
        self.clock = clock
    }

    /// Lit le guide fourni par [read] (qui appelle le lecteur) : voir [XmltvReader.read].
    public func importGuide(
        channels allChannels: [EpgChannelRef],
        excludedEpgIds: Set<String> = [],
        declared: [XmltvChannel]? = nil,
        read: (XmltvReader, @escaping (XmltvItem) -> Void) throws -> Void
    ) throws -> EpgImportResult {
        let channels = allChannels.filter { !ChannelLineup.isSeparator($0.name) }
        let reader = XmltvReader()
        let now = clock()
        let windowStart = now - options.pastWindowMillis
        let windowEnd = now + options.futureWindowMillis

        var xmltvChannels: [XmltvChannel] = []
        var lateChannels: [XmltvChannel] = []
        var mapping: [Int: String]?
        var relevant = Set<String>()
        var covered = Set<String>()
        var programmes: [Programme] = []
        var openEnded: [String: XmltvProgramme] = [:]

        func emit(_ programme: XmltvProgramme, _ stop: Int64) {
            if stop <= windowStart || programme.startMillis >= windowEnd { return }
            let id = Self.normalizeId(programme.channelId)
            programmes.append(Programme(
                epgChannelId: id, startMillis: programme.startMillis, stopMillis: stop, title: programme.title,
                subtitle: programme.subtitle, description: programme.description, category: programme.category,
                year: programme.year, imageUrl: programme.iconUrl
            ))
            covered.insert(id)
        }

        try read(reader) { item in
            switch item {
            case .channel(let channel):
                if declared != nil { return }
                if mapping == nil { xmltvChannels.append(channel) } else { lateChannels.append(channel) }
            case .programme(let programme):
                if mapping == nil {
                    let found = self.match(channels, declared ?? xmltvChannels, excludedEpgIds)
                    mapping = found
                    relevant = Set(found.values)
                    let wanted = relevant
                    reader.programmeFilter = { wanted.contains(Self.normalizeId($0)) }
                }
                let id = Self.normalizeId(programme.channelId)
                if !relevant.contains(id) { return }
                if let previous = openEnded.removeValue(forKey: id) { emit(previous, programme.startMillis) }
                if let stop = programme.stopMillis { emit(programme, stop) } else { openEnded[id] = programme }
            }
        }
        let finalMapping = (mapping ?? match(channels, declared ?? xmltvChannels, excludedEpgIds)).filter { covered.contains($0.value) }
        return EpgImportResult(
            mapping: finalMapping, programmes: programmes, skippedProgrammes: reader.skippedProgrammes, coveredEpgIds: covered,
            lateChannels: lateChannels
        )
    }

    public func importGuide(data: Data, channels: [EpgChannelRef], excludedEpgIds: Set<String> = [], declared: [XmltvChannel]? = nil) throws -> EpgImportResult {
        try importGuide(channels: channels, excludedEpgIds: excludedEpgIds, declared: declared) { reader, onItem in
            try reader.read(data: data, onItem: onItem)
        }
    }

    public func importGuide(stream: InputStream, channels: [EpgChannelRef], excludedEpgIds: Set<String> = [], declared: [XmltvChannel]? = nil) throws -> EpgImportResult {
        try importGuide(channels: channels, excludedEpgIds: excludedEpgIds, declared: declared) { reader, onItem in
            try reader.read(stream: stream, onItem: onItem)
        }
    }

    /// Associe les chaînes de la playlist aux chaînes XMLTV déclarées (sans chaîne déclarée : `tvg-id` tels quels).
    public func match(_ channels: [EpgChannelRef], _ xmltvChannels: [XmltvChannel], _ excluded: Set<String>) -> [Int: String] {
        var result: [Int: String] = [:]
        if xmltvChannels.isEmpty {
            for channel in channels where !channel.radio {
                guard let id = channel.tvgId.map(Self.normalizeId), !id.isEmpty, !excluded.contains(id) else { continue }
                result[channel.channelId] = id
            }
            return result
        }
        var ids = Set<String>()
        var byName: [String: String] = [:]
        var guideNames: [String: [String]] = [:]
        let frenchFirst = Self.frenchFirst(xmltvChannels)
        for xmltv in frenchFirst {
            let id = Self.normalizeId(xmltv.id)
            if excluded.contains(id) { continue }
            ids.insert(id)
            guideNames[id, default: []].append(contentsOf: xmltv.displayNames + [xmltv.id.substringBeforeLast(".")])
            for name in xmltv.displayNames + [xmltv.id, xmltv.id.substringBeforeLast(".")] {
                let key = Self.normalizeName(name)
                if byName[key] == nil { byName[key] = id }
            }
        }
        var looseIndex: ChannelNames.Index?
        func loose() -> ChannelNames.Index {
            if let index = looseIndex { return index }
            let known = xmltvChannels.filter { !excluded.contains(Self.normalizeId($0.id)) }
            var names: [String: [String]] = [:]
            var former: [String: [String]] = [:]
            for channel in known {
                let id = Self.normalizeId(channel.id)
                names[id, default: []].append(contentsOf: channel.displayNames.isEmpty ? [channel.id.substringBeforeLast(".")] : channel.displayNames)
                former[id, default: []].append(channel.id.substringBeforeLast("."))
            }
            let index = ChannelNames.Index(names: names, formerNames: former)
            looseIndex = index
            return index
        }
        var regionalCache: [String: String]?
        func regional() -> [String: String] {
            if let cached = regionalCache { return cached }
            var antennas: [String: String] = [:]
            for xmltv in frenchFirst {
                let id = Self.normalizeId(xmltv.id)
                if excluded.contains(id) { continue }
                for name in xmltv.displayNames + [xmltv.id.substringBeforeLast(".")] {
                    if let region = FranceRegions.regionOfGuide(name), antennas[region.key] == nil { antennas[region.key] = id }
                }
            }
            regionalCache = antennas
            return antennas
        }
        for channel in channels where !channel.radio {
            let names = [channel.tvgName, channel.name].compactMap { $0 }
            let domains = names.lazy.compactMap { Self.countryDomains($0) }.first
            if let domains = domains, domains.isEmpty { continue }
            func allowed(_ id: String?) -> String? {
                guard let id = id else { return nil }
                if let domains = domains, !domains.contains(id.substringAfterLast(".", missing: "")) { return nil }
                return id
            }
            var byId = allowed(channel.tvgId.map(Self.normalizeId).flatMap { ids.contains($0) ? $0 : nil })
            if let id = byId, names.allSatisfy({ ChannelNames.contradicts($0, guideNames[id] ?? []) }) { byId = nil }
            // Chaîne de Samsung TV Plus (identifiant « FR1400002XF ») : seulement par son identifiant. Son nom est souvent
            // aussi celui d'une chaîne Pluto TV au programme différent (Atlas : « Faites entrer l'accusé » sur les deux).
            if let tvgId = channel.tvgId, Self.SAMSUNG_ID.matches(tvgId.trimmedK()) {
                if let id = byId { result[channel.channelId] = id }
                continue
            }
            var regionCache: FranceRegions.Region??
            func region() -> FranceRegions.Region? {
                if let cached = regionCache { return cached }
                let found = names.lazy.compactMap { FranceRegions.regionOf($0) }.first
                regionCache = .some(found)
                return found
            }
            var matched = byId
            if matched == nil { matched = names.lazy.compactMap { allowed(byName[Self.normalizeName($0)]) }.first }
            if matched == nil { matched = names.lazy.compactMap { allowed(byName[Self.normalizeName(ContentClassifier.cleanTitle($0))]) }.first }
            if matched == nil, let region = region() { matched = allowed(regional()[region.key]) }
            if matched == nil { matched = names.lazy.compactMap { allowed(loose().find(ContentClassifier.cleanTitle($0))) }.first }
            if matched == nil, region() != nil { matched = allowed(byName[Self.FRANCE_3]) }
            if let matched = matched { result[channel.channelId] = matched }
        }
        return result
    }

    /// Même nom dans plusieurs pays : la chaîne française d'abord (tri stable).
    private static func frenchFirst(_ channels: [XmltvChannel]) -> [XmltvChannel] {
        channels.filter { $0.id.lowercased().hasSuffix(".fr") } + channels.filter { !$0.id.lowercased().hasSuffix(".fr") }
    }

    /// Version des règles d'import : un guide importé avec une version antérieure est réimporté. 15 : radios d'une
    /// catégorie de radios jamais associées au guide de la chaîne de télé du même nom ; chaînes de Samsung TV Plus
    /// seulement par leur identifiant.
    public static let VERSION = 15

    /// Identifiant d'une chaîne de Samsung TV Plus (« FR1400002XF », « FRBD19000095S ») : au moins cinq chiffres.
    private static let SAMSUNG_ID = KRegex("^FR(?=(?:[A-Z]*\\d){5})[0-9A-Z]{9,11}$")
    private static let FRANCE_3 = "france3"

    public static func normalizeId(_ id: String) -> String { id.trimmedK().lowercased() }

    private static let COUNTRY_PREFIX = KRegex("^[\\s|\\[(]*([A-Z]{2,3})\\s*(?:[|:\\])]|-\\s)")

    /// Suffixes des identifiants du guide permis pour une chaîne marquée d'un pays étranger ; `nil` : aucune limite.
    static func countryDomains(_ name: String) -> Set<String>? {
        guard let code = COUNTRY_PREFIX.find(name)?.groupValues[1] else { return nil }
        switch code {
        case "FR", "FRA": return nil
        case "BE", "CH", "LU": return [code.lowercased(), "fr"]
        case "DE", "AT", "GER": return ["de"]
        case "UK", "GB", "EN", "ENG": return ["uk"]
        case "US", "USA": return ["us"]
        case "CA": return ["ca"]
        case "ES", "ESP": return ["es"]
        case "PT": return ["pt"]
        case "BR": return ["br"]
        case "AR", "ARA", "DZ", "MA", "TN": return ["ar"]
        case "SN": return ["sn"]
        case "CI": return ["ci"]
        case "CN": return ["cn"]
        case "AF": return ["af"]
        case "IT", "ITA", "PL", "TR", "TUR", "NL", "RU", "RO", "GR", "SE", "DK", "NO", "FI", "IN", "HR", "BA", "AL", "CZ",
             "AM", "RS", "HU", "BG", "UA", "IL", "IR", "PK", "JP", "KR", "MX", "LAT", "SW", "SWE", "BH", "ZA", "SI", "MK", "ME", "SK",
             "LT", "LV", "EE", "IS", "EX", "YU":
            return []
        default:
            return nil
        }
    }

    private static let lock = NSLock()
    private nonisolated(unsafe) static var normalizedNames: [String: String] = [:]
    private static let NON_ALPHANUMERIC = KRegex("[^\\p{L}\\p{Nd}]+")
    private static let LEADING_ZEROS = KRegex("(?<!\\d)0+(?=\\d)")

    /// Minuscules, sans accents ni ponctuation ; « + » → « plus », « & » → « et », zéros de tête retirés.
    public static func normalizeName(_ name: String) -> String {
        lock.lock()
        if let cached = normalizedNames[name] { lock.unlock(); return cached }
        lock.unlock()
        let spelled = name.trimmedK().lowercased().replacingOccurrences(of: "+", with: "plus").replacingOccurrences(of: "&", with: "et")
        let computed = NON_ALPHANUMERIC.replace(LEADING_ZEROS.replace(TextFold.removeMarks(spelled), ""), "")
        lock.lock()
        if normalizedNames.count > 40_000 { normalizedNames.removeAll() }
        normalizedNames[name] = computed
        lock.unlock()
        return computed
    }
}
