import Foundation
import UIKit
import AVKit
import AVFoundation
import StarReaderKit

extension NativeServices {
    func play(_ item: Payload, _ reply: NativeReply) {
        let routes = (item["urls"] as? [String] ?? []).compactMap(Network.publicURL)
        let list = localMedia(item).map { [$0] } ?? routes
        guard let screen = presenter, !list.isEmpty, movie == nil else {
            reply.fail("暂时无法打开此视频或音频")
            return
        }
        speech.stop()
        audio.suspendAll()
        let player = MoviePlayer(routes:list, options:item)
        player.position = { [weak self] progress in self?.emit("position", progress) }
        player.closed = { [weak self] error in
            self?.movie = nil
            if let error { self?.emit("error",["message":error]) }
        }
        movie = player
        screen.present(player, animated:true)
        reply.done()
    }
}

private func audioMode(spoken: Bool) {
    let session = AVAudioSession.sharedInstance()
    try? session.setCategory(.playback, mode:spoken ? .spokenAudio : .moviePlayback)
    try? session.setActive(true)
}

final class MoviePlayer: UIViewController {
    var position: ((Payload) -> Void)?
    var closed: ((String?) -> Void)?
    private let panel = AVPlayerViewController()
    private let player = AVPlayer()
    private let routes: [URL]
    private let options: Payload
    private var ordinal = 0
    private var watch: NSKeyValueObservation?
    private var interval: Any?
    private var timeout: DispatchWorkItem?
    private var started = false
    private var done = false
    private var resume: Double
    private let closeButton = UIButton(type:.system)
    private let loader = UIActivityIndicatorView(style:.large)
    private var endObserver: NSObjectProtocol?
    private var errorObserver: NSObjectProtocol?

    init(routes: [URL], options: Payload) {
        self.routes = routes
        self.options = options
        self.resume = Double(max(0,options.number("offset"))) / 1000
        super.init(nibName:nil,bundle:nil)
        modalPresentationStyle = .fullScreen
    }
    required init?(coder:NSCoder) { return nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        panel.player = player
        panel.allowsPictureInPicturePlayback = true
        addChild(panel)
        view.addSubview(panel.view)
        panel.didMove(toParent:self)
        panel.view.translatesAutoresizingMaskIntoConstraints = false
        closeButton.setImage(UIImage(systemName:"chevron.down.circle.fill"),for:.normal)
        closeButton.accessibilityLabel = "关闭播放"
        closeButton.tintColor = .white
        closeButton.setPreferredSymbolConfiguration(UIImage.SymbolConfiguration(pointSize:26),forImageIn:.normal)
        closeButton.addTarget(self,action:#selector(exitPlayer),for:.touchUpInside)
        [closeButton,loader].forEach { view.addSubview($0); $0.translatesAutoresizingMaskIntoConstraints = false }
        NSLayoutConstraint.activate([
            panel.view.topAnchor.constraint(equalTo:view.topAnchor),
            panel.view.leadingAnchor.constraint(equalTo:view.leadingAnchor),
            panel.view.bottomAnchor.constraint(equalTo:view.bottomAnchor),
            panel.view.trailingAnchor.constraint(equalTo:view.trailingAnchor),
            closeButton.leadingAnchor.constraint(equalTo:view.safeAreaLayoutGuide.leadingAnchor,constant:12),
            closeButton.topAnchor.constraint(equalTo:view.safeAreaLayoutGuide.topAnchor,constant:6),
            closeButton.widthAnchor.constraint(equalToConstant:48),
            closeButton.heightAnchor.constraint(equalToConstant:48),
            loader.centerXAnchor.constraint(equalTo:view.centerXAnchor),
            loader.centerYAnchor.constraint(equalTo:view.centerYAnchor)
        ])
        loader.color = UIColor(red:0.77,green:0.7,blue:1,alpha:1)
        interval = player.addPeriodicTimeObserver(forInterval:CMTime(seconds:3,preferredTimescale:600),
            queue:.main) { [weak self] _ in self?.report(ended:false) }
        NotificationCenter.default.addObserver(self,selector:#selector(saveTime),
            name:UIApplication.willResignActiveNotification,object:nil)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if !started {
            started = true
            audioMode(spoken:false)
            load()
        }
    }

    private func load() {
        guard !done else { return }
        guard routes.indices.contains(ordinal) else {
            finish(error:"当前播放线路无法连接，请稍后重试")
            return
        }
        loader.startAnimating()
        let item = AVPlayerItem(url:routes[ordinal])
        item.preferredForwardBufferDuration = 20
        watch = item.observe(\.status,options:[.new]) { [weak self] value,_ in
            DispatchQueue.main.async {
                guard let self, self.player.currentItem === value, !self.done else { return }
                if value.status == .failed { self.retry(); return }
                guard value.status == .readyToPlay else { return }
                self.timeout?.cancel()
                self.loader.stopAnimating()
                let duration = value.duration.seconds
                if self.resume > 0 && duration.isFinite && self.resume < duration - 1 {
                    self.player.seek(to:CMTime(seconds:self.resume,preferredTimescale:600))
                }
                let speed = (self.options["rate"] as? NSNumber)?.floatValue ?? 1
                self.player.defaultRate = min(2,max(0.5,speed))
                self.player.play()
            }
        }
        endObserver = NotificationCenter.default.addObserver(forName:.AVPlayerItemDidPlayToEndTime,
            object:item,queue:.main) { [weak self] _ in self?.finish(ended:true) }
        errorObserver = NotificationCenter.default.addObserver(forName:.AVPlayerItemFailedToPlayToEndTime,
            object:item,queue:.main) { [weak self] _ in self?.retry() }
        player.replaceCurrentItem(with:item)
        let waiting = DispatchWorkItem { [weak self, weak item] in
            guard let self, let item, !self.done, self.player.currentItem === item, item.status == .unknown else { return }
            self.retry()
        }
        timeout = waiting
        DispatchQueue.main.asyncAfter(deadline:.now() + (routes.count > 1 ? 8 : 22),execute:waiting)
    }

    private func clearObservers() {
        timeout?.cancel()
        watch = nil
        if let observer = endObserver { NotificationCenter.default.removeObserver(observer) }
        if let observer = errorObserver { NotificationCenter.default.removeObserver(observer) }
        endObserver = nil
        errorObserver = nil
    }

    private func retry() {
        guard !done else { return }
        clearObservers()
        let current = player.currentTime().seconds
        if current.isFinite && current > 0 { resume = current }
        ordinal += 1
        load()
    }

    private func report(ended: Bool) {
        guard !options.text("id").isEmpty, let item = player.currentItem, item.status == .readyToPlay else { return }
        let t = player.currentTime().seconds
        let length = item.duration.seconds
        guard t.isFinite && length.isFinite && length > 0 else { return }
        position?(["id":options.text("id"),"chapter":options.number("chapter"),
            "offset":Int(max(0,t) * 1000), "duration":Int(length * 1000), "ended":ended])
    }

    @objc private func saveTime() { if !done { report(ended:false) } }
    @objc private func exitPlayer() { finish() }
    private func finish(ended: Bool = false, error: String? = nil) {
        guard !done else { return }
        done = true
        clearObservers()
        if let token = interval { player.removeTimeObserver(token); interval = nil }
        player.pause()
        if !ended { report(ended:false) }
        dismiss(animated:true) { [self] in
            closed?(error)
            if ended { report(ended:true) }
            player.replaceCurrentItem(with:nil)
            try? AVAudioSession.sharedInstance().setActive(false,options:.notifyOthersOnDeactivation)
        }
    }
}

final class SpeechPlayer: NSObject, AVSpeechSynthesizerDelegate {
    var emit: ((Payload) -> Void)?
    private let engine = AVSpeechSynthesizer()
    private var rows: [Payload] = []
    private var current: AVSpeechUtterance?
    private var index = 0
    private var session = ""
    private var held = false

