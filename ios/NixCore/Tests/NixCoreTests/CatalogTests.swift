import XCTest
@testable import NixCore


final class QualityParserTests: XCTestCase {

    func test_episode_titles_leave_out_the_series_name_and_the_episode_number() {
        XCTAssertNil(ContentClassifier.episodeTitle("The Midnight Romance in Hagwon (MULTI) FHD S01 E01"))
        XCTAssertEqual("Le retour", ContentClassifier.episodeTitle("FR: Ma Série (MULTI) FHD S01 E03 - Le retour"))
        XCTAssertNil(ContentClassifier.episodeTitle("Ma Série S02E04"))
    }

    func test_quality_tags_are_detected_and_removed_from_the_base_name() {
        let fhd = QualityParser.parse("FR| TF1 FHD")
        let hd = QualityParser.parse("FR| TF1 HD")
        let sd = QualityParser.parse("FR| TF1 SD")
        let low = QualityParser.parse("FR| TF1 LOW")

        XCTAssertEqual(StreamQuality.FHD, fhd.quality)
        XCTAssertEqual(StreamQuality.HD, hd.quality)
        XCTAssertEqual(StreamQuality.SD, sd.quality)
        XCTAssertEqual(StreamQuality.LOW, low.quality)
        XCTAssertEqual("FR| TF1", fhd.baseName)
        XCTAssertEqual(fhd.variantKey, hd.variantKey)
        XCTAssertEqual(hd.variantKey, low.variantKey)
    }

