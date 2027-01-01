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

/** Données fictives du mode démo : elles reproduisent la barre d'état de Hugo (capture du 31.12). */
object DemoData {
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