    func play(_ item: Payload) {
        stop()
        engine.delegate = self
        session = item.text("session")
        rows = item["segments"] as? [Payload] ?? []
        index = 0
        audioMode(spoken:true)
        next()
    }
    private func next() {
        guard !held else { return }
        guard rows.indices.contains(index) else {
            let id = session
            stop()
            emit?(["session":id,"ended":true])
            return
        }
        let row = rows[index]
        let line = AVSpeechUtterance(string:row.text("text"))
        line.voice = AVSpeechSynthesisVoice(identifier:row.text("voice")) ?? AVSpeechSynthesisVoice(language:"zh-CN")
        let rate = (row["rate"] as? NSNumber)?.floatValue ?? 1
        line.rate = min(0.68,max(0.25,AVSpeechUtteranceDefaultSpeechRate * rate))
        line.pitchMultiplier = min(1.5,max(0.7,(row["pitch"] as? NSNumber)?.floatValue ?? 1))
        line.postUtteranceDelay = Double(max(0,row.number("pause"))) / 1000
        current = line
        engine.speak(line)
    }
    func pause(_ paused: Bool) {
        held = paused
        if paused { engine.pauseSpeaking(at:.word) }
        else if current == nil { next() } else { engine.continueSpeaking() }
    }
    func stop() {
        let playing = current != nil || !session.isEmpty
        current = nil
        session = ""
        rows = []
        held = false
        engine.stopSpeaking(at:.immediate)
        if playing { try? AVAudioSession.sharedInstance().setActive(false,options:.notifyOthersOnDeactivation) }
    }
    func speechSynthesizer(_ synthesizer:AVSpeechSynthesizer,didStart utterance:AVSpeechUtterance) {
        if utterance === current && rows.indices.contains(index) {
            emit?(["session":session,"offset":rows[index].number("offset")])
        }
    }
    func speechSynthesizer(_ synthesizer:AVSpeechSynthesizer,didFinish utterance:AVSpeechUtterance) {
        guard utterance === current else { return }
        current = nil
        index += 1
        next()
    }
}


/// Independent music, ambient and game channels. Gameplay uses the player clock, never the UI frame count.
final class StudioPlayer: NSObject, AVAudioPlayerDelegate {
    private var players: [String: AVAudioPlayer] = [:]
    private var names: [String: String] = [:]
    private let emit: (String,Payload) -> Void
    private let bundled: Set<String> = ["stellar_moon","stellar_letter","loft_rain","loft_fire",
        "loft_shore","loft_cafe","sb_dawn","sb_tap","sb_hold","sb_perfect","sb_tick","sb_metro"]

