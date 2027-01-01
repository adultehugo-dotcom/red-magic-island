# Compatibilité — Red Magic Island 1.4.0

Guide pour Hugo et pour la prochaine IA qui devra adapter l'appli après une mise à jour de RedMagic OS.
Chaque source de donnée est un module isolé (`app/src/main/java/com/hugo/redmagicisland/data/Modules.kt`).
Les points sensibles sont marqués `// FRAGILE-OS:` dans le code (`grep -rn "FRAGILE-OS:" app/src`).

## v1.4.0 — ce qui remplace la v1.3.0

- **Ressort** (`core/IslandSpring.kt`) : `MASS = 1`, `STIFFNESS = 320`, `DAMPING = 28` (fraction 0,783, réponse 0,351 s, dépassement ~1,9 %, `MAX_OVERSHOOT = 0,06`, `MAX_STRETCH = 0,045`). La ligne « Animations » ci-dessous (170 / 0,78, présence 420 / 0,62) est **historique v1.3.0** : la présence du nœud utilise aussi le ressort 320 / 28 et l'échange dure 400 ms.
- **Machine à 4 états** (`core/DynamicIsland.kt`) : `IslandPhase` DORMANT / COMPACT_SINGLE / MINIMAL_DUAL / EXPANDED via `islandPhase(expanded, hasPrimary, hasSecondary)` ; dimensions `IslandMetrics` : pilule 128 × 36 dp, dormant 104 × 36 dp (ou cutout + 28 dp), nœud 36 dp, écart 8 dp, carte 92 % de large, hauteur 140–220 dp, rayon 40 dp, verre 95 %, appui long 300 ms, rubber-band 28 dp, seuils glissement 32 / 34 dp, échelle d'appui 0,96.
- **Ancre caméra** : `cutoutAnchor(rects, screenW, statusBarHeight, density)` + `DisplayCutout.boundingRects` dans `IslandService.updateMetrics()` ; `IslandView.cutoutCenterXPx / cutoutWidthPx` ; fenêtre décalée sur `islandAnchorCenterXPx()` ; rangée d'état réservée autour de `anchorX`.
- **Activités** : `ActivityKind` ajoute RIDE, DELIVERY, SCORE, FLIGHT, CHARGING, RINGER, TRANSFER, ACCESSORY, AUTH, BIOMETRIC, PRIVACY_MIC, PRIVACY_CAMERA, PRIVACY_SCREEN ; `LiveActivity` ajoute `badge`, `lane`, `transient` ; `core/SystemEvents.kt` : `pulsesFromSnapshot()` (bannières 4,5 s) ; `core/ArtPalette.kt` : `dominantArtColor()`. La liste des `ActivityKind` de la section v1.2.0 ci-dessous est donc incomplète (historique).
- **Plein écran / tiroir** : `bandShouldShow(fullscreenDetected, shadeOpen)`, `islandShouldRetreatForShade(shadeOpen)` ; la fenêtre bande OPAQUE est retirée du WindowManager en plein écran (`applyBandPolicy()`) et réajoutée à la sortie ; le tiroir ouvert retire l'île puis la réaffiche à la fermeture.
- **Repli par inactivité** : `IslandService.INACTIVITY_TIMEOUT_MS = 8000` ; toute carte dépliée (média, notification) se replie seule ; chaque interaction relance le délai.
- **Captures / tests** : `docs/captures/v1.4.0/` (42 rendus JVM), `V14DynamicIslandTest`, `V14ScreenshotTest` (99 tests au total).
- Les sections ci-dessous décrivent l'architecture v1.1–v1.3 (toujours vraie pour les fenêtres, la bande, le diagnostic et la sourdine) ; seul le détail « Animations » et la liste d'activités sont dépassés par ce qui précède.

## Versions

| Élément | Valeur |
|---|---|
| Package | `com.hugo.redmagicisland` (stable, ne jamais changer) |
| versionCode / versionName | 8 / 1.4.0 |
| minSdk / compileSdk / targetSdk | 31 / 36 / 36 |
| Kotlin / AGP / Gradle | 2.2.20 / 8.13.2 / 8.14.3 |
| Compose | BOM 2025.12.01, activity-compose 1.11.0, lifecycle-runtime-compose 2.9.4 |
| Keystore | `keystore/red-magic-island.jks`, alias `redmagicisland`, SHA-256 `f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402` |
| Testé sur | Compilation SDK 36, **77 tests unitaires JUnit** (`V13CorrectionsTest` 7, `IslandScreenshotTest` 7 — 36 captures + contrôles pixels bande/rangée/fenêtre/ronds gris/thèmes/animations, `ActivityLayoutTest` 9, `V12DefaultsTest` 5, `IslandGestureTest` 6, `DisplayPolicyTest` 18, `StyleLayoutTest` 7, `FormatTest` 7, `AlertPolicyTest` 7, `RepositoryAlertTest` 4), rendu JVM Robolectric (SDK 35, bande supérieure 1216×760 @ 520 dpi, 36 captures dans `docs/captures/v1.3.0/`, pas des captures du téléphone), lint (0 erreur) et `assembleRelease` signé (versionCode 7 / 1.3.0, SHA-256 local `4dff77e5…de4d4`, celui du CI peut différer) — **pas sur le RedMagic 11 Pro réel** (ordre réel des couches de la bande sur REDMAGICOS, sourdine réelle Spotify/Maps, détection plein écran, écran Diagnostic Compose, gestes au doigt, 120/144 Hz, haptique à confirmer) |

### Téléphone de Hugo (relevé dans l'onglet Diagnostic de la v1.0.0)

```
Constructeur / modèle          = nubia NX809J (RedMagic 11 Pro)
Android                       = 16 (SDK 36)
Build.DISPLAY                 = REDMAGICOS11.5.9MR1_EA
ro.build.display.id           = REDMAGICOS11.5.9MR1_EA
ro.build.version.incremental  = 20261030.212029
ro.build.version.release      = 16
ro.build.version.sdk          = 36
ro.product.model              = NX809J
ro.build.fingerprint          = REDMAGIC/NX809J-EEA/NX809J:16/BQ2A.250705.001-BP2A.250605.031.A3/20261030.212029:user/release-keys
Écran                         = 1216 × 2688 px, 520 dpi
```

## Nouveautés v1.3.0 — corrections de la vidéo test

Version **1.3.0 / versionCode 7**, même package, même keystore, même signature `f497bdae…a36402`. Détail et preuves : `docs/release-v1.3.0.md`.

### Ce qui change

- **Deux fenêtres de haut d'écran** :
  1. **Bande d'état** (`maskView`, titre `RedMagicIslandMask`, `TYPE_ACCESSIBILITY_OVERLAY`, pleine largeur, hauteur `bandHeightPx() = max(statusBarHeightPx, pilule + 2×2 dp)` = 123,5 px sur RedMagic, y = 0, **NOIRE OPAQUE**, `FLAG_NOT_TOUCHABLE`) : c'est une `IslandView` en mode `bandOnly = true` (`previewMode = true`, `host = null`) qui dessine `#000000` plein largeur + la rangée redessinée. Non tactile : le volet de notifications s'ouvre toujours en glissant du haut. Réservation centrale : `maskView.reservedWidthPx = island.currentRowReservedWidthPx()` (`rowReservationActive = true`) mis à jour dans `onIslandGeometry()` à chaque image du ressort ; 0 = rangée entière quand la forme est sous la rangée.
  2. **Île** (`IslandView`, titre `RedMagicIsland`) : `overStatusBar = false`, `bandOffsetPx = bandHeightPx()` (0 en repli sous la barre), `screenWidthPx = screenW`, `statusBarHeightPx`. Sa géométrie (`computeGeo()`) donne une fenêtre de la taille de la forme + 8 dp de marge (centrée par `Gravity.TOP | Gravity.CENTER_HORIZONTAL`, `y = 0` en accessibilité, `barre + 4 dp` en repli), hauteur = max(bande + marge, bas forme + marge) — **jamais de y négatif, plus de `FLAG_LAYOUT_NO_LIMITS`**.
