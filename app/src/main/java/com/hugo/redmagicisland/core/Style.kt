package com.hugo.redmagicisland.core

enum class IslandTheme(val label: String, val desc: String) {
    APPLE_BLACK("Noir Apple", "Noir profond opaque, liseré net, texte blanc. Le rendu du Dynamic Island d'Apple (défaut)."),
    GLASS("Verre", "Verre noir profond (opacité 96 %), réfraction de bord et reflets discrets."),
    NEON("Néon", "Corps noir, bord et accents cyan/violet, texte blanc à fort contraste.")
}

enum class IslandArrangement(val label: String, val desc: String) {
    INTEGRATED_BAR(
        "Barre noire intégrée",
        "Bande noire opaque pleine largeur sur la barre d'état, l'île au centre, heure et notifications à gauche, batterie/réseau/signal à droite.",
    ),
    ISLAND_ONLY(
        "Île seule",
        "L'île noire au centre ; les icônes système restent dans la bande à gauche et à droite et se réduisent en points quand l'île s'étire.",
    ),
    NOTIFICATION_FIRST(
        "Priorité notifications",
        "À l'ouverture, l'île montre d'abord la dernière notification (icône, appli, titre, extrait, actions), les autres en points ; ouvrir l'île les minimise.",
    ),
    TWO_ISLANDS(
        "Deux îles",
        "Activité principale dans la pilule et seconde activité dans un cercle détaché à côté ; glissement horizontal pour passer de l'une à l'autre.",
    ),
}

enum class IslandSize(val label: String, val scale: Float) {
    SMALL("Petite", 0.88f),
    NORMAL("Normale", 1.0f),
    LARGE("Grande", 1.14f),
}
