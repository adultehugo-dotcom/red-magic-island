package com.hugo.redmagicisland

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.data.ALL_MODULES
import com.hugo.redmagicisland.data.OverlayAttachedModule
import com.hugo.redmagicisland.data.Repository
import com.hugo.redmagicisland.data.ServiceModule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Vérifie le vrai Repository : l'île arrêtée ne déclenche plus l'alerte de compatibilité. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RepositoryAlertTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        // Réinitialise les singletons entre les tests Robolectric (statiques JVM partagés).
        try {
            val f = Prefs::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Prefs, null)
        } catch (_: Throwable) {
        }
        try {
            val f = Repository::class.java.getDeclaredField("app")
            f.isAccessible = true
            f.set(Repository, null)
        } catch (_: Throwable) {
        }
        ctx.getSharedPreferences("rmi_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(ctx)
        Repository.init(ctx)
        Repository.onBreakage = null
        Repository.onAlertCleared = null
    }

    private fun idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun serviceAndWindowModulesAreNotCritical() {
        assertFalse(ServiceModule.critical)
        assertFalse(OverlayAttachedModule.critical)
        assertTrue(ALL_MODULES.any { it.id == "service" })
        assertTrue(ALL_MODULES.any { it.id == "overlay_attache" })
        assertTrue(ALL_MODULES.any { it.id == "accessibilite" })
    }

    @Test fun stoppedIslandNeverRaisesCompatAlertEvenIfMarkedOkBefore() {
        Prefs.islandEnabled = true
        Prefs.demoMode = false
        // Reproduction exacte de l'état du téléphone de Hugo en v1.0.0.
        Prefs.markEverOk("service")
        Prefs.markEverOk("overlay_attache")
        Prefs.lastAlertHash = "ancienne-alerte"
        var alerted = false
        var cleared = false
        Repository.onBreakage = { alerted = true }
        Repository.onAlertCleared = { cleared = true }

        Repository.runDiagnostics()
        idle()

        assertTrue("aucun bandeau rouge quand l'île est juste arrêtée", Repository.broken.value.isEmpty())
        assertFalse("aucune notification d'incompatibilité", alerted)
        assertNull(Prefs.lastAlertHash)
        assertTrue("l'ancienne notification est annulée", cleared)
        val diag = Repository.diag.value.associateBy { it.id }
        assertFalse(diag.getValue("service").ok)
        assertFalse(diag.getValue("overlay_attache").ok)
        assertFalse(diag.getValue("service").critical)
        assertFalse(diag.getValue("overlay_attache").critical)
    }

    @Test fun genuineApiBreakageStillAlertsAndDemoModeClearsIt() {
        Prefs.islandEnabled = true
        Prefs.demoMode = false
        Prefs.markEverOk("notifications")
        var alerted: List<String>? = null
        var cleared = false
        Repository.onBreakage = { alerted = it }
        Repository.onAlertCleared = { cleared = true }

        // Dans Robolectric, l'accès aux notifications n'est pas accordé : NotificationsModule échoue.
        Repository.runDiagnostics()
        idle()
        assertTrue(Repository.broken.value.isNotEmpty())
        assertTrue(alerted != null)
        assertFalse(Prefs.lastAlertHash.isNullOrEmpty())

        // Mode démo : aucune alerte d'un test précédent ne doit rester à l'écran.
        Prefs.demoMode = true
        Repository.runDiagnostics()
        idle()
        assertTrue(Repository.broken.value.isEmpty())
        assertTrue(cleared)
        assertNull(Prefs.lastAlertHash)
    }

    @Test fun disabledIslandSuppressesAlerts() {
        Prefs.islandEnabled = false
        Prefs.demoMode = false
        Prefs.markEverOk("notifications")
        Repository.onBreakage = { throw AssertionError("aucune alerte ne doit être émise") }

        Repository.runDiagnostics()
        idle()

        assertTrue(Repository.broken.value.isEmpty())
        assertNull(Prefs.lastAlertHash)
    }
}
