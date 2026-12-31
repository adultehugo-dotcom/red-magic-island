# Red Magic Island

Dynamic Island façon Apple, en **verre liquide**, pour le **Nubia RedMagic 11 Pro** de Hugo (RedMagic OS, Android 16).
Application Android native en Kotlin (overlay système + Compose pour les réglages), minSdk 31, targetSdk 36.

[![Release](https://img.shields.io/github/v/release/adultehugo-dotcom/red-magic-island)](https://github.com/adultehugo-dotcom/red-magic-island/releases/latest)

## Ce que fait l'application

| État | Ce qui s'affiche |
|---|---|
| **Repliée** | Une petite capsule de verre liquide centrée en haut (110 × 34 dp). **Aucun texte, aucune icône.** Au plus une mini pochette si une musique joue. |
| **Tap : barre d'état** | L'île s'étire **sur place** (animation ressort ≈ 0,5 s) en barre pleine largeur : à gauche l'heure, le taux de rafraîchissement (« 144Hz ») et jusqu'à 3 icônes de notifications (+N si plus) ; à droite Bluetooth, alarme, mode son/vibreur, vitesse réseau (« 83.4 KB/s »), Wi-Fi, barres de signal, batterie avec pourcentage. |
| **Tap : carte musique** | Si un lecteur joue (Spotify, YouTube…) : pochette, titre, artiste, précédent / lecture-pause / suivant (vrais contrôles `MediaController`), barre de progression (appui ou glissement pour avancer). La cloche en haut à droite bascule vers la barre d'état. |
| **Replier** | Re-tap sur l'île, glissement vers le haut, ou tap n'importe où ailleurs sur l'écran (fenêtre transparente active seulement quand l'île est étirée). Les détails disparaissent en fondu + morphing. |

- L'île disparaît quand l'écran est éteint ou verrouillé, et se replace en rotation / changement de résolution.
- La fenêtre de l'île a **exactement la taille de la forme** (+ 8 dp pour l'ombre) : elle ne bloque jamais les touches ailleurs.
- Notification persistante discrète et silencieuse : **Masquer / Afficher** et **Arrêter**.
- Écran de réglages Compose : état réel de chaque autorisation, boutons vers les bons écrans, mode démo, **aperçu des 3 états**, onglet **Diagnostic**, onglet **Aide**.
- **Auto-diagnostic** au démarrage, à chaque allumage d'écran et une fois par heure. Si un module critique qui marchait échoue : bandeau rouge dans l'appli + notification avec le texte exact demandé et la liste des modules cassés. Jamais de crash.

## Captures d'écran

