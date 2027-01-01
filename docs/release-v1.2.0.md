# Red Magic Island v1.2.0 — versionCode 6

Refonte « Dynamic Island façon iPhone » d'après la vidéo de référence *Dynamic Island: How To Make It (Really) Useful In 2026* (Nikias Molina, YouTube `1s4IlBKLg80`) et les recommandations Apple (Live Activities : fond noir opaque, présentations compacte / minimale / étendue).
Même package `com.hugo.redmagicisland`, même keystore, même signature (`f497bdae…a36402`) : l'APK s'installe par-dessus la v1.1.0 sans perdre les réglages.

## Ce qui change vraiment

1. **Transparence autour de l'île (mode par défaut « Île iPhone »)** : seule la pilule / la carte est **noire opaque `#000000`**. Il n'y a plus de bande noire pleine largeur : le haut de l'écran reste celui de l'appli en dessous, et la vraie barre d'état (heure à gauche, batterie/réseau à droite) reste visible autour de la pilule, comme sur iPhone. L'ancien mode **« Barre noire intégrée »** (masque noir pleine largeur + rangée façon iPhone, sans icônes inventées : plus de 144 Hz, de débit, de cloches ni de batterie redessinée) reste disponible en option dans Réglages.
2. **Activités (= Live Activities)** : l'île affiche les activités en cours au lieu des notifications ordinaires :
   - **Musique** : pochette à gauche + onde animée à droite dans la pilule ; carte avec pochette, titre, artiste, barre de progression glissable, précédent / lecture-pause / suivant.
   - **Minuteur / chrono** : glyphe + compte à rebours dans la pilule ; carte avec temps, boutons Pause/Reprendre et Arrêter.
   - **Navigation** : flèche + ETA ; carte avec instruction, itinéraire, progression.
   - **Appel** : combiné + durée ; carte avec initiales, nom, durée, boutons Muet / Haut-parleur / Raccrocher.
   - **Enregistrement** : micro + onde animée ; carte avec durée, onde, bouton Arrêter.
   - **Partage de connexion** : glyphe + nombre d'appareils ; carte dédiée.
   - **Activité tierce générique** : note, suivi, livraison… (icône, titre, texte, action fournie par la notification permanente).
3. **Deux activités maximum** : une pilule (activité principale) + un **cercle détaché** à droite (seconde activité, ex. minuteur pendant la musique). Appui long pour déplier, glissement horizontal pour échanger, appui simple pour ouvrir l'appli liée.
4. **Gestes** : appui long (~0,4 s) sur la pilule ou le cercle = déplier ; appui simple = ouvrir l'appli liée (ou action de l'activité en démo) ; glissement horizontal sur une île seule = masquer l'activité ; glissement vers le haut sur la carte = replier ; appui hors de la carte = replier ; boutons et barre de progression cliquables dans les cartes.
5. **Notifications normales hors de l'île par défaut** : comme dans la vidéo, une alerte ordinaire n'ouvre plus l'île. Les **notifications permanentes** (aujourd'hui ignorées) deviennent des activités. Option « Afficher les notifications normales dans l'île » pour retrouver l'ancienne carte notification qui s'ouvre 4 s.
6. **Réglages** : mode d'affichage (Île iPhone / Barre noire intégrée), thème (Noir Apple / Verre / Néon), taille, liseré, haptique, masquage plein écran, notifications dans l'île, **Applis autorisées dans l'île** (liste des applis vues avec une activité, activables/désactivables comme Réglages › Applis › Live Activities sur iPhone), aperçu en direct.
7. **Démo** : 8 scénarios pour tout tester sans attendre une vraie appli : Musique (Rebel Yell – Billy Idol), Musique + minuteur, Minuteur, Navigation, Appel, Enregistrement, Partage de connexion, Note tierce. Les boutons Pause / Arrêter / Raccrocher / Fermer agissent sur la démo.
8. **Géométrie calée RedMagic 11 Pro** (1216 × 2688 px, 520 dpi ≈ 374 × 827 dp, barre 107 px) : pilule compacte **120 × 34 dp**, cercle **34 dp** détaché (écart 8 dp), carte **350 dp** de large centrée (marge 12 dp), hauteurs **92 à 148 dp** selon l'activité (musique 148, minuteur/navigation 118, appel 94, enregistrement 100, partage 92, note 122), coins continus, liseré fin (~14 % blanc).
9. **Performance / batterie** : onde animée à ~30 i/s **seulement** si visible et si la musique joue ou qu'un enregistrement tourne ; tick 1 Hz seulement quand une activité existe ou que l'île est dépliée ; aucun rendu au repos ; aucun flou système.

