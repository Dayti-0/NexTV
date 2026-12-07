# Installer NixTV sur l'iPhone (depuis un PC Windows)

Sans compte développeur payant, l'iPhone accepte une appli installée depuis un PC avec votre identifiant Apple
gratuit. Le prix à payer : **il faut la réinstaller tous les 7 jours** (2 minutes, voir la fin du guide).

Ce qu'il faut : le PC Windows, l'iPhone, son câble USB, et votre identifiant Apple (celui de l'App Store).

---

## 1. Télécharger l'appli

Sur le PC, ouvrez cette page :
**https://github.com/Dayti-0/NexTV/releases/tag/ios-essai**

Téléchargez le fichier **NixTV-iPhone.ipa** (dans « Assets », en bas de la page). Gardez-le dans « Téléchargements ».

> C'est toujours la dernière version : la page est mise à jour à chaque nouvelle version de l'appli iPhone.

## 2. Installer iTunes et iCloud (versions du site d'Apple)

Sideloadly a besoin d'iTunes et d'iCloud pour parler à l'iPhone. **Attention : pas les versions du Microsoft Store**,
elles ne marchent pas avec Sideloadly.

1. Si iTunes ou iCloud sont déjà installés depuis le Microsoft Store, désinstallez-les d'abord
   (Paramètres de Windows › Applications).
2. Ouvrez **https://sideloadly.io** : la page de téléchargement donne les liens d'iTunes et d'iCloud
   « hors Microsoft Store » (versions « Win64 » pour un PC récent). Installez les deux.
3. Redémarrez le PC.

## 3. Installer Sideloadly

Sur **https://sideloadly.io**, téléchargez Sideloadly pour Windows et installez-le.

## 4. Brancher l'iPhone

1. Branchez l'iPhone au PC avec le câble.
2. Déverrouillez l'iPhone. S'il demande « Faire confiance à cet ordinateur ? », touchez **Se fier** et tapez votre
   code.

## 5. Installer NixTV avec Sideloadly

1. Ouvrez Sideloadly. Votre iPhone doit apparaître dans la case « iDevice ».
2. Glissez le fichier **NixTV-iPhone.ipa** sur le gros logo « IPA » de Sideloadly.
3. Dans « Apple account », tapez votre identifiant Apple (l'adresse e-mail).
4. Cliquez sur **Start**. Tapez le mot de passe de l'identifiant Apple quand il est demandé, puis le code à 6 chiffres
   qui s'affiche sur l'iPhone (validation en deux étapes).
5. Attendez « Done » en bas de la fenêtre (une à deux minutes).

> Le mot de passe sert seulement à demander à Apple le droit d'installer l'appli sur **votre** iPhone. Si vous préférez,
> créez un identifiant Apple à part, rien que pour ça : ça marche aussi.

## 6. Activer le « mode développeur » de l'iPhone (une seule fois)

L'icône NixTV est sur l'écran d'accueil, mais l'iPhone refuse de l'ouvrir tant que ce mode n'est pas activé.

1. Sur l'iPhone : **Réglages › Confidentialité et sécurité**, tout en bas : **Mode développeur**.
2. Activez-le. L'iPhone demande à redémarrer : acceptez.
3. Après le redémarrage, une fenêtre demande de confirmer : touchez **Activer**, puis tapez votre code.

> « Mode développeur » n'apparaît qu'après la première installation par Sideloadly (étape 5).

## 7. Faire confiance à votre identifiant (une seule fois)

1. **Réglages › Général › VPN et gestion de l'appareil**.
2. Touchez la ligne avec votre adresse e-mail (sous « App de développeur »).
3. Touchez **Faire confiance à « … »**, puis **Se fier**.

C'est prêt : ouvrez **NixTV**, touchez « Ajouter mon abonnement », et tapez le serveur, l'identifiant et le mot de passe
(ou collez le lien M3U), comme sur la télé.

---

## Tous les 7 jours : réinstaller

Avec un identifiant Apple gratuit, l'appli ne s'ouvre plus au bout de 7 jours (elle reste sur l'iPhone, avec votre
abonnement et vos favoris). Pour la relancer pour 7 jours de plus :

1. Branchez l'iPhone au PC, ouvrez Sideloadly.
2. Glissez le même fichier **NixTV-iPhone.ipa** (ou le plus récent) et cliquez sur **Start**.

Ne supprimez pas l'appli avant : réinstallée par-dessus, elle garde l'abonnement, les favoris et les reprises.

> Sideloadly sait aussi la renouveler tout seul (option de renouvellement automatique, « auto-refresh ») quand l'iPhone
> et le PC sont allumés sur le même Wi-Fi : pratique, mais pas indispensable.

## Mettre à jour NixTV

Téléchargez à nouveau **NixTV-iPhone.ipa** depuis la page de l'étape 1, et refaites l'étape 5. Rien d'autre à refaire.

## Si ça ne marche pas

- **L'iPhone n'apparaît pas dans Sideloadly** : vérifiez qu'iTunes (version du site d'Apple) voit l'iPhone ; changez de
  câble ou de prise USB ; déverrouillez l'iPhone.
- **« Maximum number of apps »** : un identifiant gratuit n'installe que 3 applis de ce genre à la fois. Supprimez-en une
  autre installée de la même façon.
- **« Impossible de vérifier l'app »** : refaites l'étape 7 (faire confiance), avec Internet sur l'iPhone.
- **L'appli s'ouvre puis se ferme aussitôt** : les 7 jours sont passés, réinstallez (voir plus haut).

## Et pour des amis ?

Chacun peut faire la même chose avec **son** PC et **son** identifiant Apple, en suivant ce guide. Si beaucoup d'amis la
veulent, le compte développeur Apple (99 € par an) permet de passer par **TestFlight** : un simple lien d'invitation,
plus de PC, et 90 jours au lieu de 7. Tout est déjà prêt pour ce jour-là (voir `ios/TESTFLIGHT.md`).
