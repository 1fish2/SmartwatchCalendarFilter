package com.onefishtwo.calendarfilter.mobile.data

import android.Manifest
import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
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

    fun hasWriteCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Attempts to set [CalendarContract.Calendars.SYNC_EVENTS] = 1 for [calendar] via the standard
     * Android CalendarProvider API, verifies the updated value, and nudges the account sync adapter
     * to pull events immediately.
     */
    suspend fun enableCalendarSync(calendar: PhoneCalendar): Result<Unit> = withContext(Dispatchers.IO) {
        if (!hasWriteCalendarPermission()) {
            return@withContext Result.failure(SecurityException("WRITE_CALENDAR permission not granted"))
        }

        try {
            val values = ContentValues().apply {
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            }
            val updateUri = ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendar.id)
            val rowsUpdated = context.contentResolver.update(updateUri, values, null, null)
            if (rowsUpdated <= 0) {
                return@withContext Result.failure(
                    IllegalStateException("CalendarProvider rejected update for ${calendar.displayName}"),
                )
            }

            if (!isCalendarSyncEnabled(calendar.id)) {
                return@withContext Result.failure(
                    IllegalStateException("Android CalendarProvider kept sync_events=0 for ${calendar.displayName}"),
                )
            }

            requestAccountCalendarSync(calendar)
            Result.success(Unit)
        } catch (e: SecurityException) {
            Log.w(TAG, "WRITE_CALENDAR denied when enabling sync for calendar ${calendar.id}", e)
            Result.failure(e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enable sync_events for calendar ${calendar.id}", e)
            Result.failure(e)
        }
    }

    private fun isCalendarSyncEnabled(calendarId: Long): Boolean {
        val uri = ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId)
        return context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Calendars.SYNC_EVENTS),
            null,
            null,
            null,
        )?.use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) == 1
        } ?: false
    }

    private fun requestAccountCalendarSync(calendar: PhoneCalendar) {
        if (calendar.accountName.isBlank() ||
            calendar.accountType.isBlank() ||
            calendar.accountType == CalendarContract.ACCOUNT_TYPE_LOCAL
        ) {
            return
        }
        runCatching {
            val account = Account(calendar.accountName, calendar.accountType)
            val extras = Bundle().apply {
                putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
            }
            ContentResolver.requestSync(account, CalendarContract.AUTHORITY, extras)
        }.onFailure { error ->
            Log.w(TAG, "Unable to request manual sync for ${calendar.accountName}", error)
        }
    }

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
            CalendarContract.Calendars.SYNC_EVENTS,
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
                val syncEventsIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.SYNC_EVENTS)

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
                        isSyncEnabledOnPhone = cursor.getInt(syncEventsIdx) == 1,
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

    /**
     * Queries all non-canceled expanded instances across all calendars within `[startMillis, endMillis]`.
     * Filtering by selected calendar IDs is performed in Kotlin by [com.onefishtwo.calendarfilter.shared.CalendarFilterEngine] so per-calendar
     * upcoming event counts can also be shown in Settings and SQLite `IN`-clause quirks are avoided.
     */
    suspend fun getAllEventInstancesInWindow(
        startMillis: Long,
        endMillis: Long,
        calendarsById: Map<Long, PhoneCalendar>,
    ): List<SyncedCalendarEvent> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyList()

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
            CalendarContract.Instances.STATUS,
        )

        val events = mutableListOf<SyncedCalendarEvent>()
        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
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
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.STATUS)

                while (cursor.moveToNext()) {
                    if (cursor.getInt(statusIdx) == CalendarContract.Events.STATUS_CANCELED) {
                        continue
                    }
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
        return@withContext events
    }

    /**
     * Counts non-deleted master rows in [CalendarContract.Events] per calendar ID so the UI can
     * distinguish "Android CalendarProvider has 0 events stored for this calendar" from
     * "events exist on the phone, just none inside the current sync window".
     */
    suspend fun getTotalStoredEventCountsByCalendar(): Map<Long, Int> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermission()) return@withContext emptyMap()

        val counts = mutableMapOf<Long, Int>()
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events.CALENDAR_ID),
                "${CalendarContract.Events.DELETED} = 0",
                null,
                null,
            )?.use { cursor ->
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.CALENDAR_ID)
                while (cursor.moveToNext()) {
                    val calId = cursor.getLong(calIdIdx)
                    counts[calId] = (counts[calId] ?: 0) + 1
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "READ_CALENDAR permission missing when counting raw events", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to count raw calendar events", e)
        }
        counts
    }

    companion object {
        private const val TAG = "PhoneCalendarRepo"
        private const val DEFAULT_COLOR = 0xFF1A73E8.toInt()
    }
}
