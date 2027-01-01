package com.hugo.redmagicisland.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.hugo.redmagicisland.R
import kotlin.random.Random

/** Scénarios de démonstration pour tester toutes les activités sans attendre une vraie appli. */
enum class DemoScenario(val label: String) {
    MUSIC("Musique"),
    MUSIC_TIMER("Musique + minuteur"),
    TIMER("Minuteur"),
    NAVIGATION("Navigation"),
    CALL("Appel"),
    RECORDING("Enregistrement"),
    HOTSPOT("Partage de connexion"),
    NOTES("Note tierce"),
    // v1.4.0 : Live Activities, bannières système et indicateurs de confidentialité.
    RIDE("Course VTC"),
    DELIVERY("Livraison"),
    SCORE("Score en direct"),
    FLIGHT("Vol"),
    CHARGING("Charge"),
    RINGER("Sonnerie"),
    TRANSFER("Transfert"),
    ACCESSORY("Accessoire Bluetooth"),
    AUTH("Paiement NFC"),
    BIOMETRIC("Déverrouillage biométrique"),
    PRIVACY_MIC("Micro utilisé"),
    PRIVACY_CAMERA("Caméra utilisée"),
    SCREEN_RECORD("Enregistrement d'écran"),
}

/** Données fictives du mode démo : elles reproduisent la barre d'état de Hugo (capture du 31.12). */
object DemoData {
    val scenarios: List<DemoScenario> = DemoScenario.values().toList()
    @Volatile var scenario: DemoScenario = DemoScenario.MUSIC
    @Volatile private var demoStartElapsed: Long = SystemClock.elapsedRealtime()
    @Volatile private var timerPaused: Boolean = false
    @Volatile private var timerFrozenMs: Long = -1L
    @Volatile private var timerEnded: Boolean = false
    @Volatile private var callEnded: Boolean = false
    @Volatile private var recordingEnded: Boolean = false
    @Volatile private var screenRecEnded: Boolean = false
    private const val TIMER_TOTAL_MS = 1_500_000L
    const val TIME = "22:48"
    const val REFRESH = "144Hz"
    const val SPEED = "83.4 KB/s"
    const val BATTERY = 23
    const val GAIN = 83.4 * 1024.0

    private const val TITLE = "Rebel Yell"
    private const val ARTIST = "Billy Idol"

    // Notifications de démo : la première simule une arrivée (auto-étirement de l'île).
    private val BASE_NOTIFS = listOf(
        Triple("Messages", "Tu viens ce soir ? J'ai réservé pour 20 h, dis-moi si tu es là.", 0xFF34C759.toInt()),
        Triple("Gmail", "Facture de janvier — ton abonnement RedMagic Cloud a été renouvelé.", 0xFFEA4335.toInt()),
        Triple("Agenda", "Réunion 14 h — point projet salle 2, dans 25 minutes.", 0xFF0A84FF.toInt()),
    )
    private val EXTRA_NOTIFS = listOf(
        Triple("Messages", "Hugo : la nouvelle version de l'île est prête à tester.", 0xFF34C759.toInt()),
        Triple("Spotify", "Nouveautés de la semaine : ta playlist est prête.", 0xFF1DB954.toInt()),
    )
    private var extraCount = 0

    @Volatile var demoPlaying: Boolean = true
    @Volatile var demoPositionBaseMs: Long = 42_000L
    @Volatile var demoPositionSetAt: Long = SystemClock.elapsedRealtime()

    @Volatile private var coverCache: Bitmap? = null
    @Volatile private var notifCache: List<ActiveNotification>? = null

    fun reset() {
        demoPlaying = true
        demoPositionBaseMs = 42_000L
        demoPositionSetAt = SystemClock.elapsedRealtime()
        extraCount = 0
        notifCache = null
        scenario = DemoScenario.MUSIC
        demoStartElapsed = SystemClock.elapsedRealtime()
        timerPaused = false
        timerFrozenMs = -1L
        timerEnded = false
        callEnded = false
        recordingEnded = false
        screenRecEnded = false
    }

