package com.hugo.redmagicisland.core

/**
 * Événements système éphémères (v1.4.0), déduits des instantanés réels de l'état du téléphone :
 * - branchement du chargeur → bannière « En charge » avec anneau de batterie ;
 * - changement de mode sonnerie → bannière silence / vibreur / son ;
 * - connexion d'un accessoire Bluetooth → bannière accessoire.
 *
 * Fonction pure : un même couple (avant, après) produit toujours les mêmes bannières, ce qui est
 * vérifié en JUnit sans téléphone. Le service les affiche 4,5 s puis les retire.
 */
fun pulsesFromSnapshot(
    prev: StatusSnapshot?,
    cur: StatusSnapshot,
    nowWallMs: Long = System.currentTimeMillis(),
): List<LiveActivity> {
    if (prev == null) return emptyList()
    val out = ArrayList<LiveActivity>(3)
    if (!prev.charging && cur.charging) {
        val pct = cur.batteryPercent
        out.add(
            LiveActivity(
                id = "pulse:charging",
                kind = ActivityKind.CHARGING,
                appLabel = "Batterie",
                title = "En charge",
                subtitle = if (pct != null) "Batterie $pct %" else "Charge en cours",
                text = pct?.let { "$it %" } ?: "",
                compactText = pct?.let { "$it %" } ?: "",
                progress = pct?.let { (it / 100f).coerceIn(0f, 1f) },
                transient = true,
                startWallMs = nowWallMs,
            ),
        )
    }
    if (prev.ringer != cur.ringer && cur.ringer != null) {
        val r = cur.ringer
        val title = when (r) {
            RingerMode.SILENT -> "Silencieux"
            RingerMode.VIBRATE -> "Vibreur"
            RingerMode.NORMAL -> "Sonnerie"
        }
        val sub = when (r) {
            RingerMode.SILENT -> "Sonnerie coupée"
            RingerMode.VIBRATE -> "Sonnerie en vibreur"
            RingerMode.NORMAL -> "Mode son normal"
        }
        out.add(
            LiveActivity(
                id = "pulse:ringer-${r.name.lowercase()}",
                kind = ActivityKind.RINGER,
                appLabel = "Son",
                title = title,
                subtitle = sub,
                text = sub,
                compactText = title,
                transient = true,
                startWallMs = nowWallMs,
            ),
        )
    }
    if (!prev.bluetooth && cur.bluetooth) {
        out.add(
            LiveActivity(
                id = "pulse:accessory",
                kind = ActivityKind.ACCESSORY,
                appLabel = "Bluetooth",
                title = "Appareil Bluetooth connecté",
                subtitle = "Audio sans fil",
                text = "Connecté",
                compactText = "OK",
                transient = true,
                startWallMs = nowWallMs,
            ),
        )
    }
    return out
}
