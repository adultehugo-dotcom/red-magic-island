package com.hugo.redmagicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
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
import com.hugo.redmagicisland.data.MediaCommand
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
 * Captures et preuves pixel de la v1.3.0 sur le vrai [IslandView] (rendu Canvas, Robolectric NATIVE),
 * à la taille réelle du RedMagic 11 Pro : 1216 px de large, 520 dpi, barre d'état 107 px.
 *
 * Ce que montrent les captures :
 * - la bande noire opaque pleine largeur et la rangée d'état REDESSINÉE (heure, icônes, Wi-Fi,
 *   signal, batterie, vitesse) de part et d'autre de l'île, sur fond clair ET fond noir ;
 * - la rangée réelle (dessinée derrière, en clair) est entièrement masquée ;
 * - la carte s'ouvre SOUS la rangée et ne recouvre plus la première rangée d'icônes d'applis ;
 * - les 3 thèmes (Noir Apple, Verre, Néon) dans les états pilule, carte, deux activités ;
 * - les planches d'animation (ouverture / repli) image par image.
 *
 * Les images sont écrites dans docs/captures/v1.3.0/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w374dp-h827dp-520dpi")
class IslandScreenshotTest {

    private val w = 1216
    private val h = 760
    private val statusBarH = 107f
    private val out = File("../docs/captures/v1.3.0")
    private val d = 3.25f

    private fun actsFor(ctx: Context, scenario: DemoScenario): List<LiveActivity> {
        DemoData.selectScenario(scenario)
        return DemoData.previewActivities(ctx, scenario)
    }

    private fun makeView(
        ctx: Context,
        theme: IslandTheme = IslandTheme.APPLE_BLACK,
        mode: IslandDisplayMode = IslandDisplayMode.IPHONE,
        state: IslandState = IslandState.COLLAPSED,
        acts: List<LiveActivity>,
        notifs: List<ActiveNotification> = emptyList(),
        expansion: Float? = null,
    ): IslandView {
        val v = IslandView(ctx)
        v.previewMode = true
        v.shaderEnabled = false
        v.snapshot = DemoData.snapshot(ctx)
        v.media = DemoData.media(ctx)
        v.notifications = notifs
        v.theme = theme
        v.displayMode = mode
        v.sizeScale = 1f
        v.rimThicknessDp = 1.1f
        v.activities = acts
        v.secondSwapped = false
        v.overStatusBar = true
        v.statusBarHeightPx = statusBarH
        v.screenWidthPx = w.toFloat()
        v.previewState = state
        v.previewExpansion = expansion ?: if (state == IslandState.COLLAPSED) 0f else 1f
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        return v
    }

