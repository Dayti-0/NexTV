# NixTV — notes pour Claude

Application IPTV Android en Kotlin / Jetpack Compose (Media3). Elle s'appelait NexTV et le code garde ce nom
(`tv.nextv.*`). Deux modules :
- `core` : Kotlin JVM, sans Android (playlists, guide, foot, qualité, réseau) ;
- `app` : l'application Android (écrans Compose, lecteur, base Room).

## Échanges avec l'utilisateur

- Il écrit en français, souvent avec des photos de l'écran : une Fire TV, une télé Sony, et une box Raspberry Pi 5
  sous LineageOS (KonstaKANG, Android 15) branchée sur le moniteur ASUS (une photo de l'écran ASUS, c'est la box).
  Depuis le 9/12/2026, aussi une télé Tokai (logo sous l'écran ; applis ATLASPRO ONTV, KING365TV installées).
  Sur la télé Sony, c'est une Fire TV de première génération, peu puissante (environ 1 Go de mémoire) qui tourne ;
  il a aussi une Fire TV 4K, peu puissante elle aussi : les deux servent d'essai en conditions réelles.
  Demander sur quel appareil est prise une autre photo avant d'en tirer une cause propre à un modèle. Répondre en français, simplement, sans jargon.
- Les tests sur l'appareil sont faits par lui : dire clairement ce qui a été vérifié ici (tests, captures) et ce
  qui reste à voir sur la télé.
- Relais Raspberry Pi 4 (28/11 → 1/12/2026) : **arrêté le 1/12/2026**. L'utilisateur part pour la saison et emporte le Pi :
  plus de session sur le Pi, plus d'ADB vers les télés, plus d'analyse des pubs automatique (tâches programmées, crontab du
  Pi, scripts `tools/pi/`, enregistreur RMC, commande `nixtv_analyse` de l'appli : tout retiré en 3.0.19, à sa demande).
  Ne pas le relancer ni proposer de session sur le Pi sans qu'il le demande. Rien n'est désinstallé ni effacé sur les
  télés sans son accord ; ne jamais écrire les adresses de son réseau dans le dépôt. Appareils relevés alors : Fire TV
  Stick Lite (`AFTSS`, Android 9, 922 Mo, ~240 Mo libres) ; box Pi 5 : H.264 décodé par le processeur (`c2.ffmpeg.h264`,
  le Pi 5 ne décode en matériel que le HEVC), pas d'encodeur matériel pour `screenrecord`.
- Autonomie (1/12/2026, « attends pas que je te dise vas-y, travaille seul ») : corrections et améliorations de NixTV
  demandées par l'utilisateur (défauts vus sur les télés, demandes du lanceur NixTV Home), se font et se publient sans
  attendre son accord. Rester prudent pour ce qui touche hors du dépôt (télés).
- Appli partagée (8/12/2026) : l'utilisateur va la donner à d'autres personnes. Rien ne doit partir sur un serveur sans
  que la personne le demande ou le comprenne (enregistrements d'analyse et leur envoi sur filebin retirés en 3.0.55, à sa
  demande) ; rien d'affiché qui fasse croire à ce qui n'existe pas (refusé : un faux bouton VPN qui simulait une connexion).
- Abonnements : une connexion par abonnement, et un abonnement par télé (box et Fire TV ont chacune le leur, dit par
  l'utilisateur le 1/12/2026) : une lecture sur une télé ne coupe pas l'autre, mais deux lectures sur la même télé, si.
- Plusieurs sessions Claude travaillent parfois en même temps sur `main` (une autre a publié 0.2.232-0.2.236 dans la nuit
  du 25/11) : avant de publier, `git fetch` et fusionner `origin/main` (jamais écraser), prendre le numéro suivant libre.
- Point en attente : plantage du guide sur la Fire TV après la 25e chaîne, non reproduit. Il faut la photo de la
  carte « Dernier incident » (Réglages) pour en connaître la cause.

## Version iPhone (`ios/`, depuis le 7/12/2026)

- **En pause (demande de l'utilisateur, 7/12/2026)** : ne rien faire sur l'iPhone (`ios/` : NixCore, ses tests, l'appli, son
  workflow) sans qu'il le demande. Les changements de l'Android ne sont plus reportés dans NixCore ; dernières règles
  reportées : celles de la 3.0.50 (playlist Atlas). Quand il demandera de « remettre à niveau » l'iPhone : reporter tout ce
  qui a changé dans `core` depuis (`git log release/v3.0.50.. -- core/src`, avec les tests), puis faire de nouveau suivre
  l'iPhone à chaque changement de l'Android.
- Appli SwiftUI native (`ios/NixTV`), à côté de l'appli Android (rien de partagé). La logique utile est reprise en Swift
  dans le paquet `ios/NixCore` (M3U, Xtream, `QualityParser`, `LiveVariants`, `FranceRegions`, `ChannelLineup`,
  `ContentClassifier`, `VodCategories`, `ChannelNames`, `EpgImporter`, XMLTV), avec les tests Kotlin portés en Swift
  (mêmes entrées, mêmes résultats). Hors pause, une règle changée dans `core` (rangement, qualités, guide) se reporte dans
  NixCore et son test. `swift test` marche aussi ici : Swift 6.1 pour Ubuntu 24.04 (download.swift.org) décompressé dans le
  scratchpad. Plan et suite prévue : `ios/README.md`.
- Pas de Mac : workflow « iOS » (`.github/workflows/ios.yml`, seulement pour `ios/**`) sur macOS de GitHub : XcodeGen
  (`project.yml`) + CocoaPods (MobileVLCKit 3.7) ; tests NixCore, essais sur simulateur (`NixTVUITests`, contenu de
  démonstration `-NixTVDemo`, `-NixTVEmpty`, `-NixTVEngine vlc|apple`) avec captures (artefact `captures-iphone`), `.ipa`
  non signé (artefact `NixTV-iPhone`, et pré-version GitHub `ios-essai` depuis `main`). Lire les résultats par `gh api`
  (`actions/runs?head_sha=…`, `actions/jobs/<id>/logs`, `actions/artifacts/<id>/zip`) et regarder les captures. Une seule
  tâche macOS : GitHub en manque parfois (tâches annulées « capacity constraints », ou 30 min d'attente).
- `ios-essai` : pré-version jamais « latest » et sans `.apk`, donc ignorée par les mises à jour Android
  (`UpdateChecker.parseReleases`, essai `the iPhone pre-release without apk is never offered`). Ne jamais y mettre d'APK
  ni la marquer « latest » ; ne pas toucher au workflow « Release » ni aux branches `release/*` pour l'iPhone.
- Installation : Sideloadly + identifiant Apple gratuit, à refaire tous les 7 jours (`ios/INSTALLER.md`). TestFlight
  prêt mais pas activé (`ios/TESTFLIGHT.md`, workflow manuel « iOS TestFlight », secrets App Store Connect).
- Pièges : les structures de NixCore créées par l'appli doivent avoir un constructeur `public` (celui de Swift est
  interne) ; dans un test Swift, la fermeture `"""` d'un texte XML doit être alignée sur son contenu (sinon la
  déclaration `<?xml` n'est plus au début et XMLParser perd des morceaux) ; Foundation hors Apple est lente
  (`trimmingCharacters`, décomposition des accents) : `KRegex` compile une seule fois, `trimmedK` et `TextFold` sont
  écrits en Swift, la playlist est convertie sur tous les cœurs (100 000 entrées : 24 s → 7 s ici). Lecteur : VLC pour
  le MPEG-TS et le MKV (`stop()` jamais sur le fil principal), lecteur d'Apple pour le HLS ; App Transport Security ouvert
  (flux en http).

## Règles

- Ne jamais écrire dans le code, les commits, les journaux ou les réponses : les clés TMDB ou football-data.org,
  les adresses de playlist, les identifiants, la phrase secrète de signature. Le dépôt est public.
- Ne pas supprimer le secret GitHub `NEXTV_KEY_PASSPHRASE`.
- Pas de force push ni de réécriture de l'historique.
- Travailler sur `main` (commits directs). Messages de commit en anglais.
- Textes de l'interface et commentaires du code en français.

## Compiler et tester

Le SDK Android est dans `/opt/android-sdk`, installé par le script de démarrage de l'environnement « NexTV »,
qui écrit aussi `local.properties` (`sdk.dir=/opt/android-sdk`). S'il manque (autre environnement) :

```
SDK=/opt/android-sdk; mkdir -p $SDK/cmdline-tools
curl -fsSL -o /tmp/c.zip https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
unzip -q /tmp/c.zip -d $SDK/cmdline-tools && mv $SDK/cmdline-tools/cmdline-tools $SDK/cmdline-tools/latest
$SDK/cmdline-tools/latest/bin/sdkmanager --sdk_root=$SDK "platforms;android-36" "build-tools;35.0.0" "platform-tools"
echo "sdk.dir=$SDK" > local.properties
```

Commandes :

```
./gradlew -p core test                  # tests du module core
./gradlew :app:testDebugUnitTest        # tests de l'application (Robolectric)
./gradlew :app:assembleDebug :app:assembleRelease
./gradlew :app:lintDebug                # demande le réseau
./gradlew :app:recordRoborazziDebug --tests '*TvScreenshots*'   # captures dans app/build/screenshots/
```

- `--offline` accélère les commandes une fois les dépendances téléchargées.
- Résultats des tests : `app/build/test-results/testDebugUnitTest/*.xml`.
- Tests de focus à la télécommande : activer `PackageManager.FEATURE_LEANBACK` (Robolectric `shadowOf(...)`), sinon
  le défilement n'est pas celui d'une télé.
- Pour une capture ponctuelle dans un test temporaire, passer `-Proborazzi.test.record=true`.
- Robolectric télécharge `android-all-instrumented` au premier test ; si Maven Central répond 429, le prendre sur
  `maven-central.storage-download.googleapis.com/maven2/…` (avec son `.sha512`) dans `~/.m2/repository/` au même chemin
  (SDK 35 avec Robolectric 4.16 : `15-robolectric-13954326-i7`). Dépendances Gradle refusées (429) après un redémarrage du
  conteneur : script `~/.gradle/init.d/central-mirror.gradle` hors du dépôt, qui met ce miroir en premier
  (`settingsEvaluated { … repositories.addFirst(...) }`).
- Image Coil dans une capture : `LocalInspectionMode` + `LocalAsyncImagePreviewHandler` (`Screenshots.radioVinylCover`),
  sans fondu (`crossfade`), sinon l'image reste transparente.
- Capture d'une fenêtre (`Dialog`, `AlertDialog`) : sur la CI, Roborazzi ne la trouve pas toujours, même au second essai
  (« Unable to find the image of the target root component », job « Screenshots ») : capturer son contenu seul
  (`WhatsNewCard`, `ReminderCard`). Reste une vraie fenêtre : `updatePrompt` (`UpdateDialog`).

## Pièges déjà rencontrés

- Dans une classe Kotlin, une propriété déclarée **après** le bloc `init` est encore vide quand `init` s'exécute.
  `PlayerViewModel.init` appelle `load()` : tout ce que `load()` et les surveillances utilisent doit être déclaré
  au-dessus (la 0.2.87 plantait à chaque ouverture du lecteur pour cette raison).
- Tout changement d'un écran ou d'un modèle doit passer par un test qui l'ouvre vraiment : `PlayerViewModelTest`
  (film, chaîne, veille, touches), `ApplicationStartTest` (lancement réel de l'application et de l'activité),
  `GuideNavigationTest` (navigation à la télécommande). Les tests unitaires seuls ne voient pas ces erreurs.
- Pas de `java.time` dans `app` (minSdk 24, il n'existe qu'à partir d'Android 8) : `java.util.Calendar` ; le lint de la CI
  le refuse (0.2.241 → corrigé en 0.2.242).
- libVLC : jamais `stop()` ni `release()` sur le fil principal (application figée, « ne répond plus »).
- libVLC et fichiers ouverts : au-delà de 1024 (connexions, fichiers…), VLC arrête toute l'appli (`FORTIFY: FD_SET: file
  descriptor 1308 >= FD_SETSIZE 1024`, box Pi 5, 3.0.0, après 2 min de lecture : une fuite). Depuis 3.0.1 : relevé dans
  « Dernier incident » (`CrashLog.openFiles`, ligne « Fichiers ouverts : … ») et VLC arrêté à 900 (`PlayerViewModel.watchVlcFiles`).
  Cause de la fuite pas encore trouvée : demander la photo de la carte si ça recommence. Depuis 3.0.3, chaque centaine
  de plus au-delà de 300 est écrite dans logcat (`NixTV/Fichiers`, `CrashLog.logRisingFiles`, sortes par `openFileKinds`) :
  la lire par ADB (`logcat -d -s NixTV/Fichiers`).
- Clé USB : jamais d'accès aux fichiers d'une clé (création de dossier, fichier d'essai, place libre, liste) sur le fil
  principal : sur la box, `mkdirs` sur la clé a bloqué l'ouverture des Réglages plus de 5 s (ANR, 0.2.161). Les
  musique des clés est relue en arrière-plan (`AdMusicLibrary.refresh`, `AppContainer.refreshAdPlacesInBackground`) ; le fil
  principal lit `AdMusicLibrary.knownTracks`.
- Base Room : augmenter `NexTvDatabase.VERSION` demande d'ajouter la migration à `MIGRATIONS` et le schéma
  `app/schemas/…json` au dépôt (`MigrationsTest` le vérifie). Sans migration, l'application ne démarre plus.
- Ne jamais donner une autre surface au décodeur d'un lecteur en cours (`setVideoSurfaceView` d'une autre vue) : sur
  la box Raspberry Pi l'image reste noire alors que Media3 croit l'afficher, et sur plusieurs Fire TV Media3 rouvre
  le décodeur, qui attend la prochaine image complète (jusqu'à 20 s). D'où les couches vidéo (`VideoLayer`).
- Avant Android 12 (Fire TV), une vidéo d'aperçu (`PreviewVideo`, SurfaceView affichée sous la fenêtre à travers un
  « trou ») ne doit pas être dans un élément dessiné à part (`graphicsLayer` en `Offscreen`, comme `bottomFade` /
  `edgeFade`) : l'image reste cachée, le son passe. Le volet de droite n'a pas de fondu sur ces appareils
  (`paneFadeKeepsVideo`, 0.2.152 ; le fondu y était depuis le 6/11/2026).
- Sur la télé, une sélection perdue (l'élément sélectionné disparaît avant qu'un autre la prenne) est donnée par Android
  au premier élément en haut à gauche : en Streaming, le menu de gauche, qui s'ouvre. Robolectric la remet souvent
  ailleurs : suivre la sélection image par image (`HomeFocusTest.streamingCategoryPickKeepsTheFocusInTheList`).
- Le lint ne tourne pas toujours ici (dépôt Maven qui limite les requêtes) : regarder le résultat de la CI après
  chaque envoi (`Android build & lint`), et corriger dans la version suivante.
- Compose 1.9 : `FocusRequester.requestFocus()` ne lève plus d'exception quand l'élément n'existe pas encore, il rend
  `false` (et écrit « FocusRequester is not initialized » dans la sortie). Tester son résultat (`getOrDefault(false)`),
  jamais `runCatching { … }.isSuccess` / `.isFailure`. Contenu d'une fenêtre (`Dialog`, demande faite avant elle) ou élément
  d'une liste paresseuse : `requestFocusWhenReady()` (`Components.kt`, réessaie à chaque image) ; sinon la fenêtre pose la
  sélection sur son premier élément (choix des réglages sur le premier choix, mise à jour sur « Plus tard » : 3.0.20). Toute
  sélection posée à l'ouverture d'un écran aussi : à la première image de l'appli (rouverte par Android après une fermeture
  en arrière-plan, l'écran où l'on était revient seul), une seule demande échoue sans bruit (`OpeningFocusTest`, 3.0.25).
  Contenu qui arrive tard (liste lue dans la base) : `holdInitialFocus` (jusqu'à 8 s, arrêt à la première touche) ;
  « sélection déjà posée » : `rememberDoneThisRun`, pas `rememberSaveable` (sinon pas reposée quand Android rouvre l'appli),
  3.0.27. Dans un essai Compose, une boucle d'images est déroulée d'un coup par `waitForIdle` : `mainClock.autoAdvance =
  false` pour une liste qui arrive tard.
- filebin (Télés reliées, configuration à distance) : depuis décembre 2026, un fichier demandé sans le cookie `verified` rend une
  page d'avertissement HTML (« Heads up! … Proceed to download ») en 200 au lieu du fichier ; `FilebinRelay.read` envoie le cookie
  et reprend celui de `Set-Cookie` au besoin (3.0.48). curl n'a pas l'avertissement : le vérifier avec l'agent `NixTV/1.0`.
- `Robolectric.buildActivity(MainActivity…)` dans un essai : les listes de Streaming restent vides dans les essais suivants,
  même d'autres classes (nouvelle application à chaque essai) ; `ActivityScenario` n'a pas ce défaut.
- Tests qui lancent la vraie application (`ActivityScenario` / `MainActivity`) : l'API de GitHub répond (ici comme sur la
  CI), et la version de test « 0.2.0 » paraît ancienne. La proposition de mise à jour au lancement s'ouvrait alors au
  milieu du test, dans une seconde fenêtre qui prenait la sélection (échecs au hasard, surtout sur la CI) : elle est
  coupée en debug (`LaunchUpdatePrompt`). Ces tests passent aussi en mode télécommande (`setInTouchMode(false)`) ; en
  cas d'échec de sélection, lister tous les éléments sélectionnés et les fenêtres (`ReturnFromPlayerFocusTest.focusReport`).

## Publier une version

- Écrire d'abord la section `## X.Y.Z` de `CHANGELOG.md` (en français, une ligne par changement visible) : elle
  devient les notes de la version, seules affichées par l'application avant la mise à jour.
- Pousser une branche `release/vX.Y.Z` sur le commit à publier : le workflow « Release » construit l'APK signé et
  crée la version GitHub, que l'application propose en mise à jour.
- Numéro : la dernière version + 1 (`git ls-remote --heads origin 'release/*'`, trier avec `sort -V`). Le numéro interne
  (versionCode) est calculé à partir de ce nom par le workflow (0.2.94 → 20094, 3.0.0 → 3000000) : ne jamais publier un
  numéro plus petit que le précédent. Depuis la 3.0.0 (28/11/2026), les suivantes sont 3.0.1, 3.0.2… (jamais une 0.2.x).
  « Nouveautés » au premier lancement d'une version majeure : `ui/update/WhatsNew.kt` (`R.array.whats_new_items`).
- Le workflow « Release » lance les tests du module `core` en même temps que la fabrication de l'APK (une seule commande).
- Fichiers publiés : l'APK universel (`NexTV-vX.Y.Z.apk`, et `NexTV.apk` pour le lien permanent) et un APK par
  processeur (`NexTV-vX.Y.Z.arm64-v8a.apk`, `NexTV-vX.Y.Z.armeabi-v7a.apk`), chacun avec son `.sha256`. Garder ces
  noms : GitHub trie les fichiers par nom, et les versions 0.2.102 et avant prennent le premier `.apk` de la liste
  (il doit rester l'universel). La mise à jour intégrée (0.2.103 et après) prend celui du processeur de l'appareil.
  Place demandée au système avant le téléchargement (`AppUpdater.roomFor` : 2 × l'APK, `StorageManager.allocateBytes`
  dès Android 8, qui vide au besoin les caches des autres applis) ; appareil plein → `UpdateFailure.STORAGE` (3.0.23).
- L'utilisateur a demandé que chaque correction validée soit publiée sans attendre son accord, et le plus vite
  possible : dès que les tests locaux passent, pousser `main` et la branche `release/vX.Y.Z` en même temps, sans
  attendre la CI (elle ne fait que compiler, le lint et les captures ; la publication prend ~10 min). Si la CI
  échoue ensuite, corriger et publier la version suivante.
- Ne pas compter sur un rappel programmé pendant un long travail : il ne se déclenche qu'à la fin du tour.

## Repères dans le code

- Playlists réunies (3.0.74, demande du 24/12/2026 : « combiner les playlists crée une nouvelle playlist dans le menu, si je veux
  aller juste sur une seule je peux », « une chaîne FHD ne fonctionne pas, ça teste l'autre fournisseur avant de descendre ») :
  - `SourceLocation.Combined(members)` : une playlist comme une autre (`PlaylistSource.members`, jamais téléchargée), créée par
    `SourceRepository.combine(ids)` (Playlists › « Réunir », `SourcesViewModel.unite`). `refresh` actualise d'abord ses playlists
    (seulement celles qui le demandent), puis `PlaylistStore.assemble` ; elle est refaite quand l'une d'elles est relue
    (`assembleIfNeeded`) ou supprimée (il en reste deux au moins, sinon elle disparaît).
  - Base (version 16) : ses lignes sont des **copies** de celles de ses playlists, avec un numéro négatif
    (`CombinedPlaylists.copyId`) et `ChannelEntity.originId` = le fournisseur (0 : ligne ordinaire). Listes, recherche, guide,
    favoris n'ont rien à savoir de la réunion ; **tout ce qui s'adresse au fournisseur** (compte, serveurs, replay, API Xtream) prend
    `ChannelEntity.providerId`, jamais `sourceId`. Une colonne ajoutée à `channels` doit être recopiée (`ChannelDao.copyTitles` ;
    `CombinedPlaylistsStoreTest` compare toutes les colonnes). Épisodes copiés seulement à l'ouverture de la série
    (`ChannelDao.loadEpisodes`, avant toute lecture d'épisodes d'une playlist réunie) : 100 000 lignes de moins par abonnement.
  - Même chaîne chez les deux : `ChannelLineup.keysIn` (clé, identité, « TV » en plus, édition régionale, radio) et
    `arrangeTogether` ; la première playlist garde son ordre et ses clés. Vraies listes King + Atlas : 4 785 et 12 623 chaînes,
    15 830 réunies, 2 s de rangement sur PC. Deux abonnements entiers (2 × 138 910 entrées, films et séries compris) : réunis en
    5,5 s sur PC, 41 Mo de plus dans la base (sur une télé : pas mesuré). Films écrits avec et sans année : `CombinedPlaylists.MovieKeys`.
  - Lecteur : `QualityOption.provider` ; `QualitySwitcher` passe chez l'autre fournisseur à qualité égale avant de descendre
    (erreur, coupures, écran d'attente), jamais pour des images perdues (c'est l'appareil). `ProviderTroubles` : fournisseur qui n'a
    pas ouvert deux chaînes de suite, commencé par l'autre pendant 10 min. Film ou épisode : `PlayerViewModel.playElsewhere`.
    Qualité choisie à la main ou automatique coupée : seul le fournisseur peut changer (`betweenProviders`).
  - Pas encore fait : favoris, reprises et « Déjà vu » ajoutés dans la playlist réunie ne sont ni sauvegardés (`BackupManager`) ni
    envoyés aux télés reliées (`RoomSyncLocal.localSources` ne prend que les playlists à une adresse).
  - Essais : `CombinedPlaylistsRepositoryTest`, `CombinedPlaylistsStoreTest`, `CombinedPlaylistsFlowTest` (écran Playlists →
    démarrage → accueil), `PlayerViewModelTest` (« Provider »), `ProviderTroublesTest`, `QualitySwitcherTest`, `ChannelLineupTest`.
- Saccades de la Fire TV Stick Lite (28/11/2026, 0.2.241 → 0.2.246) : 67-85 % d'images en retard en défilant (liste des
  chaînes, Films), ~14 ms de puce graphique par image, fil principal léger. Retirer les fondus hors écran et l'ombre du
  focus (0.2.245) n'a rien changé (69,7 / 85,4 %) : retiré en 3.0.0.
- Mémoire : `smallMemoryDevice` (`PlayerFactory.kt`, moins de 1,5 Go en tout) réduit tampons et cache d'images ;
  signal « basse » / « critique » pendant une lecture (`NexTvApplication.freeMemoryForPlayback`) : cache d'images
  vidé et 16 Mo de flux d'avance au plus pendant 3 min (`MemoryPressure`, `LiveLoadControl`). Fermeture par le
  système le 15/11/2026 sur la Fire TV de la Sony, en direct (appli 39 Mo, natif 49 Mo, 272 Mo libres, critique).
  Puis en 0.2.150, sur l'écran de démarrage : appli 22 Mo seulement (PSS), appareil 337 Mo libres sur 900, critique
  1 s avant, au premier lancement juste après l'installation de la mise à jour : la Fire TV manquait de
  mémoire hors de NixTV. Relevés réguliers depuis 0.2.151 (`CrashLog.tick`).
- Journal « Dernier incident » : `CrashLog.kt` (trace réduite sans perdre la cause, erreurs de fond) et
  `SystemExits.kt` (fermetures par le système : raison, écran affiché, mémoire). C'est lui qu'il faut demander en
  photo pour tout plantage.
- Passage aperçu ↔ plein écran (même lecteur, même connexion) : `PreviewHandoff.kt`, `ChannelPreviewPlayer.handOff` /
  `adopt`, `PlayerEngine.adopt` / `handBack`. Image : chaque lecteur de direct dessine dans sa propre couche
  (`player/VideoLayer.kt`, SurfaceControl, Android 10+), que `VideoViews` place sous la zone vidéo de l'écran qui le
  montre ; seuls ces lecteurs passent d'un écran à l'autre (réglage « Passage sans coupure », `previewHandoff`).
- Lecteur : `ui/player/PlayerViewModel.kt` avec `PlayerEngine` (un seul ExoPlayer par écran, une source réseau par
  flux via `PlayerFactory.mediaSource`), `DelayedPlaybackController` (pause, différé, replay, avance rapide),
  `AutoQualityController`, `ResumeController`, `ChannelMenuController`.
- Direct coupé ou figé (0.2.174) : `LiveRetries` (9 relances sur ~4 min ; les 2 premières coupures d'un direct qui a
  joué sont rouvertes dans la même qualité avant `quality.onError`), `LiveStallWatch` (rien de neuf depuis 20 s —
  images sorties du décodeur, `PlayerEngine.liveProgress` — alors que le lecteur se croit en lecture : flux rouvert ;
  écran noir au matin après une nuit en direct). Qualité automatique (`QualitySwitcher.Config`) : on descend après 10 s
  de blocage, 3 chargements d'au moins 1 s en 2 min, ou 120 images perdues en 10 s (l'utilisateur la trouvait trop
  réactive avec 3 s / 2 en 30 s / 30 en 5 s).
- Versions en panne (3.0.49, demande du 5/12/2026, Iron TV : beaucoup de FHD mortes) : version qui ne s'ouvre pas avant d'avoir
  joué (`AutoQualityController.noteOpenFailure`), puis une autre version qui joue 8 s sur le même serveur (`confirmBroken`) →
  notée en panne 7 jours (`SettingsRepository.brokenVersions` / `markBrokenVersions`, clé `brokenVersionKey` = clé de version +
  numéro du flux) ; `channelStart` ne part plus d'elle (`ChannelStart.broken`), `QualitySwitcher(broken = …)` n'y remonte pas et
  ne la prend en baisse qu'en dernier recours. Ordre dans `PlayerViewModel.handleError` : qualité inférieure d'abord, serveur de
  secours seulement quand aucune ne passe (`switchServer` : chaîne rouverte sur ce serveur depuis sa version de départ,
  `serversTried`) ; avant, le serveur de secours passait en premier. Qualité qui a joué 1 min : toujours retenue 1 h
  (`rememberWorkingQuality`).
- DNS de secours (3.0.51, demande du 7/12/2026 : « j'ai changé le DNS, ça a fonctionné direct ») : `FallbackDns` passait déjà au
  DNS suivant pour un serveur introuvable ou donné en 0.0.0.0, mais pas pour une fausse adresse (page de blocage, adresse
  périmée). Première erreur d'un flux dont le serveur n'a pas encore joué dans l'écran (`PlayerViewModel.checkOtherDns`, avant
  chaîne suivante du match, qualité inférieure et serveur de secours ; `DNS_SUSPECT_ERRORS`) → `HttpClientProvider.rescueDns` →
  `FallbackDns.rescue` : les autres DNS (Cloudflare, Google, Quad9, appareil ; hors des 3 habituels = `spares`) ; le premier qui
  donne d'autres adresses IPv4 (`otherServers`) est retenu pour ce serveur (`DnsPins`, `files/dns/serveurs.tsv`, effacé quand
  l'utilisateur change de DNS) et le flux rouvert avec lui. Une vérification par serveur et par écran, une toutes les 10 min
  au plus, 5 s au plus ; rien pour une adresse IP, un serveur local ou derrière un proxy (`mayRescueDns`). Playlist injoignable
  ou page HTML à sa place : `M3uPlaylistLoader.loadOrRescue` la redemande après un secours réussi (avant les serveurs de
  secours). VLC n'utilise pas ces DNS (celui de l'appareil). Essais : `DnsProviderTest`, `PlaylistDnsRescueTest`,
  `PlayerViewModelTest.aServerSentToAWrongAddressIsReopenedWithAnotherDns` (nom en `.localhost` : 127.0.0.2 = page de blocage,
  127.0.0.1 = bon serveur, même porte ; `HttpClientProvider.useResolvers`).
- VPN (3.0.55, Réglages › Réseau, carte en tête : `ui/settings/Vpn.kt`) : seulement l'état réel donné par le système
  (`Vpn.active` : réseau par défaut de NixTV avec `TRANSPORT_VPN`, suivi par `registerDefaultNetworkCallback`), « VPN
  connecté » / « Aucun VPN connecté » (l'utilisateur trouve « NixTV passe par lui » enfantin) et « VPN connecté · … » dans
  le résumé de la page ; applis VPN = services `android.net.VpnService` (`<queries>` du manifeste), relues au retour dans
  les réglages ; « Ouvrir <appli> » (écran télé, sinon téléphone) ou « Réglages VPN de la télé » (`ACTION_VPN_SETTINGS`,
  sinon réglages réseau). Essais : `VpnTest`.
- Actualisations automatiques (playlist, guide) : `RefreshController` (dans `AppContainer.kt`) avec `background = true`
  passe par `BackgroundWork` : rien pendant qu'un lecteur est ouvert (`AppContainer.playbackOpen`), une actualisation
  en cours est abandonnée quand une lecture démarre et refaite après. Mémoire tampon : `PlayerFactory.loadControl()`
  pour un direct, `filmLoadControl()` pour un film ou un épisode.
- Réglages (0.2.195-0.2.196) : pages `SettingsPage` (Playlist et guide, Chaînes, Image = `PLAYBACK`, Son et radios = `SOUND`,
  Affichage, Télés reliées, Réseau, Mise à jour, puis la moins touchée en dernier : Configuration et sauvegarde =
  `TRANSFER` : configuration rapide + configuration à distance + fichier + clés des services, 0.2.197) ; contenu dans
  `SettingsContent.body` (`SettingsScreen.kt`), liste et titres dans `SettingsPages.kt`.
- Premier lancement sans playlist (0.2.195, `ui/startup/WelcomeScreen.kt`) : trois cartes (abonnement → éditeur,
  téléphone → QR code, « On me l'installe » avec le code de configuration à distance affiché) et « Réglages ». La
  configuration rapide n'est plus ouverte par-dessus : elle vient après le premier chargement (`onHome`, `quickSetupDone`).
- Ajout depuis le téléphone (QR code, `ui/phonesetup/`, 3.0.68) : mêmes onglets que l'éditeur de la télé (`phoneProviders` : King,
  Iron, Atlas dont la télé connaît ou cherche les serveurs ; Xtream ; lien M3U), code Atlas converti par la télé
  (`AtlasActivation`), serveurs de secours Xtream (`PlaylistImport.mirrors`), champs remis après une erreur
  (`PhoneForm.page(error, form)`). Tout nouvel onglet de l'éditeur : l'ajouter aussi à cette page.
- Accueil : `ui/home/` (interfaces Live Center, Streaming, Classique) ; composants communs dans
  `ui/components/Components.kt` (fondus `bottomFade`, `FadingRow` / `edgeFade`).
- Guide TV et fiche programme : `ui/guide/`. Haut / bas vers une ligne sans programme à l'heure visée (à 30 min près,
  `focusTargetAt`) : sélection sur le nom de la chaîne, frise horaire inchangée (0.2.218 ; avant, le programme le plus
  proche, même des heures plus tôt, faisait repartir la frise en arrière). En Streaming, marge de gauche réduite à côté du
  menu (`LocalSideMenuStart`, `WindowInfo.startPadding`).
- Section MMA (0.2.206, `HomeSection.MMA`, `ui/mma/`) : galas de l'UFC, du PFL et de Cage Warriors par le calendrier public
  d'ESPN (`core/mma/MmaScheduleClient`, `MmaEspn` : cartes, horaires préliminaires / carte principale, résultats ; Cage
  Warriors y est très incomplet), chaînes par le guide (`ProgrammeDao.mmaCandidates`, `MmaGuide.promotionOf` écarte
  magazines « Format », temps forts, classiques, BJJ). KSW, ARES (Canal+ Sport), Hexagone, ONE : guide seul (`mmaCards` :
  rediffusion = même chaîne, titre et sous-titre déjà passés 1 h à 7 jours plus tôt ; parties d'un gala regroupées). Site de
  Cage Warriors, Tapology : refusés d'ici. Foot et MMA désactivables (Réglages › Affichage, `footballSection` /
  `mmaSection`, `LocalHiddenSections`). 0.2.207 : logos officiels embarqués (`res/drawable-nodpi/mma_*.png` : ESPN pour
  UFC / PFL, Wikimedia pour Cage Warriors, sites de KSW, ARES, ONE ; Hexagone sans logo trouvé), chaîne habituelle quand le
  guide ne couvre pas la date (`MmaPromotion.usualGuideIds` : RMC Sport 1 / 2, Canal+ Sport 360 pour l'ARES ;
  `MmaCard.usualChannel`), portraits ESPN (`MmaFighter.photoUrl`, serveur `combiner` réduit à 120-300 px).
  ARES (0.2.210, `core/mma/Ares.kt`) : site officiel `aresfighting.com` — `wp-json/wp/v2/competition` (galas, `acf.event_date`
  heure de Paris, `acf.main_event`) puis la page `events/?competition=<id>` (blocs `fighter-line` : catégorie, photo 300 px,
  nom, surnom, drapeau SVG → `flagcdn.com` en PNG, palmarès, « Winner » après le gala ; pas de préliminaires séparés) ; les
  pages `competition/…` et `combat/…` renvoient à l'accueil. Ajouté au calendrier par `MmaScheduleClient(ares = …)`.
  Cage Warriors, KSW, Hexagone, ONE (0.2.212, `core/mma/Sherdog.kt`) : Sherdog — page de l'organisation
  (`SherdogScheduleClient.ORGANIZATIONS`, blocs `single_tab` « upcoming » / « recent ») puis page du gala (`fight_card` du
  combat principal + tableau des autres, résultats méthode / reprise / temps ; photos `image_crop/200/200`). Le jour seul est
  connu (`MmaEvent.timeKnown` faux, 20 h UTC provisoire) : `mmaCards` prend l'heure de la diffusion du guide ce jour-là (hors
  rediffusions), sinon « Heure à venir ». ONE : sans les « Friday Fights » (boxe thaï), au moins 3 combats de MMA. ESPN
  n'est plus utilisé pour Cage Warriors (presque vide). Sites de KSW (combat principal seul), Cage Warriors (403) : écartés.
  Galas ajoutés à la main (3.0.70, `core/mma/MmaExtraEvents.kt`) : soirées de boxe d'un nom du MMA (Paul – Doumbè, 24/12/2026),
  absentes d'ESPN (pas de tableau de boxe), de Sherdog et du guide. `MmaPromotion.BOXING` (pastille « BOXE »),
  `MmaEvent.broadcaster` (« Sur DAZN, en paiement à la séance »), `MmaEvent.mainEventMillis` (« Combat principal vers
  23:00 »). Affichés même quand les calendriers sont injoignables, retirés de la liste 12 h après leur fin. Horaires écrits en
  heure de Paris explicite, jamais dans le fuseau de l'appareil.
  Chaînes du diffuseur (3.0.71, demande de l'utilisateur : « mets toutes les DAZN français », `core/mma/BroadcasterChannels.kt`) :
  aucun guide n'annonce la soirée, donc toutes les chaînes françaises au nom du diffuseur sont proposées (King « |FR| DAZN PPV
  1 FHD » à 15, Iron « FR:DAZN.Events1.HD » à 8 et « FR:DAZN1.HD » à 9, Atlas « DAZN FR 07| … ») : nom qui annonce le combat,
  puis EVENT / PPV, chaînes ordinaires, autres compétitions ; sans pays : gardées après ; étrangères : écartées. Une chaîne
  annonce le combat (`MmaCard.announced`) : OK l'ouvre ; sinon (`channelsToTry`) OK ouvre la fiche, rangée de toutes les
  chaînes. Le lecteur les reçoit par `pendingMatch` (`MmaViewModel.prepareChannels`), comme celles d'un match de foot.
  3.0.73 (vraie liste Atlas du 24/12/2026 : « DAZN FR 01| … : combats préliminaires », ouverte à la place de « DAZN FR 10| … »,
  parmi une centaine de DAZN) : le combat, puis ses préliminaires, puis les chaînes d'une autre langue qui l'annoncent ; pesée,
  conférence, rediffusion et autre match écrits dans le nom : écartés. `Found.searched` (`MenuMatch.searchedIds`) : seules
  chaînes essayées toutes seules par le lecteur (celles qui annoncent le combat ; sans annonce, EVENT, PPV et ordinaires) ;
  les autres par ▲ ▼, et la recherche part alors de là.
- Identifiant de guide (`tvg-id`) recopié par erreur par le fournisseur (0.2.207, `ChannelNames.contradicts`, appelé par
  `EpgImporter.match`) : ignoré quand le nom n'a ni numéro ni vrai mot en commun avec la chaîne du guide (noms de groupe
  « RMC », « Canal+ »… ne comptent pas ; noms collés acceptés). Mesuré sur la vraie playlist le 20/11/2026 : 7 refus sur
  448 (RMC Alerte Secours → RMC Sport 2, Sqool TV → Histoire, TV7 Bordeaux → IDF1…), Europe 2 Pop TV retrouvée par `ALIASES`.
- Chaînes reliées au guide : `core/epg/EpgImporter.match` puis `ChannelNames.kt` (noms « collés », table des autres
  appellations `ALIASES`). Toute nouvelle règle : augmenter `EpgImporter.VERSION` (le guide est relu au lancement).
- France 3 régionales : `core/catalog/FranceRegions.kt` ramène toutes les écritures d'une région au nom de son antenne
  (abréviations, lettre de travers, ville du siège) ; ce nom sert à la clé de version (`LiveVariants`, qui regroupe
  aussi les noms ne différant que par « TV »), au guide (`EpgImporter.match`, avec repli sur France 3 national) et au
  réglage « Région de France 3 ».
- « Rassembler les chaînes » (réglage, activé d'office) : `LiveVariants.spelling` ramène les écritures d'un nom à une
  clé (« + », « & », pluriels), les séparateurs de la playlist (« ▀▄ FR ▀▄ CINEMA ▄▀ ») ont leur propre clé
  (`SEPARATOR_PREFIX`), `core/catalog/ChannelLineup.kt` (`arrange`) donne l'ordre rangé (TNT par numéro de
  `TntChannels`, Canal+, cinéma… table `KNOWN_CHANNELS`, rubriques de la playlist), la catégorie par thème
  (`Section.title`) et le nom propre (`properName`) de chaque chaîne. En base : `audio`, `lineup`, `theme`, `niceTitle`,
  `baseTitle` (nom de la playlist), et les colonnes en vigueur `listOrder` (ordre), `listGroup` (catégorie) et `title`
  (nom) que lisent toutes les listes de chaînes, catégories, menu du lecteur, guide et zapping ;
  `ChannelDao.applyGrouping` les bascule au changement du réglage. Une catégorie masquée l'est sous son nom de playlist
  (`groupTitle`) comme sous son thème (`listGroup`). `ChannelFilters` masque séparateurs et autres éditions de France 3.
  Version du son (options du lecteur) : `channelStart` (`AutoQualityController.kt`) ne garde que les versions du son
  choisi pour la chaîne (`SettingsRepository.channelSound`). Qualité choisie à la main (options › « Qualité de la
  chaîne ») : `AppContainer.lockedQualities`, en mémoire seulement (jusqu'à la fermeture), lue par `channelStart`
  (qualité automatique coupée).
- Pluto TV / Rakuten TV (0.2.175) : rangés par thème grâce à leurs séparateurs (« ▀▄ PLUTO TV ▀▄ DOCUMENTAIRE ▄▀▄ » ; « pluto »,
  « rakuten » sont des mots passe-partout, les mots inconnus d'un séparateur sont ignorés) ; programmes mal rangés par la
  playlist corrigés par nom (`NAMED_SHOWS`) ; « cinéma » / « film » dans le nom l'emporte sur la rubrique ; rubrique
  `RADIO` (« Radios ») ; à défaut de tout, les mots du nom (« MYSPORTS »). Vérifié sur la vraie playlist le 17/11/2026 :
  plus aucune catégorie de la playlist parmi les chaînes françaises, 5 chaînes dans « Autres chaînes » (KTO, Daystar, NHK).
- Web radios (0.2.176, catégorie à part en 0.2.179) : `core/catalog/InternetRadios.kt` (liste par genre, sans pub,
  catégorie « Web radios », ancien nom `FORMER_GROUP`), ajoutées à la fin des chaînes en direct par
  `M3uPlaylistLoader(internetRadios = true)` (seulement l'appli, pas les tests), rubrique `WEBRADIO` après `RADIO`. Elles
  sont aussi proposées pendant les pubs (`AdRadios.all` = Radio France + Web radios, choix par `ChoiceDialog` des
  Réglages). Ajouter une radio : vérifier le flux (curl, sans changer d'agent : SomaFM répond 403 d'ici), puis augmenter
  `QualityParser.VERSION` pour que la playlist soit relue au lancement.
- Animation des radios (0.2.179, réglage `RadioVisual`, Réglages › Son) : `ui/player/RadioVisualizer.kt` (Spectre,
  Ondes, Aurore, Particules, Vinyle, Mélange ; 30 images/s et moins de particules sur une petite Fire TV), affichée par
  `PlayerScreen` quand le flux n'a que du son (`PlayerUiState.audioOnly`, pistes vues par `PlayerEngine.onTracksChanged`),
  avec le morceau en cours (métadonnées ICY, `radioTitle`). Vinyle (0.2.187) : pochette du morceau (`nowPlayingCover`) en étiquette du disque, qui tourne avec lui (`graphicsLayer`, même taille que `drawVinyl` : `VINYL_RADIUS`, `VINYL_LABEL_SHARE`), logo dessous tant qu'elle charge. Texte (0.2.188, `NowPlayingText`) : radio · genre en petit, titre en grand, artiste dessous (titre ICY séparé par `NowPlaying.fromStreamTitle` dans `PlayerScreen` ; services : `nowPlayingSong` / `nowPlayingArtist` ; RTL : émission en titre, jamais séparée) ; Vinyle sur écran large : disque à gauche (`vinylCenter`), texte à droite, avec la pochette en carré fixe au-dessus (0.2.193, `SquareCover`, `VINYL_COVER_SHARE` ; à côté du texte sur un téléphone). Radio et genre dans le coin en haut à gauche (`RadioBadge`, 0.2.194) ; couleurs tirées de la pochette (`core/audio/CoverColors`, `coverPaletteOf`, pochette réduite à 48 × 48 ; sans couleur franche : celles de `paletteFor`) ; artistes en entier (5 lignes, plus petit au-delà de `LONG_ARTIST`). Son : `SpectrumTap` (processeur audio de chaque lecteur de
  `PlayerFactory`, simple copie tant qu'aucune animation n'est affichée) → `core/audio/SpectrumAnalyzer` (FFT 1024,
  32 bandes). Sans son analysé (VLC, son passé à l'ampli) : houle de remplacement. Captures : `Screenshots.radioVisuals`
  (`animate = false`, sinon la boucle d'images empêche le test de finir). Choix aussi dans les options du lecteur (rubrique en
  tête quand `audioOnly`). Couleurs selon le genre ou la radio (`paletteFor` : reggae vert-jaune-rouge, ska noir-blanc-rouge…).
- Morceau en cours des radios (0.2.181-0.2.182, `ui/player/RadioNowPlaying.kt`, lancé par le dernier bloc `init` de
  `PlayerViewModel`) : titre ICY du flux s'il y en a ; sinon le service de la radio (`InternetRadios.TitleSource`,
  `titlesFor` : radios de l'appli par leur nom, Skyrock de la playlist par `logoKey`) : Radio France
  (`api.radiofrance.fr/livemeta/pull/<n>` : FIP 7, Mouv' 6, Inter 1, franceinfo 2, Musique 4, Culture 5, FIP Jazz 65,
  Groove 66, Monde 69, Reggae 71, Electro 74 ; FIP Hip-Hop inconnu), Skyrock (`skyrock.fm/api/v3/player/onair/national`,
  titre seul), Nova et ses webradios (`nova.fr/radios-data/www.nova.fr/all.json`, par adresse du flux), Les Indés
  (`POST https://<site>/lite/update_onair` `{"radio_ids":["1"]}` : jazzradio.fr, mradio.fr, generations.fr ; Latina et
  Alouette ont un autre site, pas trouvé), Europe 2 et RFM (vérifiés sur l'appareil le 18/11/2026 ; `https://<site>/cetait-quoi-ce-titre/history?idplayer=1&limit=1`,
  0.2.183), Radioking (`api.radioking.io/widgets/api/v1/radio/<id>/track/current` : Reggae.fr 50473), émission en cours
  de RTL (`www.rtl.fr/ws/live/live` : titre et animateurs, pas de morceaux ; RTL2 et Fun donnent aussi leur émission mais
  pas le morceau : `/ws/live/{id}/last-tracks` répond 404). Europe 1 : Cloudflare refuse le cloud. NRJ / Chérie /
  Nostalgie / Rire (nrj.fr et players.nrjaudio.fm refusent le cloud), RTL2, Fun, Latina, Alouette, FIP Hip-Hop (pas
  trouvé entre les numéros 1 et 140 de Radio France) : reconnaissance. Service muet 3 fois de suite : reconnaissance à la place. L'utilisateur ne veut pas de bouton
  « Quel est ce titre ? » : tout doit s'afficher seul. Sinon
  reconnaissance AudD (`api.audd.io`, 8 s en WAV mono 11 025 Hz tirés de `AudioSnippet`, rempli par `SpectrumTap` ;
  quelques essais par jour sans clé, vérifié d'ici le 18/11/2026 ; clé : Réglages › Services ou secret CI
  `NEXTV_AUDD_API_KEY` → `BuildConfig.AUDD_API_KEY`), relancée à la fin du morceau reconnu (`durationInMillis` −
  `timecode`). Lecture des réponses : `core/audio/NowPlaying.kt`. Pas de Shazam : pas d'accès public autorisé.
  Flux sans titre ICY (vérifié) : Radio France, NRJ / Chérie / Rire, RTL2, Fun, Nova, Jazz Radio, TSF, Infomaniak (titre vide).
- Vidéo du direct de Skyrock (0.2.191) : `live_video` de `skyrock.fm/api/v3/player/onair/national` (`on_air`, `provider`
  « youtube », `external_stream_id` ; relevé pendant Planète Rap le 18/11/2026, lecture intégrée permise) lu par
  `NowPlaying.skyrockLiveVideo`, relu toutes les minutes (`RadioNowPlaying.followLiveVideo`) → `PlayerUiState.radioVideo` ;
  `PlayerScreen` l'affiche par-dessus l'animation avec le lecteur des bandes-annonces (`TrailerBackdrop`, son de la vidéo,
  son de la radio coupé : `PlayerViewModel.radioVideoShown` ; 0.2.192 : OK ne met plus la radio en pause dessous — le bandeau restait « En pause » —, lecteur YouTube dessiné 2 × plus grand puis réduit, `renderScale`, sinon image floue). `radiovision/stream` de Skyrock : clips, liste vide, pas le live.
- Logos des radios : `InternetRadios` (logos officiels de Wikipédia ou des sites des radios ; Wikipédia et ses images
  refusent l'agent d'OkHttp par défaut : client `IMAGE` avec l'agent de l'appli, `HttpClientProvider`) ; radios de la
  playlist : `InternetRadios.logoFor` à l'import (0.2.189 : remplace aussi l'image de la playlist pour une radio connue, ex. drapeau
  de SkyRock FM ; radios Hotmix, 3.0.32 : image de la radio sur hotmixradio.com, `HOTMIX_LOGOS`, par son nom sur le site ou celui
  de son flux ; pas de logo trouvé pour West Coast G-Funk — AzuraCast sans logo — ni Tonic Ska Radio — site refusé d'ici). Wikimedia limite fortement les requêtes depuis le cloud (429).
  Radios françaises ajoutées (`InternetRadios.french`, catégorie `FRENCH_GROUP` rangée dans `RADIO`) seulement si la
  playlist ne les a pas déjà parmi ses radios (`M3uPlaylistLoader`).
- Guides (0.2.178-0.2.179) : `xmltvfr.fr` d'abord, puis `HttpEpgFeedProvider.EXTRA_GUIDES` (Pluto TV, Samsung TV Plus,
  Plex France d'i.mjh.nz ; epgshare01 FR1 et RAKUTEN1), puis le guide du fournisseur (`xmltv.php` du compte Xtream,
  `AppContainer.providerGuide`) ; chacun seulement pour les chaînes encore sans programme (`SourceRepository.importFromFeed`).
  Guides qui déclarent chaque chaîne juste avant ses programmes (Plex, Samsung) : second passage
  (`EpgImportResult.lateChannels`, `EpgLoader.importFile`). Mesurer une source sur la vraie playlist : `EpgProbeTool`
  (test ignoré sans `EPG_PROBE` = TSV des chaînes, `EPG_GUIDES` = guides dans l'ordre ; lancer avec `--rerun`, sinon
  Gradle reprend l'ancien résultat). Écartés le 18/11/2026 : guides étrangers de Pluto/Plex/Samsung (autres grilles sous
  les mêmes noms), epgshare01 BE2/CH1 (peu de chaînes, une fausse association), iptv-org (pas de guide prêt à
  télécharger, seulement un outil à faire tourner soi-même).
  Ordre depuis 0.2.218 : Pluto, Plex, Samsung, epgshare FR1, epgshare Rakuten. Samsung ne couvre que ~6 h à l'avance
  (Pluto ~14 h, Plex et epgshare 3 jours) : chaînes Rakuten vides le soir quand il passait avant Plex (vidéo du 22/11/2026) ;
  Samsung retéléchargé à chaque vérification de 3 h, Pluto toutes les 6 h (`EXTRA_GUIDE_MAX_AGE_MILLIS`). epgshare Rakuten
  a 2 h d'avance sur Plex / Samsung (qui concordent) : à garder en dernier.
- Catégories de films et de séries (0.2.185) : `core/catalog/VodCategories.kt` donne le nom propre (`properName`, table
  `NAMES` des noms vus dans la playlist, sinon écriture normale des majuscules ; redonne le même nom à un nom déjà propre)
  et les catégories d'autres pays (`isFrench` : arabes, maghrébines, turques, polonaises, ramadan ; coréennes gardées).
  Appliqué à la lecture de la playlist (`M3uPlaylistLoader.toChannel` : `groupTitle` propre, colonne `french`) ; les
  catégories masquées sous l'ancien nom sont renommées (`RoomPlaylistStore.renameHiddenContentGroups`). « Contenus
  français seulement » les traite comme des catégories masquées (`HIDDEN_MOVIE_GROUPS`, `HIDDEN_SERIES_GROUPS`,
  `HIDDEN_KIND_GROUPS` de `Daos.kt`). Nouveau nom : augmenter `QualityParser.VERSION`.
- « Déjà vu » en fin de liste (0.2.199) : table `seen_titles` de la base des chaînes (version 15), copie tenue par
  `AppContainer` (`SeenTitles.of` : films vus et séries dont un épisode est vu, moins les reprises) ; tri `SEEN_LAST` /
  `SERIES_SEEN_LAST` dans `pageMovies`, `pageSeries`, `movieRow`, `seriesRow` (le « Déjà vu » lui-même est dans une base à part).
- Rediffusions (0.2.202, badge « Rediffusion » du bandeau du lecteur) : les guides ne les marquent pas (xmltvfr : aucune
  balise `previously-shown` sur beIN) ; `core/epg/Rebroadcast.kt` : annoncée dans le titre / sous-titre, ou rencontre
  (« A / B » dans le titre) dont le même titre a commencé 1 h à 7 jours plus tôt dans le guide (`ProgrammeDao.airedBetween`),
  vu dans `PlayerViewModel.isRebroadcast` ; sur une rediffusion, pas de score dans le bandeau. Score « comme en direct »
  d'une rediffusion écarté : l'heure du coup d'envoi dans la rediffusion est inconnue (risque d'annoncer un but en avance).
- Mi-temps (0.2.232) : temps restant avant la reprise à côté du badge du bandeau (`PlayerMatch.resumeAtMillis`, `MatchScore`),
  estimé par `core/football/HalfTimes` (une seule pour l'appli, `AppContainer.halfTimes`, clé équipes + coup d'envoi) : les
  scores (ESPN, football-data.org) disent seulement « mi-temps ». Pause vue commencer (dernier relevé « 44' » / « 45+x' » et
  premier « mi-temps » à moins de 2 min) : entre les deux ; sinon coup d'envoi prévu + 45 + temps additionnel + 1 min 40 (à la
  pause, ESPN garde la dernière minute de la première période, « 45' » ou « 45+2' » : `LiveScore.clock` la garde ; 2 min sans
  elle). Reprise 16 min après (annonces d'ESPN espacées de 16 à 17 min) ; rien d'affiché une fois l'heure passée. Réglé sur
  les 7 matchs de Ligue des champions du 25/11/2026 relevés toutes les 20 s.
- « Baisser le son des pubs » activé d'office depuis 3.0.49 (demande de l'utilisateur ; « Pendant les pubs » = baisser).
- Écran pendant les pubs (0.2.233, réglage `adScreen`, activé d'office ; seulement avec « Baisser le son des pubs ») :
  `ui/player/AdBoardController.kt` (ouvert quand `adMuted`, direct lu par le lecteur de l'appli, image, sans erreur ; relit
  toutes les 15 s guide, matchs en direct `liveScores.schedule` avec buteurs `ScheduledMatch.goals`, météo, morceau de la
  radio des pubs ; à la fin d'une vraie page, sa durée → `AppContainer.noteAdBreak` / `core/audio/AdBreakDurations`,
  médiane des 10 dernières par chaîne dès 3, préférences `ad_breaks`) et `AdBoardScreen.kt` (fond découpé à la place de la
  pub : `clipPath` `Difference`, la vidéo est dessous). Image du direct : la même vue `AndroidView` réduite
  (`AdBoardLayout.window`, 340 × 191 en haut à droite sur 960 × 540), jamais une autre surface. Fin annoncée par le flux :
  `AdCues.announcedEnd` (`PlayerEngine.adCueRemainingMillis`). Touches (0.2.234) : OK = le bandeau habituel (l'écran
  s'efface dessous, `dimmed`), Retour = `dismissAdBreak` (non compté) ; pas de « pub en grand » (retiré à la demande de
  l'utilisateur), ni « reprend après la pub » / « à la place de la pub ». Morceau de la radio des pubs : suivi par
  `PlayerViewModel.followAdMusicTrack` (titre ICY du flux `AdMusicPlayer.streamTitle`, sinon service de la radio), dans
  `PlayerUiState.adMusicTrack`, montré aussi dans le badge « Pub : radio · morceau » sans l'écran. Image de fond : en vraie
  qualité (24 points agrandis = gros carrés sur la box). Rond de chargement dans la fenêtre de la pub
  (`PlayerOverlay.centerSpinner`). Barres de la radio : `AdMusicPlayer.spectrum` (`SpectrumTap`), horloge
  `SystemClock.elapsedRealtimeNanos` comme `RadioVisualizer`, moyenne par groupe de bandes. Météo (0.2.234,
  `AdBoardWeather.kt`) : fond selon le temps et jour / nuit, ressenti, vent, pluie, humidité, 5 heures, demain. Captures :
  `stillAt` (sinon l'horloge et les barres empêchent le test de finir) ; maquettes et vidéo de démonstration :
  `screenshots/AdBreakMockups.kt` (`AD_VIDEO=1`). Météo : `core/weather/Weather.kt` (Open-Meteo sans clé, gardée 30 min,
  ville `weather_place` cherchée par son géocodage ; le cloud partagé atteint parfois la limite du jour : ne pas s'en
  inquiéter, chaque télé a la sienne).
- Rediffusion d'un match : un match des scores en direct dont le coup d'envoi tombe dans le programme (jusqu'à 45 min avant
  son début) est le direct, même si le guide a déjà eu ce titre plus tôt (avant-match sous le titre du match : PSG – Roma
  « Rediffusion » sans score le 25/11/2026). Le flux nommé « Canal+ Sport 2 » du fournisseur montrait ce soir-là le logo
  « +LIVE 2 » (Lille – Bayern) pendant que le guide annonçait PSG – Roma : erreur du flux ou du guide, pas de l'appli.
- Année de sortie dans la fiche programme : celle du guide (`<date>`, la moitié des films de xmltvfr), sinon celle de la
  fiche TMDB du même titre (`rememberProgrammeYear`, `sameTitleYear` dans `ProgrammeArt.kt`, même cache que l'image).
- Fun Radio / RTL2 : `icecast.funradio.fr` redirige vers `streaming-ice.audiomeans.fr` (paramètres AdsWizz `aw_…` : pubs
  insérées, sans doute seulement en France). « Flux invalide » sur la box le 18/11/2026 : radio de l'appli illisible même en
  HLS → moteur VLC (`UNREADABLE_STREAM_ERRORS`, `handleError`, 0.2.189).
- Radios : pas de détection des pubs sur un flux sans image (`PlayerEngine.radioStream`, 0.2.184 : elle baissait la
  musique entre deux morceaux).
- Télés reliées (0.2.186, Réglages › Télés reliées) : `core/sync/` — `SyncDocument` (dernière écriture gagnante par clé,
  effacements gardés 90 jours ; une télé qui rejoint ajoute ses éléments datés de 1 : les réglages du groupe l'emportent,
  favoris réunis), `SyncKeys` (clés `s` réglage, `k` clé de service, `p` playlist, `f` favori, `h` catégorie masquée,
  `w` « Déjà vu », `r` reprise ; éléments rangés par fournisseur = serveur de l'adresse sans identifiants ni port :
  chaque télé garde son compte, une seule connexion par abonnement), `TvSyncEngine` (chaque télé dépose son document
  complet chiffré AES-GCM `tv-<id>.bin` sur la page filebin du groupe `nixtv-sync-…`, et fusionne ceux des autres ;
  page fermée par filebin — 7 jours sans dépôt ou supprimée, 405 — : page suivante `…-1`, redépôt tous les 3 jours),
  `SyncPairing` (3.0.55, demande du 8/12/2026 « sécuriser à 1000 % » : code à 8 chiffres tiré au hasard à chaque
  « Afficher le code », valable 10 min (`VALID_MILLIS`) et pour une seule télé ; page `nixtv-pair-<sha256 du code>` :
  `offre.bin` (clé publique ECDH P-256 de la télé qui affiche, chiffrée avec une clé tirée du code), `demande-<id>.bin`
  (clé publique de celle qui saisit + son nom), `reponse-<id>.bin` (groupe chiffré avec la clé ECDH commune, ou refus) ;
  nombre de vérification à 6 chiffres tiré des deux clés publiques, affiché sur les deux télés ; rien n'est relié avant
  « Accepter » (`TvSyncEngine.createInvite` / `awaitRequest` / `answer` / `closeInvite`, `join(code, onWaiting)`) ; page
  supprimée après la réponse, à l'expiration, à « Fermer le code » ou en quittant les réglages (`TvLinkController`,
  `NonCancellable`) ; « Annuler » retire la demande. L'ancien code permanent (0.2.226 → 3.0.54, `legacyCode`,
  `nixtv-link-…`) est effacé de filebin par chaque télé à sa première synchronisation (`SyncState.legacyInviteRemoved`) :
  les deux télés doivent avoir 3.0.55 pour se relier. Essais : `TvSyncEngineTest`, `TvLinkControllerTest` (deux télés en
  mémoire), `TvLinkFocusTest`). Appli : `data/sync/RoomSyncLocal` (lecture / écriture des bases et réglages ; playlist ajoutée
  seulement à une télé sans ce fournisseur, jamais retirée ailleurs ; réglages propres à l'appareil :
  `SettingsRepository.DEVICE_ONLY`), `TvSync` (quand : 5 s après un changement, fin de lecture, retour dans l'appli,
  toutes les 5 min ; jamais pendant une lecture), `EncryptedSyncStateStore` (`files/sync`), écran `ui/settings/TvLink.kt`.
  Nouveau réglage partagé : rien à faire ; propre à l'appareil : l'ajouter à `DEVICE_ONLY`.
- Configuration à distance (0.2.194, Réglages › Configuration à distance) : pour installer la télé d'un ami sans y être.
  `core/sync/RemoteSetup.kt` (`RemoteSetupLink` : code à 6 chiffres, page filebin `nixtv-setup-<sha256 du code>`, fichiers
  chiffrés avec une clé tirée du code : `attente.bin` (nom de la télé) → `configuration.bin` (`RemoteConfig` : une playlist,
  réglages, clés, catégories masquées LIVE/MOVIE/SERIES) → `recu.bin` ; page supprimée par celle qui configure dès la
  réponse, sinon 2 min après ; code valable 15 min, renouvelé seul). Télé configurée : `RemoteSetupReceiver` (actif tant
  qu'un écran montre le code : bienvenue, première étape de la configuration rapide sans playlist, page des réglages ;
  coupé sous Robolectric) puis `RemoteSetupApplier` (playlist ajoutée et choisie, ou mise à jour si même fournisseur ;
  configuration rapide marquée faite) ; `NexTvNavHost` recharge alors la playlist. Celle qui configure :
  `ui/settings/RemoteSetup.kt` (`RemoteSendViewModel` : serveur prérempli d'après sa playlist, identifiant + mot de passe
  de l'ami, réglages `SettingsRepository.remoteSetupPreferences` sans les équipes suivies ; « king365 » à la place du serveur =
  King 365 (`isKing`, serveurs de `King`) ; playlist toujours nommée « NixTV » (`REMOTE_PLAYLIST_NAME`) ; QR code d'un formulaire
  sur le téléphone, 0.2.198 : `PhoneSetupServer` + `PhoneForm` (`RemotePhoneForm` → `fromPhone`, plusieurs envois
  acceptés), page `PhoneSetupPage.remoteForm`). Pas de lien durable (≠ Télés reliées).
- Codes d'essai (3.0.59, demande du 9/12/2026 : faire essayer l'appli 24 h à des amis avec un code, sans qu'ils aient l'adresse
  de la playlist) : `core/sync/TrialCodes.kt` — code à 8 chiffres, page filebin `nixtv-essai-<sha256 du code>` : `essai.bin`
  (playlist chiffrée avec une clé tirée du code, durée, date limite de saisie : 6 jours, `VALID_MILLIS`), `pris.bin` (début /
  fin, écrit à la saisie : le code ne sert qu'une fois ; `essai.bin` retiré), `arret.bin` (arrêt ou annulation par la télé
  qui prête ; `essai.bin` retiré). Temps compté sur la télé de l'ami (`TrialUsage` : `elapsedRealtime` dans un même
  démarrage, reconnu par `BOOT_COUNT` ; sinon l'heure, jamais en arrière) : changer l'heure ne rallonge rien. Appli :
  `data/trial/Trials.kt` (`AppContainer.trials`, état chiffré dans `files/essais`) : `redeem` ajoute la playlist « Essai
  NixTV » et la choisit ; `check` (toutes les minutes, et au démarrage dans `StartupViewModel`, sans annonce) la retire à
  la fin, ou dès que `arret.bin` apparaît (vérifié toutes les 5 min, `STOP_CHECK_MILLIS`) ; fin annoncée par
  `TrialEndedDialog` (`NexTvNavHost`), écran de démarrage relancé si c'était la playlist affichée (`Trials.activeRemoved`,
  gardé jusqu'à ce que l'écran le prenne : essai fini appli fermée). État chiffré illisible (trousseau réinitialisé) : les
  numéros des playlists d'essai, notés en clair à côté (`files/essais/playlists.txt`), sont retirés au passage suivant
  (jamais un essai qui reste pour toujours, adresse visible). Jamais d'adresse : `isTrial`
  l'exclut de la sauvegarde (`BackupManager`), des télés reliées (`RoomSyncLocal`), de l'éditeur, du serveur prérempli de la
  configuration à distance, de l'envoi de la liste pour analyse, et elle n'est jamais reprise pour un abonnement installé à
  distance ou restauré (`RemoteSetupApplier`, `BackupManager.restore`) ; liste des playlists : temps restant à la place de
  l'adresse, pas de « Modifier » ; Réglages › Playlist : l'essai à la place de l'abonnement. Écrans `ui/trial/TrialScreens.kt`
  (« Créer un code d’essai », ex-« Prêter mon abonnement » ; « J'ai un code d'essai » sur la bienvenue et dans Réglages › Configuration et sauvegarde).
  Limite dite à l'écran : l'adresse passe sur le réseau de l'ami (flux en http), à ne prêter qu'à des personnes de
  confiance ; l'abonnement n'a qu'une connexion. Essais : `TrialCodesTest` (core), `TrialsTest`, `TrialScreensTest`.
- Premier chargement (3.0.65, code d'essai chez un ami : 25 min d'attente) : l'écran de démarrage ne charge plus que la
  playlist (`refresh(includeEpg = false)`), puis ouvre l'accueil ; le guide suit par `refreshController.refreshEpg(background
  = true)`. `SourceRepository` remet alors `epg.lastSuccessAtMillis` à `null` (guide jamais « à jour » pour ces chaînes, même
  appli fermée avant). Mesuré ici sur la vraie playlist (138 000 entrées, 43 Mo) : playlist 11,5 s, guide 10,3 s (7 serveurs,
  ~280 Mo de XML + guide du fournisseur). L'écran était resté à 2 % (dit le 10/12/2026) : à 2 %, rien de la playlist n'est
  encore reçu (attente de la réponse du serveur). 3.0.66 : délai de lecture des playlists et guides 4 × plus long
  (`NetworkSettings.listReadTimeoutMillis`, 2 min ; un serveur Xtream qui prépare longtemps `get.php` était abandonné à 30 s
  puis redemandé : secours, nouveaux essais) ; écran : attente du serveur avec sa durée (`StartupUiState.waitingSeconds`,
  après 5 s), puis « 12 Mo sur 43 Mo · 250 Ko/s » (`bytesTotal`, `bytesPerSecond`). Serveur sans gzip (43 Mo bruts).
  Si c'est encore long : demander la photo de l'écran de chargement (ce texte dit si c'est le serveur ou la vitesse).
  3.0.67 (téléphone Android d'un ami, fibre : « connexion coupée (SocketException) » à 2 %, écran resté allumé ; ici le serveur
  répond en 3 s, pas d'IPv6, pas de https, pas de reprise `Range`) : la télé qui crée un code d'essai télécharge la playlist et
  la joint au code (`PreloadedPlaylists.pack` : gzip, 43 Mo → 4,4 Mo, `TrialCodes.attachList`, fichier `liste.bin` chiffré avec
  la clé du code, retiré à la saisie et à l'arrêt) ; la télé de l'ami la garde (`files/listes_essai`, 2 jours au plus) et
  `PreloadedContentOpener` (devant le `CompositeContentOpener` d'`AppContainer`, playlists seulement) la lit au premier
  chargement à la place du serveur, puis l'efface une fois lue jusqu'au bout. Sans liste (téléchargement impossible), le code
  marche comme avant. Erreur réseau : `SourceError.Network.cut` (`RESET` / `ABORTED` / `CLOSED`, d'après le message du système,
  `NetworkErrorMapper.cutOf`) et ce qui était reçu avant la coupure (`StartupViewModel.cutNote`) ; écran gardé allumé pendant le
  chargement ; chargement coupé ou figé (20 s sans rien) pendant que l'appli était en arrière-plan : relancé au retour
  (`StartupViewModel.onForeground`). Essais : `PreloadedPlaylistsTest`, `NetworkErrorMapperTest`, `TrialCodesTest`, `TrialsTest`.
- Verrouillage de la playlist prêtée (3.0.60, demande du 9/12/2026) : `TrialCode.sourceId` (0 pour les codes de 3.0.59),
  `TrialsState.lockedSources(now)` (code pas encore saisi et valable, ou essai en cours, d'après l'heure : se déverrouille seul),
  `Trials.locked` / `lockedIds` / `unlock` (arrête les essais et annule les codes de cette playlist ; sans réseau : exception, reste
  verrouillée) ; codes relus toutes les 5 min par `Trials.start` tant qu'une playlist est verrouillée. `StartupViewModel` saute les
  playlists verrouillées ; toutes verrouillées → playlist active effacée et panneau « Playlist verrouillée » (`LockedPlaylist`,
  « Déverrouiller », « Créer un code d'essai »), qui repart seul quand le verrou tombe. `AppNavHost` repart du démarrage si la
  playlist active devient verrouillée (sauf sur l'écran des codes). Liste des playlists : « Verrouillée », la choisir propose
  `UnlockPlaylistDialog`. Essais : `TrialsTest`, `TrialCodesTest`, `StartupErrorTest`.
- Multi-écran (3.0.60, demande du 9/12/2026, abonnement à plusieurs écrans) : options du lecteur › « Multi-écran » (direct avec image)
  → `Routes.MULTIVIEW` (le lecteur se ferme). `ui/multiview/` : `MultiViewViewModel` (jusqu'à 4 écrans, un ExoPlayer par écran créé
  avec `preview = true` : aucun ne prend le son au système, sinon ils se mettraient en pause entre eux ; volume 1 sur l'écran
  sélectionné ou agrandi, 0 ailleurs ; versions en HD au plus, puis plus faibles en cas d'erreur ; connexions rendues à `ON_STOP`) et
  `MultiViewScreen` (grille 2 colonnes à la main, `moveFocus` / `slotRects` ; vidéo en TextureView, `multiview_player_view.xml` : le
  plein écran agrandit le même écran par-dessus les autres, aucune surface ne change ; OK = plein écran, Retour = écran scindé puis
  lecteur normal sur l'écran sélectionné, Menu = changer / retirer / ajouter ; choix des chaînes : favoris puis catégories).
  3.0.62 (photo de la télé Tokai) : jusqu'à 5 écrans, disposition `tileRects` / `rowsOf` (2 ; 2 + 1 ; 2 + 2 ; 3 + 2 ; 16:9,
  lignes centrées, 5 % de marge sur le tour : la Tokai coupait les bords), flèches par la géométrie (`moveFocus(current, rects,
  key)`), plus de case « Ajouter » (touche Menu seulement), choix d'une deuxième chaîne ouvert à l'entrée. Vu sur la Tokai :
  2 directs en même temps. Nombre de flux décodés selon les autres appareils inconnu. Essais : `MultiViewTest`.
  3.0.75 : une seule opération par écran (`launchFor`, la précédente est annulée), `STATE_ENDED` = coupure du serveur (`interrupted`),
  nouveaux essais remis à zéro seulement après 15 s de lecture (`STABLE_MILLIS`), `MultiTile.loading`, catégorie « Récentes »
  (`PickerCategory.recent`).
- Arrêt programmé (`ui/player/SleepTimer.kt`, `AppContainer.sleepAt`) : `rememberSleepTimer` sert au lecteur et au multi-écran ; une
  heure déjà passée à l'ouverture d'un lecteur est oubliée. « Arrêt après ce programme » : `programmeEndOf` (guide, retard du
  différé compris) + `PROGRAMME_END_MARGIN_MILLIS` (5 min).
- Adresse donnée au téléphone (QR codes : playlist, autre télé, musique des pubs) : `LocalNetwork.address`, Wi-Fi ou câble avant un VPN.
- Marges de l'écran (3.0.64, télé Tokai qui coupe le bord gauche) : réglage `screenMargin` (0 à 6 %, Réglages › Affichage,
  propre à l'appareil : `DEVICE_ONLY`), appliqué autour de tout le `NavHost` (`AppNavHost`) sauf sur le lecteur et le
  multi-écran (vidéo en plein écran ; le multi-écran garde ses 5 %). Les fenêtres (`Dialog`) ne sont pas rentrées.
- Écran d'attente du fournisseur (3.0.62, 3.0.72 : « Cette chaîne est momentanément indisponible » d'Atlas sur la Tokai) : le
  flux joue sans erreur, rien ne changeait. `core/stream/StillPicture` (une image 480 × 270 par seconde depuis l'ouverture
  d'une version, carrés de 8 × 8) : écran d'attente = au moins 60 carrés détaillés (texte, dessins) dont le dessin reste le
  même (corrélation), 2 au plus qui changent, 35 % de l'image au plus ; le fond peut bouger. 8 s la première fois, 2 images si
  l'écran est déjà connu (`WaitingCards`, place des carrés détaillés) ; autre image fixe : 12 s, comme avant. Mesuré sur 50
  enregistrements de télévision (archive.org) : 3 fausses alertes sur 1 727 ouvertures. Écran « du fournisseur » : vu sur deux
  chaînes sans mot commun dans leur nom ni même match ; lui seul est gardé (`waiting_cards`) et fait quitter une chaîne en
  pleine lecture (`LOST`), car DAZN montre le sien plusieurs minutes entre deux combats. `PlayerViewModel.onWaitingScreen` :
  autre version (`QualitySwitcher.onWaitingScreen`, pas réessayée avant 1 h ; notée en panne 12 h quand une autre bouge), puis
  chaîne suivante du match (après deux versions) dans le sens du dernier ▲ ▼ ; toutes sur un écran : celle qui a le sien
  propre, sinon celle choisie au départ, et on y reste (`stayOnWaitingScreen`), comme sur une chaîne où l'utilisateur
  revient. 3.0.73 : celle dont le nom annonce le combat d'abord (`MenuMatch.announcedId`) ; tant qu'on reste sur l'écran, flux
  rouvert toutes les minutes (`reopenWaitingScreen`) dans un match, sur une chaîne d'évènement (`LiveVariants.eventSlot`) ou
  sur l'écran connu du fournisseur, jamais sur une radio à l'image fixe. Infos de lecture › « Image » : `UNREADABLE` si l'appareil ne donne pas d'image (`PixelCopy`). Essais :
  `StillPictureTest`, `QualitySwitcherTest`, `PlayerViewModelTest` (« WaitingScreen »).
- VPN (3.0.60) : `Vpn.isVpnApp` écarte les applis qui déclarent un service VPN sans en être (IPTV Smarters et copies : ATLASPRO ONTV,
  KING365TV BOX V4 vues le 9/12/2026) : mot « vpn » (ou WireGuard, WARP…) dans le nom ou le paquet, ou paquet connu
  (`KNOWN_PACKAGES`). Bouton des réglages : `Vpn.systemSettings` (réglages VPN, sinon réseau, sinon paramètres ; aucun → pas de
  bouton). Voyant `VpnLamp` « VPN ON » vert / « VPN OFF » rouge.
- Rangement recalculé sans relire la playlist : `ChannelFilters.rearrange` (au lancement quand `ChannelLineup.VERSION`
  dépasse le `lineupVersion` des réglages). Toute nouvelle règle de `ChannelLineup` : augmenter `ChannelLineup.VERSION`.
- « Chaînes françaises seulement » (réglage) : colonne `french` (section autre que `OTHER` et `GENERAL` « Autres chaînes »,
  0.2.190, dans `ChannelLineup`), masquée
  par `VISIBLE_VERSION` quand `hidden_groups` contient `LIVE_FOREIGN`. La section Foot (`epgChannels`,
  `eventChannelCandidates`) garde toutes les chaînes, masquées en dernier.
- Retour du lecteur à l'accueil : la chaîne regardée (`AppContainer.lastLiveChannel`) et la catégorie où elle a été
  choisie dans le menu des chaînes (`lastLiveCategory`) ; `HomeViewModel.followWatchedChannel` passe l'accueil à une
  catégorie qui la contient (seulement lecteur ouvert, `playbackOpen` : jamais sous les yeux) et note sa place dans
  cette liste (`AppContainer.lastLivePlace`, lue dans la base) ; `TvBody` charge la liste jusqu'à elle,
  `FollowLastChannel` / `restoreFocus` (`FocusMemory.kt`) y posent la sélection (à défaut, sur la première chaîne : une
  sélection perdue ouvrait le menu de gauche de Streaming). Les tests attendent cette place avant le retour (CI lente).
- Volet des catégories de Streaming (0.2.190) : la colonne (`CategoryRail`) s'ouvre déjà défilée sur la catégorie choisie
  (`railIndexOf`), sinon une catégorie loin dans la liste n'existait pas encore et la sélection allait à la recherche. Liste
  d'une catégorie choisie vide moins de 1,5 s (`EMPTY_LIST_CONFIRM_MILLIS`) : pas prise pour une catégorie vide (le volet
  restait ouvert sur la box, cause exacte non reproduite). Rangées de Streaming : `LazyListState` créé sur la rangée de
  `lastOpened` (en plus de `RestoreRow`) ; saut « haut de page → rangée » vu en vidéo sur la box, non reproduit ici.
- Foot (3.0.20, demandes de l'utilisateur du 3/12/2026) : compétitions suivies seulement (`Competition.followed` : championnats,
  Coupe de France, sélections, Ligue des champions ; Süper Lig, Liga Portugal, Ligue Europa et Conférence ne sont plus demandées
  à ESPN ni listées) ; Liga : chaînes « DAZN LALIGA … (LIVE MATCH ONLY) » en tête et ouvertes par défaut (`scheduledMatches`,
  DAZN PPV restait noire) ; chaîne d'un match qui n'a rien montré (erreur, ou rien après `MATCH_START_TIMEOUT_MILLIS` = 10 s)
  → chaîne suivante du match pas encore essayée (`PlayerViewModel.nextMatchChannel`, `matchChannelsFailed` remis à zéro à
  chaque choix de l'utilisateur). Un 404 ou une connexion refusée n'est signalé par ExoPlayer qu'après ~15 s de nouvelles
  tentatives : c'est le délai qui bascule. Lecture par VLC : compte comme « a joué » (`vlcListener.onPlaying` →
  `liveIsPlaying`, sinon la chaîne était quittée au bout de 10 s), VLC en échec → chaîne suivante du match (3.0.22). Carte d'un
  match du lanceur (cible = sa première chaîne) : `launcherRoute` donne le match au lecteur (`pendingMatch`, 3.0.26).
- Matchs dans le lecteur (0.2.235) : le calcul de la section Foot est partagé (`ui/football/FootballMatchesFeed.kt`, sorti
  de `FootballViewModel`) ; `ChannelMenuController.liveMatches` le suit tant que le menu est ouvert ou qu'un match est
  regardé (`state.match`), un calcul par playlist (`feeds`). Chaque match en direct (`menuMatchesOf` : coup d'envoi passé ou
  dans 15 min, pas fini, au moins une chaîne) = `Category.Match` en tête du menu (◀ ▶ entre les matchs), chaînes par
  `ChannelDao.channelRowsById` dans l'ordre du match (`MatchRows`). Zapping : `activeMatch` = match choisi (`zapMatch` :
  section Foot via `AppContainer.pendingMatch` / `FootballViewModel.prepareMatch`, ou catégorie du menu), sinon le match en
  direct sur la chaîne regardée ; ▲ ▼ font le tour de ses chaînes ; une chaîne choisie dans une autre catégorie le coupe.
  Bandeau : `matchPosition` (« Chaîne 2 sur 4 du match »). `Category.Match` n'existe pas à l'accueil (branches vides).
- Zapping (haut/bas, chaîne +/-) : `PlayerViewModel.zap` reste, en boucle, dans la liste d'où la chaîne a été ouverte :
  favoris (`ARG_FAVORITES`), catégorie (`ARG_GROUP` : `Routes.groupPlayer`, depuis `HomeActions.onPlayGroupChannel` et le
  guide), sinon toutes les chaînes ; `playFromMenu` prend la catégorie du menu. Requêtes `ChannelDao.nextChannelId` /
  `previousChannelId` / `listedOrder` (une catégorie ou « Toutes », comme `pageChannels`).
- Versions d'un film (« Titre (Truefrench) », « Titre (FR) », la même en 4K) : `ContentClassifier` retire les mentions du
  titre (`versionOf` donne la mention et la préférence), `MovieCopies` (dans `RoomPlaylistStore.kt`) choisit la copie
  affichée à l'import, les requêtes `MOVIE_IN_GROUP` / `MOVIE_VISIBLE` de `Daos.kt` n'en gardent qu'une par film, la
  fiche propose les autres (`movieVersions`, bouton « Version »). Toute nouvelle règle qui change un titre : augmenter
  `QualityParser.VERSION` (la playlist est relue au lancement) ; `ItemKeyRelinker` rattache les favoris, reprises,
  « Déjà vu » et chaînes récentes enregistrés sous l'ancienne clé (films, séries et chaînes).
- Bibliothèque de pubs fournie (0.2.238) : `assets/ad_prints_seed.bin`, ajoutée une fois à la mémoire de l'appareil
  (`AdPrintStore.addSeed`, `AdPrintLibrary.merge`, à l'essai, datée du rang de l'enregistrement : celles apprises par
  l'appareil restent prioritaires). Refaite avec `AdDeviceReplayTool` (`AD_SEED_OUT`, son des pages des `.truth.tsv`, 5 s
  de marge) et `AdReplayTool` (`AD_TEACH` + `AD_SEED_OUT`, pages annoncées des directs RMC) ; rejouer avec `AD_SEED`.
  Nouvelle bibliothèque : augmenter `AdPrintStore.SEED_VERSION`. Mesuré le 26/11 en croisé (nuits jamais entendues) :
  82 → 85 % et 84 → 86 % des pubs baissées, délai 21 → 16 s et 23 → 19 s, +40 s de programme à tort sur 15 h.
- Directs RMC (repères SCTE) : « programme baissé à tort » y est surtout des bandes-annonces, jeux et pubs que RMC
  n'annonce pas (vu sur les images le 26/11) ; bons pour comparer des qualités (1080p / 360p : 98 / 96 % baissées), pas
  pour compter les bandes-annonces. Enregistrement automatique (0.2.237) : qualité tournante, événement `qualite`.
- Nuit du 25 au 26/11/2026 (box, 0.2.237, qualité tournante, 10 fichiers, vérités dans `tools/ad_truth/`) : appareil 86 %
  des pubs baissées, 852 s de programme à tort (surtout Télématin de France 2 en FHD : logo vu présent / absent toutes les
  30 s, pages rouvertes « logo reparti juste après son retour » ; piste : logo blanc sur le plateau très clair, sous
  `LogoWatcher.WHITE_OUT` = 235 ; non reproduit par le rejeu, donc pas changé). Rejeu du code 0.2.238 (bibliothèque
  fournie) : 88 %, 83 s à tort, délai 8 s. `AdDeviceReplayTool` garde ce qu'il apprend par chaîne **et qualité**
  (événement `qualite`) comme l'appareil (un fichier par adresse de flux) : sinon le logo appris en FHD était cherché en SD
  (France 2 : 460 s « à tort » qui n'existaient pas).
- Nuit du 28 au 29/11/2026 (Fire TV, 3.0.0, automatique 21 h 50 → 2 h 17, TMC, CStar, Gulli, BFMTV, CNews, TF1 Séries
  Films ; vérités dans `tools/ad_truth/`) : appareil 73 % des secondes de pub baissées, 71 s de programme à tort, délai 42 s.
  3.0.5 : bandes-annonces enchaînées sans silence au milieu d'une page ouverte par des jonctions, logo absent → page gardée
  (`trailers`, au plus `TRAILERS_MAX_MILLIS` après la dernière jonction ; CNews 80 → 285 s au rejeu sans bibliothèque) ;
  page ouverte par une pub « à l'essai » et refermée par le logo en moins de 45 s → ce son est oublié
  (`AdVolumeGuard.onPrintRefuted`, `PRINT_REFUTED_MILLIS` ; jingle d'édition de CNews, séquence de Gulli). 3.0.6 : « le logo
  suit les coupures » vaut pour toutes les versions d'une chaîne (`AdMarksStore.channelFollowsBreaks`, clé `chaine:` +
  `channelKey` ; `PlayerEngine.withChannelHabits` ; rejeu : `AdDeviceReplayTool` fait de même) : rejeu de la nuit avec la
  bibliothèque fournie 86 → 91 % baissées, délai 28 → 17 s, à tort 228 → 186 s. Restent : ouvertures tardives juste après
  un changement de chaîne quand le logo n'est pas encore appris.
- Lanceur NixTV Home (3.0.11, `tv.nixtv.launcher`, dépôt `Dayti-0/Nix-Home-TV`, contrat `docs/CONTRAT-NIXTV.md`) :
  fournisseur exporté en lecture seule `launcher/LauncherRowsProvider` (autorité `tv.nextv.app.launcher` : `info`, `channels`
  favoris + programme en cours / suivant, `live` matchs de `FootballMatchesFeed` en cours ou dans 30 min, `resume`, images
  `image/logo|affiche|fond|programme/<numéro>` servies depuis le cache Coil ; 3.0.14 : `backdrop`, `description`, « 2024 · ★ 7,1 » tirés du cache TMDB `METADATA_CACHE_PREFIX` + clé de la reprise, image du programme du guide, jamais leur adresse) ; rangées et `notifyChange` dans
  `launcher/LauncherRows` (calcul des matchs lancé par une demande du lanceur, arrêté 10 min après ou dès une lecture).
  Ouverture : extras `nixtv_ouvrir_type` / `nixtv_ouvrir_id` (`LauncherOpen`, `AppContainer.launcherOpen`, `launcherRoute`
  dans `NexTvNavHost`, lecteur posé au-dessus de l'accueil). Depuis 3.0.56 (demande du 8/12/2026, « que ça reste dans l'appli ») :
  ce lecteur se comporte comme dans NixTV (Retour sur un direct = menu des chaînes, appui long = accueil de NixTV ; un film
  revient à l'accueil de NixTV) ; seule la touche Accueil ramène au lanceur. Avant (3.0.15 → 3.0.55), Retour fermait le
  lecteur et l'activité (`launcherPlayerEntry`, `PlayerScreen.backLeaves`, retirés). Un lecteur resté derrière (touche
  Accueil) ne bloque plus le lanceur : aperçus et calcul des matchs suivent `AppContainer.playbackActive` (lecteurs qui lisent
  ou gardent leur flux : un direct rend sa connexion à `onStop`, un film en pause compte encore), pas `playbackOpen`. Au retour
  dans NixTV, Android appelle `onStart`, puis remet la carte du lanceur (`onNewIntent`), puis `onResume` : la reprise d'un
  lecteur attend donc le premier plan (`AppContainer.activityResumed`, 1 s au plus) et ne rouvre rien si une carte arrive
  (elle va le remplacer ; sinon deux connexions un instant) : `PlayerViewModel.onStart` / `launcherWait`.
  Contrat 3 (`LauncherRows.VERSION`, 3.0.56) : rangée `recent` (dernières chaînes de `settings.recentChannels`, hors
  favorites, 10 au plus, la plus récente d'abord ; `LauncherRows.recent`).
  Contrat 3.1 (3.0.69, sans changer `VERSION`) : les matchs de la rangée `live` portent aussi `preview` (aperçu de la chaîne
  du match, `LauncherRows.live`) ; NixTV Home 1.0.25 l'affiche sur un match sélectionné.
  Aperçu vidéo (3.0.16, contrat version 2 : `docs/CONTRAT-NIXTV-v2.md`) : colonne `preview` des favoris =
  `http://127.0.0.1:<port>/apercu/<jeton>/<chaîne>` ; `launcher/LauncherPreview` relaie la moins bonne version (`liveCall`),
  réécrit les listes HLS (adresses → `/apercu/<jeton>/s/<n>`), jeton renouvelé toutes les 10 min, un seul aperçu, `409`
  pendant une lecture de NixTV (`playbackActive`) ou une ouverture par le lanceur. Le lanceur lit l'aperçu avec le son
  (NixTV Home 1.0.20 : monte en douceur après la première image, coupé par une autre appli qui prend le son). 3.0.17 (contrat 2.1) : le lanceur lie
  `launcher/LauncherPreviewService` (action `tv.nextv.app.PREVIEW`) pendant l'aperçu, sinon Android 12+ gèle NixTV en
  arrière-plan (box Pi 5, 0,7 s après le début) ; fin de liaison → aperçus coupés.
  Tests : `LauncherRowsProviderTest`, `LauncherOpenTest`, `LauncherPreviewTest`.
- Rangées (Streaming, Classique) : ← ne sort jamais d'une rangée vers une autre (`focusProperties.onExit` du `LazyRow` de
  `HomeLayouts`) ; → depuis le menu de gauche revient sur la rangée quittée (`RowJump.focusedRow`, `onExitRight`), 3.0.16.
  Un `focusRestorer` sur chaque rangée cassait les sauts de rangée de Classique (`HomeFocusTest.premium*`) : pas remis.
