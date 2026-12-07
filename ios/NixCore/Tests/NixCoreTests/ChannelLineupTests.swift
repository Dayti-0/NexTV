import XCTest
@testable import NixCore


final class ChannelLineupTest: XCTestCase {

    private func key(_ name: String) -> String { LiveVariants.key(QualityParser.parse(name).variantKey) }

    func test_spellings_of_one_name_from_one_quality_to_another_are_one_key() {
        XCTAssertEqual(key("|FR| TELETOON +1 SD"), key("|FR| TELETOON+ 1 HD"))
        XCTAssertEqual(key("|FR| DISNEY CHANNEL+1 HD"), key("|FR| DISNEY CHANNEL +1 FHD"))
        XCTAssertEqual(key("|FR| CHASSE & PÊCHE SD"), key("|FR| CHASSE ET PECHE HD"))
        XCTAssertEqual(key("|FR| SEASON SD"), key("|FR| SEASONS HD"))
        XCTAssertEqual(key("|FR| DISCOVERY INVESTIGATIONS SD"), key("|FR| DISCOVERY INVESTIGATION HD"))
        XCTAssertEqual(key("|FR| PLANETE + SD"), key("|FR| PLANETE+ FHD"))
        XCTAssertEqual(key("CANAL PLUS"), key("CANAL+"))
        XCTAssertEqual(key("|FR| CANAL+ CINEMA.(S) HD"), key("|FR| CANAL+ CINEMAS FHD"))
        XCTAssertEqual(key("LIGUE 1+ MATCH 05"), key("LIGUE 1+ MATCH 5"))
        XCTAssertEqual(key("|FR| E! ENTERTAINMENT SD"), key("|FR| E! HD"))
        XCTAssertEqual(key("|FR| STANGRAY CLASSICA HD"), key("|FR| STINGRAY CLASSICA HD"))
        // Clés déjà enregistrées (favoris) inchangées.
        XCTAssertEqual("fr canal+", key("|FR| CANAL+ FHD"))
        XCTAssertEqual("fr tf1", key("|FR| TF1 FHD"))
        XCTAssertEqual("fr paris premiere", key("|FR| PARIS PREMIERE FHD"))
        XCTAssertEqual("fr france 3 paris ile de france", key("|FR| FRANCE 3 PARIS IDF HD"))
        // Chaînes différentes.
        XCTAssertNotEqual(key("|FR| DISNEY+ 1 (LIVE ONLY) FHD"), key("|FR| DISNEY CHANNEL +1 FHD"))
        XCTAssertNotEqual(key("|FR| FRANCE 2 FHD"), key("|FR| FRANCE 24 FHD"))
        XCTAssertNotEqual(key("|FR| BEIN SPORTS 1 FHD"), key("|FR| BEIN SPORTS 2 FHD"))
        XCTAssertNotEqual(key("|FR| TELETOON+ FHD"), key("|FR| TELETOON +1 FHD"))
    }

    func test_separators_of_the_playlist_are_recognised() {
        ["▀▄ FR ▀▄▀▄  REGIONALES ▄▀▄▀▄▀", "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄", "------▼|FR|-SPORTS-|FR|▼------",
            "▼|FR|BASKET LIGUE NATIONAL LIVE UNIQUEMENT|FR|▼", "|AR| ▀▄▀▄▀ [ BAHREIN ] ▀▄▀▄▀", "##### FRANCE #####", "★★★ SPORT ★★★"].forEach { XCTAssertTrue(ChannelLineup.isSeparator($0), $0) }
        ["|FR| TF1 HD", "|FR| CANAL+ CINEMA.(S) FHD+ (Resolution Exclusive)", "|FR| TURBO 24/24 SD", "|FR| E! HD", "|FR| A+ FHD",
            "|LIGUE 1+| MATCH 1 FHD+ (MULTI AUDIO StadiumFX)", "|FR| GLORY FIGHT FIGHT FIGHT !!! (PPV KICKBOXING PREMIUM)"].forEach { XCTAssertFalse(ChannelLineup.isSeparator($0), $0) }
    }

