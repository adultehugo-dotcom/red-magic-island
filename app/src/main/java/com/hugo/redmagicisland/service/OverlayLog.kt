package com.hugo.redmagicisland.service

import android.util.Log
import android.view.WindowManager

/**
 * Journal interne (logcat) des étapes d'affichage : addView, updateViewLayout, removeView,
 * avec le type de fenêtre et le WindowManager utilisé.
 * Filtre : `adb logcat -s RedMagicIsland`
 */
object OverlayLog {
    const val TAG = "RedMagicIsland"

    fun i(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun w(message: String, t: Throwable? = null) {
        try {
            if (t != null) Log.w(TAG, message, t) else Log.w(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun e(message: String, t: Throwable? = null) {
        try {
            if (t != null) Log.e(TAG, message, t) else Log.e(TAG, message)
        } catch (_: Throwable) {
        }
    }

    /** Désigne précisément une instance de WindowManager (classe + identité). */
    fun wmLabel(wm: WindowManager?): String {
        if (wm == null) return "wm=null"
        return "wm=${wm.javaClass.name}@${Integer.toHexString(System.identityHashCode(wm))}"
    }

    fun typeName(type: Int): String = when (type) {
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY -> "TYPE_ACCESSIBILITY_OVERLAY"
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY -> "TYPE_APPLICATION_OVERLAY"
        else -> "TYPE_INCONNU"
    }
}
