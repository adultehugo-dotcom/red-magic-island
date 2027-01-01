package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.annotation.RequiresApi
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.hugo.redmagicisland.R
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.data.MediaCommand

/**
 * L'île : une vue unique dessinée au Canvas en accélération matérielle.
 *
 * Rendu par défaut « Noir Apple » : pilule NOIRE OPAQUE (#000000), coins continus, fin liseré clair
 * sur le bord haut, ombre portée douce dessous, texte et icônes blancs. Aucun flou système, aucun
 * trou : rien du contenu de l'appli ni de la barre réelle ne peut se lire à travers.
 *
 * Thèmes : « Noir Apple » (Canvas pur, aucun RenderEffect), « Verre » (AGSL : réfraction de bord
 * SANS dispersion chromatique, reflets discrets, grain), « Néon » (corps noir, bord cyan/violet,
 * accents cyan, texte blanc).
 *
 * Arrangements : « Barre noire intégrée », « Île seule », « Priorité notifications », « Deux îles »
 * (pilule + cercle détaché, glissement horizontal pour échanger les deux activités).
 */
class IslandView(context: Context) : View(context) {

    interface Host {
        fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float)
        fun onTap()
        fun onCollapse()
        fun onCommand(cmd: MediaCommand, seekFraction: Float?)
        fun onSwitchView()
        fun onSwitchActivity() {}
        fun onCircleTap() {}
        fun onNotificationAction(key: String, actionIndex: Int) {}
    }

    enum class ActivityKind { MEDIA, NOTIF0, NOTIF1 }

    var host: Host? = null

    // ---------------------------------------------------------------- données
    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { if (field != v) { field = v; invalidate() } }
    var media: MediaState = MediaState()
        set(v) { if (field != v) { field = v; invalidate() } }
    var notifications: List<ActiveNotification> = emptyList()
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Conservé pour compatibilité : aucun flou d'arrière-plan système n'est jamais utilisé. */
    var blurEnabled: Boolean = false

    // ---------------------------------------------------------------- apparence
    var theme: IslandTheme = IslandTheme.APPLE_BLACK
        set(v) {
            if (field != v) {
                field = v
                refreshGlassEffect()
                invalidate()
            }
        }
    var arrangement: IslandArrangement = IslandArrangement.INTEGRATED_BAR
        set(v) {
            if (field != v) {
                field = v
                if (!previewMode && state == IslandState.COLLAPSED) applyExpansion(0f) else invalidate()
            }
        }
    var sizeScale: Float = 1f
        set(v) {
            if (field != v) {
                field = v
                if (!previewMode) applyExpansion(expansion) else invalidate()
            }
        }
    var rimThicknessDp: Float = 1.1f
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    /** Dans l'arrangement « Deux îles », quelle activité est dans la pilule (false = principale). */
    var secondSwapped: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    // ---------------------------------------------------------------- mode aperçu (dans l'appli / tests JVM)
    var previewMode: Boolean = false
        set(v) { field = v; invalidate() }
    var previewState: IslandState = IslandState.COLLAPSED
        set(v) { if (field != v) { field = v; invalidate() } }
    var previewExpansion: Float = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    var previewTwoIslands: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var previewMediaPlaying: Boolean = true
    /** Maquette : place la capsule tout en haut (y = 0) au lieu de 6 dp, comme sur le vrai appareil. */
    var previewTopAtZero: Boolean = false

    /** Largeur de l'écran en px (fournie par le service) et largeur maximale de l'île étirée. */
    var screenWidthPx: Float = 0f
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

    private var sheen = -0.25f
    private var sheenAnim: SpringAnimation? = null
    private val sheenProp = object : FloatPropertyCompat<IslandView>("sheen") {
        override fun getValue(v: IslandView): Float = v.sheen
        override fun setValue(v: IslandView, value: Float) { v.sheen = value; v.refreshGlassEffect(); v.invalidate() }
    }

    // ---------------------------------------------------------------- shader AGSL (thème Verre uniquement)
    private var glassShader: RuntimeShader? = null
    private var shaderChecked = false
    private var shaderOk = false
    private var lastGlassUniforms: FloatArray? = null
    private var glassEffectInstalled = false
    /** Permet aux captures JVM (sans moteur graphique matériel) de forcer le rendu Canvas. */
    var shaderEnabled: Boolean = true

    // ---------------------------------------------------------------- mesures
    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * d
    private val pad = dp(8f)
    private val shapeGap = 8f
    private val density get() = d

    // ---------------------------------------------------------------- pinceaux
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

    private val path = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val bmpRect = RectF()
    private val hitRects = HashMap<String, RectF>()
    private var shownNotifKey: String = ""
    private var circleRect: RectF? = null
    private var mainRect: RectF = RectF()

    private var cachedKey: String = ""
    private var cachedSpec: IslandSpec? = null
    private var cachedPainter: StatusRowPainter? = null

    private fun style(): Pair<IslandSpec, StatusRowPainter> {
        val key = "${theme.name}|$sizeScale|$rimThicknessDp"
        if (key != cachedKey || cachedSpec == null || cachedPainter == null) {
            val sp = specFor(theme, sizeScale, rimThicknessDp)
            cachedSpec = sp
            cachedPainter = StatusRowPainter(context, sp)
            cachedKey = key
        }
        return cachedSpec!! to cachedPainter!!
    }

    // ================================================================ activités (deux îles)

    private fun activities(): List<ActivityKind> {
        val out = ArrayList<ActivityKind>(3)
        if (media.active) out.add(ActivityKind.MEDIA)
        if (notifications.isNotEmpty()) {
            out.add(ActivityKind.NOTIF0)
            if (notifications.size >= 2) out.add(ActivityKind.NOTIF1)
        }
        if (previewMode && previewTwoIslands) {
            if (out.none { it == ActivityKind.MEDIA }) out.add(0, ActivityKind.MEDIA)
            if (out.none { it == ActivityKind.NOTIF0 }) out.add(ActivityKind.NOTIF0)
        }
        return out
    }

    /** true si l'arrangement « Deux îles » a bien deux activités à montrer (pilule + cercle). */
    fun hasSecondIsland(): Boolean = pairAvailable()

    private fun pairAvailable(): Boolean {
        if (previewMode) {
            if (previewTwoIslands) return true
            if (arrangement != IslandArrangement.TWO_ISLANDS) return false
        }
        if (arrangement != IslandArrangement.TWO_ISLANDS) return false
        return activities().size >= 2
    }

    fun primaryKind(): ActivityKind {
        val a = activities()
        if (a.isEmpty()) return ActivityKind.MEDIA
        return if (secondSwapped && a.size > 1) a[1] else a[0]
    }

    fun secondaryKind(): ActivityKind? {
        val a = activities()
        if (a.size < 2) return null
        return if (secondSwapped) a[0] else a[1]
    }

    /** État à afficher pour l'activité actuellement dans la pilule (deux îles). */
    fun primaryState(): IslandState =
        if (primaryKind() == ActivityKind.MEDIA) IslandState.MEDIA else IslandState.NOTIFICATION

    fun swapActivities() {
        secondSwapped = !secondSwapped
        invalidate()
    }

    private fun shownNotification(): ActiveNotification? {
        return when (primaryKind()) {
            ActivityKind.NOTIF1 -> notifications.getOrNull(1) ?: notifications.firstOrNull()
            else -> notifications.firstOrNull()
        }
    }

    // ================================================================ API publique

    fun setState(newState: IslandState, animate: Boolean = true) {
        if (newState != IslandState.COLLAPSED) {
            drawnState = newState
            hitRects.clear()
        }
        state = newState
        val target = if (newState == IslandState.COLLAPSED) 0f else 1f
        if (!animate || previewMode) {
            spring?.cancel()
            sheenAnim?.cancel()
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
        expansion = v.coerceIn(-0.03f, 1.07f)
        if (previewMode) {
            invalidate()
            return
        }
        val geo = computeGeo()
        val winW = (geo.innerW + 2f * pad).toInt().coerceAtLeast(1)
        val winH = (geo.innerH + 2f * pad).toInt().coerceAtLeast(1)
        // Aucun rayon de flou système n'est transmis.
        host?.onIslandGeometry(winW, winH, 0, expansion)
        refreshGlassEffect()
        invalidate()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private class Geo(
        val main: RectF,
        val circle: RectF?,
        val radius: Float,
        val innerW: Float,
        val innerH: Float,
        val e: Float,
    )

    private fun stateHeightDp(st: IslandState): Float = when (st) {
        IslandState.COLLAPSED -> 31f
        IslandState.STATUS -> 40f
        IslandState.MEDIA -> 94f
        IslandState.NOTIFICATION -> 92f
    }

    private fun effectiveExpansion(): Float = if (previewMode) previewExpansion else expansion
    private fun effectiveDrawnState(): IslandState = if (previewMode) previewState else drawnState

    private fun computeGeo(): Geo {
        val e = effectiveExpansion().coerceIn(0f, 1.07f)
        val eC = e.coerceIn(0f, 1f)
        val drawn = effectiveDrawnState()
        val pair = pairAvailable()
        val pairTop = pair && (previewMode && previewTwoIslands || arrangement == IslandArrangement.TWO_ISLANDS)

        val collapsedH = dp(31f * sizeScale)
        val expandedH = dp(stateHeightDp(drawn) * sizeScale)
        val mainH = lerp(collapsedH, expandedH, eC)

        val screenW = when {
            previewMode -> width.toFloat().coerceAtLeast(dp(120f))
            screenWidthPx > 0f -> screenWidthPx
            else -> width.toFloat()
        }
        val marginDp = if (pairTop) 10f
        else LayoutPolicy.expandedMarginDp(arrangement, drawn, false)
        val expW = (screenW - 2f * dp(marginDp)).coerceAtLeast(dp(120f))
        val gap = dp(shapeGap * sizeScale)

        val collapsedMainW = if (pair) dp(62f * sizeScale) else dp(110f * sizeScale)
        val collapsedCircle = if (pair) collapsedH else 0f
        val expandedCircle = if (pair) dp(46f * sizeScale) else 0f
        val expandedMainW = if (pair) (expW - gap - expandedCircle).coerceAtLeast(dp(120f)) else expW
        val mainW = lerp(collapsedMainW, expandedMainW, eC)
        val circleD = lerp(collapsedCircle, expandedCircle, eC)
        val innerW = mainW + if (pair) gap + circleD else 0f
        val innerH = maxOf(mainH, circleD)

        val spec = style().first
        val rad: Float = when (drawn) {
            IslandState.COLLAPSED, IslandState.STATUS -> mainH / 2f
            else -> minOf(mainH / 2f, dp(spec.cardRadiusDp * sizeScale))
        }

        return if (previewMode) {
            val top = if (previewTopAtZero) 0f else dp(6f)
            val left = (width - innerW) / 2f
            val main = RectF(left, top, left + mainW, top + mainH)
            val circ = if (pair && circleD > 0.5f) {
                val cx = left + mainW + gap
                RectF(cx, top + (mainH - circleD) / 2f, cx + circleD, top + (mainH - circleD) / 2f + circleD)
            } else null
            Geo(main, circ, rad, innerW, innerH, e)
        } else {
            val main = RectF(pad, pad, pad + mainW, pad + mainH)
            val circ = if (pair && circleD > 0.5f) {
                val cx = pad + mainW + gap
                RectF(cx, pad + (mainH - circleD) / 2f, cx + circleD, pad + (mainH - circleD) / 2f + circleD)
            } else null
            Geo(main, circ, rad, innerW, innerH, e)
        }
    }

    /** Largeur réelle de la forme (capsule + cercle détaché) en px, sans la marge d'ombre. */
    fun currentShapeWidthPx(): Int = try { computeGeo().innerW.toInt() } catch (_: Throwable) { 0 }

    // ================================================================ rendu

    override fun onDraw(canvas: Canvas) {
        val geo = computeGeo()
        val main = geo.main
        if (main.width() <= 1f || main.height() <= 1f) return
        mainRect = main
        circleRect = geo.circle
        val (spec, painter) = style()
        val e = geo.e.coerceAtLeast(0f)
        val r = geo.radius
        val contentT = ((e - 0.55f) / 0.37f).coerceIn(0f, 1f)
        val miniT = ((0.80f - e) / 0.25f).coerceIn(0f, 1f)

        // 1. Ombre portée douce sous la forme (Canvas pur, jamais de flou système).
        drawShadow(canvas, main, r)

        // 2. Effet de verre AGSL : thème « Verre » uniquement.
        val glass = spec.refraction && ensureShaderReady()
        if (glass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applyGlassEffect(main, r, spec, e)
        } else if (glassEffectInstalled) {
            clearGlassEffect()
        }

        // 3. Forme principale : corps noir opaque + lumière de courbure.
        buildShape(path, main, r)
        drawBody(canvas, path, main, spec)

        // 4. Contenu, découpé à la forme.
        if (contentT > 0.01f && effectiveDrawnState() != IslandState.COLLAPSED) {
            val a = (contentT * 255f).toInt()
            canvas.save()
            canvas.clipPath(path)
            when (effectiveDrawnState()) {
                IslandState.STATUS -> {
                    val m = dp(14f * sizeScale)
                    painter.drawRow(
                        canvas,
                        main.left + dp(12f * sizeScale),
                        main.centerX(),
                        main.centerX(),
                        main.right - dp(12f * sizeScale),
                        main.centerY(),
                        snapshot,
                        notifications,
                        dotsMode = false,
                        alpha = a,
                    )
                    if (m <= 0f) Unit
                }
                IslandState.MEDIA -> drawMedia(canvas, main, a, painter, spec)
                IslandState.NOTIFICATION -> drawNotification(canvas, main, a, painter, spec)
                IslandState.COLLAPSED -> {}
            }
            canvas.restore()
        }
        if (miniT > 0.01f) {
            val a = (miniT * 255f).toInt()
            canvas.save()
            canvas.clipPath(path)
            drawCollapsed(canvas, main, a, painter, spec)
            canvas.restore()
        }

        // 5. Reflet de verre en Canvas si l'AGSL n'est pas disponible (jamais sur l'état replié).
        if (spec.sheen && !glass && e > 0.45f) drawGlassSheen(canvas, main, r)

        // 6. Liseré net (dégradé vertical propre au thème).
        drawRim(canvas, main, r, spec)

        // 7. Seconde île : cercle détaché (arrangement « Deux îles »).
        geo.circle?.let { cr ->
            val cr2 = cr.width() / 2f
            tmpPath.reset()
            tmpPath.addRoundRect(cr, cr2, cr2, Path.Direction.CW)
            drawShadow(canvas, cr, cr2)
            drawBody(canvas, tmpPath, cr, spec)
            drawRim(canvas, cr, cr2, spec)
            canvas.save()
            canvas.clipPath(tmpPath)
            drawCircleGlyph(canvas, cr, 255, painter, spec)
            canvas.restore()
        }
    }

    private fun buildShape(p: Path, rect: RectF, r: Float) {
        p.reset()
        val rr = r.coerceIn(0f, minOf(rect.width(), rect.height()) / 2f)
        p.addRoundRect(rect, rr, rr, Path.Direction.CW)
    }

    private fun drawShadow(canvas: Canvas, rect: RectF, r: Float) {
        val rr = r.coerceIn(0f, minOf(rect.width(), rect.height()) / 2f)
        shadowPaint.shader = null
        for (i in 4 downTo 1) {
            val grow = dp(i * 1.7f * sizeScale)
            tmpRect.set(rect.left - grow, rect.top - grow * 0.4f + dp(3.2f * sizeScale), rect.right + grow, rect.bottom + grow + dp(3.2f * sizeScale))
            shadowPaint.color = Color.argb(6 + (4 - i) * 5, 0, 0, 0)
            canvas.drawRoundRect(tmpRect, rr + grow, rr + grow, shadowPaint)
        }
    }

    private fun drawBody(canvas: Canvas, shape: Path, rect: RectF, spec: IslandSpec) {
        // Base noire opaque : même en thème « Verre », rien du contenu derrière n'est lisible.
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        canvas.drawPath(shape, fillPaint)
        bodyPaint.color = spec.bodyColor
        canvas.drawPath(shape, bodyPaint)
        canvas.save()
        canvas.clipPath(shape)
        // Légère courbure de lumière : plus clair en haut, nul à 45 %.
        gradPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.top + rect.height() * 0.46f,
            intArrayOf(spec.innerGlow, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect, gradPaint)
        if (spec.theme == IslandTheme.GLASS) {
            gradPaint.shader = RadialGradient(
                rect.left + rect.width() * 0.20f, rect.top, rect.width() * 0.52f,
                intArrayOf(0x1A7FD4FF, 0x00000000), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
        }
        canvas.restore()
    }

    private fun drawRim(canvas: Canvas, rect: RectF, r: Float, spec: IslandSpec) {
        val sw = dp(spec.rimDp).coerceIn(dp(0.7f), dp(2.6f))
        rimPaint.strokeWidth = sw
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(spec.rimTop, spec.rimMid, spec.rimBottom),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        val inset = sw / 2f
        tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        val rr = minOf(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
        canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
    }

    private fun drawGlassSheen(canvas: Canvas, rect: RectF, r: Float) {
        val cx = rect.left + (sheen.coerceIn(-0.3f, 1.3f) + 0.15f) * rect.width()
        val half = rect.width() * 0.16f
        canvas.save()
        buildShape(tmpPath, rect, r)
        canvas.clipPath(tmpPath)
        fillPaint.shader = LinearGradient(
            cx - half, rect.top, cx + half, rect.bottom,
            intArrayOf(0x00FFFFFF, 0x0DFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect, fillPaint)
        fillPaint.shader = null
        canvas.restore()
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
            shaderOk
        } catch (t: Throwable) {
            // FRAGILE-OS: un shader AGSL refusé par le moteur graphique ne doit jamais casser l'île.
            glassShader = null
            shaderOk = false
            try { setRenderEffect(null) } catch (_: Throwable) {}
            false
        }
    }

    /**
     * Pose les uniformes puis RECRÉE le RenderEffect : Android copie les uniformes au moment de
     * createRuntimeShaderEffect. Un seul échantillon dans le shader : aucune dispersion chromatique.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyGlassEffect(rect: RectF, r: Float, spec: IslandSpec, e: Float) {
        val rs = glassShader ?: return
        val u = floatArrayOf(
            rect.centerX(), rect.centerY(), rect.width() / 2f, rect.height() / 2f,
            r, sheen, spec.grain, dp(15f * sizeScale), dp(9f * sizeScale),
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
        } catch (t: Throwable) {
            // FRAGILE-OS: shader refusé → repli Canvas sans réfraction, jamais d'écran vide.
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
        val spec = style().first
        if (!spec.refraction) {
            if (glassEffectInstalled) clearGlassEffect()
            return
        }
        if (!ensureShaderReady()) return
        if (width <= 0 || height <= 0) return
        val geo = computeGeo()
        if (geo.main.width() <= 1f || geo.main.height() <= 1f) return
        applyGlassEffect(geo.main, geo.radius, spec, geo.e)
    }

    // ================================================================ contenu : replié

    private fun drawCollapsed(canvas: Canvas, rect: RectF, alpha: Int, painter: StatusRowPainter, spec: IslandSpec) {
        // Repliée : au plus un mini indicateur média (pochette ou note). Jamais d'heure, de batterie
        // ni de notification. En « Deux îles », la pilule peut être vide : le cercle porte l'activité 2.
        val primary = primaryKind()
        if (primary != ActivityKind.MEDIA || !media.active) return
        val size = dp(22f * sizeScale)
        val cx = rect.centerX()
        val cy = rect.centerY()
        bmpRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
        val art = media.art
        if (art != null) {
            drawBitmapRounded(canvas, art, bmpRect, dp(7f * sizeScale), alpha)
        } else {
            painter.drawOwnIcon(canvas, R.drawable.ic_music, cx, cy, dp(15f * sizeScale), alpha)
        }
    }

    private fun drawCircleGlyph(canvas: Canvas, rect: RectF, alpha: Int, painter: StatusRowPainter, spec: IslandSpec) {
        val sec = secondaryKind() ?: return
        val cx = rect.centerX()
        val cy = rect.centerY()
        when (sec) {
            ActivityKind.MEDIA -> {
                val art = media.art
                if (art != null && media.active) {
                    val size = dp(19f * sizeScale).coerceAtMost(rect.width() * 0.56f)
                    bmpRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                    drawBitmapRounded(canvas, art, bmpRect, dp(6f * sizeScale), alpha)
                } else {
                    painter.drawOwnIcon(canvas, R.drawable.ic_music, cx, cy, dp(13f * sizeScale).coerceAtMost(rect.width() * 0.5f), alpha)
                }
            }
            ActivityKind.NOTIF0, ActivityKind.NOTIF1 -> {
                painter.drawOwnIcon(canvas, R.drawable.ic_bell, cx, cy, dp(13f * sizeScale).coerceAtMost(rect.width() * 0.5f), alpha)
            }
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

    // ================================================================ contenu : carte média

    private fun drawMedia(canvas: Canvas, rect: RectF, alpha: Int, painter: StatusRowPainter, spec: IslandSpec) {
        val m = media
        hitRects.clear()
        val a = alpha.coerceIn(0, 255)
        val w = rect.width()
        val h = rect.height()
        val compact = w < dp(316f * sizeScale)
        val sc = sizeScale
        val rowCy = rect.centerY() - dp(4f * sc)
        val progressY = rect.bottom - dp(12f * sc)

        // Pochette / vignette
        val artSize = dp(if (compact) 50f else 62f) * sc
        val artLeft = rect.left + dp(if (compact) 10f else 13f) * sc
        val artTop = rect.centerY() - dp(4f * sc) - artSize / 2f
        bmpRect.set(artLeft, artTop, artLeft + artSize, artTop + artSize)
        val art = m.art
        if (art != null) {
            drawBitmapRounded(canvas, art, bmpRect, dp(13f * sc), a)
        } else {
            fillPaint.shader = null
            fillPaint.color = Color.argb((a * 0.10f).toInt(), 255, 255, 255)
            canvas.drawRoundRect(bmpRect, dp(13f * sc), dp(13f * sc), fillPaint)
            painter.drawOwnIcon(canvas, R.drawable.ic_music, bmpRect.centerX(), bmpRect.centerY(), dp(24f * sc), a)
        }

        // Boutons transport (dimensions adaptées à la largeur : jamais de texte écrasé).
        val playR = dp(if (compact) 17f else 19f) * sc
        val rightEdge = rect.right - dp(if (compact) 10f else 14f) * sc
        val nextCx = rightEdge - dp(9f * sc)
        val playCx = nextCx - dp(9f * sc) - dp(if (compact) 6f else 9f) * sc - playR
        val prevCx = playCx - playR - dp(if (compact) 6f else 9f) * sc - dp(9f * sc)
        val switchCx = prevCx - dp(9f * sc) - dp(12f * sc)

        if (!compact) {
            painter.drawOwnIcon(canvas, R.drawable.ic_bell, switchCx, rowCy, dp(13f * sc), (a * 0.95f).toInt())
            hitRects["switch"] = RectF(switchCx - dp(15f * sc), rowCy - dp(20f * sc), switchCx + dp(15f * sc), rowCy + dp(20f * sc))
        }

        // Cercle lecture/pause
        fillPaint.shader = null
        fillPaint.color = Color.argb(a, Color.red(spec.playBg), Color.green(spec.playBg), Color.blue(spec.playBg))
        canvas.drawCircle(playCx, rowCy, playR, fillPaint)
        fillPaint.color = Color.argb(a, Color.red(spec.playInk), Color.green(spec.playInk), Color.blue(spec.playInk))
        if (m.playing) {
            val bw = playR * 0.22f
            val bh = playR * 0.78f
            tmpRect.set(playCx - playR * 0.30f, rowCy - bh / 2f, playCx - playR * 0.30f + bw, rowCy + bh / 2f)
            canvas.drawRoundRect(tmpRect, bw * 0.3f, bw * 0.3f, fillPaint)
            tmpRect.set(playCx + playR * 0.30f - bw, rowCy - bh / 2f, playCx + playR * 0.30f, rowCy + bh / 2f)
            canvas.drawRoundRect(tmpRect, bw * 0.3f, bw * 0.3f, fillPaint)
        } else {
            tmpPath.reset()
            tmpPath.moveTo(playCx - playR * 0.26f, rowCy - playR * 0.44f)
            tmpPath.lineTo(playCx + playR * 0.44f, rowCy)
            tmpPath.lineTo(playCx - playR * 0.26f, rowCy + playR * 0.44f)
            tmpPath.close()
            canvas.drawPath(tmpPath, fillPaint)
        }
        hitRects["play"] = RectF(playCx - playR - dp(5f * sc), rowCy - playR - dp(7f * sc), playCx + playR + dp(5f * sc), rowCy + playR + dp(7f * sc))

        drawSkip(canvas, nextCx, rowCy, dp(14f * sc), forward = true, color = spec.text, alpha = if (m.canNext) a else (a * 0.42f).toInt())
        drawSkip(canvas, prevCx, rowCy, dp(14f * sc), forward = false, color = spec.text, alpha = if (m.canPrev) a else (a * 0.42f).toInt())
        hitRects["next"] = RectF(nextCx - dp(16f * sc), rowCy - dp(22f * sc), nextCx + dp(16f * sc), rowCy + dp(22f * sc))
        hitRects["prev"] = RectF(prevCx - dp(16f * sc), rowCy - dp(22f * sc), prevCx + dp(16f * sc), rowCy + dp(22f * sc))

        // Titre + artiste : ellipse propre « … » sur UNE ligne, jamais de coupure sèche.
        val textX = artLeft + artSize + dp(10f * sc)
        val textRight = if (compact) prevCx - dp(10f * sc) else switchCx - dp(11f * sc)
        val textMax = (textRight - textX).coerceAtLeast(dp(24f))
        val titlePaint = painter.titlePaint()
        if (compact) titlePaint.textSize = dp(14f * sc)
        val artistPaint = painter.artistPaint()
        if (compact) artistPaint.textSize = dp(11.5f * sc)
        val title = m.title.ifBlank { "Lecture en cours" }
        val artist = m.artist
        val titleY = rowCy - dp(9f * sc)
        val artistY = rowCy + dp(10f * sc)
        painter.drawText(canvas, ellipsizeText(title, titlePaint, textMax), textX, titleY - (titlePaint.descent() + titlePaint.ascent()) / 2f, titlePaint, a)
        if (artist.isNotBlank()) {
            painter.drawText(canvas, ellipsizeText(artist, artistPaint, textMax), textX, artistY - (artistPaint.descent() + artistPaint.ascent()) / 2f, artistPaint, (a * 0.94f).toInt())
        }

        // Barre de progression
        val barLeft = rect.left + dp(if (compact) 10f else 13f) * sc
        val barRight = rect.right - dp(if (compact) 10f else 13f) * sc
        val barH = dp(3.2f * sc)
        val frac = seekPreview ?: if (m.durationMs > 0L) m.progress() else 0f
        fillPaint.shader = null
        fillPaint.color = Color.argb((a * 0.28f).toInt(), 255, 255, 255)
        tmpRect.set(barLeft, progressY - barH / 2f, barRight, progressY + barH / 2f)
        canvas.drawRoundRect(tmpRect, barH, barH, fillPaint)
        val px = barLeft + (barRight - barLeft) * frac.coerceIn(0f, 1f)
        fillPaint.color = Color.argb(a, Color.red(spec.accent), Color.green(spec.accent), Color.blue(spec.accent))
        tmpRect.set(barLeft, progressY - barH / 2f, px.coerceAtLeast(barLeft + barH), progressY + barH / 2f)
        canvas.drawRoundRect(tmpRect, barH, barH, fillPaint)
        canvas.drawCircle(px, progressY, dp(4.2f * sc), fillPaint)
        hitRects["seek"] = RectF(barLeft - dp(6f * sc), progressY - dp(14f * sc), barRight + dp(6f * sc), progressY + dp(14f * sc))
    }

    private fun drawSkip(canvas: Canvas, cx: Float, cy: Float, size: Float, forward: Boolean, color: Int, alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        fillPaint.shader = null
        fillPaint.color = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        val s = size / 2f
        val dir = if (forward) 1f else -1f
        for (k in 0 until 2) {
            val ox = (-s * 0.62f + k * s * 0.74f) * dir
            tmpPath.reset()
            tmpPath.moveTo(cx + ox - dir * s * 0.38f, cy - s * 0.72f)
            tmpPath.lineTo(cx + ox + dir * s * 0.42f, cy)
            tmpPath.lineTo(cx + ox - dir * s * 0.38f, cy + s * 0.72f)
            tmpPath.close()
            canvas.drawPath(tmpPath, fillPaint)
        }
        val barX = cx + dir * s * 0.98f
        tmpRect.set(barX - dp(1.2f), cy - s * 0.74f, barX + dp(1.2f), cy + s * 0.74f)
        canvas.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), fillPaint)
    }

    // ================================================================ contenu : carte notification

    private fun drawNotification(canvas: Canvas, rect: RectF, alpha: Int, painter: StatusRowPainter, spec: IslandSpec) {
        hitRects.clear()
        val n = shownNotification() ?: return
        shownNotifKey = n.key
        val a = alpha.coerceIn(0, 255)
        val sc = sizeScale
        val h = rect.height()
        val compact = rect.width() < dp(316f * sizeScale)

        // Tuile icône de l'appli (icône système teintée, ou pastille lettre colorée).
        val tile = dp(44f * sc)
        val tileLeft = rect.left + dp(12f * sc)
        val tileTop = rect.centerY() - dp(5f * sc) - tile / 2f
        bmpRect.set(tileLeft, tileTop, tileLeft + tile, tileTop + tile)
        fillPaint.shader = null
        fillPaint.color = 0xFF161A22.toInt()
        canvas.drawRoundRect(bmpRect, dp(12f * sc), dp(12f * sc), fillPaint)
        val icon = n.smallIcon
        val iconCx = bmpRect.centerX()
        val iconCy = bmpRect.centerY()
        if (icon != null) {
            painter.drawGlyph(canvas, icon, iconCx, iconCy, dp(22f * sc), a)
        } else {
            val letter = n.badgeLetter.ifBlank { (n.appLabel.ifBlank { n.packageName }).take(1).uppercase() }
            fillPaint.color = Color.argb(a, Color.red(n.badgeColor), Color.green(n.badgeColor), Color.blue(n.badgeColor))
            canvas.drawCircle(iconCx, iconCy, dp(15f * sc), fillPaint)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = spec.typeface
                textSize = dp(15f * sc)
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(letter.ifBlank { "?" }, iconCx, iconCy - (lp.descent() + lp.ascent()) / 2f, lp)
        }

        val actions = n.actions.take(2)
        val actionW = if (actions.isNotEmpty() && !compact) dp(84f * sc) else 0f
        val rightEdge = rect.right - dp(12f * sc)
        val textX = tileLeft + tile + dp(10f * sc)
        val textRight = rightEdge - (if (actionW > 0f) actionW + dp(8f * sc) else dp(28f * sc))
        val textW = (textRight - textX).coerceAtLeast(dp(30f))

        // Ligne 1 : nom de l'appli + points des autres notifications.
        val appPaint = painter.appPaint()
        val appName = n.appLabel.ifBlank { n.packageName }.ifBlank { "Notification" }.uppercase()
        val others = (notifications.size - 1).coerceAtLeast(0)
        val dotR = dp(2.5f * sc)
        val dotGap = dp(4f * sc)
        val dotsCount = minOf(others, 3)
        var dotsW = if (dotsCount > 0) dotsCount * (dotR * 2f) + (dotsCount - 1) * (dotGap - dotR * 2f).coerceAtLeast(0f) + dp(6f * sc) else 0f
        if (dotsCount > 0) dotsW = dotsCount * dotR * 2f + (dotsCount - 1) * dp(3f * sc) + dp(6f * sc)
        val y1 = rect.top + dp(23f * sc)
        painter.drawText(canvas, ellipsizeText(appName, appPaint, (textW - dotsW).coerceAtLeast(dp(20f))), textX, y1, appPaint, (a * 0.92f).toInt())
        if (dotsCount > 0) {
            val ax = textX + appPaint.measureText(ellipsizeText(appName, appPaint, (textW - dotsW).coerceAtLeast(dp(20f)))) + dp(6f * sc)
            for (i in 0 until dotsCount) {
                fillPaint.color = if (i == 0) Color.argb(a, Color.red(spec.dotOn), Color.green(spec.dotOn), Color.blue(spec.dotOn))
                else Color.argb((a * 0.5f).toInt(), Color.red(spec.dotOff), Color.green(spec.dotOff), Color.blue(spec.dotOff))
                canvas.drawCircle(ax + dotR + i * (dotR * 2f + dp(3f * sc)), y1 - dp(3f * sc), dotR, fillPaint)
            }
            if (others > 3) {
                val plus = "+${others - 3}"
                val tp = painter.chipPaint()
                tp.textSize = dp(9f * sc)
                painter.drawText(canvas, plus, ax + dotsCount * (dotR * 2f + dp(3f * sc)) + dp(1f * sc), y1, tp, (a * 0.9f).toInt())
            }
        }

        // Ligne 2 : titre (une ligne, ellipse propre).
        val titlePaint = painter.titlePaint()
        if (compact) titlePaint.textSize = dp(14f * sc)
        val y2 = rect.top + dp(43f * sc)
        painter.drawText(canvas, ellipsizeText(n.title.ifBlank { "Notification" }, titlePaint, textW), textX, y2, titlePaint, a)

        // Ligne 3 : extrait (une ligne, ellipse propre).
        val bodyPaint = painter.bodyPaint()
        if (compact) bodyPaint.textSize = dp(11.5f * sc)
        val y3 = rect.top + dp(62f * sc)
        if (n.text.isNotBlank()) {
            painter.drawText(canvas, ellipsizeText(n.text.replace('\n', ' '), bodyPaint, textW), textX, y3, bodyPaint, (a * 0.94f).toInt())
        }

        // Actions ou bouton de bascule vers la barre d'état.
        if (actions.isNotEmpty() && actionW > 0f) {
            val chipPaint = painter.chipPaint()
            val chipH = dp(26f * sc)
            val gap = dp(4f * sc)
            val total = actions.size * chipH + (actions.size - 1) * gap
            var top = rect.centerY() - dp(2f * sc) - total / 2f
            for ((i, act) in actions.withIndex()) {
                val left = rightEdge - actionW
                bmpRect.set(left, top, rightEdge, top + chipH)
                fillPaint.color = 0xFF232833.toInt()
                canvas.drawRoundRect(bmpRect, chipH / 2f, chipH / 2f, fillPaint)
                val txt = ellipsizeText(act.title, chipPaint, actionW - dp(14f * sc))
                painter.drawText(canvas, txt, left + (actionW - chipPaint.measureText(txt)) / 2f, top + chipH / 2f - (chipPaint.descent() + chipPaint.ascent()) / 2f, chipPaint, a)
                hitRects["act$i"] = RectF(left, top, rightEdge, top + chipH)
                top += chipH + gap
            }
        } else if (!compact) {
            val sw = rightEdge - dp(11f * sc)
            painter.drawOwnIcon(canvas, R.drawable.ic_bell, sw, rect.centerY() - dp(4f * sc), dp(14f * sc), (a * 0.95f).toInt())
            hitRects["switch"] = RectF(sw - dp(16f * sc), rect.centerY() - dp(24f * sc), sw + dp(16f * sc), rect.centerY() + dp(16f * sc))
        }
        if (h <= 0f) Unit
    }

    // ================================================================ tactile

    private var downX = 0f
    private var downY = 0f
    private var pressedAction: String? = null
    private var circlePressed = false
    private var seekDrag = false
    private var seekPreview: Float? = null
    private var moved = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val h = host ?: return false
        if (previewMode) return false
        val x = event.x
        val y = event.y
        val main = mainRect
        val circ = circleRect
        val inMain = x >= main.left - dp(2f) && x <= main.right + dp(2f) && y >= main.top - dp(2f) && y <= main.bottom + dp(2f)
        val inCircle = circ != null && x >= circ.left - dp(2f) && x <= circ.right + dp(2f) && y >= circ.top - dp(2f) && y <= circ.bottom + dp(2f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!inMain && !inCircle) return false
                downX = x; downY = y
                moved = false
                pressedAction = null
                seekDrag = false
                seekPreview = null
                circlePressed = inCircle && !inMain
                if (inMain && isExpandedTarget) {
                    if (state == IslandState.MEDIA) {
                        for (key in listOf("play", "next", "prev", "switch", "seek")) {
                            if (hitRects[key]?.contains(x, y) == true) {
                                pressedAction = key
                                if (key == "seek") { seekDrag = true; seekPreview = seekFractionAt(x) }
                                break
                            }
                        }
                    } else if (state == IslandState.NOTIFICATION) {
                        for (key in listOf("act0", "act1", "switch")) {
                            if (hitRects[key]?.contains(x, y) == true) { pressedAction = key; break }
                        }
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX
                val dy = y - downY
                // Glissement horizontal (deux îles) : passe d'une activité à l'autre.
                if (!seekDrag && pairAvailable() && kotlin.math.abs(dx) > dp(18f) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f) {
                    cancelTouch()
                    h.onSwitchActivity()
                    return true
                }
                if (downY - y > dp(12f) && !seekDrag) {
                    // Glisser vers le haut : replier.
                    cancelTouch()
                    h.onCollapse()
                    return true
                }
                if (seekDrag) {
                    seekPreview = seekFractionAt(x)
                    invalidate()
                } else if (pressedAction == null && (kotlin.math.abs(dx) > dp(8f) || kotlin.math.abs(dy) > dp(8f))) {
                    moved = true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val action = pressedAction
                when {
                    seekDrag || action == "seek" -> {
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
                            "act0" -> h.onNotificationAction(shownNotifKey, 0)
                            "act1" -> h.onNotificationAction(shownNotifKey, 1)
                        }
                    }
                    circlePressed && inCircle && !moved -> {
                        cancelTouch()
                        h.onCircleTap()
                    }
                    action == null && !moved -> {
                        cancelTouch()
                        if (state == IslandState.NOTIFICATION && !inCircle) h.onSwitchView() else h.onTap()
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
        circlePressed = false
        seekDrag = false
        invalidate()
    }
}
