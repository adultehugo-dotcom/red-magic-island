package com.hugo.redmagicisland.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.ActivityClassifier
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.diagStatusFor
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.ModuleDiag
import com.hugo.redmagicisland.core.ModuleState
import com.hugo.redmagicisland.core.NotifGlyph
import com.hugo.redmagicisland.core.Prefs
import androidx.core.app.NotificationManagerCompat
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.service.IslandNotificationsListener
import com.hugo.redmagicisland.service.IslandService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class MediaCommand { PLAY_PAUSE, NEXT, PREV, SEEK }

/**
 * Point central : agrège les modules, garde le dernier instantané, le diagnostic et la liste des pannes.
 * Tout est protégé : une erreur de module devient une valeur absente, jamais une exception.
 */
object Repository {
    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())

    val snapshot: StateFlow<StatusSnapshot> get() = _snapshot
    private val _snapshot = MutableStateFlow(StatusSnapshot())

    val media: StateFlow<MediaState> get() = _media
    private val _media = MutableStateFlow(MediaState())

    /** Notifications actives complètes (carte notification historique, option « alertes dans l'île »). */
    val notifications: StateFlow<List<ActiveNotification>> get() = _notifications
    private val _notifications = MutableStateFlow<List<ActiveNotification>>(emptyList())

    /** Activités en cours : musique, minuteur, navigation, appel, enregistrement, partage, activités tierces. */
    val activities: StateFlow<List<LiveActivity>> get() = _activities
    private val _activities = MutableStateFlow<List<LiveActivity>>(emptyList())

    /** Résumé honnête des sources d'activités pour le Diagnostic (OK / KO par source). */
    val activityStatus: StateFlow<String> get() = _activityStatus
    private val _activityStatus = MutableStateFlow("Aucune source lue pour le moment.")

    /** Incrémenté à chaque nouvelle notification : le service étire l'île quelques secondes. */
    @Volatile var newNotificationToken: Long = 0L
        private set

    val diag: StateFlow<List<ModuleDiag>> get() = _diag
    private val _diag = MutableStateFlow<List<ModuleDiag>>(emptyList())

    val broken: StateFlow<List<String>> get() = _broken
    private val _broken = MutableStateFlow<List<String>>(emptyList())

    @Volatile private var glyphs: List<NotifGlyph> = emptyList()
    @Volatile private var overflow: Int = 0

    /** Appelé (sur le thread principal) dès que les données changent. */
    @Volatile var onChange: (() -> Unit)? = null
    /** Appelé (sur le thread principal) quand une alerte de casse doit être notifiée. */
    @Volatile var onBreakage: ((List<String>) -> Unit)? = null
    /** Appelé (sur le thread principal) quand tout remarche : annuler l'ancienne notification. */
    @Volatile var onAlertCleared: (() -> Unit)? = null

    fun init(ctx: Context) {
        if (app == null) {
            app = ctx.applicationContext
            Prefs.init(ctx)
        }
    }

    fun updateNotifications(g: List<NotifGlyph>, extra: Int) {
        glyphs = g
        overflow = extra
        refreshStatus()
    }

    /**
     * Publie la liste complète des notifications. [newEvent] = une notification vient d'arriver
     * (jamais au premier chargement) : le service étire alors l'île en carte notification.
     */
    fun updateActiveNotifications(list: List<ActiveNotification>, newEvent: Boolean) {
        val changed = _notifications.value != list
        if (changed) _notifications.value = list
        if (newEvent) newNotificationToken++
        if (changed || newEvent) notifyChange()
    }

    /** Mode démo : simule l'arrivée d'une notification (auto-étirement de l'île). */
    fun pushDemoNotification(ctx: Context) {
        val list = DemoData.addDemoNotification(ctx)
        _notifications.value = list
        newNotificationToken++
        notifyChange()
    }

    fun updateMedia(state: MediaState) {
        if (_media.value != state) {
            _media.value = state
            notifyChange()
        }
    }

    /** Publie la liste ordonnée des activités en cours et mémorise les applis vues (réglage par appli). */
    fun updateActivities(list: List<LiveActivity>, status: String? = null) {
        val ordered = ActivityClassifier.order(list)
        if (status != null && _activityStatus.value != status) _activityStatus.value = status
        if (_activities.value != ordered) {
            _activities.value = ordered
            for (a in ordered) if (a.packageName.isNotBlank() && a.packageName != "demo") Prefs.rememberActivityApp(a.packageName, a.appLabel)
            notifyChange()
        }
    }

    /** Envoie l'action n° [actionIndex] d'une activité (PendingIntent ou simulation de démo). */
    fun performActivityAction(activity: LiveActivity, actionIndex: Int): Boolean {
        if (Prefs.demoMode) {
            DemoData.performAction(activity, actionIndex)
            refreshStatus()
            return true
        }
        val pi = activity.actions.getOrNull(actionIndex)?.pendingIntent ?: return false
        return try {
            pi.send()
            true
        } catch (_: Throwable) {
            // FRAGILE-OS: action d'une notification retirée entre-temps.
            false
        }
    }

    /** Démo : simule l'arrivée d'une notification (utilise l'option « alertes dans l'île »). */
    fun refreshStatusNow() = refreshStatus()

    fun notifyChange() {
        main.post { onChange?.invoke() }
    }

    private fun <T> valueOf(m: IslandModule<T>, ctx: Context): T? =
        (runModule(m, ctx) as? ModuleState.Ok)?.value

    /** Relit toutes les sources et publie un nouvel instantané si quelque chose a changé. */
    fun refreshStatus() {
        val ctx = app ?: return
        if (Prefs.demoMode) {
            val s = DemoData.snapshot(ctx)
            if (s != _snapshot.value) {
                _snapshot.value = s
                notifyChange()
            }
            val m = DemoData.media(ctx)
            if (_media.value != m) {
                _media.value = m
                notifyChange()
            }
            val demoNotifs = DemoData.notifications(ctx)
            if (_notifications.value != demoNotifs) {
                _notifications.value = demoNotifs
                notifyChange()
            }
            updateActivities(DemoData.activities(ctx), "Démo : scénario « ${DemoData.scenario.label} »")
            return
        }
        val battery = valueOf(BatteryModule, ctx)
        val s = StatusSnapshot(
            time = valueOf(TimeModule, ctx),
            refreshRate = valueOf(RefreshRateModule, ctx),
            notifGlyphs = glyphs,
            notifOverflow = overflow,
            bluetooth = valueOf(BluetoothModule, ctx) ?: false,
            alarm = valueOf(AlarmModule, ctx) ?: false,
            ringer = valueOf(RingerModule, ctx),
            netSpeed = valueOf(NetworkSpeedModule, ctx),
            wifi = valueOf(WifiModule, ctx) ?: false,
            signalBars = valueOf(SignalModule, ctx),
            batteryPercent = battery?.percent,
            charging = battery?.charging ?: false,
        )
        if (s != _snapshot.value) {
            _snapshot.value = s
            notifyChange()
        }
    }

    /** Envoie une commande au lecteur actif (ou au lecteur de démo). */
    fun mediaCommand(cmd: MediaCommand, seekFraction: Float? = null) {
        if (Prefs.demoMode) {
            DemoData.command(cmd.name, seekFraction)
            refreshStatus()
            return
        }
        IslandNotificationsListener.command(cmd, seekFraction)
    }

    /**
     * AUTO-DIAGNOSTIC : teste chaque module et chaque hypothèse.
     * - un module critique qui était OK par le passé puis échoue est ajouté à la liste des pannes ;
     * - la liste des pannes est publiée dans [broken] et une notification est demandée via [onBreakage].
     */
    fun runDiagnostics() {
        val ctx = app ?: return
        val demo = Prefs.demoMode
        // Aucune alerte quand l'île est désactivée par Hugo ou en mode démo.
        val allowAlerts = Prefs.islandEnabled && !demo
        val out = ArrayList<ModuleDiag>(ALL_MODULES.size)
        val outcomes = ArrayList<ModuleOutcome>(ALL_MODULES.size)
        val displayMode = Prefs.displayMode
        for (m in ALL_MODULES) {
            val demoValue = m.demoDisplay
            if (demo && demoValue != null) {
                val (status, shown) = diagStatusFor(m.id, true, m.critical, demoValue, displayMode)
                out.add(ModuleDiag(m.id, m.label, status == com.hugo.redmagicisland.core.DiagStatus.OK, shown, m.critical, status = status))
                outcomes.add(ModuleOutcome(m.id, m.label, m.critical, true, demoValue))
                continue
            }
            val st = runModule(m, ctx)
            val ok = st is ModuleState.Ok
            val text = when (st) {
                is ModuleState.Ok -> st.display
                is ModuleState.Ko -> st.error
            }
            if (ok && m.critical && m.id !in NEVER_ALERT_IDS) Prefs.markEverOk(m.id)
            val (status, shown) = diagStatusFor(m.id, ok, m.critical, text, displayMode)
            out.add(ModuleDiag(m.id, m.label, ok, shown, m.critical, status = status))
            outcomes.add(ModuleOutcome(m.id, m.label, m.critical, ok, text))
        }
        val brokenNow = computeBroken(outcomes, { id -> Prefs.wasEverOk(id) }, allowAlerts)
        _diag.value = out
        if (_broken.value != brokenNow) _broken.value = brokenNow
        if (brokenNow.isNotEmpty()) {
            val hash = brokenNow.joinToString("|").hashCode().toString()
            if (hash != Prefs.lastAlertHash) {
                Prefs.lastAlertHash = hash
                val copy = ArrayList(brokenNow)
                main.post { onBreakage?.invoke(copy) }
            }
        } else if (Prefs.lastAlertHash != null) {
            Prefs.lastAlertHash = null
            try {
                NotificationManagerCompat.from(ctx).cancel(IslandService.NOTIF_ID_ALERT)
            } catch (_: Throwable) {
            }
            main.post { onAlertCleared?.invoke() }
        }
    }
}