    func test_sections_of_channels_by_their_name() {
        XCTAssertEqual(ChannelLineup.Placement(ChannelLineup.Section.TNT, 30), ChannelLineup.placementOf("|FR| FRANCE 3 FHD"))
        XCTAssertEqual(ChannelLineup.Placement(ChannelLineup.Section.TNT, 31), ChannelLineup.placementOf("|FR| FRANCE 3 ALPES HD"))
        XCTAssertEqual(ChannelLineup.Placement(ChannelLineup.Section.TNT, 210), ChannelLineup.placementOf("|FR| LA CHAINE L'EQUIPE FHD"))
        XCTAssertEqual(ChannelLineup.Placement(ChannelLineup.Section.TNT, 250), ChannelLineup.placementOf("|FR| RMC LIFE FHD"))
        XCTAssertEqual(ChannelLineup.Section.CANAL, ChannelLineup.placementOf("|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL").section)
        XCTAssertEqual(ChannelLineup.Section.CINEMA, ChannelLineup.placementOf("|FR| CINE FRISSON FHD (DOUBLE AUDIO)").section)
        XCTAssertEqual(ChannelLineup.Section.SERIES, ChannelLineup.placementOf("|FR| ZONE INTERDITE 24/24 HD").section)
        XCTAssertEqual(ChannelLineup.Section.SPORT, ChannelLineup.placementOf("|FR| EQUIDIA LIVE FHD").section)
        XCTAssertEqual(ChannelLineup.Section.MUSIQUE, ChannelLineup.placementOf("|FR| MEZZO LIVE HD").section)
        XCTAssertEqual(ChannelLineup.Section.INFO, ChannelLineup.placementOf("|FR| EURONEWS").section)
        XCTAssertEqual(ChannelLineup.Section.REGIONAL, ChannelLineup.placementOf("|FR| BFM MARSEILLE FHD").section)
        XCTAssertEqual(ChannelLineup.Section.OUTREMER, ChannelLineup.placementOf("|FR| CANAL+ CARAIBES HD").section)
        ["|FR| CANAL+ LIVE 1 FHD", "|FR| DAZN PPV 3 FHD", "|FR| FANSEAT 1 (LIVE UNIQUEMENT) FHD", "|FR| F1TV ONBOARD 4 Lewis HAMILTON HD"]
            .forEach { XCTAssertEqual(ChannelLineup.Section.EVENTS, ChannelLineup.placementOf($0).section, $0) }
        // Autres pays : pas de rubrique, l'ordre de la playlist.
        ["|BE| LA UNE HD", "|PL| CANAL+ SPORT FHD", "|INT| NHK WORLD JAPAN FHD", "|C+AF| CANAL+ CINEMA"]
            .forEach { XCTAssertEqual(ChannelLineup.Section.OTHER, ChannelLineup.placementOf($0).section, $0) }
    }

    /** Réglage « Chaînes françaises seulement » : les chaînes des autres pays, même rangées dans une catégorie « FR ». */
    func test_foreignChannelsAreNotFrench() {
        let channels = load(
            ("FR TV HD (France)", "|FR| TF1 HD"),
            ("FR TV FULL HD|4K (France)", "|INT| NHK WORLD JAPAN FHD"),
            ("PLUTO TV (FRANCE)", "|FR| PLUTO TV FILMS"),
            ("Sport", "beIN Sports 1"),
            ("BELGES (FR-SPORTS-FLAMAND)", "|BE| LA UNE HD"),
            ("SUISSES (SWITZERLAND)", "|CH| RTS Un HD"),
            ("SUISSES (SWITZERLAND)", "|FR| MYSPORTS 1 HD"),
            ("ARABES", "|AR| MBC 1 HD")
        )
        XCTAssertEqual(
            [true, false, true, true, false, false, true, false],
            channels.sorted { $0.position < $1.position }.map { $0.french }
        )
    }

    /** Playlist rangée comme celle d'un fournisseur courant (vrais noms), lue par le vrai chargeur. */
    private func load(_ entries: (String, String)...) -> [Channel] {
        var text = "#EXTM3U\n"
        for (index, (group, name)) in entries.enumerated() {
            text += "#EXTINF:-1 group-title=\"\(group)\",\(name)\n"
            text += "http://example.com/live/u/p/\(index).ts\n"
        }
        return try! PlaylistBuilder.build(text: text, baseUrl: nil).channels
    }

    /** Une ligne par chaîne (sa meilleure version), sans séparateurs ni éditions régionales, dans l'ordre rangé. */
    private func lineup(_ channels: [Channel]) -> [String] {
        let live = channels.filter { $0.kind == .LIVE && !LiveVariants.isSeparatorKey($0.variantKey) && FranceRegions.regionOf($0.name) == nil }
        var groups: [String: [Channel]] = [:]
        for channel in live { groups[channel.variantKey, default: []].append(channel) }
        let best = groups.values.map { versions in
            versions.min { a, b in
                let ra = StreamQuality.rankOf(a.quality), rb = StreamQuality.rankOf(b.quality)
                return ra != rb ? ra > rb : a.position < b.position
            }!
        }
        return best.sorted { ($0.lineup ?? 0) < ($1.lineup ?? 0) }
            .map { $0.title.removePrefixK("FR| ").removePrefixK("LIGUE 1+| ").removePrefixK("BE| ") }
    }

