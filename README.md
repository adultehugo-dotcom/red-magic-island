# Red Magic Island

Dynamic Island **façon iPhone** pour le **Nubia RedMagic 11 Pro** de Hugo (RedMagic OS, Android 16) : pilule **noire seule** avec le fond de l'appli visible autour, **Live Activities** (musique, minuteur, navigation, appel, enregistrement, partage, activité tierce), deux activités (pilule + cercle), gestes, 3 thèmes, mode « Barre noire intégrée » en option, et réglages en direct.
Application Android native en Kotlin (overlay système + Compose pour les réglages), minSdk 31, targetSdk 36.

[![Release](https://img.shields.io/github/v/release/adultehugo-dotcom/red-magic-island)](https://github.com/adultehugo-dotcom/red-magic-island/releases/latest)

## Nouveauté v1.4.0 — réarchitecture Dynamic Island (états, physique, gestes, Live Activities)

Version **1.4.0 (versionCode 8)**, même package `com.hugo.redmagicisland`, même keystore et même signature que la v1.3.0 : l'APK s'installe par-dessus sans perdre les réglages. Détail complet et limites : [`docs/release-v1.4.0.md`](docs/release-v1.4.0.md) (42 captures dans `docs/captures/v1.4.0/`).

- **Surface** : ancre calée sur le vrai `DisplayCutout`, pilule **#000000 pure sans aucun bord** en dormant / compact / nœud ; verre noir **95 %** + reflets internes + liseré spéculaire uniquement en carte ; coins continus du rayon pilule à **40 dp**.
- **Physique** : ressort masse 1,0 / raideur **320** / amortissement **28** (fraction 0,783, réponse 0,351 s, micro-dépassement ~1,9 %), **étirement directionnel** lié à la vitesse, contenu **échelle 0,85 → 1,0** + **flou 8 px → 0** (RenderNode/RenderEffect), nœud **36 dp** à **8 dp** avec pont visqueux.
- **Quatre états** : Dormant (collé à la caméra) → Compact simple (pilule 128 × 36 dp) → Minimal double (pilule + nœud détaché) → Étendu (**92 %** de large, **140–220 dp**), testés par `islandPhase()`.
- **Gestes** : appui simple = ouvrir l'appli / le nœud = 2ᵉ activité ; appui long **> 300 ms** + clic haptique = déplier ; repli par appui extérieur, glissement haut (> 34 dp) ou expiration ; glissement horizontal = échanger ou masquer (l'activité continue) ; échelle **0,96** à l'appui ; **rubber-band** 28 dp.
- **Modèles** : média (pochette + **onde 6 barres** teintée de la couleur dominante, carte avec badge AirPods, scrubber, précédent / lecture / suivant), navigation (flèche + distance, carte avec voies et fin d'itinéraire), appels (avatar + onde, mute / haut-parleur / raccrocher), minuteur (anneau ambre + `MM:SS` monospace, pause / annuler), **alertes système** (charge, sonnerie, transfert radial, accessoire Bluetooth, paiement NFC, biométrie), **Live Activities** (VTC, livraison, score, vol), **confidentialité** (micro orange, caméra vert, enregistrement d'écran rouge pulsant, partage de connexion, onde vocale). 13 nouveaux scénarios de démo (21 au total).
- **Bannières éphémères** : charge / sonnerie / accessoire Bluetooth déduits des instantanés réels, affichés 4,5 s puis retirés.
- **Plein écran & tiroir** : la bande d'état est **masquée** en plein écran (l'appli passe autour de la pilule, aucune zone morte) ; quand le tiroir de notifications s'ouvre, l'île **se retire** puis revient à la fermeture.
- **Non vérifié sur téléphone** : voir la section « À vérifier sur le téléphone » de `docs/release-v1.4.0.md` (ancre réelle, flou RenderEffect, tiroir, fluidité, événements système réels).

## Nouveauté v1.3.0 — corrections de la vidéo test (bande + rangée redessinée, zéro doublon, animations Apple)

Version **1.3.0 (versionCode 7)**, même package `com.hugo.redmagicisland`, même keystore et même signature (`f497bdae…a36402`) : l'APK s'installe par-dessus la v1.2.0 sans perdre les réglages. Détail complet et preuves : [`docs/release-v1.3.0.md`](docs/release-v1.3.0.md) (77 tests JUnit, 36 captures).

