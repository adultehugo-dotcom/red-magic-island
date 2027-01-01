package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.core.maskAboveStatusBar
import com.hugo.redmagicisland.core.singleIconRowVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests des règles v1.1.0 : arrangements, masque, bande adaptative, icônes jamais sous l'île. */
class StyleLayoutTest {

    @Test fun tapTargetFollowsArrangement() {
        assertEquals(IslandState.MEDIA, LayoutPolicy.tapTarget(IslandArrangement.INTEGRATED_BAR, true, 3))
        assertEquals(IslandState.STATUS, LayoutPolicy.tapTarget(IslandArrangement.INTEGRATED_BAR, false, 0))
        // Priorité notifications : la dernière notification d'abord, même si une musique joue.
        assertEquals(IslandState.NOTIFICATION, LayoutPolicy.tapTarget(IslandArrangement.NOTIFICATION_FIRST, true, 2))
        assertEquals(IslandState.MEDIA, LayoutPolicy.tapTarget(IslandArrangement.NOTIFICATION_FIRST, true, 0))
        // Deux îles : la musique a la pilule, la notification le cercle.
        assertEquals(IslandState.MEDIA, LayoutPolicy.tapTarget(IslandArrangement.TWO_ISLANDS, true, 2))
        assertEquals(IslandState.NOTIFICATION, LayoutPolicy.tapTarget(IslandArrangement.TWO_ISLANDS, false, 2))
    }

    @Test fun switchViewTogglesBetweenCardsAndStatus() {
        assertEquals(IslandState.STATUS, LayoutPolicy.switchViewTarget(IslandState.MEDIA, true, 3))
        assertEquals(IslandState.STATUS, LayoutPolicy.switchViewTarget(IslandState.NOTIFICATION, true, 3))
        assertEquals(IslandState.MEDIA, LayoutPolicy.switchViewTarget(IslandState.STATUS, true, 3))
        assertEquals(IslandState.STATUS, LayoutPolicy.switchViewTarget(IslandState.STATUS, false, 0))
    }

    @Test fun islandOnlyLeavesRoomForBandIcons() {
        // Marge plus grande en média/notification qu'en barre : les icônes de la bande ont de la place.
        val status = LayoutPolicy.expandedMarginDp(IslandArrangement.ISLAND_ONLY, IslandState.STATUS, false)
        val media = LayoutPolicy.expandedMarginDp(IslandArrangement.ISLAND_ONLY, IslandState.MEDIA, false)
        assertTrue(media >= status)
        // Sur 374 dp de large (RedMagic 11 Pro), l'île média laisse au moins 48 dp de chaque côté.
        val side = 374f - 2f * media
        assertTrue("île trop large pour laisser la bande : $side dp", side <= 374f - 96f)
    }

    @Test fun fitSlotsNeverExceedsAvailableAndKeepsPriority() {
        val slots = listOf(
            LayoutPolicy.Slot("time", 100, 36f),
            LayoutPolicy.Slot("notifs", 80, 42f),
            LayoutPolicy.Slot("refresh", 60, 28f),
            LayoutPolicy.Slot("battery", 100, 45f),
        )
        val r = LayoutPolicy.fitSlots(slots, available = 90f, gap = 6f)
        assertTrue(r.any { it.id == "time" })
        assertFalse(r.any { it.id == "refresh" })
        val widest = r.maxOfOrNull { it.width } ?: 0f
        assertTrue(widest <= 90f)
        // Ordre visuel conservé.
        val order = r.map { slots.indexOf(it) }
        assertEquals(order.sorted(), order)
        // Rien ne tient : liste vide, pas de débordement.
        assertTrue(LayoutPolicy.fitSlots(slots, available = 10f, gap = 6f).isEmpty())
        assertTrue(LayoutPolicy.fitSlots(emptyList(), available = 200f, gap = 6f).isEmpty())
    }

    @Test fun dotsShownFitsAvailableWidth() {
        // 5 dp par point, 4 dp d'écart : 3 points = 23 dp.
        assertEquals(3, LayoutPolicy.dotsShown(5, available = 23f, dotPx = 5f, gapPx = 4f))
        assertEquals(0, LayoutPolicy.dotsShown(5, available = 4f, dotPx = 5f, gapPx = 4f))
        assertEquals(1, LayoutPolicy.dotsShown(5, available = 5f, dotPx = 5f, gapPx = 4f))
        // Plafonné à 4 points : au-delà, c'est « +N ».
        assertEquals(4, LayoutPolicy.dotsShown(9, available = 500f, dotPx = 5f, gapPx = 4f))
    }

    @Test fun maskMustBeMeasuredAboveRealStatusBar() {
        assertNull(maskAboveStatusBar(maskLayer = 5, statusBarLayer = 1, maskAttached = false))
        assertNull(maskAboveStatusBar(maskLayer = null, statusBarLayer = 1, maskAttached = true))
        assertNull(maskAboveStatusBar(maskLayer = 5, statusBarLayer = null, maskAttached = true))
        assertEquals(true, maskAboveStatusBar(maskLayer = 5, statusBarLayer = 1, maskAttached = true))
        assertEquals(false, maskAboveStatusBar(maskLayer = 1, statusBarLayer = 3, maskAttached = true))
    }

    @Test fun singleIconRowIsNeverClaimedWithoutProof() {
        assertTrue(singleIconRowVerdict(maskAbove = true, maskAttached = true).startsWith("OUI"))
        assertTrue(singleIconRowVerdict(maskAbove = false, maskAttached = true).startsWith("NON"))
        assertTrue(singleIconRowVerdict(maskAbove = null, maskAttached = true).startsWith("non vérifié"))
        assertTrue(singleIconRowVerdict(maskAbove = null, maskAttached = false).startsWith("non vérifié"))
    }
}
