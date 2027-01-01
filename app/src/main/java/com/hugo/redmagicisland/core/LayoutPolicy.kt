package com.hugo.redmagicisland.core

/**
 * Règles pures de disposition, partagées par IslandView, le masque de barre d'état et les tests.
 * Aucune dépendance Android : tout est vérifiable en JUnit.
 */
object LayoutPolicy {

    /** État cible quand Hugo touche l'île repliée. */
    fun tapTarget(arrangement: IslandArrangement, hasMedia: Boolean, notifCount: Int): IslandState = when {
        arrangement == IslandArrangement.TWO_ISLANDS && hasMedia -> IslandState.MEDIA
        arrangement == IslandArrangement.TWO_ISLANDS && notifCount > 0 -> IslandState.NOTIFICATION
        arrangement == IslandArrangement.NOTIFICATION_FIRST && notifCount > 0 -> IslandState.NOTIFICATION
        hasMedia -> IslandState.MEDIA
        else -> IslandState.STATUS
    }

    /** État cible quand on touche le bouton de bascule (cloche / carte) ou la carte notification. */
    fun switchViewTarget(current: IslandState, hasMedia: Boolean, notifCount: Int): IslandState = when (current) {
        IslandState.MEDIA, IslandState.NOTIFICATION -> IslandState.STATUS
        IslandState.STATUS -> when {
            hasMedia -> IslandState.MEDIA
            notifCount > 0 -> IslandState.NOTIFICATION
            else -> IslandState.STATUS
        }
        IslandState.COLLAPSED -> tapTarget(IslandArrangement.INTEGRATED_BAR, hasMedia, notifCount)
    }

    /**
     * Marge horizontale (dp) entre le bord de l'écran et l'île étirée, par arrangement et par état.
     * C'est cette marge qui laisse (ou non) la place aux icônes de la bande : aucune icône ne doit
     * passer sous l'île.
     */
    fun expandedMarginDp(arrangement: IslandArrangement, state: IslandState, twoIslandPair: Boolean): Float = when (arrangement) {
        IslandArrangement.INTEGRATED_BAR -> 6f
        IslandArrangement.ISLAND_ONLY -> if (state == IslandState.STATUS) 22f else 52f
        IslandArrangement.NOTIFICATION_FIRST -> 22f
        IslandArrangement.TWO_ISLANDS -> 10f
    }.let { if (twoIslandPair && arrangement == IslandArrangement.TWO_ISLANDS) it else it }

    data class Slot(val id: String, val priority: Int, val width: Float)

    /**
     * Choisit les éléments qui tiennent dans [available] px (avec [gap] entre deux éléments).
     * Les priorités les plus hautes sont gardées ; le résultat conserve l'ordre visuel d'origine.
     * Sert au bandeau (heure, notifications, batterie, wifi…) ET à la rangée d'état de l'île :
     * les éléments secondaires disparaissent proprement au lieu de se chevaucher.
     */
    fun fitSlots(slots: List<Slot>, available: Float, gap: Float): List<Slot> {
        if (available <= 0f || slots.isEmpty()) return emptyList()
        val chosen = HashSet<String>()
        var used = 0f
        for (s in slots.sortedWith(compareByDescending<Slot> { it.priority }.thenBy { it.width })) {
            val need = s.width + if (chosen.isEmpty()) 0f else gap
            if (used + need <= available + 0.01f) {
                chosen.add(s.id)
                used += need
            }
        }
        return slots.filter { it.id in chosen }
    }

    /** Nombre de points affichables pour [count] notifications dans [available] px (points de 5 dp, écart 4 dp). */
    fun dotsShown(count: Int, available: Float, dotPx: Float, gapPx: Float): Int {
        if (count <= 0 || available <= 0f) return 0
        var n = 0
        var used = 0f
        while (n < count && n < 4) {
            val need = dotPx + if (n == 0) 0f else gapPx
            if (used + need > available + 0.01f) break
            used += need
            n++
        }
        return n
    }
}
