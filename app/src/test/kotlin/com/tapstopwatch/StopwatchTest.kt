package com.tapstopwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopwatchTest {
    private val cleared = Stopwatch()
    private fun running(since: Long = 1000, acc: Long = 0, last: Long? = 0) = Stopwatch(acc, since, last)
    private fun paused(acc: Long = 5000, last: Long? = 0) = Stopwatch(acc, null, last)

    @Test fun startPauseResumeAddsUp() {
        val s1 = cleared.tap(tapAtMs = 0, tapWallMs = 10_000)
        assertTrue(s1.isRunning)
        val s2 = s1.tap(5_000, 15_000)
        assertFalse(s2.isRunning)
        assertEquals(5_000, s2.accumulatedMs)
        val s3 = s2.tap(20_000, 30_000)
        assertTrue(s3.isRunning)
        assertEquals(5_000 + 7_000, s3.elapsedMs(37_000))
        val s4 = s3.tap(40_000, 50_000)
        assertEquals(5_000 + 20_000, s4.accumulatedMs)
    }

    @Test fun secondTapInsideWindowClearsFromCleared() {
        val s = cleared.tap(0, 1000).let { it.tap(DOUBLE_TAP_MS, 1400) }
        // cleared -> start -> clear
        assertEquals(Stopwatch(), s)
    }

    @Test fun secondTapInsideWindowClearsFromRunning() {
        val s = running(last = 1000).tap(1200, 5000)
        assertEquals(Stopwatch(), s)
    }

    @Test fun secondTapInsideWindowClearsFromPaused() {
        val s = paused(last = 1000).tap(1100, 5000)
        assertEquals(Stopwatch(), s)
    }

    @Test fun tapJustOutsideWindowToggles() {
        val s = running(since = 1000, last = 1000).tap(1000 + DOUBLE_TAP_MS + 1, 6000)
        assertFalse(s.isRunning)
        assertEquals(5000, s.accumulatedMs)
        val p = paused(last = 1000).tap(1000 + DOUBLE_TAP_MS + 1, 6000)
        assertTrue(p.isRunning)
    }

    @Test fun thirdQuickTapAfterClearStartsFromZero() {
        val a = cleared.tap(0, 1000)
        val b = a.tap(100, 1100)
        assertEquals(Stopwatch(), b)
        val c = b.tap(200, 1200)
        assertTrue(c.isRunning)
        assertEquals(0, c.accumulatedMs)
        assertEquals(500, c.elapsedMs(1700))
    }

    @Test fun negativeGapAfterRebootToggles() {
        val s = running(since = 1000, last = 900_000).tap(50, 3000)
        assertFalse(s.isRunning)
        assertEquals(2000, s.accumulatedMs)
    }

    @Test fun elapsedNeverNegativeWhenClockStepsBack() {
        assertEquals(0, running(since = 10_000).elapsedMs(5_000))
        assertEquals(3_000, running(since = 10_000, acc = 3_000).elapsedMs(5_000))
        val paused = running(since = 10_000, last = null).tap(1000, 5_000)
        assertEquals(0, paused.accumulatedMs)
    }

    @Test fun formatElapsed() {
        assertEquals("00:00", formatElapsed(0))
        assertEquals("01:00", formatElapsed(59_999))
        assertEquals("00:59", formatElapsed(59_000))
        assertEquals("00:01", formatElapsed(1))
        assertEquals("00:09", formatElapsed(8_638))
        assertEquals("01:00", formatElapsed(60_000))
        assertEquals("59:59", formatElapsed(59 * 60_000L + 59_000))
        assertEquals("1:00", formatElapsed(3_600_000))
        assertEquals("1d 1h", formatElapsed(25 * 3_600_000L))
        assertEquals("00:00", formatElapsed(-5))
    }
}
