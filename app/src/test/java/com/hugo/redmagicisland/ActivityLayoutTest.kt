package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.ActivityClassifier
import com.hugo.redmagicisland.core.ActivityKind
import com.hugo.redmagicisland.core.LiveActivity
import com.hugo.redmagicisland.core.formatDuration
import com.hugo.redmagicisland.core.formatEta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests purs de la v1.2.0 : classifieur d'activités, formats, minuteur, ordre, animation. */
class ActivityLayoutTest {

    private fun classify(
        category: String? = null,
        pkg: String = "com.example.app",
        label: String = "Appli",
        title: String = "",
        text: String = "",
        chrono: Boolean = false,
        progress: Boolean = false,
    ) = ActivityClassifier.kindFor(category, pkg, label, title, text, chrono, progress)

    @Test fun classifierRecognisesEveryLiveActivityKind() {
        assertEquals(ActivityKind.CALL, classify(category = ActivityClassifier.CAT_CALL, label = "Téléphone"))
        assertEquals(ActivityKind.CALL, classify(pkg = "com.google.android.dialer", label = "Téléphone"))
        assertEquals(ActivityKind.NAVIGATION, classify(category = ActivityClassifier.CAT_NAVIGATION, label = "Maps"))
        assertEquals(ActivityKind.NAVIGATION, classify(label = "Waze", title = "Guidage en cours"))
        assertEquals(ActivityKind.TIMER, classify(chrono = true, label = "Horloge"))
        assertEquals(ActivityKind.TIMER, classify(category = ActivityClassifier.CAT_ALARM, label = "Réveil"))
        assertEquals(ActivityKind.TIMER, classify(pkg = "com.google.android.deskclock", label = "Horloge", title = "Minuteur"))
        assertEquals(ActivityKind.RECORDING, classify(title = "Enregistrement vocal", label = "Enregistreur"))
        assertEquals(ActivityKind.RECORDING, classify(pkg = "com.example.soundrecorder", label = "Voix"))
        assertEquals(ActivityKind.HOTSPOT, classify(title = "Partage de connexion", label = "Paramètres"))
        assertEquals(ActivityKind.HOTSPOT, classify(pkg = "com.example.tethering", label = "Réseau"))
        assertEquals(ActivityKind.GENERIC, classify(title = "Liste de courses", label = "Notes", progress = true))
        assertEquals("v1.4.0 : une livraison devient une Live Activity de livraison", ActivityKind.DELIVERY, classify(title = "Livraison", label = "Suivi"))
    }

    @Test fun classifierDoesNotTurnMusicIntoNavigationOrTimer() {
        // Une appli de transport (Spotify) ne doit pas devenir Navigation à cause du mot « navigation » dans un titre.
        assertEquals(
            ActivityKind.GENERIC,
            classify(category = ActivityClassifier.CAT_TRANSPORT, pkg = "com.spotify.music", label = "Spotify", title = "Navigation Playlist"),
        )
        assertEquals(ActivityKind.GENERIC, classify(label = "Podcasts", title = "Épisode du jour"))
    }

    @Test fun priorityPutsCallThenNavigationThenMusicThenTimer() {
        val call = LiveActivity(id = "call", kind = ActivityKind.CALL, startWallMs = 10)
        val nav = LiveActivity(id = "nav", kind = ActivityKind.NAVIGATION, startWallMs = 20)
        val music = LiveActivity(id = "music", kind = ActivityKind.MUSIC, startWallMs = 30)
        val timer = LiveActivity(id = "timer", kind = ActivityKind.TIMER, startWallMs = 40)
        val rec = LiveActivity(id = "rec", kind = ActivityKind.RECORDING, startWallMs = 50)
        val ordered = ActivityClassifier.order(listOf(rec, timer, music, nav, call))
        assertEquals(listOf("call", "nav", "music", "timer", "rec"), ordered.map { it.id })
        // À priorité égale, la plus récente d'abord.
        val oldTimer = timer.copy(id = "old", startWallMs = 1)
        val recentTimer = timer.copy(id = "recent", startWallMs = 99)
        assertEquals(listOf("recent", "old"), ActivityClassifier.order(listOf(oldTimer, recentTimer)).map { it.id })
    }

