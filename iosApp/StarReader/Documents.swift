import UIKit
import PhotosUI
import Photos
import UniformTypeIdentifiers
import StarReaderKit
import PDFKit
import Foundation
import CoreFoundation

extension NativeServices: UIDocumentPickerDelegate {
    func pickStyle(_ item:Payload,_ reply:NativeReply) {
        guard let screen=presenter,styleReply == nil else { reply.fail("暂时无法选取文件");return }
        let formats: [UTType]
        let kind=item.text("kind")
        switch kind {
        case "video": formats=[.movie]
        case "font": formats=[.font]
        case "theme": formats=[.json,.zip]
        default: reply.fail("文件类型不受支持");return
        }
        let picker=UIDocumentPickerViewController(forOpeningContentTypes:formats,asCopy:false)
        picker.delegate=self
        stylePicker=picker
        styleKind=kind
        styleReply=reply
        screen.present(picker,animated:true)
    }
    func documentPickerWasCancelled(_ controller:UIDocumentPickerViewController) {
        if controller === stylePicker { finishStyle(nil) }
    }
    func finishStyle(_ url:URL?) {
        guard let reply=styleReply else { return }
        let kind=styleKind
        stylePicker=nil
        styleReply=nil
        guard let source=url else { reply.done();return }
        let dir=directory.appendingPathComponent(kind == "theme" ? "theme-inbox" : "shelf-artwork")
        fileQueue.async {
            let scoped=source.startAccessingSecurityScopedResource()
            defer { if scoped { source.stopAccessingSecurityScopedResource() } }
            do {
                let ext=source.pathExtension.lowercased()
                let accepted = kind == "video" ? ["mov","m4v","mp4"] : kind == "font" ? ["otf","ttf"] : ["json","zip"]
                let limit = kind == "video" ? 64<<20 : kind == "font" ? 12<<20 : ext == "zip" ? 6<<20 : 16384
                let info=try source.resourceValues(forKeys:[.isRegularFileKey,.fileSizeKey])
                guard accepted.contains(ext), info.isRegularFile == true, let size=info.fileSize, size>0,size<=limit else {throw ImportError.invalid}
                if kind == "font" {
                    guard let data=CGDataProvider(url:source as CFURL),CGFont(data) != nil else { throw ImportError.invalid }
                }
                try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
                let name=UUID().uuidString+"."+ext
                let destination=dir.appendingPathComponent(name)
                try FileManager.default.copyItem(at:source,to:destination)
                DispatchQueue.main.async { reply.done(["name":name]) }
            } catch { DispatchQueue.main.async { reply.fail("文件格式不正确，或文件太大") } }
        }
    }

