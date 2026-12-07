import XCTest
@testable import NixCore

/// Reprise des essais de `M3uPlaylistLoaderTest` (Android) qui ne dépendent pas du réseau.
final class PlaylistBuilderTests: XCTestCase {

    func test_relative_stream_urls_are_resolved_against_the_playlist_url() throws {
        let text = """
            #EXTM3U url-tvg="http://epg.example/guide.xml.gz"
            #EXTINF:-1 tvg-id="tf1.fr" tvg-logo="logos/tf1.png" group-title="FR",TF1
            tf1.m3u8
            #EXTINF:-1 tvg-chno="2",France 2
            /live/2.ts|User-Agent=VLC
            #EXTINF:-1,Radio RTMP
            rtmp://radio.example/live
            """
        let result = try PlaylistBuilder.build(text: text, baseUrl: "http://h.example/lists/fr/playlist.m3u")
        let byName = Dictionary(uniqueKeysWithValues: result.channels.map { ($0.name, $0) })
        let tf1 = byName["TF1"]!, f2 = byName["France 2"]!, radio = byName["Radio RTMP"]!
        XCTAssertEqual("http://h.example/lists/fr/tf1.m3u8", tf1.stream.url)
        XCTAssertEqual(StreamFormat.HLS, tf1.stream.format)
        XCTAssertEqual("http://h.example/lists/fr/logos/tf1.png", tf1.logoUrl)
        XCTAssertEqual("tf1.fr", tf1.tvgId)
        XCTAssertEqual("FR", tf1.groupTitle)
        XCTAssertEqual("http://h.example/live/2.ts", f2.stream.url)
        XCTAssertEqual(StreamFormat.MPEG_TS, f2.stream.format)
        XCTAssertEqual(["User-Agent": "VLC"], f2.stream.headers)
        XCTAssertEqual("2", f2.channelNumber)
        // Sur iPhone, VLC lit le RTMP : flux « limité » au lieu de refusé.
        XCTAssertEqual(StreamSupport.LIMITED, radio.stream.support)
        XCTAssertEqual(["http://epg.example/guide.xml.gz"], result.epgUrls)
    }

    func test_entries_are_classified() throws {
        let text = """
            #EXTM3U
            #EXTINF:-1 group-title="FR",TF1 FHD
            http://h/live/u/p/1.ts
            #EXTINF:-1 group-title="FR",TF1 HD
            http://h/live/u/p/2.ts
            #EXTINF:-1 group-title="VOD",Avatar (2009)
            http://h/movie/u/p/3.mkv
            #EXTINF:-1 group-title="Séries",Dark S01 E02
            http://h/series/u/p/4.mp4
            """
        let channels = try PlaylistBuilder.build(text: text, baseUrl: nil).channels
        XCTAssertEqual([ContentKind.LIVE, .LIVE, .MOVIE, .SERIES], channels.map { $0.kind })
        XCTAssertEqual(channels[0].variantKey, channels[1].variantKey)
        XCTAssertEqual(StreamQuality.FHD, channels[0].quality)
        XCTAssertEqual("Avatar", channels[2].title)
        XCTAssertEqual(2009, channels[2].year)
        XCTAssertEqual(EpisodeInfo("Dark", 1, 2), channels[3].episode)
        // Chaînes rassemblées : rang, thème et nom propre.
        XCTAssertEqual("TNT", channels[0].theme)
        XCTAssertEqual("TF1", channels[0].niceTitle)
        XCTAssertNotNil(channels[0].lineup)
    }

    func test_html_pages_json_and_arbitrary_text_are_not_playlists() {
        XCTAssertThrowsError(try PlaylistBuilder.build(text: "<!DOCTYPE html><html><body>Abonnement expiré</body></html>", baseUrl: nil)) {
            XCTAssertEqual(PlaylistError.htmlInsteadOfPlaylist, $0 as? PlaylistError)
        }
        XCTAssertThrowsError(try PlaylistBuilder.build(text: #"{"user_info":{"auth":0}}"#, baseUrl: nil)) {
            XCTAssertEqual(PlaylistError.notAPlaylist, $0 as? PlaylistError)
        }
        XCTAssertThrowsError(try PlaylistBuilder.build(text: "Bonjour,\nceci n'est pas une playlist\n", baseUrl: nil)) {
            XCTAssertEqual(PlaylistError.notAPlaylist, $0 as? PlaylistError)
        }
    }

    func test_empty_content_and_playlists_without_entries() {
        XCTAssertThrowsError(try PlaylistBuilder.build(text: "", baseUrl: nil)) { XCTAssertEqual(PlaylistError.empty, $0 as? PlaylistError) }
        XCTAssertThrowsError(try PlaylistBuilder.build(text: "#EXTM3U\n# rien\n", baseUrl: nil)) {
            XCTAssertEqual(PlaylistError.noChannels, $0 as? PlaylistError)
        }
    }

    func test_hls_manifest_becomes_a_single_stream() throws {
        let result = try PlaylistBuilder.build(text: "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:9.97,\nseg0.ts\n", baseUrl: "http://h.example/live/index.m3u8")
        XCTAssertEqual(1, result.channels.count)
        XCTAssertEqual("http://h.example/live/index.m3u8", result.channels[0].stream.url)
        XCTAssertEqual(StreamFormat.HLS, result.channels[0].stream.format)
    }

    func test_film_quality_comes_from_its_name_else_from_its_category() throws {
        let text = """
            #EXTM3U
            #EXTINF:-1 group-title="VOD",Avatar (2009) 4K
            http://h/movie/u/p/1.mkv
            #EXTINF:-1 group-title="FILMS FHD",Heat (1995)
            http://h/movie/u/p/2.mkv
            #EXTINF:-1 group-title="FILMS FHD",Alien (1979) HD
            http://h/movie/u/p/3.mkv
            #EXTINF:-1 group-title="VOD",Seven (1995)
            http://h/movie/u/p/4.mkv
            #EXTINF:-1 group-title="Séries",Dark S01 E02 FHD
            http://h/series/u/p/5.mp4
            """
        let channels = try PlaylistBuilder.build(text: text, baseUrl: nil).channels
        XCTAssertEqual([StreamQuality.UHD, .FHD, .HD, nil, .FHD], channels.map { $0.quality })
        XCTAssertEqual(["Avatar", "Heat", "Alien", "Seven"], channels.prefix(4).map { $0.title })
        XCTAssertEqual(EpisodeInfo("Dark", 1, 2), channels[4].episode)
        XCTAssertEqual(["", "", "", "", ""], channels.map { $0.variantKey })
    }

    func test_windows_line_endings_and_byte_order_mark() throws {
        let text = "\u{FEFF}#EXTM3U\r\n#EXTINF:-1 group-title=\"FR\",TF1 HD\r\nhttp://h/live/u/p/1.ts\r\n"
        let channels = try PlaylistBuilder.build(text: text, baseUrl: nil).channels
        XCTAssertEqual(["TF1 HD"], channels.map { $0.name })
        XCTAssertEqual("http://h/live/u/p/1.ts", channels[0].stream.url)
    }
}
