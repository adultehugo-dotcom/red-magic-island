package com.hugo.redmagicisland.data

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Display
import android.view.WindowManager
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.ModuleState
import com.hugo.redmagicisland.core.Prefs
import com.hugo.redmagicisland.core.RingerMode
import com.hugo.redmagicisland.service.IslandAccessibilityService
import com.hugo.redmagicisland.service.IslandNotificationsListener
import com.hugo.redmagicisland.service.IslandService
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.util.Format
import java.util.Calendar

/**
 * Un module = une source de donnée ou une hypothèse technique, isolée.
 * read() ne doit JAMAIS lever d'exception : [runModule] l'entoure d'un try/catch(Throwable).
 * Si une API change après une mise à jour de RedMagic OS, le module passe à Ko et l'île cache juste ce bloc.
 */
interface IslandModule<T> {
    val id: String
    val label: String
    /** false = module informatif (flou, immersif) : son échec ne déclenche pas l'alerte de casse. */
    val critical: Boolean get() = true
    /** Valeur affichée dans le diagnostic quand le mode démo est actif. */
    val demoDisplay: String? get() = null
    fun read(ctx: Context): ModuleState<T>
}

/** Exécute un module sans jamais laisser remonter une exception. */
fun <T> runModule(m: IslandModule<T>, ctx: Context): ModuleState<T> =
    try {
        m.read(ctx)
    } catch (t: Throwable) {
        ModuleState.Ko(t.javaClass.simpleName + " : " + (t.message ?: "erreur inconnue"))
    }

// ---------------------------------------------------------------------------------------------
// Données de la barre d'état
// ---------------------------------------------------------------------------------------------

object TimeModule : IslandModule<String> {
    override val id = "heure"
    override val label = "Heure"
    override val demoDisplay = DemoData.TIME

    // FRAGILE-OS: Calendar.get(HOUR_OF_DAY/MINUTE) dépend du fuseau et de la locale du téléphone.
    override fun read(ctx: Context): ModuleState<String> {
        val c = Calendar.getInstance()
        val t = Format.clock(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return ModuleState.Ok(t, t)
    }
}

object RefreshRateModule : IslandModule<String> {
    override val id = "frequence"
    override val label = "Fréquence d'écran"
    override val demoDisplay = DemoData.REFRESH

    // FRAGILE-OS: DisplayManager.getDisplay() / Display.getMode() peuvent renvoyer null sur certaines ROM.
    override fun read(ctx: Context): ModuleState<String> {
        val dm = ctx.getSystemService(DisplayManager::class.java)
            ?: return ModuleState.Ko("DisplayManager absent")
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return ModuleState.Ko("écran introuvable")
        val mode = display.mode ?: return ModuleState.Ko("mode d'écran inconnu")
        val hz = mode.refreshRate
        if (hz <= 0f) return ModuleState.Ko("fréquence invalide")
        val s = Format.refreshRate(hz)
        return ModuleState.Ok(s, s)
    }
}

data class BatteryInfo(val percent: Int, val charging: Boolean)

object BatteryModule : IslandModule<BatteryInfo> {
    override val id = "batterie"
    override val label = "Batterie"
    override val demoDisplay = "${DemoData.BATTERY} %"

    // FRAGILE-OS: BatteryManager.getIntProperty() et l'intent collant ACTION_BATTERY_CHANGED.
    override fun read(ctx: Context): ModuleState<BatteryInfo> {
        var percent = -1
        var charging = false
        try {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            if (bm != null) {
                val p = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (p in 0..100) percent = p
                val status = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        } catch (_: Throwable) {
        }
        if (percent < 0) {
            val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return ModuleState.Ko("niveau de batterie illisible")
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level < 0 || scale <= 0) return ModuleState.Ko("niveau de batterie illisible")
            percent = Format.batteryPercent(level, scale)
            val st = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        }
        return ModuleState.Ok(BatteryInfo(percent, charging), "$percent %")
    }
}

object BluetoothModule : IslandModule<Boolean> {
    override val id = "bluetooth"
    override val label = "Bluetooth"
    override val demoDisplay = "activé"

