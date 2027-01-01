package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.IslandWindowType
import com.hugo.redmagicisland.core.computeDisplayVerdict
import com.hugo.redmagicisland.core.formatRemovalError
import com.hugo.redmagicisland.core.planWindowTypes
import com.hugo.redmagicisland.core.runOverlayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests de la correction v1.0.2 :
 * - choix du WindowManager (accessibilité = service d'accessibilité, repli = IslandService) ;
 * - repli TYPE_ACCESSIBILITY_OVERLAY → TYPE_APPLICATION_OVERLAY après un BadTokenException ;
 * - états honnêtes du diagnostic (fenêtre absente = jamais affichée, « au-dessus » seulement si les couches sont mesurées).
 */
class DisplayPolicyTest {

    // ------------------------------------------------------------------ plan, hôte, repli

    @Test fun accessibilityConnectedAndOverlayAllowedTriesAccessibilityThenFallback() {
        assertEquals(
            listOf(IslandWindowType.ACCESSIBILITY, IslandWindowType.APPLICATION),
            planWindowTypes(accessibilityConnected = true, canDrawOverlays = true),
        )
    }

    @Test fun accessibilityNotConnectedUsesApplicationOverlayOnly() {
        assertEquals(
            listOf(IslandWindowType.APPLICATION),
            planWindowTypes(accessibilityConnected = false, canDrawOverlays = true),
        )
    }

    @Test fun accessibilityWithoutOverlayPermissionStopsAtAccessibility() {
        assertEquals(
            listOf(IslandWindowType.ACCESSIBILITY),
            planWindowTypes(accessibilityConnected = true, canDrawOverlays = false),
        )
    }

    @Test fun neitherAvailableHasNoPlan() {
        assertTrue(planWindowTypes(accessibilityConnected = false, canDrawOverlays = false).isEmpty())
    }

    @Test fun accessibilityUsesAccessibilityWindowManagerNotServiceOne() {
        // Deux WindowManager distincts : celui du service d'accessibilité (jeton valide) et celui d'IslandService.
        val hosts = mapOf(
            IslandWindowType.ACCESSIBILITY to "WM_ACCESSIBILITE",
            IslandWindowType.APPLICATION to "WM_ISLAND_SERVICE",
        )
        val attempts = ArrayList<String>()
        val result = runOverlayPlan(
            plan = planWindowTypes(true, true),
            hostFor = { hosts[it] },
            add = { type, host -> attempts.add("$type@$host"); true },
        )
        assertEquals(IslandWindowType.ACCESSIBILITY, result.usedType)
        assertEquals("WM_ACCESSIBILITE", result.usedHost)
        assertEquals(listOf("ACCESSIBILITY@WM_ACCESSIBILITE"), attempts)
        assertNull(result.error)
    }

    @Test fun badTokenOnAccessibilityFallsBackToApplicationWindowManager() {
        // Reproduit exactement l'échec v1.0.1 : le WindowManager d'IslandService renvoie
        // BadTokenException « token null is not valid ». Le repli doit utiliser l'AUTRE WindowManager.
        val hosts = mapOf(
            IslandWindowType.ACCESSIBILITY to "WM_ACCESSIBILITE",
            IslandWindowType.APPLICATION to "WM_ISLAND_SERVICE",
        )
        val attempts = ArrayList<String>()
        val errors = ArrayList<String>()
        val result = runOverlayPlan(
            plan = planWindowTypes(true, true),
            hostFor = { hosts[it] },
            add = { type, host ->
                attempts.add("$type@$host")
                if (type == IslandWindowType.ACCESSIBILITY) {
                    throw IllegalStateException("Unable to add window -- token null is not valid; is your activity running?")
                }
                true
            },
            onError = { _, err -> errors.add(err) },
        )
        assertEquals(IslandWindowType.APPLICATION, result.usedType)
        assertEquals("WM_ISLAND_SERVICE", result.usedHost)
        assertEquals(
            listOf("ACCESSIBILITY@WM_ACCESSIBILITE", "APPLICATION@WM_ISLAND_SERVICE"),
            attempts,
        )
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("TYPE_ACCESSIBILITY_OVERLAY"))
        assertTrue(result.error!!.contains("token null"))
        assertTrue(errors.single().contains("token null"))
    }

    @Test fun missingAccessibilityWindowManagerSkipsToApplicationFallback() {
        val attempts = ArrayList<String>()
        val result = runOverlayPlan(
            plan = planWindowTypes(true, true),
            hostFor = { if (it == IslandWindowType.ACCESSIBILITY) null else "WM_ISLAND_SERVICE" },
            add = { type, host -> attempts.add("$type@$host"); true },
        )
        assertEquals(IslandWindowType.APPLICATION, result.usedType)
        assertEquals("WM_ISLAND_SERVICE", result.usedHost)
        assertEquals(listOf("APPLICATION@WM_ISLAND_SERVICE"), attempts)
        assertTrue(result.error!!.contains("TYPE_ACCESSIBILITY_OVERLAY indisponible"))
    }

    @Test fun allAttemptsFailingReturnsNoWindowAndLastError() {
        val result = runOverlayPlan(
            plan = planWindowTypes(true, true),
            hostFor = { "WM" },
            add = { type, _ ->
                if (type == IslandWindowType.ACCESSIBILITY) throw RuntimeException("refus accessibilité") else false
            },
        )
        assertNull(result.usedType)
        assertNull(result.usedHost)
        assertTrue(result.error!!.contains("TYPE_APPLICATION_OVERLAY"))
    }

    // ------------------------------------------------------------------ verdicts du diagnostic

    private fun verdict(
        islandEnabled: Boolean = true,
        hasView: Boolean = true,
        attached: Boolean = true,
        shown: Boolean = true,
        windowVisibility: Int = 0,
        type: IslandWindowType? = IslandWindowType.ACCESSIBILITY,
        forceBelow: Boolean = false,
        lastError: String? = null,
        statusVisible: Boolean? = true,
        islandLayer: Int? = null,
        statusLayer: Int? = null,
        hasMask: Boolean = false,
        islandSeen: Boolean = false,
        removeError: String? = null,
    ) = computeDisplayVerdict(
        islandEnabled = islandEnabled,
        hasView = hasView,
        attached = attached,
        shown = shown,
        windowVisibility = windowVisibility,
        type = type,
        forceBelowStatusBar = forceBelow,
        lastError = lastError,
        statusBarVisible = statusVisible,
        islandLayer = islandLayer,
        statusBarLayer = statusLayer,
        hasMask = hasMask,
        islandSeenByAccessibility = islandSeen,
        lastRemoveError = removeError,
    )

    @Test fun noWindowIsNeverLiveAndReportsDisabledOrError() {
        val disabled = verdict(
            islandEnabled = false, hasView = false, attached = false, shown = false,
            windowVisibility = 8, type = null,
        )
        assertFalse(disabled.windowLive)
        assertNull(disabled.aboveStatusBar)
        assertEquals("aucune", disabled.typeLabel)
        assertEquals("île désactivée (aucune fenêtre)", disabled.placement)

        val failed = verdict(
            hasView = false, attached = false, shown = false, windowVisibility = 8, type = null,
            lastError = "TYPE_ACCESSIBILITY_OVERLAY refusé : BadTokenException (token null)",
        )
        assertFalse(failed.windowLive)
        assertEquals("aucune", failed.typeLabel)
        assertTrue(failed.placement.startsWith("échec d'affichage"))
    }

    @Test fun detachedInvisibleOrGoneWindowIsNotLive() {
        assertFalse(verdict(attached = false, shown = false, windowVisibility = 8).windowLive)
        assertFalse(verdict(attached = true, shown = false, windowVisibility = 8).windowLive)
        assertFalse(verdict(attached = true, shown = true, windowVisibility = 4).windowLive)
        assertTrue(verdict().windowLive)
    }

    @Test fun aboveStatusBarRequiresMeasuredLayersFromAccessibilityWindows() {
        val measured = verdict(islandLayer = 31, statusLayer = 2, hasMask = true)
        assertTrue(measured.windowLive)
        assertEquals(true, measured.aboveStatusBar)
        assertTrue(measured.placement.contains("au-dessus de la barre d'état"))
        assertTrue(measured.placement.contains("couche 31 > couche barre 2"))
        assertTrue(measured.placement.contains("masque noir"))

        val unmeasured = verdict(islandLayer = null, statusLayer = 2)
        assertNull(unmeasured.aboveStatusBar)
        assertFalse(unmeasured.placement.contains("au-dessus"))
        assertTrue(unmeasured.placement.contains("non vérifié"))

        val below = verdict(islandLayer = 5, statusLayer = 18)
        assertEquals(false, below.aboveStatusBar)
        assertTrue(below.placement.startsWith("SOUS la barre d'état"))
    }

    @Test fun notAttachedWindowNeverClaimsAboveEvenWithLayers() {
        val v = verdict(attached = false, shown = false, windowVisibility = 8, islandLayer = 31, statusLayer = 2)
        assertFalse(v.windowLive)
        assertNull(v.aboveStatusBar)
        assertEquals("fenêtre créée mais pas attachée à l'écran", v.placement)
    }

    @Test fun applicationOverlayFallbackIsVisibleButUnderStatusBar() {
        val v = verdict(type = IslandWindowType.APPLICATION, statusVisible = true, islandLayer = 12, statusLayer = 2)
        assertTrue(v.windowLive)
        assertNull("le repli classique ne prouve pas un affichage au-dessus de la barre d'état", v.aboveStatusBar)
        assertTrue(v.placement.startsWith("sous la barre d'état (repli visible"))
        assertEquals("TYPE_APPLICATION_OVERLAY (classique)", v.typeLabel)
    }

    @Test fun forcedBelowStatusBarAccessibilityFallbackIsDescribedAsUnderTheBar() {
        val v = verdict(forceBelow = true, islandLayer = 12, statusLayer = 2, statusVisible = true)
        assertTrue(v.windowLive)
        assertEquals(false, v.aboveStatusBar)
        assertTrue(v.placement.startsWith("sous la barre d'état (repli vérifié"))
        assertEquals("TYPE_ACCESSIBILITY_OVERLAY (accessibilité)", v.typeLabel)
    }

    // ------------------------------------------------------------------ preuve honnête (v1.0.3)

    @Test fun seenByAccessibilityNeverReportsNoWindowWhenIslandDisabled() {
        // Cas exact de la capture v1.0.2 : interrupteur éteint, aucune vue suivie, mais la sonde
        // voit 'RedMagicIsland' 409x162@0 à la couche 3.
        val v = verdict(
            islandEnabled = false, hasView = false, attached = false, shown = false,
            windowVisibility = 8, type = null, islandSeen = true, islandLayer = 3, statusLayer = 1,
        )
        assertFalse(v.windowLive)
        assertTrue(v.typeLabel != "aucune")
        assertTrue(v.typeLabel.contains("vue par l'accessibilité"))
        assertFalse(v.placement.contains("aucune fenêtre"))
        assertTrue(v.placement.contains("couche 3"))
        assertTrue(v.placement.contains("retrait non confirmé"))
    }

    @Test fun seenByAccessibilityWhenEnabledReportsUntrackedWindow() {
        val v = verdict(
            islandEnabled = true, hasView = false, attached = false, shown = false,
            windowVisibility = 8, type = null, islandSeen = true, islandLayer = 31,
        )
        assertTrue(v.typeLabel != "aucune")
        assertTrue(v.placement.contains("sans vue suivie par le service"))
        assertFalse(v.placement.contains("aucune fenêtre"))
    }

    @Test fun removalFailureNamesReasonAndCallStack() {
        val err = formatRemovalError(
            "RedMagicIsland",
            "wm=android.view.WindowManagerImpl@1a2b type=TYPE_ACCESSIBILITY_OVERLAY",
            IllegalStateException("token invalide"),
        )
        assertTrue(err.contains("RedMagicIsland"))
        assertTrue(err.contains("WindowManagerImpl@1a2b"))
        assertTrue(err.contains("TYPE_ACCESSIBILITY_OVERLAY"))
        assertTrue(err.contains("IllegalStateException"))
        assertTrue(err.contains("token invalide"))
        assertTrue(err.contains("at ")) // début de la pile d'appels

        val v = verdict(
            islandEnabled = false, hasView = false, attached = false, shown = false,
            windowVisibility = 8, type = null, islandSeen = true, islandLayer = 3,
            removeError = err,
        )
        assertTrue(v.placement.contains("retrait en échec"))
        assertTrue(v.placement.contains("retrait de 'RedMagicIsland'"))
        assertTrue(v.typeLabel != "aucune")
    }

    @Test fun displayProofLinesExposeProbePresenceAndRemovalError() {
        val p = com.hugo.redmagicisland.core.DisplayProof(
            probeIslandSeen = true, islandLayer = 3, lastRemoveError = "retrait de 'RedMagicIsland' échoué",
        )
        val lines = p.lines().toMap()
        assertEquals("OUI (couche 3)", lines["Fenêtre d'île vue (accessibilité)"])
        assertEquals("retrait de 'RedMagicIsland' échoué", lines["Dernier échec de retrait"])
        val q = com.hugo.redmagicisland.core.DisplayProof()
        assertEquals("non", q.lines().toMap()["Fenêtre d'île vue (accessibilité)"])
        assertEquals("aucun", q.lines().toMap()["Dernier échec de retrait"])
    }
}
