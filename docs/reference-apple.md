# Référence Apple — Dynamic Island (retenu pour Red Magic Island v1.1.0)

Sources consultées le 1er janvier 2027 :

- Apple Human Interface Guidelines — Live Activities : https://developer.apple.com/design/human-interface-guidelines/live-activities
- Apple ActivityKit — Displaying live data with Live Activities : https://developer.apple.com/documentation/activitykit/displaying-live-data-with-live-activities
- Apple — Live Activities Q&A (présentations et dimensions) : https://developer.apple.com/news/?id=qpqf1gru
- SwiftUI — `isDynamicIslandLimitedInWidth` : https://developer.apple.com/documentation/swiftui/environmentvalues/isdynamicislandlimitedinwidth
- WWDC23 — Design dynamic Live Activities : https://developer.apple.com/videos/play/wwdc2023/10194

## Ce que dit Apple

- Quatre présentations d'une Live Activity : **compacte**, **minimale**, **étendue**, écran verrouillé.
  - **Compacte** : une seule activité, deux vues (leading et trailing) de part et d'autre de la caméra TrueDepth ; les deux forment un ensemble cohérent et montrent l'essentiel.
  - **Minimale** : plusieurs activités ; une reste attachée à l'île, une ou deux autres apparaissent **détachées**, en cercle ou en ovale selon le contenu.
  - **Étendue** : obtenue par appui ; plus d'information et commandes essentielles. Une alerte affiche directement la vue étendue.
  - « Carte média » et « notification » ne sont pas des présentations Live Activity définies par la HIG (Now Playing et alertes système sont des expériences distinctes).
- **Couleurs** : dans la Dynamic Island, le fond est **noir opaque** ; les couleurs de fond ne sont pas personnalisables (compacte, minimale, étendue). Texte et contenu doivent rester très lisibles ; sur fond sombre, liseré cohérent avec le contenu.
- **Dimensions (points, iPhone 430 × 932 pt et 393 × 852 pt)** : compacte leading/trailing 62,33 × 36,67 pt et 52,33 × 36,67 pt ; minimale 36,67–45 × 36,67 pt ; étendue 408 × 84–160 pt et 371 × 84–160 pt ; vue minimale de secours 28 × 28 pt en largeur limitée.
- **Coins** : Apple ne publie pas de rayon numérique. La HIG demande des coins **continus et concentriques** (`ContainerRelativeShape` en SwiftUI), avec des marges régulières.
- **Animations** : Apple décrit une île « élastique » ; les transitions d'extension/contraction font partie de l'expérience ; durée maximale **2 s** pour les mises à jour ; pas de spécification publique de courbe ou de ressort (nous utilisons un ressort physique : raideur 520, amortissement 0,78, ~0,45 s).
- **Texte** : montrer l'essentiel d'abord, texte grand et de graisse au moins moyenne ; en largeur limitée, abréger ou représenter graphiquement plutôt que couper ; SwiftUI fournit des vues leading/trailing adaptées et une vue minimale si la place manque.

## Ce que Red Magic Island v1.1.0 en a retenu

| Point Apple | Application dans l'appli |
|---|---|
| Fond **noir opaque** dans la Dynamic Island | Thème par défaut **« Noir Apple »** : corps `#000000` à 100 %, aucun flou, aucun trou dans le masque. « Verre » et « Néon » gardent un corps noir opaque (base noire + teinte) : rien de l'appli derrière n'est lisible. |
| Liseré clair sur le bord haut, ombre douce dessous | Fin liseré dégradé (plus clair en haut, réglable de 0,8 à 2,2 dp), légère courbure de lumière en haut, ombre portée douce sous la capsule/carte. |
| Compacte : deux contenus de part et d'autre de la caméra | **Arrangement « Île seule »** : l'île noire au centre ; la bande affiche l'heure et les notifications à gauche, batterie/réseau/signal à droite. Repliée, la capsule ne montre qu'un mini indicateur média (jamais d'heure, de batterie ni de notification). |
| Minimale : activité attachée + cercle détaché | **Arrangement « Deux îles »** : pilule pour l'activité principale (musique ou notification) + cercle détaché pour la seconde ; glissement horizontal (ou appui sur le cercle) pour échanger. Repliée : petite pilule + cercle. |
| Étendue : plus d'information et commandes | **Barre d'état étirée** (une seule rangée d'icônes, celle de l'île), **carte média** (pochette, titre, artiste, précédent/lecture/suivant, progression) et **carte notification** (icône, appli, titre, extrait, actions). |
| Texte grand, lisible, jamais coupé sèchement | Textes blancs purs, titres en gras, ellipse propre « … » sur une ligne (titre, artiste, extrait, actions) ; en carte étroite, la pochette et les commandes se réduisent pour laisser la place au texte. |
| Coins continus | Capsule à coins pleinement arrondis ; cartes média/notification à grand rayon (28–32 dp selon le thème), liseré et contenu concentriques. |
| Transitions élastiques courtes (< 2 s) | Ressort pour la largeur, la hauteur, le rayon et le reflet ; morphing continu entre replié et étiré. |
| Deux thèmes et plus, forts en contraste | « Noir Apple » (défaut), « Verre » (AGSL : réfraction de bord sans dispersion chromatique, reflets discrets, opacité ≥ 96 %), « Néon » (corps noir, bord cyan/violet, accents cyan, textes blancs purs). |

## Ce que l'appli ne copie pas d'Apple (contraintes Android)

- La barre d'état Android reste une vraie fenêtre système : l'appli pose un **masque noir opaque `#000000`** de la taille exacte de la barre (107 px sur le RedMagic 11 Pro, toute la largeur) au-dessus d'elle, puis dessine sa propre rangée d'icônes. Une seule rangée est visible.
- La caméra sous écran n'est pas percée : la capsule est centrée sur la largeur, comme la Dynamic Island, sans vue « leading/trailing » séparée par la caméra.
- Les cartes « alerte » et « notification » suivent le style Apple (noir opaque, texte blanc, actions en pastilles) sans être des Live Activities.
- Le rendu AGSL du thème « Verre » n'agit que sur le contenu de l'île (pas de capture des pixels des autres applis) : aucune donnée de l'appli derrière n'est lue ni affichée.