- Fire TV : au bout d'environ 4 h sans touche, Amazon affiche « Vous regardez toujours ? »
  (`com.amazon.stillwatching/.AreYouStillWatchingActivity`) ; sans réponse, retour à l'accueil Amazon 3 min plus tard (le
  lecteur de NixTV s'arrête, l'enregistrement d'analyse se détache), puis veille 20 min après (`sleep_timeout` = 1200000).
  Vu le 29/11/2026 à 2 h 15 et 11 h 51 (12 coups de midi perdus). Le réglage n'existe pas sur la Fire TV. Le retour
  au premier plan pendant un enregistrement d'analyse (3.0.8, `StillWatching`) est parti avec les enregistrements en
  3.0.55 ; reste `RemoteInput` (dernière touche, notée par `MainActivity.dispatchKeyEvent`). Box (VLC sur TF1, 5 min,
  3.0.3) : aucune ligne `NixTV/Fichiers` (moins de 300 fichiers ouverts) : fuite du 28/11 pas reproduite ainsi.
- « Baisser le son des pubs » (direct et replay seulement, jamais un film : `PlayerEngine.adBreaks`) :
  `core/audio/AdVolumeGuard.kt` reconnaît les **jonctions** entre deux pubs — un silence complet pendant lequel l'image
  change de plan ou montre le carton de la chaîne (`SmallFrame`, images 96 × 54) — et décide selon le logo
  (`LogoWatcher.kt` : gabarit de gradients du logo dans un coin ; affiché = programme, jamais de baisse). Ce qu'une chaîne
  a appris est gardé (`AdMarks` : logo, carton, « le logo suit les coupures » ; `AdMarksStore`, un fichier par flux dans
  `files/ad_marks`). Branché par `AdVolumeControl` / `AdVolumeAudioProcessor` (son décodé) et `VideoFrameSampler` (image
  480 × 270 : une par seconde, dix par seconde pendant un silence — boucle de `PlayerScreen`). La ligne « Pubs » des infos
  de lecture (`AdWatch`) dit ce que la détection voit sur l'appareil : **la demander en photo** quand elle ne marche pas.
  Réglé le 14/11/2026 sur 8 chaînes ; pour rejouer des enregistrements dans le code : `AdReplayTool` (test ignoré sans
  `AD_SAMPLES` ; dossiers contenant `levels.f32` (carré moyen par 20 ms), `frames.gray` (480 × 270, 1 image/s) et
  `small.gray` (96 × 54, 12,5 images/s)). Tout changement de règle : comparer avant / après sur des enregistrements, pas
  seulement sur les tests.
  Deux renforts passent avant ces règles (0.2.153) : les **repères du flux** (`core/audio/AdCues.kt` : balises HLS
  `EXT-X-DATERANGE` SCTE35-OUT, `EXT-X-CUE-OUT/IN`, et messages SCTE-35 « splice insert » d'un flux MPEG-TS ; lus par
  `PlayerEngine.readPlaylistCues` / `readSpliceCues`, donnés deux fois par seconde par `updateAdCues`) décident seuls
  dès que le flux en porte (`AdVolumeGuard.cue`) ; les **pubs déjà entendues** (`AudioFingerprinter` : empreintes
  32 bits toutes les 16 ms ; `AdPrintLibrary` commune à toutes les chaînes, fichier `files/ad_prints/library.bin`
  via `AdPrintStore` ; `AdPrintWatch` par flux) ouvrent la page en 2-3 s. Apprentissage à la fin d'une page sûre
  (`AdVolumeGuard.onBreak`) : annoncée par le flux (morceau « sûr ») ou ouverte par logo / carton et refermée par le
  retour du logo (« à l'essai » : ignoré sous le logo, oublié s'il y repasse). Lignes « Repères de pub » et « Pubs déjà
  entendues » des infos de lecture : les demander en photo (on ne sait pas encore si le fournisseur laisse les repères).
  Notation : `AdReplayTool` lit aussi `audio.s16` (11 025 Hz mono) et `tags.tsv` (balises HLS datées : vérité de
  référence), options `AD_PRINTS`, `AD_TEACH`, `AD_CUES`, `AD_WINDOW` ; enregistreur des directs publics :
  `tools/ad_record.py` (ffmpeg ; lancer 2 h sur plusieurs chaînes en parallèle).
