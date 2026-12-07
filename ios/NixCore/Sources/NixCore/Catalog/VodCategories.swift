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

    /// Catégorie française (ou sans pays) ; faux pour les films arabes, les séries turques… et les catégories d'un autre
    /// pays écrit en tête (Atlas : « ES · Films », « EN · Films VO » ; pas « VOST · Films »).
    public static func isFrench(_ group: String?) -> Bool {
        guard let group = group, !group.isBlank else { return true }
        if ARABIC.containsMatchIn(group) { return false }
        if let tag = COUNTRY_TAG.find(group), !FRENCH_TAGS.contains(tag.groupValues[1].uppercased()) { return false }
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

    /// Sans « FR · » en tête (Atlas : « FR · Comédie »), avec un L à la place de la lettre « Ɩ » qui l'imite (Atlas :
    /// « Séries ANIMÉES POUR ADUƖTES »), sans la liste des plateformes, sans l'arabe, sans « ! ».
    private static func clean(_ group: String) -> String {
        var text = FRENCH_TAG.replace(group, "").replacingOccurrences(of: "Ɩ", with: "L")
        text = PLATFORMS.replace(text, " ")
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
    private static let FOREIGN = KRegex(
        "\\b(ARABES?|ARABIC|ARABY|MAGHREB\\w*|TURQUES?|TURCS?|TURKISH|RAMADAN|POLONAISES?|ALGERIEN\\w*|ALGERIAN|MAROC\\w*|" +
            "TUNISIEN\\w*|ESPAGNOL\\w*|ITALIEN\\w*)\\b|^PL\\b|\\bAR$|\\bEN VO$"
    )
    /// Pays écrit en tête d'une catégorie avec un point médian (Atlas : « FR · Drame », « ES · Films »).
    private static let COUNTRY_TAG = KRegex("^\\s*([A-Za-z]{2,6})\\s*·")
    private static let FRENCH_TAG = KRegex("^\\s*FR\\s*·\\s*(?=\\S)", ignoreCase: true)
    private static let FRENCH_TAGS: Set<String> = ["FR", "VF", "VFF", "VOST", "VOSTFR"]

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
        // Atlas (films).
        "ACTION AVENTURE": "Action et aventure",
        "HISTOIRE BIOPICS": "Histoire et biopics",
        "THRILLER POLAR": "Thriller et polar",
        "FILMS HD": "Films HD",
        "FILMS CULTES": "Films cultes",
        "ES FILMS": "Films espagnols",
        "IT FILMS": "Films italiens",
        "TR FILMS": "Films turcs",
        "EN FILMS VO": "Films en VO",
        "DZ ALGERIAN FILMS": "Films algériens",
        "VOST FILMS": "Films en VOST",
        "AR ARABE": "Films arabes",
        "AR DUB": "Films doublés en arabe",
        "AR SUBT AR": "Films sous-titrés en arabe",
        // Atlas (séries).
        "SERIES ALGERIENNES": "Séries algériennes",
        "SERIES ANIMEES POUR ADULTES": "Séries animées pour adultes",
        "SERIES APPLE TV+": "Apple TV+",
        "SERIES ASIAN K DRAMA": "Séries asiatiques",
        "SERIES CANAL+": "Canal+",
        "SERIES CARTOON ARABY": "Dessins animés arabes",
        "SERIES CRAVE": "Crave",
        "SERIES DISNEY PLUS": "Disney+",
        "SERIES DOCUMENTAIRES": "Documentaires",
        "SERIES DUB AR": "Séries doublées en arabe",
        "SERIES HBO MAX": "HBO Max",
        "SERIES KIDS DESSINS ANIMES": "Dessins animés",
        "SERIES MAROCCAINES": "Séries marocaines",
        "SERIES NETFLIX": "Netflix",
        "SERIES NOVELAS": "Novelas",
        "SERIES PARAMOUNT+": "Paramount+",
        "SERIES PRIME VIDEO": "Prime Video",
        "SERIES STARZ": "Starz",
        "SERIES SUB AR": "Séries sous-titrées en arabe",
        "SERIES TF1+ M6+ FTV": "TF1+, M6+ et France TV",
        "SERIES TUNISIENNES": "Séries tunisiennes",
        "SERIES TURQUES SUB AR": "Séries turques sous-titrées en arabe",
        "SERIES VARIETY": "Séries diverses",
        "TOP SPORTS": "Sport",
        "EMISSION REALITY TV": "Émissions et téléréalité",
    ]

    private static let PATTERNS: [(KRegex, (KMatch) -> String)] = [
        (KRegex("^NOTRE SELECTION DU MOIS\\b"), { _ in "Sélection du mois" }),
        (KRegex("^OSCARS? (\\d{4})\\b"), { "Oscars \($0.groupValues[1])" }),
        (KRegex("\\bRAMADAN (\\d{4})\\b"), { "Ramadan \($0.groupValues[1])" }),
        (KRegex("^NOUVEAUTES(?: FR)? (\\d{4})$"), { "Nouveautés \($0.groupValues[1])" }),
    ]
}
