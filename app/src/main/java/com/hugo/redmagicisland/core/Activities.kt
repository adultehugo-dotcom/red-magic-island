package com.hugo.redmagicisland.core

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.SystemClock

/** Type d'activité en cours affichée dans l'île (équivalent Android des « Live Activities »). */
enum class ActivityKind(val label: String) {
    MUSIC("Musique"),
    TIMER("Minuteur"),
    NAVIGATION("Navigation"),
    CALL("Appel"),
    RECORDING("Enregistrement"),
    HOTSPOT("Partage de connexion"),
    GENERIC("Activité"),
}

/** Action discrète d'une activité (bouton fourni par la notification d'origine). */
data class ActivityAction(
    val title: String,
    val pendingIntent: PendingIntent? = null,
)

/**
 * Activité en cours affichée dans l'île, comme une Live Activity d'iOS :
 * identité (appli, icône, pochette), présentation compacte (icône à gauche, info vivante à droite),
 * présentation minimale (cercle détaché) et carte élargie avec contrôles.
 */
data class LiveActivity(
    val id: String,
    val kind: ActivityKind = ActivityKind.GENERIC,
    val appLabel: String = "",
    val packageName: String = "",
    val title: String = "",
    val subtitle: String = "",
    val text: String = "",
    /** Texte court pour le cercle minimal (ex. « 12 min », « 2-1 »). Vide = glyphe seul. */
    val compactText: String = "",
    val glyph: Drawable? = null,
    val art: Bitmap? = null,
    val accent: Int = 0,
    // --- musique
    val playing: Boolean = false,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    val durationMs: Long = 0L,
    val positionBaseMs: Long = 0L,
    val positionSetAt: Long = 0L,
    // --- minuteur / chrono / appel / enregistrement
    /** true = compte à rebours vers [timerEndElapsedMs] ; false = chrono depuis [timerEndElapsedMs]. */
    val timerCountDown: Boolean = false,
    /** Pour un compte à rebours : instant de fin (elapsedRealtime). Pour un chrono : instant de départ. */
    val timerEndElapsedMs: Long = 0L,
    val timerRunning: Boolean = true,
    /** Si non null, instant de fin figé quand le minuteur est en pause (elapsedRealtime). */
    val frozenRemainingMs: Long = -1L,
    // --- générique / navigation
    val progress: Float? = null,
    val contentIntent: PendingIntent? = null,
    val actions: List<ActivityAction> = emptyList(),
    val startWallMs: Long = 0L,
    /** Clé de la notification source (StatusBarNotification.key) pour la mise en sourdine ; vide pour un média. */
    val sourceKey: String = "",
) {
    fun mediaProgress(nowElapsed: Long = SystemClock.elapsedRealtime()): Float {
        if (durationMs <= 0L) return 0f
        val p = if (playing) positionBaseMs + (nowElapsed - positionSetAt) else positionBaseMs
        return (p.coerceIn(0L, durationMs).toFloat() / durationMs)
    }

    fun mediaElapsedMs(nowElapsed: Long = SystemClock.elapsedRealtime()): Long {
        if (durationMs <= 0L) return 0L
        val p = if (playing) positionBaseMs + (nowElapsed - positionSetAt) else positionBaseMs
        return p.coerceIn(0L, durationMs)
    }

    /** Millisecondes restantes (minuteur) ou écoulées (chrono, appel, enregistrement). */
    fun timerMs(nowElapsed: Long = SystemClock.elapsedRealtime()): Long {
        if (timerCountDown) {
            if (!timerRunning && frozenRemainingMs >= 0L) return frozenRemainingMs.coerceAtLeast(0L)
            return (timerEndElapsedMs - nowElapsed).coerceAtLeast(0L)
        }
        if (!timerRunning && frozenRemainingMs >= 0L) return frozenRemainingMs.coerceAtLeast(0L)
        return (nowElapsed - timerEndElapsedMs).coerceAtLeast(0L)
    }

    /** Texte vivant de la présentation compacte (droite de la pilule). */
    fun trailingText(nowElapsed: Long = SystemClock.elapsedRealtime()): String = when (kind) {
        ActivityKind.TIMER, ActivityKind.CALL, ActivityKind.RECORDING -> formatDuration(timerMs(nowElapsed))
        ActivityKind.NAVIGATION, ActivityKind.HOTSPOT, ActivityKind.GENERIC -> compactText
        ActivityKind.MUSIC -> ""
    }

    /** L'activité demande-t-elle une animation continue (onde de musique / enregistrement) ? */
    fun animates(): Boolean = when (kind) {
        ActivityKind.MUSIC -> playing
        ActivityKind.RECORDING -> timerRunning
        else -> false
    }
}

