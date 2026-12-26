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
    val eventCountsByCalendarId: Map<Long, Int>,
    val totalStoredEventCountsByCalendarId: Map<Long, Int>,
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
                eventCountsByCalendarId = emptyMap(),
                totalStoredEventCountsByCalendarId = emptyMap(),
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
            val initialIds = calendars.filter { it.isVisibleOnPhone && it.isSyncEnabledOnPhone }
                .map { it.id }
                .toSet()
                .ifEmpty { calendars.filter { it.isVisibleOnPhone }.map { it.id }.toSet() }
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
        // Start slightly earlier than now so ongoing multi-hour and UTC all-day events are included.
        val queryStart = now - ONE_DAY_MILLIS
        val queryEnd = now + (windowDays + 2L) * ONE_DAY_MILLIS

        val allRawInstances = calendarRepository.getAllEventInstancesInWindow(
            startMillis = queryStart,
            endMillis = queryEnd,
            calendarsById = calendarsById,
        )
        val totalStoredEventCounts = calendarRepository.getTotalStoredEventCountsByCalendar()

        val allCalendarIds = calendars.map { it.id }.toSet()
        val allActiveInWindow = CalendarFilterEngine.filterAndPrepareForWatch(
            rawEvents = allRawInstances,
            config = config.copy(selectedCalendarIds = allCalendarIds),
            nowEpochMillis = now,
            maxPayloadBytes = Int.MAX_VALUE,
        )
        val eventCountsByCalendarId = allActiveInWindow.groupingBy { it.calendarId }.eachCount()

        val filteredEvents = CalendarFilterEngine.filterAndPrepareForWatch(
            rawEvents = allRawInstances,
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
                eventCountsByCalendarId = eventCountsByCalendarId,
                totalStoredEventCountsByCalendarId = totalStoredEventCounts,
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
                eventCountsByCalendarId = eventCountsByCalendarId,
                totalStoredEventCountsByCalendarId = totalStoredEventCounts,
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
        var resolvedIncoming = incoming
        if (calendarRepository.hasCalendarPermission()) {
            val calendarsById = calendarRepository.getAllCalendars().associateBy { it.id }
            val failedIds = mutableSetOf<Long>()
            val failedNames = mutableListOf<String>()
            for (calId in incoming.selectedCalendarIds) {
                val cal = calendarsById[calId] ?: continue
                if (!cal.isSyncEnabledOnPhone) {
                    val enabled = calendarRepository.enableCalendarSync(cal).isSuccess
                    if (!enabled) {
                        failedIds += calId
                        failedNames += cal.displayName
                    }
                }
            }
            if (failedIds.isNotEmpty()) {
                resolvedIncoming = incoming.copy(
                    selectedCalendarIds = incoming.selectedCalendarIds - failedIds,
                    updatedAtEpochMillis = maxOf(incoming.updatedAtEpochMillis + 1L, clockMillis()),
                    updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
                )
                val reason = if (!calendarRepository.hasWriteCalendarPermission()) {
                    "Couldn't enable ${failedNames.joinToString()}. Open Calendar: Watch Filter on your phone to allow calendar access."
                } else {
                    "Couldn't enable phone sync for ${failedNames.joinToString()}. Turned it back off."
                }
                publisher.sendErrorToWatch(reason)
            }
        }

        preferences.updateConfig(markDefaultsInitialized = true) { current ->
            if (CalendarFilterEngine.shouldApplyIncomingConfig(current, resolvedIncoming)) {
                resolvedIncoming
            } else {
                current
            }
        }
        return syncNow()
    }

    companion object {
        private const val TAG = "CalendarSyncCoord"
        private const val ONE_DAY_MILLIS = 86_400_000L
    }
}
