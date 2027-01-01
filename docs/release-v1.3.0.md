# Red Magic Island v1.3.0 — versionCode 7

Passe de correction après la vidéo test de la v1.2.0 sur le RedMagic 11 Pro (REDMAGICOS11.5.9MR1_EA, Android 16, 1216 × 2688 px, 520 dpi, barre 107 px).
Même package `com.hugo.redmagicisland`, même keystore, même signature (`f497bdae…a36402`) : l'APK s'installe par-dessus la v1.2.0 sans perdre les réglages.

## Les 10 défauts corrigés

### 1. Fenêtre jamais hors écran
- La fenêtre de l'île est posée à **y = 0** (jamais de y négatif, plus de `FLAG_LAYOUT_NO_LIMITS`), à la taille exacte de la forme (+ 8 dp de marge d'ombre), centrée. En repli sous la barre réelle (overlay classique), elle commence à `barre + 4 dp`.
- La pilule est centrée dans la bande noire ; la carte s'ouvre **sous la rangée redessinée** (`cardTop = max(bande − 6 dp, bas rangée + 1 dp)` = 104 px sur RedMagic). Rien n'est coupé, même pendant l'ouverture/fermeture.
- Preuves : `realWindowStaysOnScreenAndInsideBand` (vraie fenêtre, pilule et carte : y ≥ 0, carte dans la fenêtre, largeur = forme + 2 marges) ; `bandIsOpaqueFullWidthRowNeverOverlappedAtAnyExpansion` (14 étapes e = 0 → 1,03 : forme et carte jamais au-dessus de y = 0, carte toujours sous la rangée) ; captures `avant-apres-carte-musique.jpg`, `v13-noir-apple-clair-carte.jpg`.

### 2. La barre du haut laisse la place à l'île (bande + rangée redessinée)
- **Ce qu'Android permet** : impossible de décaler les icônes de la barre réelle d'une autre appli (SystemUI ne l'expose pas sans root/Shizuku). `policy_control=immersive.status=*` est ignoré par REDMAGICOS.
- **Solution** : une fenêtre **« bande »** `TYPE_ACCESSIBILITY_OVERLAY` (couche 31, au-dessus de la barre réelle), **pleine largeur, NOIRE OPAQUE `#000000`, NON TACTILE** (`FLAG_NOT_TOUCHABLE`, donc le tiroir de notifications s'ouvre toujours en glissant du haut), hauteur = max(barre réelle, pilule + 2 marges) = 123,5 px sur RedMagic. Elle masque la vraie rangée et **redessine la rangée complète avec les vraies données** :
  - à gauche : **heure** (22:48, chiffres tabulaires), **144Hz**, **icônes réelles des notifications** (max 3, `+N` en débordement) ;
  - à droite : **vitesse réseau sur 2 lignes** (83.4 / KB/s), Bluetooth, Wi-Fi, signal (4 barres), **batterie avec le pourcentage à l'intérieur** ;
  - l'île est au centre (pilule, puis pilule + cercle quand il y a deux activités).
- **Espace réservé dynamique** : la bande réserve la largeur de la forme tant qu'elle croise la rangée ; dès que la forme est descendue sous la rangée (la largeur ne grandit qu'après), la rangée reprend toute la place. Les éléments secondaires s'effacent proprement par priorité (`LayoutPolicy.fitSlots`) au lieu de se chevaucher : sur la capture test (22:48, 144Hz, 3 icônes, 83.4 KB/s, Bluetooth, Wi-Fi, signal, batterie 23) la pilule seule affiche heure + 144Hz + 2 icônes à gauche et tout à droite ; avec deux activités il reste heure + 144Hz + 1 icône et tout à droite ; pendant le morphing (où la place réservée grandit) seuls heure et batterie restent, puis tout revient à l'état stable. Les **deux modes** d'affichage utilisent la même bande + rangée (`StatusSnapshot` réel : 144Hz et Bluetooth ne s'affichent que si le téléphone les fournit).
- Preuves : `bandIsOpaqueFullWidthRowNeverOverlappedAtAnyExpansion` (bande opaque pleine largeur sur fond magenta, aucune intersection 2D entre la rangée gauche/droite et la forme à chaque étape, pixels clairs comptés, et `currentStatusIds()` vérifie la présence réelle de `time`, `refresh`, `glyph*`, `speed`, `wifi`, `signal`, `bt`, `battery` aux états stables) ; 18 captures 3 thèmes × **fond clair / fond noir** × pilule/carte/deux, où la fausse rangée système réelle est dessinée derrière et disparaît entièrement.

