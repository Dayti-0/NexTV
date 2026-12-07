// swift-tools-version:5.9
// Logique de NixTV sans interface (playlists, rangement des chaînes, guide) : reprise en Swift du module
// Kotlin `core` de l'appli Android. Compile aussi sous Linux (tests lancés hors d'un Mac).
import PackageDescription

let package = Package(
    name: "NixCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [
        .library(name: "NixCore", targets: ["NixCore"]),
    ],
    targets: [
        .target(name: "NixCore"),
        .testTarget(name: "NixCoreTests", dependencies: ["NixCore"]),
    ]
)