Les images sont attachées à la release [`v1.0.0`](https://github.com/adultehugo-dotcom/red-magic-island/releases/tag/v1.0.0) (dossier `docs/captures/` du dépôt, voir [`docs/captures/LISEZMOI.md`](docs/captures/LISEZMOI.md)).

| Repliée (sans média) | Étirée : barre d'état | Carte musique | Repliée avec mini pochette |
|---|---|---|---|
| ![Repliée](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/01-replie.jpg) | ![Barre d'état](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/02-etire-barre-etat.jpg) | ![Carte musique](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/03-carte-musique.jpg) | ![Retour replié](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/05-retour-replie.jpg) |

| Mi-animation (50 %) | Détails en fondu (78 %) | Carte musique à mi-course (55 %) |
|---|---|---|
| ![Mi-animation](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/04-mi-animation.jpg) | ![Fondu](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/04b-details-en-fondu.jpg) | ![Carte mi-course](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.0/05b-carte-musique-mi-animation.jpg) |

**Comment ces images ont été faites (à lire) :** ce sont des rendus JVM du vrai code de `IslandView` (test Robolectric, graphismes natifs Skia, voir `app/src/test/.../IslandScreenshotTest.kt`), posés sur un fond simulé (noir + lumières colorées). Ce ne sont **pas** des captures d'un téléphone ni d'un émulateur : aucun émulateur n'a pu démarrer dans l'environnement de build (espace disque insuffisant). Dans ces rendus, `shaderEnabled = false` et `blurEnabled = false` : le **flou d'arrière-plan système** et le **shader AGSL** (réfraction, dispersion, Fresnel, grain) ne sont donc pas visibles. Ce qui est montré : géométrie, textes, icônes vectorielles, dégradés du verre, liserés, reflet, ombre, boutons, barre de progression. Le rendu AGSL + flou réel reste à vérifier sur le RedMagic 11 Pro.

## Installation (RedMagic 11 Pro de Hugo)

1. Sur le téléphone, ouvrir la release : <https://github.com/adultehugo-dotcom/red-magic-island/releases/latest> et télécharger `red-magic-island-1.0.0.apk`.
2. L'installer (autoriser « Installer des applis inconnues » pour le navigateur ou le gestionnaire de fichiers si demandé).
3. Ouvrir **Red Magic Island**, puis suivre les étapes ci-dessous.

### Réglages à faire sur le téléphone

1. **Affichage par-dessus les autres applis** : Accueil → « Ouvrir les réglages guidés » → *Affichage par-dessus les autres applis* → activer **Red Magic Island**.
2. **Accès aux notifications** : *Accès aux notifications* (ou Paramètres → Notifications → Accès aux notifications) → activer **Red Magic Island (notifications et médias)**. Sans lui : pas d'icônes de notifications ni de carte musique.
3. **Batterie sans restriction** : *Batterie sans restriction* → **Autoriser**. Puis dans Réglages RedMagic : Batterie → optimisation → **Aucune restriction** pour Red Magic Island.
4. **Démarrage auto / gel RedMagic** : onglet *Réglages* → « Démarrage auto » (écran RedMagic si présent, sinon Paramètres → Applications → Démarrage auto) → autoriser Red Magic Island. Puis dans les **applis récentes**, verrouiller Red Magic Island (cadenas / glisser vers le bas).
5. **Notifications Android** (facultatif mais conseillé) : autoriser les notifications pour voir la notification persistante et l'alerte de compatibilité.
6. **Barres de signal** : autoriser « État du téléphone » (READ_PHONE_STATE). Sans cela, seul ce bloc disparaît.
7. **Activer l'île** : Accueil → interrupteur « Afficher l'île ».

### Masquer la vraie barre d'état (mode immersif, recommandé)

Android interdit à une appli de retirer la barre d'état des autres applis. Deux modes dans l'appli (onglet *Réglages*, section 3) :

- **Couverture** : l'île étirée couvre toute la largeur et cache les icônes système en dessous. Repliée, les icônes système restent visibles aux coins.
- **Immersif (recommandé)** : la vraie barre d'état est masquée avec `Settings.Global` / `policy_control = immersive.status=*`. Il faut accorder **une seule fois** la permission `WRITE_SECURE_SETTINGS` depuis un PC (sans root, débogage USB activé) :

```bash
adb shell pm grant com.hugo.redmagicisland android.permission.WRITE_SECURE_SETTINGS
```

L'appli affiche cette commande (bouton *Copier*), un bouton **Appliquer l'immersif** et un bouton **Restaurer la barre d'état**.

Si l'autorisation d'affichage par-dessus les autres applis est révoquée, on peut aussi l'accorder par adb :

```bash
adb shell appops set com.hugo.redmagicisland SYSTEM_ALERT_WINDOW allow
```

## Dépannage

| Problème | À faire |
|---|---|
| L'île ne s'affiche pas | Vérifier « Affichage par-dessus les autres applis » et l'interrupteur « Afficher l'île ». Onglet Diagnostic : la ligne « Fenêtre de l'île attachée » doit être OK. |
| L'île disparaît après quelques minutes | RedMagic OS a tué le service : batterie sans restriction + démarrage auto + verrouillage dans les applis récentes. |
| Pas d'icônes de notifications | Accès aux notifications manquant. Après l'avoir accordé, replier/ré-ouvrir l'appli ou éteindre/rallumer l'écran. |
| Pas de carte musique | L'accès aux notifications est aussi nécessaire pour les médias. Lancer la lecture dans Spotify, puis replier et ré-étirer l'île. |
| Pas de barres de signal | Autoriser READ_PHONE_STATE dans l'onglet Réglages (section 4). |
| Le verre paraît moins transparent | Le flou système est coupé (économie de batterie, mode jeu) : l'île utilise son repli verre dessiné. Diagnostic → « Flou d'arrière-plan système ». |
| « Red Magic Island n'est plus compatible… » | Une mise à jour a cassé un module : la notification et l'onglet Diagnostic donnent la liste. Envoyer ce texte à Freebuff. |
| L'île est masquée | Notification « Red Magic Island » → **Afficher**. |

## Technique

- **Langage** : Kotlin 2.2.20, AGP 8.13.2, Gradle 8.14.3, Compose BOM 2025.12.01 (activité de réglages + aperçu), `minSdk 31`, `compileSdk = targetSdk = 36`, package `com.hugo.redmagicisland`, versionCode 1 / versionName 1.0.0.
- **Overlay** : `IslandService` (foreground service `specialUse`) + `WindowManager` `TYPE_APPLICATION_OVERLAY`, flags `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED` (+ `FLAG_BLUR_BEHIND` si le flou système est actif), gravité `TOP | CENTER_HORIZONTAL`, position verticale calculée depuis `WindowInsets` (barre d'état + découpe d'écran). La fenêtre est redimensionnée à chaque image de l'animation ressort ; `blurBehindRadius` est limité à ce rectangle.
- **Rendu** : vue custom `IslandView` (Canvas accéléré matériel) + **shader AGSL `RuntimeShader`** (`overlay/GlassShader.kt`, API 33+) appliqué avec `RenderEffect.createRuntimeShaderEffect` : réfraction/lentille sur les bords, dispersion chromatique, Fresnel + liseré spéculaire, reflet directionnel qui suit l'extension, grain fin, ombre douce. API 31-32 ou shader refusé : même dessin sans shader (dégradés, liserés, reflet, ombre en Canvas).
- **Flou réel** : `WindowManager.LayoutParams.blurBehindRadius` + `FLAG_BLUR_BEHIND`, vérifié à l'exécution avec `WindowManager.isCrossWindowBlurEnabled` et suivi via `addCrossWindowBlurEnabledListener`. Si le système le coupe : le corps de verre devient plus opaque (repli verre dessiné), sans flou derrière. Pas de MediaProjection en 1.0.0 (consentement et batterie).
- **Animations** : `SpringAnimation` / `SpringForce` (stiffness 520, damping 0.78 → ~0,5 s) pour largeur, hauteur, rayon, flou et alpha ; ressort séparé pour le reflet directionnel. Aucun rendu au repos.
- **Données** : modules isolés dans `data/Modules.kt` (interface `IslandModule<T>`, `ModuleState.Ok/Ko`, `runModule` avec `try/catch(Throwable)`). Voir [`COMPATIBILITE.md`](COMPATIBILITE.md).
- **Ticker** : 1 Hz **seulement** quand l'île est étirée ou qu'un média joue ; sinon un réveil par minute (changement d'heure).
- **Mode démo** : données injectées (22:48, 144Hz, 3 notifications, Bluetooth, alarme, vibreur, 83.4 KB/s, Wi-Fi, signal, batterie 23 %, « Rebel Yell – Billy Idol » avec pochette générée). La pochette de démo est une image originale générée, pas la vraie jaquette.

### Construire soi-même

```bash
# Android Studio régénère le wrapper (gradle/wrapper/gradle-wrapper.jar n'est pas versionné).
# En ligne de commande, avec Gradle 8.14.3 installé : `gradle wrapper --gradle-version 8.14.3`
./gradlew assembleRelease        # APK release signé -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest      # tests unitaires + rendu des captures docs/captures/*.jpg
./gradlew lintDebug              # lint Android
# ou, sans wrapper : gradle assembleRelease testDebugUnitTest lintDebug
```

Le workflow `.github/workflows/release.yml` (GitHub Actions, Gradle 8.14.3 + JDK 17) lance les tests, le lint, reconstruit l'APK signé et l'attache à la release sur un tag `v*`. Le workflow `attach-assets.yml` reconstruit l'APK et régénère les captures, puis les attache à la release `v1.0.0` (c'est lui qui a publié l'APK et les images de cette release).

### Signature

L'APK release est signé avec `keystore/red-magic-island.jks` (alias `redmagicisland`), dont les mots de passe sont dans `keystore.properties`, tous deux commités volontairement pour que **toutes les versions gardent la même signature** (sinon Android refuse la mise à jour par-dessus). Empreinte SHA-256 du certificat :

```
f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402
```

Vérification : `apksigner verify --print-certs app-release.apk`.

### Arborescence

```
app/src/main/java/com/hugo/redmagicisland/
  core/      Models, Prefs, DemoData
  data/      Modules (sources isolées), Repository (agrégat + auto-diagnostic)
  service/   IslandService (overlay, FGS), IslandNotificationsListener, BootReceiver
  overlay/   IslandView (rendu + gestes + ressort), GlassShader (AGSL)
  ui/        MainActivity (Compose : Accueil, Réglages, Diagnostic, Aide)
  util/      Format, SystemActions
COMPATIBILITE.md   guide des API, versions et replis pour la prochaine IA
docs/captures/     note sur les captures (les images sont attachées à la release v1.0.0)
keystore/          keystore de release
```

## Limites connues

- **Le flou réel dépend de RedMagic OS** : `blurBehindRadius` sur une fenêtre overlay n'est pas garanti sur toutes les ROM. S'il est coupé, le verre reste dessiné (réfraction, liserés, reflets, grain) mais sans flou derrière.
- **La réfraction du shader agit sur le verre et son contenu**, pas sur une copie des pixels des autres applis : cela demanderait une capture d'écran permanente (MediaProjection) ou une lecture de l'arrière-plan impossible sans root.
- **Les écrans RedMagic** (démarrage auto, gel) utilisent des composants internes qui peuvent changer : l'appli tente plusieurs noms connus puis retombe sur les réglages Android génériques.
- Rien n'a été testé sur le téléphone réel de Hugo (voir le rapport dans la release).