### 3. Zéro doublon d'activité (Spotify MediaStyle, mini-carte Maps)
- **Ce qu'Android permet** : `cancelNotification` est **refusé par le système** pour une notification permanente (`FLAG_ONGOING_EVENT`) — MediaStyle Spotify et navigation Maps le sont. L'API propre prévue par Android est la **mise en sourdine** : `NotificationListenerService.snoozeNotification(key, durée)` (API 26+).
- **Solution** : option **« Masquer les notifications d'activité en double »** (Réglages, **activée par défaut**). Tant qu'une activité est dans l'île :
  - sa notification source est mise en sourdine (`sourceKey` = clé StatusBarNotification) ;
  - pour un média : les notifications **MediaStyle** et toutes celles du package du lecteur sont mises en sourdine ;
  - la sourdine dure 180 s et est **renouvelée toutes les 110 s** tant que l'activité vit ;
  - l'activité reste affichée pendant la sourdine grâce à un cache validé par `getSnoozedNotifications()` (Android 11+), puis fusionnée sans doublon par `ActivityMerge.merge()` (média + même appli interdit, une activité par appli + type).
- **Limite honnête** : Android n'expose aucune API publique pour annuler une sourdine avant son terme. Quand l'activité s'arrête, la notification source **revient d'elle-même en ≤ 3 min** (ou tout de suite si l'appli la met à jour ou l'annule). Le Diagnostic affiche « doublons masqués : N sourdine(s) » et les refus éventuels. Désactiver l'option laisse les notifications des applis visibles.
- Preuve partielle : `mergeNeverShowsSameActivityTwice` (Spotify session + notification Spotify → une seule ; 2 Maps → une seule ; appli bloquée ignorée) prouve la fusion sans doublon ; les captures carte musique / navigation sont des rendus synthétiques de l'île (aucune notification réelle n'y est dessinée) et **ne prouvent pas la sourdine** : l'appel réel `snoozeNotification`, son renouvellement et le retour de la notification ne peuvent être vérifiés que sur le téléphone (voir « À vérifier »).