    func pick(_ item: Payload, _ reply: NativeReply) {
        guard let screen = presenter else { reply.fail("暂时无法打开文件"); return }
        let mode = item.text("type")
        if mode == "folder" || mode == "scan" {
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.folder], asCopy: false)
            scanPicker = picker
            picker.delegate = self
            screen.present(picker, animated:true)
            reply.done()
            return
        }
        let extensions = mode == "backup" || mode == "source" ? ["json"] :
            mode == "music" ? ["mp3","m4a","aac","wav","flac"] :
            ["txt","md","epub","cbz","zip","pdf","mp4","mov","m4v","mp3","m4a","aac","wav","flac"]
        let types = extensions.compactMap { UTType(filenameExtension:$0) }
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: types, asCopy: false)
        picker.allowsMultipleSelection = mode != "backup"
        picker.delegate = self
        screen.present(picker, animated:true)
        reply.done()
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        if controller === stylePicker {
            finishStyle(urls.first)
        } else if controller === scanPicker, let root = urls.first {
            scanPicker = nil
            scanDirectory(root)
        } else {
            urls.forEach { accept($0) }
        }
    }

    // The user grants access only to the directory selected in Files. Keep its
    // security scope until the checked items have been staged on the serial queue.
    func scanDirectory(_ folder: URL) {
        guard folder.isFileURL, folder.startAccessingSecurityScopedResource() else {
            emit("error", ["message":"无法读取所选目录，请重新选择"])
            return
        }
        fileQueue.async { [weak self] in
            let keys: Set<URLResourceKey> = [.isRegularFileKey,.isSymbolicLinkKey,.fileSizeKey]
            let files = FileManager.default.enumerator(at:folder, includingPropertiesForKeys:Array(keys),
                options:[.skipsHiddenFiles,.skipsPackageDescendants])
            let allowed: Set<String> = ["txt","md","epub","cbz","zip","pdf"]
            var found = [String:URL]()
            var rows = [Payload]()
            var capped = false
            while let url = files?.nextObject() as? URL {
                guard let attr = try? url.resourceValues(forKeys:keys), attr.isSymbolicLink != true else {
                    files?.skipDescendants()
                    continue
                }
                guard attr.isRegularFile == true, allowed.contains(url.pathExtension.lowercased()) else { continue }
                if rows.count == 1000 { capped = true; break }
                let id = UUID().uuidString
                found[id] = url
                let parent = url.deletingLastPathComponent().lastPathComponent
                rows.append(["id":id,"name":url.lastPathComponent,"parent":parent,"size":attr.fileSize ?? -1])
            }
            let selected = found
            let output: Payload = ["items":rows,"limited":capped]
            DispatchQueue.main.async { [weak self] in
                guard let self else { folder.stopAccessingSecurityScopedResource(); return }
                self.scanRoot?.stopAccessingSecurityScopedResource()
                self.scanSelection = selected
                self.scanRoot = selected.isEmpty ? nil : folder
                if selected.isEmpty { folder.stopAccessingSecurityScopedResource() }
                self.emit("scan", output)
            }
        }
    }

    func importScanned(_ item: Payload, _ reply: NativeReply) {
        let selected = Set(item["ids"] as? [String] ?? [])
        let root = scanRoot
        for (id,url) in scanSelection where selected.contains(id) { accept(url) }
        scanRoot = nil
        scanSelection.removeAll()
        fileQueue.async { root?.stopAccessingSecurityScopedResource() }
        reply.done()
    }

    func accept(_ url: URL) {
        guard url.isFileURL else { return }
        let access = url.startAccessingSecurityScopedResource()
        let original = url.lastPathComponent
        fileQueue.async { [weak self] in
            defer { if access { url.stopAccessingSecurityScopedResource() } }
            guard let self else { return }
            var failure: NSError?
            var event: Payload?
            NSFileCoordinator().coordinate(readingItemAt:url, options:.withoutChanges, error:&failure) { input in
                event = try? self.stage(input, filename:original)
            }
            let output = event
            DispatchQueue.main.async {
                if let output { self.emit("file", output) }
                else { self.emit("error", ["message":"文件无法导入，请检查下载状态、文件格式和可用空间"]) }
            }
        }
    }

    enum ImportError: Error { case invalid }
    static func decode(_ data: Data, preferGB: Bool = false) -> String? {
        if data.starts(with:[0xff,0xfe]) || data.starts(with:[0xfe,0xff]) {
            return String(data:data, encoding:.utf16)
        }
        let gb = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(
            CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)))
        if preferGB, let decoded = String(data:data,encoding:gb) { return decoded }
        return String(data:data,encoding:.utf8) ?? String(data:data,encoding:gb)
    }

    func stage(_ url: URL, filename: String) throws -> Payload {
        let fm = FileManager.default
        let ext = (filename as NSString).pathExtension.lowercased()
        let info = try url.resourceValues(forKeys:[.fileSizeKey,.isRegularFileKey,.isSymbolicLinkKey])
        guard info.isRegularFile == true, info.isSymbolicLink != true, (info.fileSize ?? 0) > 0,
              ["txt","md","epub","cbz","zip","pdf","mp4","mov","m4v","mp3","m4a","aac","wav","flac","json"].contains(ext)
        else { throw ImportError.invalid }
        let dir = directory.appendingPathComponent("inbox",isDirectory:true)
        try fm.createDirectory(at:dir, withIntermediateDirectories:true)
        let dest = dir.appendingPathComponent(UUID().uuidString).appendingPathExtension(ext)
        var pages = 0
        if ["txt","md","json"].contains(ext) {
            guard (info.fileSize ?? Int.max) <= (ext == "json" ? 32 : 128) * 1024 * 1024,
                  let body = Self.decode(try Data(contentsOf:url, options:.mappedIfSafe)),
                  !body.contains("\u{0}") else { throw ImportError.invalid }
            try body.replacingOccurrences(of:"\r\n",with:"\n").replacingOccurrences(of:"\r",with:"\n")
                .write(to:dest, atomically:true, encoding:.utf8)
        } else {
            if ext == "pdf" {
                guard let pdf = PDFDocument(url:url), !pdf.isLocked, pdf.pageCount > 0 else { throw ImportError.invalid }
                pages = pdf.pageCount
            }
            try fm.copyItem(at:url,to:dest)
        }
        return ["name":dest.lastPathComponent,"original":filename,"pages":pages]
    }

    func savePhoto(_ item: Payload, _ reply: NativeReply) {
        let name = item.text("file")
        guard name.hasPrefix("StarReader_Card_"), name.hasSuffix(".png"), !name.contains("/") else {
            reply.fail("图片文件无效")
            return
        }
        let file = directory.appendingPathComponent("exports").appendingPathComponent(name)
        guard FileManager.default.fileExists(atPath: file.path) else { reply.fail("图片不存在"); return }
        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else {
                DispatchQueue.main.async { reply.fail("请允许星阅将图片添加到相册") }
                return
            }
            PHPhotoLibrary.shared().performChanges({
                PHAssetChangeRequest.creationRequestForAssetFromImage(atFileURL: file)
            }) { saved, _ in
                DispatchQueue.main.async {
                    if saved { reply.done() } else { reply.fail("未能保存图片，请检查相册权限和剩余空间") }
                }
            }
        }
    }

    func share(_ item: Payload, _ reply: NativeReply) {
        guard let screen = presenter else { reply.fail("暂时无法分享"); return }
        var items: [Any] = []
        if !item.text("text").isEmpty { items.append(item.text("text")) }
        let name = item.text("file")
        if !name.isEmpty, !name.contains("/"), !name.hasPrefix("."), ["json","md","txt","png","zip"].contains((name as NSString).pathExtension) {
            let file = directory.appendingPathComponent("exports").appendingPathComponent(name)
            if FileManager.default.fileExists(atPath:file.path) { items.append(file) }
        }
        guard !items.isEmpty else { reply.fail("没有可分享的内容"); return }
        let panel = UIActivityViewController(activityItems:items,applicationActivities:nil)
        panel.popoverPresentationController?.sourceView = screen.view
        panel.popoverPresentationController?.sourceRect = CGRect(x:screen.view.bounds.midX,y:screen.view.bounds.midY,width:1,height:1)
        screen.present(panel,animated:true)
        reply.done()
    }

    func localMedia(_ item: Payload) -> URL? {
        guard let id = Int64(item.text("id")), id > 0 else { return nil }
        let file = directory.appendingPathComponent("books/\(id)/original")
        return FileManager.default.fileExists(atPath:file.path) ? file : nil
    }

    func showPDF(_ item: Payload, _ reply: NativeReply) {
        guard let file = localMedia(item), let doc = PDFDocument(url:file), let screen = presenter else {
            reply.fail("这份 PDF 暂时无法打开")
            return
        }
        let reader = PDFReader()
        reader.source = doc
        reader.first = item.number("chapter")
        reader.update = { [weak self] n in
            self?.emit("position",["id":item.text("id"), "chapter":n, "pdf":true])
        }
        let controller = UINavigationController(rootViewController:reader)
        controller.modalPresentationStyle = .fullScreen
        screen.present(controller, animated:true)
        reply.done()
    }
}

