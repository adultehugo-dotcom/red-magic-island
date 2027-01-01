# Red Magic Island v1.1.0 — versionCode 5

Refonte graphique et fonctionnelle après la vidéo de test de la v1.0.3 sur le RedMagic 11 Pro
(NX809J, REDMAGICOS11.5.9MR1_EA, Android 16, 1216×2688 px, 520 dpi, barre 107 px).
Même package `com.hugo.redmagicisland`, même keystore, même signature (`f497bdae…a36402`) :
l'APK s'installe par-dessus la v1.0.3 sans perdre les réglages.

## Défauts de la vidéo corrigés

- **Barre d'état fantôme et contenu lisible à travers** : le masque est désormais une vue **noire opaque `#000000`** (`PixelFormat.OPAQUE`) de la taille exacte de la barre (hauteur lue dynamiquement, 107 px sur le RedMagic 11 Pro, toute la largeur, y = 0). **Aucun trou** : la bande d'icônes est dessinée par-dessus le masque, seule la rangée de l'île est visible. La capsule, les cartes et la bande sont opaques : plus de « Aide », d'heure en double ni de texte d'appli lisibles derrière/à travers.
- **Rendu façon Apple par défaut (« Noir Apple »)** : corps noir profond `#000000`, coins continus, fin liseré clair en haut, légère courbure de lumière, ombre douce, texte et icônes blancs. Plus de capsule grise translucide.
- **Frange arc-en-ciel supprimée** : le shader AGSL « Verre » n'a plus de dispersion chromatique.
- **Textes propres** : ellipse « … » sur une seule ligne (titres, artistes, extraits, actions) ; carte étroite adaptée sans coupure sèche.
- **Étoile blanche en haut à droite supprimée**.
- **Contenu d'appli recouvert proprement** (capsule et cartes opaques, contenu dessous).

## Nouveautés

- **3 thèmes** (Réglages → Apparence et disposition, mémorisés, aperçu direct) : **Noir Apple** (défaut), **Verre** (noir profond opaque ≥ 0,96, réfraction de bord AGSL sans dispersion, reflets discrets), **Néon** (corps noir, liseré et accents cyan → violet, textes blancs).
- **4 arrangements**, chacun avec chaque thème :
  1. **Barre noire intégrée** : bande pleine largeur, île au centre, heure/notifications à gauche, batterie/réseau/signal à droite.
  2. **Île seule** : île centrée, icônes système dans la bande à gauche et à droite ; elles se resserrent en points quand l'île s'étire, sans jamais passer dessous.
  3. **Priorité notifications** : l'île s'ouvre sur la dernière notification (icône, appli, titre, extrait, actions), les autres en points ; ouvrir l'île les minimise.
  4. **Deux îles** : pilule principale + cercle/ovale détaché ; glissement horizontal (ou appui sur le cercle) pour échanger.
- **Carte notification automatique** : une nouvelle notification étire seule l'île ~4 s, puis retour replié ; notifications en attente en points / « +N ».
- **Retour haptique léger** ouverture/fermeture, désactivable.
- **Masquage automatique en plein écran** (jeu, vidéo, immersif) : détection quand aucune fenêtre de barre d'état n'est listée et qu'une appli occupe ≥ 92 % de l'écran ; option « Garder l'île en plein écran » ; masquage manuel dans la notification.
- **Réglages** : thème, arrangement, taille (Petite / Normale / Grande), épaisseur du liseré, haptique, garder en plein écran, **aperçu en direct** des 5 états (replié, barre, média, notification, deux îles) sur fond clair avec texte blanc.
- **Diagnostic honnête** : nouvelles lignes « Masque barre d'état (couche) », « Une seule rangée d'icônes », « Plein écran détecté » ; jamais OK sans mesure réelle ; `policy_control` reste KO quand la ROM l'ignore.

## Preuves faites ici

- `./gradlew assembleRelease` : APK signé **versionCode 5 / versionName 1.1.0**, signature SHA-256 `f497bdae8dcf4540f9f9f09ce513ea91974aacdf614d539105090f4b80a36402`, `aapt2 dump badging` vérifié (package, version, permission VIBRATE).
- `./gradlew testDebugUnitTest` : **47 tests OK** — dont 7 `StyleLayoutTest` et 22 `IslandScreenshotTest` (contrôle d'opacité du corps sur fond blanc pur pour les 3 thèmes × 4 états, captures 1216×760 @ 520 dpi avec fausse barre fantôme et texte blanc derrière).
- `./gradlew lintDebug` : 0 erreur.
- **Captures** : 27 images `noir-apple-*` (4 arrangements × états + deux îles échangé), `verre-*` et `neon-*` (barre + média), et `comparaison-avant-v1.0.3-apres-v1.1.0.jpg`. Jointes à cette release.
- **Émulateur AOSP Android 16 x86_64** (1216×2688 @ 520 dpi) : service d'accessibilité + overlay lancés ; capsule repliée, carte média et carte notification réelles correctes, aucune rangée fantôme, contenu d'appli non lisible à travers, texte tronqué proprement.

## Ce qui n'a pas pu être testé (pas de vrai RedMagic 11 Pro)

- Rendu GPU réel du thème **Verre** (shader AGSL) et son repli : les captures JVM et l'émulateur logiciel ne l'exécutent pas visuellement (repli Canvas opaque du même thème).
- Ordre exact des couches sur REDMAGICOS : sur l'émulateur AOSP, la couche du masque n'est pas listée par le service d'accessibilité ; le diagnostic affiche alors « non vérifié » (jamais « OK » à tort). Envoyer les lignes « Fenêtres vues (accessibilité) » si c'est le cas sur le téléphone.
- Hauteur réelle 107 px (lue dynamiquement), détection plein écran RedMagic, haptique réelle, gestes deux îles au doigt, sélection des thèmes/arrangements sur le téléphone.

## Installation

1. Télécharger `red-magic-island-1.1.0.apk` ci-dessous et l'installer par-dessus la v1.0.3 (réglages et service d'accessibilité conservés).
2. Ou depuis le PC : `adb install -r -d red-magic-island-1.1.0.apk`.
3. Vérifier que « Afficher l'île » est allumé et le service d'accessibilité connecté.

## À vérifier sur le téléphone

1. Capsule repliée sur une appli claire avec texte blanc : capsule noire opaque, une seule rangée d'icônes (heure + batterie de l'appli), aucune icône fantôme autour/derrière/à travers.
2. Carte média sur appli claire : plus de texte lisible à travers, plus de frange, titres longs avec « … ».
3. Réglages → Apparence et disposition : Noir Apple / Verre / Néon, 4 arrangements, taille, liseré, haptique, plein écran ; l'aperçu direct suit, les choix sont mémorisés.
4. Deux îles : glisser horizontalement pour échanger.
5. Envoyer une vraie notification : l'île s'étire seule ~4 s puis revient.
6. Ouvrir un jeu/vidéo plein écran : l'île se masque puis revient.
7. Diagnostic → Preuve d'affichage : lignes « Masque barre d'état (couche) » et « Une seule rangée d'icônes ».

## Notes techniques

- Détails API/replis : `COMPATIBILITE.md`. Référence Apple : `docs/reference-apple.md`. Méthode des captures : `docs/captures/LISEZMOI.md`.
- Modules isolés try/catch et points `// FRAGILE-OS:` conservés/étendus. Aucun autre projet modifié.
