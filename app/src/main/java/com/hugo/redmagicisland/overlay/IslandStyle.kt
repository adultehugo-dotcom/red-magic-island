package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import com.hugo.redmagicisland.R
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.RingerMode
import com.hugo.redmagicisland.core.StatusSnapshot

/** Palette et typographie d'un thème. Le corps est toujours noir profond, opaque ou presque. */
class IslandSpec(
    val theme: IslandTheme,
    val scale: Float,
    val rimDp: Float,
    val bodyColor: Int,
    val rimTop: Int,
    val rimMid: Int,
    val rimBottom: Int,
    val innerGlow: Int,
    val text: Int,
    val textSoft: Int,
    val accent: Int,
    val playBg: Int,
    val playInk: Int,
    val track: Int,
    val dotOn: Int,
    val dotOff: Int,
    val typeface: Typeface,
    val lightTypeface: Typeface,
    val refraction: Boolean,
    val sheen: Boolean,
    val grain: Float,
    val cardRadiusDp: Float,
)

fun specFor(theme: IslandTheme, scale: Float, rimDp: Float): IslandSpec {
    return when (theme) {
        // Noir profond opaque, liseré net, texte blanc pur : le rendu du Dynamic Island d'Apple.
        IslandTheme.APPLE_BLACK -> IslandSpec(
            theme = theme, scale = scale, rimDp = rimDp,
            bodyColor = 0xFF000000.toInt(),
            rimTop = 0x78FFFFFF.toInt(), rimMid = 0x1AFFFFFF, rimBottom = 0x3DFFFFFF,
            innerGlow = 0x12FFFFFF,
            text = 0xFFFFFFFF.toInt(), textSoft = 0xF2FFFFFF.toInt(), accent = 0xFFFFFFFF.toInt(),
            playBg = 0xFFFFFFFF.toInt(), playInk = 0xFF0A0A0C.toInt(), track = 0x47FFFFFF,
            dotOn = 0xFFFFFFFF.toInt(), dotOff = 0x59FFFFFF,
            typeface = Typeface.create("sans-serif", Typeface.BOLD),
            lightTypeface = Typeface.create("sans-serif", Typeface.NORMAL),
            refraction = false, sheen = false, grain = 0f, cardRadiusDp = 30f,
        )
        // Verre noir profond (opacité 96 %), réfraction de bord par AGSL, reflets discrets.
        IslandTheme.GLASS -> IslandSpec(
            theme = theme, scale = scale, rimDp = rimDp,
            bodyColor = 0xF505070C.toInt(),
            rimTop = 0xCCFFFFFF.toInt(), rimMid = 0x3DFFFFFF, rimBottom = 0x80FFFFFF.toInt(),
            innerGlow = 0x26BFE3FF,
            text = 0xFFFFFFFF.toInt(), textSoft = 0xF0FFFFFF.toInt(), accent = 0xFFFFFFFF.toInt(),
            playBg = 0xFFFFFFFF.toInt(), playInk = 0xFF080B12.toInt(), track = 0x4DFFFFFF,
            dotOn = 0xFFFFFFFF.toInt(), dotOff = 0x66FFFFFF,
            typeface = Typeface.create("sans-serif", Typeface.BOLD),
            lightTypeface = Typeface.create("sans-serif-light", Typeface.NORMAL),
            refraction = true, sheen = true, grain = 0.5f, cardRadiusDp = 32f,
        )
        // Corps noir, bord et accents colorés cyan/violet, textes blancs à fort contraste.
        IslandTheme.NEON -> IslandSpec(
            theme = theme, scale = scale, rimDp = rimDp,
            bodyColor = 0xFF000000.toInt(),
            rimTop = 0xFF00E5FF.toInt(), rimMid = 0xFF7C4DFF.toInt(), rimBottom = 0xFFB388FF.toInt(),
            innerGlow = 0x3300E5FF,
            text = 0xFFFFFFFF.toInt(), textSoft = 0xF2FFFFFF.toInt(), accent = 0xFF00E5FF.toInt(),
            playBg = 0xFF00E5FF.toInt(), playInk = 0xFF001014.toInt(), track = 0x59B388FF,
            dotOn = 0xFF00E5FF.toInt(), dotOff = 0x66B388FF,
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD),
            lightTypeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL),
            refraction = false, sheen = false, grain = 0f, cardRadiusDp = 28f,
        )
    }
}