    fun selectScenario(s: DemoScenario) {
        scenario = s
        demoStartElapsed = SystemClock.elapsedRealtime()
        timerPaused = false
        timerFrozenMs = -1L
        timerEnded = false
        callEnded = false
        recordingEnded = false
        screenRecEnded = false
    }

    /** Action sur une carte de démo (Pause/Arrêter/Raccrocher) : met à jour l'état simulé. */
    fun performAction(a: LiveActivity, actionIndex: Int) {
        val title = a.actions.getOrNull(actionIndex)?.title?.lowercase().orEmpty()
        when (a.kind) {
            ActivityKind.TIMER -> {
                if (title.contains("arrêt") || title.contains("stop") || title.contains("termin")) {
                    timerEnded = true
                } else if (title.contains("pause") || title.contains("reprendre") || title.contains("play")) {
                    val now = SystemClock.elapsedRealtime()
                    if (!timerPaused) {
                        timerFrozenMs = (demoStartElapsed + TIMER_TOTAL_MS - now).coerceAtLeast(0L)
                        timerPaused = true
                    } else {
                        demoStartElapsed = now - (TIMER_TOTAL_MS - timerFrozenMs.coerceAtLeast(0L))
                        timerPaused = false
                        timerFrozenMs = -1L
                    }
                }
            }
            ActivityKind.CALL -> if (title.contains("raccroch") || title.contains("end") || title.contains("hang")) callEnded = true
            ActivityKind.RECORDING -> if (title.contains("arrêt") || title.contains("stop")) recordingEnded = true
            ActivityKind.PRIVACY_SCREEN -> if (title.contains("arrêt") || title.contains("stop")) screenRecEnded = true
            else -> {}
        }
    }

