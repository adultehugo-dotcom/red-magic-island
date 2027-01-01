# Captures d'écran — comment elles sont produites

## v1.4.0 (dossier `v1.4.0/`) — 42 images

Rendus JVM du vrai `IslandView` (Robolectric NATIVE, Skia) de la **bande supérieure** de l'écran du RedMagic 11 Pro :
**1216 × 760 px (sur un écran 1216 × 2688), 520 dpi, barre 107 px**. Ce ne sont pas des captures du téléphone.
Générées par `V14ScreenshotTest.kt` :

```bash
./gradlew testDebugUnitTest
```

| Série | Fichiers | Contenu |
|---|---|---|
| Quatre états | `14-etat-{dormant,compact-simple,minimal-double,etendu-media}.jpg` | Dormant (collé au cutout), compact simple, minimal double (pilule + nœud 36 dp), étendu 92 % |
| Activités (compact + étendu) | `14-{media,navigation,appel,minuteur,charge,sonnerie,transfert,accessoire,paiement,biometrie,course,livraison,score,vol,micro,camera,enregistrement-ecran}-{compact,expanded}.jpg` | Média, navigation, appel, minuteur, alertes système, Live Activities, confidentialité |
| Plein écran | `14-plein-ecran-{compact,clair-compact,etendu}.jpg` | Plein écran sans bande, l'île seule visible (dont fond clair) |
| Animation | `14-animation-morphing.jpg` | Planche de morphing pilule → carte |

## v1.3.0 (dossier `v1.3.0/`) — 36 images

Rendus JVM du vrai `IslandView` (Robolectric NATIVE, Skia) de la **bande supérieure** de l'écran du RedMagic 11 Pro :
**1216 × 760 px (sur un écran 1216 × 2688), 520 dpi, barre 107 px**. Ce ne sont pas des captures du téléphone.
La rangée redessinée gauche/droite s'adapte par priorité : heure + 144Hz + 2 icônes + tout à droite en pilule seule ;
heure + 144Hz + 1 icône + tout à droite avec deux activités ; pendant le morphing seuls heure et batterie restent.
Chaque scène superpose : un fond d'appli **clair** ou **noir**,
une **fausse rangée système réelle** (19:12 144Hz 48) dessinée derrière, les icônes d'applis de l'accueil
sous l'île, puis la **bande noire opaque + rangée redessinée** et l'île dessinées par `IslandView`.
La fausse rangée réelle disparaît entièrement sous la bande (preuve pixel : aucun pixel du fond dans
la bande, rangée redessinée sans intersection avec la forme à toutes les étapes e = 0…1,03).

```bash
./gradlew testDebugUnitTest
```

| Série | Fichiers | Contenu |
|---|---|---|
| 3 thèmes × 2 fonds × 3 états = 18 | `v13-{noir-apple\|verre\|neon}-{clair\|noir}-{pilule\|carte\|deux}.jpg` | Noir Apple, Verre, Néon · fond clair / fond noir · pilule musique, carte musique, deux activités |
| Activités (Noir Apple, fond clair) | `v13-activites-{navigation-pilule,navigation-carte,minuteur-pilule,minuteur-carte,appel-carte,enregistrement-pilule,enregistrement-carte,partage-carte,note-carte}.jpg` | Navigation compacte « 210 m » + carte 104 dp, minuteur, appel, enregistrement, partage, note |
| Cas clés | `v13-cas-titre-long-carte.jpg`, `v13-cas-notification.jpg`, `v13-cas-barre-noire-pilule.jpg`, `v13-cas-barre-noire-carte.jpg`, `v13-cas-sans-pochette-pilule.jpg` | Ellipse propre, alerte, mode Barre noire, repli sans pochette (glyphe net) |
| Animations | `animation-ouverture-carte-musique.jpg`, `animation-repli-carte-musique.jpg` | 12 images (e = 0 → 1 par pas de 0,08) : morphing continu, fondu croisé, rangée jamais recouverte |
| Avant / après | `avant-apres-pilule-musique.jpg`, `avant-apres-carte-musique.jpg` | v1.2.0 (à gauche) / v1.3.0 (à droite) sur le même état |

## v1.2.0 (dossier `v1.2.0/`)

