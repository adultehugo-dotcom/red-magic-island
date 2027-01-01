package com.hugo.redmagicisland.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.hugo.redmagicisland.core.IslandWindowType
import com.hugo.redmagicisland.data.Repository

/** Résultat d'une lecture réelle des fenêtres affichées (via le service d'accessibilité). */
data class WindowProbe(
    /** true = au moins une fenêtre de barre d'état (TYPE_SYSTEM, bande en haut) est visible. */
    val statusBarWindowVisible: Boolean,
    /** true = la liste des fenêtres a pu être lue (le service est connecté). */
    val listAvailable: Boolean,
    val statusBarLayer: Int?,
    val islandLayer: Int?,
    /** Couche de notre masque de barre d'état ('RedMagicIslandMask'). */
    val maskLayer: Int? = null,
    /**
     * true = une appli est probablement en plein écran immersif : AUCUNE fenêtre de barre d'état
     * n'est visible ET une fenêtre d'application occupe tout l'écran. Sert au masquage automatique.
     */
    val fullscreenLikely: Boolean = false,
    /** true = le tiroir de notifications (ou un panneau système plein écran) est ouvert. */
    val shadeOpen: Boolean = false,
    val source: String,
    val raw: String = "",
)

/**
 * Service d'accessibilité minimal (aucune lecture de texte, aucun événement traité).
 *
 * Pourquoi il existe : sur REDMAGICOS (Android 16), une fenêtre TYPE_APPLICATION_OVERLAY est
 * dessinée SOUS la barre d'état, et policy_control=immersive.status=* est ignoré. Une fenêtre
 * TYPE_ACCESSIBILITY_OVERLAY (couche 31 dans WindowManagerPolicy) est au-dessus de la barre
 * d'état (couche ~18) et de la barre de navigation (24). Ce service donne à l'appli le droit
 * d'ajouter ce type de fenêtre (app-op OP_CREATE_ACCESSIBILITY_OVERLAY) et permet de vérifier
 * réellement l'ordre des couches et la visibilité de la barre d'état.
 *
 * Il détient aussi le SEUL WindowManager autorisé à ajouter, mettre à jour et retirer les fenêtres
 * TYPE_ACCESSIBILITY_OVERLAY : celui obtenu depuis ce service d'accessibilité lui-même (son Context
 * et son WindowManager portent le jeton d'accessibilité). IslandService les utilise via [OverlayHost].
 *
 * FRAGILE-OS: si RedMagic OS change ce comportement, le service se contente d'informer
 * IslandService (repli automatique sur TYPE_APPLICATION_OVERLAY placé sous la barre d'état).
 */
class IslandAccessibilityService : AccessibilityService() {

