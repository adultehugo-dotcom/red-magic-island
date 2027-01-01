package com.hugo.redmagicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.DemoScenario
import com.hugo.redmagicisland.core.IslandMetrics
import com.hugo.redmagicisland.core.IslandPhase
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.overlay.IslandView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Captures et preuves pixel de la v1.4.0 sur la vraie [IslandView] (rendu Canvas Robolectric NATIVE),
 * à la taille du RedMagic 11 Pro : 1216 px de large, 520 dpi (3,25), barre 107 px.
 * Images écrites dans docs/captures/v1.4.0/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w374dp-h827dp-520dpi")
class V14ScreenshotTest {

    private val w = 1216
    private val h = 760
    private val statusBarH = 107f
    private val bandH = 130f
    private val d = 3.25f
    private val out = File("../docs/captures/v1.4.0")

    private fun actsFor(ctx: Context, scenario: DemoScenario): List<LiveActivity> {
        DemoData.selectScenario(scenario)
        return DemoData.previewActivities(ctx, scenario)
    }

    private fun makeView(
        ctx: Context,
        acts: List<LiveActivity>,
        state: IslandState,
        expansion: Float,
        overStatusBar: Boolean = true,
    ): IslandView {
        val v = IslandView(ctx)
        v.previewMode = true
        v.shaderEnabled = false
        v.snapshot = DemoData.snapshot(ctx)
        v.media = DemoData.media(ctx)
        v.theme = IslandTheme.APPLE_BLACK
        v.sizeScale = 1f
        v.rimThicknessDp = 1.1f
        v.activities = acts
        v.overStatusBar = overStatusBar
        v.statusBarHeightPx = statusBarH
        v.screenWidthPx = w.toFloat()
        v.bandOffsetPx = if (overStatusBar) 0f else bandH
        v.previewState = state
        v.previewExpansion = expansion
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        return v
    }

    /** Fond d'appli plein écran (dégradé + formes), sans fausse barre : l'appli va jusqu'aux bords. */
    private fun drawAppBackground(c: Canvas, dark: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            if (dark) intArrayOf(0xFF10131A.toInt(), 0xFF1B2230.toInt(), 0xFF0A0C10.toInt())
            else intArrayOf(0xFFEAF1FB.toInt(), 0xFFBFD0E6.toInt(), 0xFF7F95B3.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val b = Paint(Paint.ANTI_ALIAS_FLAG)
        b.color = if (dark) 0x6633D6FF else 0xCCFF7A59.toInt()
        c.drawCircle(w * 0.82f, h * 0.30f, w * 0.16f, b)
        b.color = if (dark) 0x55B36BFF else 0xCC5AC8FA.toInt()
        c.drawCircle(w * 0.17f, h * 0.60f, w * 0.15f, b)
        // Bande de contenu « vidéo » plein cadre : prouve qu'aucune bande opaque ne la masque.
        val r = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(w * 0.5f, h * 0.42f, w * 0.42f, intArrayOf(0x55FFD166, 0x00000000), null, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), r)
    }

    private fun caption(c: Canvas, text: String) {
        val bg = Paint().apply { color = 0xCC000000.toInt() }
        val th = 13f * d
        c.drawRect(0f, h - th, w.toFloat(), h.toFloat(), bg)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f * d
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        c.drawText(text, 8f * d, h - 4f * d, p)
    }

