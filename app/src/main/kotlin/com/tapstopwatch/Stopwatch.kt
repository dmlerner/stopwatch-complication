package com.tapstopwatch

/** Max gap between two taps that counts as a double tap (clear). */
const val DOUBLE_TAP_MS = 400L

/**
 * Pure stopwatch state. Times: [runningSinceWallMs] is wall-clock (survives reboot, matches the
 * complication's Instant references); [lastTapAtMs] is monotonic elapsedRealtime (tap gaps).
 */
data class Stopwatch(
    val accumulatedMs: Long = 0,           // counted before the current run
    val runningSinceWallMs: Long? = null,  // wall clock at the start of the current run; null = not running
    val lastTapAtMs: Long? = null,         // elapsedRealtime of the last tap that toggled; null after a clear
) {
    val isRunning: Boolean get() = runningSinceWallMs != null
    val isCleared: Boolean get() = !isRunning && accumulatedMs == 0L

    /** Never negative, even if the wall clock stepped back. */
    fun elapsedMs(nowWallMs: Long): Long {
        val run = runningSinceWallMs?.let { (nowWallMs - it).coerceAtLeast(0) } ?: 0
        return accumulatedMs + run
    }

    fun tap(tapAtMs: Long, tapWallMs: Long, windowMs: Long = DOUBLE_TAP_MS): Stopwatch {
        val last = lastTapAtMs
        // A negative gap (reboot reset elapsedRealtime) is not a double tap.
        if (last != null && tapAtMs - last in 0..windowMs) return Stopwatch()
        return if (isRunning) {
            Stopwatch(accumulatedMs = elapsedMs(tapWallMs), runningSinceWallMs = null, lastTapAtMs = tapAtMs)
        } else {
            Stopwatch(accumulatedMs = accumulatedMs, runningSinceWallMs = tapWallMs, lastTapAtMs = tapAtMs)
        }
    }
}

/**
 * Same text the face's STOPWATCH time-difference style prints. Measured on the emulator (STW-ppv1ou):
 * the face rounds seconds UP (0.4 s shows 00:01), so this does too, or pause would jump back by 1 s.
 * mm:ss under an
 * hour, h:mm from an hour (no seconds), "Nd Nh" from a day.
 */
fun formatElapsed(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0) + 999) / 1000
    val days = totalSec / 86_400
    val hours = (totalSec % 86_400) / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        totalSec >= 3600 -> "%d:%02d".format(hours, mins)
        else -> "%02d:%02d".format(mins, secs)
    }
}
