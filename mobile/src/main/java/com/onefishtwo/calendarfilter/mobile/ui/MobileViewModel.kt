package com.onefishtwo.calendarfilter.mobile.ui

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.onefishtwo.calendarfilter.mobile.data.CalendarSyncCoordinator
import com.onefishtwo.calendarfilter.mobile.data.ConnectedWatchNode
import com.onefishtwo.calendarfilter.mobile.data.MobileFilterPreferences
import com.onefishtwo.calendarfilter.mobile.data.PhoneCalendarRepository
import com.onefishtwo.calendarfilter.mobile.data.WearDataPublisher
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class MobileUiState(
    val hasCalendarPermission: Boolean = false,
    val calendars: List<PhoneCalendar> = emptyList(),
    val config: CalendarFilterConfig = CalendarFilterConfig(),
    val filteredEvents: List<SyncedCalendarEvent> = emptyList(),
    val eventCountsByCalendarId: Map<Long, Int> = emptyMap(),
    val totalStoredEventCountsByCalendarId: Map<Long, Int> = emptyMap(),
    val connectedWatches: List<ConnectedWatchNode> = emptyList(),
    val lastSyncEpochMillis: Long = 0L,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
    val alertMessage: String? = null,
    val failedSyncCalendarIds: Set<Long> = emptySet(),
    val pendingWritePermissionCalendar: PhoneCalendar? = null,
) {
    val calendarsByAccount: Map<String, List<PhoneCalendar>>
        get() = calendars.groupBy { it.accountName }

    val selectedCount: Int
        get() = calendars.count { it.id in config.selectedCalendarIds }

    val selectedUnsyncedCalendars: List<PhoneCalendar>
        get() = calendars.filter { calendar ->
            calendar.id in config.selectedCalendarIds &&
                !calendar.isSyncEnabledOnPhone &&
                (eventCountsByCalendarId[calendar.id] ?: 0) == 0
        }
}

class MobileViewModel(application: Application) : AndroidViewModel(application) {

    private val calendarRepository = PhoneCalendarRepository(application)
    private val preferences = MobileFilterPreferences(application)
    private val publisher = WearDataPublisher(application)
    private val coordinator = CalendarSyncCoordinator(
        calendarRepository = calendarRepository,
        preferences = preferences,
        publisher = publisher,
    )

    private val _uiState = MutableStateFlow(
        MobileUiState(hasCalendarPermission = calendarRepository.hasCalendarPermission()),
    )
    val uiState: StateFlow<MobileUiState> = _uiState.asStateFlow()

    // Separate jobs so syncNow() never cancels its own debounce caller coroutine.
    private var debounceJob: Job? = null
    private var syncJob: Job? = null
    private var followUpRefreshJob: Job? = null
    private var lastObservedRemoteConfigTimestamp = 0L
    private var observerRegistered = false