    /** WindowManager de CE service : porte le jeton d'accessibilité (mWindowToken). */
    @Volatile private var overlayWm: WindowManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        ensureFlags()
        // À appeler sur le service d'accessibilité LUI-MÊME : c'est ce qui attache le jeton d'accessibilité.
        overlayWm = try { getSystemService(WindowManager::class.java) } catch (_: Throwable) { null }
        connected = true
        instance = this
        try {
            Repository.init(applicationContext)
            IslandService.onAccessibilityChanged()
        } catch (_: Throwable) {
        }
    }

    private fun ensureFlags() {
        try {
            val info: AccessibilityServiceInfo = serviceInfo ?: return
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            serviceInfo = info
        } catch (_: Throwable) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Aucun texte n'est lu. Seuls les changements de fenêtres servent à détecter le plein écran.
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            try {
                IslandService.onWindowsChanged()
            } catch (_: Throwable) {
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        // Retire proprement les fenêtres de l'île créées avec notre WindowManager, tant que la connexion existe.
        try {
            IslandService.onAccessibilityDisconnecting()
        } catch (_: Throwable) {
        }
        connected = false
        overlayWm = null
        if (instance === this) instance = null
        try {
            IslandService.onAccessibilityChanged()
        } catch (_: Throwable) {
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        try {
            IslandService.onAccessibilityDisconnecting()
        } catch (_: Throwable) {
        }
        connected = false
        overlayWm = null
        if (instance === this) instance = null
        try {
            IslandService.onAccessibilityChanged()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    companion object {
        @Volatile var connected: Boolean = false
            private set
        @Volatile private var instance: IslandAccessibilityService? = null

        /**
         * Hôte des fenêtres d'accessibilité : Context + WindowManager DU service d'accessibilité.
         * null si le service n'est pas connecté. IslandService ne doit jamais utiliser son propre
         * WindowManager pour TYPE_ACCESSIBILITY_OVERLAY (jeton nul → BadTokenException).
         */
        fun host(): OverlayHost? {
            val svc = instance ?: return null
            if (!connected) return null
            val wm = svc.overlayWm ?: return null
            return OverlayHost(svc, wm, IslandWindowType.ACCESSIBILITY)
        }

        fun componentName(ctx: Context): ComponentName =
            ComponentName(ctx, IslandAccessibilityService::class.java)

        /** Le service est-il coché dans Réglages → Accessibilité ? (lecture de Settings.Secure) */
        fun isEnabledInSettings(ctx: Context): Boolean {
            return try {
                val enabled = Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
                if (!enabled) return false
                val flat = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
                val cls = IslandAccessibilityService::class.java.name
                flat.split(':').any { part ->
                    val cn = ComponentName.unflattenFromString(part) ?: return@any false
                    cn.packageName == ctx.packageName && (cn.className == cls || cn.className == cls.removePrefix(ctx.packageName + "."))
                }
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * Lit la liste réelle des fenêtres de l'écran par défaut.
         * Accessibilité : la liste est triée par couche décroissante et getLayer() donne la couche
         * (plus grand = au-dessus). On repère la fenêtre de la barre d'état (TYPE_SYSTEM, bande en
         * haut, visible) et notre fenêtre d'île (titre « RedMagicIsland »).
         */
        fun probeWindows(): WindowProbe {
            val svc = instance
            if (svc == null || !connected) {
                return WindowProbe(false, false, null, null, source = "service d'accessibilité non connecté")
            }
            val wins: List<AccessibilityWindowInfo> = try {
                svc.windows ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }
            if (wins.isEmpty()) {
                return WindowProbe(false, true, null, null, source = "fenêtres d'accessibilité : liste vide")
            }
            val dm = svc.resources.displayMetrics
            val screenW = dm.widthPixels
            val screenH = dm.heightPixels
            var statusVisible = false
            var statusLayer: Int? = null
            var islandLayer: Int? = null
            var maskLayer: Int? = null
            var fullAppWindow = false
            var shadeOpen = false
            val raw = StringBuilder()
            for (w in wins) {
                val r = Rect()
                try {
                    w.getBoundsInScreen(r)
                } catch (_: Throwable) {
                    continue
                }
                val title = try { w.title?.toString() ?: "" } catch (_: Throwable) { "" }
                val layer = try { w.layer } catch (_: Throwable) { -1 }
                raw.append("#").append(w.type).append(" '").append(title).append("' ")
                    .append(r.width()).append("x").append(r.height()).append("@").append(r.top)
                    .append(" L=").append(layer).append("; ")
                // getWindows() ne liste que les fenêtres avec lesquelles un utilisateur peut interagir :
                // une fenêtre de barre d'état listée ici est donc réellement affichée.
                if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                    r.top <= 2 && r.width() >= screenW * 3 / 4 && r.height() in 1..(screenH / 4)
                ) {
                    statusVisible = true
                    statusLayer = layer
                }
                val ours = title.startsWith("RedMagicIsland")
                if (title == "RedMagicIslandMask") maskLayer = layer
                // La fenêtre de l'île porte le titre « RedMagicIsland » (le masque et le tap extérieur sont exclus).
                if (title == "RedMagicIsland" ||
                    (title.startsWith("RedMagicIsland") && !title.contains("Mask") && !title.contains("Outside"))
                ) {
                    islandLayer = layer
                }
                // Le tiroir de notifications est une fenêtre TYPE_SYSTEM qui occupe la moitié ou plus de l'écran.
                if (!ours && w.type == AccessibilityWindowInfo.TYPE_SYSTEM && r.height() >= screenH / 2) {
                    shadeOpen = true
                }
                // FRAGILE-OS: détection du plein écran par les bornes des fenêtres (aucune lecture de contenu).
                if (!ours && w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    r.top <= 2 && r.width() >= screenW * 92 / 100 && r.height() >= screenH * 92 / 100
                ) {
                    fullAppWindow = true
                }
            }
            return WindowProbe(
                statusBarWindowVisible = statusVisible,
                listAvailable = true,
                statusBarLayer = statusLayer,
                islandLayer = islandLayer,
                maskLayer = maskLayer,
                fullscreenLikely = !statusVisible && fullAppWindow && !shadeOpen,
                shadeOpen = shadeOpen,
                source = "fenêtres d'accessibilité (${wins.size})",
                raw = raw.toString(),
            )
        }
    }
}
