import AVFoundation
import UIKit
#if canImport(MobileVLCKit)
import MobileVLCKit
#endif

/// État d'un lecteur, relu deux fois par seconde par [PlayerModel].
enum EngineState: Equatable {
    case loading
    case playing
    case paused
    case ended
    case failed
}

/// Lecteur vidéo : celui d'Apple (AVPlayer) ou VLC, derrière la même interface.
@MainActor
protocol PlayerEngine: AnyObject {
    var name: String { get }
    var view: UIView { get }
    var state: EngineState { get }
    /// Des images (ou le son d'un flux sans image) sortent vraiment.
    var hasPicture: Bool { get }
    var positionMillis: Int64 { get }
    var durationMillis: Int64 { get }
    func load(_ url: URL, headers: [String: String], startAt millis: Int64)
    func play()
    func pause()
    func seek(to millis: Int64)
    /// Arrêt définitif (VLC : hors du fil principal, sinon l'appli se fige).
    func close()
}

enum EngineKind: Equatable {
    case apple
    case vlc

    static var vlcAvailable: Bool {
        #if canImport(MobileVLCKit)
        return true
        #else
        return false
        #endif
    }

    @MainActor
    func make() -> PlayerEngine {
        switch self {
        case .apple:
            return ApplePlayerEngine()
        case .vlc:
            #if canImport(MobileVLCKit)
            return VLCPlayerEngine()
            #else
            return ApplePlayerEngine()
            #endif
        }
    }
}

// MARK: - Lecteur d'Apple

/// Vue dont la couche est celle d'AVPlayer.
final class AVPlayerHostView: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
}

@MainActor
final class ApplePlayerEngine: PlayerEngine {
    let name = "Apple"
    private let host = AVPlayerHostView()
    private let player = AVPlayer()
    private var failed = false
    private var ended = false
    private var observers: [NSObjectProtocol] = []

    var view: UIView { host }

    init() {
        host.backgroundColor = .black
        host.playerLayer.player = player
        host.playerLayer.videoGravity = .resizeAspect
        player.automaticallyWaitsToMinimizeStalling = true
    }

    var state: EngineState {
        if failed || player.currentItem?.status == .failed { return .failed }
        if ended { return .ended }
        switch player.timeControlStatus {
        case .playing: return .playing
        case .paused: return player.currentItem?.status == .readyToPlay && player.rate == 0 && hasPicture ? .paused : .loading
        default: return .loading
        }
    }

    var hasPicture: Bool {
        guard let item = player.currentItem, item.status == .readyToPlay else { return false }
        if item.presentationSize.width > 0 { return true }
        // Flux sans image (radio) : du son qui avance suffit.
        return player.timeControlStatus == .playing && item.currentTime().seconds > 0.5
    }

    var positionMillis: Int64 {
        let seconds = player.currentTime().seconds
        return seconds.isFinite ? Int64(seconds * 1000) : 0
    }

    var durationMillis: Int64 {
        guard let duration = player.currentItem?.duration.seconds, duration.isFinite else { return 0 }
        return Int64(duration * 1000)
    }

    func load(_ url: URL, headers: [String: String], startAt millis: Int64) {
        failed = false
        ended = false
        // Même agent que sur la télé (« NixTV/1.0 ») sauf si la playlist en donne un : certains fournisseurs refusent les autres.
        var allHeaders = headers
        if allHeaders["User-Agent"] == nil { allHeaders["User-Agent"] = Network.userAgent }
        let options: [String: Any] = ["AVURLAssetHTTPHeaderFieldsKey": allHeaders]
        let item = AVPlayerItem(asset: AVURLAsset(url: url, options: options))
        item.preferredForwardBufferDuration = 4
        for observer in observers { NotificationCenter.default.removeObserver(observer) }
        observers = [
            NotificationCenter.default.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: item, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.failed = true }
            },
            NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.ended = true }
            },
        ]
        player.replaceCurrentItem(with: item)
        if millis > 0 { player.seek(to: CMTime(value: millis, timescale: 1000), toleranceBefore: .zero, toleranceAfter: .positiveInfinity) }
        player.play()
    }

    func play() { player.play() }
    func pause() { player.pause() }

    func seek(to millis: Int64) {
        ended = false
        player.seek(to: CMTime(value: max(0, millis), timescale: 1000))
    }

    func close() {
        for observer in observers { NotificationCenter.default.removeObserver(observer) }
        observers = []
        player.pause()
        player.replaceCurrentItem(with: nil)
    }
}

// MARK: - VLC

#if canImport(MobileVLCKit)
@MainActor
final class VLCPlayerEngine: PlayerEngine {
    let name = "VLC"
    private let host = UIView()
    private var player: VLCMediaPlayer? = VLCMediaPlayer()

    var view: UIView { host }

    init() {
        host.backgroundColor = .black
        player?.drawable = host
    }

    var state: EngineState {
        guard let player = player else { return .failed }
        switch player.state {
        case .error: return .failed
        case .ended: return player.media?.length.intValue ?? 0 > 0 ? .ended : .failed
        case .stopped: return .loading
        case .paused: return .paused
        case .playing: return hasPicture ? .playing : .loading
        default: return player.isPlaying && hasPicture ? .playing : .loading
        }
    }

    var hasPicture: Bool {
        guard let player = player else { return false }
        if player.hasVideoOut { return true }
        // Flux sans image (radio) : le temps avance.
        return player.isPlaying && player.time.intValue > 1500
    }

    var positionMillis: Int64 { Int64(player?.time.intValue ?? 0) }

    var durationMillis: Int64 { Int64(player?.media?.length.intValue ?? 0) }

    func load(_ url: URL, headers: [String: String], startAt millis: Int64) {
        guard let player = player else { return }
        let media = VLCMedia(url: url)
        media.addOption(":network-caching=2500")
        media.addOption(":http-user-agent=\(headers["User-Agent"] ?? Network.userAgent)")
        if let referer = headers["Referer"] { media.addOption(":http-referrer=\(referer)") }
        if millis > 0 { media.addOption(":start-time=\(Double(millis) / 1000)") }
        player.media = media
        player.play()
    }

    func play() { player?.play() }
    func pause() { player?.pause() }

    func seek(to millis: Int64) {
        player?.time = VLCTime(int: Int32(clamping: max(0, millis)))
    }

    func close() {
        guard let player = player else { return }
        self.player = nil
        player.drawable = nil
        // Jamais stop() sur le fil principal (VLC peut s'y bloquer plusieurs secondes).
        DispatchQueue.global(qos: .utility).async {
            player.stop()
            _ = player
        }
    }
}
#endif