## Fichiers et architecture

- `core/Activities.kt` (nouveau) : `ActivityKind` (MUSIC, TIMER, NAVIGATION, CALL, RECORDING, HOTSPOT, GENERIC), `ActivityAction`, `LiveActivity` (art, glyphe, compte à rebours/chrono, pause figée, progression, actions, `contentIntent`), `formatDuration`, `formatEta`, `ActivityClassifier` (classification des notifications permanentes par catégorie, package, libellés, chronomètre, progression ; ordre appels → navigation → musique → minuteur → enregistrement → partage → générique).
- `service/IslandNotificationsListener.kt` (réécrit) : les notifications permanentes (ongoing) deviennent des `LiveActivity` typées ; les sessions média aussi ; les notifications normales restent disponibles pour l'option legacy ; les applis vues sont mémorisées dans `Prefs.seenActivityApps` ; filtre par `Prefs.isActivityAppAllowed`.
- `overlay/IslandView.kt` (réécrit) : rendu Canvas des pilules et des cartes par type, cercle minimal, onde animée, glyphes maison (dont combiné téléphone), barre de progression glissable, actions, gestes, ressort ; conserve une API de compatibilité pour l'aperçu et les tests (`previewMode`, `previewState`, `previewExpansion`, `snapshot`, `media`, `notifications`, `theme`, `sizeScale`, `rimThicknessDp`, `secondSwapped`).
- `overlay/StatusBarMaskView.kt` (simplifié) : uniquement pour le mode optionnel « Barre noire intégrée » ; rectangle noir opaque pleine largeur + heure à gauche + signal/Wi-Fi/batterie à droite (pas d'icônes inventées). En mode Île iPhone, cette vue n'est **pas** ajoutée.
- `service/IslandService.kt` : masque ajouté seulement en mode `BLACK_BAR` ; hôte des activités ; reprise des gestes (déplier, replier, ouvrir l'appli via `PendingIntent` ou lancement du package, actions, échange, masquage d'activité) ; preuve d'affichage adaptée au mode ; tick 1 Hz si activité ou dépliée.
- `data/Repository.kt` : flux `activities`, `activityStatus`, `performActivityAction`, `refreshStatusNow` ; le mode démo publie `DemoData.activities` + un statut lisible.
- `core/Prefs.kt` : `displayMode` (défaut `IPHONE`), `notificationsInIsland` (défaut `false`), `blockedActivityApps`, `seenActivityApps`, `rememberActivityApp`, `isActivityAppAllowed`, `setActivityAppAllowed`.
- `ui/MainActivity.kt` : Accueil (scénarios démo), Réglages (mode d'affichage, notifications dans l'île, applis autorisées, aperçu), Diagnostic (carte « Activités en cours »), Aide réécrite.
- `app/build.gradle.kts` : `versionCode 6`, `versionName 1.2.0`.

## Correctifs après audit

- **Batterie / animation** : l'onde à ~30 i/s s'arrête dès que la carte musique est ouverte (elle n'y est pas dessinée) ; l'enregistrement garde son onde dans la pilule et dans la carte.
- **Activité masquée** : un glissement horizontal masque l'activité ; elle revient automatiquement si son contenu change (nouvelle piste, nouveau minuteur, nouveau message) ou si elle disparaît puis réapparaît (au lieu de rester masquée toute la session).
- **Carte notification legacy** (option notifications dans l'île) : un appui sur le corps de la carte ouvre le `contentIntent` de la notification (ou son appli), plus l'activité en arrière-plan.
- **Tests de gestes** : `IslandGestureTest` pilote la vraie `IslandView` (appui simple, appui long 380 ms, glissement horizontal échanger/masquer, glissement vers le haut replier, appui carte notification legacy).

## Preuves faites ici

- `./gradlew --offline testDebugUnitTest` : **70 tests OK** :
  - `ActivityLayoutTest` (9) : classifieur, formats, priorité, compte à rebours/chrono/pause, progression musique, animation conditionnelle ;
  - `V12DefaultsTest` (5) : défauts (Île iPhone, notifications hors île, Noir Apple), persistance, liste blanche d'applis, 8 scénarios de démo, actions de démo ;
  - `IslandGestureTest` (6) : gestes réels sur `IslandView` avec hôte factice (appui simple, appui long, swipe échanger/masquer, swipe haut, appui notification legacy) ;
  - `IslandScreenshotTest` réécrit (7 tests, 23 captures) : transparence autour de la pilule (pixels magenta intacts hors forme), pas de bande pleine largeur en mode iPhone, géométrie 120×34 dp / cercle / carte 350 dp / hauteurs 88–148 dp, opacité du corps sur fond blanc pur pour les 3 thèmes × toutes les activités (compact + cartes), masque pleine largeur en mode barre noire, comparaison v1.1.0 → v1.2.0 ;
  - `StyleLayoutTest` (7), `DisplayPolicyTest` (18), `AlertPolicyTest` (7), `FormatTest` (7), `RepositoryAlertTest` (4) inchangés et toujours verts.
- Captures `docs/captures/v1.2.0/` : 22 états + 1 comparaison avant/après, 1216 × 760 px @ 520 dpi, sur fond clair avec texte blanc et fausse barre réelle visible à gauche/droite en mode Île iPhone.
- `./gradlew --offline lintDebug` et `assembleRelease` : voir la vérification finale (APK signé `f497bdae…a36402`, versionCode 6 / 1.2.0).

## Ce qui n'a pas pu être testé (pas de vrai RedMagic 11 Pro)

- **Rendu réel sur le téléphone** : transparence autour de l'île par-dessus d'autres applis, ordre des couches sur REDMAGICOS, hauteur réelle de barre, shader AGSL « Verre » sur GPU, haptique et fluidité des gestes.
- **Sources réelles d'activités** : le service d'écoute Android lit les sessions média (`MediaSessionManager`) et les notifications permanentes (chrono, extras, progression, actions). Toutes les applis n'exposent pas de notification permanente : un minuteur ou un enregistreur qui ne publie rien de permanent n'apparaîtra pas. Le classifieur est volontairement prudent (package + catégorie + libellés) et l'onglet Diagnostic (« Activités en cours ») dit honnêtement ce qui est détecté.
- **Applis iPhone-only de la vidéo** (FotMob, Flighty, Dynamic Notes, Shelf, DynamicX, PixelPals, Lock Launcher) n'existent pas comme Live Activities sur Android : elles ne peuvent pas être reproduites telles quelles. L'équivalent Android est une activité issue d'une session média ou d'une notification permanente (minuteur, navigation, appel, enregistrement, partage, note…), avec un scénario de démo pour chaque type.
- **Barre d'état réelle à gauche et à droite** : en mode Île iPhone, ce sont les icônes de l'appli en dessous (pas de transparence globale de la barre système sans root/Shizuku). C'est le comportement attendu, identique à ce que montre la vidéo sur iPhone. Pour un haut d'écran 100 % noir avec la rangée façon iPhone, choisir « Barre noire intégrée ».
- **Mise à jour depuis la v1.1.0** : les preferences de thème, taille, liseré, haptique et plein écran sont conservées ; le mode d'affichage bascule sur « Île iPhone » par défaut et l'ancien arrangement n'est plus utilisé.

## Installation

1. Télécharger `red-magic-island-1.2.0.apk` depuis cette release et l'installer par-dessus la v1.1.0 (réglages et service d'accessibilité conservés).
2. Ou depuis le PC : `adb install -r -d red-magic-island-1.2.0.apk`.
3. Vérifier que « Afficher l'île » est allumé et le service d'accessibilité connecté.

## À vérifier sur le téléphone

1. **Mode Île iPhone (défaut)** : sur une appli claire ou l'écran d'accueil, seule la pilule noire est visible ; le fond reste intact à gauche et à droite, la barre réelle (heure, batterie) reste visible.
2. **Démo** : Accueil → mode démo → essayer Musique, Musique + minuteur, Minuteur, Navigation, Appel, Enregistrement, Partage, Note ; appui long pour déplier, appui sur l'île pour ouvrir (en démo : replie), glissement horizontal pour échanger / masquer, glissement vers le haut ou appui dehors pour replier ; boutons Pause/Arrêter/Raccrocher/Fermer.
3. **Vraies applis** : lancer Spotify (ou un lecteur) → pilule pochette + onde, carte contrôle ; lancer un minuteur → compte à rebours ; lancer Maps/Waze → ETA ; appel en cours → durée + boutons ; enregistreur → onde + durée ; partage de connexion → carte ; une note/activité permanente → carte générique.
4. **Notifications normales** : envoyer une notif → l'île ne s'ouvre pas par défaut ; activer « Afficher les notifications normales dans l'île » → l'ancienne carte s'ouvre 4 s.
5. **Réglages** : Basculer en « Barre noire intégrée » → masque noir pleine largeur avec heure/batterie façon iPhone ; revenir en Île iPhone ; essayer les thèmes Verre et Néon ; la liste « Applis autorisées dans l'île » se remplit dès qu'une appli publie une activité.
6. **Diagnostic** : carte « Activités en cours » et Preuve d'affichage ; envoyer les lignes à Freebuff si une source réelle n'apparaît pas.
