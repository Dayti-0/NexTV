# Nouveautés

Changements de chaque version, la plus récente en haut. À la publication, la section de la version
(« ## 0.2.36 ») devient les notes de la version GitHub, et l'application n'affiche qu'elle avant
d'installer la mise à jour (Réglages › Mise à jour), avec celles des versions sautées.

## 3.0.75
- Options du lecteur : « Arrêt après ce programme », avec l'heure de fin donnée par le guide (5 minutes de marge, les programmes finissent souvent en retard)
- Arrêt programmé : il vaut aussi pour le multi-écran, et une heure passée pendant que le guide ou les films étaient ouverts ne referme plus la chaîne ouverte ensuite
- Multi-écran : « Récentes » (les dernières chaînes regardées) dans le choix d'une chaîne, après les favoris
- Multi-écran : un direct coupé par le serveur est rouvert au lieu de rester figé, un rond s'affiche pendant l'ouverture, un écran retiré ne garde plus de connexion, et OK réessaie aussi en plein écran. Quand une chaîne ne s'ouvre pas à côté d'une autre, l'écran rappelle que l'abonnement limite peut-être le nombre de chaînes
- « Configurer une autre télé » depuis le téléphone : ce qui a été tapé reste dans les champs après une erreur
- Codes d'essai : quitter l'écran pendant la saisie ne fait plus perdre le code
- Télés reliées : les réglages ne restent plus sur « Synchronisation… » après une erreur
- Musique pendant les pubs : un nom de fichier mal écrit ne ferme plus NixTV, un envoi coupé ne laisse plus de fichier incomplet, des morceaux illisibles ne sont plus rouverts en boucle
- Pages du téléphone (QR code) : la bonne adresse est donnée quand un VPN est connecté sur la télé
- Mise à jour : la place des anciennes copies jamais installées est rendue avant le téléchargement

## 3.0.74
- Réunir deux playlists (King et Atlas, par exemple) : Playlists › « Réunir ». Une nouvelle playlist « King + Atlas » s'ajoute au menu, à côté de King et d'Atlas, qui restent là et s'ouvrent toujours seules
- Dans la playlist réunie, une chaîne, un film ou une série présents chez les deux fournisseurs ne s'affichent qu'une fois, avec les versions des deux. L'ordre des chaînes est celui de la première playlist
- Chaîne qui ne s'ouvre pas ou restée sur l'écran « momentanément indisponible » : NixTV essaie la même qualité chez l'autre fournisseur avant de baisser la qualité. Un film ou un épisode qui ne se lit pas continue chez l'autre, au même endroit. « Infos de lecture » dit chez quel fournisseur
- Les favoris, les reprises et « Déjà vu » des deux playlists sont repris à la création. Ceux ajoutés ensuite dans la playlist réunie restent sur cette télé : ils ne sont pas encore dans la sauvegarde ni sur les télés reliées

## 3.0.73
- Combat Paul – Doumbè (section MMA) : quand plusieurs chaînes l'annoncent dans leur nom, celle du combat s'ouvre, et non plus celle des combats préliminaires de l'après-midi (sur Atlas : « DAZN FR 10 » au lieu de « DAZN FR 01 »). Les chaînes qui annoncent un autre match, la pesée ou la conférence de presse ne sont plus proposées
- Si aucune des chaînes qui annoncent le combat ne montre d'image (avant l'heure), NixTV revient sur celle du combat et la rouvre toutes les minutes, jusqu'à ce qu'elle commence. ▲ ▼ : les autres chaînes DAZN

## 3.0.72
- Écran « Cette chaîne est momentanément indisponible » du fournisseur : il est maintenant reconnu même quand son fond bouge (en 9 secondes environ la première fois, puis en 2 secondes sur les autres chaînes). NixTV essaie une autre version de la chaîne
- Match ou combat ouvert depuis Foot ou MMA : si la chaîne est sur cet écran, la suivante s'ouvre toute seule, jusqu'à en trouver une qui diffuse. ▲ ▼ : la recherche continue dans le même sens. Pour rester sur une chaîne quittée ainsi, y revenir aussitôt
- Une version quittée à cause de cet écran n'est mise de côté que pour la soirée (12 heures), plus pour une semaine
- « Infos de lecture » : une ligne « Image » dit si l'appareil laisse NixTV reconnaître cet écran

## 3.0.71
- Combat Paul – Doumbè (section MMA) : toutes les chaînes DAZN françaises de votre playlist sont proposées, quel que soit leur nom (« DAZN EVENT 1 », « DAZN PPV 1 », « DAZN 1 »…), les chaînes d'événements d'abord. OK sur le combat ouvre sa fiche avec ces chaînes ; si le nom de l'une d'elles annonce le combat, OK la lance directement
- Dans le lecteur, ▲ ▼ passe d'une chaîne DAZN à l'autre, et une chaîne qui ne montre rien laisse sa place à la suivante toute seule

## 3.0.70
- Section MMA : le combat de Cédric Doumbè contre Jake Paul (boxe, jeudi 24 décembre à Dubaï) est affiché, avec les cinq combats de la carte principale. Soirée à 20:00, entrée de Doumbè sur le ring vers 23:00
- Ce combat est vendu par DAZN en paiement à la séance et n'est annoncé par aucune chaîne du guide : la section l'indique, et OK ouvre la fiche du combat

## 3.0.69
- Lanceur NixTV Home : les cartes des matchs en direct ont maintenant l'aperçu vidéo de leur chaîne, comme les chaînes favorites (avec NixTV Home 1.0.25)

## 3.0.68
- Ajout d'une playlist depuis le téléphone (QR code) : onglets Iron et Atlas en plus de King, Xtream et Lien M3U, comme sur la télé. Pour Atlas, le code d'activation est accepté et converti par la télé
- Page du téléphone : serveurs de secours d'un compte Xtream, identifiant et mot de passe d'un lien M3U qui en demande, case « Afficher les mots de passe », et ce qui a été tapé reste dans les champs après une erreur

## 3.0.67
- Codes d'essai : la télé qui crée le code y joint la liste des chaînes (chiffrée, environ 4 Mo au lieu de 43 Mo). Chez l'ami, le premier chargement la lit en quelques secondes, sans passer par le serveur de l'abonnement, qui coupait la connexion chez certains (resté à 2 %, « connexion coupée »)
- Erreur « connexion coupée » plus précise : coupée par le serveur ou le réseau, par l'appareil lui-même, ou fermée avant la fin, avec ce qui avait été reçu avant la coupure
- Écran de chargement : l'écran du téléphone reste allumé, et un chargement coupé pendant que l'appli était en arrière-plan repart tout seul au retour

## 3.0.66
- Premier chargement d'une playlist : quand le serveur du fournisseur met longtemps à préparer la liste, NixTV l'attend jusqu'à 2 minutes au lieu d'abandonner au bout de 30 secondes et de tout redemander (chargement resté bloqué à 2 % pendant de longues minutes)
- Écran de chargement : « En attente du serveur de la playlist… » avec le temps écoulé, puis la taille reçue sur la taille totale et la vitesse du téléchargement

## 3.0.65
- Premier chargement d'une playlist (nouvelle télé, code d'essai, configuration à distance) beaucoup plus court : l'accueil s'ouvre dès que les chaînes sont enregistrées, le guide des programmes se charge ensuite en arrière-plan (il pouvait faire attendre plus de 20 minutes sur une petite télé)

## 3.0.64
- Réglages › Affichage › « Marges de l'écran » : pour une télé qui coupe un peu les bords de l'image (menu ou listes coupés à gauche), toute l'appli se rentre de 2 à 6 % ; réglé pour chaque télé, la vidéo en plein écran n'est pas réduite

## 3.0.63
- Bande-annonce en plein écran : un rond de chargement « Chargement de la bande-annonce… » s'affiche pendant que la vidéo se prépare, au lieu d'un écran noir

## 3.0.62
- Multi-écran : les écrans ne touchent plus les bords (certaines télés coupaient la gauche et la droite) et se rangent selon leur nombre : 2 côte à côte, 3 (deux puis un au milieu), 4 (deux sur deux) ou 5 (trois puis deux), avec des coins arrondis
- Multi-écran : jusqu'à 5 chaînes ; plus de case « Ajouter une chaîne » dans la grille : on ajoute un écran par la touche Menu, et le choix d'une deuxième chaîne s'ouvre dès l'entrée dans le multi-écran
- Chaîne qui affiche une image d'attente fixe du fournisseur (« Cette chaîne est momentanément indisponible ») au lieu du direct : la qualité du dessous est essayée toute seule après une douzaine de secondes, et la qualité en panne n'est plus choisie les jours suivants

## 3.0.61
- Multi-écran : l'aide en bas de l'écran ne recouvre plus le nom de la chaîne et s'efface après quelques secondes

## 3.0.60
- Multi-écran (options du lecteur, touche Menu, sur une chaîne en direct) : jusqu'à 4 chaînes en même temps ; le son suit l'écran sélectionné, OK l'ouvre en plein écran et Retour revient à l'écran scindé (pour un abonnement qui accepte plusieurs lectures)
- Codes d'essai : « Prêter mon abonnement » devient « Créer un code d'essai », sans le long texte d'explication
- La playlist prêtée par un code d'essai est verrouillée sur cette télé pendant l'essai ; la déverrouiller arrête l'essai sur l'autre télé
- VPN (Réglages › Réseau) : voyant « VPN ON » / « VPN OFF » bien visible
- VPN : les applis IPTV qui embarquent un VPN (ATLASPRO ONTV, KING365TV…) ne sont plus prises pour des applis VPN, et le bouton des réglages ouvre ce que la télé propose (réglages VPN, réseau ou paramètres) au lieu d'un message d'erreur

