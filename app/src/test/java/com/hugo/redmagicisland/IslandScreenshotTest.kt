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
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.IslandArrangement
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.IslandTheme
import com.hugo.redmagicisland.core.MediaState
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
 * Captures de la v1.1.0 : maquette fidèle de l'écran du RedMagic 11 Pro de Hugo
 * (1216 px de large, 520 dpi, barre d'état 107 px) avec :
 * - une appli CLAIRE en dessous et du TEXTE BLANC sous l'île (pire cas : rien ne doit se lire à travers) ;
 * - une fausse rangée d'icônes système (fantômes) dessinée dans la barre : le masque opaque doit la recouvrir ;
 * - le vrai masque [StatusBarMaskView] puis le vrai [IslandView] (rendu Canvas ; l'AGSL du thème Verre
 *   n'est pas actif en JVM, le corps noir opaque et les liserés sont identiques).
 * Les images sont écrites dans docs/captures/v1.1.0/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w374dp-h827dp-520dpi")
class IslandScreenshotTest {

    private val w = 1216
    private val h = 760
    private val statusBarH = 107
    private val out = File("../docs/captures/v1.1.0")

    private class Shot(
        val name: String,
        val theme: IslandTheme,
        val arrangement: IslandArrangement,
        val state: IslandState,
        val frac: Float,
        val twoIslands: Boolean = false,
        val swapped: Boolean = false,
        val longMedia: Boolean = false,
    )

    private fun render(ctx: Context, shot: Shot, label: String) {
        val snap = DemoData.snapshot(ctx)
        val media0 = DemoData.media(ctx)
        val media: MediaState = if (shot.longMedia) media0.copy(
            title = "SPIT IN THE DARK (Remastered 2026)",
            artist = "Charlie's Angels & The Midnight Orchestra",
        ) else media0
        val notifs: List<ActiveNotification> = DemoData.notifications(ctx)
        val d = ctx.resources.displayMetrics.density

        val island = IslandView(ctx)
        island.previewMode = true
        island.shaderEnabled = false
        island.previewTopAtZero = true
        island.snapshot = snap
        island.media = media
        island.notifications = notifs
        island.theme = shot.theme
        island.arrangement = shot.arrangement
        island.sizeScale = 1f
        island.rimThicknessDp = 1.1f
        island.previewTwoIslands = shot.twoIslands
        island.secondSwapped = shot.swapped
        island.previewState = shot.state
        island.previewExpansion = shot.frac
        island.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        island.layout(0, 0, w, h)

        val mask = StatusBarMaskView(ctx)
        mask.snapshot = snap
        mask.notifications = notifs
        mask.theme = shot.theme
        mask.arrangement = shot.arrangement
        mask.sizeScale = 1f
        mask.rimThicknessDp = 1.1f
        val shapeW = island.currentShapeWidthPx().toFloat()
        mask.availSidePx = ((w - shapeW) / 2f - 4f * d).coerceAtLeast(0f)
        mask.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(statusBarH, View.MeasureSpec.EXACTLY),
        )
        mask.layout(0, 0, w, statusBarH)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawAppBackground(c, ctx)
        drawGhostStatusBar(c, ctx)
        mask.draw(c)
        island.draw(c)
        drawCaption(c, label, ctx)

        out.mkdirs()
        File(out, shot.name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Appli claire avec du texte blanc : pire cas pour vérifier qu'aucun contenu ne traverse la capsule. */
    private fun drawAppBackground(c: Canvas, ctx: Context) {
        val d = ctx.resources.displayMetrics.density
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
        c.drawText("La notification « Red Magic Island » permet de", 14f * d, 150f * d, body)
        c.drawText("masquer, afficher ou arrêter l'île sans ouvrir l'appli.", 14f * d, 172f * d, body)
    }

    /** Fausse vraie barre d'état (icônes système fantômes) : le masque doit la recouvrir entièrement. */
    private fun drawGhostStatusBar(c: Canvas, ctx: Context) {
        val d = ctx.resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8EEF7.toInt()
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 13f * d
            fontFeatureSettings = "tnum"
        }
        c.drawText("13:49  144Hz", 10f * d, 25f * d, p)
        c.drawText("71", w - 32f * d, 25f * d, p)
        p.color = 0xFF9BE7A8.toInt()
        c.drawText("31.3 Ko/s", 72f * d, 25f * d, p)
        // Petit liseré gris de la vraie barre pour rendre le fantôme visible s'il restait.
        val bar = Paint().apply { color = 0x55FFFFFF }
        c.drawRect(0f, statusBarH.toFloat() - 2f, w.toFloat(), statusBarH.toFloat(), bar)
    }

    private fun drawCaption(c: Canvas, text: String, ctx: Context) {
        val d = ctx.resources.displayMetrics.density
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

    private fun id(a: IslandArrangement) = when (a) {
        IslandArrangement.INTEGRATED_BAR -> "barre-integree"
        IslandArrangement.ISLAND_ONLY -> "ile-seule"
        IslandArrangement.NOTIFICATION_FIRST -> "priorite-notifications"
        IslandArrangement.TWO_ISLANDS -> "deux-iles"
    }

    @Test
    fun captureAllThemesAndArrangements() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val shots = ArrayList<Shot>()

        // Thème « Noir Apple » : les 4 arrangements et tous leurs états.
        for (a in IslandArrangement.values()) {
            val pre = id(a)
            shots.add(Shot("noir-apple-$pre-01-replie.jpg", IslandTheme.APPLE_BLACK, a, IslandState.COLLAPSED, 0f))
            shots.add(Shot("noir-apple-$pre-02-etire-barre.jpg", IslandTheme.APPLE_BLACK, a, IslandState.STATUS, 1f))
            shots.add(Shot("noir-apple-$pre-03-media.jpg", IslandTheme.APPLE_BLACK, a, IslandState.MEDIA, 1f))
            shots.add(Shot("noir-apple-$pre-04-notification.jpg", IslandTheme.APPLE_BLACK, a, IslandState.NOTIFICATION, 1f))
        }
        // Deux îles : repliée (pilule + cercle) et après glissement horizontal (notification dans la pilule, musique dans le cercle).
        shots.add(Shot("noir-apple-deux-iles-05-deux-iles-replie.jpg", IslandTheme.APPLE_BLACK, IslandArrangement.TWO_ISLANDS, IslandState.COLLAPSED, 0f, twoIslands = true))
        shots.add(Shot("noir-apple-deux-iles-06-deux-iles-echange.jpg", IslandTheme.APPLE_BLACK, IslandArrangement.TWO_ISLANDS, IslandState.NOTIFICATION, 1f, twoIslands = true, swapped = true))
        // Autres thèmes : état étiré (barre) et état média.
        for (t in listOf(IslandTheme.GLASS, IslandTheme.NEON)) {
            val pre = if (t == IslandTheme.GLASS) "verre" else "neon"
            shots.add(Shot("$pre-barre-integree-02-etire-barre.jpg", t, IslandArrangement.INTEGRATED_BAR, IslandState.STATUS, 1f))
            shots.add(Shot("$pre-barre-integree-03-media.jpg", t, IslandArrangement.INTEGRATED_BAR, IslandState.MEDIA, 1f))
            shots.add(Shot("$pre-ile-seule-03-media.jpg", t, IslandArrangement.ISLAND_ONLY, IslandState.MEDIA, 1f))
        }
        // Preuve d'ellipse propre sur un titre et un artiste longs.
        shots.add(Shot("noir-apple-barre-integree-07-media-titre-long.jpg", IslandTheme.APPLE_BLACK, IslandArrangement.INTEGRATED_BAR, IslandState.MEDIA, 1f, longMedia = true))
        shots.add(Shot("noir-apple-ile-seule-07-media-titre-long.jpg", IslandTheme.APPLE_BLACK, IslandArrangement.ISLAND_ONLY, IslandState.MEDIA, 1f, longMedia = true))

        for (s in shots) {
            val label = "${s.theme.label} · ${s.arrangement.label} · ${s.state.name.lowercase()}"
            render(ctx, s, label)
        }

        for (s in shots) assertTrue("capture manquante : ${s.name}", File(out, s.name).exists() && File(out, s.name).length() > 5_000)
    }

    /** Compare l'ancienne capsule grise v1.0.3 et la nouvelle carte média sur fond clair + texte blanc. */
    @Test
    fun buildBeforeAfterComparison() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val after = Shot("noir-apple-barre-integree-03-media.jpg", IslandTheme.APPLE_BLACK, IslandArrangement.INTEGRATED_BAR, IslandState.MEDIA, 1f)
        render(ctx, after, "APRÈS — v1.1.0 : Noir Apple opaque, masque #000000, aucune lecture à travers")
        val oldFile = listOf(File("../docs/captures/v1.0.3/03-carte-musique.jpg"), File("docs/captures/v1.0.3/03-carte-musique.jpg")).firstOrNull { it.exists() } ?: return
        if (!oldFile.exists()) return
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
            textSize = 34f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        c.drawText("AVANT — v1.0.3 (capsule grise translucide, contenu lisible à travers)", 18f, 46f, p)
        c.drawText("APRÈS — v1.1.0 (Noir Apple opaque, masque #000000, texte blanc illisible à travers)", (w + 42).toFloat(), 46f, p)
        out.mkdirs()
        File(out, "comparaison-avant-v1.0.3-apres-v1.1.0.jpg").outputStream().use { cmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Preuve pixel : le corps de la capsule est noir opaque, même sur fond blanc pur (thèmes Noir Apple et Verre). */
    @Test
    fun capsuleBodyIsOpaqueOverPureWhite() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        for (theme in listOf(IslandTheme.APPLE_BLACK, IslandTheme.GLASS, IslandTheme.NEON)) {
            for (state in listOf(IslandState.COLLAPSED, IslandState.STATUS, IslandState.MEDIA, IslandState.NOTIFICATION)) {
                val v = IslandView(ctx)
                v.previewMode = true
                v.shaderEnabled = false
                v.previewTopAtZero = true
                v.snapshot = DemoData.snapshot(ctx)
                v.media = DemoData.media(ctx)
                v.notifications = DemoData.notifications(ctx)
                v.theme = theme
                v.arrangement = IslandArrangement.INTEGRATED_BAR
                v.previewState = state
                v.previewExpansion = if (state == IslandState.COLLAPSED) 0f else 1f
                v.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
                )
                v.layout(0, 0, w, h)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                v.draw(Canvas(bmp))
                // Bande de pixels juste sous le liseré haut, au centre de la forme (hors contenu, hors coins) :
                // le corps doit rester presque noir même sur fond blanc pur.
                val y = 8
                var maxLum = 0
                var samples = 0
                val shapeW = v.currentShapeWidthPx()
                val cx = w / 2
                val half = (shapeW * 0.30f).toInt().coerceAtLeast(20)
                for (x in (cx - half)..(cx + half) step 8) {
                    val px = bmp.getPixel(x, y)
                    val lum = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
                    if (lum > maxLum) maxLum = lum
                    samples++
                }
                assertTrue("aucun pixel testé ($theme/$state)", samples > 5)
                assertTrue("corps non opaque en $theme/$state : luminance max $maxLum (du fond blanc traverse)", maxLum < 55)
            }
        }
    }

    /** Preuve pixel : le masque couvre TOUTE la largeur de la barre d'état, sans laisser la fausse rangée fantôme. */
    @Test
    fun maskCoversFullWidthAndHidesGhostRow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val d = ctx.resources.displayMetrics.density
        val mask = StatusBarMaskView(ctx)
        mask.snapshot = DemoData.snapshot(ctx)
        mask.notifications = DemoData.notifications(ctx)
        mask.theme = IslandTheme.APPLE_BLACK
        mask.arrangement = IslandArrangement.INTEGRATED_BAR
        mask.availSidePx = 130f * d
        mask.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(statusBarH, View.MeasureSpec.EXACTLY),
        )
        mask.layout(0, 0, w, statusBarH)
        val bmp = Bitmap.createBitmap(w, statusBarH, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.MAGENTA)
        mask.draw(Canvas(bmp))
        // Aucun pixel magenta ne doit subsister dans la bande (fond 100 % noir + icônes de l'île).
        var magenta = 0
        for (y in 0 until statusBarH) {
            for (x in 0 until w) {
                val px = bmp.getPixel(x, y)
                if (Color.red(px) > 120 && Color.blue(px) > 120 && Color.green(px) < 100) magenta++
            }
        }
        assertEquals("le masque laisse voir le fond à travers", 0, magenta)
        // Les coins et le centre (sous l'île) sont noirs.
        assertEquals(Color.BLACK, bmp.getPixel(0, 0))
        assertEquals(Color.BLACK, bmp.getPixel(w - 1, 0))
        assertEquals(Color.BLACK, bmp.getPixel(w / 2, statusBarH / 2))
        assertEquals(Color.BLACK, bmp.getPixel(w / 2, statusBarH - 1))
    }
}