### 4. La pilule repliée montre l'activité en cours
- Une notification permanente **générique** (playlist recommandée, publicité, message sans chrono ni progression) n'est plus une activité : `ActivityClassifier.isLiveOngoing()` exige chrono, progression, appel, navigation, minuteur, alarme, enregistrement, partage… → fini « C | Your… ».
- Musique : **pochette à gauche + onde animée à droite** ; minuteur : glyphe + compte à rebours ; navigation : **flèche + « 210 m »** ; appel : combiné + durée ; enregistrement : micro + onde ; partage : glyphe + nombre d'appareils.
- Plus de titre tronqué sans ellipse : tous les textes de cartes passent par `ellipsizeText` (ellipse « … ») ; la pilule compacte n'affiche jamais de titre tronqué.
- Preuves : `genericOngoingNotificationIsNotAnActivity`, `navigationCompactShowsDistanceNeverGps`, capture `v13-cas-titre-long-carte.jpg` (« SPIT IN MY FACE! (Remastere… »), `v13-activites-navigation-pilule.jpg` (« 210 m »).

### 5. Plus de ronds gris vides
- Pochette uniquement depuis `METADATA_KEY_ALBUM_ART` / `METADATA_KEY_ART`, bitmap validé (non recyclé, ≥ 64 px) : **`METADATA_KEY_DISPLAY_ICON` (petite icône ronde) est supprimé** — c'était l'anneau gris de la v1.2.0.
- Sans pochette : glyphe Canvas net (note de musique, etc.). Sans icône de notification : pastille sombre `#1C1C1E` avec la lettre de l'appli en blanc. Jamais de disque gris.
- Preuves : `noEmptyGreyDiscBesidePillOrInsideCards` (aucun pixel dessiné à droite de la pilule sans seconde activité ; < 4 % de pixels gris dans les cartes musique/minuteur sans icône) ; capture `v13-cas-sans-pochette-pilule.jpg`.

### 6. Navigation stable, carte douce, jamais disparue en plein écran
- Pilule navigation compacte **flèche + distance** (« 210 m », jamais « GPS » : `extractNavCompact` n'invente rien).
- Carte navigation 104 dp : flèche, titre, **distance à droite**, instruction, barre de progression, ligne d'itinéraire, pastilles d'actions à droite ; elle s'ouvre **sous la rangée** (bas à 442 px sur RedMagic) et ne recouvre plus les icônes d'applis de l'accueil.
- Plein écran : `shouldAutoHideFullscreen()` n'autorise le masquage que si l'option est active, **aucune activité en cours**, le tiroir de notifications **fermé**, et après **2 mesures consécutives** (2ᵉ contrôle 350 ms après). Si une activité démarre alors que l'île était masquée, elle **réapparaît immédiatement**.
- Preuves : `autoHideOnlyAfterTwoDetectionsAndNeverWithActivityOrShade`, `navigationCompactShowsDistanceNeverGps`, captures `v13-activites-navigation-pilule.jpg`, `v13-activites-navigation-carte.jpg`. Les fonctions de décision sont testées ; la détection réelle des fenêtres plein écran (Maps, jeu, vidéo) et la réapparition ne sont pas exercées en JVM — à vérifier sur le téléphone.

### 7. Plus de clignotement apparition/disparition
- Une activité en cours n'est **jamais** masquée par le plein écran ; le cache de sourdine garde l'activité visible ; la bande et la rangée sont des fenêtres stables (pas de recréation au changement de mode).
- Le seul masquage automatique restant exige 2 détections consécutives, aucune activité et aucun tiroir ouvert.
- Preuves : `autoHideOnlyAfterTwoDetectionsAndNeverWithActivityOrShade`, `mergeNeverShowsSameActivityTwice`, planches `animation-ouverture-carte-musique.jpg` / `animation-repli-carte-musique.jpg` (forme et contenu présents à chaque image). Le comportement anti-clignotement en conditions réelles (tiroir, plein écran, mises à jour Spotify) reste à confirmer sur le téléphone.

### 8. Écran Diagnostic refait
- Une ligne par module : **libellé à gauche** (avec `weight(1f)`, retour à la ligne propre), **badge d'état à droite** (`OK`, `KO`, `Info`, `Non utilisé`, `Non vérifiable`), **explication lisible dessous** sur toute la largeur. Plus de colonne de lettres (« o p t i o n n e l »), plus de titres superposés.
- Preuve d'affichage et Téléphone : libellé au-dessus, valeur en dessous (plus de colonnes à largeur fixe qui coupaient le texte).
- Statuts honnêtes (`diagStatusFor`) : `immersif` et `flou` → **« Non utilisé »** avec explication (jamais KO rouge) ; `masque` non listé par l'accessibilité → **« Non vérifiable »** ; seuls les vrais échecs critiques restent en KO rouge.
- Preuves : `diagnosticsNeverShowRedFailForUnusedModes` (statuts calculés par `diagStatusFor()`) et relecture du code Compose de `MainActivity` ; textes des modules mis à jour dans `data/Modules.kt`. Aucune capture d'écran du tab Diagnostic n'a été générée (l'écran Compose n'est pas rendu par les tests JVM) : la mise en page est à confirmer sur le téléphone.

### 9. Captures réelles des 3 thèmes
- `docs/captures/v1.3.0/` : **36 images** de la **bande supérieure** de l'écran, 1216 × 760 px @ 520 dpi (sur un écran 1216 × 2688 ; rendus JVM du vrai `IslandView` sous Robolectric NATIVE, **pas des captures du téléphone**) :
  - **18 captures** : Noir Apple, Verre, Néon × **fond clair, fond noir** × **pilule, carte, deux activités** ;
  - 11 captures d'activités et cas clés (navigation pilule/carte, minuteur, appel, enregistrement, partage, note, titre long, notification, mode Barre noire pilule/carte, sans pochette) ;
  - 2 planches d'animation (ouverture, repli, 12 images chacune) ;
  - 2 comparaisons **avant v1.2.0 / après v1.3.0** (pilule, carte musique).
- Le thème **Verre** est dessiné au Canvas (dégradé froid, voile diagonal, grain, double liseré bleu clair) — plus de shader appliqué à toute la vue ; le thème **Néon** a un liseré cyan → violet et des accents cyan. `threeThemesRenderDifferently` vérifie que les 3 rendus diffèrent réellement (pas seulement cochés dans Réglages).

### 10. Animations façon Apple
- **Un seul ressort** (`core/IslandSpring.kt`) pilote largeur, hauteur, rayon et position : raideur **170**, amortissement **0,78** → **dépassement ~2 %**, pic à ~0,38 s, **stabilisation ~0,42 s** (fenêtre visuelle 0,4–0,5 s), sans saut (pas de pas > 3 % par image à 120 Hz vérifié par test). `SpringAnimation` est piloté par le Choreographer (120/144 Hz).
- **Morphing continu** pilule ↔ carte : la forme descend d'abord sous la rangée (`tTop = e^0,32`), puis s'élargit (`tW = e^3,2`) et grandit (`tH = e^1,15`) ; le contenu de la carte est **mis à l'échelle autour du centre de la forme** et **en fondu croisé** avec le contenu compact (jamais de texte coupé ni de forme noire vide).
- **Repli** : même ressort (inverse) ; glissement vers le haut et appui hors carte déclenchent le même repli animé.
- **Onde média** : continue, une image par VSYNC (`postInvalidateOnAnimation`, sans minuterie 16 ms) — donc au rythme de l'écran 120/144 Hz — uniquement si visible et si la musique joue / l'enregistrement tourne ; rien au repos.
- **Échange d'activités** : glissement horizontal → `swapActivities(direction)` avec glissement croisé pilule ↔ cercle (300 ms, contenu entrant/sortant décalé et fondu).
- **Cercle de la 2ᵉ activité** : détachement/rattachement avec ressort dédié (raideur 420, amortissement 0,62) ; il se fond dans la pilule pendant l'ouverture.
- Preuves : `springIsAppleLikeSmoothAndQuick`, `springConstantsMatchTheDesign` (courbe du ressort intégrée par pas de 1/120 s : dépassement, pic, stabilisation, pas maximal) ; planches `animation-ouverture-carte-musique.jpg` et `animation-repli-carte-musique.jpg` (12 arrêts de géométrie à e = 0, 0,08, 0,16, 0,25, 0,35, 0,45, 0,55, 0,65, 0,75, 0,85, 0,93, 1) — ce sont des images de la géométrie, pas un enregistrement vidéo du ressort sur le téléphone.

## Fichiers et architecture (v1.3.0)

- `core/IslandSpring.kt` (nouveau) : constantes + `sample()`, `overshootPeak()`, `settlingTimeSec()` testables.
- `core/Activities.kt` : `LiveActivity.sourceKey`, `ActivityClassifier.isLiveOngoing()`, `extractNavCompact()`, `ActivityMerge.merge()`.
- `core/Prefs.kt` : `hideDuplicateNotifications` (défaut `true`, clé `hide_duplicate_notifications`).
- `core/Models.kt` : `DiagStatus` (OK, FAIL, INFO, NOT_USED, UNVERIFIED), `ModuleDiag.status`, textes « Bande d'état + île (couche) ».
- `core/DisplayPolicy.kt` : `diagStatusFor()`, `shouldAutoHideFullscreen()`.
- `core/DemoData.kt` : navigation compacte « 210 m ».
- `core/Style.kt` : descriptions des modes (bande + rangée dans les deux modes).
- `data/Modules.kt`, `data/Repository.kt` : messages honnêtes (non utilisé / non vérifiable), `runDiagnostics()` applique `diagStatusFor`.
- `overlay/IslandView.kt` (réécrit) : bande d'état + rangée redessinée (`bandOnly`, `reservedWidthPx`, `rowReservationActive`), géométrie v1.3 (fenêtre taille forme, `bandOffsetPx`), ressort partagé, fondu croisé, échange, cartes (navigation 104 dp, musique, minuteur, appel, enregistrement, partage, note, notification), glyphes d'action, suppression de `DISPLAY_ICON`.
- `service/IslandService.kt` : fenêtre « bande » (`TYPE_ACCESSIBILITY_OVERLAY`, pleine largeur, NON tactile, `#000000`), fenêtre île à y = 0 centrée (taille forme + marge), `onIslandGeometry` met à jour la réservation de la bande, plein écran anti-clignotement, preuve adaptée (couche de la bande, y = 0).
- `service/IslandNotificationsListener.kt` : filtre `isLiveOngoing`, `extractNavCompact`, pochette ALBUM_ART/ART validée, `ActivityMerge`, sourdine des sources + renouvellement + cache validé, statut Diagnostic.
- `service/IslandAccessibilityService.kt` : `shadeOpen` (tiroir ouvert), détection fenêtre TYPE_SYSTEM.
- `ui/MainActivity.kt` : Diagnostic réécrit (une ligne par module), Réglages (option doublons, textes plein écran / modes), aperçus avec bande + rangée, Aide.
- `app/build.gradle.kts` : `versionCode 7`, `versionName 1.3.0`.
- `overlay/StatusBarMaskView.kt`, `overlay/GlassShader.kt`, `overlay/IslandStyle.kt` : conservés pour compatibilité, plus utilisés par le service.

## Preuves faites ici

- `./gradlew --offline testDebugUnitTest` : **77 tests OK**
  - `V13CorrectionsTest` (nouveau, 7 tests) : filtre des activités vivantes, navigation « 210 m » jamais « GPS », fusion sans doublon, diagnostic sans KO rouge pour modes non utilisés, plein écran (2 détections, activité, tiroir), ressort Apple (dépassement 2 %, pic 0,38 s, stabilisation 0,42 s, pas de saut), constantes ;
  - `IslandScreenshotTest` (réécrit, 7 tests, **36 captures**) : bande opaque + rangée jamais recouverte à toutes les étapes e = 0…1,03, vraie fenêtre toujours dans l'écran et la bande, aucun rond gris, 3 thèmes distincts, planches d'animation, avant/après ;
  - `V12DefaultsTest` (5, + défaut `hideDuplicateNotifications`), `IslandGestureTest` (6, `onSwitchActivity(direction)`), `ActivityLayoutTest`, `StyleLayoutTest`, `DisplayPolicyTest`, `AlertPolicyTest`, `FormatTest`, `RepositoryAlertTest` : tous verts.
- `./gradlew --offline lintDebug` : 0 erreur (71 avertissements + 1 hint, préexistants) ; `./gradlew --offline assembleRelease` : BUILD SUCCESSFUL, APK local `red-magic-island-1.3.0.apk` (21 780 002 octets, SHA-256 `4dff77e51e660c2788dccd2e245c6a80bb2010581e79ed0fc48ce038af4de4d4`, signature `f497bdae…a36402`, versionCode 7 / 1.3.0). Le hash SHA-256 de l'APK reconstruit par GitHub Actions pour la release peut différer de celui construit localement (build non reproductible) ; vérifier la **signature** et la **version**.
- Captures : `docs/captures/v1.3.0/` (36 fichiers), attachées à cette release par le workflow `attach-assets.yml` (tests + lint + APK).

## Limites restantes (pas de vrai RedMagic 11 Pro)

- **Rendu sur le téléphone** : ordre réel des couches de la bande (`TYPE_ACCESSIBILITY_OVERLAY` au-dessus de la barre), transparence réelle autour de la pilule, hauteur exacte de la bande, fluidité 120/144 Hz, gestes au doigt, haptique : tout est vérifié en rendu JVM Robolectric et en géométrie, **pas sur l'écran du téléphone**. La bande redessinée utilise les vraies données du téléphone (heure, batterie, vitesse, Wi-Fi, signal, icônes de notifications) mais elle est **dessinée par l'appli**, pas par SystemUI, car Android ne permet pas de décaler les icônes système d'une autre appli.
- **Sourdine** : Android refuse d'annuler une notification permanente ; la sourdine (snooze) est renouvelée tant que l'activité vit et la notification revient en ≤ 3 min après la fin de l'activité. Aucun test JVM n'exerce `snoozeNotification` (API système) : le compteur « N sourdine(s) » du Diagnostic indique seulement les appels acceptés sans exception, pas une confirmation du système. La réaction exacte de Spotify / Maps sur REDMAGICOS est à confirmer.
- **Sources réelles d'activités** : une notification permanente générique (sans chrono ni progression) n'est volontairement plus une activité ; seules les activités vivantes sont détectées.
- **Thème Verre** : dessiné au Canvas (pas de flou d'arrière-plan système), identique sur téléphone et en JVM.
- **YouTube** : la vidéo de référence n'est pas accessible depuis cet environnement ; les animations reprennent les principes décrits (ressort, morphing continu, fondu, glissement, cercle à ressort).

## Installation

1. Télécharger `red-magic-island-1.3.0.apk` depuis cette release et l'installer par-dessus la v1.2.0 (réglages, liste d'applis et service d'accessibilité conservés).
2. Ou depuis le PC : `adb install -r -d red-magic-island-1.3.0.apk`
3. Vérifier que « Afficher l'île » est allumé et le service d'accessibilité connecté.

## À vérifier sur le téléphone

1. **Barre du haut** : sur l'accueil et sur une appli claire puis sombre, la bande noire porte heure + icônes à gauche, vitesse/Wi-Fi/signal/batterie à droite, l'île au centre ; rien n'est coupé ni recouvert ; glisser depuis le haut ouvre toujours le tiroir de notifications.
2. **Plein écran** : ouvrir Maps en navigation → la pilule « 210 m » reste visible et stable ; ouvrir une vidéo/jeu sans activité → l'île s'efface après ~0,7 s et revient à la sortie ; ouvrir le tiroir de notifications ne masque pas l'île.
3. **Doublons** : lancer Spotify → la notification Spotify doit disparaître du tiroir tant que la musique est dans l'île, puis revenir ≤ 3 min après l'arrêt (ou désactiver l'option dans Réglages pour comparer). Lancer Maps → la mini-carte de navigation ne doit plus rester à côté de l'île.
4. **Réglages** : basculer Noir Apple / Verre / Néon et vérifier les 3 rendus ; mode « Masquer les notifications d'activité en double » ; Diagnostic : lignes lisibles, « Non utilisé » pour immersif/flou, « Non vérifiable » pour la couche masque si l'accessibilité ne la liste pas.
5. **Animations** : appui long sur la pilule → ouverture ressort ~0,45 s avec léger dépassement et fondu ; glisser vers le haut ou toucher dehors → même repli ; glisser horizontalement avec deux activités → échange glissé ; vérifier la fluidité sur l'écran 144 Hz.
6. **Diagnostic** : si la bande est invisible ou mal placée sur REDMAGICOS, envoyer les lignes « Preuve d'affichage » (taille/position, couches) à Freebuff.