    // FRAGILE-OS: Settings.Global.BLUETOOTH_ON est stable et ne demande aucune permission ;
    // BluetoothAdapter.isEnabled demande BLUETOOTH_CONNECT sur Android 12+.
    override fun read(ctx: Context): ModuleState<Boolean> {
        val fromSettings = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BLUETOOTH_ON, -1)
        if (fromSettings >= 0) {
            return if (fromSettings == 1) ModuleState.Ok(true, "activé") else ModuleState.Ok(false, "désactivé")
        }
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return ModuleState.Ok(false, "pas de Bluetooth")
        @Suppress("MissingPermission")
        val on = try { adapter.isEnabled } catch (t: Throwable) { throw SecurityException("BLUETOOTH_CONNECT") }
        return if (on) ModuleState.Ok(true, "activé") else ModuleState.Ok(false, "désactivé")
    }
}

object AlarmModule : IslandModule<Boolean> {
    override val id = "alarme"
    override val label = "Alarme"
    override val demoDisplay = "alarme programmée"

    // FRAGILE-OS: AlarmManager.getNextAlarmClock() peut renvoyer null (aucune alarme, ou restriction constructeur).
    override fun read(ctx: Context): ModuleState<Boolean> {
        val am = ctx.getSystemService(AlarmManager::class.java)
            ?: return ModuleState.Ko("AlarmManager absent")
        val info = am.nextAlarmClock ?: return ModuleState.Ok(false, "aucune alarme")
        val diff = info.triggerTime - System.currentTimeMillis()
        return if (diff > -60_000L) ModuleState.Ok(true, "alarme dans ${diff / 60000} min")
        else ModuleState.Ok(false, "aucune alarme")
    }
}

object RingerModule : IslandModule<RingerMode> {
    override val id = "mode_son"
    override val label = "Mode son / vibreur"
    override val demoDisplay = "vibreur"

    // FRAGILE-OS: AudioManager.getRingerMode() ; les ROM chinoises ajoutent parfois des modes silencieux.
    override fun read(ctx: Context): ModuleState<RingerMode> {
        val am = ctx.getSystemService(AudioManager::class.java)
            ?: return ModuleState.Ko("AudioManager absent")
        return when (am.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> ModuleState.Ok(RingerMode.NORMAL, "sonnerie")
            AudioManager.RINGER_MODE_VIBRATE -> ModuleState.Ok(RingerMode.VIBRATE, "vibreur")
            AudioManager.RINGER_MODE_SILENT -> ModuleState.Ok(RingerMode.SILENT, "silencieux")
            else -> ModuleState.Ok(RingerMode.NORMAL, "sonnerie")
        }
    }
}

object NetworkSpeedModule : IslandModule<String?> {
    override val id = "vitesse_reseau"
    override val label = "Vitesse réseau"
    override val demoDisplay = DemoData.SPEED

    private var lastBytes = -1L
    private var lastAt = 0L

    fun reset() {
        lastBytes = -1L
        lastAt = 0L
    }

    // FRAGILE-OS: TrafficStats.getTotalRxBytes()/getTotalTxBytes() peuvent renvoyer UNSUPPORTED (-1).
    // Repli possible : NetworkStatsManager (demande PACKAGE_USAGE_STATS, non utilisé en 1.0.0).
    override fun read(ctx: Context): ModuleState<String?> {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx < 0L || tx < 0L) return ModuleState.Ko("TrafficStats non supporté")
        val total = rx + tx
        val now = SystemClock.elapsedRealtime()
        val prevBytes = lastBytes
        val prevAt = lastAt
        lastBytes = total
        lastAt = now
        if (prevBytes < 0L || now - prevAt <= 0L) return ModuleState.Ok(null, "mesure en cours")
        val dt = (now - prevAt) / 1000.0
        val delta = (total - prevBytes).coerceAtLeast(0L)
        val s = Format.speed(delta / dt)
        return ModuleState.Ok(s, s)
    }
}

object WifiModule : IslandModule<Boolean> {
    override val id = "wifi"
    override val label = "Wi-Fi"
    override val demoDisplay = "connecté"

    // FRAGILE-OS: ConnectivityManager.getNetworkCapabilities() ; pas besoin de WifiManager (localisation requise).
    override fun read(ctx: Context): ModuleState<Boolean> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
            ?: return ModuleState.Ko("ConnectivityManager absent")
        val net = cm.activeNetwork ?: return ModuleState.Ok(false, "déconnecté")
        val caps: NetworkCapabilities = cm.getNetworkCapabilities(net)
            ?: return ModuleState.Ok(false, "déconnecté")
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        return if (wifi) ModuleState.Ok(true, "connecté") else ModuleState.Ok(false, "pas de Wi-Fi")
    }
}

