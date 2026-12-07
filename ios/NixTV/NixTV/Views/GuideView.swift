import NixCore
import SwiftUI

/// Guide TV en grille simple : une ligne par chaîne, les programmes sur une frise horaire qui défile de côté.
struct GuideView: View {
    @EnvironmentObject private var model: AppModel
    @State private var category: String?
    @State private var selected: GuideSelection?
    @State private var playing: PlaybackRequest?
    @State private var chosenDefault = false

    private let pointsPerMinute: CGFloat = 4
    private let rowHeight: CGFloat = 62
    private let channelWidth: CGFloat = 96
    private let rulerHeight: CGFloat = 28
    private let maxRows = 150

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                CategoryBar(categories: categories, selection: $category)
                if let status = model.guideStatus {
                    HStack(spacing: 8) {
                        if model.guideLoading { ProgressView().controlSize(.small) }
                        Text(status).font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 4)
                }
                if rows.isEmpty {
                    EmptyState(
                        icon: "calendar",
                        title: model.guideLoading ? "Guide en cours de chargement" : "Pas de programme",
                        message: model.guideLoading ? "Le premier chargement prend une à deux minutes." : "Aucune chaîne de cette catégorie n'a de programme dans le guide."
                    )
                } else {
                    grid
                }
            }
            .navigationTitle("Guide TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button {
                        model.refreshGuide(force: true)
                    } label: {
                        Image(systemName: "arrow.clockwise")
                    }
                    .disabled(model.guideLoading || model.demo)
                    .accessibilityLabel("Actualiser le guide")
                }
            }
            .onAppear {
                if !chosenDefault {
                    chosenDefault = true
                    category = categories.first
                }
            }
        }
        .sheet(item: $selected) { selection in
            ProgrammeSheet(selection: selection) {
                selected = nil
                playing = .live(selection.channel, list: rows)
            }
            .presentationDetents([.medium, .large])
        }
        .fullScreenCover(item: $playing) { request in
            PlayerView(request: request)
        }
    }

    /// Catégories qui ont au moins une chaîne avec des programmes.
    private var categories: [String] {
        let withGuide = Set(model.library.channels.filter { model.guide.epgId(for: $0) != nil }.map(\.category))
        return model.library.channelCategories.map(\.name).filter { withGuide.contains($0) }
    }

    private var rows: [LiveChannel] {
        let all = model.library.channels.filter { model.guide.epgId(for: $0) != nil }
        let filtered = category.map { name in all.filter { $0.category == name } } ?? all
        return Array(filtered.prefix(maxRows))
    }

    private var windowStart: Int64 {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let halfHour: Int64 = 30 * 60_000
        return now - now % halfHour
    }

    /// 12 heures à partir de la demi-heure en cours.
    private var slotCount: Int { 24 }

    private var grid: some View {
        let start = windowStart
        let end = start + Int64(slotCount) * 30 * 60_000
        let width = CGFloat(slotCount * 30) * pointsPerMinute
        return ScrollView(.vertical) {
            HStack(alignment: .top, spacing: 0) {
                VStack(spacing: 0) {
                    Color.clear.frame(height: rulerHeight)
                    ForEach(rows) { channel in
                        VStack(spacing: 2) {
                            ChannelLogo(url: channel.logoUrl, name: channel.name, size: 26)
                            Text(channel.name).font(.caption2).lineLimit(1).foregroundStyle(.secondary)
                        }
                        .frame(width: channelWidth, height: rowHeight)
                        .background(Color.black)
                        .overlay(alignment: .bottom) { Divider() }
                    }
                }
                .frame(width: channelWidth)
                ScrollViewReader { proxy in
                    ScrollView(.horizontal, showsIndicators: false) {
                        VStack(alignment: .leading, spacing: 0) {
                            HStack(spacing: 0) {
                                ForEach(0..<slotCount, id: \.self) { slot in
                                    Text(TimeText.hour(start + Int64(slot) * 30 * 60_000))
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                        .frame(width: 30 * pointsPerMinute, height: rulerHeight, alignment: .leading)
                                        .padding(.leading, 4)
                                        .id(slot)
                                }
                            }
                            ForEach(rows) { channel in
                                row(channel, start: start, end: end, width: width)
                            }
                        }
                        .overlay(alignment: .topLeading) { nowLine(start: start) }
                    }
                    .onAppear { proxy.scrollTo(0, anchor: .leading) }
                }
            }
        }
    }

    private func row(_ channel: LiveChannel, start: Int64, end: Int64, width: CGFloat) -> some View {
        let programmes = model.guide.programmes(for: channel, from: start, to: end)
        return ZStack(alignment: .topLeading) {
            Color.clear.frame(width: width, height: rowHeight)
            ForEach(programmes, id: \.startMillis) { programme in
                let from = max(programme.startMillis, start)
                let to = min(programme.stopMillis, end)
                let x = CGFloat(from - start) / 60_000 * pointsPerMinute
                let w = max(2, CGFloat(to - from) / 60_000 * pointsPerMinute - 2)
                Button {
                    selected = GuideSelection(channel: channel, programme: programme)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(programme.title).font(.caption.bold()).lineLimit(1)
                        Text("\(TimeText.hour(programme.startMillis)) – \(TimeText.hour(programme.stopMillis))")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 6)
                    .frame(width: w, height: rowHeight - 6, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 6).fill(isNow(programme) ? Palette.accent.opacity(0.35) : Color.white.opacity(0.08)))
                }
                .buttonStyle(.plain)
                .offset(x: x, y: 3)
            }
        }
        .frame(width: width, height: rowHeight, alignment: .topLeading)
        .overlay(alignment: .bottom) { Divider() }
    }

    private func isNow(_ programme: Programme) -> Bool {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        return programme.startMillis <= now && programme.stopMillis > now
    }

    private func nowLine(start: Int64) -> some View {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let x = CGFloat(now - start) / 60_000 * pointsPerMinute
        return Rectangle()
            .fill(Color.red)
            .frame(width: 2)
            .frame(maxHeight: .infinity)
            .offset(x: x)
            .allowsHitTesting(false)
    }
}

struct GuideSelection: Identifiable {
    let channel: LiveChannel
    let programme: Programme
    var id: String { "\(channel.id)|\(programme.startMillis)" }
}

/// Fiche d'un programme du guide.
struct ProgrammeSheet: View {
    let selection: GuideSelection
    let watch: () -> Void

    var body: some View {
        let programme = selection.programme
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 12) {
                    ChannelLogo(url: selection.channel.logoUrl, name: selection.channel.name, size: 36)
                    VStack(alignment: .leading) {
                        Text(selection.channel.name).font(.subheadline.bold())
                        Text("\(TimeText.hour(programme.startMillis)) – \(TimeText.hour(programme.stopMillis))").font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                Text(programme.title).font(.title2.bold())
                if let subtitle = programme.subtitle { Text(subtitle).font(.headline).foregroundStyle(.secondary) }
                if let category = programme.category {
                    Text([category, programme.year.map(String.init)].compactMap { $0 }.joined(separator: " · "))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                if let description = programme.description { Text(description).font(.body) }
                Button(action: watch) {
                    Label("Regarder \(selection.channel.name)", systemImage: "play.fill").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .padding(.top, 8)
            }
            .padding(20)
        }
    }
}
