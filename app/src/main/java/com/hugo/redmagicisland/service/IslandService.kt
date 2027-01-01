package com.hugo.redmagicisland.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hugo.redmagicisland.R
import com.hugo.redmagicisland.core.DisplayProof
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.data.Repository
import com.hugo.redmagicisland.overlay.IslandView
import com.hugo.redmagicisland.overlay.StatusBarMaskView
import com.hugo.redmagicisland.ui.MainActivity

/**
 * Service de premier plan de l'île (specialUse) :
 * - fenêtre de l'île : TYPE_ACCESSIBILITY_OVERLAY (couche 31, AU-DESSUS de la barre d'état)
 *   quand le service d'accessibilité est connecté ; sinon repli automatique sur
 *   TYPE_APPLICATION_OVERLAY placé SOUS la barre d'état pour rester visible ;
 * - masque noir au-dessus de la vraie barre d'état (uniquement en mode accessibilité) pour que
 *   la capsule repliée soit seule visible en haut, avec un trou transparent sous l'île ;
 * - seconde fenêtre transparente plein écran, active seulement quand l'île est étirée ;
 * - ticker 1 Hz seulement quand l'île est étirée ou qu'un média joue, sinon réveil à la minute ;
 * - auto-diagnostic au démarrage, à chaque allumage d'écran et une fois par heure ;
 * - « Preuve d'affichage » réelle : attachement, visibilité, type de fenêtre, couches réelles,
 *   barre d'état réellement visible, dernière erreur d'ajout ;
 * - masquée quand l'écran est éteint ou verrouillé.
 */
class IslandService : Service(), IslandView.Host {