object SignalModule : IslandModule<Int?> {
    override val id = "signal"
    override val label = "Signal cellulaire"
    override val demoDisplay = "3 / 4 barres"

    // FRAGILE-OS: TelephonyManager.getSignalStrength() (API 28) demande READ_PHONE_STATE sur la plupart des ROM ;
    // le dual-SIM peut renvoyer un objet par défaut. En repli : pas de barres, rien d'autre ne casse.
    @SuppressLint("MissingPermission")
    override fun read(ctx: Context): ModuleState<Int?> {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
            ?: return ModuleState.Ko("TelephonyManager absent")
        val ss = try {
            tm.signalStrength
        } catch (e: SecurityException) {
            return ModuleState.Ko("READ_PHONE_STATE refusée")
        } ?: return ModuleState.Ok(null, "pas de SIM")
        val level = ss.level
        if (level < 0) return ModuleState.Ok(null, "pas de réseau")
        // FRAGILE-OS: SignalStrength.getMaxLevel() est masqué dans l'API publique ; on normalise sur 4 barres.
        val bars = Format.signalBars(level.coerceAtMost(4), 4)
        return ModuleState.Ok(bars, "$bars / 4 barres")
    }
}

object NotificationsModule : IslandModule<Int> {
    override val id = "notifications"
    override val label = "Notifications"
    override val demoDisplay = "3 notifications actives"

    // FRAGILE-OS: NotificationListenerService.getActiveNotifications() + smallIcon.loadDrawable().
    override fun read(ctx: Context): ModuleState<Int> {
        if (!IslandNotificationsListener.hasAccess(ctx)) return ModuleState.Ko("accès refusé")
        if (!IslandNotificationsListener.connected) return ModuleState.Ko("service d'écoute non connecté")
        val n = IslandNotificationsListener.visibleCount()
        return ModuleState.Ok(n, "$n notification(s) active(s)")
    }
}

object MediaModule : IslandModule<Boolean> {
    override val id = "medias"
    override val label = "Médias (now playing)"
    override val demoDisplay = "Rebel Yell – Billy Idol"

    // FRAGILE-OS: MediaSessionManager.getActiveSessions() exige l'accès notifications ; addOnActiveSessionsChangedListener.
    override fun read(ctx: Context): ModuleState<Boolean> {
        if (!IslandNotificationsListener.hasAccess(ctx)) return ModuleState.Ko("accès notifications requis")
        if (!IslandNotificationsListener.connected) return ModuleState.Ko("service d'écoute non connecté")
        val m: MediaState = Repository.media.value
        return if (m.active) ModuleState.Ok(true, "${m.title} – ${m.artist}")
        else ModuleState.Ok(false, "aucun média actif")
    }
}

// ---------------------------------------------------------------------------------------------
// Hypothèses techniques
// ---------------------------------------------------------------------------------------------

object SdkModule : IslandModule<Int> {
    override val id = "sdk"
    override val label = "Niveau SDK Android"
    override val demoDisplay = "SDK ${Build.VERSION.SDK_INT} (OK)"
    override fun read(ctx: Context): ModuleState<Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ModuleState.Ok(Build.VERSION.SDK_INT, "SDK ${Build.VERSION.SDK_INT} (OK)")
        else ModuleState.Ko("SDK ${Build.VERSION.SDK_INT} trop ancien (31 minimum)")
}

object OverlayModule : IslandModule<Boolean> {
    override val id = "overlay"
    override val label = "Affichage par-dessus les autres applis"
    override fun read(ctx: Context): ModuleState<Boolean> =
        if (Settings.canDrawOverlays(ctx)) ModuleState.Ok(true, "autorisé") else ModuleState.Ko("non autorisé")
}

object ListenerAccessModule : IslandModule<Boolean> {
    override val id = "acces_notifications"
    override val label = "Accès aux notifications"
    override fun read(ctx: Context): ModuleState<Boolean> =
        if (IslandNotificationsListener.hasAccess(ctx)) ModuleState.Ok(true, "autorisé") else ModuleState.Ko("accès refusé")
}

object ListenerConnectedModule : IslandModule<Boolean> {
    override val id = "listener"
    override val label = "Service d'écoute connecté"
    override fun read(ctx: Context): ModuleState<Boolean> =
        if (IslandNotificationsListener.connected) ModuleState.Ok(true, "connecté") else ModuleState.Ko("non connecté")
}

