import Foundation
import NixCore
import SwiftUI

/// État de l'appli : playlist enregistrée, contenu rangé, guide, reprises.
@MainActor
final class AppModel: ObservableObject {
    enum Phase: Equatable {
        case starting
        case needsPlaylist
        case loading(String)
        case ready
        case failed(String)
    }

    @Published var phase: Phase = .starting
    @Published private(set) var config: PlaylistConfig?
    @Published private(set) var playlist: LoadedPlaylist?
    @Published private(set) var loadedAt: Date?
    @Published private(set) var library: Library = .empty
    @Published private(set) var guide: GuideData = .empty
    @Published private(set) var guideStatus: String?
    @Published private(set) var guideLoading = false
    @Published private(set) var resume: [String: ResumePoint] = [:]
    /// Message court affiché en bas de l'écran (actualisation échouée…).
    @Published var notice: String?

    let settings: Settings
    let demo: Bool
    private var guideTask: Task<Void, Never>?

    init(settings: Settings = Settings(), demo: Bool = Demo.isEnabled) {
        self.settings = settings
        self.demo = demo
        if let forced = Demo.forcedEngine { settings.engine = forced }
    }

    /// Premier lancement de l'écran : playlist gardée, sinon accueil.
    func start() async {
        guard phase == .starting else { return }
        if demo {
            if Demo.startsEmpty {
                phase = .needsPlaylist
                return
            }
            config = Demo.config
            let playlist = Demo.playlist()
            await apply(playlist, loadedAt: Date())
            guide = Demo.guide(for: playlist)
            guideStatus = "Guide de démonstration"
            phase = .ready
            return
        }
        resume = Storage.read([String: ResumePoint].self, from: Storage.resumeFile) ?? [:]
        guard let config = Keychain.load() else {
            phase = .needsPlaylist
            return
        }
        self.config = config
        phase = .loading("Ouverture…")
        let cached = await Task.detached(priority: .userInitiated) { Storage.read(CachedPlaylist.self, from: Storage.playlistFile) }.value
        if let cached = cached {
            await apply(cached.playlist, loadedAt: cached.loadedAt)
            guide = await Task.detached(priority: .userInitiated) { Storage.read(GuideData.self, from: Storage.guideFile) }.value ?? .empty
            phase = .ready
            // Playlist de plus d'un jour : relue en arrière-plan.
            if Date().timeIntervalSince(cached.loadedAt) > 24 * 3600 { Task { await refresh(silently: true) } }
            refreshGuideIfNeeded()
        } else {
            await load(config)
        }
    }

    /// Enregistre une nouvelle playlist et la charge.
    func save(_ newConfig: PlaylistConfig) async -> Bool {
        if demo {
            config = newConfig
            let playlist = Demo.playlist()
            await apply(playlist, loadedAt: Date())
            guide = Demo.guide(for: playlist)
            phase = .ready
            return true
        }
        // Le formulaire reste affiché (avec son rond de chargement) jusqu'à la réponse.
        do {
            let loaded = try await Network.loadPlaylist(newConfig)
            Keychain.save(newConfig)
            config = newConfig
            persist(loaded)
            await apply(loaded, loadedAt: Date())
            guide = .empty
            Storage.remove(Storage.guideFile)
            phase = .ready
            refreshGuide(force: true)
            return true
        } catch {
            notice = Network.describe(error).message
            return false
        }
    }

    private func load(_ config: PlaylistConfig) async {
        phase = .loading("Chargement de la playlist…")
        do {
            let loaded = try await Network.loadPlaylist(config)
            persist(loaded)
            await apply(loaded, loadedAt: Date())
            phase = .ready
            refreshGuideIfNeeded()
        } catch {
            phase = .failed(Network.describe(error).message)
        }
    }

    /// Relit la playlist (bouton « Actualiser », ou playlist ancienne).
    func refresh(silently: Bool = false) async {
        guard let config = config, !demo else { return }
        if !silently { notice = "Actualisation de la playlist…" }
        do {
            let loaded = try await Network.loadPlaylist(config)
            persist(loaded)
            await apply(loaded, loadedAt: Date())
            if !silently { notice = "Playlist à jour : \(library.channels.count) chaînes, \(library.movies.count) films, \(library.series.count) séries." }
            if phase != .ready { phase = .ready }
        } catch {
            if phase == .ready {
                notice = "Actualisation impossible : \(Network.describe(error).message)"
            } else {
                phase = .failed(Network.describe(error).message)
            }
        }
    }