## 3.0.59
- Codes d'essai (Réglages › Configuration et sauvegarde › « Prêter mon abonnement ») : faites essayer NixTV avec votre abonnement pendant 12, 24, 48 ou 72 heures ; vous donnez un code à 8 chiffres, la personne le tape dans NixTV et regarde vos chaînes sans voir l'adresse de la playlist ni vos identifiants
- Code d'essai reçu : « J'ai un code d'essai » sur l'écran de bienvenue (télé sans playlist) et dans Réglages › Configuration et sauvegarde ; à la fin de l'essai, la playlist d'essai est retirée toute seule de la télé (même sans Internet, et changer l'heure de la télé ne la rallonge pas)
- Un code ne sert qu'une fois, sur une seule télé ; il peut être annulé, et un essai en cours peut être arrêté depuis la télé qui l'a prêté
- Une playlist d'essai n'est jamais montrée, modifiable, sauvegardée ni partagée avec les télés reliées

## 3.0.58
- Chargement d'une playlist impossible : l'écran d'erreur a maintenant un bouton « Réglages », pour changer le DNS ou voir le serveur trouvé sans rester coincé
- Réglages › Réseau : nouvelle carte « Recherche du serveur » qui montre, pour chaque fournisseur intégré (King, Iron, Atlas), ce que la recherche automatique a trouvé, avec un bouton « Vérifier maintenant »

## 3.0.57
- Atlas : correction de la recherche automatique du serveur (interroge la bonne adresse d'enregistrement du compte ; 3.0.54 ne le retrouvait pas)

## 3.0.56
- Chaîne ouverte depuis l'accueil NixTV Home : « Retour » reste dans NixTV, comme quand la chaîne est choisie dans l'appli (menu des chaînes, puis accueil de NixTV) ; seule la touche Accueil ramène au lanceur
- NixTV Home : un direct laissé derrière par la touche Accueil ne bloque plus l'aperçu des chaînes ni les matchs de l'accueil (sa connexion est rendue), et il ne se rouvre plus un instant quand on choisit une autre chaîne dans le lanceur
- NixTV Home : nouvelle rangée « Dernières chaînes » (chaînes regardées dernièrement, hors favorites), avec NixTV Home 1.0.20

## 3.0.55
- Télés reliées : le code affiché ne sert plus qu'une fois, pour une seule télé, et n'est valable que 10 minutes ; il disparaît dès qu'il a servi, qu'il est fermé ou qu'on quitte les réglages
- Télés reliées : la télé qui affiche le code doit accepter la demande (« Accepter » / « Refuser ») ; les deux télés montrent le même nombre de vérification, à comparer avant d'accepter
- Télés reliées : l'ancien code permanent est effacé et ne marche plus ; pour relier une nouvelle télé, les deux doivent avoir cette version
- Réglages › Réseau : nouvelle carte « VPN », qui indique si un VPN est connecté sur la télé (mis à jour en direct) et ouvre l'application VPN installée, ou les réglages VPN de la télé
- Enregistrements pour l'analyse des pubs retirés, avec l'envoi automatique sur Internet : plus rien n'est envoyé ; les anciens enregistrements restés sur la télé sont effacés
- Musique des pubs depuis le téléphone : l'adresse à ouvrir s'affiche aussi en QR code

## 3.0.54
- Atlas : l'application retrouve toute seule le serveur du compte, comme King et Iron (elle s'enregistre auprès d'Atlas comme l'application d'origine) ; une playlist Atlas suit un changement de serveur sans rien toucher

## 3.0.53
- King : l'application retrouve toute seule les serveurs du moment, comme Iron (plus besoin de les mettre à jour à la main quand King change de serveur) ; les playlists King suivent le changement sans rien toucher

## 3.0.52
- Nouvel onglet « Atlas » dans l'éditeur de playlist, comme King et Iron : les serveurs Atlas Pro sont déjà dans l'application, il suffit de l'identifiant et du mot de passe
- Onglet Atlas : on peut aussi entrer son code d'activation, et NixTV récupère tout seul l'identifiant et le mot de passe auprès du fournisseur (le code peut être lié au premier appareil qui l'active)

## 3.0.51
- Chaîne ou programme qui ne s'ouvre pas : l'appli demande aussitôt l'adresse du serveur à d'autres DNS (Cloudflare, Google, Quad9) ; si l'un d'eux le trouve ailleurs (DNS du fournisseur d'accès qui détourne le serveur), la lecture repart tout de suite avec lui, sans rien changer à la main
- Le DNS qui a marché est gardé pour ce serveur, même après un redémarrage ; choisir un autre DNS dans Réglages › Réseau le remet à zéro
- Playlist qui ne se télécharge plus, ou page de blocage reçue à sa place : même essai avec un autre DNS avant le message d'erreur

## 3.0.50
- Playlist Atlas rangée comme King et Iron avec « Rassembler les chaînes » : les versions d'une chaîne réparties dans les catégories par qualité (« FRANCE HD », « FRANCE FHD », « FRANCE SD », « FRANCE H265 », « 4K UHD ») ne font plus qu'une seule chaîne, avec son vrai nom, son thème et son guide
- Qualité « SUPER HD » écrite en lettres cerclées ou en exposant (« ⓈⓊⓅⒺⓇⒽⒹ ») reconnue comme Full HD
- Noms des chaînes : la catégorie répétée devant le nom (« NEWS | BFM TV », « KIDS-FR | GULLI ») et les numéros de Samsung TV Plus (« 742. … ») sont retirés
- Radios de la catégorie « Radio » (France Info, Europe 1, NRJ Hits…) rangées dans « Radios », et plus jamais prises pour la chaîne de télé du même nom
- Éditions « ICI » de France 3 (« ICI Alsace ») rangées avec France 3 et choisies par le réglage de région ; les radios « ICI » restent des radios
- Chaînes de matchs qui écrivent le match du moment dans leur nom (« DAZN FR 14 | Venise vs. Sassuolo… ») : dans « Matchs en direct », avec le match et l'heure, et la même chaîne d'un jour à l'autre (favoris gardés)
- Catégories qui mêlent chaînes françaises et étrangères sans pays (« NEWS », « 4K UHD ») : seules les chaînes françaises connues comptent comme françaises (CNN, Sky… masquées par « Chaînes françaises seulement »)
- Chaînes sans thème connu : thème tiré de leur nom (« HOMICIDE TV », « TRACE LATINA », « MARMITON TV ») ou des chaînes qui les entourent dans leur catégorie, plutôt que « Autres chaînes »
- Guide : les chaînes de Samsung TV Plus prennent leur propre programme, plus celui d'une chaîne Pluto TV du même nom
- Films et séries d'Atlas : catégories aux noms propres (« FR · Action & Aventure » → « Action et aventure ») ; catégories espagnoles, italiennes, turques, arabes et maghrébines masquées par « Contenus français seulement »

## 3.0.49
- Chaînes en plusieurs qualités : une version qui ne s'ouvre jamais (beaucoup de Full HD sur Iron TV) est retenue ; la chaîne repart directement dans la qualité qui marche, même relancée tout de suite, et n'y remonte plus (nouvel essai au bout d'une semaine)
- Version qui ne marche pas : la qualité baisse d'abord ; le serveur de secours n'est essayé que si aucune qualité ne passe, et la chaîne y repart de la meilleure qualité
- « Envoyer la liste pour analyse » déplacé dans Réglages › Configuration et sauvegarde
- « Baisser le son des pubs » activé d'office (son baissé), comme « Rassembler les chaînes » et la qualité automatique

## 3.0.48
- Configuration à distance et Télés reliées : remarchent (filebin, le site qui sert de relais, montrait une page d'avertissement au lieu des fichiers : le code de la télé à configurer paraissait inconnu)

## 3.0.47
- King : nouveau serveur ajouté en premier, les anciens restent en secours (la playlist passe seule sur un autre si le sien ne répond plus)

## 3.0.46
- Iron TV : le dernier serveur connu est gardé ; NixTV ne redemande l'adresse que si la playlist ne charge plus (et une fois par jour, discrètement), donc plus d'attente au démarrage

## 3.0.45
- Iron TV : NixTV demande au démarrage l'adresse du serveur du moment, comme l'appli Iron ; si le fournisseur change de serveur, la playlist le suit seule, sans rien retaper

## 3.0.44
- Ajout d'une playlist : l'onglet « Iron » apparaît maintenant à côté de « King » (identifiant et mot de passe d'Iron TV seulement)

## 3.0.43
- Playlist Iron TV rangée comme King avec « Rassembler les chaînes » : noms écrits avec des points (« FR:Canal.Cinema.QHD ») et fautes de frappe (« Lige1 », « TF1 F S », « Equipe21 »…) lus correctement, versions d'une même chaîne regroupées même quand le nom change d'une qualité à l'autre (« BFMTV » / « BFM TV », « Cinéfrisson » / « Cine+Frisson »), chaînes d'outre-mer de Canal+ Caraïbes reconnues comme françaises, qualité « QHD » lue comme HD
- Films et séries d'Iron TV : catégories aux noms propres (« ACTION FR » → « Action », « SERIES NETFLIX FR » → « Netflix »), catégories arabes et turques masquées par « Contenus français seulement »
- Ajout d'une playlist : onglet « Iron » à côté de « King » (identifiant et mot de passe seulement) quand l'appli connaît les serveurs Iron TV
- Favoris et chaînes récentes enregistrés sous une ancienne écriture d'une chaîne retrouvés après le regroupement

## 3.0.42
- Réglages › Playlist : « Envoyer la liste pour analyse » envoie les noms des chaînes, films et séries de la playlist et leurs catégories (jamais l'adresse du serveur ni les identifiants) et affiche un code à donner à Claude, pour ranger une playlist dont le serveur refuse le cloud

## 3.0.41
- Films : avec un gros catalogue, une catégorie de films s'ouvre et défile bien plus vite (elle ne parcourt plus tous les films à chaque page) ; « Tous les films », la recherche de films et la liste des catégories aussi, en moins marqué
- Liste des chaînes : plus rapide quand la playlist a des chaînes au nom fait de symboles ou d'une simple qualité (« ★★★ », « FHD »)
- Chaînes : avec une grosse playlist, une catégorie s'ouvre deux fois plus vite, et le zapping à la fin d'une catégorie trois fois plus vite

## 3.0.40
- Chaîne refusée par le serveur (« Accès au flux refusé ») : le message dit aussi pourquoi quand l'abonnement l'explique (abonnement terminé et depuis quand, suspendu, identifiant refusé, ou toutes ses connexions déjà prises)
- Fiche d'une série : sa fiche sur le serveur de l'abonnement est lue une seule fois au lieu de deux (moins de mémoire pour une longue série)

## 3.0.39
- Fiche d'une série : la liste des séries du serveur de l'abonnement est lue petit à petit au lieu d'être chargée d'un coup en mémoire (moins de risque que l'appli soit fermée par le système avec un gros catalogue)

## 3.0.38
- Fiche d'une série : la durée des épisodes et la bonne fiche arrivent plus vite (la série est cherchée dans sa catégorie sur le serveur de l'abonnement, au lieu de tout son catalogue), et une petite Fire TV ne télécharge plus jamais le catalogue entier des séries

## 3.0.37
- Lecture impossible : messages plus clairs quand le fournisseur refuse la connexion utilisée (erreur 511 : réseau à l'étranger, VPN…), reçoit trop de demandes (erreur 429) ou a une panne de serveur (erreurs 500 à 599)

## 3.0.36
- Abonnement saisi sur la télé, le téléphone ou par la configuration à distance : un espace ou un retour à la ligne en trop autour du mot de passe collé n'empêche plus la connexion
- Mise à jour de l'appli : le fichier téléchargé est effacé dès qu'Android l'a reçu, ce qui laisse plus de place pour l'installation sur une Fire TV presque pleine

## 3.0.35
- Radios : animation plus légère pour les petites Fire TV (le texte qui glisse lentement ne fait plus recalculer tout l'écran chaque seconde)
- Réglages › Son, « Autoriser l'accès à la clé USB » : ouvre l'écran « Accès à tous les fichiers » du système sur plus d'appareils, au lieu de dire de le faire à la main

## 3.0.34
- Fiche d'une série (interface Classique) : le bouton de lecture dit quel épisode il lance (« Lire S2 E1 », le premier de la saison choisie) au lieu de « Lire le premier épisode », comme la fiche Streaming

## 3.0.33
- Place sur l'appareil : les images gardées (affiches, logos) prennent au plus un quart de la place libre, et les guides des programmes sont gardés compressés (celui du fournisseur pouvait peser des centaines de Mo) ; les petites Fire TV gardent de la place pour les mises à jour et les autres applis

## 3.0.32
- Radios Hotmix de la playlist (« Hotmixradio Hits », « Hotmixradio Dance »…) : l'image de chaque radio, tirée du site de Hotmix, à la place du drapeau (après la relecture de la playlist, au prochain lancement)

## 3.0.31
- Séries dont le fournisseur a deux copies de chaque épisode : l'épisode suivant (proposé à la fin d'un épisode, puis repris depuis la fiche) est bien le suivant, et non l'autre copie de celui qu'on vient de voir

## 3.0.30
- Fiche d'une série commencée : elle s'ouvre sur la saison de l'épisode en cours (avant, toujours la saison 1), et la rangée des épisodes (interface Streaming) démarre sur lui
- Fiche d'une série (interface Classique) : les épisodes déjà vus sont marqués « Déjà vu », et l'épisode en cours « En cours » avec sa progression

## 3.0.29
- Zapping avec la touche haut ou bas maintenue : les chaînes s'arrêtent dès qu'on la relâche (sur un appareil lent, elles continuaient de défiler)
- Films lus par le moteur VLC (son DTS…) : plusieurs appuis rapides sur ◀ ou ▶ s'additionnent (avant, un seul déplacement de 10 s), et la barre de progression ne revient plus en arrière
- Actualisation d'une playlist : le message compte les éléments chargés (chaînes, films et séries), et non plus des « chaînes »

## 3.0.28
- Zapping : plusieurs appuis rapides sur haut ou bas avancent bien d'autant de chaînes (avant, deux appuis rouvraient la même chaîne voisine)
- Rappels du guide : deux programmes rappelés à la même heure sont annoncés l'un après l'autre (avant, seul le second) ; la fenêtre d'un programme déjà terminé se ferme seule

## 3.0.27
- Accueil : la liste des chaînes prend la sélection même quand elle met du temps à arriver (démarrage de la Fire TV) ; le premier appui n'ouvre plus le menu de gauche de Streaming
- Appli rouverte par Android après une fermeture en arrière-plan : sur l'accueil, la sélection revient sur la liste (Streaming, Classique), les films, les favoris et la reprise de lecture

## 3.0.26
- Lanceur NixTV Home : un match ouvert depuis sa carte passe lui aussi tout seul à la chaîne suivante du match quand la première ne montre rien, et ▲ ▼ font le tour de ses chaînes
- Restaurer une sauvegarde : un gros fichier choisi par erreur (une vidéo…) est refusé au lieu de fermer l'appli

## 3.0.25
- Playlists : la playlist active est sélectionnée dès l'ouverture de l'écran (il fallait d'abord appuyer sur une flèche) ; au retour de la modification d'une playlist, la sélection revient sur elle, et après une suppression, sur la playlist active
- Appli rouverte par Android après une fermeture en arrière-plan (manque de mémoire, fréquent sur la Fire TV) : l'écran qui revient a de nouveau un élément sélectionné (bienvenue, configuration depuis le téléphone ou à distance, reprise d'un film, fiche d'un programme, recherche…)

## 3.0.24
- MMA : la fiche d'un gala dont plusieurs combats ne sont pas encore annoncés (« TBA – TBA ») s'ouvre sans fermer l'appli
- Foot et MMA : un match ou un gala donné deux fois par le calendrier n'apparaît qu'une fois (l'appli pouvait se fermer)
- Mise à jour : après « Installer », le téléchargement s'affiche aussitôt (l'écran restait un instant sans réaction)

## 3.0.23
- Mise à jour : quand l'appareil n'a plus assez de place libre, l'appli le dit (au lieu de « serveur injoignable ») et ne télécharge pas le fichier pour rien

## 3.0.22
- Foot : une chaîne de match lue par le moteur VLC n'est plus quittée au bout de 10 s alors qu'elle marche ; illisible même avec VLC, elle laisse place à la chaîne suivante du match

## 3.0.21
- Configuration rapide, étape « Couleurs » : la palette en cours est sélectionnée dès l'ouverture de l'étape (rien ne l'était)

## 3.0.20
- Foot : une chaîne d'un match qui ne marche pas (rien à l'écran au bout de 10 s, ou erreur) laisse place toute seule à la chaîne suivante du match
- Foot, Liga : la chaîne « DAZN LALIGA … (LIVE MATCH ONLY) » passe en tête des chaînes du match et s'ouvre par défaut (DAZN PPV restait noire)
- Foot : seulement les championnats (Ligue 1, Ligue 2, Premier League, Liga, Serie A, Bundesliga), la Coupe de France, les équipes nationales et la Ligue des champions
- Réglages : les fenêtres de choix (qualité, interface, région…) s'ouvrent sur le choix en cours, et non sur le premier ; la mise à jour proposée au lancement s'ouvre sur « Installer »
- Retour de la lecture dans Foot, MMA et « Ce soir » : le match ou le programme ouvert reprend la sélection ; « Ce soir » sélectionne le premier programme à l'ouverture
- Menu des chaînes du lecteur : la sélection se pose sur la chaîne en cours même quand la liste met un instant à s'afficher
- Guide TV : → sur une chaîne dont le guide est terminé, ou sur le dernier programme d'une chaîne, ne fait plus sauter la sélection sur une autre chaîne ; ← et → sur un programme de plusieurs jours restent aussi sur sa chaîne
- Guide TV : quand la première chaîne n'a pas de programme en cours, son nom est sélectionné à l'ouverture (rien ne l'était)
- Reprendre la lecture (affiches de Live Center) : l'épisode et le temps restant s'affichent en entier (« S01E08 · » restait seul) ; « À suivre : S02E03 » pour l'épisode suivant
- Téléphone : l'onglet de la section choisie (Séries, Guide TV, Foot…) n'est plus caché sous l'heure
- Fiche d'un film : « 1 vote » au singulier, et les milliers séparés (« 1 842 votes »)

## 3.0.19
- Analyse des pubs automatique de la nuit retirée (commande du Pi relais) : l'enregistrement d'analyse se lance de nouveau seulement à la main, depuis les options du lecteur

## 3.0.18
- Analyse des pubs la nuit : la proposition de mise à jour ne s'ouvre plus par-dessus le direct quand c'est le Pi relais qui lance NixTV (il installe lui-même les nouvelles versions)

## 3.0.17
- Lanceur NixTV Home : l'aperçu vidéo ne s'arrête plus aussitôt sur les box récentes (Android gelait NixTV en arrière-plan)

## 3.0.16
- Streaming (Films, Séries) : ← depuis la première affiche du Top 10 puis → depuis le menu revient sur la même affiche ; la sélection ne saute plus sur « Reprendre la lecture »
- Lanceur NixTV Home : aperçu vidéo d'une chaîne favorite possible, relayé par NixTV (l'adresse de la chaîne n'est jamais donnée au lanceur) et coupé dès que NixTV lit quelque chose

## 3.0.15
- Lanceur NixTV Home : « Retour » sur une chaîne ouverte depuis le lanceur ramène au lanceur (il ouvrait le menu des chaînes)

## 3.0.14
- Lanceur NixTV Home : les films et séries de « Reprendre » ont leur grande image, leur résumé, l'année et la note ; une chaîne favorite montre l'image du programme en cours quand le guide en a une

## 3.0.13
- Les touches « Lecture » et « Pause » seules (celles qu'envoie parfois la télé par HDMI) ne mettent plus en pause un direct qui joue, et ne relancent plus un direct en pause ; « Lecture/Pause » bascule comme avant

## 3.0.12
- Analyse des pubs la nuit : une pause qui dure plus de 5 min est levée toute seule, et l'enregistrement automatique repart s'il s'est arrêté (la Fire TV était restée en pause toute une nuit)

## 3.0.11
- Lanceur NixTV Home : ses rangées « Chaînes favorites » (avec le programme en cours), « En direct » (matchs) et « Reprendre » sont remplies par NixTV
- Une carte choisie dans NixTV Home ouvre directement la chaîne (zapping dans les favoris) ou reprend le film à sa position ; « Retour » ramène au lanceur

## 3.0.10
- Analyse des pubs : le Pi relais peut lancer et arrêter tout seul l'enregistrement automatique de la nuit (plus rien à faire sur la télé)

## 3.0.9
- Enregistrement automatique pour l'analyse des pubs : une chaîne sur deux est RMC Story ou RMC Life, enregistrées en même temps par le Pi pour comparer avec les pages de pub annoncées par la chaîne

## 3.0.8
- Fire TV : pendant un enregistrement pour l'analyse des pubs, NixTV revient tout seul quand l'écran Amazon « Vous regardez toujours ? » le renvoie à l'accueil (après 4 h sans toucher la télécommande) ; l'enregistrement ne s'arrête plus

## 3.0.7
- Lecteur : le gros symbole pause ne reste plus affiché alors que le direct avance (vu sur l'écran des pubs, après un changement de chaîne)

## 3.0.6
- Baisser le son des pubs : ce que l'appli apprend du logo d'une chaîne (il part pendant les pubs) vaut pour toutes ses versions (HD, SD…) ; les pubs sont baissées plus tôt après un changement de qualité

## 3.0.5
- Baisser le son des pubs : la page de pubs reste baissée pendant les bandes-annonces de la chaîne enchaînées sans silence (CNews : deux minutes de pubs remontaient la nuit dernière)
- Baisser le son des pubs : un jingle d'émission pris pour une pub déjà entendue est oublié dès que le logo de la chaîne revient (début des éditions de CNews, séquence d'une émission)

## 3.0.4
- Fiche d'un film ou d'une série : quand les boutons ne tiennent pas sur une ligne, l'étoile des favoris n'est plus seule sur la deuxième

## 3.0.3
- Diagnostic : quand le nombre de fichiers et connexions ouverts par l'appli grimpe, il est noté dans le journal du système (recherche du plantage de la box en lecture)

## 3.0.2
- Enregistrements pour l'analyse des pubs : quand filebin ferme la page de l'appareil (une semaine sans envoi), l'appli passe à la page suivante au lieu de garder les enregistrements sur la télé

## 3.0.1
- Interface Streaming : en revenant du menu de gauche (→), la sélection retrouve la rangée où elle était (elle passait à la catégorie du dessus)
- Menu des chaînes du lecteur : l'indication « ◀ ▶ : catégories · Appui long sur Retour : quitter le lecteur » est retirée
- Lecture par le moteur VLC : arrêtée proprement avec un message avant qu'elle ne fasse fermer l'appli (trop de connexions ouvertes, vu sur la box) ; « Dernier incident » indique les fichiers et connexions ouverts

## 3.0.0
- NixTV 3.0 : la plus grosse mise à jour, revue écran par écran sur de vraies télés (box Raspberry Pi et Fire TV) ; un écran « Nouveautés » la présente au premier lancement
- Nouveau : rappel d'un programme (« Me rappeler » dans la fiche d'un programme du guide, puis « C'est l'heure ! » une minute avant)
- Nouveau : arrêt programmé dans les options du lecteur (30 min à 2 h)
- Petites Fire TV : animation des radios plus légère ; le menu des chaînes ne se fige plus pendant les matchs ; l'affichage allégé de la 0.2.245 est retiré (aucun gain mesuré, les fondus et l'ombre reviennent)
- Guide TV ouvert sur l'heure actuelle ; épisodes sans doublons ; affiches sans titres coupés ; bandeau du direct plus lisible
- Interface Classique : la sélection arrive tout de suite sur le contenu (chaînes, films, séries)
- Section MMA : affichée tout de suite, sans résultats dévoilés pendant un différé, bonne heure des galas
- Radios : vrais noms (« Europe 1 », « Skyrock »…)
- Bandes-annonces de fond : elles apparaissent une fois lancées (le gros symbole de YouTube ne passe plus à l'écran)

## 0.2.246
- Nouveau : arrêt programmé. Dans les options du lecteur, « Arrêt programmé » passe à 30 min, 1 h, 1 h 30, 2 h ; une minute avant, un message prévient (OK pour continuer), puis le lecteur se ferme et la télé peut se mettre en veille
- Interface Classique : la section TV s'ouvre avec la sélection sur une chaîne (l'aperçu s'affiche tout de suite) au lieu de « Menu »

## 0.2.245
- Petites Fire TV : affichage allégé pour un défilement plus fluide (les listes ne s'estompent plus sur les bords, pas d'ombre autour de l'élément choisi)
- Lecteur : le menu des chaînes rappelle comment quitter le lecteur (appui long sur Retour)

## 0.2.244
- Fire TV : le menu des chaînes du lecteur ne se fige plus sur les matchs en direct (il relisait une semaine de programmes et saturait la mémoire ; il se limite maintenant aux matchs du moment)
- Section MMA : le nom de la chaîne n'est plus remplacé par « .. » quand la ligne est chargée ; les indications passent à la ligne
- Radios HOTMIXRADIO : noms écrits normalement (« Hotmixradio Dance »)

## 0.2.243
- Nouveau : rappel d'un programme. Dans le guide, la fiche d'un programme à venir a « Me rappeler » ; une minute avant son début, une fenêtre « C'est l'heure ! » propose de passer sur sa chaîne (l'appli doit être ouverte)
- Section MMA : le dernier calendrier des galas s'affiche tout de suite à l'ouverture (il fallait 15 à 20 s), puis il se met à jour ; il reste affiché si le calendrier est momentanément injoignable
- Recherche dans le volet des catégories : la touche « Rechercher » du clavier referme le volet sur les résultats ; le titre de la liste indique la recherche en cours (« Recherche : « tf1 » »)
- Interface Classique : Films et Séries s'ouvrent avec la sélection sur la première affiche (elle était sur « Menu » : un appui de plus)

## 0.2.242
- Section MMA : correction d'un plantage possible sur les appareils sous Android 7 (introduit en 0.2.241)

## 0.2.241
- MMA : les vainqueurs d'un gala diffusé en différé restent cachés tant que la diffusion n'est pas finie (plus de surprise gâchée)
- MMA : un gala dont seul le jour est connu prend l'heure de sa diffusion du soir (un programme du matin lui donnait parfois 11:21)
- Interface Streaming : un titre long sur deux lignes en haut de page ne pousse plus le résumé sur la rangée « Top 10 »
- Radios de la playlist : leur vrai nom (« EUROPE 1 RADIO » → « Europe 1 », « SkyRock FM » → « Skyrock ») ; les noms tout en majuscules s'écrivent normalement

## 0.2.240
- Affiches sans image : le titre n'est plus coupé au milieu d'un mot (« Opérati / on ») ; il s'écrit un peu plus petit quand un mot est long, comme le titre sous les petites affiches
- Fiche d'une série : chaque épisode n'apparaît plus qu'une fois quand le fournisseur en a deux copies (la version française en priorité)
- Guide TV : il s'ouvre sur l'heure actuelle, même quand le programme en cours de la première chaîne a commencé tôt le matin (il s'ouvrait parfois sur 5 h)
- Lecteur en pause ou en différé : « OK long pour revenir au direct » passe sous le programme ; le débit et la qualité restent sur la ligne du nom de la chaîne
- Bandeau du direct plus sombre derrière le texte : le nom de la chaîne reste lisible sur une image claire
- Menu des chaînes du lecteur : l'heure est séparée des catégories
- Menu de l'interface Classique : les tuiles TV, Films et Séries ne sautent plus quand les nombres arrivent
- Petites Fire TV : animation des radios plus légère (20 images par seconde, vinyle simplifié)
- Démarrage : les images de l'accueil n'attendent plus l'ouverture du cache d'images (jusqu'à 2 s sur la box)
- « Recherche globale » sans majuscule à « globale »

## 0.2.239
- Fiche d'un film ou d'une série (interface Streaming) : rester appuyé sur OK sur un titre de « Titres similaires » l'ajoute aux favoris (ou l'en retire), comme à l'accueil ; l'étoile s'affiche sur son affiche

## 0.2.238
- Baisse du son des pubs : l'appli arrive avec une bibliothèque de plus d'une heure de pubs déjà relevées (toutes chaînes) ; elles sont reconnues dès leur premier passage, en 2 à 3 s, au lieu d'attendre que la télé les ait entendues une fois (rejoué sur des nuits d'enregistrements : 84 → 86 % des pubs baissées, délai moyen 23 → 19 s)

## 0.2.237
- Enregistrement automatique pour l'analyse des pubs : la qualité change d'une chaîne à l'autre (de la plus basse à la meilleure), et chaque enregistrement note la qualité lue, pour comparer la détection selon la qualité

## 0.2.236
- Films en Dolby Vision (« Dune - [VISION] ») : la mention est retirée du titre, et la fiche est celle du vrai film (au lieu d'une animation d'une minute portant ce nom) ; la reprise de lecture est gardée

## 0.2.235
- Match sur plusieurs chaînes : pendant le match, ▲ ▼ passent d'une chaîne du match à l'autre (la première de la liste n'est pas toujours la bonne) ; le bandeau indique « Chaîne 2 sur 4 du match »
- Plusieurs matchs en même temps : le menu des chaînes (Retour) a une catégorie par match en direct, en tête, avec le score et la minute ; ◀ ▶ passent d'un match à l'autre, ▲ ▼ parcourent ses chaînes ; le menu s'ouvre directement sur le match regardé
- Match lancé depuis la section Foot : toutes ses chaînes suivent dans le lecteur

## 0.2.234
- Écran pendant les pubs : la météo est entièrement refaite (fond aux couleurs du temps, de jour comme de nuit ; ressenti, vent, risque de pluie, humidité ; cinq heures à venir avec leur risque de pluie ; demain avec ses températures)
- Écran pendant les pubs : l'image de fond du programme est en vraie qualité (elle était pixellisée)
- Écran pendant les pubs : OK affiche le bandeau, l'écran s'efface dessous ; les mentions « reprend après la pub » et « à la place de la pub » sont retirées
- Radio pendant les pubs : le morceau en cours s'affiche, sur l'écran des pubs comme dans le petit badge « Pub » ; les barres suivent mieux la musique (elles restaient au maximum)
- Le rond de chargement ne s'affiche plus au milieu de l'écran des pubs, mais dans la petite fenêtre de la pub

## 0.2.233
- Écran pendant les pubs (Réglages › Son et radios, activé d'office avec « Baisser le son des pubs ») : la pub continue en petit en haut à droite, et autour s'affichent le programme en cours et la suite, le foot en direct (score, minute, buteurs, « BUT ! » quand un but tombe pendant la pub, reprise de la mi-temps), la radio qui remplace le son de la pub (morceau, pochette, barres au rythme de la musique) et la météo ; il se referme tout seul à la fin de la pub
- Durée de la pub sur cet écran : « depuis 1 min 20 » et la fin prévue (annoncée par la chaîne quand elle le fait, sinon d'après la durée habituelle de ses pubs, apprise au fil des soirées)
- Touches pendant la pub : OK remet la pub en grand, Retour dit que ce n'est pas une pub
- Météo : ville à choisir dans Réglages › Son et radios › Ville de la météo
- Match en direct marqué « Rediffusion » (sans score) quand le guide avait déjà eu son titre plus tôt dans la soirée (PSG – Roma) : c'est corrigé, un match commencé pendant le programme est toujours le direct

## 0.2.232
- Match dans le bandeau du lecteur : pendant la mi-temps, le temps restant avant la reprise s'affiche à côté du badge « Mi-temps » (« Reprise dans 9 min » ; estimé, les scores en direct ne disent pas à quelle heure la pause a commencé)

## 0.2.231
- Nombre de films (tuile du menu de Classique, « Tous les films ») : un film rangé dans deux catégories n'est plus compté deux fois (11 966 films annoncés au lieu de 12 419 sur une vraie playlist)

## 0.2.230
- Navigation plus fluide pendant l'actualisation du guide et de la playlist : leur lecture demande beaucoup moins de calcul et de mémoire, et passe après l'affichage (sur la box, elle prenait près de la moitié du processeur de l'appli et faisait saccader les changements de section)

## 0.2.229
- Retour à l'accueil par appui long sur Retour depuis une chaîne : l'aperçu continue sans coupure (il restait noir 2 s, le temps de rouvrir la chaîne)
- Bandes-annonces sur la box : la limite à 720p s'applique bien (le décodeur de la box se faisait passer pour un décodeur matériel)
- L'appli indique à Android quelles parties de son code compiler d'avance après une mise à jour

## 0.2.228
- Bandes-annonces : sur un appareil sans décodeur adapté aux vidéos de YouTube (box), qualité limitée à 720p, pour une vidéo qui démarre plus vite et ne s'arrête plus sans cesse
- Bandes-annonces : quand la vidéo recharge, l'image revient par-dessus au lieu de l'habillage de YouTube (symbole pause, titre)
- Classique : ▼ depuis les tuiles de droite (Séries, Foot…) descend sur les boutons du bas
- Fiche d'une série (Classique) : ▲ depuis une saison remonte du premier coup sur « Lecture » ou « Reprendre »

## 0.2.227
- Recherche : après avoir tapé le texte, la touche ▼ descend vers les résultats (elle restait dans le champ) ; Retour quitte le champ sans fermer la recherche
- Direct : sur les appareils qui ont beaucoup de mémoire (box), ◀ peut revenir environ 2 minutes en arrière au lieu d'une trentaine de secondes
- Épisodes : le lecteur et « Ensuite » montrent le titre de l'épisode, plus le nom brut de la playlist (« (MULTI) FHD S01 E01 »)
- Fiches des séries : genres en français (« Action & Aventure ») même pour les fiches déjà gardées
- Bandes-annonces du bandeau : la vidéo n'apparaît qu'une fois relancée, sans le gros symbole pause de YouTube au début
- Baisse du son des pubs : moins de programmes baissés à tort quand le logo de la chaîne clignote (dessins animés de Gulli, après les pubs sur BFMTV et TF1)

## 0.2.226
- Télés reliées : le code ne change plus et n'expire plus (8 chiffres, le même sur toutes les télés reliées) ; une autre télé peut le saisir même quand celle qui l'a affiché est éteinte ou a quitté les Réglages
- Télés reliées : la télé qui affiche le code annonce chaque télé qui la rejoint, tant que le code reste à l'écran

## 0.2.225
- Radios : le morceau en cours s'affiche sur toutes leurs vignettes, plus seulement sur celle qui est sélectionnée (aussi dans la liste des chaînes)
- Radios : en passant d'une radio à l'autre, le titre de la précédente ne reste plus affiché dans l'aperçu ; celui de la nouvelle apparaît tout de suite s'il est déjà connu

## 0.2.224
- Playlist qui ne charge pas à cause du DNS (Quad9 bloque certains serveurs) : si le DNS ne trouve pas le serveur, l’appli en essaie seule un autre (celui de l’appareil, Cloudflare ou Google)

## 0.2.223
- Classique : au retour de Favoris, Reprendre la lecture, la recherche ou les Réglages, la sélection revient sur ce bouton au lieu de partir sur une tuile du haut

## 0.2.222
- Classique : le nombre de chaînes, de films et de séries n'est plus coupé sous les tuiles du menu
- Radios : plus de programme d'une chaîne de télé du même nom (la radio RTL affichait le guide de la chaîne allemande RTL)
- Bande-annonce en plein écran : le début de l'habillage YouTube (chaîne, titre, symbole pause) n'est plus visible, image plus nette
- Lecteur, en cas d'erreur sur la télé : les touches à utiliser sont indiquées (OK : réessayer, ▲ : chaîne suivante, Retour : quitter) à la place de boutons qu'on ne pouvait pas sélectionner
- Séries : sous chaque épisode, son titre seulement, plus le nom brut de la playlist (« (MULTI) FHD S01 E01 »)

## 0.2.221
- Bandes-annonces de Streaming : plus de nom de chaîne YouTube, de symbole pause ni de « Plus de vidéos » par-dessus la vidéo à son apparition ; image plus nette
- Streaming : le volet des catégories s'ouvre sur la catégorie de la rangée sélectionnée (et non plus toujours sur « Tous les films »)
- Streaming : ← sur la première affiche du Top 10 ouvre le volet des catégories au lieu de descendre à la rangée suivante
- Live Center (Films, Séries) : une phrase d'aide à la place du cadre gris vide quand aucun titre n'est choisi
- Réglages : la taille de la playlist compte des « éléments (chaînes, films et séries) » et non plus des « chaînes »
- Séries : genres en français (« Guerre & Politique » au lieu de « War & Politics »)
- MMA : « HEXAGONE » et « Cage Warriors » ne sont plus coupés dans la liste

## 0.2.220
- Foot : Ligue 2, Coupe de France, Süper Lig (Turquie) et Liga Portugal ajoutées, avec scores et minute de jeu en direct
- Foot : après avoir regardé un match lancé depuis sa fiche, le retour revient sur la carte du match (et non plus sur la liste des compétitions)
- Foot : en changeant de compétition, la liste repart d'aujourd'hui au lieu de rester plus loin dans la semaine
- Lecteur : plus de badge « Rediffusion » sur un match en direct quand une autre chaîne avait ouvert son antenne sous le titre du match plus d'une heure avant

## 0.2.219
- Guide TV : la date en haut à gauche suit le jour affiché (demain, après-demain…) au lieu de rester sur aujourd'hui

## 0.2.218
- Guide TV en Streaming : la grille commence juste à côté du menu de gauche, sans la grande place vide
- Guide TV : en descendant sur une chaîne sans programme à cette heure, la sélection va sur son nom au lieu de repartir des heures en arrière (la frise horaire ne bouge plus)
- Guide TV : les chaînes Rakuten TV (Ciné Nanar, Emotion’L, Top Sci-Fi…) ne sont plus vides le soir : guide de Plex (3 jours) préféré à celui de Samsung (6 h), lui-même relu toutes les 3 h

## 0.2.217
- Fiche d’une série : la bonne série quand plusieurs portent le même nom (« Prisoner » de 2026 et non le feuilleton de 1979), d’après l’identifiant donné par l’abonnement

## 0.2.216
- Streaming : après un film repris, choisir Films ou Séries dans le menu ne fait plus glisser la page vers « Reprendre la lecture » : elle reste sur le Top 10
- Streaming : en choisissant une catégorie dans le volet, les titres du bandeau ne se superposent plus (l’ancien s’efface avant que le nouveau apparaisse)
- Menu et volet des catégories : à la fermeture, le flou disparaît d’un coup, sans laisser l’ancienne page en transparence

## 0.2.215
- Streaming : en choisissant Films ou Séries dans le menu de gauche, l’ancienne page ne reste plus en transparence par-dessus la nouvelle
- Streaming : la nouvelle page s’ouvre sur sa première rangée (Top 10) et n’y glisse plus jusqu’à « Reprendre la lecture »
- Streaming : le bandeau ne montre plus un film en Séries (ou une série en Films) juste après le changement
- Menu de gauche ouvert : le flou derrière lui est plus fort, on ne voit plus de morceaux de mots coupés à son bord

## 0.2.214
- Pubs : la radio ou la musique mise à la place des pubs joue maintenant en fond sonore, bien moins fort
- Réglages › Son : nouveau choix « Volume de la musique » (très bas, bas, moyen, fort)

## 0.2.213
- Accueil : les cartes des chaînes montrent le programme en cours dès le retour du lecteur, et le suivant dès qu’un programme se termine (elles gardaient celui d’avant la lecture)

## 0.2.212
- MMA : carte des combats de Cage Warriors, KSW, Hexagone et ONE (photos, palmarès, catégories, ceinture en jeu, résultats)
- MMA : l’heure de ces galas vient de leur diffusion dans le guide, sinon « Heure à venir »
- MMA : catégories à poids convenu traduites (« Poids intermédiaire (79 kg) »)

## 0.2.211
- MMA : la carte des combats de la fiche revient en liste, en grand : grands portraits, noms en entier, drapeau et palmarès, à faire défiler à la télécommande
- MMA : sur la liste des galas, le combat principal s’écrit sur une ligne comme un match (« Procházka – Stirling »)

## 0.2.210
- MMA : carte des combats de l’ARES (site officiel) : catégories, photos, surnoms, drapeaux, palmarès et vainqueurs, avec la chaîne qui diffuse le gala (Canal+ Sport 360)
- MMA : les prochains galas de l’ARES sont annoncés même avant d’être dans le guide

## 0.2.209
- MMA : la fiche d’un gala trouvé seulement dans le guide (ARES, KSW…) n’occupe plus tout l’écran et liste ses diffusions (horaires, chaîne, partie)
- MMA : la ligne des horaires de la fiche ne se coupe plus au milieu d’un horaire (« carte principale à 19:00 » reste entier)

## 0.2.208
- MMA : la fiche d’un gala prend presque tout l’écran et montre toute la carte des combats d’un coup (carte principale et préliminaires côte à côte)
- MMA : noms et palmarès des combattants en entier, un combat par ligne avec portraits, drapeaux, catégorie et résultat
- MMA : silhouette à la place d’un portrait manquant
- MMA : plus de description du programme ni de « Choisir la chaîne » dans la fiche
- MMA : « en différé » quand la chaîne diffuse le gala plus tard que l’heure de la carte (RMC Sport)
- MMA : la chaîne française passe avant celle d’un autre pays (Canal+ Sport 360 avant Canal+ Sport Afrique pour l’ARES), noms de chaînes sans le pays en tête (« VOO WORLD 2 »)
- MMA : le nom d’un gala trouvé dans le guide n’est plus écrit deux fois sur sa carte

## 0.2.207
- MMA : vrais logos des organisations (UFC, PFL, Cage Warriors, KSW, ARES, ONE)
- MMA : carte plus claire, noms des combattants en entier, un combattant par ligne avec son drapeau et son palmarès
- MMA : portraits des combattants dans la fiche du gala (en grand pour le combat principal)
- MMA : RMC Sport proposée pour les galas pas encore dans le guide (chaîne habituelle de l’UFC, du PFL, de Cage Warriors…)
- MMA : dans la fiche, les chaînes sont en haut et la carte des combats défile à la télécommande
- Guide TV : une chaîne à laquelle le fournisseur a donné le guide d’une autre (« RMC Alerte Secours » avec celui de RMC Sport 2) n’affiche plus ses programmes

## 0.2.206
- Nouvelle rubrique MMA : galas de l’UFC, du PFL et de Cage Warriors (carte des combats, heures des préliminaires et de la carte principale, résultats), plus KSW, ARES et Hexagone trouvés dans le guide, avec la chaîne qui les diffuse
- Réglages › Affichage : les rubriques Foot et MMA peuvent être désactivées

## 0.2.205
- Réglages : barre de chargement pendant la mise à jour de la playlist, avec l’étape en cours (téléchargement, enregistrement des chaînes, guide TV) et le pourcentage
- Radios : NRJ, Nostalgie, Chérie FM… reconnues comme radios : plus de « Pas d’information de programme » (ni « Pas de programme » dans le guide)
- Aperçu des radios et web radios : le logo reste affiché avec une petite animation qui suit la musique

## 0.2.204
- Radios : à la place de « Pas d’information de programme », l’accueil et le menu des chaînes affichent le titre en cours des radios qui le publient (Radio France, Skyrock, Nova, RFM, Europe 2, Jazz Radio…), sinon le genre de la radio, ou rien

## 0.2.203
- Baisser le son des pubs : plus de page de pub en plein programme après un changement de qualité de la chaîne (le logo est d'abord revu sur la nouvelle qualité, ou réappris s'il n'y est pas à la même place)
- Baisser le son des pubs : une musique déjà entendue dans une pub n'ouvre plus de page de pub tant que le logo de la chaîne est à l'image
- Infos de lecture : la ligne « Pubs » dit ce qui a ouvert la page de pub en cours

## 0.2.202
- Lecteur : badge « Rediffusion » dans le bandeau quand un match est rediffusé (déjà passé plus tôt dans le guide, ou annoncé comme tel), et jamais de score final sur une rediffusion

## 0.2.201
- Vidéo du direct de Skyrock : plus d'icône de pause au milieu de l'image, et la radio repart bien quand la vidéo s'arrête
- Vidéo du direct de Skyrock : la meilleure qualité est demandée à YouTube, et la qualité reçue s'affiche dans les infos de lecture (« Vidéo YouTube »)

## 0.2.200
- Baisser le son des pubs : les bandes-annonces enchaînées sans silence entre elles (CNews, TMC, France 5) restent baissées au lieu de remonter au bout de 30 s

## 0.2.199
- Films et séries : ceux déjà vus passent à la fin des listes et des rangées (pas ceux en cours, qui gardent leur place)

## 0.2.198
- Configurer une autre télé : un QR code permet de tout remplir depuis le téléphone (même Wi-Fi), puis l'envoi part tout seul
- Configurer une autre télé : écrire « king365 » à la place du serveur installe un compte King 365
- Configurer une autre télé : la playlist installée s'appelle toujours « NixTV »

## 0.2.197
- Réglages : les clés des services (fiches des films et séries, foot, titres des radios) rejoignent la page « Configuration et sauvegarde »

## 0.2.196
- Réglages : la configuration rapide rejoint la page « Configuration et sauvegarde » (avec la configuration à distance et le fichier de sauvegarde), rangée en dernier avec « Films, séries et foot », les réglages les moins touchés

## 0.2.195
- Nouvel écran de premier lancement : trois choix côte à côte (mon abonnement, mon téléphone, on me l'installe avec le code déjà affiché), et un accès aux réglages pour restaurer une sauvegarde ou relier une autre télé
- La configuration rapide n'est plus imposée avant d'avoir des chaînes : elle vient une fois la playlist chargée
- Réglages réorganisés : Playlist et guide, Chaînes (rangement, chaînes françaises, France 3, catégories masquées), Image, Son et radios (radios, pubs, sortie du son), Affichage, Films séries et foot, Télés reliées, Sauvegarde et transfert (configuration à distance et fichier de sauvegarde), Réseau, Mise à jour

## 0.2.194
- Configuration à distance : au premier lancement, la télé affiche un code ; de chez vous (Réglages › Configuration à distance › Configurer une autre télé), entrez ce code et envoyez sa playlist, vos réglages, vos clés et les catégories à masquer : tout s'installe tout seul, sans relier les deux télés
- Réglages › Configuration à distance › « Afficher le code de cette télé » : pour la reconfigurer plus tard (nouveau compte, par exemple)
- Animation des radios : le nom de la radio et son genre passent dans le coin en haut à gauche
- Animation des radios : couleurs tirées de la pochette du morceau quand elle en a (sinon celles de la radio)
- Animation des radios : liste des artistes affichée en entier (écrite plus petit quand elle est longue)

## 0.2.193
- Animation « Vinyle » des radios : la pochette du morceau s'affiche aussi en carré, fixe, au-dessus du titre (en plus du disque qui tourne)

## 0.2.192
- Live vidéo de Skyrock : image en meilleure qualité, et le bandeau ne reste plus affiché (OK ne met plus en pause la radio cachée sous la vidéo)
- Animation des radios : titre du morceau affiché en entier (écrit plus petit quand il est long)

## 0.2.191
- Skyrock : pendant une émission filmée en direct (Planète Rap, 20 h – 21 h), la vidéo du live s'affiche en plein écran sur la station, avec son son ; à la fin, l'animation et la radio reviennent

## 0.2.190
- « Contenus français seulement » masque aussi la catégorie « Autres chaînes » (KTO, Daystar…)
- Streaming : le menu des catégories s'ouvre sur la catégorie affichée, même loin dans la liste (au lieu de la recherche)
- Streaming : le menu des catégories se referme bien après le choix d'une catégorie, même quand sa liste met un instant à arriver
- Streaming, films et séries : retour direct sur la rangée de la dernière affiche ouverte, sans passer par le haut de la page

## 0.2.189
- Radios : vrai logo de Skyrock (et des autres radios connues) à la place de l'image de la playlist
- Logos ajoutés : Dublab, Alpha Boys School Radio, Sensi Hip Hop
- Fun Radio et les autres radios de l'appli : quand le flux est illisible, l'appli passe d'elle-même au second moteur de lecture au lieu d'afficher « Flux invalide »

## 0.2.188
- Animation des radios : nouvel affichage du morceau en cours, avec le titre en grand, l'artiste dessous, la radio et son genre en petit au-dessus
- Mode « Vinyle » : sur la télé, le disque est à gauche et le morceau à droite (ils ne se chevauchent plus)
- Autres animations : pochette du morceau en grand à côté du titre

## 0.2.187
- Animation « Vinyle » des radios : la pochette du morceau en cours est au centre du disque et tourne avec lui (le logo de la radio passe dans la carte du bas)

## 0.2.186
- Nouveau : Réglages › Télés reliées. Reliez vos télés avec un code à 6 chiffres : elles gardent les mêmes favoris, « Déjà vu », reprises de lecture, catégories masquées, réglages et clés des services
- Une télé neuve reliée reçoit aussi la playlist des autres ; chaque télé garde sinon son propre compte
- Les changements arrivent même sur une télé éteinte au moment du changement, dès qu'elle se rallume (échange chiffré par Internet)

## 0.2.185
- Films et séries : catégories sous un nom propre (« Science-fiction et horreur », « Drame », « Séries coréennes »… au lieu de « SC FICTION | HORREUR » ou « DRAME ( NETFLIX| PRIME | HBO… ) »)
- Réglage « Contenus français seulement » (anciennement « Chaînes françaises seulement ») : masque aussi les films et séries étrangers (arabes, maghrébins, turcs, polonais)
- Guide TV : la fiche d'un film ou d'une série affiche son année de sortie, même quand le guide ne la donne pas

## 0.2.184
- Radios et Web radios : la détection des pubs ne baisse plus la musique (elle prenait le silence entre deux morceaux pour une coupure pub)

## 0.2.183
- Radios : le morceau en cours d'Europe 2, de RFM et de Reggae.fr vient maintenant de leur site (avec la pochette), sans passer par la reconnaissance
- RTL : l'émission en cours et ses animateurs s'affichent

## 0.2.182
- Radios : le morceau en cours vient maintenant directement de Skyrock, Radio Nova, Jazz Radio, M Radio et Générations (comme déjà pour Radio France), avec la pochette : plus besoin de la reconnaissance à l'écoute pour ces radios, qui reste pour les autres
- Nouvelles radios dans « Radios » : Nova Hip-Hop, Nova Reggae et Nova Soul

## 0.2.181
- Radios : le morceau en cours s'affiche à l'écran, même quand la radio ne l'annonce pas : pris sur le service de Radio France (FIP, Mouv', France Inter…, avec la pochette de l'album), sinon reconnu à l'écoute comme Shazam (quelques reconnaissances par jour sans clé, illimitées avec une clé AudD dans Réglages › Services)
- Radios : l'animation se change directement depuis les options du lecteur (touche Menu), rubrique « Animation des radios » en tête
- Les couleurs de l'animation représentent la radio : vert, jaune et rouge pour le reggae, noir, blanc et rouge pour le ska, or et violet pour le rap…
- Logos pour les Web radios et les radios de la playlist qui n'en avaient pas (NRJ, RTL, RFM, RMC, Nostalgie, Skyrock, Europe 1 et 2…)
- Nouvelles radios françaises dans « Radios » : RTL2, Fun Radio, Chérie FM, Rire & Chansons, Générations, Radio Nova, Radio FG, Latina, M Radio, Alouette, Jazz Radio, TSF Jazz, FIP, France Inter, franceinfo, France Culture, France Musique, Radio Classique, Sud Radio, BFM Business
- Web radios : FIP Rock, La Grosse Radio Rock et La Grosse Radio Metal retirées

## 0.2.180
- Enregistrements d'analyse : après 2 heures sur la même chaîne, l'enregistrement se découpait en fichiers d'une seconde (26 d'affilée sur TF1 le 17 novembre) ; chaque fichier mesure maintenant sa propre durée
- « Baisser le son des pubs » : plus rien n'est baissé sur les chaînes « 24/24 » de M6+ (Les Marseillais, Incroyables Transformations, Turbo…), qui n'ont pas de pubs (le son baissait parfois après l'écran « M6+ revient dans un instant »)
- Enregistrement automatique : les chaînes analysées le 18 novembre (TF1, W9, CStar, 6ter, T18, Novo19, TF1 Séries Films, L'Équipe, France 5) passent après les moins connues

## 0.2.179
- Web radios : nouvelle catégorie « Web radios », à part des radios de la playlist
- Nouvelles Web radios sans pub : rap et hip-hop (Mouv', FIP Hip-Hop, West Coast G-Funk, Sensi Hip Hop), groove (FIP Groove, Dublab), ska (Tonic Ska Radio, Boot Boy Radio), électro, jazz, musiques du monde, rock et metal, en plus du reggae
- « Pendant les pubs » : toutes les Web radios peuvent maintenant être choisies, dans une liste avec leur genre
- Animation des radios : les radios et Web radios n'affichent plus un écran noir mais une animation qui suit la musique (Spectre, Ondes, Aurore, Particules, Vinyle, ou Mélange), avec le nom de la radio et le morceau en cours ; à choisir ou désactiver dans Réglages › Son › Animation des radios
- Guide TV encore enrichi : epgshare01 (France et Rakuten TV : presque toutes les chaînes Rakuten TV ont maintenant leur programme) et le guide du fournisseur de la playlist (surtout les chaînes étrangères : Portugal, Allemagne, États-Unis, Canada, Royaume-Uni, Espagne…)

## 0.2.178
- Guide TV enrichi : les programmes de Pluto TV, Samsung TV Plus et Plex complètent le guide habituel pour les chaînes gratuites. Presque toutes les chaînes Pluto TV ont maintenant leur programme, ainsi que les deux tiers des chaînes Rakuten TV et quelques autres (Drive TV, BBC Earth, Masha et Michka, Les Lapins Crétins, Journal du Golf…)
- Le guide est relu une fois au premier lancement pour les ajouter

## 0.2.177
- Enregistrement pour l'analyse des pubs (à la main ou automatique) : les chaînes passent dans leur moins bonne qualité tant qu'il dure. La détection n'utilise que des images réduites et le son, pareils dans toutes les qualités : moins de connexion et moins de travail pour la box ou la Fire TV. La qualité habituelle revient à l'arrêt (une qualité choisie à la main dans les options reste prioritaire)

## 0.2.176
- Radios Internet reggae sans pub ajoutées dans la catégorie « Radios », après celles de la playlist : FIP Reggae, SomaFM Heavyweight Reggae, La Grosse Radio Reggae, Reggae.fr et Alpha Boys School Radio (Jamaïque)
- La playlist est relue une fois au premier lancement pour les ajouter

## 0.2.175
- Chaînes rassemblées : les chaînes Pluto TV et Rakuten TV sont maintenant rangées par thème comme les autres (documentaires dans Découverte, UFC et sports de combat dans Sport, films dans Cinéma, dessins animés dans Jeunesse…) au lieu de rester dans leur propre catégorie
- Nouvelle catégorie « Radios » (NRJ, RTL, RMC, Skyrock, Nostalgie…)
- Quelques chaînes mieux rangées : L’Équipe Cinéma et Bouygues Cinéma dans Cinéma, Tech&Co dans Info, MySports dans Sport, Les Marseillais et Zone interdite de Pluto TV dans Séries et divertissement

## 0.2.174
- Direct figé : une chaîne qui ne donne plus d’image depuis 20 secondes (écran noir ou image arrêtée, sans message) est rouverte toute seule
- Direct coupé : l’appli réessaie pendant environ 4 minutes au lieu de 8 secondes, pour qu’une coupure du fournisseur la nuit ne laisse plus un écran noir au matin
- Qualité automatique plus patiente : elle ne baisse plus au moindre petit chargement (10 secondes de blocage, ou 3 vrais chargements en 2 minutes), et une coupure du flux est d’abord réessayée dans la même qualité

## 0.2.173
- Enregistrements d’analyse : après un changement de chaîne, ils notent que le son n’est plus baissé (avant, l’ancienne baisse semblait continuer)
- Enregistrement automatique : L’Équipe et Novo19 (analysées le 17 novembre) passent après les chaînes moins enregistrées

## 0.2.172
- Enregistrement automatique : CNews, LCI, T18 et Novo19 (analysés le 16 novembre au soir) passent après les chaînes encore jamais enregistrées

## 0.2.171
- « Baisser le son des pubs » : le son ne reste plus baissé plus d’une minute sur la météo ou une émission quand le logo de la chaîne disparaît sans pub (vu sur France 2) : sans changement de pub en 30 secondes, il remonte
- Enregistrement automatique : les chaînes analysées le 16 novembre (TF1, France 2, France 3, M6, Gulli, BFMTV, CNews) passent après les autres

## 0.2.170
- Enregistrements d’analyse : les décisions de la détection sont écrites toutes les 30 secondes, et ne sont plus perdues quand l’appli est fermée d’un coup (mise à jour, système)

## 0.2.169
- Enregistrements d’analyse : ils ne passent plus que par filebin (plus de téléchargement depuis le téléphone) ; Réglages › Son › Enregistrements montre l’adresse de la page avec un QR code à scanner
- Enregistrement automatique plus malin : il va d’abord sur les chaînes à pub les moins enregistrées jusqu’ici (dès le lancement), passe en dernier celles qui ne se lisent pas, et couvre plus de chaînes de la TNT (Gulli, BFMTV, CNews, LCI, CStar, T18, Novo19, L’Équipe, RMC Découverte, RMC Life)

## 0.2.168
- Envoi sur filebin : un enregistrement bien reçu par filebin (taille vérifiée) est supprimé de l’appareil, pour libérer la place

## 0.2.167
- Enregistrements d’analyse : nouveau réglage « Envoyer les enregistrements sur filebin » (Réglages › Son) : chaque enregistrement terminé part tout seul sur une page filebin propre à l’appareil, plus rien à récupérer sur le téléphone
- Téléchargement depuis le téléphone : la taille annoncée est maintenant mesurée exactement (le fichier ne doit plus arriver vide, à 0 Ko)

## 0.2.166
- « Baisser le son des pubs », réglé sur 10 h d’enregistrements de la nuit du 15 au 16 novembre (TF1, M6, W9, TMC, TFX, 6ter…) :
- Le son ne remonte plus en pleine page de pub quand une pub ressemble quelques secondes au logo de la chaîne : il faut revoir le logo 3 secondes, et s’il repart aussitôt, le son rebaisse
- Une page de pub qui commence par des bandes-annonces enchaînées est prise plus vite : sur une chaîne où le logo part pendant les pubs, 20 secondes sans logo suffisent
- Outil d’analyse : environ 81 % des secondes de pub baissées sur ces enregistrements (68 % avant), pour 1 minute de programme baissé à tort en plus sur 8 heures

## 0.2.165
- Récupération des enregistrements sur le téléphone : la télé annonce maintenant la taille exacte du fichier. Certains téléphones (iPhone) enregistraient un fichier vide

## 0.2.164
- « Baisser le son des pubs » et enregistrement d’analyse : un changement de qualité (ou de serveur) sur la même chaîne ne remet plus tout à zéro comme un changement de chaîne. Une page de pub en cours reste détectée (son toujours baissé), le logo appris est gardé, et l’enregistrement continue sans coupure

## 0.2.163
- Correction : avec une clé USB branchée, l’ouverture des Réglages pouvait bloquer l’appli, fermée par le système (« ne répondait plus »). La clé est maintenant lue en arrière-plan, aussi dans le lecteur (enregistrement d’analyse, musique des pubs)

## 0.2.162
- Enregistrement d’analyse : il continue quand on change de chaîne par l’accueil, le guide ou l’aperçu (et plus seulement avec haut/bas). Il s’arrête par les options du lecteur, ou par Réglages › Son › « Enregistrements pour l’analyse des pubs », qui le montre en cours
- Réglages › Son › Enregistrements : chaque enregistrement a son bouton « Supprimer », en plus de « Tout supprimer »
- Un enregistrement arrêté avant 15 minutes n’est pas gardé (trop court pour contenir assez de pages de pub) ; l’appli le dit

## 0.2.161
- Enregistrement d’analyse : environ 3 fois plus léger (environ 27 Mo par heure au lieu de 90). Il garde ce qui sert à rejouer la détection (empreintes du son au lieu du son, coins de l’image où se trouve le logo, petite vignette toutes les 5 secondes) ; chaque fichier est coupé avant 30 Mo pour pouvoir être envoyé

## 0.2.160
- Enregistrement d’analyse : coupé tout seul en fichiers d’une heure (environ 90 Mo chacun), plus faciles à envoyer ; l’enregistrement continue sans interruption
- Dans la mémoire de l’appareil, les 24 derniers fichiers sont gardés (une nuit entière), au lieu des 4 derniers
- Enregistrement automatique : lancé depuis une chaîne ouverte par « Toutes les chaînes », il passe d’une grande chaîne à pub de la TNT à l’autre (TF1, France 2, France 3, M6, W9, TMC, TFX, TF1 Séries Films, 6ter, RMC Story), au lieu de toutes les chaînes dans l’ordre. Depuis les favoris ou une catégorie, il reste dans cette liste

## 0.2.159
- Réglages › Son › « Pendant les pubs » : au lieu de baisser le son, l’application peut mettre une radio sans pub (FIP, FIP Rock, FIP Jazz, France Musique… au choix) ou votre musique. Le son de la chaîne est coupé pendant la pub, la musique monte en fondu puis s’efface au retour du programme ; le bandeau affiche « Pub : FIP à la place »
- « Ma musique » : envoyez vos morceaux depuis le téléphone, par l’adresse affichée dans les réglages (même Wi-Fi), ou mettez-les dans un dossier « NixTV/musique » sur une clé USB
- Options du lecteur pendant une pub : « Ce n’est pas une pub : remettre le son », si la détection s’est trompée (pas de nouvelle baisse pendant 3 minutes)

## 0.2.158
- Clé USB pour les enregistrements d’analyse : mieux détectée. Quand le système ne donne pas de dossier à l’appli sur la clé (box sous LineageOS…), Réglages › Son propose « Autoriser l’accès à la clé USB » (accès à tous les fichiers) et l’enregistrement va dans un dossier « NixTV » de la clé. Si la clé est vue mais pas utilisable, la ligne dit pourquoi, et la liste des stockages vus par l’appli s’affiche
- Essai : « Enregistrement automatique » dans les options du lecteur. Il enregistre et passe tout seul à la chaîne suivante toutes les 30 minutes (sans quitter une page de pubs en cours ; tout de suite si la chaîne ne se lit pas), dans la liste d’où la chaîne a été ouverte (favoris, catégorie). On peut le laisser tourner toute la nuit ; l’écran reste allumé

## 0.2.157
- Réglages › Son › « Emplacement des enregistrements » : les enregistrements pour l’analyse des pubs peuvent aller sur une clé USB branchée à l’appareil, au lieu de sa mémoire. Sur la clé, tous sont gardés ; si elle est débranchée, l’appli le dit au lieu d’enregistrer

## 0.2.156
- « Enregistrer pour l’analyse des pubs » : l’enregistrement dure jusqu’à ce qu’on l’arrête (plusieurs heures possibles, environ 90 Mo par heure), et continue quand on change de chaîne. Il s’arrête tout seul seulement si la place manque sur l’appareil
- L’enregistrement note aussi ce qui a fait baisser ou remonter le son à chaque page de pubs (logo parti ou revenu, carton de la chaîne, pub déjà entendue, repères du flux), pour repérer les erreurs de la détection
- Un enregistrement interrompu (application fermée par le système) est gardé jusqu’à ce moment

## 0.2.155
- « Enregistrer pour l’analyse des pubs » (options du lecteur) : une heure au lieu de 20 minutes (environ 90 Mo), pour avoir plusieurs pages de pub dans un même enregistrement

## 0.2.154
- Options du lecteur › « Enregistrer pour l’analyse des pubs (20 min) » : l’application garde ce que la détection des pubs reçoit (le son en qualité réduite, une petite image en gris par seconde, ses décisions), sans la vidéo, pour améliorer la détection sur TF1, M6, France Télévisions…
- Réglages › Son › « Enregistrements pour l’analyse des pubs » : une adresse à ouvrir sur un téléphone relié au même Wi-Fi, pour télécharger les enregistrements
- « Baisser le son des pubs » : l’horloge de la détection ne prend plus de retard (environ 1 seconde par minute)

## 0.2.153
- « Baisser le son des pubs » : quand le flux annonce lui-même ses pages de pub (repères de la régie, laissés par certaines chaînes ou fournisseurs), le son baisse dès la première seconde de pub et revient pile à la reprise du programme
- « Baisser le son des pubs » : l’application retient les pubs qu’elle a entendues (une empreinte du son, quelques Mo au plus) et les reconnaît en deux à trois secondes quand elles repassent, sur n’importe quelle chaîne
- Infos de lecture : deux nouvelles lignes, « Repères de pub » (le flux en porte-t-il ?) et « Pubs déjà entendues » (minutes apprises, pubs reconnues)

## 0.2.152
- Fire TV (et autres appareils avant Android 12) : l’aperçu vidéo du volet de droite affiche de nouveau l’image. Le son passait mais l’image restait invisible, cachée par le fondu du bas du volet, retiré sur ces appareils

## 0.2.151
- « Dernier incident » (Réglages) : la mémoire est relevée toutes les 15 secondes tant que l’application est affichée (sa mémoire réelle toutes les minutes). Après une fermeture par le système, la carte dit donc où en était la mémoire juste avant, et non au dernier changement d’écran
- Quand NixTV n’utilisait presque pas de mémoire au moment de la fermeture, la carte le dit : c’est le reste de l’appareil qui en manquait (système, autres applications restées ouvertes)

## 0.2.150
- Petits appareils (Fire TV d’environ 1 Go de mémoire) : le lecteur garde moins de flux d’avance (direct et films) et moins d’images en mémoire, pour que le système ne ferme plus l’application en pleine lecture faute de mémoire
- Quand l’appareil signale qu’il manque de mémoire pendant une lecture, l’application rend aussitôt les images de l’accueil gardées en mémoire et ne garde que quelques secondes de flux d’avance pendant trois minutes
- « Dernier incident » (Réglages) : après une fermeture par le système, la carte dit aussi la mémoire réelle de l’application (images, décodeur, Java…), la mémoire totale de l’appareil, et la vidéo qui passait (taille, format, décodeur)

## 0.2.149
- Menu des chaînes du lecteur : le programme en cours ne disparaît plus de la liste quand le précédent se termine (après minuit, plusieurs chaînes restaient sans programme alors que le volet de droite l’affichait). Les favoris et le volet de droite suivent aussi le changement de programme
- Options du lecteur : la qualité tient sur une seule ligne. Chaque appui sur OK passe au mode suivant (Meilleure qualité, HD maximum, Économie, puis les versions de la chaîne : FHD, HD…), appliqué 2 secondes après le dernier appui

## 0.2.148
- Lecteur, touche Menu › Options : nouvelle partie « Qualité de la chaîne », qui propose les versions de la chaîne (4K, FHD, HD, SD) et « Automatique ». Une qualité choisie reste pour cette chaîne jusqu’à la fermeture de l’application : la chaîne s’ouvre dans cette qualité et n’en change plus d’elle-même
- Les messages du bandeau comme « Connexion lente : passage en HD » disparaissent au bout de 8 secondes (ils restaient affichés jusqu’à la chaîne suivante)
- Nouveau réglage « Chaînes françaises seulement » (Réglages, avec « Rassembler les chaînes ») : il masque les chaînes et les catégories des autres pays (belges, suisses, arabes, anglaises…) dans l’accueil, le guide, le zapping et la recherche. La section Foot les garde : un match diffusé seulement sur une chaîne étrangère y reste affiché, et se lance
- « Rassembler les chaînes » : les catégories du fournisseur (« FR TV SD », « FR TV HD », « FR TV FULL HD »…) sont remplacées par les catégories par thème dès le lancement de cette version, sans attendre que la playlist soit relue (cette relecture, longue sur une grosse playlist, peut tarder ou être interrompue par une lecture)

## 0.2.147
- « Baisser le son des pubs » entièrement refait, à partir de vrais enregistrements de huit chaînes (RMC Story, RMC Découverte, RMC Life, L’Équipe, BFM 2, Euronews, TV Monaco, Fréquence Novelas). Une pub n’est plus reconnue au seul silence entre deux pubs, mais au silence pendant lequel l’image change de plan ou montre le carton de la chaîne : la pause d’un invité dans une émission ne compte plus
- Le son ne baisse plus en plein programme. Sur les mêmes enregistrements, l’ancienne détection baissait le son à tort pendant 18 minutes sur 5 h 20 de programme (émission de plateau de L’Équipe, BFM 2, Euronews, une telenovela) ; la nouvelle, moins d’une minute en tout, à la reprise du programme
- Le son reste baissé d’un bout à l’autre de la page de pub : il remontait au milieu quand deux pubs s’enchaînaient sans silence, ou quand les mentions légales d’une pub étaient prises pour le logo de la chaîne
- Films, séries et épisodes à la demande : la détection ne s’applique plus (il n’y a pas de pub, et un changement de scène pouvait baisser le son). Elle s’applique aux chaînes en direct et à leurs replays
- Le logo de chaque chaîne est appris une fois (une minute et demie de programme) puis gardé sur l’appareil : ensuite, la pub est reconnue dès la fin de sa première réclame, et le son revient une à trois secondes après la reprise du programme. La toute première fois sur une chaîne, compte environ une minute de pub avant la baisse
- Infos de lecture (touche Menu › Infos de lecture) : nouvelle ligne « Pubs », qui dit ce que la détection voit sur ton appareil (logo de la chaîne à l’image, absent, pas encore reconnu, image illisible, son envoyé tel quel à l’ampli)
- Appareil qui ne laisse pas lire l’image : la détection se fait au son seul, avec prudence (elle préfère manquer une page de pub que baisser le son d’un programme)

## 0.2.146
- Liste des chaînes : elle ne remonte plus toute seule en haut quand ses programmes sont relus (toutes les 5 minutes) ou après une actualisation du guide ou de la playlist ; elle reste sur la chaîne sélectionnée (celle-ci restait choisie, mais hors de l’écran)

## 0.2.145
- Retour à l’accueil juste après avoir choisi une chaîne d’une autre catégorie dans le menu du lecteur : la liste ne change plus de catégorie sous tes yeux une fois affichée (la sélection pouvait se perdre, et le menu de gauche s’ouvrir)

## 0.2.144
- Live TV : haut / bas (et chaîne + / −) restent dans la catégorie d’où la chaîne a été ouverte (accueil, guide ou menu des chaînes), en boucle : depuis la première chaîne de « Canal+ », bas va à la dernière chaîne de « Canal+ » (il partait à la chaîne d’avant dans toutes les chaînes). Ouverte depuis « Toutes les chaînes » ou une recherche : toutes les chaînes, comme avant ; depuis les favoris : les favoris
- Interface Streaming : au retour à l’accueil (appui long sur Retour), la sélection va sur la chaîne regardée même quand elle est loin dans la liste ; elle se perdait parfois, et le menu de gauche s’ouvrait

## 0.2.143
- Interface Streaming : choisir une catégorie dans le volet des chaînes, même celle déjà affichée, referme le volet et met la sélection sur les chaînes (sur la première chaîne d’une nouvelle catégorie) ; elle partait au menu de gauche, qui s’ouvrait
- Chaîne descendue toute seule en qualité inférieure (versions FHD ou HD en panne) : elle ne repart de cette qualité que pendant une heure, ensuite de la meilleure ; elle repartait de SD des heures plus tard, puis remontait peu à peu

## 0.2.142
- Chaînes rassemblées : les catégories du fournisseur (« FR TV FHD », « FR TV HD »…) laissent la place à des catégories par thème, dans l’ordre d’une télé : TNT, Canal+, Cinéma, Séries et divertissement, Sport, Découverte, Jeunesse, Musique, Info, Régions, Outre-mer, Matchs en direct, Autres chaînes ; Pluto TV, Rakuten TV et les chaînes étrangères gardent leur catégorie. Le menu des chaînes du lecteur et le guide suivent les mêmes catégories
- Chaînes rassemblées : chaque chaîne porte son vrai nom, sans « FR| » : « Ciné+ Frisson », « Canal+ Cinéma(s) », « France 3 Alpes », « BFMTV », « L’Équipe »…
- Options du lecteur (touche Menu) : nouveau choix « Version du son » pour une chaîne proposée en plusieurs versions (son normal, Dolby Digital, double audio) ; la chaîne repart tout de suite sur la version choisie, et s’ouvre ensuite directement sur elle (aperçu de l’accueil compris)
- Les catégories que tu avais masquées le restent, et restent dans Réglages › Catégories pour les remontrer
- Réglage « Rassembler les chaînes » coupé : les catégories et les noms de la playlist reviennent
- La playlist est relue au lancement qui suit la mise à jour

## 0.2.141
- Live TV : chaîne choisie dans une autre catégorie du menu des chaînes (pendant la lecture) : au retour à l’accueil, la liste est sur cette catégorie et la sélection sur la chaîne regardée (elle revenait sur la chaîne ouverte au départ, ou se perdait)
- Même chose après avoir zappé hors de la catégorie ouverte : l’accueil passe sur « Toutes les chaînes », sélection sur la chaîne regardée

## 0.2.140
- Nouveau réglage « Rassembler les chaînes » (Réglages › Lecture › Chaînes, activé d’office) : une seule ligne par chaîne, même quand la playlist la propose en plusieurs versions de son (double audio, Dolby Digital) ou l’écrit de plusieurs façons (« CHASSE & PÊCHE » et « CHASSE ET PECHE », « TELETOON +1 » et « TELETOON+ 1 »…), dans « Toutes les chaînes » comme dans chaque catégorie
- « Toutes les chaînes » rangée comme sur une télé : la TNT dans l’ordre des numéros (TF1, France 2, France 3, France 4…), puis Canal+, le cinéma, les séries, le sport, la découverte, la jeunesse, la musique, l’info, les chaînes régionales et d’outre-mer, les chaînes « événement » (matchs en direct seulement), et enfin les autres ; les catégories, le zapping et le guide suivent le même ordre
- Les fausses chaînes de séparation de la playlist (« ▀▄ FR ▀▄ REGIONALES ▄▀ ») disparaissent, et les autres éditions régionales de France 3 aussi : seule France 3 reste, avec juste après elle celle de ta région si tu l’as choisie (Réglages › Région France 3)
- Réglage coupé : les chaînes telles que la playlist les présente, versions de son à part (« CANAL+ (Double audio) », « CANAL+ (Dolby) ») et dans l’ordre de la playlist
- Noms plus propres : « BFM BUSINESS » au lieu de « BFM BUSINESS / », « BEIN SPORTS FRANCE LIGUE 1 » sans « (CHAINE ) »
- La playlist est relue au lancement qui suit la mise à jour ; favoris et chaînes récentes suivent les chaînes regroupées

## 0.2.139
- Chaînes en plusieurs versions de son (« CANAL+ CINEMA(S) », « … (DOUBLE AUDIO) », « … DOLBY DIGITAL », pareil pour Ciné+ Festival…) : une seule chaîne dans la liste, qui s’ouvre d’office sur la version double audio (VF et VO au choix), sinon Dolby Digital ; la playlist est relue au lancement qui suit la mise à jour
- Favoris et chaînes récentes enregistrés sous une version « Double audio » ou « Dolby » suivent la chaîne regroupée

## 0.2.138
- Fiche d’une série : la durée des épisodes vient d’abord de ton serveur (durée exacte de chaque fichier), même pour une série que TMDB ne connaît pas encore ; TMDB reste utilisé sinon
- Interface Classique : le bouton de retour au menu devient un rond discret avec une flèche ; sélectionné, il s’éclaire et affiche « Menu »

## 0.2.137
- Retour à l’accueil après un changement de chaîne en plein écran : la sélection va enfin sur la dernière chaîne regardée (la liste la redonnait aussitôt à la chaîne ouverte au départ)

## 0.2.136
- Direct mis en pause une deuxième fois (ou après un retour en arrière) : la lecture reprend normalement ; l’image restait figée jusqu’au changement de chaîne, même en remettant pause puis lecture

## 0.2.135
- Retour à l’accueil après un changement de chaîne en plein écran : la sélection va vraiment sur la dernière chaîne regardée (l’écran refusait la sélection un instant au retour, et la liste revenait sur la chaîne ouverte au départ)

## 0.2.134
- Fiche d’une série : la durée de chaque épisode s’affiche sur sa vignette (en bas à droite), et à droite de chaque épisode dans la liste de l’interface classique ; elle vient de TMDB (pour l’épisode en cours, la durée réelle du fichier)

## 0.2.133
- Retour à l’accueil après avoir changé de chaîne en plein écran : la sélection (et l’aperçu) est sur la chaîne regardée en dernier, et non plus sur celle ouverte au départ (si elle est dans la liste affichée)

## 0.2.132
- Films en double sous leur titre français et leur titre original (« Le Virtuose » et « The Virtuoso », « Star Trek : Sans limites » et « Star Trek Beyond ») : une seule affiche, sous le titre français ; l’autre copie se choisit sur la fiche (bouton « Version », avec son titre). Les doublons déjà affichés une fois disparaissent à la prochaine lecture de la playlist (au lancement qui suit la mise à jour)
- Recherche de films : le titre original trouve aussi le film rangé sous son titre français
- Favoris, reprises et « Déjà vu » enregistrés sous le titre original suivent le film

## 0.2.131
- Aperçu → chaîne en grand (OK), et retour : l’image ne reste plus noire ; elle passe d’un écran à l’autre sans que le décodeur change de destination (Android 10 et plus)
- Retour à l’accueil depuis une chaîne : l’image continue en grand jusqu’à ce que l’aperçu la reprenne, au lieu d’un écran noir
- Réglages › Aperçu : nouveau réglage « Passage sans coupure vers le plein écran » (activé) ; coupé, la chaîne est rouverte à chaque passage, comme avant
- Android 9 ou avant : la chaîne est rouverte à chaque passage entre l’aperçu et le plein écran (le passage sans coupure pouvait y laisser l’image noire)
- Infos de lecture, ligne « Aperçu » : dit aussi pourquoi la chaîne a été rouverte (Android 9 ou avant, réglage coupé)

## 0.2.130
- Aperçu → chaîne en grand (OK) : le flux de l’aperçu est vraiment repris, aussi avec « Baisser le son des pubs », un décodeur choisi, et pour les chaînes en plusieurs versions (l’aperçu joue la version que la chaîne ouvrira)
- Chaîne refusée un instant par l’abonnement juste après la fermeture de l’aperçu : nouvel essai dans la même qualité, au lieu de « Connexion lente » et d’une qualité plus basse
- Retour à l’accueil depuis une chaîne : l’aperçu continue sur le même flux, aussi avec « Baisser le son des pubs » ou un décodeur choisi
- Infos de lecture : nouvelle ligne « Aperçu » qui dit si le flux de l’aperçu a été repris, ou pourquoi il a été rouvert
- Fiche d’un film ou d’une série : le bouton « Bande-annonce » revient à côté de « Regarder » ; il ouvre SmartTube (YouTube sans pub) s’il est installé, sinon le lecteur de l’appli
- Bande-annonce en plein écran : « Retour » ramène en haut de la fiche, sur « Regarder »
- Fiche Streaming : le résumé reste lisible sur les images claires
- « Masquer les chaînes 4K » : un film qui existe aussi hors 4K n’affiche plus le badge 4K dans les listes (la 4K reste proposée en dernière version sur sa fiche)
- Accueil : « Retour » n’ouvre plus de fenêtre « Quitter » ; « Appuyer à nouveau pour quitter » s’affiche 3 secondes, un second appui ferme l’application
- Menu de gauche (Streaming) : le flou couvre tout le menu, jusqu’à son bord droit

## 0.2.129
- Fiche d’un film ou d’une série : la bande-annonce est une grande image sur toute la largeur, tout en bas ; descendre jusqu’à elle l’ouvre en plein écran (le bouton « Bande-annonce » du haut disparaît)
- Bandes-annonces : une version française passe avant une version anglaise, même si ce n’est qu’un teaser ; pour un film récent, l’appli revérifie chaque jour si une VF est arrivée
- Bande-annonce en anglais sans sous-titres français : YouTube les traduit automatiquement en français
- Appareils sous Android 7 (anciennes Fire TV) : correction d’une fermeture possible de l’application à l’ouverture du menu (flou)

## 0.2.128
- Chaîne ouverte depuis son aperçu (OK) : plus de « Connexion lente » ni de baisse de qualité juste après l’ouverture
- Passage de l’aperçu à la chaîne en grand sans temps d’arrêt : l’image et le son continuent pendant l’ouverture
- Retour à l’accueil depuis une chaîne : l’aperçu continue sur le même flux, sans le rouvrir (sauf en pause, en différé, avec « Baisser le son des pubs » ou le son envoyé tel quel à l’ampli)
- Aperçu des chaînes : le flux est lu sans à-coups et ne tourne plus en boucle sur les mêmes secondes ; un flux qui se coupe sans arrêt laisse la place au logo

## 0.2.127
- Chaîne ouverte depuis son aperçu (OK sur la chaîne dont l’aperçu joue) : le plein écran continue sur le flux de l’aperçu au lieu de le rouvrir, la chaîne démarre tout de suite
- Ne s’applique pas avec « Baisser le son des pubs », le son envoyé tel quel à l’ampli ou un décodeur imposé : la chaîne s’ouvre alors comme avant

## 0.2.126
- Menu de gauche et volet des catégories : le flou n’est plus posé que sous le menu, le reste de l’écran reste net
- Flou sous le menu : plus de traits de couleur autour des badges et des cartes

## 0.2.125
- Interface Classique : la touche ☰ de la télécommande ouvre le menu des catégories (films, séries), et le referme

## 0.2.124
- Fiche d’un film ou d’une série (toutes les interfaces, réglage « Bande-annonce en fond ») : la bande-annonce est maintenant en bas de la fiche ; elle s’y lit en petit, et passe en plein écran avec le son quand on descend jusqu’à elle (« Retour » ramène sur la fiche)
- Interface Streaming : la bande-annonce ne joue plus dans le visuel en haut de la fiche (elle est en bas)

## 0.2.123
- Interfaces Classique et Live Center : la bande-annonce démarre aussi dans le fond de la fiche d’un film ou d’une série (réglage « Bande-annonce en fond »), avec le bouton du son

## 0.2.122
- Fire TV : l’application ne se ferme plus d’un coup sur l’écran Films quand la mémoire manque (la bande-annonce du bandeau s’arrête et l’image revient)
- Mémoire presque pleine : les bandes-annonces automatiques font une pause de 10 minutes (le bouton « Bande-annonce » marche toujours)

## 0.2.121
- King : nouveaux serveurs intégrés ; une playlist King déjà enregistrée les reprend en secours au démarrage

## 0.2.120
- Films sans badge de qualité : l’application demande la résolution au serveur (fiche du film) et le badge apparaît sur l’affiche et la fiche
- Films et épisodes lus : leur vraie résolution donne le badge quand le nom n’en indique pas ; gardé après chaque actualisation de la playlist

## 0.2.119
- Interface Streaming : la touche ☰ ouvre aussi le menu de gauche depuis la liste des chaînes (elle ne faisait que le fermer)

## 0.2.118
- Configuration rapide : OK sur une interface lance une vraie démonstration (chaînes, films et séries de démo, à parcourir à la télécommande), puis « Garder celle-ci » ou « Revenir au choix »
- Configuration rapide : l’étape « C’est prêt » s’appelle maintenant « Prêt »
- Foot, « Mes équipes » : bouton « Équipes suivies » pour voir les équipes ajoutées (et ne plus en suivre une)
- Volet des catégories et menu de gauche de Streaming : l’écran derrière est légèrement flouté
- Guide TV : ↓ et ↑ depuis un programme en cours vont au programme en cours de la chaîne voisine (et non plus à celui d’avant)

## 0.2.117
- Chaînes 4K masquées : le lecteur, les favoris et les chaînes récentes montrent le logo et le nom de la version regardée (M6 et non M6 4K)
- Interface Streaming : la touche ☰ de la télécommande ouvre le menu de gauche (et le referme)

## 0.2.116
- Nouvel onglet « King » pour ajouter une playlist : seulement l'identifiant et le mot de passe, les serveurs (principal et secours) sont déjà dans l'application
- Configuration depuis le téléphone : onglet « King » proposé d'office, la télé s'ouvre sur le compte King prérempli
- Ajout d'une playlist sur téléphone : les choix passent sur deux lignes, les mots ne sont plus coupés

## 0.2.115
- Guide TV : plus de chaînes françaises reliées à leur programme (BFM Marseille, Nice, Toulon et DICI Alpes, Ciné+ Family, Festival, Classic et OCS, National Geo Wild, BBC Earth, CGTN, TVPI, Télé Melody, My Zen, RMC Sport Live 4, Guyane Première, chaînes en « FHD+ »)
- Guide TV : une chaîne d'un autre pays (|DE|, |ES|, |AR|…) n'affiche plus le programme de la chaîne française du même nom (DAZN, beIN Sports, Eurosport…)

## 0.2.114
- Recherche globale : les films déjà vus portent la pastille « Déjà vu », comme dans les rangées

## 0.2.113
- Playlist et serveurs de secours : un port écrit à la fin de l'adresse (« :80 ») est conservé et réapparaît dans les réglages

## 0.2.112
- Serveurs de secours (modification de la playlist) : un champ par serveur, avec « Ajouter un serveur » et « Retirer ». Ajouter un serveur ne fait plus retaper les autres (le clavier de la Fire TV effaçait tout le champ)
- « Masquer les chaînes 4K » activé : la fiche d'un film propose d'abord sa version HD ou Full HD (« Regarder » la lit), la 4K reste au choix avec « Version »
- Titres coupés sous les affiches (rangées, recherche) : le titre de l'affiche choisie défile en entier
- Films écrits « (True FR) » (« À la dérive (True FR) » et « À la dérive (FR) ») : une seule affiche, comme pour « Truefrench ». La playlist est relue une fois au premier lancement après la mise à jour, et les deux favoris d'un même film n'en font plus qu'un

## 0.2.111
- « Chargement impossible — connexion coupée » : quand le serveur coupe le téléchargement de la playlist en route, l'application réessaie toute seule deux fois (2 puis 5 secondes plus tard) avant d'afficher l'erreur

## 0.2.110
- Film qui s'arrête et reprend toutes les quelques secondes : la playlist et le guide ne sont plus relus en arrière-plan pendant qu'un film ou une chaîne se lit (ils lui prenaient du débit et de la puissance, surtout juste après une mise à jour). La relecture attend la fermeture du lecteur ; lancée avant, elle s'interrompt et reprend après
- Films et épisodes : davantage de film chargé d'avance (jusqu'à deux fois plus, selon la mémoire de l'appareil), pour passer les ralentissements du serveur sans s'arrêter
- Après une coupure, le film attend une dizaine de secondes d'avance avant de reprendre : sur une connexion trop lente, quelques pauses franches au lieu d'une image qui s'arrête toutes les cinq secondes. Le démarrage et les déplacements restent aussi rapides
- Lecteur VLC : même chose pour les films (6 secondes d'avance au lieu de 2)

## 0.2.109
- France 3 régionales : davantage d'éditions reçoivent leur programme. Les écritures abrégées ou fautives de la playlist sont reconnues : « BNORMANDIE », « NORD PDC », « CHAMP ARDENNE », « POITOUCHAR », « POTOU-CHARENTES », « PROV ALPES », « LANGUE-DOC », « RHONES-ALPES »…
- Une édition régionale absente du guide affiche le programme national de France 3 (le même en dehors des journaux régionaux), au lieu de « Pas d'information »
- La même région écrite de deux façons (« PARIS IDF » en HD et « PARIS ILE DE FRANCE » en FHD) ne fait plus qu'une vignette, avec ses qualités ; de même pour « LE FIGARO TV IDF » et « LE FIGARO IDF », qui reçoit aussi son programme
- « France 3 Haute-Normandie » retrouve son nom (elle s'affichait « France 3 -Normandie »)
- Réglages › Région de France 3 : chaque région n'apparaît qu'une fois ; la région déjà choisie est gardée
- Les favoris, « L'essentiel » du guide et les chaînes récentes suivent les chaînes regroupées
- La playlist et le guide sont relus une fois au premier lancement après la mise à jour

## 0.2.108
- Films : un film que la playlist propose en plusieurs versions (« À la dérive (Truefrench) » et « À la dérive (FR) », la même en VOSTFR, en 4K…) n'apparaît plus qu'une fois dans les listes et la recherche, sous son vrai titre
- Sur la fiche du film, un bouton « Version » fait passer de l'une à l'autre (OK pour changer) ; « Lecture » et « Reprendre » lisent celle qui est affichée. La version française est proposée d'abord
- Les favoris, les reprises de lecture et les « Déjà vu » enregistrés sous l'ancien titre suivent le film : les deux favoris d'un même film n'en font plus qu'un
- La playlist est relue une fois au premier lancement après la mise à jour, pour regrouper ces films
- Affiches : l'étiquette de qualité (4K, FHD, HD) est plus petite et cache moins l'image
- Distribution : les mentions « (voice) », « (uncredited) », « Self »… sont en français (« (voix) », « (non crédité) », « Lui-même »)

## 0.2.107
- « Baisser le son des pubs » refait. Les pubs ne sont pas plus fortes que le programme (l'ancienne méthode, qui guettait un son plus fort, ne pouvait pas les voir) : elles sont maintenant repérées au court silence qui sépare deux pubs
- Le son est remis dès que le logo de la chaîne revient à l'image, à la reprise du programme. Sur une chaîne sans logo reconnu, il revient une trentaine de secondes après la dernière pub
- Le son n'est plus baissé quand un film ou un match démarre plus fort que ce qui précédait
- Réglages › Lecture : l'explication de l'option est mise à jour

## 0.2.106
- Guide TV : davantage de chaînes reçoivent leur programme. Les chaînes que la playlist nomme autrement que le guide sont maintenant reconnues : « TV5 NEWS » (TV5 Monde Info), « L'EQUIPE », « FRANCE INFO TV », « EUROPE 1 », « NAT GEO », « PLANETE+ CI », « SCIENCE & VIE TV », « CANAL+ CINEMA(S) », « LCP ASSEMBLEE NATIONALE », les chaînes « 24/24 » (Turbo, Zone Interdite…) et d'autres
- Le guide est relu une fois au premier lancement après la mise à jour, pour relier ces chaînes à leur programme

## 0.2.105
- Films et séries en mosaïque : le titre sous l’affiche s’affiche sur trois lignes au lieu d’une, il n’est presque plus coupé

## 0.2.104
- Guide TV : plus de léger tremblement en descendant d'une chaîne à l'autre (l'en-tête du programme garde toujours la même hauteur)
- « Ce soir » : sans numéros de chaîne (favoris hors TNT, par exemple), la colonne vide disparaît ; les chaînes et leurs programmes prennent la place
- Mosaïque des chaînes en Live Center : l'aperçu passe en bandeau en haut, comme en Classique ; les vignettes prennent toute la largeur et les noms se lisent mieux
- Mosaïque des chaînes (toutes les interfaces) : l'aperçu en haut est moins haut, on voit deux rangées de chaînes entières
- Streaming : le titre « Catégories » du volet est retiré, la liste commence tout en haut
- Réglages › Région de France 3 : « Languedoc » bien écrit, même quand la playlist écrit « Langue-doc »

## 0.2.103
- Mises à jour deux fois plus légères (environ 27 Mo au lieu de 51 Mo) : l’appli télécharge la version faite pour le processeur de l’appareil. Cette mise à jour-ci se télécharge encore en entier, les suivantes seront plus légères
- Bande-annonce qui ne se lit pas (retirée, réservée à un pays ou aux adultes, ou qui ne démarre pas) : l’appli essaie toute seule les autres bandes-annonces du titre, et n’ouvre l’appli YouTube qu’en dernier recours
- Fiche Classique : la bande-annonce se lit dans l’appli, comme dans la fiche Streaming
- Fiche Classique : en descendant sur la distribution, les noms et les rôles sont en entier à l’écran
- Fiche Classique : en remontant tout en haut, le bouton Retour n’est plus coupé

## 0.2.102
- Réglages › Apparence refait : schémas des trois interfaces à jour (Streaming sans boutons, avec son Top 10 ; Classique avec son menu en grandes tuiles) et descriptions plus courtes
- Apparence : « Chaînes et affiches » regroupe liste ou mosaïque et vignettes par ligne, avec une phrase qui dit où ça s’applique et un petit aperçu qui change en direct
- Apparence : « Par défaut » et « Revenir à… » sont sur la ligne du titre « Couleurs » ; toutes les couleurs restent sur une seule ligne
- La couleur « Classique (bleu) » s’appelle maintenant « Bleu », et sa famille « Essentielles » (pour ne pas confondre avec l’interface Classique)

## 0.2.101
- L’interface « Cinéma Premium » s’appelle maintenant « Classique »
- Classique : « Favoris » du menu d’accueil ouvre une fenêtre avec trois onglets, Films, Séries et Chaînes TV, comme « Reprendre la lecture ». OK ouvre la fiche d’un film ou d’une série ; sur une chaîne, elle se lance et haut/bas passe aux autres chaînes favorites. Appui long : retirer des favoris
- Recherche globale : au retour d’une fiche, la sélection revient sur l’élément ouvert (et non sur « Retour »)
- « Reprendre la lecture » (Classique) : en remontant depuis une affiche, la sélection revient sur l’onglet en cours, sans changer de liste

## 0.2.100
- Fiche d’un film ou d’une série (Cinéma Premium) : en passant d’un bouton à l’autre, l’écran ne descend plus ; il ne défile que si l’élément choisi sort de l’écran
- Fiche Cinéma Premium : les boutons tiennent sur une ligne (le bouton Favoris devient une étoile ronde, comme dans la fiche Streaming)
- « Parce que vous avez regardé » : la rangée montre maintenant les titres que TMDB recommande pour le dernier film ou la dernière série regardés, quand la playlist les a (avant, c’étaient simplement d’autres titres de la même catégorie). Sans recommandation trouvée, la rangée n’apparaît pas
- Top 10 de Cinéma Premium : la qualité passe en bas à droite de l’affiche, un peu transparente

## 0.2.99
- Aperçu des chaînes : quand le son joue sans image (catégorie ouverte dans l’interface Streaming, l’image pouvait mettre 20 s à venir), l’aperçu repart au direct au bout de 2 s et l’image arrive tout de suite

## 0.2.98
- Favoris, « Réorganiser » : la dernière chaîne se déplace de nouveau, et une chaîne ne peut plus être montée au-delà de la première place. Les favoris qui ne s’affichent plus (chaîne retirée de la playlist ou regroupée avec une autre version) ne comptent plus dans le déplacement

## 0.2.97
- Appui long (par exemple pour retirer un favori) : en relâchant OK, l’élément suivant ne s’ouvre plus. Vaut pour toute l’appli
- Accueil Streaming : plus de boutons « Regarder », « Bande-annonce » et « Plus » sur le bandeau ; la sélection démarre sur la première affiche (OK ouvre sa fiche)
- Accueil Streaming : la première affiche du Top 10 n’est plus coupée en haut quand elle est sélectionnée
- Fiche d’un film ou d’une série : en passant d’un bouton à l’autre, l’écran ne monte et ne redescend plus, et le titre n’est plus coupé en haut
- Recherche : le texte tapé cherche dans tous les films, toutes les séries ou toutes les chaînes, quelle que soit la catégorie ouverte ; choisir une catégorie efface la recherche
- Bande-annonce que YouTube refuse de lire dans l’appli : elle s’ouvre dans l’application YouTube (ou un message le dit), au lieu de se refermer aussitôt

## 0.2.96
- Chaîne lancée depuis les favoris (accueil, guide TV ou menu des chaînes) : « Retour » ouvre le menu sur les favoris, et haut/bas passe à la favorite suivante ou précédente, dans l’ordre choisi
- Versions de secours : « RMC SPORT 1 BKP » ou « BEIN SPORTS 2 FHD++ (Très haute résolution) » sont maintenant des versions de la même chaîne. Si la chaîne ne marche pas, l’appli essaie d’abord son secours de même qualité, avant de passer en HD
- FIFA+ : les versions FHD et HD, qui ne diffusent pas la même chose, restent deux chaînes séparées
- Options du lecteur : avec le moteur VLC, le bouton devient « Lire avec le lecteur de l’appli » pour revenir au lecteur de base
- La playlist est relue une fois au premier lancement après la mise à jour, pour regrouper ces versions

## 0.2.95
- Films et séries : la qualité annoncée par la playlist (4K, FHD, HD, SD) s’affiche sur la vignette, en haut à gauche, et sur la fiche à côté de l’année. Elle est lue dans le nom du film (« Avatar 4K »), sinon dans celui de sa catégorie (« FILMS 4K ») ; rien n’est affiché si la playlist ne l’indique pas
- La playlist est relue une fois au premier lancement après la mise à jour, pour y lire ces qualités

## 0.2.94
- Place libérée sur l’appareil : le fichier d’une mise à jour déjà installée est supprimé au lancement, et les fiches de films et séries qui ne sont plus consultées depuis trois mois sont retirées du cache
- Journaux : la clé football-data.org y est masquée comme les autres identifiants
- Publication des versions : les tests des playlists, du guide et de la sauvegarde sont lancés avant chaque version, et le numéro interne des versions ne dépend plus d’un compteur qui pouvait repartir de zéro

## 0.2.93
- Guide TV plus léger et plus fluide : seules les cases proches de l’heure affichée sont dessinées (les autres le sont en s’en approchant), et les résumés ne sont lus que pour le programme sélectionné. Même affichage, même navigation ; beaucoup moins de mémoire utilisée sur Fire TV
- Guide TV : la grille se met à jour dès qu’un nouveau guide est importé (elle pouvait garder l’ancien jusqu’à la demi-heure suivante)
- Playlist reçue incomplète (connexion coupée en route) : si elle perd d’un coup plus de la moitié de ses éléments, elle n’est pas enregistrée et la précédente est gardée ; un message le dit. Si la liste est vraiment devenue plus courte, elle est acceptée à l’actualisation suivante
- Listes de chaînes : elles ne sont plus relues toutes les trois heures quand le guide est déjà à jour
- Après une mise à jour de l’appli qui change le regroupement des chaînes ou l’import du guide : la relecture est retentée au lancement suivant si elle a échoué (hors ligne)

## 0.2.92
- Moteur VLC : l’appli ne se fige plus (« ne répond plus ») en quittant le lecteur ou en changeant de titre pendant une lecture par VLC
- Moteur VLC : un flux qu’il n’arrive pas à ouvrir affiche « Lecture impossible, même avec le moteur VLC » au lieu de fermer le lecteur comme à la fin d’un film

## 0.2.91
- « Reprendre » un film ou une série après un changement d’adresse des flux (autre serveur, autre mot de passe) : le film ou l’épisode est retrouvé par son titre, au lieu d’ouvrir « chaîne introuvable ». Les reprises sont rattachées au lancement et après chaque mise à jour de la playlist
- « Reprendre la lecture » : un titre retiré de la playlist par le fournisseur n’y apparaît plus (il revient si le titre revient)
- Sauvegarde : elle contient aussi les reprises de lecture et les « Déjà vu », retrouvés sur un autre appareil une fois la playlist chargée
- Restauration d’une sauvegarde : un fichier abîmé ou modifié ne peut plus bloquer le lancement de l’appli (les réglages d’un mauvais type sont ignorés), et les favoris d’une playlist sont restaurés d’un seul tenant

## 0.2.90
- Zapping : la mémoire du retour en arrière (←) est réutilisée d’une chaîne à l’autre au lieu d’être réservée de nouveau à chaque chaîne (32 Mo à chaque fois) ; moitié moins sur les petits appareils. Moins de risque de fermeture par manque de mémoire sur Fire TV
- Aperçu de l’accueil : l’image d’une chaîne survolée arrive plus vite (le même lecteur sert d’une chaîne à l’autre)
- Son : le lecteur tient compte des autres applis (il s’interrompt pendant une annonce vocale ou un appel, et se met en pause si le casque est débranché)
- Film ou replay en pause : l’économiseur d’écran peut se lancer (pause oubliée). L’écran reste allumé pendant la lecture et pendant la pause d’un direct
- Différé resté sur l’appareil après une fermeture de l’appli pendant une pause du direct : supprimé au lancement suivant
- Bandeau du lecteur : après un zapping rapide, le programme affiché est bien celui de la nouvelle chaîne

## 0.2.89
- Correction urgente : l’appli se fermait à l’ouverture d’un film ou d’une chaîne (erreur introduite dans la 0.2.87). Le lecteur s’ouvre de nouveau normalement

## 0.2.88
- « Dernier incident » (Réglages) : la vraie cause d’un plantage n’est plus coupée (elle se trouvait en bas de la trace, au-delà des 40 lignes gardées)
- « Dernier incident » : les fermetures par le système sont notées aussi, avec leur raison (mémoire insuffisante, appli qui ne répond plus, bibliothèque native), l’écran affiché à ce moment-là (guide, lecteur…) et la mémoire utilisée. Sur Android 11 et plus, la raison vient du système ; sur les appareils plus anciens, l’appli constate seulement qu’elle a été fermée pendant qu’on s’en servait (appareil éteint et mise à jour exclus)
- Bandeau Streaming : le titre et le résumé gardent leur texte pendant le fondu vers le titre suivant

## 0.2.87
- Stockage de l’appareil plein : l’appli ne se ferme plus pendant une actualisation de la playlist ou du guide (même automatique, pendant un film). Un message le dit, et les chaînes et le guide précédents sont gardés
- Pause et retour en arrière (←) du direct : plus de blocage de l’image au moment d’appuyer, et plus de fermeture de l’appli quand le stockage est plein (la pause reste alors une simple pause)
- Direct interrompu (coupure du réseau, flux fermé par le serveur) : la chaîne est relancée toute seule, trois fois au plus, au lieu de rester figée sans message ou d’afficher tout de suite une erreur
- Retour de veille, ou d’une autre appli, pendant un direct : la chaîne repart au direct (elle rejouait d’anciennes images puis tombait en erreur). La connexion au fournisseur est libérée pendant la veille ; un direct laissé en pause reprend au direct
- Mise à jour de l’appli : playlists, favoris et identifiants ne peuvent plus être effacés en silence lors d’un changement de la base de données
- Fichier de réglages abîmé (coupure de courant) : l’appli se lance quand même, avec les réglages par défaut

## 0.2.86
- Son (ou image) que le lecteur ne sait pas lire : le moteur de VLC prend le relais tout seul, au même endroit du film, dans le même écran et avec les mêmes commandes (pause, avance, reprise, épisode suivant). « Son et image lus par le moteur VLC » s’affiche quelques secondes
- Options du lecteur : « Lire avec le moteur VLC » pour le choisir soi-même
- L’appli est plus lourde (environ 50 Mo) : elle contient le moteur de VLC

## 0.2.85
- Films avec l’image mais sans le son : le son MP2 (celui des enregistrements de la TNT), que l’appareil et le décodeur intégré ne savaient pas lire, est maintenant décodé par l’appli. Après une erreur de son, le lecteur réessaie avec le décodage de l’appli avant de couper le son
- Son illisible : le message et le menu des pistes disent le format (par exemple « MP2 », « Dolby Digital (AC3) »)
- Rangées Streaming et Cinéma Premium : les affiches sont celles des fiches (TMDB) au lieu des images floues ou recadrées de la playlist
- Fiches des séries : « Lire S4 E1 » pour la saison choisie, et la bande-annonce est celle de cette saison quand TMDB en a une
- Fiches Streaming : boutons sur une seule ligne ; favoris en étoile (pleine et dorée si le titre est en favori), le texte apparaît quand elle est sélectionnée

## 0.2.84
- Streaming : la rangée choisie est de nouveau bien placée (le titre sous les affiches la rendait plus haute) : le nom de la catégorie du dessous se voit, et plus de reste de texte de la rangée du dessus. Titre des affiches sur une ligne ; « Reprendre la lecture » : l’épisode et le temps restant passent sur l’image
- Fiches Streaming : tout le haut (titre, note) est visible à l’ouverture et en remontant sur les boutons
- Bandeau Streaming : en remontant depuis une affiche (par exemple le n°4 du Top 10), le bandeau reste sur elle au lieu de revenir au n°1
- Bandeau Streaming : les petits points sous les boutons sont supprimés
- Bandes-annonces automatiques plus grandes : la vidéo remplit le cadre (bandes noires du format cinéma rognées)

## 0.2.83
- Bande-annonce automatique : elle démarre au tout début (0 s). Elle se prépare en pause sur sa première image pendant l’attente, puis repart de 0 en apparaissant (le titre YouTube peut se voir quelques secondes)

## 0.2.82
- Films qui ne se lançaient pas (« Codec non pris en charge ») : le lecteur réessaie tout seul (autre piste son, sans sous-titres, autre décodeur, autre version du même film dans la playlist) ; sinon le message dit exactement ce que l’appareil ne sait pas lire (par exemple « Vidéo HEVC 10 bits HDR »)
- Recherche et Recherche Globale sans accents : « a la derive » trouve « À la dérive »
- Streaming : le titre est écrit sous chaque affiche des rangées
- Streaming : « Top 10 de la semaine » tout en haut, puis « Reprendre la lecture » et les favoris
- Top 10 et titres similaires : vraies affiches (TMDB) au lieu des images floues ou recadrées de la playlist
- Bandeau Streaming : moins de flou autour de l’aperçu
- Bande-annonce automatique : elle apparaît à 1 s de son début au lieu de 3,5 s (le début n’est presque plus sauté)
- Fiches : on remonte jusqu’en haut après être descendu
- Fiches Cinéma Premium et Live Center : la distribution (photos, noms, rôles)
- « Titres similaires » : vraies recommandations TMDB trouvées dans la playlist (la rangée disparaît s’il n’y en a pas), au lieu des titres de la même catégorie
- Séries : le nombre de saisons est celui de la playlist (Lupin : 4 saisons, et non 3)
- « Depuis le début » (différé) : ← → reculent ou avancent de 10 s au lieu d’une minute (replay : 10 s au lieu de 30 s)

## 0.2.81
- Fiches films et séries : la distribution (TMDB). « Avec … » et les têtes d’affiche sous le résumé ; dans l’interface Streaming, une rangée « Distribution » avec photo, nom et rôle (rôle principal sur toutes les saisons pour une série)

## 0.2.80
- Plus réactif : passage d’un écran à l’autre en un quart de seconde (au lieu de 0,7 s), le lecteur s’ouvre et se ferme sans fondu
- Affiches et visuels apparaissent en fondu ; les affiches suivantes d’une rangée, et les premières des rangées du dessous, sont téléchargées d’avance (moins d’affiches vides en défilant vite)
- Images gardées en cache sur l’appareil (rechargées sans réseau) ; sur les box à petite mémoire, cache plus léger et bandes-annonces automatiques désactivées par défaut (activables dans les réglages)

## 0.2.79
- Streaming : nouvelle fiche des films et séries, plein écran : grand visuel avec sa bande-annonce (muette selon les réglages, bouton « Son »), affiche, titre, note, année, genres, durée, accroche et résumé, boutons « Reprendre », « Depuis le début », « Bande-annonce » (plein écran) et « Favoris », puis les titres similaires
- Séries (Streaming) : saisons en onglets (la saison change dès qu’on passe dessus), épisodes en vignettes avec l’épisode en cours et sa progression ; OK reprend l’épisode en cours ou lance celui choisi
- Badge « Déjà vu » sur les films et les épisodes regardés jusqu’au bout (affiches de l’accueil, fiches, épisodes)
- Épisodes : le suivant est proposé 40 s avant la fin, avec le temps restant ; il démarre à la fin (« Annuler » pour rester)
- Fin d’un film, ou du dernier épisode : le lecteur se ferme et revient à l’écran précédent

## 0.2.78
- Lecteur : la pause, le retour en arrière, le retour au direct et les sauts ne font plus baisser la qualité (ils étaient pris pour une connexion qui faiblit)
- Direct en différé : → ne ramène plus au direct par mégarde, seul OK maintenu le fait

## 0.2.77
- Streaming, films et séries : « Rechercher un film / une série » retiré du haut de l’écran (la « Recherche Globale » du menu suffit)
- Bandes-annonces bien plus rapides à démarrer : le lecteur se prépare caché et muet pendant le délai, le navigateur intégré est préparé à l’arrivée sur Films et Séries, et les fiches des contenus mis en avant sont lues d’avance

## 0.2.76
- Streaming, films et séries : nouveau grand bandeau à l’ouverture, avec plusieurs contenus mis en avant qui défilent d’eux-mêmes (points en bas), et les boutons « Regarder » ou « Reprendre », « Bande-annonce », « Plus d’infos ». La sélection s’ouvre sur « Regarder » ; ↓ passe aux rangées (le bandeau montre alors l’affiche choisie), ↑ depuis la première rangée revient aux boutons
- Bandes-annonces : muettes par défaut, bouton « Son » dans le bandeau, lues une seule fois puis retour à l’image ; si YouTube refuse la lecture, l’image reste. « Bande-annonce » la lit en plein écran avec le son (Retour pour fermer)
- Réglages › Affichage : son des bandes-annonces, délai avant leur lancement (2, 3 ou 5 s)
- Rangées Streaming : grandes affiches seules aux coins arrondis (titre et détails dans le bandeau), barre de progression pour les contenus commencés
- Menu de gauche : déploiement plus doux, sélection lumineuse aux couleurs de la palette, contenu assombri derrière le menu ouvert

## 0.2.75
- Streaming, films et séries : « Rechercher un film / une série » passe en haut de la page, sur la grande affiche (↑ depuis la première rangée)

## 0.2.74
- Lecteur, direct : ← recule de 10 s (plusieurs appuis s’additionnent, maintenu : en continu) ; → ou OK long revient au direct. Les dernières secondes du direct sont gardées en mémoire, sans couper ni recharger la chaîne
- Pause du direct : la reprise ne recharge plus la chaîne (la même connexion enregistre la suite)
- En pause ou en différé, « OK long pour revenir au direct » est affiché
- Streaming : en ouvrant le volet des catégories avec ←, le menu de gauche ne s’ouvre plus une fraction de seconde

## 0.2.73
- Nouveau : ajouter une playlist depuis le téléphone (bouton « Depuis le téléphone », à l’accueil sans playlist et dans la liste des playlists). La télé affiche un QR code ; sur le téléphone (même Wi-Fi), saisissez le compte Xtream ou le lien M3U, puis « Envoyer à la télé » : l’ajout s’ouvre prérempli, il ne reste qu’à confirmer. Rien ne passe par Internet, et la page ne fonctionne que tant que le QR code est affiché

## 0.2.72
- Rangées : plus de « Voir plus », la suite se charge d’elle-même en approchant du bout (seules les affiches à l’écran sont gardées en mémoire)
- Streaming : la rangée choisie est au milieu de l’écran ; en dessous, on voit juste le titre de la rangée suivante

## 0.2.71
- Streaming : la bande-annonce derrière la grande affiche est de retour (elle ne se lançait plus), toujours sans l’affichage YouTube du début
- Aperçu des chaînes : en revenant d’un autre menu, l’image arrive aussitôt avec le son (elle mettait parfois plusieurs secondes)
- Configuration rapide : les cartes choisies ne sont plus coupées aux bords ; après un choix, la sélection passe à « Suivant »
- Réglages, DNS : description retirée

## 0.2.70
- Streaming, chaînes : les catégories passent dans le volet, comme pour les films et séries (la liste et l’aperçu ont toute la place)
- Streaming : ← au bord des rangées ou de la liste ouvre le volet des catégories, un second ← ouvre le menu
- Volet des catégories : il s’ouvre sur la catégorie choisie ; après un choix, la sélection va sur la première chaîne de la nouvelle liste
- Films et séries : le saut à la rangée d’une catégorie attend qu’elle soit chargée (il revenait parfois sur l’ancienne rangée)
- Réglages, « Catégories affichées » : simplement Chaînes, Films, Séries

## 0.2.69
- Catégories des chaînes : en revenant sur « Toutes les chaînes », la liste repart du haut (elle restait défilée sur les chaînes de la catégorie précédente)
- Catégories : ← depuis la liste revient sur la catégorie choisie, et non sur la plus proche
- Streaming, menu de gauche : choisir une section le referme, la sélection passe au contenu
- Réglages, son de l’aperçu : « Moyen » devient « Normal »

## 0.2.68
- Cinéma Premium : moins d’espace sous la barre du haut, l’aperçu du direct et les catégories remontent

## 0.2.67
- Cinéma Premium : « Reprendre la lecture » du menu ouvre un écran dédié, avec les onglets Films et Séries (ouvert sur le dernier visionnage), de grandes affiches avec la progression et le temps restant ou l’épisode ; OK reprend, appui long retire de la liste, Retour revient au menu

## 0.2.66
- Catégories : un nom trop long défile quand la catégorie est sélectionnée

## 0.2.65
- Cinéma Premium : le Top 10 de la semaine change de forme (affiches ordinaires avec un petit rang doré « N°1 », « N°2 »… dans le coin, au lieu des grands chiffres de Streaming)
- Chaînes en Streaming et Cinéma Premium : le cadre de sélection du panneau de droite suit ses coins arrondis (ils étaient coupés)

## 0.2.64
- Bande-annonce derrière la grande affiche : l’affichage YouTube du début (titre, chaîne, boutons) n’apparaît plus ; la vidéo arrive en fondu une fois ces commandes parties, avec le son à ce moment-là

## 0.2.63
- Chaînes en mosaïque (Streaming et Cinéma Premium) : l’aperçu passe en bandeau en haut, avec le nom de la chaîne et le programme en grand ; la mosaïque prend toute la largeur, vignettes plus grandes

## 0.2.62
- Streaming et Cinéma Premium, films et séries : choisir une catégorie dans le volet saute à sa rangée, toutes les autres restent affichées
- Volet des catégories : ← le ferme et ouvre le menu de gauche (Streaming)
- Chaînes en Streaming et Cinéma Premium : espaces réduits entre les catégories, la liste et l’aperçu, plus de place pour les chaînes
- Chaînes en Streaming et Cinéma Premium : affichage en mosaïque possible (Réglages › Interface et couleurs)
- Réglages : la description de « Qualité automatique » indique qu’elle descend et remonte selon la connexion

## 0.2.61
- Streaming et Cinéma Premium, films et séries : une catégorie ouverte garde le même dessin que l’accueil (grande affiche en haut, une seule rangée qui défile de gauche à droite, « Voir plus » au bout) au lieu d’une grille
- Cinéma Premium : la rangée choisie est plus haute, la rangée du dessous se voit mieux (titre de la sélection sur une ligne)

## 0.2.60
- Streaming et Cinéma Premium, chaînes : nouvel écran avec les catégories à gauche (dont « Toutes les chaînes »), la liste des chaînes et leur programme au centre, l’aperçu et la suite des programmes à droite ; ↑ ↓ pour changer de chaîne, ← pour les catégories
- Films et séries : l’image de fond ne change plus deux fois (affiche puis belle image) ; elle attend la bonne image, et celles déjà vues s’affichent tout de suite
- Heure affichée dans la barre de navigation de toutes les interfaces, depuis n’importe quel menu
- Guide TV : le titre d’un programme commencé avant le bord de l’écran reste visible
- Guide TV : « L’essentiel » est retiré ; dans Favoris, choix entre « Guide TV » et « Ce soir »
- Guide TV, « Ce soir » : une fois la soirée finie (vers 23 h 30, et après minuit), c’est le lendemain soir qui s’affiche ; plus de programme de la veille
- Lecteur, menu des chaînes : la catégorie choisie est toujours calée à gauche, en allant à gauche comme à droite
- Réglages › Interface et couleurs : la sélection s’ouvre sur l’interface choisie (et non sur « Retour »)

## 0.2.59
- Streaming, films et séries : les boutons « Épisodes » / « Lecture » et « Plus d’infos » de la bannière sont retirés (OK sur une affiche suffit)
- Volet des catégories refait : fond translucide (on devine l’écran derrière), titre « Catégories », ouverture plus douce
- Volet des catégories : le focus ne peut plus en sortir vers les affiches derrière ; une catégorie choisie le referme, et il ne se rouvre plus tout seul au retour sur « Toutes les séries »
- Streaming et Cinéma Premium : une catégorie ouverte garde le même fonctionnement (volet par ← ou « Catégories » du menu) au lieu d’une colonne de catégories fixe
- « Rechercher partout » devient « Recherche Globale », sans le texte d’aide sous le champ

## 0.2.58
- Streaming, menu de gauche : « Réglages » tout en bas s'affiche en entier et lisible (il était écrasé)

## 0.2.57
- Streaming : la bande-annonce remplit tout son cadre sur la Fire TV (elle ne tenait qu'une bande en haut, le reste en noir)

## 0.2.56
- Streaming : l'image de la bande-annonce s'affiche de nouveau (carré noir avec seulement le son en 0.2.55)

## 0.2.55
- Réglages refaits : la liste des pages à gauche (Playlist, Lecture, Affichage, Guide TV, Films, séries et foot, Réseau, Sauvegarde, Mise à jour), avec un résumé sous chacune ; la page choisie s'affiche à droite, rangée en petites cartes. → ou OK entre dans la page, ← ou Retour revient à la liste
- Configuration rapide en 5 étapes (interface, couleurs, qualité et lecture) : proposée une seule fois, à l'ouverture qui suit cette mise à jour ou après l'installation, puis toujours disponible en haut des réglages
- Lecteur, infos de lecture : « Débit reçu » s'affiche aussi pour les chaînes en flux continu (il restait sur « — ») ; « Vitesse réseau » en plus pour les chaînes en HLS
- Foot : « chaîne probable » n'apparaît plus sur les cartes de la liste, seulement dans la fiche du match
- Lecteur, options (touche Menu) : la qualité visée (Meilleure qualité, HD maximum, Économie) se change pendant la lecture et s'applique tout de suite à la chaîne quand elle existe en plusieurs versions
- Streaming : la bande-annonce derrière la grande affiche s'affiche en entier (plus coupée en haut et en bas), avec le son ; la version française doublée (VF) est préférée, puis la VOSTFR ; sous-titres seulement si elle n'est pas en français ; elle se met en pause quand on quitte l'appli

## 0.2.54
- Interface Streaming façon Netflix : menu à gauche en icônes (Rechercher, sections, Catégories, Réglages) qui s'ouvre avec ←, à la place des onglets du haut
- Streaming, Films et Séries : boutons « Lecture » (ou « Épisodes ») et « Plus d'infos » sur la grande affiche
- Films et Séries : rangée « Top 10 de la semaine » avec les rangs en grand
- Streaming : la bande-annonce du film choisi démarre sans le son derrière la grande affiche après quelques secondes ; désactivable dans les réglages (« Bande-annonce en fond »)

## 0.2.53
- Streaming et Cinéma Premium : ← depuis le bord gauche des rangées ouvre un volet avec toutes les catégories (TV, Films, Séries) et leur nombre ; OK ouvre la catégorie, → ou Retour referme le volet

## 0.2.52
- Menu de Cinéma Premium : le nombre de chaînes, de films et de séries sous leur tuile, à la place des descriptions ; la fin de l'abonnement passe en haut, à côté de l'heure

## 0.2.51
- Live Center : plus de titre (« Toutes les chaînes », nombre de chaînes) au-dessus de la liste, déjà indiqué dans la colonne de gauche

## 0.2.50
- Recherche de partout (chaînes, films et séries d'un coup) : bouton dans le menu de Cinéma Premium et loupe en haut des interfaces Live Center et Streaming
- Cinéma Premium : l'aperçu en direct s'arrête au retour sur le menu d'accueil

## 0.2.49
- Scores en direct mis à jour plus vite : toutes les 15 à 20 s dans le bandeau du lecteur et dans Foot (au lieu d'une minute)

## 0.2.48
- Cinéma Premium : menu d'accueil à grandes tuiles (TV, Guide TV, Films, Séries, Foot), avec Favoris, Reprendre la lecture, Réglages et la fin de l'abonnement ; « Retour » ou « Menu » y ramène depuis une section

## 0.2.47
- Lecteur : le score des matchs des chaînes « LIVE MATCH » s'affiche bien dans le bandeau (il manquait faute de programme dans le guide)

## 0.2.46
- Lecteur : score et minute de jeu dans le bandeau aussi sur les chaînes « LIVE MATCH » (DAZN LALIGA, DAZN SERIE A), qui n'ont pas de programme dans le guide

## 0.2.45
- Réglages, mise à jour : les nouveautés se lisent version par version, chacune entière à l'écran (plus de texte coupé)

## 0.2.44
- Ajout d'une playlist : textes d'aide raccourcis sous l'adresse

## 0.2.43
- Adresse du serveur Xtream et lien M3U : le début se choisit sous le champ (http://www., https://www., http://, https:// ou aucun)
- Mots de passe (playlist, compte Xtream, proxy) toujours affichés en clair, sans bouton « Afficher / Masquer »

## 0.2.42
- Foot : le tour des chaînes « LIVE MATCH » continue d'un jour à l'autre (Elche – Betis reste sur LALIGA 5 dimanche)
- Foot : deux matchs à la même heure sont proposés dans l'ordre vu chez le fournisseur (Torino – Lecce sur DAZN 1 SERIE A, Cagliari – Frosinone sur la 2)

## 0.2.41
- Foot : les chaînes « LIVE MATCH » sont prises à tour de rôle ; un match annoncé par le guide du fournisseur donne la chaîne de tous les autres (Elche – Betis reste sur LALIGA 5, le match suivant revient sur LALIGA 1)

## 0.2.40
- Lecteur, liste des chaînes : le titre du programme en cours s'affiche en entier (plus petit quand il est long)

## 0.2.39
- Foot : les chaînes « LIVE MATCH » sont d'abord lues dans le guide de votre fournisseur (compte Xtream) ; quand il annonce le match, la chaîne n'est plus marquée « chaîne probable »
- Foot : sinon, les matchs sont numérotés depuis le début de la journée : un match garde sa chaîne quand le précédent est terminé (Espanyol – Deportivo sur LALIGA 2)
- Foot : Deportivo La Coruña est reconnu dans le guide

## 0.2.38
- Compte Xtream et lien M3U : « http://www. » reste affiché devant ce que vous tapez, même quand le clavier de la Fire TV remplace le texte du champ ; une adresse tapée en entier (http://…, https://…) le remplace

## 0.2.37
- Listes : fondu en haut quand on peut remonter, comme en bas (Guide TV, « Ce soir », accueil, Foot)
- Réglages : la liste défile jusqu'en haut (titre de la première carte) et jusqu'en bas (mentions)
- Fiches des matchs et des programmes : les descriptions en langue étrangère (néerlandais, anglais…) sont traduites en français
- Catégories (TV, Films, Séries, Foot) : la catégorie choisie n'est plus agrandie, son texte reste net, et son ombre est centrée autour d'elle

## 0.2.36
- Foot : les matchs absents du guide TV sont proposés sur les chaînes « LIVE MATCH » de la playlist (DAZN LALIGA, DAZN SERIE A), avec la mention « chaîne probable »
- Foot : tous les matchs sont affichés, même ceux dont la chaîne n'a pas été trouvée
- Mise à jour : seules les nouveautés de la nouvelle version sont affichées
- Compte Xtream : l'adresse du serveur commence déjà par « http://www. », il ne reste qu'à écrire la suite (effaçable)

## 0.2.35
- Accueil : nom de la playlist retiré de la barre du haut, cadres de sélection plus coupés
- Cinéma Premium et Streaming s'ouvrent toujours sur leur propre affichage

## 0.2.34
- Live Center : résumé complet du film et description complète du programme dans le volet

## 0.2.33
- Guide TV : plus de balises HTML dans les textes des programmes