    companion object {
        const val ACTION_START = "com.hugo.redmagicisland.action.START"
        const val ACTION_STOP = "com.hugo.redmagicisland.action.STOP"
        const val ACTION_TOGGLE_HIDE = "com.hugo.redmagicisland.action.TOGGLE_HIDE"

        const val NOTIF_ID_PERSISTENT = 1001
        const val NOTIF_ID_ALERT = 1002
        const val CHANNEL_PERSISTENT = "island_persistent"
        const val CHANNEL_ALERT = "island_alert"

        const val ALERT_TEXT = "Red Magic Island n'est plus compatible avec la nouvelle mise à jour de ton téléphone. Demande à Freebuff de modifier l'application pour l'adapter."

        const val MASK_TITLE = "RedMagicIslandMask"
        const val ISLAND_TITLE = "RedMagicIsland"

        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var overlayAttached: Boolean = false
            private set
        /** Dernière preuve réelle d'affichage, lue par le Diagnostic et l'Accueil. */
        @Volatile var displayProof: DisplayProof = DisplayProof()
            private set

        @Volatile private var instance: IslandService? = null
        @Volatile private var appCtx: Context? = null

        fun start(ctx: Context) {
            appCtx = ctx.applicationContext
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, IslandService::class.java).setAction(ACTION_START))
            } catch (_: Throwable) {
                // FRAGILE-OS: Android 15+ peut refuser un démarrage en arrière-plan ; l'appli relance depuis l'activité.
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, IslandService::class.java))
            } catch (_: Throwable) {
            }
        }

        fun toggleHide(ctx: Context) {
            try {
                ctx.startService(Intent(ctx, IslandService::class.java).setAction(ACTION_TOGGLE_HIDE))
            } catch (_: Throwable) {
            }
        }

        /** Appelé quand le service d'accessibilité se connecte ou se déconnecte. */
        fun onAccessibilityChanged() {
            Handler(Looper.getMainLooper()).post {
                val i = instance
                if (i != null) {
                    i.handleAccessibilityChanged()
                } else {
                    val c = appCtx ?: return@post
                    try {
                        Prefs.init(c)
                        if (IslandAccessibilityService.connected && Prefs.islandEnabled) start(c)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        /** Force une mise à jour immédiate de la preuve d'affichage (bouton Diagnostic). */
        fun refreshDisplayProofNow() {
            val i = instance ?: return
            Handler(Looper.getMainLooper()).post {
                i.updateDisplayProof()
                Repository.runDiagnostics()
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var view: IslandView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var outsideView: View? = null
    private var outsideParams: WindowManager.LayoutParams? = null
    private var maskView: StatusBarMaskView? = null
    private var maskParams: WindowManager.LayoutParams? = null
    private var screenW = 1080
    private var screenH = 2400
    private var statusBarHeightPx = 0
    private var cutoutTopPx = 0
    private var topY = 0
    private var outsideActive = false

    /** Type réellement utilisé pour les fenêtres de l'île. */
    private var windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    /** Repli vérifié : la fenêtre d'accessibilité reste sous la barre d'état → on place l'île dessous. */
    private var forceBelowStatusBar = false
    private var lastAddError: String? = null
    private var statusBarVisibleHint: Boolean? = null
    private var verificationGeneration = 0

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ cycle de vie

    override fun onCreate() {
        super.onCreate()
        instance = this
        appCtx = applicationContext
        Repository.init(this)
        wm = getSystemService(WindowManager::class.java)
        createChannels()
        Repository.onChange = { onDataChanged() }
        Repository.onBreakage = { broken -> postBreakageNotification(broken) }
        Repository.onAlertCleared = { cancelBreakageNotification() }
        try {
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            })
        } catch (_: Throwable) {
        }
        try {
            getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, main)
        } catch (_: Throwable) {
        }
        try {
            wm.addCrossWindowBlurEnabledListener(blurListener)
        } catch (_: Throwable) {
        }
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Respecte l'interrupteur « Afficher l'île » : si Hugo l'a éteint, ne pas rallumer le service.
        if (!Prefs.islandEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val n = buildPersistentNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID_PERSISTENT, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID_PERSISTENT, n)
            }
        } catch (_: Throwable) {
        }
        if (action == ACTION_TOGGLE_HIDE) {
            Prefs.hiddenByUser = !Prefs.hiddenByUser
            notifyPersistent()
        }
        updateMetrics()
        syncVisibility()
        Repository.runDiagnostics()
        main.removeCallbacks(ticker)
        main.post(ticker)
        main.removeCallbacks(hourlyDiag)
        main.postDelayed(hourlyDiag, 3_600_000L)
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        if (instance === this) instance = null
        main.removeCallbacksAndMessages(null)
        Repository.onChange = null
        Repository.onBreakage = null
        Repository.onAlertCleared = null
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        try {
            getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
        } catch (_: Throwable) {
        }
        try {
            wm.removeCrossWindowBlurEnabledListener(blurListener)
        } catch (_: Throwable) {
        }
        hideOverlay()
        overlayAttached = false
        updateDisplayProof()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.post {
            updateMetrics()
            view?.relayout()
            scheduleVerification()
            Repository.runDiagnostics()
        }
    }

    /** Le service d'accessibilité vient de se connecter ou de se déconnecter : réattache l'île avec le bon type. */
    private fun handleAccessibilityChanged() {
        if (!Prefs.islandEnabled) {
            Repository.runDiagnostics()
            return
        }
        forceBelowStatusBar = false
        lastAddError = null
        if (view != null) hideOverlay()
        updateMetrics()
        if (shouldShow()) showOverlay()
        else updateDisplayProof()
        Repository.runDiagnostics()
    }

    // ------------------------------------------------------------------ écran / verrouillage

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    hideOverlay()
                    updateDisplayProof()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> main.postDelayed({
                    syncVisibility()
                    scheduleVerification()
                }, 200L)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            main.post {
                updateMetrics()
                view?.relayout()
                Repository.refreshStatus()
                scheduleVerification()
            }
        }
    }

    private val blurListener = java.util.function.Consumer<Boolean> { enabled ->
        main.post {
            view?.blurEnabled = enabled
            islandParams?.let { p ->
                if (enabled) p.flags = p.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                else p.flags = p.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                view?.let { v -> try { wm.updateViewLayout(v, p) } catch (_: Throwable) {} }
            }
        }
    }

    private fun isBlurEnabled(): Boolean = try {
        wm.isCrossWindowBlurEnabled
    } catch (_: Throwable) {
        false
    }

    private fun isInteractiveUnlocked(): Boolean {
        return try {
            val pm = getSystemService(PowerManager::class.java)
            val km = getSystemService(KeyguardManager::class.java)
            (pm?.isInteractive ?: true) && !(km?.isKeyguardLocked ?: false)
        } catch (_: Throwable) {
            true
        }
    }

    private fun shouldShow(): Boolean = !Prefs.hiddenByUser && isInteractiveUnlocked() &&
        (IslandAccessibilityService.connected || Settings.canDrawOverlays(this))

    private fun syncVisibility() {
        if (shouldShow()) {
            if (view == null) showOverlay()
        } else {
            hideOverlay()
            updateDisplayProof()
        }
        Repository.refreshStatus()
    }

    // ------------------------------------------------------------------ mesure de l'écran

    private fun updateMetrics() {
        var statusH = 0
        var cutTop = 0
        var visibleStatusTop = -1
        var fromMetrics = false
        try {
            val m = wm.currentWindowMetrics
            screenW = m.bounds.width()
            screenH = m.bounds.height()
            val insets = m.windowInsets
            statusH = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            cutTop = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout()).top
            // getInsets() (sans IgnoringVisibility) tient compte de la visibilité réelle de la barre.
            visibleStatusTop = insets.getInsets(WindowInsets.Type.statusBars()).top
            fromMetrics = true
        } catch (_: Throwable) {
        }
        if (!fromMetrics) {
            val dm = resources.displayMetrics
            screenW = dm.widthPixels
            screenH = dm.heightPixels
        }
        if (statusH <= 0) {
            try {
                val res = resources.getIdentifier("status_bar_height", "dimen", "android")
                if (res > 0) statusH = resources.getDimensionPixelSize(res)
            } catch (_: Throwable) {
            }
        }
        statusBarHeightPx = statusH
        cutoutTopPx = cutTop
        if (visibleStatusTop >= 0) statusBarVisibleHint = visibleStatusTop > 0
        applyTopY()
        view?.expandedWidthPx = (screenW - dp(22f)).toFloat()
        updateMaskWindow()
    }

    private fun applyTopY() {
        val collapsedH = dp(34f)
        val statusVisible = statusBarVisibleHint ?: true
        val overStatus = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        topY = when {
            // Repli visible : juste sous la barre d'état, jamais derrière.
            !overStatus && statusVisible -> statusBarHeightPx + dp(4f)
            // Mode accessibilité au-dessus de la barre d'état : capsule centrée dans la zone masquée.
            overStatus && statusVisible -> ((statusBarHeightPx - collapsedH) / 2).coerceAtLeast(0)
            cutoutTopPx > statusBarHeightPx / 2 -> cutoutTopPx + dp(2f)
            else -> ((statusBarHeightPx - collapsedH) / 2).coerceAtLeast(0)
        }
    }

    // ------------------------------------------------------------------ fenêtres

    private fun overlayFlags(blur: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        if (blur) flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        return flags
    }

    private fun statusBarVisibleForMask(): Boolean {
        val probe = IslandAccessibilityService.probeWindows()
        if (probe.statusBarWindowVisible) return true
        if (probe.listAvailable) {
            // Le service d'accessibilité ne voit pas de barre d'état visible : confirme avec les insets.
            statusBarVisibleHint?.let { return it }
            return false
        }
        return statusBarVisibleHint ?: true
    }

    private fun showOverlay() {
        if (view != null) return
        lastAddError = null
        if (IslandAccessibilityService.connected) {
            if (tryShowOverlay(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)) return
            // Type accessibilité refusé : repli automatique sur l'overlay classique.
            cleanupPartialWindows()
        }
        if (Settings.canDrawOverlays(this)) {
            tryShowOverlay(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        } else {
            windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            overlayAttached = false
            if (lastAddError == null) lastAddError = "Affichage par-dessus les autres applis non autorisé"
            updateDisplayProof()
        }
    }

    /**
     * Tente d'ajouter les fenêtres avec le type demandé. En cas d'échec (SecurityException…),
     * retire tout ce qui a été ajouté et renvoie false : l'appelant peut alors se replier.
     */
    private fun tryShowOverlay(type: Int): Boolean {
        windowType = type
        applyTopY()
        val overStatus = type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        var addedOutside = false
        var addedIsland = false
        var addedMask = false
        try {
            val blur = isBlurEnabled()

            // 1) masque noir au-dessus de la vraie barre d'état (mode accessibilité seulement)
            if (overStatus && statusBarHeightPx > 0 && statusBarVisibleForMask()) {
                val mv = StatusBarMaskView(this)
                val mp = WindowManager.LayoutParams(
                    screenW, statusBarHeightPx,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT,
                )
                mp.gravity = Gravity.TOP or Gravity.START
                mp.x = 0
                mp.y = 0
                mp.setTitle(MASK_TITLE)
                mp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                wm.addView(mv, mp)
                maskView = mv
                maskParams = mp
                addedMask = true
            }

            // 2) fenêtre de tap extérieur, ajoutée AVANT l'île pour rester en dessous
            val ov = View(this)
            ov.setBackgroundColor(0x00000000)
            ov.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) onCollapse()
                true
            }
            val op = WindowManager.LayoutParams(
                dp(2f), dp(2f),
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            op.gravity = Gravity.TOP or Gravity.START
            op.x = -dp(20f)
            op.y = -dp(20f)
            op.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            op.setTitle("RedMagicIslandOutside")
            wm.addView(ov, op)
            outsideView = ov
            outsideParams = op
            outsideActive = false
            addedOutside = true

            // 3) fenêtre de l'île, de la taille exacte de la forme (+ marge d'ombre)
            val v = IslandView(this)
            v.host = this
            v.blurEnabled = blur
            v.expandedWidthPx = (screenW - dp(22f)).toFloat()
            val p = WindowManager.LayoutParams(
                dp(126f), dp(50f),
                type,
                overlayFlags(blur),
                PixelFormat.TRANSLUCENT,
            )
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.x = 0
            p.y = topY
            p.setTitle(ISLAND_TITLE)
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            try {
                p.blurBehindRadius = dp(9f)
            } catch (_: Throwable) {
            }
            wm.addView(v, p)
            islandParams = p
            view = v
            addedIsland = true
            overlayAttached = true
            updateMaskHole()

            v.snapshot = Repository.snapshot.value
            v.media = Repository.media.value
            v.setState(IslandState.COLLAPSED, animate = false)
            scheduleVerification()
            return true
        } catch (t: Throwable) {
            // FRAGILE-OS: refus d'ajout de fenêtre (app-op d'accessibilité absent, permission retirée…).
            try {
                if (addedIsland) view?.let { wm.removeView(it) }
            } catch (_: Throwable) {
            }
            view = null
            islandParams = null
            if (addedOutside) removeOutsideWindow()
            if (addedMask) {
                maskView?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
                maskView = null
                maskParams = null
            }
            overlayAttached = false
            val label = if (type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) "TYPE_ACCESSIBILITY_OVERLAY" else "TYPE_APPLICATION_OVERLAY"
            lastAddError = "$label refusé : ${t.javaClass.simpleName}" + (t.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
            updateDisplayProof()
            return false
        }
    }

    /** Nettoie d'éventuelles fenêtres restantes après un échec partiel (sans toucher au diagnostic). */
    private fun cleanupPartialWindows() {
        view?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        view = null
        islandParams = null
        removeOutsideWindow()
        maskView?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        maskView = null
        maskParams = null
        overlayAttached = false
    }

    private fun hideOverlay() {
        verificationGeneration++
        cleanupPartialWindows()
    }

    private fun removeOutsideWindow() {
        outsideView?.let { ov ->
            try {
                wm.removeView(ov)
            } catch (_: Throwable) {
            }
        }
        outsideView = null
        outsideParams = null
        outsideActive = false
    }

    private fun updateMaskWindow() {
        val mv = maskView ?: return
        val mp = maskParams ?: return
        val h = statusBarHeightPx.coerceAtLeast(1)
        if (mp.width != screenW || mp.height != h) {
            mp.width = screenW
            mp.height = h
            try {
                wm.updateViewLayout(mv, mp)
            } catch (_: Throwable) {
            }
        }
        updateMaskHole()
    }

    private fun updateMaskHole() {
        val mv = maskView ?: return
        val p = islandParams ?: return
        val left = (screenW - p.width) / 2f
        mv.hole = RectF(left, p.y.toFloat(), left + p.width.toFloat(), p.y.toFloat() + p.height.toFloat())
    }

    private fun setOutsideActive(active: Boolean) {
        if (active == outsideActive) return
        val ov = outsideView ?: return
        val op = outsideParams ?: return
        outsideActive = active
        try {
            if (active) {
                op.x = 0; op.y = 0
                op.width = WindowManager.LayoutParams.MATCH_PARENT
                op.height = WindowManager.LayoutParams.MATCH_PARENT
            } else {
                op.width = dp(2f); op.height = dp(2f)
                op.x = -dp(20f); op.y = -dp(20f)
            }
            wm.updateViewLayout(ov, op)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ preuve d'affichage

    private fun readPolicyControl(): String = try {
        Settings.Global.getString(contentResolver, "policy_control") ?: ""
    } catch (_: Throwable) {
        ""
    }

    private fun scheduleVerification() {
        verificationGeneration++
        val gen = verificationGeneration
        main.postDelayed({
            if (gen != verificationGeneration) return@postDelayed
            updateDisplayProof()
            Repository.runDiagnostics()
        }, 500L)
        main.postDelayed({
            if (gen != verificationGeneration) return@postDelayed
            updateDisplayProof()
            Repository.runDiagnostics()
        }, 1400L)
    }

    /**
     * Construit la preuve réelle : la vue existe-t-elle vraiment, est-elle visible,
     * quel type de fenêtre, quelles couches réelles (service d'accessibilité), la barre
     * d'état est-elle réellement visible, et où l'île est-elle placée ?
     * Si la fenêtre d'accessibilité est vérifiée SOUS la barre d'état, bascule automatique
     * vers le placement visible sous la barre d'état.
     */
    private fun updateDisplayProof() {
        val v = view
        val probe = IslandAccessibilityService.probeWindows()
        val attached = v?.isAttachedToWindow ?: false
        val shown = v?.isShown ?: false
        val vis = v?.windowVisibility ?: View.GONE

        var insetsTop: Int? = null
        try {
            insetsTop = v?.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top
        } catch (_: Throwable) {
        }
        if (insetsTop != null) statusBarVisibleHint = insetsTop > 0

        val statusVisible: Boolean? = when {
            probe.statusBarWindowVisible -> true
            insetsTop != null -> insetsTop > 0
            else -> statusBarVisibleHint
        }
        val statusSource = when {
            probe.statusBarWindowVisible -> "fenêtre système visible (${probe.source})"
            insetsTop != null -> "insets visibles de la fenêtre de l'île (${insetsTop}px)"
            probe.listAvailable -> "aucune fenêtre de barre d'état visible (${probe.source})"
            else -> "indisponible — ${probe.source}"
        }

        val islandLayer = probe.islandLayer
        val statusLayer = probe.statusBarLayer
        val above: Boolean? = if (islandLayer != null && statusLayer != null) islandLayer > statusLayer else null

        val typeName = when (windowType) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> "TYPE_ACCESSIBILITY_OVERLAY (accessibilité)"
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> "TYPE_APPLICATION_OVERLAY (classique)"
            else -> "aucune"
        }
        val overStatus = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        val placement = when {
            v == null -> when {
                !Prefs.islandEnabled -> "île désactivée (aucune fenêtre)"
                lastAddError != null -> "échec d'affichage : $lastAddError"
                else -> "aucune fenêtre (île masquée ou service arrêté)"
            }
            !attached -> "fenêtre non attachée"
            overStatus && above == false ->
                "SOUS la barre d'état (couche île $islandLayer ≤ couche barre $statusLayer)"
            overStatus -> buildString {
                append("au-dessus de la barre d'état (accessibilité")
                if (above == true) append(", couche $islandLayer > $statusLayer")
                append(")")
                if (statusVisible == false) append(" — barre d'état déjà masquée par le système")
                else if (maskView != null) append(" — barre réelle recouverte par un masque noir")
            }
            windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && forceBelowStatusBar ->
                "sous la barre d'état (repli vérifié : la fenêtre d'accessibilité reste sous la barre)"
            else -> if (statusVisible == false) "en haut de l'écran (barre d'état masquée par le système)"
            else "sous la barre d'état (repli visible, pas par-dessus)"
        }

        displayProof = DisplayProof(
            windowType = if (v != null) typeName else "aucune",
            accessibilityConnected = IslandAccessibilityService.connected,
            attached = attached,
            shown = shown,
            windowVisibility = vis,
            size = if (v != null) "${islandParams?.width ?: 0}×${islandParams?.height ?: 0} px à y=${islandParams?.y ?: 0}" else "",
            topY = topY,
            statusBarHeight = statusBarHeightPx,
            screenW = screenW,
            screenH = screenH,
            lastError = lastAddError,
            policyControl = readPolicyControl(),
            statusBarVisible = statusVisible,
            statusBarSource = statusSource,
            islandLayer = islandLayer,
            statusBarLayer = statusLayer,
            aboveStatusBar = above,
            placement = placement,
        )

        // Repli vérifié : si la fenêtre d'accessibilité est réellement SOUS une barre d'état visible,
        // on refait la fenêtre placée sous la barre d'état pour que l'île reste visible.
        if (overStatus && above == false && statusVisible == true && v != null && !forceBelowStatusBar) {
            main.post {
                if (view == null) return@post
                forceBelowStatusBar = true
                hideOverlay()
                applyTopY()
                if (Prefs.islandEnabled && shouldShow()) showOverlay()
                updateDisplayProof()
                Repository.runDiagnostics()
            }
        }
    }

    // ------------------------------------------------------------------ IslandView.Host

    override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {
        val v = view ?: return
        val p = islandParams ?: return
        var changed = false
        if (p.width != windowW) {
            p.width = windowW
            changed = true
        }
        if (p.height != windowH) {
            p.height = windowH
            changed = true
        }
        if (p.y != topY) {
            p.y = topY
            changed = true
        }
        if (p.blurBehindRadius != blurRadiusPx) {
            try {
                p.blurBehindRadius = blurRadiusPx
            } catch (_: Throwable) {
            }
            changed = true
        }
        if (changed) {
            try {
                wm.updateViewLayout(v, p)
            } catch (_: Throwable) {
            }
        }
        updateMaskHole()
        setOutsideActive(expansion > 0.05f)
    }

    override fun onTap() {
        val v = view ?: return
        if (v.state == IslandState.COLLAPSED) {
            val target = if (Repository.media.value.active) IslandState.MEDIA else IslandState.STATUS
            v.setState(target, animate = true)
            v.refreshData()
        } else {
            v.setState(IslandState.COLLAPSED, animate = true)
        }
    }

    override fun onCollapse() {
        view?.setState(IslandState.COLLAPSED, animate = true)
    }

    override fun onCommand(cmd: MediaCommand, seekFraction: Float?) {
        Repository.mediaCommand(cmd, seekFraction)
        view?.refreshData()
    }

    override fun onSwitchView() {
        val v = view ?: return
        when {
            v.state == IslandState.MEDIA -> v.setState(IslandState.STATUS, animate = true)
            v.state == IslandState.STATUS && Repository.media.value.active -> v.setState(IslandState.MEDIA, animate = true)
        }
    }

    // ------------------------------------------------------------------ données / ticker

    private fun onDataChanged() {
        val v = view ?: return
        v.snapshot = Repository.snapshot.value
        v.media = Repository.media.value
        v.refreshData()
    }

    private val ticker = object : Runnable {
        override fun run() {
            Repository.refreshStatus()
            view?.refreshData()
            main.postDelayed(this, nextTickDelay())
        }
    }

    /** 1 Hz seulement quand l'île est étirée ou qu'un média joue ; sinon on se réveille à la minute suivante. */
    private fun nextTickDelay(): Long {
        val now = System.currentTimeMillis()
        val toMinute = 60_000L - (now % 60_000L) + 25L
        val busy = (view?.isExpandedTarget == true) || Repository.media.value.playing
        return if (busy) minOf(1000L, toMinute) else toMinute
    }

    private val hourlyDiag = object : Runnable {
        override fun run() {
            Repository.runDiagnostics()
            main.postDelayed(this, 3_600_000L)
        }
    }

    // ------------------------------------------------------------------ notifications

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        try {
            val persistent = NotificationChannel(
                CHANNEL_PERSISTENT, "Île active", NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Notification discrète et silencieuse qui maintient l'île en vie."
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            val alert = NotificationChannel(
                CHANNEL_ALERT, "Alertes de compatibilité", NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Prévient si une mise à jour du téléphone casse une partie de l'île."
            }
            nm.createNotificationChannel(persistent)
            nm.createNotificationChannel(alert)
        } catch (_: Throwable) {
        }
    }

    private fun buildPersistentNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = PendingIntent.getService(
            this, 1, Intent(this, IslandService::class.java).setAction(ACTION_TOGGLE_HIDE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, IslandService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hidden = Prefs.hiddenByUser
        return NotificationCompat.Builder(this, CHANNEL_PERSISTENT)
            .setSmallIcon(R.drawable.ic_music)
            .setContentTitle("Red Magic Island")
            .setContentText(if (hidden) "Île masquée" else "Île active")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .addAction(0, if (hidden) "Afficher" else "Masquer", toggle)
            .addAction(0, "Arrêter", stop)
            .build()
    }

    private fun notifyPersistent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ID_PERSISTENT, buildPersistentNotification())
        } catch (_: Throwable) {
        }
    }

    private fun postBreakageNotification(broken: List<String>) {
        // Si POST_NOTIFICATIONS est refusée, le bandeau dans l'appli reste visible : on n'insiste pas.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val body = ALERT_TEXT + "\n\nModules cassés :\n" + broken.joinToString("\n") { "• $it" }
            val open = PendingIntent.getActivity(
                this, 3, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DIAG, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(this, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_bell)
                .setContentTitle("Red Magic Island : compatibilité")
                .setContentText(ALERT_TEXT)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(open)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(this).notify(NOTIF_ID_ALERT, n)
        } catch (_: Throwable) {
        }
    }

    private fun cancelBreakageNotification() {
        try {
            NotificationManagerCompat.from(this).cancel(NOTIF_ID_ALERT)
        } catch (_: Throwable) {
        }
    }
}
