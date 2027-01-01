package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Masque noir posé au-dessus de la vraie barre d'état RedMagic (fenêtre
 * TYPE_ACCESSIBILITY_OVERLAY, FLAG_NOT_TOUCHABLE). Il recouvre la barre d'état et ses icônes
 * pour que l'île repliée soit seule visible en haut, tout en laissant un trou transparent
 * (hole) exactement sous la fenêtre de l'île : le verre et le flou d'arrière-plan voient donc
 * toujours le contenu réel de l'appli en dessous, pas le masque.
 */
class StatusBarMaskView(context: Context) : View(context) {

    var hole: RectF? = null
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        val h = hole
        if (h == null || h.width() <= 0f || h.height() <= 0f) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            return
        }
        canvas.save()
        // Tout peindre sauf le rectangle de l'île (clipOutRect : API 26+, minSdk 31).
        canvas.clipOutRect(h)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        canvas.restore()
    }
}
