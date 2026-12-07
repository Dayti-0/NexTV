import Foundation
#if canImport(FoundationXML)
import FoundationXML
#endif

public struct XmltvChannel: Equatable, Sendable {
    public let id: String
    public let displayNames: [String]
    public let iconUrl: String?

    public init(id: String, displayNames: [String], iconUrl: String? = nil) {
        self.id = id
        self.displayNames = displayNames
        self.iconUrl = iconUrl
    }
}

public struct XmltvProgramme: Equatable, Sendable {
    public let channelId: String
    public let startMillis: Int64
    public let stopMillis: Int64?
    public let title: String
    public let subtitle: String?
    public let description: String?
    public let category: String?
    public let year: Int?
    public let iconUrl: String?
}

public enum XmltvItem {
    case channel(XmltvChannel)
    case programme(XmltvProgramme)
}

public enum XmltvError: Error, Equatable {
    /// Le contenu n'est pas un guide XMLTV (pas d'élément racine `<tv>`).
    case invalid
}

/// Lecteur XMLTV en flux (XMLParser de Foundation) : les guides de plusieurs centaines de mégaoctets sont parcourus sans
/// être chargés en mémoire. Programmes aux horaires illisibles ou sans titre ignorés ([skippedProgrammes]).
public final class XmltvReader: NSObject, XMLParserDelegate {

    /// Chaînes dont les programmes sont lus (identifiant tel qu'écrit dans le guide) ; `nil` : tous.
    public var programmeFilter: ((String) -> Bool)?
    public private(set) var skippedProgrammes = 0

    private var onItem: ((XmltvItem) -> Void)?
    private var depth = 0
    private var rootChecked = false
    private var rootInvalid = false
    private var shouldStop = false

    // Élément de premier niveau en cours.
    private enum Current { case none, channel, programme, skipping }
    private var current = Current.none
    private var attributes: [String: String] = [:]
    // Enfant en cours (profondeur 3) et son texte.
    private var child: String?
    private var childAttributes: [String: String] = [:]
    private var text = ""

    private var names: [String] = []
    private var icon: String?
    private var title: String?
    private var subtitle: String?
    private var desc: String?
    private var categories: [String] = []
    private var year: Int?

    public override init() {}

    /// Lit tout le guide ; [onItem] reçoit chaque chaîne et chaque programme, dans l'ordre du fichier.
    public func read(_ parser: XMLParser, onItem: @escaping (XmltvItem) -> Void) throws {
        self.onItem = onItem
        parser.delegate = self
        parser.shouldProcessNamespaces = false
        parser.shouldResolveExternalEntities = false
        let finished = parser.parse()
        self.onItem = nil
        if rootInvalid || !rootChecked { throw XmltvError.invalid }
        // Fin de fichier abîmée après des programmes lus : ce qui a été lu est gardé.
        _ = finished
    }

    public func read(data: Data, onItem: @escaping (XmltvItem) -> Void) throws {
        try read(XMLParser(data: data), onItem: onItem)
    }

    public func read(stream: InputStream, onItem: @escaping (XmltvItem) -> Void) throws {
        try read(XMLParser(stream: stream), onItem: onItem)
    }

