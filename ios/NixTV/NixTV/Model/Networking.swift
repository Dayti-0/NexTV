import Foundation
import NixCore

/// Erreur expliquée simplement à l'utilisateur.
struct UserFacingError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}

/// Téléchargements de l'appli : playlist et guides. L'appli se présente comme sur la télé (« NixTV/1.0 »).
enum Network {
    static let userAgent = "NixTV/1.0"

    static let session: URLSession = {
        let configuration = URLSessionConfiguration.default
        configuration.timeoutIntervalForRequest = 45
        configuration.timeoutIntervalForResource = 15 * 60
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.httpAdditionalHeaders = ["User-Agent": userAgent]
        return URLSession(configuration: configuration)
    }()

    /// Playlist téléchargée et lue (texte UTF-8, sinon Latin-1 ; gzip reconnu à son contenu).
    static func loadPlaylist(_ config: PlaylistConfig) async throws -> LoadedPlaylist {
        guard let address = config.playlistUrl, let url = URL(string: address), url.scheme != nil else {
            throw UserFacingError(message: "L'adresse de la playlist n'est pas valide.")
        }
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            throw describe(error)
        }
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            throw describe(status: http.statusCode)
        }
        let text = try decodeText(data)
        let base = response.url?.absoluteString ?? address
        do {
            return try await Task.detached(priority: .userInitiated) {
                try PlaylistBuilder.build(text: text, baseUrl: base)
            }.value
        } catch let error as PlaylistError {
            throw describe(error)
        }
    }

    static func decodeText(_ data: Data) throws -> String {
        var bytes = data
        if bytes.count > 2 && bytes[bytes.startIndex] == 0x1f && bytes[bytes.startIndex + 1] == 0x8b {
            let source = Storage.temporary.appendingPathComponent("playlist.gz")
            let target = Storage.temporary.appendingPathComponent("playlist.m3u")
            try bytes.write(to: source)
            defer {
                Storage.remove(source)
                Storage.remove(target)
            }
            try Gunzip.decompress(source, to: target)
            bytes = try Data(contentsOf: target)
        }
        if let text = String(data: bytes, encoding: .utf8) { return text }
        if let text = String(data: bytes, encoding: .isoLatin1) { return text }
        throw UserFacingError(message: "Le contenu reçu n'est pas une playlist.")
    }

    /// Fichier téléchargé dans le dossier temporaire de l'appli (décompressé s'il est en gzip).
    static func downloadFile(_ url: URL, name: String) async throws -> URL {
        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let (temporary, response) = try await session.download(for: request)
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            try? FileManager.default.removeItem(at: temporary)
            throw describe(status: http.statusCode)
        }
        let downloaded = Storage.temporary.appendingPathComponent(name + ".download")
        Storage.remove(downloaded)
        try FileManager.default.moveItem(at: temporary, to: downloaded)
        if Gunzip.isGzip(downloaded) {
            let plain = Storage.temporary.appendingPathComponent(name + ".xml")
            Storage.remove(plain)
            defer { Storage.remove(downloaded) }
            try Gunzip.decompress(downloaded, to: plain)
            return plain
        }
        return downloaded
    }

    static func describe(_ error: Error) -> UserFacingError {
        if let error = error as? UserFacingError { return error }
        if let error = error as? URLError {
            switch error.code {
            case .notConnectedToInternet, .networkConnectionLost, .dataNotAllowed:
                return UserFacingError(message: "Pas de connexion à Internet.")
            case .timedOut:
                return UserFacingError(message: "Le serveur met trop de temps à répondre. Réessayez dans un moment.")
            case .cannotFindHost, .dnsLookupFailed:
                return UserFacingError(message: "Serveur introuvable : vérifiez l'adresse.")
            case .cannotConnectToHost:
                return UserFacingError(message: "Le serveur ne répond pas.")
            case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasBadDate:
                return UserFacingError(message: "Connexion sécurisée impossible avec ce serveur.")
            default:
                return UserFacingError(message: "Erreur réseau (\(error.code.rawValue)).")
            }
        }
        return UserFacingError(message: error.localizedDescription)
    }

    static func describe(status: Int) -> UserFacingError {
        switch status {
        case 401, 403:
            return UserFacingError(message: "Le serveur refuse l'accès (code \(status)) : vérifiez l'identifiant, le mot de passe et la date de fin de l'abonnement.")
        case 404:
            return UserFacingError(message: "Playlist introuvable sur ce serveur (code 404).")
        case 511:
            return UserFacingError(message: "Le fournisseur refuse cette connexion (code 511).")
        case 500...599:
            return UserFacingError(message: "Le serveur du fournisseur est en panne (code \(status)). Réessayez plus tard.")
        default:
            return UserFacingError(message: "Le serveur a répondu par une erreur (code \(status)).")
        }
    }

    static func describe(_ error: PlaylistError) -> UserFacingError {
        switch error {
        case .empty: return UserFacingError(message: "Le serveur a envoyé une playlist vide.")
        case .htmlInsteadOfPlaylist: return UserFacingError(message: "Le serveur a renvoyé une page web au lieu de la playlist (abonnement expiré ou adresse fausse ?).")
        case .notAPlaylist: return UserFacingError(message: "Le contenu reçu n'est pas une playlist.")
        case .noChannels: return UserFacingError(message: "La playlist ne contient aucune chaîne.")
        }
    }
}