    func test_channels_are_listed_like_on_a_television() {
        let channels = load(
            ("FR TV SD", "|FR| TF1 SD"), ("FR TV HD", "|FR| TF1 HD"), ("FR TV FULL HD|4K", "|FR| TF1 FHD"),
            ("FR TV FULL HD|4K", "|FR| TF1 4K HDR UHD (Résolution Exclus)"), ("FR TV FULL HD|4K", "|FR| FRANCE 2 FHD"),
            ("FR TV FULL HD|4K", "|FR| FRANCE 3 FHD"), ("FR TV FULL HD|4K", "|FR| FRANCE 4 FHD"), ("FR TV FULL HD|4K", "|FR| FRANCE 5 FHD"),
            ("FR TV FULL HD|4K", "|FR| M6 FHD"), ("FR TV FULL HD|4K", "|FR| T18 FHD"), ("FR TV FULL HD|4K", "|FR| ARTE FHD"),
            ("FR TV FULL HD|4K", "|FR| W9 FHD"), ("FR TV FULL HD|4K", "|FR| STAR ACADEMY FHD"), ("FR TV FULL HD|4K", "|FR| TMC FHD"),
            ("FR TV FULL HD|4K", "|FR| TFX FHD"), ("FR TV FULL HD|4K", "|FR| NOVO19 FHD"), ("FR TV HD", "|FR| TURBO 24/24 HD"),
            ("FR TV FULL HD|4K", "|FR| LCP FHD"), ("FR TV FULL HD|4K", "|FR| BFM TV FHD"), ("FR TV HD", "|FR| BFM BUSINESS FHD/HD"),
            ("FR TV FULL HD|4K", "|FR| CNEWS FHD"), ("FR TV FULL HD|4K", "|FR| LCI FHD"), ("FR TV FULL HD|4K", "|FR| FRANCE INFO FHD"),
            ("FR TV FULL HD|4K", "|FR| FRANCE 24 FHD"), ("FR TV FULL HD|4K", "|FR| CSTAR FHD"), ("FR TV FULL HD|4K", "|FR| TF1 SERIES FILMS FHD"),
            ("FR TV FULL HD|4K", "|FR| 6TER FHD"), ("FR TV FULL HD|4K", "|FR| RMC STORY FHD"), ("FR TV FULL HD|4K", "|FR| RMC LIFE FHD"),
            ("FR TV FULL HD|4K", "|FR| PARIS PREMIERE FHD"), ("FR TV FULL HD|4K", "|FR| KTO FHD"),
            ("FR TV FULL HD|4K", "▀▄ FR ▀▄▀▄  REGIONALES ▄▀▄▀▄▀"), ("FR TV FULL HD|4K", "|FR| FRANCE 3 ALPES FHD"),
            ("FR TV FULL HD|4K", "|FR| TV8 MONT BLANC FHD"), ("FR TV FULL HD|4K", "|FR| BFM MARSEILLE FHD"),
            ("FR TV HD", "▀▄ FR ▀▄▀▄▀▄  OUTRE MER ▀▄▀▄"), ("FR TV HD", "|FR| CANAL+ CARAIBES HD"), ("FR TV HD", "|FR| MARTINIQUE 1ERE HD"),
            ("FR TV FULL HD|4K", "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄▀"), ("FR TV FULL HD|4K", "|FR| CANAL+ FHD (DOUBLE AUDIO)"),
            ("FR TV FULL HD|4K", "|FR| CANAL+ BOX OFFICE FHD"), ("FR TV FULL HD|4K", "|FR| CANAL+ GRAND ECRAN FHD"),
            ("FR TV FULL HD|4K", "|FR| CANAL+ KIDS FHD (DOUBLE AUDIO)"), ("FR TV FULL HD|4K", "|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)"),
            ("FR TV CINEMA FHD ( DOLBY DIGITAL)", "|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL"),
            ("FR SPORTS (France)", "|FR| CANAL+ SPORT FHD"), ("FR SPORTS (France)", "|FR| CANAL+ FOOT FHD"),
            ("FR CANAL+ LIVE | HBOX MAX (France)", "|FR| CANAL+ LIVE 1 FHD"), ("FR SPORTS (France)", "|FR| CANAL+ SPORT 360 FHD"),
            ("FR SPORTS (France)", "|FR| CANAL+ SPORT 1 HD"), ("FR SPORTS (France)", "|FR| CANAL+ SPORT 2 HD"),
            ("FR SPORTS (France)", "|FR| CANAL+ SPORT 3 HD"), ("FR SPORTS (France)", "|FR| CANAL+ SPORT 4 HD"),
            ("FR TV FULL HD|4K", "▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀"), ("FR TV FULL HD|4K", "|FR| CINE FAMILY FHD (DOUBLE AUDIO)"),
            ("FR TV FULL HD|4K", "|FR| CINE FRISSON FHD (DOUBLE AUDIO)"), ("FR TV FULL HD|4K", "|FR| DRIVE IN MOVIE FHD"),
            ("FR TV FULL HD|4K", "▀▄ FR ▀▄▀▄  DECOUVERTE ▄▀▄▀▄▀"), ("FR TV FULL HD|4K", "|FR| RMC DECOUVERTE FHD"),
            ("FR TV FULL HD|4K", "|FR| NATIONAL GEO FHD"), ("FR TV FULL HD|4K", "|FR| TOP SANTE FHD"),
            ("FR TV FULL HD|4K", "▀▄ FR ▀▄▀▄  JEUNESSE ▄▀▄▀▄▀"), ("FR TV FULL HD|4K", "|FR| GULLI FHD"),
            ("FR TV FULL HD|4K", "|FR| CANAL J FHD"), ("FR TV HD", "▀▄ FR ▀▄▀▄▀▄  JEUNESSE  ▄▀▄▀▄▀"), ("FR TV HD", "|FR| DRAGON BALL HD"),
            ("", "------▼|FR|-SPORTS-|FR|▼------"),
            ("LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE", "|FR| LIGUE 1+ LA CHAINE FHD"),
            ("LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE", "|LIGUE 1+| MATCH 1 FHD+ (MULTI AUDIO StadiumFX)"),
            ("FR SPORTS (France)", "|FR| LA CHAINE L'EQUIPE FHD"), ("FR SPORTS (France)", "|FR| BEIN SPORTS 1 FHD"),
            ("FR SPORTS (France)", "|FR| ZACK NANI FOOT FHD"), ("FR SPORTS (France)", "|FR| EUROSPORT 1 FHD"),
            ("PLUTO TV (FRANCE)", "▀▄ PLUTO TV ▀▄ FILMS ▄▀▄"), ("PLUTO TV (FRANCE)", "|FR| CINÉ WESTERN BY PLUTO TV HD"),
            ("PLUTO TV (FRANCE)", "|FR| EURONEWS HD"), ("BELGES (FR-SPORTS-FLAMAND)", "|BE| LA UNE FHD")
        )
        XCTAssertEqual(
            [// TNT dans l'ordre des numéros.
                "TF1", "FRANCE 2", "FRANCE 3", "FRANCE 4", "FRANCE 5", "M6", "ARTE", "LCP", "W9", "TMC", "TFX", "GULLI", "BFM TV", "CNEWS",
                "LCI", "FRANCE INFO", "CSTAR", "T18", "NOVO19", "TF1 SERIES FILMS", "LA CHAINE L'EQUIPE", "6TER", "RMC STORY",
                "RMC DECOUVERTE", "RMC LIFE",
                // Canal+.
                "CANAL+", "CANAL+ CINEMA.(S)", "CANAL+ SPORT", "CANAL+ FOOT", "CANAL+ SPORT 360", "CANAL+ GRAND ECRAN", "CANAL+ BOX OFFICE",
                "CANAL+ KIDS",
                // Cinéma (connues, puis celles de la rubrique).
                "CINE FRISSON", "CINE FAMILY", "DRIVE IN MOVIE", "CINÉ WESTERN BY PLUTO TV",
                // Séries et divertissement.
                "PARIS PREMIERE", "STAR ACADEMY", "TURBO 24/24",
                // Sport.
                "BEIN SPORTS 1", "EUROSPORT 1", "LIGUE 1+ LA CHAINE", "ZACK NANI FOOT",
                // Découverte, jeunesse, info.
                "NATIONAL GEO", "TOP SANTE", "CANAL J", "DRAGON BALL", "BFM BUSINESS", "FRANCE 24", "EURONEWS",
                // Régions, outre-mer.
                "TV8 MONT BLANC", "BFM MARSEILLE", "CANAL+ CARAIBES", "MARTINIQUE 1ERE",
                // Chaînes « événement ».
                "CANAL+ LIVE 1", "CANAL+ SPORT 1", "CANAL+ SPORT 2", "CANAL+ SPORT 3", "CANAL+ SPORT 4", "MATCH 1 (StadiumFX)",
                // Autres chaînes françaises, puis les autres pays.
                "KTO", "LA UNE"],
            lineup(channels)
        )
    }

