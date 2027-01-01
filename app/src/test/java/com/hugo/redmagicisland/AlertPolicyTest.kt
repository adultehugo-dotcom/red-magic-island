package com.hugo.redmagicisland

import com.hugo.redmagicisland.data.ModuleOutcome
import com.hugo.redmagicisland.data.computeBroken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logique anti-fausse-alerte : « service arrêté » et « fenêtre non attachée » ne sont jamais des pannes. */
class AlertPolicyTest {

    private fun outcome(id: String, label: String, critical: Boolean, ok: Boolean, text: String) =
        ModuleOutcome(id, label, critical, ok, text)

    @Test fun stoppedServiceAndDetachedWindowNeverAlert() {
        val outcomes = listOf(
            outcome("service", "Service de l'île vivant", critical = false, ok = false, text = "arrêté"),
            outcome("overlay_attache", "Fenêtre de l'île affichée", critical = false, ok = false, text = "non attachée"),
        )
        val broken = computeBroken(outcomes, wasEverOk = { true }, allowAlerts = true)
        assertTrue(broken.isEmpty())
    }

    @Test fun stateModulesAreNeverAlertableEvenIfWronglyFlaggedCritical() {
        // Ceinture et bretelles : même si un module d'état était marqué critique par erreur,
        // il ne doit jamais entrer dans la liste des modules cassés.
        val outcomes = listOf(
            outcome("service", "Service de l'île vivant", critical = true, ok = false, text = "arrêté"),
            outcome("overlay_attache", "Fenêtre de l'île affichée", critical = true, ok = false, text = "non attachée"),
        )
        val broken = computeBroken(outcomes, wasEverOk = { true }, allowAlerts = true)
        assertTrue(broken.isEmpty())
    }

    @Test fun genuineCriticModuleThatWorkedBeforeAlerts() {
        val outcomes = listOf(
            outcome("notifications", "Notifications", critical = true, ok = false, text = "accès refusé"),
            outcome("listener", "Service d'écoute connecté", critical = true, ok = false, text = "non connecté"),
        )
        val broken = computeBroken(outcomes, wasEverOk = { it == "notifications" }, allowAlerts = true)
        assertEquals(listOf("notifications : accès refusé"), broken)
    }

    @Test fun moduleNeverOkBeforeDoesNotAlert() {
        val outcomes = listOf(
            outcome("notifications", "Notifications", critical = true, ok = false, text = "accès refusé"),
        )
        assertTrue(computeBroken(outcomes, wasEverOk = { false }, allowAlerts = true).isEmpty())
    }

    @Test fun optionalModuleFailureDoesNotAlert() {
        val outcomes = listOf(
            outcome("flou", "Flou d'arrière-plan système", critical = false, ok = false, text = "désactivé"),
        )
        assertTrue(computeBroken(outcomes, wasEverOk = { true }, allowAlerts = true).isEmpty())
    }

    @Test fun disabledIslandOrDemoModeSuppressesAlerts() {
        val outcomes = listOf(
            outcome("notifications", "Notifications", critical = true, ok = false, text = "accès refusé"),
        )
        assertTrue(computeBroken(outcomes, wasEverOk = { true }, allowAlerts = false).isEmpty())
    }

    @Test fun allOkMeansNoAlert() {
        val outcomes = listOf(
            outcome("notifications", "Notifications", critical = true, ok = true, text = "ok"),
            outcome("service", "Service de l'île vivant", critical = false, ok = false, text = "désactivée"),
        )
        assertTrue(computeBroken(outcomes, wasEverOk = { true }, allowAlerts = true).isEmpty())
    }
}