    private fun render(
        ctx: Context,
        name: String,
        acts: List<LiveActivity>,
        state: IslandState,
        expansion: Float,
        label: String,
        dark: Boolean = false,
        overStatusBar: Boolean = true,
    ): Bitmap {
        val v = makeView(ctx, acts, state, expansion, overStatusBar)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAppBackground(c, dark)
        v.draw(c)
        caption(c, label)
        out.mkdirs()
        File(out, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        assertTrue("capture manquante ou vide : $name", File(out, name).length() > 4_000)
        return bmp
    }

    private fun pair(ctx: Context, scenario: DemoScenario, slug: String, title: String) {
        val acts = actsFor(ctx, scenario)
        render(ctx, "14-$slug-compact.jpg", acts, IslandState.COLLAPSED, 0f, "v1.4.0 · Compact · $title")
        render(ctx, "14-$slug-expanded.jpg", acts, IslandState.MEDIA, 1f, "v1.4.0 · Étendu · $title")
    }

    @Test
    fun captureAllV14States() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        // 1) Les quatre états fondamentaux.
        render(ctx, "14-etat-dormant.jpg", emptyList(), IslandState.COLLAPSED, 0f,
            "v1.4.0 · DORMANT : pilule noire collée à la caméra, aucun contenu, zéro bord")
        render(ctx, "14-etat-compact-simple.jpg", actsFor(ctx, DemoScenario.MUSIC), IslandState.COLLAPSED, 0f,
            "v1.4.0 · COMPACT SIMPLE : pochette + onde 6 barres teintée")
        render(ctx, "14-etat-minimal-double.jpg", actsFor(ctx, DemoScenario.MUSIC_TIMER), IslandState.COLLAPSED, 0f,
            "v1.4.0 · MINIMAL DOUBLE : pilule + nœud 36 dp détaché (écart 8 dp)")
        render(ctx, "14-etat-etendu-media.jpg", actsFor(ctx, DemoScenario.MUSIC), IslandState.MEDIA, 1f,
            "v1.4.0 · ÉTENDU : 92 % de large, 176 dp, verre noir 95 %, coins 40 dp")

        // 2) Média (pochette de démo), navigation, appel, minuteur.
        render(ctx, "14-media-compact.jpg", actsFor(ctx, DemoScenario.MUSIC), IslandState.COLLAPSED, 0f,
            "v1.4.0 · Média · Compact : pochette + onde reactive 6 barres")
        render(ctx, "14-media-expanded.jpg", actsFor(ctx, DemoScenario.MUSIC), IslandState.MEDIA, 1f,
            "v1.4.0 · Média · Étendu : pochette, titre, artiste, AirPods, scrubber, précédent/lecture/suivant")
        pair(ctx, DemoScenario.NAVIGATION, "navigation", "Navigation")
        pair(ctx, DemoScenario.CALL, "appel", "Appel")
        pair(ctx, DemoScenario.TIMER, "minuteur", "Minuteur")

        // 3) Alertes système & matériel.
        pair(ctx, DemoScenario.CHARGING, "charge", "Charge (anneau batterie)")
        pair(ctx, DemoScenario.RINGER, "sonnerie", "Sonnerie / silencieux")
        pair(ctx, DemoScenario.TRANSFER, "transfert", "Transfert radial")
        pair(ctx, DemoScenario.ACCESSORY, "accessoire", "Accessoire Bluetooth")
        pair(ctx, DemoScenario.AUTH, "paiement", "Paiement NFC")
        pair(ctx, DemoScenario.BIOMETRIC, "biometrie", "Déverrouillage biométrique")

        // 4) Live Activities.
        pair(ctx, DemoScenario.RIDE, "course", "Course VTC")
        pair(ctx, DemoScenario.DELIVERY, "livraison", "Livraison")
        pair(ctx, DemoScenario.SCORE, "score", "Score en direct")
        pair(ctx, DemoScenario.FLIGHT, "vol", "Vol / porte")

        // 5) Confidentialité & enregistrement d'écran.
        pair(ctx, DemoScenario.PRIVACY_MIC, "micro", "Micro (point orange + onde)")
        pair(ctx, DemoScenario.PRIVACY_CAMERA, "camera", "Caméra (point vert)")
        pair(ctx, DemoScenario.SCREEN_RECORD, "enregistrement-ecran", "Enregistrement d'écran (pastille rouge)")

        // 6) Plein écran : aucune bande, l'appli passe autour de la pilule (fond sombre et clair).
        val music = actsFor(ctx, DemoScenario.MUSIC)
        render(ctx, "14-plein-ecran-compact.jpg", music, IslandState.COLLAPSED, 0f,
            "v1.4.0 · Plein écran · Compact : aucune bande, transparence totale autour de la pilule",
            dark = true, overStatusBar = false)
        render(ctx, "14-plein-ecran-etendu.jpg", music, IslandState.MEDIA, 1f,
            "v1.4.0 · Plein écran · Étendu : carte de verre 92 %, aucune zone morte opaque",
            dark = true, overStatusBar = false)
        render(ctx, "14-plein-ecran-clair-compact.jpg", music, IslandState.COLLAPSED, 0f,
            "v1.4.0 · Plein écran clair · Compact : le fond passe derrière la pilule",
            dark = false, overStatusBar = false)
    }

