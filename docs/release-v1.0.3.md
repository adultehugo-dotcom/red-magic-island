# Red Magic Island v1.0.3 — versionCode 4

Correctif des 3 problèmes constatés au test réel de la v1.0.2 sur le RedMagic 11 Pro
(NX809J, REDMAGICOS11.5.9MR1_EA, Android 16, 1216×2688 px, 520 dpi) : île invisible,
flou plein écran, Preuve d'affichage incohérente.

Même package `com.hugo.redmagicisland`, même clé de signature : l'APK s'installe par-dessus
les versions précédentes sans perdre les réglages.

## 1. Île invisible : le shader AGSL gardait des uniformes à zéro

**Cause réelle.** `IslandView.ensureShader()` créait le `RenderEffect` (`createRuntimeShaderEffect`)
**avant** de poser les moindres uniformes, puis `updateShaderUniforms()` ne faisait que
`setFloatUniform` sur le `RuntimeShader` déjà lié. Or Android **copie les uniformes au moment de
`createRuntimeShaderEffect`** : l'effet restait avec `center`, `halfSize`, `radius`, `sheen`, `band`
et `shadow` à 0. Dans le shader, tous les pixels tombaient dans la branche « ombre »
(`smoothstep(0, 0, ds)` = 0 → alpha 0) : la sortie était **transparente**. La fenêtre existait
(409×162 px à 0,0, couche 3, exactement la taille de l'île repliée), mais elle ne dessinait rien.
C'est aussi pourquoi l'aperçu du verre de l'Accueil paraissait vide sur la capture.

**Avant :** effet créé une fois avec des uniformes nuls, jamais recréé.
**Après :** `applyGlassEffect()` pose les uniformes puis **recrée et réinstalle** le `RenderEffect`
à chaque changement de géométrie, de taille, de reflet (`sheen`) ou de données, avec un cache des
dernières valeurs pour éviter les recréations inutiles. Le shader AGSL est durci (`max(band, 1.0)`,
`max(shadow, 0.001)`, `max(q, float2(0.0))`, hash sans zéro). Si le shader est refusé, repli sur le
verre Canvas (dégradés, liserés, reflet, ombre) : jamais d'écran vide.

## 2. Flou plein écran : le flou système derrière une fenêtre est global

**Cause réelle.** `syncIslandBlur()` ajoutait `FLAG_BLUR_BEHIND` + `blurBehindRadius` sur la
fenêtre de l'île. La documentation Android le dit : « Blur behind blurs the whole screen behind the
window ». Sur REDMAGICOS, ce flou a porté sur **tout l'écran** (même le contenu de l'appli et la
barre d'état), pas seulement sur la capsule de 409×162 px.

**Avant :** `FLAG_BLUR_BEHIND`, `blurBehindRadius`, `syncIslandBlur()`, `blurListener`,
`isBlurEnabled()`, `islandParams` mis à jour pour le flou.
**Après :** tout le flou système est supprimé du code. Aucune fenêtre ne porte `FLAG_BLUR_BEHIND`
ni `blurBehindRadius`. Le verre est dessiné entièrement par le shader AGSL de `IslandView`
(réfraction/lentille, dispersion chromatique, Fresnel + liseré, reflet directionnel, grain, ombre) ;
`IslandView.blurEnabled` vaut `false` par défaut. Le module Diagnostic « Flou d'arrière-plan système »
reste informatif et indique « disponible (non utilisé : verre dessiné par l'AGSL) ».

## 3. Masque noir absent et Preuve d'affichage incohérente

**Masque.** `statusBarVisibleForMask()` sautait l'ajout du masque quand la sonde d'accessibilité ne
confirmait pas la barre et que l'indice d'insets était faux (un `Service` peut recevoir 0 inset à
tort, et la liste de fenêtres peut être vide au premier instant). Le masque n'était alors jamais
ajouté. **Après :** le masque est ajouté dès que la hauteur de barre est connue (`> 0`), sans
dépendre de la sonde. Son trou est désormais un arrondi de la forme de la capsule (`clipOutPath`),
et non plus un rectangle.

**Preuve.** La capture montrait « Type : aucune / GONE (8) / île désactivée (aucune fenêtre) » avec,
dans la même preuve, « Fenêtres vues (accessibilité) : #4 'RedMagicIsland' 409x162@0 L=3 ». Cause :
au retrait, `cleanupPartialWindows()` appelait `removeView` (asynchrone : `ViewRootImpl.die(false)`
envoie un message différé), remettait `view` et `islandParams` à `null` tout de suite, puis
`updateDisplayProof()` lisait la sonde **avant** le retrait effectif. Cette preuve périmée restait
figée, car `refreshDisplayProofNow()` faisait `val i = instance ?: return` : service arrêté, aucune
preuve fraîche n'était recalculée à l'ouverture du Diagnostic.

**Après :**
- retrait **synchrone** par `removeViewImmediate` (repli `removeView` en cas de refus), toujours avec
  le `WindowManager` qui a créé la fenêtre ; si le retrait échoue, la vue est conservée dans
  `pendingRemovals`, retentée après 900 ms, et la raison + la pile d'appels sont enregistrées dans
  `IslandService.lastRemoveError` via `formatRemovalError()` ;
- la Preuve d'affichage contient deux nouvelles lignes : « Fenêtre d'île vue (accessibilité) »
  (OUI (couche N) / non) et « Dernier échec de retrait » (raison + 5 premières frames de la pile, ou
  « aucun ») ;
- `computeDisplayVerdict()` ne dit **jamais** « aucune fenêtre » si la sonde d'accessibilité voit
  `RedMagicIsland` : le type devient « fenêtre d'île vue par l'accessibilité (non suivie par le
  service) » et le placement explique « île désactivée, mais fenêtre d'île encore vue par
  l'accessibilité (couche N) — retrait non confirmé / retrait en échec : … » ;
- `refreshDisplayProofNow()` recalcule une preuve fraîche même service arrêté (`buildStoppedProof()`),
  et une revérification différée (350 ms, 2 fois max) a lieu si `view == null` alors que la sonde voit
  encore l'île ;
- les modules « Fenêtre de l'île affichée » et « Service d'accessibilité » ne disent plus « île
  désactivée (aucune fenêtre) » quand la fenêtre est encore vue.

## Journal interne (logcat)

Tag **`RedMagicIsland`** : chaque `addView`, `updateViewLayout`, `removeView`/`removeViewImmediate`
(y compris les échecs et les nouveaux essais) est journalisé avec le titre de la fenêtre, le type
(`TYPE_ACCESSIBILITY_OVERLAY` / `TYPE_APPLICATION_OVERLAY`), l'hôte (`AccessibilityService` ou
`IslandService`), le `WindowManager` utilisé (classe + identité `@hex`) et la taille/position/flags.
Aussi journalisés : `showOverlay` (plan), `attemptAddWindows` (OK/ÉCHEC), `hideOverlay`,
`dropAccessibilityWindows`, `handleAccessibilityChanged`, `onCreate`/`onDestroy`.

## Tests faits ici (et limites)

- **37 tests unitaires JUnit OK** (dont 18 `DisplayPolicyTest`, 4 nouveaux : fenêtre vue par
  l'accessibilité jamais décrite comme « aucune fenêtre », fenêtre non suivie quand l'île est
  active, échec de retrait nommé avec raison + pile, nouvelles lignes de la Preuve).
- `lintDebug` : 0 erreur. `assembleRelease` : APK signé, **versionCode 4 / versionName 1.0.3**,
  signature SHA-256 `f497bdae…a36402` (même clé).
- **Pas testé sur un vrai RedMagic, ni sur émulateur** (aucun téléphone ni émulateur disponible
  ici). Le rendu AGSL réel (réfraction, liseré, reflet, ombre), la suppression effective du flou
  plein écran, la présence du masque et l'ordre des couches restent à confirmer sur le téléphone
  de Hugo avec les étapes ci-dessous.

## Installation

1. Télécharger `red-magic-island-1.0.3.apk` ci-dessous, puis l'installer sur le téléphone
   (même package, même clé : mise à jour directe, réglages et service d'accessibilité conservés).
2. Ou depuis le PC, téléphone branché (débogage USB) :
   ```
   adb install -r -d red-magic-island-1.0.3.apk
   ```
3. Rien à refaire dans Réglages (Réglages, Diagnostic et Aide n'ont pas été modifiés). Vérifier
   simplement que « Afficher l'île » est allumé et que le service d'accessibilité est connecté.

## Étapes de test

1. Sur l'accueil, activer « Afficher l'île ». Attendu : la **capsule de verre seule** apparaît en
   haut au centre (110×34 dp, liseré clair, ombre), la **barre d'état est recouverte par le masque
   noir** (un trou arrondi laisse voir l'écran sous la capsule), et **le reste de l'écran reste net**
   (aucun flou, aucune pixellisation).
2. Toucher la capsule : elle s'étire en barre d'état (heure, 144Hz, icônes…) puis carte musique si
   un lecteur joue ; re-toucher ou toucher ailleurs pour replier. L'aperçu du verre sur l'Accueil doit
   maintenant montrer la capsule dessinée (plus de zone vide).
3. Couper « Afficher l'île » : la capsule et le masque disparaissent, la barre d'état réelle revient,
   l'écran reste net.
4. Ouvrir **Diagnostic → Preuve d'affichage**. Attendu quand l'île est allumée :
   - `Type de fenêtre` = `TYPE_ACCESSIBILITY_OVERLAY (accessibilité)` ;
   - `Fenêtre attachée` = oui, `Visible (isShown)` = oui, `windowVisibility` = `VISIBLE (0)` ;
   - `Dernière erreur addView` = aucune, `Dernier échec de retrait` = aucun ;
   - `Fenêtre d'île vue (accessibilité)` = OUI (couche N) ;
   - `Couches (accessibilité)` : île > barre d'état, `Au-dessus de la barre d'état` = OUI ;
   - `Placement retenu` = « au-dessus de la barre d'état (accessibilité, couche … > couche barre …) —
     barre réelle recouverte par un masque noir ».
   Île coupée : `Fenêtre d'île vue (accessibilité)` = non, `Type` = aucune, `Placement` = « île
   désactivée (aucune fenêtre) ». Si la fenêtre résistait au retrait, la preuve afficherait
   « île désactivée, mais fenêtre d'île encore vue par l'accessibilité (couche N) — retrait non
   confirmé / retrait en échec : … » et ne dirait jamais « aucune fenêtre ».

## Vérifications adb (PC, téléphone branché)

Journal interne de l'appli :

```bat
adb logcat -c
adb logcat -s RedMagicIsland
```

(Puissance / Linux : `adb logcat -s RedMagicIsland` identique.) Activer/couper « Afficher l'île »
pendant que la commande tourne : on doit lire les lignes `addView 'RedMagicIslandMask' …`,
`addView 'RedMagicIsland' …`, `attemptAddWindows OK`, puis `removeViewImmediate 'RedMagicIsland' OK`.

Fenêtres réelles :

```bat
adb shell dumpsys window windows | findstr /i "RedMagicIsland StatusBar"
```

```powershell
adb shell dumpsys window windows | Select-String -Pattern "RedMagicIsland|StatusBar"
```

```bash
adb shell dumpsys window windows | grep -iE "RedMagicIsland|StatusBar"
```

À lire : `RedMagicIsland`, `RedMagicIslandMask` et `RedMagicIslandOutside` de type **2032**
(`TYPE_ACCESSIBILITY_OVERLAY`), avec `mToken` non nul ; `RedMagicIsland` 409×162 px à 0,0 pour la
capsule repliée ; la fenêtre `StatusBar` en dessous dans l'ordre des couches ; après extinction de
l'interrupteur, plus aucune fenêtre `RedMagicIsland*` (si une reste, la preuve le dit et le logcat
donne la raison + la pile du retrait).

Autres contrôles utiles :

```bash
adb shell settings get secure enabled_accessibility_services
adb shell settings get global policy_control
adb shell appops get com.hugo.redmagicisland SYSTEM_ALERT_WINDOW
```

## Ce qui n'a pas été touché

Réglages, Aide, structure de l'onglet Diagnostic (seules les deux lignes de preuve ajoutées et les
textes des modules d'état changent), service d'accessibilité et masque noir conservés, île ni
désactivée ni supprimée, aucun autre projet modifié.

## Limites honnêtes

- Aucun test sur le téléphone de Hugo ni sur émulateur : je ne peux pas montrer de capture réelle
  du nouveau rendu. Les preuves sont : le code avant/après, les 37 tests unitaires, le lint, l'APK
  signé.
- Le comportement exact du `RuntimeShader` sur le GPU RedMagic (recompilation du `RenderEffect` à
  chaque changement) n'est pas mesuré ici ; si le shader était refusé par le moteur graphique, le
  repli Canvas dessine quand même la capsule.
- `AccessibilityWindowInfo.getLayer()` reste un ordinal parmi les fenêtres rapportées par le
  service d'accessibilité (pas la couche WMS exacte) ; la preuve continue de le nommer « couche ».
