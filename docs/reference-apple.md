# Référence Apple — Dynamic Island (retenu pour Red Magic Island v1.2.0)

Sources consultées le 1er janvier 2027 :

- Vidéo de référence : *Dynamic Island: How To Make It (Really) Useful In 2026* — Nikias Molina, YouTube `1s4IlBKLg80` (analyse par chapitres, miniature et résumés ; la lecture/transcription YouTube a été bloquée par un contrôle anti-robot)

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

## Mise à jour v1.2.0 — ce que la vidéo de référence a changé

| Point de la vidéo / HIG | Application dans Red Magic Island v1.2.0 |
|---|---|
| L'île est une **pilule noire posée sur l'écran**, pas une barre noire : le fond de l'appli reste visible autour | **Mode par défaut « Île iPhone »** : seule la pilule / la carte est noire opaque `#000000` ; aucune bande pleine largeur, aucun masque en mode iPhone. La barre réelle (heure, batterie) reste visible à gauche/droite. L'ancien mode « Barre noire intégrée » reste en option. |
| L'île sert aux **activités utiles** (musique, minuteur, navigation, appel, enregistrement, partage, notes), pas à une barre d'état gonflée | **Live Activities Android** : `ActivityKind` MUSIC / TIMER / NAVIGATION / CALL / RECORDING / HOTSPOT / GENERIC, classifieur des notifications permanentes + sessions média. Plus d'icônes inventées (144 Hz, débit, cloches, batterie redessinée) dans le mode par défaut. |
| **Présentation compacte** : contenu à gauche (identité / pochette) et à droite (info vivante), zone centrale laissée noire | Pilule 120 × 34 dp : pochette ou glyphe à gauche, zone caméra noire au centre, onde animée / compte à rebours / durée / ETA à droite. L'onde ne s'anime (~30 i/s) que si la musique joue ou qu'un enregistrement tourne. |
| **Présentation minimale** : une activité reste attachée, l'autre apparaît en **cercle détaché** | Deux activités max : pilule + cercle 34 dp détaché à droite (écart 8 dp). Glissement horizontal pour échanger, appui long pour déplier la seconde, appui simple pour ouvrir l'appli liée. |
| **Présentation étendue** : plus d'infos et commandes essentielles, obtenue par appui long | Cartes 350 dp de large (marge 12 dp), hauteurs 88–148 dp selon l'activité, coins continus, liseré fin (~14 % blanc) : musique (pochette, titre, artiste, progression glissable, précédent/lecture/suivant), minuteur (temps, Pause/Arrêter), navigation (instruction, ETA, progression), appel (nom, durée, Muet/Haut-parleur/Raccrocher), enregistrement (durée, onde, Arrêter), partage, note tierce. |
| Les **notifications ordinaires** ne sont pas des Live Activities : elles n'occupent pas l'île | **Notifications normales hors de l'île par défaut** ; option « Afficher les notifications normales dans l'île » pour retrouver l'ancienne carte qui s'ouvre 4 s. Les notifications **permanentes** (ongoing) deviennent des activités. |
| **Gestion par appli**, comme Réglages › Applis › Live Activities | Liste « Applis autorisées dans l'île » dans Réglages : chaque appli ayant publié une activité est mémorisée (`seenActivityApps`) et peut être activée/désactivée (`blockedActivityApps`). |
| Appui simple = ouvrir l'appli ; appui long = déplier ; appui dehors = replier ; glissement vers le haut = replier | Gestes implémentés dans `IslandView` / `IslandService` (ouverture par `PendingIntent` de l'activité ou lancement du package, repli par appui hors carte ou glissement vers le haut, masquage d'une activité seule par glissement horizontal). |

### Limites Android assumées (v1.2.0)

- Les applis iPhone-only montrées dans la vidéo (FotMob, Flighty, Dynamic Notes, Shelf, DynamicX, PixelPals, Lock Launcher) n'existent pas comme Live Activities sur Android : l'équivalent est une activité issue d'une session média ou d'une notification permanente, avec un scénario de démo par type.
- En mode Île iPhone, la barre d'état réelle à gauche et à droite reste celle de l'appli en dessous : Android ne permet pas de rendre la barre système globalement transparente sans root/Shizuku. C'est le comportement voulu (comme sur iPhone, où heure et batterie restent visibles de part et d'autre de la pilule).
- Un minuteur ou un enregistreur qui ne publie aucune notification permanente n'est pas détectable par le service d'écoute : l'application ne peut pas inventer une activité sans source système.

## Ce que l'appli ne copie pas d'Apple (contraintes Android)

- La barre d'état Android reste une vraie fenêtre système : l'appli pose un **masque noir opaque `#000000`** de la taille exacte de la barre (107 px sur le RedMagic 11 Pro, toute la largeur) au-dessus d'elle, puis dessine sa propre rangée d'icônes. Une seule rangée est visible.
- La caméra sous écran n'est pas percée : la capsule est centrée sur la largeur, comme la Dynamic Island, sans vue « leading/trailing » séparée par la caméra.
- Les cartes « alerte » et « notification » suivent le style Apple (noir opaque, texte blanc, actions en pastilles) sans être des Live Activities.
- Le rendu AGSL du thème « Verre » n'agit que sur le contenu de l'île (pas de capture des pixels des autres applis) : aucune donnée de l'appli derrière n'est lue ni affichée.
