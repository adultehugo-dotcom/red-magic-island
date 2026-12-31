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

    @Volatile var demoPlaying: Boolean = true
    @Volatile var demoPositionBaseMs: Long = 42_000L
    @Volatile var demoPositionSetAt: Long = SystemClock.elapsedRealtime()

    @Volatile private var coverCache: Bitmap? = null

    fun reset() {
        demoPlaying = true
        demoPositionBaseMs = 42_000L
        demoPositionSetAt = SystemClock.elapsedRealtime()
    }

    fun snapshot(ctx: Context): StatusSnapshot {
        val glyphs = listOf(
            NotifGlyph("demo_bell", ContextCompat.getDrawable(ctx, R.drawable.ic_bell)),
            NotifGlyph("demo_music", ContextCompat.getDrawable(ctx, R.drawable.ic_music)),
            NotifGlyph("demo_alarm", ContextCompat.getDrawable(ctx, R.drawable.ic_alarm)),
        )
        return StatusSnapshot(
            time = TIME,
            refreshRate = REFRESH,
            notifGlyphs = glyphs,
            notifOverflow = 0,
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
        c.drawColor(Color.BLACK)
        p.shader = RadialGradient(
            s * 0.50f, s * 0.46f, s * 0.66f,
            intArrayOf(0xFFFFF0B0.toInt(), 0xFFFF7A1F.toInt(), 0xFFB0180A.toInt(), 0xFF1A0505.toInt(), 0xFF000000.toInt()),
            floatArrayOf(0f, 0.22f, 0.48f, 0.82f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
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
        val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF090404.toInt() }
        c.save()
        c.rotate(18f, s * 0.5f, s * 0.56f)
        c.drawCircle(s * 0.46f, s * 0.64f, s * 0.135f, g)
        c.drawCircle(s * 0.55f, s * 0.52f, s * 0.105f, g)
        c.drawRect(s * 0.515f, s * 0.10f, s * 0.555f, s * 0.52f, g)
        c.drawRect(s * 0.495f, s * 0.06f, s * 0.575f, s * 0.115f, g)
        c.restore()
        p.shader = RadialGradient(
            s * 0.5f, s * 0.5f, s * 0.72f,
            intArrayOf(0x00000000, 0x00000000, 0xCC000000.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
        val rnd = Random(1248)
        val grain = Paint().apply { strokeWidth = 1f }
        for (i in 0 until 900) {
            grain.color = if (rnd.nextBoolean()) 0x14FFFFFF else 0x18000000
            grain.alpha = if (grain.color and 0x00FFFFFF == 0x00FFFFFF) 18 else 26
            val x = rnd.nextFloat() * s
            val y = rnd.nextFloat() * s
            c.drawPoint(x, y, grain)
        }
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
