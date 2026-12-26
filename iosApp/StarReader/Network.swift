import Foundation
import WebKit
import ImageIO
import UniformTypeIdentifiers
import StarReaderKit

/// File-backed, cancellable requests. Never send account credentials across redirects.
final class Network: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    static func publicURL(_ raw: String) -> URL? {
        guard let url = URL(string:raw), url.scheme?.lowercased() == "https",
              url.host?.isEmpty == false, url.user == nil, url.password == nil else { return nil }
        return url
    }

    private final class Transfer {
        let kind: String
        let owner: NativeServices
        let input: Payload
        let reply: NativeReply
        let task: URLSessionDownloadTask
        var limit: Int64 {
            switch kind {
            case "image": return 18 << 20
            case "download": return 512 << 20
            default: return 9 << 20 // JSON envelope plus up to 6 MiB of base64 theme data
            }
        }
        init(_ kind: String, _ owner: NativeServices, _ item: Payload, _ reply: NativeReply, _ task: URLSessionDownloadTask) {
            self.kind = kind
            self.owner = owner
            self.input = item
            self.reply = reply
            self.task = task
        }
    }
    private var pending = Set<String>()

    private static func sessionName(_ url: URL) -> String {
        return "origin:" + (url.host?.lowercased() ?? "") + ":" + String(url.port ?? 443)
    }
    static func allowSession(for url: URL) {
        // Only the approved origin is saved here. WKWebView manages the session itself.
        UserDefaults.standard.set(true,forKey:sessionName(url))
    }

    private static func matches(_ cookie: HTTPCookie, url: URL) -> Bool {
        guard let host = url.host?.lowercased(), cookie.expiresDate.map({ $0 > Date() }) ?? true else { return false }
        let domain = cookie.domain.lowercased()
        if domain.hasPrefix(".") {
            guard host == String(domain.dropFirst()) || host.hasSuffix(domain) else { return false }
        } else if host != domain { return false }
        let path = url.path.isEmpty ? "/" : url.path
        let prefix = cookie.path
        return path == prefix || path.hasPrefix(prefix.hasSuffix("/") ? prefix : prefix + "/")
    }

    private var requests: [Int:Transfer] = [:]
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpMaximumConnectionsPerHost = 4
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 600
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.urlCache = nil
        return URLSession(configuration:config,delegate:self,delegateQueue:.main)
    }()

    func start(_ kind: String, _ item: Payload, _ reply: NativeReply, owner: NativeServices) {
        guard let url = Self.publicURL(item.text("url")) else { reply.fail("需要有效的 HTTPS 链接"); return }
        let method = item.text("method")
        guard ["","GET","POST","PATCH","DELETE"].contains(method) else { reply.fail("不支持的请求"); return }
        var req = URLRequest(url:url)
        req.httpMethod = method.isEmpty ? "GET" : method
        if !item.text("token").isEmpty {
            req.setValue(item.text("token"),forHTTPHeaderField:"Authorization")
        }
        if method == "POST" && url.path.hasSuffix("/api/collections/circle_members/records") {
            let code = item.text("credential")
            guard code.utf8.count <= 240 && !code.contains("\n") && !code.contains("\r") else {
                reply.fail("邀请信息不正确")
                return
            }
            if !code.isEmpty { req.setValue(code,forHTTPHeaderField:"X-Invite-Code") }
            do {
                let account = "registration@" + (url.host ?? "")
                var device = try PrivateKeys.readOrUpdate(account,value:nil)
                if device.isEmpty {
                    device = (UUID().uuidString + UUID().uuidString).lowercased().replacingOccurrences(of:"-",with:"")
                    _ = try PrivateKeys.readOrUpdate(account,value:device)
                }
                req.setValue(device,forHTTPHeaderField:"X-Device-Id")
            } catch { reply.fail("未能读取本机注册标识"); return }
        }
        if !item.text("body").isEmpty && method != "GET" {
            req.httpBody = Data(item.text("body").utf8)
            req.setValue(item.flag("form") ? "application/x-www-form-urlencoded" : "application/json",forHTTPHeaderField:"Content-Type")
        }
        if url.host?.lowercased() == "www.cycani.org" && url.path.hasPrefix("/api/") {
            req.setValue("application/json",forHTTPHeaderField:"Accept")
            req.setValue("cyc_web",forHTTPHeaderField:"X-App-Name")
            req.setValue("cycweb",forHTTPHeaderField:"X-App-Version")
            req.setValue(TimeZone.current.identifier,forHTTPHeaderField:"X-Time-Zone")
        }
        let id = item.text("_id")
        if kind == "request", !id.isEmpty, item.text("token").isEmpty, item.text("credential").isEmpty,
           req.httpMethod == "GET" || (req.httpMethod == "POST" && item.flag("form")),
           let site = Self.publicURL(item.text("site")), Self.sessionName(site) == Self.sessionName(url),
           UserDefaults.standard.bool(forKey:Self.sessionName(site)) {
            pending.insert(id)
            let original = req
            WKWebsiteDataStore.default().httpCookieStore.getAllCookies { [weak self] items in
                guard let self = self, self.pending.remove(id) != nil else { return }
                let matches = items.filter { Self.matches($0,url:url) }.sorted { $0.path.count > $1.path.count }
                var request = original
                if !matches.isEmpty {
                    for (name,value) in HTTPCookie.requestHeaderFields(with:matches) {
                        request.setValue(value,forHTTPHeaderField:name)
                    }
                }
                self.enqueue(request,kind,item,reply,owner)
            }
            return
        }
        enqueue(req,kind,item,reply,owner)
    }

    private func enqueue(_ req: URLRequest, _ kind: String, _ item: Payload, _ reply: NativeReply, _ owner: NativeServices) {
        let task = session.downloadTask(with:req)
        requests[task.taskIdentifier] = Transfer(kind,owner,item,reply,task)
        task.resume()
    }

    func cancel(_ id: String) {
        pending.remove(id)
        guard let entry = requests.values.first(where: { $0.input.text("_id") == id }) else { return }
        requests.removeValue(forKey:entry.task.taskIdentifier)
        entry.task.cancel()
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        guard let destination = request.url, Self.publicURL(destination.absoluteString) != nil,
              let original = task.originalRequest, let from = original.url else { completionHandler(nil); return }
        let confidential = original.value(forHTTPHeaderField:"Authorization") != nil ||
            original.value(forHTTPHeaderField:"Cookie") != nil || original.httpMethod != "GET"
        if confidential && (Self.sessionName(destination) != Self.sessionName(from) ||
            (original.value(forHTTPHeaderField:"Cookie") != nil && from.path != destination.path)) {
            completionHandler(nil)
        } else { completionHandler(request) }
    }

    func urlSession(_ session: URLSession, downloadTask task: URLSessionDownloadTask, didWriteData count: Int64,
                    totalBytesWritten total: Int64, totalBytesExpectedToWrite expected: Int64) {
        guard let entry = requests[task.taskIdentifier] else { return }
        if total > entry.limit || expected > entry.limit {
            requests.removeValue(forKey:task.taskIdentifier)
            task.cancel()
            entry.reply.fail("内容超过单次下载上限")
            return
        }
        if entry.kind == "download" {
            entry.owner.emit("download",["received":total,"total":expected,"name":entry.input.text("name")])
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let error, let entry = requests.removeValue(forKey:task.taskIdentifier) else { return }
        entry.reply.fail(error.localizedDescription)
    }

    func urlSession(_ session: URLSession, downloadTask task: URLSessionDownloadTask, didFinishDownloadingTo temp: URL) {
        guard let entry = requests.removeValue(forKey:task.taskIdentifier) else { return }
        guard let response = task.response as? HTTPURLResponse else { entry.reply.fail("没有收到有效响应"); return }
        let code = response.statusCode
        guard (200...299).contains(code) else {
            let message: String
            switch code {
            case 401: message = "登录状态已失效，请重新登录"
            case 403: message = "没有访问权限，请检查登录状态"
            case 429: message = "请求太频繁，请稍后重试"
            default: message = "请求失败（HTTP \(code)）"
            }
            entry.reply.done(["error":message, "code":code])
            return
        }
        if code == 204 { entry.reply.done(["text":"","code":code]); return }
        let local = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        do {
            let size = try temp.resourceValues(forKeys:[.fileSizeKey]).fileSize ?? 0
            guard size <= entry.limit else { entry.reply.fail("内容超过单次下载上限"); return }
            try FileManager.default.moveItem(at:temp,to:local)
        } catch { entry.reply.fail("无法保存下载内容"); return }
        entry.owner.fileQueue.async {
            defer { try? FileManager.default.removeItem(at:local) }
            let result: Payload
            do {
                switch entry.kind {
                case "download":
                    if response.mimeType == "text/html" { throw NativeServices.ImportError.invalid }
                    result = try entry.owner.stage(local,filename:entry.input.text("name"))
                case "image":
                    result = ["data":try Self.thumbnail(local,side:entry.input.number("side")).base64EncodedString()]
                default:
                    let data = try Data(contentsOf:local,options:.mappedIfSafe)
                    let gb = (response.textEncodingName ?? entry.input.text("charset")).lowercased().hasPrefix("gb")
                    guard let text = NativeServices.decode(data,preferGB:gb) else { throw NativeServices.ImportError.invalid }
                    result = ["text":text,"code":code,"final":response.url?.absoluteString ?? ""]
                }
            } catch { DispatchQueue.main.async { entry.reply.fail("下载内容无效或格式不受支持") }; return }
            DispatchQueue.main.async { entry.reply.done(result) }
        }
    }

    static func thumbnail(_ url: URL, side: Int) throws -> Data {
        guard let data = CGImageSourceCreateWithURL(url as CFURL,nil) else { throw NativeServices.ImportError.invalid }
        let opts: Payload = [
            kCGImageSourceCreateThumbnailFromImageAlways as String:true,
            kCGImageSourceCreateThumbnailWithTransform as String:true,
            kCGImageSourceThumbnailMaxPixelSize as String:min(3000,max(160,side))
        ]
        let output = NSMutableData()
        guard let cg = CGImageSourceCreateThumbnailAtIndex(data,0,opts as CFDictionary),
              let dest = CGImageDestinationCreateWithData(output as CFMutableData,UTType.jpeg.identifier as CFString,1,nil)
        else { throw NativeServices.ImportError.invalid }
        CGImageDestinationAddImage(dest,cg,[kCGImageDestinationLossyCompressionQuality:0.88] as CFDictionary)
        guard CGImageDestinationFinalize(dest) else { throw NativeServices.ImportError.invalid }
        return output as Data
    }
}
