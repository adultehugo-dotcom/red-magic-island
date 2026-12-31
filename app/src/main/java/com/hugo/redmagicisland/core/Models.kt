package com.hugo.redmagicisland.core

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.SystemClock

/** Mode son du téléphone (AudioManager.ringerMode). */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** Icône de barre d'état d'une notification active. */
data class NotifGlyph(val key: String, val drawable: Drawable?)

/** Tout ce que l'île étirée « barre d'état » affiche. Un champ null = module indisponible, on ne dessine rien. */
data class StatusSnapshot(
    val time: String? = null,
    val refreshRate: String? = null,
    val notifGlyphs: List<NotifGlyph> = emptyList(),
    val notifOverflow: Int = 0,
    val bluetooth: Boolean = false,
    val alarm: Boolean = false,
    val ringer: RingerMode? = null,
    val netSpeed: String? = null,
    val wifi: Boolean = false,
    val signalBars: Int? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
)

/** État du lecteur média actif (MediaSession). */
data class MediaState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val art: Bitmap? = null,
    val durationMs: Long = 0L,
    val positionBaseMs: Long = 0L,
    val positionSetAt: Long = 0L,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    val packageName: String = "",
) {
    fun positionMs(now: Long = SystemClock.elapsedRealtime()): Long {
        if (durationMs <= 0L) return 0L
        val p = if (playing) positionBaseMs + (now - positionSetAt) else positionBaseMs
        return p.coerceIn(0L, durationMs)
    }

    fun progress(now: Long = SystemClock.elapsedRealtime()): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs(now).toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

/** Résultat d'un module : soit une valeur, soit une erreur lisible. Jamais d'exception qui remonte. */
sealed class ModuleState<out T> {
    data class Ok<T>(val value: T, val display: String) : ModuleState<T>()
    data class Ko(val error: String) : ModuleState<Nothing>()
}

/** Ligne du diagnostic. */
data class ModuleDiag(
    val id: String,
    val label: String,
    val ok: Boolean,
    val value: String,
    val critical: Boolean,
    val checkedAt: Long = System.currentTimeMillis(),
)

/** Ordre des vues de l'île. */
enum class IslandState { COLLAPSED, STATUS, MEDIA }

enum class StatusMode { COVER, IMMERSIVE }