    func test_superscript_and_bracketed_tags() {
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("TF1 ᶠᴴᴰ").quality)
        XCTAssertEqual(StreamQuality.HD, QualityParser.parse("TF1ᴴᴰ").quality)
        XCTAssertEqual(StreamQuality.UHD, QualityParser.parse("France 2 [4K]").quality)
        XCTAssertEqual(StreamQuality.HD, QualityParser.parse("M6 (720p)").quality)
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("Arte Full HD").quality)
        XCTAssertEqual("TF1", QualityParser.parse("TF1ᴴᴰ").baseName)
        XCTAssertEqual(QualityParser.parse("TF1 ᶠᴴᴰ").variantKey, QualityParser.parse("TF1 HD").variantKey)
    }

    func test_names_without_quality_keep_no_quality_and_are_not_mistaken() {
        let plain = QualityParser.parse("HD1")
        XCTAssertNil(plain.quality)
        XCTAssertEqual("HD1", plain.baseName)
        XCTAssertNil(QualityParser.parse("Arte").quality)
        XCTAssertNotEqual(QualityParser.parse("TF1 HD").variantKey, QualityParser.parse("TF1 Séries Films HD").variantKey)
    }

    func test_hdr_and_exclusive_versions_are_grouped_with_the_channel() {
        let tf1 = QualityParser.parse("FR| TF1").variantKey
        let hdr = QualityParser.parse("FR| TF1 HDR (EXCLUS)")
        XCTAssertEqual(tf1, hdr.variantKey)
        XCTAssertEqual(StreamQuality.UHD, hdr.quality)
        XCTAssertEqual("FR| TF1", hdr.baseName)
        XCTAssertEqual(QualityParser.parse("FR| M6").variantKey, QualityParser.parse("FR| M6 HDR (EXCLUS)").variantKey)
        XCTAssertEqual(QualityParser.parse("FR| M6").variantKey, QualityParser.parse("FR| M6 UHD").variantKey)
        XCTAssertEqual(QualityParser.parse("DE| RTL").variantKey, QualityParser.parse("DE| RTL HD+").variantKey)
        // Chaînes différentes : jamais mélangées.
        XCTAssertNotEqual(tf1, QualityParser.parse("FR| TF1 Séries Films HDR").variantKey)
        XCTAssertNotEqual(QualityParser.parse("FR| France 2").variantKey, QualityParser.parse("FR| France 3 HDR").variantKey)
    }

    func test_backup_and_very_high_resolution_versions_are_grouped_with_the_channel() {
        let rmc = QualityParser.parse("FR| RMC SPORT 1 FHD")
        let backup = QualityParser.parse("FR| RMC SPORT 1 BKP FHD")
        XCTAssertEqual(rmc.variantKey, backup.variantKey)
        XCTAssertEqual(StreamQuality.FHD, backup.quality)
        XCTAssertEqual("FR| RMC SPORT 1", backup.baseName)
        // Secours seulement en HD : une version HD de la même chaîne.
        let backupHd = QualityParser.parse("FR| RMC SPORT 1 BKP HD")
        XCTAssertEqual(rmc.variantKey, backupHd.variantKey)
        XCTAssertEqual(StreamQuality.HD, backupHd.quality)
        XCTAssertEqual(rmc.variantKey, QualityParser.parse("FR| RMC SPORT 1 (BACKUP2)").variantKey)

        let bein = QualityParser.parse("FR| BEIN SPORTS 2 FHD")
        let veryHigh = QualityParser.parse("FR| BEIN SPORTS 2 FHD++ (Trés haute résolution)")
        XCTAssertEqual(bein.variantKey, veryHigh.variantKey)
        XCTAssertEqual(StreamQuality.FHD, veryHigh.quality)
        XCTAssertEqual("FR| BEIN SPORTS 2", veryHigh.baseName)
        // Chaînes différentes : jamais mélangées.
        XCTAssertNotEqual(rmc.variantKey, QualityParser.parse("FR| RMC SPORT ACCESS 1 FHD").variantKey)
        XCTAssertNotEqual(bein.variantKey, QualityParser.parse("FR| BEIN SPORTS 3 FHD++ (Trés haute résolution)").variantKey)
        XCTAssertEqual("FR| CANAL+", QualityParser.parse("FR| CANAL+ FHD").baseName)
    }

    func test_haute_stays_in_a_channel_name_unless_it_qualifies_the_resolution() {
        // « France 3 Haute-Normandie FHD » s'affichait « France 3 -Normandie ».
        let region = QualityParser.parse("FR| FRANCE 3 HAUTE-NORMANDIE FHD")
        XCTAssertEqual("FR| FRANCE 3 HAUTE-NORMANDIE", region.baseName)
        XCTAssertEqual(StreamQuality.FHD, region.quality)
        XCTAssertEqual("fr france 3 haute normandie", region.variantKey)
        XCTAssertEqual("FR| TV8 HAUTE SAVOIE", QualityParser.parse("FR| TV8 HAUTE SAVOIE HD").baseName)
        // Avec « résolution », « définition » ou « qualité » : une mention de qualité, retirée.
        XCTAssertEqual("FR| TF1", QualityParser.parse("FR| TF1 4K (Très haute définition)").baseName)
        XCTAssertEqual("FR| M6", QualityParser.parse("FR| M6 FHD Haute qualité").baseName)
    }

    func test_double_audio_and_dolby_versions_are_grouped_with_the_channel() {
        let plain = QualityParser.parse("FR| CANAL+ CINEMA(S) FHD")
        let double = QualityParser.parse("FR| CANAL+ CINEMA.(S) (DOUBLE AUDIO) FHD")
        let dolby = QualityParser.parse("FR| CANAL+ CINEMA.(S) DOLBY DIGITAL FHD")
        XCTAssertEqual(plain.variantKey, double.variantKey)
        XCTAssertEqual(plain.variantKey, dolby.variantKey)
        XCTAssertEqual("FR| CANAL+ CINEMA.(S)", double.baseName)
        XCTAssertEqual("FR| CANAL+ CINEMA.(S)", dolby.baseName)
        XCTAssertEqual(StreamQuality.FHD, double.quality)
        XCTAssertEqual(QualityParser.AUDIO_MULTI, double.audioRank)
        XCTAssertEqual(QualityParser.AUDIO_DOLBY, dolby.audioRank)
        XCTAssertEqual(0, plain.audioRank)
        XCTAssertEqual(QualityParser.parse("FR| CINE FESTIVAL").variantKey, QualityParser.parse("FR| CINE FESTIVAL (DOUBLE AUDIO)").variantKey)
        XCTAssertEqual(QualityParser.parse("FR| CINE FESTIVAL").variantKey, QualityParser.parse("FR| CINE FESTIVAL DOLBY DIGITAL").variantKey)
        XCTAssertEqual("FR| CINE FESTIVAL", QualityParser.parse("FR| CINE FESTIVAL DOLBY DIGITAL").baseName)
    }

    func test_the_version_with_the_better_sound_takes_the_place_of_the_first_one() {
        var position = 0
        func live(_ name: String, _ group: String = "FR| CINEMA") -> Channel {
            let parsed = QualityParser.parse(name)
            defer { position += 1 }
            return Channel(
                position: position, name: name, stream: StreamDescriptor("http://example.com/live/\(position).ts"),
                groupTitle: group, kind: .LIVE, title: parsed.baseName, variantKey: parsed.variantKey, quality: parsed.quality
            )
        }
        let channels = LiveVariants.preferBetterAudio(
            [live("FR| CANAL+ CINEMA(S) FHD"), live("FR| CANAL+ CINEMA(S) HD"), live("FR| TF1 FHD"),
                live("FR| CANAL+ CINEMA.(S) DOLBY DIGITAL FHD"), live("FR| CANAL+ CINEMA.(S) (DOUBLE AUDIO) FHD"),
                live("FR| M6 FHD"), live("FR| M6 HD")]
        )
        XCTAssertEqual(
            ["FR| CANAL+ CINEMA.(S) (DOUBLE AUDIO) FHD", "FR| CANAL+ CINEMA(S) HD", "FR| TF1 FHD",
                "FR| CANAL+ CINEMA.(S) DOLBY DIGITAL FHD", "FR| CANAL+ CINEMA(S) FHD", "FR| M6 FHD", "FR| M6 HD"],
            channels.map { $0.name }
        )
        XCTAssertEqual(Array(0..<7), channels.map { $0.position })
    }

    func test_channels_whose_names_differ_only_by_tv_are_one_channel() {
        var position = 0
        func live(_ name: String) -> Channel {
            let parsed = QualityParser.parse(name)
            defer { position += 1 }
            return Channel(
                position: position, name: name, stream: StreamDescriptor("http://example.com/live/\(position).ts"),
                kind: .LIVE, title: parsed.baseName, variantKey: LiveVariants.key(parsed.variantKey), quality: parsed.quality
            )
        }
        let channels = LiveVariants.unify(
            [// Les deux vignettes de la photo : la même chaîne en HD et en FHD.
                live("FR| LE FIGARO TV IDF HD"), live("FR| LE FIGARO IDF FHD"),
                live("FR| BFM TV FHD"), live("FR| TV BREIZH HD"), live("FR| TF1 FHD"),
                live("FR| USHUAIA TV HD"), live("FR| TV USHUAIA FHD"),
                // Éditions régionales de France 3 écrites de deux façons.
                live("FR| FRANCE 3 PARIS IDF HD"), live("FR| FRANCE 3 PARIS ILE DE FRANCE FHD"),
                live("FR| FRANCE 3 POITOUCHAR HD"), live("FR| FRANCE 3 POTOU-CHARENTES FHD"),
                live("FR| FRANCE 3 BNORMANDIE HD"), live("FR| FRANCE 3 BASSE-NORMANDIE FHD"), live("FR| FRANCE 3 HAUTE-NORMANDIE FHD"),
                live("FR| FRANCE 3 FHD")]
        ).reduce(into: [String: String]()) { $0[$1.name] = $1.variantKey }

        XCTAssertEqual("fr le figaro idf", channels["FR| LE FIGARO TV IDF HD"])
        XCTAssertEqual("fr le figaro idf", channels["FR| LE FIGARO IDF FHD"])
        XCTAssertEqual(channels["FR| USHUAIA TV HD"], channels["FR| TV USHUAIA FHD"])
        // Seule à porter son nom : sa clé ne change pas (ses favoris non plus).
        XCTAssertEqual("fr bfm tv", channels["FR| BFM TV FHD"])
        XCTAssertEqual("fr tv breizh", channels["FR| TV BREIZH HD"])
        XCTAssertEqual("fr tf1", channels["FR| TF1 FHD"])

        XCTAssertEqual("fr france 3 paris ile de france", channels["FR| FRANCE 3 PARIS IDF HD"])
        XCTAssertEqual(channels["FR| FRANCE 3 PARIS IDF HD"], channels["FR| FRANCE 3 PARIS ILE DE FRANCE FHD"])
        XCTAssertEqual(channels["FR| FRANCE 3 POITOUCHAR HD"], channels["FR| FRANCE 3 POTOU-CHARENTES FHD"])
        XCTAssertEqual(channels["FR| FRANCE 3 BNORMANDIE HD"], channels["FR| FRANCE 3 BASSE-NORMANDIE FHD"])
        XCTAssertNotEqual(channels["FR| FRANCE 3 BASSE-NORMANDIE FHD"], channels["FR| FRANCE 3 HAUTE-NORMANDIE FHD"])
        XCTAssertEqual("fr france 3", channels["FR| FRANCE 3 FHD"])
    }

    func test_fifa_plus_qualities_are_separate_channels() {
        // Un flux différent par qualité : pas des versions de la même chaîne.
        let fhd = QualityParser.parse("FR| FIFA+ FHD")
        XCTAssertNotEqual(fhd.variantKey, QualityParser.parse("FR| FIFA+ HD").variantKey)
        XCTAssertEqual("FR| FIFA+", fhd.baseName)
        // Son secours de même qualité reste avec elle.
        XCTAssertEqual(fhd.variantKey, QualityParser.parse("FR| FIFA+ BKP FHD").variantKey)
    }

    func test_resolution_wording_around_the_quality_is_grouped_with_the_channel() {
        let tf1 = QualityParser.parse("FR| TF1 FHD")
        let uhd = QualityParser.parse("FR| TF1 (Résolution 4K)")
        XCTAssertEqual(tf1.variantKey, uhd.variantKey)
        XCTAssertEqual(StreamQuality.UHD, uhd.quality)
        XCTAssertEqual("FR| TF1", uhd.baseName)
        XCTAssertEqual("FR| TF1", QualityParser.parse("FR| TF1 (Resolution: UHD)").baseName)
        XCTAssertEqual(tf1.variantKey, QualityParser.parse("FR| TF1 HDR (Résolution Exclusive)").variantKey)
        XCTAssertEqual("FR| TF1", QualityParser.parse("FR| TF1 HDR (Résolution Exclusive)").baseName)
        XCTAssertEqual(tf1.variantKey, QualityParser.parse("FR| TF1 [Qualité réelle 4K]").variantKey)
        // Sans mention de qualité, le mot fait partie du nom.
        XCTAssertNotEqual(QualityParser.parse("Résolution TV").variantKey, QualityParser.parse("TV").variantKey)
        XCTAssertEqual("Résolution TV", QualityParser.parse("Résolution TV").baseName)
    }

    func test_codec_tags_are_ignored_for_grouping() {
        XCTAssertEqual(QualityParser.parse("Canal+ HEVC FHD").variantKey, QualityParser.parse("Canal+ SD").variantKey)
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("Canal+ HEVC FHD").quality)
    }
}

