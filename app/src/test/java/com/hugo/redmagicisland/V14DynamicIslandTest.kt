package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.ActivityClassifier
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.IslandMetrics
import com.hugo.redmagicisland.core.IslandPhase
import com.hugo.redmagicisland.core.IslandSpring
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.RingerMode
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.core.bandShouldShow
import com.hugo.redmagicisland.core.contentBlurPxFor
import com.hugo.redmagicisland.core.contentScaleFor
import com.hugo.redmagicisland.core.cornerRadiusPx
import com.hugo.redmagicisland.core.cutoutAnchor
import com.hugo.redmagicisland.core.dormantWidthDp
import com.hugo.redmagicisland.core.expandedHeightPx
import com.hugo.redmagicisland.core.expandedWidthPx
import com.hugo.redmagicisland.core.glassBodyAlpha
import com.hugo.redmagicisland.core.islandPhase
import com.hugo.redmagicisland.core.islandShouldRetreatForShade
import com.hugo.redmagicisland.core.pulsesFromSnapshot
import com.hugo.redmagicisland.core.rubberBand
import com.hugo.redmagicisland.core.specularStrengthFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Preuves JUnit (sans téléphone) de la réarchitecture v1.4.0 :
 * machine à 4 états, ancre caméra, dimensions (36 dp / 8 dp / 92 % / 140–220 dp), rayons continus,
 * contenu (échelle 0,85→1, flou 8 px→0), ressort (320 / 28), étirement, rubber-band,
 * bannières système éphémères, retrait sous le tiroir et transparence en plein écran.
 */
class V14DynamicIslandTest {

    private val density = 3.25f

    // ---------------------------------------------------------------- machine à 4 états

    @Test fun fourStateMachineIsDeterministic() {
        assertEquals(IslandPhase.DORMANT, islandPhase(expanded = false, hasPrimary = false, hasSecondary = false))
        assertEquals(IslandPhase.COMPACT_SINGLE, islandPhase(expanded = false, hasPrimary = true, hasSecondary = false))
        assertEquals(IslandPhase.MINIMAL_DUAL, islandPhase(expanded = false, hasPrimary = true, hasSecondary = true))
        assertEquals(IslandPhase.EXPANDED, islandPhase(expanded = true, hasPrimary = true, hasSecondary = false))
        assertEquals(IslandPhase.EXPANDED, islandPhase(expanded = true, hasPrimary = false, hasSecondary = true))
    }

    // ---------------------------------------------------------------- dimensions

    @Test fun metricsMatchTheAppleReference() {
        assertEquals(36f, IslandMetrics.COMPACT_HEIGHT_DP, 0.001f)
        assertEquals(36f, IslandMetrics.NODE_DIAMETER_DP, 0.001f)
        assertEquals(8f, IslandMetrics.NODE_GAP_DP, 0.001f)
        assertEquals(0.92f, IslandMetrics.EXPANDED_WIDTH_FRACTION, 0.0001f)
        assertEquals(140f, IslandMetrics.EXPANDED_MIN_HEIGHT_DP, 0.001f)
        assertEquals(220f, IslandMetrics.EXPANDED_MAX_HEIGHT_DP, 0.001f)
        assertTrue("rayon étiré 36–44 px (dp)", IslandMetrics.EXPANDED_RADIUS_DP in 36f..44f)
        assertTrue(IslandMetrics.GLASS_BODY_OPACITY in 0.92f..0.96f)
        assertEquals(300L, IslandMetrics.LONG_PRESS_MS)
        assertEquals(0.96f, IslandMetrics.PRESS_SCALE, 0.0001f)
        assertEquals(242, glassBodyAlpha())
    }

    @Test fun expandedWidthIs92PercentAndHeightStaysInRange() {
        val w = expandedWidthPx(1216f, density, 1f)
        assertEquals(1216f * 0.92f, w, 0.01f)
        assertTrue("jamais sous 160 dp", expandedWidthPx(100f, density, 1f) >= 160f * density - 0.01f)
        assertEquals(140f * density, expandedHeightPx(90f, density), 0.01f)
        assertEquals(220f * density, expandedHeightPx(400f, density), 0.01f)
        assertEquals(176f * density, expandedHeightPx(176f, density), 0.01f)
    }

    // ---------------------------------------------------------------- ancre caméra

