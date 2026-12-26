import XCTest

final class StarReaderUITests: XCTestCase {
    @MainActor
    func testImportJumpAndResume() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-smoke-library", "-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()

        func label(_ text: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        }
        func tap(_ name: String) {
            let element = label(name)
            XCTAssertTrue(element.waitForExistence(timeout: 25), "Missing \(name)")
            element.tap()
        }
        func showMenu() {
            if !label("目录").exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55)).tap()
            }
            XCTAssertTrue(label("目录").waitForExistence(timeout: 10))
        }
        func capture(_ name: String) {
            let snapshot = XCTAttachment(screenshot: app.screenshot())
            snapshot.name = name
            snapshot.lifetime = .keepAlways
            add(snapshot)
        }

        XCTAssertTrue(label("星阅试读").waitForExistence(timeout: 35))
        XCTAssertFalse(label("暂停音乐").exists)
        _ = label("已加入书架").waitForNonExistence(timeout: 8)
        capture("trial-shelf")
        tap("星阅试读")
        XCTAssertTrue(label("第1章").waitForExistence(timeout: 15))
        XCTAssertTrue(label("海面升起").waitForExistence(timeout: 15))
        showMenu()
        tap("目录")
        tap("正倒序")
        tap("第10章")
        XCTAssertTrue(label("正倒序").waitForNonExistence(timeout: 10))
        XCTAssertTrue(label("海面升起").waitForExistence(timeout: 15))
        showMenu()
        tap("目录")
        XCTAssertTrue(label("未读 8").waitForExistence(timeout: 15))
        XCTAssertTrue(label("读过 2").exists)
        tap("未读 8")
        XCTAssertTrue(label("第9章").waitForExistence(timeout: 10))
        capture("unread")
        // Tap the scrim outside the bottom sheet.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.08)).tap()
        showMenu()
        tap("返回")
        tap("星阅试读")
        XCTAssertTrue(label("第10章").waitForExistence(timeout: 15))
        capture("resume")
        showMenu()
        tap("返回")
        navigate(app, 4)
        XCTAssertTrue(label("搜索设置").waitForExistence(timeout: 15))
        tap("主题工坊")
        // The reset action stays visible while swiping through the workshop.
        tap("恢复默认")
        XCTAssertTrue(label("使用中").waitForExistence(timeout: 10))
        capture("default-theme")
    }

    @MainActor
    private func navigate(_ app: XCUIApplication, _ tab: Int) {
        let item = app.descendants(matching: .any)["star.tab.\(tab)"].firstMatch
        if item.waitForExistence(timeout: 3) && item.isHittable {
            item.tap()
        } else {
            // Also exercises layouts where users choose the icon-only tab bar.
            app.coordinate(withNormalizedOffset: CGVector(dx: (CGFloat(tab) + 0.5)/5.0, dy: 0.92)).tap()
        }
    }

    #if STARREADER_SCREEN_FIXTURE
    @MainActor
    func testPhoneScreens() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-preview-library", "-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()
        func ready(_ word: String) -> Bool {
            let results=app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", word))
            return results.firstMatch.waitForExistence(timeout: 24)
        }
        func save(_ name: String) {
            let sample = XCTAttachment(screenshot: app.screenshot())
            sample.name = "screen-" + name
            sample.lifetime = .keepAlways
            add(sample)
        }
        XCTAssertTrue(ready("睡前书单"))
        XCTAssertTrue(ready("继续阅读"))
        XCTAssertFalse(app.buttons["暂停音乐"].exists)
        save("shelf")
        navigate(app, 1)
        XCTAssertTrue(ready("海风邮局"))
        save("discover")
        navigate(app, 2)
        XCTAssertTrue(ready("星光周榜"))
        XCTAssertTrue(ready("九月"))
        save("circle")
        navigate(app, 3)
        XCTAssertTrue(ready("阅读日历"))
        save("stats")
        navigate(app, 4)
        XCTAssertTrue(ready("南风"))
        save("profile")
        app.descendants(matching:.any).matching(NSPredicate(format:"label CONTAINS %@", "主题工坊")).firstMatch.tap()
        XCTAssertTrue(ready("实时预览"))
        save("workshop")
    }
    #endif
}
