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

    fun wasEverOk(id: String): Boolean = p().getBoolean(K_EVER_OK + id, false)

    fun markEverOk(id: String) {
        if (!wasEverOk(id)) p().edit().putBoolean(K_EVER_OK + id, true).apply()
    }

    var lastAlertHash: String?
        get() = p().getString(K_LAST_ALERT, null)
        set(v) { p().edit().putString(K_LAST_ALERT, v).apply() }
}
