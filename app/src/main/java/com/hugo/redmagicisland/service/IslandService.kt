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
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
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
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.data.Repository
import com.hugo.redmagicisland.overlay.IslandView
import com.hugo.redmagicisland.ui.MainActivity

/**
 * Service de premier plan de l'île (specialUse) :
 * - fenêtre overlay TYPE_APPLICATION_OVERLAY de la taille de l'île, blurBehindRadius limité à cette fenêtre ;
 * - seconde fenêtre transparente plein écran, active seulement quand l'île est étirée (tap à l'extérieur = replier) ;
 * - ticker 1 Hz seulement quand l'île est étirée ou qu'un média joue, sinon réveil à la minute ;
 * - auto-diagnostic au démarrage, à chaque allumage d'écran et une fois par heure ;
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

        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var overlayAttached: Boolean = false
            private set

        fun start(ctx: Context) {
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
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var view: IslandView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var outsideView: View? = null
    private var outsideParams: WindowManager.LayoutParams? = null
    private var screenW = 1080
    private var screenH = 2400
    private var topY = 0
    private var outsideActive = false

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ cycle de vie

    override fun onCreate() {
        super.onCreate()
        Repository.init(this)
        wm = getSystemService(WindowManager::class.java)
        createChannels()
        Repository.onChange = { onDataChanged() }
        Repository.onBreakage = { broken -> postBreakageNotification(broken) }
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
        Prefs.islandEnabled = true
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
        main.removeCallbacksAndMessages(null)
        Repository.onChange = null
        Repository.onBreakage = null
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
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.post {
            updateMetrics()
            view?.relayout()
            Repository.runDiagnostics()
        }
    }

    // ------------------------------------------------------------------ écran / verrouillage

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> hideOverlay()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> main.postDelayed({ syncVisibility() }, 200L)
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

    private fun shouldShow(): Boolean = !Prefs.hiddenByUser && isInteractiveUnlocked()

    private fun syncVisibility() {
        if (shouldShow()) showOverlay() else hideOverlay()
        Repository.refreshStatus()
    }

    // ------------------------------------------------------------------ mesure de l'écran

    private fun updateMetrics() {
        var statusTop = 0
        var cutTop = 0
        var fromMetrics = false
        try {
            val m = wm.currentWindowMetrics
            screenW = m.bounds.width()
            screenH = m.bounds.height()
            val insets = m.windowInsets
            statusTop = insets.getInsets(WindowInsets.Type.statusBars()).top
            cutTop = insets.getInsets(WindowInsets.Type.displayCutout()).top
            fromMetrics = true
        } catch (_: Throwable) {
        }
        if (!fromMetrics) {
            val dm = resources.displayMetrics
            screenW = dm.widthPixels
            screenH = dm.heightPixels
            try {
                val res = resources.getIdentifier("status_bar_height", "dimen", "android")
                if (res > 0) statusTop = resources.getDimensionPixelSize(res)
            } catch (_: Throwable) {
            }
        }
        val collapsedH = dp(34f)
        topY = when {
            cutTop > statusTop / 2 -> cutTop + dp(2f)
            else -> ((statusTop - collapsedH) / 2).coerceAtLeast(0)
        }
        view?.expandedWidthPx = (screenW - dp(22f)).toFloat()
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

    private fun showOverlay() {
        if (view != null) return
        if (!Settings.canDrawOverlays(this)) {
            overlayAttached = false
            return
        }
        try {
            val blur = isBlurEnabled()
            // 1) fenêtre de tap extérieur, ajoutée AVANT l'île pour rester en dessous
            val ov = View(this)
            ov.setBackgroundColor(0x00000000)
            ov.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) onCollapse()
                true
            }
            val op = WindowManager.LayoutParams(
                dp(2f), dp(2f),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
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

            // 2) fenêtre de l'île, de la taille exacte de la forme (+ marge d'ombre)
            val v = IslandView(this)
            v.host = this
            v.blurEnabled = blur
            v.expandedWidthPx = (screenW - dp(22f)).toFloat()
            val p = WindowManager.LayoutParams(
                dp(126f), dp(50f),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                overlayFlags(blur),
                PixelFormat.TRANSLUCENT,
            )
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.x = 0
            p.y = topY
            p.setTitle("RedMagicIsland")
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            try {
                p.blurBehindRadius = dp(9f)
            } catch (_: Throwable) {
            }
            wm.addView(v, p)
            islandParams = p
            view = v
            overlayAttached = true

            v.snapshot = Repository.snapshot.value
            v.media = Repository.media.value
            v.setState(IslandState.COLLAPSED, animate = false)
        } catch (t: Throwable) {
            // FRAGILE-OS: refus d'ajout de fenêtre overlay (permission retirée, limite de fenêtres…).
            overlayAttached = false
            view = null
            removeOutsideWindow()
        }
    }

    private fun hideOverlay() {
        view?.let { v ->
            try {
                wm.removeView(v)
            } catch (_: Throwable) {
            }
        }
        view = null
        islandParams = null
        removeOutsideWindow()
        overlayAttached = false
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

    // ------------------------------------------------------------------ IslandView.Host

    override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {
        val v = view ?: return
        val p = islandParams ?: return
        if (p.width == windowW && p.height == windowH && p.blurBehindRadius == blurRadiusPx) {
            setOutsideActive(expansion > 0.05f)
            return
        }
        p.width = windowW
        p.height = windowH
        try {
            p.blurBehindRadius = blurRadiusPx
        } catch (_: Throwable) {
        }
        try {
            wm.updateViewLayout(v, p)
        } catch (_: Throwable) {
        }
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
}
