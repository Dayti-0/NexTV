import XCTest
@testable import NixCore


/** Noms propres des catégories de films et de séries, et catégories d'autres pays. */
final class VodCategoriesTest: XCTestCase {

    /** Catégories de films et de séries d'une vraie playlist (relevées le 18/11/2026). */
    private let playlist = ["THRILLER | DRAME | GUERRE",
            "FILMS RÉCEMMENT AJOUTÉS",
            "FILMS EN 4K (HDR) !",
            "SPECTACLES | CONCERTS",
            "COMEDIE",
            "FANTASTIQUE | AVENTURE",
            "VENGEANCE",
            "FRANÇAIS",
            "DOCUMENTAIRES | EMISSION TV",
            "ANIMATION | FAMILIALE | ENFANTS",
            "ROMANCE",
            "3D (MULTI)",
            "UHD IMAX",
            "MUSICAL",
            "SC FICTION | HORREUR",
            "LEGENDAIRES | ANCIENS FILMS",
            "ESPIONNAGE | POLITIQUE",
            "MAFIA | GANG",
            "SURVIVALS | FILMS DE SURVIE",
            "MANGAS",
            "WORKOUT | SPORTS",
            "100% DOLBY VISION HDR10",
            "OSCAR 2026 (NOUVELLE MISE À JOUR)",
            "DRAME | HISTOIRE",
            "VOST ARABIC | أفلام مترجمة",
            "POLICIER | ACTION | CRIME",
            "TÉLÉFILMS",
            "MÉDIÉVALE (MOYEN AGE)",
            "ARTS MARTIAUX",
            "أفلام عربية قديمة | ANCIENS FILMS ARABES",
            "TUEUR EN SERIE",
            "CLASSIC",
            "MARITIME",
            "FILMS DE FIN D’ANNÉE",
            "WESTERN | HISTORIQUE",
            "FILMS MAGHRÈBINS (DZ/MA/TN)",
            "DANCE",
            "VOITURES | CARS",
            "BRAQUAGE",
            "BIOPIC",
            "BOX OFFICE (POPULAIRE EN CE MOMENT)",
            "COMEDIE MUSICAL",
            "COUP DE COEUR",
            "CATASTROPHE",
            "JURIDIQUE",
            "افلام عربية | FILMS ARABES",
            "NOTRE SELECTION DU MOIS ( OCTOBRE )",
            "ARNAQUE",
            "ANIMATION - ENFANT ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "CORÉENNE | KOREA SERIES ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "RECEMMENT AJOUTÉES",
            "DOCUMENTAIRE - BIOPIC ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "RÉALITÉ ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "SUPER-HEROS ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "COMEDIE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "DRAME ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "COMEDIE ANIMATION ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "BRAQUAGE & ARNAQUE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "THRILLER ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "WESTERN - HISTORIQUE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "ACTION ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "HORREUR | MYSTERE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "JEUNESSE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "SPORT ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "POLICIER ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "MEDIEVAL |MOYEN AGE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "ROMANCE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "CRIME ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "ESPIONNAGE & POLITIQUE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "SCIENCE FICTION ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "PRISON ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "AVENTURE | FANTASTIQUE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "MUSICAL ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "MAFIA & GANG ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "70'S | 80'S |OLD| CULTES",
            "4K HDR - MUTLI",
            "مسلسلات عربية | SERIES ARABES",
            "MAGHREBINE | RAMADAN",
            "رمضان 2026 | RAMADAN 2026",
            "JURIDIQUE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "مسلسلات تركية | SERIES TURQUES",
            "MEDECINE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "DISNEY +",
            "TOP SELCTION ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "TUEUR EN SERIE ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )",
            "PL Thriller-Action-Western-War-Horror",
            "PARAMOUNT+",
            "BrutX ORIGINAL"]

    func test_everyCategoryOfARealPlaylistGetsAProperName() {
        for group in playlist {
            let name = VodCategories.properName(group) ?? group
            XCTAssertFalse(name.uppercased().contains("NETFLIX"), "\(group) → \(name)")
            XCTAssertFalse(KRegex("[\\u0600-\\u06FF]").containsMatchIn(name), "\(group) → \(name)")
            XCTAssertFalse(name.contains("|") || name.contains("!"), "\(group) → \(name)")
            // Plus de nom tout en majuscules (sauf sigles courts : « UHD IMAX », « Dolby Vision HDR10 »).
            XCTAssertTrue(name.contains(where: { $0.isLowercase }) || name.count <= 8, "\(group) → \(name)")
            // Un nom propre reste le même : les catégories masquées sous ce nom le restent.
            XCTAssertEqual(name, VodCategories.properName(name), group)
        }
    }

    func test_knownNames() {
        XCTAssertEqual("Science-fiction et horreur", VodCategories.properName("SC FICTION | HORREUR"))
        XCTAssertEqual("Drame", VodCategories.properName("DRAME ( NETFLIX| PRIME | HBO | APPLE TV+ | STARZ | PARAMOUNT+ )"))
        XCTAssertEqual("Séries turques", VodCategories.properName("مسلسلات تركية | SERIES TURQUES"))
        XCTAssertEqual("Films de fin d'année", VodCategories.properName("FILMS DE FIN D’ANNÉE"))
        XCTAssertEqual("Sélection du mois", VodCategories.properName("NOTRE SELECTION DU MOIS ( NOVEMBRE )"))
        XCTAssertEqual("Oscars 2027", VodCategories.properName("OSCAR 2027 (NOUVELLE MISE À JOUR)"))
        XCTAssertEqual("Ramadan 2027", VodCategories.properName("رمضان 2027 | RAMADAN 2027"))
        XCTAssertEqual("Disney+", VodCategories.properName("DISNEY +"))
        XCTAssertNil(VodCategories.properName(nil))
        XCTAssertEqual("", VodCategories.properName(""))
    }

    func test_unknownCapitalNamesAreWrittenNormally() {
        XCTAssertEqual("Horreur et gore", VodCategories.properName("HORREUR | GORE"))
        XCTAssertEqual("Action, aventure et guerre", VodCategories.properName("ACTION | AVENTURE | GUERRE ( NETFLIX| PRIME )"))
        XCTAssertEqual("Séries VF", VodCategories.properName("Séries VF"))
    }

    func test_foreignCategoriesAreFound() {
        let foreign = Set(playlist.filter { !VodCategories.isFrench($0) }.map { VodCategories.properName($0)! })
        XCTAssertEqual(
            Set(["Films maghrébins", "Films en VOST arabe", "Anciens films arabes", "Films arabes", "Séries maghrébines",
                "Séries polonaises", "Ramadan 2026", "Séries turques", "Séries arabes"]),
            foreign
        )
        // Le nom propre aussi.
        XCTAssertFalse(VodCategories.isFrench("Séries turques"))
        XCTAssertTrue(VodCategories.isFrench("Séries coréennes"))
        XCTAssertTrue(VodCategories.isFrench(nil))
    }

    /** Catégories de films et de séries de la playlist Iron TV (relevées le 5/12/2026). */
    func test_ironTvCategories() {
        let iron = ["ACTION FR", "ADVENTURES", "ANCIENS FR", "ANIMES FR", "ANIMES SUB", "ARABIC", "COMEDIE FR", "DISNEY FR", "DOCUMENTAIRE FR",
            "DRAME FR", "ENGLISH SUB", "FAVORITE FULL.HD", "HORROR FR", "NOUVEAUTES FR 2026", "SCIENCE FICTION FR", "SPECTACLE AR",
            "SPECTACLE FR", "THRILLER FR", "TURQUES SUB", "WESTERN FR", "DISNEY+", "RAMADAN  2026", "SERIES AMAZON PRIME",
            "SERIES ANIME FR", "SERIES AR", "SERIES Apple TV+ FR", "SERIES DOC FR", "SERIES FR", "SERIES NETFLIX FR", "SERIES TURQUES",
            "SERIES VOST FR", "TELE REALITE"]
        for group in iron {
            let name = VodCategories.properName(group)!
            XCTAssertTrue(name.contains(where: { $0.isLowercase }) || name.count <= 8, "\(group) → \(name)")
            XCTAssertFalse(name.lowercased().hasSuffix(" fr"), "\(group) → \(name)")
            XCTAssertEqual(name, VodCategories.properName(name), group)
            XCTAssertEqual(VodCategories.isFrench(group), VodCategories.isFrench(name), group)
        }
        XCTAssertEqual("Nouveautés 2026", VodCategories.properName("NOUVEAUTES FR 2026"))
        XCTAssertEqual("Séries", VodCategories.properName("SERIES FR"))
        XCTAssertEqual("Apple TV+", VodCategories.properName("SERIES Apple TV+ FR"))
        XCTAssertEqual(
            Set(["Films arabes", "Spectacles arabes", "Films turcs en VOST", "Ramadan 2026", "Séries arabes", "Séries turques"]),
            Set(iron.filter { !VodCategories.isFrench($0) }.map { VodCategories.properName($0)! })
        )
    }
}
