# Red Magic Island v1.4.0 — versionCode 8

Réarchitecture complète de l'île (façon Dynamic Island d'Apple) : surface, physique, machine à quatre états, gestes, modèles d'activités et intégration plein écran / barre d'état.
Même package `com.hugo.redmagicisland`, même keystore et même signature que la v1.3.0 : l'APK s'installe par-dessus sans perdre les réglages.
**Portée honnête** : tout ce qui est décrit ici est compilé et vérifié par des tests JUnit / Robolectric sur la vraie `IslandView` (rendu Canvas). Aucun téléphone physique n'a été utilisé pour cette version : les points « À vérifier sur le téléphone » en bas de page ne sont **pas** prouvés.

## 1. Surface et rendu

- **Ancre caméra matérielle** : `IslandService.updateMetrics()` lit les vrais rectangles `DisplayCutout.boundingRects` et calcule l'ancre avec `cutoutAnchor()` (centre, largeur, hauteur). La fenêtre de l'île est décalée horizontalement sur cette ancre (`p.x = islandAnchorCenterXPx() − écran/2`) et la pilule dormante épouse le cutout (`dormantWidthDp()` = largeur du cutout + 28 dp, minimum 104 dp). Caméra sous l'écran (RedMagic 11 Pro : aucun rectangle déclaré) → ancre au centre haut de l'écran.
- **Noir OLED pur, zéro bord** : en pilule, dormant et nœud, le corps est **#000000 opaque**, sans liseré, sans ombre, sans reflet externe. Les anciens gris `#1C1C1E` / `#2C2C2E` ne servent plus que de fond de bouton **à l'intérieur** d'une carte ouverte.
- **Verre noir 95 % + reflets uniquement en carte** : le corps est dessiné à `#000000` opaque (alpha 255) en pilule / nœud, et à **alpha 242 (95 %)** (`glassBodyAlpha()`) en carte étirée, sur la fenêtre `TRANSLUCENT` de l'île : le contenu de l'appli transparaît à ~5 % (vérifié sur fond magenta : rouge ≈ 13/255). Reflets internes et liseré spéculaire dosés par `specularStrengthFor(expansion)` (nuls en pilule, pleins en carte), ombre portée douce seulement quand la carte est ouverte. **Limite honnête** : le flou d'arrière-plan système (derrière la fenêtre) n'est pas appliqué — sur REDMAGICOS `FLAG_BLUR_BEHIND` floute tout l'écran ; seul le contenu de la carte est flouté pendant le morphing (8 px → 0). Thèmes Noir Apple / Verre / Néon conservés pour la carte.
- **Coins continus** : `cornerRadiusPx(expansion, hauteur, densité)` interpole sans palier du rayon pilule (`hauteur / 2`) au rectangle arrondi **40 dp** (`EXPANDED_RADIUS_DP`, dans la plage 36–44 demandée).

## 2. Physique et animation

- **Ressort Apple** (`core/IslandSpring.kt`) : masse **1,0**, raideur **320**, amortissement **28** → fraction d'amortissement **0,783** (plage 0,78–0,85), réponse **0,351 s** (plage 0,35–0,45 s), micro-dépassement **~1,9 %** vers **0,28 s**, stabilisation à ±1 % en ~0,33 s. `SpringAnimation` reste piloté par le Choreographer (120/144 Hz).
- **Étirement directionnel** : `IslandSpring.stretchFor(vitesse)` (±4,5 % max, atténué sur 48 ms) étire la largeur (et légèrement la hauteur) le long de l'axe du morphing, en ouverture comme en repli.
- **Contenu synchronisé** : échelle **0,85 → 1,0** (`contentScaleFor`), fondu croisé pilule/carte, et **flou gaussien 8 dp → 0** (`contentBlurPxFor`) appliqué par un `RenderNode` + `RenderEffect.createBlurEffect` (API 31+) ; repli propre en fondu + échelle si l'effet est refusé.
- **Nœud liquide** : le nœud trailing de **36 dp** se détache à **8 dp** de la pilule (`NODE_DIAMETER_DP`, `NODE_GAP_DP`) ; un pont visqueux en courbe de Bézier (`drawLiquidBridge`) relie pilule et nœud pendant le détachement / rattachement, piloté par le ressort de présence `secondPresence`.

