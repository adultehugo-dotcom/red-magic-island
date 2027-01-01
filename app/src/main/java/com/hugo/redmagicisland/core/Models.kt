package com.hugo.redmagicisland.core

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.SystemClock

/** Mode son du téléphone (AudioManager.ringerMode). */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** Icône de barre d'état d'une notification active. */
data class NotifGlyph(val key: String, val drawable: Drawable?)

/** Action d'une notification (bouton « Répondre », « Ouvrir »…), exécutée par PendingIntent. */
data class NotifAction(val title: String, val pendingIntent: android.app.PendingIntent? = null)

/** Notification active complète, affichée par la carte notification de l'île. */
data class ActiveNotification(
    val key: String,
    val packageName: String = "",
    val appLabel: String = "",
    val title: String = "",
    val text: String = "",
    val smallIcon: Drawable? = null,
    /** Lettre d'appli de secours quand aucune icône n'est disponible (mode démo, icône illisible). */
    val badgeLetter: String = "",
    val badgeColor: Int = 0xFF2C6BED.toInt(),
    val actions: List<NotifAction> = emptyList(),
    val whenMs: Long = 0L,
    val ongoing: Boolean = false,
    /** Intent d'ouverture de la notification (appui sur le corps de la carte notification). */
    val contentIntent: android.app.PendingIntent? = null,
)

/** Tout ce que l'île étirée « barre d'état » affiche. Un champ null = module indisponible, on ne dessine rien. */
data class StatusSnapshot(
    val time: String? = null,
    val refreshRate: String? = null,
    val notifGlyphs: List<NotifGlyph> = emptyList(),
    val notifOverflow: Int = 0,
    val bluetooth: Boolean = false,
    val alarm: Boolean = false,
    val ringer: RingerMode? = null,
    val netSpeed: String? = null,
    val wifi: Boolean = false,
    val signalBars: Int? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
)

