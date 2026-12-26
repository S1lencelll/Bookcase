import Foundation
import UIKit
import SwiftUI
import StarReaderKit
import Security
import SafariServices
import WebKit
import AVFoundation

typealias Payload = [String: Any]

func toJSON(_ item: Payload) -> String {
    guard let data = try? JSONSerialization.data(withJSONObject: item) else { return "{}" }
    return String(decoding: data, as: UTF8.self)
}

extension Dictionary where Key == String, Value == Any {
    func text(_ key: String) -> String { self[key] as? String ?? "" }
    func number(_ key: String) -> Int { (self[key] as? NSNumber)?.intValue ?? 0 }
    func flag(_ key: String) -> Bool { self[key] as? Bool ?? false }
}
extension NativeReply {
    func done(_ data: Payload = [:]) { finish(json: toJSON(data)) }
    func fail(_ message: String) { done(["error": message]) }
}

enum PrivateKeys {
    static func readOrUpdate(_ name: String, value: String?) throws -> String {
        guard !name.isEmpty, name.count <= 500 else { throw KeyError() }
        let query: Payload = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: (Bundle.main.bundleIdentifier ?? "StarReader") + ".reader",
            kSecAttrAccount as String: name
        ]
        if let text = value {
            if text.isEmpty {
                let result = SecItemDelete(query as CFDictionary)
                guard result == errSecSuccess || result == errSecItemNotFound else { throw KeyError() }
                return ""
            }
            let attrs: Payload = [
                kSecValueData as String: Data(text.utf8),
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            ]
            var code = SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
            if code == errSecItemNotFound {
                code = SecItemAdd(query.merging(attrs) { _, b in b } as CFDictionary, nil)
            }
            guard code == errSecSuccess else { throw KeyError() }
            return ""
        }
        let lookup = query.merging([kSecReturnData as String:true]) { _, b in b }
        var saved: CFTypeRef?
        let status = SecItemCopyMatching(lookup as CFDictionary, &saved)
        if status == errSecItemNotFound { return "" }
        guard status == errSecSuccess, let bytes = saved as? Data else { throw KeyError() }
        return String(decoding: bytes, as: UTF8.self)
    }
    struct KeyError: Error {}
}

final class NativeServices: NSObject, ObservableObject, StarPlatform {
    let directory: URL
    #if DEBUG && targetEnvironment(simulator)
    private var screenFixture: Payload?
    #endif
    weak var root: UIViewController?
    let downloads = Network()
    let speech = SpeechPlayer()
    lazy var audio = StudioPlayer { [weak self] event, payload in self?.emit(event, payload) }
    var movie: MoviePlayer?
    weak var stylePicker: UIDocumentPickerViewController?
    var styleReply: NativeReply?
    var styleKind = ""
    var artworkReply: NativeReply?
    var artworkSize = 640
    weak var scanPicker: UIDocumentPickerViewController?
    var scanRoot: URL?
    var scanSelection = [String:URL]()
    var started = false
    let fileQueue = DispatchQueue(label: "starreader.import", qos: .userInitiated)
    lazy var host: StarReaderHost = {
        let bundle = Bundle.main
        return StarReaderHost(platform: self, root: directory.path,
            resources: bundle.resourceURL?.path ?? bundle.bundlePath,
            version: bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "",
            repository: bundle.object(forInfoDictionaryKey: "StarReaderRepository") as? String ?? "",
            wallpaper: { path in ShelfVideo(file: URL(fileURLWithPath: path)) })
    }()