    private val calendarObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            triggerDebouncedSync()
        }
    }

    init {
        viewModelScope.launch {
            combine(
                preferences.configFlow,
                preferences.syncMetadataFlow,
            ) { config, metadata ->
                config to metadata
            }.collect { [config, metadata] ->
                val isNewWatchUpdate =
                    config.updatedBySource == CalendarFilterConfig.SOURCE_WATCH &&
                        config.updatedAtEpochMillis > lastObservedRemoteConfigTimestamp
                if (isNewWatchUpdate) {
                    lastObservedRemoteConfigTimestamp = config.updatedAtEpochMillis
                }

                _uiState.update { state ->
                    state.copy(
                        config = config,
                        lastSyncEpochMillis = metadata.lastSyncEpochMillis,
                    )
                }

                // If the watch updated the selection while the phone app is open, refresh local Preview events.
                if (isNewWatchUpdate && calendarRepository.hasCalendarPermission()) {
                    triggerDebouncedSync()
                }
            }
        }

        refreshPermissionAndSync()
    }

    fun onPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasCalendarPermission = granted) }
        if (granted) {
            registerCalendarObserverIfNeeded()
            syncNow(showConfirmation = true)
        }
    }

    fun onWriteCalendarPermissionResult(granted: Boolean) {
        val pendingCalendar = _uiState.value.pendingWritePermissionCalendar
        _uiState.update { it.copy(pendingWritePermissionCalendar = null) }
        if (pendingCalendar == null) return

        if (!granted) {
            revertCalendarOffWithAlert(
                calendar = pendingCalendar,
                reason = "Calendar write permission was denied, so Android CalendarProvider sync could not be enabled for \"${pendingCalendar.displayName}\". Turned it back off.",
            )
            return
        }

        viewModelScope.launch {
            enableProviderSyncAndSelect(pendingCalendar)
        }
    }

    fun refreshPermissionAndSync() {
        val granted = calendarRepository.hasCalendarPermission()
        _uiState.update { it.copy(hasCalendarPermission = granted) }
        if (granted) {
            registerCalendarObserverIfNeeded()
            syncNow(showConfirmation = false)
        } else {
            refreshConnectedWatches()
        }
    }

    fun toggleCalendar(calendarId: Long, enabled: Boolean) {
        if (!enabled) {
            updateConfig { current ->
                current.copy(selectedCalendarIds = current.selectedCalendarIds - calendarId)
            }
            return
        }

        val calendar = _uiState.value.calendars.find { it.id == calendarId }
        if (calendar != null && !calendar.isSyncEnabledOnPhone) {
            if (!calendarRepository.hasWriteCalendarPermission()) {
                _uiState.update { it.copy(pendingWritePermissionCalendar = calendar) }
                return
            }
            viewModelScope.launch {
                enableProviderSyncAndSelect(calendar)
            }
            return
        }

        updateConfig { current ->
            current.copy(selectedCalendarIds = current.selectedCalendarIds + calendarId)
        }
    }

    fun selectAllCalendars() {
        viewModelScope.launch {
            val calendars = _uiState.value.calendars
            val enabledIds = mutableSetOf<Long>()
            val failedNames = mutableListOf<String>()
            val failedIds = mutableSetOf<Long>()

            for (calendar in calendars) {
                if (calendar.isSyncEnabledOnPhone) {
                    enabledIds += calendar.id
                } else if (calendarRepository.hasWriteCalendarPermission() &&
                    calendarRepository.enableCalendarSync(calendar).isSuccess
                ) {
                    enabledIds += calendar.id
                } else {
                    failedNames += calendar.displayName
                    failedIds += calendar.id
                }
            }

            updateConfig { current -> current.copy(selectedCalendarIds = enabledIds) }
            if (failedNames.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        failedSyncCalendarIds = it.failedSyncCalendarIds + failedIds,
                        alertMessage = "Skipped ${failedNames.joinToString()} because phone calendar sync could not be enabled. Toggle a calendar individually to grant permission.",
                    )
                }
            }
        }
    }

    fun clearAllCalendars() {
        updateConfig { current -> current.copy(selectedCalendarIds = emptySet()) }
    }

    fun setSyncWindowDays(days: Int) {
        updateConfig { current -> current.copy(syncWindowDays = days) }
    }

    fun setIncludeAllDayEvents(include: Boolean) {
        updateConfig { current -> current.copy(includeAllDayEvents = include) }
    }

    fun syncNow(showConfirmation: Boolean = true) {
        debounceJob?.cancel()
        launchSync(showConfirmation = showConfirmation)
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun dismissAlertMessage() {
        _uiState.update { it.copy(alertMessage = null) }
    }

    private suspend fun enableProviderSyncAndSelect(calendar: PhoneCalendar) {
        val result = calendarRepository.enableCalendarSync(calendar)
        if (result.isSuccess) {
            updateConfig { current ->
                current.copy(selectedCalendarIds = current.selectedCalendarIds + calendar.id)
            }
            _uiState.update {
                it.copy(
                    failedSyncCalendarIds = it.failedSyncCalendarIds - calendar.id,
                    statusMessage = "Enabled phone calendar sync for \"${calendar.displayName}\"",
                )
            }
            // Schedule a short follow-up refresh in case the sync adapter takes ~1-2s to populate Instances.
            followUpRefreshJob?.cancel()
            followUpRefreshJob = viewModelScope.launch {
                delay(2_000.milliseconds)
                launchSync(showConfirmation = false)
            }
        } else {
            val detail = result.exceptionOrNull()?.localizedMessage?.let { " ($it)" }.orEmpty()
            revertCalendarOffWithAlert(
                calendar = calendar,
                reason = "Could not enable Android CalendarProvider sync for \"${calendar.displayName}\"$detail. Turned it back off.",
            )
        }
    }

    private fun revertCalendarOffWithAlert(calendar: PhoneCalendar, reason: String) {
        viewModelScope.launch {
            val updated = preferences.updateConfig(markDefaultsInitialized = true) { current ->
                current.copy(
                    selectedCalendarIds = current.selectedCalendarIds - calendar.id,
                    updatedAtEpochMillis = System.currentTimeMillis(),
                    updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
                )
            }
            _uiState.update {
                it.copy(
                    config = updated,
                    failedSyncCalendarIds = it.failedSyncCalendarIds + calendar.id,
                    alertMessage = reason,
                )
            }
            triggerDebouncedSync()
        }
    }

    private fun updateConfig(transform: (CalendarFilterConfig) -> CalendarFilterConfig) {
        viewModelScope.launch {
            val updated = preferences.updateConfig(markDefaultsInitialized = true) { current ->
                transform(current).copy(
                    updatedAtEpochMillis = System.currentTimeMillis(),
                    updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
                )
            }
            _uiState.update { it.copy(config = updated) }
            triggerDebouncedSync()
        }
    }

    private fun triggerDebouncedSync() {
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(200.milliseconds)
            launchSync(showConfirmation = false)
        }
    }

    private fun launchSync(showConfirmation: Boolean) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, statusMessage = null) }
            val result = coordinator.syncNow()
            val watches = publisher.getConnectedWatchNodes()

            val message = when {
                !result.publishedToWearLayer && result.errorMessage != null ->
                    "Saved locally (${result.errorMessage})"
                showConfirmation && watches.isEmpty() ->
                    "Queued ${result.filteredEvents.size} events for next watch connection"
                showConfirmation ->
                    "Updated ${result.filteredEvents.size} events on ${watches.first().displayName}"
                else -> null
            }

            _uiState.update { state ->
                state.copy(
                    hasCalendarPermission = calendarRepository.hasCalendarPermission(),
                    calendars = result.calendars,
                    config = result.config,
                    filteredEvents = result.filteredEvents,
                    eventCountsByCalendarId = result.eventCountsByCalendarId,
                    totalStoredEventCountsByCalendarId = result.totalStoredEventCountsByCalendarId,
                    failedSyncCalendarIds = state.failedSyncCalendarIds.filterNot { id ->
                        result.calendars.any { it.id == id && it.isSyncEnabledOnPhone }
                    }.toSet(),
                    connectedWatches = watches,
                    lastSyncEpochMillis = if (result.syncedAtMillis > 0L) result.syncedAtMillis else state.lastSyncEpochMillis,
                    isSyncing = false,
                    statusMessage = message,
                )
            }
        }
    }

    private fun refreshConnectedWatches() {
        viewModelScope.launch {
            val watches = publisher.getConnectedWatchNodes()
            _uiState.update { it.copy(connectedWatches = watches) }
        }
    }

    private fun registerCalendarObserverIfNeeded() {
        if (observerRegistered || !calendarRepository.hasCalendarPermission()) return
        runCatching {
            val resolver = getApplication<Application>().contentResolver
            resolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI,
                true,
                calendarObserver,
            )
            // Also observe Calendars so metadata changes like sync_events=0/1 refresh immediately.
            resolver.registerContentObserver(
                CalendarContract.Calendars.CONTENT_URI,
                true,
                calendarObserver,
            )
            observerRegistered = true
        }
    }

    override fun onCleared() {
        if (observerRegistered) {
            runCatching {
                getApplication<Application>().contentResolver.unregisterContentObserver(calendarObserver)
            }
            observerRegistered = false
        }
    }
}
