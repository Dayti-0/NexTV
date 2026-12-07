# NixTV pour iPhone

Appli native SwiftUI, à côté de l'appli Android (rien n'y est partagé ni modifié).

- `NixCore/` : paquet Swift sans interface, reprise en Swift de la logique du module Kotlin `core` utile à l'iPhone
  (lecture M3U et Xtream, `QualityParser`, `LiveVariants`, `FranceRegions`, `ChannelLineup`, `ContentClassifier`,
  `VodCategories`, `ChannelNames`, `EpgImporter`, lecture XMLTV), avec les tests Kotlin portés en tests Swift (mêmes
  entrées, mêmes résultats). Se compile et se teste aussi sous Linux (`swift test`).
- `NixTV/` : l'appli (écrans SwiftUI, lecteur, trousseau). Projet Xcode fabriqué par XcodeGen (`project.yml`), lecteur
  VLC par CocoaPods (`Podfile`, MobileVLCKit).
- Fabrication : workflow `.github/workflows/ios.yml` sur les machines macOS de GitHub (pas besoin de Mac).
- Installation sur l'iPhone sans Mac ni compte payant : `INSTALLER.md` (Sideloadly). TestFlight, plus tard :
  `TESTFLIGHT.md`.

## Première version (0.1.0)

- Abonnement : lien M3U, ou serveur + identifiant + mot de passe (Xtream) ; gardé dans le trousseau d'iOS ; un lien
  `get.php` collé est reconnu comme un compte Xtream.
- Chaînes rangées comme sur la télé : versions d'une chaîne rassemblées (qualités, double audio, écritures différentes),
  catégories par thème (TNT, Canal+, cinéma…), noms propres, une seule édition régionale de France 3 (réglage), séparateurs
  de la playlist masqués, « Contenus français seulement ».
- Favoris (appui long ou balayage sur une chaîne), recherche sans accents ni majuscules.
- Guide : programme en cours (avec son avancement) et suivant dans la liste, grille simple par catégorie, fiche du
  programme. Mêmes sources et même ordre que sur la télé (xmltvfr.fr, Pluto TV, Plex, Samsung TV Plus, epgshare01, guide
  du fournisseur), 6 h passées et 3 jours à venir, retéléchargé toutes les 12 h.
- Lecture : direct, films, séries. VLC pour les flux que le lecteur d'Apple ne lit pas (MPEG-TS des abonnements, MKV),
  lecteur d'Apple pour le HLS ; qualité automatique (la meilleure sans la 4K, sauf réglage ; version suivante si rien
  après 15 s ou en erreur, puis l'autre lecteur) ; qualité qui a fonctionné retenue une heure ; choix à la main.
  Zapping (glisser haut / bas, ou flèches). Reprise des films et épisodes là où on s'était arrêté, épisode suivant.
- Portrait et paysage.

## Suite prévue

Dans l'ordre où elles semblent les plus utiles :

1. **Retours de l'iPhone** : défauts vus en vrai (lecture des flux de l'abonnement, temps de chargement d'une grosse
   playlist, guide).
2. **Image dans l'image** (PiP) et **AirPlay** vers la télé ; son en arrière-plan.
3. **Fiches TMDB** des films et séries (affiche, résumé, note) : clé TMDB par secret CI (`NEXTV_TMDB_API_KEY`), comme
   Android.
4. **Foot** (matchs du jour et leurs chaînes, scores ESPN / football-data.org) et **MMA** (UFC, PFL, ARES…).
5. **Radios** (Web radios, morceau en cours, animations).
6. **Baisse du son des pubs** (repères SCTE du flux, puis jonctions et logo : `AdVolumeGuard`), plus lourd à porter.
7. **Télés reliées** (favoris et reprises partagés avec les télés) et **configuration à distance** (code à 6 chiffres).
8. **King / Iron** : serveurs intégrés et serveurs du moment (`ProviderHosts`), secrets CI comme sur Android.
9. Replay (catchup Xtream), « Déjà vu », versions des films (choix de la langue retenu), contrôle parental.
10. TestFlight quand le compte développeur sera pris (`TESTFLIGHT.md`).

## Fabriquer ici (Linux) ou sur la CI

```
cd ios/NixCore && swift test        # logique, n'importe où (Swift 6 pour Linux)
```

Sur la CI (macOS) : `xcodegen generate && pod install`, puis `xcodebuild test` (simulateur, captures dans l'artefact
« captures-iphone ») et `xcodebuild archive` sans signature (artefact « NixTV-iPhone », et pré-version GitHub
« ios-essai » depuis `main`). GitHub manque parfois de machines macOS : la tâche est alors annulée sans avoir démarré
(« capacity constraints ») ; la relancer depuis l'onglet Actions (« Re-run jobs ») ou par un nouvel envoi.
