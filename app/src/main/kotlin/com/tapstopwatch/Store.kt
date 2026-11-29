package com.tapstopwatch

import android.content.Context

object Store {
    private const val FILE = "stopwatch"
    private const val ACC = "acc"
    private const val SINCE = "since"
    private const val LAST = "last"

    fun load(ctx: Context): Stopwatch {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return Stopwatch(
            accumulatedMs = p.getLong(ACC, 0),
            runningSinceWallMs = if (p.contains(SINCE)) p.getLong(SINCE, 0) else null,
            lastTapAtMs = if (p.contains(LAST)) p.getLong(LAST, 0) else null,
        )
    }

    /** Synchronous (commit), the receiver may be frozen right after onReceive. */
    fun save(ctx: Context, s: Stopwatch) {
        val e = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong(ACC, s.accumulatedMs)
        s.runningSinceWallMs?.let { e.putLong(SINCE, it) } ?: e.remove(SINCE)
        s.lastTapAtMs?.let { e.putLong(LAST, it) } ?: e.remove(LAST)
        e.commit()
    }
}
