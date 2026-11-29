package com.tapstopwatch

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/** The complication's tap action. Not exported; no UI. */
class TapReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val nowElapsed = SystemClock.elapsedRealtime()
        var tapAt = nowElapsed
        // Cold start: the broadcast itself started this process, so "now" is late by the start-up
        // time. Use when the process start was requested instead (errors then go the safe way: two
        // toggles, never a slow re-tap read as a clear).
        val cold = firstReceive && !StopwatchService.created
        firstReceive = false
        if (cold) {
            val started = Process.getStartRequestedElapsedRealtime()
            if (started in 0..nowElapsed && nowElapsed - started < COLD_MAX_AGE_MS) tapAt = started
        }
        val tapWall = System.currentTimeMillis() - (nowElapsed - tapAt)

        val before = Store.load(ctx)
        val after = before.tap(tapAt, tapWall)
        Store.save(ctx, after)

        val gap = before.lastTapAtMs?.let { tapAt - it }
        val action = if (after.isCleared) "clear" else if (after.isRunning) "start" else "pause"
        Log.i(TAG, "tap gap=${gap}ms action=$action cold=$cold lateBy=${nowElapsed - tapAt}ms")

        if (HAPTICS) vibrate(ctx, if (after.isCleared) VibrationEffect.EFFECT_DOUBLE_CLICK else VibrationEffect.EFFECT_CLICK)

        ComplicationDataSourceUpdateRequester
            .create(ctx, ComponentName(ctx, StopwatchService::class.java))
            .requestUpdateAll()
    }

    @Suppress("DEPRECATION")
    private fun vibrate(ctx: Context, effect: Int) {
        // Background apps' ordinary touch vibrations are dropped; a notification-usage one is not.
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
        ctx.getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createPredefined(effect), attrs)
    }

    companion object {
        const val TAG = "TapStopwatch"
        const val ACTION = "com.tapstopwatch.TAP"
        const val HAPTICS = true
        private const val COLD_MAX_AGE_MS = 3000L
        @Volatile private var firstReceive = true
    }
}