    func retry() async {
        guard let config = config else {
            phase = .needsPlaylist
            return
        }
        await load(config)
    }

    /// Oublie la playlist et tout ce qui en vient.
    func removePlaylist() {
        guideTask?.cancel()
        Keychain.delete()
        Storage.remove(Storage.playlistFile)
        Storage.remove(Storage.guideFile)
        config = nil
        playlist = nil
        library = .empty
        guide = .empty
        phase = .needsPlaylist
    }

    /// Recalcule les listes après un changement de réglage.
    func rebuildLibrary() {
        guard let playlist = playlist else { return }
        let options = settings.libraryOptions
        Task {
            let built = await Task.detached(priority: .userInitiated) { Library.build(playlist.channels, options: options) }.value
            library = built
        }
    }

    /// Playlist gardée sur le téléphone (écrite hors du fil principal).
    private func persist(_ loaded: LoadedPlaylist) {
        let cached = CachedPlaylist(playlist: loaded, loadedAt: Date())
        Task.detached(priority: .utility) { Storage.write(cached, to: Storage.playlistFile) }
    }

    /// Rangement calculé hors du fil principal : une grosse playlist (100 000 entrées) prend quelques secondes.
    private func apply(_ loaded: LoadedPlaylist, loadedAt: Date) async {
        let options = settings.libraryOptions
        let built = await Task.detached(priority: .userInitiated) { Library.build(loaded.channels, options: options) }.value
        playlist = loaded
        self.loadedAt = loadedAt
        library = built
    }

    // MARK: Guide

    func refreshGuideIfNeeded() {
        let age = Date().timeIntervalSince1970 - Double(guide.updatedAtMillis) / 1000
        if guide.programmes.isEmpty || age > GuideRefresher.maxAge { refreshGuide(force: false) }
    }

    func refreshGuide(force: Bool) {
        guard !demo, let playlist = playlist, !guideLoading else { return }
        guideLoading = true
        guideStatus = "Téléchargement du guide…"
        let config = config
        guideTask = Task {
            let result = await GuideRefresher.refresh(channels: playlist.channels, config: config, headerUrls: playlist.epgUrls) { progress in
                Task { @MainActor in
                    self.guideStatus = "Guide : \(progress.label) (\(progress.step)/\(progress.total))…"
                }
            }
            guideLoading = false
            if Task.isCancelled { return }
            if result.programmes.isEmpty {
                guideStatus = "Guide indisponible pour le moment."
                return
            }
            guide = result
            guideStatus = nil
            Task.detached(priority: .utility) { Storage.write(result, to: Storage.guideFile) }
        }
    }

    func nowAndNext(_ channel: LiveChannel, at date: Date = Date()) -> (current: Programme?, next: Programme?) {
        guide.nowAndNext(for: channel, at: Int64(date.timeIntervalSince1970 * 1000))
    }

    // MARK: Reprises

    func resumePoint(_ key: String) -> ResumePoint? { resume[key] }

    func saveResume(_ key: String, position: Int64, duration: Int64) {
        guard position > 0 else { return }
        resume[key] = ResumePoint(positionMillis: position, durationMillis: duration, updatedAt: Date())
        // Gardées : les 300 plus récentes.
        if resume.count > 300 {
            let oldest = resume.sorted { $0.value.updatedAt < $1.value.updatedAt }.prefix(resume.count - 300).map(\.key)
            for key in oldest { resume[key] = nil }
        }
        if !demo { Storage.write(resume, to: Storage.resumeFile) }
    }

    /// Films et épisodes commencés, du plus récent au plus ancien.
    var continueWatching: [(key: String, point: ResumePoint)] {
        resume.filter { $0.value.resumable }.sorted { $0.value.updatedAt > $1.value.updatedAt }.map { ($0.key, $0.value) }
    }

    // MARK: Favoris

    var favoriteChannels: [LiveChannel] {
        let ids = settings.favorites
        let byId = Dictionary(library.channels.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        return ids.compactMap { byId[$0] }
    }
}