    @Test fun formatsDurationsAndEta() {
        assertEquals("00:00", formatDuration(0))
        assertEquals("00:59", formatDuration(59_999))
        assertEquals("01:00", formatDuration(60_000))
        assertEquals("24:59", formatDuration(1_499_000))
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
        assertEquals("00:00", formatDuration(-5))
        assertEquals("1 s", formatEta(0))
        assertEquals("45 s", formatEta(45_000))
        assertEquals("12 min", formatEta(12 * 60_000L))
        assertEquals("1h05", formatEta(3_900_000))
    }

    @Test fun countdownTimerCountsDownAndFreezesWhenPaused() {
        val timer = LiveActivity(
            id = "t", kind = ActivityKind.TIMER, timerCountDown = true,
            timerEndElapsedMs = 10_000, timerRunning = true,
        )
        assertEquals(10_000, timer.timerMs(nowElapsed = 0))
        assertEquals(2_500, timer.timerMs(nowElapsed = 7_500))
        assertEquals(0, timer.timerMs(nowElapsed = 99_000))
        val paused = timer.copy(timerRunning = false, frozenRemainingMs = 4_200)
        assertEquals(4_200, paused.timerMs(nowElapsed = 80_000))
        assertFalse(paused.animates())
    }

    @Test fun chronometerCallRecordingCountUpAndPause() {
        val call = LiveActivity(id = "c", kind = ActivityKind.CALL, timerEndElapsedMs = 5_000, timerRunning = true)
        assertEquals(0, call.timerMs(nowElapsed = 1_000))
        assertEquals(3_000, call.timerMs(nowElapsed = 8_000))
        val paused = call.copy(timerRunning = false, frozenRemainingMs = 3_000)
        assertEquals(3_000, paused.timerMs(nowElapsed = 60_000))
        assertEquals("00:03", paused.trailingText(nowElapsed = 60_000))
        assertEquals("00:03", call.trailingText(nowElapsed = 8_000))
    }

    @Test fun musicProgressAndAnimationRespectPlayState() {
        val playing = LiveActivity(
            id = "m", kind = ActivityKind.MUSIC, playing = true,
            durationMs = 275_000, positionBaseMs = 42_000, positionSetAt = 1_000,
        )
        assertEquals(47_000, playing.mediaElapsedMs(nowElapsed = 6_000))
        assertEquals(47_000f / 275_000f, playing.mediaProgress(nowElapsed = 6_000), 0.0001f)
        assertTrue(playing.animates())
        val paused = playing.copy(playing = false)
        assertEquals(42_000, paused.mediaElapsedMs(nowElapsed = 600_000))
        assertFalse(paused.animates())
        assertEquals("", playing.trailingText(nowElapsed = 0))
    }

    @Test fun compactTrailingTextPerKind() {
        val nav = LiveActivity(id = "n", kind = ActivityKind.NAVIGATION, compactText = "12 min")
        assertEquals("12 min", nav.trailingText(nowElapsed = 0))
        val hotspot = LiveActivity(id = "h", kind = ActivityKind.HOTSPOT, compactText = "2")
        assertEquals("2", hotspot.trailingText(nowElapsed = 0))
        val rec = LiveActivity(id = "r", kind = ActivityKind.RECORDING, timerEndElapsedMs = 0, timerRunning = true)
        assertEquals("01:23", rec.trailingText(nowElapsed = 83_000))
        assertTrue(rec.animates())
        val recPaused = rec.copy(timerRunning = false, frozenRemainingMs = 83_000)
        assertFalse(recPaused.animates())
    }

    @Test fun genericActivityNeverAnimatesByItself() {
        assertFalse(LiveActivity(id = "g", kind = ActivityKind.GENERIC).animates())
        assertFalse(LiveActivity(id = "timer", kind = ActivityKind.TIMER).animates())
        assertFalse(LiveActivity(id = "nav", kind = ActivityKind.NAVIGATION).animates())
        assertFalse(LiveActivity(id = "hs", kind = ActivityKind.HOTSPOT).animates())
        // v1.4.0 : un appel vivant anime son onde vocale ; en pause, plus rien.
        assertTrue(LiveActivity(id = "call", kind = ActivityKind.CALL).animates())
        assertFalse(LiveActivity(id = "call", kind = ActivityKind.CALL, timerRunning = false).animates())
    }
}
