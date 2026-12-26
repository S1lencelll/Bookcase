import XCTest

final class StarReaderUITests: XCTestCase {
    @MainActor
    private func waitFor(_ element: XCUIElement, in app: XCUIApplication, timeout: TimeInterval,
                         name: String) -> Bool {
        if element.waitForExistence(timeout: timeout) { return true }
        #if STARREADER_SCREEN_FIXTURE
        // Only this simulator scheme with a disposable, offline library exports diagnostics.
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "diagnostic-current"
        shot.lifetime = .keepAlways
        add(shot)
        print("Missing element \(name) in test library. \(app.debugDescription.prefix(7200))")
        #endif
        return false
    }

    @MainActor
    func testImportJumpAndResume() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-smoke-library", "-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()

        func label(_ text: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        }
        func appears(_ name: String, _ timeout: TimeInterval) -> Bool {
            waitFor(label(name), in: app, timeout: timeout, name: name)
        }
        func tap(_ name: String) {
            let element = label(name)
            XCTAssertTrue(waitFor(element, in: app, timeout: 18, name: name), "Missing \(name)")
            element.tap()
        }
        func showMenu() {
            if !label("目录").exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55)).tap()
            }
            XCTAssertTrue(appears("目录", 10))
        }
        func capture(_ name: String) {
            let snapshot = XCTAttachment(screenshot: app.screenshot())
            snapshot.name = name
            snapshot.lifetime = .keepAlways
            add(snapshot)
        }

        XCTAssertTrue(appears("星阅试读", 35))
        XCTAssertFalse(label("暂停音乐").exists)
        _ = label("已加入书架").waitForNonExistence(timeout: 8)
        capture("trial-shelf")
        tap("星阅试读")
        XCTAssertTrue(appears("第1章", 15))
        XCTAssertTrue(appears("海面升起", 15))
        showMenu()
        tap("目录")
        tap("正倒序")
        let chapter = label("第10章")
        XCTAssertTrue(waitFor(chapter, in: app, timeout: 18, name: "第10章"))
        // A recycled cell can briefly exist while clipped by the list's top edge.
        // Require a full touch target before tapping, and verify the actual reader below.
        let deadline = Date().addingTimeInterval(8)
        while (!chapter.isHittable || chapter.frame.height < 44) && Date() < deadline {
            RunLoop.current.run(until: Date().addingTimeInterval(0.15))
        }
        guard chapter.isHittable, chapter.frame.height >= 44 else {
            capture("diagnostic-current")
            print("Chapter row unavailable: \(chapter.debugDescription)")
            XCTFail("Chapter 10 does not have a full, tappable row after reversing the list")
            return
        }
        chapter.tap()
        XCTAssertTrue(label("正倒序").waitForNonExistence(timeout: 10))
        XCTAssertTrue(appears("第10章", 15))
        XCTAssertTrue(appears("海面升起", 15))
        showMenu()
        tap("目录")
        XCTAssertTrue(appears("未读 8", 15))
        XCTAssertTrue(label("读过 2").exists)
        tap("未读 8")
        XCTAssertTrue(appears("第9章", 10))
        capture("unread")
        // Tap the scrim outside the bottom sheet.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.08)).tap()
        showMenu()
        tap("返回")
        tap("星阅试读")
        XCTAssertTrue(appears("第10章", 15))
        capture("resume")
        showMenu()
        tap("返回")
        navigate(app, 4)
        XCTAssertTrue(appears("搜索设置", 15))
        tap("主题工坊")
        // The reset action stays visible while swiping through the workshop.
        tap("恢复默认")
        XCTAssertTrue(appears("使用中", 10))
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
            return waitFor(results.firstMatch, in: app, timeout: 22, name: word)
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
        XCTAssertTrue(ready("主题工坊"))
        app.descendants(matching:.any).matching(NSPredicate(format:"label CONTAINS %@", "主题工坊")).firstMatch.tap()
        XCTAssertTrue(ready("实时预览"))
        save("workshop")
    }
    #endif
}
