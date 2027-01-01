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
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.annotation.RequiresApi
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.ActivityAction
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.core.formatDuration
import com.hugo.redmagicisland.data.MediaCommand
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * L'île v1.2.0 : rendu fidèle au Dynamic Island de la vidéo de référence, adapté au RedMagic 11 Pro.
 *
 * Mode par défaut « Île iPhone » : seule la pilule (et la carte élargie) est noire opaque. Le reste
 * de la vue est transparent : l'appli en dessous reste visible à gauche et à droite. Aucune barre
 * noire pleine largeur, aucune icône système inventée.
 *
 * États :
 * - pilule repliée : à gauche l'identité ou la pochette, au centre la zone caméra laissée noire,
 *   à droite l'info vivante (onde animée, compte à rebours, durée d'appel, ETA…) ;
 * - seconde activité : cercle détaché à droite (présentation minimale), glissement pour échanger ;
 * - carte élargie : appui long sur la pilule ou le cercle, contenu et contrôles propres à chaque
 *   activité (musique, minuteur, navigation, appel, enregistrement, partage, activité tierce) ;
 * - carte notification historique : uniquement si l'option « alertes dans l'île » est active.
 *
 * Geste : appui simple = ouvrir l'appli liée à l'activité ; appui long = déplier ; glissement
 * horizontal = échanger entre deux activités (ou masquer l'unique activité) ; glissement vers le
 * haut = replier ; appui hors de la carte = replier.
 */
class IslandView(context: Context) : View(context) {

    interface Host {
        fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float)
        fun onExpandActivity(index: Int)
        fun onCollapse()
        fun onOpenActivity(index: Int)
        fun onActivityAction(activityIndex: Int, actionIndex: Int)
        fun onMediaCommand(cmd: MediaCommand, seekFraction: Float?)
        fun onSwitchActivity()
        fun onHideActivity(index: Int)
        fun onOpenNotification(key: String)
        fun onNotificationAction(key: String, actionIndex: Int)
    }

    var host: Host? = null

    // ---------------------------------------------------------------- données
    var activities: List<LiveActivity> = emptyList()
        set(v) {
            if (field != v) {
                field = v
                if (!previewMode && state != IslandState.COLLAPSED) {
                    val still = if (state == IslandState.NOTIFICATION) notifications.isNotEmpty() else primaryActivity() != null
                    if (!still) setState(IslandState.COLLAPSED, animate = true) else invalidate()
                } else invalidate()
            }
        }
    var notifications: List<ActiveNotification> = emptyList()
        set(v) {
            if (field != v) {
                field = v
                if (!previewMode && state == IslandState.NOTIFICATION && v.isEmpty()) setState(IslandState.COLLAPSED, animate = true)
                else invalidate()
            }
        }
    /** Conservés pour compatibilité des anciens appels ; non utilisés par le nouveau rendu. */
    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { field = v }
    var media: MediaState = MediaState()
        set(v) { field = v }

    // ---------------------------------------------------------------- apparence
    var theme: IslandTheme = IslandTheme.APPLE_BLACK
        set(v) {
            if (field != v) {
                field = v
                refreshGlassEffect()
                invalidate()
            }
        }
    var displayMode: IslandDisplayMode = IslandDisplayMode.IPHONE
        set(v) { if (field != v) { field = v; invalidate() } }
    var sizeScale: Float = 1f
        set(v) {
            if (field != v) {
                field = v
                if (!previewMode) applyExpansion(expansion) else invalidate()
            }
        }
    var rimThicknessDp: Float = 1.1f
        set(v) { if (field != v) { field = v; invalidate() } }
    var blurEnabled: Boolean = false

    /** Quelle activité est dans la pilule quand il y en a deux (false = principale, true = seconde). */
    var secondSwapped: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    var screenWidthPx: Float = 0f

    // ---------------------------------------------------------------- mode aperçu (appli / tests JVM)
    var previewMode: Boolean = false
        set(v) { field = v; invalidate() }
    var previewState: IslandState = IslandState.COLLAPSED
        set(v) { if (field != v) { field = v; invalidate() } }
    var previewExpansion: Float = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    var previewTopAtZero: Boolean = false
    var shaderEnabled: Boolean = true

    // ---------------------------------------------------------------- état animé
    var state: IslandState = IslandState.COLLAPSED
        private set
    private var drawnState: IslandState = IslandState.COLLAPSED
    var expansion: Float = 0f
        private set
    val isExpandedTarget: Boolean get() = (if (previewMode) previewState else state) != IslandState.COLLAPSED

    private val expansionProp = object : FloatPropertyCompat<IslandView>("expansion") {
        override fun getValue(v: IslandView): Float = v.expansion
        override fun setValue(v: IslandView, value: Float) = v.applyExpansion(value)
    }
    private var spring: SpringAnimation? = null

    // ---------------------------------------------------------------- shader AGSL (thème Verre uniquement)
    private var glassShader: RuntimeShader? = null
    private var shaderChecked = false
    private var shaderOk = false
    private var lastGlassUniforms: FloatArray? = null
    private var glassEffectInstalled = false
    private var sheen = 0.5f

    // ---------------------------------------------------------------- mesures
    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * d
    private val pad = dp(8f)
    private val shapeGap = dp(8f)

    // ---------------------------------------------------------------- pinceaux
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boldTf: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumTf: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regularTf: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    private val white = 0xFFFFFFFF.toInt()
    private val whiteSoft = 0xE6FFFFFF.toInt()
    private val whiteDim = 0x99FFFFFF.toInt()
    private val darkButton = 0xFF2C2C2E.toInt()
    private val redIos = 0xFFFF453A.toInt()
    private val greenIos = 0xFF30D158.toInt()
    private val blueIos = 0xFF0A84FF.toInt()
    private val orangeIos = 0xFFFF9F0A.toInt()

    private val path = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val bmpRect = RectF()
    private val seekTrackRect = RectF()
    private val hitRects = HashMap<String, RectF>()
    private var mainRect: RectF = RectF()
    private var circleRect: RectF? = null
    private var cachedAccentFilter: ColorFilter? = null
    private var cachedAccentColor: Int = 0

    private class Geo(
        val main: RectF,
        val circle: RectF?,
        val radius: Float,
        val innerW: Float,
        val innerH: Float,
        val e: Float,
        val circleD: Float,
    )

    // ================================================================ activités

    fun primaryActivity(): LiveActivity? {
        val a = activities
        if (a.isEmpty()) return null
        return if (secondSwapped && a.size > 1) a[1] else a[0]
    }

    fun secondaryActivity(): LiveActivity? {
        val a = activities
        if (a.size < 2) return null
        return if (secondSwapped) a[0] else a[1]
    }

    fun activityAt(index: Int): LiveActivity? = if (index == 1) secondaryActivity() else primaryActivity()

    fun hasSecondIsland(): Boolean = secondaryActivity() != null

    fun swapActivities() {
        secondSwapped = !secondSwapped
        invalidate()
    }

    /** Pour l'aperçu Réglages / Accueil : force l'activité montrée dans la pilule. */
    fun selectPrimaryById(id: String) {
        val idx = activities.indexOfFirst { it.id == id }
        if (idx < 0 || activities.size < 2) return
        secondSwapped = idx == 1
        invalidate()
    }

    // ================================================================ API état

    fun setState(newState: IslandState, animate: Boolean = true) {
        if (newState != IslandState.COLLAPSED) {
            drawnState = newState
            hitRects.clear()
        }
        state = newState
        val target = if (newState == IslandState.COLLAPSED) 0f else 1f
        if (!animate || previewMode) {
            spring?.cancel()
            applyExpansion(target)
            return
        }
        spring?.cancel()
        spring = SpringAnimation(this, expansionProp, target).apply {
            spring = SpringForce(target).apply {
                stiffness = 460f
                dampingRatio = 0.82f
            }
            minimumVisibleChange = 0.0004f
            start()
        }
    }

    fun refreshData() {
        refreshGlassEffect()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshGlassEffect()
    }

    fun relayout() {
        if (previewMode) {
            invalidate()
            return
        }
        applyExpansion(expansion)
    }

    private fun applyExpansion(v: Float) {
        expansion = v.coerceIn(0f, 1f)
        if (previewMode) {
            invalidate()
            return
        }
        val geo = computeGeo()
        val winW = (geo.innerW + 2f * pad).toInt().coerceAtLeast(1)
        val winH = (geo.innerH + 2f * pad).toInt().coerceAtLeast(1)
        host?.onIslandGeometry(winW, winH, 0, expansion)
        refreshGlassEffect()
        invalidate()
    }

    private fun effectiveExpansion(): Float = if (previewMode) previewExpansion else expansion
    private fun effectiveDrawnState(): IslandState = if (previewMode) previewState else drawnState

    private fun cardHeightDp(st: IslandState, act: LiveActivity?): Float {
        if (st == IslandState.NOTIFICATION) {
            val n = notifications.firstOrNull()
            return 92f + if (n != null && n.actions.isNotEmpty()) 34f else 0f
        }
        val a = act ?: return 86f
        return when (a.kind) {
            ActivityKind.MUSIC -> 148f
            ActivityKind.TIMER -> 118f
            ActivityKind.NAVIGATION -> 118f
            ActivityKind.CALL -> 94f
            ActivityKind.RECORDING -> 100f
            ActivityKind.HOTSPOT -> 92f + if (a.actions.isNotEmpty()) 34f else 0f
            ActivityKind.GENERIC -> 88f + (if (a.progress != null) 14f else 0f) + (if (a.actions.isNotEmpty()) 34f else 0f)
        }
    }

    private fun computeGeo(): Geo {
        val e = effectiveExpansion().coerceIn(0f, 1f)
        val sc = sizeScale
        val st = effectiveDrawnState()
        val expandedTarget = st != IslandState.COLLAPSED
        val primary = primaryActivity()

        val compactH = dp(34f * sc)
        val compactW = dp(120f * sc)
        val cardW = ((if (previewMode) width.toFloat().coerceAtLeast(dp(160f)) else if (screenWidthPx > 0f) screenWidthPx else width.toFloat()) - 2f * dp(12f * sc))
            .coerceAtLeast(dp(160f * sc))
        val cardH = dp(cardHeightDp(if (expandedTarget) st else IslandState.COLLAPSED, primary) * sc)

        val mainW = lerp(compactW, cardW, e)
        val mainH = lerp(compactH, cardH, e)
        val compactR = compactH / 2f
        val cardR = min(dp(44f * sc), cardH / 2f)
        val rad = lerp(compactR, cardR, e)

        val hasSecond = secondaryActivity() != null
        val circleD = if (hasSecond) lerp(compactH, 0f, e) else 0f
        val innerW = mainW + if (circleD > 0.5f) shapeGap * sc + circleD else 0f
        val innerH = max(mainH, circleD)

        return if (previewMode) {
            val top = if (previewTopAtZero) 0f else dp(6f)
            val left = (width - innerW) / 2f
            val main = RectF(left, top, left + mainW, top + mainH)
            val circ = if (circleD > 0.5f) {
                val cx = left + mainW + shapeGap * sc
                val cy = top + mainH / 2f
                RectF(cx, cy - circleD / 2f, cx + circleD, cy + circleD / 2f)
            } else null
            Geo(main, circ, rad, innerW, innerH, e, circleD)
        } else {
            val main = RectF(pad, pad, pad + mainW, pad + mainH)
            val circ = if (circleD > 0.5f) {
                val cx = pad + mainW + shapeGap * sc
                val cy = pad + mainH / 2f
                RectF(cx, cy - circleD / 2f, cx + circleD, cy + circleD / 2f)
            } else null
            Geo(main, circ, rad, innerW, innerH, e, circleD)
        }
    }

    /** Largeur réelle de la forme (pilule + cercle) en px, sans la marge d'ombre. */
    fun currentShapeWidthPx(): Int = try { computeGeo().innerW.toInt() } catch (_: Throwable) { 0 }

    /** Hauteur totale de la forme (px), sans la marge d'ombre. */
    fun currentShapeHeightPx(): Int = try { computeGeo().innerH.toInt() } catch (_: Throwable) { 0 }

    /** Bornes de la pilule/carte dans la vue (px) : utile aux tests de géométrie. */
    fun currentMainRectPx(): RectF = RectF(computeGeo().main)

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    // ================================================================ rendu

    override fun onDraw(canvas: Canvas) {
        val geo = computeGeo()
        val main = geo.main
        if (main.width() <= 1f || main.height() <= 1f) return
        mainRect = main
        circleRect = geo.circle
        hitRects.clear()
        val e = geo.e
        val contentT = ((e - 0.55f) / 0.38f).coerceIn(0f, 1f)
        val miniT = ((0.80f - e) / 0.28f).coerceIn(0f, 1f)
        val st = effectiveDrawnState()
        val primary = primaryActivity()

        // 1. Ombre discrète (Canvas pur, aucun flou système).
        drawShadow(canvas, main, geo.radius)

        // 2. AGSL uniquement pour le thème « Verre ».
        val glass = theme == IslandTheme.GLASS && ensureShaderReady()
        if (glass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applyGlassEffect(main, geo.radius, e)
        } else if (glassEffectInstalled) {
            clearGlassEffect()
        }

        // 3. Corps noir opaque + fin liseré.
        buildShape(path, main, geo.radius)
        drawBody(canvas, path, main)
        drawRim(canvas, main, geo.radius)

        // 4. Contenu compact (identité à gauche, info vivante à droite).
        if (miniT > 0.01f && primary != null) {
            canvas.save()
            canvas.clipPath(path)
            drawCompact(canvas, main, primary, (miniT * 255f).toInt())
            canvas.restore()
        }

        // 5. Carte élargie.
        if (contentT > 0.01f && st != IslandState.COLLAPSED) {
            canvas.save()
            canvas.clipPath(path)
            val a = (contentT * 255f).toInt()
            if (st == IslandState.NOTIFICATION && notifications.isNotEmpty()) {
                drawNotificationCard(canvas, main, a)
            } else if (primary != null) {
                drawExpanded(canvas, main, primary, a)
            }
            canvas.restore()
        }

        // 6. Seconde activité : cercle détaché (présentation minimale).
        geo.circle?.let { cr ->
            val cr2 = cr.width() / 2f
            tmpPath.reset()
            tmpPath.addRoundRect(cr, cr2, cr2, Path.Direction.CW)
            drawShadow(canvas, cr, cr2)
            drawBody(canvas, tmpPath, cr)
            drawRim(canvas, cr, cr2)
            canvas.save()
            canvas.clipPath(tmpPath)
            secondaryActivity()?.let { drawMinimal(canvas, cr, it, ((1f - e).coerceIn(0f, 1f) * 255f).toInt()) }
            canvas.restore()
        }

        // 7. Onde animée : uniquement si une activité vivante est visible.
        if (shouldAnimate(primary)) scheduleNextFrame()
    }

    private fun buildShape(p: Path, rect: RectF, r: Float) {
        p.reset()
        val rr = r.coerceIn(0f, min(rect.width(), rect.height()) / 2f)
        p.addRoundRect(rect, rr, rr, Path.Direction.CW)
    }

    private fun drawShadow(canvas: Canvas, rect: RectF, r: Float) {
        val rr = r.coerceIn(0f, min(rect.width(), rect.height()) / 2f)
        shadowPaint.shader = null
        for (i in 2 downTo 1) {
            val grow = dp(i * 1.3f * sizeScale)
            tmpRect.set(rect.left - grow, rect.top - grow * 0.3f + dp(2.5f * sizeScale), rect.right + grow, rect.bottom + grow + dp(2.5f * sizeScale))
            shadowPaint.color = Color.argb(if (i == 2) 10 else 18, 0, 0, 0)
            canvas.drawRoundRect(tmpRect, rr + grow, rr + grow, shadowPaint)
        }
    }

    private fun drawBody(canvas: Canvas, shape: Path, rect: RectF) {
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        canvas.drawPath(shape, fillPaint)
        bodyPaint.color = when (theme) {
            IslandTheme.GLASS -> 0xF505070C.toInt()
            else -> 0xFF000000.toInt()
        }
        canvas.drawPath(shape, bodyPaint)
        if (theme != IslandTheme.APPLE_BLACK) {
            canvas.save()
            canvas.clipPath(shape)
            gradPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.46f,
                intArrayOf(if (theme == IslandTheme.GLASS) 0x24BFE3FF else 0x2200E5FF, 0x00000000),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            canvas.restore()
        }
    }

    private fun drawRim(canvas: Canvas, rect: RectF, r: Float) {
        val sw = dp(rimThicknessDp).coerceIn(dp(0.7f), dp(2.6f))
        rimPaint.strokeWidth = sw
        when (theme) {
            IslandTheme.APPLE_BLACK -> {
                rimPaint.shader = null
                rimPaint.color = 0x24FFFFFF
            }
            IslandTheme.GLASS -> {
                rimPaint.shader = null
                rimPaint.color = 0x66FFFFFF
            }
            IslandTheme.NEON -> {
                rimPaint.shader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(0xFF00E5FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFB388FF.toInt()),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
                )
            }
        }
        val inset = sw / 2f
        tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
        canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
    }

    private fun kindAccent(kind: ActivityKind): Int = when (kind) {
        ActivityKind.TIMER -> orangeIos
        ActivityKind.NAVIGATION -> blueIos
        ActivityKind.CALL -> greenIos
        ActivityKind.RECORDING -> redIos
        ActivityKind.HOTSPOT -> greenIos
        else -> white
    }

    // ================================================================ helpers dessin

    private fun drawText(
        c: Canvas,
        s: String,
        x: Float,
        baseline: Float,
        sizeDp: Float,
        bold: Boolean,
        color: Int,
        alpha: Int = 255,
        align: Paint.Align = Paint.Align.LEFT,
        tabular: Boolean = false,
        medium: Boolean = false,
        maxWidth: Float = -1f,
    ) {
        if (s.isEmpty()) return
        tp.typeface = if (bold) boldTf else if (medium) mediumTf else regularTf
        tp.textSize = dp(sizeDp * sizeScale)
        tp.color = color
        tp.alpha = alpha.coerceIn(0, 255)
        tp.textAlign = align
        tp.fontFeatureSettings = if (tabular) "tnum" else null
        val out = if (maxWidth > 0f) ellipsizeText(s, tp, maxWidth) else s
        c.drawText(out, x, baseline, tp)
    }

    private fun measure(s: String, sizeDp: Float, bold: Boolean, medium: Boolean = false, tabular: Boolean = false): Float {
        tp.typeface = if (bold) boldTf else if (medium) mediumTf else regularTf
        tp.textSize = dp(sizeDp * sizeScale)
        tp.fontFeatureSettings = if (tabular) "tnum" else null
        return tp.measureText(s)
    }

    private fun drawDrawable(c: Canvas, d: Drawable, cx: Float, cy: Float, sizePx: Float, tint: Int?, alpha: Int) {
        val half = sizePx / 2f
        val save = c.save()
        try {
            d.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            val oldAlpha = d.alpha
            val oldFilter = d.colorFilter
            d.alpha = alpha.coerceIn(0, 255)
            if (tint != null) {
                if (cachedAccentColor != tint || cachedAccentFilter == null) {
                    cachedAccentColor = tint
                    cachedAccentFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
                }
                d.colorFilter = cachedAccentFilter
            }
            d.draw(c)
            d.alpha = oldAlpha
            d.colorFilter = oldFilter
        } catch (_: Throwable) {
        } finally {
            c.restoreToCount(save)
        }
    }

    private fun drawBitmapRounded(canvas: Canvas, bmp: Bitmap, dst: RectF, corner: Float, alpha: Int) {
        tmpPath.reset()
        tmpPath.addRoundRect(dst, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(tmpPath)
        bitmapPaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
        bitmapPaint.alpha = 255
        canvas.restore()
    }

    private fun roundRect(c: Canvas, rect: RectF, r: Float, color: Int, alpha: Int = 255) {
        fillPaint.shader = null
        fillPaint.color = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        c.drawRoundRect(rect, r, r, fillPaint)
    }

    /** Onde animée (barres verticales arrondies). [phase] 0..1 ; immobile si [animated] = false. */
    private fun drawWaveform(c: Canvas, left: Float, right: Float, cy: Float, heightPx: Float, color: Int, alpha: Int, animated: Boolean, bars: Int = 5) {
        if (right - left < dp(6f)) return
        val gap = (right - left) / (bars * 2f - 1f).coerceAtLeast(1f)
        val bw = gap.coerceAtLeast(dp(1.8f))
        val phase = if (animated && !previewMode) ((SystemClock.uptimeMillis() % 1400L) / 1400f) else 0.35f
        val h = dp(heightPx)
        for (i in 0 until bars) {
            val shape = if (animated) {
                (0.28f + 0.72f * abs(sin((phase * 2.0 * Math.PI + i * 0.85).toFloat()))).coerceIn(0.22f, 1f)
            } else {
                val fixed = floatArrayOf(0.42f, 0.78f, 0.56f, 0.92f, 0.50f)
                fixed[i % fixed.size]
            }
            val bh = (h * shape).coerceAtLeast(dp(2.5f))
            val x = left + i * (bw + gap)
            tmpRect.set(x, cy - bh / 2f, x + bw, cy + bh / 2f)
            roundRect(c, tmpRect, bw / 2f, color, alpha)
        }
    }

    // ---------------------------------------------------------------- glyphes

    private fun drawKindGlyph(c: Canvas, kind: ActivityKind, cx: Float, cy: Float, sizePx: Float, color: Int, alpha: Int) {
        val s = sizePx
        val a = alpha.coerceIn(0, 255)
        val col = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        when (kind) {
            ActivityKind.MUSIC -> {
                fillPaint.shader = null
                fillPaint.color = col
                c.drawCircle(cx - s * 0.16f, cy + s * 0.30f, s * 0.16f, fillPaint)
                c.drawCircle(cx + s * 0.24f, cy + s * 0.22f, s * 0.14f, fillPaint)
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.11f
                strokePaint.strokeCap = Paint.Cap.ROUND
                c.drawLine(cx - s * 0.02f, cy + s * 0.28f, cx - s * 0.02f, cy - s * 0.34f, strokePaint)
                c.drawLine(cx + s * 0.38f, cy + s * 0.20f, cx + s * 0.38f, cy - s * 0.42f, strokePaint)
                strokePaint.strokeWidth = s * 0.12f
                c.drawLine(cx - s * 0.02f, cy - s * 0.34f, cx + s * 0.38f, cy - s * 0.42f, strokePaint)
            }
            ActivityKind.TIMER -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.10f
                c.drawCircle(cx, cy + s * 0.06f, s * 0.34f, strokePaint)
                c.drawLine(cx - s * 0.12f, cy - s * 0.42f, cx + s * 0.12f, cy - s * 0.42f, strokePaint)
                c.drawLine(cx, cy - s * 0.42f, cx, cy - s * 0.30f, strokePaint)
                c.drawLine(cx, cy + s * 0.06f, cx, cy - s * 0.14f, strokePaint)
                c.drawLine(cx, cy + s * 0.06f, cx + s * 0.14f, cy + s * 0.16f, strokePaint)
            }
            ActivityKind.NAVIGATION -> {
                fillPaint.shader = null
                fillPaint.color = col
                tmpPath.reset()
                tmpPath.moveTo(cx, cy - s * 0.48f)
                tmpPath.lineTo(cx + s * 0.40f, cy + s * 0.44f)
                tmpPath.lineTo(cx, cy + s * 0.20f)
                tmpPath.lineTo(cx - s * 0.40f, cy + s * 0.44f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActivityKind.CALL -> {
                // Combiné de téléphone classique (tracé Material « call », échelle 18 unités).
                fillPaint.shader = null
                fillPaint.color = col
                val k = s / 18f
                fun px(v: Float) = cx + (v - 12f) * k
                fun py(v: Float) = cy + (v - 12f) * k
                tmpPath.reset()
                tmpPath.moveTo(px(6.62f), py(10.79f))
                tmpPath.cubicTo(px(8.06f), py(13.62f), px(10.38f), py(15.93f), px(13.21f), py(17.38f))
                tmpPath.lineTo(px(15.41f), py(15.18f))
                tmpPath.cubicTo(px(15.68f), py(14.91f), px(16.08f), py(14.82f), px(16.43f), py(14.94f))
                tmpPath.cubicTo(px(17.55f), py(15.31f), px(18.76f), py(15.51f), px(20.0f), py(15.51f))
                tmpPath.cubicTo(px(20.55f), py(15.51f), px(21f), py(15.96f), px(21f), py(16.51f))
                tmpPath.lineTo(px(21f), py(20f))
                tmpPath.cubicTo(px(21f), py(20.55f), px(20.55f), py(21f), px(20f), py(21f))
                tmpPath.cubicTo(px(10.61f), py(21f), px(3f), py(13.39f), px(3f), py(4f))
                tmpPath.cubicTo(px(3f), py(3.45f), px(3.45f), py(3f), px(4f), py(3f))
                tmpPath.lineTo(px(7.5f), py(3f))
                tmpPath.cubicTo(px(8.05f), py(3f), px(8.5f), py(3.45f), px(8.5f), py(4f))
                tmpPath.cubicTo(px(8.5f), py(5.25f), px(8.7f), py(6.45f), px(9.07f), py(7.57f))
                tmpPath.cubicTo(px(9.18f), py(7.92f), px(9.10f), py(8.31f), px(8.82f), py(8.59f))
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActivityKind.RECORDING -> {
                fillPaint.shader = null
                fillPaint.color = col
                tmpRect.set(cx - s * 0.17f, cy - s * 0.48f, cx + s * 0.17f, cy + s * 0.06f)
                c.drawRoundRect(tmpRect, s * 0.17f, s * 0.17f, fillPaint)
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.10f
                tmpRect.set(cx - s * 0.30f, cy - s * 0.18f, cx + s * 0.30f, cy + s * 0.22f)
                c.drawArc(tmpRect, 0f, 180f, false, strokePaint)
                c.drawLine(cx, cy + s * 0.22f, cx, cy + s * 0.44f, strokePaint)
                c.drawLine(cx - s * 0.22f, cy + s * 0.44f, cx + s * 0.22f, cy + s * 0.44f, strokePaint)
            }
            ActivityKind.HOTSPOT -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.11f
                c.drawCircle(cx - s * 0.16f, cy, s * 0.24f, strokePaint)
                c.drawCircle(cx + s * 0.16f, cy, s * 0.24f, strokePaint)
            }
            ActivityKind.GENERIC -> {
                fillPaint.shader = null
                fillPaint.color = col
                tmpRect.set(cx - s * 0.40f, cy - s * 0.40f, cx + s * 0.40f, cy + s * 0.40f)
                c.drawRoundRect(tmpRect, s * 0.18f, s * 0.18f, fillPaint)
            }
        }
    }

    private enum class ActionGlyph { STOP, PAUSE, PLAY, MUTE, SPEAKER, HANGUP, NEXT, CLOSE, OPEN, CHECK }

    private fun actionGlyph(title: String): ActionGlyph {
        val t = title.lowercase()
        return when {
            t.contains("raccroch") || t.contains("hang") || t.contains("end") -> ActionGlyph.HANGUP
            t.contains("muet") || t.contains("mute") -> ActionGlyph.MUTE
            t.contains("haut-parleur") || t.contains("speaker") || t.contains("audio") -> ActionGlyph.SPEAKER
            t.contains("arrêt") || t.contains("arret") || t.contains("stop") || t.contains("termin") -> ActionGlyph.STOP
            t.contains("pause") || t.contains("suspend") -> ActionGlyph.PAUSE
            t.contains("reprend") || t.contains("lecture") || t.contains("play") -> ActionGlyph.PLAY
            t.contains("suivant") || t.contains("next") || t.contains("ouvrir") || t.contains("open") -> ActionGlyph.NEXT
            t.contains("fermer") || t.contains("close") -> ActionGlyph.CLOSE
            t.contains("ok") || t.contains("valider") || t.contains("terminé") -> ActionGlyph.CHECK
            else -> ActionGlyph.OPEN
        }
    }

    private fun isRedAction(title: String): Boolean {
        val t = title.lowercase()
        return t.contains("raccroch") || t.contains("hang") || t.contains("end") || t.contains("arrêt") || t.contains("arret") || t.contains("stop") || (t.contains("fermer") && t.contains("appel"))
    }

    private fun drawActionGlyph(c: Canvas, g: ActionGlyph, cx: Float, cy: Float, sizePx: Float, color: Int, alpha: Int) {
        val s = sizePx
        val col = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        fillPaint.shader = null
        fillPaint.color = col
        strokePaint.color = col
        strokePaint.strokeWidth = s * 0.14f
        when (g) {
            ActionGlyph.STOP -> {
                tmpRect.set(cx - s * 0.28f, cy - s * 0.28f, cx + s * 0.28f, cy + s * 0.28f)
                c.drawRoundRect(tmpRect, s * 0.08f, s * 0.08f, fillPaint)
            }
            ActionGlyph.PAUSE -> {
                tmpRect.set(cx - s * 0.28f, cy - s * 0.32f, cx - s * 0.08f, cy + s * 0.32f)
                c.drawRoundRect(tmpRect, s * 0.05f, s * 0.05f, fillPaint)
                tmpRect.set(cx + s * 0.08f, cy - s * 0.32f, cx + s * 0.28f, cy + s * 0.32f)
                c.drawRoundRect(tmpRect, s * 0.05f, s * 0.05f, fillPaint)
            }
            ActionGlyph.PLAY -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.24f, cy - s * 0.34f)
                tmpPath.lineTo(cx + s * 0.34f, cy)
                tmpPath.lineTo(cx - s * 0.24f, cy + s * 0.34f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActionGlyph.MUTE -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.38f, cy - s * 0.14f)
                tmpPath.lineTo(cx - s * 0.18f, cy - s * 0.14f)
                tmpPath.lineTo(cx + s * 0.08f, cy - s * 0.38f)
                tmpPath.lineTo(cx + s * 0.08f, cy + s * 0.38f)
                tmpPath.lineTo(cx - s * 0.18f, cy + s * 0.14f)
                tmpPath.lineTo(cx - s * 0.38f, cy + s * 0.14f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
                strokePaint.strokeWidth = s * 0.11f
                c.drawLine(cx + s * 0.20f, cy - s * 0.22f, cx + s * 0.48f, cy + s * 0.22f, strokePaint)
                c.drawLine(cx + s * 0.48f, cy - s * 0.22f, cx + s * 0.20f, cy + s * 0.22f, strokePaint)
            }
            ActionGlyph.SPEAKER -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.40f, cy - s * 0.14f)
                tmpPath.lineTo(cx - s * 0.20f, cy - s * 0.14f)
                tmpPath.lineTo(cx + s * 0.06f, cy - s * 0.38f)
                tmpPath.lineTo(cx + s * 0.06f, cy + s * 0.38f)
                tmpPath.lineTo(cx - s * 0.20f, cy + s * 0.14f)
                tmpPath.lineTo(cx - s * 0.40f, cy + s * 0.14f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
                strokePaint.strokeWidth = s * 0.10f
                c.drawArc(RectF(cx - s * 0.02f, cy - s * 0.28f, cx + s * 0.34f, cy + s * 0.28f), -50f, 100f, false, strokePaint)
                c.drawArc(RectF(cx - s * 0.02f, cy - s * 0.44f, cx + s * 0.52f, cy + s * 0.44f), -50f, 100f, false, strokePaint)
            }
            ActionGlyph.HANGUP -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.46f, cy + s * 0.16f)
                tmpPath.cubicTo(cx - s * 0.28f, cy - s * 0.22f, cx + s * 0.28f, cy - s * 0.22f, cx + s * 0.46f, cy + s * 0.16f)
                tmpPath.lineTo(cx + s * 0.24f, cy + s * 0.32f)
                tmpPath.cubicTo(cx + s * 0.12f, cy + s * 0.06f, cx - s * 0.12f, cy + s * 0.06f, cx - s * 0.24f, cy + s * 0.32f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActionGlyph.NEXT -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.30f, cy - s * 0.34f)
                tmpPath.lineTo(cx + s * 0.30f, cy)
                tmpPath.lineTo(cx - s * 0.30f, cy + s * 0.34f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
                strokePaint.strokeWidth = s * 0.11f
            }
            ActionGlyph.CLOSE -> {
                strokePaint.strokeWidth = s * 0.14f
                c.drawLine(cx - s * 0.28f, cy - s * 0.28f, cx + s * 0.28f, cy + s * 0.28f, strokePaint)
                c.drawLine(cx + s * 0.28f, cy - s * 0.28f, cx - s * 0.28f, cy + s * 0.28f, strokePaint)
            }
            ActionGlyph.CHECK -> {
                strokePaint.strokeWidth = s * 0.15f
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.34f, cy + s * 0.02f)
                tmpPath.lineTo(cx - s * 0.08f, cy + s * 0.28f)
                tmpPath.lineTo(cx + s * 0.36f, cy - s * 0.28f)
                c.drawPath(tmpPath, strokePaint)
            }
            ActionGlyph.OPEN -> {
                strokePaint.strokeWidth = s * 0.13f
                c.drawLine(cx - s * 0.26f, cy, cx + s * 0.26f, cy, strokePaint)
                c.drawLine(cx + s * 0.04f, cy - s * 0.22f, cx + s * 0.28f, cy, strokePaint)
                c.drawLine(cx + s * 0.04f, cy + s * 0.22f, cx + s * 0.28f, cy, strokePaint)
            }
        }
    }

    private fun drawPlayPause(c: Canvas, cx: Float, cy: Float, sizePx: Float, playing: Boolean, color: Int, alpha: Int) {
        val s = sizePx
        val col = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        fillPaint.shader = null
        fillPaint.color = col
        if (playing) {
            tmpRect.set(cx - s * 0.32f, cy - s * 0.38f, cx - s * 0.08f, cy + s * 0.38f)
            c.drawRoundRect(tmpRect, s * 0.06f, s * 0.06f, fillPaint)
            tmpRect.set(cx + s * 0.08f, cy - s * 0.38f, cx + s * 0.32f, cy + s * 0.38f)
            c.drawRoundRect(tmpRect, s * 0.06f, s * 0.06f, fillPaint)
        } else {
            tmpPath.reset()
            tmpPath.moveTo(cx - s * 0.26f, cy - s * 0.40f)
            tmpPath.lineTo(cx + s * 0.38f, cy)
            tmpPath.lineTo(cx - s * 0.26f, cy + s * 0.40f)
            tmpPath.close()
            c.drawPath(tmpPath, fillPaint)
        }
    }

    private fun drawSkipGlyph(c: Canvas, cx: Float, cy: Float, sizePx: Float, forward: Boolean, color: Int, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        val col = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        fillPaint.shader = null
        fillPaint.color = col
        val s = sizePx / 2f
        val dir = if (forward) 1f else -1f
        for (k in 0 until 2) {
            val ox = (-s * 0.56f + k * s * 0.68f) * dir
            tmpPath.reset()
            tmpPath.moveTo(cx + ox - dir * s * 0.36f, cy - s * 0.74f)
            tmpPath.lineTo(cx + ox + dir * s * 0.42f, cy)
            tmpPath.lineTo(cx + ox - dir * s * 0.36f, cy + s * 0.74f)
            tmpPath.close()
            c.drawPath(tmpPath, fillPaint)
        }
        val barX = cx + dir * s * 0.98f
        tmpRect.set(barX - dp(1.2f), cy - s * 0.74f, barX + dp(1.2f), cy + s * 0.74f)
        c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
    }

    // ================================================================ compact

    private fun drawCompact(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val cy = rect.centerY()
        val leadLeft = rect.left + dp(12f * sc)
        val leadW = dp(26f * sc)
        val leadCx = leadLeft + leadW / 2f
        val trailRight = rect.right - dp(12f * sc)
        val trailW = dp(38f * sc)
        val trailLeft = trailRight - trailW
        val now = SystemClock.elapsedRealtime()
        val live = alpha.coerceIn(0, 255)

        when (a.kind) {
            ActivityKind.MUSIC -> {
                val artSize = dp(24f * sc)
                if (a.art != null) {
                    bmpRect.set(leadCx - artSize / 2f, cy - artSize / 2f, leadCx + artSize / 2f, cy + artSize / 2f)
                    drawBitmapRounded(canvas, a.art, bmpRect, dp(6f * sc), live)
                } else {
                    drawKindGlyph(canvas, ActivityKind.MUSIC, leadCx, cy, dp(19f * sc), white, live)
                }
                drawWaveform(canvas, trailLeft, trailRight, cy, 14f * sc, white, live, animated = a.playing, bars = 5)
            }
            ActivityKind.TIMER -> {
                drawKindGlyph(canvas, ActivityKind.TIMER, leadCx, cy, dp(19f * sc), orangeIos, live)
                drawText(canvas, formatDuration(a.timerMs(now)), trailRight, baseline(14f * sc, cy), 14f, true, white, live, Paint.Align.RIGHT, tabular = true)
            }
            ActivityKind.NAVIGATION -> {
                drawKindGlyph(canvas, ActivityKind.NAVIGATION, leadCx, cy, dp(19f * sc), blueIos, live)
                drawText(canvas, a.compactText.ifBlank { "GPS" }, trailRight, baseline(13.5f * sc, cy), 13.5f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.CALL -> {
                drawKindGlyph(canvas, ActivityKind.CALL, leadCx, cy, dp(18f * sc), greenIos, live)
                drawText(canvas, formatDuration(a.timerMs(now)), trailRight, baseline(14f * sc, cy), 14f, true, white, live, Paint.Align.RIGHT, tabular = true)
            }
            ActivityKind.RECORDING -> {
                drawKindGlyph(canvas, ActivityKind.RECORDING, leadCx, cy, dp(18f * sc), redIos, live)
                drawWaveform(canvas, trailLeft, trailRight, cy, 14f * sc, redIos, live, animated = a.timerRunning, bars = 5)
            }
            ActivityKind.HOTSPOT -> {
                drawKindGlyph(canvas, ActivityKind.HOTSPOT, leadCx, cy, dp(18f * sc), greenIos, live)
                drawText(canvas, a.compactText.ifBlank { "ON" }, trailRight, baseline(13f * sc, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) {
                    drawDrawable(canvas, a.glyph, leadCx, cy, dp(19f * sc), white, live)
                } else {
                    val letter = (a.appLabel.ifBlank { a.title }).take(1).uppercase().ifBlank { "A" }
                    drawText(canvas, letter, leadCx, baseline(15f * sc, cy), 15f, true, white, live, Paint.Align.CENTER)
                }
                if (a.compactText.isNotBlank()) {
                    drawText(canvas, a.compactText, trailRight, baseline(13f * sc, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
                }
            }
        }
    }

    private fun baseline(sizeDp: Float, cy: Float): Float {
        tp.typeface = boldTf
        tp.textSize = dp(sizeDp)
        return cy - (tp.descent() + tp.ascent()) / 2f
    }

    private fun drawMinimal(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val live = alpha.coerceIn(0, 255)
        val sc = sizeScale
        when (a.kind) {
            ActivityKind.MUSIC -> {
                val size = dp(24f * sc).coerceAtMost(rect.width() * 0.62f)
                if (a.art != null) {
                    bmpRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                    drawBitmapRounded(canvas, a.art, bmpRect, dp(6f * sc), live)
                } else {
                    drawKindGlyph(canvas, ActivityKind.MUSIC, cx, cy, dp(17f * sc), white, live)
                }
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) drawDrawable(canvas, a.glyph, cx, cy, dp(18f * sc), white, live)
                else {
                    val letter = (a.appLabel.ifBlank { a.title }).take(1).uppercase().ifBlank { "A" }
                    drawText(canvas, letter, cx, baseline(14f * sc, cy), 14f, true, white, live, Paint.Align.CENTER)
                }
            }
            else -> drawKindGlyph(canvas, a.kind, cx, cy, dp(16f * sc), kindAccent(a.kind), live)
        }
    }

    // ================================================================ cartes élargies

    private fun drawExpanded(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        when (a.kind) {
            ActivityKind.MUSIC -> drawMusicCard(canvas, rect, a, alpha)
            ActivityKind.TIMER -> drawTimerCard(canvas, rect, a, alpha)
            ActivityKind.NAVIGATION -> drawNavigationCard(canvas, rect, a, alpha)
            ActivityKind.CALL -> drawCallCard(canvas, rect, a, alpha)
            ActivityKind.RECORDING -> drawRecordingCard(canvas, rect, a, alpha)
            ActivityKind.HOTSPOT -> drawHotspotCard(canvas, rect, a, alpha)
            ActivityKind.GENERIC -> drawGenericCard(canvas, rect, a, alpha)
        }
    }

    private fun drawMusicCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        val artSize = dp(56f * sc)
        bmpRect.set(left, top, left + artSize, top + artSize)
        if (a.art != null) {
            drawBitmapRounded(canvas, a.art, bmpRect, dp(13f * sc), live)
        } else {
            roundRect(canvas, bmpRect, dp(13f * sc), 0xFF1C1C1E.toInt(), live)
            drawKindGlyph(canvas, ActivityKind.MUSIC, bmpRect.centerX(), bmpRect.centerY(), dp(26f * sc), white, live)
        }
        val textX = left + artSize + dp(12f * sc)
        val textRight = right
        drawText(canvas, a.title.ifBlank { "Lecture en cours" }, textX, top + dp(21f * sc), 17f, true, white, live, maxWidth = textRight - textX)
        drawText(canvas, a.subtitle.ifBlank { a.appLabel }, textX, top + dp(42f * sc), 13f, false, whiteSoft, live, maxWidth = textRight - textX)

        // Barre de progression
        val barY = top + artSize + dp(11f * sc)
        val barH = dp(3.5f * sc)
        seekTrackRect.set(left, barY, right, barY)
        val frac = (seekPreview ?: if (seekDrag) 0f else a.mediaProgress(now)).coerceIn(0f, 1f)
        tmpRect.set(left, barY - barH / 2f, right, barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, 0x3DFFFFFF, live)
        val px = left + (right - left) * frac
        tmpRect.set(left, barY - barH / 2f, px.coerceAtLeast(left + barH), barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, white, live)
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, 255, 255, 255)
        canvas.drawCircle(px, barY, dp(4.2f * sc), fillPaint)
        hitRects["media_seek"] = RectF(left - dp(6f * sc), barY - dp(16f * sc), right + dp(6f * sc), barY + dp(18f * sc))

        val elapsed = a.mediaElapsedMs(now)
        val remain = (a.durationMs - elapsed).coerceAtLeast(0L)
        drawText(canvas, formatDuration(elapsed), left, barY + dp(17f * sc), 10.5f, false, whiteDim, live, tabular = true)
        drawText(canvas, if (a.durationMs > 0L) "-" + formatDuration(remain) else "", right, barY + dp(17f * sc), 10.5f, false, whiteDim, live, Paint.Align.RIGHT, tabular = true)

        // Contrôles : glyphes blancs, sans gros rond blanc (style iPhone de la vidéo).
        val cy = rect.top + dp(120f * sc)
        val cx = rect.centerX()
        val spacing = dp(48f * sc)
        val prevX = cx - spacing
        val nextX = cx + spacing
        drawSkipGlyph(canvas, prevX, cy, dp(18f * sc), forward = false, color = white, alpha = if (a.canPrev) live else (live * 0.38f).toInt())
        drawPlayPause(canvas, cx, cy, dp(26f * sc), playing = a.playing, color = white, alpha = live)
        drawSkipGlyph(canvas, nextX, cy, dp(18f * sc), forward = true, color = white, alpha = if (a.canNext) live else (live * 0.38f).toInt())
        hitRects["media_prev"] = RectF(prevX - dp(22f * sc), cy - dp(22f * sc), prevX + dp(22f * sc), cy + dp(22f * sc))
        hitRects["media_play"] = RectF(cx - dp(26f * sc), cy - dp(24f * sc), cx + dp(26f * sc), cy + dp(24f * sc))
        hitRects["media_next"] = RectF(nextX - dp(22f * sc), cy - dp(22f * sc), nextX + dp(22f * sc), cy + dp(22f * sc))
    }

    private fun drawActionCircle(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        title: String,
        alpha: Int,
        key: String,
        labelSize: Float = 9.5f,
        labelMaxWidth: Float? = null,
    ) {
        val live = alpha.coerceIn(0, 255)
        val red = isRedAction(title)
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, Color.red(if (red) redIos else darkButton), Color.green(if (red) redIos else darkButton), Color.blue(if (red) redIos else darkButton))
        canvas.drawCircle(cx, cy, r, fillPaint)
        drawActionGlyph(canvas, actionGlyph(title), cx, cy, r * 0.95f, white, live)
        if (labelSize > 0f) {
            drawText(canvas, title, cx, cy + r + dp(13f * sizeScale), labelSize, false, whiteSoft, live, Paint.Align.CENTER, maxWidth = labelMaxWidth ?: (r * 2.6f))
        }
        hitRects[key] = RectF(cx - r - dp(6f), cy - r - dp(6f), cx + r + dp(6f), cy + r + dp(16f * sizeScale))
    }

    private fun drawActionRowRight(canvas: Canvas, rect: RectF, actions: List<ActivityAction>, cy: Float, alpha: Int, maxCount: Int = 3): Float {
        val sc = sizeScale
        val n = min(actions.size, maxCount)
        // 3 boutons (appel) : cercles compacts sans libellé, comme les contrôles d'appel iOS.
        val compact = n >= 3
        val r = dp((if (compact) 16f else 19f) * sc)
        val step = dp((if (compact) 43f else 48f) * sc)
        var leftMost = rect.right - dp(16f * sc)
        for (i in 0 until n) {
            val cx = rect.right - dp(16f * sc) - r - step * (n - 1 - i)
            leftMost = min(leftMost, cx - r)
            drawActionCircle(
                canvas, cx, cy, r, actions[i].title, alpha, "act$i",
                labelSize = if (compact) 0f else 9.5f,
                labelMaxWidth = step - dp(3f * sc),
            )
        }
        return leftMost - dp(10f * sc)
    }

    private fun drawTimerCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        drawKindGlyph(canvas, ActivityKind.TIMER, left + dp(10f * sc), top + dp(10f * sc), dp(20f * sc), orangeIos, live)
        drawText(canvas, a.appLabel.ifBlank { "Horloge" }.uppercase(), left + dp(28f * sc), top + dp(14f * sc), 10.5f, true, whiteDim, live)
        drawText(canvas, formatDuration(a.timerMs(now)), left, top + dp(58f * sc), 34f, true, white, live, tabular = true)
        val sub = a.subtitle.ifBlank { if (a.timerRunning) "En cours" else "En pause" }
        drawText(canvas, sub, left, top + dp(80f * sc), 11.5f, false, whiteSoft, live, maxWidth = rect.width() * 0.50f)
        if (a.actions.isNotEmpty()) {
            val cy = top + dp(44f * sc)
            drawActionRowRight(canvas, rect, a.actions, cy, live, maxCount = 3)
        }
    }

    private fun drawNavigationCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        drawKindGlyph(canvas, ActivityKind.NAVIGATION, left + dp(12f * sc), top + dp(12f * sc), dp(22f * sc), blueIos, live)
        val eta = a.compactText
        val etaW = if (eta.isNotBlank()) measure(eta, 17f, true, tabular = true) else 0f
        val titleX = left + dp(34f * sc)
        val titleMax = (right - etaW - dp(10f * sc)) - titleX
        drawText(canvas, a.title.ifBlank { "Navigation" }, titleX, top + dp(20f * sc), 17f, true, white, live, maxWidth = titleMax)
        if (eta.isNotBlank()) drawText(canvas, eta, right, top + dp(20f * sc), 17f, true, white, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, titleX, top + dp(41f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - titleX)
        val barY = top + dp(58f * sc)
        val frac = (a.progress ?: 0f).coerceIn(0f, 1f)
        val barH = dp(3.5f * sc)
        tmpRect.set(left, barY - barH / 2f, right, barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, 0x3DFFFFFF, live)
        if (frac > 0f) {
            tmpRect.set(left, barY - barH / 2f, left + (right - left) * frac, barY + barH / 2f)
            roundRect(canvas, tmpRect, barH / 2f, blueIos, live)
        }
        if (a.text.isNotBlank()) drawText(canvas, a.text, left, top + dp(82f * sc), 11.5f, false, whiteDim, live, maxWidth = right - left)
        if (a.actions.isNotEmpty()) {
            // Actions fournies par l'appli : petites pastilles en bas à droite.
            drawChipsBottom(canvas, rect, a.actions, live, "act", dp(11f * sc))
        }
    }

    private fun drawCallCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val initials = a.title.split(" ").mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("").ifBlank { "?" }
        val avR = dp(22f * sc)
        val avCx = left + avR
        val avCy = top + avR
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, Color.red(darkButton), Color.green(darkButton), Color.blue(darkButton))
        canvas.drawCircle(avCx, avCy, avR, fillPaint)
        drawText(canvas, initials, avCx, baseline(15f * sc, avCy), 15f, true, white, live, Paint.Align.CENTER)
        val textX = left + avR * 2f + dp(12f * sc)
        val n = min(a.actions.size, 3)
        val compact = n >= 3
        val actionR = dp((if (compact) 16f else 19f) * sc)
        val actionStep = dp((if (compact) 43f else 48f) * sc)
        val actionsLeft = rect.right - dp(16f * sc) - 2f * actionR - actionStep * (n - 1).coerceAtLeast(0)
        val textRight = if (n > 0) actionsLeft - dp(8f * sc) else rect.right - dp(16f * sc)
        drawText(canvas, a.title.ifBlank { "Appel" }, textX, top + dp(21f * sc), 17f, true, white, live, maxWidth = textRight - textX)
        val duration = formatDuration(a.timerMs(now))
        val status = if (compact) duration else listOf(a.subtitle, duration).filter { it.isNotBlank() }.joinToString(" · ")
        drawText(canvas, status, textX, top + dp(42f * sc), 12f, false, whiteSoft, live, maxWidth = textRight - textX, tabular = false)
        if (a.actions.isNotEmpty()) {
            drawActionRowRight(canvas, rect, a.actions, top + dp(28f * sc), live, maxCount = 3)
        }
    }

    private fun drawRecordingCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        drawKindGlyph(canvas, ActivityKind.RECORDING, left + dp(10f * sc), top + dp(10f * sc), dp(20f * sc), redIos, live)
        drawText(canvas, a.appLabel.ifBlank { "Enregistreur" }.uppercase(), left + dp(28f * sc), top + dp(14f * sc), 10.5f, true, whiteDim, live)
        drawText(canvas, formatDuration(a.timerMs(now)), left, top + dp(56f * sc), 30f, true, white, live, tabular = true)
        val actionsLeft = if (a.actions.isNotEmpty()) rect.right - dp(16f * sc) - dp(48f * sc) * min(a.actions.size, 2) - dp(8f * sc) else rect.right - dp(16f * sc)
        val waveLeft = rect.left + rect.width() * 0.46f
        drawWaveform(canvas, waveLeft, (actionsLeft - dp(8f * sc)).coerceAtLeast(waveLeft + dp(24f * sc)), top + dp(34f * sc), 20f * sc, redIos, live, animated = a.timerRunning, bars = 10)
        if (a.actions.isNotEmpty()) drawActionRowRight(canvas, rect, a.actions, top + dp(34f * sc), live, maxCount = 2)
    }

    private fun drawHotspotCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        drawKindGlyph(canvas, ActivityKind.HOTSPOT, left + dp(12f * sc), top + dp(12f * sc), dp(22f * sc), greenIos, live)
        val textX = left + dp(34f * sc)
        drawText(canvas, a.title.ifBlank { "Partage de connexion" }, textX, top + dp(20f * sc), 16f, true, white, live, maxWidth = right - textX - dp(36f * sc))
        drawText(canvas, a.text.ifBlank { a.subtitle }, textX, top + dp(41f * sc), 12f, false, whiteSoft, live, maxWidth = right - textX - dp(36f * sc))
        if (a.compactText.isNotBlank()) {
            drawText(canvas, a.compactText, right, top + dp(21f * sc), 21f, true, white, live, Paint.Align.RIGHT, tabular = true)
            drawText(canvas, "appareil(s)", right, top + dp(36f * sc), 9f, false, whiteDim, live, Paint.Align.RIGHT)
        }
        if (a.actions.isNotEmpty()) drawChipsBottom(canvas, rect, a.actions, live, "act", dp(12f * sc))
    }

    private fun drawGenericCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        val iconCx = left + dp(14f * sc)
        val iconCy = top + dp(14f * sc)
        if (a.glyph != null) {
            drawDrawable(canvas, a.glyph, iconCx, iconCy, dp(26f * sc), white, live)
        } else {
            val letter = (a.appLabel.ifBlank { a.title }).take(1).uppercase().ifBlank { "A" }
            drawText(canvas, letter, iconCx, iconCy + dp(8f * sc), 22f, true, white, live, Paint.Align.CENTER)
        }
        val textX = left + dp(40f * sc)
        drawText(canvas, a.appLabel.ifBlank { "Activité" }.uppercase(), textX, top + dp(8f * sc), 10f, true, whiteDim, live, maxWidth = right - textX)
        drawText(canvas, a.title.ifBlank { "Activité en cours" }, textX, top + dp(31f * sc), 16f, true, white, live, maxWidth = right - textX)
        if (a.text.isNotBlank()) drawText(canvas, a.text.replace('\n', ' '), textX, top + dp(51f * sc), 12f, false, whiteSoft, live, maxWidth = right - textX)
        if (a.progress != null) {
            val barY = top + dp(66f * sc)
            val barH = dp(3.5f * sc)
            tmpRect.set(left, barY - barH / 2f, right, barY + barH / 2f)
            roundRect(canvas, tmpRect, barH / 2f, 0x3DFFFFFF, live)
            tmpRect.set(left, barY - barH / 2f, left + (right - left) * a.progress.coerceIn(0f, 1f), barY + barH / 2f)
            roundRect(canvas, tmpRect, barH / 2f, white, live)
        }
        if (a.actions.isNotEmpty()) drawChipsBottom(canvas, rect, a.actions, live, "act", dp(12f * sc))
    }

    private fun drawChipsBottom(canvas: Canvas, rect: RectF, actions: List<ActivityAction>, alpha: Int, keyPrefix: String, bottomPad: Float) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val chipH = dp(28f * sc)
        var x = rect.left + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val top = rect.bottom - bottomPad - chipH
        val maxN = min(actions.size, 3)
        for (i in 0 until maxN) {
            val title = actions[i].title.ifBlank { "Action" }
            val avail = (right - x).coerceAtLeast(dp(40f))
            val w = (measure(title, 12f, true) + dp(24f * sc)).coerceIn(dp(52f * sc), min(avail, dp(150f * sc)))
            if (x + dp(52f * sc) > right) break
            tmpRect.set(x, top, x + w, top + chipH)
            roundRect(canvas, tmpRect, chipH / 2f, darkButton, live)
            drawText(canvas, title, x + w / 2f, top + chipH / 2f + dp(4.2f * sc), 12f, true, white, live, Paint.Align.CENTER, maxWidth = w - dp(16f * sc))
            hitRects["$keyPrefix$i"] = RectF(x, top - dp(4f * sc), x + w, top + chipH + dp(4f * sc))
            x += w + dp(8f * sc)
        }
    }

    private fun drawNotificationCard(canvas: Canvas, rect: RectF, alpha: Int) {
        val n = notifications.firstOrNull() ?: return
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        val iconCx = left + dp(14f * sc)
        val iconCy = top + dp(14f * sc)
        if (n.smallIcon != null) drawDrawable(canvas, n.smallIcon, iconCx, iconCy, dp(26f * sc), white, live)
        else drawText(canvas, n.badgeLetter.ifBlank { "?" }, iconCx, iconCy + dp(8f * sc), 21f, true, white, live, Paint.Align.CENTER)
        val textX = left + dp(40f * sc)
        drawText(canvas, n.appLabel.uppercase(), textX, top + dp(8f * sc), 10f, true, whiteDim, live, maxWidth = right - textX)
        drawText(canvas, n.title.ifBlank { "Notification" }, textX, top + dp(31f * sc), 16f, true, white, live, maxWidth = right - textX)
        if (n.text.isNotBlank()) drawText(canvas, n.text.replace('\n', ' '), textX, top + dp(51f * sc), 12f, false, whiteSoft, live, maxWidth = right - textX)
        if (n.actions.isNotEmpty()) drawChipsBottom(canvas, rect, n.actions.map { ActivityAction(it.title) }, live, "nact", dp(12f * sc))
    }

    // ================================================================ shader AGSL

    private fun ensureShaderReady(): Boolean {
        if (shaderChecked) return shaderOk
        shaderChecked = true
        if (!shaderEnabled || previewMode || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            shaderOk = false
            return false
        }
        return try {
            glassShader = RuntimeShader(GLASS_AGSL)
            shaderOk = true
            true
        } catch (_: Throwable) {
            glassShader = null
            shaderOk = false
            try { setRenderEffect(null) } catch (_: Throwable) {}
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyGlassEffect(rect: RectF, r: Float, e: Float) {
        val rs = glassShader ?: return
        val u = floatArrayOf(
            rect.centerX(), rect.centerY(), rect.width() / 2f, rect.height() / 2f,
            r, sheen, 0.5f, dp(15f * sizeScale), dp(9f * sizeScale),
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
            rs.setFloatUniform("refract", u[8])
            setRenderEffect(RenderEffect.createRuntimeShaderEffect(rs, "content"))
            lastGlassUniforms = u
            glassEffectInstalled = true
        } catch (_: Throwable) {
            try { setRenderEffect(null) } catch (_: Throwable) {}
            glassShader = null
            shaderOk = false
            glassEffectInstalled = false
            lastGlassUniforms = null
        }
        if (e < 0f) Unit
    }

    private fun clearGlassEffect() {
        try { setRenderEffect(null) } catch (_: Throwable) {}
        glassEffectInstalled = false
        lastGlassUniforms = null
    }

    private fun refreshGlassEffect() {
        if (previewMode) return
        if (!shaderEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (theme != IslandTheme.GLASS) {
            if (glassEffectInstalled) clearGlassEffect()
            return
        }
        if (!ensureShaderReady()) return
        if (width <= 0 || height <= 0) return
        val geo = computeGeo()
        if (geo.main.width() <= 1f || geo.main.height() <= 1f) return
        applyGlassEffect(geo.main, geo.radius, geo.e)
    }

    private var lastAnimAt: Long = 0L
    private fun shouldAnimate(primary: LiveActivity?): Boolean {
        if (previewMode || !isAttachedToWindow) return false
        if (primary?.animates() != true) return false
        // La carte musique ne dessine aucune onde : inutile d'animer quand elle est ouverte.
        // L'enregistrement garde son onde dans la pilule ET dans la carte.
        if (primary.kind == ActivityKind.MUSIC && effectiveExpansion() >= 0.80f) return false
        return true
    }

    private fun scheduleNextFrame() {
        val now = SystemClock.uptimeMillis()
        val wait = 33L - (now - lastAnimAt)
        if (wait > 0L) postInvalidateDelayed(wait) else { lastAnimAt = now; postInvalidateOnAnimation() }
    }

    // ================================================================ tactile

    private val mainHandler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longFired = false
    private var circlePressed = false
    private var pressedControl: String? = null
    private var seekDrag = false
    private var seekPreview: Float? = null
    private var swipeHandled = false

    private val longPressRunnable = Runnable {
        if (!moved && pressedControl == null && !longFired && !isExpandedTarget) {
            longFired = true
            val h = host ?: return@Runnable
            if (circlePressed) h.onExpandActivity(1) else h.onExpandActivity(0)
            invalidate()
        }
    }

    private fun cancelPendingLongPress() {
        mainHandler.removeCallbacks(longPressRunnable)
    }

    private fun cleanupTouch() {
        cancelPendingLongPress()
        pressedControl = null
        circlePressed = false
        seekDrag = false
        seekPreview = null
        invalidate()
    }

    private fun seekFractionAt(x: Float): Float {
        val w = seekTrackRect.width()
        if (w <= 0f) return 0f
        return ((x - seekTrackRect.left) / w).coerceIn(0f, 1f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = host ?: return false
        if (previewMode) return false
        val x = event.x
        val y = event.y
        val main = mainRect
        val circ = circleRect
        val slop = dp(2f)
        val inMain = main.width() > 0f && x >= main.left - slop && x <= main.right + slop && y >= main.top - slop && y <= main.bottom + slop
        val inCircle = circ != null && x >= circ.left - slop && x <= circ.right + slop && y >= circ.top - slop && y <= circ.bottom + slop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!inMain && !inCircle) return false
                downX = x; downY = y
                moved = false; longFired = false; swipeHandled = false
                pressedControl = null; seekDrag = false; seekPreview = null
                circlePressed = inCircle && !inMain
                if (isExpandedTarget && inMain) {
                    for ((key, r) in hitRects) {
                        if (r.contains(x, y)) {
                            pressedControl = key
                            if (key == "media_seek") {
                                seekDrag = true
                                seekPreview = seekFractionAt(x)
                            }
                            break
                        }
                    }
                }
                if (isExpandedTarget) {
                    // Un appui long sur une carte déjà ouverte ne fait rien de plus.
                    if (pressedControl == null) cancelPendingLongPress() else cancelPendingLongPress()
                } else if (primaryActivity() != null || circlePressed) {
                    mainHandler.postDelayed(longPressRunnable, 380L)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX
                val dy = y - downY
                if (pressedControl != null && (abs(dx) > dp(12f) || abs(dy) > dp(12f))) {
                    pressedControl = null
                    cancelPendingLongPress()
                    moved = true
                    seekDrag = false
                    seekPreview = null
                }
                if (seekDrag) {
                    seekPreview = seekFractionAt(x)
                    invalidate()
                    return true
                }
                if (longFired) return true
                if (!isExpandedTarget) {
                    if (!swipeHandled && abs(dx) > dp(16f) && abs(dx) > abs(dy) * 1.2f) {
                        swipeHandled = true
                        cleanupTouch()
                        val second = hasSecondIsland()
                        if (second) h.onSwitchActivity()
                        else h.onHideActivity(if (circlePressed) 1 else 0)
                        return true
                    }
                } else if (downY - y > dp(14f) && abs(dy) > abs(dx) * 1.1f) {
                    cleanupTouch()
                    h.onCollapse()
                    return true
                }
                if (abs(dx) > dp(8f) || abs(dy) > dp(8f)) moved = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelPendingLongPress()
                if (swipeHandled) {
                    swipeHandled = false
                    return true
                }
                val key = pressedControl
                if (seekDrag || key == "media_seek") {
                    val f = seekFractionAt(x)
                    val act = primaryActivity()
                    cleanupTouch()
                    if (act?.kind == ActivityKind.MUSIC) h.onMediaCommand(MediaCommand.SEEK, f)
                    return true
                }
                if (key != null && hitRects[key]?.contains(x, y) == true) {
                    cleanupTouch()
                    when {
                        key == "media_play" -> h.onMediaCommand(MediaCommand.PLAY_PAUSE, null)
                        key == "media_prev" -> h.onMediaCommand(MediaCommand.PREV, null)
                        key == "media_next" -> h.onMediaCommand(MediaCommand.NEXT, null)
                        key.startsWith("act") -> key.removePrefix("act").toIntOrNull()?.let { h.onActivityAction(0, it) }
                        key.startsWith("nact") -> {
                            val idx = key.removePrefix("nact").toIntOrNull() ?: 0
                            val n = notifications.firstOrNull()
                            if (n != null) h.onNotificationAction(n.key, idx)
                        }
                    }
                    return true
                }
                val wasLong = longFired
                val wasMoved = moved
                val wasCircle = circlePressed
                cleanupTouch()
                if (wasLong) return true
                if (!wasMoved) {
                    if (isExpandedTarget) {
                        if (effectiveDrawnState() == IslandState.NOTIFICATION && notifications.isNotEmpty()) {
                            h.onOpenNotification(notifications.first().key)
                        } else {
                            h.onOpenActivity(0)
                        }
                    } else if (wasCircle && hasSecondIsland()) {
                        h.onOpenActivity(1)
                    } else if (primaryActivity() != null) {
                        h.onOpenActivity(0)
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cleanupTouch()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