    /** Chaînes rassemblées : une catégorie par thème et le nom propre de chaque chaîne (sans « FR| »). */
    func test_merged_channels_get_a_theme_and_a_proper_name() {
        let channels = load(
            ("FR TV HD", "|FR| TF1 HD"), ("FR TV FHD", "|FR| TF1 FHD"), ("FR TV FHD", "|FR| BFM TV FHD"),
            ("FR TV FHD", "|FR| PARIS PREMIERE FHD"), ("FR TV FHD", "|FR| KTO FHD"), ("FR TV FHD", "|FR| FRANCE 3 ALPES FHD"),
            ("FR TV FHD", "|FR| BFM MARSEILLE FHD"), ("FR TV HD", "|FR| MARTINIQUE 1ERE HD"),
            ("FR TV FHD", "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄▀"), ("FR TV FHD", "|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)"),
            ("FR TV CINEMA FHD ( DOLBY DIGITAL)", "|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL"),
            ("FR TV FHD", "▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀"), ("FR TV FHD", "|FR| CINE FRISSON FHD (DOUBLE AUDIO)"),
            ("FR TV FHD", "|FR| DRIVE IN MOVIE FHD"),
            ("FR SPORTS", "|FR| BEIN SPORTS 1 FHD"), ("FR SPORTS", "|FR| CANAL+ LIVE 1 FHD"), ("FR SPORTS", "|FR| CANAL+ LIVE 2 FHD"),
            ("FR SPORTS", "|FR| CANAL+ LIVE 3 FHD"), ("FR SPORTS", "|FR| CANAL+ LIVE 4 FHD"),
            ("PLUTO TV (FRANCE)", "|FR| CINÉ WESTERN BY PLUTO TV HD"), ("PLUTO TV (FRANCE)", "|FR| PLUTO TV POLAR HD"),
            ("PLUTO TV (FRANCE)", "|FR| EURONEWS HD"), ("BELGES", "|BE| LA UNE FHD")
        )
        let shown = channels.reduce(into: [String: Pair]()) { $0[$1.name] = Pair($1.theme, $1.niceTitle) }
        XCTAssertEqual(Pair("TNT", "TF1"), shown["|FR| TF1 HD"])
        XCTAssertEqual(Pair("TNT", "TF1"), shown["|FR| TF1 FHD"])
        XCTAssertEqual(Pair("TNT", "BFMTV"), shown["|FR| BFM TV FHD"])
        // Versions double audio et Dolby Digital : la même chaîne, dans la même catégorie, sous le même nom.
        XCTAssertEqual(Pair("Canal+", "Canal+ Cinéma(s)"), shown["|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)"])
        XCTAssertEqual(Pair("Canal+", "Canal+ Cinéma(s)"), shown["|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL"])
        XCTAssertEqual(Pair("Cinéma", "Ciné+ Frisson"), shown["|FR| CINE FRISSON FHD (DOUBLE AUDIO)"])
        // Chaîne inconnue rangée par la rubrique de la playlist : son nom, sans le pays.
        XCTAssertEqual(Pair("Cinéma", "DRIVE IN MOVIE"), shown["|FR| DRIVE IN MOVIE FHD"])
        XCTAssertEqual(Pair("Séries et divertissement", "Paris Première"), shown["|FR| PARIS PREMIERE FHD"])
        // Édition régionale de France 3 (celle de la région choisie reste seule visible) : dans la TNT, après France 3.
        XCTAssertEqual(Pair("TNT", "France 3 Alpes"), shown["|FR| FRANCE 3 ALPES FHD"])
        XCTAssertEqual(Pair("Régions", "BFM Marseille Provence"), shown["|FR| BFM MARSEILLE FHD"])
        XCTAssertEqual(Pair("Outre-mer", "MARTINIQUE 1ERE"), shown["|FR| MARTINIQUE 1ERE HD"])
        XCTAssertEqual(Pair("Sport", "beIN Sports 1"), shown["|FR| BEIN SPORTS 1 FHD"])
        XCTAssertEqual(Pair("Matchs en direct", "CANAL+ LIVE 1"), shown["|FR| CANAL+ LIVE 1 FHD"])
        XCTAssertEqual(Pair("Info", "Euronews"), shown["|FR| EURONEWS HD"])
        // Sans thème, dans une catégorie presque toute rangée par thème : « Autres chaînes ».
        XCTAssertEqual(Pair("Autres chaînes", "KTO"), shown["|FR| KTO FHD"])
        // Service gratuit (Pluto TV) : ses chaînes sont rangées par thème comme les autres ; chaîne d'un autre pays : sa
        // catégorie reste celle de la playlist.
        XCTAssertEqual(Pair("Cinéma", "CINÉ WESTERN BY PLUTO TV"), shown["|FR| CINÉ WESTERN BY PLUTO TV HD"])
        XCTAssertEqual(Pair("Séries et divertissement", "PLUTO TV POLAR"), shown["|FR| PLUTO TV POLAR HD"])
        XCTAssertEqual(Pair(nil, nil), shown["|BE| LA UNE FHD"])
        // Séparateurs : ni catégorie ni nom.
        XCTAssertEqual(Pair(nil, nil), shown["▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀"])
    }