    // ------------------------------------------------------------------ preuves géométriques et pixel

    @Test
    fun geometryMatchesV14Spec() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        val musicTimer = actsFor(ctx, DemoScenario.MUSIC_TIMER)

        // DORMANT : aucun contenu, phase DORMANT, hauteur 36 dp, largeur ~104 dp (sans cutout déclaré).
        val dormant = makeView(ctx, emptyList(), IslandState.COLLAPSED, 0f)
        dormant.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals(IslandPhase.DORMANT, dormant.currentPhase())
        val dm = dormant.currentMainRectPx()
        assertEquals("hauteur dormante 36 dp", 36f * d, dm.height(), 1.5f)
        assertEquals("largeur dormante 104 dp", 104f * d, dm.width(), 1.5f)
        assertEquals("rayon pilule = h/2", dm.height() / 2f, dormant.currentCornerRadiusPx(), 0.5f)

        // COMPACT SIMPLE : 128 dp de large, 36 dp de haut, coins pilule.
        val compact = makeView(ctx, music, IslandState.COLLAPSED, 0f)
        compact.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals(IslandPhase.COMPACT_SINGLE, compact.currentPhase())
        val cm = compact.currentMainRectPx()
        assertEquals("largeur compacte 128 dp", 128f * d, cm.width(), 1.5f)
        assertEquals("hauteur compacte 36 dp", 36f * d, cm.height(), 1.5f)
        assertEquals(cm.height() / 2f, compact.currentCornerRadiusPx(), 0.5f)
        assertEquals("aucun nœud en compact simple", null, compact.currentCircleRectPx())

        // MINIMAL DOUBLE : nœud de 36 dp, écart de 8 dp, à droite de la pilule.
        val dual = makeView(ctx, musicTimer, IslandState.COLLAPSED, 0f)
        dual.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals(IslandPhase.MINIMAL_DUAL, dual.currentPhase())
        val dm2 = dual.currentMainRectPx()
        val circle = dual.currentCircleRectPx()
        assertNotNull("nœud détaché absent en minimal double", circle)
        circle!!
        assertEquals("diamètre du nœud 36 dp", 36f * d, circle.width(), 1.0f)
        assertEquals("diamètre du nœud 36 dp", 36f * d, circle.height(), 1.0f)
        assertEquals("écart nœud-pilule 8 dp", 8f * d, circle.left - dm2.right, 1.0f)
        assertEquals("nœud aligné verticalement", dm2.centerY(), circle.centerY(), 1.0f)

