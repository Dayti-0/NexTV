import Foundation
import NixCore
import Security

/// Playlist de l'utilisateur : adresse M3U, ou compte Xtream (serveur, identifiant, mot de passe).
/// Gardée dans le trousseau d'iOS (chiffré, jamais dans les sauvegardes en clair) : l'adresse contient les identifiants.
struct PlaylistConfig: Codable, Equatable {
    enum Kind: String, Codable {
        case m3u
        case xtream
    }

    var kind: Kind
    var name: String
    /// Adresse de la playlist M3U (`kind == .m3u`).
    var url: String
    var server: String
    var username: String
    var password: String

    static func m3u(name: String, url: String) -> PlaylistConfig {
        PlaylistConfig(kind: .m3u, name: name, url: url, server: "", username: "", password: "")
    }

    static func xtream(name: String, server: String, username: String, password: String) -> PlaylistConfig {
        PlaylistConfig(kind: .xtream, name: name, url: "", server: server, username: username, password: password)
    }

    /// Compte Xtream : celui saisi, ou celui que révèle un lien `get.php` collé comme adresse M3U.
    var xtreamAccount: XtreamAccount? {
        switch kind {
        case .xtream: return XtreamAccount(server: server, username: username, password: password)
        case .m3u: return XtreamAccount.parse(url)
        }
    }

    /// Adresse à télécharger.
    var playlistUrl: String? {
        switch kind {
        case .m3u: return url.trimmingCharacters(in: .whitespacesAndNewlines)
        case .xtream: return xtreamAccount?.playlistUrl()
        }
    }

    /// Guide du fournisseur (`xmltv.php`), pour un compte Xtream.
    var providerGuideUrl: String? { xtreamAccount?.xmltvUrl() }

    /// Serveur sans identifiants, pour l'affichage.
    var displayServer: String {
        if let account = xtreamAccount, let root = XtreamAccount.serverUrl(account.server) {
            return URL(string: root)?.host ?? root
        }
        return URL(string: url)?.host ?? "—"
    }
}

/// Trousseau d'iOS : un seul élément, la playlist enregistrée.
enum Keychain {
    private static let service = "tv.nextv.ios.playlist"
    private static let account = "playlist"

    static func load() -> PlaylistConfig? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(PlaylistConfig.self, from: data)
    }

    @discardableResult
    static func save(_ config: PlaylistConfig) -> Bool {
        guard let data = try? JSONEncoder().encode(config) else { return false }
        delete()
        let item: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: data,
            // Lisible après le premier déverrouillage (actualisation en arrière-plan), jamais copié sur un autre appareil.
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    static func delete() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }
}