final class ContentClassifierTest: XCTestCase {

    func test_xtream_paths_decide_the_kind() {
        XCTAssertEqual(ContentKind.LIVE, ContentClassifier.classify("TF1", "http://h:8080/live/u/p/1.ts", "FR").kind)
        XCTAssertEqual(ContentKind.MOVIE, ContentClassifier.classify("Avatar (2009)", "http://h:8080/movie/u/p/2.mkv", "VOD").kind)
        XCTAssertEqual(ContentKind.SERIES, ContentClassifier.classify("Dark S01 E01", "http://h:8080/series/u/p/3.mp4", nil).kind)
        // Chaînes 24h/24 d'un groupe « Séries » : flux en direct Xtream, sans « /live/ ».
        XCTAssertEqual(ContentKind.LIVE, ContentClassifier.classify("FR| Friends 24/7", "http://h:8080/u/p/4", "FR| SÉRIES 24/7").kind)
        XCTAssertEqual(ContentKind.LIVE, ContentClassifier.classify("Kaamelott S01E01", "http://h:8080/u/p/5.ts", "SERIES TV").kind)
    }

    func test_tvg_type_attribute_wins() {
        XCTAssertEqual(
            ContentKind.MOVIE,
            ContentClassifier.classify("X", "http://h/live/x.m3u8", nil, ["tvg-type": "movie"]).kind
        )
    }

