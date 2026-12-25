package com.onefishtwo.calendarfilter.mobile.data

import android.content.Context
import android.util.Log
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.CalendarFilterEngine
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent

data class SyncExecutionResult(
    val calendars: List<PhoneCalendar>,
    val config: CalendarFilterConfig,
    val filteredEvents: List<SyncedCalendarEvent>,
    val syncedAtMillis: Long,
    val publishedToWearLayer: Boolean,
    val errorMessage: String? = null,
)

/**
 * Single source of truth coordinating phone calendar queries, filter persistence, and Wearable
 * Data Layer replication.
 */
class CalendarSyncCoordinator(
    private val calendarRepository: PhoneCalendarRepository,
    private val preferences: MobileFilterPreferences,
    private val publisher: WearDataPublisher,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) {

    constructor(context: Context) : this(
        calendarRepository = PhoneCalendarRepository(context.applicationContext),
        preferences = MobileFilterPreferences(context.applicationContext),
        publisher = WearDataPublisher(context.applicationContext),
    )

    suspend fun syncNow(): SyncExecutionResult {
        val now = clockMillis()
        if (!calendarRepository.hasCalendarPermission()) {
            val currentConfig = preferences.getConfig()
            return SyncExecutionResult(
                calendars = emptyList(),
                config = currentConfig,
                filteredEvents = emptyList(),
                syncedAtMillis = 0L,
                publishedToWearLayer = false,
                errorMessage = "Calendar permission not granted",
            )
        }

        val calendars = calendarRepository.getAllCalendars()
        val metadata = preferences.getSyncMetadata()
        var config = preferences.getConfig()

        // On first run after permission grant, default to the calendars currently visible on the phone
        // so the user starts with a sensible set they can immediately narrow down.
        if (!metadata.hasInitializedDefaults && calendars.isNotEmpty()) {
            val initialIds = calendars.filter { it.isVisibleOnPhone }.map { it.id }.toSet()
                .ifEmpty { calendars.map { it.id }.toSet() }
            config = config.copy(
                selectedCalendarIds = initialIds,
                updatedAtEpochMillis = now,
                updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
            )
            preferences.saveConfig(config, markDefaultsInitialized = true)
        } else {
            val pruned = CalendarFilterEngine.pruneMissingCalendars(config, calendars)
            if (pruned != config) {
                config = pruned.copy(
                    updatedAtEpochMillis = now,
                    updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
                )
                preferences.saveConfig(config, markDefaultsInitialized = true)
            }
        }

        val calendarsById = calendars.associateBy { it.id }
        val windowDays = config.syncWindowDays.coerceIn(1, 90)
        // Start slightly earlier than now so ongoing multi-hour or all-day events are included.
        val queryStart = now - ONE_DAY_MILLIS
        val queryEnd = now + (windowDays + 1L) * ONE_DAY_MILLIS

        val rawInstances = calendarRepository.getEventInstances(
            calendarIds = config.selectedCalendarIds,
            startMillis = queryStart,
            endMillis = queryEnd,
            calendarsById = calendarsById,
        )

        val filteredEvents = CalendarFilterEngine.filterAndPrepareForWatch(
            rawEvents = rawInstances,
            config = config,
            nowEpochMillis = now,
        )

        val publishResult = publisher.publishSnapshot(
            calendars = calendars,
            config = config,
            filteredEvents = filteredEvents,
            syncedAtMillis = now,
        )

        return if (publishResult.isSuccess) {
            preferences.recordSyncResult(now, filteredEvents.size)
            SyncExecutionResult(
                calendars = calendars,
                config = config,
                filteredEvents = filteredEvents,
                syncedAtMillis = now,
                publishedToWearLayer = true,
            )
        } else {
            val message = publishResult.exceptionOrNull()?.localizedMessage
                ?: "Wearable Data Layer unavailable"
            Log.w(TAG, "Failed to publish calendar snapshot to watch: $message")
            SyncExecutionResult(
                calendars = calendars,
                config = config,
                filteredEvents = filteredEvents,
                syncedAtMillis = metadata.lastSyncEpochMillis,
                publishedToWearLayer = false,
                errorMessage = message,
            )
        }
    }

    /**
     * Applies a filter config update sent from the Pixel Watch 4 Settings screen if it is newer
     * than the local phone config, then immediately re-syncs filtered events back to the watch.
     */
    suspend fun applyRemoteConfigFromWatch(incoming: CalendarFilterConfig): SyncExecutionResult {
        val current = preferences.getConfig()
        if (CalendarFilterEngine.shouldApplyIncomingConfig(current, incoming)) {
            preferences.saveConfig(incoming, markDefaultsInitialized = true)
        }
        return syncNow()
    }

    companion object {
        private const val TAG = "CalendarSyncCoord"
        private const val ONE_DAY_MILLIS = 86_400_000L
    }
}