- **Barre du haut** : Android ne permet pas de décaler les icônes système d'une autre appli. Une fenêtre **bande** noire opaque pleine largeur et **non tactile** (tiroir de notifications toujours accessible) masque la vraie rangée et **redessine la rangée complète avec les vraies données** de part et d'autre de l'île : heure, 144Hz, icônes réelles des notifications (+N) à gauche ; vitesse, Bluetooth, Wi-Fi, signal, batterie avec % à droite. L'île est au centre, l'espace est réservé dynamiquement (pilule, cercle, carte étirée) ; la carte s'ouvre **sous** la rangée. Les deux modes d'affichage utilisent la même bande + rangée.
- **Fenêtre jamais hors écran** : île posée à **y = 0** (plus de y = −26), à la taille exacte de la forme (+ 8 dp) ; pilule centrée dans la bande, carte sous la rangée (104 px sur RedMagic).
- **Zéro doublon** : les notifications sources (MediaStyle Spotify, navigation Maps) sont **mises en sourdine** (`snoozeNotification`, Android interdit d'annuler une notification permanente) tant que l'activité vit, avec renouvellement ; option « Masquer les notifications d'activité en double » (activée par défaut). La sourdine expire ≤ 3 min après la fin de l'activité (aucune API publique d'annulation). Une notification permanente générique (pub, playlist) n'est plus une activité.
- **Pilule repliée** : pochette + onde pour la musique, glyphe propre sinon ; navigation = flèche + distance (« 210 m », jamais « GPS ») ; ellipse propre sur les titres longs.
- **Plus de ronds gris** : pochette uniquement depuis `ALBUM_ART`/`ART` validé (≥ 64 px), plus de `DISPLAY_ICON` ; repli = glyphe net ou pastille sombre avec lettre blanche.
- **Plein écran** : jamais de masquage pendant une activité (navigation, musique…), jamais quand le tiroir est ouvert, seulement après 2 mesures consécutives ; réapparition immédiate si une activité démarre.
- **Diagnostic refait** : une ligne par module (libellé à gauche, badge d'état à droite, explication dessous) ; statuts « Non utilisé » / « Non vérifiable » au lieu de KO rouges pour les modes non utilisés.
- **Animations Apple** : un seul ressort (170 / 0,78 → ~2 % de dépassement, ~0,42–0,5 s), morphing continu, fondu croisé du contenu, échange d'activités par glissement, cercle à ressort, repli identique par glissement haut ou tap extérieur, onde à une image par VSYNC (suit l'écran 120/144 Hz) seulement si nécessaire.
- **Captures** : 36 images dans `docs/captures/v1.3.0/` (3 thèmes × fond clair/noir × pilule/carte/deux, cas clés, planches d'animation, avant/après). Ce sont des rendus JVM de la **bande supérieure** (1216 × 760 px sur un écran 1216 × 2688), **pas des captures du téléphone**.

## Nouveauté v1.2.0 — Île iPhone (transparence autour), Live Activities, gestes

Version **1.2.0 (versionCode 6)**, même package `com.hugo.redmagicisland`, même keystore et même signature (`f497bdae…a36402`) : l'APK s'installe par-dessus la v1.1.0 sans perdre les réglages (thème, taille, liseré, haptique, plein écran). D'après la vidéo *Dynamic Island: How To Make It (Really) Useful In 2026* (Nikias Molina) et les règles Apple des Live Activities.

- **Mode par défaut « Île iPhone »** : seule la pilule / la carte est **noire opaque `#000000`**. Plus de bande noire pleine largeur : le haut de l'écran reste celui de l'appli en dessous, et la vraie barre d'état (heure à gauche, batterie/réseau à droite) reste visible autour de la pilule, comme sur iPhone. **Aucune icône inventée** (plus de 144 Hz, débit, cloches ni batterie redessinée). L'option **« Barre noire intégrée »** (masque noir pleine largeur + rangée façon iPhone, sans icônes inventées) reste disponible dans Réglages.
- **Activités (Live Activities)** : **Musique** (pochette + onde animée dans la pilule ; carte titre/artiste/progression glissable/précédent/lecture/suivant), **Minuteur/chrono** (compte à rebours ; Pause/Arrêter), **Navigation** (flèche + ETA ; instruction et progression), **Appel** (combiné + durée ; Muet/Haut-parleur/Raccrocher), **Enregistrement** (micro + onde ; durée, Arrêter), **Partage de connexion**, **activité tierce générique** (note, suivi…).
- **Deux activités max** : pilule + **cercle détaché** à droite (ex. minuteur pendant la musique). **Appui long** (~0,4 s) pour déplier, **appui simple** pour ouvrir l'appli liée, **glissement horizontal** pour échanger (ou masquer une activité seule), **glissement vers le haut** ou appui hors carte pour replier.
- **Notifications normales hors de l'île par défaut** (option « Afficher les notifications normales dans l'île » pour l'ancienne carte 4 s). Les **notifications permanentes** (auparavant ignorées) deviennent des activités.
- **Réglages** : mode d'affichage, thème, taille, liseré, haptique, plein écran, notifications dans l'île, **Applis autorisées dans l'île** (applis vues avec une activité, activables/désactivables comme Réglages › Applis › Live Activities sur iPhone), aperçu en direct.
- **Démo** : 8 scénarios (Musique, Musique + minuteur, Minuteur, Navigation, Appel, Enregistrement, Partage, Note tierce) avec boutons Pause/Arrêter/Raccrocher/Fermer simulés.
- **Géométrie RedMagic 11 Pro** (1216×2688 px, 520 dpi, barre 107 px) : pilule **120 × 34 dp**, cercle **34 dp** (écart 8 dp), carte **350 dp** (marge 12 dp), hauteurs **88–148 dp** selon l'activité, coins continus, liseré fin (~14 % blanc).
- **Performance** : onde ~30 i/s seulement si visible et lecture/enregistrement actif ; tick 1 Hz seulement si activité ou dépliée ; aucun rendu au repos ; aucun flou système.
- **Diagnostic** : carte « Activités en cours » (statut des sources médias / notifications permanentes), Preuve d'affichage adaptée au mode.

## Nouveauté v1.1.0 — refonte Apple, thèmes, arrangements, réglages (historique)

Version **1.1.0 (versionCode 5)**, même package `com.hugo.redmagicisland`, même keystore et même signature (`f497bdae…a36402`) : l'APK s'installe par-dessus la v1.0.3 sans perdre les réglages.

**Défauts de la vidéo v1.0.3 corrigés**

- **Barre d'état fantôme supprimée** : le masque est une vue **noire opaque `#000000`** (PixelFormat OPAQUE) de la taille exacte de la barre réelle (hauteur lue : 107 px sur le RedMagic 11 Pro, toute la largeur, y = 0). **Aucun trou** : la bande d'icônes est dessinée **par-dessus** le masque, avec la place libre à gauche et à droite de l'île. Une seule rangée d'icônes à l'écran, celle de l'île ; rien de la vraie barre ni du contenu d'une appli ne reste lisible derrière ou à travers la capsule.
- **Thème « Noir Apple » par défaut** : corps **noir profond `#000000` opaque** (base noire + voile de thème), coins continus, fin liseré clair en haut, légère courbure de lumière, ombre douce dessous, texte et icônes blancs. Plus de gris fumé translucide.
- **Frange arc-en-ciel supprimée** : le shader AGSL « Verre » n'a plus de dispersion chromatique (un seul échantillonnage réfracté).
- **Textes toujours propres** : ellipse « … » sur une seule ligne (titre, artiste, extrait, actions) ; carte étroite adaptée (pochette et commandes réduites).
- **Étoile blanche en haut à droite supprimée** (ancien bouton de bascule) ; en carte notification, les actions sont de vraies pastilles lisibles.
- **Contenu de l'appli recouvert proprement** : la capsule et les cartes sont opaques ; le contenu passe dessous sans être lu à travers.

**Thèmes (Réglages → Apparence et disposition, mémorisés, aperçu direct)**

| Thème | Corps | Accents / liseré | Typographie |
|---|---|---|---|
| **Noir Apple** (défaut) | noir `#000000` opaque | liseré blanc dégradé discret, icônes blanches | sans-serif medium, titres gras |
| **Verre** | noir profond bleuté opaque (AGSL : réfraction de bord sans dispersion, reflets discrets, grain) | liseré bleu clair | sans-serif |
| **Néon** | noir `#000000` opaque | liseré et accents cyan → violet, textes blancs purs | sans-serif, titres gras |

**Arrangements (mêmes Réglages, chaque arrangement marche avec chaque thème)**

1. **Barre noire intégrée** : bande noire opaque pleine largeur, île au centre, heure + notifications à gauche, batterie/réseau/signal à droite.
2. **Île seule** : l'île noire au centre ; les icônes système restent dans la bande de chaque côté et se resserrent (icônes puis points) quand l'île s'étire, sans jamais passer dessous.
3. **Priorité notifications** : l'île s'ouvre sur la dernière notification (icône, appli, titre, extrait, actions), les autres en points ; ouvrir l'île les minimise ; la bande les montre en points.
4. **Deux îles** : activité principale dans la pilule + seconde activité en cercle détaché (musique / notification-minuteur) ; **glissement horizontal** (ou appui sur le cercle) pour échanger.

**Ajouts**

- **Carte notification automatique** : une nouvelle notification étire seule l'île en carte pendant ~4 s, puis retour replié ; notifications en attente empilées en points / « +N ». Bouton « Simuler une notification » en mode démo.
- **Retour haptique léger** à l'ouverture et à la fermeture (activable/désactivable).
- **Masquage automatique en plein écran** (jeu, vidéo, immersif) : détection quand aucune fenêtre de barre d'état n'est listée et qu'une appli occupe ≥ 92 % de l'écran ; option « Garder l'île en plein écran » pour désactiver ; masquage manuel dans la notification.
- **Réglages** : thème, arrangement, taille (Petite / Normale / Grande), épaisseur du liseré, retour haptique, garder en plein écran, **aperçu en direct** des 5 états (replié, barre, média, notification, deux îles) sur fond clair avec texte blanc.
- **Diagnostic** : nouvelles lignes « Masque barre d'état (couche) », « Une seule rangée d'icônes » et « Plein écran détecté ». Le diagnostic reste **honnête** : jamais OK sans mesure réelle ; `policy_control` reste KO quand la ROM l'ignore.

## Nouveauté v1.0.3 — correctif après le test de la v1.0.2 sur le RedMagic 11 Pro

**Ce qui n'allait pas en v1.0.2 (test réel du 11 Pro, REDMAGICOS11.5.9MR1_EA, Android 16)**

- **Île invisible.** La fenêtre existait bien (409×162 px à 0,0, couche 3, taille exacte de l'île repliée) mais ne dessinait rien. Cause : `IslandView.ensureShader()` créait le `RenderEffect` (`createRuntimeShaderEffect`) **avant** de poser les uniformes ; Android **copie les uniformes à la création de l'effet**, et l'ancien code ne faisait ensuite que `setFloatUniform`. L'effet restait donc avec `center`, `halfSize`, `radius`, `sheen`, `band`, `shadow` = 0 : dans l'AGSL, tous les pixels tombaient dans la branche « ombre » avec `smoothstep(0, 0, ds)` = 0 → **sortie transparente**.
- **Flou plein écran.** `syncIslandBlur()` posait `FLAG_BLUR_BEHIND` + `blurBehindRadius` sur la fenêtre de l'île. Sur Android, « blur behind » floute **tout l'écran** derrière la fenêtre, pas seulement la zone de la capsule ; constaté trois fois sur REDMAGICOS.
- **Masque absent.** `statusBarVisibleForMask()` sautait le masque quand la sonde d'accessibilité ne confirmait pas la barre et que l'indice d'insets était faux (0 inset possible pour un `Service`, liste de fenêtres vide au premier instant).
- **Preuve d'affichage incohérente.** « aucune fenêtre / GONE (8) » alors que la même preuve listait `#4 'RedMagicIsland' 409x162@0 L=3`. Au retrait, `cleanupPartialWindows()` appelait `removeView` (asynchrone) et oubliait `view` tout de suite ; la preuve était lue avant le retrait effectif, puis restait figée car `refreshDisplayProofNow()` quittait si le service était arrêté.

**Ce qui change en v1.0.3**

- **Shader AGSL réparé** : `applyGlassEffect()` pose les uniformes puis **recrée et réinstalle le `RenderEffect`** à chaque changement (géométrie, taille, reflet, données), avec cache des dernières valeurs. AGSL durci (`max(band, 1.0)`, `max(shadow, 0.001)`, `max(q, float2(0.0))`). Shader refusé → repli verre Canvas, jamais d'écran vide.
- **Plus aucun flou système** : suppression totale de `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `syncIslandBlur`, `blurListener`, `isBlurEnabled`. Le verre est dessiné uniquement par l'AGSL (réfraction/lentille, dispersion chromatique, Fresnel + liseré, reflet, grain, ombre) ; `IslandView.blurEnabled = false` par défaut.
- **Masque garanti** : ajouté en mode accessibilité dès que la hauteur de barre est connue (`> 0`), sans dépendre de la sonde ; trou arrondi de la forme de la capsule (`clipOutPath`).
- **Preuve honnête** : retrait **synchrone** `removeViewImmediate` (repli `removeView`), avec le `WindowManager` qui a créé la fenêtre ; en cas d'échec, raison + pile d'appels dans `lastRemoveError` (`formatRemovalError`), vue conservée dans `pendingRemovals` et retentée après 900 ms. `computeDisplayVerdict()` ne dit **jamais** « aucune fenêtre » si la sonde voit `RedMagicIsland`. Deux nouvelles lignes : « Fenêtre d'île vue (accessibilité) » et « Dernier échec de retrait ». `refreshDisplayProofNow()` recalcule une preuve fraîche même service arrêté (`buildStoppedProof()`), avec revérification différée (350 ms) si la sonde voit encore l'île.
- **Journal interne logcat** tag `RedMagicIsland` (`service/OverlayLog.kt`) : `addView`, `updateViewLayout`, `removeView`/`removeViewImmediate` avec titre, type de fenêtre, hôte, `WindowManager` (classe + identité), taille/position/flags ; plus `showOverlay`, `attemptAddWindows`, `hideOverlay`, `dropAccessibilityWindows`.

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

## Ce que fait l'application (v1.2.0)

| Élément | Ce qui s'affiche |
|---|---|
| **Pilule repliée** | 120 × 34 dp noire opaque `#000000`, seule sur le fond de l'appli. À gauche la pochette ou le glyphe de l'activité, au centre la zone caméra laissée noire, à droite l'info vivante (onde animée pour la musique/l'enregistrement, compte à rebours, durée d'appel, ETA, nombre d'appareils). Sans activité : simple pilule noire. |
| **Deuxième activité** | Cercle noir détaché de 34 dp à droite de la pilule (sans deuxième activité : rien). Glissement horizontal sur une île pour échanger ; appui long sur le cercle pour déplier la seconde activité. |
| **Carte élargie** | 350 dp de large, 88–148 dp de haut selon l'activité : musique (pochette, titre, artiste, progression glissable, précédent/lecture/suivant), minuteur (temps, Pause/Reprendre, Arrêter), navigation (instruction, ETA, progression), appel (initiales, nom, durée, Muet/Haut-parleur/Raccrocher), enregistrement (durée, onde, Arrêter), partage (titre, appareils), note tierce (icône, titre, texte, actions). |
| **Gestes** | Appui simple sur pilule/cercle = ouvrir l'appli liée (en démo : replier) ; appui long = déplier ; glissement horizontal = échanger (2 activités) ou masquer (activité seule) ; glissement vers le haut ou appui hors carte = replier. Retour haptique léger (désactivable). |
| **Notifications** | Normales : hors de l'île par défaut (option pour l'ancienne carte notification 4 s). Permanentes : converties en activité typée (minuteur, navigation, appel, enregistrement, partage, note…). |
| **Barre noire intégrée (option)** | Masque noir opaque pleine largeur (hauteur exacte de la barre, 107 px sur le RedMagic 11 Pro) avec heure à gauche et signal/Wi-Fi/batterie à droite, façon iPhone ; l'île par-dessus. |
| **Thèmes** | Noir Apple (défaut, noir opaque, liseré net), Verre (noir profond bleuté, AGSL réfraction de bord sans dispersion), Néon (corps noir, accents cyan/violet). |
| **Réglages** | Mode d'affichage, thème, taille (Petite/Normale/Grande), liseré, haptique, masquage plein écran, notifications dans l'île, Applis autorisées dans l'île, aperçu en direct. |

- L'île disparaît quand l'écran est éteint ou verrouillé, en plein écran (option), et se replace en rotation / changement de résolution.
- La fenêtre de l'île a **exactement la taille de la forme** (+ 8 dp pour l'ombre) : elle ne bloque jamais les touches ailleurs (`FLAG_NOT_FOCUSABLE`, `FLAG_NOT_TOUCH_MODAL`, zone extérieure active seulement dépliée).
- Notification persistante discrète : **Masquer / Afficher** et **Arrêter**.
- **Auto-diagnostic** au démarrage, à chaque allumage d'écran et une fois par heure. Jamais de crash (modules isolés + `// FRAGILE-OS:`).
- Mode démo : 8 scénarios d'activités avec données fictives (Rebel Yell – Billy Idol, minuteur 25:00, navigation, appel de Léa Martin, enregistrement, partage, note) + bouton « Simuler une alerte notification ».

## Ce que faisait la v1.1.0 (historique)

| État | Ce qui s'affiche |
|---|---|
| **Repliée** | Capsule noire opaque centrée en haut (110 × 31 dp, taille réglable), mini pochette au plus si une musique joue. Aucun texte de barre d'état, aucune notification dans la capsule. La vraie barre d'état est entièrement recouverte par le masque noir `#000000` ; la bande dessinée par l'appli montre l'heure et les icônes système à gauche et à droite de l'île. |
| **Tap : barre d'état** | L'île s'étire (ressort ≈ 0,45 s) en barre étroite ou pleine largeur selon l'arrangement : heure, 144Hz, notifications à gauche ; Bluetooth, alarme, vibreur, vitesse réseau, Wi-Fi, signal, batterie à droite. **Une seule rangée** d'icônes (celle de l'île) : la rangée système est sous le masque. |
| **Tap : carte musique** | Si un lecteur joue : pochette, titre, artiste, précédent / lecture-pause / suivant (vrais contrôles `MediaController`), barre de progression. La cloche bascule vers la barre d'état. |
| **Carte notification** | Icône de l'appli, nom, titre, extrait, actions si présentes, points des autres notifications. S'ouvre seule ~4 s à l'arrivée d'une notification, puis se replie. |
| **Deux îles** | Pilule principale + cercle/ovale détaché ; glissement horizontal pour échanger les deux activités. |
| **Replier** | Re-tap sur l'île, glissement vers le haut, ou tap n'importe où ailleurs (fenêtre transparente active seulement quand l'île est étirée). Détails en fondu + morphing. |

- L'île disparaît quand l'écran est éteint ou verrouillé, en plein écran (option), et se replace en rotation / changement de résolution.
- La fenêtre de l'île a **exactement la taille de la forme** (+ 8 dp pour l'ombre) : elle ne bloque jamais les touches ailleurs (`FLAG_NOT_FOCUSABLE`, `FLAG_NOT_TOUCH_MODAL`, touches hors forme transmises).
- Notification persistante discrète : **Masquer / Afficher** et **Arrêter**.
- Écran **Réglages** Compose : autorisations, mode démo, **Apparence et disposition** (thème, arrangement, taille, liseré, haptique, plein écran) avec aperçu en direct ; onglet **Diagnostic** (modules, Preuve d'affichage, lignes masque/rangée unique) ; onglet **Aide**.
- **Auto-diagnostic** au démarrage, à chaque allumage d'écran et une fois par heure. Jamais de crash (modules isolés + `// FRAGILE-OS:`).

## Captures d'écran v1.3.0

Toutes les captures **v1.3.0** (36 images) sont attachées à la release [`v1.3.0`](https://github.com/adultehugo-dotcom/red-magic-island/releases/tag/v1.3.0) (liste et méthode : [`docs/captures/LISEZMOI.md`](docs/captures/LISEZMOI.md)). Rendus JVM du vrai `IslandView` (1216 × 760 px, 520 dpi) : la fausse rangée système réelle est dessinée derrière et disparaît sous la bande noire opaque ; la rangée redessinée et l'île sont dessinées par-dessus.

| Fond clair : pilule | Carte musique | Deux activités | Navigation (pilule) | Navigation (carte) |
|---|---|---|---|---|
| ![Pilule](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-noir-apple-clair-pilule.jpg) | ![Carte](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-noir-apple-clair-carte.jpg) | ![Deux](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-noir-apple-clair-deux.jpg) | ![Nav pilule](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-activites-navigation-pilule.jpg) | ![Nav carte](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-activites-navigation-carte.jpg) |

| Verre (fond noir) : deux activités | Néon (fond noir) : carte | Fond noir : carte | Titre long (ellipse) |
|---|---|---|---|
| ![Verre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-verre-noir-deux.jpg) | ![Néon](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-neon-noir-carte.jpg) | ![Fond noir](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-noir-apple-noir-carte.jpg) | ![Titre long](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/v13-cas-titre-long-carte.jpg) |

| Planche d'ouverture (12 images) | Avant v1.2.0 / après v1.3.0 |
|---|---|
| ![Animation](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/animation-ouverture-carte-musique.jpg) | ![Avant/après](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.3.0/avant-apres-carte-musique.jpg) |

## Captures d'écran v1.2.0

Toutes les captures **v1.2.0** (23 images) sont attachées à la release [`v1.2.0`](https://github.com/adultehugo-dotcom/red-magic-island/releases/tag/v1.2.0) (liste et méthode : [`docs/captures/LISEZMOI.md`](docs/captures/LISEZMOI.md)). Rendu JVM du vrai code (`IslandView`, `StatusBarMaskView`) à la taille réelle du RedMagic 11 Pro (1216 × 760 px, 520 dpi), sur fond clair avec texte blanc et fausse barre réelle (22:48, 5G, batterie) visible autour de la pilule en mode Île iPhone.

| Île iPhone : pilule musique | Deux activités | Carte musique | Carte minuteur |
|---|---|---|---|
| ![Pilule musique](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/01-iphone-pilule-musique.jpg) | ![Deux activités](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/05-iphone-deux-activites.jpg) | ![Carte musique](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/07-iphone-carte-musique.jpg) | ![Carte minuteur](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/08-iphone-carte-minuteur.jpg) |

| Carte navigation | Carte appel | Carte enregistrement | Carte partage | Carte note |
|---|---|---|---|---|
| ![Navigation](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/09-iphone-carte-navigation.jpg) | ![Appel](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/10-iphone-carte-appel.jpg) | ![Enregistrement](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/11-iphone-carte-enregistrement.jpg) | ![Partage](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/12-iphone-carte-partage.jpg) | ![Note](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/13-iphone-carte-note.jpg) |

| Verre : carte musique | Néon : carte musique | Titre long (ellipse) | Barre noire (option) | Deux activités échangées |
|---|---|---|---|---|
| ![Verre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/16-iphone-verre-carte-musique.jpg) | ![Néon](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/18-iphone-neon-carte-musique.jpg) | ![Titre long](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/19-iphone-carte-musique-titre-long.jpg) | ![Barre noire](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/22-barre-noire-carte-musique.jpg) | ![Échangé](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/06-iphone-deux-activites-echange.jpg) |

Comparaison avant/après sur le même état musique : avant v1.1.0 (barre noire pleine largeur, icônes inventées) / après v1.2.0 (carte seule, fond réel visible autour) :

![Avant v1.1.0 / après v1.2.0](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.2.0/comparaison-avant-v1.1.0-apres-v1.2.0.jpg)

**Limite honnête** : ces captures sont des rendus JVM (`shaderEnabled = false`), le shader AGSL « Verre » n'y est donc pas exécuté (repli Canvas opaque du même thème). Le comportement réel sur le RedMagic 11 Pro (transparence par-dessus d'autres applis, ordre des couches, sources réelles d'activités, haptique, gestes) reste à confirmer sur le téléphone.

## Captures v1.1.0 (historique)

Toutes les captures v1.1.0 sont attachées à la release [`v1.1.0`](https://github.com/adultehugo-dotcom/red-magic-island/releases/tag/v1.1.0) (liste et méthode : [`docs/captures/LISEZMOI.md`](docs/captures/LISEZMOI.md)). Chaque scène est un rendu JVM du vrai code (`IslandView`, `StatusBarMaskView`, `StatusRowPainter`, `LayoutPolicy`) à la taille réelle du RedMagic 11 Pro (1216 × 760 px, 520 dpi), posé sur un fond clair avec texte blanc **et** une fausse rangée fantôme de barre d'état dessous : si le masque laissait passer quelque chose, elle serait visible.

| Noir Apple × Barre intégrée : replié | Étiré barre | Carte média | Carte notification |
|---|---|---|---|
| ![Replié](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-barre-integree-01-replie.jpg) | ![Barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-barre-integree-02-etire-barre.jpg) | ![Média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-barre-integree-03-media.jpg) | ![Notification](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-barre-integree-04-notification.jpg) |

| Île seule : replié | Barre | Média | Notification | Titres longs (ellipse) |
|---|---|---|---|---|
| ![Replié](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-ile-seule-01-replie.jpg) | ![Barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-ile-seule-02-etire-barre.jpg) | ![Média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-ile-seule-03-media.jpg) | ![Notification](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-ile-seule-04-notification.jpg) | ![Titres longs](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-ile-seule-07-media-titre-long.jpg) |

| Priorité notifications : replié | Barre | Média | Notification | Deux îles : replié | Échangé |
|---|---|---|---|---|---|
| ![Replié](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-priorite-notifications-01-replie.jpg) | ![Barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-priorite-notifications-02-etire-barre.jpg) | ![Média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-priorite-notifications-03-media.jpg) | ![Notification](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-priorite-notifications-04-notification.jpg) | ![Deux îles](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-deux-iles-05-deux-iles-replie.jpg) | ![Échangé](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-deux-iles-06-deux-iles-echange.jpg) |

| Deux îles : barre | Média | Notification | Verre : barre | Verre : média | Néon : barre | Néon : média |
|---|---|---|---|---|---|---|
| ![Deux îles barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-deux-iles-02-etire-barre.jpg) | ![Deux îles média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-deux-iles-03-media.jpg) | ![Deux îles notif](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/noir-apple-deux-iles-04-notification.jpg) | ![Verre barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/verre-barre-integree-02-etire-barre.jpg) | ![Verre média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/verre-barre-integree-03-media.jpg) | ![Néon barre](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/neon-barre-integree-02-etire-barre.jpg) | ![Néon média](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/neon-barre-integree-03-media.jpg) |

Comparaison avant/après sur le même état média (avant : capsule grise translucide v1.0.3 avec rangée fantôme, « Aide » lisible et frange ; après : Noir Apple opaque, une seule rangée, ellipse propre) :

![Avant v1.0.3 / après v1.1.0](https://github.com/adultehugo-dotcom/red-magic-island/releases/download/v1.1.0/comparaison-avant-v1.0.3-apres-v1.1.0.jpg)

**Limite honnête** : ces captures sont des rendus JVM (`shaderEnabled = false`), le shader AGSL « Verre » n'y est donc pas exécuté (repli Canvas opaque du même thème). Un émulateur AOSP Android 16 (1216 × 2688, 520 dpi) a aussi été lancé : capsule, carte média et carte notification réelles s'affichent correctement (aucune rangée fantôme), mais le service d'accessibilité AOSP ne liste pas la couche du masque (diagnostic « non vérifié », jamais « OK » à tort) et le rendu GPU réel (AGSL) n'a pas pu être contrôlé. Tout cela reste à confirmer sur le RedMagic 11 Pro.

## Installation (RedMagic 11 Pro de Hugo)

Même package `com.hugo.redmagicisland` et **même clé de signature** que la v1.0.0 : la mise à jour écrase l'ancienne version et garde les réglages.

1. Sur le téléphone, ouvrir la release : <https://github.com/adultehugo-dotcom/red-magic-island/releases/latest> et télécharger `red-magic-island-1.2.0.apk`, puis l'installer.
   Ou depuis le PC (téléphone branché) : `adb install -r -d red-magic-island-1.2.0.apk`.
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
   - `Placement retenu` = « au-dessus de la barre d'état (accessibilité…) — barre réelle recouverte par un masque noir » ;
   - `Masque barre d'état (couche)` et `Une seule rangée d'icônes` (lignes ajoutées en v1.1.0) ; ces lignes ne disent OK que si la couche réelle du masque est mesurée au-dessus de celle de la barre, sinon « non vérifié ».
   - `Plein écran détecté` : oui/non (masquage automatique).

### Masquer la vraie barre d'état : comment ça marche sur cette ROM

Sur `REDMAGICOS11.5.9MR1_EA`, `Settings.Global policy_control = immersive.status=*` **est ignoré par SystemUI** : la barre reste visible. Le mode immersif système reste proposé dans Réglages (section 4) mais le Diagnostic ne le marque OK que si la barre est réellement masquée.

La solution retenue : le service d'accessibilité ajoute
- une fenêtre **`TYPE_ACCESSIBILITY_OVERLAY`** (couche 31, au-dessus de la barre d'état) pour le **masque noir** plein largeur qui recouvre la vraie barre d'état (non tactile : le volet de notifications s'ouvre toujours en glissant depuis le haut) ;
- la fenêtre de l'île `TYPE_ACCESSIBILITY_OVERLAY`, au-dessus du masque, qui dessine la capsule opaque (Noir Apple, Verre ou Néon) et la bande d'icônes de l'appli. **Aucun trou** dans le masque : rien de la vraie barre d'état n'est visible, seule la rangée dessinée par l'appli l'est.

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
| L'île reste invisible ou le masque manque | Ouvrir Diagnostic → **Preuve d'affichage** (lignes « Fenêtre d'île vue (accessibilité) », « Dernier échec de retrait », « Fenêtres vues ») et envoyer un logcat filtré : `adb logcat -s RedMagicIsland`. |
| « Red Magic Island n'est plus compatible… » | **Ne doit plus apparaître** quand l'île est simplement arrêtée ou en mode démo. S'il apparaît, c'est qu'un module critique qui marchait avant échoue (notifications, service d'écoute…) : la notification et l'onglet Diagnostic donnent la liste. Envoyer ce texte à Freebuff. |
| L'île est masquée | Notification « Red Magic Island » → **Afficher**. |

## Technique

- **Langage** : Kotlin 2.2.20, AGP 8.13.2, Gradle 8.14.3, Compose BOM 2025.12.01, `minSdk 31`, `compileSdk = targetSdk = 36`, package `com.hugo.redmagicisland`, **versionCode 6 / versionName 1.2.0**.
- **Fenêtres** : `IslandService` (foreground service `specialUse`) + un `OverlayHost` (Context + WindowManager) :
  - mode accessibilité : `TYPE_ACCESSIBILITY_OVERLAY` (île, masque, fenêtre de tap extérieur), avec le **Context et le WindowManager d'`IslandAccessibilityService`** (jeton d'accessibilité) ; `IslandService` ne crée, ne met à jour et ne retire aucune vue d'accessibilité avec son propre WindowManager ;
  - repli : `TYPE_APPLICATION_OVERLAY` placé sous la barre d'état, avec le WindowManager d'`IslandService` ;
  - plan : `planWindowTypes` / `runOverlayPlan` (`core/DisplayPolicy.kt`) : accessibilité puis repli, chaque tentative utilise son propre hôte et nettoie ses fenêtres avec le WindowManager qui les a créées.
  Flags : `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_HARDWARE_ACCELERATED` (masque en plus `FLAG_NOT_TOUCHABLE`), gravité `TOP | CENTER_HORIZONTAL`. **Aucun flou système** : ni `FLAG_BLUR_BEHIND` ni `blurBehindRadius`. `StatusBarMaskView` (masque) est un rectangle `#000000` opaque (PixelFormat OPAQUE) de la taille exacte de la barre, **sans trou** ; il dessine par-dessus la bande d'icônes de l'île (`StatusRowPainter`, place libre `availSidePx` de chaque côté). L'île (`IslandView`) est ajoutée après le masque, donc au-dessus.
- **Service d'accessibilité** : `IslandAccessibilityService`, config `res/xml/island_accessibility_service.xml` (`flagRetrieveInteractiveWindows`, `canRetrieveWindowContent`). Il ne lit aucun texte : `onAccessibilityEvent` ne traite que `TYPE_WINDOWS_CHANGED` / `TYPE_WINDOW_STATE_CHANGED` pour la détection du plein écran (`IslandService.onWindowsChanged()`, anti-rebond 350 ms). Il sert d'autorisation `OP_CREATE_ACCESSIBILITY_OVERLAY` et de sonde réelle des fenêtres (`AccessibilityService.getWindows()`, `AccessibilityWindowInfo.getLayer()`, titre, bornes).
- **Preuve d'affichage** : `DisplayProof` (`core/Models.kt`), calculée par `IslandService.updateDisplayProof()` après ajout (500 ms et 1,4 s) et sur demande ; le verdict vient de `computeDisplayVerdict` (`core/DisplayPolicy.kt`). Elle déclenche le repli vérifié si `couche île ≤ couche barre d'état` alors que la barre est visible. Chaque preuve recalcule le diagnostic, et `IslandService.isIslandWindowVisibleNow()` vérifie la vue réelle (attachée, `isShown`, `windowVisibility == VISIBLE`, taille > 0).
- **Rendu** : vue custom `IslandView` (Canvas accéléré matériel, `RenderNode`/hardware) avec 3 thèmes (`core/Style.kt` : `IslandTheme`, `IslandSpec` dans `overlay/IslandStyle.kt`) et 4 arrangements (`IslandArrangement`, `LayoutPolicy`). **Noir Apple** et **Néon** sont dessinés en Canvas pur (corps noir opaque, liseré dégradé, reflet, ombre, ellipse propre). **Verre** ajoute le **shader AGSL `RuntimeShader`** (`overlay/GlassShader.kt`, API 33+) via `RenderEffect.createRuntimeShaderEffect` : réfraction de bord **sans dispersion chromatique** (un seul `content.eval`), reflets et grain discrets ; API 31-32 ou shader refusé : repli Canvas opaque du même thème. **Pas de flou système** (il floute tout l'écran derrière une fenêtre d'overlay) : les uniformes sont posés puis le `RenderEffect` est recréé à chaque changement, car Android copie les uniformes à la création de l'effet. Pas de MediaProjection. Journal interne : `OverlayLog` (tag logcat `RedMagicIsland`).
- **v1.2.0 — activités et mode Île iPhone** : `core/Activities.kt` (`LiveActivity`, `ActivityKind`, `ActivityClassifier`, `formatDuration`, `formatEta`), `IslandView` réécrit (pilule 120×34 dp, cercle 34 dp, cartes 88–148 dp, gestes, rendu des 7 types d'activité, onde animée), `StatusBarMaskView` simplifié (masque + heure/batterie façon iPhone, utilisé seulement en mode `BLACK_BAR`), `IslandService` adapté (masque conditionnel, activités, gestes, preuve), `Prefs.displayMode`/`notificationsInIsland`/liste blanche d'applis. `core/Style.kt` ajoute `IslandDisplayMode`. `LayoutPolicy`/`IslandArrangement`/`IslandStyle` conservés pour compatibilité.
- **Animations** : `SpringAnimation` / `SpringForce` (stiffness 520, damping 0.78 → ~0,45 s) pour largeur, hauteur, rayon et alpha ; ressort séparé pour le reflet directionnel ; deux îles et glissement horizontal. Aucun rendu au repos (invalidation seulement pendant l'animation ou au changement de données).
- **Données** : modules isolés dans `data/Modules.kt` (interface `IslandModule<T>`, `ModuleState.Ok/Ko`, `runModule` avec `try/catch(Throwable)`). Voir [`COMPATIBILITE.md`](COMPATIBILITE.md).
- **Alerte de compatibilité** : `data/AlertPolicy.kt` (`computeBroken`, `NEVER_ALERT_IDS = {service, overlay_attache}`). Seuls les modules critiques qui ont déjà fonctionné et échouent maintenant déclenchent l'alerte ; jamais quand l'île est désactivée ou en mode démo. L'ancienne notification (id 1002) est annulée dès que la liste redevient vide.
- **Ticker** : 1 Hz **seulement** quand l'île est dépliée, qu'un média joue ou qu'une activité est en cours ; sinon un réveil par minute (changement d'heure). L'onde animée tourne à ~30 i/s uniquement si visible et si la musique joue ou qu'un enregistrement tourne ; rien au repos.
- **Relance** : interrupteur = `Prefs.islandEnabled` (intention), l'appli relance le service tant qu'il est allumé (`LaunchedEffect` toutes les 1,5 s dans Accueil, `onResume`, `BootReceiver`, `START_STICKY`). Le service ne force jamais `islandEnabled` à vrai.
- **Mode démo** : 8 scénarios (`DemoScenario` : Musique, Musique + minuteur, Minuteur, Navigation, Appel, Enregistrement, Partage, Note tierce) avec « Rebel Yell – Billy Idol » et pochette générée, minuteur 25:00, appel de Léa Martin, etc. + bouton « Simuler une alerte notification » (carte legacy 4 s si l'option notifications dans l'île est activée). Aucune alerte de compatibilité en mode démo.

### Construire soi-même

```bash
# Android Studio régénère le wrapper (gradle/wrapper/gradle-wrapper.jar n'est pas versionné).
# En ligne de commande, avec Gradle 8.14.3 installé : `gradle wrapper --gradle-version 8.14.3`
./gradlew assembleRelease        # APK release signé -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest      # tests unitaires + rendu des captures docs/captures/*.jpg
./gradlew lintDebug              # lint Android
# ou, sans wrapper : gradle assembleRelease testDebugUnitTest lintDebug
```

Le workflow `.github/workflows/release.yml` (GitHub Actions, Gradle 8.14.3 + JDK 17) lance les tests, le lint, reconstruit l'APK signé et l'attache à la release sur un tag `v*`. Le workflow `attach-assets.yml` relance tests + lint, reconstruit l'APK signé et l'attache à la release `v1.3.0` avec les captures `docs/captures/v1.3.0/*.jpg` (notes dans `docs/release-v1.3.0.md`, référence Apple dans `docs/reference-apple.md`).

### Signature

L'APK release est signé avec `keystore/red-magic-island.jks` (alias `redmagicisland`), dont les mots de passe sont dans `keystore.properties`, tous deux commités volontairement pour que **toutes les versions gardent la même signature** (sinon Android refuse la mise à jour par-dessus). Empreinte SHA-256 du certificat :

```
f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402
```

Vérification : `apksigner verify --print-certs app-release.apk`.

### Arborescence

```
app/src/main/java/com/hugo/redmagicisland/
  core/      Models (DisplayProof, ActiveNotification, DiagStatus), Activities (LiveActivity, ActivityClassifier, ActivityMerge), IslandSpring, Prefs, DemoData (scénarios d'activités), Style (thèmes/modes/tailles), LayoutPolicy, DisplayPolicy
  data/      Modules (sources isolées, dont MaskModule), Repository (agrégat + notifications + auto-diagnostic), AlertPolicy
  service/   IslandService (overlay, masque, preuve, haptique, plein écran, auto-pop), IslandAccessibilityService, IslandNotificationsListener, BootReceiver
  overlay/   IslandView (thèmes, arrangements, deux îles, gestes, ressort), IslandStyle (specs + rangée d'icônes), GlassShader (AGSL Verre), StatusBarMaskView (masque opaque + bande)
  ui/        MainActivity (Compose : Accueil, Réglages/Apparence, Diagnostic, Aide)
  util/      Format, SystemActions
app/src/main/res/xml/island_accessibility_service.xml
COMPATIBILITE.md   guide des API, versions et replis pour la prochaine IA
docs/captures/     captures d'écran
keystore/          keystore de release
```

## Limites connues

- **Affichage au-dessus de la barre d'état** : dépend du service d'accessibilité (`TYPE_ACCESSIBILITY_OVERLAY`). Sans lui, l'île reste visible mais **sous** la barre d'état. Le comportement réel sur REDMAGICOS11.5.9MR1_EA est à confirmer avec la Preuve d'affichage après le test de Hugo (pas de vrai RedMagic ici ; émulateur AOSP testé partiellement). La couche du masque n'est lisible par le diagnostic que si Android la liste parmi les fenêtres d'accessibilité ; sinon la ligne dit « non vérifié » (jamais OK à tort).
- **La barre d'état est masquée visuellement**, pas supprimée du système : un glissement depuis le haut ouvre toujours le volet de notifications (le masque est non tactile). REDMAGICOS ignore `policy_control`.
- **Thème « Verre »** : le shader AGSL (réfraction de bord sans dispersion, reflets, grain) n'a pas pu être exécuté dans les rendus JVM ni vérifié sur le GPU RedMagic ; en cas de refus du shader, le repli Canvas opaque du même thème s'affiche. Le corps reste opaque (opacité ≥ 96 %), donc rien n'est lisible derrière.
- **La réfraction du shader agit sur le verre et son contenu**, pas sur une copie des pixels des autres applis : cela demanderait une capture d'écran permanente (MediaProjection) ou une lecture de l'arrière-plan impossible sans root.
- **Les écrans RedMagic** (démarrage auto, gel) utilisent des composants internes qui peuvent changer : l'appli tente plusieurs noms connus puis retombe sur les réglages Android génériques.
