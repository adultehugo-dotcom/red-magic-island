package com.hugo.redmagicisland.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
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
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.NotifAction
import com.hugo.redmagicisland.core.NotifGlyph
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.data.Repository

/**
 * Écoute les notifications actives (icônes de barre d'état) et les sessions média
 * (MediaSessionManager / MediaController). Requiert l'accès aux notifications.
 *
 * FRAGILE-OS: chaque appel système est dans un try/catch ; si RedMagic OS change ces API,
 * le listener se déconnecte proprement et les modules « notifications » / « médias » passent à Ko.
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
        Repository.updateMedia(MediaState())
        Repository.updateActiveNotifications(emptyList(), newEvent = false)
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
        var total = 0
        try {
            val list: Array<StatusBarNotification> = activeNotifications ?: return
            val sorted = list.sortedByDescending { it.notification?.`when` ?: it.postTime }
            val seenPackages = HashSet<String>()
            for (sbn in sorted) {
                val n: Notification = sbn.notification ?: continue
                if (sbn.packageName == packageName) continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                // FRAGILE-OS: les notifications persistantes (musique, services de premier plan) ne
                // doivent ni étirer l'île ni apparaître comme une alerte.
                val ongoing = (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0
                if (ongoing) continue
                if (!seenPackages.add(sbn.packageName)) continue
                total++
                if (full.size >= MAX_ACTIVE) continue
                val key = "${sbn.packageName}:${sbn.id}:${sbn.tag}:${sbn.postTime}"
                val extras = n.extras
                val title = try {
                    extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val text = try {
                    (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
                        ?: extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))?.toString()?.trim().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val appLabel = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
                } catch (_: Throwable) {
                    sbn.packageName
                }
                val icon = loadSmallIcon(sbn, n)
                val actions = try {
                    n.actions?.take(3)?.map { NotifAction(it.title?.toString().orEmpty(), it.actionIntent) } ?: emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                full.add(
                    ActiveNotification(
                        key = key,
                        packageName = sbn.packageName,
                        appLabel = appLabel,
                        title = title,
                        text = text,
                        smallIcon = icon,
                        badgeLetter = appLabel.take(1).uppercase(),
                        badgeColor = 0xFF2C6BED.toInt(),
                        actions = actions,
                        whenMs = sbn.postTime,
                        ongoing = ongoing,
                    )
                )
                if (outGlyphs.size < MAX_GLYPHS) outGlyphs.add(NotifGlyph(key, icon))
            }
        } catch (_: Throwable) {
            // FRAGILE-OS: getActiveNotifications() peut lever SecurityException si l'accès est révoqué.
            return
        }
        val overflow = (total - MAX_GLYPHS).coerceAtLeast(0)
        val newKeys = full.map { it.key }.toHashSet()
        val isNew = notifInitialized && full.any { it.key !in prevNotificationKeys }
        notifInitialized = true
        prevNotificationKeys = newKeys
        Repository.updateNotifications(outGlyphs, overflow)
        Repository.updateActiveNotifications(full, isNew)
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
        val msm = sessionManager() ?: return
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
        Repository.updateMedia(bestState ?: MediaState())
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
