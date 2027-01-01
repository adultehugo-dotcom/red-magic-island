package com.hugo.redmagicisland.service

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.ActivityAction
import com.hugo.redmagicisland.core.ActivityClassifier
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.NotifAction
import com.hugo.redmagicisland.core.NotifGlyph
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.core.formatEta
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.data.Repository

/**
 * Écoute les activités en cours, comme les Live Activities d'iOS :
 * - sessions média (Spotify, YouTube Music...) → activité MUSIQUE (pochette + onde) ;
 * - notifications PERMANENTES (minuteur, navigation, appel, enregistrement, partage de connexion,
 *   score, activité tierce) → activité typée ;
 * - notifications normales : conservées pour l'option « alertes dans l'île » (désactivée par défaut).
 *
 * FRAGILE-OS: chaque appel système est dans un try/catch ; si RedMagic OS change ces API, la source
 * passe à KO dans le Diagnostic et le reste continue de fonctionner.
 */
class IslandNotificationsListener : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())

    private val sessionCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = rebuildMedia()
        override fun onMetadataChanged(metadata: MediaMetadata?) = rebuildMedia()
        override fun onSessionDestroyed() = rebuildMedia()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attachControllers(list ?: emptyList())
    }

    private var mediaActivity: LiveActivity? = null
    private var lastNotifActivities: List<LiveActivity> = emptyList()
    private var notifSourceStatus: String = "Notifications permanentes : en attente"
    private var mediaSourceStatus: String = "Médias : en attente"
    private var lastNotifRefreshAt: Long = 0L

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        connected = true
        notifInitialized = false
        prevNotificationKeys = emptySet()
        try {
            refreshNotifications()
        } catch (_: Throwable) {
        }
        try {
            startWatchingSessions()
        } catch (_: Throwable) {
        }
        Repository.refreshStatus()
    }

    override fun onListenerDisconnected() {
        connected = false
        try {
            stopWatchingSessions()
        } catch (_: Throwable) {
        }
        mediaActivity = null
        lastNotifActivities = emptyList()
        notifSourceStatus = "Notifications permanentes : KO — accès aux notifications déconnecté"
        mediaSourceStatus = "Médias : KO — accès aux notifications déconnecté"
        Repository.updateMedia(MediaState())
        Repository.updateActiveNotifications(emptyList(), newEvent = false)
        Repository.updateActivities(emptyList(), "$mediaSourceStatus · $notifSourceStatus")
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        connected = false
        try {
            stopWatchingSessions()
        } catch (_: Throwable) {
        }
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshNotifications()
    }

    // ------------------------------------------------------------------ notifications

    private fun refreshNotifications() {
        val outGlyphs = ArrayList<NotifGlyph>()
        val full = ArrayList<ActiveNotification>()
        val ongoingActs = ArrayList<LiveActivity>()
        var total = 0
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        try {
            val list: Array<StatusBarNotification> = activeNotifications ?: return
            val sorted = list.sortedByDescending { it.notification?.`when` ?: it.postTime }
            val seenPackages = HashSet<String>()
            for (sbn in sorted) {
                val n: Notification = sbn.notification ?: continue
                val pkg = sbn.packageName
                if (pkg == packageName) continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                val extras = n.extras
                val title = safeCharSequence(extras, Notification.EXTRA_TITLE)
                val big = safeCharSequence(extras, Notification.EXTRA_BIG_TEXT)
                val text = (big.ifBlank { safeCharSequence(extras, Notification.EXTRA_TEXT) })
                    .ifBlank { safeCharSequence(extras, Notification.EXTRA_SUMMARY_TEXT) }
                val appLabel = appLabel(pkg)
                val ongoing = (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0
                if (ongoing) {
                    if (isSystemNoise(pkg)) continue
                    val cat = n.category
                    val isMediaStyle = try {
                        extras?.containsKey("android.mediaSession") == true || cat == Notification.CATEGORY_TRANSPORT
                    } catch (_: Throwable) {
                        cat == Notification.CATEGORY_TRANSPORT
                    }
                    // Un lecteur média est déjà représenté par sa session : pas de doublon permanent.
                    if (isMediaStyle && (pkg == activePackage || Repository.media.value.packageName == pkg)) continue
                    val act = buildNotificationActivity(sbn, n, appLabel, title, text, nowElapsed, nowWall)
                    if (act != null) ongoingActs.add(act)
                    continue
                }
                if (!seenPackages.add(pkg)) continue
                total++
                if (full.size >= MAX_ACTIVE) continue
                val key = "$pkg:${sbn.id}:${sbn.tag}:${sbn.postTime}"
                val icon = loadSmallIcon(sbn, n)
                val actions = try {
                    n.actions?.take(3)?.map { NotifAction(it.title?.toString().orEmpty(), it.actionIntent) } ?: emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                full.add(
                    ActiveNotification(
                        key = key,
                        packageName = pkg,
                        appLabel = appLabel,
                        title = title,
                        text = text,
                        smallIcon = icon,
                        badgeLetter = appLabel.take(1).uppercase(),
                        badgeColor = 0xFF2C6BEC.toInt(),
                        actions = actions,
                        whenMs = sbn.postTime,
                        ongoing = false,
                        contentIntent = n.contentIntent ?: launchPendingIntent(pkg),
                    )
                )
                if (outGlyphs.size < MAX_GLYPHS) outGlyphs.add(NotifGlyph(key, icon))
            }
            notifSourceStatus = "Notifications permanentes : OK (${ongoingActs.size} activité(s) en cours, ${full.size} notification(s))"
        } catch (t: Throwable) {
            // FRAGILE-OS: getActiveNotifications() peut lever SecurityException si l'accès est révoqué.
            notifSourceStatus = "Notifications permanentes : KO — ${t.javaClass.simpleName}"
            Repository.updateActivities(emptyList(), "$mediaSourceStatus · $notifSourceStatus")
            return
        }
        lastNotifRefreshAt = nowElapsed
        lastNotifActivities = ongoingActs
        val overflow = (total - MAX_GLYPHS).coerceAtLeast(0)
        val newKeys = full.map { it.key }.toHashSet()
        val isNew = notifInitialized && full.any { it.key !in prevNotificationKeys }
        notifInitialized = true
        prevNotificationKeys = newKeys
        Repository.updateNotifications(outGlyphs, overflow)
        Repository.updateActiveNotifications(full, isNew)
        rebuildActivities()
    }

    private fun safeCharSequence(extras: android.os.Bundle?, key: String): String = try {
        extras?.getCharSequence(key)?.toString()?.trim().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    private fun isSystemNoise(pkg: String): Boolean =
        pkg == "android" || pkg == "com.android.systemui" || pkg == packageName ||
            pkg.startsWith("com.android.providers.") || pkg == "com.redmagic.gamehelper"

    /** Construit une activité à partir d'une notification permanente (minuteur, appel, GPS, etc.). */
    private fun buildNotificationActivity(
        sbn: StatusBarNotification,
        n: Notification,
        appLabel: String,
        title: String,
        text: String,
        nowElapsed: Long,
        nowWall: Long,
    ): LiveActivity? {
        val extras = n.extras
        val pkg = sbn.packageName
        val cat = n.category
        val hasChrono = try { extras?.getBoolean("android.showChronometer", false) ?: false } catch (_: Throwable) { false }
        val countDown = try { extras?.getBoolean("android.chronometerCountDown", false) ?: false } catch (_: Throwable) { false }
        val progMax = try { extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0 } catch (_: Throwable) { 0 }
        val progVal = try { extras?.getInt(Notification.EXTRA_PROGRESS, 0) ?: 0 } catch (_: Throwable) { 0 }
        val hasProgress = progMax > 0 && progVal in 0..progMax
        val kind = ActivityClassifier.kindFor(cat, pkg, appLabel, title, text, hasChrono, hasProgress)
        val icon = loadSmallIcon(sbn, n)
        val whenMs = if (n.`when` > 0L) n.`when` else nowWall
        val deltaWall = (whenMs - nowWall).coerceIn(-6 * 3_600_000L, 24 * 3_600_000L)
        val asCountDown = countDown || (kind == ActivityKind.TIMER && deltaWall > 1_000L)
        val timerBase = if (asCountDown) nowElapsed + deltaWall.coerceAtLeast(0L) else nowElapsed - (-deltaWall).coerceAtLeast(0L)
        val actions = try {
            n.actions?.take(3)?.map { ActivityAction(it.title?.toString().orEmpty(), it.actionIntent) } ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        val contentIntent = n.contentIntent ?: launchPendingIntent(pkg)
        val compact = when (kind) {
            ActivityKind.NAVIGATION -> extractEta(text.ifBlank { title })
            ActivityKind.HOTSPOT -> Regex("(\\d+)\\s*(appareil|device)", RegexOption.IGNORE_CASE).find("$text $title")?.groupValues?.getOrNull(1).orEmpty()
            ActivityKind.GENERIC -> extractScore("$title $text") ?: title.take(12)
            ActivityKind.MUSIC -> ""
            else -> ""
        }
        val progress = if (hasProgress) (progVal.toFloat() / progMax.toFloat()).coerceIn(0f, 1f) else null
        val id = "notif:$pkg:${sbn.id}:${sbn.tag}:${sbn.postTime}"
        if (title.isBlank() && text.isBlank() && kind == ActivityKind.GENERIC) return null
        return LiveActivity(
            id = id,
            kind = kind,
            appLabel = appLabel,
            packageName = pkg,
            title = title.ifBlank { appLabel },
            subtitle = if (kind == ActivityKind.CALL) text else "",
            text = text,
            compactText = compact,
            glyph = icon,
            accent = n.color.takeIf { it != 0 } ?: 0,
            timerCountDown = asCountDown && (kind == ActivityKind.TIMER || hasChrono),
            timerEndElapsedMs = if (kind == ActivityKind.TIMER || kind == ActivityKind.CALL || kind == ActivityKind.RECORDING) timerBase else 0L,
            timerRunning = true,
            progress = progress,
            contentIntent = contentIntent,
            actions = actions,
            startWallMs = sbn.postTime,
        )
    }

    private fun extractEta(text: String): String {
        val m = Regex("(\\d+)\\s*(min|mn|h|km|m\\b)", RegexOption.IGNORE_CASE).find(text) ?: return ""
        val v = m.value.trim()
        return if (v.contains("km", true)) v else v
    }

    private fun extractScore(text: String): String? =
        Regex("\\b(\\d{1,2})\\s*[-–:]\\s*(\\d{1,2})\\b").find(text)?.value

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Throwable) {
        pkg
    }

    private fun launchPendingIntent(pkg: String): PendingIntent? {
        if (pkg.isBlank() || pkg == "demo") return null
        return try {
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return null
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            PendingIntent.getActivity(this, pkg.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadSmallIcon(sbn: StatusBarNotification, n: Notification): Drawable? {
        try {
            val d = n.smallIcon?.loadDrawable(this)
            if (d != null) return d
        } catch (_: Throwable) {
        }
        try {
            val res = packageManager.getResourcesForApplication(sbn.packageName)
            return res.getDrawable(n.icon, null)
        } catch (_: Throwable) {
        }
        return null
    }

    // ------------------------------------------------------------------ médias

    private fun sessionManager(): MediaSessionManager? = getSystemService(MediaSessionManager::class.java)

    private fun componentName(): ComponentName = ComponentName(this, IslandNotificationsListener::class.java)

    private fun startWatchingSessions() {
        val msm = sessionManager()
        if (msm == null) {
            mediaSourceStatus = "Médias : KO — MediaSessionManager absent"
            rebuildActivities()
            return
        }
        if (watching) return
        msm.addOnActiveSessionsChangedListener(sessionsListener, componentName(), main)
        watching = true
        attachControllers(msm.getActiveSessions(componentName()) ?: emptyList())
    }

    private fun stopWatchingSessions() {
        if (!watching) return
        watching = false
        try {
            sessionManager()?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Throwable) {
        }
        attachControllers(emptyList())
    }

    private fun attachControllers(list: List<MediaController>) {
        for (c in controllers) {
            try {
                c.unregisterCallback(sessionCallback)
            } catch (_: Throwable) {
            }
        }
        controllers = list
        for (c in list) {
            try {
                c.registerCallback(sessionCallback, main)
            } catch (_: Throwable) {
            }
        }
        rebuildMedia()
    }

    private fun rebuildMedia() {
        var best: MediaController? = null
        var bestState: MediaState? = null
        var bestScore = -1
        for (c in controllers) {
            var state: PlaybackState? = null
            var meta: MediaMetadata? = null
            try {
                state = c.playbackState
                meta = c.metadata
            } catch (_: Throwable) {
            }
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
            if (title.isBlank() && artist.isBlank()) continue
            val playing = state?.state == PlaybackState.STATE_PLAYING
            val score = (if (playing) 2 else 0) + (if (title.isNotBlank()) 1 else 0)
            if (score <= bestScore) continue
            val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val actions = state?.actions ?: 0L
            val art = loadArt(c, meta, title, artist)
            bestScore = score
            best = c
            bestState = MediaState(
                active = true,
                playing = playing,
                title = title,
                artist = artist,
                art = art,
                durationMs = duration.coerceAtLeast(0L),
                positionBaseMs = (state?.position ?: 0L).coerceAtLeast(0L),
                positionSetAt = SystemClock.elapsedRealtime(),
                canPrev = (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L,
                canNext = (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L,
                packageName = c.packageName,
            )
        }
        activeController = best
        activePackage = best?.packageName ?: ""
        val m = bestState ?: MediaState()
        Repository.updateMedia(m)
        mediaActivity = if (m.active) {
            val label = appLabel(m.packageName)
            mediaSourceStatus = "Médias : OK — ${if (label.isNotBlank()) label else m.packageName}"
            LiveActivity(
                id = "media:${m.packageName}",
                kind = ActivityKind.MUSIC,
                appLabel = label,
                packageName = m.packageName,
                title = m.title,
                subtitle = m.artist,
                text = m.artist,
                art = m.art,
                playing = m.playing,
                canPrev = m.canPrev,
                canNext = m.canNext,
                durationMs = m.durationMs,
                positionBaseMs = m.positionBaseMs,
                positionSetAt = m.positionSetAt,
                contentIntent = launchPendingIntent(m.packageName),
                startWallMs = System.currentTimeMillis(),
            )
        } else {
            mediaSourceStatus = if (connected) "Médias : OK — aucun lecteur actif" else "Médias : KO — service non connecté"
            null
        }
        rebuildActivities()
    }

    private fun rebuildActivities() {
        val list = ArrayList<LiveActivity>()
        mediaActivity?.let { list.add(it) }
        list.addAll(lastNotifActivities)
        val blocked = try { Prefs.blockedActivityApps } catch (_: Throwable) { emptySet() }
        val allowed = list.filter { it.packageName.isBlank() || it.packageName !in blocked }
        val status = "$mediaSourceStatus · $notifSourceStatus"
        Repository.updateActivities(allowed, status)
    }

    private fun loadArt(c: MediaController, meta: MediaMetadata?, title: String, artist: String): Bitmap? {
        if (meta == null) return null
        val artKey = "${c.packageName}:$title:$artist"
        if (artCacheKey == artKey) return artCache
        val bmp = try {
            meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        } catch (_: Throwable) {
            null
        }
        artCacheKey = artKey
        artCache = bmp
        return bmp
    }

    companion object {
        const val MAX_GLYPHS = 3
        const val MAX_ACTIVE = 5

        @Volatile private var notifInitialized = false
        @Volatile private var prevNotificationKeys: Set<String> = emptySet()

        @Volatile var connected: Boolean = false
            private set

        @Volatile private var instance: IslandNotificationsListener? = null
        @Volatile private var watching = false
        @Volatile private var controllers: List<MediaController> = emptyList()
        @Volatile private var activeController: MediaController? = null
        @Volatile private var activePackage: String = ""
        @Volatile private var artCacheKey: String = ""
        @Volatile private var artCache: Bitmap? = null

        fun hasAccess(ctx: Context): Boolean {
            return try {
                val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
                val pkg = ctx.packageName
                flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == pkg }
            } catch (_: Throwable) {
                false
            }
        }

        fun visibleCount(): Int {
            val s = Repository.snapshot.value
            return s.notifGlyphs.size + s.notifOverflow
        }

        /** Appelé quand les applis autorisées changent : filtre tout de suite sans attendre un événement. */
        fun onPrefsChanged() {
            val i = instance ?: return
            if (Looper.myLooper() == Looper.getMainLooper()) {
                i.rebuildActivities()
            } else {
                Handler(Looper.getMainLooper()).post { i.rebuildActivities() }
            }
        }

        /** Envoie une commande au lecteur actif (boutons de la carte média). */
        fun command(cmd: MediaCommand, seekFraction: Float?) {
            val c = activeController ?: controllers.firstOrNull() ?: return
            try {
                val tc = c.transportControls
                when (cmd) {
                    MediaCommand.PLAY_PAUSE -> {
                        if (Repository.media.value.playing) tc.pause() else tc.play()
                    }
                    MediaCommand.NEXT -> tc.skipToNext()
                    MediaCommand.PREV -> tc.skipToPrevious()
                    MediaCommand.SEEK -> {
                        val dur = Repository.media.value.durationMs
                        if (seekFraction != null && dur > 0L) tc.seekTo((seekFraction.coerceIn(0f, 1f) * dur).toLong())
                    }
                }
            } catch (_: Throwable) {
                // FRAGILE-OS: un contrôleur média peut devenir invalide entre deux appuis.
            }
            // L'état réel arrive par le callback ; petite relance pour les lecteurs lents.
            Handler(Looper.getMainLooper()).postDelayed({ instance?.rebuildMedia() }, 250L)
        }
    }
}
