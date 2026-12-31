# Compatibilité — Red Magic Island 1.0.0

Guide pour Hugo et pour la prochaine IA qui devra adapter l'appli après une mise à jour de RedMagic OS.
Chaque source de donnée est un module isolé (`app/src/main/java/com/hugo/redmagicisland/data/Modules.kt`).
Les points sensibles sont marqués `// FRAGILE-OS:` dans le code (`grep -rn "FRAGILE-OS:" app/src`).

## Versions

| Élément | Valeur |
|---|---|
| Package | `com.hugo.redmagicisland` (stable, ne jamais changer) |
| versionCode / versionName | 1 / 1.0.0 |
| minSdk / compileSdk / targetSdk | 31 / 36 / 36 |
| Kotlin / AGP / Gradle | 2.2.20 / 8.13.2 / 8.14.3 |
| Compose | BOM 2025.12.01, activity-compose 1.11.0, lifecycle-runtime-compose 2.9.4 |
| Keystore | `keystore/red-magic-island.jks`, alias `redmagicisland`, SHA-256 `f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402` |
| Testé sur | Compilation SDK 36, tests unitaires JUnit, rendu JVM Robolectric (SDK 35, graphismes natifs) et lint — **pas sur émulateur (disque insuffisant), pas sur le RedMagic 11 Pro réel** |

### Versions du téléphone de Hugo (à relever dans l'onglet Diagnostic)

Non disponibles depuis le cloud. L'onglet **Diagnostic** de l'appli affiche et permet de recopier ici :

- `Build.DISPLAY`
- `ro.build.display.id`
- `ro.build.version.incremental`
- `ro.build.version.release`, `ro.build.version.sdk`
- `ro.product.model`, `ro.build.fingerprint`

À remplir après la première installation :

```
Build.DISPLAY                 = (à compléter)
ro.build.display.id           = (à compléter)
ro.build.version.incremental  = (à compléter)
ro.build.version.release      = (à compléter, attendu 16)
```

## API utilisées, données affichées et replis

