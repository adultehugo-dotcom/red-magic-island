package com.hugo.redmagicisland.core

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * Couleur dominante d'une pochette d'album (v1.4.0), utilisée pour teinter l'onde sonore de la
 * pilule repliée. Histogramme par teinte, pondéré par saturation × luminosité : on ignore le noir,
 * le blanc et les gris, puis on éclaircit la teinte retenue pour qu'elle reste lisible sur le noir
 * OLED. Retourne blanc si la pochette est absente ou neutre (jamais de rond gris).
 */
fun dominantArtColor(bitmap: Bitmap?): Int {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return 0xFFFFFFFF.toInt()
    return try {
        val w = min(bitmap.width, 24)
        val h = min(bitmap.height, 24)
        val scaled = if (bitmap.width == w && bitmap.height == h) bitmap else Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()
        val sumR = FloatArray(12)
        val sumG = FloatArray(12)
        val sumB = FloatArray(12)
        val weight = FloatArray(12)
        val hsv = FloatArray(3)
        for (c in px) {
            if (Color.alpha(c) < 128) continue
            Color.colorToHSV(c, hsv)
            if (hsv[2] < 0.18f || hsv[1] < 0.22f) continue
            val b = ((hsv[0] / 360f) * 12f).toInt().coerceIn(0, 11)
            val wt = hsv[1] * hsv[2]
            sumR[b] += Color.red(c) * wt
            sumG[b] += Color.green(c) * wt
            sumB[b] += Color.blue(c) * wt
            weight[b] += wt
        }
        var best = -1
        var bestWeight = 0f
        for (i in 0 until 12) {
            if (weight[i] > bestWeight) {
                bestWeight = weight[i]
                best = i
            }
        }
        if (best < 0 || bestWeight <= 0f) return 0xFFFFFFFF.toInt()
        val r = (sumR[best] / bestWeight).toInt().coerceIn(0, 255)
        val g = (sumG[best] / bestWeight).toInt().coerceIn(0, 255)
        val b = (sumB[best] / bestWeight).toInt().coerceIn(0, 255)
        Color.colorToHSV(Color.rgb(r, g, b), hsv)
        hsv[1] = min(hsv[1], 0.85f)
        hsv[2] = max(hsv[2], 0.88f)
        Color.HSVToColor(hsv)
    } catch (_: Throwable) {
        0xFFFFFFFF.toInt()
    }
}
