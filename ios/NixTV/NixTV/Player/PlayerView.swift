import NixCore
import SwiftUI
import UIKit

/// Lecteur plein écran : image, et par-dessus (touché) le nom, le programme, les commandes.
struct PlayerView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let request: PlaybackRequest

    var body: some View {
        PlayerScreen(player: PlayerModel(request: request, model: model)) { dismiss() }
    }
}

private struct PlayerScreen: View {
    @StateObject var player: PlayerModel
    let close: () -> Void
    @State private var controlsVisible = true
    @State private var hideTask: Task<Void, Never>?
    @State private var scrubbing: Double?

    init(player: PlayerModel, close: @escaping () -> Void) {
        _player = StateObject(wrappedValue: player)
        self.close = close
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            PlayerSurface(view: player.engineView).ignoresSafeArea()
            if player.status == .loading && player.errorMessage == nil {
                ProgressView().controlSize(.large).tint(.white)
            }
            if let error = player.errorMessage {
                errorPanel(error)
            } else if controlsVisible {
                controls.transition(.opacity)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { toggleControls() }
        .gesture(DragGesture(minimumDistance: 40).onEnded { value in
            // Glisser vers le haut ou le bas : chaîne suivante ou précédente.
            guard player.canZap, abs(value.translation.height) > abs(value.translation.width) else { return }
            player.zap(value.translation.height < 0 ? 1 : -1)
            showControls()
        })
        .statusBarHidden(!controlsVisible)
        .persistentSystemOverlays(.hidden)
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            player.start()
            scheduleHide()
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
            player.stop()
        }
        .accessibilityIdentifier("player")
    }

    // MARK: Commandes

    private var controls: some View {
        ZStack {
            LinearGradient(colors: [.black.opacity(0.75), .clear, .clear, .black.opacity(0.8)], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea()
                .allowsHitTesting(false)
            VStack {
                topBar
                Spacer()
                if player.isLive { liveBar } else { vodBar }
            }
            .padding(.vertical)
            // Marge de côté plus large : en paysage, les coins arrondis de l'écran coupaient le badge de qualité.
            .padding(.horizontal, 24)
            if player.canZap {
                HStack {
                    Spacer()
                    VStack(spacing: 28) {
                        roundButton("chevron.up", label: "Chaîne suivante") { player.zap(1); scheduleHide() }
                        roundButton("chevron.down", label: "Chaîne précédente") { player.zap(-1); scheduleHide() }
                    }
                    .padding(.trailing, 16)
                }
            } else if !player.isLive {
                HStack(spacing: 44) {
                    roundButton("gobackward.10", label: "Reculer de 10 secondes") { player.seek(by: -10); scheduleHide() }
                    roundButton(player.paused ? "play.fill" : "pause.fill", label: player.paused ? "Lecture" : "Pause", size: 64) {
                        player.togglePause(); scheduleHide()
                    }
                    roundButton("goforward.30", label: "Avancer de 30 secondes") { player.seek(by: 30); scheduleHide() }
                }
            }
        }
        .foregroundStyle(.white)
    }

    private var topBar: some View {
        HStack(alignment: .top, spacing: 12) {
            Button(action: close) {
                Image(systemName: "xmark")
                    .font(.title3.bold())
                    .frame(width: 44, height: 44)
                    .background(.ultraThinMaterial, in: Circle())
            }
            .accessibilityLabel("Fermer")
            .accessibilityIdentifier("closePlayer")
            if let channel = player.liveChannel {
                ChannelLogo(url: channel.logoUrl, name: channel.name, size: 34)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(player.title).font(.headline).lineLimit(1)
                if let subtitle = player.subtitle, !subtitle.isEmpty {
                    Text(subtitle).font(.subheadline).foregroundStyle(.white.opacity(0.8)).lineLimit(2)
                }
            }
            Spacer()
            if player.isLive, player.versions.count > 1 { qualityMenu }
            if let attempt = player.current {
                VStack(alignment: .trailing, spacing: 2) {
                    QualityBadge(quality: attempt.version.quality)
                    Text(attempt.engine == .vlc ? "VLC" : "Apple").font(.caption2).foregroundStyle(.white.opacity(0.6))
                }
            }
        }
    }

    private var qualityMenu: some View {
        Menu {
            Button {
                player.automaticQuality()
            } label: {
                Label("Automatique", systemImage: player.lockedVersion == nil ? "checkmark" : "")
            }
            ForEach(player.versions, id: \.position) { version in
                Button {
                    player.choose(version)
                } label: {
                    Label(version.quality?.label ?? "Qualité inconnue", systemImage: player.lockedVersion == version ? "checkmark" : "")
                }
            }
        } label: {
            Image(systemName: "slider.horizontal.3")
                .font(.title3)
                .frame(width: 44, height: 44)
                .background(.ultraThinMaterial, in: Circle())
        }
        .accessibilityLabel("Qualité")
    }

    private var liveBar: some View {
        HStack {
            Label("En direct", systemImage: "dot.radiowaves.left.and.right")
                .font(.caption.bold())
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Color.red.opacity(0.85), in: Capsule())
            Spacer()
            if player.canZap {
                Text("Glissez vers le haut ou le bas pour changer de chaîne")
                    .font(.caption)
                    .foregroundStyle(.white.opacity(0.7))
            }
        }
    }

