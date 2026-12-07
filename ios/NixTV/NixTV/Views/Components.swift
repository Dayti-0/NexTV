import NixCore
import SwiftUI

/// Logo d'une chaîne, ou ses initiales sur un fond coloré quand la playlist n'en donne pas.
struct ChannelLogo: View {
    let url: String?
    let name: String
    var size: CGFloat = 52

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10).fill(Color.white.opacity(0.08))
            if let url = url, let address = URL(string: url) {
                AsyncImage(url: address) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFit().padding(5)
                    default:
                        initials
                    }
                }
            } else {
                initials
            }
        }
        .frame(width: size * 1.35, height: size)
    }

    private var initials: some View {
        let words = name.split(separator: " ").prefix(2)
        let text = words.map { String($0.prefix(words.count == 1 ? 3 : 1)) }.joined().uppercased()
        return Text(text)
            .font(.system(size: size * 0.32, weight: .heavy, design: .rounded))
            .foregroundStyle(Palette.gradient(for: name))
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            .padding(4)
    }
}

/// Affiche d'un film ou d'une série (image de la playlist), sinon le titre sur un fond.
struct PosterView: View {
    let url: String?
    let title: String

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10).fill(Palette.gradient(for: title).opacity(0.35))
            Text(title)
                .font(.headline)
                .multilineTextAlignment(.center)
                .padding(8)
                .foregroundStyle(.white.opacity(0.9))
            if let url = url, let address = URL(string: url) {
                AsyncImage(url: address) { phase in
                    if case .success(let image) = phase {
                        image.resizable().scaledToFill()
                    }
                }
            }
        }
        .aspectRatio(2 / 3, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

/// Couleurs de NixTV (dégradé violet → bleu du logo).
enum Palette {
    static let accent = Color(red: 0.49, green: 0.30, blue: 1.0)
    static let gradients: [[Color]] = [
        [Color(red: 0.75, green: 0.2, blue: 1.0), Color(red: 0.2, green: 0.5, blue: 1.0)],
        [Color(red: 1.0, green: 0.45, blue: 0.3), Color(red: 0.9, green: 0.2, blue: 0.5)],
        [Color(red: 0.2, green: 0.8, blue: 0.6), Color(red: 0.1, green: 0.5, blue: 0.9)],
        [Color(red: 1.0, green: 0.75, blue: 0.2), Color(red: 1.0, green: 0.4, blue: 0.2)],
    ]

    /// Dégradé du logo, pour la catégorie choisie et les barres d'avancement.
    static let brand = LinearGradient(colors: [Color(red: 0.62, green: 0.2, blue: 1.0), Color(red: 0.15, green: 0.45, blue: 1.0)],
                                      startPoint: .leading, endPoint: .trailing)

    static func gradient(for text: String) -> LinearGradient {
        let index = text.unicodeScalars.reduce(0) { $0 + Int($1.value) } % gradients.count
        return LinearGradient(colors: gradients[index], startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

/// Mention de qualité (« FHD », « 4K »).
struct QualityBadge: View {
    let quality: StreamQuality?

    var body: some View {
        if let quality = quality {
            Text(quality.label)
                .font(.caption2.bold())
                .padding(.horizontal, 5)
                .padding(.vertical, 2)
                .background(RoundedRectangle(cornerRadius: 4).stroke(Color.secondary, lineWidth: 1))
                .foregroundStyle(.secondary)
        }
    }
}

/// Barre d'avancement fine (programme en cours, reprise).
struct ThinProgress: View {
    let value: Double

    var body: some View {
        GeometryReader { geometry in
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.15))
                Capsule().fill(Palette.brand).frame(width: max(0, min(1, value)) * geometry.size.width)
            }
        }
        .frame(height: 3)
    }
}

/// Rangée de catégories qui défile de côté ; « nil » : toutes.
struct CategoryBar: View {
    let categories: [String]
    @Binding var selection: String?
    var allLabel = "Toutes"

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    chip(allLabel, value: nil)
                    ForEach(categories, id: \.self) { category in
                        chip(category, value: category)
                    }
                }
                .padding(.horizontal)
                .padding(.vertical, 6)
            }
            .onAppear {
                if let selection = selection { proxy.scrollTo(selection, anchor: .center) }
            }
        }
    }

    private func chip(_ label: String, value: String?) -> some View {
        let selected = selection == value
        return Button {
            withAnimation(.easeInOut(duration: 0.15)) { selection = value }
        } label: {
            Text(label)
                .font(.subheadline.weight(selected ? .semibold : .regular))
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(
                    Capsule().fill(selected ? AnyShapeStyle(Palette.brand) : AnyShapeStyle(Color.white.opacity(0.1)))
                )
                .foregroundStyle(.white)
        }
        .buttonStyle(.plain)
        .id(value ?? "__all__")
    }
}

/// Heure « 20:45 ».
enum TimeText {
    private static let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "fr_FR")
        formatter.dateFormat = "HH:mm"
        return formatter
    }()

    private static let dayFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "fr_FR")
        formatter.dateFormat = "EEEE d MMMM"
        return formatter
    }()

    static func hour(_ millis: Int64) -> String { formatter.string(from: Date(timeIntervalSince1970: Double(millis) / 1000)) }

    static func day(_ date: Date) -> String { dayFormatter.string(from: date).capitalizedFirstLetter }

    /// Durée « 1 h 05 », « 42 min », « 12:34 » pour une position.
    static func position(_ millis: Int64) -> String {
        let total = max(0, millis / 1000)
        let hours = total / 3600, minutes = (total % 3600) / 60, seconds = total % 60
        return hours > 0 ? String(format: "%lld:%02lld:%02lld", hours, minutes, seconds) : String(format: "%lld:%02lld", minutes, seconds)
    }
}

extension String {
    var capitalizedFirstLetter: String { prefix(1).uppercased() + dropFirst() }
}

/// Vue vide (« aucune chaîne »).
struct EmptyState: View {
    let icon: String
    let title: String
    var message: String?

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: 40)).foregroundStyle(.secondary)
            Text(title).font(.headline)
            if let message = message {
                Text(message).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