    init(emit: @escaping (String,Payload) -> Void) {
        self.emit = emit
        super.init()
        NotificationCenter.default.addObserver(self, selector:#selector(interrupted(_:)),
            name:AVAudioSession.interruptionNotification, object:nil)
        NotificationCenter.default.addObserver(self, selector:#selector(route(_:)),
            name:AVAudioSession.routeChangeNotification, object:nil)
    }

    @objc private func interrupted(_ notification: Notification) {
        if notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.began.rawValue {
            DispatchQueue.main.async { [weak self] in self?.suspendAll() }
        }
    }
    @objc private func route(_ notification: Notification) {
        if notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
            DispatchQueue.main.async { [weak self] in self?.suspendAll() }
        }
    }
    func pauseGame() {
        if players["game"]?.isPlaying == true {
            players["game"]?.pause()
            emit("beatPause", [:])
        }
    }
    func suspendAll() {
        pauseGame()
        for (kind, player) in players where player.isPlaying {
            player.pause()
            emit("soundPaused", ["channel":kind])
        }
    }
    func command(_ info:Payload, local:URL?, reply:NativeReply) {
        let kind=info.text("channel")
        guard ["game","music","ambient","tap"].contains(kind) else { reply.fail("声音通道无效"); return }
        let name=info.text("key")
        let volume=Float(max(0,min(100,info.number("volume")))) / 100
        let operation=info.text("op")
        let session=AVAudioSession.sharedInstance()
        do {
            switch operation {
            case "play":
                if kind == "game" { suspendAll() }
                let file = bundled.contains(name) ? Bundle.main.url(forResource:name,withExtension:"m4a",subdirectory:"Ambience") : local
                guard let url=file else { reply.fail("没有找到声音资源"); return }
                if kind != "tap" {
                    try session.setCategory(.playback, mode:.default)
                    try session.setActive(true)
                }
                let player = try AVAudioPlayer(contentsOf:url)
                player.numberOfLoops = info.flag("loop") ? -1 : 0
                player.volume = volume
                player.delegate = self
                player.prepareToPlay()
                guard player.play() else { reply.fail("暂时无法播放"); return }
                players[kind]?.stop()
                players[kind] = player
                names[kind] = name
            case "pause": players[kind]?.pause()
            case "resume":
                try session.setActive(true)
                guard players[kind]?.play() == true else { reply.fail("无法恢复，请重新播放"); return }
            case "stop":
                players.removeValue(forKey:kind)?.stop()
                names.removeValue(forKey:kind)
            case "volume": players[kind]?.volume = volume
            case "loop": players[kind]?.numberOfLoops = info.flag("loop") ? -1 : 0
            case "seek":
                if let player=players[kind] { player.currentTime=min(player.duration,Double(max(0,info.number("ms"))) / 1000) }
            case "clock": break
            default: reply.fail("不支持的音频操作"); return
            }
            if let player=players[kind] {
                reply.done(["ms":Int(player.currentTime*1000),"duration":Int(player.duration*1000),"active":player.isPlaying])
            } else { reply.done() }
        } catch { reply.fail("无法解码或播放此音频") }
    }
    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        guard let kind=players.first(where: { $0.value === player })?.key else { return }
        if kind=="music" { emit("musicEnd",["key":names[kind] ?? "","success":flag]) }
        if kind=="game" { emit("beatEnd",[:]) }
        if kind=="tap" { players.removeValue(forKey:kind) }
    }
}

// A local, silent looping background. Removing its interop view stops decoding immediately.
final class ShelfVideo: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    private let player = AVQueuePlayer()
    private var looper: AVPlayerLooper?

    init(file: URL) {
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        guard file.isFileURL, let canvas = layer as? AVPlayerLayer else { return }
        player.isMuted = true
        player.volume = 0
        player.allowsExternalPlayback = false
        player.preventsDisplaySleepDuringVideoPlayback = false
        looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: file))
        canvas.videoGravity = .resizeAspectFill
        canvas.player = player
    }

    required init?(coder: NSCoder) { nil }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { player.pause() } else { player.play() }
    }
}
