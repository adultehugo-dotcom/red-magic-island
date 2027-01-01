package com.hugo.redmagicisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.hugo.redmagicisland.core.ActiveNotification
import com.hugo.redmagicisland.core.DemoData
import com.hugo.redmagicisland.core.DemoScenario
import com.hugo.redmagicisland.core.IslandState
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.data.MediaCommand
import com.hugo.redmagicisland.overlay.IslandView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Tests des gestes v1.2.0 sur la vraie IslandView (hôte factice, sans téléphone). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w374dp-h827dp-520dpi")
class IslandGestureTest {

    private class FakeHost : IslandView.Host {
        val events = ArrayList<String>()
        override fun onIslandGeometry(windowW: Int, windowH: Int, blurRadiusPx: Int, expansion: Float) {}
        override fun onExpandActivity(index: Int) { events.add("expand:$index") }
        override fun onCollapse() { events.add("collapse") }
        override fun onOpenActivity(index: Int) { events.add("openActivity:$index") }
        override fun onActivityAction(activityIndex: Int, actionIndex: Int) { events.add("action:$activityIndex:$actionIndex") }
        override fun onMediaCommand(cmd: MediaCommand, seekFraction: Float?) { events.add("media:$cmd") }
        override fun onSwitchActivity(direction: Int) { events.add("switch") }
        override fun onHideActivity(index: Int) { events.add("hide:$index") }
        override fun onOpenNotification(key: String) { events.add("openNotif:$key") }
        override fun onNotificationAction(key: String, actionIndex: Int) { events.add("notifAction:$key:$actionIndex") }
    }

    private val w = 1216
    private val h = 760
    private val d = 3.25f

    private fun makeView(
        ctx: Context,
        host: FakeHost,
        activities: List<LiveActivity>,
        notifications: List<ActiveNotification> = emptyList(),
    ): IslandView {
        val v = IslandView(ctx)
        v.previewMode = false
        v.shaderEnabled = false
        v.host = host
        v.activities = activities
        v.notifications = notifications
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, w, h)
        return v
    }

    private fun draw(v: IslandView) {
        v.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
    }

    private fun down(v: IslandView, x: Float, y: Float, t: Long) {
        v.onTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
    }

    private fun move(v: IslandView, x: Float, y: Float, t: Long) {
        v.onTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_MOVE, x, y, 0))
    }

    private fun up(v: IslandView, x: Float, y: Float, t: Long) {
        v.onTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, x, y, 0))
    }

    private fun tap(v: IslandView, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        down(v, x, y, t)
        up(v, x, y, t + 30)
    }

    @Test fun tapOnCollapsedPillOpensActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = FakeHost()
        val v = makeView(ctx, host, DemoData.previewActivities(ctx, DemoScenario.MUSIC))
        v.setState(IslandState.COLLAPSED, animate = false)
        draw(v)
        val main = v.currentMainRectPx()
        tap(v, main.centerX(), main.centerY())
        assertTrue("appui simple = ouvrir l'appli liée : ${host.events}", host.events.contains("openActivity:0"))
    }

    @Test fun longPressOnCollapsedPillExpandsActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = FakeHost()
        val v = makeView(ctx, host, DemoData.previewActivities(ctx, DemoScenario.MUSIC))
        v.setState(IslandState.COLLAPSED, animate = false)
        draw(v)
        val main = v.currentMainRectPx()
        val t = SystemClock.uptimeMillis()
        down(v, main.centerX(), main.centerY(), t)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450))
        up(v, main.centerX(), main.centerY(), t + 450)
        assertTrue("appui long = déplier : ${host.events}", host.events.contains("expand:0"))
        assertFalse(host.events.any { it.startsWith("openActivity") })
    }

    @Test fun horizontalSwipeSwitchesTwoActivitiesAndHidesSingleActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        // Deux activités : glissement horizontal = échange.
        val host2 = FakeHost()
        val two = makeView(ctx, host2, DemoData.previewActivities(ctx, DemoScenario.MUSIC_TIMER))
        two.setState(IslandState.COLLAPSED, animate = false)
        draw(two)
        val m2 = two.currentMainRectPx()
        val t = SystemClock.uptimeMillis()
        down(two, m2.centerX(), m2.centerY(), t)
        move(two, m2.centerX() + 120f, m2.centerY(), t + 30)
        assertTrue("swipe horizontal = échanger : ${host2.events}", host2.events.contains("switch"))

        // Une seule activité : glissement horizontal = masquer.
        val host1 = FakeHost()
        val one = makeView(ctx, host1, DemoData.previewActivities(ctx, DemoScenario.MUSIC))
        one.setState(IslandState.COLLAPSED, animate = false)
        draw(one)
        val m1 = one.currentMainRectPx()
        down(one, m1.centerX(), m1.centerY(), t)
        move(one, m1.centerX() + 120f, m1.centerY(), t + 30)
        assertTrue("swipe horizontal = masquer : ${host1.events}", host1.events.contains("hide:0"))
    }

    @Test fun tapOnExpandedActivityCardOpensItsApp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = FakeHost()
        val v = makeView(ctx, host, DemoData.previewActivities(ctx, DemoScenario.MUSIC))
        v.setState(IslandState.MEDIA, animate = false)
        draw(v)
        val main = v.currentMainRectPx()
        tap(v, main.centerX(), main.top + 4f * d)
        assertTrue("appui sur carte activité = ouvrir l'appli : ${host.events}", host.events.contains("openActivity:0"))
    }

    @Test fun tapOnLegacyNotificationCardOpensNotificationNotActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = FakeHost()
        val notifs = listOf(ActiveNotification(key = "demo:0", packageName = "demo", appLabel = "Messages", title = "Léa", text = "Tu viens ce soir ?"))
        val v = makeView(ctx, host, DemoData.previewActivities(ctx, DemoScenario.MUSIC), notifs)
        v.setState(IslandState.NOTIFICATION, animate = false)
        draw(v)
        val main = v.currentMainRectPx()
        tap(v, main.centerX(), main.centerY())
        assertTrue("appui sur carte notification = ouvrir la notification : ${host.events}", host.events.contains("openNotif:demo:0"))
        assertFalse("ne doit pas ouvrir l'activité musique : ${host.events}", host.events.contains("openActivity:0"))
    }

    @Test fun swipeUpOnExpandedCardCollapses() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        DemoData.reset()
        val host = FakeHost()
        val v = makeView(ctx, host, DemoData.previewActivities(ctx, DemoScenario.MUSIC))
        v.setState(IslandState.MEDIA, animate = false)
        draw(v)
        val main = v.currentMainRectPx()
        val t = SystemClock.uptimeMillis()
        val x = main.centerX()
        val y = main.centerY()
        down(v, x, y, t)
        move(v, x, y - 80f * d, t + 30)
        assertTrue("glissement vers le haut = replier : ${host.events}", host.events.contains("collapse"))
    }
}
