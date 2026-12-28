package com.onefishtwo.calendarfilter.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.navigation3.rememberSwipeDismissableSceneStrategy
import androidx.wear.compose.ui.tooling.preview.WearPreviewDevices
import androidx.wear.compose.ui.tooling.preview.WearPreviewFontScales
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.CalendarFilterEngine
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
object AgendaRoute : NavKey

@Serializable
object SettingsRoute : NavKey

@Serializable
data class EventDetailRoute(val instanceKey: String) : NavKey

@Composable
fun WearCalendarFilterApp(
    uiState: WearUiState,
    onRequestSync: () -> Unit,
    onToggleCalendar: (Long, Boolean) -> Unit,
    onCycleSyncWindow: () -> Unit,
    onToggleIncludeAllDay: (Boolean) -> Unit,
    onDismissAlert: () -> Unit = {},
) {
    val backStack = rememberNavBackStack(AgendaRoute)

    // Single outer AppScaffold across the entire Wear OS app.
    AppScaffold {
        AlertDialog(
            visible = uiState.alertMessage != null,
            onDismissRequest = onDismissAlert,
            title = { Text("Calendar Sync") },
            text = { Text(uiState.alertMessage.orEmpty()) },
            edgeButton = {
                AlertDialogDefaults.EdgeButton(onClick = onDismissAlert) {
                    Text("OK")
                }
            },
        )

        NavDisplay(
            backStack = backStack,
            sceneStrategies = listOf(rememberSwipeDismissableSceneStrategy()),
            entryProvider = entryProvider {
                entry<AgendaRoute> {
                    WearAgendaScreen(
                        uiState = uiState,
                        onOpenSettings = { backStack.add(SettingsRoute) },
                        onOpenEvent = { key -> backStack.add(EventDetailRoute(key)) },
                        onRequestSync = onRequestSync,
                    )
                }

                entry<SettingsRoute> {
                    WearCalendarSettingsScreen(
                        uiState = uiState,
                        onToggleCalendar = onToggleCalendar,
                        onCycleSyncWindow = onCycleSyncWindow,
                        onToggleIncludeAllDay = onToggleIncludeAllDay,
                        onRequestSync = onRequestSync,
                    )
                }

                entry<EventDetailRoute> { route ->
                    val event = uiState.events.find { it.instanceKey == route.instanceKey }
                    WearEventDetailScreen(event = event)
                }
            },
        )
    }
}