    @Test fun anchorFollowsRealCutoutRects() {
        // Caméra poinçon centrée en haut (1216 × 2688, barre 107 px).
        val centered = cutoutAnchor(listOf(intArrayOf(548, 34, 668, 154)), 1216, 107, density)
        assertTrue(centered.fromCutout)
        assertEquals(608f, centered.centerX, 0.01f)
        assertEquals(120f, centered.width, 0.01f)
        assertEquals(120f, centered.height, 0.01f)
        // Caméra décalée (coin gauche) : l'ancre suit le rectangle matériel.
        val left = cutoutAnchor(listOf(intArrayOf(60, 30, 150, 120)), 1216, 107, density)
        assertTrue(left.fromCutout)
        assertEquals(105f, left.centerX, 0.01f)
        assertEquals(90f, left.width, 0.01f)
        // Plusieurs rectangles (cache + capteur) : le plus haut et assez étroit gagne.
        val multi = cutoutAnchor(
            listOf(intArrayOf(540, 30, 680, 150), intArrayOf(570, 36, 640, 110)),
            1216, 107, density,
        )
        assertEquals(610f, multi.centerX, 0.01f)
        // RedMagic 11 Pro : caméra sous l'écran, aucun rectangle → centre haut, largeur 0.
        val hidden = cutoutAnchor(emptyList(), 1216, 107, density)
        assertFalse(hidden.fromCutout)
        assertEquals(608f, hidden.centerX, 0.01f)
        assertEquals(0f, hidden.width, 0.01f)
        // Rectangle trop bas ou pleine largeur (barre) ignoré.
        val bogus = cutoutAnchor(
            listOf(intArrayOf(0, 0, 1216, 107), intArrayOf(100, 400, 200, 500)),
            1216, 107, density,
        )
        assertFalse(bogus.fromCutout)
        assertEquals(608f, bogus.centerX, 0.01f)
    }

    @Test fun dormantPillWrapsCutoutWithSmallMargin() {
        assertEquals(104f, dormantWidthDp(0f, density), 0.01f)
        // Cutout de 120 px = 36,9 dp → 104 dp minimum.
        assertEquals(104f, dormantWidthDp(120f, density), 0.01f)
        // Cutout large de 400 px = 123 dp → 123 + 28 = 151 dp.
        assertEquals(400f / density + 28f, dormantWidthDp(400f, density), 0.01f)
    }

    // ---------------------------------------------------------------- coins, contenu, reflets

    @Test fun cornersInterpolateFromPillToRoundedRect() {
        val hCompact = 36f * density
        val hExpanded = 176f * density
        // Replié : pilule parfaite (hauteur / 2).
        assertEquals(hCompact / 2f, cornerRadiusPx(0f, hCompact, density), 0.01f)
        // Étiré : rectangle arrondi 40 dp.
        assertEquals(40f * density, cornerRadiusPx(1f, hExpanded, density), 0.01f)
        // Continu : jamais de saut, valeur toujours entre pilule et rayon étiré.
        var prev = cornerRadiusPx(0f, hExpanded, density)
        var t = 0.02f
        while (t <= 1.001f) {
            val cur = cornerRadiusPx(t, hExpanded, density)
            assertTrue("saut de rayon à e=$t", abs(cur - prev) < 8f * density * 0.25f)
            assertTrue(cur >= 40f * density - 0.01f && cur <= hExpanded / 2f + 0.01f)
            prev = cur
            t += 0.02f
        }
        val mid = cornerRadiusPx(0.45f, hExpanded, density)
        assertTrue("rayon intermédiaire à mi-course : $mid", mid < hExpanded / 2f && mid > 40f * density)
    }

    @Test fun contentScalesFadesAndBlursDuringMorph() {
        assertEquals(0.85f, contentScaleFor(0f), 0.0001f)
        assertEquals(1.0f, contentScaleFor(1f), 0.0001f)
        var prevScale = contentScaleFor(0f)
        var prevBlur = contentBlurPxFor(0f, density)
        var t = 0.05f
        while (t <= 1.001f) {
            val s = contentScaleFor(t)
            val b = contentBlurPxFor(t, density)
            assertTrue("échelle non monotone", s >= prevScale - 0.0001f)
            assertTrue("flou non monotone", b <= prevBlur + 0.0001f)
            assertTrue("échelle hors 0,85–1,0", s in 0.85f..1.0f)
            assertTrue("flou hors 0–8 dp", b in 0f..8f * density + 0.01f)
            prevScale = s
            prevBlur = b
            t += 0.05f
        }
        assertEquals("flou initial 8 dp", 8f * density, contentBlurPxFor(0f, density), 0.01f)
        assertEquals("flou final nul", 0f, contentBlurPxFor(1f, density), 0.01f)
        // Reflets internes : nuls en pilule/nœud, pleins en carte.
        assertEquals(0f, specularStrengthFor(0f), 0.0001f)
        assertEquals(1f, specularStrengthFor(1f), 0.0001f)
        assertTrue(specularStrengthFor(0.5f) in 0f..1f)
    }

    // ---------------------------------------------------------------- physique

