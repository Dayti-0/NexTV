import Foundation

/// Catégories de films et de séries : nom propre (« SC FICTION | HORREUR » → « Science-fiction et horreur ») et
/// catégories d'autres pays (masquées par « Contenus français seulement »). Reprise de `VodCategories`.
public enum VodCategories {

    /// Nom affiché de la catégorie, `nil` sans catégorie.
    public static func properName(_ group: String?) -> String? {
        guard let group = group else { return nil }
        let cleaned = clean(group)
        if cleaned.isEmpty { return group }
        let key = key(cleaned)
        if let name = NAMES[key] { return name }
        for (regex, name) in PATTERNS {
            if let match = regex.find(key) { return name(match) }
        }
        if cleaned.contains(where: { $0.isLowerCaseK }) { return cleaned }
        let parts = SEPARATORS.split(cleaned).map { $0.trimmedK() }.filter { !$0.isEmpty }
            .map { $0.lowercased().capitalizedFirst() }
        return joinFrench(parts)
    }

    /// Catégorie française (ou sans pays) ; faux pour les films arabes, les séries turques…
    public static func isFrench(_ group: String?) -> Bool {
        guard let group = group, !group.isBlank else { return true }
        if ARABIC.containsMatchIn(group) { return false }
        return !FOREIGN.containsMatchIn(key(group))
    }

    private static func joinFrench(_ parts: [String]) -> String {
        switch parts.count {
        case 0: return ""
        case 1: return parts[0]
        default:
            let head = parts.dropLast().enumerated().map { $0.offset == 0 ? $0.element : $0.element.lowercased() }
            return head.joined(separator: ", ") + " et " + parts.last!.lowercased()
        }
    }

    private static func clean(_ group: String) -> String {
        var text = PLATFORMS.replace(group, " ")
        text = ARABIC_WORDS.replace(text, " ")
        text = text.replacingOccurrences(of: "!", with: " ")
        text = text.splitK("|").map { $0.trimmedK() }.filter { !$0.isEmpty }.joined(separator: " | ")
        return SPACES.replace(text, " ").trimmedK()
    }

    private static func key(_ text: String) -> String {
        let folded = TextFold.removeMarks(text.uppercased().replacingOccurrences(of: "’", with: "'"))
        return NON_WORD.replace(folded, " ").trimmedK()
    }

    private static let PLATFORMS = KRegex("\\(\\s*(NETFLIX|PRIME|HBO|APPLE|STARZ|PARAMOUNT)[^)]*\\)", ignoreCase: true)
    private static let ARABIC = KRegex("[\\u0600-\\u06FF]")
    private static let ARABIC_WORDS = KRegex("[\\u0600-\\u06FF][\\u0600-\\u06FF\\s]*")
    private static let SEPARATORS = KRegex("\\s*(\\||\\s-\\s|&|/)\\s*")
    private static let SPACES = KRegex("\\s+")
    private static let NON_WORD = KRegex("[^A-Z0-9+']+")
    private static let FOREIGN = KRegex("\\b(ARABES?|ARABIC|MAGHREB\\w*|TURQUES?|TURCS?|TURKISH|RAMADAN|POLONAISES?)\\b|^PL\\b|\\bAR$")