    override init() {
        var storage = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("StarReader", isDirectory: true)
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-smoke-library") {
            storage = FileManager.default.temporaryDirectory.appendingPathComponent("test-" + UUID().uuidString)
        }
        #endif
        #if DEBUG && targetEnvironment(simulator)
        if ProcessInfo.processInfo.arguments.contains("-preview-library") {
            storage = FileManager.default.temporaryDirectory.appendingPathComponent("preview-" + UUID().uuidString)
            do {
                guard let url=Bundle.main.url(forResource:"demo-screens",withExtension:"json"),
                      let preview=try JSONSerialization.jsonObject(with:Data(contentsOf:url)) as? Payload else {
                    preconditionFailure("The shared preview fixture was not bundled")
                }
                try FileManager.default.createDirectory(at:storage,withIntermediateDirectories:true)
                try preview.text("library").write(to:storage.appendingPathComponent("library.json"),atomically:true,encoding:.utf8)
                screenFixture=preview
            } catch { preconditionFailure("Invalid preview fixture") }
        }
        #endif
        directory = storage
        super.init()
        speech.emit = { [weak self] payload in self?.emit("speech",payload) }
    }

    func start() {
        guard !started else { return }
        started = true
        UIDevice.current.isBatteryMonitoringEnabled = true
        scene(active:true)
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-smoke-library") {
            let url = directory.appendingPathComponent("星阅试读.txt")
            do {
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                let sample = (1...10).map { "第\($0)章 风的方向\n清晨，海面升起一束柔和的光。\n" }.joined()
                try sample.write(to:url, atomically:true, encoding:.utf8)
                accept(url)
            } catch { emit("error",["message":"测试资料写入失败"]) }
        }
        #endif
    }

    func scene(active: Bool) {
        if !active { audio.pauseGame() }
        emit("scene", ["active":active, "reduced":UIAccessibility.isReduceMotionEnabled])
    }

    func emit(_ event: String, _ data: Payload) {
        host.handle(event:event, data:toJSON(data))
    }

    var presenter: UIViewController? {
        var candidate = root
        while let next = candidate?.presentedViewController { candidate = next }
        return candidate
    }

    func cancel(requestId: String) {
        DispatchQueue.main.async { [weak self] in self?.downloads.cancel(requestId) }
    }

    func execute(action: String, data: String, reply: NativeReply) {
        guard let item = (try? JSONSerialization.jsonObject(with: Data(data.utf8))) as? Payload else {
            reply.fail("无法处理请求")
            return
        }
        #if DEBUG && targetEnvironment(simulator)
        if let fixture=screenFixture {
            let url=item.text("url")
            let audience=fixture["members"] as? [Payload] ?? []
            let me=audience.first ?? [:]
            switch action {
            case "secret": reply.done(["value":"demo"])
            case "request":
                var sample:Payload = ["items":[]]
                if url.contains("/c/xuanhuan_1.html") {
                    reply.done(["text":fixture.text("discovery")])
                    return
                } else if url.contains("/auth-refresh") { sample=["token":"example","record":me] }
                else if url.contains("/circle_members/records?") { sample=["items":audience] }
                else if url.contains("/circle_members/records/") { sample=me }
                else if url.contains("/circle_posts/records?") { sample=["items":fixture["posts"] as? [Payload] ?? []] }
                reply.done(["text":toJSON(sample)])
            case "image":
                if url.contains("/jacket/"),let covers=fixture["covers"] as? [String],
                   let i=Int(url.split(separator:"/").last ?? ""),covers.indices.contains(i) {
                    reply.done(["data":covers[i]])
                } else { reply.done(["data":UIImage(named:"starlight_dragon")?.pngData()?.base64EncodedString() ?? ""]) }
            default: reply.done()
            }
            return
        }
        #endif
        switch action {
        case "request", "download", "image":
            downloads.start(action, item, reply, owner:self)
        case "secret":
            do {
                let value = try PrivateKeys.readOrUpdate(item.text("name"), value: item["value"] as? String)
                reply.done(["value":value])
            } catch { reply.fail("暂时无法访问钥匙串，请解锁设备再试") }
        case "import": pick(item,reply)
        case "styleFile": pickStyle(item,reply)
        case "scanResult": importScanned(item,reply)
        case "photo": selectArtwork(item,reply)
        case "share": share(item,reply)
        case "savePhoto": savePhoto(item,reply)
        case "sourceLogin":
            guard let address = Network.publicURL(item.text("url")), let screen = presenter,
                  screen.viewIfLoaded?.window != nil, !screen.isBeingDismissed else {
                reply.fail("暂时无法打开来源，请稍后重试")
                return
            }
            let content = SourceBrowser(address:address, playback:item.flag("playback"), reply:reply)
            let nav = UINavigationController(rootViewController:content)
            nav.modalPresentationStyle = .fullScreen
            screen.present(nav, animated:true)
        case "open":
            guard let address = Network.publicURL(item.text("url")), let screen = presenter else {
                reply.fail("链接不可用")
                return
            }
            screen.present(SFSafariViewController(url:address), animated:true)
            reply.done()
        case "copy":
            UIPasteboard.general.string = item.text("text")
            reply.done()
        case "studio":
            if item.text("op") == "play" { speech.stop() }
            audio.command(item, local:localMedia(item), reply:reply)
        case "media": play(item,reply)
        case "pdf": showPDF(item,reply)
        case "speak":
            audio.suspendAll()
            speech.play(item)
            reply.done()
        case "pauseSpeech":
            speech.pause(item.flag("paused"))
            reply.done()
        case "stopSpeech":
            speech.stop()
            reply.done()
        case "voices":
            let list = AVSpeechSynthesisVoice.speechVoices()
                .filter { $0.language.hasPrefix("zh") || $0.language.hasPrefix("yue") }
                .sorted { $0.quality.rawValue > $1.quality.rawValue }
                .map { ["name":$0.name, "language":$0.language, "id":$0.identifier] }
            reply.done(["items":list])
        case "status":
            reply.done(["battery":Int(UIDevice.current.batteryLevel * 100), "reduced":UIAccessibility.isReduceMotionEnabled])
        case "theme":
            root?.view.window?.overrideUserInterfaceStyle = [.unspecified,.light,.dark][min(2,max(0,item.number("mode")))]
            reply.done()
        default: reply.fail("当前设备不支持此操作")
        }
    }
}