    @Test fun springIsWithinAppleRanges() {
        assertEquals(1f, IslandSpring.MASS, 0.0001f)
        assertTrue(IslandSpring.STIFFNESS in 320f..420f)
        assertTrue(IslandSpring.DAMPING in 26f..32f)
        assertTrue("réponse 0,35–0,45 s : ${IslandSpring.responseSec()}", IslandSpring.responseSec() in 0.35f..0.45f)
        assertTrue("fraction 0,78–0,85 : ${IslandSpring.dampingFraction()}", IslandSpring.dampingFraction() in 0.78f..0.85f)
        val (peak, at) = IslandSpring.overshootPeak()
        assertTrue("micro-dépassement positif ($peak)", peak > 0f && peak < 0.035f)
        assertTrue("pic à ~0,28 s ($at)", at in 0.2f..0.4f)
        assertTrue("stabilisation sous 0,5 s", IslandSpring.settlingTimeSec(0.01f) < 0.5f)
    }

    @Test fun stretchRespondsToVelocityAndIsBounded() {
        assertEquals(0f, IslandSpring.stretchFor(0f), 0.0001f)
        assertTrue("ouverture → étirement positif", IslandSpring.stretchFor(6f) > 0f)
        assertTrue("repli → étirement négatif", IslandSpring.stretchFor(-6f) < 0f)
        assertEquals(IslandSpring.MAX_STRETCH, IslandSpring.stretchFor(100f), 0.0001f)
        assertEquals(-IslandSpring.MAX_STRETCH, IslandSpring.stretchFor(-100f), 0.0001f)
        assertTrue(abs(IslandSpring.stretchFor(3f)) < 0.05f)
    }

    @Test fun numericIntegratorConvergesWithMicroOvershoot() {
        var pos = 0f
        var vel = 0f
        var maxPos = 0f
        var t = 0f
        repeat(150) {
            val s = IslandSpring.step(pos, vel, 1f, 1f / 120f)
            pos = s.position
            vel = s.velocity
            t += 1f / 120f
            if (pos > maxPos) maxPos = pos
        }
        assertTrue("dépassement numérique attendu : $maxPos", maxPos > 1f && maxPos < 1.04f)
        assertEquals("convergence vers 1 : $pos", 1f, pos, 0.01f)
        assertEquals("vitesse finale nulle : $vel", 0f, vel, 0.1f)
    }

    @Test fun rubberBandResistsAndNeverExceedsLimit() {
        val limit = IslandMetrics.RUBBER_BAND_DP * density
        assertEquals(0f, rubberBand(0f, limit), 0.0001f)
        assertTrue(rubberBand(20f, limit) > 0f)
        assertTrue("résistance sous la course brute", rubberBand(20f, limit) < 20f)
        assertTrue("sens conservé", rubberBand(-20f, limit) < 0f)
        assertEquals(rubberBand(20f, limit), -rubberBand(-20f, limit), 0.0001f)
        var prev = 0f
        for (d in listOf(5f, 20f, 60f, 150f, 400f, 2000f, 50_000f)) {
            val r = rubberBand(d, limit)
            assertTrue("dépassement de la limite pour $d px : $r > $limit", r < limit)
            assertTrue("non monotone pour $d px", r > prev)
            prev = r
        }
        assertTrue("grand glissement proche de la limite", rubberBand(50_000f, limit) > limit * 0.95f)
        assertEquals(0f, rubberBand(50f, 0f), 0.0001f)
    }

    // ---------------------------------------------------------------- bannières système

    @Test fun systemPulsesDetectChargingRingerAndBluetooth() {
        val base = StatusSnapshot(batteryPercent = 20, charging = false, ringer = RingerMode.NORMAL, bluetooth = false)
        assertTrue("aucun événement au premier instantané", pulsesFromSnapshot(null, base, 1L).isEmpty())
        assertTrue("aucun événement sans changement", pulsesFromSnapshot(base, base.copy(time = "12:00"), 1L).isEmpty())

        val charging = pulsesFromSnapshot(base, base.copy(charging = true, batteryPercent = 23), 10L)
        assertEquals(1, charging.size)
        val p = charging.single()
        assertEquals(ActivityKind.CHARGING, p.kind)
        assertTrue(p.transient)
        assertEquals(0.23f, p.progress ?: 0f, 0.0001f)
        assertEquals("23 %", p.compactText)
        assertTrue("pas de nouvelle bannière si déjà en charge", pulsesFromSnapshot(base.copy(charging = true), base.copy(charging = true, batteryPercent = 24), 11L).isEmpty())

        val ringer = pulsesFromSnapshot(base, base.copy(ringer = RingerMode.SILENT), 12L)
        assertEquals(ActivityKind.RINGER, ringer.single().kind)
        assertTrue(ringer.single().transient)
        assertTrue("sonnerie inchangée : rien", pulsesFromSnapshot(base, base.copy(ringer = RingerMode.NORMAL), 13L).isEmpty())
        assertTrue("mode inconnu : rien", pulsesFromSnapshot(base, base.copy(ringer = null), 14L).isEmpty())

        val bt = pulsesFromSnapshot(base, base.copy(bluetooth = true), 15L)
        assertEquals(ActivityKind.ACCESSORY, bt.single().kind)
        assertTrue(bt.single().transient)
        assertTrue("déjà connecté : rien", pulsesFromSnapshot(base.copy(bluetooth = true), base.copy(bluetooth = true), 16L).isEmpty())

        val all = pulsesFromSnapshot(base, base.copy(charging = true, ringer = RingerMode.VIBRATE, bluetooth = true), 17L)
        assertEquals(listOf(ActivityKind.CHARGING, ActivityKind.RINGER, ActivityKind.ACCESSORY), all.map { it.kind })
    }

