import XCTest
@testable import NixCore


final class XtreamAccountTest: XCTestCase {

    func test_playlist_link_is_built_from_server_username_and_password() {
        XCTAssertEqual(
            "http://iptv.example.com:8080/get.php?username=user1&password=secret&type=m3u_plus&output=ts",
            XtreamAccount("iptv.example.com:8080", "user1", "secret").playlistUrl()
        )
        XCTAssertEqual(
            "https://iptv.example.com/get.php?username=user1&password=secret&type=m3u_plus&output=ts",
            XtreamAccount(" https://iptv.example.com/ ", "user1", "secret").playlistUrl()
        )
    }

    func test_provider_guide_link_is_built_from_the_playlist_link() {
        XCTAssertEqual(
            "http://iptv.example.com:8080/xmltv.php?username=user1&password=secret",
            XtreamAccount.parse("http://iptv.example.com:8080/get.php?username=user1&password=secret&type=m3u_plus&output=ts")?.xmltvUrl()
        )
    }

    func test_pasted_path_and_parameters_are_dropped_from_the_server_written_port_kept() {
        XCTAssertEqual(
            "http://iptv.example.com:80/get.php?username=u&password=p&type=m3u_plus&output=ts",
            XtreamAccount("http://iptv.example.com:80/get.php?username=old&password=old", "u", "p").playlistUrl()
        )
    }

    func test_special_characters_are_encoded() {
        let url = XtreamAccount("iptv.example.com", "a b", "p&w=d#").playlistUrl()!
        XCTAssertEqual(XtreamAccount("http://iptv.example.com", "a b", "p&w=d#"), XtreamAccount.parse(url))
    }

    func test_invalid_servers_are_rejected() {
        XCTAssertNil(XtreamAccount("", "u", "p").playlistUrl())
        XCTAssertNil(XtreamAccount("ftp://iptv.example.com", "u", "p").playlistUrl())
        XCTAssertNil(XtreamAccount("iptv example.com", "u", "p").playlistUrl())
    }

    func test_xtream_playlist_links_are_recognised() {
        XCTAssertEqual(
            XtreamAccount("http://iptv.example.com:8080", "user1", "secret"),
            XtreamAccount.parse("http://iptv.example.com:8080/get.php?username=user1&password=secret&type=m3u_plus&output=ts")
        )
        XCTAssertEqual(
            XtreamAccount("http://iptv.example.com:80", "user1", "secret"),
            XtreamAccount.parse("http://iptv.example.com:80/get.php?username=user1&password=secret&type=m3u_plus&output=ts")
        )
        XCTAssertNil(XtreamAccount.parse("http://iptv.example.com/playlist.m3u"))
        XCTAssertNil(XtreamAccount.parse("http://iptv.example.com/get.php?type=m3u_plus"))
    }

    func test_password_never_appears_in_toString() {
        XCTAssertFalse(XtreamAccount("iptv.example.com", "user1", "secret").description.contains("secret"))
    }
}
