# Captures d'écran — comment elles sont produites

Ces images sont des **rendus JVM** du vrai code de `IslandView`, produits par le test Robolectric
`app/src/test/java/com/hugo/redmagicisland/IslandScreenshotTest.kt` (graphismes natifs Skia, sans émulateur) :

```bash
gradle testDebugUnitTest
```

Elles sont écrites dans ce dossier sous les noms `01-replie.jpg` … `05b-carte-musique-mi-animation.jpg`,
puis attachées à la release `v1.0.0` par le workflow `.github/workflows/attach-assets.yml`.

Ce ne sont **pas** des captures d'un téléphone ni d'un émulateur : aucun émulateur n'a pu démarrer dans
l'environnement de build (espace disque insuffisant). Dans ces rendus, `shaderEnabled = false` et
`blurEnabled = false` : le flou d'arrière-plan système et le shader AGSL (réfraction, dispersion, Fresnel,
grain) ne sont donc pas visibles. Ce qui est montré : géométrie, textes, icônes vectorielles, dégradés du
verre, liserés, reflet, ombre, boutons, barre de progression.

| Fichier | État |
|---|---|
| `01-replie.jpg` | Repliée, sans média : capsule de verre seule |
| `02-etire-barre-etat.jpg` | Étirée : barre d'état (heure, 144Hz, notifications, Bluetooth, alarme, vibreur, 83.4 KB/s, Wi-Fi, signal, 23) |
| `03-carte-musique.jpg` | Étirée : carte musique (pochette de démo, « Rebel Yell » — Billy Idol, contrôles, progression) |
| `04-mi-animation.jpg` | Mi-animation (50 %) |
| `04b-details-en-fondu.jpg` | Détails en fondu (78 %) |
| `05-retour-replie.jpg` | Repliée avec mini pochette |
| `05b-carte-musique-mi-animation.jpg` | Carte musique à mi-course (55 %) |