    func test_group_titles_and_file_extensions() {
        XCTAssertEqual(ContentKind.MOVIE, ContentClassifier.classify("Le Dîner de cons", "http://h/a/b.m3u8", "VOD | Comédie").kind)
        XCTAssertEqual(ContentKind.SERIES, ContentClassifier.classify("Lupin S02E03", "http://h/a/b.m3u8", "SÉRIES Netflix").kind)
        XCTAssertEqual(ContentKind.MOVIE, ContentClassifier.classify("Film maison", "http://h/films/film.mp4", nil).kind)
        XCTAssertEqual(ContentKind.LIVE, ContentClassifier.classify("Ciné+ Premier", "http://h/c/premier.m3u8", "FR | CINEMA").kind)
    }

    func test_movie_titles_are_cleaned_and_their_year_extracted() {
        let movie = ContentClassifier.classify("FR: Avatar (2009) FHD", "http://h/movie/u/p/1.mkv", "VOD")

        XCTAssertEqual("Avatar", movie.title)
        XCTAssertEqual(2009, movie.year)
        XCTAssertEqual(2017, ContentClassifier.classify("Blade Runner 2049 (2017)", "http://h/movie/1.mkv", nil).year)
        XCTAssertEqual("Blade Runner 2049", ContentClassifier.classify("Blade Runner 2049 (2017)", "http://h/movie/1.mkv", nil).title)
    }

    func test_episodes_are_parsed() {
        let episode = ContentClassifier.classify("FR: La Casa de Papel (2017) S03 E05", "http://h/series/1.mp4", nil)

        XCTAssertEqual(ContentKind.SERIES, episode.kind)
        XCTAssertEqual("La Casa de Papel", episode.title)
        XCTAssertEqual(2017, episode.year)
        XCTAssertEqual(EpisodeInfo("La Casa de Papel", 3, 5), episode.episode)
        XCTAssertEqual(EpisodeInfo("Dark", 1, 12), ContentClassifier.classify("Dark 1x12", "http://h/series/2.mp4", nil).episode)
        XCTAssertEqual(
            EpisodeInfo("Lupin", 2, 4),
            ContentClassifier.classify("Lupin Saison 2 Épisode 4", "http://h/series/3.mp4", nil).episode
        )
    }

    func test_live_channel_names_are_left_untouched() {
        let live = ContentClassifier.classify("FR| TF1 FHD", "http://h/live/u/p/1.ts", "FR")

        XCTAssertEqual("FR| TF1 FHD", live.title)
        XCTAssertNil(live.episode)
    }

    func test_version_tags_in_brackets_are_removed_without_breaking_the_title() {
        let series = ContentClassifier.classify(
            "Celui qui s'appelait Matthew Perry (MULTI) S01 E01",
            "http://p.example/series/u/p/1.mkv",
            "SERIES | DOCUMENTAIRES"
        )
        XCTAssertEqual("Celui qui s'appelait Matthew Perry", series.title)
        XCTAssertEqual(1, series.episode?.season)
        XCTAssertEqual(1, series.episode?.episode)

        let movie = ContentClassifier.classify("Le Grand Voyage [VOSTFR] (2019)", "http://p.example/movie/u/p/2.mkv", "VOD | DRAME")
        XCTAssertEqual("Le Grand Voyage", movie.title)
        XCTAssertEqual(2019, movie.year)

        let unclosed = ContentClassifier.classify("Un Titre (MULTI", "http://p.example/movie/u/p/3.mkv", "VOD | DRAME")
        XCTAssertEqual("Un Titre", unclosed.title)
    }