    /** Activités simulées pour l'île (musique, minuteur, navigation, appel, enregistrement, partage, note). */
    fun activities(ctx: Context): List<LiveActivity> {
        val now = SystemClock.elapsedRealtime()
        val out = ArrayList<LiveActivity>()
        val needMusic = scenario == DemoScenario.MUSIC || scenario == DemoScenario.MUSIC_TIMER
        val needTimer = scenario == DemoScenario.MUSIC_TIMER || scenario == DemoScenario.TIMER
        if (needMusic) {
            val m = media(ctx)
            out.add(
                LiveActivity(
                    id = "demo:music",
                    kind = ActivityKind.MUSIC,
                    appLabel = "Musique",
                    packageName = "demo",
                    title = m.title,
                    subtitle = m.artist,
                    text = m.artist,
                    art = m.art,
                    playing = m.playing,
                    canPrev = true,
                    canNext = true,
                    durationMs = m.durationMs,
                    positionBaseMs = m.positionBaseMs,
                    positionSetAt = m.positionSetAt,
                    badge = "AirPods Pro",
                    startWallMs = 1_700_000_000_000L,
                )
            )
        }
        if (needTimer && !timerEnded) {
            val end = demoStartElapsed + TIMER_TOTAL_MS
            out.add(
                LiveActivity(
                    id = "demo:timer",
                    kind = ActivityKind.TIMER,
                    appLabel = "Horloge",
                    packageName = "demo",
                    title = "Minuteur",
                    subtitle = "Fin à 15:32",
                    timerCountDown = true,
                    timerEndElapsedMs = end,
                    timerRunning = !timerPaused,
                    frozenRemainingMs = if (timerPaused) timerFrozenMs else -1L,
                    compactText = formatDuration(if (timerPaused) timerFrozenMs else (end - now).coerceAtLeast(0L)),
                    progress = if (timerPaused) (timerFrozenMs / TIMER_TOTAL_MS.toFloat()).coerceIn(0f, 1f)
                        else ((end - now).coerceAtLeast(0L) / TIMER_TOTAL_MS.toFloat()).coerceIn(0f, 1f),
                    actions = listOf(
                        ActivityAction(if (timerPaused) "Reprendre" else "Pause"),
                        ActivityAction("Arrêter"),
                    ),
                    startWallMs = 1_700_000_001_000L,
                )
            )
        }
        when (scenario) {
            DemoScenario.NAVIGATION -> out.add(
                LiveActivity(
                    id = "demo:nav",
                    kind = ActivityKind.NAVIGATION,
                    appLabel = "Maps",
                    packageName = "demo",
                    title = "Rte du Chalet-Vieux",
                    subtitle = "Tournez à droite dans 210 m",
                    text = "Puis 1,2 km · arrivée 14:32",
                    compactText = "210 m",
                    progress = 0.42f,
                    lane = "Voie de droite",
                    startWallMs = 1_700_000_002_000L,
                )
            )
            DemoScenario.CALL -> if (!callEnded) out.add(
                LiveActivity(
                    id = "demo:call",
                    kind = ActivityKind.CALL,
                    appLabel = "Téléphone",
                    packageName = "demo",
                    title = "Léa Martin",
                    subtitle = "Appel en cours",
                    timerCountDown = false,
                    timerEndElapsedMs = demoStartElapsed,
                    timerRunning = true,
                    badge = "Téléphone",
                    actions = listOf(ActivityAction("Muet"), ActivityAction("Haut-parleur"), ActivityAction("Raccrocher")),
                    startWallMs = 1_700_000_003_000L,
                )
            )
            DemoScenario.RECORDING -> if (!recordingEnded) out.add(
                LiveActivity(
                    id = "demo:rec",
                    kind = ActivityKind.RECORDING,
                    appLabel = "Enregistreur",
                    packageName = "demo",
                    title = "Enregistrement vocal",
                    text = "Mémo vocal",
                    timerCountDown = false,
                    timerEndElapsedMs = demoStartElapsed,
                    timerRunning = true,
                    actions = listOf(ActivityAction("Arrêter")),
                    startWallMs = 1_700_000_004_000L,
                )
            )
            DemoScenario.HOTSPOT -> out.add(
                LiveActivity(
                    id = "demo:hotspot",
                    kind = ActivityKind.HOTSPOT,
                    appLabel = "Paramètres",
                    packageName = "demo",
                    title = "Partage de connexion",
                    subtitle = "2 appareils connectés",
                    text = "2 appareils connectés",
                    compactText = "2",
                    startWallMs = 1_700_000_005_000L,
                )
            )
            DemoScenario.NOTES -> out.add(
                LiveActivity(
                    id = "demo:note",
                    kind = ActivityKind.GENERIC,
                    appLabel = "Notes",
                    packageName = "demo",
                    title = "Liste de courses",
                    subtitle = "3 articles",
                    text = "Acheter du pain, du café et des fruits",
                    compactText = "3",
                    actions = listOf(ActivityAction("Suivant"), ActivityAction("Fermer")),
                    startWallMs = 1_700_000_006_000L,
                )
            )
            else -> newScenarioActivity(ctx, scenario, now, "demo")?.let { a ->
                if (a.kind != ActivityKind.PRIVACY_SCREEN || !screenRecEnded) out.add(a)
            }
        }
        return out
    }

