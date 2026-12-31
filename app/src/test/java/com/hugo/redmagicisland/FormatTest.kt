package com.hugo.redmagicisland

import com.hugo.redmagicisland.core.MediaState
import com.hugo.redmagicisland.data.ALL_MODULES
import com.hugo.redmagicisland.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    @Test fun speedUsesDotAndKB() {
        assertEquals("83.4 KB/s", Format.speed(83.4 * 1024.0))
        assertEquals("0.0 KB/s", Format.speed(-5.0))
        assertEquals("1.0 KB/s", Format.speed(1024.0))
    }

    @Test fun refreshRateRounds() {
        assertEquals("144Hz", Format.refreshRate(143.99f))
        assertEquals("60Hz", Format.refreshRate(59.95f))
    }

    @Test fun signalBarsMapLevels() {
        assertEquals(0, Format.signalBars(0, 4))
        assertEquals(1, Format.signalBars(1, 4))
        assertEquals(2, Format.signalBars(2, 4))
        assertEquals(3, Format.signalBars(3, 4))
        assertEquals(4, Format.signalBars(4, 4))
        assertEquals(0, Format.signalBars(-1, 4))
        assertEquals(0, Format.signalBars(3, 0))
    }

    @Test fun batteryPercentScales() {
        assertEquals(23, Format.batteryPercent(23, 100))
        assertEquals(50, Format.batteryPercent(50, 100))
        assertEquals(0, Format.batteryPercent(1, 0))
    }

    @Test fun clockIsZeroPadded() {
        assertEquals("22:48", Format.clock(22, 48))
        assertEquals("07:05", Format.clock(7, 5))
    }

    @Test fun mediaPositionAdvancesOnlyWhenPlaying() {
        val playing = MediaState(active = true, playing = true, durationMs = 275_000L, positionBaseMs = 42_000L, positionSetAt = 1_000L)
        assertEquals(47_000L, playing.positionMs(now = 6_000L))
        val paused = playing.copy(playing = false)
        assertEquals(42_000L, paused.positionMs(now = 60_000L))
        val clamped = playing.copy(positionBaseMs = 274_000L)
        assertEquals(275_000L, clamped.positionMs(now = 100_000L))
        assertEquals(0f, MediaState().progress(now = 1L))
    }

    @Test fun moduleIdsAreUnique() {
        val ids = ALL_MODULES.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ALL_MODULES.size >= 15)
    }
}