/** Format mm:ss (ou h:mm:ss au-delà d'une heure). */
fun formatDuration(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** Texte court « 12 min » / « 45 s » pour une durée restante. */
fun formatEta(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    return when {
        totalSec >= 3600L -> "%dh%02d".format(totalSec / 3600L, (totalSec % 3600L) / 60L)
        totalSec >= 60L -> "${totalSec / 60L} min"
        else -> "${totalSec.coerceAtLeast(1L)} s"
    }
}

/**
 * Classification pure d'une notification permanente en type d'activité.
 * Aucune dépendance Android : testable en JUnit.
 */
object ActivityClassifier {
    const val CAT_CALL = "android.intent.category.CALL"
    const val CAT_NAVIGATION = "android.intent.category.NAVIGATION"
    const val CAT_STOPWATCH = "android.intent.category.STOPWATCH"
    const val CAT_ALARM = "android.intent.category.ALARM"
    const val CAT_PROGRESS = "android.intent.category.PROGRESS"
    const val CAT_SERVICE = "android.intent.category.SERVICE"
    const val CAT_TRANSPORT = "android.intent.category.TRANSPORT"
    const val CAT_WORKOUT = "android.intent.category.WORKOUT"

    private val clockPackages = setOf(
        "com.google.android.deskclock", "com.android.deskclock", "com.android.deskclock2",
        "com.sec.android.app.clockpackage", "com.coloros.alarmclock", "com.oneplus.clock",
    )
    private val mapsWords = listOf("navigation", "itinéraire", "guidage", "maps", "waze")
    private val recWords = listOf("enregistr", "dictaphone", "voice memo", "voice recorder", "magnétophone")
    private val hotspotWords = listOf("partage de connexion", "hotspot", "tether", "point d'accès", "personal hotspot")
    private val timerWords = listOf("minuteur", "chrono", "timer", "stopwatch", "compte à rebours")

    fun kindFor(
        category: String?,
        packageName: String,
        appLabel: String,
        title: String,
        text: String,
        hasChronometer: Boolean,
        hasProgress: Boolean,
    ): ActivityKind {
        val cat = category.orEmpty()
        val label = appLabel.lowercase()
        val blob = "$title $text $label".lowercase()
        val pkg = packageName.lowercase()
        return when {
            cat == CAT_CALL -> ActivityKind.CALL
            pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui") -> ActivityKind.CALL
            cat == CAT_NAVIGATION -> ActivityKind.NAVIGATION
            mapsWords.any { blob.contains(it) || pkg.contains(it) } && cat != CAT_TRANSPORT -> ActivityKind.NAVIGATION
            hasChronometer || cat == CAT_STOPWATCH || cat == CAT_ALARM -> ActivityKind.TIMER
            timerWords.any { blob.contains(it) } || pkg in clockPackages -> ActivityKind.TIMER
            recWords.any { blob.contains(it) || pkg.contains("recorder") || pkg.contains("soundrecorder") } -> ActivityKind.RECORDING
            hotspotWords.any { blob.contains(it) || pkg.contains("tether") } -> ActivityKind.HOTSPOT
            hasProgress -> ActivityKind.GENERIC
            else -> ActivityKind.GENERIC
        }
    }

    /** Ordre d'affichage : appels et navigation d'abord, puis médias, minuteur, enregistrement, reste. */
    fun priority(kind: ActivityKind): Int = when (kind) {
        ActivityKind.CALL -> 0
        ActivityKind.NAVIGATION -> 1
        ActivityKind.MUSIC -> 2
        ActivityKind.TIMER -> 3
        ActivityKind.RECORDING -> 4
        ActivityKind.HOTSPOT -> 5
        ActivityKind.GENERIC -> 6
    }

    fun order(list: List<LiveActivity>): List<LiveActivity> =
        list.sortedWith(compareBy<LiveActivity> { priority(it.kind) }.thenByDescending { it.startWallMs })

    /**
     * Une notification permanente ne devient une activité que si elle porte une information vivante :
     * chrono, minuteur, progression, appel, navigation, enregistrement, partage, alarme, sport…
     * Une notification permanente « publicitaire » (ex. playlist recommandée d'une appli de musique)
     * n'est PAS une activité : elle ne doit jamais remplacer l'activité média dans la pilule.
     */
    fun isLiveOngoing(
        category: String?,
        kind: ActivityKind,
        hasChronometer: Boolean,
        hasProgress: Boolean,
    ): Boolean {
        if (hasChronometer || hasProgress) return true
        val cat = category.orEmpty()
        if (cat == CAT_CALL || cat == CAT_NAVIGATION || cat == CAT_STOPWATCH || cat == CAT_ALARM ||
            cat == CAT_PROGRESS || cat == CAT_WORKOUT
        ) return true
        return kind != ActivityKind.GENERIC
    }
}

/**
 * Distance ou durée extraite d'une notification de navigation (ex. « 210 m », « 1,2 km », « 12 min »).
 * Renvoie une chaîne vide si rien de fiable n'est trouvé : l'île n'invente jamais « GPS ».
 */
fun extractNavCompact(vararg parts: String): String {
    val blob = parts.filter { it.isNotBlank() }.joinToString(" ")
    if (blob.isBlank()) return ""
    Regex("(\\d+(?:[.,]\\d+)?)\\s*(km|m)\\b", RegexOption.IGNORE_CASE).find(blob)?.let { m ->
        return m.groupValues[1] + " " + m.groupValues[2].lowercase()
    }
    Regex("(\\d+)\\s*(min|mn)\\b", RegexOption.IGNORE_CASE).find(blob)?.let { m ->
        return m.groupValues[1] + " min"
    }
    Regex("\\b(\\d+)\\s*min(?:ute)?s?\\b", RegexOption.IGNORE_CASE).find(blob)?.let { m ->
        return m.groupValues[1] + " min"
    }
    return ""
}

/**
 * Fusion pure des activités (testable JUnit) :
 * - un média (session) est affiché une seule fois ;
 * - aucune activité de notification de la même appli que le média (Spotify ne doit jamais
 *   apparaître deux fois : session + notification permanente) ;
 * - une seule activité par appli et par type (Maps ne doit pas produire deux cartes GPS) ;
 * - les applis bloquées dans Réglages sont ignorées.
 */
object ActivityMerge {
    fun merge(media: LiveActivity?, notifs: List<LiveActivity>, blocked: Set<String> = emptySet()): List<LiveActivity> {
        val out = ArrayList<LiveActivity>()
        val mediaPkgs = HashSet<String>()
        if (media != null && (media.packageName.isBlank() || media.packageName !in blocked)) {
            out.add(media)
            if (media.packageName.isNotBlank()) mediaPkgs.add(media.packageName)
        }
        val seen = HashSet<String>()
        for (a in notifs) {
            if (a.packageName.isNotBlank() && (a.packageName in blocked || a.packageName in mediaPkgs)) continue
            val key = if (a.packageName.isNotBlank()) "${a.packageName}|${a.kind}" else a.id
            if (!seen.add(key)) continue
            out.add(a)
        }
        return ActivityClassifier.order(out)
    }
}