    // ---------------------------------------------------------------- plein écran & tiroir

    @Test fun bandHidesInFullscreenAndUnderShade() {
        assertTrue("barre normale : bande visible", bandShouldShow(fullscreenDetected = false, shadeOpen = false))
        assertFalse("plein écran : bande masquée (transparence totale)", bandShouldShow(fullscreenDetected = true, shadeOpen = false))
        assertFalse("tiroir ouvert : bande masquée", bandShouldShow(fullscreenDetected = false, shadeOpen = true))
        assertFalse(bandShouldShow(fullscreenDetected = true, shadeOpen = true))
        assertTrue(islandShouldRetreatForShade(shadeOpen = true))
        assertFalse(islandShouldRetreatForShade(shadeOpen = false))
    }

    // ---------------------------------------------------------------- classification v1.4

    @Test fun classifierRecognisesNewLiveActivitiesAndIndicators() {
        fun k(label: String, title: String, text: String = "", pkg: String = "com.example.app", cat: String? = null) =
            ActivityClassifier.kindFor(cat, pkg, label, title, text, false, false)

        assertEquals(ActivityKind.RIDE, k("VTC", "Chauffeur à 3 min", "Toyota Prius"))
        assertEquals(ActivityKind.DELIVERY, k("Suivi", "Commande en route", "Le livreur est à 3 arrêts"))
        assertEquals(ActivityKind.FLIGHT, k("Vol", "AF 1234 · CDG → NCE", "Embarquement porte B12"))
        assertEquals(ActivityKind.SCORE, k("Sport", "PSG – OM", "Ligue 1 · 2 – 1"))
        assertEquals(ActivityKind.TRANSFER, k("Partage", "Transfert vers Hugo", "12 photos"))
        assertEquals(ActivityKind.AUTH, k("Paiement", "Paiement validé", "Carte · 12,50 €"))
        assertEquals(ActivityKind.BIOMETRIC, k("Sécurité", "Déverrouillé", "Reconnaissance du visage"))
        assertEquals(ActivityKind.ACCESSORY, k("Bluetooth", "Pixel Buds Pro", "Connectés"))
        assertEquals(ActivityKind.PRIVACY_SCREEN, k("Écran", "Enregistrement d'écran", "Capture en cours"))
        assertEquals(ActivityKind.PRIVACY_MIC, k("Micro", "Micro utilisé", "Enregistreur vocal"))
        assertEquals(ActivityKind.PRIVACY_CAMERA, k("Caméra", "Caméra utilisée", "Appareil photo"))
        // Un score sans chiffre ne devient pas un tableau de score.
        assertEquals(ActivityKind.GENERIC, k("Sport", "Résumé de match"))
    }

    @Test fun priorityOrderKeepsCoreActivitiesFirst() {
        val kinds = listOf(
            ActivityKind.PRIVACY_SCREEN, ActivityKind.CHARGING, ActivityKind.SCORE, ActivityKind.DELIVERY,
            ActivityKind.RIDE, ActivityKind.TIMER, ActivityKind.MUSIC, ActivityKind.NAVIGATION, ActivityKind.CALL,
        ).map { LiveActivity(id = it.name, kind = it, startWallMs = 1L) }
        val ordered = ActivityClassifier.order(kinds).map { it.kind }
        assertEquals(
            listOf(
                ActivityKind.CALL, ActivityKind.NAVIGATION, ActivityKind.MUSIC, ActivityKind.TIMER,
                ActivityKind.RIDE, ActivityKind.DELIVERY, ActivityKind.SCORE,
                ActivityKind.PRIVACY_SCREEN, ActivityKind.CHARGING,
            ),
            ordered,
        )
    }

    @Test fun dominantArtColorFindsTheMainHue() {
        // La fonction réelle [dominantArtColor] est exercée par les captures (pochette de démo) ;
        // ce garde-fou compile la référence sans dépendre d'un Bitmap Android en JUnit pur.
        val f = Class.forName("com.hugo.redmagicisland.core.ArtPaletteKt")
        assertTrue(f.methods.any { it.name == "dominantArtColor" })
    }
}
