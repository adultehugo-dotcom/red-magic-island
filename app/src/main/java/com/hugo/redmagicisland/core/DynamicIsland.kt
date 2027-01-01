package com.hugo.redmagicisland.core

import kotlin.math.max

/**
 * Machine à états déterministe de l'île (v1.4.0), calquée sur les quatre états du Dynamic Island :
 * 1. DORMANT : rien à afficher, pilule noire collée autour de la caméra (aucun contenu) ;
 * 2. COMPACT_SINGLE : une activité, pilule symétrique avec emplacement à gauche et à droite ;
 * 3. MINIMAL_DUAL : deux activités, pilule + nœud circulaire détaché (36 dp, écart 8 dp) ;
 * 4. EXPANDED : carte interactive (largeur ~92 % de l'écran, hauteur 140–220 dp).
 */
enum class IslandPhase { DORMANT, COMPACT_SINGLE, MINIMAL_DUAL, EXPANDED }

fun islandPhase(expanded: Boolean, hasPrimary: Boolean, hasSecondary: Boolean): IslandPhase = when {
    expanded -> IslandPhase.EXPANDED
    hasSecondary -> IslandPhase.MINIMAL_DUAL
    hasPrimary -> IslandPhase.COMPACT_SINGLE
    else -> IslandPhase.DORMANT
}

/** Dimensions de référence (dp), partagées par la vue, le service et les tests. */
object IslandMetrics {
    const val COMPACT_HEIGHT_DP = 36f
    const val COMPACT_WIDTH_DP = 128f
    const val DORMANT_WIDTH_DP = 104f
    const val NODE_DIAMETER_DP = 36f
    const val NODE_GAP_DP = 8f
    const val EXPANDED_WIDTH_FRACTION = 0.92f
    const val EXPANDED_MIN_HEIGHT_DP = 140f
    const val EXPANDED_MAX_HEIGHT_DP = 220f
    const val EXPANDED_RADIUS_DP = 40f
    /** Opacité du verre noir en état étiré (0,95 = 95 %, jamais translucide au point de lire l'appli). */
    const val GLASS_BODY_OPACITY = 0.95f
    /** Seuil de l'appui long (ms) avant le retour haptique et l'ouverture de la carte. */
    const val LONG_PRESS_MS = 300L
    /** Limite de résistance élastique (rubber-band) des glissements, en dp. */
    const val RUBBER_BAND_DP = 28f
    /** Distance (dp) d'un glissement avant d'échanger ou masquer une activité. */
    const val SWIPE_THRESHOLD_DP = 32f
    /** Distance (dp) d'un glissement vers le haut avant de replier la carte. */
    const val SWIPE_UP_THRESHOLD_DP = 34f
    /** Échelle au toucher (retour tactile discret). */
    const val PRESS_SCALE = 0.96f
}

/** Ancre de la caméra frontale : rectangle du cutout matériel, ou centre haut si l'écran ne le déclare pas. */
data class CutoutAnchor(val centerX: Float, val width: Float, val height: Float, val fromCutout: Boolean)

/**
 * Calcule l'ancre de la caméra à partir des rectangles de découpe réels (DisplayCutout.boundingRects).
 * - caméra poinçon / encoche : centre et largeur du rectangle matériel ;
 * - caméra sous l'écran (aucun rectangle déclaré, ex. RedMagic 11 Pro) : centre de l'écran, largeur 0
 *   (la pilule reprend alors sa largeur de référence centrée en haut).
 */
fun cutoutAnchor(rects: List<IntArray>, screenWidth: Int, statusBarHeight: Int, density: Float): CutoutAnchor {
    val w = screenWidth.coerceAtLeast(1)
    val candidates = rects.filter { r ->
        r.size >= 4 && r[2] > r[0] && r[3] > r[1] && r[0] >= 0 && r[2] <= w &&
            r[1] <= max(2, statusBarHeight / 2) && (r[2] - r[0]) <= w * 0.6f
    }
    val top = candidates.minByOrNull { it[1] }
    if (top != null) {
        val cw = (top[2] - top[0]).toFloat()
        val ch = (top[3] - top[1]).toFloat()
        return CutoutAnchor((top[0] + top[2]) / 2f, cw, ch, true)
    }
    return CutoutAnchor(w / 2f, 0f, 0f, false)
}

/** Largeur (dp) de la pilule dormante : elle épouse le cutout matériel avec une marge de 14 dp de chaque côté. */
fun dormantWidthDp(anchorWidthPx: Float, density: Float): Float {
    val cutDp = if (density > 0f) anchorWidthPx / density else 0f
    return max(IslandMetrics.DORMANT_WIDTH_DP, cutDp + 28f)
}

/** Largeur (px) de la carte étirée : ~92 % de la largeur de l'écran. */
fun expandedWidthPx(screenWidthPx: Float, density: Float, scale: Float): Float =
    max(screenWidthPx * IslandMetrics.EXPANDED_WIDTH_FRACTION, 160f * density * scale)

/** Hauteur (px) de la carte étirée, bornée à 140–220 dp. */
fun expandedHeightPx(heightDp: Float, density: Float): Float =
    heightDp.coerceIn(IslandMetrics.EXPANDED_MIN_HEIGHT_DP, IslandMetrics.EXPANDED_MAX_HEIGHT_DP) * density

private fun smooth(a: Float, b: Float, x: Float): Float {
    if (b <= a) return if (x >= b) 1f else 0f
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Rayon de coin continu : pilule (hauteur / 2) en état replié → rectangle arrondi 40 dp en état étiré.
 * La valeur est interpolée sans palier sur toute la course du ressort.
 */
fun cornerRadiusPx(expansion: Float, heightPx: Float, density: Float): Float {
    val pill = heightPx / 2f
    val expanded = minOf(IslandMetrics.EXPANDED_RADIUS_DP * density, pill)
    return pill + (expanded - pill) * smooth(0.06f, 0.85f, expansion)
}

/** Échelle du contenu pendant le morphing : 0,85 → 1,0 (jamais de texte étiré ni coupé). */
fun contentScaleFor(expansion: Float): Float = 0.85f + 0.15f * smooth(0.25f, 0.90f, expansion)

/** Flou de dissolution du contenu : 8 dp → 0 pendant l'ouverture (appliqué par RenderEffect, API 31+). */
fun contentBlurPxFor(expansion: Float, density: Float): Float =
    8f * density * (1f - smooth(0.35f, 0.92f, expansion))

/** Intensité des reflets internes / du liseré : nulle en pilule et nœud, pleine en carte. */
fun specularStrengthFor(expansion: Float): Float = smooth(0.35f, 0.90f, expansion)

/** Alpha (0–255) du corps en verre : 95 % (#000000 à 95 % d'opacité). */
fun glassBodyAlpha(): Int = (IslandMetrics.GLASS_BODY_OPACITY * 255f).toInt()

/** Bande d'état noire : masquée en plein écran (transparence totale autour de la pilule) et sous le tiroir. */
fun bandShouldShow(fullscreenDetected: Boolean, shadeOpen: Boolean): Boolean = !fullscreenDetected && !shadeOpen

/** Le tiroir de notifications est ouvert : l'île se retire proprement pour ne jamais recouvrir le tiroir. */
fun islandShouldRetreatForShade(shadeOpen: Boolean): Boolean = shadeOpen
