import AVFoundation
import SwiftUI

@main
struct NixTVApp: App {
    @StateObject private var model = AppModel()

    init() {
        // Son des chaînes même avec le bouton silencieux de l'iPhone, comme les applis vidéo.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .environmentObject(model.settings)
                .preferredColorScheme(.dark)
                .task { await model.start() }
        }
    }
}

/// Écran de départ selon l'état : accueil, chargement, erreur ou onglets.
struct RootView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            switch model.phase {
            case .starting:
                ProgressView()
            case .needsPlaylist:
                WelcomeView()
            case .loading(let message):
                VStack(spacing: 16) {
                    Image("Logo").resizable().scaledToFit().frame(maxWidth: 220)
                    ProgressView()
                    Text(message).foregroundStyle(.secondary)
                }
                .padding()
            case .failed(let message):
                FailureView(message: message)
            case .ready:
                MainTabView()
            }
        }
        .overlay(alignment: .bottom) { NoticeBanner() }
    }
}

/// Playlist impossible à charger au lancement.
struct FailureView: View {
    @EnvironmentObject private var model: AppModel
    let message: String
    @State private var editing = false

    var body: some View {
        VStack(spacing: 20) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 44)).foregroundStyle(.yellow)
            Text("Playlist indisponible").font(.title2.bold())
            Text(message).multilineTextAlignment(.center).foregroundStyle(.secondary)
            Button {
                Task { await model.retry() }
            } label: {
                Label("Réessayer", systemImage: "arrow.clockwise").frame(maxWidth: 260)
            }
            .buttonStyle(.borderedProminent)
            Button("Modifier la playlist") { editing = true }
            Button("Supprimer la playlist", role: .destructive) { model.removePlaylist() }
        }
        .padding(24)
        .sheet(isPresented: $editing) {
            NavigationStack { PlaylistFormView(existing: model.config) }
        }
    }
}

/// Message court en bas de l'écran, effacé après quelques secondes.
struct NoticeBanner: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        if let notice = model.notice {
            Text(notice)
                .font(.callout)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(.ultraThinMaterial, in: Capsule())
                .padding(.bottom, 70)
                .padding(.horizontal, 16)
                .transition(.move(edge: .bottom).combined(with: .opacity))
                .task(id: notice) {
                    try? await Task.sleep(nanoseconds: 5_000_000_000)
                    if model.notice == notice { withAnimation { model.notice = nil } }
                }
                .onTapGesture { model.notice = nil }
        }
    }
}

struct MainTabView: View {
    var body: some View {
        TabView {
            LiveView()
                .tabItem { Label("Direct", systemImage: "tv") }
            MoviesView()
                .tabItem { Label("Films", systemImage: "film") }
            SeriesView()
                .tabItem { Label("Séries", systemImage: "rectangle.stack") }
            GuideView()
                .tabItem { Label("Guide", systemImage: "calendar") }
            SettingsView()
                .tabItem { Label("Réglages", systemImage: "gearshape") }
        }
    }
}
