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
    private const val K_DISPLAY_MODE = "display_mode_v12"
    private const val K_NOTIF_IN_ISLAND = "notifications_in_island"
    private const val K_BLOCKED_APPS = "blocked_activity_apps"
    private const val K_SEEN_APPS = "seen_activity_apps"
    private const val K_HIDE_DUPLICATES = "hide_duplicate_notifications"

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

    /** Conservé pour compatibilité des anciennes préférences ; remplacé par [displayMode] en v1.2.0. */
    var arrangement: IslandArrangement
        get() = try {
            IslandArrangement.valueOf(p().getString(K_ARRANGEMENT, IslandArrangement.INTEGRATED_BAR.name) ?: IslandArrangement.INTEGRATED_BAR.name)
        } catch (_: Throwable) {
            IslandArrangement.INTEGRATED_BAR
        }
        set(v) { p().edit().putString(K_ARRANGEMENT, v.name).commit() }

    /** Mode d'affichage v1.2.0 : « Île iPhone » par défaut (pilule seule, fond transparent autour). */
    var displayMode: IslandDisplayMode
        get() = try {
            IslandDisplayMode.valueOf(p().getString(K_DISPLAY_MODE, IslandDisplayMode.IPHONE.name) ?: IslandDisplayMode.IPHONE.name)
        } catch (_: Throwable) {
            IslandDisplayMode.IPHONE
        }
        set(v) { p().edit().putString(K_DISPLAY_MODE, v.name).commit() }

    /** Option : les notifications normales s'affichent aussi dans l'île (désactivé par défaut, comme sur iPhone). */
    var notificationsInIsland: Boolean
        get() = p().getBoolean(K_NOTIF_IN_ISLAND, false)
        set(v) { p().edit().putBoolean(K_NOTIF_IN_ISLAND, v).commit() }

    /**
     * Option v1.3.0 : quand une activité est affichée dans l'île, sa notification d'origine
     * (Spotify MediaStyle, Maps, minuteur…) est mise en sourdine par le service d'écoute pour
     * éviter le doublon dans le tiroir de notifications. Android refuse parfois : ce n'est
     * jamais forcé (aucune annulation d'une notification permanente n'est possible).
     */
    var hideDuplicateNotifications: Boolean
        get() = p().getBoolean(K_HIDE_DUPLICATES, true)
        set(v) { p().edit().putBoolean(K_HIDE_DUPLICATES, v).commit() }

    /** Applis dont les activités sont ignorées dans l'île (réglage par appli). */
    var blockedActivityApps: Set<String>
        get() = p().getStringSet(K_BLOCKED_APPS, emptySet())?.toSet() ?: emptySet()
        set(v) { p().edit().putStringSet(K_BLOCKED_APPS, v).commit() }

    /** Applis déjà vues avec une activité, format « package|Nom » (liste de réglages par appli). */
    var seenActivityApps: Set<String>
        get() = p().getStringSet(K_SEEN_APPS, emptySet())?.toSet() ?: emptySet()
        set(v) { p().edit().putStringSet(K_SEEN_APPS, v).apply() }

    fun rememberActivityApp(pkg: String, label: String) {
        if (pkg.isBlank()) return
        val entry = "$pkg|${label.replace("|", " ").trim()}"
        val cur = seenActivityApps
        if (cur.none { it.substringBefore("|") == pkg }) {
            seenActivityApps = cur + entry
        }
    }

    fun isActivityAppAllowed(pkg: String): Boolean = pkg !in blockedActivityApps

    fun setActivityAppAllowed(pkg: String, allowed: Boolean) {
        val cur = blockedActivityApps
        blockedActivityApps = if (allowed) cur - pkg else cur + pkg
    }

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
