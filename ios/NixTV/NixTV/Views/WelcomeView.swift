import NixCore
import SwiftUI

/// Premier lancement : ajouter la playlist de l'abonnement.
struct WelcomeView: View {
    @State private var adding = false

    var body: some View {
        VStack(spacing: 28) {
            Spacer()
            Image("Logo").resizable().scaledToFit().frame(maxWidth: 260)
            Text("Vos chaînes, films et séries,\nrangés comme sur la télé.")
                .font(.title3)
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            Spacer()
            Button {
                adding = true
            } label: {
                Label("Ajouter mon abonnement", systemImage: "plus.circle.fill")
                    .font(.headline)
                    .frame(maxWidth: 320)
                    .padding(.vertical, 6)
            }
            .buttonStyle(.borderedProminent)
            .accessibilityIdentifier("addPlaylist")
            Text("Il vous faut l'adresse M3U de l'abonnement,\nou le serveur, l'identifiant et le mot de passe.")
                .font(.footnote)
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            Spacer().frame(height: 30)
        }
        .padding(24)
        .sheet(isPresented: $adding) {
            NavigationStack { PlaylistFormView(existing: nil) }
        }
    }
}

/// Ajout ou modification de la playlist : lien M3U, ou compte Xtream.
struct PlaylistFormView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss

    let existing: PlaylistConfig?
    @State private var kind: PlaylistConfig.Kind = .xtream
    @State private var name = "Mon abonnement"
    @State private var url = ""
    @State private var server = ""
    @State private var username = ""
    @State private var password = ""
    @State private var saving = false
    @State private var error: String?

    var body: some View {
        Form {
            Section {
                Picker("Type", selection: $kind) {
                    Text("Serveur et identifiants").tag(PlaylistConfig.Kind.xtream)
                    Text("Lien M3U").tag(PlaylistConfig.Kind.m3u)
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("playlistKind")
            } footer: {
                Text(kind == .xtream
                     ? "Le serveur (par exemple « http://exemple.com:8080 »), l'identifiant et le mot de passe donnés par le fournisseur."
                     : "Le lien complet de la playlist, tel que donné par le fournisseur.")
            }

            Section("Nom") {
                TextField("Nom", text: $name)
            }

            if kind == .m3u {
                Section("Lien de la playlist") {
                    TextField("http://…", text: $url, axis: .vertical)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityIdentifier("playlistUrl")
                }
            } else {
                Section("Compte") {
                    TextField("Serveur", text: $server)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityIdentifier("server")
                    TextField("Identifiant", text: $username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .accessibilityIdentifier("username")
                    SecureField("Mot de passe", text: $password)
                        .accessibilityIdentifier("password")
                }
            }

            if let error = error {
                Section {
                    Label(error, systemImage: "exclamationmark.triangle").foregroundStyle(.orange)
                }
            }

            Section {
                Button {
                    save()
                } label: {
                    HStack {
                        Spacer()
                        if saving { ProgressView().padding(.trailing, 8) }
                        Text(saving ? "Chargement…" : "Enregistrer").bold()
                        Spacer()
                    }
                }
                .disabled(saving || !valid)
                .accessibilityIdentifier("savePlaylist")
            } footer: {
                Text("Les identifiants restent sur ce téléphone, dans le trousseau d'iOS (chiffré).")
            }
        }
        .navigationTitle(existing == nil ? "Ajouter l'abonnement" : "Modifier l'abonnement")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Annuler") { dismiss() } }
        }
        .onAppear(perform: fill)
    }

    private var valid: Bool {
        switch kind {
        case .m3u:
            let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.lowercased().hasPrefix("http") && URL(string: trimmed) != nil
        case .xtream:
            return XtreamAccount.serverUrl(server) != nil && !username.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty
        }
    }

    private func fill() {
        guard let existing = existing else { return }
        kind = existing.kind
        name = existing.name
        url = existing.url
        server = existing.server
        username = existing.username
        password = existing.password
    }

    private func save() {
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Mon abonnement" : name
        var config: PlaylistConfig
        switch kind {
        case .m3u:
            let link = url.trimmingCharacters(in: .whitespacesAndNewlines)
            // Lien Xtream collé : gardé comme compte (guide du fournisseur compris).
            if let account = XtreamAccount.parse(link) {
                config = .xtream(name: trimmedName, server: account.server, username: account.username, password: account.password)
            } else {
                config = .m3u(name: trimmedName, url: link)
            }
        case .xtream:
            config = .xtream(name: trimmedName, server: server.trimmingCharacters(in: .whitespacesAndNewlines),
                             username: username.trimmingCharacters(in: .whitespaces), password: password)
        }
        saving = true
        error = nil
        Task {
            let ok = await model.save(config)
            saving = false
            if ok {
                dismiss()
            } else {
                error = model.notice ?? "Chargement impossible."
                model.notice = nil
            }
        }
    }
}
