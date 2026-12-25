package com.smartwatch.calendarfilter.shared

import kotlinx.serialization.encodeToString

/**
 * Pure filtering, conflict-resolution, and payload-budgeting logic shared across modules.
 */
object CalendarFilterEngine {

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val MAX_DESCRIPTION_CHARS = 240

    /**
     * Filters [rawEvents] strictly to the calendars enabled in [config], removes already-ended
     * events and events outside `[nowEpochMillis, nowEpochMillis + syncWindowDays]`, sorts them
     * chronologically, and trims payload size if needed to stay under [maxPayloadBytes].
     */
    fun filterAndPrepareForWatch(
        rawEvents: List<SyncedCalendarEvent>,
        config: CalendarFilterConfig,
        nowEpochMillis: Long,
        maxPayloadBytes: Int = WearSyncContract.MAX_EVENTS_PAYLOAD_BYTES,
    ): List<SyncedCalendarEvent> {
        if (config.selectedCalendarIds.isEmpty()) return emptyList()

        val clampedWindowDays = config.syncWindowDays.coerceIn(1, 90)
        val windowEndMillis = nowEpochMillis + clampedWindowDays * MILLIS_PER_DAY

        val filtered = rawEvents
            .asSequence()
            .filter { it.calendarId in config.selectedCalendarIds }
            .filter { config.includeAllDayEvents || !it.allDay }
            .filter { event ->
                val effectiveEnd = maxOf(event.endEpochMillis, event.startEpochMillis)
                effectiveEnd >= nowEpochMillis && event.startEpochMillis <= windowEndMillis
            }
            .distinctBy { it.instanceKey }
            .sortedWith(
                compareBy<SyncedCalendarEvent>(
                    { it.startEpochMillis },
                    { !it.allDay },
                    { it.title.lowercase() },
                ),
            )
            .map { event ->
                val trimmedDesc = event.description.trim()
                event.copy(
                    title = event.title.trim().ifEmpty { "(No title)" },
                    location = event.location.trim(),
                    description = if (trimmedDesc.length > MAX_DESCRIPTION_CHARS) {
                        trimmedDesc.take(MAX_DESCRIPTION_CHARS - 1) + "…"
                    } else {
                        trimmedDesc
                    },
                )
            }
            .toList()

        return fitWithinPayloadBudget(filtered, maxPayloadBytes)
    }

    /**
     * Resolves bidirectional config updates between phone and watch using last-write-wins
     * semantics on [CalendarFilterConfig.updatedAtEpochMillis].
     */
    fun shouldApplyIncomingConfig(
        current: CalendarFilterConfig,
        incoming: CalendarFilterConfig,
    ): Boolean = incoming.updatedAtEpochMillis > current.updatedAtEpochMillis

    /**
     * Removes calendar IDs from [config] that no longer exist on the phone.
     */
    fun pruneMissingCalendars(
        config: CalendarFilterConfig,
        availableCalendars: List<PhoneCalendar>,
    ): CalendarFilterConfig {
        val availableIds = availableCalendars.map { it.id }.toSet()
        val pruned = config.selectedCalendarIds.intersect(availableIds)
        return if (pruned == config.selectedCalendarIds) {
            config
        } else {
            config.copy(selectedCalendarIds = pruned)
        }
    }

    /**
     * Picks the next ongoing or upcoming event for watch face complications or quick glance cards.
     */
    fun nextRelevantEvent(
        events: List<SyncedCalendarEvent>,
        nowEpochMillis: Long,
    ): SyncedCalendarEvent? = events
        .asSequence()
        .filter { maxOf(it.endEpochMillis, it.startEpochMillis) >= nowEpochMillis }
        .sortedBy { it.startEpochMillis }
        .firstOrNull()

    private fun fitWithinPayloadBudget(
        events: List<SyncedCalendarEvent>,
        maxPayloadBytes: Int,
    ): List<SyncedCalendarEvent> {
        if (events.isEmpty()) return events
        if (serializedSizeBytes(events) <= maxPayloadBytes) return events

        // First drop descriptions so as many upcoming events as possible fit on the watch.
        val compact = events.map { it.copy(description = "") }
        if (serializedSizeBytes(compact) <= maxPayloadBytes) return compact

        // Binary-search the maximum prefix of chronologically earliest events that fits.
        var low = 0
        var high = compact.size
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (serializedSizeBytes(compact.take(mid)) <= maxPayloadBytes) {
                low = mid
            } else {
                high = mid - 1
            }
        }
        return compact.take(low)
    }

    private fun serializedSizeBytes(events: List<SyncedCalendarEvent>): Int =
        WearSyncJson.json.encodeToString(events).toByteArray(Charsets.UTF_8).size
}