/** Tronque proprement avec une ellipse « … » (jamais de coupure sèche au milieu d'un mot). */
fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
    if (text.isEmpty() || maxWidth <= 0f) return ""
    if (paint.measureText(text) <= maxWidth) return text
    val ell = "…"
    val ellW = paint.measureText(ell)
    if (ellW > maxWidth) return ""
    var lo = 0
    var hi = text.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (paint.measureText(text.substring(0, mid).trimEnd()) + ellW <= maxWidth) lo = mid else hi = mid - 1
    }
    val cut = text.substring(0, lo).trimEnd()
    return if (cut.isEmpty()) ell else cut + ell
}

/**
 * Peinture de la rangée d'informations (heure, fréquence, notifications, batterie, signal, wifi,
 * vitesse, mode son, alarme, Bluetooth). Utilisée par le masque/bande en haut ET par l'île étirée
 * « barre d'état ». Les éléments s'adaptent à la place disponible sans jamais se chevaucher.
 */
class StatusRowPainter(
    private val ctx: Context,
    val spec: IslandSpec,
) {
    val density: Float = ctx.resources.displayMetrics.density
    fun dp(v: Float): Float = v * density
    fun sdp(v: Float): Float = v * density * spec.scale

    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface
        textSize = dp(13.5f * spec.scale)
        color = spec.text
        textAlign = Paint.Align.LEFT
        fontFeatureSettings = "tnum"
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface
        textSize = dp(10.5f * spec.scale)
        color = spec.text
        textAlign = Paint.Align.LEFT
        fontFeatureSettings = "tnum"
    }
    private val tinyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface
        textSize = dp(9.5f * spec.scale)
        color = spec.text
        textAlign = Paint.Align.LEFT
        fontFeatureSettings = "tnum"
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val iconCache = HashMap<Int, Drawable>()
    private val tmp = RectF()
    private val accentFilter: ColorFilter = PorterDuffColorFilter(spec.accent, PorterDuff.Mode.SRC_IN)

    fun titlePaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface; textSize = dp(15f * spec.scale); color = spec.text; textAlign = Paint.Align.LEFT
    }
    fun artistPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.lightTypeface; textSize = dp(12.5f * spec.scale); color = spec.textSoft; textAlign = Paint.Align.LEFT
    }
    fun bodyPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.lightTypeface; textSize = dp(12.5f * spec.scale); color = spec.textSoft; textAlign = Paint.Align.LEFT
    }
    fun appPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface; textSize = dp(10f * spec.scale); color = spec.textSoft; textAlign = Paint.Align.LEFT
    }
    fun chipPaint(): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = spec.typeface; textSize = dp(11f * spec.scale); color = spec.text; textAlign = Paint.Align.LEFT
    }

    fun drawText(c: Canvas, text: String, x: Float, baselineY: Float, p: Paint, alpha: Int) {
        val old = p.alpha
        p.alpha = alpha.coerceIn(0, 255)
        c.drawText(text, x, baselineY, p)
        p.alpha = old
    }

    private fun baseline(p: Paint, cy: Float): Float = cy - (p.descent() + p.ascent()) / 2f

    /**
     * Rangée complète. Partie gauche dans [leftX]..[leftLimitX], partie droite dans
     * [rightStartX]..[rightX] : dans la bande, l'île occupe le centre et chaque côté dispose de
     * sa propre largeur ; dans l'île étirée, les deux moitiés se partagent la largeur.
     * [dotsMode] : notifications en points (arrangement « Priorité notifications »).
     */
    fun drawRow(
        c: Canvas,
        leftX: Float,
        leftLimitX: Float,
        rightStartX: Float,
        rightX: Float,
        cy: Float,
        snap: StatusSnapshot,
        notifications: List<ActiveNotification>,
        dotsMode: Boolean,
        alpha: Int,
    ) {
        val a = alpha.coerceIn(0, 255)
        if (a <= 2 || rightX - leftX < dp(12f)) return
        val gap = dp(6f * spec.scale)
        val glyphSize = dp(15f * spec.scale)
        val notifCount = if (notifications.isNotEmpty()) notifications.size else snap.notifGlyphs.size + snap.notifOverflow

        // ---------------------------------------------------------- gauche : heure, notifications, fréquence
        var x = leftX
        snap.time?.let { t ->
            if (x + timePaint.measureText(t) <= leftLimitX) {
                drawText(c, t, x, baseline(timePaint, cy), timePaint, a)
                x += timePaint.measureText(t) + gap
            }
        }
        if (notifCount > 0 && x < leftLimitX) {
            if (dotsMode) {
                val dot = dp(5f * spec.scale)
                val dgap = dp(4f * spec.scale)
                var remaining = leftLimitX - x
                val plusText = if (notifCount > 4) "+${notifCount - 4}" else ""
                val plusW = if (plusText.isNotEmpty()) tinyPaint.measureText(plusText) + dgap else 0f
                val maxDots = minOf(notifCount, 4)
                var drawn = 0
                while (drawn < maxDots) {
                    val need = dot + if (drawn == 0) 0f else dgap
                    val reserve = if (drawn == maxDots - 1) plusW else 0f
                    if (need + reserve > remaining + 0.01f) break
                    fill.shader = null
                    fill.color = Color.argb(a, Color.red(spec.dotOn), Color.green(spec.dotOn), Color.blue(spec.dotOn))
                    if (drawn > 0) fill.color = Color.argb((a * 0.55f).toInt(), Color.red(spec.dotOn), Color.green(spec.dotOn), Color.blue(spec.dotOn))
                    c.drawCircle(x + drawn * (dot + dgap) + dot / 2f, cy, dot / 2f, fill)
                    drawn++
                }
                x += if (drawn > 0) drawn * dot + (drawn - 1) * dgap else 0f
                remaining = leftLimitX - x
                val missing = notifCount - drawn
                if (missing > 0) {
                    val txt = "+$missing"
                    val tw = tinyPaint.measureText(txt)
                    if (tw + (if (drawn > 0) dgap else 0f) <= remaining + 0.01f) {
                        x += if (drawn > 0) dgap else 0f
                        drawText(c, txt, x, baseline(tinyPaint, cy), tinyPaint, (a * 0.9f).toInt())
                        x += tw
                    }
                }
                x += gap
            } else {
                val glyphs = snap.notifGlyphs
                var drawn = 0
                var overflow = snap.notifOverflow
                if (glyphs.isNotEmpty()) {
                    for (g in glyphs) {
                        val need = glyphSize + if (drawn > 0) dp(3f * spec.scale) else 0f
                        if (x + need > leftLimitX - dp(2f * spec.scale)) break
                        if (drawn > 0) x += dp(3f * spec.scale)
                        drawGlyph(c, g.drawable, x + glyphSize / 2f, cy, glyphSize, a)
                        x += glyphSize
                        drawn++
                    }
                    overflow += glyphs.size - drawn
                } else if (notifCount > 0) {
                    // Aucune icône chargeable : une cloche maison par notification, dans la limite de la place.
                    val maxIcons = minOf(notifCount, 3)
                    var left = maxIcons
                    while (left > 0) {
                        val need = glyphSize + if (drawn > 0) dp(3f * spec.scale) else 0f
                        if (x + need > leftLimitX - dp(2f * spec.scale)) break
                        if (drawn > 0) x += dp(3f * spec.scale)
                        drawOwnIcon(c, R.drawable.ic_bell, x + glyphSize / 2f, cy, glyphSize, a)
                        x += glyphSize
                        drawn++
                        left--
                    }
                    overflow = notifCount - drawn
                }
                val plus = if (overflow > 0) "+$overflow" else ""
                if (plus.isNotEmpty()) {
                    val tw = tinyPaint.measureText(plus)
                    if (x + tw + dp(4f * spec.scale) <= leftLimitX) {
                        x += dp(3f * spec.scale)
                        drawText(c, plus, x, baseline(tinyPaint, cy), tinyPaint, (a * 0.92f).toInt())
                        x += tw
                    }
                }
                x += gap
            }
        }
        snap.refreshRate?.let { rr ->
            val rw = smallPaint.measureText(rr)
            if (x + rw <= leftLimitX - dp(4f)) {
                drawText(c, rr, x, baseline(smallPaint, cy), smallPaint, (a * 0.86f).toInt())
                x += rw + gap
            }
        }

        // ---------------------------------------------------------- droite : batterie, signal, wifi, vitesse, son, alarme, bt
        val rightStart = maxOf(rightStartX, x + gap)
        val rightAvail = (rightX - rightStart).coerceAtLeast(0f)
        if (rightAvail < dp(10f)) return

        val batteryW = snap.batteryPercent?.let { pct ->
            timePaint.measureText(pct.toString()) + dp(3f * spec.scale) + dp(22f * spec.scale)
        } ?: 0f
        val speedW = snap.netSpeed?.let { smallPaint.measureText(it) } ?: 0f
        val ringerRes = snap.ringer?.let { mode ->
            when (mode) {
                RingerMode.VIBRATE -> R.drawable.ic_vibrate
                RingerMode.SILENT -> R.drawable.ic_silent
                RingerMode.NORMAL -> R.drawable.ic_volume
            }
        }
        val slots = ArrayList<RightSlot>(7)
        snap.batteryPercent?.let { pct ->
            val txt = pct.toString()
            val tw = timePaint.measureText(txt)
            val iconW = dp(22f * spec.scale)
            val iconH = dp(12f * spec.scale)
            slots.add(RightSlot("battery", 100, tw + dp(3f * spec.scale) + iconW) { sx ->
                drawText(c, txt, sx, baseline(timePaint, cy), timePaint, a)
                drawBattery(c, sx + tw + dp(3f * spec.scale), cy - iconH / 2f, iconW, iconH, pct, snap.charging, a)
            })
        }
        snap.signalBars?.let { bars ->
            slots.add(RightSlot("signal", 85, dp(18f * spec.scale)) { sx ->
                drawSignalBars(c, sx, cy, dp(18f * spec.scale), bars, a)
            })
        }
        if (snap.wifi) {
            slots.add(RightSlot("wifi", 75, dp(15f * spec.scale)) { sx ->
                drawOwnIcon(c, R.drawable.ic_wifi, sx + dp(7.5f * spec.scale), cy, dp(15f * spec.scale), a)
            })
        }
        snap.netSpeed?.let { speed ->
            slots.add(RightSlot("speed", 65, speedW) { sx ->
                drawText(c, speed, sx, baseline(smallPaint, cy), smallPaint, (a * 0.88f).toInt())
            })
        }
        ringerRes?.let { res ->
            slots.add(RightSlot("ringer", 50, dp(15f * spec.scale)) { sx ->
                drawOwnIcon(c, res, sx + dp(7.5f * spec.scale), cy, dp(15f * spec.scale), a)
            })
        }
        if (snap.alarm) {
            slots.add(RightSlot("alarm", 45, dp(15f * spec.scale)) { sx ->
                drawOwnIcon(c, R.drawable.ic_alarm, sx + dp(7.5f * spec.scale), cy, dp(15f * spec.scale), a)
            })
        }
        if (snap.bluetooth) {
            slots.add(RightSlot("bt", 40, dp(13f * spec.scale)) { sx ->
                drawOwnIcon(c, R.drawable.ic_bluetooth, sx + dp(6.5f * spec.scale), cy, dp(13f * spec.scale), a)
            })
        }
        if (slots.isEmpty()) return
        val chosen = chooseRight(slots, rightAvail, gap)
        var rx = rightX
        for (sl in slots) {
            if (sl.id !in chosen) continue
            rx -= sl.width
            if (rx < rightStart) break
            sl.draw(rx)
            rx -= gap
        }
    }

    private class RightSlot(val id: String, val priority: Int, val width: Float, val draw: (Float) -> Unit)

    /** Sélection par priorité (mêmes règles que LayoutPolicy.fitSlots, sans dépendre du module core). */
    private fun chooseRight(slots: List<RightSlot>, available: Float, gap: Float): Set<String> {
        val out = HashSet<String>()
        var used = 0f
        for (sl in slots.sortedWith(compareByDescending<RightSlot> { it.priority }.thenBy { it.width })) {
            val need = sl.width + if (out.isEmpty()) 0f else gap
            if (used + need <= available + 0.01f) {
                out.add(sl.id)
                used += need
            }
        }
        return out
    }

    fun drawBattery(c: Canvas, x: Float, y: Float, w: Float, h: Float, pct: Int, charging: Boolean, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        val oldColor = stroke.color
        val oldW = stroke.strokeWidth
        stroke.color = Color.argb(a, Color.red(spec.accent), Color.green(spec.accent), Color.blue(spec.accent))
        stroke.strokeWidth = dp(1.3f * spec.scale)
        tmp.set(x + dp(1f), y + dp(1f), x + w - dp(3f), y + h - dp(1f))
        val r = dp(2.5f * spec.scale)
        c.drawRoundRect(tmp, r, r, stroke)
        stroke.strokeWidth = dp(2f * spec.scale)
        c.drawLine(x + w - dp(1.6f), y + h * 0.32f, x + w - dp(1.6f), y + h * 0.68f, stroke)
        val fillW = ((tmp.width() - dp(3f * spec.scale)) * (pct.coerceIn(0, 100) / 100f)).coerceAtLeast(0f)
        if (fillW > 0.5f) {
            fill.shader = null
            fill.color = if (charging) Color.argb(a, 120, 255, 170)
            else Color.argb(a, Color.red(spec.accent), Color.green(spec.accent), Color.blue(spec.accent))
            tmp.set(tmp.left + dp(1.5f * spec.scale), tmp.top + dp(1.5f), tmp.left + dp(1.5f * spec.scale) + fillW, tmp.bottom - dp(1.5f))
            c.drawRoundRect(tmp, dp(1.2f * spec.scale), dp(1.2f * spec.scale), fill)
        }
        stroke.color = oldColor
        stroke.strokeWidth = oldW
    }

    fun drawSignalBars(c: Canvas, x: Float, cy: Float, w: Float, bars: Int, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        val n = 4
        val gap = dp(1.7f * spec.scale)
        val bw = (w - gap * (n - 1)) / n
        val maxH = dp(11f * spec.scale)
        fill.shader = null
        for (i in 0 until n) {
            val h = maxH * (0.34f + 0.66f * (i / (n - 1f)))
            val left = x + i * (bw + gap)
            fill.color = if (i < bars) Color.argb(a, Color.red(spec.accent), Color.green(spec.accent), Color.blue(spec.accent))
            else Color.argb((a * 0.28f).toInt(), Color.red(spec.accent), Color.green(spec.accent), Color.blue(spec.accent))
            tmp.set(left, cy + maxH / 2f - h, left + bw, cy + maxH / 2f)
            c.drawRoundRect(tmp, bw / 2.5f, bw / 2.5f, fill)
        }
    }

    fun drawGlyph(c: Canvas, glyph: Drawable?, cx: Float, cy: Float, size: Float, alpha: Int) {
        if (glyph == null) {
            drawOwnIcon(c, R.drawable.ic_bell, cx, cy, size, alpha)
            return
        }
        try {
            glyph.setBounds((cx - size / 2f).toInt(), (cy - size / 2f).toInt(), (cx + size / 2f).toInt(), (cy + size / 2f).toInt())
            glyph.alpha = alpha.coerceIn(0, 255)
            glyph.colorFilter = accentFilter
            glyph.draw(c)
        } catch (_: Throwable) {
        }
    }

    fun drawOwnIcon(c: Canvas, resId: Int, cx: Float, cy: Float, size: Float, alpha: Int) {
        val dr = iconCache.getOrPut(resId) { ContextCompat.getDrawable(ctx, resId) ?: return }
        dr.setBounds((cx - size / 2f).toInt(), (cy - size / 2f).toInt(), (cx + size / 2f).toInt(), (cy + size / 2f).toInt())
        dr.alpha = alpha.coerceIn(0, 255)
        dr.colorFilter = accentFilter
        dr.draw(c)
    }
}