| Module (id) | Classe / méthode | API min | Donnée affichée | Repli si indisponible |
|---|---|---|---|---|
| Heure (`heure`) | `java.util.Calendar.get(HOUR_OF_DAY, MINUTE)` | 1 | « 22:48 » | Bloc absent |
| Fréquence (`frequence`) | `DisplayManager.getDisplay()`, `Display.getMode().refreshRate` | 23 | « 144Hz » | Bloc absent |
| Batterie (`batterie`) | `BatteryManager.getIntProperty(BATTERY_PROPERTY_CAPACITY / _STATUS)` puis intent collant `ACTION_BATTERY_CHANGED` | 21 / 1 | « 23 » + icône, vert si charge | Bloc absent |
| Bluetooth (`bluetooth`) | `Settings.Global.BLUETOOTH_ON` puis `BluetoothAdapter.isEnabled()` (BLUETOOTH_CONNECT) | 1 / 31 | Icône Bluetooth | Icône absente |
| Alarme (`alarme`) | `AlarmManager.getNextAlarmClock()` | 21 | Icône alarme | Icône absente |
| Mode son (`mode_son`) | `AudioManager.getRingerMode()` | 1 | Icône volume / vibreur / silencieux | Icône absente |
| Vitesse réseau (`vitesse_reseau`) | `TrafficStats.getTotalRxBytes()` + `getTotalTxBytes()`, delta / seconde | 8 | « 83.4 KB/s » | Bloc absent. Repli prévu : `NetworkStatsManager` (PACKAGE_USAGE_STATS, non implémenté en 1.0.0) |
| Wi-Fi (`wifi`) | `ConnectivityManager.getNetworkCapabilities()` + `TRANSPORT_WIFI` | 23 | Icône Wi-Fi | Icône absente |
| Signal (`signal`) | `TelephonyManager.getSignalStrength()` (READ_PHONE_STATE), niveau ramené sur 4 barres | 28 / 31 | 4 barres | Bloc absent (permission refusée, pas de SIM) |
| Notifications (`notifications`) | `NotificationListenerService.getActiveNotifications()`, `StatusBarNotification.notification`, `Notification.smallIcon.loadDrawable()`, repli `PackageManager.getResourcesForApplication().getDrawable(icon)` | 18 | Jusqu'à 3 icônes monochromes + « +N » | Pas d'icônes, le reste continue |
| Médias (`medias`) | `MediaSessionManager.getActiveSessions()`, `addOnActiveSessionsChangedListener()`, `MediaController.metadata` (TITLE, ARTIST, DURATION, ALBUM_ART/ART), `playbackState`, `transportControls` (play/pause/skipToNext/skipToPrevious/seekTo) | 21 | Carte now playing | Carte indisponible, barre d'état toujours là |
| Niveau SDK (`sdk`) | `Build.VERSION.SDK_INT` | 1 | Diagnostic | — |
| Overlay (`overlay`) | `Settings.canDrawOverlays()` | 23 | Diagnostic / autorisation | Île non attachée |
| Accès notifications (`acces_notifications`) | `Settings.Secure "enabled_notification_listeners"` | 1 | Diagnostic | — |
| Listener connecté (`listener`) | état de `IslandNotificationsListener.onListenerConnected()` | 18 | Diagnostic | — |
| Service vivant (`service`) | `IslandService.isRunning` | 1 | Diagnostic | — |
| Fenêtre attachée (`overlay_attache`) | `IslandService.overlayAttached` | 1 | Diagnostic | — |
| Flou système (`flou`) | `WindowManager.isCrossWindowBlurEnabled()`, `addCrossWindowBlurEnabledListener()`, `WindowManager.LayoutParams.blurBehindRadius`, `FLAG_BLUR_BEHIND` | 31 | Diagnostic (optionnel) | Verre dessiné : fond plus opaque, dégradés, liserés, reflets, grain |
| Shader AGSL (`shader`) | `android.graphics.RuntimeShader`, `RenderEffect.createRuntimeShaderEffect()`, `RuntimeShader.setFloatUniform()` | 33 | Diagnostic (optionnel) | API 31-32 ou shader refusé : rendu Canvas sans réfraction/diffraction |
| Mode immersif (`immersif`) | `Settings.Global "policy_control" = "immersive.status=*"`, permission `WRITE_SECURE_SETTINGS` | 1 | Diagnostic (optionnel) | Mode « couverture » |
| Service de premier plan | `startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`, `FOREGROUND_SERVICE_SPECIAL_USE`, propriété `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` | 34 (type) | Maintien de l'île | `startForeground` classique sur API 31-33 |
| Fenêtre overlay | `WindowManager.addView/updateViewLayout/removeView`, `TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`, `FLAG_NOT_TOUCH_MODAL`, `FLAG_LAYOUT_IN_SCREEN`, `FLAG_LAYOUT_NO_LIMITS`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` | 26 | L'île | Si refus : Diagnostic « Fenêtre de l'île attachée » KO |
| Géométrie | `WindowManager.currentWindowMetrics`, `WindowInsets.Type.statusBars()/displayCutout()`, `DisplayManager.registerDisplayListener`, `onConfigurationChanged` | 30 / 31 | Position et largeur | `resources.displayMetrics` + `status_bar_height` |
| Écran / verrou | `PowerManager.isInteractive`, `KeyguardManager.isKeyguardLocked`, broadcasts `ACTION_SCREEN_OFF/ON/USER_PRESENT` | 1 | Masquage de l'île | — |
| Démarrage | `BootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`) | 1 | Relance de l'île | L'île redémarre à l'ouverture de l'appli |
| Réglages RedMagic | `SystemActions.openRedMagicAutoStart()` : composants `com.zte.heartyservice`, `cn.nubia.security2`, `cn.nubia.securitycenter`, `com.zte.security` | — | Ouvre l'écran de démarrage auto | `ACTION_APPLICATION_SETTINGS` puis `ACTION_APPLICATION_DETAILS_SETTINGS` |
| Batterie | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` | 23 | Diagnostic | Infos de l'appli |
| Propriétés système | `android.os.SystemProperties.get()` par réflexion | — | Infos téléphone (Diagnostic) | `Build.*` seulement |

