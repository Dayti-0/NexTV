import XCTest
@testable import NixCore

final class LibraryTests: XCTestCase {

    private let playlist = """
        #EXTM3U
        #EXTINF:-1 tvg-id="TF1.fr" tvg-logo="http://logo/tf1.png" group-title="FR TV",|FR| TF1 HD
        http://h/live/u/p/1.ts
        #EXTINF:-1 group-title="FR TV",|FR| TF1 FHD
        http://h/live/u/p/2.ts
        #EXTINF:-1 group-title="FR TV",|FR| TF1 4K
        http://h/live/u/p/3.ts
        #EXTINF:-1 group-title="FR TV",|FR| FRANCE 3 ALPES HD
        http://h/live/u/p/4.ts
        #EXTINF:-1 group-title="FR TV",|FR| FRANCE 3 BRETAGNE HD
        http://h/live/u/p/5.ts
        #EXTINF:-1 group-title="FR TV",▀▄ FR ▀▄▀▄ CINEMA ▄▀▄
        http://h/live/u/p/6.ts
        #EXTINF:-1 group-title="FR TV",|FR| CINE FRISSON HD
        http://h/live/u/p/7.ts
        #EXTINF:-1 group-title="ARABES",|AR| MBC 1 HD
        http://h/live/u/p/8.ts
        #EXTINF:-1 group-title="VOD | DRAME",À la dérive (Truefrench) (2018)
        http://h/movie/u/p/9.mkv
        #EXTINF:-1 group-title="VOD | DRAME",À la dérive (VOSTFR) (2018) 4K
        http://h/movie/u/p/10.mkv
        #EXTINF:-1 group-title="FILMS ARABES",Un film arabe (2020)
        http://h/movie/u/p/11.mkv
        #EXTINF:-1 group-title="SERIES FR",Dark S01 E02
        http://h/series/u/p/12.mp4
        #EXTINF:-1 group-title="SERIES FR",Dark S01 E01
        http://h/series/u/p/13.mp4
        #EXTINF:-1 group-title="SERIES FR",Dark S02 E01 - Le retour
        http://h/series/u/p/14.mp4
        """

    private func library(_ options: LibraryOptions = LibraryOptions()) throws -> Library {
        Library.build(try PlaylistBuilder.build(text: playlist, baseUrl: nil).channels, options: options)
    }

    func test_versions_of_a_channel_are_one_entry_best_quality_first() throws {
        let lib = try library()
        let tf1 = lib.channels.first { $0.name == "TF1" }!
        XCTAssertEqual([StreamQuality.UHD, .FHD, .HD], tf1.qualities)
        XCTAssertEqual("http://logo/tf1.png", tf1.logoUrl)
        XCTAssertEqual("TNT", tf1.category)
        // Séparateur absent, Ciné+ Frisson rangée dans Cinéma.
        XCTAssertFalse(lib.channels.contains { $0.name.contains("▀") })
        XCTAssertEqual("Cinéma", lib.channels.first { $0.name == "Ciné+ Frisson" }?.category)
        XCTAssertEqual("TF1", lib.channels.first?.name)
    }

    func test_only_the_chosen_france_3_region_is_shown() throws {
        XCTAssertFalse(try library().channels.contains { $0.region != nil })
        let alpes = try library(LibraryOptions(franceRegion: "alpes"))
        XCTAssertEqual(["France 3 Alpes"], alpes.channels.filter { $0.region != nil }.map(\.name))
        XCTAssertEqual(["alpes", "bretagne"], alpes.regions.map(\.key))
    }

    func test_french_only_hides_foreign_channels_and_films() throws {
        XCTAssertTrue(try library().channels.contains { $0.name.contains("MBC") })
        let french = try library(LibraryOptions(frenchOnly: true))
        XCTAssertFalse(french.channels.contains { $0.name.contains("MBC") })
        XCTAssertFalse(french.movies.contains { $0.title == "Un film arabe" })
    }

    func test_copies_of_a_film_share_one_poster_french_version_first() throws {
        let movie = try library().movies.first { $0.title == "À la dérive" }!
        XCTAssertEqual(2, movie.copies.count)
        XCTAssertEqual(2018, movie.year)
        XCTAssertTrue(movie.best.name.contains("Truefrench"))
    }

    func test_series_are_split_into_seasons_in_episode_order() throws {
        let dark = try library().series.first { $0.title == "Dark" }!
        XCTAssertEqual([1, 2], dark.seasons.map(\.number))
        XCTAssertEqual([1, 2], dark.seasons[0].episodes.map(\.number))
        XCTAssertEqual("Le retour", dark.seasons[1].episodes[0].title)
        XCTAssertEqual("Séries", dark.category)
    }