    func test_dolby_vision_mentions_are_removed_from_film_titles() {
        // « [VISION] » : copie en Dolby Vision. Cherché tel quel, « Dune - [VISION] » donnait une animation d'une minute
        // de 1990 portant ce nom (photo du 25/11/2026) au lieu du film.
        XCTAssertEqual("Dune", movie("Dune - [VISION]").title)
        let second = movie("Dune : Deuxième partie - [VISION] (2024)")
        XCTAssertEqual("Dune : Deuxième partie", second.title)
        XCTAssertEqual(2024, second.year)
        XCTAssertEqual("Avatar", movie("Avatar [DOLBY VISION]").title)
        XCTAssertEqual("Avatar", movie("Avatar (Vision)").title)
        // « Vision » hors d'une mention entre crochets fait partie du titre.
        XCTAssertEqual("Tunnel Vision", movie("Tunnel Vision (2023)").title)
        XCTAssertEqual("Vision", movie("Vision").title)
        // Reprise enregistrée sous l'ancien titre : retrouvée.
        XCTAssertEqual("dune", ContentClassifier.withoutVersionWords("dune vision", movie: true))
    }

    func test_parentheses_that_belong_to_the_title_are_kept() {
        let series = ContentClassifier.classify("Rick and Morty (US) S01E02", "http://p.example/series/u/p/4.mkv", "SERIES | ANIMATION")
        XCTAssertEqual("Rick and Morty (US)", series.title)
        // « (FR) » ne désigne la version française que pour un film.
        XCTAssertEqual("Skam (FR)", ContentClassifier.classify("Skam (FR) S01E02", "http://p.example/series/u/p/5.mkv", "SERIES").title)
        XCTAssertEqual("Tron (Legacy)", movie("Tron (Legacy) (2010)").title)
        XCTAssertEqual("The French Dispatch", movie("The French Dispatch (2021)").title)
    }

    private func movie(_ name: String) -> ContentClassifier.Result { ContentClassifier.classify(name, "http://p.example/movie/u/p/1.mkv", "VOD | FILMS") }

    func test_versions_of_a_film_share_its_title_and_year() {
        // Les deux copies de la photo : la même affiche, deux mentions de version.
        let names = ["À la dérive (Truefrench)",
            "À la dérive (FR)",
            "À la dérive (Truefrench 2018)",
            "À la dérive (TRUEFRENCH HDLight 1080p)",
            "À la dérive (True French)",
            "À la dérive [FR]",
            "À la dérive - FR",
            "FR - À la dérive (VF HD)",
            "À la dérive (Truefrench",
            "À la dérive (BluRay 1080p)",
            "À la dérive (2018) (TRUEFRENCH)",
            "À la dérive (True FR)",
            "À la dérive (TrueFR)"]
        for name in names { XCTAssertEqual("À la dérive", movie(name).title, name) }
        // Mention de version avant celle de qualité.
        XCTAssertEqual("Avatar", movie("Avatar (2009) VOSTFR 4K").title)
        XCTAssertEqual(2009, movie("Avatar (2009) VOSTFR 4K").year)
        XCTAssertEqual("Avatar", movie("Avatar MULTI FHD").title)
        XCTAssertEqual(2018, movie("À la dérive (Truefrench 2018)").year)
        XCTAssertEqual(2018, movie("À la dérive (FR) (2018)").year)
        XCTAssertEqual(2018, movie("À la dérive (2018) (TRUEFRENCH)").year)
        XCTAssertNil(movie("À la dérive (FR)").year)
        // Écritures réelles d'une playlist : la même affiche pour les deux.
        XCTAssertEqual("À la dérive", movie("À la dérive (True FR) 2018").title)
        XCTAssertEqual("À la dérive", movie("À la dérive  (FR) 2018").title)
        XCTAssertEqual(2018, movie("À la dérive (True FR) 2018").year)
    }