    /**
     * Pluto TV et Rakuten TV : chaque chaîne dans la catégorie de son thème d'après les rubriques de la playlist
     * (« ▀▄ PLUTO TV ▀▄ SPORTS ▄▀▄ »), sauf les programmes connus mal rangés par la playlist ; radios dans « Radios ».
     */
    func test_free_services_and_radios_are_ranged_by_theme() {
        let channels = load(
            ("PLUTO TV (FRANCE)", "▀▄ PLUTO TV ▀▄ DOCUMENTAIRE ▄▀▄"), ("PLUTO TV (FRANCE)", "|FR| PLUTO TV HISTOIRE HD"),
            ("PLUTO TV (FRANCE)", "|FR| LES MARSEILLAIS HD"), ("PLUTO TV (FRANCE)", "|FR| MTV CLASSICS HD"),
            ("PLUTO TV (FRANCE)", "▀▄ PLUTO TV ▀▄ ENFANTS ▄▀▄"), ("PLUTO TV (FRANCE)", "|FR| ONE PIECE HD"),
            ("PLUTO TV (FRANCE)", "▀▄ PLUTO TV ▀▄ SPORTS ▄▀▄"), ("PLUTO TV (FRANCE)", "|FR| UFC HD"),
            ("RAKUTEN TV (FRANCE)", "▀▄ RAKUTEN ▀▄ CINÉMA (ACTION, DRAME, COMÉDIE) ▄▀▄"),
            ("RAKUTEN TV (FRANCE)", "|FR| THRILLERS - RAKUTEN TV FHD"),
            ("RAKUTEN TV (FRANCE)", "▀▄ RAKUTEN ▀▄ LIFESTYLE & DÉCO ★ ▄▀▄"), ("RAKUTEN TV (FRANCE)", "|FR| GUSTO TV FHD"),
            ("RAKUTEN TV (FRANCE)", "▀▄ RAKUTEN ▀▄ SPIRITUALITÉ ▄▀▄"), ("RAKUTEN TV (FRANCE)", "|FR| DAYSTAR TV FHD"),
            ("FR TV HD", "▀▄ FR ▀▄▀▄▀▄  DIVERTISSEMENT  ▄▀▄▀▄▀"), ("FR TV HD", "|FR| L'EQUIPE CINEMA FHD"),
            ("FR TV HD", "▀▄ FR ▀▄▀▄▀▄  JEUNESSE  ▄▀▄▀▄▀"), ("FR TV HD", "|FR| TECH & CO HD"),
            ("", "|FR| NRJ"), ("", "|FR| RFM RADIO"), ("", "|FR| SkyRock FM"),
            ("SUISSES (SWITZERLAND)", "|FR| MYSPORTS 1 HD"), ("FR TV HD", "|FR| RTA (RADIO TV ANALAMANGA) HD")
        )
        let theme = channels.reduce(into: [String: String?]()) { $0[$1.name] = $1.theme }
        XCTAssertEqual("Découverte", theme["|FR| PLUTO TV HISTOIRE HD"])
        XCTAssertEqual("Séries et divertissement", theme["|FR| LES MARSEILLAIS HD"])
        XCTAssertEqual("Musique", theme["|FR| MTV CLASSICS HD"])
        XCTAssertEqual("Jeunesse", theme["|FR| ONE PIECE HD"])
        XCTAssertEqual("Sport", theme["|FR| UFC HD"])
        XCTAssertEqual("Cinéma", theme["|FR| THRILLERS - RAKUTEN TV FHD"])
        XCTAssertEqual("Découverte", theme["|FR| GUSTO TV FHD"])
        XCTAssertEqual("Autres chaînes", theme["|FR| DAYSTAR TV FHD"])
        // « Autres chaînes » : masquées par « Contenus français seulement » ; une chaîne rangée par thème reste visible.
        XCTAssertEqual(false, channels.first { $0.name == "|FR| DAYSTAR TV FHD" }!.french)
        XCTAssertEqual(true, channels.first { $0.name == "|FR| GUSTO TV FHD" }!.french)
        // « Cinéma » dans le nom l'emporte sur la rubrique ; Tech&Co est une chaîne d'info.
        XCTAssertEqual("Cinéma", theme["|FR| L'EQUIPE CINEMA FHD"])
        XCTAssertEqual("Info", theme["|FR| TECH & CO HD"])
        XCTAssertEqual("Radios", theme["|FR| NRJ"])
        XCTAssertEqual("Radios", theme["|FR| RFM RADIO"])
        XCTAssertEqual("Radios", theme["|FR| SkyRock FM"])
        XCTAssertEqual("Sport", theme["|FR| MYSPORTS 1 HD"])
        // « Radio » entre parenthèses : une chaîne de télé.
        XCTAssertEqual(nil, channels.first { $0.name == "|FR| RTA (RADIO TV ANALAMANGA) HD" }!.theme.flatMap { $0 == "Radios" ? $0 : nil })
    }