    func test_search_ignores_accents_and_case() {
        XCTAssertTrue(SearchMatcher.matches("Ciné+ Frisson", SearchMatcher.words("cine fris")))
        XCTAssertTrue(SearchMatcher.matches("À la dérive", SearchMatcher.words("DERIVE")))
        XCTAssertFalse(SearchMatcher.matches("TF1", SearchMatcher.words("france")))
    }

    func test_quality_plan_starts_with_the_best_quality_without_4k_and_steps_down() throws {
        let tf1 = try library().channels.first { $0.name == "TF1" }!
        XCTAssertEqual([StreamQuality.FHD, .HD, .UHD], QualityPlan.order(tf1.versions).map(\.quality))
        XCTAssertEqual([StreamQuality.UHD, .FHD, .HD], QualityPlan.order(tf1.versions, allowUhd: true).map(\.quality))
        // Qualité qui a fonctionné la dernière fois : on part d'elle.
        XCTAssertEqual([StreamQuality.HD, .UHD, .FHD], QualityPlan.order(tf1.versions, remembered: .HD).map(\.quality))
        // Version en panne : en dernier.
        let fhd = tf1.versions.first { $0.quality == .FHD }!.stream.url
        XCTAssertEqual([StreamQuality.HD, .UHD, .FHD], QualityPlan.order(tf1.versions, broken: [fhd]).map(\.quality))
    }

    func test_guide_gives_the_current_and_next_programme() throws {
        let lib = try library()
        let tf1 = lib.channels.first { $0.name == "TF1" }!
        let position = tf1.versions.first { $0.tvgId == "TF1.fr" }!.position
        var guide = GuideData()
        let a = Programme(epgChannelId: "tf1.fr", startMillis: 1000, stopMillis: 2000, title: "Journal")
        let b = Programme(epgChannelId: "tf1.fr", startMillis: 2000, stopMillis: 3000, title: "Film")
        guide.add(EpgImportResult(mapping: [position: "tf1.fr"], programmes: [b, a], skippedProgrammes: 0, coveredEpgIds: ["tf1.fr"], lateChannels: []))
        XCTAssertEqual("Journal", guide.nowAndNext(for: tf1, at: 1500).current?.title)
        XCTAssertEqual("Film", guide.nowAndNext(for: tf1, at: 1500).next?.title)
        XCTAssertNil(guide.nowAndNext(for: tf1, at: 500).current)
        XCTAssertEqual("Journal", guide.nowAndNext(for: tf1, at: 500).next?.title)
        XCTAssertEqual(0.5, programmeProgress(a, at: 1500), accuracy: 0.001)
        guide.dropEnded(before: 2500)
        XCTAssertEqual(["Film"], guide.programmes(for: tf1).map(\.title))
    }

    func test_guide_data_survives_a_round_trip_through_json() throws {
        var guide = GuideData(updatedAtMillis: 42)
        guide.add(EpgImportResult(
            mapping: [3: "a"], programmes: [Programme(epgChannelId: "a", startMillis: 1, stopMillis: 2, title: "X")],
            skippedProgrammes: 0, coveredEpgIds: ["a"], lateChannels: []
        ))
        let decoded = try JSONDecoder().decode(GuideData.self, from: JSONEncoder().encode(guide))
        XCTAssertEqual(["a"], Array(decoded.programmes.keys))
        XCTAssertEqual("a", decoded.mapping[3])
        XCTAssertEqual(42, decoded.updatedAtMillis)
    }

    #if canImport(Compression)
    func test_gzip_guides_are_decompressed() throws {
        let gz = Data(base64Encoded: "H4sIAJXYFmsC/+3MsQqCUBiG4b2rEPcU978zegXdwCGVBDuESdDd59Di3vhsHy98T2zvFLd7LmVcqnm41NvUNdNapxjm13PJn3PJjzFd+y7aQ4n299rXbpwCBAKBQCAQCAQCgUAgEAgEAoFAIBAIBAKBQCAQCAQCgUAgEAgEAoFAIBAIBAKBQCAQ6L/QF6zUcE8IOQAA")!
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let source = directory.appendingPathComponent("guide.xml.gz"), target = directory.appendingPathComponent("guide.xml")
        try gz.write(to: source)
        XCTAssertTrue(Gunzip.isGzip(source))
        try Gunzip.decompress(source, to: target)
        let text = try String(contentsOf: target, encoding: .utf8)
        XCTAssertEqual(200, text.components(separatedBy: "\n").filter { !$0.isEmpty }.count)
        XCTAssertTrue(text.hasPrefix("<tv><channel id=\"tf1.fr\">"))
    }
    #endif
}
