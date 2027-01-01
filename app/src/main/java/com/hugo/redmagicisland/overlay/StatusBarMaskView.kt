package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.StatusSnapshot

/**
 * Masque de barre d'état du mode optionnel « Barre noire intégrée ».
 *
 * Vue NOIRE OPAQUE (#000000) de la hauteur exacte de la barre réelle (ex. 107 px sur RedMagic 11 Pro)
 * et de toute la largeur : la vraie rangée système est entièrement recouverte. La rangée dessinée
 * imite l'iPhone de la vidéo : heure à gauche, signal + Wi-Fi + batterie à droite, rien d'autre
 * (plus de 144 Hz, de débit réseau, de cloches ni de vitesse).
 *
 * En mode par défaut « Île iPhone », cette vue n'est PAS ajoutée : la zone autour de la pilule
 * reste transparente et montre l'appli en dessous.
 */
class StatusBarMaskView(context: Context) : View(context) {

    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { if (field != v) { field = v; invalidate() } }
    var notifications: List<ActiveNotification> = emptyList()
        set(v) { field = v }
    var theme: IslandTheme = IslandTheme.APPLE_BLACK
        set(v) { if (field != v) { field = v; invalidate() } }
    var sizeScale: Float = 1f
        set(v) { field = v }
    var rimThicknessDp: Float = 1.1f
        set(v) { field = v }
    var arrangement: IslandArrangement = IslandArrangement.INTEGRATED_BAR
        set(v) { field = v }
    var availSidePx: Float = 0f
        set(v) { field = v }
    var previewTransparent: Boolean = false
        set(v) { field = v }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * d
    private val bgPaint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.LEFT
    }
    private val batteryRect = RectF()
    private val tmpPath = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (!previewTransparent) canvas.drawRect(0f, 0f, w, h, bgPaint)
        val cy = h / 2f
        val accent = when (theme) {
            IslandTheme.NEON -> 0xFF00E5FF.toInt()
            else -> Color.WHITE
        }
        val ink = if (theme == IslandTheme.NEON) accent else Color.WHITE
        text.color = ink
        text.textSize = dp(14f * sizeScale)

        // Heure à gauche, comme sur iPhone.
        val t = snapshot.time ?: ""
        if (t.isNotBlank()) {
            val tx = dp(18f * sizeScale)
            canvas.drawText(t, tx, cy - (text.descent() + text.ascent()) / 2f, text)
        }

        // À droite : signal, Wi-Fi, batterie.
        var x = w - dp(16f * sizeScale)
        val batW = dp(25f * sizeScale)
        val batH = dp(12.5f * sizeScale)
        val batLeft = x - batW
        batteryRect.set(batLeft, cy - batH / 2f, x, cy + batH / 2f)
        stroke.color = ink
        stroke.strokeWidth = dp(1.3f)
        canvas.drawRoundRect(batteryRect, dp(3.5f), dp(3.5f), stroke)
        fill.color = ink
        val capW = dp(2f * sizeScale)
        val capTop = cy - dp(3.5f * sizeScale)
        val capBottom = cy + dp(3.5f * sizeScale)
        val capLeft = x + dp(1f)
        batteryRect.set(capLeft, capTop, capLeft + capW, capBottom)
        canvas.drawRoundRect(batteryRect, dp(1f), dp(1f), fill)
        val pct = (snapshot.batteryPercent ?: 0).coerceIn(0, 100)
        val innerPad = dp(2.2f)
        val fillW = ((batW - 2f * innerPad) * pct / 100f).coerceAtLeast(if (pct > 0) dp(2f) else 0f)
        batteryRect.set(batLeft + innerPad, cy - batH / 2f + innerPad, batLeft + innerPad + fillW, cy + batH / 2f - innerPad)
        fill.color = if (pct <= 20 && !snapshot.charging) 0xFFFF453A.toInt() else ink
        canvas.drawRoundRect(batteryRect, dp(1.8f), dp(1.8f), fill)
        x = batLeft - dp(8f * sizeScale)

        // Wi-Fi
        if (snapshot.wifi) {
            val r = dp(9f * sizeScale)
            val wcx = x - r
            stroke.color = ink
            stroke.strokeWidth = dp(1.7f)
            for ((k, rr) in listOf(1f to r, 0.66f to r, 0.33f to r)) {
                val rad = rr
                tmpPath.reset()
                tmpPath.addArc(wcx - rad, cy - rad * 0.15f - dp(1f), wcx + rad, cy + rad * 1.85f - dp(1f), -135f, 90f)
                canvas.drawPath(tmpPath, stroke)
            }
            fill.color = ink
            canvas.drawCircle(wcx, cy + dp(4.5f * sizeScale), dp(1.6f * sizeScale), fill)
            x = wcx - r - dp(9f * sizeScale)
        }

        // Signal cellulaire (4 barres)
        val bars = snapshot.signalBars
        if (bars != null) {
            val barW = dp(2.8f * sizeScale)
            val gap = dp(1.8f * sizeScale)
            val maxH = dp(13f * sizeScale)
            val active = bars.coerceIn(0, 4)
            for (i in 0 until 4) {
                val hh = maxH * (2.6f + i * 1.4f) / 6.8f
                val bx = x - (4 - i) * (barW + gap) + gap
                fill.color = if (i < active) ink else Color.argb(90, Color.red(ink), Color.green(ink), Color.blue(ink))
                batteryRect.set(bx, cy + maxH / 2f - hh, bx + barW, cy + maxH / 2f)
                canvas.drawRoundRect(batteryRect, dp(1f), dp(1f), fill)
            }
        }
    }
}
