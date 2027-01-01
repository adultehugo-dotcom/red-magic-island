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
    // Live Activities (v1.4.0)
    RIDE("Course"),
    DELIVERY("Livraison"),
    SCORE("Score"),
    FLIGHT("Vol"),
    // Bannières système éphémères (v1.4.0)
    CHARGING("Charge"),
    RINGER("Sonnerie"),
    TRANSFER("Transfert"),
    ACCESSORY("Accessoire"),
    AUTH("Paiement"),
    BIOMETRIC("Biométrie"),
    // Indicateurs de confidentialité (v1.4.0)
    PRIVACY_MIC("Micro"),
    PRIVACY_CAMERA("Caméra"),
    PRIVACY_SCREEN("Enregistrement d'écran"),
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
    /** Badge de source / sortie audio (ex. « AirPods Pro », « WhatsApp », « Téléphone »). */
    val badge: String = "",
    /** Guidage de voie (navigation) : « Voie de gauche », « Voie du milieu », « Voie de droite ». */
    val lane: String = "",
    /** true = bannière système éphémère (charge, sonnerie, accessoire), retirée après quelques secondes. */
    val transient: Boolean = false,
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
        ActivityKind.TIMER, ActivityKind.CALL, ActivityKind.RECORDING, ActivityKind.PRIVACY_SCREEN ->
            formatDuration(timerMs(nowElapsed))
        ActivityKind.NAVIGATION, ActivityKind.HOTSPOT, ActivityKind.GENERIC, ActivityKind.RIDE,
        ActivityKind.DELIVERY, ActivityKind.SCORE, ActivityKind.FLIGHT, ActivityKind.CHARGING,
        ActivityKind.RINGER, ActivityKind.TRANSFER, ActivityKind.ACCESSORY, ActivityKind.AUTH,
        ActivityKind.BIOMETRIC, ActivityKind.PRIVACY_MIC, ActivityKind.PRIVACY_CAMERA -> compactText
        ActivityKind.MUSIC -> ""
    }

    /** L'activité demande-t-elle une animation continue (onde, anneau, pulsation, rotation) ? */
    fun animates(): Boolean = when (kind) {
        ActivityKind.MUSIC -> playing
        ActivityKind.RECORDING -> timerRunning
        ActivityKind.CALL -> timerRunning
        ActivityKind.PRIVACY_SCREEN, ActivityKind.PRIVACY_MIC -> timerRunning
        ActivityKind.CHARGING, ActivityKind.TRANSFER, ActivityKind.ACCESSORY -> true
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
    private val screenRecWords = listOf("enregistrement d'écran", "screen record", "enregistreur d'écran", "capture d'écran en cours")
    private val deliveryWords = listOf("livraison", "livreur", "colis", "commande en route", "votre commande", "en route vers vous", "delivery")
    private val rideWords = listOf("chauffeur", "vtc", "uber", "bolt ", "taxi", "driver", "votre course", "course arrive", "arrive dans")
    private val flightWords = listOf("embarquement", "boarding", "flight ", "vol ", "porte b", "gate ")
    private val scoreWords = listOf("score", "football", "ligue 1", "match en cours", "but de", "nba", "championnat", "premier league")
    private val transferWords = listOf("transfert", "partage en cours", "envoi de", "quick share", "nearby share", "airdrop")
    private val authWords = listOf("paiement", "nfc", "validé", "payé", "payment", "google pay")
    private val biometricWords = listOf("déverrouill", "empreinte", "reconnaissance du visage", "face id", "biometric")
    private val accessoryWords = listOf("écouteurs", "casque", "buds", "montre connect", "manette", "accessoire bluetooth")
    private val micWords = listOf("micro utilisé", "microphone utilisé", "micro actif", "microphone actif")
    private val cameraWords = listOf("caméra utilisée", "camera in use", "caméra active", "appareil photo utilisé")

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
            // Confidentialité (avant « enregistr » : « enregistrement d'écran » n'est pas un mémo vocal).
            screenRecWords.any { blob.contains(it) } -> ActivityKind.PRIVACY_SCREEN
            micWords.any { blob.contains(it) } -> ActivityKind.PRIVACY_MIC
            cameraWords.any { blob.contains(it) } -> ActivityKind.PRIVACY_CAMERA
            hasChronometer || cat == CAT_STOPWATCH || cat == CAT_ALARM -> ActivityKind.TIMER
            timerWords.any { blob.contains(it) } || pkg in clockPackages -> ActivityKind.TIMER
            recWords.any { blob.contains(it) || pkg.contains("recorder") || pkg.contains("soundrecorder") } -> ActivityKind.RECORDING
            hotspotWords.any { blob.contains(it) || pkg.contains("tether") } -> ActivityKind.HOTSPOT
            deliveryWords.any { blob.contains(it) } -> ActivityKind.DELIVERY
            rideWords.any { blob.contains(it) } -> ActivityKind.RIDE
            flightWords.any { blob.contains(it) } -> ActivityKind.FLIGHT
            scoreWords.any { blob.contains(it) } && Regex("\\b\\d{1,2}\\s*[-–:]\\s*\\d{1,2}\\b").containsMatchIn(blob) -> ActivityKind.SCORE
            transferWords.any { blob.contains(it) } -> ActivityKind.TRANSFER
            authWords.any { blob.contains(it) } -> ActivityKind.AUTH
            biometricWords.any { blob.contains(it) } -> ActivityKind.BIOMETRIC
            accessoryWords.any { blob.contains(it) } -> ActivityKind.ACCESSORY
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
        ActivityKind.RIDE -> 4
        ActivityKind.DELIVERY -> 5
        ActivityKind.FLIGHT -> 6
        ActivityKind.SCORE -> 7
        ActivityKind.RECORDING -> 8
        ActivityKind.HOTSPOT -> 9
        ActivityKind.PRIVACY_SCREEN -> 10
        ActivityKind.TRANSFER -> 11
        ActivityKind.AUTH -> 12
        ActivityKind.ACCESSORY -> 13
        ActivityKind.BIOMETRIC -> 14
        ActivityKind.GENERIC -> 15
        ActivityKind.CHARGING -> 16
        ActivityKind.RINGER -> 17
        ActivityKind.PRIVACY_MIC -> 18
        ActivityKind.PRIVACY_CAMERA -> 19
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

/** Heure d'arrivée (HH:mm) ou durée (« 12 min ») extraite d'un texte de navigation ; vide sinon. */
fun extractEta(vararg parts: String): String {
    val blob = parts.filter { it.isNotBlank() }.joinToString(" ")
    if (blob.isBlank()) return ""
    Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b").find(blob)?.let { m ->
        return "%02d:%s".format(m.groupValues[1].toInt(), m.groupValues[2])
    }
    Regex("(\\d+)\\s*(min|mn)\\b", RegexOption.IGNORE_CASE).find(blob)?.let { m ->
        return m.groupValues[1] + " min"
    }
    return ""
}

/** Direction de la manœuvre suivante : 0 = tout droit, 1 = à gauche, 2 = à droite, 3 = demi-tour. */
fun maneuverDirection(vararg parts: String): Int {
    val blob = parts.filter { it.isNotBlank() }.joinToString(" ").lowercase()
    return when {
        blob.contains("demi-tour") || blob.contains("u-turn") -> 3
        blob.contains("gauche") || blob.contains("left") -> 1
        blob.contains("droite") || blob.contains("right") -> 2
        else -> 0
    }
}

/** Index de voie (0 gauche, 1 milieu, 2 droite) à partir d'un libellé ; 1 par défaut. */
fun laneIndex(lane: String): Int {
    val l = lane.lowercase()
    return when {
        l.contains("gauche") || l.contains("left") -> 0
        l.contains("droite") || l.contains("right") -> 2
        else -> 1
    }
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