- **Géométrie v1.3 (`IslandView.computeGeo`)** : `bandH` = `bandOffsetPx` (ou hauteur auto si `overStatusBar`), `pillTop = (bandH − 34 dp)/2`, `statusRowBottom = bandH/2 + 11 dp`, `cardTop = max(bandH − 6 dp, statusRowBottom + 1 dp)`, `tTop = e^0,32` (descente rapide sous la rangée), `tW = e^3,2` (élargissement seulement une fois descendue), `tH = e^1,15`, dépassement max 1,06 ; `contentAlpha = smoothstep(0,28; 0,68; e)`, `compactAlpha = 1 − smoothstep(0,25; 0,62; e)` ; `rowReservedW` = largeur du groupe si la forme croise `bandH/2 + 10 dp`, sinon 0.
- **Bande + rangée (`IslandView`)** : `buildStatusSlots()` gauche = heure 13,5 sp (prio 100), 144Hz (92), glyphes de notifications réels max 3 (80−i, `drawable == null` ignoré, largeur 14 dp), débordement `+N` (70) ; droite = batterie avec % dedans (100, 21,5 dp), Wi-Fi (90, 14 dp), Bluetooth (89, 10 dp), signal 4 barres (88, 13,5 dp), vitesse sur 2 lignes (86). `fitSlots()` (LayoutPolicy) garde par priorité ce qui tient dans `avail = (windowW − reserved)/2 − 8 dp − 4 dp` ; sur la capture test : pilule seule → heure + 144Hz + 2 glyphes à gauche et tout à droite ; deux activités → heure + 144Hz + 1 glyphe et tout à droite ; pendant le morphing seuls heure et batterie restent, tout revient aux états stables. `currentStatusBounds()` et `currentStatusIds()` exposés pour les tests.
- **Sourdine des doublons (`IslandNotificationsListener`)** : `ActivityClassifier.isLiveOngoing(category, kind, hasChrono, hasProgress)` filtre les notifications permanentes génériques ; `extractNavCompact(title, text)` extrait « 210 m » / « 1,2 km » / « 12 min » (jamais « GPS ») ; `LiveActivity.sourceKey = sbn.key` ; `loadArt` = `METADATA_KEY_ALBUM_ART ?: METADATA_KEY_ART` validé ≥ 64 px (plus de `DISPLAY_ICON`) ; `ActivityMerge.merge(media, notifs, blocked)` ; `snoozeNotification(key, 180 s)` des sources d'activités et des notifications MediaStyle / package du lecteur, renouvelé toutes les 110 s tant que l'activité vit (`snoozeRenew`), cache `snoozedActs` validé par `snoozedNotifications` (API 30+), `unsnoozeAll()` efface seulement le suivi (Android n'expose pas d'annulation de sourdine : retour ≤ 3 min). `Prefs.hideDuplicateNotifications` (défaut `true`, option Réglages). Statut : « doublons masqués : N sourdine(s), R refus ».
- **Plein écran** : `shouldAutoHideFullscreen(pref, fullscreenDetected, consecutiveDetections, activeActivities, shadeOpen)` → masquage seulement si option active, **aucune activité**, tiroir fermé (`WindowProbe.shadeOpen` = fenêtre TYPE_SYSTEM ≥ moitié écran), et `fullscreenConsecutive >= 2` (2ᵉ contrôle 350 ms après). `onDataChanged()` réaffiche immédiatement l'île si une activité démarre pendant le masquage.
- **Animations** : `core/IslandSpring.kt` (STIFFNESS 170, DAMPING_RATIO 0,78, MAX_OVERSHOOT 0,06 ; `sample`, `overshootPeak`, `settlingTimeSec`). `IslandView` : `setState` → `SpringAnimation(expansionProp)` (`stiffness = 170`, `dampingRatio = 0,78`), présence du cercle → ressort 420 / 0,62 (`presenceProp`, rappelle `applyExpansion()` à chaque image pour redimensionner la fenêtre et la place réservée), `swapActivities(direction)` → glissement croisé 300 ms (`swapDir`, `swapOldPrimary/Secondary`), `selectPrimaryById(id)` sans animation pour l'appui long sur le cercle. Onde : `scheduleFramesIfNeeded()` appelle `postInvalidateOnAnimation()` (une image par VSYNC, suit 120/144 Hz ; plus de minuterie 16 ms) seulement si onde visible (musique en pilule, enregistrement) ou échange en cours.
- **Diagnostic** : `DiagStatus` (OK, FAIL, INFO, NOT_USED, UNVERIFIED), `ModuleDiag.status`, `diagStatusFor()` (`immersif` et `flou` → NOT_USED ; `masque` non vérifiable → UNVERIFIED ; sinon OK/FAIL/INFO). UI : une ligne par module (libellé `weight(1f)`, badge d'état à droite, explication dessous) ; preuve et téléphone en lignes verticales.
- **Hôtes / API** : `IslandView.Host.onSwitchActivity(direction: Int)` (signature changée), `onIslandGeometry(windowW, windowH, 0, expansion)` appelé à chaque image ; `bandOnly`, `bandOffsetPx`, `reservedWidthPx`, `rowReservationActive` ; `IslandService` : plus de `StatusBarMaskView` (fichier conservé inutilisé), `maskView` est la bande `IslandView` ; `updateMaskBand()` met à jour thème/mode/taille/données/réservation ; preuve : `maskLayer = probe.maskLayer ?: (île si accessibilité)`, `singleIconRow = singleIconRowVerdict(maskAbove, bandAttached)` en accessibilité sinon « repli sous la barre d'état ».
- **Tests** : `V13CorrectionsTest` (7), `IslandScreenshotTest` réécrit (7 tests, 36 captures `docs/captures/v1.3.0/`), `IslandGestureTest` (`onSwitchActivity(direction)`), `V12DefaultsTest` (+ défaut `hideDuplicateNotifications`).

### Limites v1.3.0

- La rangée du haut est **redessinée par l'appli** (mêmes données réelles : `StatusSnapshot` heure/batterie/vitesse/Wi-Fi/signal/icônes de notifications), pas décalée dans SystemUI : Android ne le permet pas sans root/Shizuku.
- La sourdine ne peut pas être annulée par API publique : la notification source revient ≤ 3 min après la fin de l'activité (ou immédiatement si l'appli la met à jour / l'annule). Comportement réel de Spotify/Maps sur REDMAGICOS à confirmer.
- **Pas testé sur le vrai téléphone** : ordre réel des couches bande/île au-dessus de la barre, rendu 120/144 Hz, gestes au doigt, haptique, sources réelles d'activités.

### Vérifications à faire sur le téléphone (v1.3.0)

1. Accueil, appli claire, appli sombre : bande noire + rangée redessinée (heure + icônes à gauche, vitesse/Wi-Fi/signal/batterie à droite), île au centre, rien de coupé ; glisser du haut ouvre le tiroir.
2. Maps en navigation plein écran → pilule « 210 m » stable ; vidéo/jeu sans activité → l'île s'efface après ~0,7 s et revient ; tiroir ouvert → l'île reste.
3. Spotify → notification source en sourdine, revient ≤ 3 min après l'arrêt ; option « Masquer les notifications d'activité en double » dans Réglages.
4. Thèmes Noir Apple / Verre / Néon ; Diagnostic lisible (Non utilisé / Non vérifiable).
5. Appui long → ouverture ressort ; glissement haut ou tap dehors → repli ; glissement horizontal → échange ; fluidité 144 Hz.

## Nouveautés v1.2.0 — Île iPhone (transparence autour), Live Activities, gestes

Version **1.2.0 / versionCode 6**, même package, même keystore, même signature `f497bdae…a36402`.

### Ce qui change

- **Mode par défaut « Île iPhone »** (`IslandDisplayMode.IPHONE`) : seule la pilule / la carte est noire opaque `#000000`. `StatusBarMaskView` n'est **pas ajoutée** ; la vue `IslandView` est transparente hors de la forme (l'appli en dessous et la vraie barre d'état restent visibles à gauche/droite). Aucune bande noire pleine largeur. Option `BLACK_BAR` conservée : masque opaque pleine largeur + heure à gauche + signal/Wi-Fi/batterie à droite (plus d'icônes inventées).
- **Activités (`core/Activities.kt`)** : `ActivityKind` MUSIC / TIMER / NAVIGATION / CALL / RECORDING / HOTSPOT / GENERIC ; `LiveActivity` (id, kind, appLabel, packageName, title, subtitle, text, compactText, glyph, art, accent, playing, canPrev/canNext, durationMs, positionBaseMs/SetAt, timerCountDown, timerEndElapsedMs, timerRunning, frozenRemainingMs, progress, contentIntent, actions, startWallMs) ; `mediaProgress()`, `mediaElapsedMs()`, `timerMs()`, `trailingText()`, `animates()` ; `formatDuration()` (mm:ss ou h:mm:ss), `formatEta()` (« 12 min », « 1h05 ») ; `ActivityClassifier.kindFor()` (catégorie CALL/NAVIGATION/STOPWATCH/ALARM/TRANSPORT, package téléphone/clock/maps/recorder/tether, libellés, chronomètre, progression) et `order()` (appels → navigation → musique → minuteur → enregistrement → partage → générique, puis plus récent).
- **Extraction (`IslandNotificationsListener`)** : notification permanente → `LiveActivity` (actions `Notification.Action` → `ActivityAction`, `contentIntent`, chrono via `EXTRA_CHRONOMETER`/`when`, barre de progression, texte long) ; session média → `LiveActivity` MUSIC ; notifications normales conservées pour l'option legacy. Les applis vues sont mémorisées (`Prefs.rememberActivityApp`) et filtrées par `Prefs.isActivityAppAllowed`. Les statuts des sources sont publiés dans `Repository.activityStatus` (affiché dans Diagnostic → « Activités en cours »).
- **Rendu / gestes (`IslandView`, réécrit)** : pilule compacte **120 × 34 dp** (pochette/glyphe à gauche, zone centrale noire, onde animée / compte à rebours / durée / ETA à droite) ; cercle minimal **34 dp** détaché (écart 8 dp) pour une seconde activité ; carte **350 dp** centrée (marge 12 dp) avec hauteurs par type (musique 148, minuteur/nav 118, appel 94, enregistrement 100, partage 92, note 88–136 dp, coins 44 dp max, liseré ~14 % blanc) ; cartes dédiées (musique avec seek glissable, minuteur, navigation, appel avec 3 boutons ronds sans libellé, enregistrement, partage, générique, notification legacy) ; glyphes Canvas maison (dont combiné Material) ; aperçu `previewMode`/`previewState`/`previewExpansion` ; `screenWidthPx`, `displayMode`, `activities`, `secondSwapped`, `primaryActivity()`/`secondaryActivity()`/`activityAt()`/`hasSecondIsland()`/`swapActivities()`/`selectPrimaryById()` ; `Host` : `onIslandGeometry`, `onExpandActivity(index)`, `onCollapse`, `onOpenActivity(index)`, `onActivityAction(activityIndex, actionIndex)`, `onMediaCommand`, `onSwitchActivity`, `onHideActivity(index)`, `onNotificationAction`. Gestes : appui long 380 ms = déplier (cercle → échange puis déplie), appui simple = ouvrir l'appli liée, glissement horizontal = échanger (2 activités) ou masquer (activité seule), glissement vers le haut = replier, appui hors carte = replier.
- **Service (`IslandService`)** : `curDisplayMode`, `curNotifsInIsland`, `hiddenActivityIds` ; masque ajouté uniquement si `curDisplayMode == BLACK_BAR` ; `applyStyleChanged()` recrée les fenêtres si le mode change et prévient `IslandNotificationsListener.onPrefsChanged()` ; `onDataChanged()` publie les activités ; `maybeAutoPop()` (notifications legacy) gardé par `notificationsInIsland` ; `nextTickDelay()` 1 Hz seulement si activité ou dépliée ; `onOpenActivity()` envoie le `PendingIntent` ou lance le package ; `onActivityAction()` appelle `Repository.performActivityAction` et replie si l'action termine l'activité ; preuve d'affichage adaptée au mode (message honnête « mode Île iPhone : pas de masque »).
- **Préférences** : `displayMode` (défaut `IPHONE`, clé `display_mode_v12`), `notificationsInIsland` (défaut `false`), `blockedActivityApps`, `seenActivityApps` + helpers. `arrangement` conservé pour compatibilité.
- **Démo (`DemoData`)** : `DemoScenario` (MUSIC, MUSIC_TIMER, TIMER, NAVIGATION, CALL, RECORDING, HOTSPOT, NOTES), `selectScenario()`, `activities(ctx)`, `previewActivities(ctx, scénario)` pour les aperçus, `performAction()` (pause/reprise/arrêt/raccrochage simulés), `Repository.performActivityAction()`.
- **Diagnostic** : `DisplayProof` inchangé ; `singleIconRow` affiche « mode Île iPhone : pas de masque (barre réelle visible à gauche et à droite) » quand le mode est IPHONE. Carte « Activités en cours » dans l'onglet Diagnostic.

