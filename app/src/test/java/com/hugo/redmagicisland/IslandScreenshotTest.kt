package com.hugo.redmagicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.overlay.IslandView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Captures de rendu JVM (Robolectric, graphismes natifs Skia) de la vue réelle [IslandView].
 * Ce n'est PAS une capture d'écran d'un téléphone : le flou d'arrière-plan système et le shader AGSL
 * (RenderEffect matériel) ne sont pas actifs ici, seul le rendu Canvas est dessiné (shaderEnabled = false),
 * sur un fond simulé. Les images sont écrites dans docs/captures/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class IslandScreenshotTest {

    private val w = 1080
    private val h = 440

    private fun render(name: String, state: IslandState, frac: Float, withMedia: Boolean, out: File) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val view = IslandView(ctx)
        view.previewMode = true
        view.shaderEnabled = false
        view.blurEnabled = false
        view.snapshot = DemoData.snapshot(ctx)
        view.media = if (withMedia) DemoData.media(ctx) else MediaState()
        view.previewState = state
        view.previewExpansion = frac
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawBackdrop(c)
        view.draw(c)
        out.mkdirs()
        File(out, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 84, it) }
    }

    /** Fond simulé : noir profond + quelques lumières colorées, proche de l'écran d'accueil de Hugo. */
    private fun drawBackdrop(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF0E1830.toInt(), 0xFF221433.toInt(), 0xFF05060A.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val b = Paint(Paint.ANTI_ALIAS_FLAG)
        b.color = 0x66FF7A59
        c.drawCircle(w * 0.14f, h * 0.66f, w * 0.15f, b)
        b.color = 0x555AC8FA
        c.drawCircle(w * 0.86f, h * 0.52f, w * 0.14f, b)
        b.color = 0x33FFFFFF
        c.drawCircle(w * 0.50f, h * 0.10f, w * 0.07f, b)
    }

    @Test
    fun captureAllStates() {
        val out = File("../docs/captures")
        DemoData.reset()
        render("01-replie.jpg", IslandState.COLLAPSED, 0f, withMedia = false, out = out)
        render("02-etire-barre-etat.jpg", IslandState.STATUS, 1f, withMedia = true, out = out)
        render("03-carte-musique.jpg", IslandState.MEDIA, 1f, withMedia = true, out = out)
        render("04-mi-animation.jpg", IslandState.STATUS, 0.5f, withMedia = true, out = out)
        render("04b-details-en-fondu.jpg", IslandState.STATUS, 0.78f, withMedia = true, out = out)
        render("05-retour-replie.jpg", IslandState.COLLAPSED, 0f, withMedia = true, out = out)
        render("05b-carte-musique-mi-animation.jpg", IslandState.MEDIA, 0.55f, withMedia = true, out = out)
    }
}
