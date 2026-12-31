package com.hugo.redmagicisland.util

import java.util.Locale

/** Formatage pur, testé par les tests unitaires. */
object Format {
    /** « 83.4 KB/s » comme la barre d'état de Hugo (point décimal, une décimale, Ko = 1024 octets). */
    fun speed(bytesPerSecond: Double): String {
        val kb = (bytesPerSecond / 1024.0).coerceAtLeast(0.0)
        return String.format(Locale.US, "%.1f KB/s", kb)
    }

    /** Taux de rafraîchissement : 143.99 -> « 144Hz », 59.95 -> « 60Hz ». */
    fun refreshRate(hz: Float): String = String.format(Locale.US, "%.0fHz", hz)

    /** 0..4 barres de signal à partir du niveau brut du modem. */
    fun signalBars(level: Int, maxLevel: Int): Int {
        if (maxLevel <= 0 || level < 0) return 0
        val ratio = level.toFloat() / maxLevel.toFloat()
        return when {
            ratio <= 0f -> 0
            ratio <= 0.25f -> 1
            ratio <= 0.5f -> 2
            ratio <= 0.75f -> 3
            else -> 4
        }
    }

    /** Arrondi d'un pourcentage de batterie 0..100. */
    fun batteryPercent(level: Int, scale: Int): Int {
        if (scale <= 0) return 0
        return ((level.toFloat() / scale.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }

    /** Durée lisible pour la carte média (mm:ss). */
    fun duration(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        return String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
    }

    /** Heure HH:mm style 24 h. */
    fun clock(hour: Int, minute: Int): String = String.format(Locale.US, "%02d:%02d", hour, minute)
}
