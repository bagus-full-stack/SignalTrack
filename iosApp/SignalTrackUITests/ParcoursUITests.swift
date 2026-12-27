import XCTest

/// Même parcours que ParcoursTest (Android) : accueil, mode démo, ajout d'un appareil simulé.
final class ParcoursUITests: XCTestCase {
    func testAccueilPuisModeDemo() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        // Compose n'expose pas toujours un texte avec le même type d'élément : on cherche par libellé.
        func element(_ label: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
        }
        let demo = element("Try without a device (demo mode)")
        XCTAssertTrue(demo.waitForExistence(timeout: 30))
        demo.tap()
        XCTAssertTrue(element("Demo mode: simulated signals.").waitForExistence(timeout: 10))
        element("Add a device").tap()
        XCTAssertTrue(element("Track").waitForExistence(timeout: 10))
    }
}
