# Red Magic Island

Dynamic Island façon Apple, en **verre liquide**, pour le **Nubia RedMagic 11 Pro** de Hugo (RedMagic OS, Android 16).
Application Android native en Kotlin (overlay système + Compose pour les réglages), minSdk 31, targetSdk 36.

[![Release](https://img.shields.io/github/v/release/adultehugo-dotcom/red-magic-island)](https://github.com/adultehugo-dotcom/red-magic-island/releases/latest)

## Nouveauté v1.0.2 — correctif après le test de la v1.0.1 sur le RedMagic 11 Pro

**Ce qui n'allait pas en v1.0.1**

- Le service d'accessibilité était connecté, mais `IslandService` ajoutait encore les fenêtres avec **son propre** `WindowManager` et son propre `Context`. Or Android n'autorise `TYPE_ACCESSIBILITY_OVERLAY` qu'au `WindowManager` obtenu depuis le service d'accessibilité lui-même (celui qui porte le jeton d'accessibilité, `mWindowToken`). Sur le téléphone : `BadTokenException: token null is not valid` → aucune fenêtre, ni accessibilité, ni repli.
- Le module « Fenêtre de l'île attachée / affichée » pouvait rester vert sur une preuve périmée, et « Au-dessus de la barre d'état » pouvait être affiché sans mesure réelle des couches.
- L'interrupteur « Afficher l'île » pouvait retomber tout seul après l'échec (écriture `apply()` non garantie avant un arrêt du processus, et état local réinitialisé à chaque rafraîchissement).
- Le flou système (`FLAG_BLUR_BEHIND`) était demandé dès l'ajout de la fenêtre ; sur la vidéo de Hugo, tout l'écran est devenu flou et pixelisé quelques secondes au moment de l'activation.

**Ce qui change en v1.0.2**

- **Toutes les fenêtres de l'île passent par le `Context` et le `WindowManager` du service d'accessibilité** en mode accessibilité : masque, fenêtre de tap extérieur et `IslandView`, mais aussi `addView`, `updateViewLayout`, `removeView`, `onIslandGeometry`, changement de flou, `onUnbind`/`onDestroy`. Le code des fenêtres reste à un seul endroit (`IslandService`) : il reçoit un hôte (`OverlayHost` = Context + WindowManager) choisi par `resolveHost`. Le repli `TYPE_APPLICATION_OVERLAY` utilise le `WindowManager` d'`IslandService`. À la déconnexion du service d'accessibilité, ses fenêtres sont retirées proprement avant de repasser en overlay classique.
- **Repli réellement affiché** : le plan est calculé par `planWindowTypes` puis exécuté par `runOverlayPlan` (accessibilité → repli classique si `Settings.canDrawOverlays`). Si `TYPE_ACCESSIBILITY_OVERLAY` échoue (jeton, app-op…), l'échec est conservé pour la Preuve d'affichage et l'île est ajoutée en `TYPE_APPLICATION_OVERLAY` **juste sous la barre d'état**. En cas d'échec total, l'appli réessaie toutes les 2,5 s tant que l'interrupteur est allumé.
- **Interrupteur fidèle** : `Prefs.islandEnabled` n'est modifié que par Hugo, est écrit avec `commit()`, et l'état local du commutateur n'est plus réinitialisé par le rafraîchissement. Un échec d'affichage ne coupe plus l'île.
- **Flou uniquement sur la petite fenêtre de l'île** : `FLAG_BLUR_BEHIND` et `blurBehindRadius` ne sont jamais posés sur le masque ni sur la fenêtre de tap extérieur (qui devient plein écran). Le flou n'est activé qu'après l'attachement réel de la vue, avec un garde-fou de taille (fenêtre ≤ 140 dp de haut), et retiré avant tout retrait.
- **Diagnostic honnête** : « Fenêtre de l'île affichée » vérifie l'état **live** de la vue (`isAttachedToWindow` + `isShown` + `windowVisibility == VISIBLE`) et le module est recalculé à chaque mise à jour de preuve ; « Au-dessus de la barre d'état » n'est vrai que si la fenêtre est réellement affichée **et** que les deux couches lues par le service d'accessibilité donnent `couche île > couche barre d'état` (sinon « non vérifié » ou « SOUS »). Une ligne « Fenêtres vues (accessibilité) » affiche la liste brute (type, titre, position, couche).
- L'onglet Diagnostic rafraîchit la preuve à son ouverture.

**Historique — correctif v1.0.1**

#### Ce qui n'allait pas en v1.0.0

1. **L'île ne s'affichait jamais.** La fenêtre était un `TYPE_APPLICATION_OVERLAY`. Android dessine ce type de fenêtre **sous la barre d'état**. L'île était positionnée dans la zone de la barre d'état → dessinée derrière, donc invisible. Le mode « immersif » écrivait bien `policy_control = immersive.status=*`, mais **REDMAGICOS11.5.9MR1_EA l'ignore** : la vraie barre d'état RedMagic restait visible en haut de toutes les captures. Le Diagnostic disait « OK » parce qu'il ne lisait que la valeur écrite dans `Settings.Global` et que `wm.addView` ne levait pas d'exception.
2. **Alerte « plus compatible » à tort.** Les modules `service` (« Service de l'île vivant ») et `overlay_attache` (« Fenêtre de l'île attachée ») étaient « critiques ». Ils avaient été mémorisés OK. Dès que l'île était arrêtée (interrupteur éteint, service tué, mode démo…), ils passaient KO et déclenchaient l'alerte de compatibilité, qui restait affichée.

#### Ce qui change en v1.0.1

- **Affichage au-dessus de la barre d'état** : l'appli utilise un **service d'accessibilité minimal** (`IslandAccessibilityService`, ne lit aucun texte, n'agit sur aucune autre appli). Il donne le droit d'ajouter l'île en **`TYPE_ACCESSIBILITY_OVERLAY`** (couche 31 dans AOSP, **au-dessus** de la barre d'état et de la barre de navigation). Un **masque noir** non tactile recouvre la vraie barre d'état quand l'île est visible, avec un trou transparent sous la fenêtre de l'île pour que le verre et le flou voient toujours l'appli en dessous. La capsule repliée est ainsi seule en haut, sans texte ni icône.
- **Repli automatique** : si le type accessibilité est refusé (ou si la vérification montre que la fenêtre reste sous la barre d'état), l'appli revient à `TYPE_APPLICATION_OVERLAY` et place l'île **juste sous la barre d'état** : visible, jamais cachée derrière.
- **« Preuve d'affichage » dans l'onglet Diagnostic** : type de fenêtre réel, `view.isAttachedToWindow`, `view.isShown`, `windowVisibility`, taille/position, dernière erreur `addView`, `policy_control` brut, **barre d'état réellement visible ou non** (fenêtres lues par le service d'accessibilité), couche de l'île vs couche de la barre d'état, placement retenu.
- **Mode immersif honnête** : le module ne dit OK que si la barre d'état est **réellement** masquée. Sur REDMAGICOS il affiche KO (orange, optionnel) : « policy_control écrit mais ignoré par REDMAGICOS : barre d'état toujours visible ».
- **Plus de fausse alerte** : `service` et `overlay_attache` ne sont plus critiques et sont exclus par principe de la liste des modules cassés (`data/AlertPolicy.kt`). Aucune alerte quand l'île est désactivée ou en mode démo. Quand tout remarche, le bandeau disparaît et l'ancienne notification est annulée. Une vraie panne d'API d'un module critique qui marchait avant (notifications, service d'écoute…) déclenche toujours l'alerte.
- **Interrupteur « Afficher l'île » fidèle** : il suit l'intention de Hugo. Si le système tue le service, l'interrupteur reste allumé, l'appli relance le service (« Démarrage… relance du service ») et affiche l'état réel. Relance aussi au démarrage (`BootReceiver`) et à l'ouverture de l'appli.

## Ce que fait l'application

| État | Ce qui s'affiche |
|---|---|
| **Repliée** | Une petite capsule de verre liquide centrée en haut (110 × 34 dp). **Aucun texte, aucune icône.** Au plus une mini pochette si une musique joue. La vraie barre d'état est recouverte par le masque noir du service d'accessibilité. |
| **Tap : barre d'état** | L'île s'étire **sur place** (animation ressort ≈ 0,5 s) en barre pleine largeur : à gauche l'heure, le taux de rafraîchissement (« 144Hz ») et jusqu'à 3 icônes de notifications (+N si plus) ; à droite Bluetooth, alarme, mode son/vibreur, vitesse réseau (« 83.4 KB/s »), Wi-Fi, barres de signal, batterie avec pourcentage. |
| **Tap : carte musique** | Si un lecteur joue (Spotify, YouTube…) : pochette, titre, artiste, précédent / lecture-pause / suivant (vrais contrôles `MediaController`), barre de progression (appui ou glissement pour avancer). La cloche en haut à droite bascule vers la barre d'état. |
| **Replier** | Re-tap sur l'île, glissement vers le haut, ou tap n'importe où ailleurs sur l'écran (fenêtre transparente active seulement quand l'île est étirée). Les détails disparaissent en fondu + morphing. |

- L'île disparaît quand l'écran est éteint ou verrouillé, et se replace en rotation / changement de résolution.
- La fenêtre de l'île a **exactement la taille de la forme** (+ 8 dp pour l'ombre) : elle ne bloque jamais les touches ailleurs.
- Notification persistante discrète et silencieuse : **Masquer / Afficher** et **Arrêter**.
- Écran de réglages Compose : état réel de chaque autorisation, boutons vers les bons écrans, mode démo, **aperçu des 3 états**, onglet **Diagnostic** (modules + Preuve d'affichage + infos téléphone), onglet **Aide**.
- **Auto-diagnostic** au démarrage, à chaque allumage d'écran et une fois par heure. Jamais de crash.

## Captures d'écran

Les images sont attachées à la release [`v1.0.2`](https://github.com/adultehugo-dotcom/red-magic-island/releases/tag/v1.0.2) (dossier `docs/captures/` du dépôt, voir [`docs/captures/LISEZMOI.md`](docs/captures/LISEZMOI.md)).

| Repliée (sans média) | Étirée : barre d'état | Carte musique | Repliée avec mini pochette |
|---|---|---|---|
| ![Repliée](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/01-replie.jpg) | ![Barre d'état](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/02-etire-barre-etat.jpg) | ![Carte musique](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/03-carte-musique.jpg) | ![Retour replié](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/05-retour-replie.jpg) |

| Mi-animation (50 %) | Détails en fondu (78 %) | Carte musique à mi-course (55 %) |
|---|---|---|
| ![Mi-animation](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/04-mi-animation.jpg) | ![Fondu](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/04b-details-en-fondu.jpg) | ![Carte mi-course](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.0.2/05b-carte-musique-mi-animation.jpg) |

**Comment ces images ont été faites (à lire) :** ce sont des rendus JVM du vrai code de `IslandView` (test Robolectric, graphismes natifs Skia, voir `app/src/test/.../IslandScreenshotTest.kt`), posés sur un fond simulé (noir + lumières colorées). Ce ne sont **pas** des captures d'un téléphone ni d'un émulateur : aucun émulateur n'a pu démarrer dans l'environnement de build (espace disque insuffisant). Dans ces rendus, `shaderEnabled = false` et `blurEnabled = false` : le **flou d'arrière-plan système** et le **shader AGSL** (réfraction, dispersion, Fresnel, grain) ne sont donc pas visibles. Ce qui est montré : géométrie, textes, icônes vectorielles, dégradés du verre, liserés, reflet, ombre, boutons, barre de progression. Le rendu AGSL + flou réel et l'affichage réel au-dessus de la barre d'état restent à vérifier sur le RedMagic 11 Pro.

## Installation (RedMagic 11 Pro de Hugo)

Même package `com.hugo.redmagicisland` et **même clé de signature** que la v1.0.0 : la mise à jour écrase l'ancienne version et garde les réglages.

1. Sur le téléphone, ouvrir la release : <https://github.com/adultehugo-dotcom/red-magic-island/releases/latest> et télécharger `red-magic-island-1.0.2.apk`, puis l'installer.
   Ou depuis le PC (téléphone branché) : `adb install -r -d red-magic-island-1.0.2.apk`.
2. Ouvrir **Red Magic Island**. L'ancienne alerte de compatibilité disparaît dès le premier diagnostic (l'ancienne notification est annulée).
3. **Activer le service d'accessibilité** (obligatoire pour l'affichage AU-DESSUS de la barre d'état) :
   - **Par le téléphone** : Paramètres → Accessibilité → **Red Magic Island** → activer.
     Si le commutateur est grisé (« paramètre restreint », bloqué par Android 13+ pour les applis installées hors store) : Paramètres → Applications → **Red Magic Island** → ⋮ (menu en haut à droite) → **Autoriser les paramètres restreints**, confirmer, puis revenir activer le service.
   - **Ou par adb, une seule fois** (débogage USB activé) :

```bash
adb shell appops set com.hugo.redmagicisland ACCESS_RESTRICTED_SETTINGS allow
adb shell settings put secure enabled_accessibility_services com.hugo.redmagicisland/com.hugo.redmagicisland.service.IslandAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

   > La 2e commande remplace la liste des services d'accessibilité. Si tu utilises déjà TalkBack ou un autre service, utilise plutôt le commutateur dans Réglages → Accessibilité (ou ajoute le composant à la liste existante, séparé par `:`).
4. **Réglages déjà faits en v1.0.0 et conservés** : Affichage par-dessus les autres applis, Accès aux notifications, Batterie sans restriction, Démarrage auto. (Le service d'accessibilité fonctionne même si « Affichage par-dessus les autres applis » était retiré.)
5. **Activer l'île** : Accueil → interrupteur « Afficher l'île » (laisser allumé).
6. Dans **Diagnostic**, vérifier la carte **Preuve d'affichage** :
   - `Type de fenêtre` = `TYPE_ACCESSIBILITY_OVERLAY (accessibilité)` ;
   - `Fenêtre attachée` = oui, `Visible (isShown)` = oui ;
   - `Barre d'état réellement visible` = OUI (elle est recouverte par le masque noir) ;
   - `Au-dessus de la barre d'état` = OUI (couche île > couche barre d'état) ;
   - `Placement retenu` = « au-dessus de la barre d'état (accessibilité…) — barre réelle recouverte par un masque noir ».

### Masquer la vraie barre d'état : comment ça marche sur cette ROM

Sur `REDMAGICOS11.5.9MR1_EA`, `Settings.Global policy_control = immersive.status=*` **est ignoré par SystemUI** : la barre reste visible. Le mode immersif système reste proposé dans Réglages (section 4) mais le Diagnostic ne le marque OK que si la barre est réellement masquée.

La solution retenue : le service d'accessibilité ajoute
- une fenêtre **`TYPE_ACCESSIBILITY_OVERLAY`** (couche 31, au-dessus de la barre d'état) pour le **masque noir** plein largeur qui recouvre la vraie barre d'état (non tactile : le volet de notifications s'ouvre toujours en glissant depuis le haut) ;
- la fenêtre de l'île `TYPE_ACCESSIBILITY_OVERLAY`, au-dessus du masque, dans laquelle le verre et le flou restent réels (trou transparent dans le masque sous la fenêtre de l'île).

Si le service d'accessibilité n'est pas activé (ou si RedMagic OS refuse/passe sous la barre d'état) : repli automatique sur `TYPE_APPLICATION_OVERLAY`, l'île est placée **juste sous la barre d'état** (visible, pas par-dessus) et la Preuve d'affichage le dit clairement.

Si l'autorisation d'affichage par-dessus les autres applis est révoquée, on peut la redonner par adb :

```bash
adb shell appops set com.hugo.redmagicisland SYSTEM_ALERT_WINDOW allow
```

### Autres réglages utiles (déjà en place)

1. **Affichage par-dessus les autres applis** : Réglages → section 1 (repli si l'accessibilité est refusée).
2. **Accès aux notifications** : Réglages → section 1 → activer **Red Magic Island (notifications et médias)**. Sans lui : pas d'icônes de notifications ni de carte musique.
3. **Batterie sans restriction** : Réglages → section 1 → **Autoriser** ; puis Réglages RedMagic : Batterie → optimisation → **Aucune restriction**.
4. **Démarrage auto / gel RedMagic** : Réglages → section 2 → autoriser Red Magic Island ; verrouiller l'appli dans les applis récentes (cadenas).
5. **Notifications Android** (conseillé) : Réglages → section 5.
6. **Barres de signal** : autoriser « État du téléphone » (READ_PHONE_STATE), section 5.

## Dépannage

| Problème | À faire |
|---|---|
| L'île ne s'affiche pas | Ouvrir Diagnostic → **Preuve d'affichage** et envoyer ses lignes. Vérifier que le service d'accessibilité est activé (Réglages → section 3) et l'interrupteur « Afficher l'île » allumé. Le module « Fenêtre de l'île affichée » donne la cause (non attachée, `addView` refusé, etc.). |
| La barre d'état RedMagic reste visible autour de la capsule | Service d'accessibilité non activé ou non connecté : la Preuve d'affichage indique `TYPE_APPLICATION_OVERLAY` et « sous la barre d'état (repli visible) ». Activer le service (section 3). |
| La barre d'état est recouverte mais l'île n'est pas au-dessus | Envoyer les lignes « Couches » et « Au-dessus de la barre d'état » de la Preuve d'affichage. L'appli bascule seule en repli visible si elle constate qu'elle est sous la barre. |
| L'île disparaît après quelques minutes | RedMagic OS a tué le service : batterie sans restriction + démarrage auto + verrouillage dans les applis récentes. L'interrupteur reste allumé et l'appli relance le service à l'ouverture / au démarrage. |
| Pas d'icônes de notifications | Accès aux notifications manquant. Après l'avoir accordé, replier/ré-ouvrir l'appli ou éteindre/rallumer l'écran. |
| Pas de carte musique | L'accès aux notifications est aussi nécessaire pour les médias. Lancer la lecture dans Spotify, puis replier et ré-étirer l'île. |
| Le verre paraît moins transparent | Le flou système est coupé (économie de batterie, mode jeu) : l'île utilise son repli verre dessiné. Diagnostic → « Flou d'arrière-plan système ». |
| « Red Magic Island n'est plus compatible… » | **Ne doit plus apparaître** quand l'île est simplement arrêtée ou en mode démo. S'il apparaît, c'est qu'un module critique qui marchait avant échoue (notifications, service d'écoute…) : la notification et l'onglet Diagnostic donnent la liste. Envoyer ce texte à Freebuff. |
| L'île est masquée | Notification « Red Magic Island » → **Afficher**. |

## Technique

- **Langage** : Kotlin 2.2.20, AGP 8.13.2, Gradle 8.14.3, Compose BOM 2025.12.01, `minSdk 31`, `compileSdk = targetSdk = 36`, package `com.hugo.redmagicisland`, **versionCode 3 / versionName 1.0.2**.
- **Fenêtres** : `IslandService` (foreground service `specialUse`) + un `OverlayHost` (Context + WindowManager) :
  - mode accessibilité : `TYPE_ACCESSIBILITY_OVERLAY` (île, masque, fenêtre de tap extérieur), avec le **Context et le WindowManager d'`IslandAccessibilityService`** (jeton d'accessibilité) ; `IslandService` ne crée, ne met à jour et ne retire aucune vue d'accessibilité avec son propre WindowManager ;
  - repli : `TYPE_APPLICATION_OVERLAY` placé sous la barre d'état, avec le WindowManager d'`IslandService` ;
  - plan : `planWindowTypes` / `runOverlayPlan` (`core/DisplayPolicy.kt`) : accessibilité puis repli, chaque tentative utilise son propre hôte et nettoie ses fenêtres avec le WindowManager qui les a créées.
  Flags : `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED` (+ `FLAG_BLUR_BEHIND` si le flou système est actif ; masque en plus `FLAG_NOT_TOUCHABLE`), gravité `TOP | CENTER_HORIZONTAL`. `blurBehindRadius` est limité au rectangle de l'île. `StatusBarMaskView` (masque) dessine tout sauf un trou `clipOutRect` sous la fenêtre de l'île.
- **Service d'accessibilité** : `IslandAccessibilityService`, config `res/xml/island_accessibility_service.xml` (`flagRetrieveInteractiveWindows`, `canRetrieveWindowContent`). Il ne traite aucun événement (`onAccessibilityEvent` vide) et ne lit aucun texte : il sert d'autorisation `OP_CREATE_ACCESSIBILITY_OVERLAY` et de sonde réelle des fenêtres (`AccessibilityService.getWindows()`, `AccessibilityWindowInfo.getLayer()`, titre de fenêtre).
- **Preuve d'affichage** : `DisplayProof` (`core/Models.kt`), calculée par `IslandService.updateDisplayProof()` après ajout (500 ms et 1,4 s) et sur demande ; le verdict vient de `computeDisplayVerdict` (`core/DisplayPolicy.kt`). Elle déclenche le repli vérifié si `couche île ≤ couche barre d'état` alors que la barre est visible. Chaque preuve recalcule le diagnostic, et `IslandService.isIslandWindowVisibleNow()` vérifie la vue réelle (attachée, `isShown`, `windowVisibility == VISIBLE`, taille > 0).
- **Rendu** : vue custom `IslandView` (Canvas accéléré matériel) + **shader AGSL `RuntimeShader`** (`overlay/GlassShader.kt`, API 33+) appliqué avec `RenderEffect.createRuntimeShaderEffect` : réfraction/lentille sur les bords, dispersion chromatique, Fresnel + liseré spéculaire, reflet directionnel qui suit l'extension, grain fin, ombre douce. API 31-32 ou shader refusé : même dessin sans shader (dégradés, liserés, reflet, ombre en Canvas). **Flou réel** : `blurBehindRadius` + `FLAG_BLUR_BEHIND`, suivi via `addCrossWindowBlurEnabledListener`. Pas de MediaProjection.
- **Animations** : `SpringAnimation` / `SpringForce` (stiffness 520, damping 0.78 → ~0,5 s) pour largeur, hauteur, rayon, flou et alpha ; ressort séparé pour le reflet directionnel. Aucun rendu au repos.
- **Données** : modules isolés dans `data/Modules.kt` (interface `IslandModule<T>`, `ModuleState.Ok/Ko`, `runModule` avec `try/catch(Throwable)`). Voir [`COMPATIBILITE.md`](COMPATIBILITE.md).
- **Alerte de compatibilité** : `data/AlertPolicy.kt` (`computeBroken`, `NEVER_ALERT_IDS = {service, overlay_attache}`). Seuls les modules critiques qui ont déjà fonctionné et échouent maintenant déclenchent l'alerte ; jamais quand l'île est désactivée ou en mode démo. L'ancienne notification (id 1002) est annulée dès que la liste redevient vide.
- **Ticker** : 1 Hz **seulement** quand l'île est étirée ou qu'un média joue ; sinon un réveil par minute (changement d'heure).
- **Relance** : interrupteur = `Prefs.islandEnabled` (intention), l'appli relance le service tant qu'il est allumé (`LaunchedEffect` toutes les 1,5 s dans Accueil, `onResume`, `BootReceiver`, `START_STICKY`). Le service ne force jamais `islandEnabled` à vrai.
- **Mode démo** : données injectées (22:48, 144Hz, 3 notifications, Bluetooth, alarme, vibreur, 83.4 KB/s, Wi-Fi, signal, batterie 23 %, « Rebel Yell – Billy Idol » avec pochette générée). Aucune alerte de compatibilité en mode démo.

### Construire soi-même

```bash
# Android Studio régénère le wrapper (gradle/wrapper/gradle-wrapper.jar n'est pas versionné).
# En ligne de commande, avec Gradle 8.14.3 installé : `gradle wrapper --gradle-version 8.14.3`
./gradlew assembleRelease        # APK release signé -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest      # tests unitaires + rendu des captures docs/captures/*.jpg
./gradlew lintDebug              # lint Android
# ou, sans wrapper : gradle assembleRelease testDebugUnitTest lintDebug
```

Le workflow `.github/workflows/release.yml` (GitHub Actions, Gradle 8.14.3 + JDK 17) lance les tests, le lint, reconstruit l'APK signé et l'attache à la release sur un tag `v*`. Le workflow `attach-assets.yml` reconstruit l'APK et régénère les captures, puis les attache à la release `v1.0.2`.

### Signature

L'APK release est signé avec `keystore/red-magic-island.jks` (alias `redmagicisland`), dont les mots de passe sont dans `keystore.properties`, tous deux commités volontairement pour que **toutes les versions gardent la même signature** (sinon Android refuse la mise à jour par-dessus). Empreinte SHA-256 du certificat :

```
f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402
```

Vérification : `apksigner verify --print-certs app-release.apk`.

### Arborescence

```
app/src/main/java/com/hugo/redmagicisland/
  core/      Models (dont DisplayProof), DisplayPolicy, Prefs, DemoData
  data/      Modules (sources isolées), Repository (agrégat + auto-diagnostic), AlertPolicy
  service/   IslandService (overlay, masque, preuve), OverlayHost, IslandAccessibilityService, IslandNotificationsListener, BootReceiver
  overlay/   IslandView (rendu + gestes + ressort), GlassShader (AGSL), StatusBarMaskView
  ui/        MainActivity (Compose : Accueil, Réglages, Diagnostic, Aide)
  util/      Format, SystemActions
app/src/main/res/xml/island_accessibility_service.xml
COMPATIBILITE.md   guide des API, versions et replis pour la prochaine IA
docs/captures/     captures d'écran
keystore/          keystore de release
```

## Limites connues

- **Affichage au-dessus de la barre d'état** : dépend du service d'accessibilité (`TYPE_ACCESSIBILITY_OVERLAY`). Sans lui, l'île reste visible mais **sous** la barre d'état. Le comportement réel sur REDMAGICOS11.5.9MR1_EA est à confirmer avec la Preuve d'affichage après le test de Hugo (aucun téléphone ni émulateur dans l'environnement de build).
- **La barre d'état est masquée visuellement**, pas supprimée du système : un glissement depuis le haut ouvre toujours le volet de notifications (le masque est non tactile). REDMAGICOS ignore `policy_control`.
- **Le flou réel dépend de RedMagic OS** : `blurBehindRadius` sur une fenêtre overlay n'est pas garanti sur toutes les ROM. S'il est coupé, le verre reste dessiné (réfraction, liserés, reflets, grain) mais sans flou derrière.
- **La réfraction du shader agit sur le verre et son contenu**, pas sur une copie des pixels des autres applis : cela demanderait une capture d'écran permanente (MediaProjection) ou une lecture de l'arrière-plan impossible sans root.
- **Les écrans RedMagic** (démarrage auto, gel) utilisent des composants internes qui peuvent changer : l'appli tente plusieurs noms connus puis retombe sur les réglages Android génériques.