    private static let NAMES: [String: String] = [
        // Films
        "100 DOLBY VISION HDR10": "Dolby Vision HDR10",
        "3D MULTI": "Films en 3D",
        "ANIMATION FAMILIALE ENFANTS": "Animation et famille",
        "ARNAQUE": "Arnaque",
        "ARTS MARTIAUX": "Arts martiaux",
        "BIOPIC": "Biopics",
        "BOX OFFICE POPULAIRE EN CE MOMENT": "Box-office",
        "BRAQUAGE": "Braquage",
        "CATASTROPHE": "Catastrophe",
        "CLASSIC": "Classiques",
        "COMEDIE": "Comédie",
        "COMEDIE MUSICAL": "Comédie musicale",
        "COUP DE COEUR": "Coups de cœur",
        "DANCE": "Danse",
        "DOCUMENTAIRES EMISSION TV": "Documentaires et émissions",
        "DRAME HISTOIRE": "Drame et histoire",
        "ESPIONNAGE POLITIQUE": "Espionnage et politique",
        "FANTASTIQUE AVENTURE": "Fantastique et aventure",
        "FILMS DE FIN D'ANNEE": "Films de fin d'année",
        "FILMS EN 4K HDR": "Films en 4K HDR",
        "FILMS MAGHREBINS DZ MA TN": "Films maghrébins",
        "FILMS RECEMMENT AJOUTES": "Films ajoutés récemment",
        "FRANCAIS": "Films français",
        "JURIDIQUE": "Juridique",
        "LEGENDAIRES ANCIENS FILMS": "Films légendaires",
        "MAFIA GANG": "Mafia et gangs",
        "MANGAS": "Mangas",
        "MARITIME": "Maritime",
        "MUSICAL": "Musical",
        "MEDIEVALE MOYEN AGE": "Moyen Âge",
        "POLICIER ACTION CRIME": "Policier, action et crime",
        "ROMANCE": "Romance",
        "SC FICTION HORREUR": "Science-fiction et horreur",
        "SPECTACLES CONCERTS": "Spectacles et concerts",
        "SURVIVALS FILMS DE SURVIE": "Survie",
        "THRILLER DRAME GUERRE": "Thriller, drame et guerre",
        "TUEUR EN SERIE": "Tueurs en série",
        "TELEFILMS": "Téléfilms",
        "UHD IMAX": "UHD IMAX",
        "VENGEANCE": "Vengeance",
        "VOITURES CARS": "Voitures",
        "VOST ARABIC": "Films en VOST arabe",
        "WESTERN HISTORIQUE": "Western et historique",
        "WORKOUT SPORTS": "Sport et fitness",
        "ANCIENS FILMS ARABES": "Anciens films arabes",
        "FILMS ARABES": "Films arabes",
        // Séries
        "4K HDR MUTLI": "Séries en 4K HDR",
        "4K HDR MULTI": "Séries en 4K HDR",
        "70'S 80'S OLD CULTES": "Séries cultes",
        "ACTION": "Action",
        "ANIMATION ENFANT": "Animation et enfants",
        "AVENTURE FANTASTIQUE": "Aventure et fantastique",
        "BRAQUAGE ARNAQUE": "Braquage et arnaque",
        "BRUTX ORIGINAL": "BrutX",
        "COMEDIE ANIMATION": "Comédie animée",
        "COREENNE KOREA SERIES": "Séries coréennes",
        "CRIME": "Crime",
        "DISNEY +": "Disney+",
        "DISNEY+": "Disney+",
        "DOCUMENTAIRE BIOPIC": "Documentaires et biopics",
        "DRAME": "Drame",
        "HORREUR MYSTERE": "Horreur et mystère",
        "JEUNESSE": "Jeunesse",
        "MAGHREBINE RAMADAN": "Séries maghrébines",
        "MEDECINE": "Médecine",
        "MEDIEVAL MOYEN AGE": "Moyen Âge",
        "PARAMOUNT+": "Paramount+",
        "PL THRILLER ACTION WESTERN WAR HORROR": "Séries polonaises",
        "POLICIER": "Policier",
        "PRISON": "Prison",
        "RECEMMENT AJOUTEES": "Séries ajoutées récemment",
        "REALITE": "Téléréalité",
        "SCIENCE FICTION": "Science-fiction",
        "SPORT": "Sport",
        "SUPER HEROS": "Super-héros",
        "THRILLER": "Thriller",
        "TOP SELCTION": "Top sélection",
        "TOP SELECTION": "Top sélection",
        "SERIES TURQUES": "Séries turques",
        "SERIES ARABES": "Séries arabes",
        // Iron TV (films).
        "ACTION FR": "Action",
        "ADVENTURES": "Aventure",
        "ANCIENS FR": "Classiques",
        "ANIMES FR": "Animés",
        "ANIMES SUB": "Animés en VOST",
        "ARABIC": "Films arabes",
        "COMEDIE FR": "Comédie",
        "DISNEY FR": "Disney",
        "DOCUMENTAIRE FR": "Documentaires",
        "DRAME FR": "Drame",
        "ENGLISH SUB": "Films en VOST",
        "FAVORITE FULL HD": "Favoris Full HD",
        "HORROR FR": "Horreur",
        "SCIENCE FICTION FR": "Science-fiction",
        "SPECTACLE AR": "Spectacles arabes",
        "SPECTACLE FR": "Spectacles",
        "THRILLER FR": "Thriller",
        "TURQUES SUB": "Films turcs en VOST",
        "WESTERN FR": "Western",
        // Iron TV (séries).
        "SERIES AMAZON PRIME": "Prime Video",
        "SERIES ANIME FR": "Séries animées",
        "SERIES APPLE TV+ FR": "Apple TV+",
        "SERIES AR": "Séries arabes",
        "SERIES DOC FR": "Documentaires",
        "SERIES FR": "Séries",
        "SERIES NETFLIX FR": "Netflix",
        "SERIES VOST FR": "Séries en VOST",
        "TELE REALITE": "Téléréalité",
    ]

    private static let PATTERNS: [(KRegex, (KMatch) -> String)] = [
        (KRegex("^NOTRE SELECTION DU MOIS\\b"), { _ in "Sélection du mois" }),
        (KRegex("^OSCARS? (\\d{4})\\b"), { "Oscars \($0.groupValues[1])" }),
        (KRegex("\\bRAMADAN (\\d{4})\\b"), { "Ramadan \($0.groupValues[1])" }),
        (KRegex("^NOUVEAUTES(?: FR)? (\\d{4})$"), { "Nouveautés \($0.groupValues[1])" }),
    ]
}
