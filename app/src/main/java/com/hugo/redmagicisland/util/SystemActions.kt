package com.hugo.redmagicisland.util

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Ouvre les bons écrans de réglage, avec repli générique si un écran n'existe pas sur la ROM. */
object SystemActions {

    const val ADB_IMMERSIVE = "adb shell pm grant com.hugo.redmagicisland android.permission.WRITE_SECURE_SETTINGS"
    const val ADB_OVERLAY = "adb shell appops set com.hugo.redmagicisland SYSTEM_ALERT_WINDOW allow"

    fun hasOverlay(ctx: Context): Boolean = try {
        Settings.canDrawOverlays(ctx)
    } catch (_: Throwable) {
        false
    }

    fun hasWriteSecure(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun hasPhoneState(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    fun hasBluetoothConnect(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun hasPostNotifications(ctx: Context): Boolean = try {
        NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    } catch (_: Throwable) {
        false
    }

    fun isIgnoringBattery(ctx: Context): Boolean = try {
        val pm = ctx.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: false
    } catch (_: Throwable) {
        false
    }

    private fun launch(ctx: Context, intent: Intent, fallbacks: List<Intent>): Boolean {
        val all = listOf(intent) + fallbacks
        for (i in all) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    fun appDetailsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    fun openOverlaySettings(ctx: Context) {
        launch(
            ctx,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")),
            listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), appDetailsIntent(ctx)),
        )
    }

    fun openNotificationListenerSettings(ctx: Context) {
        launch(
            ctx,
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            listOf(Intent(Settings.ACTION_SETTINGS), appDetailsIntent(ctx)),
        )
    }

    fun openBatterySettings(ctx: Context) {
        launch(
            ctx,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
            listOf(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                appDetailsIntent(ctx),
            ),
        )
    }

    fun openAppDetails(ctx: Context) {
        launch(ctx, appDetailsIntent(ctx), listOf(Intent(Settings.ACTION_SETTINGS)))
    }

    /** Écrans de démarrage auto / gel d'applications propres à RedMagic OS (ZTE/Nubia), avec repli générique. */
    fun openRedMagicAutoStart(ctx: Context): Boolean {
        val candidates = listOf(
            // FRAGILE-OS: noms de composants RedMagic OS, susceptibles de changer d'une mise à jour à l'autre.
            ComponentName("com.zte.heartyservice", "com.zte.heartyservice.setting.SettingActivity"),
            ComponentName("com.zte.heartyservice", "com.zte.heartyservice.autorun.ui.AutoRunActivity"),
            ComponentName("com.zte.heartyservice", "com.zte.heartyservice.authorize.security.AppListActivity"),
            ComponentName("cn.nubia.security2", "cn.nubia.security2.activity.AutoStartManagerActivity"),
            ComponentName("cn.nubia.securitycenter", "cn.nubia.securitycenter.appmanager.AutoStartActivity"),
            ComponentName("com.zte.security", "com.zte.security.ui.AutoStartActivity"),
        )
        for (cn in candidates) {
            try {
                val i = Intent().apply {
                    component = cn
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (ctx.packageManager.resolveActivity(i, 0) != null) {
                    ctx.startActivity(i)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        if (launch(ctx, Intent(Settings.ACTION_APPLICATION_SETTINGS), listOf(appDetailsIntent(ctx)))) return true
        return false
    }

    /** Applique policy_control = immersive.status=* (SystemUI masque la barre d'état). Demande WRITE_SECURE_SETTINGS. */
    fun applyImmersive(ctx: Context): String {
        if (!hasWriteSecure(ctx)) return "Permission WRITE_SECURE_SETTINGS manquante : lance la commande adb affichée plus haut."
        return try {
            val ok = Settings.Global.putString(ctx.contentResolver, "policy_control", "immersive.status=*")
            if (ok) "Mode immersif appliqué : la barre d'état est masquée." else "Le système a refusé l'écriture du réglage."
        } catch (t: Throwable) {
            "Impossible d'appliquer le mode immersif : ${t.javaClass.simpleName}"
        }
    }

    /** Restaure la barre d'état normale (efface policy_control). */
    fun restoreStatusBar(ctx: Context): String {
        if (!hasWriteSecure(ctx)) return "Permission WRITE_SECURE_SETTINGS manquante : lance la commande adb affichée plus haut."
        return try {
            val ok = Settings.Global.putString(ctx.contentResolver, "policy_control", "")
            if (ok) "Barre d'état restaurée." else "Le système a refusé l'écriture du réglage."
        } catch (t: Throwable) {
            "Impossible de restaurer la barre d'état : ${t.javaClass.simpleName}"
        }
    }

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java)
        (m.invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    fun deviceInfo(ctx: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out.add("Modèle" to "${Build.MANUFACTURER} ${Build.MODEL}")
        out.add("Android" to "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        out.add("Build.DISPLAY" to Build.DISPLAY)
        prop("ro.build.display.id")?.let { out.add("ro.build.display.id" to it) }
        prop("ro.build.version.incremental")?.let { out.add("ro.build.version.incremental" to it) }
        prop("ro.build.version.release")?.let { out.add("ro.build.version.release" to it) }
        prop("ro.build.version.sdk")?.let { out.add("ro.build.version.sdk" to it) }
        prop("ro.product.model")?.let { out.add("ro.product.model" to it) }
        prop("ro.build.fingerprint")?.let { out.add("ro.build.fingerprint" to it) }
        try {
            val dm = ctx.resources.displayMetrics
            out.add("Écran" to "${dm.widthPixels} × ${dm.heightPixels} px, ${dm.densityDpi} dpi")
        } catch (_: Throwable) {
        }
        return out
    }

    fun notificationSummaryCount(ctx: Context): Int = try {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm?.activeNotifications?.size ?: 0
    } catch (_: Throwable) {
        0
    }
}
