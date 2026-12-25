package com.smartwatch.calendarfilter.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.smartwatch.calendarfilter.shared.CalendarFilterEngine
import com.smartwatch.calendarfilter.wear.MainActivity
import com.smartwatch.calendarfilter.wear.R
import com.smartwatch.calendarfilter.wear.data.WearLocalStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Watch face complication displaying the next upcoming event from the user's selected calendars.
 */
class NextFilteredEventComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val icon = MonochromaticImage.Builder(
            Icon.createWithResource(this, R.drawable.ic_calendar_complication),
        ).build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder("10:30").build(),
                contentDescription = PlainComplicationText.Builder("Next filtered event at 10:30").build(),
            )
                .setTitle(PlainComplicationText.Builder("Sync").build())
                .setMonochromaticImage(icon)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder("10:30 AM • Design Review").build(),
                contentDescription = PlainComplicationText.Builder("Next filtered event: Design Review at 10:30 AM").build(),
            )
                .setTitle(PlainComplicationText.Builder("Work").build())
                .setMonochromaticImage(icon)
                .build()

            else -> null
        }
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snapshot = WearLocalStore(applicationContext).getSnapshot()
        val now = System.currentTimeMillis()
        val nextEvent = CalendarFilterEngine.nextRelevantEvent(snapshot.events, now)

        val tapIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = MonochromaticImage.Builder(
            Icon.createWithResource(this, R.drawable.ic_calendar_complication),
        ).build()

        val timeText = nextEvent?.let { event ->
            if (event.allDay) {
                "All day"
            } else {
                val fmt = DateTimeFormatter.ofPattern("h:mm", Locale.getDefault())
                Instant.ofEpochMilli(event.startEpochMillis)
                    .atZone(ZoneId.systemDefault())
                    .format(fmt)
            }
        }

        return when (request.complicationType) {
            ComplicationType.SHORT_TEXT -> {
                val primary = timeText ?: "Free"
                val title = nextEvent?.title?.take(12) ?: "No events"
                ShortTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(primary).build(),
                    contentDescription = PlainComplicationText.Builder(
                        nextEvent?.let { "${it.title} at $primary" } ?: "No upcoming filtered events",
                    ).build(),
                )
                    .setTitle(PlainComplicationText.Builder(title).build())
                    .setMonochromaticImage(icon)
                    .setTapAction(tapIntent)
                    .build()
            }

            ComplicationType.LONG_TEXT -> {
                val primary = nextEvent?.let { "$timeText • ${it.title}" } ?: "No upcoming events"
                val subtitle = nextEvent?.calendarDisplayName ?: "Filtered calendars"
                LongTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(primary).build(),
                    contentDescription = PlainComplicationText.Builder(primary).build(),
                )
                    .setTitle(PlainComplicationText.Builder(subtitle).build())
                    .setMonochromaticImage(icon)
                    .setTapAction(tapIntent)
                    .build()
            }

            else -> null
        }
    }
}
