package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.ActivityClassifier
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.ActivityMerge
import com.hugo.redmagicisland.core.DiagStatus
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandSpring
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.diagStatusFor
import com.hugo.redmagicisland.core.extractNavCompact
import com.hugo.redmagicisland.core.shouldAutoHideFullscreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Preuves JUnit (sans téléphone) des corrections de la v1.3.0 :
 * filtre des activités vivantes, navigation lisible sans « GPS », fusion sans doublon,
 * diagnostic honnête, plein écran sans clignotement, ressort Apple.
 */
class V13CorrectionsTest {

    // ---------------------------------------------------------------- point 4 : activité repliée

    @Test fun genericOngoingNotificationIsNotAnActivity() {
        assertFalse(
            "une notification permanente générique (playlist, pub) ne doit pas devenir une activité",
            ActivityClassifier.isLiveOngoing(
                category = "android.intent.category.SERVICE",
                kind = ActivityClassifier.kindFor("android.intent.category.SERVICE", "com.spotify.music", "Spotify", "Spotify", "Vos nouveautés", false, false),
                hasChronometer = false,
                hasProgress = false,
            ),
        )
        assertFalse(ActivityClassifier.isLiveOngoing(null, ActivityKind.GENERIC, false, false))
        assertTrue("chrono vivant", ActivityClassifier.isLiveOngoing(null, ActivityKind.GENERIC, true, false))
        assertTrue("progression vivante", ActivityClassifier.isLiveOngoing(null, ActivityKind.GENERIC, false, true))
        assertTrue("appel vivant", ActivityClassifier.isLiveOngoing(ActivityClassifier.CAT_CALL, ActivityKind.GENERIC, false, false))
        assertTrue("navigation vivante", ActivityClassifier.isLiveOngoing(ActivityClassifier.CAT_NAVIGATION, ActivityKind.GENERIC, false, false))
        assertTrue("minuteur vivant", ActivityClassifier.isLiveOngoing(null, ActivityKind.TIMER, false, false))
    }

    // ---------------------------------------------------------------- point 6 : navigation

    @Test fun navigationCompactShowsDistanceNeverGps() {
        assertEquals("210 m", extractNavCompact("Rte du Chalet-Vieux", "Tournez à droite dans 210 m"))
        assertEquals("1,2 km", extractNavCompact("Tournez à droite", "Puis 1,2 km"))
        assertEquals("12 min", extractNavCompact("Navigation", "12 min"))
        // Une notification qui ne contient qu'un libellé « GPS » ne fabrique rien : jamais « GPS » dans la pilule.
        assertEquals("", extractNavCompact("GPS", "Localisation activée"))
        assertFalse(extractNavCompact("GPS", "En route").contains("GPS"))
    }

    // ---------------------------------------------------------------- point 3 : aucune activité en double

    @Test fun mergeNeverShowsSameActivityTwice() {
        val media = LiveActivity(id = "media:com.spotify.music", kind = ActivityKind.MUSIC, packageName = "com.spotify.music", title = "SPIT IN MY FACE!", appLabel = "Spotify")
        val spotifyNotif = LiveActivity(id = "notif:spotify", kind = ActivityKind.GENERIC, packageName = "com.spotify.music", title = "Spotify", appLabel = "Spotify")
        val maps1 = LiveActivity(id = "notif:maps1", kind = ActivityKind.NAVIGATION, packageName = "com.google.android.apps.maps", title = "Rte du Chalet-Vieux", compactText = "210 m", sourceKey = "k1")
        val maps2 = LiveActivity(id = "notif:maps2", kind = ActivityKind.NAVIGATION, packageName = "com.google.android.apps.maps", title = "Rte du Chalet-Vieux", compactText = "210 m", sourceKey = "k2")
        val clock = LiveActivity(id = "notif:clock", kind = ActivityKind.TIMER, packageName = "com.google.android.deskclock", title = "Minuteur", sourceKey = "k3")
        val blocked = LiveActivity(id = "notif:blocked", kind = ActivityKind.CALL, packageName = "com.blocked.app", title = "Bloqué")

        val merged = ActivityMerge.merge(media, listOf(spotifyNotif, maps1, maps2, clock, blocked), setOf("com.blocked.app"))
        assertEquals("média + 1 navigation + 1 minuteur seulement", 3, merged.size)
        assertEquals(1, merged.count { it.kind == ActivityKind.MUSIC })
        assertEquals(1, merged.count { it.kind == ActivityKind.NAVIGATION })
        assertEquals(1, merged.count { it.packageName == "com.google.android.apps.maps" })
        assertTrue(merged.none { it.packageName == "com.spotify.music" && it.kind != ActivityKind.MUSIC })
        assertTrue(merged.none { it.packageName == "com.blocked.app" })
        assertEquals(listOf(ActivityKind.NAVIGATION, ActivityKind.MUSIC, ActivityKind.TIMER), merged.map { it.kind })
    }

