# Compatibilité — Red Magic Island 1.0.2

Guide pour Hugo et pour la prochaine IA qui devra adapter l'appli après une mise à jour de RedMagic OS.
Chaque source de donnée est un module isolé (`app/src/main/java/com/hugo/redmagicisland/data/Modules.kt`).
Les points sensibles sont marqués `// FRAGILE-OS:` dans le code (`grep -rn "FRAGILE-OS:" app/src`).

## Versions

| Élément | Valeur |
|---|---|
| Package | `com.hugo.redmagicisland` (stable, ne jamais changer) |
| versionCode / versionName | 3 / 1.0.2 |
| minSdk / compileSdk / targetSdk | 31 / 36 / 36 |
| Kotlin / AGP / Gradle | 2.2.20 / 8.13.2 / 8.14.3 |
| Compose | BOM 2025.12.01, activity-compose 1.11.0, lifecycle-runtime-compose 2.9.4 |
| Keystore | `keystore/red-magic-island.jks`, alias `redmagicisland`, SHA-256 `f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402` |
| Testé sur | Compilation SDK 36, 33 tests unitaires JUnit (dont 14 `DisplayPolicyTest` et 11 anti-fausse-alerte), rendu JVM Robolectric (SDK 35, graphismes natifs) et lint (0 erreur) — **pas sur émulateur (disque insuffisant), pas sur le RedMagic 11 Pro réel** (v1.0.2 : comportement réel de `TYPE_ACCESSIBILITY_OVERLAY` à confirmer via la « Preuve d'affichage ») |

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
| Un seul code de fenêtres | `IslandService.resolveHost(type)` choisit l'hôte ; `attemptAddWindows(type, host)` crée **toutes** les vues avec `host.context` (`StatusBarMaskView(ctx)`, `View(ctx)`, `IslandView(ctx)`) et fait `host.wm.addView`, `updateViewLayout` et `removeView`. `onIslandGeometry`, `syncIslandBlur`, `blurListener`, `updateMaskWindow`, `setOutsideActive`, `cleanupPartialWindows` et `removeOutsideWindow` passent tous par `winWm` (le WindowManager qui a créé les fenêtres), jamais par le WindowManager d'IslandService en mode accessibilité. |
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
| Flou système (`flou`) | `WindowManager.isCrossWindowBlurEnabled()`, `addCrossWindowBlurEnabledListener()`, `blurBehindRadius`, `FLAG_BLUR_BEHIND` | 31 | Diagnostic (optionnel) | Verre dessiné : fond plus opaque, dégradés, liserés, reflets, grain |
| Shader AGSL (`shader`) | `android.graphics.RuntimeShader`, `RenderEffect.createRuntimeShaderEffect()`, `RuntimeShader.setFloatUniform()` | 33 | Diagnostic (optionnel) | API 31-32 ou shader refusé : rendu Canvas sans réfraction/diffraction |
| Mode immersif (`immersif`) | `Settings.Global "policy_control" = "immersive.status=*"` **+ vérification réelle** (aucune fenêtre de barre d'état visible) | 1 | Diagnostic (optionnel) — KO sur REDMAGICOS | Masque du service d'accessibilité |
| Service de premier plan | `startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`, `FOREGROUND_SERVICE_SPECIAL_USE`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` | 34 (type) | Maintien de l'île | `startForeground` classique sur API 31-33 |
| Fenêtre accessibilité | `AccessibilityService.getSystemService(WindowManager::class.java)` (jeton d'accessibilité) puis `addView/updateViewLayout/removeView`, `TYPE_ACCESSIBILITY_OVERLAY`, app-op `OP_CREATE_ACCESSIBILITY_OVERLAY` | 22 | Île + masque au-dessus de la barre d'état | `TYPE_APPLICATION_OVERLAY` sous la barre d'état (`runOverlayPlan`) |
| Hôte des fenêtres (v1.0.2) | `OverlayHost(context, wm, type)`, `IslandAccessibilityService.host()`, `IslandService.resolveHost()`, `planWindowTypes`, `runOverlayPlan` | 1 | Choix du WindowManager : accessibilité (service d'accessibilité) ou IslandService | Repli automatique sur l'autre hôte |
| Masque barre d'état | `StatusBarMaskView` : `Canvas.clipOutRect`, `TYPE_ACCESSIBILITY_OVERLAY`, `FLAG_NOT_TOUCHABLE` | 26 / 31 | Barre d'état recouverte visuellement | Pas de masque en repli |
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

## Alertes de casse

- `Prefs.wasEverOk(id)` mémorise les modules **critiques** (hors `NEVER_ALERT_IDS`) qui ont déjà fonctionné.
- `computeBroken` (`data/AlertPolicy.kt`) ne retient que : `!ok && critical && id !in NEVER_ALERT_IDS && wasEverOk(id)` et seulement si `Prefs.islandEnabled && !Prefs.demoMode`.
- Texte exact de la notification (canal `island_alert`, id 1002) et du bandeau dans l'appli :

> Red Magic Island n'est plus compatible avec la nouvelle mise à jour de ton téléphone. Demande à Freebuff de modifier l'application pour l'adapter.

- Suivi de la liste : « libellé du module : erreur » (ex. « notifications : accès refusé, médias : accès notifications requis »).
- Modules non critiques (`critical = false`) : `service`, `overlay_attache`, `accessibilite`, `flou`, `shader`, `immersif`. Leur état n'entre jamais dans l'alerte.
- Quand la liste redevient vide : bandeau retiré (`Repository.broken`), `Prefs.lastAlertHash = null`, notification 1002 annulée.

## Points `FRAGILE-OS:` à vérifier en priorité après une mise à jour

1. `service/IslandService.kt` — `TYPE_ACCESSIBILITY_OVERLAY` accepté et au-dessus de la barre d'état, `blurBehindRadius`, `startForeground` specialUse depuis `BOOT_COMPLETED`, repli `TYPE_APPLICATION_OVERLAY` sous la barre d'état.
2. `service/IslandAccessibilityService.kt` — `getWindows()`, `AccessibilityWindowInfo.getLayer()/getTitle()/getType()`, détection de la fenêtre de barre d'état (TYPE_SYSTEM, bande en haut).
3. `service/IslandNotificationsListener.kt` — `activeNotifications`, `smallIcon.loadDrawable`, `getActiveSessions`, callbacks `MediaController`.
4. `data/Modules.kt` — `getNextAlarmClock`, `getSignalStrength`, `getIntProperty`, `TrafficStats`, `isCrossWindowBlurEnabled`, `policy_control` + sonde réelle.
5. `overlay/IslandView.kt` — `RuntimeShader` / `RenderEffect` (un shader refusé retombe sur le rendu Canvas).
6. `util/SystemActions.kt` — noms des composants RedMagic pour le démarrage auto.

## Pistes si quelque chose casse

- **`TYPE_ACCESSIBILITY_OVERLAY` refusé ou sous la barre d'état sur une future ROM** : l'appli bascule seule en repli visible sous la barre d'état. Autre piste : `AccessibilityService.attachAccessibilityOverlayToDisplay` (API 34, SurfaceControl) pour une couche encore plus haute (`Accessibility Overlays`, `Integer.MAX_VALUE - 2`).
- **Le volet de notifications recouvre ou est recouvert par le masque** : le masque est `FLAG_NOT_TOUCHABLE`, le volet s'ouvre toujours par glissement depuis le haut. Si une ROM dessine le volet sous le masque, masquer temporairement le masque quand une fenêtre TYPE_SYSTEM plein écran est listée.
- **Flou derrière l'overlay refusé** : garder le repli verre dessiné, ou ajouter une capture d'arrière-plan `MediaProjection` (opt-in explicite).
- **`TrafficStats` renvoie -1** : implémenter `NetworkStatsManager.querySummary` avec `PACKAGE_USAGE_STATS`.
- **`getActiveSessions` restreint** : garder l'accès notifications.
- **Icônes de notifications illisibles** : `Notification.smallIcon` reste l'API de référence ; le repli `getResourcesForApplication().getDrawable(icon)` est déjà en place.
- **Nouveaux noms d'écrans RedMagic** : ajouter les `ComponentName` dans `SystemActions.openRedMagicAutoStart`.
