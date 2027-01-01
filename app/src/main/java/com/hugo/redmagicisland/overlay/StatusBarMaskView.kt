package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.StatusSnapshot

/**
 * Masque de la barre d'état : vue NOIRE OPAQUE (#000000) de la taille exacte de la barre réelle
 * (hauteur lue, ex. 107 px sur RedMagic 11 Pro ; toute la largeur ; y = 0). AUCUN trou : rien de
 * la vraie barre d'état ne reste visible derrière, autour, ni à travers l'île.
 *
 * Il porte aussi la « bande » de l'île : heure, fréquence et notifications à gauche, batterie,
 * signal, Wi-Fi, vitesse réseau, mode son, alarme, Bluetooth à droite. Ces icônes sont dessinées
 * par l'appli (une seule rangée à l'écran, la sienne) et s'adaptent à la place laissée libre par
 * l'île : chaque côté reçoit [availSidePx] px. Quand l'île s'étire presque toute la largeur,
 * [availSidePx] tombe à quelques pixels et la bande ne dessine plus que des points, ou rien.
 */
class StatusBarMaskView(context: Context) : View(context) {

    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { if (field != v) { field = v; invalidate() } }

    var notifications: List<ActiveNotification> = emptyList()
        set(v) { if (field != v) { field = v; invalidate() } }

    var theme: IslandTheme = IslandTheme.APPLE_BLACK
        set(v) { if (field != v) { field = v; rebuild(); invalidate() } }

    var sizeScale: Float = 1f
        set(v) { if (field != v) { field = v; rebuild(); invalidate() } }

    var rimThicknessDp: Float = 1.1f
        set(v) { if (field != v) { field = v; rebuild(); invalidate() } }

    /** Arrangement courant : « Priorité notifications » dessine les notifications en points. */
    var arrangement: IslandArrangement = IslandArrangement.INTEGRATED_BAR
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Largeur libre de chaque côté de l'île, en pixels (0 = rien à dessiner). */
    var availSidePx: Float = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Mode aperçu (maquette des réglages) : la bande est dessinée sur un fond transparent au lieu de noir. */
    var previewTransparent: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val bgPaint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
    private var painter: StatusRowPainter = StatusRowPainter(context, specFor(theme, sizeScale, rimThicknessDp))

    private fun rebuild() {
        painter = StatusRowPainter(context, specFor(theme, sizeScale, rimThicknessDp))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Bande noire opaque #000000 sur toute la surface : masque intégral de la vraie barre d'état.
        if (!previewTransparent) canvas.drawRect(0f, 0f, w, h, bgPaint)
        val avail = availSidePx.coerceAtMost(w / 2f - painter.dp(4f))
        if (avail < painter.dp(8f)) return
        val pad = painter.dp(10f)
        val dotsMode = arrangement == IslandArrangement.NOTIFICATION_FIRST
        painter.drawRow(
            c = canvas,
            leftX = pad,
            leftLimitX = pad + avail,
            rightStartX = w - pad - avail,
            rightX = w - pad,
            cy = h / 2f,
            snap = snapshot,
            notifications = notifications,
            dotsMode = dotsMode,
            alpha = 255,
        )
    }
}
