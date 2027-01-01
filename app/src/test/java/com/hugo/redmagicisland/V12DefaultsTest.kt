package com.hugo.redmagicisland

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.DemoScenario
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Vérifie les valeurs par défaut v1.2.0 et le mode démo des activités. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V12DefaultsTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        try {
            val f = Prefs::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Prefs, null)
        } catch (_: Throwable) {
        }
        ctx.getSharedPreferences("rmi_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(ctx)
        DemoData.reset()
    }

    @Test fun defaultsMatchTheValidatedPlan() {
        assertEquals("Île iPhone par défaut (pilule seule, pas de bande noire)", IslandDisplayMode.IPHONE, Prefs.displayMode)
        assertFalse("Les notifications normales restent hors de l'île par défaut", Prefs.notificationsInIsland)
        assertEquals("Thème Noir Apple par défaut", IslandTheme.APPLE_BLACK, Prefs.theme)
        assertTrue("v1.3.0 : les notifications d'activité en double sont masquées par défaut", Prefs.hideDuplicateNotifications)
    }

    @Test fun displayModeAndNotificationsInIslandPersist() {
        Prefs.displayMode = IslandDisplayMode.BLACK_BAR
        Prefs.notificationsInIsland = true
        assertEquals(IslandDisplayMode.BLACK_BAR, Prefs.displayMode)
        assertTrue(Prefs.notificationsInIsland)
        Prefs.displayMode = IslandDisplayMode.IPHONE
        Prefs.notificationsInIsland = false
        assertEquals(IslandDisplayMode.IPHONE, Prefs.displayMode)
        assertFalse(Prefs.notificationsInIsland)
    }

    @Test fun activityAppAllowlistRemembersSeenAppsAndBlocksThem() {
        Prefs.rememberActivityApp("com.spotify.music", "Spotify")
        Prefs.rememberActivityApp("com.spotify.music", "Spotify")
        Prefs.rememberActivityApp("com.google.android.deskclock", "Horloge")
        val seen = Prefs.seenActivityApps
        assertEquals(2, seen.size)
        assertTrue(seen.contains("com.spotify.music|Spotify"))
        assertTrue(Prefs.isActivityAppAllowed("com.spotify.music"))
        Prefs.setActivityAppAllowed("com.spotify.music", false)
        assertFalse(Prefs.isActivityAppAllowed("com.spotify.music"))
        assertTrue(Prefs.isActivityAppAllowed("com.google.android.deskclock"))
        Prefs.setActivityAppAllowed("com.spotify.music", true)
        assertTrue(Prefs.isActivityAppAllowed("com.spotify.music"))
        Prefs.rememberActivityApp("", "Vide")
        assertEquals(2, Prefs.seenActivityApps.size)
    }

    @Test fun everyDemoScenarioProducesItsActivity() {
        for (s in DemoScenario.values()) {
            DemoData.selectScenario(s)
            val acts = DemoData.activities(ctx)
            assertTrue("scénario vide : $s", acts.isNotEmpty())
            when (s) {
                DemoScenario.MUSIC -> assertEquals(listOf(ActivityKind.MUSIC), acts.map { it.kind })
                DemoScenario.MUSIC_TIMER -> assertEquals(listOf(ActivityKind.MUSIC, ActivityKind.TIMER), acts.map { it.kind })
                DemoScenario.TIMER -> assertEquals(listOf(ActivityKind.TIMER), acts.map { it.kind })
                DemoScenario.NAVIGATION -> assertEquals(listOf(ActivityKind.NAVIGATION), acts.map { it.kind })
                DemoScenario.CALL -> assertEquals(listOf(ActivityKind.CALL), acts.map { it.kind })
                DemoScenario.RECORDING -> assertEquals(listOf(ActivityKind.RECORDING), acts.map { it.kind })
                DemoScenario.HOTSPOT -> assertEquals(listOf(ActivityKind.HOTSPOT), acts.map { it.kind })
                DemoScenario.NOTES -> assertEquals(listOf(ActivityKind.GENERIC), acts.map { it.kind })
                DemoScenario.RIDE -> assertEquals(listOf(ActivityKind.RIDE), acts.map { it.kind })
                DemoScenario.DELIVERY -> assertEquals(listOf(ActivityKind.DELIVERY), acts.map { it.kind })
                DemoScenario.SCORE -> assertEquals(listOf(ActivityKind.SCORE), acts.map { it.kind })
                DemoScenario.FLIGHT -> assertEquals(listOf(ActivityKind.FLIGHT), acts.map { it.kind })
                DemoScenario.CHARGING -> assertEquals(listOf(ActivityKind.CHARGING), acts.map { it.kind })
                DemoScenario.RINGER -> assertEquals(listOf(ActivityKind.RINGER), acts.map { it.kind })
                DemoScenario.TRANSFER -> assertEquals(listOf(ActivityKind.TRANSFER), acts.map { it.kind })
                DemoScenario.ACCESSORY -> assertEquals(listOf(ActivityKind.ACCESSORY), acts.map { it.kind })
                DemoScenario.AUTH -> assertEquals(listOf(ActivityKind.AUTH), acts.map { it.kind })
                DemoScenario.BIOMETRIC -> assertEquals(listOf(ActivityKind.BIOMETRIC), acts.map { it.kind })
                DemoScenario.PRIVACY_MIC -> assertEquals(listOf(ActivityKind.PRIVACY_MIC), acts.map { it.kind })
                DemoScenario.PRIVACY_CAMERA -> assertEquals(listOf(ActivityKind.PRIVACY_CAMERA), acts.map { it.kind })
                DemoScenario.SCREEN_RECORD -> assertEquals(listOf(ActivityKind.PRIVACY_SCREEN), acts.map { it.kind })
            }
        }
    }

    @Test fun demoActionsPauseStopAndEndActivities() {
        DemoData.selectScenario(DemoScenario.MUSIC_TIMER)
        val timer = DemoData.activities(ctx).first { it.kind == ActivityKind.TIMER }
        assertEquals(listOf("Pause", "Arrêter"), timer.actions.map { it.title })
        DemoData.performAction(timer, 0)
        val paused = DemoData.activities(ctx).first { it.kind == ActivityKind.TIMER }
        assertFalse("minuteur en pause", paused.timerRunning)
        assertEquals("Reprendre", paused.actions[0].title)
        DemoData.performAction(paused, 0)
        assertTrue("minuteur repris", DemoData.activities(ctx).first { it.kind == ActivityKind.TIMER }.timerRunning)
        DemoData.performAction(paused, 1)
        assertTrue("minuteur arrêté : plus de minuteur", DemoData.activities(ctx).none { it.kind == ActivityKind.TIMER })

        DemoData.selectScenario(DemoScenario.CALL)
        val call = DemoData.activities(ctx).single()
        DemoData.performAction(call, 2)
        assertTrue("appel raccroché", DemoData.activities(ctx).isEmpty())

        DemoData.selectScenario(DemoScenario.RECORDING)
        val rec = DemoData.activities(ctx).single()
        DemoData.performAction(rec, 0)
        assertTrue("enregistrement arrêté", DemoData.activities(ctx).isEmpty())
    }
}