/** État du lecteur média actif (MediaSession). */
data class MediaState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val art: Bitmap? = null,
    val durationMs: Long = 0L,
    val positionBaseMs: Long = 0L,
    val positionSetAt: Long = 0L,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    val packageName: String = "",
) {
    fun positionMs(now: Long = SystemClock.elapsedRealtime()): Long {
        if (durationMs <= 0L) return 0L
        val p = if (playing) positionBaseMs + (now - positionSetAt) else positionBaseMs
        return p.coerceIn(0L, durationMs)
    }

    fun progress(now: Long = SystemClock.elapsedRealtime()): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs(now).toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

/** Résultat d'un module : soit une valeur, soit une erreur lisible. Jamais d'exception qui remonte. */
sealed class ModuleState<out T> {
    data class Ok<T>(val value: T, val display: String) : ModuleState<T>()
    data class Ko(val error: String) : ModuleState<Nothing>()
}

/** Niveau d'affichage d'une ligne de diagnostic (v1.3.0 : plus de KO rouge pour un mode non utilisé). */
enum class DiagStatus(val label: String) {
    OK("OK"),
    FAIL("KO"),
    INFO("Info"),
    NOT_USED("Non utilisé"),
    UNVERIFIED("Non vérifiable"),
}

/** Ligne du diagnostic. */
data class ModuleDiag(
    val id: String,
    val label: String,
    val ok: Boolean,
    val value: String,
    val critical: Boolean,
    val checkedAt: Long = System.currentTimeMillis(),
    val status: DiagStatus = if (ok) DiagStatus.OK else if (critical) DiagStatus.FAIL else DiagStatus.INFO,
)

/** Preuve réelle d'affichage de l'île (pas seulement « wm.addView n'a pas planté »). */
data class DisplayProof(
    val windowType: String = "aucune",
    val accessibilityConnected: Boolean = false,
    val attached: Boolean = false,
    val shown: Boolean = false,
    val windowVisibility: Int = -1,
    val size: String = "",
    val topY: Int = 0,
    val statusBarHeight: Int = 0,
    val screenW: Int = 0,
    val screenH: Int = 0,
    val lastError: String? = null,
    val policyControl: String = "",
    val statusBarVisible: Boolean? = null,
    val statusBarSource: String = "",
    val islandLayer: Int? = null,
    val statusBarLayer: Int? = null,
    val aboveStatusBar: Boolean? = null,
    val placement: String = "aucune fenêtre",
    /** true seulement si la vue existe, est attachée, visible (isShown) et windowVisibility VISIBLE. */
    val windowLive: Boolean = false,
    /** Liste brute des fenêtres lues par le service d'accessibilité (types, titres, bornes, couches). */
    val probeRaw: String = "",
    /** true = le service d'accessibilité voit une fenêtre d'île ('RedMagicIsland') sur l'écran. */
    val probeIslandSeen: Boolean = false,
    /** Raison + pile d'appels du dernier retrait de fenêtre en échec (null = aucun). */
    val lastRemoveError: String? = null,
    /** Couche de la fenêtre du masque de barre d'état lue par le service d'accessibilité. */
    val maskLayer: Int? = null,
    /** true seulement si le masque est une fenêtre listée AU-DESSUS de la barre d'état réelle (couche > barre). */
    val maskAboveStatusBar: Boolean? = null,
    /** Verdict « une seule rangée d'icônes » : vrai seulement si le masque opaque est vérifié au-dessus. */
    val singleIconRow: String = "non vérifié",
    /** true = applis en plein écran détectée (barre d'état absente + fenêtre plein écran) au dernier contrôle. */
    val fullscreenDetected: Boolean = false,
) {
    private fun ouiNon(b: Boolean): String = if (b) "oui" else "non"

    /** Lignes prêtes pour la carte « Preuve d'affichage » du Diagnostic. */
    fun lines(): List<Pair<String, String>> = listOf(
        "Type de fenêtre" to windowType,
        "Service d'accessibilité" to if (accessibilityConnected) "connecté" else "non connecté",
        "Fenêtre attachée (isAttachedToWindow)" to ouiNon(attached),
        "Visible (isShown)" to ouiNon(shown),
        "windowVisibility" to when (windowVisibility) {
            0 -> "VISIBLE (0)"
            4 -> "INVISIBLE (4)"
            8 -> "GONE (8)"
            else -> "inconnu ($windowVisibility)"
        },
        "Taille / position" to size.ifEmpty { "—" },
        "Écran / barre d'état" to "${screenW}×${screenH} px, barre ${statusBarHeight}px, topY ${topY}px",
        "Dernière erreur addView" to (lastError ?: "aucune"),
        "Fenêtre d'île vue (accessibilité)" to if (probeIslandSeen) "OUI (couche ${islandLayer ?: "?"})" else "non",
        "Dernier échec de retrait" to (lastRemoveError ?: "aucun"),
        "Bande d'état + île (couche)" to when {
            maskLayer != null && statusBarLayer != null ->
                "couche $maskLayer ${if (maskLayer > statusBarLayer) ">" else "≤"} barre $statusBarLayer" +
                    (if (maskLayer > statusBarLayer) " (au-dessus)" else " (ÉCHEC : sous la barre)")
            maskLayer != null -> "couche $maskLayer (barre d'état non listée : non vérifiable ici)"
            else -> "non listé par l'accessibilité : non vérifiable ici"
        },
        "Une seule rangée d'icônes" to singleIconRow,
        "Plein écran détecté" to if (fullscreenDetected) "oui (île masquée automatiquement si l'option est active)" else "non",
        "policy_control brut" to policyControl.ifEmpty { "(vide)" },
        "Barre d'état réellement visible" to when (statusBarVisible) {
            true -> "OUI"
            false -> "NON"
            null -> "inconnue"
        } + (if (statusBarSource.isNotBlank()) " — $statusBarSource" else ""),
        "Couches (accessibilité)" to "île ${islandLayer?.toString() ?: "?"} / barre d'état ${statusBarLayer?.toString() ?: "?"}",
        "Au-dessus de la barre d'état" to when (aboveStatusBar) {
            true -> "OUI"
            false -> "NON"
            null -> "non vérifié"
        },
        "Fenêtres vues (accessibilité)" to probeRaw.ifEmpty { "—" },
        "Placement retenu" to placement,
    )
}

/** Ordre des vues de l'île. */
enum class IslandState { COLLAPSED, STATUS, MEDIA, NOTIFICATION }

enum class StatusMode { COVER, IMMERSIVE }