    /** Radios de la playlist : leur nom propre (« EUROPE 1 RADIO » → « Europe 1 »), écriture normale pour les autres. */
    func test_playlist_radios_get_their_proper_name() {
        let channels = load(
            ("", "|FR| EUROPE 1 RADIO"), ("", "|FR| RFM RADIO"), ("", "|FR| SkyRock FM"),
            ("", "|FR| HOTMIXRADIO HITS RADIO"), ("", "|FR| HOTMIXRADIO Dance"), ("FR TV HD", "|FR| TF1 HD")
        )
        let names = channels.reduce(into: [String: String?]()) { $0[$1.name] = $1.niceTitle }
        XCTAssertEqual("Europe 1", names["|FR| EUROPE 1 RADIO"])
        XCTAssertEqual("RFM", names["|FR| RFM RADIO"])
        XCTAssertEqual("Skyrock", names["|FR| SkyRock FM"])
        XCTAssertEqual("Hotmixradio Hits Radio", names["|FR| HOTMIXRADIO HITS RADIO"])
        XCTAssertEqual("Hotmixradio Dance", names["|FR| HOTMIXRADIO Dance"])
        XCTAssertEqual("TF1", names["|FR| TF1 HD"])
    }

    func test_a_playlist_without_country_prefix_is_ranged_by_the_names_of_its_channels() {
        let channels = load(
            ("Généralistes", "M6 HD"), ("Généralistes", "Canal+ HD"), ("Généralistes", "France 2 HD"), ("Généralistes", "TF1 HD"),
            ("Généralistes", "Paris Première HD"), ("Sport", "beIN Sports 1 HD"), ("Jeunesse", "Une chaîne pour enfants")
        )
        XCTAssertEqual(["TF1", "France 2", "M6", "Canal+", "Paris Première", "beIN Sports 1", "Une chaîne pour enfants"], lineup(channels))
    }