Les images de `v1.2.0/` sont des **rendus JVM** du vrai code (`IslandView`, `StatusBarMaskView`,
`DemoData`, `ActivityClassifier`, `LiveData`) produits par `IslandScreenshotTest.kt` sous Robolectric
(graphismes natifs Skia, sans téléphone) à la taille réelle du RedMagic 11 Pro de Hugo :
**1216 × 760 px, 520 dpi** (≈ 374 dp de large, barre d'état 107 px).

```bash
./gradlew testDebugUnitTest
```

Chaque scène superpose : une appli claire avec du texte blanc, une **fausse barre d'état réelle**
(22:48 à gauche, 5G + batterie à droite) et l'île (`IslandView`). En mode **Île iPhone** (défaut),
**aucun masque** n'est dessiné : la barre réelle et le fond de l'appli restent visibles autour de la
pilule / de la carte ; les tests pixels vérifient que les coins et les côtés restent transparents.
En mode **Barre noire intégrée** (option), le masque opaque `StatusBarMaskView` (107 px, toute largeur,
heure + batterie façon iPhone) recouvre la rangée réelle, puis l'île est dessinée par-dessus.

Limite honnête : dans ces rendus JVM, `shaderEnabled = false` et `blurEnabled = false`.
Pour « Verre », le shader AGSL de réfraction n'est donc pas exécuté (repli Canvas opaque du même thème).

| Fichier | Mode | Thème | Activité / état |
|---|---|---|---|
| `01-iphone-pilule-musique.jpg` | Île iPhone | Noir Apple | Pilule : pochette + onde animée |
| `02-iphone-pilule-minuteur.jpg` | Île iPhone | Noir Apple | Pilule : glyphe + compte à rebours 25:00 |
| `03-iphone-pilule-appel.jpg` | Île iPhone | Noir Apple | Pilule : combiné + durée |
| `04-iphone-pilule-enregistrement.jpg` | Île iPhone | Noir Apple | Pilule : micro + onde rouge |
| `05-iphone-deux-activites.jpg` | Île iPhone | Noir Apple | Pilule musique + cercle minuteur détaché |
| `06-iphone-deux-activites-echange.jpg` | Île iPhone | Noir Apple | Après échange : minuteur dans la pilule, cercle pochette |
| `07-iphone-carte-musique.jpg` | Île iPhone | Noir Apple | Carte musique 350 dp (148 dp de haut) |
| `08-iphone-carte-minuteur.jpg` | Île iPhone | Noir Apple | Carte minuteur (118 dp) avec Pause / Arrêter |
| `09-iphone-carte-navigation.jpg` | Île iPhone | Noir Apple | Carte navigation (118 dp) : instruction, ETA, progression |
| `10-iphone-carte-appel.jpg` | Île iPhone | Noir Apple | Carte appel (94 dp) : Muet / Haut-parleur / Raccrocher |
| `11-iphone-carte-enregistrement.jpg` | Île iPhone | Noir Apple | Carte enregistrement (100 dp) : durée, onde, Arrêter |
| `12-iphone-carte-partage.jpg` | Île iPhone | Noir Apple | Carte partage de connexion (92 dp) |
| `13-iphone-carte-note.jpg` | Île iPhone | Noir Apple | Carte activité tierce / note (122 dp) |
| `14-iphone-alerte-notification.jpg` | Île iPhone | Noir Apple | Ancienne carte notification (option notifications dans l'île) |
| `15-iphone-verre-pilule-musique.jpg` | Île iPhone | Verre | Pilule musique |
| `16-iphone-verre-carte-musique.jpg` | Île iPhone | Verre | Carte musique |
| `17-iphone-neon-pilule-musique.jpg` | Île iPhone | Néon | Pilule musique |
| `18-iphone-neon-carte-musique.jpg` | Île iPhone | Néon | Carte musique |
| `19-iphone-carte-musique-titre-long.jpg` | Île iPhone | Noir Apple | Titre et artiste longs : ellipse propre |
| `20-barre-noire-pilule-musique.jpg` | Barre noire | Noir Apple | Masque pleine largeur + pilule musique |
| `21-barre-noire-deux-activites.jpg` | Barre noire | Noir Apple | Masque pleine largeur + pilule + cercle |
| `22-barre-noire-carte-musique.jpg` | Barre noire | Noir Apple | Masque pleine largeur + carte musique |
| `comparaison-avant-v1.1.0-apres-v1.2.0.jpg` | — | — | Avant v1.1.0 (barre noire pleine largeur, icônes inventées) / après v1.2.0 (carte seule, fond réel visible autour) |

## v1.1.0 (dossier `v1.1.0/`) — historique

Les images de `v1.1.0/` sont des **rendus JVM** du vrai code (`IslandView`, `StatusBarMaskView`,
`StatusRowPainter`, `IslandStyle`, `LayoutPolicy`) produits par `IslandScreenshotTest.kt` sous Robolectric
(graphismes natifs Skia, sans téléphone) à la taille réelle du RedMagic 11 Pro de Hugo :
**1216 × 760 px (bande de 107 px + zone d'appli claire avec texte blanc), 520 dpi**.

```bash
./gradlew testDebugUnitTest
```

Chaque scène superpose, comme sur le téléphone : une fausse « vraie barre d'état » fantôme
(heure 13:49, 144Hz, Bluetooth, alarme, 0.46 Ko/s, Wi-Fi, batterie 71), le **masque noir opaque
`StatusBarMaskView`** de 107 px toute largeur, puis l'île (`IslandView`) et sa bande d'icônes.
Si le masque laissait passer quoi que ce soit, la rangée fantôme et le texte de l'appli seraient visibles.
Aucune capture ne montre de rangée fantôme ni de texte d'appli à travers la capsule.

Limite honnête : dans ces rendus JVM, `shaderEnabled = false` et `blurEnabled = false`.
Pour « Verre », le shader AGSL de réfraction n'est donc pas exécuté (repli Canvas opaque du même thème) ;
le shader est compilé et utilisé sur un vrai appareil Android 13+ (API 33+), non vérifié ici.

| Fichier | Thème | Arrangement | État |
|---|---|---|---|
| `noir-apple-barre-integree-01-replie.jpg` | Noir Apple | Barre noire intégrée | Replié (mini pochette) |
| `noir-apple-barre-integree-02-etire-barre.jpg` | Noir Apple | Barre noire intégrée | Étiré barre d'état |
| `noir-apple-barre-integree-03-media.jpg` | Noir Apple | Barre noire intégrée | Carte média |
| `noir-apple-barre-integree-04-notification.jpg` | Noir Apple | Barre noire intégrée | Carte notification |
| `noir-apple-ile-seule-01-replie.jpg` | Noir Apple | Île seule | Replié |
| `noir-apple-ile-seule-02-etire-barre.jpg` | Noir Apple | Île seule | Étiré barre d'état |
| `noir-apple-ile-seule-03-media.jpg` | Noir Apple | Île seule | Carte média |
| `noir-apple-ile-seule-04-notification.jpg` | Noir Apple | Île seule | Carte notification |
| `noir-apple-ile-seule-07-media-titre-long.jpg` | Noir Apple | Île seule | Média, titres longs (ellipse propre) |
| `noir-apple-priorite-notifications-01-replie.jpg` | Noir Apple | Priorité notifications | Replié (heure, points, 144Hz) |
| `noir-apple-priorite-notifications-02-etire-barre.jpg` | Noir Apple | Priorité notifications | Étiré barre d'état |
| `noir-apple-priorite-notifications-03-media.jpg` | Noir Apple | Priorité notifications | Carte média |
| `noir-apple-priorite-notifications-04-notification.jpg` | Noir Apple | Priorité notifications | Carte notification (dernière notif, actions) |
| `noir-apple-deux-iles-01-replie.jpg` … `04-notification.jpg` | Noir Apple | Deux îles | Replié, étiré, média, notification |
| `noir-apple-deux-iles-05-deux-iles-replie.jpg` | Noir Apple | Deux îles | Pilule + cercle détaché, replié |
| `noir-apple-deux-iles-06-deux-iles-echange.jpg` | Noir Apple | Deux îles | Après glissement (notification + cercle pochette) |
| `verre-barre-integree-02-etire-barre.jpg` | Verre | Barre noire intégrée | Étiré barre d'état |
| `verre-barre-integree-03-media.jpg` | Verre | Barre noire intégrée | Carte média |
| `verre-ile-seule-03-media.jpg` | Verre | Île seule | Carte média |
| `neon-barre-integree-02-etire-barre.jpg` | Néon | Barre noire intégrée | Étiré barre d'état |
| `neon-barre-integree-03-media.jpg` | Néon | Barre noire intégrée | Carte média |
| `neon-ile-seule-03-media.jpg` | Néon | Île seule | Carte média |
| `comparaison-avant-v1.0.3-apres-v1.1.0.jpg` | — | — | Avant (capsule grise v1.0.3, c_36) / après v1.1.0 sur le même état média, texte blanc sur fond clair |

`comparaison-avant-v1.0.3-apres-v1.1.0.jpg` : en haut, reconstitution du défaut de la v1.0.3
(capsule grise translucide, rangée fantôme visible à travers, « Aide » lisible, frange en bas) ;
en bas, rendu v1.1.0 (Noir Apple, corps noir opaque, une seule rangée d'icônes, ellipse propre).

## v1.0.3 (dossier `v1.0.3/`)

Anciennes captures conservées pour l'historique (thème verre gris translucide, avant la refonte v1.1.0).
