package com.hugo.redmagicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.DemoScenario
import com.hugo.redmagicisland.core.IslandDisplayMode
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.overlay.IslandView
import com.hugo.redmagicisland.overlay.StatusBarMaskView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Captures de la v1.2.0 : maquette fidèle de l'écran du RedMagic 11 Pro de Hugo
 * (1216 px de large, 520 dpi, barre d'état 107 px) avec :
 * - une appli CLAIRE en dessous et du TEXTE BLANC sous l'île (pire cas : rien ne doit se lire à travers) ;
 * - une fausse barre d'état réelle (heure à gauche, batterie à droite) qui reste VISIBLE à gauche et à
 *   droite en mode « Île iPhone » (transparence autour de la pilule), et qui est recouverte en mode
 *   « Barre noire intégrée » ;
 * - le vrai [IslandView] (rendu Canvas ; l'AGSL du thème Verre n'est pas actif en JVM) et, seulement
 *   en mode barre noire, le vrai masque [StatusBarMaskView].
 * Les images sont écrites dans docs/captures/v1.2.0/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w374dp-h827dp-520dpi")
class IslandScreenshotTest {

    private val w = 1216
    private val h = 760
    private val statusBarH = 107
    private val out = File("../docs/captures/v1.2.0")
    private val d = 3.25f

    private class Shot(
        val name: String,
        val theme: IslandTheme,
        val displayMode: IslandDisplayMode,
        val state: IslandState,
        val scenario: DemoScenario,
        val swapped: Boolean = false,
        val longMedia: Boolean = false,
        val withNotif: Boolean = false,
    )

    private fun activitiesFor(ctx: Context, shot: Shot): List<LiveActivity> {
        DemoData.selectScenario(shot.scenario)
        val base = DemoData.activities(ctx)
        return if (shot.longMedia) base.map {
            if (it.kind == ActivityKind.MUSIC) it.copy(
                title = "SPIT IN THE DARK (Remastered 2026)",
                subtitle = "Charlie's Angels & The Midnight Orchestra",
            ) else it
        } else base
    }

    private fun render(ctx: Context, shot: Shot, label: String) {
        val snap = DemoData.snapshot(ctx)
        val acts = activitiesFor(ctx, shot)
        val notifs: List<ActiveNotification> = if (shot.withNotif) DemoData.notifications(ctx) else emptyList()

        val island = IslandView(ctx)
        island.previewMode = true
        island.shaderEnabled = false
        island.previewTopAtZero = true
        island.snapshot = snap
        island.media = DemoData.media(ctx)
        island.notifications = notifs
        island.theme = shot.theme
        island.displayMode = shot.displayMode
        island.sizeScale = 1f
        island.rimThicknessDp = 1.1f
        island.activities = acts
        island.secondSwapped = shot.swapped
        island.previewState = shot.state
        island.previewExpansion = if (shot.state == IslandState.COLLAPSED) 0f else 1f
        island.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        island.layout(0, 0, w, h)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAppBackground(c, ctx)
        drawGhostStatusBar(c, ctx)
        if (shot.displayMode == IslandDisplayMode.BLACK_BAR) {
            val mask = StatusBarMaskView(ctx)
            mask.snapshot = snap
            mask.notifications = notifs
            mask.theme = shot.theme
            mask.sizeScale = 1f
            mask.rimThicknessDp = 1.1f
            mask.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(statusBarH, View.MeasureSpec.EXACTLY),
            )
            mask.layout(0, 0, w, statusBarH)
            mask.draw(c)
        }
        island.draw(c)
        drawCaption(c, label, ctx)

        out.mkdirs()
        File(out, shot.name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Appli claire avec du texte blanc : pire cas pour vérifier qu'aucun contenu ne traverse la capsule. */
    private fun drawAppBackground(c: Canvas, ctx: Context) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFFEAF1FB.toInt(), 0xFFBFD0E6.toInt(), 0xFF7F95B3.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val b = Paint(Paint.ANTI_ALIAS_FLAG)
        b.color = 0xCCFF7A59.toInt()
        c.drawCircle(w * 0.82f, h * 0.36f, w * 0.18f, b)
        b.color = 0xCC5AC8FA.toInt()
        c.drawCircle(w * 0.20f, h * 0.62f, w * 0.16f, b)
        // Titres et texte blancs, à cheval sous la zone de l'île étirée.
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 30f * d
            setShadowLayer(4f, 0f, 2f, 0x66000000)
        }
        c.drawText("Aide", 14f * d, 56f * d + 60f, t)
        t.textSize = 22f * d
        c.drawText("Utiliser l'île", 14f * d, 96f * d + 60f, t)
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 16f * d
        }
        c.drawText("La barre réelle reste visible à gauche et à droite de la pilule", 14f * d, 430f * d, body)
        c.drawText("en mode Île iPhone : le fond de l'appli n'est jamais recouvert.", 14f * d, 452f * d, body)
    }

    /** Fausse barre d'état réelle (heure à gauche, batterie à droite) : visible autour de la pilule, masquée en barre noire. */
    private fun drawGhostStatusBar(c: Canvas, ctx: Context) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1B2028.toInt()
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 13.5f * d
            fontFeatureSettings = "tnum"
        }
        val cy = statusBarH / 2f - (p.descent() + p.ascent()) / 2f
        c.drawText("22:48", 18f * d, cy, p)
        c.drawText("5G", w - 82f * d, cy, p)
        // Batterie réelle simplifiée
        val bat = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2028.toInt() }
        val left = w - 30f * d
        val top = statusBarH / 2f - 6f * d
        c.drawRoundRect(left, top, left + 24f * d, top + 12f * d, 3f * d, 3f * d, bat)
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDCE6F5.toInt() }
        c.drawRoundRect(left + 2.5f * d, top + 2.5f * d, left + 9f * d, top + 9.5f * d, 1.5f * d, 1.5f * d, inner)
        val bar = Paint().apply { color = 0x33000000 }
        c.drawRect(0f, statusBarH - 2f, w.toFloat(), statusBarH.toFloat(), bar)
    }

    private fun drawCaption(c: Canvas, text: String, ctx: Context) {
        val bg = Paint().apply { color = 0x99000000.toInt() }
        val th = 24f * d
        c.drawRect(0f, h - th, w.toFloat(), h.toFloat(), bg)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11.5f * d
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        c.drawText(text, 8f * d, h - 7f * d, p)
    }

    private fun shotList(): List<Shot> = listOf(
        // --- Mode par défaut « Île iPhone » : pilule seule, transparence autour.
        Shot("01-iphone-pilule-musique.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.MUSIC),
        Shot("02-iphone-pilule-minuteur.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.TIMER),
        Shot("03-iphone-pilule-appel.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.CALL),
        Shot("04-iphone-pilule-enregistrement.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.RECORDING),
        Shot("05-iphone-deux-activites.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.MUSIC_TIMER),
        Shot("06-iphone-deux-activites-echange.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.MUSIC_TIMER, swapped = true),
        Shot("07-iphone-carte-musique.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.MUSIC),
        Shot("08-iphone-carte-minuteur.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.TIMER),
        Shot("09-iphone-carte-navigation.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.NAVIGATION),
        Shot("10-iphone-carte-appel.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.CALL),
        Shot("11-iphone-carte-enregistrement.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.RECORDING),
        Shot("12-iphone-carte-partage.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.HOTSPOT),
        Shot("13-iphone-carte-note.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.NOTES),
        Shot("14-iphone-alerte-notification.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.NOTIFICATION, DemoScenario.MUSIC, withNotif = true),
        Shot("15-iphone-verre-pilule-musique.jpg", IslandTheme.GLASS, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.MUSIC),
        Shot("16-iphone-verre-carte-musique.jpg", IslandTheme.GLASS, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.MUSIC),
        Shot("17-iphone-neon-pilule-musique.jpg", IslandTheme.NEON, IslandDisplayMode.IPHONE, IslandState.COLLAPSED, DemoScenario.MUSIC),
        Shot("18-iphone-neon-carte-musique.jpg", IslandTheme.NEON, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.MUSIC),
        Shot("19-iphone-carte-musique-titre-long.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.MUSIC, longMedia = true),
        // --- Option « Barre noire intégrée » : masque #000000 pleine largeur façon iPhone.
        Shot("20-barre-noire-pilule-musique.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.BLACK_BAR, IslandState.COLLAPSED, DemoScenario.MUSIC),
        Shot("21-barre-noire-deux-activites.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.BLACK_BAR, IslandState.COLLAPSED, DemoScenario.MUSIC_TIMER),
        Shot("22-barre-noire-carte-musique.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.BLACK_BAR, IslandState.MEDIA, DemoScenario.MUSIC),
    )

    @Test
    fun captureAllV12States() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val shots = shotList()
        for (s in shots) {
            val mode = if (s.displayMode == IslandDisplayMode.IPHONE) "Île iPhone" else "Barre noire"
            val label = "$mode · ${s.theme.label} · ${s.scenario.label} · ${s.state.name.lowercase()}" +
                (if (s.swapped) " · échangé" else "") + (if (s.withNotif) " · alerte" else "")
            render(ctx, s, label)
        }
        for (s in shots) assertTrue("capture manquante : ${s.name}", File(out, s.name).exists() && File(out, s.name).length() > 5_000)
    }

    /** Compare la v1.1.0 (barre noire pleine largeur sur toute la zone haute) et la v1.2.0 (pilule seule, fond autour). */
    @Test
    fun buildBeforeAfterComparison() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val after = Shot("07-iphone-carte-musique.jpg", IslandTheme.APPLE_BLACK, IslandDisplayMode.IPHONE, IslandState.MEDIA, DemoScenario.MUSIC)
        render(ctx, after, "APRÈS — v1.2.0 : Île iPhone, seule la carte est noire, fond visible autour")
        val oldFile = listOf(
            File("../docs/captures/v1.1.0/noir-apple-barre-integree-03-media.jpg"),
            File("docs/captures/v1.1.0/noir-apple-barre-integree-03-media.jpg"),
        ).firstOrNull { it.exists() } ?: return
        val old = BitmapFactory.decodeFile(oldFile.absolutePath)
        val now = BitmapFactory.decodeFile(File(out, after.name).absolutePath)
        val cw = w * 2 + 24
        val cmp = Bitmap.createBitmap(cw, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(cmp)
        c.drawColor(0xFF101216.toInt())
        val scaledOld = Bitmap.createScaledBitmap(old, w, (old.height.toFloat() * w / old.width).toInt().coerceAtMost(h), true)
        c.drawBitmap(scaledOld, 0f, (h - scaledOld.height) / 2f, null)
        c.drawBitmap(now, (w + 24).toFloat(), 0f, null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 30f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        c.drawText("AVANT — v1.1.0 (barre noire pleine largeur, icônes inventées)", 16f, 40f, p)
        c.drawText("APRÈS — v1.2.0 (carte seule, fond visible autour)", (w + 40).toFloat(), 40f, p)
        out.mkdirs()
        File(out, "comparaison-avant-v1.1.0-apres-v1.2.0.jpg").outputStream().use { cmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun viewFor(
        ctx: Context,
        theme: IslandTheme = IslandTheme.APPLE_BLACK,
        mode: IslandDisplayMode = IslandDisplayMode.IPHONE,
        state: IslandState = IslandState.COLLAPSED,
        acts: List<LiveActivity>,
        notifs: List<ActiveNotification> = emptyList(),
        swapped: Boolean = false,
    ): IslandView {
        val v = IslandView(ctx)
        v.previewMode = true
        v.shaderEnabled = false
        v.previewTopAtZero = true
        v.snapshot = DemoData.snapshot(ctx)
        v.media = DemoData.media(ctx)
        v.notifications = notifs
        v.theme = theme
        v.displayMode = mode
        v.sizeScale = 1f
        v.rimThicknessDp = 1.1f
        v.activities = acts
        v.secondSwapped = swapped
        v.previewState = state
        v.previewExpansion = if (state == IslandState.COLLAPSED) 0f else 1f
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        return v
    }

    /** Preuve pixel : en mode Île iPhone, les coins et les côtés restent transparents (fond magenta intact), seule la forme est noire. */
    @Test
    fun iphoneModeLeavesSurroundTransparent() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = DemoData.previewActivities(ctx, DemoScenario.MUSIC)
        for (state in listOf(IslandState.COLLAPSED, IslandState.MEDIA)) {
            val v = viewFor(ctx, state = state, acts = acts)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.MAGENTA)
            v.draw(Canvas(bmp))
            val main = v.currentMainRectPx()
            // Coins et bord gauche hors de la forme : rien n'a été peint (pas de bande noire pleine largeur).
            for ((x, y) in listOf(3 to 3, w - 4 to 3, 3 to h - 4, 6 to main.centerY().toInt(), w - 7 to main.centerY().toInt())) {
                assertEquals("pixel ($x,$y) modifié hors de la forme en $state", Color.MAGENTA, bmp.getPixel(x, y))
            }
            // Le corps de la forme, lui, est noir opaque.
            val px = bmp.getPixel(main.centerX().toInt(), main.centerY().toInt())
            val lum = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
            assertTrue("corps non noir en $state : luminance $lum", lum < 50)
        }
    }

    /** Preuve pixel : le bas de la pilule collapsed est bien dans la barre (34 dp) et non une barre pleine largeur. */
    @Test
    fun collapsedPillIsCompactAndNotFullWidth() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = DemoData.previewActivities(ctx, DemoScenario.MUSIC)
        val v = viewFor(ctx, acts = acts)
        val main = v.currentMainRectPx()
        assertEquals(120f * d, main.width(), 4f)
        assertEquals(34f * d, main.height(), 4f)
        val shapeW = v.currentShapeWidthPx().toFloat()
        assertEquals(120f * d, shapeW, 4f)
        // À gauche de la pilule, à la hauteur de la barre d'état, le fond doit rester transparent.
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.MAGENTA)
        v.draw(Canvas(bmp))
        for (x in 0 until (main.left - 12f).toInt() step 24) {
            assertEquals("fond recouvert à x=$x", Color.MAGENTA, bmp.getPixel(x, statusBarH / 2))
        }
        for (x in (main.right + 12f).toInt() until w step 24) {
            assertEquals("fond recouvert à x=$x", Color.MAGENTA, bmp.getPixel(x, statusBarH / 2))
        }
    }

    /** Preuve de géométrie : pilule 120×34 dp, cercle 34 dp détaché, carte 350 dp, hauteurs 88–148 dp selon l'activité. */
    @Test
    fun geometryMatchesRedMagic11Pro() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val single = DemoData.previewActivities(ctx, DemoScenario.MUSIC)
        val collapsed = viewFor(ctx, acts = single)
        assertEquals(120f * d, collapsed.currentMainRectPx().width(), 4f)
        assertEquals(34f * d, collapsed.currentMainRectPx().height(), 4f)
        // Deux activités : pilule 120 dp + écart 8 dp + cercle 34 dp = 162 dp.
        val two = DemoData.previewActivities(ctx, DemoScenario.MUSIC_TIMER)
        val twoView = viewFor(ctx, acts = two)
        assertEquals(162f * d, twoView.currentShapeWidthPx().toFloat(), 5f)
        assertEquals(120f * d, twoView.currentMainRectPx().width(), 4f)

        val heights = HashMap<DemoScenario, Float>()
        for (sc in listOf(
            DemoScenario.MUSIC, DemoScenario.TIMER, DemoScenario.NAVIGATION, DemoScenario.CALL,
            DemoScenario.RECORDING, DemoScenario.HOTSPOT, DemoScenario.NOTES,
        )) {
            val acts = DemoData.previewActivities(ctx, sc)
            val expanded = viewFor(ctx, state = IslandState.MEDIA, acts = acts)
            val main = expanded.currentMainRectPx()
            assertEquals("largeur carte 350 dp ($sc)", 350f * d, main.width(), 5f)
            val hh = main.height() / d
            heights[sc] = hh
            assertTrue("hauteur hors plage 88–148 dp ($sc) : $hh", hh in 87f..149f)
        }
        assertEquals(148f, heights.getValue(DemoScenario.MUSIC), 1.5f)
        assertEquals(118f, heights.getValue(DemoScenario.TIMER), 1.5f)
        assertEquals(118f, heights.getValue(DemoScenario.NAVIGATION), 1.5f)
        assertEquals(94f, heights.getValue(DemoScenario.CALL), 1.5f)
        assertEquals(100f, heights.getValue(DemoScenario.RECORDING), 1.5f)
        assertEquals(92f, heights.getValue(DemoScenario.HOTSPOT), 1.5f)
        assertEquals(122f, heights.getValue(DemoScenario.NOTES), 1.5f)
    }

    /** Preuve pixel : le corps reste noir opaque sur fond blanc pur, pour tous les thèmes, activités et états. */
    @Test
    fun bodyIsOpaqueOverPureWhiteForAllThemesAndActivities() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val cases = ArrayList<Pair<DemoScenario, IslandState>>()
        cases.add(DemoScenario.MUSIC to IslandState.COLLAPSED)
        for (sc in listOf(
            DemoScenario.MUSIC, DemoScenario.TIMER, DemoScenario.NAVIGATION, DemoScenario.CALL,
            DemoScenario.RECORDING, DemoScenario.HOTSPOT, DemoScenario.NOTES,
        )) cases.add(sc to IslandState.MEDIA)
        for (theme in listOf(IslandTheme.APPLE_BLACK, IslandTheme.GLASS, IslandTheme.NEON)) {
            for ((sc, state) in cases) {
                val acts = DemoData.previewActivities(ctx, sc)
                val v = viewFor(ctx, theme = theme, state = state, acts = acts)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                v.draw(Canvas(bmp))
                val shapeW = v.currentShapeWidthPx()
                val half = (shapeW * 0.25f).toInt().coerceAtLeast(16)
                val cx = w / 2
                var maxLum = 0
                // Bande juste sous le bord haut (liseré fin toléré), au centre de la forme : le corps doit rester noir.
                for (x in (cx - half)..(cx + half) step 8) {
                    val px = bmp.getPixel(x, 12)
                    val lum = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
                    if (lum > maxLum) maxLum = lum
                }
                assertTrue("corps non opaque en $theme/$sc/$state : luminance max $maxLum", maxLum < 60)
            }
        }
    }

    /** Preuve pixel : en mode barre noire, le masque couvre TOUTE la largeur de la barre d'état, sans laisser la rangée réelle. */
    @Test
    fun blackBarMaskCoversFullWidthAndHidesRealRow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val mask = StatusBarMaskView(ctx)
        mask.snapshot = DemoData.snapshot(ctx)
        mask.notifications = DemoData.notifications(ctx)
        mask.theme = IslandTheme.APPLE_BLACK
        mask.sizeScale = 1f
        mask.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(statusBarH, View.MeasureSpec.EXACTLY),
        )
        mask.layout(0, 0, w, statusBarH)
        val bmp = Bitmap.createBitmap(w, statusBarH, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.MAGENTA)
        mask.draw(Canvas(bmp))
        var magenta = 0
        for (y in 0 until statusBarH) {
            for (x in 0 until w) {
                val px = bmp.getPixel(x, y)
                if (Color.red(px) > 120 && Color.blue(px) > 120 && Color.green(px) < 100) magenta++
            }
        }
        assertEquals("le masque laisse voir le fond à travers", 0, magenta)
        assertEquals(Color.BLACK, bmp.getPixel(0, 0))
        assertEquals(Color.BLACK, bmp.getPixel(w - 1, 0))
        // Le centre (sous la pilule) reste noir.
        for (x in (w / 2 - 100)..(w / 2 + 100) step 20) {
            assertEquals(Color.BLACK, bmp.getPixel(x, statusBarH / 2))
            assertEquals(Color.BLACK, bmp.getPixel(x, statusBarH - 1))
        }
    }
}