    func test_the_version_of_a_film_is_read_from_its_name() {
        func tag(_ name: String) -> String? { ContentClassifier.versionOf(name).tag }
        func rank(_ name: String) -> Int { ContentClassifier.versionOf(name).rank }

        XCTAssertEqual("TRUEFRENCH", tag("À la dérive (Truefrench)"))
        XCTAssertEqual("TRUEFRENCH", tag("À la dérive (True French HDLight)"))
        XCTAssertEqual("FR", tag("À la dérive (FR)"))
        XCTAssertEqual("TRUEFRENCH", tag("À la dérive (True FR) 2018"))
        // « True » seul dans un titre n'est pas une mention.
        XCTAssertNil(tag("True Lies (1994)"))
        XCTAssertEqual("FR", tag("FR - À la dérive (2018)"))
        XCTAssertEqual("VOSTFR", tag("FR: Avatar (2009) VOSTFR"))
        XCTAssertEqual("MULTI", tag("Avatar (MULTI) 4K"))
        XCTAssertEqual("EN", tag("EN: Avatar (2009)"))
        XCTAssertNil(tag("Avatar (2009) FHD"))
        // Un mot du titre n'est pas une mention de version.
        XCTAssertNil(tag("The French Dispatch (2021)"))
        XCTAssertEqual("VOSTFR", tag("The French Dispatch [VOSTFR]"))

        // Avec le titre déjà nettoyé (import de la playlist) : même résultat, sans le nettoyer à nouveau.
        XCTAssertEqual("TRUEFRENCH", ContentClassifier.versionOf("À la dérive (Truefrench 2018)", "À la dérive").tag)
        XCTAssertEqual("VOSTFR", ContentClassifier.versionOf("FR: Avatar (2009) VOSTFR 4K", "Avatar").tag)
        XCTAssertNil(ContentClassifier.versionOf("Avatar (2009) FHD", "Avatar").tag)
        XCTAssertNil(ContentClassifier.versionOf("The French Dispatch (2021)", "The French Dispatch").tag)

        // Version française (ou sans mention) d'abord, puis plusieurs langues, sous-titrée, autre langue.
        XCTAssertEqual(rank("Avatar (2009)"), rank("Avatar (Truefrench)"))
        XCTAssertEqual(rank("Avatar (FR)"), rank("Avatar (VF)"))
        XCTAssertTrue(rank("Avatar (VF)") > rank("Avatar (VFQ)"))
        XCTAssertTrue(rank("Avatar (VFQ)") > rank("Avatar (MULTI)"))
        XCTAssertTrue(rank("Avatar (MULTI)") > rank("Avatar (VOSTFR)"))
        XCTAssertTrue(rank("Avatar (VOSTFR)") > rank("EN: Avatar"))
        XCTAssertEqual(rank("Avatar (VO)"), rank("EN: Avatar"))
    }
}

final class VersionWordsTest: XCTestCase {

    func test_version_words_that_end_a_stored_title_are_removed() {
        XCTAssertEqual("a la derive", ContentClassifier.withoutVersionWords("a la derive truefrench", movie: true))
        XCTAssertEqual("a la derive", ContentClassifier.withoutVersionWords("a la derive fr", movie: true))
        XCTAssertEqual("a la derive", ContentClassifier.withoutVersionWords("a la derive truefrench hdlight 1080p", movie: true))
        XCTAssertEqual("avatar", ContentClassifier.withoutVersionWords("avatar", movie: true))
        // Série : « (FR) » fait partie du titre.
        XCTAssertEqual("skam fr", ContentClassifier.withoutVersionWords("skam fr", movie: false))
        XCTAssertEqual("lupin", ContentClassifier.withoutVersionWords("lupin multi", movie: false))
        // Un mot de version ailleurs qu'à la fin reste dans le titre.
        XCTAssertEqual("the french dispatch", ContentClassifier.withoutVersionWords("the french dispatch", movie: true))
    }
}

final class FranceRegionsTest: XCTestCase {

    func test_regional_editions_are_recognised() {
        XCTAssertEqual("alpes", FranceRegions.regionOf("FR| FRANCE 3 ALPES")?.key)
        XCTAssertEqual("Alpes", FranceRegions.regionOf("FR| FRANCE 3 ALPES")?.label)
        XCTAssertEqual("paris ile de france", FranceRegions.regionOf("FR| France 3 Paris Île-de-France FHD")?.key)
        XCTAssertEqual("cote d azur", FranceRegions.regionOf("France3 Côte d'Azur HD")?.key)
        XCTAssertEqual("bretagne", FranceRegions.regionOf("FR: F3 Bretagne")?.key)
        XCTAssertEqual("Corse ViaStella", FranceRegions.regionOf("FR| France 3 Corse ViaStella")?.label)
        // Nom mal écrit par la playlist : corrigé.
        XCTAssertEqual("Languedoc-Roussillon", FranceRegions.regionOf("FR| FRANCE 3 LANGUE-DOC")?.label)
        XCTAssertEqual("Languedoc-Roussillon", FranceRegions.regionOf("FR| France 3 Langue Doc HD")?.label)
        XCTAssertEqual("Languedoc-Roussillon", FranceRegions.regionOf("FR| FRANCE 3 LANGUEDOC")?.label)
    }