    // ---------------------------------------------------------------- point 8 : diagnostic honnête

    @Test fun diagnosticsNeverShowRedFailForUnusedModes() {
        val (s1, v1) = diagStatusFor("immersif", ok = false, critical = true, value = "KO - ignoré", displayMode = IslandDisplayMode.IPHONE)
        assertEquals(DiagStatus.NOT_USED, s1)
        assertTrue(v1.contains("Non utilisé dans ce mode"))

        val (s2, _) = diagStatusFor("flou", ok = false, critical = false, value = "KO", displayMode = IslandDisplayMode.IPHONE)
        assertEquals(DiagStatus.NOT_USED, s2)

        val (s3, v3) = diagStatusFor("masque", ok = false, critical = true, value = "non vérifié — couche absente de la liste", displayMode = IslandDisplayMode.IPHONE)
        assertEquals(DiagStatus.UNVERIFIED, s3)
        assertTrue(v3.startsWith("Non vérifiable ici"))

        val (s4, _) = diagStatusFor("overlay", ok = false, critical = true, value = "refusé", displayMode = IslandDisplayMode.IPHONE)
        assertEquals("un vrai échec critique reste rouge", DiagStatus.FAIL, s4)

        val (s5, _) = diagStatusFor("overlay", ok = true, critical = true, value = "OK", displayMode = IslandDisplayMode.BLACK_BAR)
        assertEquals(DiagStatus.OK, s5)
    }

    // ---------------------------------------------------------------- point 6/7 : plein écran

    @Test fun autoHideOnlyAfterTwoDetectionsAndNeverWithActivityOrShade() {
        assertTrue(shouldAutoHideFullscreen(true, true, 2, 0, false))
        assertFalse("une seule mesure ne suffit pas", shouldAutoHideFullscreen(true, true, 1, 0, false))
        assertFalse("jamais pendant une activité (navigation, musique…)", shouldAutoHideFullscreen(true, true, 5, 1, false))
        assertFalse("jamais quand le tiroir est ouvert", shouldAutoHideFullscreen(true, true, 5, 0, true))
        assertFalse("option désactivée", shouldAutoHideFullscreen(false, true, 5, 0, false))
        assertFalse("pas en plein écran", shouldAutoHideFullscreen(true, false, 5, 0, false))
    }

    // ---------------------------------------------------------------- point 10 : ressort Apple

    @Test fun springIsAppleLikeSmoothAndQuick() {
        assertEquals(0f, IslandSpring.sample(0f), 0.001f)
        val (peak, at) = IslandSpring.overshootPeak()
        assertTrue("léger dépassement 0,5–4 % (obtenu $peak)", peak in 0.005f..0.04f)
        assertTrue("pic autour de 0,25–0,42 s (obtenu $at)", at in 0.25f..0.42f)
        val settle = IslandSpring.settlingTimeSec(0.01f)
        assertTrue("stabilisation 0,28–0,45 s (obtenu $settle)", settle in 0.28f..0.45f)
        val settle2 = IslandSpring.settlingTimeSec(0.02f)
        assertTrue("retour visuel ~0,22–0,36 s (obtenu $settle2)", settle2 in 0.22f..0.36f)
        // Aucun saut : pas de pas > 25 % de la course entre deux images à 120 Hz (8,3 ms).
        // (ressort v1.4 plus vif : ~21 % au premier pas, contre ~13 % avec l'ancien 170.)
        var prev = IslandSpring.sample(0f)
        var t = 0.008f
        while (t < 0.6f) {
            val cur = IslandSpring.sample(t)
            assertTrue("saut detecte a t=$t : ${kotlin.math.abs(cur - prev)}", kotlin.math.abs(cur - prev) < 0.25f)
            prev = cur
            t += 0.008f
        }
        assertEquals(1f, IslandSpring.sample(1.2f), 0.002f)
    }

    @Test fun springConstantsMatchTheDesign() {
        // v1.4.0 : masse 1,0 ; raideur 320 ; amortissement 28 (fraction 0,783 ; réponse 0,351 s).
        assertEquals(1f, IslandSpring.MASS, 0.0001f)
        assertEquals(320f, IslandSpring.STIFFNESS, 0.001f)
        assertEquals(28f, IslandSpring.DAMPING, 0.001f)
        assertEquals(0.7826f, IslandSpring.DAMPING_RATIO, 0.002f)
        assertEquals(0.351f, IslandSpring.responseSec(), 0.002f)
        assertTrue(IslandSpring.responseSec() in 0.35f..0.45f)
        assertTrue(IslandSpring.dampingFraction() in 0.78f..0.85f)
        assertEquals(0.06f, IslandSpring.MAX_OVERSHOOT, 0.0001f)
    }
}
