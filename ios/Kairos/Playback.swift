import AVKit
import GoogleCast
import MediaPlayer
import SwiftUI

extension Library {
    func play(_ title: Title, _ episode: Episode?, _ list: [Episode], restart: Bool = false, chosen: [Source] = []) {
        player?.finish()
        let record = Record(title: title, episode: episode)
        let session = Playback(record: record, episodes: list, library: self)
        player = session
        playingFullScreen = true
        session.prepare(restart: restart, chosen: chosen)
    }
}

struct Skip: Identifiable {
    let name: String
    let start: Double
    let end: Double
    var id: String { name }
}

@MainActor final class Playback: NSObject, ObservableObject, @preconcurrency AVPictureInPictureControllerDelegate {
    let av = AVPlayer()
    let layer: AVPlayerLayer
    var pip: AVPictureInPictureController?
    let library: Library
    let episodes: [Episode]
    let search = SearchSession()
    let local = MediaRelay()
    let casting = MediaRelay()
    @Published var record: Record
    @Published var current: Source?
    @Published var list = [Source]()
    @Published var problem = ""
    @Published var picking = false
    @Published var countdown: Int?
    @Published var playing = false
    @Published var segments = [Skip]()
    @Published var ready = false
    @Published var audio: AVMediaSelectionGroup?
    @Published var subtitles: AVMediaSelectionGroup?
    private var tracks: Task<Void, Never>?
    private var awaitingMore = false
    private var failed = Set<String>()
    private var resume = 0.0
    private var lastSave = Date()
    private var observation: NSKeyValueObservation?
    private var ticker: Any?
    private var end: NSObjectProtocol?
    private var stalled: NSObjectProtocol?
    private var resolution: Task<Void, Never>?
    private var startup: Task<Void, Never>?
    private var countdownTask: Task<Void, Never>?
    private var intro: Task<Void, Never>?
    private var closed = false
    var next: Episode? {
        guard let ep = record.episode, let index = episodes.firstIndex(where: { $0.id == ep.id }),
            episodes.indices.contains(index + 1), episodes[index + 1].aired
        else { return nil }
        return episodes[index + 1]
    }
    init(record: Record, episodes: [Episode], library: Library) {
        self.record = record
        self.episodes = episodes
        self.library = library
        layer = AVPlayerLayer(player: av)
        super.init()
        if AVPictureInPictureController.isPictureInPictureSupported() {
            pip = AVPictureInPictureController(playerLayer: layer)
            pip?.delegate = self
            pip?.canStartPictureInPictureAutomaticallyFromInline = true
        }
        let audio = AVAudioSession.sharedInstance()
        try? audio.setCategory(.playback, mode: .moviePlayback)
        try? audio.setActive(true)
        av.allowsExternalPlayback = true
        av.volume = UserDefaults.standard.bool(forKey: "night") ? 0.45 : 1
        ticker = av.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) {
            [weak self] time in
            Task { @MainActor in self?.tick(time.seconds) }
        }
    }
    func prepare(restart: Bool = false, chosen: [Source] = []) {
        cancelNext()
        resolution?.cancel()
        startup?.cancel()
        intro?.cancel()
        resetItem()
        list = chosen
        current = nil
        problem = ""
        failed = []
        segments = []
        let saved = library.data.history.first { $0.id == record.id }
        resume = !restart && saved?.resume == true ? saved?.fraction ?? 0 : 0
        record.position = 0
        record.duration = 0
        if let ep = record.episode {
            intro = Task {
                let url =
                    "https://api.theintrodb.org/v4/media?tmdb_id=\(record.title.tmdb)&season=\(ep.season)&episode=\(ep.number)&details=true"
                guard let response = try? await PublicWeb.get(url), !Task.isCancelled else { return }
                segments = ["intro", "recap"].compactMap { key in
                    let valid = response.json[key].list.filter { $0["end_ms"].double > max(0, $0["start_ms"].double) }
                    guard let best = valid.max(by: { $0["confidence"].double < $1["confidence"].double }) else {
                        return nil
                    }
                    return Skip(
                        name: key == "intro" ? "Intro überspringen" : "Rückblick überspringen",
                        start: max(0, best["start_ms"].double / 1000), end: best["end_ms"].double / 1000)
                }
            }
        }
        awaitingMore = chosen.isEmpty
        if let first = chosen.first {
            select(first)
            return
        }
        picking = picking || UserDefaults.standard.bool(forKey: "ask")
        let requested = record
        resolution = Task {
            await search.resolve(requested, disabled: library.data.disabled) { [weak self] sources in
                guard let self, !Task.isCancelled else { return }
                self.list = sources
                if self.current == nil && !self.picking { self.advance() }
            }
            guard !Task.isCancelled else { return }
            awaitingMore = false
            if current == nil { advance() }
        }
    }
    func select(_ source: Source) {
        cancelNext()
        if record.duration > 0 { resume = record.fraction }
        resetItem()
        picking = false
        current = source
        problem = ""
        startup?.cancel()
        startup = Task {
            do {
                let url: URL
                if source.ref != nil {
                    url = try await local.start(source)
                } else {
                    try await Task.detached { try PublicWeb.validate(source.url) }.value
                    url = source.url
                }
                try Task.checkCancellation()
                let item = AVPlayerItem(url: url)
                av.replaceCurrentItem(with: item)
                tracks = Task {
                    let sound = try? await item.asset.loadMediaSelectionGroup(for: .audible)
                    let text = try? await item.asset.loadMediaSelectionGroup(for: .legible)
                    guard !Task.isCancelled, av.currentItem === item else { return }
                    audio = sound
                    subtitles = text
                }
                observation = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
                    Task { @MainActor in
                        guard let self, self.av.currentItem === item else { return }
                        if item.status == .failed { self.fail() }
                        if item.status == .readyToPlay && !self.ready {
                            self.ready = true
                            self.restore(item.duration.seconds)
                            self.play()
                            self.save("start")
                        }
                    }
                }
                end = NotificationCenter.default.addObserver(
                    forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main
                ) { [weak self] _ in
                    Task { @MainActor in self?.complete() }
                }
                stalled = NotificationCenter.default.addObserver(
                    forName: .AVPlayerItemFailedToPlayToEndTime, object: item, queue: .main
                ) { [weak self] _ in
                    Task { @MainActor in self?.fail() }
                }
                try await Task.sleep(for: .seconds(25))
                if !ready { fail() }
            } catch { if !Task.isCancelled { fail() } }
        }
    }
    private func restore(_ duration: Double) {
        guard duration.isFinite, duration > 0 else { return }
        record.duration = duration
        if resume > 0 {
            seek(resume * duration)
            resume = 0
        }
    }
    func fail() {
        guard let current, !closed else { return }
        failed.insert(current.id)
        self.current = nil
        resetItem()
        advance()
    }
    func advance() {
        if let source = list.first(where: { !failed.contains($0.id) }) {
            if !picking { select(source) }
        } else if !awaitingMore {
            problem =
                list.isEmpty
                ? "Keine abspielbare Quelle gefunden." : "Die verfügbaren Quellen konnten nicht abgespielt werden."
            picking = true
        }
    }
    func play() {
        let speed = UserDefaults.standard.float(forKey: "speed")
        av.playImmediately(atRate: speed > 0 ? speed : 1)
        playing = true
    }
    func toggle() {
        if playing {
            av.pause()
            playing = false
            save("pause")
        } else {
            if record.duration > 0 && record.position >= record.duration - 0.2 { seek(0) }
            play()
            save("start")
        }
    }
    func seek(_ value: Double) {
        cancelNext()
        let point = max(0, min(record.duration, value))
        av.seek(to: CMTime(seconds: point, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
        record.position = point
    }
    private func tick(_ seconds: Double) {
        guard ready, seconds.isFinite, !closed else { return }
        if record.duration == 0 {
            restore(av.currentItem?.duration.seconds ?? 0)
            return
        }
        record.position = max(0, seconds)
        playing = av.rate != 0
        if playing && Date().timeIntervalSince(lastSave) >= 15 { save("") }
    }
    private func save(_ event: String) {
        guard record.duration > 0 else { return }
        lastSave = Date()
        record.updated = lastSave
        library.progress(record, event: event)
    }
    private func complete() {
        record.position = record.duration
        save("stop")
        guard next != nil, UserDefaults.standard.object(forKey: "autoplay") as? Bool ?? true else { return }
        countdownTask = Task {
            for number in (1...15).reversed() {
                countdown = number
                do { try await Task.sleep(for: .seconds(1)) } catch { return }
            }
            if let next { change(next) }
        }
    }
    func cancelNext() {
        countdownTask?.cancel()
        countdown = nil
    }
    func change(_ episode: Episode) {
        save("stop")
        record = Record(title: record.title, episode: episode)
        prepare()
    }
    func resetItem() {
        ready = false
        playing = false
        tracks?.cancel()
        audio = nil
        subtitles = nil
        observation?.invalidate()
        if let end { NotificationCenter.default.removeObserver(end) }
        if let stalled { NotificationCenter.default.removeObserver(stalled) }
        av.pause()
        av.replaceCurrentItem(with: nil)
    }
    func finish() {
        guard !closed else { return }
        closed = true
        save("stop")
        resetItem()
        resolution?.cancel()
        intro?.cancel()
        startup?.cancel()
        cancelNext()
        if let ticker {
            av.removeTimeObserver(ticker)
            self.ticker = nil
        }
        pip?.stopPictureInPicture()
        Task {
            await local.stop()
            await casting.stop()
        }
        library.playingFullScreen = false
        library.player = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
    func pictureInPictureControllerDidStartPictureInPicture(_ controller: AVPictureInPictureController) {
        library.playingFullScreen = false
    }
    func pictureInPictureController(
        _ controller: AVPictureInPictureController,
        restoreUserInterfaceForPictureInPictureStopWithCompletionHandler handler: @escaping (Bool) -> Void
    ) {
        library.playingFullScreen = true
        handler(true)
    }
    func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
        if !library.playingFullScreen { finish() }
    }
}