        // ÉTENDU : 92 % de large, hauteur 140–220 dp, rayon 40 dp, contenu échelle 1, flou 0.
        val expanded = makeView(ctx, music, IslandState.MEDIA, 1f)
        expanded.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals(IslandPhase.EXPANDED, expanded.currentPhase())
        val em = expanded.currentMainRectPx()
        assertEquals("largeur étendue 92 % : ${em.width()}", (w * IslandMetrics.EXPANDED_WIDTH_FRACTION).toFloat(), em.width(), 2f)
        assertTrue("hauteur étendue dans 140–220 dp : ${em.height() / d} dp", em.height() in 140f * d..220f * d)
        assertEquals("rayon étendu 40 dp", 40f * d, expanded.currentCornerRadiusPx(), 1.0f)
        assertEquals("contenu à l'échelle 1", 1f, expanded.currentContentScale(), 0.001f)
        assertEquals("contenu net (flou 0)", 0f, com.hugo.redmagicisland.core.contentBlurPxFor(1f, d), 0.01f)
        assertTrue("carte centrée horizontalement", Math.abs(em.centerX() - w / 2f) < 12f)
        assertTrue("carte sous la rangée d'état", em.top >= 107f)
        // Hauteur réelle par type de carte : toutes dans 140–220 dp.
        for (s in listOf(DemoScenario.NAVIGATION, DemoScenario.CALL, DemoScenario.CHARGING, DemoScenario.FLIGHT, DemoScenario.SCORE)) {
            val v = makeView(ctx, actsFor(ctx, s), IslandState.MEDIA, 1f)
            v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
            val r = v.currentMainRectPx()
            assertTrue("carte $s hors 140–220 dp : ${r.height() / d} dp", r.height() in 140f * d - 1f..220f * d + 1f)
        }
    }

    @Test
    fun compactPillIsPureBlackWithNoVisibleBorder() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        val v = makeView(ctx, music, IslandState.COLLAPSED, 0f, overStatusBar = false)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.MAGENTA)
        v.draw(Canvas(bmp))
        val m = v.currentMainRectPx()
        // Intérieur de la pilule : noir pur (#000000), même dans les coins arrondis centraux.
        val samples = listOf(
            (m.left + 6f).toInt() to m.centerY().toInt(),
            (m.right - 6f).toInt() to m.centerY().toInt(),
            m.centerX().toInt() to (m.top + 4f).toInt(),
            m.centerX().toInt() to (m.bottom - 4f).toInt(),
        )
        for ((x, y) in samples) {
            val px = bmp.getPixel(x, y)
            assertTrue("pilule non noire en ($x,$y) : #${Integer.toHexString(px)}", px == Color.BLACK || Color.alpha(px) == 0)
            if (px != Color.BLACK) {
                // Un pixel de contenu (icône/onde) est toléré au centre, pas sur les bords.
                assertTrue("bord de pilule non noir en ($x,$y)", x in (m.left + 20f).toInt()..(m.right - 20f).toInt())
            }
        }
        // Hors de la forme : aucun liseré gris ni ombre (fond magenta intact à 3 px du bord).
        for (y in listOf((m.top - 4f).toInt(), (m.bottom + 4f).toInt())) {
            for (x in listOf((m.left - 4f).toInt(), m.centerX().toInt(), (m.right + 4f).toInt())) {
                assertEquals("pixel externe modifié (bord/ombre visible) en ($x,$y)", Color.MAGENTA, bmp.getPixel(x, y))
            }
        }
        // La pilule est bien noire sur toute sa largeur au centre vertical : aucun contour #48484A.
        var grayRim = 0
        for (x in (m.left + 10f).toInt()..(m.right - 10f).toInt()) {
            val px = bmp.getPixel(x, m.top.toInt() + 1)
            val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
            if (mxOf(r, g, b) - mnOf(r, g, b) < 12 && (r + g + b) / 3 in 30..120) grayRim++
        }
        assertTrue("liseré gris détecté sur le bord haut de la pilule ($grayRim px)", grayRim < 6)
    }

    private fun mxOf(a: Int, b: Int, c: Int) = maxOf(a, b, c)
    private fun mnOf(a: Int, b: Int, c: Int) = minOf(a, b, c)

    @Test
    fun expandedCardIsGlassWithBorderAndControls() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        val v = makeView(ctx, music, IslandState.MEDIA, 1f, overStatusBar = false)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.MAGENTA)
        v.draw(Canvas(bmp))
        val m = v.currentMainRectPx()
        // Corps en verre noir 95 % (alpha 242) : sur fond magenta, ~5 % du fond transparaît.
        // Un corps opaque donnerait rouge = 0 ; un corps trop transparent donnerait rouge > 60.
        val px = bmp.getPixel((m.left + 8f).toInt(), (m.centerY()).toInt())
        val rCh = Color.red(px); val gCh = Color.green(px); val bCh = Color.blue(px)
        assertTrue("corps de carte pas en verre 95 % en (${(m.left + 8f).toInt()},${m.centerY().toInt()}) : #${Integer.toHexString(px)}",
            rCh in 4..60 && bCh in 4..60 && gCh < 40)
        // Contrôles média présents : boutons tactiles précédent / lecture / suivant et scrubber.
        val hits = v.currentHitRects()
        assertNotNull("hitRect media_play absent", hits["media_play"])
        assertNotNull("hitRect media_prev absent", hits["media_prev"])
        assertNotNull("hitRect media_next absent", hits["media_next"])
        assertNotNull("hitRect media_seek absent", hits["media_seek"])
        // Le contenu reste dans la carte : aucun pixel dessiné à droite de la carte (fond magenta).
        for (x in (m.right.toInt() + 12) until w step 12) {
            assertEquals("contenu hors carte à x=$x", Color.MAGENTA, bmp.getPixel(x, m.centerY().toInt()))
        }
    }

    @Test
    fun fullscreenHasNoBandAroundPill() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        // Image de référence : fond d'appli seul, sans île.
        val bgOnly = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawAppBackground(Canvas(bgOnly), dark = false)
        // Plein écran, compact : la barre d'état est masquée et la bande n'est pas dessinée.
        val v = makeView(ctx, music, IslandState.COLLAPSED, 0f, overStatusBar = false)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAppBackground(c, dark = false)
        v.draw(c)
        val m = v.currentMainRectPx()
        // Zones hors forme dans la hauteur de la bande : identiques au fond seul (aucune bande noire).
        for ((x, y) in listOf(8 to 8, 30 to 65, w - 30 to 65, w / 2 to 4, 200 to 110, w - 200 to 110)) {
            if (x.toFloat() in (m.left - 4f)..(m.right + 4f) && y.toFloat() in (m.top - 4f)..(m.bottom + 4f)) continue
            assertEquals("pixel ($x,$y) modifié : bande ou zone morte opaque en plein écran", bgOnly.getPixel(x, y), bmp.getPixel(x, y))
        }
        // La pilule, elle, est bien noire au centre haut.
        assertEquals(Color.BLACK, bmp.getPixel(m.centerX().toInt(), m.centerY().toInt()))
        // Aucune bande pleine largeur : le pixel tout en haut à gauche n'est jamais noir pur.
        assertFalse("bande noire détectée en plein écran", bgOnly.getPixel(4, 4) == Color.BLACK || bmp.getPixel(4, 4) == Color.BLACK)

        // Plein écran étendu : la carte est posée sur l'appli, sans bandeau derrière.
        val v2 = makeView(ctx, music, IslandState.MEDIA, 1f, overStatusBar = false)
        val bmp2 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c2 = Canvas(bmp2)
        drawAppBackground(c2, dark = true)
        v2.draw(c2)
        val card = v2.currentMainRectPx()
        assertTrue("carte hors écran", card.top >= 0f && card.bottom <= h)
        assertEquals("largeur carte plein écran 92 %", w * 0.92f, card.width(), 2f)
    }

    private class TouchHost : IslandView.Host {
        val events = ArrayList<String>()
        override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {}
        override fun onExpandActivity(index: Int) { events.add("expand:$index") }
        override fun onCollapse() { events.add("collapse") }
        override fun onOpenActivity(index: Int) { events.add("open:$index") }
        override fun onActivityAction(activityIndex: Int, actionIndex: Int) {}
        override fun onMediaCommand(cmd: com.hugo.redmagicisland.data.MediaCommand, seekFraction: Float?) {}
        override fun onSwitchActivity(direction: Int) {}
        override fun onHideActivity(index: Int) { events.add("hide:$index") }
        override fun onOpenNotification(key: String) {}
        override fun onNotificationAction(key: String, actionIndex: Int) {}
    }

    @Test
    fun anchorShiftsPillAndStatusRowTogether() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        // Poinçon décalé à 30 % de la largeur : la forme ET la rangée suivent l'ancre caméra.
        val anchorX = w * 0.30f
        val v = makeView(ctx, music, IslandState.COLLAPSED, 0f)
        v.cutoutCenterXPx = anchorX
        v.cutoutWidthPx = 120f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val m = v.currentMainRectPx()
        assertEquals("pilule non centrée sur l'ancre caméra", anchorX, m.centerX(), 2f)
        val (l, r) = v.currentStatusBounds()
        assertNotNull("rangée gauche absente", l)
        assertNotNull("rangée droite absente", r)
        assertFalse("rangée gauche recouvre la pilule décalée : $l vs $m", RectF.intersects(l!!, m))
        assertFalse("rangée droite recouvre la pilule décalée : $r vs $m", RectF.intersects(r!!, m))
        assertTrue("heure rejetée à droite du poinçon : $l", l.left < anchorX - m.width() / 2f)
    }

    @Test
    fun collapseReturnsToCompactThenDormant() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val music = actsFor(ctx, DemoScenario.MUSIC)
        val v = IslandView(ctx)
        v.previewMode = false
        v.shaderEnabled = false
        v.screenWidthPx = w.toFloat()
        v.statusBarHeightPx = statusBarH
        v.activities = music
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        v.setState(IslandState.MEDIA, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals(IslandPhase.EXPANDED, v.currentPhase())
        v.setState(IslandState.COLLAPSED, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals("après repli avec activité : Compact simple", IslandPhase.COMPACT_SINGLE, v.currentPhase())
        assertEquals(128f * d, v.currentMainRectPx().width(), 2f)
        v.activities = emptyList()
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        assertEquals("plus aucune activité : Dormant atteignable", IslandPhase.DORMANT, v.currentPhase())
        assertEquals("largeur dormante 104 dp", 104f * d, v.currentMainRectPx().width(), 2f)
    }

    @Test
    fun touchDragUsesRubberBandAndLongPressWaits300ms() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = TouchHost()
        val v = IslandView(ctx)
        v.previewMode = false
        v.shaderEnabled = false
        v.host = host
        v.screenWidthPx = w.toFloat()
        v.statusBarHeightPx = statusBarH
        v.activities = actsFor(ctx, DemoScenario.MUSIC)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        v.setState(IslandState.COLLAPSED, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        val m = v.currentMainRectPx()
        val t = android.os.SystemClock.uptimeMillis()
        // Appui long : rien à 250 ms, déplie après 300 ms.
        v.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, m.centerX(), m.centerY(), 0))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250))
        assertTrue("déplié trop tôt (< 300 ms) : ${host.events}", host.events.isEmpty())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(90))
        assertTrue("appui long > 300 ms non déclenché : ${host.events}", host.events.contains("expand:0"))
        v.onTouchEvent(android.view.MotionEvent.obtain(t + 340, t + 340, android.view.MotionEvent.ACTION_UP, m.centerX(), m.centerY(), 0))
        // Glissement court (20 px < seuil 32 dp) : rubber-band, pas de masquage.
        host.events.clear()
        val t2 = t + 500
        v.onTouchEvent(android.view.MotionEvent.obtain(t2, t2, android.view.MotionEvent.ACTION_DOWN, m.centerX(), m.centerY(), 0))
        v.onTouchEvent(android.view.MotionEvent.obtain(t2 + 20, t2 + 20, android.view.MotionEvent.ACTION_MOVE, m.centerX() + 20f, m.centerY(), 0))
        val (dxTarget, _) = v.currentDragTarget()
        val limit = 28f * d
        assertTrue("rubber-band attendu > 0 : $dxTarget", dxTarget > 0f)
        assertTrue("rubber-band dépasse la limite 28 dp : $dxTarget", dxTarget < limit)
        assertTrue("glissement court ne doit pas masquer : ${host.events}", host.events.none { it.startsWith("hide") })
        v.onTouchEvent(android.view.MotionEvent.obtain(t2 + 40, t2 + 40, android.view.MotionEvent.ACTION_UP, m.centerX() + 20f, m.centerY(), 0))
    }

    @Test fun buildMorphSheet() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = actsFor(ctx, DemoScenario.MUSIC)
        val frames = listOf(0f, 0.1f, 0.2f, 0.3f, 0.45f, 0.6f, 0.8f, 1f)
        val cols = 4
        val rows = 2
        val cellW = w / cols
        val cellH = (h * cellW / w)
        val sheet = Bitmap.createBitmap(w, rows * cellH + 48, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(0xFF0B0D12.toInt())
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
        c.drawText("v1.4.0 — morphing continu 0 → 1 (échelle contenu 0,85→1, flou 8 px→0, rayon pilule→40 dp)", 14f, 32f, head)
        for ((i, e) in frames.withIndex()) {
            val v = makeView(ctx, acts, IslandState.MEDIA, e)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cc = Canvas(bmp)
            drawAppBackground(cc, dark = true)
            v.draw(cc)
            val scaled = Bitmap.createScaledBitmap(bmp, cellW, cellH, true)
            val x = (i % cols * cellW).toFloat()
            val y = (48 + i / cols * cellH).toFloat()
            c.drawBitmap(scaled, x, y, null)
            val lbl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setShadowLayer(4f, 0f, 0f, Color.BLACK) }
            c.drawText("e = " + String.format("%.2f", e), x + 10f, y + 28f, lbl)
        }
        out.mkdirs()
        File(out, "14-animation-morphing.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertTrue(File(out, "14-animation-morphing.jpg").length() > 5_000)
    }
}
