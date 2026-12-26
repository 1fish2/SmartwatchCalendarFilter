package com.onefishtwo.calendarfilter.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class CalendarFilterEngineTest {

    private val baseNow = 1_700_000_000_000L
    private val oneHour = 3_600_000L
    private val oneDay = 86_400_000L

    private fun sampleEvent(
        eventId: Long,
        calendarId: Long,
        title: String = "Event $eventId",
        startOffsetMillis: Long = oneHour,
        durationMillis: Long = oneHour,
        allDay: Boolean = false,
        description: String = "",
    ) = SyncedCalendarEvent(
        eventId = eventId,
        calendarId = calendarId,
        calendarDisplayName = "Calendar $calendarId",
        calendarColorInt = 0xFF4285F4.toInt(),
        title = title,
        startEpochMillis = baseNow + startOffsetMillis,
        endEpochMillis = baseNow + startOffsetMillis + durationMillis,
        allDay = allDay,
        description = description,
    )

    @Test
    fun filtersStrictlyToSelectedCalendars() {
        val events = listOf(
            sampleEvent(1, calendarId = 10L, title = "Work Standup"),
            sampleEvent(2, calendarId = 20L, title = "Personal Dentist"),
            sampleEvent(3, calendarId = 30L, title = "Holidays"),
        )
        val config = CalendarFilterConfig(selectedCalendarIds = setOf(10L, 30L))

        val result = CalendarFilterEngine.filterAndPrepareForWatch(events, config, baseNow)

        // Both events share the same start time, so alphabetical title tie-breaking orders Holidays before Work Standup.
        assertEquals(listOf(3L, 1L), result.map { it.eventId })
    }

    @Test
    fun excludesAllDayEventsWhenConfigured() {
        val events = listOf(
            sampleEvent(1, calendarId = 10L, title = "All Day Offsite", allDay = true),
            sampleEvent(2, calendarId = 10L, title = "1:1 Sync", allDay = false),
        )
        val config = CalendarFilterConfig(
            selectedCalendarIds = setOf(10L),
            includeAllDayEvents = false,
        )

        val result = CalendarFilterEngine.filterAndPrepareForWatch(events, config, baseNow)

        assertEquals(listOf(2L), result.map { it.eventId })
    }

    @Test
    fun excludesPastAndOutOfWindowEventsButKeepsOngoing() {
        val events = listOf(
            sampleEvent(1, 10L, startOffsetMillis = -3 * oneHour, durationMillis = oneHour), // ended
            sampleEvent(2, 10L, startOffsetMillis = -oneHour / 2, durationMillis = oneHour), // ongoing
            sampleEvent(3, 10L, startOffsetMillis = 5 * oneDay, durationMillis = oneHour), // inside 7d window
            sampleEvent(4, 10L, startOffsetMillis = 10 * oneDay, durationMillis = oneHour), // outside 7d window
        )
        val config = CalendarFilterConfig(selectedCalendarIds = setOf(10L), syncWindowDays = 7)

        val result = CalendarFilterEngine.filterAndPrepareForWatch(events, config, baseNow)

        assertEquals(listOf(2L, 3L), result.map { it.eventId })
    }

    @Test
    fun allDayUtcEventStaysOnCorrectLocalDateInNegativeTimezone() {
        val pacific = ZoneId.of("America/Los_Angeles")
        // Dec 25, 2026 at 6:00 PM PST (already Dec 26 02:00 UTC)
        val nowEveningPst = ZonedDateTime.of(2026, 12, 25, 18, 0, 0, 0, pacific).toInstant().toEpochMilli()
        val dec25UtcStart = LocalDate.of(2026, 12, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dec26UtcEnd = LocalDate.of(2026, 12, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        val christmasAllDay = SyncedCalendarEvent(
            eventId = 99L,
            calendarId = 20L,
            calendarDisplayName = "Holidays",
            calendarColorInt = 0xFF0F9D58.toInt(),
            title = "Christmas Day",
            startEpochMillis = dec25UtcStart,
            endEpochMillis = dec26UtcEnd,
            allDay = true,
        )

        val filtered = CalendarFilterEngine.filterAndPrepareForWatch(
            rawEvents = listOf(christmasAllDay),
            config = CalendarFilterConfig(selectedCalendarIds = setOf(20L), syncWindowDays = 14),
            nowEpochMillis = nowEveningPst,
            zoneId = pacific,
        )

        assertEquals(1, filtered.size)
        assertEquals(LocalDate.of(2026, 12, 25), CalendarFilterEngine.eventStartLocalDate(filtered.first(), pacific))
    }

    @Test
    fun nextRelevantEventExcludesAllDayEvents() {
        val pacific = ZoneId.of("America/Los_Angeles")
        val nowMorningPst = ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, pacific).toInstant().toEpochMilli()
        val dec25UtcStart = LocalDate.of(2026, 12, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dec26UtcEnd = LocalDate.of(2026, 12, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dinnerStart = ZonedDateTime.of(2026, 12, 25, 17, 0, 0, 0, pacific).toInstant().toEpochMilli()
        val dinnerEnd = ZonedDateTime.of(2026, 12, 25, 19, 0, 0, 0, pacific).toInstant().toEpochMilli()

        val allDayCal1 = SyncedCalendarEvent(
            eventId = 1L,
            calendarId = 1L,
            calendarDisplayName = "Holidays",
            calendarColorInt = 0xFF0F9D58.toInt(),
            title = "Holiday",
            startEpochMillis = dec25UtcStart,
            endEpochMillis = dec26UtcEnd,
            allDay = true,
        )
        val timedCal2 = SyncedCalendarEvent(
            eventId = 2L,
            calendarId = 2L,
            calendarDisplayName = "Family",
            calendarColorInt = 0xFF1A73E8.toInt(),
            title = "Family Dinner",
            startEpochMillis = dinnerStart,
            endEpochMillis = dinnerEnd,
            allDay = false,
        )

        assertNull(
            CalendarFilterEngine.nextRelevantEvent(
                events = listOf(allDayCal1),
                nowEpochMillis = nowMorningPst,
                zoneId = pacific,
            ),
        )

        val picked = CalendarFilterEngine.nextRelevantEvent(
            events = listOf(allDayCal1, timedCal2),
            nowEpochMillis = nowMorningPst,
            zoneId = pacific,
        )

        assertEquals(2L, picked?.eventId)
    }

    @Test
    fun enforcesPayloadByteBudgetByDroppingDescriptionsFirstThenTruncating() {
        val manyEvents = (1L..50L).map { idx ->
            sampleEvent(
                eventId = idx,
                calendarId = 10L,
                title = "Meeting #$idx",
                startOffsetMillis = idx * oneHour,
                description = "A".repeat(200),
            )
        }
        val config = CalendarFilterConfig(selectedCalendarIds = setOf(10L), syncWindowDays = 30)

        val budgeted = CalendarFilterEngine.filterAndPrepareForWatch(
            rawEvents = manyEvents,
            config = config,
            nowEpochMillis = baseNow,
            maxPayloadBytes = 4_000,
        )

        val bytes = WearSyncJson.json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(SyncedCalendarEvent.serializer()),
            budgeted,
        ).toByteArray(Charsets.UTF_8).size
        assertTrue("Expected payload <= 4000 bytes, got $bytes", bytes <= 4_000)
        assertTrue("Expected at least some earliest events to fit", budgeted.isNotEmpty())
        assertEquals(1L, budgeted.first().eventId)
    }

    @Test
    fun lastWriteWinsConflictResolution() {
        val current = CalendarFilterConfig(selectedCalendarIds = setOf(1L), updatedAtEpochMillis = 500L)
        val older = CalendarFilterConfig(selectedCalendarIds = setOf(2L), updatedAtEpochMillis = 400L)
        val newer = CalendarFilterConfig(selectedCalendarIds = setOf(2L), updatedAtEpochMillis = 600L)

        assertFalse(CalendarFilterEngine.shouldApplyIncomingConfig(current, older))
        assertTrue(CalendarFilterEngine.shouldApplyIncomingConfig(current, newer))
    }

    @Test
    fun nextRelevantEventReturnsEarliestNonEnded() {
        val events = listOf(
            sampleEvent(1, 10L, startOffsetMillis = -2 * oneHour, durationMillis = oneHour),
            sampleEvent(2, 10L, startOffsetMillis = 2 * oneHour, durationMillis = oneHour),
            sampleEvent(3, 10L, startOffsetMillis = oneHour, durationMillis = oneHour),
        )

        assertEquals(3L, CalendarFilterEngine.nextRelevantEvent(events, baseNow)?.eventId)
        assertNull(CalendarFilterEngine.nextRelevantEvent(emptyList(), baseNow))
    }
}
