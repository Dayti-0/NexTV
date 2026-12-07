# Passer à TestFlight (le jour où le compte développeur Apple est pris)

Aujourd'hui l'appli s'installe avec Sideloadly (identifiant Apple gratuit, à refaire tous les 7 jours : `INSTALLER.md`).
Avec le **compte développeur Apple** (99 € par an), les amis reçoivent un simple lien TestFlight : plus de PC, plus de
réinstallation chaque semaine (une version TestFlight dure 90 jours, et chaque nouvelle version arrive toute seule).

Tout est prêt dans le dépôt : le workflow **« iOS TestFlight »** (`.github/workflows/ios-testflight.yml`) fabrique l'appli,
la fait signer par Xcode avec une clé de l'API App Store Connect et l'envoie sur App Store Connect. Il ne fait rien tant
que les secrets ci-dessous manquent.

## Une seule fois

1. **Prendre le compte** : https://developer.apple.com/programs/ (avec l'identifiant Apple habituel). Compter 1 à 2 jours
   de validation.
2. **Numéro d'équipe** : https://developer.apple.com/account › « Membership details » › *Team ID* (10 caractères).
3. **Créer l'appli dans App Store Connect** : https://appstoreconnect.apple.com › Apps › « + » › Nouvelle app :
   plateforme iOS, nom « NixTV » (ou un autre nom libre), langue Français, identifiant de paquet **tv.nextv.ios**
   (à créer d'abord dans developer.apple.com › Identifiers si la liste ne le propose pas), SKU au choix (« nixtv »).
   Si `tv.nextv.ios` est refusé, en prendre un autre et le mettre dans la variable du dépôt `NIXTV_IOS_BUNDLE_ID`
   (Settings › Secrets and variables › Actions › Variables).
4. **Clé de l'API** : App Store Connect › Utilisateurs et accès › Intégrations › « App Store Connect API » ›
   Générer une clé, rôle **Admin** (nécessaire pour que Xcode crée le certificat et le profil). Noter le *Key ID* et
   l'*Issuer ID*, télécharger le fichier `AuthKey_XXXX.p8` (téléchargeable une seule fois).
5. **Secrets du dépôt GitHub** (Settings › Secrets and variables › Actions › New repository secret) :
   - `APP_STORE_CONNECT_KEY_ID` : le *Key ID* ;
   - `APP_STORE_CONNECT_ISSUER_ID` : l'*Issuer ID* ;
   - `APP_STORE_CONNECT_KEY_BASE64` : le contenu du fichier `.p8` en base64. Sous Windows (PowerShell) :
     `[Convert]::ToBase64String([IO.File]::ReadAllBytes("AuthKey_XXXX.p8"))`, copier le résultat ;
   - `APPLE_TEAM_ID` : le numéro d'équipe.

## À chaque version

GitHub › Actions › **iOS TestFlight** › *Run workflow*. Après 10 à 30 minutes de traitement chez Apple, la version
apparaît dans App Store Connect › TestFlight.

La première fois seulement : dans TestFlight, remplir « Informations de test » et répondre à la question sur le
chiffrement (déjà dans l'appli : `ITSAppUsesNonExemptEncryption = NO`), puis :
- **Testeurs internes** (jusqu'à 100 personnes ajoutées au compte) : immédiat ;
- **Testeurs externes / lien public** (jusqu'à 10 000) : une courte relecture d'Apple (souvent moins d'un jour) pour
  la première version, puis un lien « Rejoindre la bêta » à envoyer aux amis. Ils installent l'appli **TestFlight**
  depuis l'App Store, puis ouvrent le lien.

## Remarques

- Une appli IPTV qui lit l'abonnement de l'utilisateur est acceptée en TestFlight tant qu'elle ne fournit pas elle-même
  de chaînes : NixTV ne contient aucune playlist (l'utilisateur ajoute la sienne).
- Le numéro de version affiché (0.1.0) est `MARKETING_VERSION` dans `ios/NixTV/project.yml` ; le numéro de build est
  celui de l'exécution du workflow (il augmente tout seul).
- Le workflow « iOS » habituel (captures, `.ipa` non signé pour Sideloadly) continue de tourner à chaque changement.
