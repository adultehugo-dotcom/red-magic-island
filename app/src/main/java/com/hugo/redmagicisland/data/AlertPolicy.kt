package com.hugo.redmagicisland.data

/**
 * Modules d'état : « service arrêté », « fenêtre non attachée ».
 * Ce ne sont JAMAIS des incompatibilités avec une mise à jour du téléphone :
 * l'île peut être éteinte par Hugo, tuée par le système, en mode démo, écran verrouillé…
 * Ils ne doivent donc jamais entrer dans la liste des modules cassés ni déclencher l'alerte.
 */
val NEVER_ALERT_IDS: Set<String> = setOf("service", "overlay_attache")

data class ModuleOutcome(
    val id: String,
    val label: String,
    val critical: Boolean,
    val ok: Boolean,
    val text: String,
)

/**
 * Calcule la liste des modules « cassés » qui déclenchent l'alerte de compatibilité.
 * Règle : uniquement un module critique, qui a déjà fonctionné (wasEverOk), qui échoue maintenant,
 * et jamais les modules d'état. Aucune alerte si l'île est désactivée ou en mode démo.
 */
fun computeBroken(
    outcomes: List<ModuleOutcome>,
    wasEverOk: (String) -> Boolean,
    allowAlerts: Boolean,
): List<String> {
    if (!allowAlerts) return emptyList()
    return outcomes
        .filter { !it.ok && it.critical && it.id !in NEVER_ALERT_IDS && wasEverOk(it.id) }
        .map { "${it.label.lowercase()} : ${it.text}" }
}