### Tests et limites (v1.2.0)

- `testDebugUnitTest` : **70 tests OK** (dont 6 `IslandGestureTest` : appui simple, appui long, glissement horizontal échanger/masquer, glissement vers le haut, appui notification legacy). Captures dans `docs/captures/v1.2.0/` (22 états + 1 comparaison v1.1.0 → v1.2.0).
- **Correctifs post-audit** : animation 30 i/s coupée quand la carte musique est ouverte (l'enregistrement la garde) ; une activité masquée revient si son contenu change ou disparaît/réapparaît ; un appui sur la carte notification legacy ouvre son `contentIntent` (champ `ActiveNotification.contentIntent`).
- **Pas testé sur le vrai RedMagic 11 Pro** : transparence réelle autour de la pilule au-dessus d'autres applis, ordre des couches, rendu GPU AGSL « Verre », haptique, gestes au doigt, et surtout **sources réelles d'activités** (toutes les applis ne publient pas de notification permanente ; les applis iPhone-only de la vidéo n'existent pas sur Android).
- **Limite connue** : en mode Île iPhone, la barre d'état réelle à gauche/droite reste celle de l'appli en dessous (pas de transparence globale de la barre système sans root/Shizuku). C'est le comportement voulu, comme sur iPhone.

### Vérifications à faire sur le téléphone (v1.2.0)

1. Sur l'écran d'accueil et sur une appli claire : seule la pilule noire est visible, le fond reste intact autour, la barre réelle (heure, batterie) reste visible à gauche/droite.
2. Mode démo (Accueil) : les 8 scénarios ; appui long = déplier ; appui simple = ouvrir/replier en démo ; glissement horizontal = échanger (Musique + minuteur) ou masquer ; glissement vers le haut ou appui dehors = replier ; boutons Pause/Arrêter/Raccrocher/Fermer.
3. Vraies applis : Spotify (pilule pochette + onde, carte complète), minuteur, Maps/Waze, appel, enregistreur, partage de connexion, note permanente.
4. Notification normale : ne doit pas ouvrir l'île par défaut ; l'option « Afficher les notifications normales dans l'île » rétablit l'ancien comportement.
5. Réglages : passage Île iPhone ↔ Barre noire intégrée (masque pleine largeur avec heure/batterie façon iPhone), thèmes Verre/Néon, liste « Applis autorisées dans l'île ».
6. Diagnostic → « Activités en cours » : envoyer les lignes à Freebuff si une source réelle manque.

## Nouveautés v1.1.0 — refonte Apple, thèmes, arrangements, réglages

Version **1.1.0 / versionCode 5**, même package, même keystore, même signature `f497bdae…a36402`.

### Ce qui change

- **Masque opaque sans trou** : `StatusBarMaskView` est un rectangle `#000000` (PixelFormat OPAQUE) de la taille exacte de la barre (hauteur lue via `WindowInsets.Type.statusBars()`, largeur écran, y = 0). La bande d'icônes (heure, 144Hz, notifications à gauche ; Bluetooth, alarme, mode son, vitesse, Wi-Fi, signal, batterie à droite) est dessinée **par-dessus** le masque (`StatusRowPainter`), avec la place libre `availSidePx` de chaque côté de l'île. Plus de `clipOutPath`, plus de trou : rien de la barre réelle ni du contenu d'une appli n'est lisible derrière ou à travers. Repli sans accessibilité : pas de masque, l'île reste sous la barre d'état.
- **Thèmes** (`core/Style.kt` : `IslandTheme` APPLE_BLACK / GLASS / NEON ; `overlay/IslandStyle.kt` : `IslandSpec` + `specFor`) :
  - **Noir Apple** (défaut) : corps `#000000` opaque, liseré blanc dégradé, reflet haut, ombre, texte blanc.
  - **Verre** : même corps noir profond opaque (≥ 96 %), liseré bleu clair, shader AGSL `GlassShader` **sans dispersion chromatique** (un seul `content.eval`, `refract`), reflets et grain discrets ; repli Canvas opaque si le shader est refusé.
  - **Néon** : corps noir, liseré cyan → violet, accents cyan, textes blancs purs, titres gras.
  - Chaque thème change couleurs, liseré, typographie, icônes ; render en Canvas pur pour Apple/Néon (aucun `RenderEffect` hors Verre).
- **Arrangements** (`core/Style.kt` : `IslandArrangement` ; `core/LayoutPolicy.kt`) :
  - `INTEGRATED_BAR` : bande pleine largeur, île au centre, heure/notifs à gauche, batterie/réseau à droite.
  - `ISLAND_ONLY` : île au centre, icônes dans la bande à gauche et à droite, qui se resserrent en points quand l'île s'étire (`fitSlots`), sans chevauchement (`availSidePx` mis à jour à chaque géométrie de fenêtre).
  - `NOTIFICATION_FIRST` : dernière notification en carte (icône, appli, titre, extrait, actions `PendingIntent.send`), autres en points, bande en points.
  - `TWO_ISLANDS` : pilule principale + cercle/ovale détaché (`hasSecondIsland()`), glissement horizontal ou appui sur le cercle pour échanger (`swapActivities()`).
- **Tailles** `IslandSize` PETITE / NORMALE / GRANDE (échelle 0,86 / 1,0 / 1,14), **épaisseur du liseré** `rimThicknessDp` (0,8 à 2,2 dp), **haptique** `hapticEnabled`, **garder en plein écran** `autoHideFullscreen` : stockés dans `Prefs`, appliqués sans redémarrer le service (`IslandService.applyStyleChanged()`), aperçu direct dans Réglages (`StylePreview`).
- **Carte notification automatique** : `IslandNotificationsListener` construit des `ActiveNotification` (appli, titre, texte, icône, actions `Notification.Action`, `PendingIntent`) ; `Repository.updateActiveNotifications(list, newEvent)` incrémente `newNotificationToken` pour une nouvelle clé (hors package, hors ongoing/group summary) ; `IslandService.maybeAutoPop()` étire `NOTIFICATION` ~4 s puis replie. `IslandState.NOTIFICATION` ajouté.
- **Haptique** : `View.performHapticFeedback(CLOCK_TICK)` puis repli `Vibrator.vibrate(VibrationEffect.createOneShot(14/70 ms ou 10/45 ms))` ; permission `VIBRATE` ajoutée.
- **Plein écran** : `WindowProbe.fullscreenLikely` = aucune fenêtre `TYPE_SYSTEM` de barre d'état listée **et** fenêtre `TYPE_APPLICATION` couvrant ≥ 92 % de l'écran ; événements `TYPE_WINDOWS_CHANGED` (ajouté dans `island_accessibility_service.xml`) + `TYPE_WINDOW_STATE_CHANGED` → `IslandService.onWindowsChanged()` (anti-rebond 350 ms) → `autoHiddenFullscreen` ; option pour garder l'île ; masquage manuel via l'action de notification existante.
- **Diagnostic** :
  - `DisplayProof` : `maskLayer`, `maskAboveStatusBar` (`maskAboveStatusBar()` : `maskLayer > statusBarLayer` uniquement si le masque est posé et les deux couches mesurées, sinon `null` = « non vérifié »), `singleIconRow` (`singleIconRowVerdict()` : jamais « OUI » sans masque mesuré au-dessus), `fullscreenDetected`.
  - Module `MaskModule` (« Masque barre d'état (au-dessus de la barre réelle) ») non critique : OK seulement si couche masque > couche barre mesurées ; sinon non vérifié / ÉCHEC.
  - Le masque est marqué `importantForAccessibility = YES` pour que sa fenêtre soit listée par `AccessibilityWindowInfo` ; sur émulateur AOSP, elle ne l'était pas malgré cela → ligne « non vérifié » (honnête), à confirmer sur RedMagic.
  - `policy_control` : inchangé, toujours KO quand la ROM l'ignore.

### Nouvelles API utilisées (v1.1.0)

| Usage | API | API min | Repli |
|---|---|---|---|
| Masque opaque | `PixelFormat.OPAQUE`, `View` `#000000`, `FLAG_NOT_TOUCHABLE`, `importantForAccessibility` | 1 | Pas de masque sans service d'accessibilité |
| Thème Verre | `RuntimeShader` (AGSL `GlassShader.kt`, uniformes `center/halfSize/radius/sheen/grain/band/refract`), `RenderEffect.createRuntimeShaderEffect` | 33 | Canvas opaque du thème Verre |
| Haptique | `HapticFeedbackConstants.CLOCK_TICK`, `Vibrator`, `VibrationEffect.createOneShot` | 30 (`VibrationEffect`) | `performHapticFeedback` seul / rien |
| Notification | `Notification.extras` (titre, texte, `EXTRA_MESSAGES`), `Notification.actions`, `PendingIntent.send()` | 18 | Carte avec titre/appli/icône seulement |
| Plein écran | `AccessibilityEvent.TYPE_WINDOWS_CHANGED`, `TYPE_WINDOW_STATE_CHANGED`, `AccessibilityWindowInfo.TYPE_SYSTEM/TYPE_APPLICATION`, `WindowInsets.Type.statusBars()` | 21 | Pas de masquage auto (île gardée) |
| Diagnostic couches | `AccessibilityWindowInfo.getLayer()`, `getBoundsInScreen()`, `getTitle()` | 21 | « non vérifié » |
| Préférences | `SharedPreferences` : `theme`, `arrangement`, `island_size`, `rim_dp`, `haptic`, `auto_hide_fullscreen`, `demo_mode` | 1 | Valeurs par défaut (Noir Apple, Barre intégrée, Normale, 1,1 dp, haptique oui, plein écran auto) |

### Tests et limites (v1.1.0)

- `./gradlew testDebugUnitTest` : **47 tests OK** — `StyleLayoutTest` (7 : cibles de tap, resserrement, marges, couches masque, verdict rangée unique), `IslandScreenshotTest` réécrit (27 captures + contrôle que le corps de la capsule reste opaque sur fond blanc pur pour les 3 thèmes × 4 états), `DisplayPolicyTest` (18), `AlertPolicyTest` (7), `FormatTest` (7), `RepositoryAlertTest` (4).
- `lintDebug` : 0 erreur ; `assembleRelease` : APK signé, **versionCode 5 / versionName 1.1.0**, signature `f497bdae…a36402` (`aapt2 dump badging` vérifié).
- **Émulateur AOSP Android 16** (image `android-35;default;x86_64`, 1216×2688 @ 520 dpi) : service d'accessibilité + overlay lancés, capsule repliée, carte média et carte notification réelles correctes, aucune rangée fantôme, contenu d'appli non lisible à travers, texte tronqué proprement. Limites constatées : barre d'état AOSP 136 px (le masque s'adapte), couche du masque non listée par l'accessibilité de l'émulateur → diagnostic « non vérifié », shader AGSL non contrôlé visuellement (rendu logiciel), pas de test du plein écran ni du haptique réel.
- **Pas testé sur le vrai RedMagic 11 Pro** : rendu GPU du thème Verre, ordre exact des couches sur REDMAGICOS (masque > barre > applis), hauteur réelle 107 px (lue dynamiquement), détection plein écran RedMagic, haptique, gestes deux îles au doigt.

### Vérifications à faire sur le téléphone (v1.1.0)

1. Capsule repliée sur une appli claire avec texte blanc et sur l'écran d'accueil : capsule noire opaque, une seule rangée d'icônes (heure + batterie de l'appli), aucune icône fantôme autour/derrière/à travers.
2. Carte média sur appli claire : plus de texte d'appli lisible à travers, plus de frange jaune/cyan, titres longs avec « … ».
3. Réglages → Apparence et disposition : essayer Noir Apple / Verre / Néon, les 4 arrangements, Petite/Normale/Grande, liseré, haptique, garder en plein écran ; l'aperçu direct change tout de suite ; quitter/réouvrir l'appli : choix mémorisés.
4. Deux îles : glisser horizontalement sur l'île pour échanger pilule et cercle.
5. Envoyer une notification réelle : l'île s'étire seule ~4 s puis se replie.
6. Ouvrir un jeu/vidéo en plein écran : l'île se masque (option activée), puis revient.
7. Diagnostic → Preuve d'affichage : lignes « Masque barre d'état (couche) » et « Une seule rangée d'icônes » ; envoyer les lignes « Fenêtres vues (accessibilité) » à Freebuff si le masque est marqué « non vérifié ».

## Correctif v1.0.3 — causes réelles après le test de la v1.0.2

### Ce que montrait le test réel (vidéo + capture `preuve-diagnostic.jpg`)

- Interrupteur allumé 7 s : écran entier flou et pixellisé, barre d'état normale visible (11:33, 144Hz, icônes), aucun masque, aucune capsule. Extinction : écran net immédiatement.
- Preuve d'affichage : `Type : aucune`, `isAttachedToWindow : non`, `isShown : non`, `windowVisibility : GONE (8)`, `dernière erreur addView : aucune`, `Barre d'état réellement visible : OUI (fenêtres d'accessibilité (4))`, `Couches : île 3 / barre 1`, `Fenêtres vues : #4 'RedMagicIsland' 409x162@0 L=3 ; #3 'Navigation bar' 390x65@2623 L=2 ; #3 '' 1216x107@0 L=1 ; #1 'Red Magic Island' 1216x2688@0 L=0`, `Placement : île désactivée (aucune fenêtre)`.
- 409×162 px = 126×50 dp (île repliée 110×34 dp + marge 8 dp) : la fenêtre de l'île était bien là, à la bonne taille et à la bonne place, mais ne dessinait rien.

### Causes et corrections

| Point | Cause réelle | Correction v1.0.3 |
|---|---|---|
| Île invisible | `IslandView.ensureShader()` appelait `RenderEffect.createRuntimeShaderEffect(rs, "content")` **avant** tout `setFloatUniform` ; Android copie les uniformes à la création de l'effet. Un `setFloatUniform` ultérieur ne modifie pas l'effet déjà posé. Uniformes restés à 0 : `band = 0`, `shadow = 0` → branche ombre, `smoothstep(0, 0, ds)` = 0 → alpha 0 partout (sortie transparente). | `applyGlassEffect()` pose les uniformes puis **recrée et réinstalle** le `RenderEffect` (cache `lastGlassUniforms` pour éviter les recréations inutiles). Appelé dans `onDraw`, `onSizeChanged`, `applyExpansion` (fin), `sheenProp`, `refreshData`, `refreshGlassEffect`. AGSL durci (`max(band, 1.0)`, `max(shadow, 0.001)`, `max(q, float2(0.0))`, hash `p + float2(45.32, 45.32)`). |
| Flou plein écran | `syncIslandBlur()` posait `FLAG_BLUR_BEHIND` + `blurBehindRadius` sur la fenêtre de l'île. Doc Android : « Blur behind blurs the whole screen behind the window ». Sur REDMAGICOS, flou global. | Suppression totale : `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `syncIslandBlur`, `blurListener`, `isBlurEnabled` retirés. `IslandView.blurEnabled = false` par défaut, `onIslandGeometry` ignore le rayon. `overlayFlags()` sans flou. Module `flou` : « disponible (non utilisé : verre dessiné par l'AGSL) ». |
| Masque absent | `statusBarVisibleForMask()` renvoyait `false` si la sonde ne voyait pas la barre et que `statusBarVisibleHint` était `false` (un `Service` peut recevoir 0 inset ; liste de fenêtres vide au départ). `updateMetrics` mettait aussi `statusBarVisibleHint = false` sur la seule valeur des insets. | Masque ajouté en mode accessibilité dès que `statusBarHeightPx > 0`, sans la sonde. `statusBarVisibleHint` ne passe à `true` que sur preuve positive (`> 0`). `StatusBarMaskView` : trou arrondi `clipOutPath` (`holeRadius = 17 dp`), marge 8 dp. |
| Preuve incohérente | `cleanupPartialWindows()` appelait `removeView` (asynchrone : `ViewRootImpl.die(false)` diffère MSG_DIE), remettait `view`/`islandParams` à `null`, puis `updateDisplayProof()` lisait la sonde avant le retrait effectif. `refreshDisplayProofNow()` faisait `instance ?: return` : service arrêté → preuve figée. | `removeWindowSafely()` : `removeViewImmediate` (synchrone) puis repli `removeView`, toujours avec le `WindowManager` créateur ; échec → `formatRemovalError` (raison + 5 frames) dans `IslandService.lastRemoveError`, vue dans `pendingRemovals` avec nouvel essai à 900 ms. `computeDisplayVerdict` : `islandSeenByAccessibility` + `lastRemoveError`, jamais « aucune fenêtre » si la sonde voit `RedMagicIsland`. `DisplayProof` : lignes « Fenêtre d'île vue (accessibilité) » et « Dernier échec de retrait ». `refreshDisplayProofNow()` : `buildStoppedProof()` si service arrêté. `updateDisplayProof()` : revérification à 350 ms (2 max) si `view == null` et sonde voit l'île. Modules `overlay_attache`/`accessibilite` honnêtes. |
| Journal | Aucun journal des opérations de fenêtre. | `service/OverlayLog.kt`, tag logcat `RedMagicIsland` : `addView`, `updateViewLayout`, `removeView`/`removeViewImmediate` avec titre, type, hôte, `WindowManager` (classe@identité), taille/position/flags ; `showOverlay`, `attemptAddWindows`, `hideOverlay`, `dropAccessibilityWindows`, `handleAccessibilityChanged`, `onCreate`/`onDestroy`. |

### Tests et limites

- 37 tests JUnit OK (18 `DisplayPolicyTest`, dont 4 nouveaux), `lintDebug` 0 erreur, `assembleRelease` signé (même clé `f497bdae…a36402`, versionCode 4 / 1.0.3).
- **Non testé sur le RedMagic 11 Pro** : le shader AGSL réel, l'absence de flou, le masque et l'ordre des couches restent à vérifier sur le téléphone (voir les étapes ci-dessous).

### Étapes de vérification sur le téléphone de Hugo (v1.0.3)

1. `adb install -r -d red-magic-island-1.0.3.apk` (même package, même clé : réglages et service d'accessibilité conservés).
2. Dans un terminal PC : `adb logcat -c` puis `adb logcat -s RedMagicIsland`.
3. Allumer « Afficher l'île » : attendu capsule de verre seule en haut au centre, barre d'état recouverte (masque noir, trou arrondi sous la capsule), écran net partout ailleurs.
4. Journal attendu : `showOverlay : plan=[ACCESSIBILITY, APPLICATION] …`, `addView 'RedMagicIslandMask' type=TYPE_ACCESSIBILITY_OVERLAY hôte=AccessibilityService wm=…`, `addView 'RedMagicIslandOutside' …`, `addView 'RedMagicIsland' …`, `attemptAddWindows OK`.
5. Diagnostic → Preuve d'affichage : `Type = TYPE_ACCESSIBILITY_OVERLAY (accessibilité)`, attachée oui, `isShown` oui, `VISIBLE (0)`, `Dernier échec de retrait = aucun`, `Fenêtre d'île vue (accessibilité) = OUI (couche N)`, couche île > couche barre, placement « au-dessus de la barre d'état … masque noir ».
6. Couper l'interrupteur : `removeViewImmediate 'RedMagicIsland' OK`, `'RedMagicIslandOutside' OK`, `'RedMagicIslandMask' OK` ; la preuve dit « île désactivée (aucune fenêtre) » et `Fenêtre d'île vue (accessibilité) = non`.
7. `adb shell dumpsys window windows | findstr /i "RedMagicIsland StatusBar"` (Windows) : une seule série de fenêtres `RedMagicIsland*` quand l'île est allumée (type 2032, `mToken` non nul), aucune après extinction.

## Correctif v1.0.2 — cause réelle après le test de la v1.0.1

### Ce que montrait la vidéo de Hugo (v1.0.1)

- Service d'accessibilité connecté, toutes les autorisations accordées.
- Preuve d'affichage : type aucune, fenêtre non attachée, `windowVisibility = GONE (8)`,
  dernière erreur `TYPE_ACCESSIBILITY_OVERLAY refusé : BadTokenException (Unable to add window -- token null is not valid; is your activity running?)`, aucune fenêtre (ni accessibilité, ni repli).
- L'interrupteur « Afficher l'île » retombait sur désactivé après l'échec ; l'écran entier devenait flou et pixelisé quelques secondes.
- Le module « Fenêtre de l'île affichée » restait vert (preuve périmée) alors qu'aucune vue n'existait.

### Cause réelle

`IslandService` ajoutait les fenêtres avec `getSystemService(WindowManager::class.java)` pris dans **IslandService**, un service
avant-plan ordinaire, puis appelait `addView` avec `TYPE_ACCESSIBILITY_OVERLAY`. Android n'accorde ce type de fenêtre qu'au
`WindowManager` obtenu depuis le **service d'accessibilité lui-même** : `AccessibilityService.getSystemService(WINDOW_SERVICE)`
attache à ce WindowManager le jeton d'accessibilité (`mWindowToken`). Le WindowManager d'IslandService a un jeton nul →
`BadTokenException: token null is not valid` sur le tout premier `addView` (le masque). Ensuite `IslandService` n'ajoutait rien
d'autre : pas de repli visible. `IslandAccessibilityService` ne faisait qu'informer (`connected`, `probeWindows`).

### Correction

| Point | Détail |
|---|---|
| Hôte des fenêtres (`service/OverlayHost.kt`) | `OverlayHost(context, wm, type)` : couple Context + WindowManager qui crée, met à jour et retire les fenêtres. En mode accessibilité : `IslandAccessibilityService.host()` renvoie **le Context ET le WindowManager du service d'accessibilité** (obtenu dans `onServiceConnected` par `getSystemService(WindowManager::class.java)` sur le service). En repli : `OverlayHost(this, appWm, APPLICATION)` depuis IslandService. |
| Un seul code de fenêtres | `IslandService.resolveHost(type)` choisit l'hôte ; `attemptAddWindows(type, host)` crée **toutes** les vues avec `host.context` (`StatusBarMaskView(ctx)`, `View(ctx)`, `IslandView(ctx)`) et fait `host.wm.addView`, `updateViewLayout` et `removeView`. `onIslandGeometry`, `updateMaskWindow`, `setOutsideActive`, `cleanupPartialWindows` et `removeOutsideWindow` passent tous par `winWm` (le WindowManager qui a créé les fenêtres), jamais par le WindowManager d'IslandService en mode accessibilité. |
| Déconnexion de l'accessibilité | `IslandAccessibilityService.onUnbind` / `onDestroy` appellent `IslandService.onAccessibilityDisconnecting()` **avant** de libérer le jeton : `dropAccessibilityWindows()` retire les fenêtres avec le WindowManager d'accessibilité, puis `onAccessibilityChanged()` reconstruit l'île en repli `TYPE_APPLICATION_OVERLAY`. |
| Repli garanti | `core/DisplayPolicy.kt` : `planWindowTypes(accessibilityConnected, canDrawOverlays)` renvoie `[ACCESSIBILITY, APPLICATION]` (ou un seul type, ou vide) ; `runOverlayPlan` exécute chaque tentative avec l'hôte correspondant, nettoie les ajouts partiels avec le bon WindowManager et passe au type suivant. Si les deux échouent, l'erreur est conservée pour la Preuve d'affichage et `retryRunnable` réessaie toutes les 2,5 s tant que l'interrupteur est allumé. |
| Interrupteur | `Prefs.islandEnabled` n'est modifié que par le commutateur de Hugo (jamais par le service), est écrit avec `commit()`. Dans `HomeTab`, `enabled` n'est plus recréé à chaque `refresh` : une `LaunchedEffect(refresh)` relit `Prefs.islandEnabled`. Un échec d'affichage ne coupe plus l'interrupteur. |
| Flou | `FLAG_BLUR_BEHIND` n'est plus dans `overlayFlags()` : il n'est jamais posé sur le masque ni sur la fenêtre de tap extérieur (qui devient plein écran). `syncIslandBlur(v, p)` l'ajoute uniquement sur la fenêtre de l'île **après attachement réel**, si sa taille reste celle d'une île (largeur ≤ écran, hauteur ≤ 140 dp), et le retire avant tout retrait. `onIslandGeometry` n'ajuste le rayon que si le flou est actif. |
| Diagnostic honnête | `computeDisplayVerdict` : `windowLive` = vue existante + `isAttachedToWindow` + `isShown` + `windowVisibility == VISIBLE` ; `aboveStatusBar` = `true/false` seulement si `windowLive` ET que les deux couches lues par `AccessibilityWindowInfo.getLayer()` sont connues (en type accessibilité, hors repli vérifié), sinon `null` (« non vérifié »). Le placement ne dit plus « au-dessus » sans mesure. `OverlayAttachedModule` exige en plus l'état **live** de la vue (`IslandService.isIslandWindowVisibleNow()`). `updateDisplayProof()` rappelle `Repository.runDiagnostics()` : plus de module vert périmé. Une ligne « Fenêtres vues (accessibilité) » montre la liste brute lue par le service. |
| Tests | `DisplayPolicyTest` (14 tests) : plan accessibilité → repli, hôtes distincts, `BadTokenException` sur l'accessibilité → repli sur le WindowManager d'IslandService, hôte absent, échec total, fenêtre absente/invisible/jamais « live », « au-dessus » seulement avec couches mesurées, repli classique décrit « sous la barre d'état ». Les 19 tests existants passent toujours. |

### Étapes de vérification sur le téléphone de Hugo (v1.0.2)

1. `adb install -r -d red-magic-island-1.0.2.apk` (même package, même clé : les réglages et le service d'accessibilité restent en place).
2. Ouvrir l'appli, laisser « Afficher l'île » allumé. Si l'interrupteur est éteint, le rallumer : il ne doit plus retomber.
3. Diagnostic → **Preuve d'affichage** (rafraîchie à l'ouverture de l'onglet). Attendu si l'accessibilité est accordée :
   - `Type de fenêtre` = `TYPE_ACCESSIBILITY_OVERLAY (accessibilité)` ;
   - `Fenêtre attachée (isAttachedToWindow)` = oui, `Visible (isShown)` = oui, `windowVisibility` = `VISIBLE (0)` ;
   - `Dernière erreur addView` = aucune ;
   - `Couches (accessibilité)` : île 31 / barre d'état 18 (ou valeurs voisines), `Au-dessus de la barre d'état` = OUI ;
   - `Placement retenu` = « au-dessus de la barre d'état (accessibilité, couche 31 > couche barre 18) — barre réelle recouverte par un masque noir ».
4. Si l'accessibilité échoue malgré tout, attendu en repli : `Type de fenêtre` = `TYPE_APPLICATION_OVERLAY (classique)`, attachée oui, `isShown` oui, `Dernière erreur addView` = l'erreur d'accessibilité, `Placement retenu` = « sous la barre d'état (repli visible, pas par-dessus) », et l'île visible **sous** la barre d'état.
5. Module « Fenêtre de l'île affichée » : OK **uniquement** si la vue est réellement attachée et visible ; sinon KO (jamais vert sans fenêtre).

### Commandes adb de vérification (PC, téléphone branché)

```bat
rem CMD (Windows)
adb shell dumpsys window windows | findstr /i "RedMagicIsland StatusBar"
```

```powershell
# PowerShell
adb shell dumpsys window windows | Select-String -Pattern "RedMagicIsland|StatusBar"
```

```bash
# macOS / Linux
adb shell dumpsys window windows | grep -iE "RedMagicIsland|StatusBar"
```

Autres contrôles utiles :

```bash
adb shell settings get global policy_control
adb shell dumpsys window displays | findstr /i "mCurrentFocus"
adb shell settings get secure enabled_accessibility_services
adb shell settings get secure accessibility_enabled
adb shell appops get com.hugo.redmagicisland SYSTEM_ALERT_WINDOW
```

À lire dans `dumpsys window windows` :
- une fenêtre `RedMagicIsland` de type **2032** (`TYPE_ACCESSIBILITY_OVERLAY`) avec un `mToken=...` non nul et `isVisible=true` (et `RedMagicIslandMask`, `RedMagicIslandOutside` du même type) → l'île est ajoutée par le service d'accessibilité ;
- en repli : `RedMagicIsland` de type **2038** (`TYPE_APPLICATION_OVERLAY`) sous la barre d'état ;
- la fenêtre `StatusBar` (couche ~18) et la position `mFrame` de `RedMagicIsland` permettent de confirmer l'ordre et le placement.

## Historique — constat v1.0.0 et correctif v1.0.1

### 1. L'île était invisible : z-order sous la barre d'état

- En v1.0.0, l'île était une fenêtre **`TYPE_APPLICATION_OVERLAY`**. La documentation Android est explicite : ce type est affiché au-dessus des activités mais **sous les fenêtres système critiques comme la barre d'état ou le clavier**.
- L'île était positionnée dans la zone de la barre d'état (`topY` calculé depuis `WindowInsets.Type.statusBars()`), donc **entièrement recouverte** par la vraie barre d'état RedMagic.
- Le mode immersif écrivait `Settings.Global "policy_control" = "immersive.status=*"`. Sur **REDMAGICOS11.5.9MR1_EA**, SystemUI l'ignore : la barre d'état reste visible sur toutes les captures de Hugo. La v1.0.0 lisait seulement cette valeur et affichait « Mode immersif OK — appliqué » à tort.
- Le diagnostic « Fenêtre de l'île attachée OK » venait de `wm.addView` qui ne lève pas d'exception : la fenêtre existait, mais était cachée derrière la barre d'état.
- Le shader AGSL et le repli verre dessiné ne sont pas en cause : la vue était dessinée, simplement masquée par la barre d'état.

### 2. Solution retenue

| Élément | Détail |
|---|---|
| Service d'accessibilité | `service/IslandAccessibilityService.kt`, déclaré dans le manifeste avec `BIND_ACCESSIBILITY_SERVICE`, config `res/xml/island_accessibility_service.xml` (`flagRetrieveInteractiveWindows`, `canRetrieveWindowContent`). `onAccessibilityEvent` est vide : aucun texte lu, aucune action sur les autres applis. |
| Type de fenêtre | **`TYPE_ACCESSIBILITY_OVERLAY`** (couche 31 dans `WindowManagerPolicy.getWindowLayerFromTypeLw`, au-dessus de la barre d'état ~18 et de la barre de navigation 24). Ajouté par `IslandService` **avec le Context et le WindowManager d'`IslandAccessibilityService`** (v1.0.2) : c'est ce WindowManager qui porte le jeton d'accessibilité (`mWindowToken`) ; celui d'IslandService donne `BadTokenException: token null is not valid`. L'app-op `OP_CREATE_ACCESSIBILITY_OVERLAY` est accordée par le système quand le service est connecté. |
| Barre d'état masquée visuellement | `overlay/StatusBarMaskView.kt` : fenêtre `TYPE_ACCESSIBILITY_OVERLAY` plein largeur, hauteur = barre d'état, `FLAG_NOT_TOUCHABLE` (le volet de notifications s'ouvre toujours en glissant du haut), fond noir avec un **trou transparent** (`clipOutRect`) exactement sous la fenêtre de l'île : le verre et le flou voient l'appli en dessous. Ajoutée seulement si la barre d'état est réellement visible (ou non prouvée cachée). |
| Repli automatique | Si `TYPE_ACCESSIBILITY_OVERLAY` est refusé (`wm.addView` lève une exception) → `TYPE_APPLICATION_OVERLAY`. Si la vérification par fenêtres réelles montre `couche île ≤ couche barre d'état` alors que la barre est visible → `forceBelowStatusBar = true`, fenêtre recréée et positionnée **juste sous la barre d'état** (`topY = hauteur barre + 4 dp`). L'île reste visible, jamais cachée derrière. |
| Preuve d'affichage | `DisplayProof` (`core/Models.kt`) + `IslandService.updateDisplayProof()`, affichée dans Diagnostic : type de fenêtre, service d'accessibilité connecté, `view.isAttachedToWindow`, `view.isShown`, `view.windowVisibility`, taille/position, dernière erreur `addView`, `policy_control` brut, barre d'état réellement visible (fenêtres lues par le service d'accessibilité, sinon insets de la fenêtre), couche de l'île vs couche de la barre d'état (`AccessibilityWindowInfo.getLayer()`, titre de fenêtre `RedMagicIsland`), au-dessus de la barre (oui/non/non vérifié), placement retenu. |
| Mode immersif | `ImmersiveModule` ne renvoie `Ok` que si le service d'accessibilité prouve qu'aucune fenêtre de barre d'état n'est visible. Sur REDMAGICOS : `ModuleState.Ko` (optionnel, orange) « policy_control=immersive.status=* écrit mais ignoré par REDMAGICOS : barre d'état toujours visible ». Le module `accessibilite` dit si le service est connecté ou si l'appli est en repli sous la barre d'état. |

### 3. Alerte de compatibilité : plus de faux positifs

- `data/AlertPolicy.kt` : `computeBroken(outcomes, wasEverOk, allowAlerts)` + `NEVER_ALERT_IDS = {"service", "overlay_attache"}`.
- `ServiceModule` et `OverlayAttachedModule` ont `critical = false` **et** sont exclus par principe de la liste des modules cassés (ceinture et bretelles).
- `allowAlerts = Prefs.islandEnabled && !Prefs.demoMode` : aucune alerte quand l'île est désactivée par Hugo ou en mode démo.
- Une vraie panne reste détectée : un module critique (`overlay`, `acces_notifications`, `listener`, `sdk`, `notifications`, `medias`, `heure`, `frequence`, `batterie`, `bluetooth`, `alarme`, `mode_son`, `vitesse_reseau`, `wifi`, `signal`) qui avait déjà fonctionné (`Prefs.wasEverOk`) et échoue maintenant entre dans `Repository.broken`, déclenche le bandeau et la notification (canal `island_alert`, id 1002).
- Quand la liste redevient vide (tout remarche, île désactivée ou mode démo) : `Repository.broken` est vidé, `Prefs.lastAlertHash` effacé, la notification id 1002 est annulée (`NotificationManagerCompat.cancel` + `onAlertCleared`), le bandeau disparaît.

### 4. Service et interrupteur « Afficher l'île »

- L'interrupteur reflète `Prefs.islandEnabled` (l'intention de Hugo), plus `isRunning`.
- Si le service est mort alors que l'interrupteur est allumé : l'Accueil affiche « Démarrage… relance du service » et relance `IslandService.start` toutes les 1,5 s tant que l'écran Accueil est ouvert ; `MainActivity.onResume` relance aussi ; `BootReceiver` relance sur `BOOT_COMPLETED` et `MY_PACKAGE_REPLACED` (si overlay OU accessibilité activé) ; `START_STICKY` demandé au système.
- `IslandService.onStartCommand` ne force plus `Prefs.islandEnabled = true` : si l'interrupteur est éteint, le service s'arrête au lieu de se rallumer.
- Le service d'accessibilité qui se connecte/déconnecte pendant que l'île tourne prévient `IslandService.onAccessibilityChanged()` : les fenêtres sont recréées avec le bon type (accessibilité ou repli), sans redémarrer l'appli.

### 5. Étapes exactes sur le téléphone de Hugo (v1.0.2)

1. Mettre à jour sans perdre les réglages (même package, même clé) :
   `adb install -r -d red-magic-island-1.0.2.apk` (ou télécharger l'APK de la release `v1.0.2`).
2. Activer le service d'accessibilité :
   - Paramètres → Accessibilité → **Red Magic Island** → activer ;
   - si le commutateur est grisé (« paramètre restreint ») : Paramètres → Applications → **Red Magic Island** → ⋮ → **Autoriser les paramètres restreints**, puis revenir activer ;
   - ou par adb une fois :
     ```bash
     adb shell appops set com.hugo.redmagicisland ACCESS_RESTRICTED_SETTINGS allow
     adb shell settings put secure enabled_accessibility_services com.hugo.redmagicisland/com.hugo.redmagicisland.service.IslandAccessibilityService
     adb shell settings put secure accessibility_enabled 1
     ```
     (la 2e commande remplace la liste ; ne pas l'utiliser si un autre service d'accessibilité est en usage).
3. Ouvrir l'appli, laisser « Afficher l'île » allumé (ou le rallumer : `Prefs.islandEnabled`).
4. Diagnostic → **Preuve d'affichage** : attendu `TYPE_ACCESSIBILITY_OVERLAY`, attachée oui, `isShown` oui, barre d'état réellement visible OUI (recouverte par le masque), couche île > couche barre d'état, placement « au-dessus de la barre d'état (accessibilité) — barre réelle recouverte par un masque noir ».
5. Si et seulement si la preuve montre autre chose (par exemple « sous la barre d'état (repli visible) » ou un `addView` refusé), envoyer ces lignes à Freebuff.

## API utilisées, données affichées et replis

| Module (id) | Classe / méthode | API min | Donnée affichée | Repli si indisponible |
|---|---|---|---|---|
| Heure (`heure`) | `java.util.Calendar.get(HOUR_OF_DAY, MINUTE)` | 1 | « 22:48 » | Bloc absent |
| Fréquence (`frequence`) | `DisplayManager.getDisplay()`, `Display.getMode().refreshRate` | 23 | « 144Hz » | Bloc absent |
| Batterie (`batterie`) | `BatteryManager.getIntProperty(BATTERY_PROPERTY_CAPACITY / _STATUS)` puis intent collant `ACTION_BATTERY_CHANGED` | 21 / 1 | « 23 » + icône, vert si charge | Bloc absent |
| Bluetooth (`bluetooth`) | `Settings.Global.BLUETOOTH_ON` puis `BluetoothAdapter.isEnabled()` (BLUETOOTH_CONNECT) | 1 / 31 | Icône Bluetooth | Icône absente |
| Alarme (`alarme`) | `AlarmManager.getNextAlarmClock()` | 21 | Icône alarme | Icône absente |
| Mode son (`mode_son`) | `AudioManager.getRingerMode()` | 1 | Icône volume / vibreur / silencieux | Icône absente |
| Vitesse réseau (`vitesse_reseau`) | `TrafficStats.getTotalRxBytes()` + `getTotalTxBytes()`, delta / seconde | 8 | « 83.4 KB/s » | Bloc absent. Repli prévu : `NetworkStatsManager` (PACKAGE_USAGE_STATS, non implémenté) |
| Wi-Fi (`wifi`) | `ConnectivityManager.getNetworkCapabilities()` + `TRANSPORT_WIFI` | 23 | Icône Wi-Fi | Icône absente |
| Signal (`signal`) | `TelephonyManager.getSignalStrength()` (READ_PHONE_STATE), niveau ramené sur 4 barres | 28 / 31 | 4 barres | Bloc absent (permission refusée, pas de SIM) |
| Notifications (`notifications`) | `NotificationListenerService.getActiveNotifications()`, `StatusBarNotification.notification`, `Notification.smallIcon.loadDrawable()`, repli `PackageManager.getResourcesForApplication().getDrawable(icon)` | 18 | Jusqu'à 3 icônes monochromes + « +N » | Pas d'icônes, le reste continue |
| Médias (`medias`) | `MediaSessionManager.getActiveSessions()`, `addOnActiveSessionsChangedListener()`, `MediaController.metadata`, `playbackState`, `transportControls` | 21 | Carte now playing | Carte indisponible, barre d'état toujours là |
| Niveau SDK (`sdk`) | `Build.VERSION.SDK_INT` | 1 | Diagnostic | — |
| Overlay (`overlay`) | `Settings.canDrawOverlays()` | 23 | Diagnostic / autorisation | Repli sous la barre d'état |
| Service vivant (`service`) | `IslandService.isRunning` — **module d'état, non critique, jamais d'alerte** | 1 | Diagnostic | — |
| Fenêtre affichée (`overlay_attache`) | `DisplayProof` : `view.isAttachedToWindow`, `view.isShown`, `view.windowVisibility`, `lastError` — **module d'état, non critique, jamais d'alerte** | 1 | Diagnostic | — |
| Service d'accessibilité (`accessibilite`) | `Settings.Secure ENABLED_ACCESSIBILITY_SERVICES`, `IslandAccessibilityService.connected` | 1 | Diagnostic (optionnel) | Repli `TYPE_APPLICATION_OVERLAY` sous la barre d'état |
| Accès notifications (`acces_notifications`) | `Settings.Secure "enabled_notification_listeners"` | 1 | Diagnostic | — |
| Listener connecté (`listener`) | état de `IslandNotificationsListener.onListenerConnected()` | 18 | Diagnostic | — |
| Flou système (`flou`) | `WindowManager.isCrossWindowBlurEnabled()` (informatif seulement ; plus aucun `FLAG_BLUR_BEHIND` ni `blurBehindRadius` depuis v1.0.3) | 31 | Diagnostic (optionnel) — disponible (non utilisé) | Verre dessiné par l'AGSL (ou Canvas) |
| Shader AGSL (`shader`) | `android.graphics.RuntimeShader`, `RenderEffect.createRuntimeShaderEffect()`, `RuntimeShader.setFloatUniform()` | 33 | Diagnostic (optionnel) | API 31-32 ou shader refusé : rendu Canvas sans réfraction/diffraction |
| Mode immersif (`immersif`) | `Settings.Global "policy_control" = "immersive.status=*"` **+ vérification réelle** (aucune fenêtre de barre d'état visible) | 1 | Diagnostic (optionnel) — KO sur REDMAGICOS | Masque du service d'accessibilité |
| Service de premier plan | `startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`, `FOREGROUND_SERVICE_SPECIAL_USE`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` | 34 (type) | Maintien de l'île | `startForeground` classique sur API 31-33 |
| Fenêtre accessibilité | `AccessibilityService.getSystemService(WindowManager::class.java)` (jeton d'accessibilité) puis `addView/updateViewLayout/removeView`, `TYPE_ACCESSIBILITY_OVERLAY`, app-op `OP_CREATE_ACCESSIBILITY_OVERLAY` | 22 | Île + masque au-dessus de la barre d'état | `TYPE_APPLICATION_OVERLAY` sous la barre d'état (`runOverlayPlan`) |
| Hôte des fenêtres (v1.0.2) | `OverlayHost(context, wm, type)`, `IslandAccessibilityService.host()`, `IslandService.resolveHost()`, `planWindowTypes`, `runOverlayPlan` | 1 | Choix du WindowManager : accessibilité (service d'accessibilité) ou IslandService | Repli automatique sur l'autre hôte |
| Masque barre d'état | `StatusBarMaskView` : rectangle `#000000` opaque (`PixelFormat.OPAQUE`, **aucun trou**), `TYPE_ACCESSIBILITY_OVERLAY`, `FLAG_NOT_TOUCHABLE` ; bande d'icônes dessinée par-dessus (`StatusRowPainter`) | 1 / 31 | Barre d'état recouverte + rangée d'icônes de l'île | Pas de masque en repli (île sous la barre) |
| Sonde des fenêtres | `AccessibilityService.getWindows()`, `AccessibilityWindowInfo.getType()/getLayer()/getTitle()/getBoundsInScreen()`, `flags |= FLAG_RETRIEVE_INTERACTIVE_WINDOWS`, `canRetrieveWindowContent` | 21 | Preuve d'affichage, module immersif | Indices par insets / `windowMetrics` |
| Géométrie | `WindowManager.currentWindowMetrics`, `WindowInsets.Type.statusBars()/displayCutout()`, `getInsets()` / `getInsetsIgnoringVisibility()`, `DisplayManager.registerDisplayListener`, `onConfigurationChanged` | 30 / 31 | Position (au-dessus ou sous la barre), largeur | `resources.displayMetrics` + `status_bar_height` |
| Écran / verrou | `PowerManager.isInteractive`, `KeyguardManager.isKeyguardLocked`, broadcasts `ACTION_SCREEN_OFF/ON/USER_PRESENT` | 1 | Masquage de l'île | — |
| Démarrage | `BootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`) | 1 | Relance de l'île | L'île redémarre à l'ouverture de l'appli |
| Réglages RedMagic | `SystemActions.openRedMagicAutoStart()` : composants `com.zte.heartyservice`, `cn.nubia.security2`, `cn.nubia.securitycenter`, `com.zte.security` | — | Ouvre l'écran de démarrage auto | `ACTION_APPLICATION_SETTINGS` puis `ACTION_APPLICATION_DETAILS_SETTINGS` |
| Accessibilité | `Settings.ACTION_ACCESSIBILITY_SETTINGS`, service `IslandAccessibilityService` | 1 | Ouvre l'écran d'accessibilité | Infos de l'appli |
| Batterie | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` | 23 | Diagnostic | Infos de l'appli |
| Propriétés système | `android.os.SystemProperties.get()` par réflexion | — | Infos téléphone (Diagnostic) | `Build.*` seulement |

## Permissions déclarées

| Permission | Pourquoi | Demandée comment |
|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Poser l'île par-dessus les applis (repli `TYPE_APPLICATION_OVERLAY`) | Écran de réglage dédié (Réglages → section 1) |
| `BIND_ACCESSIBILITY_SERVICE` (sur `IslandAccessibilityService`) | Fenêtres `TYPE_ACCESSIBILITY_OVERLAY` au-dessus de la barre d'état + sonde des fenêtres | Réglages → Accessibilité → Red Magic Island (ou commandes adb ci-dessus) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Service de premier plan `specialUse` | Automatique (pas de dialogue) |
| `POST_NOTIFICATIONS` | Notification persistante + alerte de compatibilité | Bouton dans Réglages → section 5 |
| `RECEIVE_BOOT_COMPLETED` | Relancer l'île au démarrage | Automatique |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Proposer « batterie sans restriction » | Bouton dans Réglages → section 1 |
| `WRITE_SECURE_SETTINGS` | Mode immersif (`policy_control`) — inutile sur REDMAGICOS, conservé | Commande `adb shell pm grant …` une fois |
| `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Wi-Fi | Automatique |
| `BLUETOOTH_CONNECT` | Icône Bluetooth (repli : `Settings.Global.BLUETOOTH_ON`) | Bouton dans Réglages → section 5 |
| `READ_PHONE_STATE` | Barres de signal | Bouton dans Réglages → section 5 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` (sur le service) | Notifications + médias | Écran « Accès aux notifications » |
| `VIBRATE` (v1.1.0) | Retour haptique léger à l'ouverture/fermeture (repli `performHapticFeedback`) | Automatique |

## Alertes de casse

- `Prefs.wasEverOk(id)` mémorise les modules **critiques** (hors `NEVER_ALERT_IDS`) qui ont déjà fonctionné.
- `computeBroken` (`data/AlertPolicy.kt`) ne retient que : `!ok && critical && id !in NEVER_ALERT_IDS && wasEverOk(id)` et seulement si `Prefs.islandEnabled && !Prefs.demoMode`.
- Texte exact de la notification (canal `island_alert`, id 1002) et du bandeau dans l'appli :

> Red Magic Island n'est plus compatible avec la nouvelle mise à jour de ton téléphone. Demande à Freebuff de modifier l'application pour l'adapter.

- Suivi de la liste : « libellé du module : erreur » (ex. « notifications : accès refusé, médias : accès notifications requis »).
- Modules non critiques (`critical = false`) : `service`, `overlay_attache`, `accessibilite`, `flou`, `shader`, `masque`, `immersif`. Leur état n'entre jamais dans l'alerte.
- Quand la liste redevient vide : bandeau retiré (`Repository.broken`), `Prefs.lastAlertHash = null`, notification 1002 annulée.

## Points `FRAGILE-OS:` à vérifier en priorité après une mise à jour

1. `service/IslandService.kt` — `TYPE_ACCESSIBILITY_OVERLAY` accepté et au-dessus de la barre d'état, `removeViewImmediate`, `startForeground` specialUse depuis `BOOT_COMPLETED`, repli `TYPE_APPLICATION_OVERLAY` sous la barre d'état.
2. `service/IslandAccessibilityService.kt` — `getWindows()`, `AccessibilityWindowInfo.getLayer()/getTitle()/getType()`, détection de la fenêtre de barre d'état (TYPE_SYSTEM, bande en haut).
3. `service/IslandNotificationsListener.kt` — `activeNotifications`, `smallIcon.loadDrawable`, `getActiveSessions`, callbacks `MediaController`.
4. `data/Modules.kt` — `getNextAlarmClock`, `getSignalStrength`, `getIntProperty`, `TrafficStats`, `isCrossWindowBlurEnabled`, `policy_control` + sonde réelle.
5. `overlay/GlassShader.kt` + `overlay/IslandView.kt` — `RuntimeShader` / `RenderEffect` (thème Verre uniquement, sans dispersion) : uniformes posés avant `createRuntimeShaderEffect`, effet recréé à chaque changement ; shader refusé → repli Canvas opaque.
6. `overlay/StatusBarMaskView.kt` + `overlay/IslandStyle.kt` — bande d'icônes dessinée sur le masque avec place libre `availSidePx` ; vérifier qu'aucune icône ne chevauche l'île.
7. `service/IslandService.kt` — haptique (`HapticFeedbackConstants`, `VibrationEffect`), auto-pop notification (jeton `newNotificationToken`), plein écran (`autoHiddenFullscreen`, anti-rebond 350 ms), `PendingIntent.send()` des actions de notification.
8. `service/IslandAccessibilityService.kt` — `TYPE_WINDOWS_CHANGED`, détection `fullscreenLikely`, lecture de la couche du masque (`maskLayer`) : non listée sur émulateur AOSP → « non vérifié ».
9. `util/SystemActions.kt` — noms des composants RedMagic pour le démarrage auto.

## Pistes si quelque chose casse

- **`TYPE_ACCESSIBILITY_OVERLAY` refusé ou sous la barre d'état sur une future ROM** : l'appli bascule seule en repli visible sous la barre d'état. Autre piste : `AccessibilityService.attachAccessibilityOverlayToDisplay` (API 34, SurfaceControl) pour une couche encore plus haute (`Accessibility Overlays`, `Integer.MAX_VALUE - 2`).
- **Le volet de notifications recouvre ou est recouvert par le masque** : le masque est `FLAG_NOT_TOUCHABLE`, le volet s'ouvre toujours par glissement depuis le haut. Si une ROM dessine le volet sous le masque, masquer temporairement le masque quand une fenêtre TYPE_SYSTEM plein écran est listée.
- **Flou derrière l'overlay** : ne pas réintroduire `FLAG_BLUR_BEHIND` (flou écran entier sur Android). Le verre AGSL/Canvas suffit ; une capture `MediaProjection` (opt-in) serait la seule alternative si un vrai flou local est exigé.
- **`TrafficStats` renvoie -1** : implémenter `NetworkStatsManager.querySummary` avec `PACKAGE_USAGE_STATS`.
- **`getActiveSessions` restreint** : garder l'accès notifications.
- **Icônes de notifications illisibles** : `Notification.smallIcon` reste l'API de référence ; le repli `getResourcesForApplication().getDrawable(icon)` est déjà en place.
- **Nouveaux noms d'écrans RedMagic** : ajouter les `ComponentName` dans `SystemActions.openRedMagicAutoStart`.