    func test_the_spellings_of_a_region_all_name_the_same_antenna() {
        // Les écritures des photos : une en HD, une autre en FHD, pour la même antenne.
        let spellings = ["basse normandie": ["BNORMANDIE", "BASSE-NORMANDIE", "B-NORMANDIE", "Basse Normandie", "NORMANDIE CAEN", "Caen"], "haute normandie": ["HAUTE-NORMANDIE", "HNORMANDIE", "H NORMANDIE", "Normandie Rouen"], "languedoc roussillon": ["LANGUE-DOC", "LANGUEDOC", "LANGUEDOC-ROUSSILLON", "LANGUEDOC ROUSILLON", "LANGUEDOC ROUS", "Occitanie Montpellier"], "champagne ardenne": ["CHAMP ARDENNE", "CHAMP ARDE", "Champagne-Ardenne", "CHAMPAGNE ARDENNES", "CHAMPAGNE", "Grand Est Reims"], "nord pas de calais": ["NORD PDC", "NORD PAS-DE-CALAIS", "NORD PAS DE CALAIS", "NPDC", "NORD", "Hauts-de-France Lille"], "paris ile de france": ["PARIS IDF", "PARIS ILE DE FRANCE", "Paris Île-de-France", "IDF", "ILE DE FRANCE", "PARIS"], "pays de la loire": ["PAYS DE LA LOIRE", "Pays de Loire", "PAYS LOIRE", "PDL", "Nantes"], "poitou charentes": ["POITOUCHAR", "POTOU-CHARENTES", "POITOU-CHARENTES", "POITOU CHARENTE", "POITOU"], "provence alpes": ["PROV ALPES", "PROVENCE-ALPES", "PROVENCE ALPES", "PROVENCE", "Marseille"], "rhone alpes": ["RHONES-ALPES", "RHONE ALPES", "Rhône-Alpes", "Auvergne-Rhône-Alpes Lyon"], "cote d azur": ["COTE-D'AZUR", "COTE AZUR", "Côte d'Azur", "COTEDAZUR", "Nice"], "corse via stella": ["CORSE VIA STELLA", "Corse ViaStella", "CORSE", "VIA STELLA"], "midi pyrenees": ["MIDI PYRENEES", "MIDI-PYRENEES", "MIDI PYR", "Midi-Pyrénées", "Toulouse"], "franche comte": ["Franche-Comté", "FRANCHE COMTE", "F COMTE"], "noa": ["NOA", "NoA", "Nouvelle-Aquitaine"], "alpes": ["ALPES", "Grenoble"], "centre": ["CENTRE", "Centre-Val de Loire", "CENTRE VAL DE LOIRE"], "bretagne": ["BRETAGNE", "BRET"]]
        for (key, names) in spellings {
            for name in names { XCTAssertEqual(key, FranceRegions.regionOf("FR| FRANCE 3 \(name) FHD")?.key, name) }
        }
        XCTAssertEqual("Nord-Pas-de-Calais", FranceRegions.regionOf("FR| FRANCE 3 NORD PDC")?.label)
        XCTAssertEqual("Paris Île-de-France", FranceRegions.regionOf("FR| FRANCE 3 PARIS IDF HD")?.label)
        // Identifiant du guide, écrit sans espaces.
        XCTAssertEqual("basse normandie", FranceRegions.regionOfGuide("France3BasseNormandie")?.key)
        XCTAssertEqual("noa", FranceRegions.regionOfGuide("France 3 NoA")?.key)
        XCTAssertEqual("corse via stella", FranceRegions.regionOfGuide("France3CorseViaStella")?.key)
    }

    func test_a_name_that_fits_no_antenna_or_several_stays_as_written() {
        // « Normandie » seule : Basse ou Haute, rien n'est supposé. De même pour une lettre ou deux.
        XCTAssertEqual("normandie", FranceRegions.regionOf("FR| FRANCE 3 NORMANDIE")?.key)
        XCTAssertEqual("b", FranceRegions.regionOf("FR| FRANCE 3 B")?.key)
        XCTAssertEqual("al", FranceRegions.regionOf("FR| FRANCE 3 AL")?.key)
        XCTAssertEqual("provence alpes cote d azur", FranceRegions.regionOf("FR| FRANCE 3 Provence-Alpes-Côte d'Azur")?.key)
        XCTAssertEqual("hauts de france", FranceRegions.regionOf("FR| FRANCE 3 HAUTS-DE-FRANCE")?.key)
        XCTAssertEqual("Sat", FranceRegions.regionOf("FR| FRANCE 3 SAT")?.label)
        // Deux antennes distinctes ne sont pas confondues.
        XCTAssertEqual("alpes", FranceRegions.regionOf("FRANCE 3 ALPES")?.key)
        XCTAssertEqual("aquitaine", FranceRegions.regionOf("FRANCE 3 AQUITAINE")?.key)
        XCTAssertEqual("alsace", FranceRegions.regionOf("FRANCE 3 ALSACE")?.key)
    }

    func test_the_version_key_of_a_regional_edition_carries_the_name_of_its_antenna() {
        XCTAssertEqual("fr france 3 paris ile de france", FranceRegions.variantKey("fr france 3 paris idf"))
        XCTAssertEqual("fr france 3 paris ile de france", FranceRegions.variantKey("fr f3 paris ile de france"))
        XCTAssertEqual("fr france 3 basse normandie", FranceRegions.variantKey("fr france 3 bnormandie"))
        XCTAssertEqual("france 3 alsace", FranceRegions.variantKey("france 3 alsace"))
        // Chaîne nationale, région inconnue, autre chaîne : pas une édition régionale connue.
        XCTAssertNil(FranceRegions.variantKey("fr france 3"))
        XCTAssertNil(FranceRegions.variantKey("fr france 3 +1"))
        XCTAssertNil(FranceRegions.variantKey("fr france 3 normandie"))
        XCTAssertNil(FranceRegions.variantKey("fr france 24"))
        XCTAssertNil(FranceRegions.variantKey("fr tf1"))
        // Réglage « Région de France 3 » enregistré avec l'ancienne écriture.
        XCTAssertEqual("paris ile de france", FranceRegions.keyOf("paris idf"))
        XCTAssertEqual("normandie", FranceRegions.keyOf("normandie"))
    }