object ServiceModule : IslandModule<Boolean> {
    override val id = "service"
    override val label = "Service de l'île vivant"
    /** Module d'état : jamais critique, jamais dans l'alerte de compatibilité. */
    override val critical = false
    override fun read(ctx: Context): ModuleState<Boolean> {
        if (IslandService.isRunning) return ModuleState.Ok(true, "actif")
        return if (Prefs.islandEnabled) ModuleState.Ko("arrêté — relance demandée")
        else ModuleState.Ko("île désactivée (interrupteur « Afficher l'île » éteint)")
    }
}

object OverlayAttachedModule : IslandModule<Boolean> {
    override val id = "overlay_attache"
    override val label = "Fenêtre de l'île affichée"
    /** Module d'état : jamais critique, jamais dans l'alerte de compatibilité. */
    override val critical = false
    override fun read(ctx: Context): ModuleState<Boolean> {
        val p = IslandService.displayProof
        // État LIVE de la vue, pas seulement la dernière preuve mémorisée : jamais OK sans une vue
        // réellement attachée ET visible (isAttachedToWindow + isShown + windowVisibility VISIBLE).
        val live = IslandService.isIslandWindowVisibleNow()
        if (live && p.windowLive && p.attached && p.shown && p.windowVisibility == 0 && p.windowType != "aucune") {
            return ModuleState.Ok(true, "${p.windowType} — ${p.placement}")
        }
        if (p.probeIslandSeen && !live) {
            // La sonde du service d'accessibilité voit une fenêtre 'RedMagicIsland' : jamais « aucune fenêtre ».
            val why = p.lastRemoveError?.lineSequence()?.firstOrNull()
            return ModuleState.Ko(
                "fenêtre 'RedMagicIsland' encore vue par l'accessibilité (couche ${p.islandLayer ?: "?"}) — " +
                    (why ?: "retrait non confirmé")
            )
        }
        if (!Prefs.islandEnabled && !live && p.windowType == "aucune") return ModuleState.Ko("île désactivée (aucune fenêtre)")
        if (!live) {
            p.lastError?.let { return ModuleState.Ko("non affichée : $it") }
            if (!p.attached) return ModuleState.Ko("non attachée (service ${if (IslandService.isRunning) "lancé" else "arrêté"})")
            return ModuleState.Ko("aucune fenêtre réellement visible (isShown=${p.shown}, windowVisibility=${p.windowVisibility})")
        }
        return ModuleState.Ko("fenêtre attachée, preuve d'affichage en cours de vérification")
    }
}

object AccessibilityOverlayModule : IslandModule<Boolean> {
    override val id = "accessibilite"
    override val label = "Service d'accessibilité (île au-dessus de la barre d'état)"
    override val critical = false
    override fun read(ctx: Context): ModuleState<Boolean> {
        val enabled = IslandAccessibilityService.isEnabledInSettings(ctx)
        val connected = IslandAccessibilityService.connected
        return when {
            connected -> {
                val p = IslandService.displayProof
                when {
                    p.aboveStatusBar == true -> ModuleState.Ok(true, "connecté — fenêtre au-dessus de la barre d'état (couche ${p.islandLayer} > ${p.statusBarLayer})")
                    p.windowType.startsWith("TYPE_ACCESSIBILITY_OVERLAY") ->
                        ModuleState.Ok(true, "connecté — fenêtre TYPE_ACCESSIBILITY_OVERLAY, ordre des couches non vérifié")
                    p.probeIslandSeen ->
                        ModuleState.Ok(true, "connecté — fenêtre d'île vue par l'accessibilité (couche ${p.islandLayer ?: "?"}), type non suivi par le service")
                    else -> ModuleState.Ko("connecté — mais aucune fenêtre d'accessibilité affichée (${p.placement})")
                }
            }
            enabled -> ModuleState.Ko("coché dans Réglages mais service non connecté (relance l'appli)")
            else -> ModuleState.Ko("non activé — repli : île placée SOUS la barre d'état (visible, pas par-dessus)")
        }
    }
}

object MaskModule : IslandModule<Boolean> {
    override val id = "masque"
    override val label = "Masque barre d'état (au-dessus de la barre réelle)"
    override val critical = false