    /** Playlist Iron TV : noms à points, fautes de frappe, écritures qui changent d'une qualité à l'autre, outre-mer « CR: ». */
    func test_an_Iron_TV_playlist_is_arranged_like_the_others() {
        let channels = load(
            ("FRANCE SD", "FR: BFMTV SD"), ("FRANCE NEWS", "FR: BFM TV HD"), ("FRANCE NEWS", "FR: BFM TV FHD"),
            ("FRANCE SD", "FR: Cinéfrisson SD"), ("FRANCE HD", "FR: Cine+Frisson HD"), ("FRANCE HD", "FR: Cine+Frisson FHD"),
            ("FRANCE SD", "FR: M6 SD"), ("WORLD CUP 2026", "M6 HD"), ("FRANCE SD", "FR: TF1 F S SD"), ("FRANCE HD", "FR:Canal.Cinema.QHD"),
            ("SPORTS FR", "FR: Equipe21 SD"), ("FRANCE HD", "FR: Planet Ci HD"), ("LIGUE 1 FR", "FR: Lige1+2 HD"), ("LIGUE 1 FR", "FR: Lige1+3 HD"), ("LIGUE 1 FR", "FR: Lige1+4 HD"), ("LIGUE 1 FR", "FR: Lige1+5 HD"),
            ("CANAL+ CARAIBE", "CR: Martinique 1Ere"), ("CANAL+ CARAIBE", "CR: TF1-5h"), ("FRANCE VIP", "FR: Molotov Blood"),
            ("CROATIA", "HR: HRT 1"), ("FRANCE HD", "FR: Canal+360 HD"), ("FRANCE HD", "FR: beINSport1 HD"), ("FRANCE HD", "FR: beINSport4 HD"),
            ("FRANCE HD", "FR: beINSport5 HD"), ("FRANCE HD", "FR: beINSport6 HD"), ("FRANCE HD", "FR: beINSport7 HD")
        )
        func of(_ name: String) -> Channel { channels.first { $0.name == name }! }
        XCTAssertEqual(1, Set([of("FR: BFMTV SD"), of("FR: BFM TV HD"), of("FR: BFM TV FHD")].map { $0.variantKey }).count)
        XCTAssertEqual(of("FR: Cine+Frisson HD").variantKey, of("FR: Cinéfrisson SD").variantKey)
        XCTAssertEqual(of("FR: M6 SD").variantKey, of("M6 HD").variantKey)
        XCTAssertEqual("TF1 Séries Films", of("FR: TF1 Series Films SD").niceTitle)
        XCTAssertEqual("Canal+ Cinéma(s)", of("FR: Canal+ Cinema QHD").niceTitle)
        XCTAssertEqual(StreamQuality.HD, of("FR: Canal+ Cinema QHD").quality)
        XCTAssertEqual("L'Équipe", of("FR: L'Equipe SD").niceTitle)
        XCTAssertEqual("Planète+ Crime Investigation", of("FR: Planete Ci HD").niceTitle)
        XCTAssertEqual("Matchs en direct", of("FR: Ligue 1+ 2 HD").theme)
        XCTAssertEqual("Canal+ Sport 360", of("FR: Canal+ Sport 360 HD").niceTitle)
        XCTAssertEqual("Matchs en direct", of("FR: beIN Sports 4 HD").theme)
        XCTAssertEqual("beIN Sports 1", of("FR: beIN Sports 1 HD").niceTitle)
        let martinique = of("CR: Martinique 1Ere")
        XCTAssertEqual("Outre-mer", martinique.theme)
        XCTAssertEqual("Martinique 1Ere", martinique.niceTitle)
        XCTAssertTrue(martinique.french)
        XCTAssertEqual("Outre-mer", of("CR: TF1-5h").theme)
        // Chaîne française sans thème d'une catégorie gardée telle quelle : toujours française.
        XCTAssertTrue(of("FR: Molotov Blood").french)
        XCTAssertFalse(of("HR: HRT 1").french)
        let order = ["TF1 Séries Films", "L'Équipe", "Canal+ Cinéma(s)", "Ciné+ Frisson", "Planète+ Crime Investigation"]
        XCTAssertEqual(order, channels.sorted { ($0.lineup ?? 0) < ($1.lineup ?? 0) }.compactMap { $0.niceTitle }.reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.filter { order.contains($0) })
    }

