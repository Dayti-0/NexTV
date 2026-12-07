import XCTest
@testable import NixCore


final class M3uParserTest: XCTestCase {

    private func parse(_ text: String, _ parser: M3uParser = M3uParser()) -> M3uPlaylist { try! parser.parse(text) }

    func test_parses_header_epg_urls_and_extinf_attributes() {
        let playlist = parse(
            """
            #EXTM3U url-tvg="http://epg.example/a.xml.gz,http://epg.example/b.xml" x-tvg-url="http://epg.example/a.xml.gz"
            #EXTINF:-1 tvg-id="tf1.fr" tvg-name="TF1" tvg-logo="http://logo/tf1.png" group-title="Généralistes",TF1 HD
            http://stream.example/tf1.m3u8
            """
        )

        XCTAssertTrue(playlist.hasHeader)
        XCTAssertEqual(["http://epg.example/a.xml.gz", "http://epg.example/b.xml"], playlist.epgUrls)
        let entry = playlist.entries.first!
        XCTAssertEqual("TF1 HD", entry.title)
        XCTAssertEqual("http://stream.example/tf1.m3u8", entry.url)
        XCTAssertEqual(-1.0, entry.duration!, accuracy: 0.0)
        XCTAssertEqual("tf1.fr", entry.attributes["tvg-id"])
        XCTAssertEqual("http://logo/tf1.png", entry.attributes["tvg-logo"])
        XCTAssertEqual("Généralistes", entry.group)
        XCTAssertTrue(entry.hasExtInf)
    }

    func test_commas_inside_quoted_attributes_do_not_end_the_attribute_list() {
        let entry = parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="News, Sport" tvg-name='Euro, News',Euronews, édition FR
            http://s/1
            """
        ).entries.first!

        XCTAssertEqual("News, Sport", entry.group)
        XCTAssertEqual("Euro, News", entry.attributes["tvg-name"])
        XCTAssertEqual("Euronews, édition FR", entry.title)
    }

    func test_unquoted_attributes_and_missing_title() {
        let entry = parse("#EXTM3U\n#EXTINF:0 tvg-id=abc TVG-NAME=Chaine\nhttp://s/1\n").entries.first!

        XCTAssertEqual("abc", entry.attributes["tvg-id"])
        XCTAssertEqual("Chaine", entry.attributes["tvg-name"])
        XCTAssertNil(entry.title)
    }

    func test_extgrp_and_vlc_options_apply_to_the_next_entry_only() {
        let playlist = parse(
            """
            #EXTM3U
            #EXTINF:-1,Première
            #EXTGRP:Cinéma
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 (X11)
            #EXTVLCOPT:http-referrer=http://site.example/
            #EXTVLCOPT:network-caching=1000
            http://s/1
            #EXTINF:-1,Deuxième
            http://s/2
            """
        )

        let first = playlist.entries[0], second = playlist.entries[1]
        XCTAssertEqual("Cinéma", first.group)
        XCTAssertEqual(["User-Agent": "Mozilla/5.0 (X11)", "Referer": "http://site.example/"], first.headers)
        XCTAssertNil(second.group)
        XCTAssertTrue(second.headers.isEmpty)
    }

    func test_exthttp_json_and_kodiprop_headers_and_drm() {
        let entry = parse(
            """
            #EXTM3U
            #EXTINF:-1,Protégée
            #EXTHTTP:{"cookie":"session=1","User-Agent":"Player\\/1.0"}
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.stream_headers=Referer=http%3A%2F%2Fa.example%2F
            https://s/manifest.mpd
            """
        ).entries.first!

        XCTAssertTrue(entry.drmProtected)
        XCTAssertEqual("session=1", entry.headers["Cookie"])
        XCTAssertEqual("Player/1.0", entry.headers["User-Agent"])
        XCTAssertEqual("http://a.example/", entry.headers["Referer"])
    }

    func test_handles_bom_crlf_blank_lines_and_comments() {
        let playlist = parse("﻿#EXTM3U\r\n\r\n#EXTREM: commentaire\r\n#EXTINF:-1,A\r\nhttp://s/a\r\n#EXTINF:-1,B\rhttp://s/b")

        XCTAssertTrue(playlist.hasHeader)
        XCTAssertEqual(["A", "B"], playlist.entries.map { $0.title })
        XCTAssertEqual(["http://s/a", "http://s/b"], playlist.entries.map { $0.url })
    }

    func test_plain_url_list_without_header() {
        let playlist = parse("http://s/a.ts\nhttp://s/b.ts\n")

        XCTAssertFalse(playlist.hasHeader)
        XCTAssertEqual(2, playlist.entries.count)
        XCTAssertFalse(playlist.entries.first!.hasExtInf)
    }

    func test_detects_hls_media_playlists() {
        let master = parse("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1280000\nlow/index.m3u8\n")
        let media = parse("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:9.97,\nseg0.ts\n")

        XCTAssertTrue(master.isHlsMedia)
        XCTAssertTrue(media.isHlsMedia)
        XCTAssertTrue(media.entries.isEmpty)
    }

    func test_truncates_beyond_max_entries() {
        var text = "#EXTM3U\n"
        for i in 0..<10 { text += "#EXTINF:-1,C\(i)\nhttp://s/\(i)\n" }
        let playlist = parse(text, M3uParser(maxEntries: 3))

        XCTAssertEqual(3, playlist.entries.count)
        XCTAssertTrue(playlist.truncated)
    }

    func test_rejects_content_without_line_breaks() {
        XCTAssertThrowsError(try M3uParser(maxLineLength: 100).parse(String(repeating: "x", count: 200)))
    }
}
