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
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hugo.redmagicisland.R
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.DisplayProof
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.IslandWindowType
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.core.bandShouldShow
import com.hugo.redmagicisland.core.computeDisplayVerdict
import com.hugo.redmagicisland.core.cutoutAnchor
import com.hugo.redmagicisland.core.islandShouldRetreatForShade
import com.hugo.redmagicisland.core.pulsesFromSnapshot
import com.hugo.redmagicisland.core.formatRemovalError
import com.hugo.redmagicisland.core.maskAboveStatusBar
import com.hugo.redmagicisland.core.planWindowTypes
import com.hugo.redmagicisland.core.runOverlayPlan
import com.hugo.redmagicisland.core.shouldAutoHideFullscreen
import com.hugo.redmagicisland.core.singleIconRowVerdict
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.data.Repository
import com.hugo.redmagicisland.overlay.IslandView
import com.hugo.redmagicisland.overlay.StatusBarMaskView
import com.hugo.redmagicisland.ui.MainActivity
import kotlin.math.roundToInt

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
        const val OUTSIDE_TITLE = "RedMagicIslandOutside"
        /** Délai d'inactivité (ms) avant qu'une carte dépliée à la main ne se replie seule. */
        const val INACTIVITY_TIMEOUT_MS = 8000L

        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var overlayAttached: Boolean = false
            private set
        /** Dernière preuve réelle d'affichage, lue par le Diagnostic et l'Accueil. */
        @Volatile var displayProof: DisplayProof = DisplayProof()
            private set
        /** Raison + pile d'appels du dernier retrait de fenêtre en échec (conservée hors service). */
        @Volatile var lastRemoveError: String? = null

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

        /** Réglages (thème, arrangement, taille, liseré, haptique, plein écran) modifiés dans l'appli. */
        fun onStyleChanged() {
            Handler(Looper.getMainLooper()).post { instance?.applyStyleChanged() }
        }

        /** Le service d'accessibilité signale un changement de fenêtres : vérifie le plein écran. */
        fun onWindowsChanged() {
            val i = instance ?: return
            if (Looper.myLooper() == Looper.getMainLooper()) i.scheduleFullscreenCheck(350L)
            else Handler(Looper.getMainLooper()).post { i.scheduleFullscreenCheck(350L) }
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

        /**
         * Force une mise à jour immédiate de la preuve d'affichage (ouverture de l'onglet Diagnostic).
         * Service arrêté : la preuve est reconstruite avec une sonde FRAÎCHE du service d'accessibilité.
         * Sinon elle garderait l'instantané pris pendant le retrait des fenêtres (vue déjà oubliée,
         * fenêtre encore listée le temps du retrait différé) et afficherait « aucune fenêtre » à tort.
         */
        fun refreshDisplayProofNow() {
            val i = instance
            if (i != null) {
                Handler(Looper.getMainLooper()).post {
                    i.updateDisplayProof()
                    Repository.runDiagnostics()
                }
                return
            }
            displayProof = buildStoppedProof()
            try {
                Repository.runDiagnostics()
            } catch (_: Throwable) {
            }
        }

        private fun readPolicyControlStatic(ctx: Context?): String = try {
            if (ctx == null) "" else Settings.Global.getString(ctx.contentResolver, "policy_control") ?: ""
        } catch (_: Throwable) {
            ""
        }

        /** Preuve honnête quand IslandService ne tourne pas : uniquement la sonde réelle des fenêtres. */
        private fun buildStoppedProof(): DisplayProof {
            val ctx = appCtx
            val prev = displayProof
            val probe = IslandAccessibilityService.probeWindows()
            val dm = try { ctx?.resources?.displayMetrics } catch (_: Throwable) { null }
            val enabled = try { Prefs.islandEnabled } catch (_: Throwable) { false }
            val statusVisible: Boolean? = when {
                probe.statusBarWindowVisible -> true
                probe.listAvailable -> false
                else -> prev.statusBarVisible
            }
            val statusSource = when {
                probe.statusBarWindowVisible -> "fenêtre système visible (${probe.source})"
                probe.listAvailable -> "aucune fenêtre de barre d'état visible (${probe.source})"
                else -> "indisponible — ${probe.source}"
            }
            val seen = probe.islandLayer != null
            val verdict = computeDisplayVerdict(
                islandEnabled = enabled,
                hasView = false,
                attached = false,
                shown = false,
                windowVisibility = View.GONE,
                type = null,
                forceBelowStatusBar = false,
                lastError = prev.lastError,
                statusBarVisible = statusVisible,
                islandLayer = probe.islandLayer,
                statusBarLayer = probe.statusBarLayer,
                hasMask = false,
                islandSeenByAccessibility = seen,
                lastRemoveError = lastRemoveError,
            )
            return DisplayProof(
                windowType = verdict.typeLabel,
                accessibilityConnected = IslandAccessibilityService.connected,
                attached = false,
                shown = false,
                windowVisibility = View.GONE,
                size = "",
                topY = prev.topY,
                statusBarHeight = prev.statusBarHeight,
                screenW = dm?.widthPixels ?: prev.screenW,
                screenH = dm?.heightPixels ?: prev.screenH,
                lastError = prev.lastError,
                policyControl = readPolicyControlStatic(ctx),
                statusBarVisible = statusVisible,
                statusBarSource = statusSource,
                islandLayer = probe.islandLayer,
                statusBarLayer = probe.statusBarLayer,
                aboveStatusBar = verdict.aboveStatusBar,
                placement = verdict.placement,
                windowLive = false,
                probeRaw = probe.raw,
                probeIslandSeen = seen,
                lastRemoveError = lastRemoveError,
                maskLayer = probe.maskLayer,
                maskAboveStatusBar = null,
                singleIconRow = "service arrêté : aucune bande ni rangée affichée",
                fullscreenDetected = probe.fullscreenLikely,
            )
        }

        /**
         * Appelé par IslandAccessibilityService.onUnbind/onDestroy : retire tout de suite les fenêtres
         * créées avec le WindowManager du service d'accessibilité, tant que son jeton est encore valide.
         */
        fun onAccessibilityDisconnecting() {
            val action = Runnable { instance?.dropAccessibilityWindows() }
            if (Looper.myLooper() == Looper.getMainLooper()) action.run()
            else Handler(Looper.getMainLooper()).post(action)
        }

        /** État réel de la vue de l'île : existe, attachée, visible (isShown) et windowVisibility VISIBLE. */
        fun isIslandWindowVisibleNow(): Boolean {
            val i = instance ?: return false
            val v = i.view ?: return false
            return try {
                v.isAttachedToWindow && v.isShown && v.windowVisibility == View.VISIBLE && v.width > 0 && v.height > 0
            } catch (_: Throwable) {
                false
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    /** WindowManager d'IslandService : métriques, écoute du flou, et repli TYPE_APPLICATION_OVERLAY. */
    private lateinit var appWm: WindowManager
    /** WindowManager + Context qui ont créé les fenêtres actuelles (service d'accessibilité ou IslandService). */
    private var winWm: WindowManager? = null
    private var winCtx: Context? = null
    /** Nom lisible de l'hôte des fenêtres actuelles (journal logcat). */
    private var winHostLabel: String = ""
    /** Fenêtres dont le retrait a échoué : références conservées pour réessayer et pour la preuve. */
    private val pendingRemovals = ArrayList<PendingRemoval>()
    private var removalRecheckScheduled = false
    private var removalRecheckCount = 0
    private data class PendingRemoval(val view: View, val wm: WindowManager, val title: String, val host: String)
    private var view: IslandView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var outsideView: View? = null
    private var outsideParams: WindowManager.LayoutParams? = null
    /** v1.3.0 : vue « bande seule » (pleine largeur, NON tactile) : bande noire + rangée redessinée. */
    private var maskView: IslandView? = null
    private var maskParams: WindowManager.LayoutParams? = null
    private var screenW = 1080
    private var screenH = 2400
    private var statusBarHeightPx = 0
    private var cutoutTopPx = 0
    /** Ancre matérielle de la caméra frontale (px, coordonnées écran), lue dans DisplayCutout. */
    private var cutoutCenterXPx = 0f
    private var cutoutWidthPx = 0f
    private var topY = 0
    private var outsideActive = false

    /** Type réellement utilisé pour les fenêtres de l'île. */
    private var windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    /** Repli vérifié : la fenêtre d'accessibilité reste sous la barre d'état → on place l'île dessous. */
    private var forceBelowStatusBar = false
    private var lastAddError: String? = null
    private var statusBarVisibleHint: Boolean? = null
    private var verificationGeneration = 0

    // Réglages mis en cache (lus une fois, jamais dans la boucle de rendu).
    private var curTheme: IslandTheme = IslandTheme.APPLE_BLACK
    private var curArrangement: IslandArrangement = IslandArrangement.INTEGRATED_BAR
    private var curSizeScale: Float = 1f
    private var curRimDp: Float = 1.1f
    private var curHaptic: Boolean = true
    private var curAutoHideFullscreen: Boolean = true
    private var curDisplayMode: IslandDisplayMode = IslandDisplayMode.IPHONE
    private var curNotifsInIsland: Boolean = false
    /** Activités masquées par glissement horizontal : id → signature de contenu au moment du masquage. */
    private val hiddenActivitySignatures = HashMap<String, String>()

    private fun activitySignature(a: LiveActivity): String =
        "${a.kind}|${a.title}|${a.subtitle}|${a.text}|${a.compactText}"

    /**
     * Activités visibles. Une activité masquée revient dès qu'elle disparaît puis réapparaît,
     * ou que son contenu change (nouvelle piste, nouveau minuteur, nouveau message…).
     */
    private fun visibleActivities(): List<LiveActivity> {
        val acts = Repository.activities.value
        val sigs = acts.associate { it.id to activitySignature(it) }
        hiddenActivitySignatures.entries.removeAll { (id, sig) -> sigs[id] != sig }
        return acts.filter { it.id !in hiddenActivitySignatures }
    }

    // Masquage automatique en plein écran + retrait sous le tiroir de notifications.
    private var autoHiddenFullscreen = false
    private var fullscreenDetected = false
    private var shadeRetreated = false
    private var fullscreenCheckRunnable: Runnable? = null

    // Bannières système éphémères (charge, sonnerie, accessoire Bluetooth) : 4,5 s puis retrait.
    private var pulses: List<LiveActivity> = emptyList()
    private var lastSnapshotForPulses: StatusSnapshot? = null
    private var pulseExpiryRunnable: Runnable? = null
    private var pulseGeneration = 0

    /** Activités réellement affichées : bannières éphémères en tête, puis activités visibles. */
    private fun displayedActivities(): List<LiveActivity> {
        val base = visibleActivities()
        return if (pulses.isEmpty()) base else (pulses + base).distinctBy { it.id }
    }

    /**
     * Affiche une bannière système éphémère : elle devient l'activité principale 4,5 s, puis l'île
     * revient à l'état normal (repli si elle était seule).
     */
    private fun registerPulses(fresh: List<LiveActivity>) {
        if (fresh.isEmpty()) return
        pulses = (fresh + pulses).distinctBy { it.id }.take(3)
        pulseGeneration++
        val gen = pulseGeneration
        pulseExpiryRunnable?.let { main.removeCallbacks(it) }
        val r = Runnable {
            if (gen != pulseGeneration) return@Runnable
            pulseExpiryRunnable = null
            val v0 = view
            // Bannière éphémère dépliée : elle se replie toujours à l'expiration, même si une
            // autre activité existe derrière (retour à Compact / Minimal).
            val wasTransientExpanded = v0 != null && v0.state == IslandState.MEDIA && v0.primaryActivity()?.transient == true
            pulses = emptyList()
            val v = view
            if (v != null) {
                v.activities = displayedActivities()
                maskView?.activities = displayedActivities()
                if (v.state == IslandState.MEDIA && (wasTransientExpanded || v.primaryActivity() == null)) {
                    v.setState(IslandState.COLLAPSED, animate = true)
                    haptic(expand = false)
                }
                v.refreshData()
            } else {
                maskView?.activities = displayedActivities()
            }
            scheduleFullscreenCheck(0L)
        }
        pulseExpiryRunnable = r
        main.postDelayed(r, 4500L)
        val v = view ?: return
        v.activities = displayedActivities()
        maskView?.activities = displayedActivities()
        if (v.state == IslandState.COLLAPSED && !autoHiddenFullscreen && !shadeRetreated && shouldShow()) {
            v.setState(IslandState.MEDIA, animate = true)
            v.refreshData()
            haptic(expand = true)
        }
    }

    // Auto-étirement pour une nouvelle notification.
    private var lastNewNotifToken = 0L
    private var autoPopToken = 0
    private var autoPopRunnable: Runnable? = null

    private fun reloadPrefs() {
        try {
            curTheme = Prefs.theme
            curArrangement = Prefs.arrangement
            curSizeScale = Prefs.islandSize.scale
            curRimDp = Prefs.rimThicknessDp
            curHaptic = Prefs.hapticEnabled
            curAutoHideFullscreen = Prefs.autoHideFullscreen
            curDisplayMode = Prefs.displayMode
            curNotifsInIsland = Prefs.notificationsInIsland
        } catch (_: Throwable) {
        }
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ cycle de vie

    override fun onCreate() {
        super.onCreate()
        instance = this
        appCtx = applicationContext
        Repository.init(this)
        reloadPrefs()
        lastNewNotifToken = Repository.newNotificationToken
        lastSnapshotForPulses = Repository.snapshot.value
        appWm = getSystemService(WindowManager::class.java)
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
        OverlayLog.i("IslandService.onCreate : démarré")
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
        reloadPrefs()
        if (action == ACTION_TOGGLE_HIDE) {
            Prefs.hiddenByUser = !Prefs.hiddenByUser
            notifyPersistent()
        }
        updateMetrics()
        scheduleFullscreenCheck(150L)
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
        OverlayLog.i("IslandService.onDestroy : nettoyage des fenêtres")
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
        OverlayLog.i("handleAccessibilityChanged : connecté=${IslandAccessibilityService.connected} activé=${Prefs.islandEnabled} vue=${view != null}")
        if (!Prefs.islandEnabled) {
            Repository.runDiagnostics()
            return
        }
        forceBelowStatusBar = false
        lastAddError = null
        reloadPrefs()
        if (view != null || winWm != null) hideOverlay()
        updateMetrics()
        scheduleFullscreenCheck(0L)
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
                    scheduleFullscreenCheck(150L)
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

    private fun isInteractiveUnlocked(): Boolean {
        return try {
            val pm = getSystemService(PowerManager::class.java)
            val km = getSystemService(KeyguardManager::class.java)
            (pm?.isInteractive ?: true) && !(km?.isKeyguardLocked ?: false)
        } catch (_: Throwable) {
            true
        }
    }

    private fun shouldShow(): Boolean = !Prefs.hiddenByUser && !autoHiddenFullscreen && !shadeRetreated && isInteractiveUnlocked() &&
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
            val m = appWm.currentWindowMetrics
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
        // v1.4.0 : ancre matérielle de la caméra frontale (rectangles réels du DisplayCutout).
        // Caméra sous l'écran (aucun rectangle, ex. RedMagic 11 Pro) → centre haut de l'écran.
        var anchorCx = screenW / 2f
        var anchorW = 0f
        try {
            val cut = appWm.currentWindowMetrics.windowInsets.displayCutout
            if (cut != null) {
                val rects = cut.boundingRects.map { r -> intArrayOf(r.left, r.top, r.right, r.bottom) }
                val a = cutoutAnchor(rects, screenW, statusH, resources.displayMetrics.density)
                anchorCx = a.centerX
                anchorW = a.width
            }
        } catch (_: Throwable) {
        }
        cutoutCenterXPx = anchorCx
        cutoutWidthPx = anchorW
        // currentWindowMetrics d'un Service peut renvoyer 0 inset même quand la barre est visible :
        // on ne retient que la preuve positive (> 0). La visibilité réelle vient de la sonde des fenêtres.
        if (visibleStatusTop > 0) statusBarVisibleHint = true
        applyTopY()
        view?.screenWidthPx = screenW.toFloat()
        view?.statusBarHeightPx = statusBarHeightPx.toFloat()
        view?.cutoutCenterXPx = cutoutCenterXPx
        view?.cutoutWidthPx = cutoutWidthPx
        val over = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        view?.bandOffsetPx = if (over) bandHeightPx().toFloat() else 0f
        updateMaskBand()
        view?.relayout()
    }

    private fun collapsedHeightPx(): Int = dp(34f * curSizeScale).coerceAtLeast(1)

    /** Hauteur de la bande noire d'état : la barre réelle, ou au minimum la pilule + 2 marges. */
    private fun bandHeightPx(): Int = maxOf(statusBarHeightPx, collapsedHeightPx() + 2 * dp(2f * curSizeScale)).coerceAtLeast(1)

    /**
     * Position de la fenêtre de l'île (v1.3.0) : TOUJOURS entièrement dans l'écran.
     * - au-dessus de la barre réelle (accessibilité) : y = 0, la fenêtre porte la bande noire
     *   pleine largeur et l'île ; le haut de la pilule et des cartes n'est jamais coupé ;
     * - repli sous la barre d'état (overlay classique) : la fenêtre commence sous la barre réelle.
     */
    private fun applyTopY() {
        val overStatus = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        topY = if (overStatus) 0 else statusBarHeightPx + dp(4f)
    }

    // ------------------------------------------------------------------ fenêtres

    /**
     * Flags de la fenêtre de l'île. Aucun flou système : ni FLAG_BLUR_BEHIND ni blurBehindRadius
     * (sur Android, « blur behind » floute tout l'écran derrière la fenêtre, pas seulement la zone de
     * l'île ; constaté sur REDMAGICOS). Le verre est dessiné par le shader AGSL de la vue.
     */
    private fun overlayFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

    /** Hôte (Context + WindowManager) à utiliser pour un type de fenêtre donné. */
    private fun resolveHost(type: IslandWindowType): OverlayHost? = when (type) {
        // Le WindowManager du service d'accessibilité, avec SON Context : lui seul porte le jeton d'accessibilité.
        IslandWindowType.ACCESSIBILITY -> IslandAccessibilityService.host()
        // Le WindowManager d'IslandService pour le repli TYPE_APPLICATION_OVERLAY.
        IslandWindowType.APPLICATION -> OverlayHost(this, appWm, IslandWindowType.APPLICATION)
    }

    private fun showOverlay() {
        if (view != null) return
        lastAddError = null
        removalRecheckCount = 0
        val overlayAllowed = try { Settings.canDrawOverlays(this) } catch (_: Throwable) { false }
        val plan = planWindowTypes(IslandAccessibilityService.connected, overlayAllowed)
        OverlayLog.i("showOverlay : plan=$plan accessibilité=${IslandAccessibilityService.connected} overlayAutorisé=$overlayAllowed barre=${statusBarHeightPx}px écran=${screenW}x${screenH} topY=$topY")
        val result = runOverlayPlan(
            plan = plan,
            hostFor = { type -> resolveHost(type) },
            add = { type, host -> attemptAddWindows(type, host) },
        )
        lastAddError = result.error
            ?: if (result.usedType == null) "Affichage par-dessus les autres applis non autorisé" else null
        overlayAttached = view != null
        if (result.usedType == null && overlayAllowed) {
            windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        updateDisplayProof()
        if (view == null) scheduleRetry()
    }

    private val retryRunnable = Runnable {
        if (view != null || !Prefs.islandEnabled || !shouldShow()) return@Runnable
        showOverlay()
    }

    private fun scheduleRetry() {
        main.removeCallbacks(retryRunnable)
        if (Prefs.islandEnabled && shouldShow()) main.postDelayed(retryRunnable, 2500L)
    }

    /**
     * Ajoute les fenêtres (masque, tap extérieur, île) avec le Context ET le WindowManager de [host].
     * Toutes les vues sont créées avec host.context et ajoutées/retirées avec host.wm : en mode
     * accessibilité, c'est le WindowManager du service d'accessibilité (jeton valide).
     * En cas d'échec, retire ce qui a déjà été ajouté avec CE WindowManager puis relance l'exception
     * pour que [runOverlayPlan] passe au repli TYPE_APPLICATION_OVERLAY.
     * Aucun flou système n'est posé (ni FLAG_BLUR_BEHIND ni blurBehindRadius) : le verre est un shader AGSL.
     */
    /**
     * Ajoute la fenêtre « bande d'état » (v1.3.0, extraite en v1.4.0) : pleine largeur, noire opaque,
     * NON TACTILE, posée à y = 0 au-dessus de la barre réelle ; elle masque la vraie rangée et
     * redessine la rangée complète de part et d'autre de l'île.
     */
    private fun addBandWindow(w: WindowManager, ctx: Context, paramsType: Int, hostLabel: String): Boolean {
        val bv = IslandView(ctx)
        bv.previewMode = true
        bv.bandOnly = true
        bv.host = null
        bv.blurEnabled = false
        bv.screenWidthPx = screenW.toFloat()
        bv.statusBarHeightPx = statusBarHeightPx.toFloat()
        bv.overStatusBar = true
        bv.cutoutCenterXPx = cutoutCenterXPx
        bv.cutoutWidthPx = cutoutWidthPx
        bv.theme = curTheme
        bv.displayMode = curDisplayMode
        bv.sizeScale = curSizeScale
        bv.rimThicknessDp = curRimDp
        bv.activities = displayedActivities()
        bv.notifications = Repository.notifications.value
        bv.snapshot = Repository.snapshot.value
        val bp = WindowManager.LayoutParams(
            screenW, bandHeightPx(),
            paramsType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        )
        bp.gravity = Gravity.TOP or Gravity.START
        bp.x = 0
        bp.y = 0
        bp.setTitle(MASK_TITLE)
        bp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        addWindowLogged(w, bv, bp, MASK_TITLE, hostLabel)
        maskView = bv
        maskParams = bp
        return true
    }

    /**
     * v1.4.0 : la bande opaque est une vraie fenêtre OPAQUE. La passer en `GONE` ne suffit pas
     * (son tampon noir peut rester à l'écran) : en plein écran on la RETIRE réellement du
     * WindowManager, et on la réajoute dès que la barre d'état revient.
     */
    private fun applyBandPolicy() {
        val want = bandShouldShow(fullscreenDetected, shadeRetreated)
        val w = winWm
        val over = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        if (!want) {
            val bv = maskView
            if (bv != null && w != null) {
                OverlayLog.i("bande d'état retirée (plein écran) : fenêtre opaque supprimée du WindowManager")
                removeWindowSafely(w, bv, MASK_TITLE, winHostLabel.ifEmpty { "?" })
            }
            maskView = null
            maskParams = null
        } else if (maskView == null && view != null && w != null && winCtx != null && over) {
            try {
                addBandWindow(w, winCtx!!, windowType, winHostLabel.ifEmpty { "?" })
                OverlayLog.i("bande d'état réajoutée (fin du plein écran)")
            } catch (t: Throwable) {
                OverlayLog.w("applyBandPolicy : réajout de la bande refusé : ${t.javaClass.simpleName}: ${t.message}", t)
                maskView = null
                maskParams = null
            }
        }
    }

    private fun attemptAddWindows(type: IslandWindowType, host: OverlayHost): Boolean {
        val paramsType = when (type) {
            IslandWindowType.ACCESSIBILITY -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            IslandWindowType.APPLICATION -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        windowType = paramsType
        applyTopY()
        val overStatus = type == IslandWindowType.ACCESSIBILITY && !forceBelowStatusBar
        val w = host.wm
        val ctx = host.context
        val hostLabel = if (type == IslandWindowType.ACCESSIBILITY) "AccessibilityService" else "IslandService"
        var addedOutside = false
        var addedIsland = false
        var addedMask = false
        winWm = w
        winCtx = ctx
        winHostLabel = hostLabel
        try {
            // 0) bande d'état (v1.3.0) : fenêtre pleine largeur, NOIRE OPAQUE et NON TACTILE, posée
            //    à y = 0 au-dessus de la barre réelle. Elle masque la vraie rangée et redessine la
            //    rangée complète (heure, icônes, Wi-Fi, signal, batterie, vitesse) de part et d'autre
            //    de l'île. Non tactile : le tiroir de notifications s'ouvre toujours en glissant du haut.
            // v1.4.0 : aucune bande en plein écran ni sous le tiroir (bandShouldShow).
            if (overStatus && bandShouldShow(fullscreenDetected, shadeRetreated)) {
                addedMask = addBandWindow(w, ctx, paramsType, hostLabel)
            }

            // 1) fenêtre de tap extérieur, ajoutée AVANT l'île pour rester en dessous (jamais de flou :
            //    elle devient plein écran quand l'île est étirée)
            val ov = View(ctx)
            ov.setBackgroundColor(0x00000000)
            ov.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) onCollapse()
                true
            }
            val op = WindowManager.LayoutParams(
                dp(2f), dp(2f),
                paramsType,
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
            op.setTitle(OUTSIDE_TITLE)
            addWindowLogged(w, ov, op, OUTSIDE_TITLE, hostLabel)
            outsideView = ov
            outsideParams = op
            outsideActive = false
            addedOutside = true

            // 2) fenêtre de l'île (v1.3.0) : de la taille exacte de la forme (+ marge d'ombre),
            //    centrée horizontalement, posée à y = 0 pour se caler DANS la bande (pilule centrée
            //    dans la bande, carte ouverte SOUS la rangée redessinée). Jamais hors écran.
            //    Seules la pilule, le cercle et la carte sont tactiles.
            applyTopY()
            val v = IslandView(ctx)
            v.host = this
            v.blurEnabled = false
            v.screenWidthPx = screenW.toFloat()
            v.statusBarHeightPx = statusBarHeightPx.toFloat()
            v.overStatusBar = false
            v.bandOffsetPx = if (overStatus) bandHeightPx().toFloat() else 0f
            v.cutoutCenterXPx = cutoutCenterXPx
            v.cutoutWidthPx = cutoutWidthPx
            v.theme = curTheme
            v.displayMode = curDisplayMode
            v.sizeScale = curSizeScale
            v.rimThicknessDp = curRimDp
            v.activities = displayedActivities()
            v.notifications = Repository.notifications.value
            v.snapshot = Repository.snapshot.value
            v.media = Repository.media.value
            v.secondSwapped = false
            val p = WindowManager.LayoutParams(
                dp(140f), dp(70f),
                paramsType,
                overlayFlags(),
                PixelFormat.TRANSLUCENT,
            )
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // La fenêtre est calée sur l'ancre caméra (et non sur le centre de l'écran).
            p.x = (v.islandAnchorCenterXPx() - screenW / 2f).roundToInt()
            p.y = topY
            p.setTitle(ISLAND_TITLE)
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            addWindowLogged(w, v, p, ISLAND_TITLE, hostLabel)
            islandParams = p
            view = v
            addedIsland = true
            overlayAttached = true

            v.setState(IslandState.COLLAPSED, animate = false)
            scheduleVerification()
            OverlayLog.i("attemptAddWindows OK : type=${OverlayLog.typeName(paramsType)} hôte=$hostLabel ${OverlayLog.wmLabel(w)}")
            return true
        } catch (t: Throwable) {
            // FRAGILE-OS: refus d'ajout (jeton invalide, app-op absente, permission retirée…).
            // On retire uniquement avec le WindowManager qui a servi aux ajouts (w), jamais avec l'autre.
            OverlayLog.e("attemptAddWindows ÉCHEC : type=${OverlayLog.typeName(paramsType)} hôte=$hostLabel ${OverlayLog.wmLabel(w)} : ${t.javaClass.name}: ${t.message}", t)
            if (addedIsland) view?.let { removeWindowSafely(w, it, ISLAND_TITLE, hostLabel) }
            view = null
            islandParams = null
            if (addedOutside) {
                outsideView?.let { removeWindowSafely(w, it, OUTSIDE_TITLE, hostLabel) }
                outsideView = null
                outsideParams = null
                outsideActive = false
            }
            if (addedMask) {
                maskView?.let { removeWindowSafely(w, it, MASK_TITLE, hostLabel) }
                maskView = null
                maskParams = null
            }
            overlayAttached = false
            if (winWm === w) {
                winWm = null
                winCtx = null
                winHostLabel = ""
            }
            throw t
        }
    }

    // ------------------------------------------------------------------ journal + retrait sûr

    private fun addWindowLogged(w: WindowManager, v: View, p: WindowManager.LayoutParams, title: String, host: String) {
        OverlayLog.i("addView '$title' type=${OverlayLog.typeName(p.type)} hôte=$host ${OverlayLog.wmLabel(w)} taille=${p.width}x${p.height} pos=(${p.x},${p.y}) flags=0x${Integer.toHexString(p.flags)}")
        try {
            w.addView(v, p)
        } catch (t: Throwable) {
            OverlayLog.e("addView '$title' type=${OverlayLog.typeName(p.type)} hôte=$host ${OverlayLog.wmLabel(w)} ÉCHEC : ${t.javaClass.name}: ${t.message}", t)
            throw t
        }
        OverlayLog.i("addView '$title' OK type=${OverlayLog.typeName(p.type)} ${OverlayLog.wmLabel(w)}")
    }

    private fun updateWindowLogged(v: View, p: WindowManager.LayoutParams, title: String, apply: () -> Unit = {}) {
        val w = winWm ?: return
        apply()
        OverlayLog.i("updateViewLayout '$title' type=${OverlayLog.typeName(windowType)} hôte=$winHostLabel ${OverlayLog.wmLabel(w)} taille=${p.width}x${p.height} pos=(${p.x},${p.y}) flags=0x${Integer.toHexString(p.flags)}")
        try {
            w.updateViewLayout(v, p)
        } catch (t: Throwable) {
            OverlayLog.e("updateViewLayout '$title' type=${OverlayLog.typeName(windowType)} hôte=$winHostLabel ${OverlayLog.wmLabel(w)} ÉCHEC : ${t.javaClass.name}: ${t.message}", t)
        }
    }

    /**
     * Retire une fenêtre avec le WindowManager qui l'a créée.
     * - Retrait SYNCHRONE (removeViewImmediate) : removeView différé laisse la fenêtre listée par le
     *   système (et par la sonde d'accessibilité) jusqu'au message MSG_DIE suivant, ce qui figeait la
     *   Preuve d'affichage sur un état incohérent (v1.0.2).
     * - En cas d'échec : la raison + la pile d'appels sont conservées dans [lastRemoveError], la vue
     *   reste en attente de retrait (pendingRemovals, nouvel essai) et la preuve les nomme.
     */
    private fun removeWindowSafely(w: WindowManager, v: View, title: String, host: String): Boolean {
        val label = "${OverlayLog.wmLabel(w)} type=${OverlayLog.typeName(windowType)} hôte=$host"
        if (v.parent == null && !v.isAttachedToWindow) {
            OverlayLog.i("removeView '$title' : vue déjà détachée (aucune fenêtre à retirer) $label")
            return true
        }
        OverlayLog.i("removeViewImmediate '$title' attachée=${v.isAttachedToWindow} $label")
        return try {
            try {
                w.removeViewImmediate(v)
                OverlayLog.i("removeViewImmediate '$title' OK $label")
            } catch (t: Throwable) {
                OverlayLog.w("removeViewImmediate '$title' refusé (${t.javaClass.simpleName}: ${t.message}) → repli removeView", t)
                w.removeView(v)
                OverlayLog.i("removeView '$title' OK $label")
            }
            true
        } catch (t: Throwable) {
            val msg = formatRemovalError(title, label, t)
            OverlayLog.e(msg, t)
            lastRemoveError = msg
            pendingRemovals.add(PendingRemoval(v, w, title, host))
            scheduleRemovalRetry()
            false
        }
    }

    /** Nouvel essai de retrait des fenêtres qui ont résisté (900 ms plus tard). */
    private fun scheduleRemovalRetry() {
        main.postDelayed({
            val it = pendingRemovals.iterator()
            while (it.hasNext()) {
                val pr = it.next()
                if (pr.view.parent == null && !pr.view.isAttachedToWindow) {
                    it.remove()
                    continue
                }
                try {
                    pr.wm.removeViewImmediate(pr.view)
                    OverlayLog.i("removeViewImmediate (nouvel essai) '${pr.title}' OK ${OverlayLog.wmLabel(pr.wm)}")
                    it.remove()
                } catch (t: Throwable) {
                    OverlayLog.e("removeViewImmediate (nouvel essai) '${pr.title}' ÉCHEC ${OverlayLog.wmLabel(pr.wm)} : ${t.javaClass.simpleName}: ${t.message}", t)
                    lastRemoveError = formatRemovalError(pr.title, "${OverlayLog.wmLabel(pr.wm)} hôte=${pr.host}", t)
                }
            }
            if (pendingRemovals.isEmpty() && lastRemoveError != null) {
                OverlayLog.i("retrait en attente résolu : $lastRemoveError")
                lastRemoveError = null
            }
            updateDisplayProof()
        }, 900L)
    }

    /** Retire les fenêtres créées avec le WindowManager du service d'accessibilité (déconnexion). */
    private fun dropAccessibilityWindows() {
        if (windowType != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) return
        OverlayLog.i("dropAccessibilityWindows : le service d'accessibilité se déconnecte, retrait des fenêtres d'accessibilité")
        hideOverlay()
        windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        updateDisplayProof()
    }

    /** Nettoie les fenêtres restantes avec le WindowManager qui les a créées (winWm), puis l'oublie. */
    private fun cleanupPartialWindows() {
        val w = winWm
        val host = winHostLabel.ifEmpty { "?" }
        if (w != null) {
            view?.let { v -> removeWindowSafely(w, v, ISLAND_TITLE, host) }
            outsideView?.let { ov -> removeWindowSafely(w, ov, OUTSIDE_TITLE, host) }
            maskView?.let { mv -> removeWindowSafely(w, mv, MASK_TITLE, host) }
        } else if (view != null || outsideView != null || maskView != null) {
            OverlayLog.w("cleanupPartialWindows : aucun WindowManager enregistré (vue=${view != null}, extérieur=${outsideView != null}, masque=${maskView != null})")
        }
        view = null
        islandParams = null
        outsideView = null
        outsideParams = null
        outsideActive = false
        maskView = null
        maskParams = null
        winWm = null
        winCtx = null
        winHostLabel = ""
        overlayAttached = false
        removalRecheckCount = 0
    }

    private fun hideOverlay() {
        OverlayLog.i("hideOverlay : vue=${view != null} masque=${maskView != null} extérieur=${outsideView != null} ${OverlayLog.wmLabel(winWm)}")
        verificationGeneration++
        main.removeCallbacks(retryRunnable)
        cleanupPartialWindows()
    }

    private fun removeOutsideWindow() {
        val w = winWm
        val ov = outsideView
        if (w != null && ov != null) removeWindowSafely(w, ov, OUTSIDE_TITLE, winHostLabel.ifEmpty { "?" })
        outsideView = null
        outsideParams = null
        outsideActive = false
    }

    private fun updateMaskWindow() {
        updateMaskBand()
    }

    /**
     * Met à jour le masque/bande : géométrie exacte de la barre d'état (toute la largeur, hauteur
     * lue, y = 0), apparence, données, et largeur libre à gauche et à droite de l'île. Aucun trou,
     * aucune transparence : la rangée système est toujours recouverte par #000000.
     */
    private fun updateMaskBand() {
        val bv = maskView ?: return
        val bp = maskParams ?: return
        val h = bandHeightPx()
        if (bp.width != screenW || bp.height != h || bp.x != 0 || bp.y != 0) {
            updateWindowLogged(bv, bp, MASK_TITLE) {
                bp.width = screenW
                bp.height = h
                bp.x = 0
                bp.y = 0
            }
        }
        bv.previewMode = true
        bv.bandOnly = true
        bv.rowReservationActive = true
        bv.host = null
        bv.screenWidthPx = screenW.toFloat()
        bv.statusBarHeightPx = statusBarHeightPx.toFloat()
        bv.overStatusBar = true
        bv.snapshot = Repository.snapshot.value
        bv.notifications = Repository.notifications.value
        bv.activities = displayedActivities()
        bv.cutoutCenterXPx = cutoutCenterXPx
        bv.cutoutWidthPx = cutoutWidthPx
        bv.theme = curTheme
        bv.displayMode = curDisplayMode
        bv.sizeScale = curSizeScale
        bv.rimThicknessDp = curRimDp
        view?.let { island ->
            island.screenWidthPx = screenW.toFloat()
            island.statusBarHeightPx = statusBarHeightPx.toFloat()
            island.cutoutCenterXPx = cutoutCenterXPx
            island.cutoutWidthPx = cutoutWidthPx
            val over = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
            island.bandOffsetPx = if (over) h.toFloat() else 0f
            bv.rowReservationActive = true
            bv.reservedWidthPx = island.currentRowReservedWidthPx()
        }
    }

    private fun setOutsideActive(active: Boolean) {
        if (active == outsideActive) return
        val ov = outsideView ?: return
        val op = outsideParams ?: return
        outsideActive = active
        updateWindowLogged(ov, op, OUTSIDE_TITLE) {
            if (active) {
                op.x = 0; op.y = 0
                op.width = WindowManager.LayoutParams.MATCH_PARENT
                op.height = WindowManager.LayoutParams.MATCH_PARENT
            } else {
                op.width = dp(2f); op.height = dp(2f)
                op.x = -dp(20f); op.y = -dp(20f)
            }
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
        // On ne retient que la preuve positive (> 0) : un Service peut recevoir 0 inset à tort.
        if (insetsTop != null && insetsTop > 0) statusBarVisibleHint = true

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

        val type: IslandWindowType? = when (windowType) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> IslandWindowType.ACCESSIBILITY
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> IslandWindowType.APPLICATION
            else -> null
        }
        // Verdict honnête : « au-dessus de la barre d'état » n'est vrai que si les DEUX couches sont mesurées
        // par le service d'accessibilité ET que la vue de l'île est réellement attachée et visible.
        val verdict = computeDisplayVerdict(
            islandEnabled = Prefs.islandEnabled,
            hasView = v != null,
            attached = attached,
            shown = shown,
            windowVisibility = vis,
            type = type,
            forceBelowStatusBar = forceBelowStatusBar,
            lastError = lastAddError,
            statusBarVisible = statusVisible,
            islandLayer = probe.islandLayer,
            statusBarLayer = probe.statusBarLayer,
            hasMask = maskView != null && type == IslandWindowType.ACCESSIBILITY && !forceBelowStatusBar,
            islandSeenByAccessibility = probe.islandLayer != null,
            lastRemoveError = lastRemoveError,
        )

        // v1.3.0 : la bande opaque + la rangée redessinée sont portées par la fenêtre de l'île
        // elle-même (plus de masque séparé). On lit donc la couche de l'île comme couche du masque.
        val overBand = type == IslandWindowType.ACCESSIBILITY && !forceBelowStatusBar
        val bandAttached = overBand && maskView != null
        val bandLayer = probe.maskLayer ?: if (overBand) probe.islandLayer else null
        val maskAbove = maskAboveStatusBar(bandLayer, probe.statusBarLayer, bandAttached)
        val singleRow = if (overBand) singleIconRowVerdict(maskAbove, bandAttached)
            else "repli sous la barre d'état : aucune bande au-dessus de la rangée réelle"

        displayProof = DisplayProof(
            windowType = verdict.typeLabel,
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
            islandLayer = probe.islandLayer,
            statusBarLayer = probe.statusBarLayer,
            aboveStatusBar = verdict.aboveStatusBar,
            placement = verdict.placement,
            windowLive = verdict.windowLive,
            probeRaw = probe.raw,
            probeIslandSeen = probe.islandLayer != null,
            lastRemoveError = lastRemoveError,
            maskLayer = bandLayer,
            maskAboveStatusBar = maskAbove,
            singleIconRow = singleRow,
            fullscreenDetected = fullscreenDetected,
        )

        // Si le service n'a plus de vue mais que la sonde voit encore 'RedMagicIsland', le retrait
        // est peut-être encore en cours : une revérification différée (2 max) évite une preuve périmée.
        if (v == null && probe.islandLayer != null && !removalRecheckScheduled && removalRecheckCount < 2) {
            removalRecheckScheduled = true
            removalRecheckCount++
            main.postDelayed({
                removalRecheckScheduled = false
                updateDisplayProof()
                Repository.runDiagnostics()
            }, 350L)
        }

        // Repli vérifié : si la fenêtre d'accessibilité est réellement SOUS une barre d'état visible,
        // on refait la fenêtre placée sous la barre d'état pour que l'île reste visible.
        val overStatus = type == IslandWindowType.ACCESSIBILITY && !forceBelowStatusBar
        if (overStatus && verdict.windowLive && verdict.aboveStatusBar == false && statusVisible == true && !forceBelowStatusBar) {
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
        // Le diagnostic (module « Fenêtre de l'île affichée ») est recalculé tout de suite avec cette preuve :
        // il ne peut plus rester vert alors que la fenêtre n'existe plus.
        try {
            Repository.runDiagnostics()
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ IslandView.Host

    override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {
        val v = view ?: return
        val p = islandParams ?: return
        // v1.3.0 : fenêtre « île » de la largeur de la forme + 8 dp de marge (centrée par le
        // WindowManager), posée à y = 0 au-dessus de la barre réelle (ou sous la barre en repli),
        // hauteur = max(bande, bas de la forme). Jamais de y négatif. La bande est une autre fenêtre.
        val over = windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && !forceBelowStatusBar
        val wantY = if (over) 0 else statusBarHeightPx + dp(4f)
        val wantW = if (windowW > 0) windowW else dp(140f)
        // v1.4.0 : la fenêtre suit l'ancre caméra (décalage horizontal si le cutout n'est pas centré).
        val wantX = (v.islandAnchorCenterXPx() - screenW / 2f).roundToInt()
        var changed = false
        if (p.width != wantW) {
            p.width = wantW
            changed = true
        }
        if (p.height != windowH) {
            p.height = windowH
            changed = true
        }
        if (p.x != wantX) {
            p.x = wantX
            changed = true
        }
        if (p.y != wantY || topY != wantY) {
            p.y = wantY
            topY = wantY
            changed = true
        }
        if (changed) updateWindowLogged(v, p, ISLAND_TITLE)
        // La bande réserve exactement la largeur de la forme courante (pilule, cercle, carte étirée).
        maskView?.reservedWidthPx = v.currentRowReservedWidthPx()
        setOutsideActive(expansion > 0.05f)
    }

    override fun onExpandActivity(index: Int) {
        val v = view ?: return
        cancelAutoPop()
        val target = v.activityAt(index) ?: return
        if (v.primaryActivity()?.id != target.id) v.selectPrimaryById(target.id)
        v.setState(IslandState.MEDIA, animate = true)
        v.refreshData()
        haptic(expand = true)
        // Repli automatique par inactivité (8 s) : une carte dépliée ne reste pas ouverte indéfiniment.
        scheduleAutoCollapse(INACTIVITY_TIMEOUT_MS)
    }

    override fun onCollapse() {
        val v = view ?: return
        cancelAutoPop()
        if (v.state != IslandState.COLLAPSED) {
            v.setState(IslandState.COLLAPSED, animate = true)
            haptic(expand = false)
        }
    }

    override fun onOpenActivity(index: Int) {
        val v = view ?: return
        val act = v.activityAt(index) ?: return
        cancelAutoPop()
        if (Prefs.demoMode) {
            v.setState(IslandState.COLLAPSED, animate = true)
            return
        }
        val pi = act.contentIntent
        if (pi != null) {
            try {
                pi.send()
            } catch (t: Throwable) {
                // FRAGILE-OS: PendingIntent devenue invalide (appli désinstallée, activité terminée).
                OverlayLog.w("ouverture activité '${act.id}' échouée : ${t.javaClass.simpleName}: ${t.message}")
                launchPackage(act.packageName)
            }
        } else {
            launchPackage(act.packageName)
        }
        v.setState(IslandState.COLLAPSED, animate = true)
        haptic(expand = false)
    }

    private fun launchPackage(pkg: String) {
        if (pkg.isBlank()) return
        try {
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (_: Throwable) {
            // FRAGILE-OS: lancement refusé par le système ; l'île reste utilisable.
        }
    }

    override fun onActivityAction(activityIndex: Int, actionIndex: Int) {
        val v = view ?: return
        val act = v.activityAt(activityIndex) ?: return
        cancelAutoPop()
        val title = act.actions.getOrNull(actionIndex)?.title?.lowercase().orEmpty()
        Repository.performActivityAction(act, actionIndex)
        val ending = title.contains("arrêt") || title.contains("arret") || title.contains("stop") ||
            title.contains("raccroch") || title.contains("end") || title.contains("hang") || title.contains("ferm") ||
            title.contains("annul") || title.contains("itin") || title.startsWith("fin")
        if (ending) v.setState(IslandState.COLLAPSED, animate = true)
        v.refreshData()
        // Toute interaction sur la carte relance le délai d'inactivité (8 s).
        if (!ending && v.state == IslandState.MEDIA) scheduleAutoCollapse(INACTIVITY_TIMEOUT_MS)
        haptic(expand = false)
    }

    override fun onMediaCommand(cmd: MediaCommand, seekFraction: Float?) {
        val v = view ?: return
        cancelAutoPop()
        Repository.mediaCommand(cmd, seekFraction)
        v.refreshData()
        if (v.state == IslandState.MEDIA) scheduleAutoCollapse(INACTIVITY_TIMEOUT_MS)
    }

    override fun onSwitchActivity(direction: Int) {
        val v = view ?: return
        if (!v.hasSecondIsland()) return
        cancelAutoPop()
        v.swapActivities(direction)
        v.refreshData()
        if (v.state == IslandState.MEDIA) scheduleAutoCollapse(INACTIVITY_TIMEOUT_MS)
        haptic(expand = false)
    }

    override fun onHideActivity(index: Int) {
        val v = view ?: return
        val act = v.activityAt(index) ?: return
        hiddenActivitySignatures[act.id] = activitySignature(act)
        if (v.state != IslandState.COLLAPSED) v.setState(IslandState.COLLAPSED, animate = true)
        v.activities = displayedActivities()
        maskView?.activities = displayedActivities()
        haptic(expand = false)
    }

    override fun onOpenNotification(key: String) {
        val v = view ?: return
        cancelAutoPop()
        val list = Repository.notifications.value
        val n = list.firstOrNull { it.key == key } ?: list.firstOrNull()
        val pi = n?.contentIntent
        if (pi != null) {
            try {
                pi.send()
            } catch (t: Throwable) {
                // FRAGILE-OS: PendingIntent de notification devenue invalide.
                OverlayLog.w("ouverture notification '$key' échouée : ${t.javaClass.simpleName}: ${t.message}")
                if (!Prefs.demoMode && n != null) launchPackage(n.packageName)
            }
        } else if (!Prefs.demoMode && n != null) {
            launchPackage(n.packageName)
        }
        v.setState(IslandState.COLLAPSED, animate = true)
        haptic(expand = false)
    }

    override fun onNotificationAction(key: String, actionIndex: Int) {
        val v = view ?: return
        cancelAutoPop()
        val list = Repository.notifications.value
        val n = list.firstOrNull { it.key == key } ?: list.firstOrNull()
        val action = n?.actions?.getOrNull(actionIndex)
        val pi = action?.pendingIntent
        if (pi != null) {
            try {
                pi.send()
            } catch (t: Throwable) {
                // FRAGILE-OS: PendingIntent d'une notification retirée entre-temps.
                OverlayLog.w("action notification '$key'[$actionIndex] échouée : ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        // Démo ou action sans PendingIntent : la carte se referme comme après traitement.
        v.setState(IslandState.COLLAPSED, animate = true)
        haptic(expand = false)
    }

    // ------------------------------------------------------------------ données / ticker

    private fun onDataChanged() {
        val v = view
        val notifs = Repository.notifications.value
        val snap = Repository.snapshot.value
        // v1.4.0 : bannières système éphémères déduites des instantanés réels (avant / après).
        val prevSnap = lastSnapshotForPulses
        lastSnapshotForPulses = snap
        if (prevSnap != null) {
            val fresh = try { pulsesFromSnapshot(prevSnap, snap) } catch (_: Throwable) { emptyList() }
            if (fresh.isNotEmpty()) registerPulses(fresh)
        }
        val visibleActs = displayedActivities()
        if (v != null) {
            v.snapshot = snap
            v.media = Repository.media.value
            v.notifications = notifs
            v.activities = visibleActs
            if (v.state == IslandState.NOTIFICATION && notifs.isEmpty()) v.setState(IslandState.COLLAPSED, animate = true)
            if (v.state == IslandState.MEDIA && v.primaryActivity() == null) v.setState(IslandState.COLLAPSED, animate = true)
            v.refreshData()
        }
        maskView?.let {
            it.snapshot = snap
            it.notifications = notifs
            it.activities = visibleActs
        }
        val token = Repository.newNotificationToken
        if (token != lastNewNotifToken) {
            lastNewNotifToken = token
            if (curNotifsInIsland) maybeAutoPop(notifs)
        }
        // Une activité vient de démarrer (navigation, musique…) alors que l'île était masquée en
        // plein écran : elle doit réapparaître immédiatement (jamais d'île absente pendant Maps).
        if (autoHiddenFullscreen && visibleActivities().isNotEmpty()) {
            autoHiddenFullscreen = false
            fullscreenConsecutive = 0
            if (shouldShow()) showOverlay()
            updateDisplayProof()
        }
        scheduleFullscreenCheck(400L)
    }

    // ------------------------------------------------------------------ réglages (thème, arrangement, taille…)

    /** Applique immédiatement les réglages modifiés dans l'écran Réglages (aperçu en direct). */
    private fun applyStyleChanged() {
        reloadPrefs()
        try {
            IslandNotificationsListener.onPrefsChanged()
        } catch (_: Throwable) {
        }
        val v = view
        if (v != null) {
            v.theme = curTheme
            v.displayMode = curDisplayMode
            v.sizeScale = curSizeScale
            v.rimThicknessDp = curRimDp
            v.activities = displayedActivities()
            v.notifications = Repository.notifications.value
        }
        updateMetrics()
        v?.relayout()
        updateMaskBand()
        evaluateFullscreen()
        updateDisplayProof()
        Repository.runDiagnostics()
    }

    // ------------------------------------------------------------------ retour haptique

    /** Retour haptique léger à l'ouverture et à la fermeture (désactivable dans Réglages). */
    private fun haptic(expand: Boolean) {
        if (!curHaptic) return
        val v = view
        var done = false
        if (v != null) {
            try {
                done = v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } catch (_: Throwable) {
                done = false
            }
        }
        if (done) return
        try {
            val vib = getSystemService(Vibrator::class.java) ?: return
            if (!vib.hasVibrator()) return
            // FRAGILE-OS: certains mode jeu / économie coupent le vibrateur ; on ignore proprement.
            vib.vibrate(VibrationEffect.createOneShot(if (expand) 14L else 10L, if (expand) 70 else 45))
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ masquage automatique en plein écran

    private fun scheduleFullscreenCheck(delayMs: Long) {
        fullscreenCheckRunnable?.let { main.removeCallbacks(it) }
        val r = Runnable { evaluateFullscreen() }
        fullscreenCheckRunnable = r
        main.postDelayed(r, delayMs.coerceAtLeast(0L))
    }

    /**
     * Détection simple et honnête du plein écran : aucune fenêtre de barre d'état visible + une
     * fenêtre d'application qui occupe tout l'écran (lue par le service d'accessibilité, sans
     * aucun texte). Si l'option « Masquer en plein écran » est active, l'île et son masque sont
     * retirés puis remis dès que la barre d'état revient. Option déactivable dans Réglages.
     */
    private var fullscreenConsecutive = 0

    private fun evaluateFullscreen() {
        val probe = try { IslandAccessibilityService.probeWindows() } catch (_: Throwable) { return }
        // v1.4.0 : le tiroir de notifications ouvert prime sur tout le reste : l'île se retire
        // entièrement (aucune icône système ni poignée de geste recouverte), puis revient à la fermeture.
        val shade = islandShouldRetreatForShade(probe.shadeOpen)
        if (shade != shadeRetreated) {
            shadeRetreated = shade
            if (shade) {
                OverlayLog.i("tiroir de notifications ouvert : l'île et la bande se retirent")
                cancelAutoPop()
                hideOverlay()
            } else if (shouldShow()) {
                OverlayLog.i("tiroir refermé : l'île revient")
                showOverlay()
            }
            updateDisplayProof()
            Repository.runDiagnostics()
        }
        // v1.4.0 : jamais de masquage quand le tiroir est ouvert (faux positif v1.2), jamais quand
        // une activité est en cours (l'île reste seule, sans bande autour), et seulement après
        // DEUX mesures consécutives.
        val detected = probe.listAvailable && probe.fullscreenLikely && !probe.shadeOpen
        fullscreenDetected = detected
        if (detected) fullscreenConsecutive++ else fullscreenConsecutive = 0
        // Bande d'état : fenêtre OPAQUE réellement retirée en plein écran (transparence totale
        // autour de la pilule) et réajoutée quand la barre d'état revient.
        applyBandPolicy()
        if (!shadeRetreated) {
            val active = visibleActivities().isNotEmpty()
            val hide = shouldAutoHideFullscreen(
                preferenceEnabled = curAutoHideFullscreen,
                fullscreenDetected = detected,
                consecutiveDetections = fullscreenConsecutive,
                activeActivities = if (active) 1 else 0,
                shadeOpen = probe.shadeOpen,
            )
            if (hide != autoHiddenFullscreen) {
                autoHiddenFullscreen = hide
                if (hide) {
                    OverlayLog.i("plein écran détecté (sans activité en cours) : île masquée automatiquement")
                    cancelAutoPop()
                    hideOverlay()
                } else if (shouldShow()) {
                    OverlayLog.i("fin du plein écran : île réaffichée")
                    showOverlay()
                }
                updateDisplayProof()
                Repository.runDiagnostics()
            } else {
                if (displayProof.fullscreenDetected != detected) updateDisplayProof()
                // Deuxième mesure 350 ms plus tard pour confirmer le plein écran (anti-clignotement).
                if (detected && fullscreenConsecutive == 1) scheduleFullscreenCheck(350L)
            }
        }
    }

    // ------------------------------------------------------------------ auto-étirement (notification)

    /** Une nouvelle notification vient d'arriver : l'île s'étire seule quelques secondes puis se replie. */
    private fun maybeAutoPop(notifs: List<ActiveNotification>) {
        val v = view ?: return
        if (!curNotifsInIsland) return
        if (notifs.isEmpty() || autoHiddenFullscreen || !shouldShow()) return
        if (v.state != IslandState.COLLAPSED) return
        v.setState(IslandState.NOTIFICATION, animate = true)
        v.refreshData()
        haptic(expand = true)
        scheduleAutoCollapse(4000L)
    }

    private fun scheduleAutoCollapse(delayMs: Long) {
        autoPopRunnable?.let { main.removeCallbacks(it) }
        autoPopToken++
        val tok = autoPopToken
        val r = Runnable {
            if (tok != autoPopToken) return@Runnable
            val v = view ?: return@Runnable
            // v1.4.0 : auto-repli des notifications ET des cartes dépliées (inactivité 8 s ou
            // bannière éphémère), retour à l'état Compact / Minimal.
            if (v.state == IslandState.NOTIFICATION || v.state == IslandState.MEDIA) {
                v.setState(IslandState.COLLAPSED, animate = true)
                haptic(expand = false)
            }
        }
        autoPopRunnable = r
        main.postDelayed(r, delayMs)
    }

    private fun cancelAutoPop() {
        autoPopToken++
        autoPopRunnable?.let { main.removeCallbacks(it) }
        autoPopRunnable = null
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
        val busy = (view?.isExpandedTarget == true) || Repository.media.value.playing ||
            Repository.activities.value.isNotEmpty() || curDisplayMode == IslandDisplayMode.BLACK_BAR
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