    /**
     * Modèles d'activités v1.4.0 : Live Activities (course, livraison, score, vol), bannières
     * système (charge, sonnerie, transfert, accessoire, paiement, biométrie) et confidentialité
     * (micro, caméra, enregistrement d'écran). Aucune image sous copyright : tout est dessiné.
     */
    private fun newScenarioActivity(ctx: Context, s: DemoScenario, now: Long, prefix: String): LiveActivity? {
        val base = 1_700_000_010_000L
        return when (s) {
            DemoScenario.RIDE -> LiveActivity(
                id = "$prefix:ride", kind = ActivityKind.RIDE, appLabel = "VTC", packageName = "demo",
                title = "Chauffeur à 3 min", subtitle = "Toyota Prius · AB-123-CD", text = "Arrivée à 22:51 · 2,4 km",
                compactText = "3 min", progress = 0.62f, badge = "VTC", glyph = null, startWallMs = base + 1,
            )
            DemoScenario.DELIVERY -> LiveActivity(
                id = "$prefix:delivery", kind = ActivityKind.DELIVERY, appLabel = "Livraison", packageName = "demo",
                title = "Commande en route", subtitle = "Le livreur est à 3 arrêts", text = "Arrivée estimée 22:56",
                compactText = "8 min", progress = 0.45f, badge = "Suivi", startWallMs = base + 2,
            )
            DemoScenario.SCORE -> LiveActivity(
                id = "$prefix:score", kind = ActivityKind.SCORE, appLabel = "Sport", packageName = "demo",
                title = "PSG – OM", subtitle = "Ligue 1 · 67e", text = "But de Paris ! 2 – 1",
                compactText = "2 – 1", badge = "Ligue 1", startWallMs = base + 3,
            )
            DemoScenario.FLIGHT -> LiveActivity(
                id = "$prefix:flight", kind = ActivityKind.FLIGHT, appLabel = "Vol", packageName = "demo",
                title = "AF 1234 · CDG → NCE", subtitle = "À l'heure · Embarquement porte B12",
                text = "Décollage 14:35 · Porte B12", compactText = "B12", progress = 0.35f, badge = "Air France",
                startWallMs = base + 4,
            )
            DemoScenario.CHARGING -> LiveActivity(
                id = "$prefix:charging", kind = ActivityKind.CHARGING, appLabel = "Batterie", packageName = "demo",
                title = "En charge", subtitle = "Charge rapide 65 W", text = "23 %", compactText = "23 %",
                progress = 0.23f, startWallMs = base + 5,
            )
            DemoScenario.RINGER -> LiveActivity(
                id = "$prefix:ringer", kind = ActivityKind.RINGER, appLabel = "Son", packageName = "demo",
                title = "Silencieux", subtitle = "Sonnerie coupée", text = "Appels et alertes en vibreur",
                compactText = "Silencieux", startWallMs = base + 6,
            )
            DemoScenario.TRANSFER -> LiveActivity(
                id = "$prefix:transfer", kind = ActivityKind.TRANSFER, appLabel = "Partage", packageName = "demo",
                title = "Transfert vers Hugo", subtitle = "12 photos · 3,2 Mo/s", text = "45 %",
                compactText = "45 %", progress = 0.45f, startWallMs = base + 7,
            )
            DemoScenario.ACCESSORY -> LiveActivity(
                id = "$prefix:accessory", kind = ActivityKind.ACCESSORY, appLabel = "Bluetooth", packageName = "demo",
                title = "Pixel Buds Pro", subtitle = "Connectés · Audio sans fil", text = "Batterie 78 %",
                compactText = "78 %", progress = 0.78f, startWallMs = base + 8,
            )
            DemoScenario.AUTH -> LiveActivity(
                id = "$prefix:auth", kind = ActivityKind.AUTH, appLabel = "Paiement", packageName = "demo",
                title = "Paiement validé", subtitle = "Carte · 12,50 €", text = "NFC · Terminal TPE-04",
                compactText = "OK", startWallMs = base + 9,
            )
            DemoScenario.BIOMETRIC -> LiveActivity(
                id = "$prefix:biometric", kind = ActivityKind.BIOMETRIC, appLabel = "Sécurité", packageName = "demo",
                title = "Déverrouillé", subtitle = "Reconnaissance du visage", text = "Écran déverrouillé",
                compactText = "OK", startWallMs = base + 10,
            )
            DemoScenario.PRIVACY_MIC -> LiveActivity(
                id = "$prefix:mic", kind = ActivityKind.PRIVACY_MIC, appLabel = "Micro", packageName = "demo",
                title = "Micro utilisé", subtitle = "Enregistreur vocal", text = "Le micro est actif",
                compactText = "Micro", timerCountDown = false, timerEndElapsedMs = now - 42_000L, timerRunning = true,
                startWallMs = base + 11,
            )
            DemoScenario.PRIVACY_CAMERA -> LiveActivity(
                id = "$prefix:camera", kind = ActivityKind.PRIVACY_CAMERA, appLabel = "Caméra", packageName = "demo",
                title = "Caméra utilisée", subtitle = "Appareil photo", text = "La caméra est active",
                compactText = "Caméra", timerCountDown = false, timerEndElapsedMs = now - 18_000L, timerRunning = true,
                startWallMs = base + 12,
            )
            DemoScenario.SCREEN_RECORD -> LiveActivity(
                id = "$prefix:screenrec", kind = ActivityKind.PRIVACY_SCREEN, appLabel = "Écran", packageName = "demo",
                title = "Enregistrement d'écran", subtitle = "Capture en cours", text = "Résolution 1216 × 2688",
                compactText = "REC", timerCountDown = false, timerEndElapsedMs = now - 75_000L, timerRunning = true,
                actions = listOf(ActivityAction("Arrêter")), startWallMs = base + 13,
            )
            else -> null
        }
    }

