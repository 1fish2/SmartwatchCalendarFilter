package com.onefishtwo.calendarfilter.shared

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Pure filtering, conflict-resolution, and payload-budgeting logic shared across modules.
 */
object CalendarFilterEngine {

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val MAX_DESCRIPTION_CHARS = 240

    /**
     * Resolves the calendar date for display/grouping. Android's [CalendarContract.Instances]
     * stores [SyncedCalendarEvent.allDay] timestamps at UTC midnight, so all-day events must be
     * interpreted in [ZoneOffset.UTC] to avoid shifting backward by a day in negative-offset zones.
     */
    fun eventStartLocalDate(
        event: SyncedCalendarEvent,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LocalDate = Instant.ofEpochMilli(event.startEpochMillis)
        .atZone(if (event.allDay) ZoneOffset.UTC else zoneId)
        .toLocalDate()

    /**
     * Computes the exclusive end [LocalDate] of an all-day event in UTC, guaranteed to be at least
     * one day after its start date.
     */
    fun allDayEndLocalDateExclusive(event: SyncedCalendarEvent): LocalDate {
        val startDate = Instant.ofEpochMilli(event.startEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val endDate = Instant.ofEpochMilli(event.endEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        return if (endDate.isAfter(startDate)) endDate else startDate.plusDays(1)
    }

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
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<SyncedCalendarEvent> {
        if (config.selectedCalendarIds.isEmpty()) return emptyList()

        val clampedWindowDays = config.syncWindowDays.coerceIn(1, 90)
        val windowEndMillis = nowEpochMillis + clampedWindowDays * MILLIS_PER_DAY
        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
        val windowEndDate = today.plusDays(clampedWindowDays.toLong())

        val filtered = rawEvents
            .asSequence()
            .filter { it.calendarId in config.selectedCalendarIds }
            .filter { config.includeAllDayEvents || !it.allDay }
            .filter { event ->
                if (event.allDay) {
                    val startDate = eventStartLocalDate(event, zoneId)
                    val endDateExclusive = allDayEndLocalDateExclusive(event)
                    endDateExclusive.isAfter(today) && !startDate.isAfter(windowEndDate)
                } else {
                    val effectiveEnd = maxOf(event.endEpochMillis, event.startEpochMillis)
                    effectiveEnd >= nowEpochMillis && event.startEpochMillis <= windowEndMillis
                }
            }
            .distinctBy { it.instanceKey }
            .sortedWith(
                compareBy<SyncedCalendarEvent>(
                    { sortKeyEpochMillis(it, zoneId) },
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
     * Picks the next ongoing or upcoming timed event for the watch face complication.
     * All-day events are excluded from the watch complication so it always highlights timed events.
     */
    fun nextRelevantEvent(
        events: List<SyncedCalendarEvent>,
        nowEpochMillis: Long,
        @Suppress("UNUSED_PARAMETER") zoneId: ZoneId = ZoneId.systemDefault(),
    ): SyncedCalendarEvent? = events
        .asSequence()
        .filter { !it.allDay }
        .filter { maxOf(it.endEpochMillis, it.startEpochMillis) >= nowEpochMillis }
        .minWithOrNull(
            compareBy<SyncedCalendarEvent>(
                { it.startEpochMillis },
                { it.title.lowercase() },
            ),
        )

    private fun sortKeyEpochMillis(event: SyncedCalendarEvent, zoneId: ZoneId): Long =
        if (event.allDay) {
            eventStartLocalDate(event, zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli()
        } else {
            event.startEpochMillis
        }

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