## Permissions déclarées

| Permission | Pourquoi | Demandée comment |
|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Poser l'île par-dessus les applis | Écran de réglage dédié (Réglages → section 1) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Service de premier plan `specialUse` | Automatique (pas de dialogue) |
| `POST_NOTIFICATIONS` | Notification persistante + alerte de compatibilité | Bouton dans Réglages → section 4 |
| `RECEIVE_BOOT_COMPLETED` | Relancer l'île au démarrage | Automatique |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Proposer « batterie sans restriction » | Bouton dans Réglages → section 1 |
| `WRITE_SECURE_SETTINGS` | Mode immersif (`policy_control`) | Commande `adb shell pm grant …` une fois |
| `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Wi-Fi | Automatique |
| `BLUETOOTH_CONNECT` | Icône Bluetooth (repli : `Settings.Global.BLUETOOTH_ON`) | Bouton dans Réglages → section 4 |
| `READ_PHONE_STATE` | Barres de signal | Bouton dans Réglages → section 4 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` (sur le service) | Notifications + médias | Écran « Accès aux notifications » |

## Alertes de casse

- `Prefs.wasEverOk(id)` mémorise les modules critiques qui ont déjà fonctionné.
- Si un module critique qui était OK échoue ensuite (`ModuleState.Ko`), il entre dans `Repository.broken`.
- Texte exact de la notification (canal `island_alert`) et du bandeau dans l'appli :

> Red Magic Island n'est plus compatible avec la nouvelle mise à jour de ton téléphone. Demande à Freebuff de modifier l'application pour l'adapter.

- Suivi de la liste : « libellé du module : erreur » (ex. « notifications : accès refusé, médias : accès notifications requis »).
- Les modules `flou`, `shader`, `immersif` sont marqués optionnels (`critical = false`) : leur état n'entre pas dans l'alerte.

## Points `FRAGILE-OS:` à vérifier en priorité après une mise à jour

1. `service/IslandService.kt` — ajout de la fenêtre overlay, `blurBehindRadius`, `startForeground` specialUse depuis `BOOT_COMPLETED`.
2. `service/IslandNotificationsListener.kt` — `activeNotifications`, `smallIcon.loadDrawable`, `getActiveSessions`, callbacks `MediaController`.
3. `data/Modules.kt` — `getNextAlarmClock`, `getSignalStrength`, `getIntProperty`, `TrafficStats`, `isCrossWindowBlurEnabled`, `policy_control`.
4. `overlay/IslandView.kt` — `RuntimeShader` / `RenderEffect` (un shader refusé retombe sur le rendu Canvas).
5. `util/SystemActions.kt` — noms des composants RedMagic pour le démarrage auto.

## Pistes si quelque chose casse

- **Flou derrière l'overlay refusé** : garder le repli verre dessiné, ou ajouter une capture d'arrière-plan `MediaProjection` (opt-in explicite, consentement à chaque session).
- **`TrafficStats` renvoie -1** : implémenter `NetworkStatsManager.querySummary` avec `PACKAGE_USAGE_STATS` (à accorder par « Accès à l'utilisation »).
- **`getActiveSessions` restreint** : `MediaSessionManager.getActiveSessionsForUser` n'est pas accessible aux applis ; garder l'accès notifications.
- **Icônes de notifications illisibles** : `Notification.smallIcon` reste l'API de référence ; le repli `getResourcesForApplication().getDrawable(icon)` est déjà en place.
- **Nouveaux noms d'écrans RedMagic** : ajouter les `ComponentName` dans `SystemActions.openRedMagicAutoStart`.
