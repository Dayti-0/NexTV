import Foundation
import NixCore
import SwiftUI
import UIKit

/// Lecture d'une chaîne, d'un film ou d'un épisode : choix de la version et du lecteur, relances, reprise.
@MainActor
final class PlayerModel: ObservableObject {
    /// Essai de lecture : une version (qualité) avec un lecteur.
    struct Attempt: Equatable {
        let version: Channel
        let engine: EngineKind
    }

    @Published private(set) var title = ""
    @Published private(set) var subtitle: String?
    @Published private(set) var status: EngineState = .loading
    @Published private(set) var errorMessage: String?
    @Published private(set) var positionMillis: Int64 = 0
    @Published private(set) var durationMillis: Int64 = 0
    @Published private(set) var engineView: UIView?
    @Published private(set) var current: Attempt?
    @Published private(set) var liveChannel: LiveChannel?
    @Published private(set) var episode: Episode?
    @Published private(set) var paused = false
    /// Version choisie à la main (menu « Qualité ») : plus de changement automatique.
    @Published private(set) var lockedVersion: Channel?

    let request: PlaybackRequest
    private let model: AppModel
    private var engine: PlayerEngine?
    private var attempts: [Attempt] = []
    private var attemptIndex = 0
    private var attemptStarted = Date()
    private var playingSince: Date?
    private var rememberedQuality = false
    private var lastResumeSave = Date.distantPast
    private var timer: Timer?
    private var liveList: [LiveChannel] = []
    private var series: Series?
    private var startAt: Int64 = 0

    /// Délai sans image avant d'essayer la version suivante (un 404 met ~10 s à être signalé par certains serveurs).
    private let liveTimeout: TimeInterval = 15
    private let vodTimeout: TimeInterval = 30

    init(request: PlaybackRequest, model: AppModel) {
        self.request = request
        self.model = model
    }

    var isLive: Bool { liveChannel != nil }
    var canZap: Bool { liveList.count > 1 }
    var versions: [Channel] { liveChannel?.versions ?? [] }

    var resumeKey: String? {
        switch request {
        case .live: return nil
        case .movie(let movie, _): return movie.id
        case .episode: return episode?.key
        }
    }

    var nextEpisode: Episode? {
        guard let series = series, let episode = episode else { return nil }
        let all = series.seasons.flatMap(\.episodes)
        guard let index = all.firstIndex(of: episode), index + 1 < all.count else { return nil }
        return all[index + 1]
    }

    func start() {
        switch request {
        case .live(let channel, let list):
            liveList = list
            open(channel)
        case .movie(let movie, let copy):
            title = movie.title
            subtitle = movie.year.map(String.init)
            startAt = model.resumePoint(movie.id).flatMap { $0.resumable ? $0.positionMillis : nil } ?? 0
            attempts = plan([copy] + movie.copies.filter { $0 != copy }, live: false)
            begin()
        case .episode(let series, let episode):
            self.series = series
            openEpisode(episode)
        }
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
    }

    func stop() {
        timer?.invalidate()
        timer = nil
        saveResume(force: true)
        engine?.close()
        engine = nil
        engineView = nil
    }

    // MARK: Ouverture

    private func open(_ channel: LiveChannel) {
        liveChannel = channel
        lockedVersion = nil
        title = channel.name
        updateLiveSubtitle()
        startAt = 0
        attempts = plan(QualityPlan.order(channel.versions, remembered: model.settings.workingQuality(for: channel.id),
                                          allowUhd: model.settings.allowUhd), live: true)
        rememberedQuality = false
        begin()
    }

    private func openEpisode(_ episode: Episode) {
        saveResume(force: true)
        self.episode = episode
        let season = series?.seasons.first { $0.episodes.contains(episode) }?.number ?? 0
        title = series?.title ?? episode.channel.title
        let number = episode.number.map { season > 0 ? "S\(season) · Épisode \($0)" : "Épisode \($0)" }
        subtitle = [number, episode.title].compactMap { $0 }.joined(separator: " — ")
        startAt = model.resumePoint(episode.key).flatMap { $0.resumable ? $0.positionMillis : nil } ?? 0
        attempts = plan([episode.channel], live: false)
        begin()
    }

    /// Essais dans l'ordre : chaque version avec le lecteur préféré, puis avec l'autre lecteur.
    private func plan(_ versions: [Channel], live: Bool) -> [Attempt] {
        var result: [Attempt] = []
        for version in versions {
            let preferred = preferredEngine(for: version)
            result.append(Attempt(version: version, engine: preferred))
            let other: EngineKind = preferred == .apple ? .vlc : .apple
            if other == .vlc && !EngineKind.vlcAvailable { continue }
            // Le lecteur d'Apple ne lit pas le MPEG-TS brut ni le MKV : pas la peine de l'essayer pour eux.
            if other == .apple && !appleCanTry(version) { continue }
            result.append(Attempt(version: version, engine: other))
        }
        return result
    }

    private func preferredEngine(for version: Channel) -> EngineKind {
        switch model.settings.engine {
        case .apple: return .apple
        case .vlc: return EngineKind.vlcAvailable ? .vlc : .apple
        case .automatic:
            if !EngineKind.vlcAvailable { return .apple }
            return version.stream.format == .HLS ? .apple : .vlc
        }
    }

