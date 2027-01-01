package com.hugo.redmagicisland.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.hugo.redmagicisland.core.Prefs

/** Relance l'île au démarrage du téléphone ou après une mise à jour de l'appli, si Hugo l'avait laissée activée. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            Prefs.init(context)
            val action = intent?.action ?: return
            if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
            if (!Prefs.islandEnabled) return
            // L'île peut s'afficher soit par le service d'accessibilité (au-dessus de la barre d'état),
            // soit par l'overlay classique (sous la barre d'état).
            val canShow = Settings.canDrawOverlays(context) || IslandAccessibilityService.isEnabledInSettings(context)
            if (!canShow) return
            IslandService.start(context)
        } catch (_: Throwable) {
            // FRAGILE-OS: Android 15+ peut bloquer un FGS lancé depuis BOOT_COMPLETED ; l'île sera relancée à l'ouverture de l'appli.
        }
    }
}
