package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.annotation.RequiresApi
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.hugo.redmagicisland.R
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.RingerMode
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.data.MediaCommand

/**
 * L'île elle-même : une vue unique, dessinée au Canvas en accélération matérielle,
 * sur laquelle on applique le shader AGSL [GLASS_AGSL] (API 33+).
 *
 * En mode overlay (service) : la vue remplit la fenêtre = rectangle de l'île + marge d'ombre.
 * En mode aperçu (activité de réglages) : la vue est posée sur un fond sombre et dessine un état fixé.
 */
class IslandView(context: Context) : View(context) {

    interface Host {
        /** Taille de fenêtre souhaitée (px) pour la forme courante, rayon de flou système, avancement 0..1. */
        fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float)
        fun onTap()
        fun onCollapse()
        fun onCommand(cmd: MediaCommand, seekFraction: Float?)
        fun onSwitchView()
    }

    var host: Host? = null

    // ---------------------------------------------------------------- données
    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { if (field != v) { field = v; invalidate() } }
    var media: MediaState = MediaState()
        set(v) { if (field != v) { field = v; invalidate() } }

    /**
     * Ancien réglage de flou d'arrière-plan système. Toujours false : l'appli n'utilise plus
     * FLAG_BLUR_BEHIND (qui floute tout l'écran) ; le verre est dessiné par le shader AGSL.
     */
    var blurEnabled: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    // ---------------------------------------------------------------- mode aperçu (dans l'appli)
    var previewMode: Boolean = false
        set(v) { field = v; invalidate() }
    var previewState: IslandState = IslandState.COLLAPSED
    var previewExpansion: Float = 0f
    var previewMediaPlaying: Boolean = true

    // ---------------------------------------------------------------- géométrie (px)
    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * d

    private val collapsedW = dp(110f)
    private val collapsedH = dp(34f)
    private val pad = dp(8f)
    private val shadowSoft = dp(11f)
    private val bandPx = dp(15f)

    /** Largeur cible de l'île étirée (écran moins les marges), fournie par le service. */
    var expandedWidthPx: Float = 0f

    var state: IslandState = IslandState.COLLAPSED
        private set
    private var drawnState: IslandState = IslandState.COLLAPSED
    var expansion: Float = 0f
        private set

    val isExpandedTarget: Boolean get() = state != IslandState.COLLAPSED

    // ---------------------------------------------------------------- animation ressort
    private val expansionProp = object : FloatPropertyCompat<IslandView>("expansion") {
        override fun getValue(v: IslandView): Float = v.expansion
        override fun setValue(v: IslandView, value: Float) = v.applyExpansion(value)
    }
    private var spring: SpringAnimation? = null

    /** Avancement 0..1 du reflet directionnel, suit l'extension avec un léger retard. */
    private var sheen = -0.25f
    private var sheenAnim: SpringAnimation? = null
    private val sheenProp = object : FloatPropertyCompat<IslandView>("sheen") {
        override fun getValue(v: IslandView): Float = v.sheen
        override fun setValue(v: IslandView, value: Float) { v.sheen = value; v.refreshGlassEffect(); v.invalidate() }
    }

    // ---------------------------------------------------------------- shader
    private var glassShader: RuntimeShader? = null
    private var shaderChecked = false
    private var shaderOk = false
    /** Dernières valeurs d'uniformes réellement posées dans le RenderEffect (copie à la création). */
    private var lastGlassUniforms: FloatArray? = null
    private var glassEffectInstalled = false
    /** Permet aux captures JVM (sans moteur graphique matériel) de forcer le rendu Canvas. */
    var shaderEnabled: Boolean = true

    // ---------------------------------------------------------------- pinceaux
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.1f) }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(0.9f) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.LEFT }
    private val timePaint = textPaint.styled(ownTypeface(Typeface.BOLD), dp(13.5f), "tnum")
    private val smallBoldPaint = textPaint.styled(ownTypeface(Typeface.BOLD), dp(10.5f), "tnum")
    private val titlePaint = textPaint.styled(ownTypeface(Typeface.BOLD), dp(15f), null)
    private val artistPaint = textPaint.styled(ownTypeface(Typeface.NORMAL), dp(12.5f), null).apply { color = 0xFFE8ECF4.toInt() }

    private fun Paint.styled(tf: Typeface, size: Float, features: String?): Paint {
        val p = Paint(this)
        p.typeface = tf
        p.textSize = size
        p.color = Color.WHITE
        if (features != null) p.fontFeatureSettings = features
        p.textAlign = Paint.Align.LEFT
        return p
    }

    private val path = Path()
    private val islandRect = RectF()
    private var islandRadius = 0f
    private val iconCache = HashMap<Int, Drawable>()
    private val hitRects = HashMap<String, RectF>()
    private val tmpRect = RectF()
    private val bmpRect = RectF()

    private fun ownTypeface(style: Int): Typeface = Typeface.create("sans-serif", style)


    // ================================================================ API publique

    fun setState(newState: IslandState, animate: Boolean = true) {
        if (newState != IslandState.COLLAPSED) {
            drawnState = newState
            resetHitRects()
            hitRects.clear()
        }
        state = newState
        val target = if (newState == IslandState.COLLAPSED) 0f else 1f
        if (!animate) {
            spring?.cancel(); sheenAnim?.cancel()
            sheen = if (target == 0f) -0.25f else 1.25f
            applyExpansion(target)
            return
        }
        sheenAnim?.cancel()
        sheenAnim = SpringAnimation(this, sheenProp, if (target == 0f) -0.25f else 1.25f).apply {
            spring = SpringForce(if (target == 0f) -0.25f else 1.25f).apply {
                stiffness = 220f
                dampingRatio = 0.9f
            }
            start()
        }
        spring?.cancel()
        spring = SpringAnimation(this, expansionProp, target).apply {
            spring = SpringForce(target).apply {
                stiffness = 520f
                dampingRatio = 0.78f
            }
            minimumVisibleChange = 0.0004f
            start()
        }
    }

    /** Rafraîchit l'affichage quand seules les données changent (heure, vitesse, progression…). */
    fun refreshData() {
        refreshGlassEffect()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshGlassEffect()
    }

    /** Recalcule la géométrie après une rotation ou un changement de résolution. */
    fun relayout() {
        if (previewMode) { invalidate(); return }
        if (state == IslandState.COLLAPSED) expansion = 0f
        applyExpansion(expansion)
    }

    private fun applyExpansion(v: Float) {
        expansion = v.coerceIn(-0.03f, 1.07f)
        if (previewMode) { invalidate(); return }
        val w = lerp(collapsedW, expandedWidthPx, expansion)
        val h = lerp(collapsedH, if (drawnState == IslandState.MEDIA) dp(94f) else dp(42f), expansion)
        val winW = (w + 2 * pad).toInt().coerceAtLeast(1)
        val winH = (h + 2 * pad).toInt().coerceAtLeast(1)
        // Aucun rayon de flou système n'est transmis : le flou derrière une fenêtre est global sur Android.
        host?.onIslandGeometry(winW, winH, 0, expansion)
        refreshGlassEffect()
        invalidate()
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun computeIslandRect(): RectF {
        if (previewMode) {
            val targetW = (width - dp(22f)).coerceAtLeast(collapsedW)
            val targetH = if (previewState == IslandState.MEDIA) dp(94f) else dp(42f)
            val w = lerp(collapsedW, targetW, previewExpansion)
            val h = lerp(collapsedH, targetH, previewExpansion)
            val left = (width - w) / 2f
            val top = dp(6f)
            islandRect.set(left, top, left + w, top + h)
            islandRadius = h / 2f
            return islandRect
        }
        val w = width - 2 * pad
        val h = height - 2 * pad
        islandRect.set(pad, pad, pad + w, pad + h)
        islandRadius = h / 2f
        return islandRect
    }

    private fun effectiveExpansion(): Float = if (previewMode) previewExpansion else expansion
    private fun effectiveDrawnState(): IslandState = if (previewMode) previewState else drawnState

    // ================================================================ rendu

    override fun onDraw(canvas: Canvas) {
        val rect = computeIslandRect()
        if (rect.width() <= 1f || rect.height() <= 1f) return
        val e = effectiveExpansion().coerceAtLeast(0f)
        val r = rect.height() / 2f
        islandRadius = r

        val shaderActive = ensureShaderReady()
        if (shaderActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applyGlassEffect(rect, r)
        } else {
            drawFallbackShadow(canvas, rect, r)
        }

        buildPath(rect, r)

        // 1. Corps de verre : fond sombre translucide (laisse voir le flou système derrière) + dégradés
        bodyPaint.color = if (blurEnabled) 0x3A0A0E16 else 0x9E0A0E16.toInt()
        canvas.drawPath(path, bodyPaint)

        gradPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(
                0x38FFFFFF, 0x12FFFFFF, 0x08FFFFFF, 0x14FFFFFF, 0x16FFFFFF,
            ),
            floatArrayOf(0f, 0.28f, 0.55f, 0.82f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, gradPaint)

        // Halo coloré très discret (donne de la matière au verre sur fond noir)
        gradPaint.shader = RadialGradient(
            rect.left + rect.width() * 0.22f, rect.top + rect.height() * 0.05f, rect.width() * 0.55f,
            intArrayOf(0x225AC8FA.toInt(), 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, gradPaint)

        // 2. Contenu (aucun détail quand l'île est repliée)
        val contentT = ((e - 0.55f) / 0.37f).coerceIn(0f, 1f)
        val miniT = ((0.80f - e) / 0.25f).coerceIn(0f, 1f)
        canvas.save()
        canvas.clipPath(path)
        val saved = canvas.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, 255)
        if (contentT > 0.01f && effectiveDrawnState() != IslandState.COLLAPSED) {
            val a = (contentT * 255f).toInt()
            when (effectiveDrawnState()) {
                IslandState.STATUS -> drawStatusContent(canvas, rect, a, a < 255)
                IslandState.MEDIA -> drawMediaContent(canvas, rect, a)
                IslandState.COLLAPSED -> {}
            }
        }
        if (miniT > 0.01f) {
            val a = (miniT * 255f).toInt()
            drawCollapsedContent(canvas, rect, a)
        }
        canvas.restoreToCount(saved)
        canvas.restore()

        // 3. Liserés (toujours dessinés : visibles même sans shader, le shader les renforce)
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(0xE6FFFFFF.toInt(), 0x30FFFFFF, 0x18FFFFFF, 0x66FFFFFF),
            floatArrayOf(0f, 0.35f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        tmpRect.set(rect.left + rimPaint.strokeWidth / 2f, rect.top + rimPaint.strokeWidth / 2f,
            rect.right - rimPaint.strokeWidth / 2f, rect.bottom - rimPaint.strokeWidth / 2f)
        canvas.drawRoundRect(tmpRect, tmpRect.height() / 2f, tmpRect.height() / 2f, rimPaint)

        innerPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.top + rect.height() * 0.5f,
            intArrayOf(0x99FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        val inset = dp(3f)
        tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        canvas.drawRoundRect(tmpRect, tmpRect.height() / 2f, tmpRect.height() / 2f, innerPaint)

        // 4. Reflet directionnel en Canvas (utile si le shader AGSL n'est pas disponible)
        if (!shaderOk) drawCanvasSheen(canvas, rect, r)
    }

    private fun buildPath(rect: RectF, r: Float) {
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
    }

    private fun drawFallbackShadow(canvas: Canvas, rect: RectF, r: Float) {
        fillPaint.shader = null
        for (i in 5 downTo 1) {
            val grow = dp(i * 1.8f)
            tmpRect.set(rect.left - grow, rect.top - grow + dp(3f), rect.right + grow, rect.bottom + grow + dp(3f))
            fillPaint.color = Color.argb((10 - i) * 4 + 6, 0, 0, 0)
            canvas.drawRoundRect(tmpRect, r + grow, r + grow, fillPaint)
        }
    }

    private fun drawCanvasSheen(canvas: Canvas, rect: RectF, r: Float) {
        val cx = rect.left + (sheen.coerceIn(-0.3f, 1.3f) + 0.15f) * rect.width()
        val half = rect.width() * 0.16f
        canvas.save()
        canvas.clipPath(path)
        fillPaint.shader = LinearGradient(
            cx - half, rect.top, cx + half, rect.bottom,
            intArrayOf(0x00FFFFFF, 0x1FFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect, fillPaint)
        canvas.restore()
        fillPaint.shader = null
    }

    // ================================================================ shader AGSL

    /** Crée l'objet RuntimeShader (compilation GPU paresseuse). Ne pose AUCUN RenderEffect ici. */
    private fun ensureShaderReady(): Boolean {
        if (shaderChecked) return shaderOk
        shaderChecked = true
        if (!shaderEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) { shaderOk = false; return false }
        try {
            glassShader = RuntimeShader(GLASS_AGSL)
            shaderOk = true
        } catch (t: Throwable) {
            // FRAGILE-OS: un shader AGSL refusé par le moteur graphique ne doit jamais faire planter l'île.
            glassShader = null
            shaderOk = false
            try { setRenderEffect(null) } catch (_: Throwable) {}
        }
        return shaderOk
    }

    /**
     * Met à jour les uniformes puis RECRÉE le RenderEffect et le réinstalle.
     *
     * Cause réelle de l'île invisible en v1.0.2 : Android copie les uniformes du RuntimeShader au
     * moment de RenderEffect.createRuntimeShaderEffect(). L'ancien code créait l'effet AVANT de poser
     * les uniformes (tous à zéro : center/halfSize/radius/band/shadow = 0) puis ne faisait que
     * setFloatUniform : l'effet gardait le instantané zéro et le shader renvoyait du transparent.
     * Il faut donc recréer l'effet après chaque changement d'uniformes.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyGlassEffect(rect: RectF, r: Float) {
        val rs = glassShader ?: return
        val u = floatArrayOf(
            rect.centerX(), rect.centerY(), rect.width() / 2f, rect.height() / 2f,
            r, sheen, 0.6f, bandPx, shadowSoft,
        )
        val prev = lastGlassUniforms
        if (glassEffectInstalled && prev != null && prev.contentEquals(u)) return
        try {
            rs.setFloatUniform("center", u[0], u[1])
            rs.setFloatUniform("halfSize", u[2], u[3])
            rs.setFloatUniform("radius", u[4])
            rs.setFloatUniform("sheen", u[5])
            rs.setFloatUniform("grain", u[6])
            rs.setFloatUniform("band", u[7])
            rs.setFloatUniform("shadow", u[8])
            setRenderEffect(RenderEffect.createRuntimeShaderEffect(rs, "content"))
            lastGlassUniforms = u
            glassEffectInstalled = true
        } catch (t: Throwable) {
            // FRAGILE-OS: shader refusé → verre Canvas sans réfraction, jamais d'écran vide.
            try { setRenderEffect(null) } catch (_: Throwable) {}
            glassShader = null
            shaderOk = false
            glassEffectInstalled = false
        }
    }

    /** Recalcule l'effet de verre hors dessin (taille, géométrie, reflet, données). */
    private fun refreshGlassEffect() {
        if (!shaderEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!ensureShaderReady()) return
        if (width <= 0 || height <= 0) return
        val rect = computeIslandRect()
        if (rect.width() <= 1f || rect.height() <= 1f) return
        applyGlassEffect(rect, rect.height() / 2f)
    }

    // ================================================================ contenu : replié

    private fun drawCollapsedContent(c: Canvas, rect: RectF, alpha: Int) {
        if (alpha <= 3) return
        val m = media
        if (!m.active) return
        // Tout petit indicateur média : pochette miniature (ou note), rien d'autre.
        val size = dp(22f)
        val cx = rect.centerX()
        val cy = rect.centerY()
        bmpRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
        val art = m.art
        if (art != null) {
            canvasClipDrawBitmap(c, art, bmpRect, dp(7f), alpha)
        } else {
            drawOwnIcon(c, R.drawable.ic_music, cx, cy, dp(15f), alpha)
        }
    }

    private fun canvasClipDrawBitmap(c: Canvas, bmp: Bitmap, dst: RectF, corner: Float, alpha: Int) {
        c.save()
        path.reset()
        path.addRoundRect(dst, corner, corner, Path.Direction.CW)
        c.clipPath(path)
        fillPaint.shader = null
        fillPaint.alpha = alpha
        c.drawBitmap(bmp, null, dst, fillPaint)
        fillPaint.alpha = 255
        c.restore()
    }

    // ================================================================ contenu : barre d'état

    private fun resetHitRects() {
        // les hitRects ne servent qu'à la carte média ; ils sont recalculés à chaque dessin
    }

    private fun baseline(p: Paint, cy: Float): Float = cy - (p.descent() + p.ascent()) / 2f

    private fun drawStatusContent(c: Canvas, rect: RectF, alpha: Int, remakeHits: Boolean) {
        val snap = snapshot
        val cy = rect.centerY()
        val left = rect.left + dp(14f)
        val right = rect.right - dp(12f)

        // ---------------- gauche : heure, fréquence, icônes de notifications
        var x = left
        snap.time?.let {
            canvasText(c, it, x, baseline(timePaint, cy), timePaint, alpha)
            x += timePaint.measureText(it) + dp(6f)
        }
        snap.refreshRate?.let {
            canvasText(c, it, x, baseline(smallBoldPaint, cy), smallBoldPaint, alpha - 20)
            x += smallBoldPaint.measureText(it) + dp(9f)
        }
        val glyphSize = dp(16f)
        for (g in snap.notifGlyphs) {
            drawGlyph(c, g.drawable, x + glyphSize / 2f, cy, glyphSize, alpha)
            x += glyphSize + dp(5f)
        }
        if (snap.notifOverflow > 0) {
            canvasText(c, "+${snap.notifOverflow}", x, baseline(smallBoldPaint, cy), smallBoldPaint, alpha)
        }

        // ---------------- droite : batterie, signal, wifi, vitesse, mode son, alarme, bluetooth
        var rx = right
        fun slot(w: Float, block: (Float, Float) -> Unit) {
            rx -= w
            block(rx, cy)
            rx -= dp(6f)
        }
        snap.batteryPercent?.let { pct ->
            val txt = pct.toString()
            val tw = timePaint.measureText(txt)
            val iconW = dp(25f)
            val iconH = dp(12f)
            slot(tw + dp(3f) + iconW) { sx, _ ->
                canvasText(c, txt, sx, baseline(timePaint, cy), timePaint, alpha)
                drawBattery(c, sx + tw + dp(3f), cy - iconH / 2f, dp(22f), iconH, pct, snap.charging, alpha)
            }
        }
        snap.signalBars?.let { bars ->
            slot(dp(19f)) { sx, _ -> drawSignalBars(c, sx, cy, dp(19f), bars, alpha) }
        }
        if (snap.wifi) {
            slot(dp(16f)) { sx, _ -> drawOwnIcon(c, R.drawable.ic_wifi, sx + dp(8f), cy, dp(16f), alpha) }
        }
        snap.netSpeed?.let { speed ->
            slot(smallBoldPaint.measureText(speed)) { sx, _ ->
                canvasText(c, speed, sx, baseline(smallBoldPaint, cy), smallBoldPaint, alpha - 10)
            }
        }
        snap.ringer?.let { mode ->
            val res = when (mode) {
                RingerMode.VIBRATE -> R.drawable.ic_vibrate
                RingerMode.SILENT -> R.drawable.ic_silent
                RingerMode.NORMAL -> R.drawable.ic_volume
            }
            slot(dp(16f)) { sx, _ -> drawOwnIcon(c, res, sx + dp(8f), cy, dp(16f), alpha) }
        }
        if (snap.alarm) {
            slot(dp(16f)) { sx, _ -> drawOwnIcon(c, R.drawable.ic_alarm, sx + dp(8f), cy, dp(16f), alpha) }
        }
        if (snap.bluetooth) {
            slot(dp(14f)) { sx, _ -> drawOwnIcon(c, R.drawable.ic_bluetooth, sx + dp(7f), cy, dp(14f), alpha) }
        }
    }

    private fun canvasText(c: Canvas, text: String, x: Float, y: Float, p: Paint, alpha: Int) {
        val old = p.alpha
        p.alpha = alpha.coerceIn(0, 255)
        c.drawText(text, x, y, p)
        p.alpha = old
    }

    private fun drawBattery(c: Canvas, x: Float, y: Float, w: Float, h: Float, pct: Int, charging: Boolean, alpha: Int) {
        val oldC = strokePaint.color
        val a = alpha.coerceIn(0, 255)
        strokePaint.color = Color.argb(a, 255, 255, 255)
        strokePaint.strokeWidth = dp(1.3f)
        tmpRect.set(x + dp(1f), y + dp(1f), x + w - dp(3f), y + h - dp(1f))
        val r = dp(2.5f)
        c.drawRoundRect(tmpRect, r, r, strokePaint)
        // borne
        strokePaint.strokeWidth = dp(2f)
        c.drawLine(x + w - dp(1.6f), y + h * 0.32f, x + w - dp(1.6f), y + h * 0.68f, strokePaint)
        // niveau
        val fillW = ((tmpRect.width() - dp(3f)) * (pct.coerceIn(0, 100) / 100f)).coerceAtLeast(0f)
        if (fillW > 0.5f) {
            fillPaint.shader = null
            fillPaint.color = if (charging) Color.argb(a, 120, 255, 170) else Color.argb(a, 255, 255, 255)
            tmpRect.set(tmpRect.left + dp(1.5f), tmpRect.top + dp(1.5f), tmpRect.left + dp(1.5f) + fillW, tmpRect.bottom - dp(1.5f))
            c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
        }
        strokePaint.color = oldC
    }

    private fun drawSignalBars(c: Canvas, x: Float, cy: Float, w: Float, bars: Int, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        val n = 4
        val gap = dp(1.7f)
        val bw = (w - gap * (n - 1)) / n
        val maxH = dp(12f)
        fillPaint.shader = null
        for (i in 0 until n) {
            val h = maxH * (0.34f + 0.66f * (i / (n - 1f)))
            val left = x + i * (bw + gap)
            fillPaint.color = if (i < bars) Color.argb(a, 255, 255, 255) else Color.argb((a * 0.28f).toInt(), 255, 255, 255)
            tmpRect.set(left, cy + maxH / 2f - h, left + bw, cy + maxH / 2f)
            c.drawRoundRect(tmpRect, bw / 2.5f, bw / 2.5f, fillPaint)
        }
    }

    private fun drawGlyph(c: Canvas, glyph: Drawable?, cx: Float, cy: Float, size: Float, alpha: Int) {
        if (glyph == null) {
            drawOwnIcon(c, R.drawable.ic_bell, cx, cy, size, alpha)
            return
        }
        try {
            glyph.setBounds((cx - size / 2f).toInt(), (cy - size / 2f).toInt(), (cx + size / 2f).toInt(), (cy + size / 2f).toInt())
            glyph.alpha = alpha.coerceIn(0, 255)
            glyph.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            glyph.draw(c)
        } catch (_: Throwable) {
        }
    }

    private fun drawOwnIcon(c: Canvas, resId: Int, cx: Float, cy: Float, size: Float, alpha: Int) {
        val dr = iconCache.getOrPut(resId) { ContextCompat.getDrawable(context, resId) ?: return }
        dr.setBounds((cx - size / 2f).toInt(), (cy - size / 2f).toInt(), (cx + size / 2f).toInt(), (cy + size / 2f).toInt())
        dr.alpha = alpha.coerceIn(0, 255)
        dr.colorFilter = null
        dr.draw(c)
    }

    // ================================================================ contenu : carte média

    private fun drawMediaContent(c: Canvas, rect: RectF, alpha: Int) {
        val m = media
        hitRects.clear()
        val leftX = rect.left
        val rightX = rect.right
        val topY = rect.top
        val heightX = rect.height()
        val a = alpha.coerceIn(0, 255)
        val btnAlpha = if (a == 255) 255 else a
        val rowCy = topY + dp(40f)

        // Pochette
        val artSize = dp(62f)
        val artLeft = leftX + dp(13f)
        val artTop = topY + (heightX - artSize) / 2f - dp(2f)
        bmpRect.set(artLeft, artTop, artLeft + artSize, artTop + artSize)
        val art = m.art
        if (art != null) {
            canvasClipDrawBitmap(c, art, bmpRect, dp(13f), btnAlpha)
        } else {
            fillPaint.shader = null
            fillPaint.color = Color.argb(btnAlpha, 255, 255, 255)
            fillPaint.color = Color.argb((btnAlpha * 0.16f).toInt(), 255, 255, 255)
            c.drawRoundRect(bmpRect, dp(13f), dp(13f), fillPaint)
            drawOwnIcon(c, R.drawable.ic_music, bmpRect.centerX(), bmpRect.centerY(), dp(26f), btnAlpha)
        }

        // Bouton de bascule vers la barre d'état (en haut à droite)
        // Boutons transport : précédent, lecture/pause, suivant, puis bouton de bascule vers la barre d'état
        val playR = dp(19f)
        val nextCx = rightX - dp(15f) - dp(22f)
        val playCx = nextCx - dp(22f) - dp(10f) - playR
        val prevCx = playCx - playR - dp(10f) - dp(22f)
        val switchCx = prevCx - dp(33f)
        val switchCy = rowCy
        drawOwnIcon(c, R.drawable.ic_bell, switchCx, switchCy, dp(13f), btnAlpha)
        hitRects["switch"] = RectF(switchCx - dp(15f), switchCy - dp(20f), switchCx + dp(15f), switchCy + dp(20f))

        val playEnabled = true
        // Cercle lecture/pause
        fillPaint.shader = null
        fillPaint.color = Color.argb((btnAlpha * (if (playEnabled) 0.96f else 0.4f)).toInt(), 255, 255, 255)
        c.drawCircle(playCx, rowCy, playR, fillPaint)
        val ink = Color.argb(btnAlpha, 12, 16, 24)
        fillPaint.color = ink
        if (m.playing) {
            val bw = dp(4.2f)
            val bh = dp(15f)
            tmpRect.set(playCx - dp(5.6f), rowCy - bh / 2f, playCx - dp(5.6f) + bw, rowCy + bh / 2f)
            c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
            tmpRect.set(playCx + dp(5.6f) - bw, rowCy - bh / 2f, playCx + dp(5.6f), rowCy + bh / 2f)
            c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
        } else {
            path.reset()
            path.moveTo(playCx - dp(5f), rowCy - dp(8.5f))
            path.lineTo(playCx + dp(8.5f), rowCy)
            path.lineTo(playCx - dp(5f), rowCy + dp(8.5f))
            path.close()
            c.drawPath(path, fillPaint)
        }
        hitRects["play"] = RectF(playCx - playR - dp(5f), rowCy - playR - dp(6f), playCx + playR + dp(5f), rowCy + playR + dp(6f))

        // Suivant / précédent
        drawSkip(c, nextCx, rowCy, dp(15f), forward = true, alpha = if (m.canNext) btnAlpha else (btnAlpha * 0.45f).toInt())
        drawSkip(c, prevCx, rowCy, dp(15f), forward = false, alpha = if (m.canPrev) btnAlpha else (btnAlpha * 0.45f).toInt())
        hitRects["next"] = RectF(nextCx - dp(17f), rowCy - dp(22f), nextCx + dp(17f), rowCy + dp(22f))
        hitRects["prev"] = RectF(prevCx - dp(17f), rowCy - dp(22f), prevCx + dp(17f), rowCy + dp(22f))

        // Titre + artiste
        val textX = artLeft + artSize + dp(12f)
        val textMax = (switchCx - dp(12f) - dp(8f) - textX).coerceAtLeast(dp(40f))
        val title = m.title.ifBlank { "Lecture en cours" }
        val artist = m.artist
        val titleY = rowCy - dp(10f)
        val artistY = rowCy + dp(9f)
        canvasText(c, ellipsize(title, titlePaint, textMax), textX, baseline(titlePaint, titleY), titlePaint, btnAlpha)
        if (artist.isNotBlank()) {
            canvasText(c, ellipsize(artist, artistPaint, textMax), textX, baseline(artistPaint, artistY), artistPaint, (btnAlpha * 0.88f).toInt())
        }

        // Barre de progression
        val barLeft = artLeft
        val barRight = rightX - dp(15f)
        val barY = topY + heightX - dp(12f)
        val barH = dp(3.2f)
        val frac = seekPreview ?: if (m.durationMs > 0L) m.progress() else 0f
        fillPaint.shader = null
        fillPaint.color = Color.argb((btnAlpha * 0.26f).toInt(), 255, 255, 255)
        tmpRect.set(barLeft, barY - barH / 2f, barRight, barY + barH / 2f)
        c.drawRoundRect(tmpRect, barH, barH, fillPaint)
        val px = barLeft + (barRight - barLeft) * frac.coerceIn(0f, 1f)
        fillPaint.color = Color.argb(btnAlpha, 255, 255, 255)
        tmpRect.set(barLeft, barY - barH / 2f, px.coerceAtLeast(barLeft + barH), barY + barH / 2f)
        c.drawRoundRect(tmpRect, barH, barH, fillPaint)
        c.drawCircle(px, barY, dp(4.2f), fillPaint)
        hitRects["seek"] = RectF(barLeft - dp(6f), barY - dp(14f), barRight + dp(6f), barY + dp(14f))
        // deuxième zone : le reste de la carte = replier
    }

    /** Dans la carte média, l'icône de bascule indique l'autre vue (cloche = barre d'état). */
    private fun effectiveDrawnStateForMediaSwitch(): Boolean = true

    private fun ellipsize(text: String, p: Paint, max: Float): String {
        if (p.measureText(text) <= max) return text
        val ell = "…"
        var lo = 0; var hi = text.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (p.measureText(text.substring(0, mid) + ell) <= max) lo = mid else hi = mid - 1
        }
        return text.substring(0, lo).trimEnd() + ell
    }

    private fun drawSkip(c: Canvas, cx: Float, cy: Float, size: Float, forward: Boolean, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        fillPaint.shader = null
        fillPaint.color = Color.argb(a, 255, 255, 255)
        val s = size / 2f
        val dir = if (forward) 1f else -1f
        // deux triangles
        for (k in 0 until 2) {
            val ox = (-s * 0.62f + k * s * 0.74f) * dir
            path.reset()
            path.moveTo(cx + ox - dir * s * 0.38f, cy - s * 0.72f)
            path.lineTo(cx + ox + dir * s * 0.42f, cy)
            path.lineTo(cx + ox - dir * s * 0.38f, cy + s * 0.72f)
            path.close()
            c.drawPath(path, fillPaint)
        }
        // barre verticale côté pointe
        val barX = cx + dir * s * 0.98f
        tmpRect.set(barX - dp(1.2f), cy - s * 0.74f, barX + dp(1.2f), cy + s * 0.74f)
        c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
    }

    // ================================================================ tactile

    private var downX = 0f
    private var downY = 0f
    private var pressedAction: String? = null
    private var seekDrag = false
    private var seekPreview: Float? = null
    private var moved = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = host ?: return false
        if (previewMode) return false
        val x = event.x
        val y = event.y
        val inside = x >= islandRect.left - dp(2f) && x <= islandRect.right + dp(2f) &&
            y >= islandRect.top - dp(2f) && y <= islandRect.bottom + dp(2f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!inside) return false
                downX = x; downY = y
                moved = false
                pressedAction = null
                seekDrag = false
                seekPreview = null
                if (isExpandedTarget && state == IslandState.MEDIA) {
                    for (key in listOf("play", "next", "prev", "switch", "seek")) {
                        if (hitRects[key]?.contains(x, y) == true) {
                            pressedAction = key
                            if (key == "seek") { seekDrag = true; seekPreview = seekFractionAt(x) }
                            break
                        }
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (downY - y > dp(12f) && !seekDrag) {
                    // Glisser vers le haut : replier
                    cancelTouch()
                    h.onCollapse()
                    return true
                }
                if (seekDrag) {
                    seekPreview = seekFractionAt(x)
                    invalidate()
                } else if (pressedAction == null && (kotlin.math.abs(x - downX) > dp(8f) || kotlin.math.abs(y - downY) > dp(8f))) {
                    moved = true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val action = pressedAction
                when {
                    action == "seek" -> {
                        val f = seekFractionAt(x)
                        cancelTouch()
                        h.onCommand(MediaCommand.SEEK, f)
                    }
                    action != null && hitRects[action]?.contains(x, y) == true -> {
                        cancelTouch()
                        when (action) {
                            "play" -> h.onCommand(MediaCommand.PLAY_PAUSE, null)
                            "next" -> h.onCommand(MediaCommand.NEXT, null)
                            "prev" -> h.onCommand(MediaCommand.PREV, null)
                            "switch" -> h.onSwitchView()
                        }
                    }
                    action == null && !moved -> {
                        cancelTouch()
                        h.onTap()
                    }
                    else -> cancelTouch()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun seekFractionAt(x: Float): Float {
        val bar = hitRects["seek"] ?: return 0f
        val left = bar.left + dp(6f)
        val right = bar.right - dp(6f)
        return ((x - left) / (right - left)).coerceIn(0f, 1f)
    }

    private fun cancelTouch() {
        if (seekPreview != null) { seekPreview = null; invalidate() }
        pressedAction = null
        seekDrag = false
        invalidate()
    }
}