/// The site handles sign-in, captchas and playback. Credentials never enter the Kotlin bridge.
private final class SourceBrowser: UIViewController, WKNavigationDelegate, WKUIDelegate {
    private let initial: URL
    private let playback: Bool
    private var reply: NativeReply?
    private let web: WKWebView
    private let progress = UIProgressView(progressViewStyle:.bar)
    private var observation: NSKeyValueObservation?
    private let previous = UIBarButtonItem()
    private let note = UILabel()

    init(address: URL, playback: Bool, reply: NativeReply) {
        initial = address
        self.playback = playback
        self.reply = reply
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.websiteDataStore = .default()
        web = WKWebView(frame:.zero,configuration:config)
        super.init(nibName:nil,bundle:nil)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is unavailable") }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        previous.image = UIImage(systemName:"chevron.backward")
        previous.accessibilityLabel = "上一页"
        previous.target = self
        previous.action = #selector(goBack)
        navigationItem.leftBarButtonItems = [
            UIBarButtonItem(barButtonSystemItem:.close,target:self,action:#selector(closePage)), previous
        ]
        navigationItem.rightBarButtonItems = [
            UIBarButtonItem(title:playback ? "返回" : "完成",style:.done,target:self,action:#selector(finish)),
            UIBarButtonItem(barButtonSystemItem:.refresh,target:self,action:#selector(refresh))
        ]
        web.navigationDelegate = self
        web.uiDelegate = self
        web.allowsBackForwardNavigationGestures = true
        note.font = .preferredFont(forTextStyle:.caption1)
        note.textAlignment = .center
        note.numberOfLines = 3
        note.textColor = .secondaryLabel
        note.text = playback ? "" : "请在原站登录或验证，点「完成」后刷新结果"
        for v in [web,progress,note] as [UIView] {
            v.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(v)
        }
        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            progress.leadingAnchor.constraint(equalTo:view.leadingAnchor),
            progress.trailingAnchor.constraint(equalTo:view.trailingAnchor),
            progress.topAnchor.constraint(equalTo:safe.topAnchor),
            note.leadingAnchor.constraint(equalTo:safe.leadingAnchor,constant:12),
            note.trailingAnchor.constraint(equalTo:safe.trailingAnchor,constant:-12),
            note.bottomAnchor.constraint(equalTo:safe.bottomAnchor,constant:-4),
            web.topAnchor.constraint(equalTo:progress.bottomAnchor),
            web.leadingAnchor.constraint(equalTo:safe.leadingAnchor),
            web.trailingAnchor.constraint(equalTo:safe.trailingAnchor),
            web.bottomAnchor.constraint(equalTo:note.topAnchor,constant:-4)
        ])
        observation = web.observe(\.estimatedProgress,options:[.new]) { [weak self] browser,_ in
            self?.progress.progress = Float(browser.estimatedProgress)
            self?.progress.isHidden = browser.estimatedProgress >= 1
        }
        title = initial.host
        previous.isEnabled = false
        web.load(URLRequest(url:initial))
    }
    @objc private func goBack() { if web.canGoBack { web.goBack() } }
    @objc private func refresh() {
        if web.url == nil { web.load(URLRequest(url:initial)) } else { web.reload() }
    }
    @objc private func finish() { leave(approved:true) }
    @objc private func closePage() { leave(approved:false) }
    private func leave(approved: Bool) {
        guard let reply = reply else { return }
        self.reply = nil
        if approved && !playback { Network.allowSession(for:initial) }
        web.stopLoading()
        observation = nil
        dismiss(animated:true) { reply.done(["confirmed":approved]) }
    }
    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        title = webView.url?.host
        previous.isEnabled = webView.canGoBack
    }
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        previous.isEnabled = webView.canGoBack
        note.text = playback ? "" : "点「完成」后，星阅会使用 \(initial.host ?? "原站") 的登录状态刷新结果"
    }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        if (error as NSError).code != NSURLErrorCancelled { note.text = "网页打开失败，可点右上角刷新重试" }
    }
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if action.targetFrame?.isMainFrame != false {
            guard let target = action.request.url, Network.publicURL(target.absoluteString) != nil else {
                decisionHandler(.cancel)
                return
            }
            if action.targetFrame == nil {
                decisionHandler(.cancel)
                webView.load(action.request)
                return
            }
        }
        decisionHandler(.allow)
    }
    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        let alert = UIAlertController(title:frame.securityOrigin.host,message:String(message.prefix(500)),preferredStyle:.alert)
        alert.addAction(UIAlertAction(title:"好",style:.default) { _ in completionHandler() })
        present(alert,animated:true)
    }
}