- Touches « Lecture » / « Pause » (3.0.13, `PlayerViewModel.mediaKey`, `PlayerScreen.mediaKey`) : « Lecture » ne fait que
  lire, « Pause » que mettre en pause (seule « Lecture/Pause » bascule). La télé Sony envoie « Lecture » en HDMI-CEC quand la
  Fire TV prend la main : NixTV la traitait comme « Lecture/Pause » et mettait le direct en pause (Fire TV restée en pause
  sur TF1 une nuit entière, 30/11/2026). Mesure du 1/12/2026 (Fire TV sur RMC Story, comparée aux pages annoncées) : 94 %
  des secondes de pub baissées, ~14 s de programme en trop, ouverture 4 et 10 s après le début. Le 15/11/2026 sur RMC Story
  / Découverte / Life : sans renfort 81 % des secondes de pub baissées (délai moyen 21 s), avec les repères 100 %. Les
  baisses « à tort » restantes, vues sur les images, étaient des bandes-annonces de la chaîne entre deux programmes.
- Enregistrement d'analyse fait sur l'appareil (0.2.154 → 3.0.54) : **retiré en 3.0.55** (8/12/2026, appli partagée :
  rien ne doit partir sur un serveur), avec l'enregistrement automatique (zapping toutes les 30 min), l'envoi sur filebin
  (`AdUploads`), le choix de l'emplacement, la moins bonne qualité pendant l'enregistrement et la commande `/analyse`
  (`tools/ad_fetch.py`, `ad_sheets.py`, `ad_errors.py`). Au lancement, `AppContainer.start` efface `files/ad_recordings`,
  `files/ad_tested.tsv` et les réglages `SettingsRepository.RETIRED` (aussi dans `OBSOLETE` : jamais synchronisés ni
  exportés). Restent pour les anciens enregistrements : `AdDeviceReplayTool`, `AdReplayTool`, vérités `tools/ad_truth/`.
  Ne pas remettre d'enregistrement ou d'envoi sans demande explicite.