private final class PDFReader: UIViewController {
    var source: PDFDocument?
    var first = 0
    var update: ((Int) -> Void)?
    private let pdf = PDFView()
    override func viewDidLoad() {
        super.viewDidLoad()
        navigationItem.leftBarButtonItem = UIBarButtonItem(barButtonSystemItem:.done,target:self,action:#selector(closeReader))
        pdf.frame = view.bounds
        pdf.autoresizingMask = [.flexibleWidth,.flexibleHeight]
        view.addSubview(pdf)
        pdf.displayMode = .singlePageContinuous
        pdf.autoScales = true
        pdf.document = source
        if let page = source?.page(at:first) { pdf.go(to:page) }
        NotificationCenter.default.addObserver(self,selector:#selector(moved),name:.PDFViewPageChanged,object:pdf)
        moved()
    }
    @objc private func moved() {
        guard let page = pdf.currentPage, let doc = source else { return }
        let n = doc.index(for:page)
        guard n != NSNotFound else { return }
        title = "\(n+1) / \(doc.pageCount)"
        update?(n)
    }
    @objc private func closeReader() { moved(); dismiss(animated:true) }
}

// The system picker returns only the selected photo. No library-wide permission required.
extension NativeServices: PHPickerViewControllerDelegate {
    func selectArtwork(_ item: Payload, _ reply: NativeReply) {
        guard let screen = presenter, artworkReply == nil else { reply.fail("相册暂时不可用"); return }
        var config = PHPickerConfiguration()
        config.filter = .images
        config.selectionLimit = 1
        let picker = PHPickerViewController(configuration:config)
        picker.delegate = self
        artworkReply = reply
        artworkSize = item.flag("wallpaper") ? 1920 : 640
        screen.present(picker,animated:true)
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated:true)
        guard let reply = artworkReply else { return }
        artworkReply = nil
        guard let provider = results.first?.itemProvider else { reply.done(); return }
        let folder = directory.appendingPathComponent("shelf-artwork",isDirectory:true)
        let side = artworkSize
        provider.loadFileRepresentation(forTypeIdentifier:UTType.image.identifier) { source, _ in
            do {
                guard let source else { throw ImportError.invalid }
                let bytes = try Network.thumbnail(source,side:side)
                let name = UUID().uuidString + ".jpg"
                try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
                try bytes.write(to:folder.appendingPathComponent(name),options:.atomic)
                DispatchQueue.main.async { reply.done(["name":name]) }
            } catch {
                DispatchQueue.main.async { reply.fail("所选图片无法读取") }
            }
        }
    }
}
