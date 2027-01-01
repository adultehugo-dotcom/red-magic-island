package com.hugo.redmagicisland.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.ActivityAction
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandSpring
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.core.extractNavCompact
import com.hugo.redmagicisland.core.formatDuration
import com.hugo.redmagicisland.data.MediaCommand
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * L'île v1.3.0 : Dynamic Island façon Apple, corrigée après la vidéo test de la v1.2.0.
 *
 * - DEUX fenêtres depuis la v1.3.0 : (1) une fenêtre « bande » non tactile (`bandOnly`), pleine
 *   largeur, hauteur `bandOffsetPx`, noire opaque, posée à y = 0, qui masque la vraie rangée
 *   système et la redessine ; (2) la fenêtre « île » (`bandOnly = false`), de la taille de la forme
 *   + 8 dp de marge, centrée, y = 0 en accessibilité (jamais hors écran).
 * - La rangée est REDESSINÉE autour de l'île avec les vraies données : à gauche l'heure, le
 *   144 Hz puis les icônes de notifications ; à droite le débit, le Bluetooth, le Wi-Fi, le signal
 *   puis la batterie. Rien n'est recouvert (place réservée mise à jour à chaque image du ressort).
 * - La pilule s'étire en douceur (ressort avec léger dépassement) vers la carte, qui s'ouvre SOUS
 *   la rangée d'état pour laisser l'heure et la batterie visibles en permanence.
 * - La pilule repliée montre l'activité en cours : pochette + onde animée (musique), glyphe + valeur
 *   vivante (minuteur, navigation avec distance, appel, enregistrement…). Jamais de titre tronqué.
 * - Aucun rond gris de remplacement : une icône absente laisse place à un glyphe net ou à rien.
 * - Thèmes : Noir Apple (défaut), Verre (verre noir profond, reflets et réfraction dessinés),
 *   Néon (corps noir, liseré et accents cyan/violet). Captures réelles des trois thèmes.
 */
class IslandView(context: Context) : View(context) {

    interface Host {
        fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float)
        fun onExpandActivity(index: Int)
        fun onCollapse()
        fun onOpenActivity(index: Int)
        fun onActivityAction(activityIndex: Int, actionIndex: Int)
        fun onMediaCommand(cmd: MediaCommand, seekFraction: Float?)
        fun onSwitchActivity(direction: Int)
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
                syncSecondPresence(animate = true)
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
    /** Instantané de la barre d'état : réellement dessiné dans la bande autour de l'île. */
    var snapshot: StatusSnapshot = StatusSnapshot()
        set(v) { if (field != v) { field = v; invalidate() } }
    var media: MediaState = MediaState()
        set(v) { field = v }

    // ---------------------------------------------------------------- apparence
    var theme: IslandTheme = IslandTheme.APPLE_BLACK
        set(v) { if (field != v) { field = v; invalidate() } }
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
    /** Conservé pour compatibilité : le shader n'est plus appliqué à la vue entière (la bande reste nette). */
    var shaderEnabled: Boolean = true

