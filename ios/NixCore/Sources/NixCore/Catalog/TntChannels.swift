import Foundation

/// Chaînes gratuites de la TNT et leur numéro (numérotation de l'Arcom depuis juin 2025). Reprise de `TntChannels`.
public enum TntChannels {

    private static let NUMBERS: [String: Int] = {
        var map: [String: Int] = [:]
        func add(_ number: Int, _ names: String...) { for name in names { map[name] = number } }
        add(1, "tf1")
        add(2, "france2")
        add(3, "france3")
        add(4, "france4")
        add(5, "france5")
        add(6, "m6")
        add(7, "arte", "artefrance")
        add(8, "lcp", "lcpan", "lcppublicsenat", "lcpassembleenationale", "publicsenat")
        add(9, "w9")
        add(10, "tmc")
        add(11, "tfx")
        add(12, "gulli")
        add(13, "bfmtv", "bfm")
        add(14, "cnews")
        add(15, "lci")
        add(16, "franceinfo", "franceinfotv")
        add(17, "cstar")
        add(18, "t18", "cmitv")
        add(19, "novo19", "oftv", "ouestfrancetv")
        add(20, "tf1seriesfilms", "tf1seriefilms")
        add(21, "lequipe", "lequipetv", "lequipe21", "lachainelequipe")
        add(22, "6ter")
        add(23, "rmcstory")
        add(24, "rmcdecouverte")
        add(25, "rmclife", "cherie25")
        return map
    }()

    /// Numéro TNT d'un nom déjà normalisé ([EpgImporter.normalizeName] du nom nettoyé : « france2 »).
    public static func numberOfNormalized(_ normalizedName: String) -> Int? { NUMBERS[normalizedName] }

    /// Numéro TNT de la chaîne, ou `nil` hors de la TNT gratuite.
    public static func number(_ name: String, epgChannelId: String? = nil) -> Int? {
        if let byName = NUMBERS[EpgImporter.normalizeName(ContentClassifier.cleanTitle(name))] { return byName }
        guard let id = epgChannelId?.substringBeforeLast("."), !id.isBlank else { return nil }
        return NUMBERS[EpgImporter.normalizeName(id)]
    }
}

/// Radios : seulement ce dont le rangement des chaînes a besoin (les radios de l'appli viendront plus tard).
public enum InternetRadios {
    public static let GROUP = "Web radios"
    public static let FORMER_GROUP = "Radios Internet"
    public static let FRENCH_GROUP = "Radios françaises"

    private static let RADIO_WORDS = KRegex("\\b(radio|fm|hd|fhd|sd)\\b")
    private static let PREFIX = KRegex("^\\s*[|\\[(]?\\s*[A-Z]{2,3}\\s*[|\\])]\\s*")
    private static let NON_ALPHANUMERIC = KRegex("[^a-z0-9]+")

    public static func logoKey(_ name: String) -> String {
        let plain = TextFold.removeMarks(PREFIX.replace(name, "").lowercased())
        return NON_ALPHANUMERIC.replace(RADIO_WORDS.replace(plain, " "), "")
    }

    private static let PLAYLIST_NAMES: [String: String] = [
        "nrj": "NRJ", "rtl": "RTL", "rfm": "RFM", "rmc": "RMC", "nostalgie": "Nostalgie", "skyrock": "Skyrock",
        "europe1": "Europe 1", "europe2": "Europe 2", "vibration": "Vibration", "franceinter": "France Inter",
        "franceinfo": "franceinfo", "franceculture": "France Culture", "francemusique": "France Musique", "sudradio": "Sud Radio",
        "fip": "FIP", "mouv": "Mouv'", "cheriefm": "Chérie FM", "funradio": "Fun Radio", "rtl2": "RTL2",
    ]

    /// Nom propre d'une radio de la playlist d'après son nom, `nil` si elle n'est pas connue.
    public static func properName(_ name: String) -> String? { PLAYLIST_NAMES[logoKey(name)] }
}
