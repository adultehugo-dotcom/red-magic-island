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
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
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
import com.hugo.redmagicisland.core.IslandMetrics
import com.hugo.redmagicisland.core.IslandPhase
import com.hugo.redmagicisland.core.IslandSpring
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LayoutPolicy
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.core.StatusSnapshot
import com.hugo.redmagicisland.core.contentBlurPxFor
import com.hugo.redmagicisland.core.contentScaleFor
import com.hugo.redmagicisland.core.cornerRadiusPx
import com.hugo.redmagicisland.core.dominantArtColor
import com.hugo.redmagicisland.core.dormantWidthDp
import com.hugo.redmagicisland.core.expandedWidthPx
import com.hugo.redmagicisland.core.extractEta
import com.hugo.redmagicisland.core.extractNavCompact
import com.hugo.redmagicisland.core.formatDuration
import com.hugo.redmagicisland.core.glassBodyAlpha
import com.hugo.redmagicisland.core.islandPhase
import com.hugo.redmagicisland.core.laneIndex
import com.hugo.redmagicisland.core.maneuverDirection
import com.hugo.redmagicisland.core.rubberBand
import com.hugo.redmagicisland.core.specularStrengthFor
import com.hugo.redmagicisland.data.MediaCommand
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * L'île v1.4.0 : Dynamic Island façon Apple, ré-architecturée sur quatre états déterministes
 * (DORMANT, COMPACT_SINGLE, MINIMAL_DUAL, EXPANDED).
 *
 * - Ancre caméra : la forme est centrée sur le rectangle réel du cutout (DisplayCutout.boundingRects),
 *   ou sur le centre haut si la caméra est sous l'écran. Jamais hors écran.
 * - Surface : noir OLED pur (#000000) et AUCUN liseré en pilule / nœud ; en carte étirée seulement,
 *   reflets internes discrets (Noir Apple), verre noir à 95 % (Verre) ou liseré néon.
 * - Coins continus (superellipse) interpolés de la pilule (hauteur / 2) au rectangle 40 dp.
 * - Physique : ressort masse 1 / raideur 320 / amortissement 28 (0,783 ; réponse 0,35 s),
 *   étirement élastique lié à la vitesse, léger dépassement, contenu 0,85 → 1,0 et flou 8 px → 0.
 * - Deux activités : nœud détaché de 36 dp à 8 dp, pont visqueux (gooey) au rattachement / détachement.
 * - Gestes : appui simple = ouvrir l'appli ; appui long 300 ms + clic haptique = carte ; glissement
 *   horizontal = échange / masquer ; glissement vers le haut = replier ; échelle 0,96 au toucher et
 *   résistance élastique aux limites.
 * - La rangée est redessinée autour de l'île avec les vraies données ; rien n'est recouvert.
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

    /** Ancre caméra (coordonnées écran, px) : centre du cutout matériel ; <= 0 = centre de l'écran. */
    var cutoutCenterXPx: Float = 0f
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) else invalidate() } }
    /** Largeur du cutout matériel (px) ; 0 = caméra sous l'écran, largeur de référence centrée. */
    var cutoutWidthPx: Float = 0f
        set(v) { if (field != v) { field = v; if (!previewMode) applyExpansion(expansion) else invalidate() } }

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
    // Vitesse estimée du morphing (images successives) → étirement élastique directionnel.
    private var springVelocity = 0f
    private var lastExpansionValue = 0f
    private var lastExpansionMs = 0L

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
        /** Échelle du contenu pendant le morphing : 0,85 → 1,0. */
        val cScale: Float,
        val contentAlpha: Float,
        val compactAlpha: Float,
        val windowW: Float,
        val windowH: Float,
        val circleScale: Float,
        /** Largeur à réserver dans la bande : la forme si elle croise la rangée, 0 si elle est dessous. */
        val rowReservedW: Float,
        /** Rayon de flou de dissolution du contenu (px), 8 dp → 0. */
        val contentBlurPx: Float,
        /** Étirement élastique directionnel (fraction, ±4,5 %). */
        val stretch: Float,
        /** Ancre caméra (coordonnées écran, px). */
        val anchorX: Float,
        /** Décalage de la fenêtre par rapport au bord gauche de l'écran (mode réel). */
        val windowLeft: Float,
        val phase: IslandPhase,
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
                stiffness = IslandSpring.STIFFNESS
                dampingRatio = IslandSpring.DAMPING_RATIO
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
            springVelocity = 0f
            lastExpansionMs = 0L
            lastExpansionValue = target
            applyExpansion(target)
            return
        }
        spring?.cancel()
        lastExpansionMs = 0L
        lastExpansionValue = expansion
        springVelocity = 0f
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
        val clamped = v.coerceIn(0f, 1f + IslandSpring.MAX_OVERSHOOT)
        if (!previewMode) {
            val now = SystemClock.uptimeMillis()
            val dt = (now - lastExpansionMs) / 1000f
            if (lastExpansionMs > 0L && dt in 0.002f..0.08f) {
                springVelocity = ((clamped - lastExpansionValue) / dt).coerceIn(-30f, 30f)
            } else if (lastExpansionMs == 0L) {
                springVelocity = 0f
            }
            lastExpansionValue = clamped
            lastExpansionMs = now
        }
        expansion = clamped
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
            return 140f + if (n != null && n.actions.isNotEmpty()) 34f else 0f
        }
        val a = act ?: return 140f
        val base = when (a.kind) {
            ActivityKind.MUSIC -> 176f
            ActivityKind.TIMER -> 150f
            ActivityKind.NAVIGATION -> 168f
            ActivityKind.CALL -> 148f
            ActivityKind.RECORDING -> 152f
            ActivityKind.HOTSPOT -> 140f + if (a.actions.isNotEmpty()) 34f else 0f
            ActivityKind.RIDE, ActivityKind.DELIVERY -> 152f
            ActivityKind.SCORE -> 156f
            ActivityKind.FLIGHT -> 168f
            ActivityKind.CHARGING -> 152f
            ActivityKind.RINGER -> 142f
            ActivityKind.TRANSFER -> 148f
            ActivityKind.ACCESSORY -> 152f
            ActivityKind.AUTH -> 146f
            ActivityKind.BIOMETRIC -> 146f
            ActivityKind.PRIVACY_MIC, ActivityKind.PRIVACY_CAMERA -> 142f
            ActivityKind.PRIVACY_SCREEN -> 146f
            ActivityKind.GENERIC -> 140f + (if (a.progress != null) 14f else 0f) + (if (a.actions.isNotEmpty()) 34f else 0f)
        }
        return base.coerceIn(IslandMetrics.EXPANDED_MIN_HEIGHT_DP, IslandMetrics.EXPANDED_MAX_HEIGHT_DP)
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
        // v1.4.0 : la phase et la cible viennent de l'état RÉEL (state), pas de drawnState qui
        // garde l'ancien état pour le fondu de sortie ; sinon DORMANT devenait inatteignable après
        // une première ouverture et la pilule restait large de 128 dp au lieu de 104 dp.
        val targetSt = if (previewMode) previewState else state
        val expandedTarget = targetSt != IslandState.COLLAPSED
        val primary = primaryActivity()
        val sec = secondaryActivity()
        val hasPrimary = primary != null || (targetSt == IslandState.NOTIFICATION && notifications.isNotEmpty())
        val phase = islandPhase(expandedTarget, hasPrimary, sec != null)

        val compactH = dp(IslandMetrics.COMPACT_HEIGHT_DP * sc)
        val fullW = (if (previewMode) (if (width > 0) width.toFloat() else screenWidthPx) else if (screenWidthPx > 0f) screenWidthPx else width.toFloat()).coerceAtLeast(1f)
        val anchorX = anchorCenterX(fullW)
        // Pilule dormante : épouse le cutout matériel ; compacte : largeur de référence.
        val cutDormantW = dp(dormantWidthDp(cutoutWidthPx, d) * sc)
        val usable = (fullW - dp(8f * sc)).coerceAtLeast(1f)
        val dormantW = min(cutDormantW, usable).coerceAtLeast(1f)
        val compactW = max(dp(IslandMetrics.COMPACT_WIDTH_DP * sc), if (cutoutWidthPx > 0f) cutDormantW else 0f).coerceAtMost(usable).coerceAtLeast(1f)
        val compactShapeW = if (phase == IslandPhase.DORMANT) dormantW else compactW

        val drawBand = overStatusBar
        val statusH = if (statusBarHeightPx > 0f) statusBarHeightPx else dp(33f)
        val gapTop = dp(2f * sc)
        val autoBandH = max(statusH, compactH + 2f * gapTop)
        val bandH = if (bandOffsetPx > 0f) bandOffsetPx else if (drawBand) autoBandH else 0f
        val pillTop = if (bandH > 0f) (bandH - compactH) / 2f else 0f
        val statusRowBottom = if (bandH > 0f) bandH / 2f + dp(11f * sc) else 0f
        val cardTop = if (bandH > 0f) max(bandH - dp(6f * sc), statusRowBottom + dp(1f)) else 0f
        val maxW = (fullW - 2f * dp(5f * sc)).coerceAtLeast(compactShapeW).coerceAtLeast(1f)
        // Carte étirée : ~92 % de la largeur, hauteur 140–220 dp.
        val cardW = expandedWidthPx(fullW, d, sc).coerceAtMost(maxW)
        val cardH = dp(cardHeightDp(if (expandedTarget) st else IslandState.COLLAPSED, primary).coerceIn(IslandMetrics.EXPANDED_MIN_HEIGHT_DP, IslandMetrics.EXPANDED_MAX_HEIGHT_DP) * sc)

        val tTop = if (eff <= 0f) 0f else eff.pow(0.32f)
        // Largeur : compacte d'abord, puis grandit vite quand la forme est déjà descendue sous la
        // rangée (aucune icône recouverte, même une image sur 120/144 Hz).
        val tW = if (eff <= 0f) 0f else eff.pow(3.2f)
        val tH = if (eff <= 0f) 0f else eff.pow(1.15f)
        // Étirement élastique directionnel lié à la vitesse du ressort (±4,5 %), qui retombe vite.
        val ageMs = if (previewMode) Long.MAX_VALUE else SystemClock.uptimeMillis() - lastExpansionMs
        val stretch = if (previewMode) 0f else IslandSpring.stretchFor(springVelocity) * (if (ageMs in 0..48L) 1f - ageMs / 48f else 0f)
        val mainW = (lerp(compactShapeW, cardW, tW) * (1f + stretch)).coerceIn(compactShapeW * 0.96f, maxW)
        val mainH = (lerp(compactH, cardH, tH) * (1f + stretch * 0.35f)).coerceIn(compactH * 0.96f, cardH * (1f + IslandSpring.MAX_OVERSHOOT))
        val mainTop = max(0f, lerp(pillTop, cardTop, tTop))
        // Rayon de coin continu : pilule (hauteur / 2) → rectangle arrondi 40 dp.
        val radius = cornerRadiusPx(e, mainH, d)

        // Deuxième activité : nœud de 36 dp, écart 8 dp, rattachement avec pont visqueux.
        val presence = if (previewMode) (if (sec != null) 1f else 0f) else secondPresence.coerceIn(0f, 1.15f)
        val merge = 1f - smoothstep(0.03f, 0.42f, e)
        val circleScale = (presence * merge).coerceIn(0f, 1.15f)
        val nodeD = dp(IslandMetrics.NODE_DIAMETER_DP * sc)
        val circleD = nodeD * circleScale
        val gapBase = dp(IslandMetrics.NODE_GAP_DP * sc) * presence * (1f - smoothstep(0.04f, 0.36f, e)) -
            dp(4f * sc) * presence * smoothstep(0.12f, 0.42f, e)
        val extra = if (sec != null && circleD > 0.6f) gapBase + circleD else 0f
        val groupW = mainW + extra
        val left = (anchorX - groupW / 2f).coerceIn(dp(2f * sc), (fullW - groupW - dp(2f * sc)).coerceAtLeast(dp(2f * sc)))
        val main = RectF(left, mainTop, left + mainW, mainTop + mainH)
        val circle = if (sec != null && circleD > 0.8f) {
            val cy = if (bandH > 0f) bandH / 2f else compactH / 2f
            val cx0 = main.right + gapBase
            RectF(cx0, cy - circleD / 2f, cx0 + circleD, cy + circleD / 2f)
        } else null

        // Contenu : échelle 0,85 → 1,0, fondu croisé, flou de dissolution 8 dp → 0.
        val cScale = contentScaleFor(e)
        val contentAlpha = smoothstep(0.30f, 0.72f, e)
        val compactAlpha = 1f - smoothstep(0.18f, 0.52f, e)
        val contentBlurPx = contentBlurPxFor(e, d) * sc
        val finalCard = RectF(anchorX - cardW / 2f, cardTop, anchorX + cardW / 2f, cardTop + cardH)
        // Réservation dans la rangée : la forme ne gêne que si elle croise encore la hauteur des icônes.
        val rowBottomActual = if (bandH > 0f) bandH / 2f + dp(10f * sc) else 0f
        val rowReservedW = if (bandH > 0f && mainTop >= rowBottomActual - 0.5f) 0f else groupW
        var winH = max(
            bandH + dp(10f * sc),
            max(main.bottom + dp(10f * sc), (circle?.bottom ?: 0f) + dp(10f * sc)),
        )
        // Fenêtre réelle : largeur de la forme + marge d'ombre, centrée sur l'ancre caméra
        // (les zones hors forme laissent passer les gestes : seule la forme est tactile).
        var outMain = main
        var outCircle = circle
        var outCard = finalCard
        var outWindowW = fullW
        var windowLeft = 0f
        if (!previewMode && !bandOnly) {
            val margin = dp(8f * sc)
            val windowW = (groupW + 2f * margin).coerceAtMost(fullW)
            windowLeft = (anchorX - windowW / 2f).coerceIn(0f, (fullW - windowW).coerceAtLeast(0f))
            outMain = RectF(main); outMain.offset(-windowLeft, 0f)
            outCircle = circle?.let { RectF(it).apply { offset(-windowLeft, 0f) } }
            outCard = RectF(finalCard); outCard.offset(-windowLeft, 0f)
            outWindowW = windowW
            val bottom = max(outMain.bottom, (outCircle?.bottom ?: 0f))
            winH = max(if (bandH > 0f) bandH + dp(8f * sc) else 0f, bottom + dp(10f * sc))
        }
        return Geo(
            main = outMain, circle = outCircle, radius = radius, innerW = groupW, innerH = max(mainH, circleD),
            eRaw = eff, e = e, bandH = bandH, statusRowBottom = statusRowBottom,
            pillTop = pillTop, cardTop = cardTop, cardW = cardW, cardH = cardH,
            finalCard = outCard, cScale = cScale, contentAlpha = contentAlpha,
            compactAlpha = compactAlpha, windowW = outWindowW, windowH = winH, circleScale = circleScale,
            rowReservedW = rowReservedW, contentBlurPx = contentBlurPx, stretch = stretch,
            anchorX = anchorX, windowLeft = windowLeft, phase = phase,
        )
    }

    /** Centre de l'ancre caméra dans l'écran (ou dans la vue en aperçu). */
    private fun anchorCenterX(fullW: Float): Float {
        val cx = if (cutoutCenterXPx > 0f) cutoutCenterXPx else fullW / 2f
        return cx.coerceIn(fullW * 0.25f, fullW * 0.75f)
    }

    /** Centre de l'ancre caméra (coordonnées écran, px) : le service cale la fenêtre dessus. */
    fun islandAnchorCenterXPx(): Float {
        val fullW = if (screenWidthPx > 0f) screenWidthPx else width.toFloat().coerceAtLeast(1f)
        return anchorCenterX(fullW)
    }

    fun currentPhase(): IslandPhase = computeGeo().phase

    fun currentStretch(): Float = computeGeo().stretch

    fun currentCornerRadiusPx(): Float = computeGeo().radius

    fun currentContentScale(): Float = computeGeo().cScale

    fun currentContentBoundsPx(): RectF = RectF(computeGeo().main)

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

    /** Rectangles tactiles du dernier rendu (contrôles média, actions, scrubber) : preuves JUnit. */
    fun currentHitRects(): Map<String, RectF> = hitRects.mapValues { RectF(it.value) }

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
        val st = effectiveDrawnState()
        val primary = primaryActivity()
        val presence = if (previewMode) (if (secondaryActivity() != null) 1f else 0f) else secondPresence.coerceIn(0f, 1.15f)
        val strength = specularStrengthFor(geo.eRaw)
        // Retour tactile (échelle 0,96) et glissement élastique : appliqués au dessin, pas à la
        // géométrie de la fenêtre (aucune secousse de fenêtre pendant un geste).
        val drawMain = RectF(main)
        if (pressScale != 1f) scaleAround(drawMain, pressScale, main.centerX(), main.centerY())
        drawMain.offset(dragX, dragY)
        val drawCircle = geo.circle?.let { r ->
            val c = RectF(r)
            if (pressScale != 1f) scaleAround(c, pressScale, r.centerX(), r.centerY())
            c.offset(dragX, dragY)
            c
        }
        mainRect = drawMain
        circleRect = drawCircle
        hitRects.clear()
        seekTrackRect.setEmpty()

        // 1. Bande d'état noire opaque pleine largeur + rangée redessinée autour de l'île (aperçu).
        if (overStatusBar) {
            fillPaint.shader = null
            fillPaint.color = Color.BLACK
            canvas.drawRect(0f, 0f, geo.windowW, geo.bandH, fillPaint)
            drawStatusRow(canvas, geo)
        } else {
            statusLeftRect = null
            statusRightRect = null
        }

        // 2. Ombre portée douce : seulement quand la carte est ouverte (aucun pied externe en pilule).
        if (strength > 0.04f) {
            drawShadow(canvas, drawMain, geo.radius, strength)
            drawCircle?.let { drawShadow(canvas, it, it.width() / 2f, strength) }
        }

        // 3. Corps + reflets / liseré (thèmes). En pilule et en nœud : noir pur, zéro liseré visible.
        buildShape(path, drawMain, geo.radius)
        drawBody(canvas, path, drawMain, strength)
        drawRim(canvas, drawMain, geo.radius, strength)

        // 4. Contenu compact (identité + valeur vivante) qui s'efface pendant l'ouverture.
        val compactA = (geo.compactAlpha * 255f).toInt()
        if (compactA > 2 && primary != null) {
            canvas.save()
            canvas.clipPath(path)
            drawCompactWithSwap(canvas, drawMain, compactA)
            canvas.restore()
        }

        // 5. Carte élargie : échelle 0,85 → 1, flou 8 px → 0 (RenderEffect) et fondu, jamais coupé.
        if (st != IslandState.COLLAPSED && geo.contentAlpha > 0.01f) {
            val a = (geo.contentAlpha * 255f).toInt()
            val showNotif = st == IslandState.NOTIFICATION && notifications.isNotEmpty()
            if (showNotif || primary != null) {
                canvas.save()
                canvas.clipPath(path)
                drawExpandedLayer(canvas, geo, drawMain, a) { c ->
                    if (showNotif) drawNotificationCard(c, geo.finalCard, a)
                    else if (primary != null) drawExpanded(c, geo.finalCard, primary, a)
                }
                canvas.restore()
            }
        }

        // 6. Pont visqueux (metaball) au détachement / rattachement du nœud, puis le nœud lui-même.
        if (drawCircle != null) {
            val bridge = max(
                presence * smoothstep(0.02f, 0.24f, geo.e) * (1f - smoothstep(0.26f, 0.46f, geo.e)),
                if (!previewMode) (1f - smoothstep(0.55f, 0.98f, presence)) * presence else 0f,
            )
            if (bridge > 0.02f) drawLiquidBridge(canvas, drawMain, drawCircle, bridge, strength)
            val cr2 = drawCircle.width() / 2f
            tmpPath.reset()
            tmpPath.addRoundRect(drawCircle, cr2, cr2, Path.Direction.CW)
            drawBody(canvas, tmpPath, drawCircle, 0f)
            val alpha = (geo.circleScale.coerceIn(0f, 1f) * 255f).toInt()
            if (alpha > 2) {
                canvas.save()
                canvas.clipPath(tmpPath)
                drawMinimalWithSwap(canvas, drawCircle, alpha)
                canvas.restore()
            }
        }

        // 7. Animation continue uniquement si nécessaire (onde, échange, cercle, ressort, gestes).
        scheduleFramesIfNeeded(primary)
        swapTick()
    }

    private fun scaleAround(r: RectF, factor: Float, cx: Float, cy: Float) {
        r.left = cx + (r.left - cx) * factor
        r.right = cx + (r.right - cx) * factor
        r.top = cy + (r.top - cy) * factor
        r.bottom = cy + (r.bottom - cy) * factor
    }

    /** Dessine le contenu de la carte dans [geo.finalCard], mis à l'échelle et centré sur [main]. */
    private fun drawExpandedLayer(canvas: Canvas, geo: Geo, main: RectF, alpha: Int, draw: (Canvas) -> Unit) {
        val scale = geo.cScale
        val blur = geo.contentBlurPx
        val identity = abs(scale - 1f) < 0.002f &&
            abs(main.centerX() - geo.finalCard.centerX()) < 0.6f &&
            abs(main.centerY() - geo.finalCard.centerY()) < 0.6f
        if (identity || previewMode || blur <= 0.4f || Build.VERSION.SDK_INT < 31) {
            canvas.save()
            canvas.translate(main.centerX(), main.centerY())
            canvas.scale(scale, scale)
            canvas.translate(-geo.finalCard.centerX(), -geo.finalCard.centerY())
            draw(canvas)
            canvas.restore()
            transformHitRects(main, geo.finalCard, scale)
            return
        }
        // Dissolution gaussienne réelle (API 31+) : le contenu est enregistré dans un RenderNode
        // avec RenderEffect.createBlurEffect(8 px → 0), puis composé sur la carte. En aperçu JVM
        // (ou si le RenderNode est refusé), simple fondu + échelle : jamais de crash.
        try {
            val fw = kotlin.math.ceil(geo.finalCard.width()).toInt().coerceAtLeast(1)
            val fh = kotlin.math.ceil(geo.finalCard.height()).toInt().coerceAtLeast(1)
            val node = layerNode ?: RenderNode("islandContent").also { layerNode = it }
            node.setPosition(0, 0, fw, fh)
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
            val rec = node.beginRecording(fw, fh)
            rec.save()
            rec.translate(-geo.finalCard.left, -geo.finalCard.top)
            try {
                draw(rec)
            } finally {
                rec.restore()
                node.endRecording()
            }
            val dest = mapRect(RectF(geo.finalCard), main, geo.finalCard, scale)
            canvas.save()
            canvas.translate(dest.left, dest.top)
            canvas.scale(dest.width() / fw, dest.height() / fh)
            canvas.drawRenderNode(node)
            canvas.restore()
            transformHitRects(main, geo.finalCard, scale)
        } catch (_: Throwable) {
            // FRAGILE-OS: RenderEffect / RenderNode absent ou refusé → fondu + échelle, jamais de crash.
            canvas.save()
            canvas.translate(main.centerX(), main.centerY())
            canvas.scale(scale, scale)
            canvas.translate(-geo.finalCard.centerX(), -geo.finalCard.centerY())
            draw(canvas)
            canvas.restore()
            transformHitRects(main, geo.finalCard, scale)
        }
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
        // v1.4.0 : la place réservée est centrée sur l'ancre caméra (geo.anchorX), comme la forme ;
        // avec un poinçon décalé, la rangée ne se cale plus sur le centre de l'écran.
        val availLeft = (geo.anchorX - slotW / 2f - sidePad - dp(4f * sc)).coerceAtLeast(0f)
        val availRight = (geo.windowW - sidePad - (geo.anchorX + slotW / 2f) - dp(4f * sc)).coerceAtLeast(0f)
        val (leftSlots, rightSlots) = buildStatusSlots()
        val leftFit = fitSlots(leftSlots, availLeft, innerGap)
        val rightFit = fitSlots(rightSlots, availRight, innerGap)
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

    /**
     * Forme à coins continus (superellipse) : la courbe commence plus tôt qu'un arc circulaire
     * (k = 1,2 r, contrôle c = 0,76 r) et suit le rayon interpolé pilule → rectangle 40 dp.
     */
    private fun buildShape(p: Path, rect: RectF, r: Float) {
        p.reset()
        val w = rect.width()
        val h = rect.height()
        val rr = r.coerceIn(0f, min(w, h) / 2f)
        if (rr <= 0.5f) {
            p.addRect(rect, Path.Direction.CW)
            return
        }
        val k = min(rr * 1.2f, w / 2f)
        val c = rr * 0.76f
        p.moveTo(rect.left + k, rect.top)
        p.lineTo(rect.right - k, rect.top)
        p.cubicTo(rect.right - k + c, rect.top, rect.right, rect.top + k - c, rect.right, rect.top + k)
        p.lineTo(rect.right, rect.bottom - k)
        p.cubicTo(rect.right, rect.bottom - k + c, rect.right - k + c, rect.bottom, rect.right - k, rect.bottom)
        p.lineTo(rect.left + k, rect.bottom)
        p.cubicTo(rect.left + k - c, rect.bottom, rect.left, rect.bottom - k + c, rect.left, rect.bottom - k)
        p.lineTo(rect.left, rect.top + k)
        p.cubicTo(rect.left, rect.top + k - c, rect.left + k - c, rect.top, rect.left + k, rect.top)
        p.close()
    }

    private fun drawShadow(canvas: Canvas, rect: RectF, r: Float, strength: Float) {
        val s = strength.coerceIn(0f, 1f)
        val rr = r.coerceIn(0f, min(rect.width(), rect.height()) / 2f)
        shadowPaint.shader = null
        for (i in 2 downTo 1) {
            val grow = dp(i * 1.3f * sizeScale)
            tmpRect.set(rect.left - grow, rect.top - grow * 0.3f + dp(2.5f * sizeScale), rect.right + grow, rect.bottom + grow + dp(2.5f * sizeScale))
            shadowPaint.color = Color.argb(((if (i == 2) 12 else 22) * s).toInt().coerceIn(0, 255), 0, 0, 0)
            canvas.drawRoundRect(tmpRect, rr + grow, rr + grow, shadowPaint)
        }
    }

    private fun alphaColor(color: Int, factor: Float): Int {
        val a = (Color.alpha(color) * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    /**
     * Corps de la forme : NOIR OLED PUR (#000000) en pilule / nœud / minimal, SANS aucun liseré.
     * En carte étirée seulement ([strength] > 0) : reflet spéculaire interne discret (Noir Apple),
     * verre noir à 95 % avec sheen et grain (Verre) ou accents cyan/violet (Néon).
     */
    private fun drawBody(canvas: Canvas, shape: Path, rect: RectF, strength: Float) {
        fillPaint.shader = null
        val s = strength.coerceIn(0f, 1f)
        // v1.4.0 : alpha 255 → noir pur opaque en pilule / nœud ; alpha 242 (verre 95 %) en carte
        // étirée, sur la fenêtre TRANSLUCENTE de l'île : le contenu de l'appli transparaît à ~5 %.
        val bodyAlpha = (255f + (glassBodyAlpha() - 255f) * s).toInt().coerceIn(0, 255)
        fillPaint.color = Color.argb(bodyAlpha, 0, 0, 0)
        canvas.drawPath(shape, fillPaint)
        if (s <= 0.01f) return
        canvas.save()
        canvas.clipPath(shape)
        // 1) Reflet spéculaire interne en haut (les trois thèmes) : jamais un contour extérieur.
        val glowH = min(rect.height() * 0.42f, dp(16f * sizeScale))
        gradPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.top + glowH,
            intArrayOf(alphaColor(0x3AFFFFFF, s), alphaColor(0x12FFFFFF, s), 0x00FFFFFF),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + glowH, gradPaint)
        if (theme == IslandTheme.GLASS) {
            gradPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.5f,
                intArrayOf(alphaColor(0x2CB4E0FF, s), alphaColor(0x0E7FD8FF, s), 0x00000000),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            canvas.save()
            canvas.rotate(-24f, rect.centerX(), rect.centerY())
            val span = rect.width() * 1.6f
            gradPaint.shader = LinearGradient(
                rect.centerX() - span / 2f, rect.centerY(), rect.centerX() + span / 2f, rect.centerY(),
                intArrayOf(0x00FFFFFF, alphaColor(0x16FFFFFF, s), 0x00FFFFFF, alphaColor(0x0DFFFFFF, s), 0x00FFFFFF),
                floatArrayOf(0f, 0.30f, 0.46f, 0.62f, 1f), Shader.TileMode.CLAMP,
            )
            tmpRect.set(rect.centerX() - span / 2f, rect.top - rect.height(), rect.centerX() + span / 2f, rect.bottom + rect.height())
            canvas.drawRect(tmpRect, gradPaint)
            canvas.restore()
            gradPaint.shader = LinearGradient(
                rect.left, rect.bottom - rect.height() * 0.34f, rect.left, rect.bottom,
                intArrayOf(0x00000000, alphaColor(0x1A63C8FF, s)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            fillPaint.shader = null
            for (i in 0 until 34) {
                val fx = ((i * 73) % 97) / 97f
                val fy = ((i * 41) % 89) / 89f
                fillPaint.color = alphaColor(if (i % 2 == 0) 0x10FFFFFF else 0x18000000, s)
                canvas.drawCircle(rect.left + fx * rect.width(), rect.top + fy * rect.height(), dp(0.62f), fillPaint)
            }
        } else if (theme == IslandTheme.NEON) {
            gradPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + rect.height() * 0.55f,
                intArrayOf(alphaColor(0x2400E5FF, s), alphaColor(0x0E7C4DFF, s), 0x00000000),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
            gradPaint.shader = LinearGradient(
                rect.left, rect.bottom - rect.height() * 0.4f, rect.left, rect.bottom,
                intArrayOf(0x00000000, alphaColor(0x227C4DFF, s)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, gradPaint)
        }
        canvas.restore()
    }

    /** Liseré / reflets de bord : uniquement en carte étirée, toujours À L'INTÉRIEUR de la forme. */
    private fun drawRim(canvas: Canvas, rect: RectF, r: Float, strength: Float) {
        if (strength <= 0.01f) return
        val s = strength.coerceIn(0f, 1f)
        val sw = dp(rimThicknessDp).coerceIn(dp(0.7f), dp(2.6f))
        val inset = sw / 2f + dp(0.6f)
        when (theme) {
            IslandTheme.APPLE_BLACK -> {
                rimPaint.shader = null
                rimPaint.strokeWidth = sw
                rimPaint.color = white
                rimPaint.alpha = (0x22 * s).toInt().coerceIn(0, 255)
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                buildShape(tmpPath, tmpRect, rr)
                canvas.drawPath(tmpPath, rimPaint)
            }
            IslandTheme.GLASS -> {
                rimPaint.shader = null
                rimPaint.alpha = (0x8A * s).toInt().coerceIn(0, 255)
                rimPaint.strokeWidth = sw
                rimPaint.color = white
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                buildShape(tmpPath, tmpRect, rr)
                canvas.drawPath(tmpPath, rimPaint)
                val in2 = sw * 1.9f
                rimPaint.strokeWidth = sw * 0.75f
                rimPaint.color = 0xFFB4E0FF.toInt()
                rimPaint.alpha = (0x2E * s).toInt().coerceIn(0, 255)
                tmpRect.set(rect.left + in2, rect.top + in2, rect.right - in2, rect.bottom - in2)
                if (tmpRect.width() > 4f && tmpRect.height() > 4f) {
                    buildShape(tmpPath, tmpRect, (r - in2).coerceIn(0f, tmpRect.height() / 2f))
                    canvas.drawPath(tmpPath, rimPaint)
                }
            }
            IslandTheme.NEON -> {
                val cols = intArrayOf(neonCyan, neonViolet, 0xFFB388FF.toInt())
                val pos = floatArrayOf(0f, 0.5f, 1f)
                tmpRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                val rr = min(r - inset, tmpRect.height() / 2f).coerceAtLeast(0f)
                buildShape(tmpPath, tmpRect, rr)
                rimPaint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, cols, pos, Shader.TileMode.CLAMP)
                rimPaint.alpha = (54 * s).toInt().coerceIn(0, 255)
                rimPaint.strokeWidth = sw * 3.4f
                canvas.drawPath(tmpPath, rimPaint)
                rimPaint.alpha = (255 * s).toInt().coerceIn(0, 255)
                rimPaint.strokeWidth = sw
                canvas.drawPath(tmpPath, rimPaint)
            }
        }
    }

    /**
     * Pont visqueux entre la pilule et le nœud détaché (effet métaball) : la « taille » se resserre
     * au milieu et s'évanouit quand [strength] tend vers 0. Il est recouvert par le nœud dessiné après.
     */
    private fun drawLiquidBridge(canvas: Canvas, main: RectF, circle: RectF, strength: Float, expandedStrength: Float) {
        val s = strength.coerceIn(0f, 1f)
        val cy = circle.centerY()
        val minH = min(main.height(), circle.height())
        val neck = minH * (0.16f + 0.44f * s)
        val x0 = main.right - dp(3f)
        val x1 = circle.centerX()
        val midX = (x0 + x1) / 2f
        tmpPath.reset()
        tmpPath.moveTo(x0, cy - neck / 2f)
        tmpPath.cubicTo(midX, cy - neck * 0.14f, midX, cy - neck * 0.14f, x1, cy - neck * 0.44f)
        tmpPath.lineTo(x1, cy + neck * 0.44f)
        tmpPath.cubicTo(midX, cy + neck * 0.14f, midX, cy + neck * 0.14f, x0, cy + neck / 2f)
        tmpPath.close()
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        canvas.drawPath(tmpPath, fillPaint)
    }

    // ================================================================ helpers dessin

    private val monoBoldTf: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private fun drawText(
        c: Canvas, s: String, x: Float, baseline: Float, sizeDp: Float, bold: Boolean, color: Int,
        alpha: Int = 255, align: Paint.Align = Paint.Align.LEFT, tabular: Boolean = false,
        medium: Boolean = false, maxWidth: Float = -1f, mono: Boolean = false,
    ) {
        if (s.isEmpty()) return
        tp.typeface = if (mono) monoBoldTf else if (bold) boldTf else if (medium) mediumTf else regularTf
        tp.textSize = dp(sizeDp * sizeScale)
        tp.color = color
        tp.alpha = alpha.coerceIn(0, 255)
        tp.textAlign = align
        tp.fontFeatureSettings = if (tabular) "tnum" else null
        val out = if (maxWidth > 0f) ellipsizeText(s, tp, maxWidth) else s
        c.drawText(out, x, baseline, tp)
    }

    private fun measure(s: String, sizeDp: Float, bold: Boolean, medium: Boolean = false, tabular: Boolean = false, mono: Boolean = false): Float {
        tp.typeface = if (mono) monoBoldTf else if (bold) boldTf else if (medium) mediumTf else regularTf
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

    private fun baseline(sizeDp: Float, cy: Float, mono: Boolean = false): Float {
        tp.typeface = if (mono) monoBoldTf else boldTf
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

    private fun neonOr(color: Int): Int = if (theme == IslandTheme.NEON) neonCyan else color

    /**
     * Onde animée (barres arrondies), réactive en fréquence : chaque barre a sa propre vitesse et
     * son propre déphasage (graves au centre, aigus sur les bords). [heightPx] déjà multiplié par l'échelle.
     * 6 barres par défaut comme l'égaliseur de la pilule Apple.
     */
    private fun drawWaveform(c: Canvas, left: Float, right: Float, cy: Float, heightPx: Float, color: Int, alpha: Int, animated: Boolean, bars: Int = 6) {
        if (right - left < dp(6f)) return
        val gap = (right - left) / (bars * 2f - 1f).coerceAtLeast(1f)
        val bw = gap.coerceAtLeast(dp(1.8f))
        val t = if (animated && !previewMode) (SystemClock.uptimeMillis() % 20000L) / 1000f else 0f
        val h = dp(heightPx)
        val fixed = floatArrayOf(0.38f, 0.72f, 0.55f, 0.95f, 0.64f, 0.44f, 0.58f, 0.80f, 0.50f, 0.70f)
        for (i in 0 until bars) {
            val shape = if (animated && !previewMode) {
                val center = 1f - abs((i + 0.5f) / bars - 0.5f) * 1.15f
                val react = abs(sin((t * (2.1 + i * 0.37) + i * 1.31).toDouble()).toFloat())
                val react2 = abs(sin((t * (3.7 + i * 0.19) + i * 0.57).toDouble()).toFloat())
                ((0.22f + 0.78f * (0.62f * react + 0.38f * react2)) * (0.55f + 0.45f * center)).coerceIn(0.20f, 1f)
            } else {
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
        ActivityKind.HOTSPOT -> blueIos
        ActivityKind.RIDE, ActivityKind.FLIGHT -> 0xFF64D2FF.toInt()
        ActivityKind.DELIVERY -> orangeIos
        ActivityKind.SCORE -> 0xFF30D158.toInt()
        ActivityKind.CHARGING, ActivityKind.AUTH -> greenIos
        ActivityKind.RINGER -> 0xFFFFD60A.toInt()
        ActivityKind.TRANSFER -> blueIos
        ActivityKind.ACCESSORY -> 0xFFBF5AF2.toInt()
        ActivityKind.BIOMETRIC -> 0xFF64D2FF.toInt()
        ActivityKind.PRIVACY_MIC -> orangeIos
        ActivityKind.PRIVACY_CAMERA -> greenIos
        ActivityKind.PRIVACY_SCREEN -> redIos
        else -> white
    }

    /** Couleur d'accent : les indicateurs de confidentialité et la charge gardent leur couleur Apple. */
    private fun accentFor(kind: ActivityKind): Int = when (kind) {
        ActivityKind.PRIVACY_MIC -> orangeIos
        ActivityKind.PRIVACY_CAMERA -> greenIos
        ActivityKind.PRIVACY_SCREEN -> redIos
        ActivityKind.CHARGING, ActivityKind.AUTH -> greenIos
        ActivityKind.CALL -> greenIos
        else -> if (theme == IslandTheme.NEON) neonCyan else kindAccent(kind)
    }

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
            ActivityKind.RIDE -> {
                fillPaint.color = col
                tmpRect.set(cx - s * 0.42f, cy - s * 0.18f, cx + s * 0.42f, cy + s * 0.18f)
                c.drawRoundRect(tmpRect, s * 0.16f, s * 0.16f, fillPaint)
                tmpRect.set(cx - s * 0.26f, cy - s * 0.32f, cx + s * 0.20f, cy - s * 0.04f)
                c.drawRoundRect(tmpRect, s * 0.13f, s * 0.13f, fillPaint)
                c.drawCircle(cx - s * 0.24f, cy + s * 0.24f, s * 0.12f, fillPaint)
                c.drawCircle(cx + s * 0.24f, cy + s * 0.24f, s * 0.12f, fillPaint)
            }
            ActivityKind.DELIVERY -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.11f
                tmpRect.set(cx - s * 0.38f, cy - s * 0.24f, cx + s * 0.38f, cy + s * 0.40f)
                c.drawRoundRect(tmpRect, s * 0.08f, s * 0.08f, strokePaint)
                c.drawLine(cx - s * 0.38f, cy - s * 0.06f, cx, cy - s * 0.32f, strokePaint)
                c.drawLine(cx + s * 0.38f, cy - s * 0.06f, cx, cy - s * 0.32f, strokePaint)
                c.drawLine(cx, cy - s * 0.32f, cx, cy - s * 0.06f, strokePaint)
            }
            ActivityKind.SCORE -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.10f
                c.drawCircle(cx, cy, s * 0.38f, strokePaint)
                fillPaint.color = col
                tmpPath.reset()
                tmpPath.moveTo(cx, cy - s * 0.22f); tmpPath.lineTo(cx + s * 0.22f, cy); tmpPath.lineTo(cx, cy + s * 0.22f); tmpPath.lineTo(cx - s * 0.22f, cy); tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActivityKind.FLIGHT -> {
                fillPaint.color = col
                tmpPath.reset()
                tmpPath.moveTo(cx, cy - s * 0.46f)
                tmpPath.lineTo(cx + s * 0.14f, cy - s * 0.06f)
                tmpPath.lineTo(cx + s * 0.46f, cy + s * 0.12f)
                tmpPath.lineTo(cx + s * 0.46f, cy + s * 0.24f)
                tmpPath.lineTo(cx + s * 0.12f, cy + s * 0.16f)
                tmpPath.lineTo(cx + s * 0.08f, cy + s * 0.40f)
                tmpPath.lineTo(cx + s * 0.20f, cy + s * 0.48f)
                tmpPath.lineTo(cx + s * 0.20f, cy + s * 0.54f)
                tmpPath.lineTo(cx - s * 0.02f, cy + s * 0.46f)
                tmpPath.lineTo(cx - s * 0.12f, cy + s * 0.16f)
                tmpPath.lineTo(cx - s * 0.36f, cy + s * 0.16f)
                tmpPath.lineTo(cx - s * 0.46f, cy + s * 0.04f)
                tmpPath.lineTo(cx - s * 0.14f, cy - s * 0.06f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActivityKind.CHARGING -> {
                fillPaint.color = col
                tmpPath.reset()
                tmpPath.moveTo(cx + s * 0.10f, cy - s * 0.48f)
                tmpPath.lineTo(cx - s * 0.26f, cy + s * 0.06f)
                tmpPath.lineTo(cx - s * 0.02f, cy + s * 0.06f)
                tmpPath.lineTo(cx - s * 0.12f, cy + s * 0.48f)
                tmpPath.lineTo(cx + s * 0.26f, cy - s * 0.08f)
                tmpPath.lineTo(cx + s * 0.02f, cy - s * 0.08f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            ActivityKind.RINGER -> {
                fillPaint.color = col
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.34f, cy + s * 0.20f)
                tmpPath.cubicTo(cx - s * 0.20f, cy + s * 0.08f, cx - s * 0.24f, cy - s * 0.28f, cx, cy - s * 0.34f)
                tmpPath.cubicTo(cx + s * 0.24f, cy - s * 0.28f, cx + s * 0.20f, cy + s * 0.08f, cx + s * 0.34f, cy + s * 0.20f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
                c.drawCircle(cx, cy + s * 0.36f, s * 0.12f, fillPaint)
            }
            ActivityKind.TRANSFER -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.12f
                c.drawLine(cx, cy - s * 0.34f, cx, cy + s * 0.18f, strokePaint)
                c.drawLine(cx - s * 0.20f, cy - s * 0.12f, cx, cy - s * 0.34f, strokePaint)
                c.drawLine(cx + s * 0.20f, cy - s * 0.12f, cx, cy - s * 0.34f, strokePaint)
                c.drawLine(cx + s * 0.26f, cy + s * 0.38f, cx - s * 0.26f, cy + s * 0.38f, strokePaint)
            }
            ActivityKind.ACCESSORY -> {
                fillPaint.color = col
                c.drawCircle(cx - s * 0.20f, cy - s * 0.16f, s * 0.17f, fillPaint)
                c.drawCircle(cx + s * 0.20f, cy - s * 0.16f, s * 0.17f, fillPaint)
                tmpRect.set(cx - s * 0.27f, cy - s * 0.06f, cx - s * 0.13f, cy + s * 0.42f)
                c.drawRoundRect(tmpRect, s * 0.07f, s * 0.07f, fillPaint)
                tmpRect.set(cx + s * 0.13f, cy - s * 0.06f, cx + s * 0.27f, cy + s * 0.42f)
                c.drawRoundRect(tmpRect, s * 0.07f, s * 0.07f, fillPaint)
            }
            ActivityKind.AUTH -> {
                fillPaint.color = col
                c.drawCircle(cx, cy, s * 0.42f, fillPaint)
                strokePaint.color = 0xFF000000.toInt()
                strokePaint.strokeWidth = s * 0.12f
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.20f, cy + s * 0.02f); tmpPath.lineTo(cx - s * 0.05f, cy + s * 0.17f); tmpPath.lineTo(cx + s * 0.22f, cy - s * 0.16f)
                c.drawPath(tmpPath, strokePaint)
            }
            ActivityKind.BIOMETRIC -> {
                strokePaint.color = col
                strokePaint.strokeWidth = s * 0.10f
                tmpRect.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f)
                c.drawRoundRect(tmpRect, s * 0.20f, s * 0.20f, strokePaint)
                fillPaint.color = col
                c.drawCircle(cx - s * 0.15f, cy - s * 0.08f, s * 0.06f, fillPaint)
                c.drawCircle(cx + s * 0.15f, cy - s * 0.08f, s * 0.06f, fillPaint)
                tmpRect.set(cx - s * 0.16f, cy + s * 0.06f, cx + s * 0.16f, cy + s * 0.24f)
                c.drawArc(tmpRect, 20f, 140f, false, strokePaint)
            }
            ActivityKind.PRIVACY_MIC, ActivityKind.PRIVACY_CAMERA, ActivityKind.PRIVACY_SCREEN -> {
                fillPaint.color = col
                c.drawCircle(cx, cy, s * 0.28f, fillPaint)
            }
        }
    }

    /** Pastille de confidentialité (point orange micro, vert caméra, rouge enregistrement). */
    private fun privacyDot(c: Canvas, cx: Float, cy: Float, color: Int, pulse: Boolean, alpha: Int) {
        val live = alpha.coerceIn(0, 255)
        fillPaint.shader = null
        if (pulse) {
            val p = 0.35f + 0.65f * pulse01(1200L)
            fillPaint.color = Color.argb((live * 0.35f * p).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
            c.drawCircle(cx, cy, dp(8f * sizeScale), fillPaint)
        }
        fillPaint.color = Color.argb(live, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(cx, cy, dp(4.6f * sizeScale), fillPaint)
    }

    private fun drawCheckBadge(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int) {
        val live = alpha.coerceIn(0, 255)
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(cx, cy, r, fillPaint)
        strokePaint.color = Color.argb(live, 0, 0, 0)
        strokePaint.strokeWidth = r * 0.28f
        strokePaint.strokeCap = Paint.Cap.ROUND
        tmpPath.reset()
        tmpPath.moveTo(cx - r * 0.42f, cy + r * 0.02f)
        tmpPath.lineTo(cx - r * 0.10f, cy + r * 0.34f)
        tmpPath.lineTo(cx + r * 0.46f, cy - r * 0.32f)
        c.drawPath(tmpPath, strokePaint)
    }

    private fun pulse01(periodMs: Long = 1400L): Float {
        if (previewMode) return 0.7f
        val p = (SystemClock.uptimeMillis() % periodMs) / periodMs.toFloat()
        return 0.5f + 0.5f * sin((p * 2f * Math.PI).toFloat())
    }

    private fun drawProgressRing(
        c: Canvas, cx: Float, cy: Float, radius: Float, stroke: Float, progress: Float,
        color: Int, alpha: Int, track: Int = 0x33FFFFFF, startAngle: Float = -90f,
    ) {
        val live = alpha.coerceIn(0, 255)
        strokePaint.shader = null
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = stroke
        strokePaint.color = track
        strokePaint.alpha = (live * 0.85f).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, radius, strokePaint)
        strokePaint.color = color
        strokePaint.alpha = live
        tmpRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        c.drawArc(tmpRect, startAngle, 360f * progress.coerceIn(0f, 1f), false, strokePaint)
        strokePaint.alpha = 255
    }

    /** Flèche de manœuvre : 0 tout droit, 1 gauche, 2 droite, 3 demi-tour. */
    private fun drawManeuver(c: Canvas, cx: Float, cy: Float, sizePx: Float, dir: Int, color: Int, alpha: Int) {
        val s = sizePx
        val col = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        fillPaint.shader = null
        fillPaint.color = col
        strokePaint.color = col
        strokePaint.strokeWidth = s * 0.15f
        strokePaint.strokeCap = Paint.Cap.ROUND
        tmpPath.reset()
        when (dir) {
            3 -> {
                tmpPath.moveTo(cx + s * 0.26f, cy + s * 0.42f)
                tmpPath.lineTo(cx + s * 0.26f, cy - s * 0.16f)
                tmpPath.cubicTo(cx + s * 0.26f, cy - s * 0.50f, cx - s * 0.26f, cy - s * 0.50f, cx - s * 0.26f, cy - s * 0.16f)
                tmpPath.lineTo(cx - s * 0.26f, cy + s * 0.08f)
                c.drawPath(tmpPath, strokePaint)
                tmpPath.reset()
                tmpPath.moveTo(cx - s * 0.44f, cy - s * 0.10f); tmpPath.lineTo(cx - s * 0.26f, cy + s * 0.12f); tmpPath.lineTo(cx - s * 0.08f, cy - s * 0.10f); tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            1, 2 -> {
                val d = if (dir == 1) -1f else 1f
                tmpPath.moveTo(cx - d * s * 0.32f, cy + s * 0.44f)
                tmpPath.lineTo(cx - d * s * 0.32f, cy - s * 0.02f)
                tmpPath.cubicTo(cx - d * s * 0.32f, cy - s * 0.26f, cx - d * s * 0.16f, cy - s * 0.34f, cx + d * s * 0.10f, cy - s * 0.34f)
                c.drawPath(tmpPath, strokePaint)
                tmpPath.reset()
                tmpPath.moveTo(cx + d * s * 0.36f, cy - s * 0.34f)
                tmpPath.lineTo(cx + d * s * 0.06f, cy - s * 0.54f)
                tmpPath.lineTo(cx + d * s * 0.06f, cy - s * 0.14f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
            else -> {
                tmpPath.moveTo(cx, cy + s * 0.46f)
                tmpPath.lineTo(cx, cy - s * 0.28f)
                c.drawPath(tmpPath, strokePaint)
                tmpPath.reset()
                tmpPath.moveTo(cx, cy - s * 0.50f)
                tmpPath.lineTo(cx + s * 0.22f, cy - s * 0.20f)
                tmpPath.lineTo(cx - s * 0.22f, cy - s * 0.20f)
                tmpPath.close()
                c.drawPath(tmpPath, fillPaint)
            }
        }
    }

    /** Badge de source / sortie (AirPods, WhatsApp, Téléphone…) : petite capsule sombre, texte blanc. */
    private fun drawBadge(c: Canvas, right: Float, cy: Float, text: String, alpha: Int): Float {
        if (text.isBlank()) return 0f
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val tw = measure(text, 9.5f, true, medium = true)
        val w = (tw + dp(14f * sc)).coerceAtMost(dp(120f * sc))
        val h = dp(18f * sc)
        tmpRect.set(right - w, cy - h / 2f, right, cy + h / 2f)
        roundRect(c, tmpRect, h / 2f, 0xFF2C2C2E.toInt(), live)
        drawText(c, text, right - w / 2f, baseline(9.5f, cy), 9.5f, true, white, live, Paint.Align.CENTER, maxWidth = w - dp(8f * sc), medium = true)
        return w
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
            t.contains("fermer") || t.contains("close") || t.contains("annul") || t.contains("itin") || t.startsWith("fin") -> ActionGlyph.CLOSE
            t.contains("ok") || t.contains("valider") || t.contains("terminé") -> ActionGlyph.CHECK
            else -> ActionGlyph.OPEN
        }
    }

    private fun isRedAction(title: String): Boolean {
        val t = title.lowercase()
        return t.contains("raccroch") || t.contains("hang") || t.contains("end") || t.contains("arrêt") || t.contains("arret") || t.contains("stop") || t.contains("exit") || t.contains("quitt") || t.contains("annul") || t.contains("itin") || t.startsWith("fin") || t.contains("fermer")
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

    private var artSrc: Bitmap? = null
    private var artColor: Int = 0xFFFFFFFF.toInt()

    /** Couleur dominante de la pochette (cache par bitmap) : teinte l'onde de la pilule. */
    private fun artAccent(bmp: Bitmap?): Int {
        if (bmp == null) return white
        if (bmp !== artSrc) {
            artSrc = bmp
            artColor = dominantArtColor(bmp)
        }
        return artColor
    }

    /**
     * Pilule compacte (état COMPACT_SINGLE) : emplacement gauche (pochette, glyphe, anneau) et
     * emplacement droit (onde 6 barres, valeur vivante tabulaire, minuterie mono).
     */
    private fun drawCompact(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val cy = rect.centerY()
        val left = rect.left + dp(12f * sc)
        val leftCx = left + dp(14f * sc)
        val right = rect.right - dp(12f * sc)
        val trailW = dp(46f * sc)
        val trailLeft = right - trailW
        val now = SystemClock.elapsedRealtime()
        val live = alpha.coerceIn(0, 255)
        when (a.kind) {
            ActivityKind.MUSIC -> {
                val artSize = dp(26f * sc)
                if (a.art != null) {
                    bmpRect.set(leftCx - artSize / 2f, cy - artSize / 2f, leftCx + artSize / 2f, cy + artSize / 2f)
                    drawBitmapRounded(canvas, a.art, bmpRect, dp(7f * sc), live)
                } else {
                    drawKindGlyph(canvas, ActivityKind.MUSIC, leftCx, cy, dp(19f * sc), accentInk(), live)
                }
                // Onde 6 barres teintée de la couleur dominante de la pochette.
                val tint = if (theme == IslandTheme.NEON) neonCyan else artAccent(a.art)
                drawWaveform(canvas, trailLeft, right, cy, 17f * sc, tint, if (a.playing) live else (live * 0.55f).toInt(), animated = a.playing, bars = 6)
            }
            ActivityKind.TIMER -> {
                val ink = accentFor(ActivityKind.TIMER)
                drawProgressRing(canvas, leftCx, cy, dp(11f * sc), dp(2.2f * sc), a.progress ?: 0.72f, ink, live)
                drawKindGlyph(canvas, ActivityKind.TIMER, leftCx, cy, dp(11.5f * sc), ink, live)
                drawText(canvas, formatDuration(a.timerMs(now)), right, baseline(14f, cy, mono = true), 14f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW, mono = true)
            }
            ActivityKind.NAVIGATION -> {
                val dir = maneuverDirection(a.subtitle, a.title, a.text)
                drawManeuver(canvas, leftCx, cy, dp(19f * sc), dir, accentFor(ActivityKind.NAVIGATION), live)
                val distX = leftCx + dp(17f * sc)
                val dist = a.compactText.ifBlank { extractNavCompact(a.title, a.subtitle, a.text) }
                val eta = extractEta(a.text, a.subtitle, a.compactText)
                val etaW = if (eta.isNotBlank()) measure(eta, 12.5f, true, tabular = true) else 0f
                val distMax = (right - etaW - dp(8f * sc)) - distX
                drawText(canvas, dist, distX, baseline(14f, cy), 14f, true, white, live, Paint.Align.LEFT, tabular = true, maxWidth = distMax.coerceAtLeast(dp(20f)))
                if (eta.isNotBlank()) drawText(canvas, eta, right, baseline(12.5f, cy), 12.5f, true, whiteSoft, live, Paint.Align.RIGHT, tabular = true)
            }
            ActivityKind.CALL -> {
                // Avatar (initiales) ou combiné vert + durée vivante, puis onde vocale à droite.
                val avR = dp(11f * sc)
                val initials = a.title.trim().split(Regex("\\s+")).mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("").ifBlank { "" }
                fillPaint.shader = null
                fillPaint.color = if (initials.isNotBlank()) 0xFF3A3A3C.toInt() else greenIos
                canvas.drawCircle(leftCx, cy, avR, fillPaint)
                if (initials.isNotBlank()) drawText(canvas, initials, leftCx, baseline(10.5f, cy), 10.5f, true, white, live, Paint.Align.CENTER)
                else drawKindGlyph(canvas, ActivityKind.CALL, leftCx, cy, dp(12f * sc), white, live)
                val durX = leftCx + avR + dp(7f * sc)
                val waveW = dp(32f * sc)
                drawText(canvas, formatDuration(a.timerMs(now)), durX, baseline(13.5f, cy, mono = true), 13.5f, true, white, live, Paint.Align.LEFT, tabular = true, maxWidth = (right - waveW - dp(6f * sc) - durX).coerceAtLeast(dp(28f)), mono = true)
                drawWaveform(canvas, right - waveW, right, cy, 15f * sc, neonOr(greenIos), live, animated = a.timerRunning, bars = 5)
            }
            ActivityKind.RECORDING -> {
                drawKindGlyph(canvas, ActivityKind.RECORDING, leftCx, cy, dp(18f * sc), accentFor(ActivityKind.RECORDING), live)
                drawWaveform(canvas, trailLeft, right, cy, 15f * sc, accentFor(ActivityKind.RECORDING), live, animated = a.timerRunning, bars = 6)
            }
            ActivityKind.HOTSPOT -> {
                drawKindGlyph(canvas, ActivityKind.HOTSPOT, leftCx, cy, dp(19f * sc), accentFor(ActivityKind.HOTSPOT), live)
                if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, baseline(13f, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.PRIVACY_MIC -> {
                // Point orange + libellé à gauche, onde vivante à droite (jamais superposée au texte).
                val waveW = dp(34f * sc)
                privacyDot(canvas, leftCx, cy, orangeIos, pulse = false, alpha = live)
                val labelX = leftCx + dp(12f * sc)
                drawText(canvas, "Micro", labelX, baseline(13f, cy), 13f, true, white, live, maxWidth = (right - waveW - dp(6f * sc)) - labelX)
                drawWaveform(canvas, right - waveW, right, cy, 14f * sc, orangeIos, live, animated = a.timerRunning, bars = 5)
            }
            ActivityKind.PRIVACY_CAMERA -> {
                // Point vert + libellé lisible (jamais de doublon ni de troncature).
                privacyDot(canvas, leftCx, cy, greenIos, pulse = false, alpha = live)
                val labelX = leftCx + dp(12f * sc)
                drawText(canvas, "Caméra", labelX, baseline(13f, cy), 13f, true, white, live, maxWidth = right - labelX)
            }
            ActivityKind.PRIVACY_SCREEN -> {
                // Pilule rouge pulsante + chrono.
                val p = if (previewMode) 1f else (0.35f + 0.65f * pulse01(1200L))
                fillPaint.shader = null
                fillPaint.color = Color.argb((live * p).toInt().coerceIn(0, 255), Color.red(redIos), Color.green(redIos), Color.blue(redIos))
                tmpRect.set(left, cy - dp(7f * sc), left + dp(20f * sc), cy + dp(7f * sc))
                canvas.drawRoundRect(tmpRect, dp(7f * sc), dp(7f * sc), fillPaint)
                fillPaint.color = white
                canvas.drawCircle(left + dp(7f * sc), cy, dp(2.4f * sc), fillPaint)
                drawText(canvas, formatDuration(a.timerMs(now)), right, baseline(14f, cy, mono = true), 14f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW, mono = true)
            }
            ActivityKind.CHARGING -> {
                val pct = (a.progress ?: 0f).coerceIn(0f, 1f)
                val shown = if (previewMode) pct else (pct * (0.75f + 0.25f * pulse01(1600L)))
                drawProgressRing(canvas, leftCx, cy, dp(11f * sc), dp(2.2f * sc), shown, greenIos, live)
                drawKindGlyph(canvas, ActivityKind.CHARGING, leftCx, cy, dp(11f * sc), greenIos, live)
                drawText(canvas, a.compactText, right, baseline(14f, cy, mono = true), 14f, true, greenIos, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW, mono = true)
            }
            ActivityKind.RINGER -> {
                drawKindGlyph(canvas, ActivityKind.RINGER, leftCx, cy, dp(18f * sc), accentFor(ActivityKind.RINGER), live)
                drawText(canvas, a.compactText.ifBlank { a.title }, right, baseline(12.5f, cy), 12.5f, true, white, live, Paint.Align.RIGHT, maxWidth = (right - (leftCx + dp(10f * sc))).coerceAtLeast(dp(30f)))
            }
            ActivityKind.TRANSFER -> {
                drawProgressRing(canvas, leftCx, cy, dp(11f * sc), dp(2.2f * sc), a.progress ?: 0.5f, accentFor(ActivityKind.TRANSFER), live)
                drawKindGlyph(canvas, ActivityKind.TRANSFER, leftCx, cy, dp(11f * sc), accentFor(ActivityKind.TRANSFER), live)
                drawText(canvas, a.compactText, right, baseline(13.5f, cy), 13.5f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.ACCESSORY -> {
                val rot = if (previewMode) 0f else sin(((SystemClock.uptimeMillis() % 3600L) / 3600f * 2.0 * Math.PI).toFloat()) * 8f
                canvas.save()
                canvas.rotate(rot, leftCx, cy)
                drawKindGlyph(canvas, ActivityKind.ACCESSORY, leftCx, cy, dp(20f * sc), accentFor(ActivityKind.ACCESSORY), live)
                canvas.restore()
                drawText(canvas, a.compactText, right, baseline(13.5f, cy), 13.5f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.AUTH, ActivityKind.BIOMETRIC -> {
                val col = if (a.kind == ActivityKind.AUTH) greenIos else accentFor(a.kind)
                drawCheckBadge(canvas, leftCx, cy, dp(11f * sc), col, live)
                drawText(canvas, a.compactText.ifBlank { "OK" }, right, baseline(13.5f, cy), 13.5f, true, white, live, Paint.Align.RIGHT, maxWidth = trailW)
            }
            ActivityKind.SCORE -> {
                drawKindGlyph(canvas, ActivityKind.SCORE, leftCx, cy, dp(19f * sc), accentInk(), live)
                drawText(canvas, a.compactText, right, baseline(14f, cy, mono = true), 14f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW + dp(16f * sc), mono = true)
            }
            ActivityKind.RIDE, ActivityKind.DELIVERY, ActivityKind.FLIGHT -> {
                drawKindGlyph(canvas, a.kind, leftCx, cy, dp(19f * sc), accentFor(a.kind), live)
                if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, baseline(13.5f, cy), 13.5f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) drawDrawable(canvas, a.glyph, leftCx, cy, dp(19f * sc), white, live)
                else drawLetterTile(canvas, leftCx, cy, dp(22f * sc), a.appLabel.ifBlank { a.title }, live)
                if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, baseline(13f, cy), 13f, true, white, live, Paint.Align.RIGHT, tabular = true, maxWidth = trailW)
            }
        }
    }

    /** Nœud circulaire minimal (36 dp) : un glyphe net, la couleur de l'activité, jamais de rond gris vide. */
    private fun drawMinimal(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val live = alpha.coerceIn(0, 255)
        val sc = sizeScale
        when (a.kind) {
            ActivityKind.MUSIC -> {
                val size = dp(26f * sc).coerceAtMost(rect.width() * 0.66f)
                if (a.art != null) {
                    bmpRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                    drawBitmapRounded(canvas, a.art, bmpRect, dp(7f * sc), live)
                } else {
                    drawKindGlyph(canvas, ActivityKind.MUSIC, cx, cy, dp(17f * sc), accentInk(), live)
                }
            }
            ActivityKind.GENERIC -> {
                if (a.glyph != null) drawDrawable(canvas, a.glyph, cx, cy, dp(18f * sc), white, live)
                else drawLetterTile(canvas, cx, cy, dp(20f * sc), a.appLabel.ifBlank { a.title }, live)
            }
            ActivityKind.TIMER -> {
                val ink = accentFor(ActivityKind.TIMER)
                drawProgressRing(canvas, cx, cy, dp(12f * sc), dp(2.2f * sc), a.progress ?: 0.72f, ink, live)
                drawKindGlyph(canvas, ActivityKind.TIMER, cx, cy, dp(11f * sc), ink, live)
            }
            ActivityKind.NAVIGATION -> drawManeuver(canvas, cx, cy, dp(18f * sc), maneuverDirection(a.subtitle, a.title, a.text), accentFor(ActivityKind.NAVIGATION), live)
            ActivityKind.CALL -> {
                fillPaint.shader = null
                fillPaint.color = greenIos
                canvas.drawCircle(cx, cy, dp(11f * sc), fillPaint)
                drawKindGlyph(canvas, ActivityKind.CALL, cx, cy, dp(12f * sc), white, live)
            }
            ActivityKind.PRIVACY_MIC -> privacyDot(canvas, cx, cy, orangeIos, pulse = false, alpha = live)
            ActivityKind.PRIVACY_CAMERA -> privacyDot(canvas, cx, cy, greenIos, pulse = false, alpha = live)
            ActivityKind.PRIVACY_SCREEN -> privacyDot(canvas, cx, cy, redIos, pulse = true, alpha = live)
            ActivityKind.CHARGING -> {
                drawProgressRing(canvas, cx, cy, dp(12f * sc), dp(2.2f * sc), a.progress ?: 0f, greenIos, live)
                drawKindGlyph(canvas, ActivityKind.CHARGING, cx, cy, dp(11f * sc), greenIos, live)
            }
            ActivityKind.TRANSFER -> {
                drawProgressRing(canvas, cx, cy, dp(12f * sc), dp(2.2f * sc), a.progress ?: 0.5f, accentFor(ActivityKind.TRANSFER), live)
                drawKindGlyph(canvas, ActivityKind.TRANSFER, cx, cy, dp(11f * sc), accentFor(ActivityKind.TRANSFER), live)
            }
            ActivityKind.AUTH, ActivityKind.BIOMETRIC -> drawCheckBadge(canvas, cx, cy, dp(11f * sc), if (a.kind == ActivityKind.AUTH) greenIos else accentFor(a.kind), live)
            ActivityKind.SCORE -> drawText(canvas, a.compactText, cx, baseline(10.5f, cy, mono = true), 10.5f, true, white, live, Paint.Align.CENTER, tabular = true, maxWidth = rect.width() - dp(8f * sc), mono = true)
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
            ActivityKind.RIDE -> drawTripCard(canvas, rect, a, alpha, ride = true)
            ActivityKind.DELIVERY -> drawTripCard(canvas, rect, a, alpha, ride = false)
            ActivityKind.SCORE -> drawScoreCard(canvas, rect, a, alpha)
            ActivityKind.FLIGHT -> drawFlightCard(canvas, rect, a, alpha)
            ActivityKind.CHARGING -> drawChargingCard(canvas, rect, a, alpha)
            ActivityKind.RINGER -> drawRingerCard(canvas, rect, a, alpha)
            ActivityKind.TRANSFER -> drawTransferCard(canvas, rect, a, alpha)
            ActivityKind.ACCESSORY -> drawAccessoryCard(canvas, rect, a, alpha)
            ActivityKind.AUTH, ActivityKind.BIOMETRIC -> drawSystemCard(canvas, rect, a, alpha)
            ActivityKind.PRIVACY_MIC, ActivityKind.PRIVACY_CAMERA, ActivityKind.PRIVACY_SCREEN -> drawPrivacyCard(canvas, rect, a, alpha)
        }
    }

    private fun drawMusicCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val now = SystemClock.elapsedRealtime()
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val artSize = dp(60f * sc)
        bmpRect.set(left, top, left + artSize, top + artSize)
        if (a.art != null) {
            drawBitmapRounded(canvas, a.art, bmpRect, dp(14f * sc), live)
        } else {
            // Pochette absente : carré noir + glyphe net (jamais de rond/carré gris vide).
            roundRect(canvas, bmpRect, dp(14f * sc), Color.BLACK, live)
            strokePaint.shader = null
            strokePaint.color = alphaColor(0x44FFFFFF, live / 255f)
            strokePaint.strokeWidth = dp(1f * sc)
            tmpPath.reset()
            tmpPath.addRoundRect(bmpRect, dp(14f * sc), dp(14f * sc), Path.Direction.CW)
            canvas.drawPath(tmpPath, strokePaint)
            drawKindGlyph(canvas, ActivityKind.MUSIC, bmpRect.centerX(), bmpRect.centerY(), dp(26f * sc), accentInk(), live)
        }
        val textX = left + artSize + dp(12f * sc)
        val textRight = right
        // Badge de sortie audio (AirPods, enceinte…) aligné à droite de la ligne artiste.
        val badgeW = if (a.badge.isNotBlank()) drawBadge(canvas, right, top + dp(40f * sc), a.badge, live) + dp(8f * sc) else 0f
        drawText(canvas, a.title.ifBlank { "Lecture en cours" }, textX, top + dp(21f * sc), 17f, true, white, live, maxWidth = textRight - textX)
        drawText(canvas, a.subtitle.ifBlank { a.appLabel }, textX, top + dp(42f * sc), 13f, false, whiteSoft, live, maxWidth = (textRight - textX - badgeW).coerceAtLeast(dp(40f)))

        val barY = top + artSize + dp(15f * sc)
        val barH = dp(4f * sc)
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
        canvas.drawCircle(px, barY, dp(4.8f * sc), fillPaint)
        hitRects["media_seek"] = RectF(left - dp(6f * sc), barY - dp(18f * sc), right + dp(6f * sc), barY + dp(20f * sc))

        val elapsed = a.mediaElapsedMs(now)
        val remain = (a.durationMs - elapsed).coerceAtLeast(0L)
        drawText(canvas, formatDuration(elapsed), left, barY + dp(19f * sc), 11f, false, whiteDim, live, tabular = true)
        drawText(canvas, if (a.durationMs > 0L) "-" + formatDuration(remain) else "", right, barY + dp(19f * sc), 11f, false, whiteDim, live, Paint.Align.RIGHT, tabular = true)

        val cy = rect.top + dp(142f * sc)
        val cx = rect.centerX()
        val spacing = dp(54f * sc)
        val prevX = cx - spacing
        val nextX = cx + spacing
        // Bouton lecture : cercle blanc plein, icône noire (contraste fort, comme sur iPhone).
        fillPaint.shader = null
        fillPaint.color = Color.argb(live, Color.red(white), Color.green(white), Color.blue(white))
        canvas.drawCircle(cx, cy, dp(24f * sc), fillPaint)
        drawPlayPause(canvas, cx, cy, dp(20f * sc), playing = a.playing, color = 0xFF09090B.toInt(), alpha = live)
        drawSkipGlyph(canvas, prevX, cy, dp(20f * sc), forward = false, color = white, alpha = if (a.canPrev) live else (live * 0.38f).toInt())
        drawSkipGlyph(canvas, nextX, cy, dp(20f * sc), forward = true, color = white, alpha = if (a.canNext) live else (live * 0.38f).toInt())
        hitRects["media_prev"] = RectF(prevX - dp(24f * sc), cy - dp(24f * sc), prevX + dp(24f * sc), cy + dp(24f * sc))
        hitRects["media_play"] = RectF(cx - dp(28f * sc), cy - dp(28f * sc), cx + dp(28f * sc), cy + dp(28f * sc))
        hitRects["media_next"] = RectF(nextX - dp(24f * sc), cy - dp(24f * sc), nextX + dp(24f * sc), cy + dp(24f * sc))
    }

    /** Barre de progression fine (livraison, vol, transfert, approche). */
    private fun drawProgressBar(c: Canvas, left: Float, right: Float, y: Float, frac: Float, color: Int, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val h = dp(4f * sc)
        tmpRect.set(left, y - h / 2f, right, y + h / 2f)
        roundRect(c, tmpRect, h / 2f, 0x3DFFFFFF, live)
        val w = (right - left) * frac.coerceIn(0f, 1f)
        if (w > 0.5f) {
            tmpRect.set(left, y - h / 2f, left + w.coerceAtLeast(h), y + h / 2f)
            roundRect(c, tmpRect, h / 2f, color, live)
        }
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
        val ink = accentFor(ActivityKind.TIMER)
        // Anneau ambré de progression + glyphe minuterie.
        drawProgressRing(canvas, left + dp(13f * sc), top + dp(13f * sc), dp(13f * sc), dp(2.8f * sc), a.progress ?: 0.72f, ink, live)
        drawKindGlyph(canvas, ActivityKind.TIMER, left + dp(13f * sc), top + dp(13f * sc), dp(13f * sc), ink, live)
        drawText(canvas, a.appLabel.ifBlank { "Horloge" }.uppercase(), left + dp(33f * sc), top + dp(17f * sc), 10.5f, true, whiteDim, live)
        val n = min(a.actions.size, 2)
        val r = dp(20f * sc)
        val step = dp(50f * sc)
        val actionsLeft = if (n > 0) rect.right - dp(20f * sc) - 2f * r - step * (n - 1) - dp(10f * sc) else rect.right - dp(16f * sc)
        val label = a.title.ifBlank { a.subtitle.ifBlank { "Minuteur" } }
        drawText(canvas, label, left, top + dp(48f * sc), 13f, true, whiteSoft, live, maxWidth = actionsLeft - left)
        // Grand compte à rebours en chiffres tabulaires monospacés.
        drawText(canvas, formatDuration(a.timerMs(now)), left, top + dp(92f * sc), 42f, true, white, live, tabular = true, maxWidth = (actionsLeft - left).coerceAtLeast(dp(80f)), mono = true)
        val sub = a.subtitle.ifBlank { if (a.timerRunning) "En cours" else "En pause" }
        drawText(canvas, sub, left, top + dp(114f * sc), 11.5f, false, whiteSoft, live, maxWidth = actionsLeft - left)
        if (n > 0) {
            val cyA = top + dp(58f * sc)
            for (i in 0 until n) {
                val title = a.actions[i].title
                val cancel = isRedAction(title)
                val cx = rect.right - dp(20f * sc) - r - step * (n - 1 - i)
                fillPaint.shader = null
                fillPaint.color = if (cancel) redIos else darkButton
                canvas.drawCircle(cx, cyA, r, fillPaint)
                if (cancel) {
                    // Bouton X d'annulation.
                    strokePaint.shader = null
                    strokePaint.color = white
                    strokePaint.strokeWidth = dp(3.4f * sc)
                    canvas.drawLine(cx - dp(7f * sc), cyA - dp(7f * sc), cx + dp(7f * sc), cyA + dp(7f * sc), strokePaint)
                    canvas.drawLine(cx + dp(7f * sc), cyA - dp(7f * sc), cx - dp(7f * sc), cyA + dp(7f * sc), strokePaint)
                } else {
                    // Bascule Pause / Reprendre (barres ou triangle).
                    val paused = title.contains("reprend", true) || title.contains("play", true)
                    drawPlayPause(canvas, cx, cyA, dp(22f * sc), playing = !paused, color = white, alpha = live)
                }
                drawText(canvas, title, cx, cyA + r + dp(13f * sc), 9.5f, false, whiteSoft, live, Paint.Align.CENTER, maxWidth = step - dp(3f * sc))
                hitRects["act$i"] = RectF(cx - r - dp(6f), cyA - r - dp(6f), cx + r + dp(6f), cyA + r + dp(16f * sc))
            }
        }
    }

    private fun drawNavigationCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(12f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = accentFor(ActivityKind.NAVIGATION)
        // Bannière de manœuvre : flèche directionnelle + nom de rue + heure d'arrivée.
        drawManeuver(canvas, left + dp(13f * sc), top + dp(13f * sc), dp(24f * sc), maneuverDirection(a.subtitle, a.title, a.text), ink, live)
        val eta = extractEta(a.text, a.subtitle, a.compactText).ifBlank { a.compactText }
        val etaW = if (eta.isNotBlank()) measure(eta, 17f, true, tabular = true) else 0f
        val titleX = left + dp(34f * sc)
        val titleMax = (right - etaW - dp(10f * sc)) - titleX
        drawText(canvas, a.title.ifBlank { "Navigation" }, titleX, top + dp(19f * sc), 16.5f, true, white, live, maxWidth = titleMax)
        if (eta.isNotBlank()) drawText(canvas, eta, right, top + dp(19f * sc), 17f, true, white, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, titleX, top + dp(39f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - titleX)
        // Guidage de voie : libellé + 3 voies, la voie conseillée est allumée.
        val laneY = top + dp(58f * sc)
        if (a.lane.isNotBlank()) {
            val idx = laneIndex(a.lane)
            val boxW = dp(22f * sc)
            val boxH = dp(14f * sc)
            val gap = dp(4f * sc)
            val startX = right - (3f * boxW + 2f * gap)
            drawText(canvas, a.lane, left, laneY + dp(4f * sc), 11.5f, false, whiteSoft, live, maxWidth = (startX - dp(8f * sc) - left).coerceAtLeast(dp(40f)))
            for (i in 0 until 3) {
                val bx = startX + i * (boxW + gap)
                tmpRect.set(bx, laneY - boxH / 2f, bx + boxW, laneY + boxH / 2f)
                roundRect(canvas, tmpRect, dp(4f * sc), if (i == idx) ink else 0x26FFFFFF, if (i == idx) live else (live * 0.85f).toInt())
                if (i == idx) {
                    fillPaint.shader = null
                    fillPaint.color = white
                    tmpPath.reset()
                    tmpPath.moveTo(bx + boxW / 2f, laneY - dp(4f * sc))
                    tmpPath.lineTo(bx + boxW / 2f + dp(4f * sc), laneY + dp(3f * sc))
                    tmpPath.lineTo(bx + boxW / 2f - dp(4f * sc), laneY + dp(3f * sc))
                    tmpPath.close()
                    canvas.drawPath(tmpPath, fillPaint)
                }
            }
        }
        drawProgressBar(canvas, left, right, top + dp(82f * sc), a.progress ?: 0f, ink, live)
        val rowTop = top + dp(98f * sc)
        val chipH = dp(26f * sc)
        val chipsLeft = drawChipsRight(canvas, right, rowTop, a.actions, live, "act", chipH)
        val info = listOf(extractNavCompact(a.subtitle, a.text), a.text).filter { it.isNotBlank() }.joinToString(" · ")
        if (info.isNotBlank()) {
            val textMax = (if (a.actions.isNotEmpty()) chipsLeft - dp(8f * sc) else right) - left
            if (textMax > dp(30f)) {
                drawText(canvas, info, left, rowTop + chipH / 2f + dp(4.2f * sc), 11.5f, false, whiteDim, live, maxWidth = textMax)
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
        fillPaint.color = 0xFF3A3A3C.toInt()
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
        val badgeW = if (a.badge.isNotBlank()) drawBadge(canvas, textRight, top + dp(40f * sc), a.badge, live) + dp(6f * sc) else 0f
        drawText(canvas, duration, textX, top + dp(42f * sc), 12f, false, whiteSoft, live, tabular = true, maxWidth = (textRight - textX - badgeW).coerceAtLeast(dp(30f)))
        // Onde vocale vivante (la voix de l'interlocuteur « s'entend » dans la carte).
        drawWaveform(canvas, textX, textRight, top + dp(64f * sc), 18f * sc, neonOr(greenIos), live, animated = a.timerRunning, bars = 14)
        if (a.actions.isNotEmpty()) {
            drawActionRowRight(canvas, rect, a.actions, top + dp(30f * sc), live, maxCount = 3)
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

    // ---------------------------------------------------------------- v1.4.0 : Live Activities & bannières

    private fun drawTripCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int, ride: Boolean) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        val accent = accentFor(a.kind)
        drawKindGlyph(canvas, a.kind, left + dp(16f * sc), top + dp(16f * sc), dp(28f * sc), accent, live)
        val textX = left + dp(44f * sc)
        val bigW = if (a.compactText.isNotBlank()) measure(a.compactText, 20f, true, tabular = true) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(21f * sc), 17f, true, white, live, maxWidth = (right - bigW) - textX)
        if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, top + dp(22f * sc), 20f, true, accent, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, textX, top + dp(43f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        drawProgressBar(canvas, left, right, top + dp(62f * sc), a.progress ?: 0f, accent, live)
        val steps = if (ride) listOf("Assigné", "En approche", "Arrivé") else listOf("Préparée", "En route", "Livrée")
        val frac = (a.progress ?: 0f).coerceIn(0f, 1f)
        val activeStep = when { frac < 0.34f -> 0; frac < 0.85f -> 1; else -> 2 }
        var sx = left
        val rowY = top + dp(84f * sc)
        for (i in 0 until 3) {
            fillPaint.shader = null
            fillPaint.color = if (i <= activeStep) accent else 0x33FFFFFF
            canvas.drawCircle(sx + dp(4f * sc), rowY, dp(4f * sc), fillPaint)
            val st = steps[i]
            drawText(canvas, st, sx + dp(12f * sc), baseline(10.5f, rowY), 10.5f, i == activeStep, if (i <= activeStep) white else whiteDim, live, maxWidth = dp(74f * sc))
            sx += dp(12f * sc) + measure(st, 10.5f, i == activeStep) + dp(14f * sc)
            if (sx > right - dp(40f * sc)) break
        }
        val infoY = top + dp(106f * sc)
        if (a.text.isNotBlank()) drawText(canvas, a.text, left, infoY, 12f, false, whiteSoft, live, maxWidth = right - left)
        if (a.badge.isNotBlank()) drawBadge(canvas, right, infoY - dp(4f * sc), a.badge, live)
        if (a.actions.isNotEmpty()) drawChipsBottom(canvas, rect, a.actions, live, "act", dp(12f * sc))
    }

    private fun drawScoreCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val cx = rect.centerX()
        val top = rect.top + dp(12f * sc)
        val accent = accentFor(a.kind)
        val teams = a.title.split("–", "-", "—").map { it.trim() }.filter { it.isNotEmpty() }
        val home = teams.getOrElse(0) { a.title }
        val away = teams.getOrElse(1) { "" }
        val scores = a.compactText.split("–", "-", "—").map { it.trim() }.filter { it.isNotEmpty() }
        val hs = scores.getOrElse(0) { "0" }
        val awayScore = scores.getOrElse(1) { "0" }
        if (a.badge.isNotBlank()) drawBadge(canvas, right, top + dp(6f * sc), a.badge, live)
        drawText(canvas, a.subtitle.uppercase(), cx, top + dp(12f * sc), 10.5f, true, whiteDim, live, Paint.Align.CENTER, maxWidth = right - left)
        drawText(canvas, home, cx - dp(76f * sc), top + dp(48f * sc), 15f, true, white, live, Paint.Align.RIGHT, maxWidth = dp(66f * sc))
        drawText(canvas, hs, cx - dp(14f * sc), top + dp(52f * sc), 32f, true, white, live, Paint.Align.CENTER, tabular = true, mono = true)
        drawText(canvas, ":", cx, top + dp(48f * sc), 24f, true, whiteDim, live, Paint.Align.CENTER)
        drawText(canvas, awayScore, cx + dp(14f * sc), top + dp(52f * sc), 32f, true, white, live, Paint.Align.CENTER, tabular = true, mono = true)
        drawText(canvas, away, cx + dp(76f * sc), top + dp(48f * sc), 15f, true, white, live, Paint.Align.LEFT, maxWidth = dp(66f * sc))
        drawProgressBar(canvas, left, right, top + dp(76f * sc), a.progress ?: 0.67f, accent, live)
        drawText(canvas, a.text, cx, top + dp(98f * sc), 12.5f, true, accent, live, Paint.Align.CENTER, maxWidth = right - left)
        if (a.actions.isNotEmpty()) drawChipsBottom(canvas, rect, a.actions, live, "act", dp(12f * sc))
    }

    private fun drawFlightCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(16f * sc)
        val top = rect.top + dp(14f * sc)
        val right = rect.right - dp(16f * sc)
        val accent = accentFor(a.kind)
        drawKindGlyph(canvas, a.kind, left + dp(15f * sc), top + dp(15f * sc), dp(26f * sc), accent, live)
        val textX = left + dp(42f * sc)
        val badgeW = if (a.badge.isNotBlank()) drawBadge(canvas, right, top + dp(2f * sc), a.badge, live) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(18f * sc), 16.5f, true, white, live, maxWidth = (right - badgeW) - textX)
        drawText(canvas, a.subtitle, textX, top + dp(40f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        drawProgressBar(canvas, left, right, top + dp(62f * sc), a.progress ?: 0f, accent, live)
        drawText(canvas, a.compactText, left, top + dp(104f * sc), 30f, true, white, live, tabular = true, mono = true)
        drawText(canvas, "PORTE", left + dp(60f * sc), top + dp(86f * sc), 9.5f, true, whiteDim, live)
        if (a.text.isNotBlank()) drawText(canvas, a.text, left + dp(60f * sc), top + dp(104f * sc), 12f, false, whiteSoft, live, maxWidth = right - left - dp(60f * sc))
        if (a.actions.isNotEmpty()) drawChipsBottom(canvas, rect, a.actions, live, "act", dp(12f * sc))
    }

    private fun drawChargingCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val pct = (a.progress ?: 0f).coerceIn(0f, 1f)
        val cx = left + dp(34f * sc)
        val cy = top + dp(36f * sc)
        drawProgressRing(canvas, cx, cy, dp(30f * sc), dp(5f * sc), if (previewMode) pct else (pct * (0.75f + 0.25f * pulse01(1600L))), greenIos, live)
        drawKindGlyph(canvas, ActivityKind.CHARGING, cx, cy, dp(26f * sc), greenIos, live)
        val textX = left + dp(78f * sc)
        drawText(canvas, a.title, textX, top + dp(30f * sc), 19f, true, white, live, maxWidth = (right - dp(70f * sc)) - textX)
        drawText(canvas, a.subtitle, textX, top + dp(52f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        if (a.text.isNotBlank()) drawText(canvas, a.text, textX, top + dp(74f * sc), 12f, false, whiteDim, live, maxWidth = right - textX)
        drawText(canvas, a.compactText, right, top + dp(38f * sc), 26f, true, greenIos, live, Paint.Align.RIGHT, tabular = true, mono = true)
        drawProgressBar(canvas, left, right, rect.bottom - dp(24f * sc), pct, greenIos, live)
    }

    private fun drawRingerCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = accentFor(ActivityKind.RINGER)
        fillPaint.apply {
            shader = null
            color = darkButton
        }
        canvas.drawCircle(left + dp(26f * sc), top + dp(26f * sc), dp(26f * sc), fillPaint)
        drawKindGlyph(canvas, ActivityKind.RINGER, left + dp(26f * sc), top + dp(26f * sc), dp(26f * sc), ink, live)
        val textX = left + dp(66f * sc)
        drawText(canvas, a.title, textX, top + dp(27f * sc), 19f, true, white, live, maxWidth = right - textX)
        drawText(canvas, a.subtitle, textX, top + dp(49f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        if (a.text.isNotBlank()) drawText(canvas, a.text, textX, top + dp(70f * sc), 12f, false, whiteDim, live, maxWidth = right - textX)
        // Mode actif en évidence : trois segments Son / Vibreur / Silencieux (lecture seule).
        val mode = (a.title + " " + a.subtitle).lowercase()
        val segs = listOf(
            "Son" to (mode.contains("son") && !mode.contains("silenc")),
            "Vibreur" to mode.contains("vibr"),
            "Silencieux" to mode.contains("silenc"),
        )
        val gap = dp(6f * sc)
        val segW = ((right - left) - 2f * gap) / 3f
        val segY = top + dp(96f * sc)
        for ((i, pair) in segs.withIndex()) {
            val sx = left + i * (segW + gap)
            val active = pair.second
            tmpRect.set(sx, segY, sx + segW, segY + dp(24f * sc))
            roundRect(canvas, tmpRect, dp(12f * sc), if (active) ink else darkButton, live)
            drawText(canvas, pair.first, sx + segW / 2f, baseline(10.5f, segY + dp(12f * sc)), 10.5f, true, if (active) Color.BLACK else whiteSoft, live, Paint.Align.CENTER, maxWidth = segW - dp(8f * sc))
        }
    }

    private fun drawTransferCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = accentFor(ActivityKind.TRANSFER)
        val frac = (a.progress ?: 0f).coerceIn(0f, 1f)
        drawProgressRing(canvas, left + dp(28f * sc), top + dp(28f * sc), dp(26f * sc), dp(4.6f * sc), frac, ink, live)
        drawKindGlyph(canvas, ActivityKind.TRANSFER, left + dp(28f * sc), top + dp(28f * sc), dp(20f * sc), ink, live)
        val textX = left + dp(68f * sc)
        val pctW = if (a.compactText.isNotBlank()) measure(a.compactText, 20f, true, tabular = true) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(22f * sc), 17f, true, white, live, maxWidth = (right - pctW) - textX)
        if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, top + dp(23f * sc), 20f, true, ink, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, textX, top + dp(44f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        drawProgressBar(canvas, left, right, top + dp(68f * sc), frac, ink, live)
        if (a.text.isNotBlank()) drawText(canvas, a.text, left, top + dp(92f * sc), 12f, false, whiteDim, live, maxWidth = right - left)
    }

    private fun drawAccessoryCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(16f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = accentFor(ActivityKind.ACCESSORY)
        val rot = if (previewMode) -10f else sin(((SystemClock.uptimeMillis() % 3600L) / 3600f * 2.0 * Math.PI).toFloat()) * 10f
        fillPaint.shader = null
        fillPaint.color = 0xFF26232C.toInt()
        canvas.drawCircle(left + dp(26f * sc), top + dp(26f * sc), dp(26f * sc), fillPaint)
        canvas.save()
        canvas.rotate(rot, left + dp(26f * sc), top + dp(26f * sc))
        drawKindGlyph(canvas, ActivityKind.ACCESSORY, left + dp(26f * sc), top + dp(26f * sc), dp(28f * sc), ink, live)
        canvas.restore()
        val textX = left + dp(66f * sc)
        val pctW = if (a.compactText.isNotBlank()) measure(a.compactText, 20f, true, tabular = true) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(22f * sc), 17f, true, white, live, maxWidth = (right - pctW) - textX)
        if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, top + dp(23f * sc), 20f, true, greenIos, live, Paint.Align.RIGHT, tabular = true)
        drawText(canvas, a.subtitle, textX, top + dp(44f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        drawProgressBar(canvas, left, right, top + dp(70f * sc), (a.progress ?: 0f).coerceIn(0f, 1f), greenIos, live)
        if (a.text.isNotBlank()) drawText(canvas, a.text, left, top + dp(94f * sc), 12f, false, whiteDim, live, maxWidth = right - left)
    }

    private fun drawSystemCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(18f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = if (a.kind == ActivityKind.AUTH) greenIos else accentFor(a.kind)
        drawCheckBadge(canvas, left + dp(24f * sc), top + dp(24f * sc), dp(24f * sc), ink, live)
        val textX = left + dp(62f * sc)
        val badgeW = if (a.compactText.isNotBlank()) measure(a.compactText, 20f, true, tabular = true) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(20f * sc), 19f, true, white, live, maxWidth = (right - badgeW) - textX)
        drawText(canvas, a.subtitle, textX, top + dp(42f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        if (a.text.isNotBlank()) drawText(canvas, a.text, textX, top + dp(64f * sc), 12f, false, whiteDim, live, maxWidth = right - textX)
        if (a.compactText.isNotBlank()) drawText(canvas, a.compactText, right, top + dp(30f * sc), 20f, true, ink, live, Paint.Align.RIGHT, tabular = true)
        // Barre de confirmation pleine en bas de carte (paiement / biométrie validés).
        drawProgressBar(canvas, left, right, rect.bottom - dp(24f * sc), 1f, ink, live)
    }

    private fun drawPrivacyCard(canvas: Canvas, rect: RectF, a: LiveActivity, alpha: Int) {
        val sc = sizeScale
        val live = alpha.coerceIn(0, 255)
        val left = rect.left + dp(18f * sc)
        val top = rect.top + dp(18f * sc)
        val right = rect.right - dp(16f * sc)
        val ink = accentFor(a.kind)
        val now = SystemClock.elapsedRealtime()
        fillPaint.shader = null
        if (a.kind == ActivityKind.PRIVACY_SCREEN) {
            // Pastille rouge « enregistrement » + pulsation.
            val p = if (previewMode) 1f else (0.4f + 0.6f * pulse01(1200L))
            fillPaint.color = Color.argb((live * 0.30f * p).toInt().coerceIn(0, 255), Color.red(redIos), Color.green(redIos), Color.blue(redIos))
            canvas.drawCircle(left + dp(20f * sc), top + dp(20f * sc), dp(22f * sc), fillPaint)
            fillPaint.color = Color.argb(live, Color.red(redIos), Color.green(redIos), Color.blue(redIos))
            canvas.drawCircle(left + dp(20f * sc), top + dp(20f * sc), dp(12f * sc), fillPaint)
        } else {
            fillPaint.color = Color.argb(live, Color.red(ink), Color.green(ink), Color.blue(ink))
            canvas.drawCircle(left + dp(20f * sc), top + dp(20f * sc), dp(11f * sc), fillPaint)
            fillPaint.color = Color.argb((live * 0.28f).toInt(), Color.red(ink), Color.green(ink), Color.blue(ink))
            canvas.drawCircle(left + dp(20f * sc), top + dp(20f * sc), dp(20f * sc), fillPaint)
        }
        val textX = left + dp(50f * sc)
        val rightText = if (a.kind == ActivityKind.PRIVACY_SCREEN || a.kind == ActivityKind.PRIVACY_MIC || a.kind == ActivityKind.PRIVACY_CAMERA) formatDuration(a.timerMs(now)) else a.compactText
        val timeW = if (rightText.isNotBlank()) measure(rightText, 18f, true, tabular = true, mono = true) + dp(8f * sc) else 0f
        drawText(canvas, a.title, textX, top + dp(20f * sc), 18f, true, white, live, maxWidth = (right - timeW) - textX)
        drawText(canvas, a.subtitle, textX, top + dp(42f * sc), 12.5f, false, whiteSoft, live, maxWidth = right - textX)
        if (rightText.isNotBlank()) drawText(canvas, rightText, right, top + dp(27f * sc), 18f, true, if (a.kind == ActivityKind.PRIVACY_SCREEN) redIos else white, live, Paint.Align.RIGHT, tabular = true, mono = true)
        if (a.kind == ActivityKind.PRIVACY_MIC) {
            drawWaveform(canvas, left, right, top + dp(66f * sc), 18f * sc, neonOr(orangeIos), live, animated = a.timerRunning, bars = 18)
        } else if (a.kind == ActivityKind.PRIVACY_SCREEN) {
            drawProgressBar(canvas, left, right, top + dp(64f * sc), 0.62f, redIos, live)
        }
        if (a.text.isNotBlank() && a.actions.isEmpty()) drawText(canvas, a.text, left, top + dp(88f * sc), 12f, false, whiteDim, live, maxWidth = right - left)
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
            if (x < right - dp(280f * sc)) {
                break
            }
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
    private var layerNode: RenderNode? = null
    private var pressScale = 1f
    private var pressTarget = 1f
    private var dragX = 0f
    private var dragY = 0f
    private var dragTargetX = 0f
    private var dragTargetY = 0f

    override fun onDetachedFromWindow() {
        try {
            layerNode?.discardDisplayList()
        } catch (_: Throwable) {
        }
        layerNode = null
        super.onDetachedFromWindow()
    }

    /** Échange pilule ↔ nœud : glissement courbe par ressort (400 ms), sans saut. */
    private fun swapProgress(): Float {
        if (!swapActive) return 1f
        val t = ((SystemClock.uptimeMillis() - swapStartMs) / 400f).coerceIn(0f, 1f)
        return if (t >= 1f) 1f else IslandSpring.sample(t, 0f, 1f)
    }

    private fun swapTick() {
        if (swapActive) {
            val raw = (SystemClock.uptimeMillis() - swapStartMs) / 400f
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
     * tourne, un échange, un geste (échelle 0,96, rubber-band) ou un ressort est en cours ; rien
     * au repos. Pas de minuterie 16 ms : sur un écran 120/144 Hz la boucle suit le rythme de l'écran.
     */
    private fun scheduleFramesIfNeeded(primary: LiveActivity?) {
        if (previewMode || !isAttachedToWindow) return
        val pressing = abs(pressScale - pressTarget) > 0.0015f
        if (pressing) {
            pressScale += (pressTarget - pressScale) * 0.38f
            if (abs(pressScale - pressTarget) <= 0.0015f) pressScale = pressTarget
        }
        val dragging = abs(dragX - dragTargetX) > 0.25f || abs(dragY - dragTargetY) > 0.25f
        if (dragging) {
            dragX += (dragTargetX - dragX) * 0.34f
            dragY += (dragTargetY - dragY) * 0.34f
            if (abs(dragX - dragTargetX) <= 0.25f) dragX = dragTargetX
            if (abs(dragY - dragTargetY) <= 0.25f) dragY = dragTargetY
        }
        if (frameScheduled) return
        val wave = shouldAnimateWaveform(primary)
        val swapping = swapActive && swapProgress() < 1f
        if (!wave && !swapping && !pressing && !dragging) return
        frameScheduled = true
        postInvalidateOnAnimation()
    }

    /** Décalage courant appliqué à la forme (px) et cible du glissement : tests du rubber-band. */
    fun currentDragOffset(): Pair<Float, Float> = dragX to dragY

    fun currentDragTarget(): Pair<Float, Float> = dragTargetX to dragTargetY

    fun currentPressScale(): Float = pressScale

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
            // Clic haptique net au seuil de l'appui long (300 ms), en plus du retour du service.
            try {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } catch (_: Throwable) {
            }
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
        pressTarget = 1f
        dragTargetX = 0f
        dragTargetY = 0f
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
                // Retour tactile : la forme passe à l'échelle 0,96 pendant l'appui.
                pressTarget = IslandMetrics.PRESS_SCALE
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
                    mainHandler.postDelayed(longPressRunnable, IslandMetrics.LONG_PRESS_MS)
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
                    // Rubber-band : la forme suit le doigt avec une résistance croissante, bornée à 28 dp.
                    if (abs(dx) > abs(dy) * 1.1f) dragTargetX = rubberBand(dx, dp(IslandMetrics.RUBBER_BAND_DP * sizeScale))
                    dragTargetY = rubberBand(dy, dp(IslandMetrics.RUBBER_BAND_DP * 0.5f * sizeScale))
                    if (!swipeHandled && abs(dx) > dp(IslandMetrics.SWIPE_THRESHOLD_DP * sizeScale) && abs(dx) > abs(dy) * 1.2f) {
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
                } else {
                    val upDy = downY - y
                    if (upDy > 0f && upDy > abs(dx) * 0.9f) {
                        dragTargetY = -rubberBand(upDy, dp(IslandMetrics.RUBBER_BAND_DP * sizeScale))
                    }
                    if (upDy > dp(IslandMetrics.SWIPE_UP_THRESHOLD_DP * sizeScale) && abs(dy) > abs(dx) * 1.1f) {
                        cleanupTouch()
                        h.onCollapse()
                        return true
                    }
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
