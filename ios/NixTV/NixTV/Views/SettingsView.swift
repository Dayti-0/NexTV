import NixCore
import SwiftUI

/// Réglages : abonnement, guide, affichage des chaînes, lecteur.
struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var settings: Settings
    @State private var editing = false
    @State private var confirmDelete = false
    @State private var refreshing = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Abonnement") {
                    if let config = model.config {
                        LabeledContent("Nom", value: config.name)
                        LabeledContent("Type", value: config.kind == .xtream ? "Serveur et identifiants" : "Lien M3U")
                        LabeledContent("Serveur", value: config.displayServer)
                    }
                    LabeledContent("Chaînes", value: "\(model.library.channels.count)")
                    LabeledContent("Films", value: "\(model.library.movies.count)")
                    LabeledContent("Séries", value: "\(model.library.series.count)")
                    if let loadedAt = model.loadedAt {
                        LabeledContent("Mise à jour", value: loadedAt.formatted(date: .abbreviated, time: .shortened))
                    }
                    Button {
                        refreshing = true
                        Task {
                            await model.refresh()
                            refreshing = false
                        }
                    } label: {
                        HStack {
                            Label("Actualiser la playlist", systemImage: "arrow.clockwise")
                            if refreshing { Spacer(); ProgressView() }
                        }
                    }
                    .disabled(refreshing || model.demo)
                    Button { editing = true } label: { Label("Modifier l'abonnement", systemImage: "pencil") }
                    Button(role: .destructive) { confirmDelete = true } label: { Label("Supprimer l'abonnement", systemImage: "trash") }
                }

                Section {
                    LabeledContent("Programmes", value: "\(model.guide.programmeCount)")
                    if model.guide.updatedAtMillis > 0 {
                        LabeledContent("Mise à jour", value: Date(timeIntervalSince1970: Double(model.guide.updatedAtMillis) / 1000)
                            .formatted(date: .abbreviated, time: .shortened))
                    }
                    if let status = model.guideStatus { Text(status).font(.footnote).foregroundStyle(.secondary) }
                    Button {
                        model.refreshGuide(force: true)
                    } label: {
                        Label("Actualiser le guide", systemImage: "calendar.badge.clock")
                    }
                    .disabled(model.guideLoading || model.demo)
                } header: {
                    Text("Guide TV")
                } footer: {
                    Text("Le guide vient de xmltvfr.fr et des guides gratuits (Pluto TV, Plex, Samsung TV Plus…), comme sur la télé. Il se met à jour tout seul deux fois par jour.")
                }

                Section {
                    Toggle("Rassembler les chaînes", isOn: $settings.mergeChannels)
                    Toggle("Contenus français seulement", isOn: $settings.frenchOnly)
                    if !model.library.regions.isEmpty {
                        Picker("Région de France 3", selection: $settings.franceRegion) {
                            Text("Aucune").tag(String?.none)
                            ForEach(model.library.regions, id: \.key) { region in
                                Text(region.label).tag(String?.some(region.key))
                            }
                        }
                    }
                } header: {
                    Text("Affichage")
                } footer: {
                    Text("« Rassembler les chaînes » range les chaînes par thème (TNT, cinéma, sport…) avec leur vrai nom, comme sur la télé.")
                }

                Section {
                    Toggle("Autoriser la 4K", isOn: $settings.allowUhd)
                    Picker("Lecteur", selection: $settings.engine) {
                        ForEach(EngineChoice.allCases) { Text($0.label).tag($0) }
                    }
                } header: {
                    Text("Lecture")
                } footer: {
                    Text("La qualité est choisie toute seule : la meilleure d'abord, puis une qualité plus basse si la chaîne ne s'ouvre pas. « Automatique » utilise le lecteur d'Apple pour les flux qu'il sait lire et VLC pour les autres.")
                }

                Section("À propos") {
                    LabeledContent("Version", value: appVersion)
                    Text("NixTV pour iPhone, première version. Le foot, le MMA, les radios, la baisse du son des pubs et les télés reliées viendront ensuite.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Réglages")
            .onChange(of: settings.mergeChannels) { _ in model.rebuildLibrary() }
            .onChange(of: settings.frenchOnly) { _ in model.rebuildLibrary() }
            .onChange(of: settings.franceRegion) { _ in model.rebuildLibrary() }
            .sheet(isPresented: $editing) {
                NavigationStack { PlaylistFormView(existing: model.config) }
            }
            .confirmationDialog("Supprimer l'abonnement de ce téléphone ?", isPresented: $confirmDelete, titleVisibility: .visible) {
                Button("Supprimer", role: .destructive) { model.removePlaylist() }
            } message: {
                Text("La playlist, le guide et les identifiants seront effacés de l'iPhone.")
            }
        }
    }

    private var appVersion: String {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        return "\(version) (\(build))"
    }
}