@Composable
private fun WearAgendaScreen(
    uiState: WearUiState,
    onOpenSettings: () -> Unit,
    onOpenEvent: (String) -> Unit,
    onRequestSync: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val zoneId = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zoneId) }

    val groupedEvents = remember(uiState.events, zoneId) {
        uiState.events.groupBy { event ->
            CalendarFilterEngine.eventStartLocalDate(event, zoneId)
        }
    }

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = onOpenSettings,
                modifier = Modifier.scrollable(
                    listState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Text("Calendars")
                }
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "agenda_header") {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(
                            ListHeaderDefaults.minimumTopListContentPadding,
                            ListHeaderDefaults.minimumBottomListContentPadding,
                        ),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text("Filtered Agenda")
                }
            }

            item(key = "sync_action") {
                val summary = if (uiState.calendars.isEmpty()) {
                    if (uiState.isPhoneConnected) "Tap to fetch from phone" else "Open app on phone"
                } else {
                    "${uiState.selectedCalendarCount}/${uiState.calendars.size} calendars • ${uiState.config.syncWindowDays}d"
                }
                FilledTonalButton(
                    onClick = onRequestSync,
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Sync now",
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                    },
                    label = {
                        Text(
                            text = if (uiState.isSyncRequested) "Refreshing..." else "Refresh",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = summary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            if (uiState.calendars.isEmpty()) {
                item(key = "no_phone_data") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text(
                            text = "Connect your phone",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Open Calendar: Watch Filter on your Android phone and grant calendar permission to view filtered calendars here.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else if (uiState.selectedCalendarCount == 0) {
                item(key = "no_selected_calendars") {
                    Card(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text(
                            text = "No calendars enabled",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Tap Calendars below to choose which phone calendars appear in this watch app.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else if (uiState.events.isEmpty()) {
                item(key = "no_events") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text(
                            text = "All clear",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "No events in the next ${uiState.config.syncWindowDays} days from your selected calendars.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                groupedEvents.forEach { [date, dayEvents] ->
                    item(key = "day_$date") {
                        ListSubHeader(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(
                                    ListHeaderDefaults.minimumTopListContentPadding,
                                    ListHeaderDefaults.minimumBottomListContentPadding,
                                ),
                            contentColor = MaterialTheme.colorScheme.primaryDim,
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text(formatWearDayHeader(date, today))
                        }
                    }

                    items(dayEvents, key = { it.instanceKey }) { event ->
                        val timeRange = remember(event, zoneId) {
                            formatWearTimeRange(event, zoneId)
                        }
                        val cardColors = CardDefaults.cardColors()
                        TitleCard(
                            onClick = { onOpenEvent(event.instanceKey) },
                            colors = cardColors.copy(subtitleColor = cardColors.titleColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                            time = {
                                Text(
                                    text = timeRange,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color(event.calendarColorInt)),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = event.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            subtitle = {
                                val detail = event.location.ifBlank {
                                    event.description
                                }
                                Text(
                                    text = detail,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WearCalendarSettingsScreen(
    uiState: WearUiState,
    onToggleCalendar: (Long, Boolean) -> Unit,
    onCycleSyncWindow: () -> Unit,
    onToggleIncludeAllDay: (Boolean) -> Unit,
    onRequestSync: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val groupedCalendars = remember(uiState.calendars) {
        uiState.calendars.groupBy { it.accountName }
    }

    ScreenScaffold(
        scrollState = listState,
        edgeButton = {
            EdgeButton(
                onClick = onRequestSync,
                modifier = Modifier.scrollable(
                    listState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Text(if (uiState.isSyncRequested) "Refreshing..." else "Refresh")
            }
        },
    ) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "settings_header") {
                ListHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(
                            ListHeaderDefaults.minimumTopListContentPadding,
                            ListHeaderDefaults.minimumBottomListContentPadding,
                        ),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text("Calendars to Show")
                }
            }

            if (uiState.calendars.isEmpty()) {
                item(key = "settings_empty") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text(
                            text = "No phone calendars yet",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Open the phone companion app once to send your calendar list to Pixel Watch 4.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                groupedCalendars.forEach { [accountName, calendars] ->
                    item(key = "acct_$accountName") {
                        ListSubHeader(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(
                                    ListHeaderDefaults.minimumTopListContentPadding,
                                    ListHeaderDefaults.minimumBottomListContentPadding,
                                ),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text(
                                text = accountName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    items(calendars, key = { "cal_${it.id}" }) { calendar ->
                        val isEnabled = calendar.id in uiState.config.selectedCalendarIds
                        SwitchButton(
                            checked = isEnabled,
                            onCheckedChange = { checked -> onToggleCalendar(calendar.id, checked) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                            icon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(calendar.colorInt)),
                                )
                            },
                            label = {
                                Text(
                                    text = calendar.displayName,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            secondaryLabel = when {
                                !calendar.isSyncEnabledOnPhone -> {
                                    {
                                        Text(
                                            text = "Enables on phone",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                calendar.isPrimary -> {
                                    {
                                        Text(
                                            text = "Primary",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                else -> null
                            },
                        )
                    }
                }
            }

            item(key = "options_subheader") {
                ListSubHeader(
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(
                            ListHeaderDefaults.minimumTopListContentPadding,
                            ListHeaderDefaults.minimumBottomListContentPadding,
                        ),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text("View Options")
                }
            }

            item(key = "sync_window_btn") {
                FilledTonalButton(
                    onClick = onCycleSyncWindow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                    },
                    label = { Text("Event Window") },
                    secondaryLabel = { Text("Next ${uiState.config.syncWindowDays} days (tap to cycle)") },
                )
            }

            item(key = "all_day_switch") {
                SwitchButton(
                    checked = uiState.config.includeAllDayEvents,
                    onCheckedChange = onToggleIncludeAllDay,
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec)
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    transformation = SurfaceTransformation(transformationSpec),
                    label = { Text("Show all-day events") },
                    secondaryLabel = { Text("Agenda only (not complication)") },
                )
            }
        }
    }
}

@Composable
private fun WearEventDetailScreen(
    event: SyncedCalendarEvent?,
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val zoneId = remember { ZoneId.systemDefault() }

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (event == null) {
                item(key = "missing_event") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text("Event no longer synced")
                    }
                }
            } else {
                item(key = "detail_header") {
                    ListHeader(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(
                                ListHeaderDefaults.minimumTopListContentPadding,
                                ListHeaderDefaults.minimumBottomListContentPadding,
                            ),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Text(event.title)
                    }
                }

                val calendarColor = Color(event.calendarColorInt)
                item(key = "detail_time") {
                    val dateLabel = remember(event, zoneId) {
                        CalendarFilterEngine.eventStartLocalDate(event, zoneId)
                            .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
                    }
                    val timeLabel = remember(event, zoneId) {
                        formatWearTimeRange(event, zoneId)
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                                tint = calendarColor,
                            )
                            Text("$dateLabel\n$timeLabel", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (event.location.isNotBlank()) {
                    item(key = "detail_location") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.IconSize),
                                    tint = calendarColor,
                                )
                                Text(event.location, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                if (event.description.isNotBlank()) {
                    item(key = "detail_description") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                            transformation = SurfaceTransformation(transformationSpec),
                        ) {
                            Text(event.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                item(key = "detail_calendar") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(CardDefaults.minimumVerticalListContentPadding),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                                tint = calendarColor,
                            )
                            Text(event.calendarDisplayName,
                                color = calendarColor,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatWearDayHeader(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
}

private fun formatWearTimeRange(event: SyncedCalendarEvent, zoneId: ZoneId): String {
    if (event.allDay) return "All day"
    val fmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    val start = Instant.ofEpochMilli(event.startEpochMillis).atZone(zoneId).format(fmt)
    val end = Instant.ofEpochMilli(event.endEpochMillis).atZone(zoneId).format(fmt)
    return "$start – $end"
}

private fun sampleWearUiState(): WearUiState {
    val now = System.currentTimeMillis()
    val hour = 3_600_000L
    return WearUiState(
        calendars = listOf(
            PhoneCalendar(1L, "Work", "alex@company.com", "com.google", 0xFF1A73E8.toInt(), isPrimary = true),
            PhoneCalendar(2L, "Personal", "alex@gmail.com", "com.google", 0xFF0F9D58.toInt(), isPrimary = true),
            PhoneCalendar(3L, "Holidays", "alex@gmail.com", "com.google", 0xFFDB4437.toInt()),
        ),
        events = listOf(
            SyncedCalendarEvent(
                eventId = 101L,
                calendarId = 1L,
                calendarDisplayName = "Work",
                calendarColorInt = 0xFF1A73E8.toInt(),
                title = "Design Review",
                location = "Room 4B",
                startEpochMillis = now + hour,
                endEpochMillis = now + 2 * hour,
            ),
            SyncedCalendarEvent(
                eventId = 102L,
                calendarId = 2L,
                calendarDisplayName = "Personal",
                calendarColorInt = 0xFF0F9D58.toInt(),
                title = "Evening Run",
                startEpochMillis = now + 5 * hour,
                endEpochMillis = now + 6 * hour,
            ),
        ),
        config = CalendarFilterConfig(selectedCalendarIds = setOf(1L, 2L), syncWindowDays = 14),
        isPhoneConnected = true,
    )
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun WearAgendaPreview() {
    WearCalendarFilterTheme {
        AppScaffold {
            WearAgendaScreen(
                uiState = sampleWearUiState(),
                onOpenSettings = {},
                onOpenEvent = {},
                onRequestSync = {},
            )
        }
    }
}

@WearPreviewDevices
@WearPreviewFontScales
@Composable
private fun WearSettingsPreview() {
    WearCalendarFilterTheme {
        AppScaffold {
            WearCalendarSettingsScreen(
                uiState = sampleWearUiState(),
                onToggleCalendar = { _, _ -> },
                onCycleSyncWindow = {},
                onToggleIncludeAllDay = {},
                onRequestSync = {},
            )
        }
    }
}
