import XCTest

@MainActor
final class Demo: XCTestCase {
    func shot(_ n: String) throws {
        let d = ProcessInfo.processInfo.environment["SHOT_DIR"] ?? NSTemporaryDirectory()
        try XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: d).appendingPathComponent(n + ".png"))
    }
    func testStartVomHomescreen() throws {
        continueAfterFailure = false
        let home = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        XCUIDevice.shared.press(.home)
        let icon = home.icons["1312er BRETT PRO X"]
        XCTAssertTrue(icon.waitForExistence(timeout: 30), "Icon fehlt")
        for _ in 0..<4 where !icon.isHittable { home.swipeLeft(); sleep(1) }
        sleep(1); try shot("1-homescreen")
        icon.tap()
        let app = XCUIApplication(bundleIdentifier: "com.brett1312.prox")
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "App startet nicht")
        let play = app.webViews.buttons["PLAY"].firstMatch
        XCTAssertTrue(play.waitForExistence(timeout: 60), "Oberfläche fehlt")
        sleep(2); try shot("2-gestartet")
        play.tap()
        XCTAssertTrue(app.webViews.buttons["PAUSE"].firstMatch.waitForExistence(timeout: 20), "Deck läuft nicht")
        sleep(3); try shot("3-spielt")
        app.webViews.buttons["S3 1:1 HID/MIDI"].firstMatch.tap()
        XCTAssertTrue(app.webViews.buttons["BLUETOOTH"].firstMatch.waitForExistence(timeout: 20), "MIDI-Fenster fehlt")
        sleep(1); try shot("4-midi")
        sleep(5); XCTAssertEqual(app.state, .runningForeground)
        print("DEMO ok")
    }
}