    // FRAGILE-OS: dépend des couches réelles lues par le service d'accessibilité (AccessibilityWindowInfo.layer).
    override fun read(ctx: Context): ModuleState<Boolean> {
        val p = IslandService.displayProof
        if (!Prefs.islandEnabled) return ModuleState.Ko("île désactivée (aucun masque posé)")
        val above = p.maskAboveStatusBar
        return when {
            above == true -> ModuleState.Ok(
                true,
                "masque opaque #000000 couche ${p.maskLayer} > barre ${p.statusBarLayer} — une seule rangée d'icônes (celle de l'île)",
            )
            above == false -> ModuleState.Ko("ÉCHEC : masque couche ${p.maskLayer} ≤ barre ${p.statusBarLayer} (sous la barre réelle)")
            p.maskLayer != null && p.statusBarLayer == null ->
                ModuleState.Ko("masque présent (couche ${p.maskLayer}) mais barre d'état non listée : ordre non vérifié")
            p.maskLayer == null && p.windowLive ->
                ModuleState.Ko("non vérifié — couche du masque non listée par l'accessibilité")
            else -> ModuleState.Ko("non vérifié : ${p.placement}")
        }
    }
}

object BlurModule : IslandModule<Boolean> {
    override val id = "flou"
    override val label = "Flou d'arrière-plan système"
    override val critical = false

    // FRAGILE-OS: WindowManager.isCrossWindowBlurEnabled() (API 31) ; RedMagic OS peut le couper (économie batterie, mode jeu).
    override fun read(ctx: Context): ModuleState<Boolean> {
        val wm = ctx.getSystemService(WindowManager::class.java)
            ?: return ModuleState.Ko("WindowManager absent")
        val enabled = wm.isCrossWindowBlurEnabled
        // Le flou système n'est plus utilisé du tout : sur Android il floute tout l'écran derrière une fenêtre d'overlay.
        return if (enabled) ModuleState.Ok(true, "disponible (non utilisé : verre dessiné par l'AGSL)")
        else ModuleState.Ok(false, "désactivé par le système (verre dessiné par l'AGSL)")
    }
}

object RenderEffectModule : IslandModule<Boolean> {
    override val id = "shader"
    override val label = "Shader AGSL (RenderEffect)"
    override val critical = false
    override fun read(ctx: Context): ModuleState<Boolean> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ModuleState.Ok(true, "RuntimeShader disponible")
        else ModuleState.Ok(false, "AGSL demande Android 13 ; repli dégradés + reflets")
}

object ImmersiveModule : IslandModule<Boolean> {
    override val id = "immersif"
    override val label = "Mode immersif système (barre d'état masquée)"
    override val critical = false

    // FRAGILE-OS: Settings.Global "policy_control" = "immersive.status=*" (SystemUI).
    // Sur REDMAGICOS11.5.9MR1_EA (Android 16), la valeur est écrite mais SystemUI l'ignore :
    // la barre reste visible. On ne dit donc JAMAIS OK sur la seule valeur écrite ; on vérifie
    // si une fenêtre de barre d'état est réellement visible grâce au service d'accessibilité.
    override fun read(ctx: Context): ModuleState<Boolean> {
        val v = Settings.Global.getString(ctx.contentResolver, "policy_control") ?: ""
        val written = v.contains("immersive.status=*")
        val probe = IslandAccessibilityService.probeWindows()
        if (!probe.listAvailable) {
            return ModuleState.Ko(
                if (written) "policy_control écrit mais non vérifié (service d'accessibilité non connecté) : la barre reste visible"
                else "non appliqué — barre d'état visible",
            )
        }
        if (probe.statusBarWindowVisible) {
            return ModuleState.Ko(
                if (written) "policy_control=immersive.status=* écrit mais ignoré par REDMAGICOS : barre d'état toujours visible"
                else "non appliqué — barre d'état visible",
            )
        }
        return ModuleState.Ok(true, "barre d'état réellement masquée (aucune fenêtre de barre d'état visible)")
    }
}

/** Liste ordonnée de tous les modules testés par le diagnostic. */
val ALL_MODULES: List<IslandModule<*>> = listOf(
    SdkModule,
    OverlayModule,
    ServiceModule,
    OverlayAttachedModule,
    MaskModule,
    AccessibilityOverlayModule,
    ListenerAccessModule,
    ListenerConnectedModule,
    BlurModule,
    RenderEffectModule,
    ImmersiveModule,
    TimeModule,
    RefreshRateModule,
    BatteryModule,
    BluetoothModule,
    AlarmModule,
    RingerModule,
    NetworkSpeedModule,
    WifiModule,
    SignalModule,
    NotificationsModule,
    MediaModule,
)
