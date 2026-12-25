package com.smartwatch.calendarfilter.mobile.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.smartwatch.calendarfilter.shared.PhoneCalendar
import com.smartwatch.calendarfilter.shared.SyncedCalendarEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads calendars and expanded event instances from Android's [CalendarContract] on [Dispatchers.IO].
 */
class PhoneCalendarRepository(private val context: Context) {

    fun hasCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun getAllCalendars(): List<PhoneCalendar> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()

        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.VISIBLE,
        )

        val result = mutableListOf<PhoneCalendar>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountNameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val accountTypeIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                val primaryIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
                val visibleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)

                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(accountNameIdx)
                        ?: "Calendar"
                    result += PhoneCalendar(
                        id = cursor.getLong(idIdx),
                        displayName = displayName,
                        accountName = cursor.getString(accountNameIdx).orEmpty().ifBlank { "Local" },
                        accountType = cursor.getString(accountTypeIdx).orEmpty(),
                        colorInt = cursor.getInt(colorIdx),
                        isPrimary = cursor.getInt(primaryIdx) == 1,
                        isVisibleOnPhone = cursor.getInt(visibleIdx) == 1,
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "READ_CALENDAR permission missing when querying calendars", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query phone calendars", e)
        }
        result
    }

    suspend fun getEventInstances(
        calendarIds: Set<Long>,
        startMillis: Long,
        endMillis: Long,
        calendarsById: Map<Long, PhoneCalendar>,
    ): List<SyncedCalendarEvent> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission() || calendarIds.isEmpty()) return@withContext emptyList()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMillis)
        ContentUris.appendId(uriBuilder, endMillis)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
        )

        val placeholders = calendarIds.joinToString(separator = ",") { "?" }
        val selection = "${CalendarContract.Instances.CALENDAR_ID} IN ($placeholders)"
        val selectionArgs = calendarIds.map { it.toString() }.toTypedArray()

        val events = mutableListOf<SyncedCalendarEvent>()
        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val eventIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val locationIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                val descIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DESCRIPTION)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DISPLAY_COLOR)

                while (cursor.moveToNext()) {
                    val calId = cursor.getLong(calIdIdx)
                    val calendarMeta = calendarsById[calId]
                    val displayColor = cursor.getInt(colorIdx)
                    events += SyncedCalendarEvent(
                        eventId = cursor.getLong(eventIdIdx),
                        calendarId = calId,
                        calendarDisplayName = calendarMeta?.displayName ?: "Calendar",
                        calendarColorInt = if (displayColor != 0) displayColor else (calendarMeta?.colorInt ?: DEFAULT_COLOR),
                        title = cursor.getString(titleIdx).orEmpty(),
                        location = cursor.getString(locationIdx).orEmpty(),
                        description = cursor.getString(descIdx).orEmpty(),
                        startEpochMillis = cursor.getLong(beginIdx),
                        endEpochMillis = cursor.getLong(endIdx),
                        allDay = cursor.getInt(allDayIdx) == 1,
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "READ_CALENDAR permission missing when querying instances", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query calendar instances", e)
        }
        events
    }

    companion object {
        private const val TAG = "PhoneCalendarRepo"
        private const val DEFAULT_COLOR = 0xFF1A73E8.toInt()
    }
}
