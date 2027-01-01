package com.hugo.redmagicisland.service

import android.content.Context
import android.view.WindowManager
import com.hugo.redmagicisland.core.IslandWindowType

/**
 * Couple Context + WindowManager avec lequel les fenêtres de l'île sont créées, mises à jour et retirées.
 *
 * - Mode accessibilité : le Context ET le WindowManager viennent d'[IslandAccessibilityService].
 *   `AccessibilityService.getSystemService(WINDOW_SERVICE)` pose le jeton d'accessibilité (mWindowToken)
 *   sur ce WindowManager ; lui seul autorise `TYPE_ACCESSIBILITY_OVERLAY`.
 *   Le WindowManager d'IslandService n'a pas ce jeton → `BadTokenException: token null is not valid`.
 * - Mode repli : le Context et le WindowManager viennent d'IslandService (`TYPE_APPLICATION_OVERLAY`).
 */
data class OverlayHost(
    val context: Context,
    val wm: WindowManager,
    val type: IslandWindowType,
)