    /** Ajoute une notification de démo en tête et renvoie la nouvelle liste. */
    fun addDemoNotification(ctx: Context): List<ActiveNotification> {
        extraCount++
        val extra = EXTRA_NOTIFS[(extraCount - 1) % EXTRA_NOTIFS.size]
        val existing = notifications(ctx)
        val key = "demo:extra$extraCount"
        val added = ActiveNotification(
            key = key,
            packageName = "demo",
            appLabel = extra.first,
            title = extra.first,
            text = extra.second,
            smallIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_bell),
            badgeLetter = extra.first.take(1),
            badgeColor = extra.third,
            actions = listOf(NotifAction("Ouvrir"), NotifAction("Marquer lu")),
            whenMs = SystemClock.elapsedRealtime(),
            ongoing = false,
        )
        val list = listOf(added) + existing
        notifCache = list
        return list
    }

    fun notifications(ctx: Context): List<ActiveNotification> {
        notifCache?.let { return it }
        val icons = listOf(R.drawable.ic_bell, R.drawable.ic_bell, R.drawable.ic_alarm)
        val list = BASE_NOTIFS.mapIndexed { i, (app, text, color) ->
            ActiveNotification(
                key = "demo:$i",
                packageName = "demo",
                appLabel = app,
                title = when (i) {
                    0 -> "Léa"
                    1 -> "Facture de janvier"
                    else -> "Réunion 14 h"
                },
                text = text,
                smallIcon = ContextCompat.getDrawable(ctx, icons[i % icons.size]),
                badgeLetter = app.take(1),
                badgeColor = color,
                actions = if (i == 0) listOf(NotifAction("Répondre"), NotifAction("Ouvrir")) else emptyList(),
                whenMs = 1_700_000_000_000L - i * 60_000L,
                ongoing = false,
            )
        }
        notifCache = list
        return list
    }

    /** Activités d'aperçu (Réglages / Accueil), sans toucher au scénario réel du mode démo. */
    fun previewActivities(ctx: Context, s: DemoScenario): List<LiveActivity> {
        val now = SystemClock.elapsedRealtime()
        val out = ArrayList<LiveActivity>()
        fun musicAct(): LiveActivity {
            val m = media(ctx)
            return LiveActivity(
                id = "preview:music", kind = ActivityKind.MUSIC, appLabel = "Musique", packageName = "demo",
                title = m.title, subtitle = m.artist, text = m.artist, art = m.art, playing = m.playing,
                canPrev = true, canNext = true, durationMs = m.durationMs, positionBaseMs = m.positionBaseMs,
                positionSetAt = m.positionSetAt, badge = "AirPods Pro", startWallMs = 1_700_000_000_000L,
            )
        }
        fun timerAct(): LiveActivity {
            val remaining = 1_499_000L
            return LiveActivity(
                id = "preview:timer", kind = ActivityKind.TIMER, appLabel = "Horloge", packageName = "demo",
                title = "Minuteur", subtitle = "Fin à 15:32", timerCountDown = true,
                timerEndElapsedMs = now + remaining, timerRunning = true, compactText = formatDuration(remaining),
                progress = 0.72f,
                actions = listOf(ActivityAction("Pause"), ActivityAction("Arrêter")), startWallMs = 1_700_000_001_000L,
            )
        }
        when (s) {
            DemoScenario.MUSIC -> out.add(musicAct())
            DemoScenario.MUSIC_TIMER -> { out.add(musicAct()); out.add(timerAct()) }
            DemoScenario.TIMER -> out.add(timerAct())
            DemoScenario.NAVIGATION -> out.add(
                LiveActivity(
                    id = "preview:nav", kind = ActivityKind.NAVIGATION, appLabel = "Maps", packageName = "demo",
                    title = "Rte du Chalet-Vieux", subtitle = "Tournez à droite dans 210 m", text = "Puis 1,2 km · arrivée 14:32",
                    compactText = "210 m", progress = 0.42f, lane = "Voie de droite",
                    startWallMs = 1_700_000_002_000L,
                )
            )
            DemoScenario.CALL -> out.add(
                LiveActivity(
                    id = "preview:call", kind = ActivityKind.CALL, appLabel = "Téléphone", packageName = "demo",
                    title = "Léa Martin", subtitle = "Appel en cours", timerCountDown = false,
                    timerEndElapsedMs = now - 83_000L, timerRunning = true, badge = "Téléphone",
                    actions = listOf(ActivityAction("Muet"), ActivityAction("Haut-parleur"), ActivityAction("Raccrocher")),
                    startWallMs = 1_700_000_003_000L,
                )
            )
            DemoScenario.RECORDING -> out.add(
                LiveActivity(
                    id = "preview:rec", kind = ActivityKind.RECORDING, appLabel = "Enregistreur", packageName = "demo",
                    title = "Enregistrement vocal", text = "Mémo vocal", timerCountDown = false,
                    timerEndElapsedMs = now - 12_000L, timerRunning = true,
                    actions = listOf(ActivityAction("Arrêter")), startWallMs = 1_700_000_004_000L,
                )
            )
            DemoScenario.HOTSPOT -> out.add(
                LiveActivity(
                    id = "preview:hotspot", kind = ActivityKind.HOTSPOT, appLabel = "Paramètres", packageName = "demo",
                    title = "Partage de connexion", subtitle = "2 appareils connectés", text = "2 appareils connectés",
                    compactText = "2", startWallMs = 1_700_000_005_000L,
                )
            )
            DemoScenario.NOTES -> out.add(
                LiveActivity(
                    id = "preview:note", kind = ActivityKind.GENERIC, appLabel = "Notes", packageName = "demo",
                    title = "Liste de courses", subtitle = "3 articles", text = "Acheter du pain, du café et des fruits",
                    compactText = "3", actions = listOf(ActivityAction("Suivant"), ActivityAction("Fermer")),
                    startWallMs = 1_700_000_006_000L,
                )
            )
            else -> newScenarioActivity(ctx, s, now, "preview")?.let { out.add(it) }
        }
        return out
    }

    fun snapshot(ctx: Context): StatusSnapshot {
        val list = notifications(ctx)
        val glyphs = list.take(3).map { NotifGlyph(it.key, it.smallIcon) }
        return StatusSnapshot(
            time = TIME,
            refreshRate = REFRESH,
            notifGlyphs = glyphs,
            notifOverflow = (list.size - 3).coerceAtLeast(0),
            bluetooth = true,
            alarm = true,
            ringer = RingerMode.VIBRATE,
            netSpeed = SPEED,
            wifi = true,
            signalBars = 3,
            batteryPercent = BATTERY,
            charging = false,
        )
    }

    /** Pochette de démo dessinée par code (aucune image sous copyright, aucun binaire dans l'APK). */
    fun coverArt(): Bitmap {
        coverCache?.let { return it }
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = size.toFloat()
        // Fond noir + éclat de lumière rouge/orange
        c.drawColor(Color.BLACK)
        p.shader = RadialGradient(
            s * 0.50f, s * 0.46f, s * 0.66f,
            intArrayOf(0xFFFFF0B0.toInt(), 0xFFFF7A1F.toInt(), 0xFFB0180A.toInt(), 0xFF1A0505.toInt(), 0xFF000000.toInt()),
            floatArrayOf(0f, 0.22f, 0.48f, 0.82f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
        // Rayons
        p.shader = null
        val ray = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30FFE2A0 }
        for (i in 0 until 22) {
            c.save()
            c.rotate(i * (360f / 22f) + 7f, s * 0.5f, s * 0.46f)
            val path = Path()
            path.moveTo(s * 0.5f - 5f, s * 0.46f)
            path.lineTo(s * 0.5f + 5f, s * 0.46f)
            path.lineTo(s * 0.5f + 16f, -s * 0.1f)
            path.lineTo(s * 0.5f - 16f, -s * 0.1f)
            path.close()
            c.drawPath(path, ray)
            c.restore()
        }
        // Silhouette de guitare électrique
        val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF090404.toInt() }
        c.save()
        c.rotate(18f, s * 0.5f, s * 0.56f)
        c.drawCircle(s * 0.46f, s * 0.64f, s * 0.135f, g)
        c.drawCircle(s * 0.55f, s * 0.52f, s * 0.105f, g)
        c.drawRect(s * 0.515f, s * 0.10f, s * 0.555f, s * 0.52f, g)
        c.drawRect(s * 0.495f, s * 0.06f, s * 0.575f, s * 0.115f, g)
        c.restore()
        // Vignette
        p.shader = RadialGradient(
            s * 0.5f, s * 0.5f, s * 0.72f,
            intArrayOf(0x00000000, 0x00000000, 0xCC000000.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
        // Grain
        val rnd = Random(1248)
        val grain = Paint().apply { strokeWidth = 1f }
        for (i in 0 until 900) {
            grain.color = if (rnd.nextBoolean()) 0x14FFFFFF else 0x18000000
            grain.alpha = if (grain.color and 0x00FFFFFF == 0x00FFFFFF) 18 else 26
            val x = rnd.nextFloat() * s
            val y = rnd.nextFloat() * s
            c.drawPoint(x, y, grain)
        }
        // Reflet diagonal
        p.shader = LinearGradient(0f, 0f, s, s, intArrayOf(0x22FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x14FFFFFF), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, p)
        coverCache = bmp
        return bmp
    }

    fun media(ctx: Context): MediaState {
        val art = coverArt()
        return MediaState(
            active = true,
            playing = demoPlaying,
            title = TITLE,
            artist = ARTIST,
            art = art,
            durationMs = 275_000L,
            positionBaseMs = demoPositionBaseMs,
            positionSetAt = demoPositionSetAt,
            canPrev = true,
            canNext = true,
            packageName = "demo",
        )
    }

    fun command(cmd: String, seekFraction: Float?) {
        val now = SystemClock.elapsedRealtime()
        val posNow = if (demoPlaying) demoPositionBaseMs + (now - demoPositionSetAt) else demoPositionBaseMs
        when (cmd) {
            "PLAY_PAUSE" -> {
                demoPlaying = !demoPlaying
                demoPositionBaseMs = posNow.coerceIn(0L, 275_000L)
                demoPositionSetAt = now
            }
            "NEXT", "PREV" -> {
                demoPositionBaseMs = 0L
                demoPositionSetAt = now
            }
            "SEEK" -> if (seekFraction != null) {
                demoPositionBaseMs = (seekFraction.coerceIn(0f, 1f) * 275_000L).toLong()
                demoPositionSetAt = now
            }
        }
    }
}