    private func appleCanTry(_ version: Channel) -> Bool {
        switch version.stream.format {
        case .HLS: return true
        case .PROGRESSIVE:
            let path = (URL(string: version.stream.url)?.pathExtension ?? "").lowercased()
            return ["mp4", "m4v", "mov", "mp3", "aac", "m4a"].contains(path)
        default: return false
        }
    }

    private func begin() {
        attemptIndex = 0
        errorMessage = nil
        launch()
    }

    private func launch() {
        guard attemptIndex < attempts.count else {
            fail()
            return
        }
        let attempt = attempts[attemptIndex]
        guard let url = URL(string: attempt.version.stream.url) else {
            attemptIndex += 1
            launch()
            return
        }
        let resumeAt = engine?.positionMillis ?? 0
        engine?.close()
        let next = attempt.engine.make()
        engine = next
        engineView = next.view
        current = attempt
        status = .loading
        paused = false
        playingSince = nil
        attemptStarted = Date()
        // Film repris après un changement de version : même position.
        let position = isLive ? 0 : (resumeAt > 0 ? resumeAt : startAt)
        next.load(url, headers: attempt.version.stream.headers, startAt: position)
    }

    private func fail() {
        engine?.close()
        engine = nil
        engineView = nil
        status = .failed
        errorMessage = isLive
            ? "Impossible de lire cette chaîne pour le moment. Les autres qualités ont aussi été essayées."
            : "Impossible de lire cette vidéo."
    }

    private func nextAttempt() {
        if let locked = lockedVersion {
            // Version choisie à la main : seulement l'autre lecteur pour elle.
            if let index = attempts.indices.dropFirst(attemptIndex + 1).first(where: { attempts[$0].version == locked }) {
                attemptIndex = index
                launch()
            } else {
                fail()
            }
            return
        }
        attemptIndex += 1
        launch()
    }

    // MARK: Suivi

    private func tick() {
        guard let engine = engine else { return }
        let state = engine.state
        positionMillis = engine.positionMillis
        durationMillis = engine.durationMillis
        if state != status { status = state }
        switch state {
        case .failed:
            nextAttempt()
        case .loading:
            if playingSince == nil {
                let timeout = isLive ? liveTimeout : vodTimeout
                if Date().timeIntervalSince(attemptStarted) > timeout { nextAttempt() }
            }
        case .playing:
            if playingSince == nil { playingSince = Date() }
            if let since = playingSince, isLive, !rememberedQuality, Date().timeIntervalSince(since) > 60,
               let channel = liveChannel, let version = current?.version {
                rememberedQuality = true
                model.settings.rememberWorkingQuality(version.quality, for: channel.id)
            }
            saveResume(force: false)
        case .ended:
            saveResume(force: true)
            if let next = nextEpisode { openEpisode(next) }
        case .paused:
            break
        }
        if isLive, Int(Date().timeIntervalSince1970) % 30 == 0 { updateLiveSubtitle() }
    }

    private func updateLiveSubtitle() {
        guard let channel = liveChannel else { return }
        let programmes = model.nowAndNext(channel)
        if let current = programmes.current {
            subtitle = "\(TimeText.hour(current.startMillis)) – \(TimeText.hour(current.stopMillis))  \(current.title)"
        } else {
            subtitle = nil
        }
    }

    private func saveResume(force: Bool) {
        guard let key = resumeKey, let engine = engine else { return }
        guard force || Date().timeIntervalSince(lastResumeSave) > 10 else { return }
        let position = engine.positionMillis, duration = engine.durationMillis
        guard position > 5000, duration > 0 else { return }
        lastResumeSave = Date()
        model.saveResume(key, position: position, duration: duration)
    }

    // MARK: Commandes

    func togglePause() {
        guard let engine = engine else { return }
        if paused {
            engine.play()
        } else {
            engine.pause()
        }
        paused.toggle()
    }

    func seek(by seconds: Int64) {
        guard let engine = engine, !isLive else { return }
        engine.seek(to: max(0, engine.positionMillis + seconds * 1000))
    }

    func seek(toFraction fraction: Double) {
        guard let engine = engine, durationMillis > 0 else { return }
        engine.seek(to: Int64(Double(durationMillis) * fraction))
    }

    func zap(_ step: Int) {
        guard let channel = liveChannel, let index = liveList.firstIndex(of: channel), !liveList.isEmpty else { return }
        let next = liveList[(index + step + liveList.count) % liveList.count]
        open(next)
    }

    func choose(_ version: Channel) {
        lockedVersion = version
        if let index = attempts.firstIndex(where: { $0.version == version }) {
            attemptIndex = index
            errorMessage = nil
            launch()
        }
    }

    func automaticQuality() {
        guard let channel = liveChannel else { return }
        open(channel)
    }

    func retry() {
        if let channel = liveChannel {
            open(channel)
        } else {
            begin()
        }
    }

    func playNextEpisode() {
        if let next = nextEpisode { openEpisode(next) }
    }
}
