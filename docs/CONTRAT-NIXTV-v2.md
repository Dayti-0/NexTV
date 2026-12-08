# Contrat NixTV ↔ NixTV Home — version 2 : aperçu vidéo

Ajout au contrat version 1 (`docs/CONTRAT-NIXTV.md` du dépôt du lanceur), fourni par NixTV 3.0.16 et suivantes.
Tout le reste est inchangé : un lanceur qui ne connaît que la version 1 ignore la nouvelle colonne.

## Ce qui change

- `content://tv.nextv.app.launcher/info` : `version` = **2**.
- `content://tv.nextv.app.launcher/channels` : nouvelle colonne **`preview`** (texte, facultative), sur chaque chaîne
  favorite dont le flux peut être relayé :

  ```
  http://127.0.0.1:<port>/apercu/<jeton>/<chaîne>
  ```

  Ce n'est **jamais** l'adresse du flux : NixTV relaie lui-même le flux de la chaîne (sa moins bonne version, c'est un
  aperçu) sur la machine elle-même. Une liste HLS est réécrite : chaque adresse (segments, sous-listes, clés) devient
  `/apercu/<jeton>/s/<numéro>`, retrouvée par NixTV en mémoire. Le lanceur la lit comme n'importe quel flux (ExoPlayer :
  HLS ou MPEG-TS continu selon la chaîne, d'après le `Content-Type` de la réponse).

## Version 2.1 : lier le service d'aperçu (NixTV 3.0.17)

Android 12 et plus gèle les applis en arrière-plan (« cached app freezer ») : vu sur la box Pi 5 (Android 15), NixTV
était gelé 0,7 s après le début de l'aperçu et le relais ne répondait plus. Le lanceur **lie** donc un service de NixTV
pendant tout l'aperçu ; une appli liée par celle qui est affichée n'est pas gelée.

```kotlin
val intent = Intent("tv.nextv.app.PREVIEW").setPackage("tv.nextv.app")
context.bindService(intent, connexion, Context.BIND_AUTO_CREATE)   // avant de lire l'adresse `preview`
// … aperçu …
context.unbindService(connexion)                                    // dès que l'aperçu s'arrête
```

- Lier **avant** d'ouvrir l'adresse `preview`, délier dès que l'aperçu s'arrête (sélection changée, accueil caché, carte
  ouverte). À la fin de la liaison, NixTV coupe tout aperçu en cours.
- Rien ne passe par la liaison (`IBinder` vide) : elle sert seulement à garder NixTV éveillé.
- Android 11 et plus : le lanceur déclare `<queries><package android:name="tv.nextv.app" /></queries>` (déjà nécessaire
  pour le fournisseur).
- Service : `tv.nextv.app.launcher.LauncherPreviewService`, exporté, action `tv.nextv.app.PREVIEW`.

## Règles pour le lanceur

1. Aperçu seulement quand la carte reste sélectionnée environ **1,5 s**, dans la grande zone du haut. Son (demande
   de l'utilisateur du 8/12/2026, NixTV Home 1.0.20) : muet jusqu'à la première image puis montée en douceur, focus
   audio passager (rendu à l'arrêt ; une autre appli qui prend le son le coupe), réglage « Son de l'aperçu ». Jamais sur un appareil à faible mémoire (`ActivityManager.isLowRamDevice`).
2. **Une seule connexion par abonnement** : arrêter l'aperçu (fermer la lecture, donc la connexion locale) dès que la
   sélection change, que l'accueil est caché, ou avant d'ouvrir une carte dans NixTV. NixTV coupe de son côté tout
   aperçu dès qu'un de ses lecteurs s'ouvre ou qu'une carte du lanceur arrive (`nixtv_ouvrir_id`), et un nouvel aperçu
   d'une autre chaîne coupe le précédent.
3. Réponses du serveur local :
   - `200` : le flux (liste HLS `application/vnd.apple.mpegurl`, ou flux continu, `video/mp2t` le plus souvent) ;
   - `409` : NixTV lit déjà quelque chose (aucun aperçu, ne pas réessayer avant le prochain changement de sélection) ;
   - `403` : jeton périmé (renouvelé toutes les 10 min ; relire `channels` pour avoir la nouvelle adresse) ;
   - `404` : chaîne inconnue (playlist actualisée) ; `502` : fournisseur injoignable. Ne rien afficher de plus que le
     visuel habituel dans ces cas.
4. Ne jamais enregistrer, journaliser ou transmettre l'adresse `preview` hors de l'appareil : elle ne vaut que sur
   lui (serveur limité à `127.0.0.1`), le jeton suffit à lire la chaîne pendant 10 à 20 min.
5. Option « Aperçu vidéo des chaînes » du lanceur : activée d'office (chaque télé a son propre abonnement).

## Côté NixTV

- `app/src/main/kotlin/tv/nextv/app/launcher/LauncherPreview.kt` : serveur local, jeton, réécriture HLS, une seule
  connexion ; `LauncherRows.previewOf` remplit la colonne.
- Tests : `LauncherPreviewTest` (liste HLS sans aucune adresse du fournisseur, segments relayés, flux continu, jeton
  refusé, `409` pendant une lecture), `LauncherRowsProviderTest`.

## Version 3 : dernières chaînes (NixTV 3.0.56)

- `content://tv.nextv.app.launcher/recent` : chaînes regardées dernièrement (`settings.recentChannels`), la plus récente
  d'abord, sans les favorites, 10 au plus ; mêmes colonnes que `channels` (aperçu compris). `info` donne 3.
- Lecteur ouvert par le lanceur : Retour reste dans NixTV (menu des chaînes sur un direct, accueil de NixTV pour un
  film). `409` seulement pendant une lecture active (`AppContainer.playbackActive`) : un direct laissé derrière par la
  touche Accueil a déjà rendu sa connexion.