    func test_national_channel_and_other_channels_are_not_regions() {
        XCTAssertNil(FranceRegions.regionOf("FR| FRANCE 3"))
        XCTAssertNil(FranceRegions.regionOf("FR| FRANCE 3 HD"))
        XCTAssertNil(FranceRegions.regionOf("FR| FRANCE 3 HDR (EXCLUS)"))
        XCTAssertNil(FranceRegions.regionOf("FR| France 3 +1"))
        XCTAssertNil(FranceRegions.regionOf("FR| France 2"))
        XCTAssertNil(FranceRegions.regionOf("FR| France 5"))
        XCTAssertNil(FranceRegions.regionOf("FR| France 3 Backup"))
    }
    func test_series_title_as_the_server_writes_it() {
        XCTAssertEqual("L'impératrice remariée", ContentClassifier.seriesTitle("L'impératrice remariée (MULTI) FHD"))
        XCTAssertEqual("L'impératrice remariée", ContentClassifier.seriesTitle("L'impératrice remariée (MULTI) FHD S01 E01"))
        XCTAssertEqual("Fairy Tail", ContentClassifier.seriesTitle("FR: Fairy Tail (2009)"))
    }

    func test_atlas_names_are_read_like_the_others() {
        XCTAssertEqual("Faites entrer l'accusé", LiveVariants.readableName("742. Faites entrer l'accusé"))
        // Numéro à deux chiffres : une chaîne « événement » numérotée, gardé.
        XCTAssertEqual("01. Rugby | No Event", LiveVariants.readableName("01. Rugby | No Event"))
        XCTAssertEqual("BFM TV", LiveVariants.readableName("NEWS | BFM TV"))
        XCTAssertEqual("FR | PIWI", LiveVariants.readableName("KIDS-FR | PIWI"))
        XCTAssertEqual("LIGUE1+ 2", LiveVariants.readableName("DAZN | LIGUE1+ 2"))
        XCTAssertEqual("DAZN FR+ 1", LiveVariants.readableName("DAZN FR+ 1"))
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("CANAL+ ⓈⓊⓅⒺⓇⒽⒹ").quality)
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("BEIN SPORT 1 ˢᵁᴾᴱᴿᴴᴰ").quality)
        XCTAssertEqual(StreamQuality.FHD, QualityParser.parse("TF1 SUPER HD").quality)
        XCTAssertEqual(QualityParser.parse("CANAL+ HD").variantKey, QualityParser.parse("CANAL+ ⓈⓊⓅⒺⓇⒽⒹ").variantKey)
    }

    func test_event_channels_are_keyed_by_their_slot() {
        let dazn = "DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)"
        XCTAssertEqual("DAZN FR 14", LiveVariants.eventSlot(dazn))
        XCTAssertEqual("DAZN FR 14 · Venise vs. Sassuolo · Serie A Enilive (07/12 18:30)", LiveVariants.eventTitle(dazn))
        XCTAssertEqual("AFL 01", LiveVariants.eventSlot("AFL 01 | No Event"))
        XCTAssertEqual("US (BTN+ 01)", LiveVariants.eventSlot("US (BTN+ 01) | Cross Country: Wisconsin Invitational (2025-10-17 11:10:00)"))
        // Pas un programme après la barre : pas un créneau.
        XCTAssertNil(LiveVariants.eventSlot("BEIN SPORTS 1 | HD"))
        XCTAssertNil(LiveVariants.eventSlot("4K | TF1"))
        XCTAssertNil(LiveVariants.eventSlot("FR | TF1"))
        XCTAssertNil(LiveVariants.eventTitle("FR | TF1"))
    }

    func test_ici_editions_of_france_3_are_regions_the_ici_radios_are_not() {
        XCTAssertEqual("Alsace", FranceRegions.regionOfIci("ICI Alsace")?.label)
        XCTAssertEqual("Paris Île-de-France", FranceRegions.regionOfIci("ICI Paris-Ile-de-France")?.label)
        XCTAssertNil(FranceRegions.regionOfIci("ICI TOUT COMMENCE"))
        XCTAssertEqual("fr france 3 alsace", FranceRegions.iciVariantKey("fr ici alsace"))
        XCTAssertNil(FranceRegions.iciVariantKey("ici tout commence"))
        XCTAssertEqual(LiveVariants.key("france 3 alsace"), LiveVariants.key("ici alsace"))
        // Radio « ICI Alsace » (ex-France Bleu) : son propre nom.
        XCTAssertEqual("ici alsace", LiveVariants.key("ici alsace", radio: true))
        XCTAssertEqual("Alsace", FranceRegions.regionOfKey("france 3 alsace")?.label)
    }
}