- Musique pendant les pubs (0.2.159, réglage « Pendant les pubs » `AdSound` : baisser / radio / ma musique) :
  `player/AdMusic.kt` (`AdRadios` Radio France sans pub, `AdMusicLibrary` dossier `files/ad_music` rempli depuis le
  téléphone par `PUT …/musique/<nom>` sur le serveur local `AdMusicShare` (réseau de la maison, code dans l'adresse, QR
  code), plus `NixTV/musique` des clés USB (Android 11+ : « Accès à tous les fichiers », ligne `settings_ad_music_usb_allow`),
  `AdMusicPlayer` second ExoPlayer sans focus audio, fondus) ; branché par `PlayerViewModel.updateAdMusic` (boucle de
  0,5 s) ; `AdVolumeControl.muteAds` coupe la chaîne au lieu de −24 dB. « Ce n'est pas une pub » :
  `AdVolumeGuard.dismiss` (3 min sans nouvelle page, les repères du flux décident toujours).
- Nuit du 15 au 16/11/2026 enregistrée sur la box (13 fichiers, 10 h 40, 9 chaînes, appli 0.2.162) ; vérité relevée à l'œil
  sur les vignettes (`<nom>.truth.tsv`, planches faites par un script Python : une vignette toutes les 20 s, bordure
  rouge quand l'appareil baissait). `AdDeviceReplayTool` avec `AD_KNOWN=1` (premier passage qui apprend logo et carton de
  chaque chaîne, comme l'appareil) : 68 % → 81 % des secondes de pub baissées, programme à tort 183 → 249 s sur 8 h, avec
  0.2.166 : logo revu ≥ 3 s pour fermer (`LOGO_BACK_MILLIS`), page rouverte si le logo repart dans les 20 s
  (`REOPEN_MILLIS`, des pubs « montraient » le logo 3 à 11 s : pages morcelées sur W9, M6, TF1 Séries Films), et logo
  parti depuis 20 s sur une chaîne où il suit les coupures = page de pubs sans jonction (`LOGO_ONLY_MILLIS`, bandes-annonces
  enchaînées sans silence sur TF1). Restent difficiles : les pubs juste après un changement de chaîne, les bandes-annonces
  de fin de page, et le début d'un dessin animé de 6ter pris pour une pub (logo de la chaîne remplacé).
- Journée du 16/11/2026 (box en automatique 0.2.166 → 0.2.169, Fire TV sur M6 ; 6 h) : appareil 83 % des secondes de pub
  baissées (fichiers avec décisions), programme à tort surtout sur France 2 (météo, jeu) par « logo parti depuis 20 s » :
  0.2.171 referme une telle page sans jonction en 30 s (`LOGO_ONLY_HOLD_MILLIS`) et ne la rouvre plus ainsi 15 min
  (`LOGO_ONLY_PAUSE_MILLIS`) ; rejeu sur 20 h : programme à tort 1010 → 676 s, pubs baissées 79 → 78 %. (Commande
  `/analyse` retirée en 3.0.55 ; vérités dans `tools/ad_truth/`.)
- Soir du 16/11/2026 (box : CNews, LCI, T18, Novo19 ; Fire TV : M6, RMC Sport / Eurosport ; 3 h, appli 0.2.169) : appareil
  92 % des secondes de pub baissées, 105 s de programme à tort (80 s sur LCI, « logo parti » : corrigé par 0.2.171). Rejeu des
  11 fichiers encore sur filebin avec le code 0.2.171 : 85 % baissées, programme à tort 411 → 105 s. Le rejeu ne sait pas ce
  que l'appareil a appris les jours d'avant (logo de TF1 qui suit les coupures) : il ouvre plus tard que lui sur TF1.
  `AdDeviceReplayTool` prenait le nom de la chaîne précédente pour un flux changé moins d'une seconde après le début du
  fichier (Gulli appris comme TF1 : 283 s à tort qui n'existaient pas) : corrigé. Reste : une page de CNews refermée en
  pleine pub après 80 s sans jonction (« logo toujours absent »), puis rouverte 45 s plus tard.
- Nuit du 16 au 17/11/2026 (box en automatique 0.2.172 partie d'une liste hors TNT : beIN Sports, E!, Novelas, chaînes
  « 24/24 » de M6+ ; Fire TV : L'Équipe, Novo19 ; 6 h 25) : appareil 87 % des secondes de pub baissées, ~250 s de programme
  à tort (rugby après une page sur beIN, logo différent : 80 s ; ouverture « carton » juste après l'écran « M6+ revient dans
  un instant » : 50 s ; fermeture tardive sur Novo19, logo pas encore appris : 50 s). Les chaînes « 24/24 » n'ont pas de pubs,
  seulement cet écran fixe (pas compté comme pub). `AdRecorder.newStream` ne notait pas le retour du son à un changement de
  flux : la baisse semblait continuer sur la chaîne suivante (40 s « à tort » qui n'existaient pas). Corrigé en 0.2.173 ;
  `AdDeviceReplayTool` et `ad_sheets.py` lisent aussi « flux » comme son remonté pour les anciens fichiers.
- 16 au 18/11/2026 (box en automatique 0.2.169 → 0.2.176, 26 fichiers, 15 h 30, relevés dans `tools/ad_truth/`) : appareil
  88 % des secondes de pub baissées (93 % sans un bloc de bandes-annonces de France 5, indétectable), 329 s de programme à
  tort, délai moyen 28 s. Le rejeu (« ici », 81 %) ouvre plus tard : il ne sait pas ce que la box a appris avant. Corrigés en
  0.2.180 : découpage en fichiers d'une seconde après 2 h sur une chaîne (`AdRecorder.recordedMillis` lisait l'horloge de la
  détection, qui compte depuis l'ouverture de la chaîne) ; chaînes « 24/24 » de M6+ sans détection (`AdFreeChannels`).
  Restent : courts programmes parrainés entre deux pubs (« Petits plats » de Laurent Mariotte sur TF1), documentaire de T18
  repris après une page (logo inconnu), premières secondes d'une page après un changement de chaîne.
- 18 et 19/11/2026 (box en automatique, 0.2.176 → 0.2.185 le 18, 0.2.197 la nuit du 19 ; 15 fichiers, 12 h, relevés dans
  `tools/ad_truth/`) : la nuit, peu de pubs (appareil 46 % des secondes de pub baissées, 61 s de programme à tort) ; le 18,
  78 %. Pages ouvertes au départ du logo (« logo parti depuis 20 s ») refermées faute de jonction en pleines bandes-annonces
  enchaînées sans silence (CNews : bandes-annonces Canal+ ; TMC) : 0.2.200 les garde ouvertes tant que l'image change de plan
  comme elles (`TRAILER_CUTS` = 12 changements en 30 s, au plus 2 min 30 : `TRAILERS_MAX_MILLIS` ; météo ou générique : 1 à
  3, bandes-annonces : 14 à 26). Rejeu des 52 fichiers : 74,5 → 77,7 % baissées, programme à tort 1046 → 1251 s, dont 174 s
  sur T18 où le rejeu lit mal le logo (la box le voyait). Restent : bandes-annonces de LCP (logo affiché dessus), page
  France TV de nuit sur France 3, « Petits plats » de TF1, premières secondes de chaque page.
- 20/11/2026 (box, TF1, « Bonjour ! » vers 10 h 13) : page de pub ouverte en plein programme, logo « TF1 DIRECT » à l'image,
  cause exacte inconnue (pas d'enregistrement). 0.2.203 : autre qualité de la même chaîne (`continueStream`) → logo à revoir
  (`LogoWatcher.recheck` : dit absent jusqu'à être revu, réappris s'il ne l'est pas en 2 min ; `AdVolumeGuard.versionChanged` :
  son absence ne compte pas avant) ; pub déjà entendue jamais retenue sous le logo d'une chaîne où il suit les coupures ; ligne
  « Pubs » des infos de lecture avec ce qui a ouvert la page (`AdDetails.openedBy`, `AdOpening`) : la demander en photo.

## Essais sur de vrais flux

- La variable `NEXTV_M3U_URL` de l'environnement donne la playlist (se présenter comme l'appli : agent `NixTV/1.0`). La
  liste des chaînes et l'état du compte passent ; **la vidéo est refusée depuis le cloud** (erreur 511, machine hors de
  France) : ne pas chercher à contourner. L'abonnement n'a qu'une connexion : ne rien ouvrir si `active_cons` vaut 1.
- À la place : les directs publics officiels des chaînes (liste `iptv-org.github.io/iptv/countries/fr.m3u`, ne garder
  que les serveurs des chaînes elles-mêmes). Joignables le 14/11/2026 : RMC Story, RMC Découverte, RMC Life, L'Équipe,
  BFM 2, TV Monaco, Euronews, Fréquence Novelas. Les trois RMC annoncent leurs pages de pub dans la liste HLS
  (`EXT-X-DATERANGE` … `SCTE35-OUT`, début et durée) : une vérité de référence toute faite.
- TF1, M6, France Télévisions : aucun flux public lisible d'ici (DRM, France seulement), et le téléchargement
  d'archives vidéo a été refusé par la sécurité de la session. Leurs pages de pub n'ont donc pas été mesurées.
- Second abonnement « Iron TV » (Xtream, variable `NEXTV_IRON_M3U_URL`, jamais écrite nulle part) : serveur derrière
  Cloudflare, qui refuse le cloud (« Sorry, you have been blocked », playlist comme `player_api.php`, 5/12/2026). Sa liste
  vient de la télé : Réglages › Configuration et sauvegarde › « Envoyer la liste pour analyse » (3.0.42, déplacé en 3.0.49 ; `PlaylistOutline` : noms,
  catégories, `tvg-id`, forme des adresses `live/u/p/123.ts`, sans serveur ni identifiants) → page filebin
  `nixtv-liste-<code>`, fichier `liste.m3u.gz` (code de 8 signes affiché, en minuscules sans tiret dans l'adresse).
  Rangement par l'appli : `PlaylistLineupTool` (`LINEUP_PLAYLIST` = adresse locale de la liste, `LINEUP_OUT` = TSV) ;
  guide : `EpgProbeTool`. 3.0.43 (liste du 5/12/2026, ~103 000 entrées) : noms « FR:Canal.Cinema.QHD » et fautes de frappe
  corrigés à la lecture (`LiveVariants.readableName`, table `TYPOS`, seulement les noms « FR: » pour les règles risquées) ;
  écritures d'une même chaîne regroupées par `ChannelLineup.mergeVersions` (identité : numéro TNT, chaîne connue, Canal+,
  sinon clé sans espaces, parenthèses comprises ; jamais une radio ajoutée par l'appli) avec favoris rattachés par
  `keyIdentity` (`ItemKeyRelinker`) ; « CR: » dans une catégorie d'outre-mer (« CANAL+ CARAIBE ») = Outre-mer ; chaîne « FR: »
  sans thème d'une catégorie gardée (« FRANCE VIP ») reste française. Sur King, seulement 7 clés changées (vérifié avant /
  après). Onglet « Iron » de l'éditeur : `IntegratedProvider` (`King.kt`, objets `King` et `Iron`), serveurs par le secret
  CI `NEXTV_IRON_SERVERS` (l'utilisateur doit l'ajouter lui-même : la session n'a pas accès aux secrets GitHub).
  Serveurs du moment (3.0.45, `ProviderHosts`) : comme l'appli Iron (vu à Wireshark : `GET /api/host.php` en clair à chaque
  démarrage, réponse JSON `su` = serveur, `su2` = secours, `ac` = page des codes d'activation), NixTV lit au lancement
  l'adresse du secret `NEXTV_IRON_HOST_LOOKUP` (King, 3.0.53 : demande signée « getappdns », secrets
  `NEXTV_KING_HOST_LOOKUP` et `NEXTV_KING_LOOKUP_*`), garde les serveurs dans `files/providers/` ; une playlist sur un
  serveur qui n'est plus annoncé passe sur le nouveau (`syncMirrors`, `formerServers`) et se relit. Lecture des
  réponses : `announcedServers` (adresses sans chemin).
  Le 5/12/2026, l'utilisateur a supprimé le secret `NEXTV_IRON_SERVERS` : Iron ne connaît ses serveurs que par cette
  réponse (attendue au démarrage tant qu'aucun n'est connu, puis gardée dans le fichier). 3.0.46, à sa demande : ensuite, pas de
  question à chaque démarrage ; redemandée quand la playlist ne charge plus (`followMoved`, `StartupViewModel`) et au plus une
  fois par jour en arrière-plan (`checkDue`). King : son appli demande ses serveurs en https (api02.ottrun.com), illisible.
  Serveur King vu à Wireshark le 5/12/2026 (celui de l'appli King, port 80, autre que celui de la playlist enregistrée) : secret
  `NEXTV_KING_NEW_SERVERS`, lu devant `NEXTV_KING_SERVERS` (que l'utilisateur ne peut pas relire pour le compléter).
- Troisième fournisseur « Atlas » (essai de 24 h du 7/12/2026, Xtream ; identifiants donnés par l'utilisateur, jamais écrits
  nulle part) : playlist lisible d'ici (~219 000 entrées, 3.0.50). Catégories par qualité sans pays dans les noms (« FRANCE
  HD / FHD / SD / H265 », « 4K UHD », « NEWS », « KIDS », « DAZN FRANCE ») ; `LiveVariants.readableName` retire « NEWS | »,
  « KIDS-FR | » (pays gardé), « DAZN | » et les numéros de Samsung TV Plus (« 742. ») ; « ⓈⓊⓅⒺⓇⒽⒹ » = FHD (lettres cerclées
  de `QualityParser`) ; catégorie « Radio » = radios (`ChannelLineup.isRadioGroup`, `separateRadios` : clé « … radio » quand
  une télé porte le même nom ; guide : `isRadioRow`) ; « ICI Alsace » = France 3 Alsace hors catégorie de radios
  (`FranceRegions.regionOfIci`, `iciVariantKey`, `regionOfKey` ; réglage de région : `franceTroisCandidates`,
  `ChannelFilters.regionOf`) ; chaînes de matchs « DAZN FR 14| match | ligue (date) » : clé du créneau (`LiveVariants.eventSlot`,
  `eventTitle`) ; catégorie sans pays française seulement si la moitié de ses chaînes sans pays sont connues (`frenchGroups`) ;
  chaîne sans thème : mots du nom (`NAME_SECTIONS`, `NAME_PARTS`), famille (`FAMILY_SECTIONS`, début d'un nom connu), sinon
  thème des voisines de sa catégorie (`themeFromNeighbours`) ; guide : identifiants Samsung TV Plus (« FR1400002XF »)
  seulement par identifiant (`EpgImporter.SAMSUNG_ID`). Mesuré sur la vraie liste : 1560 → 1905 chaînes françaises
  rassemblées, 1465 → 1479 chaînes avec guide. Films et séries : « FR · » retiré, autre pays en tête (« ES · Films ») =
  étranger (`VodCategories.COUNTRY_TAG`).
  Serveur d'Atlas (appli d'origine 4.0.2 décompilée + captures Wireshark du 8/12/2026) : au démarrage, `MyApplication`
  demande à AWS AppSync (GraphQL `GetSmartersNew`, clé d'API dans l'APK) l'adresse d'enregistrement du moment (`config1`,
  le `smartersapi-android.servep2p.com` vu dans les `Client Hello`) ; à défaut, repli `api-android.whmcssmarters.com/?/Android`.
  L'enregistrement (`SplashActivity.g1`/`g2`) est un POST Form (okhttp, agent « IPTV Smarters Pro ») : `m=gu`, `k`=clé,
  `sc`=md5(`clé*sel-u-r-av-unknown-d-do`), `u`=identifiant du compte, `pw=no_password`, `r`=aléatoire [10000, 8388599],
  `av`=version de l'appli, `dt=unknown`, `d`=appareil, `do`=version Android ; la réponse est la liste des serveurs du compte
  séparés par virgules (le 1er = principal, les autres = secours), celle que montre la capture via `player_api.php`. La vidéo
  `live/…/<n>.ts` y répond 302 vers un serveur à jeton (différent à chaque ouverture). Clé, sel et clé AppSync sont dans
  l'APK (jamais dans le dépôt public : dans des secrets CI). À la différence de King/Iron (serveurs du fournisseur, demandés
  une fois), la recherche d'Atlas dépend du compte (`u` dans la signature) : `ProviderHosts` fournit l'identifiant de la
  playlist Atlas enregistrée (`AppContainer`), au plus une fois par jour en arrière-plan, et jamais si aucune playlist Atlas.
  Implémenté en 3.0.54 (`IntegratedProvider.FormLookup`, `ProviderHosts.atlasRequest` / `atlasServers` ; la réponse JSON est
  vérifiée `sc = md5(su*sel*aléatoire)` comme l'appli) : secrets CI `NEXTV_ATLAS_HOST_LOOKUP` (URL d'enregistrement, p. ex.
  `http://api-android.whmcssmarters.com/?/Android`, repli de l'appli ; l'appli prend sinon celle d'AppSync, non reproduite —
  AppSync GraphQL avec clé d'API, serveur actuel `servep2p`), `NEXTV_ATLAS_LOOKUP_KEY`, `NEXTV_ATLAS_LOOKUP_SALT`,
  `NEXTV_ATLAS_LOOKUP_VERSION` (version de l'appli Atlas). Vides : Atlas garde `NEXTV_ATLAS_SERVERS`. Non vérifiable depuis le
  cloud (backend Smarters refusé, vidéo hors de France) : signature et lecture de la réponse testées en local
  (`KingAccountTest`). 3.0.54 interrogeait `whmcssmarters` (repli) qui ne connaît pas le compte → 404 / mauvais serveur sur la
  télé : le secret `NEXTV_ATLAS_HOST_LOOKUP` a été mis sur l'adresse d'enregistrement du compte `smartersapi-android.servep2p.com`
  en 3.0.57 (demande de l'utilisateur : recherche automatique seulement, pas de serveur figé dans `NEXTV_ATLAS_SERVERS`).
- Diagnostic « Recherche du serveur » (3.0.58, Réglages › Réseau, sous la carte DNS ; carte seulement si un fournisseur intégré
  est suivi) : `ProviderHosts` garde le résultat de la dernière recherche par fournisseur (`lastResult`, `LookupResult` :
  serveurs trouvés, compte trouvé ou non, code HTTP, issue `OK` / `NO_ACCOUNT` / `NO_RESPONSE` / `HTTP_ERROR` / `EMPTY` /
  `NETWORK_ERROR`) ; `SettingsViewModel.serverLookup` / `checkServers` (bouton « Vérifier maintenant » : relance
  `refresh()` + `syncMirrors`) ; `SettingsScreen.ServerLookupCard` montre, par fournisseur, le serveur actuel (adresse sans
  identifiants) et ce que la recherche a donné. Rien de secret affiché. Essais : `KingAccountTest` (enregistrement du résultat).
- Écran d'erreur de chargement d'une playlist (`ui/startup/StartupScreen.kt`, `StartupErrorPanel`) : bouton « Réglages »
  (`startup_open_settings`, 3.0.58) en plus de Réessayer / Choisir une playlist, pour atteindre le DNS ou le diagnostic serveur
  quand rien ne charge (`StartupScreen(onOpenSettings = …)` → `NexTvNavHost` navigue vers `Routes.SETTINGS`, qui marche sans
  playlist chargée, comme `WelcomeScreen`). Essai : `StartupErrorTest`.
