package com.onefishtwo.calendarfilter.shared

import kotlinx.serialization.Serializable

/**
 * Metadata for a single calendar discovered on the companion Android phone via [android.provider.CalendarContract.Calendars].
 */
@Serializable
data class PhoneCalendar(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val colorInt: Int,
    val isPrimary: Boolean = false,
    val isVisibleOnPhone: Boolean = true,
    val isSyncEnabledOnPhone: Boolean = true,
)

/**
 * An expanded calendar occurrence (from [android.provider.CalendarContract.Instances]) belonging to one of the
 * user-selected calendars and synced to the Pixel Watch.
 */
@Serializable
data class SyncedCalendarEvent(
    val eventId: Long,
    val calendarId: Long,
    val calendarDisplayName: String,
    val calendarColorInt: Int,
    val title: String,
    val location: String = "",
    val description: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val allDay: Boolean = false,
) {
    /** Stable key distinguishing recurring instances of the same underlying event. */
    val instanceKey: String
        get() = "${calendarId}_${eventId}_${startEpochMillis}"
}

/**
 * User-configured calendar filter settings shared bidirectionally between phone and watch.
 */
@Serializable
data class CalendarFilterConfig(
    val selectedCalendarIds: Set<Long> = emptySet(),
    val syncWindowDays: Int = DEFAULT_SYNC_WINDOW_DAYS,
    val includeAllDayEvents: Boolean = true,
    val updatedAtEpochMillis: Long = 0L,
    val updatedBySource: String = SOURCE_UNKNOWN,
) {
    companion object {
        const val DEFAULT_SYNC_WINDOW_DAYS = 14
        val SUPPORTED_SYNC_WINDOWS = listOf(7, 14, 30)

        const val SOURCE_PHONE = "phone"
        const val SOURCE_WATCH = "watch"
        const val SOURCE_UNKNOWN = "unknown"
    }
}

/**
 * Complete snapshot persisted locally on the watch so offline display remains instant.
 */
@Serializable
data class WatchSyncSnapshot(
    val calendars: List<PhoneCalendar> = emptyList(),
    val events: List<SyncedCalendarEvent> = emptyList(),
    val config: CalendarFilterConfig = CalendarFilterConfig(),
    val syncedAtEpochMillis: Long = 0L,
)
