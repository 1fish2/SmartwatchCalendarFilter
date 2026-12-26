package com.onefishtwo.calendarfilter.mobile.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.onefishtwo.calendarfilter.mobile.data.ConnectedWatchNode
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarFilterApp(
    uiState: MobileUiState,
    onRequestPermission: () -> Unit,
    onToggleCalendar: (Long, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onSelectSyncWindow: (Int) -> Unit,
    onToggleIncludeAllDay: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onClearStatusMessage: () -> Unit,
    onDismissAlert: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    if (uiState.alertMessage != null) {
        AlertDialog(
            onDismissRequest = onDismissAlert,
            title = { Text("Calendar Could Not Be Enabled") },
            text = { Text(uiState.alertMessage) },
            confirmButton = {
                TextButton(onClick = onDismissAlert) {
                    Text("OK")
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (selectedTab == 0) "Calendar Filter Settings" else "Watch Agenda Preview",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Filters the Wear companion app & complication",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (uiState.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.5.dp,
                        )
                    } else if (uiState.hasCalendarPermission) {
                        IconButton(onClick = onSyncNow) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh watch agenda",
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = "Settings") },
                    label = { Text("Calendars") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Event, contentDescription = "Watch Preview") },
                    label = { Text("Preview (${uiState.filteredEvents.size})") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        val listPadding = PaddingValues(
            start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
            end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
            top = innerPadding.calculateTopPadding() + 12.dp,
            bottom = innerPadding.calculateBottomPadding() + 24.dp,
        )

        if (!uiState.hasCalendarPermission) {
            PermissionRequiredContent(
                contentPadding = listPadding,
                innerPadding = innerPadding,
                onRequestPermission = onRequestPermission,
            )
        } else if (selectedTab == 0) {
            CalendarSettingsTab(
                uiState = uiState,
                innerPadding = innerPadding,
                contentPadding = listPadding,
                onToggleCalendar = onToggleCalendar,
                onSelectAll = onSelectAll,
                onClearAll = onClearAll,
                onSelectSyncWindow = onSelectSyncWindow,
                onToggleIncludeAllDay = onToggleIncludeAllDay,
                onSyncNow = onSyncNow,
            )
        } else {
            WatchPreviewTab(
                events = uiState.filteredEvents,
                syncWindowDays = uiState.config.syncWindowDays,
                selectedCalendarCount = uiState.selectedCount,
                unsyncedSelectedCalendars = uiState.selectedUnsyncedCalendars,
                innerPadding = innerPadding,
                contentPadding = listPadding,
            )
        }
    }
}

@Composable
private fun PermissionRequiredContent(
    contentPadding: PaddingValues,
    innerPadding: PaddingValues,
    onRequestPermission: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(innerPadding),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Allow Calendar Access",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Calendar: Watch Filter reads your phone's calendars locally so you can choose which calendars appear in its Wear companion app and watch complication.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Button(onClick = onRequestPermission) {
                        Text("Grant Calendar Permission")
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarSettingsTab(
    uiState: MobileUiState,
    innerPadding: PaddingValues,
    contentPadding: PaddingValues,
    onToggleCalendar: (Long, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onSelectSyncWindow: (Int) -> Unit,
    onToggleIncludeAllDay: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(innerPadding),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "watch_status") {
            WatchStatusCard(
                connectedWatches = uiState.connectedWatches,
                selectedCount = uiState.selectedCount,
                totalCalendars = uiState.calendars.size,
                syncedEventCount = uiState.filteredEvents.size,
                lastSyncEpochMillis = uiState.lastSyncEpochMillis,
                isSyncing = uiState.isSyncing,
                onSyncNow = onSyncNow,
            )
        }

        item(key = "sync_options") {
            SyncOptionsCard(
                syncWindowDays = uiState.config.syncWindowDays,
                includeAllDayEvents = uiState.config.includeAllDayEvents,
                onSelectSyncWindow = onSelectSyncWindow,
                onToggleIncludeAllDay = onToggleIncludeAllDay,
                onSelectAll = onSelectAll,
                onClearAll = onClearAll,
            )
        }

        if (uiState.calendars.isEmpty()) {
            item(key = "empty_calendars") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "No calendars found on this phone",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Add a Google or calendar account in Android Settings, then tap Sync Now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            uiState.calendarsByAccount.forEach { (accountName, accountCalendars) ->
                item(key = "account_header_$accountName") {
                    Text(
                        text = accountName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                    )
                }

                item(key = "account_group_$accountName") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            accountCalendars.forEachIndexed { index, calendar ->
                                val isSelected = calendar.id in uiState.config.selectedCalendarIds
                                CalendarToggleRow(
                                    calendar = calendar,
                                    upcomingEventCount = uiState.eventCountsByCalendarId[calendar.id] ?: 0,
                                    totalStoredEventCount = uiState.totalStoredEventCountsByCalendarId[calendar.id] ?: 0,
                                    syncWindowDays = uiState.config.syncWindowDays,
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        onToggleCalendar(calendar.id, checked)
                                    },
                                )
                                if (index < accountCalendars.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchStatusCard(
    connectedWatches: List<ConnectedWatchNode>,
    selectedCount: Int,
    totalCalendars: Int,
    syncedEventCount: Int,
    lastSyncEpochMillis: Long,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
) {
    val primaryWatch = connectedWatches.firstOrNull { it.hasCalendarFilterApp }
        ?: connectedWatches.firstOrNull()

    val statusTitle = when {
        primaryWatch != null && primaryWatch.hasCalendarFilterApp ->
            "Connected to ${primaryWatch.displayName}"
        primaryWatch != null ->
            "${primaryWatch.displayName} connected (install watch app)"
        else ->
            "No watch connected right now"
    }

    val lastSyncLabel = if (lastSyncEpochMillis > 0L) {
        "Updated ${
            DateUtils.getRelativeTimeSpanString(
                lastSyncEpochMillis,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            )
        }"
    } else {
        "Not updated yet"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (primaryWatch != null) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Watch,
                    contentDescription = null,
                    tint = if (primaryWatch != null) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "$selectedCount of $totalCalendars calendars shown • $syncedEventCount events • $lastSyncLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (primaryWatch == null) {
                Text(
                    text = "Filter changes apply to the Wear companion app & complication when your watch reconnects.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onSyncNow,
                enabled = !isSyncing,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(if (isSyncing) "Refreshing..." else "Refresh Watch")
            }
        }
    }
}

@Composable
private fun SyncOptionsCard(
    syncWindowDays: Int,
    includeAllDayEvents: Boolean,
    onSelectSyncWindow: (Int) -> Unit,
    onToggleIncludeAllDay: (Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Event Window",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                CalendarFilterConfig.SUPPORTED_SYNC_WINDOWS.forEach { days ->
                    FilterChip(
                        selected = syncWindowDays == days,
                        onClick = { onSelectSyncWindow(days) },
                        label = { Text("$days days") },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Show all-day events",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Show birthdays, holidays, and full-day events in the watch agenda (excluded from watch complication)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = includeAllDayEvents,
                    onCheckedChange = onToggleIncludeAllDay,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSelectAll,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Select All")
                }
                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Clear All")
                }
            }
        }
    }
}

@Composable
private fun CalendarToggleRow(
    calendar: PhoneCalendar,
    upcomingEventCount: Int,
    totalStoredEventCount: Int,
    syncWindowDays: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val providerSyncWarning = !calendar.isSyncEnabledOnPhone && upcomingEventCount == 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(Color(calendar.colorInt)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = calendar.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildList {
                if (calendar.isPrimary) add("Primary")
                add(
                    if (upcomingEventCount == 1) "1 event in ${syncWindowDays}d"
                    else "$upcomingEventCount events in ${syncWindowDays}d",
                )
                if (providerSyncWarning) {
                    if (totalStoredEventCount == 0) {
                        add("Android provider sync_events=0 (0 stored, ID ${calendar.id})")
                    } else {
                        add("Android provider sync_events=0 ($totalStoredEventCount stored, ID ${calendar.id})")
                    }
                }
            }.joinToString(" • ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (providerSyncWarning) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun WatchPreviewTab(
    events: List<SyncedCalendarEvent>,
    syncWindowDays: Int,
    selectedCalendarCount: Int,
    unsyncedSelectedCalendars: List<PhoneCalendar>,
    innerPadding: PaddingValues,
    contentPadding: PaddingValues,
) {
    val zoneId = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zoneId) }
    val groupedByDate = remember(events, zoneId) {
        events.groupBy { event ->
            com.onefishtwo.calendarfilter.shared.CalendarFilterEngine.eventStartLocalDate(event, zoneId)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(innerPadding),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (unsyncedSelectedCalendars.isNotEmpty()) {
            item(key = "unsynced_warning") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Android CalendarProvider reports sync_events=0",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "${unsyncedSelectedCalendars.joinToString { "${it.displayName} (ID ${it.id})" }} has sync_events=0 in Android's CalendarProvider (even if it appears enabled inside Google Calendar), so Android exposes 0 upcoming instances to other apps. Try toggling Sync OFF then back ON for that calendar in Google Calendar → Settings (or toggle Account Sync for Calendar in Android Settings), then tap Refresh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
        if (events.isEmpty()) {
            item(key = "empty_preview") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (selectedCalendarCount == 0) {
                                "No calendars selected"
                            } else {
                                "No upcoming events in the next $syncWindowDays days"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (selectedCalendarCount == 0) {
                                "Enable one or more calendars on the Calendars tab (or in the Wear companion app)."
                            } else {
                                "Only events from your $selectedCalendarCount selected calendar(s) appear in the Wear companion app."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            groupedByDate.forEach { (date, dayEvents) ->
                item(key = "day_header_$date") {
                    Text(
                        text = formatDayHeader(date, today),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(dayEvents, key = { it.instanceKey }) { event ->
                    PreviewEventCard(event = event, zoneId = zoneId)
                }
            }
        }
    }
}

@Composable
private fun PreviewEventCard(
    event: SyncedCalendarEvent,
    zoneId: ZoneId,
) {
    val timeText = remember(event, zoneId) {
        if (event.allDay) {
            "All day"
        } else {
            val fmt = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
            val start = Instant.ofEpochMilli(event.startEpochMillis).atZone(zoneId).format(fmt)
            val end = Instant.ofEpochMilli(event.endEpochMillis).atZone(zoneId).format(fmt)
            "$start – $end"
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(event.calendarColorInt)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$timeText • ${event.calendarDisplayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (event.location.isNotBlank()) {
                    Text(
                        text = event.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun formatDayHeader(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
}

@Preview(showBackground = true)
@Composable
private fun CalendarFilterAppPreview() {
    MobileCalendarFilterTheme {
        Surface {
            CalendarFilterApp(
                uiState = MobileUiState(
                    hasCalendarPermission = true,
                    calendars = listOf(
                        PhoneCalendar(1L, "Work", "alex@company.com", "com.google", 0xFF1A73E8.toInt(), isPrimary = true),
                        PhoneCalendar(2L, "Team Releases", "alex@company.com", "com.google", 0xFF0F9D58.toInt()),
                        PhoneCalendar(3L, "Personal", "alex@gmail.com", "com.google", 0xFFDB4437.toInt(), isPrimary = true),
                    ),
                    config = CalendarFilterConfig(selectedCalendarIds = setOf(1L, 3L), syncWindowDays = 14),
                    connectedWatches = listOf(
                        ConnectedWatchNode("watch-1", "Pixel Watch 4", isNearby = true, hasCalendarFilterApp = true),
                    ),
                ),
                onRequestPermission = {},
                onToggleCalendar = { _, _ -> },
                onSelectAll = {},
                onClearAll = {},
                onSelectSyncWindow = {},
                onToggleIncludeAllDay = {},
                onSyncNow = {},
                onClearStatusMessage = {},
                onDismissAlert = {},
            )
        }
    }
}
