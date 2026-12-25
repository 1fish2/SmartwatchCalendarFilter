package com.onefishtwo.calendarfilter.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