    /** Playlist Atlas : une catégorie par qualité sans pays dans les noms, « ⓈⓊⓅⒺⓇⒽⒹ », nom de la catégorie devant celui de
     *  la chaîne (« NEWS | », « KIDS-FR | »), radios de la catégorie « Radio » aux noms des chaînes de télé, éditions « ICI »
     *  de France 3, chaînes de matchs au programme daté. */
    func test_an_Atlas_playlist_is_arranged_like_the_others() {
        let channels = load(
            ("FRANCE HD", "TF1 HD"), ("FRANCE FHD", "TF1 FHD"), ("FRANCE SD", "TF1 SD"), ("FRANCE H265", "TF1 ⓈⓊⓅⒺⓇⒽⒹ"),
            ("FRANCE H265", "FR | TF1 [H265]"), ("4K UHD", "4K | TF1"), ("4K UHD", "4K | [DE] RTL"),
            ("FRANCE HD", "BFM TV HD"), ("NEWS", "NEWS | BFM TV"), ("NEWS", "NEWS | CNN"), ("NEWS", "NEWS | AL ARABIYA"),
            ("NEWS", "NEWS | TRT WORLD"),
            ("FRANCE HD", "GULLI HD"), ("KIDS", "KIDS-FR | GULLI"), ("KIDS", "KIDS-AR | JEEM"),
            ("FRANCE HD", "FRANCE INFO HD"), ("FRANCE HD", "ICI Alsace"), ("FRANCE HD", "NRJ HITS HD"),
            ("FRANCE HD", "NATIONAL GEOGRAPHIC HD"), ("FRANCE HD", "Une chaîne inconnue"), ("FRANCE HD", "USHUAIA TV HD"),
            ("FRANCE HD", "742. Faites entrer l'accusé"), ("FRANCE HD", "Crime - Rakuten TV"),
            ("Radio", "FR | France Info"), ("Radio", "FR | Ici Alsace"), ("Radio", "NRJ HITS"), ("Radio", "ES | Cadena SER"),
            ("DAZN FRANCE", "DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)"),
            ("DAZN FRANCE", "DAZN | LIGUE1+ 2"), ("DAZN FRANCE", "DAZN | LIGUE1+ 3"), ("DAZN FRANCE", "DAZN | LIGUE1+ 4"),
            ("DAZN FRANCE", "DAZN | LIGUE1+ 5"), ("AUSTRALIA & NEW ZEALAND", "AFL 01 | No Event")
        )
        func of(_ name: String) -> Channel { channels.first { $0.name == name }! }
        // Toutes les qualités de TF1, dans toutes les catégories : une seule chaîne, française, dans la TNT.
        let tf1 = ["TF1 HD", "TF1 FHD", "TF1 SD", "TF1 ⓈⓊⓅⒺⓇⒽⒹ", "FR | TF1 [H265]", "4K | TF1"].map(of)
        XCTAssertEqual(1, Set(tf1.map { $0.variantKey }).count)
        XCTAssertTrue(tf1.allSatisfy { $0.french && $0.theme == "TNT" && $0.niceTitle == "TF1" })
        XCTAssertEqual(StreamQuality.FHD, of("TF1 ⓈⓊⓅⒺⓇⒽⒹ").quality)
        XCTAssertFalse(of("4K | [DE] RTL").french)
        // « NEWS | », « KIDS-FR | » : le nom de la catégorie est retiré, la chaîne retrouvée ; une catégorie surtout
        // étrangère (« NEWS ») n'est pas française.
        XCTAssertEqual(of("BFM TV HD").variantKey, of("BFM TV").variantKey)
        XCTAssertFalse(of("CNN").french)
        XCTAssertEqual(of("GULLI HD").variantKey, of("FR | GULLI").variantKey)
        XCTAssertFalse(of("AR | JEEM").french)
        // Radios de la catégorie « Radio » : jamais la chaîne de télé du même nom.
        XCTAssertNotEqual(of("FRANCE INFO HD").variantKey, of("FR | France Info").variantKey)
        XCTAssertEqual("TNT", of("FRANCE INFO HD").theme)
        XCTAssertEqual("Radios", of("FR | France Info").theme)
        XCTAssertNotEqual(of("NRJ HITS HD").variantKey, of("NRJ HITS").variantKey)
        XCTAssertEqual("Radios", of("NRJ HITS").theme)
        XCTAssertFalse(of("ES | Cadena SER").french)
        // « ICI Alsace » : France 3 Alsace parmi les télés, la radio ICI Alsace (ex-France Bleu) parmi les radios.
        XCTAssertEqual(Pair("TNT", "France 3 Alsace"), Pair(of("ICI Alsace").theme, of("ICI Alsace").niceTitle))
        XCTAssertEqual("Radios", of("FR | Ici Alsace").theme)
        XCTAssertNotEqual(of("ICI Alsace").variantKey, of("FR | Ici Alsace").variantKey)
        // Chaîne inconnue entre deux chaînes du même thème : ce thème.
        XCTAssertEqual("Découverte", of("Une chaîne inconnue").theme)
        XCTAssertTrue(of("Une chaîne inconnue").french)
        // Numéro de Samsung TV Plus retiré ; « Crime - Rakuten TV » n'est pas une chaîne du pays « CRIME ».
        XCTAssertEqual(Pair("Découverte", "Faites entrer l'accusé"), Pair(of("Faites entrer l'accusé").theme, of("Faites entrer l'accusé").niceTitle))
        XCTAssertEqual("Cinéma", of("Crime - Rakuten TV").theme)
        XCTAssertTrue(of("Crime - Rakuten TV").french)
        // Chaîne de matchs : la même clé chaque jour (son créneau), le programme dans son nom.
        let dazn = of("DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)")
        XCTAssertEqual("dazn fr 14", dazn.variantKey)
        XCTAssertEqual("Matchs en direct", dazn.theme)
        XCTAssertEqual("DAZN FR 14 · Venise vs. Sassuolo · Serie A Enilive (07/12 18:30)", dazn.niceTitle)
        XCTAssertTrue(dazn.french)
        XCTAssertEqual("afl 1", of("AFL 01 | No Event").variantKey)
        XCTAssertEqual("Matchs en direct", of("LIGUE1+ 2").theme)
    }
}

/** Catégorie et nom d'une chaîne, comparables. */
struct Pair: Equatable {
    let theme: String?
    let name: String?
    init(_ theme: String?, _ name: String?) {
        self.theme = theme
        self.name = name
    }
}