    public func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?,
                       attributes attributeDict: [String: String] = [:]) {
        depth += 1
        if !rootChecked {
            if elementName.lowercased() != "tv" {
                rootInvalid = true
                parser.abortParsing()
                return
            }
            rootChecked = true
            return
        }
        if current == .skipping { return }
        if depth == 2 {
            attributes = attributeDict
            switch elementName {
            case "channel":
                current = .channel
                names = []
                icon = nil
            case "programme":
                if let filter = programmeFilter, !filter(attributeDict["channel"] ?? "") {
                    current = .skipping
                    return
                }
                current = .programme
                title = nil
                subtitle = nil
                desc = nil
                categories = []
                year = nil
                icon = nil
            default:
                current = .skipping
            }
            return
        }
        if depth == 3 {
            child = elementName
            childAttributes = attributeDict
            text = ""
            if elementName == "icon" {
                if current == .channel {
                    icon = icon ?? attributeDict["src"]
                } else if current == .programme, icon == nil, let src = attributeDict["src"]?.trimmedK(), src.hasPrefix("http") {
                    icon = src
                }
            }
        }
    }

    public func parser(_ parser: XMLParser, foundCharacters string: String) {
        if depth >= 3 && child != nil && current != .skipping { text += string }
    }

    public func parser(_ parser: XMLParser, foundCDATA CDATABlock: Data) {
        if depth >= 3 && child != nil && current != .skipping, let string = String(data: CDATABlock, encoding: .utf8) { text += string }
    }

    public func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        defer { depth -= 1 }
        if depth == 3, let name = child, current != .skipping {
            let value = text.trimmedK()
            switch (current, name) {
            case (.channel, "display-name"):
                if !value.isEmpty { names.append(value) }
            case (.programme, "title"):
                let cleaned = GuideText.clean(value)
                if title?.isEmpty ?? true { title = cleaned }
            case (.programme, "sub-title"):
                let cleaned = GuideText.clean(value)
                if subtitle?.isEmpty ?? true { subtitle = cleaned }
            case (.programme, "desc"):
                let cleaned = GuideText.clean(value)
                if desc?.isEmpty ?? true { desc = cleaned }
            case (.programme, "category"):
                let cleaned = GuideText.clean(value)
                if !cleaned.isEmpty && !Self.UNKNOWN_CATEGORIES.contains(cleaned.lowercased()) &&
                    !categories.contains(where: { $0.lowercased() == cleaned.lowercased() }) {
                    categories.append(cleaned)
                }
            case (.programme, "date"):
                if let parsed = Int(String(value.prefix(4))), (1880...2100).contains(parsed) { year = parsed }
            default:
                break
            }
            child = nil
            text = ""
            return
        }
        if depth == 2 {
            defer { current = .none }
            switch current {
            case .channel:
                if let id = attributes["id"]?.trimmedK(), !id.isEmpty {
                    onItem?(.channel(XmltvChannel(id: id, displayNames: names, iconUrl: icon)))
                }
            case .programme:
                if let programme = makeProgramme() {
                    onItem?(.programme(programme))
                } else {
                    skippedProgrammes += 1
                }
            default:
                break
            }
        }
    }

    private func makeProgramme() -> XmltvProgramme? {
        guard let channel = attributes["channel"]?.trimmedK(), !channel.isEmpty,
              let start = XmltvTime.parse(attributes["start"]),
              let finalTitle = title, !finalTitle.isEmpty else { return nil }
        let stop = XmltvTime.parse(attributes["stop"])
        if let stop = stop, stop <= start { return nil }
        let category = categories.joined(separator: ", ")
        return XmltvProgramme(
            channelId: channel,
            startMillis: start,
            stopMillis: stop,
            title: String(finalTitle.prefix(Self.MAX_TITLE_LENGTH)),
            subtitle: subtitle.flatMap { $0.isEmpty ? nil : String($0.prefix(Self.MAX_TITLE_LENGTH)) },
            description: desc.flatMap { $0.isEmpty ? nil : String($0.prefix(Self.MAX_DESCRIPTION_LENGTH)) },
            category: category.isEmpty ? nil : String(category.prefix(Self.MAX_TITLE_LENGTH)),
            year: year,
            iconUrl: icon.map { String($0.prefix(Self.MAX_URL_LENGTH)) }
        )
    }

    private static let UNKNOWN_CATEGORIES: Set<String> = ["inconnu", "unknown", "non défini", "non defini", "n/a", "undefined", "autre", "other"]
    private static let MAX_TITLE_LENGTH = 300
    private static let MAX_DESCRIPTION_LENGTH = 2000
    private static let MAX_URL_LENGTH = 500
}

extension XmltvChannel {
    public init(_ id: String, _ displayNames: [String], _ iconUrl: String? = nil) {
        self.init(id: id, displayNames: displayNames, iconUrl: iconUrl)
    }
}
