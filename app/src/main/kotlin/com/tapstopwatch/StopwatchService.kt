package com.tapstopwatch

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountUpTimeReference
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import java.time.Instant
import java.util.concurrent.TimeUnit

class StopwatchService : SuspendingComplicationDataSourceService() {

    override fun onCreate() {
        super.onCreate()
        created = true
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        return ShortTextComplicationData.Builder(plain("02:35"), plain("Stopwatch preview"))
            .setTitle(plain("paused"))
            .setTapAction(tapAction())
            .build()
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        if (request.complicationType != ComplicationType.SHORT_TEXT) return NoDataComplicationData()
        val s = Store.load(this)
        val now = System.currentTimeMillis()
        val tap = tapAction()
        val since = s.runningSinceWallMs
        return when {
            since != null -> {
                val text = TimeDifferenceComplicationText.Builder(
                    TimeDifferenceStyle.STOPWATCH,
                    CountUpTimeReference(Instant.ofEpochMilli(since - s.accumulatedMs)),
                ).setMinimumTimeUnit(TimeUnit.SECONDS).build()
                ShortTextComplicationData.Builder(text, plain("Stopwatch running")).setTapAction(tap).build()
            }
            s.accumulatedMs > 0 -> {
                val shown = formatElapsed(s.elapsedMs(now))
                ShortTextComplicationData.Builder(plain(shown), plain("Stopwatch paused at $shown"))
                    .setTitle(plain("paused")).setTapAction(tap).build()
            }
            else -> {
                val icon = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_stopwatch)).build()
                ShortTextComplicationData.Builder(plain("Start"), plain("Stopwatch, tap to start"))
                    .setMonochromaticImage(icon).setTapAction(tap).build()
            }
        }
    }

    private fun plain(s: String): ComplicationText = PlainComplicationText.Builder(s).build()

    /** A broadcast, not an activity: keeps Alex on the watch face. Same in every state. */
    private fun tapAction(): PendingIntent = PendingIntent.getBroadcast(
        this, 0,
        Intent(this, TapReceiver::class.java).setAction(TapReceiver.ACTION)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** True once any of our components other than the receiver has run in this process. */
        @Volatile var created = false
    }
}