    /** Quelle activité est dans la pilule quand il y en a deux (false = principale, true = seconde). */
    var secondSwapped: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    var screenWidthPx: Float = 0f
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) } }
    /** Hauteur réelle de la barre d'état (107 px sur RedMagic 11 Pro). */
    var statusBarHeightPx: Float = 0f
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) else invalidate() } }
    /** true = la vue dessine la bande noire + la rangée redessinée (aperçus et vue « bande seule »). */
    var overStatusBar: Boolean = true
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) else invalidate() } }

    /**
     * v1.3.0 : hauteur de la bande d'état au-dessus de l'écran (fenêtre de l'île posée à y = 0).
     * La bande est dessinée par une fenêtre séparée non tactile ; l'île se cale dedans et la carte
     * s'ouvre SOUS la rangée redessinée. 0 = pas de bande (repli sous la barre réelle).
     */
    var bandOffsetPx: Float = 0f
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) else invalidate() } }

    /** Vue « bande seule » : dessine uniquement la bande noire et la rangée d'état (fenêtre non tactile). */
    var bandOnly: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Largeur réservée au centre pour l'île (mise à jour par le service pendant l'étirement). */
    var reservedWidthPx: Float = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    /** true (vue « bande ») : [reservedWidthPx] est la valeur exacte à réserver (0 = rangée entière). */
    var rowReservationActive: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    // ---------------------------------------------------------------- mode aperçu (appli / tests JVM)
    var previewMode: Boolean = false
        set(v) { field = v; invalidate() }
    var previewState: IslandState = IslandState.COLLAPSED
        set(v) {
            if (field != v) {
                field = v
                if (rowReservationActive) reservedWidthPx = currentRowReservedWidthPx()
                invalidate()
            }
        }
    var previewExpansion: Float = 0f
        set(v) {
            if (field != v) {
                field = v
                if (rowReservationActive) reservedWidthPx = currentRowReservedWidthPx()
                invalidate()
            }
        }
    var previewTopAtZero: Boolean = false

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

    // Présence du cercle de la seconde activité (détachement / rattachement avec ressort).
    private var secondPresence = 0f
    private var secondPresenceTarget = -1f
    private val presenceProp = object : FloatPropertyCompat<IslandView>("secondPresence") {
        override fun getValue(v: IslandView): Float = v.secondPresence
        override fun setValue(v: IslandView, value: Float) {
            v.secondPresence = value.coerceIn(0f, 1.2f)
            // En mode réel la fenêtre de l'île et la place réservée dans la bande dépendent du
            // cercle : il faut repasser par la géométrie à CHAQUE image du ressort de présence.
            if (!previewMode) v.applyExpansion(v.expansion) else v.invalidate()
        }
    }
    private var presenceSpring: SpringAnimation? = null

    // Glissement d'échange entre les deux activités.
    private var swapActive = false
    private var swapStartMs = 0L
    private var swapDir = 1
    private var swapOldPrimary: LiveActivity? = null
    private var swapOldSecondary: LiveActivity? = null

    // ---------------------------------------------------------------- mesures
    private val d = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * d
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
    private val neonCyan = 0xFF00E5FF.toInt()
    private val neonViolet = 0xFF8B5CFF.toInt()

    private val path = Path()
    private val tmpPath = Path()
    private val tmpRect = RectF()
    private val bmpRect = RectF()
    private val batteryRect = RectF()
    private val seekTrackRect = RectF()
    private val hitRects = HashMap<String, RectF>()
    private var mainRect: RectF = RectF()
    private var circleRect: RectF? = null
    private var statusLeftRect: RectF? = null
    private var statusRightRect: RectF? = null
    private var statusLeftIds: List<String> = emptyList()
    private var statusRightIds: List<String> = emptyList()
    private var cachedAccentFilter: ColorFilter? = null
    private var cachedAccentColor: Int = 0

    private class Geo(
        val main: RectF,
        val circle: RectF?,
        val radius: Float,
        val innerW: Float,
        val innerH: Float,
        val eRaw: Float,
        val e: Float,
        val bandH: Float,
        val statusRowBottom: Float,
        val pillTop: Float,
        val cardTop: Float,
        val cardW: Float,
        val cardH: Float,
        val finalCard: RectF,
        val cScale: Float,
        val contentAlpha: Float,
        val compactAlpha: Float,
        val windowW: Float,
        val windowH: Float,
        val circleScale: Float,
        /** Largeur à réserver dans la bande : la forme si elle croise la rangée, 0 si elle est dessous. */
        val rowReservedW: Float,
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

    /** Échange pilule ↔ cercle. [direction] : +1 = contenu qui glisse vers la droite, -1 = vers la gauche. */
    fun swapActivities(direction: Int = 1) {
        if (activities.size < 2) return
        if (previewMode) {
            secondSwapped = !secondSwapped
            invalidate()
            return
        }
        if (swapActive) return
        swapOldPrimary = primaryActivity()
        swapOldSecondary = secondaryActivity()
        swapDir = if (direction >= 0) 1 else -1
        swapStartMs = SystemClock.uptimeMillis()
        swapActive = true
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

    private fun syncSecondPresence(animate: Boolean) {
        val target = if (secondaryActivity() != null) 1f else 0f
        if (previewMode) {
            secondPresence = target
            secondPresenceTarget = target
            return
        }
        if (target == secondPresenceTarget && presenceSpring != null) return
        secondPresenceTarget = target
        presenceSpring?.cancel()
        presenceSpring = null
        if (!animate || !isAttachedToWindow) {
            secondPresence = target
            if (!previewMode) applyExpansion(expansion) else invalidate()
            return
        }
        presenceSpring = SpringAnimation(this, presenceProp, target).apply {
            spring = SpringForce(target).apply {
                stiffness = 420f
                dampingRatio = 0.62f
            }
            minimumVisibleChange = 0.002f
            start()
        }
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
            spring = null
            applyExpansion(target)
            return
        }
        spring?.cancel()
        spring = SpringAnimation(this, expansionProp, target).apply {
            spring = SpringForce(target).apply {
                stiffness = IslandSpring.STIFFNESS
                dampingRatio = IslandSpring.DAMPING_RATIO
            }
            minimumVisibleChange = 0.0004f
            start()
        }
    }

    fun refreshData() {
        if (rowReservationActive) reservedWidthPx = currentRowReservedWidthPx()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (previewMode && rowReservationActive) reservedWidthPx = currentRowReservedWidthPx()
        invalidate()
    }

    fun relayout() {
        if (previewMode) {
            invalidate()
            return
        }
        applyExpansion(expansion)
    }

    private fun applyExpansion(v: Float) {
        expansion = v.coerceIn(0f, 1f + IslandSpring.MAX_OVERSHOOT)
        if (previewMode) {
            invalidate()
            return
        }
        val geo = computeGeo()
        host?.onIslandGeometry(geo.windowW.toInt().coerceAtLeast(1), geo.windowH.toInt().coerceAtLeast(1), 0, expansion)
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
            ActivityKind.NAVIGATION -> 104f
            ActivityKind.CALL -> 94f
            ActivityKind.RECORDING -> 100f
            ActivityKind.HOTSPOT -> 92f + if (a.actions.isNotEmpty()) 34f else 0f
            ActivityKind.GENERIC -> 88f + (if (a.progress != null) 14f else 0f) + (if (a.actions.isNotEmpty()) 34f else 0f)
        }
    }

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        if (b <= a) return if (x >= b) 1f else 0f
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Géométrie complète, toujours DANS l'écran :
     * - fenêtre « bande » : plein largeur (drawBand), hauteur de bande ; fenêtre « île » : largeur
     *   de la forme + 2 marges, centrée, hauteur = max(bande + marge, bas de la forme + ombre) ;
     * - pilule centrée dans la bande ; carte 350 dp qui s'ouvre sous la rangée d'état (top >= bas
     *   des icônes + 1 dp) ; pendant l'ouverture, la largeur ne dépasse la place libre qu'une fois
     *   la forme descendue sous la rangée : aucune icône n'est jamais recouverte.
     */
    private fun computeGeo(): Geo {
        val sc = sizeScale
        val eff = effectiveExpansion().coerceIn(0f, 1f + IslandSpring.MAX_OVERSHOOT)
        val e = min(eff, 1f)
        val st = effectiveDrawnState()
        val expandedTarget = st != IslandState.COLLAPSED
        val primary = primaryActivity()

        val compactH = dp(34f * sc)
        val compactW = dp(120f * sc)
        val fullW = (if (previewMode) width.toFloat() else if (screenWidthPx > 0f) screenWidthPx else width.toFloat()).coerceAtLeast(1f)
        val drawBand = overStatusBar
        val statusH = if (statusBarHeightPx > 0f) statusBarHeightPx else dp(33f)
        val gapTop = dp(2f * sc)
        val autoBandH = max(statusH, compactH + 2f * gapTop)
        val bandH = if (bandOffsetPx > 0f) bandOffsetPx else if (drawBand) autoBandH else 0f
        val pillTop = if (bandH > 0f) (bandH - compactH) / 2f else 0f
        val statusRowBottom = if (bandH > 0f) bandH / 2f + dp(11f * sc) else 0f
        val cardTop = if (bandH > 0f) max(bandH - dp(6f * sc), statusRowBottom + dp(1f)) else 0f
        val cardW = (fullW - 2f * dp(12f * sc)).coerceAtLeast(dp(160f * sc))
        val cardH = dp(cardHeightDp(if (expandedTarget) st else IslandState.COLLAPSED, primary) * sc)

        val tTop = if (eff <= 0f) 0f else eff.pow(0.32f)
        // Largeur : compacte d'abord, puis grandit vite quand la forme est déjà descendue sous la
        // rangée (aucune icône recouverte, même une image sur 120/144 Hz).
        val tW = if (eff <= 0f) 0f else eff.pow(3.2f)
        val tH = if (eff <= 0f) 0f else eff.pow(1.15f)
        val maxW = (fullW - 2f * dp(5f * sc)).coerceAtLeast(compactW)
        val mainW = lerp(compactW, cardW, tW).coerceAtMost(maxW)
        val mainH = lerp(compactH, cardH, tH).coerceAtMost(cardH * (1f + IslandSpring.MAX_OVERSHOOT))
        val mainTop = max(0f, lerp(pillTop, cardTop, tTop))
        val radius = lerp(compactH / 2f, min(dp(44f * sc), cardH / 2f), min(1f, tH))

        val sec = secondaryActivity()
        val presence = if (previewMode) (if (sec != null) 1f else 0f) else secondPresence.coerceIn(0f, 1.15f)
        val merge = 1f - smoothstep(0.02f, 0.45f, e)
        val circleScale = (presence * merge).coerceIn(0f, 1.15f)
        val circleD = compactH * circleScale
        val gap = shapeGap * circleScale
        val extra = if (sec != null && circleScale > 0.001f) gap + circleD else 0f
        val groupW = mainW + extra
        val left = (fullW - groupW) / 2f
        val main = RectF(left, mainTop, left + mainW, mainTop + mainH)
        val circle = if (sec != null && circleD > 0.8f) {
            val cy = if (drawBand) bandH / 2f else compactH / 2f
            RectF(main.right + gap, cy - circleD / 2f, main.right + gap + circleD, cy + circleD / 2f)
        } else null

        val cScale = min(mainW / cardW, mainH / cardH).coerceIn(0f, 1f)
        // Fondu croisé : le contenu compact s'efface pendant que la carte apparaît (jamais de
        // forme noire vide au milieu de l'ouverture, jamais de texte coupé : tout est mis à l'échelle).
        val contentAlpha = smoothstep(0.28f, 0.68f, e)
        val compactAlpha = 1f - smoothstep(0.25f, 0.62f, e)
        val finalCard = RectF((fullW - cardW) / 2f, cardTop, (fullW + cardW) / 2f, cardTop + cardH)
        // Réservation dans la rangée : la forme ne gêne que si elle croise encore la hauteur des icônes.
        val rowBottomActual = if (bandH > 0f) bandH / 2f + dp(10f * sc) else 0f
        val rowReservedW = if (bandH > 0f && mainTop >= rowBottomActual - 0.5f) 0f else groupW
        var winH = max(
            bandH + dp(10f * sc),
            max(main.bottom + dp(10f * sc), (circle?.bottom ?: 0f) + dp(10f * sc)),
        )
        // Fenêtre réelle : largeur de la forme + marge d'ombre, centrée par le WindowManager
        // (les zones hors forme laissent passer les gestes : seule la forme est tactile).
        var outMain = main
        var outCircle = circle
        var outCard = finalCard
        var outWindowW = fullW
        if (!previewMode && !bandOnly) {
            val margin = dp(8f * sc)
            val windowW = (groupW + 2f * margin).coerceAtMost(fullW)
            val windowLeft = (fullW - windowW) / 2f
            outMain = RectF(main); outMain.offset(-windowLeft, 0f)
            outCircle = circle?.let { RectF(it).apply { offset(-windowLeft, 0f) } }
            outCard = RectF(finalCard); outCard.offset(-windowLeft, 0f)
            outWindowW = windowW
            val bottom = max(outMain.bottom, (outCircle?.bottom ?: 0f))
            winH = max(if (bandH > 0f) bandH + dp(8f * sc) else 0f, bottom + dp(10f * sc))
        }
        return Geo(
            main = outMain, circle = outCircle, radius = radius,
            innerW = groupW, innerH = max(mainH, circleD),
            eRaw = eff, e = e, bandH = bandH, statusRowBottom = statusRowBottom,
            pillTop = pillTop, cardTop = cardTop, cardW = cardW, cardH = cardH,
            finalCard = outCard, cScale = cScale, contentAlpha = contentAlpha,
            compactAlpha = compactAlpha, windowW = outWindowW, windowH = winH, circleScale = circleScale,
            rowReservedW = rowReservedW,
        )
    }

    /** Largeur réelle de la forme (pilule + cercle) en px, sans marge. */
    fun currentShapeWidthPx(): Int = try { computeGeo().innerW.toInt() } catch (_: Throwable) { 0 }

    /** Hauteur totale de la forme (px). */
    fun currentShapeHeightPx(): Int = try { computeGeo().innerH.toInt() } catch (_: Throwable) { 0 }

    /** Bornes de la pilule/carte dans la vue (px) : utile aux tests de géométrie. */
    fun currentMainRectPx(): RectF = RectF(computeGeo().main)

    fun currentCircleRectPx(): RectF? = computeGeo().circle?.let { RectF(it) }

    fun currentWindowHeightPx(): Int = computeGeo().windowH.toInt()

    fun currentWindowWidthPx(): Int = computeGeo().windowW.toInt()

    fun currentBandHeightPx(): Float = computeGeo().bandH

    fun currentStatusRowBottomPx(): Float = computeGeo().statusRowBottom

    /** Largeur à réserver dans la bande d'état pour que la rangée ne touche jamais la forme. */
    fun currentRowReservedWidthPx(): Float = computeGeo().rowReservedW

    fun currentFinalCardRectPx(): RectF = RectF(computeGeo().finalCard)

    /** Bornes dessinées des groupes gauche / droite de la rangée d'état (dernier dessin). */
    fun currentStatusBounds(): Pair<RectF?, RectF?> =
        statusLeftRect?.let { RectF(it) } to statusRightRect?.let { RectF(it) }

    /** Identifiants des emplacements réellement dessinés dans la rangée (gauche, droite). */
    fun currentStatusIds(): Pair<List<String>, List<String>> = statusLeftIds to statusRightIds

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    // ================================================================ rendu

    override fun onDraw(canvas: Canvas) {
        frameScheduled = false
        val geo = computeGeo()
        if (bandOnly) {
            // Fenêtre « bande seule » (non tactile) : bande noire opaque + rangée redessinée autour de l'île.
            mainRect = RectF()
            circleRect = null
            hitRects.clear()
            seekTrackRect.setEmpty()
            fillPaint.shader = null
            fillPaint.color = Color.BLACK
            canvas.drawRect(0f, 0f, geo.windowW, geo.bandH, fillPaint)
            drawStatusRow(canvas, geo)
            return
        }
        val main = geo.main
        if (main.width() <= 1f || main.height() <= 1f) return
        mainRect = main
        circleRect = geo.circle
        hitRects.clear()
        seekTrackRect.setEmpty()
        val st = effectiveDrawnState()
        val primary = primaryActivity()

        // 1. Bande d'état noire opaque pleine largeur + rangée redessinée autour de l'île.
        if (overStatusBar) {
            fillPaint.shader = null
            fillPaint.color = Color.BLACK
            canvas.drawRect(0f, 0f, geo.windowW, geo.bandH, fillPaint)
            drawStatusRow(canvas, geo)
        } else {
            statusLeftRect = null
            statusRightRect = null
        }

        // 2. Ombres discrètes (Canvas pur, aucun flou système).
        drawShadow(canvas, main, geo.radius)
        geo.circle?.let { drawShadow(canvas, it, it.width() / 2f) }

        // 3. Corps + liseré (selon le thème).
        buildShape(path, main, geo.radius)
        drawBody(canvas, path, main)
        drawRim(canvas, main, geo.radius)

        // 4. Contenu compact (identité + valeur vivante) qui s'efface pendant l'ouverture.
        val compactA = (geo.compactAlpha * 255f).toInt()
        if (compactA > 2 && primary != null) {
            canvas.save()
            canvas.clipPath(path)
            drawCompactWithSwap(canvas, main, compactA)
            canvas.restore()
        }

        // 5. Carte élargie : contenu mis à l'échelle et en fondu, jamais coupé par la forme qui grandit.
        if (st != IslandState.COLLAPSED && geo.contentAlpha > 0.01f) {
            val a = (geo.contentAlpha * 255f).toInt()
            val showNotif = st == IslandState.NOTIFICATION && notifications.isNotEmpty()
            if (showNotif || primary != null) {
                canvas.save()
                canvas.clipPath(path)
                canvas.save()
                canvas.translate(main.centerX(), main.centerY())
                canvas.scale(geo.cScale, geo.cScale)
                canvas.translate(-geo.finalCard.centerX(), -geo.finalCard.centerY())
                if (showNotif) drawNotificationCard(canvas, geo.finalCard, a)
                else if (primary != null) drawExpanded(canvas, geo.finalCard, primary, a)
                canvas.restore()
                canvas.restore()
                transformHitRects(main, geo.finalCard, geo.cScale)
            }
        }

        // 6. Seconde activité : cercle détaché qui se rattache avec ressort.
        geo.circle?.let { cr ->
            val cr2 = cr.width() / 2f
            tmpPath.reset()
            tmpPath.addRoundRect(cr, cr2, cr2, Path.Direction.CW)
            drawBody(canvas, tmpPath, cr)
            drawRim(canvas, cr, cr2)
            val alpha = (geo.circleScale.coerceIn(0f, 1f) * 255f).toInt()
            if (alpha > 2) {
                canvas.save()
                canvas.clipPath(tmpPath)
                drawMinimalWithSwap(canvas, cr, alpha)
                canvas.restore()
            }
        }

        // 7. Animation continue uniquement si nécessaire (onde, échange, cercle, ressort).
        scheduleFramesIfNeeded(primary)
        swapTick()
    }

    private fun drawCompactWithSwap(canvas: Canvas, rect: RectF, alpha: Int) {
        val cur = primaryActivity() ?: return
        if (!swapActive) {
            drawCompact(canvas, rect, cur, alpha)
            return
        }
        val p = swapProgress()
        val w = rect.width()
        val newDx = -swapDir * (1f - p) * w
        val oldDx = swapDir * p * w
        canvas.save()
        canvas.translate(oldDx, 0f)
        swapOldPrimary?.let { drawCompact(canvas, rect, it, (alpha * (1f - 0.35f * p)).toInt()) }
        canvas.restore()
        canvas.save()
        canvas.translate(newDx, 0f)
        drawCompact(canvas, rect, cur, (alpha * (0.5f + 0.5f * p)).toInt())
        canvas.restore()
    }

    private fun drawMinimalWithSwap(canvas: Canvas, rect: RectF, alpha: Int) {
        val cur = secondaryActivity() ?: return
        if (!swapActive) {
            drawMinimal(canvas, rect, cur, alpha)
            return
        }
        val p = swapProgress()
        val w = rect.width()
        val newDx = -swapDir * (1f - p) * w
        val oldDx = swapDir * p * w
        canvas.save()
        canvas.translate(oldDx, 0f)
        swapOldSecondary?.let { drawMinimal(canvas, rect, it, (alpha * (1f - 0.35f * p)).toInt()) }
        canvas.restore()
        canvas.save()
        canvas.translate(newDx, 0f)
        drawMinimal(canvas, rect, cur, (alpha * (0.5f + 0.5f * p)).toInt())
        canvas.restore()
    }

    // ================================================================ bande d'état (rangée redessinée)

    private data class StatusSlot(
        val id: String,
        val width: Float,
        val priority: Int,
        val text: String = "",
        val glyph: Drawable? = null,
    )

    private fun accentInk(): Int = if (theme == IslandTheme.NEON) neonCyan else white

    private fun buildStatusSlots(): Pair<List<StatusSlot>, List<StatusSlot>> {
        val sc = sizeScale
        val left = ArrayList<StatusSlot>()
        val right = ArrayList<StatusSlot>()
        val s = snapshot
        val time = s.time.orEmpty()
        if (time.isNotBlank()) left.add(StatusSlot("time", measure(time, 13.5f, true, tabular = true), 100, time))
        if (!s.refreshRate.isNullOrBlank()) {
            // Priorité au-dessus des glyphes : sur la capture test (22:48, 3 icônes, 144Hz) le
            // 144Hz reste visible comme sur la vraie barre, les glyphes qui ne tiennent plus cèdent la place.
            val r = s.refreshRate!!
            left.add(StatusSlot("refresh", measure(r, 9.5f, false, medium = true, tabular = true) + dp(1.2f), 92, r))
        }
        var gi = 0
        for (g in s.notifGlyphs) {
            if (gi >= 3) break
            if (g.drawable == null) continue
            left.add(StatusSlot("glyph$gi", dp(14f * sc), 80 - gi, glyph = g.drawable))
            gi++
        }
        if (s.notifOverflow > 0 && gi > 0) {
            val t = "+${s.notifOverflow}"
            left.add(StatusSlot("overflow", measure(t, 10.5f, true), 70, t))
        }
        if (s.bluetooth) right.add(StatusSlot("bt", dp(10f * sc), 89))
        if (!s.netSpeed.isNullOrBlank()) {
            // Vitesse sur deux lignes comme la vraie barre (« 83.4 » au-dessus de « KB/s ») : compacte.
            val sp = s.netSpeed!!.trim()
            val parts = sp.split(Regex("\\s+"), limit = 2)
            val w = if (parts.size == 2) maxOf(measure(parts[0], 7.8f, true, tabular = true), measure(parts[1], 6.6f, true)) + dp(1.5f * sc)
            else minOf(measure(sp, 8.0f, true), dp(60f * sc))
            right.add(StatusSlot("speed", w, 86, sp))
        }
        if (s.wifi) right.add(StatusSlot("wifi", dp(14f * sc), 90))
        if (s.signalBars != null) right.add(StatusSlot("signal", dp(14f * sc), 88))
        right.add(StatusSlot("battery", dp(21.5f * sc), 100))
        return left to right
    }

    private fun fitSlots(list: List<StatusSlot>, avail: Float, gap: Float): List<StatusSlot> {
        if (avail <= 0f) return emptyList()
        val chosen = LayoutPolicy.fitSlots(list.map { LayoutPolicy.Slot(it.id, it.priority, it.width) }, avail, gap)
            .map { it.id }.toHashSet()
        return list.filter { it.id in chosen }
    }

    private fun drawStatusRow(canvas: Canvas, geo: Geo) {
        val sc = sizeScale
        val cy = geo.bandH / 2f
        val sidePad = dp(8f * sc)
        val innerGap = dp(3f * sc)
        val slotW = if (rowReservationActive) reservedWidthPx
            else dp(120f * sc) + if (activities.size > 1) shapeGap + dp(34f * sc) else 0f
        val avail = ((geo.windowW - slotW) / 2f - sidePad - dp(4f * sc)).coerceAtLeast(0f)
        val (leftSlots, rightSlots) = buildStatusSlots()
        val leftFit = fitSlots(leftSlots, avail, innerGap)
        val rightFit = fitSlots(rightSlots, avail, innerGap)
        statusLeftIds = leftFit.map { it.id }
        statusRightIds = rightFit.map { it.id }
        statusLeftRect = null
        statusRightRect = null
        val halfH = dp(10f * sc)
        var x = sidePad
        for (slot in leftFit) {
            val r = RectF(x, cy - halfH, x + slot.width, cy + halfH)
            when (slot.id) {
                "time" -> drawText(canvas, slot.text, x, baseline(13.5f, cy), 13.5f, true, white, 255, Paint.Align.LEFT, tabular = true)
                "refresh" -> drawText(canvas, slot.text, x, baseline(9.5f, cy), 9.5f, false, 0xE6FFFFFF.toInt(), 235, Paint.Align.LEFT, tabular = true, medium = true)
                "overflow" -> drawText(canvas, slot.text, x + slot.width, baseline(9.5f, cy), 9.5f, true, white, 255, Paint.Align.RIGHT)
                else -> slot.glyph?.let { drawDrawable(canvas, it, r.centerX(), cy, dp(13.5f * sc), white, 255) }
            }
            statusLeftRect = unionRect(statusLeftRect, r)
            x += slot.width + innerGap
        }
        val positions = ArrayList<Pair<StatusSlot, RectF>>()
        var cursor = geo.windowW - sidePad
        for (slot in rightFit.reversed()) {
            val r = RectF(cursor - slot.width, cy - halfH, cursor, cy + halfH)
            positions.add(slot to r)
            statusRightRect = unionRect(statusRightRect, r)
            cursor -= slot.width + innerGap
        }
        for ((slot, r) in positions) drawRightSlot(canvas, slot, r, cy)
    }

    private fun unionRect(a: RectF?, b: RectF): RectF {
        if (a == null) return RectF(b)
        a.union(b)
        return a
    }

    private fun drawRightSlot(canvas: Canvas, slot: StatusSlot, r: RectF, cy: Float) {
        val sc = sizeScale
        when (slot.id) {
            "battery" -> drawBatteryIcon(canvas, r.left, cy, sc)
            "wifi" -> drawWifiIcon(canvas, r.centerX(), cy, dp(14f * sc), white)
            "signal" -> drawSignalBars(canvas, r.left, cy, dp(13.5f * sc), snapshot.signalBars ?: 0, white)
            "speed" -> {
                val parts = slot.text.trim().split(Regex("\\s+"), limit = 2)
                if (parts.size == 2) {
                    drawText(canvas, parts[0], r.right, baseline(7.8f, cy - dp(4.0f * sc)), 7.8f, true, white, 245, Paint.Align.RIGHT, tabular = true, maxWidth = r.width() + 1f)
                    drawText(canvas, parts[1], r.right, baseline(6.6f, cy + dp(4.6f * sc)), 6.6f, true, 0xE6FFFFFF.toInt(), 235, Paint.Align.RIGHT, maxWidth = r.width() + 1f)
                } else {
                    drawText(canvas, slot.text, r.right, baseline(8.0f, cy), 8.0f, true, white, 240, Paint.Align.RIGHT, tabular = true, maxWidth = r.width() + 1f)
                }
            }
            "bt" -> drawBluetoothIcon(canvas, r.centerX(), cy, dp(10f * sc), white)
        }
    }

    private fun drawBatteryIcon(canvas: Canvas, left: Float, cy: Float, sc: Float) {
        val batW = dp(19.5f * sc)
        val batH = dp(11f * sc)
        val radius = dp(3.2f * sc)
        val sw = dp(1.2f * sc)
        strokePaint.color = white
        strokePaint.strokeWidth = sw
        batteryRect.set(left + sw / 2f, cy - batH / 2f + sw / 2f, left + batW - sw / 2f, cy + batH / 2f - sw / 2f)
        canvas.drawRoundRect(batteryRect, radius, radius, strokePaint)
        fillPaint.shader = null
        fillPaint.color = white
        val capW = dp(2f * sc)
        val capTop = cy - dp(3.4f * sc)
        val capBottom = cy + dp(3.4f * sc)
        batteryRect.set(left + batW - sw * 0.2f, capTop, left + batW + capW, capBottom)
        canvas.drawRoundRect(batteryRect, dp(1f * sc), dp(1f * sc), fillPaint)
        val pct = snapshot.batteryPercent
        if (pct != null) {
            val p = pct.coerceIn(0, 100)
            val innerPad = dp(2.6f * sc)
            val innerLeft = left + innerPad
            val innerTop = cy - batH / 2f + innerPad
            val innerBottom = cy + batH / 2f - innerPad
            val innerMax = batW - 2f * innerPad
            val fillW = (innerMax * p / 100f).coerceAtLeast(if (p > 0) dp(1.6f * sc) else 0f)
            if (fillW > 0.5f) {
                fillPaint.color = if (p <= 20 && !snapshot.charging) redIos else white
                batteryRect.set(innerLeft, innerTop, innerLeft + fillW, innerBottom)
                canvas.drawRoundRect(batteryRect, dp(1.6f * sc), dp(1.6f * sc), fillPaint)
            }
            drawText(
                canvas, p.toString(), left + batW / 2f, baseline(8.0f, cy), 8.0f, true,
                if (p >= 55) Color.BLACK else white, 255, Paint.Align.CENTER, tabular = true,
            )
        }
    }

    private fun drawWifiIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val s = size / 17f
        strokePaint.color = color
        strokePaint.strokeWidth = 1.8f * s
        tmpPath.reset()
        tmpPath.addArc(cx - 8.2f * s, cy - 5.6f * s, cx + 8.2f * s, cy + 10.2f * s, -132f, 84f)
        canvas.drawPath(tmpPath, strokePaint)
        tmpPath.reset()
        tmpPath.addArc(cx - 5.2f * s, cy - 2.4f * s, cx + 5.2f * s, cy + 8.6f * s, -132f, 84f)
        canvas.drawPath(tmpPath, strokePaint)
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawCircle(cx, cy + 4.6f * s, 1.7f * s, fillPaint)
    }

    private fun drawSignalBars(canvas: Canvas, left: Float, cy: Float, width: Float, bars: Int, color: Int) {
        val n = 4
        val gap = width * 0.12f / (n - 1)
        val bw = (width - gap * (n - 1)) / n
        val maxH = width * 0.72f
        val active = bars.coerceIn(0, n)
        fillPaint.shader = null
        for (i in 0 until n) {
            val h = maxH * (2.8f + i * 1.4f) / 7.0f
            val bx = left + i * (bw + gap)
            fillPaint.color = if (i < active) color else Color.argb(72, Color.red(color), Color.green(color), Color.blue(color))
            batteryRect.set(bx, cy + maxH / 2f - h, bx + bw, cy + maxH / 2f)
            canvas.drawRoundRect(batteryRect, dp(0.9f), dp(0.9f), fillPaint)
        }
    }

    private fun drawBluetoothIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val s = size / 12f
        strokePaint.color = color
        strokePaint.strokeWidth = 1.6f * s
        strokePaint.strokeCap = Paint.Cap.ROUND
        tmpPath.reset()
        tmpPath.moveTo(cx - 2.8f * s, cy - 3.2f * s)
        tmpPath.lineTo(cx + 2.8f * s, cy + 3.2f * s)
        tmpPath.lineTo(cx, cy + 5.6f * s)
        tmpPath.lineTo(cx, cy - 5.6f * s)
        tmpPath.lineTo(cx + 2.8f * s, cy - 3.2f * s)
        tmpPath.lineTo(cx - 2.8f * s, cy + 3.2f * s)
        canvas.drawPath(tmpPath, strokePaint)
    }

    // ================================================================ apparence des formes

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
            shadowPaint.color = Color.argb(if (i == 2) 12 else 22, 0, 0, 0)
            canvas.drawRoundRect(tmpRect, rr + grow, rr + grow, shadowPaint)
        }
    }

    private fun drawBody(canvas: Canvas, shape: Path, rect: RectF) {
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        canvas.drawPath(shape, fillPaint)
        bodyPaint.color = when (theme) {
            IslandTheme.GLASS -> 0xF705070C.toInt()
            else -> 0xFF000000.toInt()
        }
        canvas.drawPath(shape, bodyPaint)
        if (theme == IslandTheme.APPLE_BLACK) return
        canvas.save()
        canvas.clipPath(shape)
        if (theme == IslandTheme.GLASS) {
            gradPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.5f,
                intArrayOf(0x2CB4E0FF.toInt(), 0x0E7FD8FF, 0x00000000),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            canvas.save()
            canvas.rotate(-24f, rect.centerX(), rect.centerY())
            val span = rect.width() * 1.6f
            gradPaint.shader = LinearGradient(
                rect.centerX() - span / 2f, rect.centerY(), rect.centerX() + span / 2f, rect.centerY(),
                intArrayOf(0x00FFFFFF, 0x16FFFFFF, 0x00FFFFFF, 0x0DFFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.30f, 0.46f, 0.62f, 1f), Shader.TileMode.CLAMP,
            )
            tmpRect.set(rect.centerX() - span / 2f, rect.top - rect.height(), rect.centerX() + span / 2f, rect.bottom + rect.height())
            canvas.drawRect(tmpRect, gradPaint)
            canvas.restore()
            gradPaint.shader = LinearGradient(
                rect.left, rect.bottom - rect.height() * 0.34f, rect.left, rect.bottom,
                intArrayOf(0x00000000, 0x1A63C8FF),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            fillPaint.shader = null
            for (i in 0 until 34) {
                val fx = ((i * 73) % 97) / 97f
                val fy = ((i * 41) % 89) / 89f
                fillPaint.color = if (i % 2 == 0) 0x10FFFFFF else 0x18000000
                canvas.drawCircle(rect.left + fx * rect.width(), rect.top + fy * rect.height(), dp(0.62f), fillPaint)
            }
        } else {
            gradPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.55f,
                intArrayOf(0x2400E5FF, 0x0E7C4DFF, 0x00000000),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            gradPaint.shader = LinearGradient(
                rect.left, rect.bottom - rect.height() * 0.4f, rect.left, rect.bottom,
                intArrayOf(0x00000000, 0x227C4DFF),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
        }
        canvas.restore()
    }

    private fun drawRim(canvas: Canvas, rect: RectF, r: Float) {
        val sw = dp(rimThicknessDp).coerceIn(dp(0.7f), dp(2.6f))
        val inset = sw / 2f
        when (theme) {
            IslandTheme.APPLE_BLACK -> {
                rimPaint.strokeWidth = sw
                rimPaint.shader = null
                rimPaint.alpha = 255
                rimPaint.color = 0x30FFFFFF
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
            }
            IslandTheme.GLASS -> {
                rimPaint.shader = null
                rimPaint.alpha = 255
                rimPaint.strokeWidth = sw
                rimPaint.color = 0x7AFFFFFF
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
                val in2 = sw * 1.9f
                rimPaint.strokeWidth = sw * 0.75f
                rimPaint.color = 0x24B4E0FF
                tmpRect.set(rect.left + in2, rect.top + in2, rect.right - in2, rect.bottom - in2)
                val rr2 = (r - in2).coerceIn(0f, tmpRect.height() / 2f)
                if (tmpRect.width() > 4f && tmpRect.height() > 4f) canvas.drawRoundRect(tmpRect, rr2, rr2, rimPaint)
            }
            IslandTheme.NEON -> {
                val cols = intArrayOf(neonCyan, neonViolet, 0xFFB388FF.toInt())
                val pos = floatArrayOf(0f, 0.5f, 1f)
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                rimPaint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, cols, pos, Shader.TileMode.CLAMP)
                rimPaint.alpha = 54
                rimPaint.strokeWidth = sw * 3.4f
                canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
                rimPaint.alpha = 255
                rimPaint.strokeWidth = sw
                canvas.drawRoundRect(tmpRect, rr, rr, rimPaint)
            }
        }
    }

    // ================================================================ helpers dessin

    private fun drawText(
        c: Canvas, s: String, x: Float, baseline: Float, sizeDp: Float, bold: Boolean, color: Int,
        alpha: Int = 255, align: Paint.Align = Paint.Align.LEFT, tabular: Boolean = false,
        medium: Boolean = false, maxWidth: Float = -1f,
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

    /** Tronque proprement avec une vraie ellipse (…) : jamais de texte coupé au milieu d'une lettre. */
    private fun ellipsizeText(s: String, p: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f || p.measureText(s) <= maxWidth) return s
        val ell = "\u2026"
        if (p.measureText(ell) > maxWidth) return ""
        var lo = 0
        var hi = s.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            val cand = s.substring(0, mid).trimEnd() + ell
            if (p.measureText(cand) <= maxWidth) lo = mid else hi = mid - 1
        }
        return if (lo <= 0) ell else s.substring(0, lo).trimEnd() + ell
    }

    private fun baseline(sizeDp: Float, cy: Float): Float {
        tp.typeface = boldTf
        tp.textSize = dp(sizeDp * sizeScale)
        return cy - (tp.descent() + tp.ascent()) / 2f
    }

    private fun drawDrawable(c: Canvas, d: Drawable, cx: Float, cy: Float, sizePx: Float, tint: Int?, alpha: Int) {
        if (sizePx <= 1f) return
        val half = sizePx / 2f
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

    /** Onde animée (barres arrondies). [heightPx] déjà multiplié par l'échelle. */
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

    private fun kindAccent(kind: ActivityKind): Int = when (kind) {
        ActivityKind.TIMER -> orangeIos
        ActivityKind.NAVIGATION -> blueIos
        ActivityKind.CALL -> greenIos
        ActivityKind.RECORDING -> redIos
        ActivityKind.HOTSPOT -> greenIos
        else -> white
    }

    private fun accentFor(kind: ActivityKind): Int = if (theme == IslandTheme.NEON) neonCyan else kindAccent(kind)

    private fun drawKindGlyph(c: Canvas, kind: ActivityKind, cx: Float, cy: Float, sizePx: Float, color: Int, alpha: Int) {
        val s = sizePx
        val a = alpha.coerceIn(0, 255)
        val col = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        fillPaint.shader = null
        when (kind) {
            ActivityKind.MUSIC -> {
                fillPaint.color = col
                c.drawCircle(cx - s * 0.16f, cy + s * 0.30f, s * 0.16f, fillPaint)
                c.drawCircle(cx + s * 0.24f, cy + s * 0.22f, s * 0.14f, fillPaint)
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.11f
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
                fillPaint.color = col
                tmpRect.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f)
                c.drawRoundRect(tmpRect, s * 0.16f, s * 0.16f, fillPaint)
            }
        }
    }

    /** Pastille d'appli nette quand aucune icône exploitable n'existe (jamais de rond gris vide). */
    private fun drawLetterTile(c: Canvas, cx: Float, cy: Float, sizePx: Float, label: String, alpha: Int) {
        val live = alpha.coerceIn(0, 255)
        tmpRect.set(cx - sizePx / 2f, cy - sizePx / 2f, cx + sizePx / 2f, cy + sizePx / 2f)
        roundRect(c, tmpRect, sizePx * 0.28f, 0xFF1C1C1E.toInt(), live)
        val letter = label.trim().take(1).uppercase().ifBlank { "A" }
        drawText(c, letter, cx, baseline(sizePx / dp(1f) * 0.42f, cy), sizePx / dp(1f) * 0.42f, true, white, live, Paint.Align.CENTER)
    }

    private enum class ActionGlyph { STOP, PAUSE, PLAY, MUTE, SPEAKER, HANGUP, NEXT, CLOSE, OPEN, CHECK }

    private fun actionGlyph(title: String): ActionGlyph {
        val t = title.lowercase()
        return when {
            t.contains("raccroch") || t.contains("hang") || t.contains("end") -> ActionGlyph.HANGUP
            t.contains("muet") || t.contains("mute") -> ActionGlyph.MUTE
            t.contains("haut-parleur") || t.contains("speaker") || t.contains("audio") -> ActionGlyph.SPEAKER
            t.contains("arrêt") || t.contains("arret") || t.contains("stop") || t.contains("termin") || t.contains("exit") || t.contains("quitt") -> ActionGlyph.STOP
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
        return t.contains("raccroch") || t.contains("hang") || t.contains("end") || t.contains("arrêt") || t.contains("arret") || t.contains("stop") || t.contains("exit") || t.contains("quitt") || (t.contains("fermer") && t.contains("appel"))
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
        val waveInk = if (theme == IslandTheme.NEON) neonCyan else colorForGlyph()
        when (a.kind) {
            ActivityKind.MUSIC -> {
                val artSize = dp(24f * sc)
                if (a.art != null) {
                    bmpRect.set(leadCx - artSize / 2f, cy - artSize / 2f, leadCx + artSize / 2f, cy + artSize / 2f)
                    drawBitmapRounded(canvas, a.art, bmpRect, dp(6f * sc), live)
                } else {
                    drawKindGlyph(canvas, ActivityKind.MUSIC, leadCx, cy, dp(19f * sc), accentInk(), live)
                }
                drawWaveform(canvas, trailLeft, trailRight, cy, 14f * sc, waveInk, if (a.playing) live else (live * 0.55f).toInt(), animated = a.playing, bars = 5)
            }
            ActivityKind.TIMER -> {
                drawKindGlyph(canvas, ActivityKind.TIMER, leadCx, cy, dp(19f * sc), accentFor(ActivityKind.TIMER), live)
                drawText(canvas, formatDuration(a.timerMs(now)), trailRight, baseline(14f, cy), 14f, true, white, live, Paint.Align.RIGHT, tabular = true)
            }
            ActivityKind.NAVIGATION -> {
                drawKindGlyph(canvas, ActivityKind.NAVIGATION, leadCx, cy, dp(19f * sc), accentFor(ActivityKind.NAVIGATION), live)
                if (a.compactText.isNotBlank()) {
                    drawText(canvas, a.compactText, trailRight, baseline(13.5f, cy), 13.5f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
                }
            }
            ActivityKind.CALL -> {
                drawKindGlyph(canvas, ActivityKind.CALL, leadCx, cy, dp(18f * sc), accentFor(ActivityKind.CALL), live)
                drawText(canvas, formatDuration(a.timerMs(now)), trailRight, baseline(14f, cy), 14f, true, white, live, Paint.Align.RIGHT, tabular = true)
            }
            ActivityKind.RECORDING -> {
                drawKindGlyph(canvas, ActivityKind.RECORDING, leadCx, cy, dp(18f * sc), accentFor(ActivityKind.RECORDING), live)
                drawWaveform(canvas, trailLeft, trailRight, cy, 14f * sc, accentFor(ActivityKind.RECORDING), live, animated = a.timerRunning, bars = 5)
            }
            ActivityKind.HOTSPOT -> {
                drawKindGlyph(canvas, ActivityKind.HOTSPOT, leadCx, cy, dp(18f * sc), accentFor(ActivityKind.HOTSPOT), live)
                if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, trailRight, baseline(13f, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) {
                    drawDrawable(canvas, a.glyph, leadCx, cy, dp(19f * sc), white, live)
                } else {
                    drawLetterTile(canvas, leadCx, cy, dp(22f * sc), a.appLabel.ifBlank { a.title }, live)
                }
                if (a.compactText.isNotBlank()) {
                    drawText(canvas, a.compactText, trailRight, baseline(13f, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
                }
            }
        }
    }

    private fun colorForGlyph(): Int = white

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
                    drawKindGlyph(canvas, ActivityKind.MUSIC, cx, cy, dp(17f * sc), accentInk(), live)
                }
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) drawDrawable(canvas, a.glyph, cx, cy, dp(18f * sc), white, live)
                else drawLetterTile(canvas, cx, cy, dp(20f * sc), a.appLabel.ifBlank { a.title }, live)
            }
            else -> drawKindGlyph(canvas, a.kind, cx, cy, dp(16f * sc), accentFor(a.kind), live)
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
            drawKindGlyph(canvas, ActivityKind.MUSIC, bmpRect.centerX(), bmpRect.centerY(), dp(26f * sc), accentInk(), live)
        }
        val textX = left + artSize + dp(12f * sc)
        val textRight = right
        drawText(canvas, a.title.ifBlank { "Lecture en cours" }, textX, top + dp(21f * sc), 17f, true, white, live, maxWidth = textRight - textX)
        drawText(canvas, a.subtitle.ifBlank { a.appLabel }, textX, top + dp(42f * sc), 13f, false, whiteSoft, live, maxWidth = textRight - textX)

        val barY = top + artSize + dp(11f * sc)
        val barH = dp(3.5f * sc)
        seekTrackRect.set(left, barY, right, barY)
        val frac = (seekPreview ?: if (seekDrag) 0f else a.mediaProgress(now)).coerceIn(0f, 1f)
        tmpRect.set(left, barY - barH / 2f, right, barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, 0x3DFFFFFF, live)
        val px = left + (right - left) * frac
        val fillInk = if (theme == IslandTheme.NEON) neonCyan else white
        tmpRect.set(left, barY - barH / 2f, px.coerceAtLeast(left + barH), barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, fillInk, live)
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, Color.red(fillInk), Color.green(fillInk), Color.blue(fillInk))
        canvas.drawCircle(px, barY, dp(4.2f * sc), fillPaint)
        hitRects["media_seek"] = RectF(left - dp(6f * sc), barY - dp(16f * sc), right + dp(6f * sc), barY + dp(18f * sc))

        val elapsed = a.mediaElapsedMs(now)
        val remain = (a.durationMs - elapsed).coerceAtLeast(0L)
        drawText(canvas, formatDuration(elapsed), left, barY + dp(17f * sc), 10.5f, false, whiteDim, live, tabular = true)
        drawText(canvas, if (a.durationMs > 0L) "-" + formatDuration(remain) else "", right, barY + dp(17f * sc), 10.5f, false, whiteDim, live, Paint.Align.RIGHT, tabular = true)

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
        canvas: Canvas, cx: Float, cy: Float, r: Float, title: String, alpha: Int, key: String,
        labelSize: Float = 9.5f, labelMaxWidth: Float? = null,
    ) {
        val live = alpha.coerceIn(0, 255)
        val red = isRedAction(title)
        fillPaint.shader = null
        val base = if (red) redIos else darkButton
        fillPaint.color = Color.argb(live, Color.red(base), Color.green(base), Color.blue(base))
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
        drawKindGlyph(canvas, ActivityKind.TIMER, left + dp(10f * sc), top + dp(10f * sc), dp(20f * sc), accentFor(ActivityKind.TIMER), live)
        drawText(canvas, a.appLabel.ifBlank { "Horloge" }.uppercase(), left + dp(28f * sc), top + dp(14f * sc), 10.5f, true, whiteDim, live)
        drawText(canvas, formatDuration(a.timerMs(now)), left, top + dp(58f * sc), 34f, true, white, live, tabular = true)
        val sub = a.subtitle.ifBlank { if (a.timerRunning) "En cours" else "En pause" }
        drawText(canvas, sub, left, top + dp(80f * sc), 11.5f, false, whiteSoft, live, maxWidth = rect.width() * 0.50f)
        if (a.actions.isNotEmpty()) {
            drawActionRowRight(canvas, rect, a.actions, top + dp(44f * sc), live, maxCount = 3)
        }
    }

    private fun drawNavigationCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(12f * sc)
        val right = rect.right - dp(16f * sc)
        drawKindGlyph(canvas, ActivityKind.NAVIGATION, left + dp(11f * sc), top + dp(11f * sc), dp(22f * sc), accentFor(ActivityKind.NAVIGATION), live)
        val eta = a.compactText.ifBlank { extractNavCompact(a.title, a.subtitle, a.text) }
        val etaW = if (eta.isNotBlank()) measure(eta, 16.5f, true, tabular = true) else 0f
        val titleX = left + dp(32f * sc)
        val titleMax = (right - etaW - dp(10f * sc)) - titleX
        drawText(canvas, a.title.ifBlank { "Navigation" }, titleX, top + dp(19f * sc), 16.5f, true, white, live, maxWidth = titleMax)
        if (eta.isNotBlank()) drawText(canvas, eta, right, top + dp(19f * sc), 16.5f, true, white, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, titleX, top + dp(39f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - titleX)
        val barY = top + dp(53f * sc)
        val frac = (a.progress ?: 0f).coerceIn(0f, 1f)
        val barH = dp(3.5f * sc)
        tmpRect.set(left, barY - barH / 2f, right, barY + barH / 2f)
        roundRect(canvas, tmpRect, barH / 2f, 0x3DFFFFFF, live)
        if (frac > 0f) {
            tmpRect.set(left, barY - barH / 2f, left + (right - left) * frac, barY + barH / 2f)
            roundRect(canvas, tmpRect, barH / 2f, if (theme == IslandTheme.NEON) neonCyan else blueIos, live)
        }
        val rowTop = top + dp(65f * sc)
        val chipH = dp(26f * sc)
        val chipsLeft = drawChipsRight(canvas, right, rowTop, a.actions, live, "act", chipH)
        if (a.text.isNotBlank()) {
            val textMax = (if (a.actions.isNotEmpty()) chipsLeft - dp(8f * sc) else right) - left
            if (textMax > dp(30f)) {
                drawText(canvas, a.text, left, rowTop + chipH / 2f + dp(4.2f * sc), 11.5f, false, whiteDim, live, maxWidth = textMax)
            }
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
        fillPaint.color = darkButton
        canvas.drawCircle(avCx, avCy, avR, fillPaint)
        drawText(canvas, initials, avCx, baseline(15f, avCy), 15f, true, white, live, Paint.Align.CENTER)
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
        drawText(canvas, status, textX, top + dp(42f * sc), 12f, false, whiteSoft, live, maxWidth = textRight - textX)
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
        val accent = accentFor(ActivityKind.RECORDING)
        drawKindGlyph(canvas, ActivityKind.RECORDING, left + dp(10f * sc), top + dp(10f * sc), dp(20f * sc), accent, live)
        drawText(canvas, a.appLabel.ifBlank { "Enregistreur" }.uppercase(), left + dp(28f * sc), top + dp(14f * sc), 10.5f, true, whiteDim, live)
        drawText(canvas, formatDuration(a.timerMs(now)), left, top + dp(56f * sc), 30f, true, white, live, tabular = true)
        val actionsLeft = if (a.actions.isNotEmpty()) rect.right - dp(16f * sc) - dp(48f * sc) * min(a.actions.size, 2) - dp(8f * sc) else rect.right - dp(16f * sc)
        val waveLeft = rect.left + rect.width() * 0.46f
        drawWaveform(canvas, waveLeft, (actionsLeft - dp(8f * sc)).coerceAtLeast(waveLeft + dp(24f * sc)), top + dp(34f * sc), 20f * sc, accent, live, animated = a.timerRunning, bars = 10)
        if (a.actions.isNotEmpty()) drawActionRowRight(canvas, rect, a.actions, top + dp(34f * sc), live, maxCount = 2)
    }

    private fun drawHotspotCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        drawKindGlyph(canvas, ActivityKind.HOTSPOT, left + dp(12f * sc), top + dp(12f * sc), dp(22f * sc), accentFor(ActivityKind.HOTSPOT), live)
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
            drawLetterTile(canvas, iconCx, iconCy, dp(26f * sc), a.appLabel.ifBlank { a.title }, live)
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
            roundRect(canvas, tmpRect, barH / 2f, if (theme == IslandTheme.NEON) neonCyan else white, live)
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
            roundRect(canvas, tmpRect, chipH / 2f, if (isRedAction(title)) redIos else darkButton, live)
            drawText(canvas, title, x + w / 2f, top + chipH / 2f + dp(4.2f * sc), 12f, true, white, live, Paint.Align.CENTER, maxWidth = w - dp(16f * sc))
            hitRects["$keyPrefix$i"] = RectF(x, top - dp(4f * sc), x + w, top + chipH + dp(4f * sc))
            x += w + dp(8f * sc)
        }
    }

    /** Petites pastilles alignées à droite (carte navigation) ; renvoie le bord gauche libre. */
    private fun drawChipsRight(canvas: Canvas, right: Float, top: Float, actions: List<ActivityAction>, alpha: Int, keyPrefix: String, chipH: Float): Float {
        if (actions.isEmpty()) return right
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        var cursor = right
        val maxN = min(actions.size, 2)
        for (i in 0 until maxN) {
            val title = actions[i].title.ifBlank { "Action" }
            val w = (measure(title, 11.5f, true) + dp(22f * sc)).coerceIn(dp(46f * sc), dp(128f * sc))
            val x = cursor - w
            if (x < right - dp(280f * sc)) break
            tmpRect.set(x, top, x + w, top + chipH)
            roundRect(canvas, tmpRect, chipH / 2f, if (isRedAction(title)) redIos else darkButton, live)
            drawText(canvas, title, x + w / 2f, top + chipH / 2f + dp(4.2f * sc), 11.5f, true, white, live, Paint.Align.CENTER, maxWidth = w - dp(14f * sc))
            hitRects["$keyPrefix$i"] = RectF(x, top - dp(4f * sc), x + w, top + chipH + dp(4f * sc))
            cursor = x - dp(7f * sc)
        }
        return cursor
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
        else drawLetterTile(canvas, iconCx, iconCy, dp(26f * sc), n.appLabel.ifBlank { n.title }, live)
        val textX = left + dp(40f * sc)
        drawText(canvas, n.appLabel.uppercase(), textX, top + dp(8f * sc), 10f, true, whiteDim, live, maxWidth = right - textX)
        drawText(canvas, n.title.ifBlank { "Notification" }, textX, top + dp(31f * sc), 16f, true, white, live, maxWidth = right - textX)
        if (n.text.isNotBlank()) drawText(canvas, n.text.replace('\n', ' '), textX, top + dp(51f * sc), 12f, false, whiteSoft, live, maxWidth = right - textX)
        if (n.actions.isNotEmpty()) drawChipsBottom(canvas, rect, n.actions.map { ActivityAction(it.title) }, live, "nact", dp(12f * sc))
    }

    private fun transformHitRects(main: RectF, final: RectF, scale: Float) {
        val identity = abs(scale - 1f) < 0.0005f && abs(main.centerX() - final.centerX()) < 0.5f && abs(main.centerY() - final.centerY()) < 0.5f
        if (identity) return
        if (hitRects.isNotEmpty()) {
            val mapped = HashMap<String, RectF>(hitRects.size)
            for ((k, r) in hitRects) mapped[k] = mapRect(r, main, final, scale)
            hitRects.clear()
            hitRects.putAll(mapped)
        }
        if (seekTrackRect.width() > 0.5f) {
            val m = mapRect(RectF(seekTrackRect), main, final, scale)
            seekTrackRect.set(m)
        }
    }

    private fun mapRect(r: RectF, main: RectF, final: RectF, scale: Float): RectF {
        val cx = main.centerX() + (r.centerX() - final.centerX()) * scale
        val cy = main.centerY() + (r.centerY() - final.centerY()) * scale
        val hw = r.width() * scale / 2f
        val hh = r.height() * scale / 2f
        return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    // ================================================================ animation

    private var frameScheduled = false

    private fun swapProgress(): Float {
        if (!swapActive) return 1f
        val t = ((SystemClock.uptimeMillis() - swapStartMs) / 300f).coerceIn(0f, 1f)
        return 1f - (1f - t) * (1f - t)
    }

    private fun swapTick() {
        if (swapActive) {
            val raw = (SystemClock.uptimeMillis() - swapStartMs) / 300f
            if (raw >= 1f) {
                swapActive = false
                swapOldPrimary = null
                swapOldSecondary = null
                invalidate()
            }
        }
    }

    private fun shouldAnimateWaveform(primary: LiveActivity?): Boolean {
        if (previewMode || !isAttachedToWindow) return false
        val a = primary ?: return false
        if (!a.animates()) return false
        if (a.kind == ActivityKind.MUSIC) {
            // Onde de la pilule seulement : la carte musique affiche sa barre de progression.
            return effectiveExpansion() < 0.6f
        }
        return true
    }

    /**
     * Une image par rafraîchissement VSYNC (`postInvalidateOnAnimation`) uniquement si une onde
     * tourne ou si un échange est en cours ; rien au repos. Pas de minuterie 16 ms : sur un écran
     * 120/144 Hz la boucle suit le rythme de l'écran (l'onde est calculée depuis l'horloge).
     */
    private fun scheduleFramesIfNeeded(primary: LiveActivity?) {
        if (previewMode || !isAttachedToWindow) return
        if (frameScheduled) return
        val wave = shouldAnimateWaveform(primary)
        val swapping = swapActive && swapProgress() < 1f
        if (!wave && !swapping) return
        frameScheduled = true
        postInvalidateOnAnimation()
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
                    cancelPendingLongPress()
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
                        val dir = if (dx > 0f) 1 else -1
                        val fromCircle = circlePressed
                        cleanupTouch()
                        val second = hasSecondIsland()
                        swipeHandled = true
                        if (second) h.onSwitchActivity(dir)
                        else h.onHideActivity(if (fromCircle) 1 else 0)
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
