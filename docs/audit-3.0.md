# Audit pour la 3.0 (28/11/2026)

Demande de l'utilisateur : audit complet et autonome, corrections publiées en petites versions (0.2.240…), puis la
3.0.0 (bugs visuels, fluidité des petites Fire TV, nouveau look, nouvelles fonctions, nettoyage du code). Les données de
NixTV sur les télés ne sont jamais effacées.

Sources :
- **Télés** (session lancée sur le Pi 4 relais, NixTV 0.2.239) : box Pi 5 en interface Streaming, Fire TV Stick Lite
  (`AFTSS`, Android 9) en interface Classique.
- **Captures** des 100 écrans (`TvScreenshots`, 960 × 540).

État : ☐ à faire, ☑ corrigé (version), ✗ écarté (raison).

## Défauts visuels

- ☑ (0.2.240) Affiche sans image (et légende des affiches étroites) : titre coupé au milieu d'un mot (« Opérati / on Mistral »,
  « Les Héritier / s ») dans les grilles Live Center. → `WholeWordsText` (police réduite tant qu'un mot ne tient pas).
- ☑ (0.2.240) Bandeau du lecteur en pause / en différé : « OK long pour revenir au direct » dans la ligne des pastilles repoussait
  le débit sur une deuxième ligne. → sous le programme.
- ☑ (0.2.240) « Recherche Globale » → « Recherche globale ».
- ☑ (0.2.240, marge entre les deux ; à revoir sur la télé) Menu des chaînes du lecteur : l'horloge chevauche la rangée des catégories (« Séries et divertisse… »), box et Fire TV.
- ☑ (0.2.240, dégradé plus sombre dès le haut du texte) Bandeau du direct sans fond sombre sur la Fire TV (Classique) : texte blanc illisible sur une image claire.
- ☑ (0.2.241, une ligne de résumé de moins sous un titre sur deux lignes) Séries (Streaming) : haut de page tassé, le texte touche « Top 10 », titre de la série n° 1 coupé.
- ☑ (3.0.0, à revoir sur la box : la vidéo n'apparaît qu'après 0,9 s de lecture) Bande-annonce de fond : gros bouton « pause » de YouTube visible 1 à 2 s.
- ☑ (0.2.240, ligne réservée) Accueil Classique : les nombres (chaînes, films…) et la date d'abonnement arrivent ~3 s après, les titres sautent.
- ☑ (0.2.246 : une chaîne est sélectionnée dès l'ouverture) Aperçu noir et vide tant qu'aucune chaîne n'est sélectionnée (Classique, TV).
- ☑ (0.2.241 pour les noms ; logos HOTMIXRADIO pas encore) Radios de la playlist : noms en majuscules (« EUROPE 1 RADIO »), logo drapeau pour les HOTMIXRADIO.
- ☑ (0.2.241 pour l'heure ; « .. » à décrire plus précisément) MMA : « .. » devant les horaires de diffusion ; heure du gala Hexagone fausse (11:21 au lieu de 20:30).
- ☑ (3.0.4, `ButtonRow` : jamais un bouton seul sur la dernière ligne) Fiche de film : l'étoile des favoris seule sur une deuxième ligne quand les boutons ne tiennent pas.

## Défauts de fonctionnement

- ☑ (0.2.240, frise figée à la première sélection) Guide TV ouvert sur 05:00-07:00 à 11:02 (programme de TF1 commencé à 05:50) : se placer sur l'heure actuelle.
- ☑ (0.2.240, une copie par épisode, version française d'abord ; pas encore de choix de version) Fiche d'une série : épisodes en double (deux copies du fournisseur), sans titre ni image → une carte par épisode,
  choix de la version comme pour les films.
- ✗ (non reproduit sur la box en 0.2.241 : ← ouvre le volet, la grille ne bouge pas) Grille des chaînes (Streaming) : ← depuis la 4e colonne fait glisser toute la grille, la sélection reste en 4e colonne.
- ☑ (0.2.243 Films et Séries, 0.2.246 TV) Classique : sélection sur « ← Menu » à l'ouverture de TV et de Films (un appui de plus pour atteindre le contenu).
- ☑ (0.2.243 : « Rechercher » referme le volet, titre « Recherche : « … » » ; à revoir sur la liste des chaînes de Streaming) Recherche de chaîne dans le volet des catégories : résultats seulement en quittant le volet, filtre invisible ensuite.
- ☑ (0.2.241 résultats cachés ; 0.2.243 calendrier gardé sur l'appareil) MMA : 15-20 s de chargement avec « 0 » partout (garder le dernier calendrier) ; vainqueur affiché pour un gala
  annoncé « en différé ».
- ☐ Fausse page de pub sur M6 au début de « 66 minutes » (~30 s), cause inconnue (pas d'enregistrement).
- ✗ (avant Android 11, rien ne distingue un arrêt forcé d'une fermeture par le système : même signal) « Dernier incident » : une fermeture forcée (Android 9, sans `ApplicationExitInfo`) passe pour un plantage.

## Fluidité et mémoire (mesures du 28/11)

| | Box | Fire TV |
|---|---|---|
| Ouverture à froid | 0,45 s ; accueil ~2 s, aperçu ~6 s | 1,1-1,2 s |
| Images saccadées : accueil | 6,8 % | 11 % |
| Liste des chaînes / menu du lecteur | 2,8 % | 67 % / 62 % |
| Guide | 19,6 % | 40 % |
| Films | 3,8 % | 84 % |
| Radio (vinyle) | 0 % | 99,8 % |
| Mémoire : accueil / direct / radio | 140 / 250 / 225 Mo | 93 / 165 / 218 Mo |

- ☑ (0.2.240, 20 images/s, vinyle simplifié ; à remesurer) Fire TV : animation des radios trop lourde (viser 15-20 images/s).
- ☑ (0.2.245, à remesurer : affichage allégé sur les petits appareils, sans fondus hors écran ni ombre ; mesure 0.2.241 : temps surtout dans la puce graphique, ~14 ms par image, fil principal léger) Fire TV : listes de chaînes, films, guide saccadés.
- ☐ Fire TV : la mémoire de l'appli monte à chaque écran (93 → 218 Mo en 7 min).
- ☑ (0.2.240, ouvert en arrière-plan au lancement ; à remesurer) Box : cache disque de Coil (`DiskLruCache`) bloqué ~2,2 s au démarrage (« Long monitor contention », 6 en attente).
- ✗ (déjà le cas : l'aperçu ne démarre qu'après 0,9 s sur la même chaîne, `PREVIEW_DELAY_MILLIS` ; défilement lent touche par touche seulement) Aperçu changé à chaque appui pendant le défilement : attendre que la sélection s'arrête.

## Améliorations proposées

- ☑ (0.2.243 : « Me rappeler » ; « Depuis le début » existait déjà pour les chaînes avec replay) Fiche d'un programme du guide : « Rappel » (prévenir au début) et « Regarder depuis le début ».
- ✗ (pas un défaut : la tuile MMA du menu Classique est là sauf si « MMA » est coupé dans Réglages › Affichage, réglage partagé par les télés reliées ; vérifié sur la capture `05p_menu_premium`, 2/12) MMA dans le menu Classique (absent sur la Fire TV).

## Vérification de la 0.2.241 sur les télés (28/11)

- Box : guide à l'heure actuelle, épisodes uniques, bandeau en pause, heure du menu des chaînes, « Europe 1 », haut de la page
  Séries : corrigés. Plus de « Long monitor contention » au démarrage (469 ms à froid).
- Fire TV : tuiles du menu Classique stables, bandeau lisible sur image claire : corrigés.
- Restaient : « .. » à la place du nom de la chaîne dans une carte MMA (0.2.244), noms HOTMIXRADIO (0.2.244), bouton pause
  de YouTube dans la bande-annonce de fond (pas encore), sélection sur « Menu » en Classique (0.2.243 pour Films / Séries).
- Nouveau : menu des chaînes figé sur la Fire TV avec un match en direct (mémoire Java pleine, nettoyée toutes les 0,4 s) →
  0.2.244 : le menu ne cherche plus que les matchs des prochaines heures (il relisait une semaine de programmes).
- Nouveau : Retour sur un direct ouvre et ferme le menu des chaînes, rien ne disait comment quitter → 0.2.245 (indication).

## Audit du 2/12/2026 (sans les télés : Pi relais arrêté le 1/12)

Sources : code, tests (Robolectric), captures de la CI (`screenshots`) et rapport du lint.

- ☑ (3.0.20) Guide : → sur une chaîne dont le guide est terminé, ou sur le dernier programme d'une ligne, faisait sauter la
  sélection sur une autre chaîne ; une case plus large que l'écran (programme de plusieurs jours) aussi avec ← et →.
  Trouvé par `GuideStressTest` (80 chaînes aux guides imparfaits : trous, chevauchements, cases vides ou à l'envers,
  doublons) ; aucun plantage en descendant jusqu'en bas, la cause du plantage de la Fire TV « après la 25e chaîne » reste
  inconnue (photo de « Dernier incident » à demander).
- ☑ (3.0.20) Guide : aucune sélection à l'ouverture quand la première chaîne n'a pas de programme en cours.
- ☑ (3.0.20) Live Center, « Reprendre la lecture » : légende coupée net après « S01E08 · » (une seule ligne).
- ☑ (3.0.20) Téléphone : onglet de la section choisie caché sous l'heure (la rangée ne défilait pas jusqu'à lui ;
  `bringIntoView` la faisait défiler jusqu'au bout, d'où un calcul explicite).
- ☑ (3.0.20) Fiche d'un film : « (1 votes) ».
- ☑ (3.0.20) Sélection posée trop tôt, sans effet ni repli : depuis Compose 1.9, `requestFocus()` sur un élément pas encore
  composé rend `false` au lieu de lever une exception. Fenêtres de choix des réglages ouvertes sur le premier choix (pas celui
  en cours, vérifié par `ChoiceDialogFocusTest`), mise à jour sur « Plus tard », « Ce soir » sans sélection, retours dans
  Foot / MMA / « Ce soir » sans la reprise prévue, menu des chaînes sans repli. → `requestFocusWhenReady()`.
- ☑ (3.0.20, demandes de l'utilisateur, vidéo du 3/12) Foot : chaîne d'un match noire sans erreur (DAZN PPV 1) → chaîne
  suivante du match au bout de 10 s ; Liga : DAZN LALIGA (LIVE MATCH) en tête ; compétitions réduites.
- ☑ (3.0.21) Configuration rapide, étape « Couleurs » : aucune palette sélectionnée à l'ouverture de l'étape.
- ☑ (3.0.22) Foot : chaîne d'un match lue par le moteur VLC quittée au bout de 10 s alors qu'elle marchait (une lecture par
  VLC ne comptait pas comme « a joué ») ; VLC en échec sur une chaîne de match → chaîne suivante du match.
- ☑ (3.0.23) Mise à jour sur un appareil plein : « serveur injoignable » (l'écriture refusée passait pour une coupure du
  réseau) → message « pas assez de place », vérifié avant le téléchargement (2 × la taille de l'APK) et à l'installation.
- Vérifié sans défaut (tests ajoutés) : section MMA à la télécommande (liste des galas, fiche parcourue combat par combat,
  retour), Foot sur une semaine de matchs, → au bout d'une rangée courte de Streaming (« Reprendre la lecture »).
- Calendrier ESPN vérifié d'ici le 3/12 : Coupe de France (`fra.coupe_de_france`) et Ligue 1 répondent, jour par jour.
- ☑ (3.0.24) MMA : fiche d'un gala aux combats de mêmes noms (« TBA – TBA », combat recasé) → l'appli se fermait (clés en
  double dans la liste, `Key … was already used`, reproduit par `MmaNavigationTest`) ; clés par rang. Match ou gala donné
  deux fois par un calendrier : une seule ligne (`scheduledMatches`, `mmaCards` : `distinctBy { it.key }`).
- Vérifié sans défaut : arrêt des tâches de fond (aucune boucle ne retient l'annulation), autres listes à clés (radios des
  pubs : clés uniques, test ajouté ; régions de France 3, équipes suivies, épisodes, titres similaires : déjà sans doublon).
- ☑ (3.0.25) Écran des playlists : rien de sélectionné à l'ouverture (aucune demande) ; au retour de la modification, la
  playlist modifiée reprend la sélection (`rememberSaveable`), après une suppression la playlist active.
- ☑ (3.0.25) Sélection posée une seule fois à l'ouverture d'un écran (`runCatching { requestFocus() }`) : à la première
  image de l'appli (réouverte par Android après une fermeture en arrière-plan, l'écran où l'on était revient seul), elle
  échoue sans bruit → rien de sélectionné. Reproduit par `OpeningFocusTest` (bienvenue, téléphone, configuration à
  distance) ; → `requestFocusWhenReady()` partout où la sélection est posée à l'ouverture.
- ☑ (3.0.25) Échecs au hasard de la CI : `AdPrintStoreTest` lisait le fichier de version de la bibliothèque fournie avant
  que le fil d'écriture l'ait écrit (attente ajoutée) ; `AdRecorderTest` : deux enregistrements d'analyse commencés dans la
  même seconde avaient le même dossier, et la fin du premier emportait celui du second (arrêté, « place ») → nom suivi d'un
  numéro (`AdRecordings.start`, sans accès à la clé USB).
- ☑ (3.0.26) Carte d'un match du lanceur : elle ouvre sa première chaîne (« chaine:<id> ») sans le reste du match ; la chaîne
  suivante n'était trouvée qu'une fois les matchs du menu calculés (plusieurs secondes, parfois après les 10 s d'attente)
  → `launcherRoute` donne le match au lecteur (`pendingMatch`), comme la section Foot.
- ☑ (3.0.26) Restauration d'une sauvegarde : le fichier choisi était lu en entier (`readBytes`, puis texte) → au plus
  16 Mo (`BackupCodec.read`), au-delà « restauration impossible ».
- ☑ (3.0.27) Sélection de départ de l'accueil (liste des chaînes de Streaming et Classique, volet des catégories) : tentée
  30 images (~0,5 s) seulement ; une liste plus lente (base lue au démarrage) restait sans sélection, et le premier appui
  ouvrait le menu de gauche → `holdInitialFocus` : jusqu'à 8 s, arrêt à la première touche (`StillWatching.inputCount`).
  Appli rouverte par Android : « sélection déjà posée » était enregistré avec l'écran, la liste ne la reprenait plus →
  `rememberDoneThisRun` (gardé au retour du lecteur, pas d'un lancement à l'autre : `ScreenRun`, modèle de l'écran).
  Essais : `HomeFocusTest` (`…WhenItArrivesLate`, `…AfterAKey`, `…WhenAndroidReopensTheApp`), `HomeRestoreFocusTest`
  (vraie appli : ouverture et recréation). Une activité construite à la main dans un essai (`Robolectric.buildActivity`)
  laisse vides les listes de Streaming des essais suivants, même d'autres classes : ne pas s'en servir avant eux.
- ☑ (3.0.28) Zapping rapide : chaque appui sur haut / bas partait de la chaîne qui jouait (`session.listed`, mise à jour
  seulement après la lecture de la base) ; deux appuis rapprochés rouvraient la même voisine (reproduit par
  `PlayerViewModelTest.quickZapsMoveOneChannelEach`) → un zapping à la fois (`zapLock`), depuis la chaîne demandée
  (`channelId`).
- ☑ (3.0.28) Rappels du guide : deux programmes à la même heure, seul le dernier était annoncé, l'autre perdu ; une fenêtre
  restée ouverte annonçait encore un programme fini → file `AppContainer.dueReminders` (`queueReminders`).
- Vérifié sans défaut : avertissements du lint de la CI (pluriels sans cas « 1 » visible, accès aux réglages du système,
  `usableSpace`), assertions `!!` du code (toutes gardées), identifiants des chaînes gardés d'une actualisation à l'autre
  (rappels et reprises restent valables), heures du guide (décalage horaire, changement d'heure).
- ☑ (3.0.29) Zapping, touche maintenue : depuis 3.0.28 chaque répétition attendait son tour ; sur un appareil lent, les
  chaînes défilaient encore après le relâchement → répétition ignorée tant que le zapping d'avant n'est pas fini
  (`zap(held = true)`).
- ☑ (3.0.29) Film lu par VLC : sa position reste l'ancienne un moment après un déplacement ; des appuis rapides sur
  ◀ ▶ partaient tous d'elle (un seul déplacement) et la barre revenait en arrière → `SeekMask` (position demandée
  montrée jusqu'à l'arrivée de VLC, 4 s au plus).
- ☑ (3.0.30) Fiche d'une série commencée : toujours ouverte sur la saison 1, rangée des épisodes au début de la saison
  (12 appuis pour l'épisode 13) → saison de l'épisode en cours (`seasonIndexOf`, jusqu'à un choix à la main), rangée
  Streaming ouverte sur lui ; Classique : « Déjà vu » et « En cours » (progression) sur les épisodes, comme Streaming.
- ☑ (3.0.31) Épisode suivant (fin d'un épisode, reprise de la série) : « le suivant dans la liste », qui est l'autre copie
  du même épisode quand le fournisseur en a deux (rangées côte à côte) ; reproduit par
  `PlayerViewModelTest.theNextEpisodeIsNotAnotherCopyOfTheSameOne` → `nextEpisode` (autre numéro, copie de la fiche) ;
  reprise notée sur une copie que la fiche ne montre pas : sa copie montrée est « En cours » (`shownEpisode`).
- ☑ (3.0.32) Radios HOTMIXRADIO de la playlist : drapeau en guise de logo → image de la radio sur le site de Hotmix
  (`InternetRadios.HOTMIX_LOGOS`, 70 radios, par nom affiché ou nom du flux ; noms exacts de la playlist inconnus ici).
- ☑ (3.0.33) Place sur l'appareil : cache des images fixé à 256 Mo quelle que soit la place libre → un quart de la place
  libre, entre 32 et 256 Mo (`imageDiskCacheBytes`, recalculé à chaque lancement) ; guides gardés tels que reçus, sans
  compression quand le serveur n'en a pas (`xmltv.php` du fournisseur, ou décompressé en route par OkHttp : souvent
  plusieurs centaines de Mo) → gardés compressés (`EpgFeed`, relus par `Streams.decompressIfGzip`).
- ☑ (3.0.33) Échec au hasard de la CI (`AdRecorderTest`, deux enregistrements finis presque ensemble) : chaque fil
  d'écriture publiait la liste des enregistrements, parfois dans le désordre (liste lue avant la fin du second, publiée
  après la sienne) → liste relue et publiée sous un verrou (`AdRecordings.publishList`).
- ☑ (3.0.34) Fiche série Classique (capture `tv_12_fiche_serie`) : « Lire le premier épisode » lançait le premier épisode de
  la saison choisie (S2 E1), et depuis 3.0.30 la fiche s'ouvre sur la saison en cours → « Lire S2 E1 », comme Streaming.
- ☑ (3.0.34) Aperçus du lanceur (`LauncherPreview`) : refus répétés de connexion (trop de fichiers ouverts) → boucle sans
  pause qui prenait tout le processeur ; demande jamais envoyée → fil bloqué pour toujours (délai de 15 s ajouté).
- ☑ (3.0.35) Radios (lint `UseOfNonLambdaOffsetOverload`) : le glissement du texte, relu chaque seconde dans la composition,
  recalculait tout l'écran de la radio → lu au placement seulement (`drifting`).
- ☑ (3.0.35) « Autoriser l'accès à la clé USB » : `resolveActivity` décidait si l'écran du système existait ; depuis
  Android 11 il répond « aucun » pour une appli de réglages que NixTV ne voit pas (réglages d'Android TV) → écrans essayés
  dans l'ordre (`allFilesAccessIntents`). Captures : nouvel essai quand Roborazzi ne trouve pas encore une fenêtre.
- ☑ (3.0.36) Mot de passe d'un abonnement collé avec un espace ou un retour à la ligne en trop (SMS, e-mail) : gardé tel
  quel, compte refusé sans raison visible (l'identifiant était déjà nettoyé) → nettoyé aussi, dans l'éditeur, le formulaire
  du téléphone et la configuration à distance.
- ☑ (3.0.36) Mise à jour : l'APK téléchargé restait dans le cache jusqu'au lancement suivant, pendant l'installation →
  effacé dès qu'il est copié dans la session de l'installateur (`AppUpdaterTest`).
- ☑ (3.0.37) Lecture refusée par le fournisseur : « erreur HTTP 511 » seulement (réponse vue depuis une machine hors de
  France), 429 et 5xx de même → messages qui disent la cause et quoi faire (`describePlaybackError`, `PlaybackErrorsTest`).
- ☑ (3.0.37) CI : tous les essais des captures en échec le 4/12 (3.0.35), Maven Central refusant le téléchargement de
  l'Android de Robolectric (429) → gardé en cache entre deux exécutions et pris sur le miroir de Google
  (`robolectric.dependency.repo.url`).
- ☑ (3.0.38) Fiche d'une série : sa catégorie était cherchée sur le serveur Xtream sous le nom propre que l'appli lui donne
  (« Séries coréennes ») et non sous celui du serveur (« COREENNE | KOREA SERIES ») : presque jamais trouvée, tout le
  catalogue des séries (`get_series`, des dizaines de Mo lus d'un coup) était téléchargé à la première fiche, souvent trop
  tard pour l'identifiant TMDB → comparaison sous les deux noms (`EpisodeDurations.categoryIds`) ; petit appareil : jamais
  le catalogue entier (`wholeCatalog`), série introuvable retenue. CI : captures publiées deux fois en même temps (même
  version sur `main` et la branche de travail), la seconde refusée → nouvel essai.
- ☑ (3.0.39) Liste des séries du serveur (`get_series`) lue d'un bloc (`body.string()` puis `JSONArray`) : résumés,
  distributions et images compris, plusieurs fois sa taille en mémoire → lue au fil de l'eau comme la liste des chaînes
  (`XtreamApi.readSeries`, `JsonScanner.readFields`), seuls identifiant, nom, TMDB et année gardés.
- ☑ (3.0.40) Refus du serveur (401, 403, 4xx, 509) : seul « Accès au flux refusé » était affiché, sans savoir si
  l'abonnement était terminé ou ses connexions prises → état du compte lu (`player_api.php`, `explainRefusal`,
  `describeAccountRefusal`) et ajouté au message tant qu'il est affiché. Fiche Xtream d'une série lue deux fois
  (`parseSeriesInfo` : un `JSONObject` pour les épisodes, un autre pour l'identifiant TMDB) → une seule.
- ☑ (3.0.41) Requêtes des listes mesurées sur une grosse playlist fabriquée (`ListQueryProbeTest`, outil ignoré sans
  `LIST_PROBE` : 2 000 chaînes, 40 000 films, 30 000 épisodes). Films : un seul filtre « catégorie ou tous » (`CASE`)
  empêchait d'utiliser l'index des catégories, et dans un `CASE` SQLite calcule les deux côtés d'un OR, donc cherchait
  les copies de chaque film → requêtes à part (`pageGroupMovies`, `pageAllMovies`) : une catégorie 200 → 11 ms, tous
  220 → 65 ms ; recherche dans le nom des autres copies seulement pour un film qui en a (`variantCount`) : 240 → 124 ms ;
  catégories de films sans `CASE` (`SHOWN_IN_KIND_GROUP`) : 104 → 30 ms. Chaînes sans clé de version (nom fait de
  symboles, « FHD » seul) : chacune parcourait tous les films et séries (`BETTER_VERSION` testait la clé sur `b`) ; 16
  d'entre elles rendaient la liste 6 à 10 fois plus lente. Liste d'une catégorie de chaînes et zapping (`LISTED`) : même
  `CASE`, la meilleure version de chaque chaîne était cherchée hors de la catégorie aussi → `OR` dans le `WHERE` (13 000
  chaînes en 40 catégories d'un seul tenant : catégorie 17 → 8 ms, chaîne suivante depuis la fin d'une catégorie
  13 → 4 ms). Séries : déjà rapides, inchangées.
- Vérifié sans défaut : guide et « Ce soir » (soirées, doublons, retour sur le programme ouvert), recherche (accents,
  `LIKE` échappé), replay (adresses Xtream, HLS puis flux continu), lecture des playlists M3U (options VLC, Kodi, BOM),
  démarrage (relecture de la playlist notée seulement une fois réussie).