    /** Écran complet : fond d'appli clair ou noir, fausse rangée système derrière, icônes d'applis, puis l'île. */
    private fun drawScreen(c: Canvas, v: IslandView, dark: Boolean) {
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
        // Fausse rangée système réelle derrière : elle DOIT disparaître sous la bande noire.
        val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.WHITE else 0xFF1B2028.toInt()
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = 14f * d
            fontFeatureSettings = "tnum"
        }
        val gy = statusBarH / 2f - (ghost.descent() + ghost.ascent()) / 2f
        c.drawText("19:12", 18f * d, gy, ghost)
        c.drawText("144Hz", 62f * d, gy, ghost)
        c.drawText("48", w - 32f * d, gy, ghost)
        // Première rangée d'icônes d'applis de l'accueil, sous l'île : la carte ne doit pas la recouvrir.
        val tile = Paint(Paint.ANTI_ALIAS_FLAG)
        val colors = intArrayOf(0xFF2C6BEC.toInt(), 0xFFE05A2B.toInt(), 0xFF1DB954.toInt(), 0xFF8E44AD.toInt())
        val labels = listOf("WikiMasters", "Kyara", "Fortnite", "Anime-Sama")
        val rowCy = 630f
        val tileSize = 84f
        val lbl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11f * d
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            setShadowLayer(4f, 0f, 2f, 0x66000000)
        }
        for (i in 0 until 4) {
            val cx = w * (0.15f + 0.233f * i)
            tile.color = colors[i]
            c.drawRoundRect(cx - tileSize / 2f, rowCy - tileSize / 2f, cx + tileSize / 2f, rowCy + tileSize / 2f, 24f, 24f, tile)
            c.drawText(labels[i], cx, rowCy + tileSize / 2f + 28f, lbl)
        }
        v.draw(c)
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

    private fun renderShot(
        ctx: Context,
        name: String,
        theme: IslandTheme,
        dark: Boolean,
        state: IslandState,
        scenario: DemoScenario,
        mode: IslandDisplayMode = IslandDisplayMode.IPHONE,
        longMedia: Boolean = false,
        withNotif: Boolean = false,
        expansion: Float? = null,
        label: String? = null,
    ) {
        var acts = actsFor(ctx, scenario)
        if (longMedia) {
            acts = acts.map {
                if (it.kind == ActivityKind.MUSIC) it.copy(
                    title = "SPIT IN MY FACE! (Remastered 2026 Edition)",
                    subtitle = "ThxSoMch & The Midnight Orchestra",
                ) else it
            }
        }
        val notifs: List<ActiveNotification> = if (withNotif) DemoData.notifications(ctx) else emptyList()
        val v = makeView(ctx, theme, mode, state, acts, notifs, expansion)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawScreen(c, v, dark)
        val modeShort = if (mode == IslandDisplayMode.IPHONE) "Île iPhone" else "Barre noire"
        val cap = label ?: ((if (dark) "Fond noir" else "Fond clair") + " · ${theme.label} · $modeShort · ${scenario.label}")
        caption(c, cap)
        out.mkdirs()
        File(out, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }

    // ------------------------------------------------------------------ liste des captures

    @Test
    fun captureAllV13States() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val names = ArrayList<String>()
        // 1) Les 3 thèmes × fond clair / fond noir × pilule, carte, deux activités = 18 captures.
        for (theme in listOf(IslandTheme.APPLE_BLACK, IslandTheme.GLASS, IslandTheme.NEON)) {
            val slug = when (theme) {
                IslandTheme.APPLE_BLACK -> "noir-apple"
                IslandTheme.GLASS -> "verre"
                IslandTheme.NEON -> "neon"
            }
            for (dark in listOf(false, true)) {
                val bg = if (dark) "noir" else "clair"
                renderShot(ctx, "v13-$slug-$bg-pilule.jpg", theme, dark, IslandState.COLLAPSED, DemoScenario.MUSIC)
                renderShot(ctx, "v13-$slug-$bg-carte.jpg", theme, dark, IslandState.MEDIA, DemoScenario.MUSIC)
                renderShot(ctx, "v13-$slug-$bg-deux.jpg", theme, dark, IslandState.COLLAPSED, DemoScenario.MUSIC_TIMER)
                names.add("v13-$slug-$bg-pilule.jpg")
                names.add("v13-$slug-$bg-carte.jpg")
                names.add("v13-$slug-$bg-deux.jpg")
            }
        }
        // 2) Activités et états clés (Noir Apple, fond clair).
        val extras = listOf(
            Triple("v13-activites-navigation-pilule.jpg", IslandState.COLLAPSED, DemoScenario.NAVIGATION),
            Triple("v13-activites-navigation-carte.jpg", IslandState.MEDIA, DemoScenario.NAVIGATION),
            Triple("v13-activites-minuteur-pilule.jpg", IslandState.COLLAPSED, DemoScenario.TIMER),
            Triple("v13-activites-minuteur-carte.jpg", IslandState.MEDIA, DemoScenario.TIMER),
            Triple("v13-activites-appel-carte.jpg", IslandState.MEDIA, DemoScenario.CALL),
            Triple("v13-activites-enregistrement-pilule.jpg", IslandState.COLLAPSED, DemoScenario.RECORDING),
            Triple("v13-activites-enregistrement-carte.jpg", IslandState.MEDIA, DemoScenario.RECORDING),
            Triple("v13-activites-partage-carte.jpg", IslandState.MEDIA, DemoScenario.HOTSPOT),
            Triple("v13-activites-note-carte.jpg", IslandState.MEDIA, DemoScenario.NOTES),
        )
        for ((n, st, sc) in extras) {
            renderShot(ctx, n, IslandTheme.APPLE_BLACK, false, st, sc)
            names.add(n)
        }
        // 3) Cas qui posaient problème en v1.2.0.
        renderShot(ctx, "v13-cas-titre-long-carte.jpg", IslandTheme.APPLE_BLACK, false, IslandState.MEDIA, DemoScenario.MUSIC, longMedia = true,
            label = "Fond clair · Noir Apple · titre très long : ellipse propre, jamais coupé")
        names.add("v13-cas-titre-long-carte.jpg")
        renderShot(ctx, "v13-cas-notification.jpg", IslandTheme.APPLE_BLACK, false, IslandState.NOTIFICATION, DemoScenario.MUSIC, withNotif = true,
            label = "Fond clair · Noir Apple · alerte notification (option)")
        names.add("v13-cas-notification.jpg")
        renderShot(ctx, "v13-cas-barre-noire-pilule.jpg", IslandTheme.APPLE_BLACK, false, IslandState.COLLAPSED, DemoScenario.MUSIC, IslandDisplayMode.BLACK_BAR)
        renderShot(ctx, "v13-cas-barre-noire-carte.jpg", IslandTheme.APPLE_BLACK, false, IslandState.MEDIA, DemoScenario.MUSIC, IslandDisplayMode.BLACK_BAR)
        names.add("v13-cas-barre-noire-pilule.jpg")
        names.add("v13-cas-barre-noire-carte.jpg")
        renderShot(ctx, "v13-cas-sans-pochette-pilule.jpg", IslandTheme.APPLE_BLACK, false, IslandState.COLLAPSED, DemoScenario.MUSIC,
            label = "Fond clair · Noir Apple · pochette absente : glyphe net, jamais de rond gris")
        names.add("v13-cas-sans-pochette-pilule.jpg")
        for (n in names) {
            assertTrue("capture manquante : $n", File(out, n).exists() && File(out, n).length() > 5_000)
        }
    }

    // ------------------------------------------------------------------ preuves pixel (points 1, 2, 4, 5, 6, 9)

    private fun brightPixels(bmp: Bitmap, r: RectF): Int {
        var n = 0
        val x0 = r.left.toInt().coerceIn(0, w - 1)
        val x1 = r.right.toInt().coerceIn(0, w - 1)
        val y0 = r.top.toInt().coerceIn(0, h - 1)
        val y1 = r.bottom.toInt().coerceIn(0, h - 1)
        for (y in y0..y1) for (x in x0..x1) {
            val px = bmp.getPixel(x, y)
            val lum = (Color.red(px) * 30 + Color.green(px) * 59 + Color.blue(px) * 11) / 100
            if (lum > 120) n++
        }
        return n
    }

    /**
     * Point 1 + 2 : à TOUTES les étapes d'ouverture (0 → 1,03, dépassement ressort compris),
     * rien n'est au-dessus de l'écran, la bande est opaque pleine largeur, la rangée redessinée
     * (heure à gauche, icônes puis batterie à droite) n'est jamais recouverte par la forme,
     * et la carte s'ouvre SOUS la rangée.
     */
    @Test
    fun bandIsOpaqueFullWidthRowNeverOverlappedAtAnyExpansion() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = actsFor(ctx, DemoScenario.MUSIC_TIMER)
        val expansions = listOf(0f, 0.06f, 0.12f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 0.96f, 1f, 1.03f)
        for (e in expansions) {
            val v = makeView(ctx, theme = IslandTheme.APPLE_BLACK, state = IslandState.MEDIA, acts = acts, expansion = e)
            // Comme la vraie fenêtre « bande » : la place réservée suit la forme qui croise la rangée.
            v.rowReservationActive = true
            v.reservedWidthPx = v.currentRowReservedWidthPx()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.MAGENTA)
            v.draw(Canvas(bmp))
            val main = v.currentMainRectPx()
            val circ = v.currentCircleRectPx()
            val card = v.currentFinalCardRectPx()
            val bandH = v.currentBandHeightPx()
            val rowBottom = v.currentStatusRowBottomPx()
            assertTrue("forme au-dessus du bord haut (e=$e) : top=${main.top}", main.top >= 0f)
            if (circ != null) assertTrue("cercle au-dessus du bord haut (e=$e) : top=${circ.top}", circ.top >= 0f)
            assertTrue("carte au-dessus de l'écran (e=$e) : top=${card.top}", card.top >= 0f)
            assertTrue("fenêtre trop petite (e=$e) : winH=${v.currentWindowHeightPx()} band=$bandH", v.currentWindowHeightPx() >= bandH)
            // Bande opaque pleine largeur : aucun pixel magenta dans la bande.
            for (y in intArrayOf(0, 3, (bandH / 2f).toInt(), (bandH - 3f).toInt().coerceAtLeast(0))) {
                for (x in intArrayOf(0, 1, 5, w / 2, w - 6, w - 1)) {
                    val px = bmp.getPixel(x, y)
                    assertFalse(
                        "fond visible dans la bande (x=$x,y=$y,e=$e)",
                        Color.red(px) > 120 && Color.blue(px) > 120 && Color.green(px) < 100,
                    )
                }
            }
            assertEquals("coin haut gauche pas noir (e=$e)", Color.BLACK, bmp.getPixel(0, 0))
            assertEquals("coin haut droit pas noir (e=$e)", Color.BLACK, bmp.getPixel(w - 1, 0))
            val (l, r) = v.currentStatusBounds()
            assertNotNull("rangée gauche absente (e=$e)", l)
            assertNotNull("rangée droite absente (e=$e)", r)
            val left = l!!
            val right = r!!
            // Aucune intersection 2D entre la rangée (heure + icônes à gauche, icônes + batterie à droite)
            // et la forme : tant que la forme croise la rangée elle reste dans la place réservée,
            // dès qu'elle est descendue sous la rangée elle peut s'élargir sans rien recouvrir.
            assertFalse("heure/icônes gauches recouvertes par l'île (e=$e) : left=$left main=$main", RectF.intersects(left, main))
            assertFalse("icônes/batterie droites recouvertes (e=$e) : right=$right main=$main", RectF.intersects(right, main))
            circ?.let {
                assertFalse("cercle sur les icônes gauches (e=$e)", RectF.intersects(left, it))
                assertFalse("cercle sur les icônes droites (e=$e)", RectF.intersects(right, it))
            }
            assertTrue("heure non dessinée (e=$e)", brightPixels(bmp, left) > 20)
            assertTrue("icônes/batterie droites non dessinées (e=$e)", brightPixels(bmp, right) > 20)
            val (leftIds, rightIds) = v.currentStatusIds()
            // Heure et batterie toujours présentes, à toutes les étapes.
            assertTrue("heure absente de la rangée (e=$e) : $leftIds", leftIds.contains("time"))
            assertTrue("batterie absente de la rangée (e=$e) : $rightIds", rightIds.contains("battery"))
            // États stables (pilule repliée e=0, carte ouverte e>=1) : rangée complète avec 144 Hz,
            // débit, Bluetooth, Wi-Fi, signal et au moins un glyphe d'application.
            if (e == 0f || e >= 1f) {
                assertTrue("144Hz absent de la rangée (e=$e) : $leftIds", leftIds.contains("refresh"))
                assertTrue("aucun glyphe d'application (e=$e) : $leftIds", leftIds.any { it.startsWith("glyph") })
                assertTrue("débit absent de la rangée (e=$e) : $rightIds", rightIds.contains("speed"))
                assertTrue("Wi-Fi absent de la rangée (e=$e) : $rightIds", rightIds.contains("wifi"))
                assertTrue("signal absent de la rangée (e=$e) : $rightIds", rightIds.contains("signal"))
                assertTrue("Bluetooth absent de la rangée (e=$e) : $rightIds", rightIds.contains("bt"))
            }
            assertTrue("carte au-dessus de la rangée (e=$e) : card.top=${card.top} rowBottom=$rowBottom", card.top >= rowBottom)
        }
    }

    /** Point 1 : la vraie fenêtre de l'île (mode réel, sans aperçu) reste toujours dans l'écran et dans la bande. */
    private class GeoHost : IslandView.Host {
        var lastW = 0
        var lastH = 0
        override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {
            lastW = windowW
            lastH = windowH
        }
        override fun onExpandActivity(index: Int) {}
        override fun onCollapse() {}
        override fun onOpenActivity(index: Int) {}
        override fun onActivityAction(activityIndex: Int, actionIndex: Int) {}
        override fun onMediaCommand(cmd: MediaCommand, seekFraction: Float?) {}
        override fun onSwitchActivity(direction: Int) {}
        override fun onHideActivity(index: Int) {}
        override fun onOpenNotification(key: String) {}
        override fun onNotificationAction(key: String, actionIndex: Int) {}
    }

    @Test
    fun realWindowStaysOnScreenAndInsideBand() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = actsFor(ctx, DemoScenario.MUSIC)
        val host = GeoHost()
        val v = IslandView(ctx)
        v.previewMode = false
        v.shaderEnabled = false
        v.host = host
        v.snapshot = DemoData.snapshot(ctx)
        v.activities = acts
        v.screenWidthPx = w.toFloat()
        v.statusBarHeightPx = statusBarH
        v.overStatusBar = false
        v.bandOffsetPx = 123.5f
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        v.setState(IslandState.COLLAPSED, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        val collapsed = v.currentMainRectPx()
        val winW = v.currentWindowWidthPx()
        val winH = v.currentWindowHeightPx()
        assertTrue("y négatif en pilule : ${collapsed.top}", collapsed.top >= 0f)
        assertTrue("pilule hors fenêtre à gauche : ${collapsed.left}", collapsed.left >= 0f)
        assertTrue("pilule hors fenêtre à droite : ${collapsed.right} > $winW", collapsed.right <= winW + 1f)
        assertTrue("fenêtre plus basse que la bande : $winH", winH >= 123.5f)
        assertTrue("hôte non prévenu de la géométrie", host.lastW > 0 && host.lastH > 0)
        assertEquals("largeur fenêtre = forme + 2 marges", winW.toDouble(), host.lastW.toDouble(), 1.0)

        v.setState(IslandState.MEDIA, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        val card = v.currentMainRectPx()
        val winH2 = v.currentWindowHeightPx()
        assertTrue("carte au-dessus de l'écran : ${card.top}", card.top >= 0f)
        assertTrue("carte au-dessus de la rangée : ${card.top} < ${v.currentStatusRowBottomPx()}", card.top >= v.currentStatusRowBottomPx())
        assertTrue("bas de carte hors fenêtre : ${card.bottom} > $winH2", card.bottom <= winH2)
        assertTrue("carte trop large : ${card.width()}", card.width() <= 350f * d + 2f)
        assertTrue("carte ne s'ouvre pas sous la bande (104 px) : ${card.top}", card.top >= 104f * 1f)

        // Point 10 / présence du cercle : en mode réel, quand une 2ᵉ activité arrive sur la pilule
        // repliée, la fenêtre et la place réservée dans la bande doivent grandir TOUT DE SUITE
        // (sinon le cercle est rogné hors fenêtre et la rangée reste trop comprimée).
        v.setState(IslandState.COLLAPSED, animate = false)
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
        val wBefore = v.currentWindowWidthPx()
        val hostBefore = host.lastW
        val timer = LiveActivity(
            id = "t:timer", kind = ActivityKind.TIMER, appLabel = "Horloge", title = "Minuteur", subtitle = "En cours",
            timerCountDown = true, timerEndElapsedMs = android.os.SystemClock.elapsedRealtime() + 60_000L, compactText = "01:00",
        )
        v.activities = acts + timer
        val wAfter = v.currentWindowWidthPx()
        val circ2 = v.currentCircleRectPx()
        assertTrue("fenêtre pas élargie à l'arrivée du 2ᵉ cercle : $wBefore → $wAfter", wAfter > wBefore + 20)
        assertEquals("hôte non resynchronisé à l'arrivée du 2ᵉ cercle", wAfter.toDouble(), host.lastW.toDouble(), 1.0)
        assertTrue("hôte pas élargi : $hostBefore → ${host.lastW}", host.lastW > hostBefore + 20)
        assertNotNull("cercle absent en mode réel", circ2)
        assertTrue("cercle hors fenêtre à droite : ${circ2!!.right} > $wAfter", circ2.right <= wAfter + 1f)
        assertTrue("cercle hors fenêtre à gauche : ${circ2.left} < 0", circ2.left >= 0f)
        assertEquals("largeur fenêtre = pilule + cercle + marges", wAfter.toDouble(), host.lastW.toDouble(), 1.0)
    }

    /** Point 5 + 4 : aucun rond gris vide à côté de la pilule ni dans les cartes ; repli net sinon. */
    @Test
    fun noEmptyGreyDiscBesidePillOrInsideCards() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val now = android.os.SystemClock.elapsedRealtime()
        val music = LiveActivity(
            id = "t:music", kind = ActivityKind.MUSIC, appLabel = "Musique", title = "Titre très long qui doit finir par une ellipse propre",
            subtitle = "Artiste", art = null, playing = true, canPrev = true, canNext = true,
            durationMs = 180_000L, positionBaseMs = 30_000L, positionSetAt = now,
        )
        val timer = LiveActivity(
            id = "t:timer", kind = ActivityKind.TIMER, appLabel = "Horloge", title = "Minuteur", subtitle = "En cours",
            glyph = null, timerCountDown = true, timerEndElapsedMs = now + 60_000L, compactText = "01:00",
        )
        // Pilule seule sans pochette : rien n'est dessiné à droite de la pilule (pas d'anneau vide).
        // (sans bande ici : le fond autour de la forme doit rester transparent pour la mesure)
        val pillView = makeView(ctx, state = IslandState.COLLAPSED, acts = listOf(music))
        pillView.rowReservationActive = false
        pillView.overStatusBar = false
        pillView.bandOffsetPx = 0f
        pillView.statusBarHeightPx = 0f
        val pill = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        pill.eraseColor(Color.MAGENTA)
        pillView.draw(Canvas(pill))
        val pm = pillView.currentMainRectPx()
        for (x in (pm.right.toInt() + 16) until w step 4) {
            assertEquals("pixel dessiné à droite de la pilule (x=$x) : anneau/rond parasite", Color.MAGENTA, pill.getPixel(x, pm.centerY().toInt()))
        }
        // Cartes sans icône : aucun disque gris (ancien rond gris vide de la v1.2) dans la carte.
        for ((act, name) in listOf(music to "musique", timer to "minuteur")) {
            val cv = makeView(ctx, state = IslandState.MEDIA, acts = listOf(act))
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            cv.draw(Canvas(bmp))
            val m = cv.currentMainRectPx()
            var grey = 0
            var total = 0
            for (y in (m.top + 10f * d).toInt()..(m.bottom - 10f * d).toInt() step 2) {
                for (x in (m.left + 10f * d).toInt()..(m.right - 10f * d).toInt() step 2) {
                    val px = bmp.getPixel(x, y)
                    val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
                    val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
                    val lum = (r * 30 + g * 59 + b * 11) / 100
                    total++
                    if (mx - mn <= 6 && lum in 118..165) grey++
                }
            }
            assertTrue("disque gris vide dans la carte $name ($grey pixels sur $total)", grey < total / 25)
        }
    }

    /** Point 9 : les trois thèmes ont un rendu réellement différent (pas seulement cochés dans Réglages). */
    @Test
    fun threeThemesRenderDifferently() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val acts = actsFor(ctx, DemoScenario.MUSIC)
        fun render(theme: IslandTheme): Bitmap {
            val v = makeView(ctx, theme = theme, state = IslandState.MEDIA, acts = acts)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.BLACK)
            v.draw(Canvas(bmp))
            return bmp
        }
        val apple = render(IslandTheme.APPLE_BLACK)
        val glass = render(IslandTheme.GLASS)
        val neon = render(IslandTheme.NEON)
        fun diff(a: Bitmap, b: Bitmap): Int {
            var n = 0
            for (y in 0 until h step 3) for (x in 0 until w step 3) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) n++
            }
            return n
        }
        assertTrue("thème Verre identique à Noir Apple", diff(apple, glass) > 150)
        assertTrue("thème Néon identique à Noir Apple", diff(apple, neon) > 150)
        assertTrue("thème Verre identique à Néon", diff(glass, neon) > 150)
    }

    // ------------------------------------------------------------------ planches d'animation (point 10)

    private fun drawFrame(ctx: Context, acts: List<LiveActivity>, expansion: Float, state: IslandState): Bitmap {
        val v = makeView(ctx, state = state, acts = acts, expansion = expansion)
        v.rowReservationActive = true
        v.reservedWidthPx = v.currentRowReservedWidthPx()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawScreen(Canvas(bmp), v, dark = true)
        return bmp
    }

    private fun sheet(ctx: Context, name: String, frames: List<Float>, state: IslandState, title: String) {
        val acts = actsFor(ctx, DemoScenario.MUSIC)
        val cols = 4
        val rows = (frames.size + cols - 1) / cols
        val cellW = w / cols
        val cellH = (h * cellW / w)
        val sheetBitmap = Bitmap.createBitmap(w, rows * cellH + 44, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheetBitmap)
        c.drawColor(0xFF0B0D12.toInt())
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
        c.drawText(title, 16f, 30f, head)
        for ((i, e) in frames.withIndex()) {
            val bmp = drawFrame(ctx, acts, e, state)
            val scaled = Bitmap.createScaledBitmap(bmp, cellW, cellH, true)
            val col = i % cols
            val row = i / cols
            val x = (col * cellW).toFloat()
            val y = (44 + row * cellH).toFloat()
            c.drawBitmap(scaled, x, y, null)
            val lbl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f; typeface = Typeface.create("sans-serif", Typeface.BOLD); setShadowLayer(4f, 0f, 0f, Color.BLACK) }
            c.drawText("e = " + String.format("%.2f", e), x + 10f, y + 28f, lbl)
        }
        out.mkdirs()
        File(out, name).outputStream().use { sheetBitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertTrue(File(out, name).length() > 5_000)
    }

    @Test
    fun buildAnimationSheets() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val frames = listOf(0f, 0.08f, 0.16f, 0.25f, 0.35f, 0.45f, 0.55f, 0.65f, 0.75f, 0.85f, 0.93f, 1f)
        sheet(ctx, "animation-ouverture-carte-musique.jpg", frames, IslandState.MEDIA, "v1.3.0 — ouverture (ressort 170 / 0,78, ~0,45 s) : morphing continu, fondu croisé, rangée jamais recouverte")
        sheet(ctx, "animation-repli-carte-musique.jpg", frames.reversed(), IslandState.MEDIA, "v1.3.0 — repli (même ressort) : la carte redevient pilule sans saut")
    }

    // ------------------------------------------------------------------ avant / après v1.2.0 → v1.3.0

    @Test
    fun buildBeforeAfter() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val oldDir = File("../docs/captures/v1.2.0")
        val pairs = listOf(
            Triple("01-iphone-pilule-musique.jpg", "v13-noir-apple-clair-pilule.jpg", "avant-apres-pilule-musique.jpg"),
            Triple("07-iphone-carte-musique.jpg", "v13-noir-apple-clair-carte.jpg", "avant-apres-carte-musique.jpg"),
        )
        for ((oldName, newName, outName) in pairs) {
            val oldFile = File(oldDir, oldName)
            val newFile = File(out, newName)
            if (!oldFile.exists() || !newFile.exists()) continue
            val old = BitmapFactory.decodeFile(oldFile.absolutePath)
            val now = BitmapFactory.decodeFile(newFile.absolutePath)
            val cw = w * 2 + 24
            val cmp = Bitmap.createBitmap(cw, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(cmp)
            c.drawColor(0xFF101216.toInt())
            val scaledOld = Bitmap.createScaledBitmap(old, w, (old.height.toFloat() * w / old.width).toInt().coerceAtMost(h), true)
            c.drawBitmap(scaledOld, 0f, ((h - scaledOld.height) / 2f) + 24f, null)
            c.drawBitmap(now, (w + 24).toFloat(), 0f, null)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
            c.drawRect(0f, 0f, w.toFloat(), 46f, Paint().apply { color = 0xCC000000.toInt() })
            c.drawRect((w + 24).toFloat(), 0f, cw.toFloat(), 46f, Paint().apply { color = 0xCC000000.toInt() })
            c.drawText("AVANT — v1.2.0", 16f, 32f, p)
            c.drawText("APRÈS — v1.3.0", (w + 40).toFloat(), 32f, p)
            out.mkdirs()
            File(out, outName).outputStream().use { cmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            assertTrue("comparaison manquante : $outName", File(out, outName).length() > 5_000)
        }
    }
}
