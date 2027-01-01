package com.hugo.redmagicisland.core

import android.content.Context
import android.content.SharedPreferences

/** Préférences persistantes de l'appli. */
object Prefs {
    private const val FILE = "rmi_prefs"
    private const val K_ENABLED = "island_enabled"
    private const val K_DEMO = "demo_mode"
    private const val K_STATUS_MODE = "status_mode"
    private const val K_HIDDEN = "island_hidden"
    private const val K_EVER_OK = "ever_ok_"
    private const val K_LAST_ALERT = "last_alert_hash"
    private const val K_THEME = "theme"
    private const val K_ARRANGEMENT = "arrangement"
    private const val K_SIZE = "island_size"
    private const val K_RIM = "rim_thickness_dp"
    private const val K_HAPTIC = "haptic_enabled"
    private const val K_AUTOHIDE_FS = "autohide_fullscreen"

    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) sp = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    private fun p(): SharedPreferences = sp ?: error("Prefs non initialisé")

    var islandEnabled: Boolean
        get() = p().getBoolean(K_ENABLED, false)
        // commit() : l'intention de Hugo doit survivre à un arrêt immédiat du processus.
        set(v) { p().edit().putBoolean(K_ENABLED, v).commit() }

    var demoMode: Boolean
        get() = p().getBoolean(K_DEMO, false)
        set(v) { p().edit().putBoolean(K_DEMO, v).apply() }

    var statusMode: StatusMode
        get() = if (p().getString(K_STATUS_MODE, "cover") == "immersive") StatusMode.IMMERSIVE else StatusMode.COVER
        set(v) { p().edit().putString(K_STATUS_MODE, if (v == StatusMode.IMMERSIVE) "immersive" else "cover").apply() }

    /** Île masquée temporairement par l'action « Masquer » de la notification persistante. */
    var hiddenByUser: Boolean
        get() = p().getBoolean(K_HIDDEN, false)
        set(v) { p().edit().putBoolean(K_HIDDEN, v).apply() }

    // ---------------------------------------------------------------- apparence et disposition (v1.1.0)

    var theme: IslandTheme
        get() = try {
            IslandTheme.valueOf(p().getString(K_THEME, IslandTheme.APPLE_BLACK.name) ?: IslandTheme.APPLE_BLACK.name)
        } catch (_: Throwable) {
            IslandTheme.APPLE_BLACK
        }
        set(v) { p().edit().putString(K_THEME, v.name).commit() }

    var arrangement: IslandArrangement
        get() = try {
            IslandArrangement.valueOf(p().getString(K_ARRANGEMENT, IslandArrangement.INTEGRATED_BAR.name) ?: IslandArrangement.INTEGRATED_BAR.name)
        } catch (_: Throwable) {
            IslandArrangement.INTEGRATED_BAR
        }
        set(v) { p().edit().putString(K_ARRANGEMENT, v.name).commit() }

    var islandSize: IslandSize
        get() = try {
            IslandSize.valueOf(p().getString(K_SIZE, IslandSize.NORMAL.name) ?: IslandSize.NORMAL.name)
        } catch (_: Throwable) {
            IslandSize.NORMAL
        }
        set(v) { p().edit().putString(K_SIZE, v.name).commit() }

    var rimThicknessDp: Float
        get() = try { p().getFloat(K_RIM, 1.1f).coerceIn(0.6f, 2.6f) } catch (_: Throwable) { 1.1f }
        set(v) { p().edit().putFloat(K_RIM, v.coerceIn(0.6f, 2.6f)).commit() }

    var hapticEnabled: Boolean
        get() = p().getBoolean(K_HAPTIC, true)
        set(v) { p().edit().putBoolean(K_HAPTIC, v).apply() }

    /** Masquer automatiquement l'île sur une appli en plein écran (jeu, vidéo, immersif). */
    var autoHideFullscreen: Boolean
        get() = p().getBoolean(K_AUTOHIDE_FS, true)
        set(v) { p().edit().putBoolean(K_AUTOHIDE_FS, v).commit() }

    fun wasEverOk(id: String): Boolean = p().getBoolean(K_EVER_OK + id, false)

    fun markEverOk(id: String) {
        if (!wasEverOk(id)) p().edit().putBoolean(K_EVER_OK + id, true).apply()
    }

    var lastAlertHash: String?
        get() = p().getString(K_LAST_ALERT, null)
        set(v) { p().edit().putString(K_LAST_ALERT, v).apply() }
}