    private var vodBar: some View {
        VStack(spacing: 6) {
            if player.durationMillis > 0 {
                Slider(
                    value: Binding(
                        get: { scrubbing ?? Double(player.positionMillis) / Double(max(1, player.durationMillis)) },
                        set: { scrubbing = $0 }
                    ),
                    in: 0...1,
                    onEditingChanged: { editing in
                        if !editing, let value = scrubbing {
                            player.seek(toFraction: value)
                            scrubbing = nil
                        }
                        scheduleHide()
                    }
                )
                .tint(Palette.accent)
                HStack {
                    Text(TimeText.position(scrubbing.map { Int64($0 * Double(player.durationMillis)) } ?? player.positionMillis))
                    Spacer()
                    Text("-" + TimeText.position(max(0, player.durationMillis - player.positionMillis)))
                }
                .font(.caption.monospacedDigit())
            }
            if let next = player.nextEpisode {
                HStack {
                    Spacer()
                    Button {
                        player.playNextEpisode()
                    } label: {
                        Label("Épisode suivant\(next.number.map { " (\($0))" } ?? "")", systemImage: "forward.end.fill")
                            .font(.subheadline.bold())
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(.ultraThinMaterial, in: Capsule())
                    }
                }
            }
        }
    }

    private func errorPanel(_ message: String) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 40)).foregroundStyle(.yellow)
            Text(player.title).font(.headline)
            Text(message).multilineTextAlignment(.center).foregroundStyle(.white.opacity(0.85))
            HStack(spacing: 16) {
                Button("Réessayer") { player.retry() }.buttonStyle(.borderedProminent)
                if player.canZap { Button("Chaîne suivante") { player.zap(1) }.buttonStyle(.bordered) }
                Button("Fermer", action: close).buttonStyle(.bordered)
            }
        }
        .padding(28)
        .foregroundStyle(.white)
    }

    private func roundButton(_ icon: String, label: String, size: CGFloat = 52, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: size * 0.42, weight: .bold))
                .frame(width: size, height: size)
                .background(.ultraThinMaterial, in: Circle())
        }
        .accessibilityLabel(label)
    }

    private func toggleControls() {
        if controlsVisible {
            withAnimation { controlsVisible = false }
        } else {
            showControls()
        }
    }

    private func showControls() {
        withAnimation { controlsVisible = true }
        scheduleHide()
    }

    private func scheduleHide() {
        hideTask?.cancel()
        hideTask = Task {
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            guard !Task.isCancelled, scrubbing == nil, player.status == .playing else { return }
            withAnimation { controlsVisible = false }
        }
    }
}

/// Place la vue du lecteur (AVPlayer ou VLC) dans l'écran ; changée quand le lecteur change.
struct PlayerSurface: UIViewRepresentable {
    let view: UIView?

    func makeUIView(context: Context) -> UIView {
        let container = UIView()
        container.backgroundColor = .black
        return container
    }

    func updateUIView(_ container: UIView, context: Context) {
        guard container.subviews.first !== view else { return }
        container.subviews.forEach { $0.removeFromSuperview() }
        guard let view = view else { return }
        view.frame = container.bounds
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        container.addSubview(view)
    }
}
