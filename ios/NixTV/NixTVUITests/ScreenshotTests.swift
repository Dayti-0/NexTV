import XCTest

/// Parcours de l'appli sur le simulateur avec le contenu de démonstration (`-NixTVDemo`), et captures d'écran
/// (pièces jointes du rapport, et fichiers PNG dans `SCREENSHOT_DIR` quand la CI le donne).
final class ScreenshotTests: XCTestCase {

    override func setUpWithError() throws {
        continueAfterFailure = true
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDownWithError() throws {
        XCUIDevice.shared.orientation = .portrait
    }

    private func launch(_ arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-NixTVDemo"] + arguments
        app.launch()
        return app
    }

    private func shot(_ name: String) {
        let screenshot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let directory = ProcessInfo.processInfo.environment["SCREENSHOT_DIR"], !directory.isEmpty {
            let url = URL(fileURLWithPath: directory).appendingPathComponent("\(name).png")
            try? FileManager.default.createDirectory(atPath: directory, withIntermediateDirectories: true)
            try? screenshot.pngRepresentation.write(to: url)
        }
    }

    private func waitForChannels(_ app: XCUIApplication) {
        XCTAssertTrue(app.buttons["channel-TF1"].waitForExistence(timeout: 20), "La liste des chaînes ne s'affiche pas")
    }

    func test01_welcomeAndPlaylistForm() {
        let app = launch(["-NixTVEmpty"])
        XCTAssertTrue(app.buttons["addPlaylist"].waitForExistence(timeout: 15))
        shot("01-accueil")
        app.buttons["addPlaylist"].tap()
        XCTAssertTrue(app.textFields["server"].waitForExistence(timeout: 5))
        shot("02-ajout-abonnement")
    }

    func test02_tabs() {
        let app = launch()
        waitForChannels(app)
        shot("03-direct")

        app.tabBars.buttons["Films"].tap()
        sleep(1)
        shot("04-films")
        let movie = app.buttons["movie-Intouchables"]
        XCTAssertTrue(movie.waitForExistence(timeout: 5))
        movie.tap()
        XCTAssertTrue(app.buttons["playMovie"].waitForExistence(timeout: 5))
        shot("05-fiche-film")

        app.tabBars.buttons["Séries"].tap()
        sleep(1)
        shot("06-series")
        let series = app.buttons["series-Lupin"]
        XCTAssertTrue(series.waitForExistence(timeout: 5))
        series.tap()
        sleep(1)
        shot("07-fiche-serie")

        app.tabBars.buttons["Guide"].tap()
        sleep(2)
        shot("08-guide")

        app.tabBars.buttons["Réglages"].tap()
        sleep(1)
        shot("09-reglages")
    }

    func test03_search() {
        let app = launch()
        waitForChannels(app)
        let search = app.searchFields.firstMatch
        if !search.exists { app.swipeDown() }
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("rmc")
        sleep(1)
        shot("10-recherche")
        XCTAssertTrue(app.buttons["channel-RMC Story"].exists)
        XCTAssertFalse(app.buttons["channel-TF1"].exists)
    }

    /// Direct public officiel (HLS) avec le lecteur d'Apple.
    func test04_playLiveWithApplePlayer() {
        play(engine: "apple", shotName: "11-lecture-apple")
    }

    /// Le même direct avec VLC (le lecteur des flux MPEG-TS des abonnements).
    func test05_playLiveWithVLC() {
        play(engine: "vlc", shotName: "12-lecture-vlc")
    }

    private func play(engine: String, shotName: String) {
        let app = launch(["-NixTVEngine", engine])
        waitForChannels(app)
        // RMC Story est loin dans la liste (chaîne 23) : retrouvée par la recherche.
        let search = app.searchFields.firstMatch
        if !search.exists { app.swipeDown() }
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("rmc story")
        let channel = app.buttons["channel-RMC Story"]
        XCTAssertTrue(channel.waitForExistence(timeout: 5))
        channel.tap()
        // Le temps que le flux démarre (le direct public met quelques secondes).
        sleep(25)
        app.tap()
        sleep(1)
        shot(shotName)
        XCTAssertFalse(app.staticTexts["Impossible de lire cette chaîne pour le moment. Les autres qualités ont aussi été essayées."].exists,
                       "Le direct ne s'ouvre pas avec \(engine)")
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        app.tap()
        sleep(1)
        shot(shotName + "-paysage")
        XCUIDevice.shared.orientation = .portrait
    }

    func test06_landscapeLists() {
        let app = launch()
        waitForChannels(app)
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(2)
        shot("13-direct-paysage")
        app.tabBars.buttons["Guide"].tap()
        sleep(2)
        shot("14-guide-paysage")
    }
}