## 3. Machine à quatre états

`islandPhase(expanded, hasPrimary, hasSecondary)` (pur, testé) : `DORMANT` → `COMPACT_SINGLE` → `MINIMAL_DUAL` → `EXPANDED`.

| État | Géométrie (dp) | Contenu |
|---|---|---|
| Dormant | pilule collée à la caméra, 36 dp de haut, 104 dp de large (ou cutout + 28 dp) ; phase calculée sur `state`, donc bien retrouvée après la fin de la dernière activité | rien, noir pur |
| Compact simple | pilule 128 × 36 dp, coins pilule | emplacement gauche (pochette / glyphe) + droite (onde, durée, distance, %) |
| Minimal double | pilule 128 dp + nœud détaché 36 dp, écart 8 dp | nœud = 2ᵉ activité (anneau, compteur) |
| Étendu | **92 %** de la largeur d'écran, hauteur **140–220 dp** selon le type, rayon 40 dp | carte interactive complète |

## 4. Gestes

- **Appui simple** : ouvre l'appli liée (ou la notification en carte notification) ; sur le nœud détaché : ouvre / déplie la 2ᵉ activité. En mode démo, replie simplement la carte.
- **Appui long (> 300 ms)** : `LONG_PRESS_MS = 300`, clic haptique net (`HapticFeedbackConstants.CLOCK_TICK`) puis petit retour du service ; déplie la carte. Un mouvement annule l'appui long.
- **Repli** : appui hors de la carte (fenêtre extérieure), glissement vers le haut (> 34 dp) sur la carte, ou **inactivité de 8 s** (`INACTIVITY_TIMEOUT_MS`) : toute carte dépliée à la main se replie seule vers Compact / Minimal ; chaque interaction (action, commande média) relance le délai. Les bannières éphémères (4,5 s) et les notifications se replient aussi automatiquement.
- **Glissement horizontal** : avec deux activités → échange pilule / nœud (`onSwitchActivity`, ressort 400 ms) ; avec une seule → masque l'activité (elle continue en arrière-plan, elle revient si son contenu change ou après disparition).
- **Retour tactile** : échelle **0,96** (`PRESS_SCALE`) pendant l'appui, appliquée au dessin (la fenêtre ne bouge pas).
- **Rubber-band** : `rubberBand(delta, 28 dp)` résiste au glissement au-delà des limites, sans jamais dépasser la course limite (testé jusqu'à 50 000 px).

## 5. Modèles fonctionnels

- **Média** : compact = pochette + **onde 6 barres** réactive, teintée de la couleur dominante de la pochette (`dominantArtColor()`) ; étendu = pochette 60 dp, titre, artiste, badge de sortie (AirPods Pro…), scrubber glissable avec temps écoulé / restant, précédent / lecture-pause / suivant.
- **Navigation** : compact = flèche de manœuvre + distance, ETA en trailing ; étendu = bannière de manœuvre, nom de rue, guidage de voie (3 cases, voie active en bleu), progression, distance + durée + heure d'arrivée, pastilles d'action (dont fin d'itinéraire en rouge).
- **Appels** : compact = avatar / combiné vert + durée, onde vocale vivante ; étendu = initiales ou photo, nom, badge de source (« Téléphone », « WhatsApp »…), mute, haut-parleur, raccrocher rouge.
- **Minuteur / chrono** : compact = anneau ambre + icône, compte à rebours **monospace tabulaire** `MM:SS` ; étendu = grand compte à rebours, libellé, pause/reprendre, annuler (`X`).
- **Alertes système** : charge (anneau batterie animé + %), sonnerie (cloche, silencieux / vibreur / son), transfert (anneau radial + %), accessoire Bluetooth (glyphe qui oscille + batterie), paiement NFC (coche), biométrie (coche badgée). Bannières éphémères déduites des instantanés réels par `pulsesFromSnapshot()` (début de charge, changement de sonnerie, connexion Bluetooth) : affichées **4,5 s** puis retirées automatiquement.
- **Live Activities** : course VTC (compte à rebours, étapes assigné / en approche / arrivé), livraison (barre de progression, étapes), score en direct (PSG – OM, 2:1, minute), vol (AF 1234 · CDG → NCE, porte B12, badge compagnie).
- **Confidentialité** : micro (point orange + onde), caméra (point vert), enregistrement d'écran (pastille rouge qui pulse + chrono + bouton Arrêter), partage de connexion (lien bleu), mémo vocal (onde) — tous dessinés **dans** la pilule noire.
- **Scénarios de démo** : 21 scénarios (les 8 historiques + 13 nouveaux) dans `DemoData`, visibles dans l'écran Démo de l'appli.

## 6. Transparence, plein écran et barre d'état

- **Plein écran** : la fenêtre « bande » (`maskView`, bande noire opaque + rangée redessinée) est **réellement retirée du WindowManager** (`applyBandPolicy()`, `bandShouldShow(fullscreenDetected, shadeOpen)`) dès que le plein écran est détecté — pas seulement passée en `View.GONE`, car une fenêtre opaque `PixelFormat.OPAQUE` peut conserver son dernier tampon noir. La fenêtre de l'île est `TRANSLUCENT` et transparente autour de la forme, l'ancre et la position de la pilule sont conservées (`bandOffsetPx`), donc l'appli passe autour de la pilule sans aucune bande ni zone morte. La bande est réajoutée dès que le plein écran se termine. Sans activité, l'option « Masquer en plein écran » existante reste active ; avec une activité, l'île reste visible, seule la bande disparaît.
- **Tiroir de notifications / réglages rapides** : quand la sonde d'accessibilité signale le tiroir ouvert (`shadeOpen`), l'île **se retire entièrement** (`islandShouldRetreatForShade`, `hideOverlay()`) pour ne jamais recouvrir les icônes système ni la poignée de geste ; elle revient à la fermeture. Aucun masquage « plein écran » n'est déclenché tiroir ouvert.

## 7. Preuves

- `V14DynamicIslandTest` : machine à 4 états, dimensions (36 / 8 dp, 92 %, 140–220 dp, verre 95 %), ancre caméra (`cutoutAnchor`, dormance), rayons continus, échelle 0,85→1 et flou 8 px→0, ressort (masse / raideur / amortissement / réponse / fraction), étirement borné, intégrateur numérique (micro-dépassement puis convergence), rubber-band, bannières système (charge / sonnerie / Bluetooth), politique bande + tiroir, classifieur des 13 nouveaux types, ordre de priorité.
- `V14ScreenshotTest` (Robolectric NATIVE, 1216 × 760 px, 520 dpi) : géométrie réelle (dormant 104 × 36 dp, compact 128 × 36 dp, nœud 36 dp à 8 dp, carte 92 % / 140–220 dp / rayon 40 dp), pilule **#000000 sans liseré** sur fond magenta, carte de verre 95 % (translucidité réelle mesurée) avec contrôles média tactiles, plein écran **sans bande** (pixels identiques au fond seul hors forme), ancre caméra décalée (pilule + rangée suivent l'ancre), retour de phase après repli (Étendu → Compact → Dormant), appui long à 300 ms et rubber-band au toucher.
- **42 captures** dans `docs/captures/v1.4.0/` : 4 états fondamentaux, média, navigation, appel, minuteur, 9 alertes / Live Activities, 3 indicateurs de confidentialité (compact + étendu chacun), 3 captures plein écran (dont fond clair), planche de morphing. Ce sont des **rendus JVM** de la bande supérieure (1216 × 760 sur un écran 1216 × 2688), **pas des captures du téléphone**.
- Captures historiques v1.3.0 conservées dans `docs/captures/v1.3.0/`.

## À vérifier sur le téléphone (non testé ici)

- Position réelle de la fenêtre sur l'ancre `DisplayCutout` du RedMagic 11 Pro (caméra sous l'écran : ancre centrée) et sur un appareil à poinçon décalé.
- Flou gaussien réel du contenu via `RenderNode` + `RenderEffect` (le rendu JVM ne l'exerce pas ; en cas de refus, repli automatique en fondu + échelle).
- Comportement réel du tiroir de notifications (retrait puis retour de l'île), bascule plein écran ↔ normal, et absence de clignotement.
- Fluidité 120/144 Hz du morphing et de l'étirement directionnel.
- Bannières éphémères sur événements système réels (branchement chargeur, sonnerie, Bluetooth) et leur disparition après 4,5 s.
- Rendu des glyphes des nouvelles activités sur écran physique (tailles, contraste).
