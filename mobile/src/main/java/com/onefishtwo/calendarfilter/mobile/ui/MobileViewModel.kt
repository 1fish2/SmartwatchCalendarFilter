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

data class MobileUiState(
    val hasCalendarPermission: Boolean = false,
    val calendars: List<PhoneCalendar> = emptyList(),
    val config: CalendarFilterConfig = CalendarFilterConfig(),
    val filteredEvents: List<SyncedCalendarEvent> = emptyList(),
    val connectedWatches: List<ConnectedWatchNode> = emptyList(),
    val lastSyncEpochMillis: Long = 0L,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null,
) {
    val calendarsByAccount: Map<String, List<PhoneCalendar>>
        get() = calendars.groupBy { it.accountName }

    val selectedCount: Int
        get() = calendars.count { it.id in config.selectedCalendarIds }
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

    private var syncJob: Job? = null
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
            }.collect { (config, metadata) ->
                _uiState.update { state ->
                    state.copy(
                        config = config,
                        lastSyncEpochMillis = metadata.lastSyncEpochMillis,
                    )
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
        updateConfig { current ->
            val updatedIds = if (enabled) {
                current.selectedCalendarIds + calendarId
            } else {
                current.selectedCalendarIds - calendarId
            }
            current.copy(selectedCalendarIds = updatedIds)
        }
    }

    fun selectAllCalendars() {
        val allIds = _uiState.value.calendars.map { it.id }.toSet()
        updateConfig { current -> current.copy(selectedCalendarIds = allIds) }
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
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, statusMessage = null) }
            val watches = publisher.getConnectedWatchNodes()
            val result = coordinator.syncNow()

            val message = when {
                !result.publishedToWearLayer && result.errorMessage != null ->
                    "Saved locally (${result.errorMessage})"
                showConfirmation && watches.isEmpty() ->
                    "Queued ${result.filteredEvents.size} events for next watch connection"
                showConfirmation ->
                    "Synced ${result.filteredEvents.size} events to ${watches.first().displayName}"
                else -> null
            }

            _uiState.update { state ->
                state.copy(
                    hasCalendarPermission = calendarRepository.hasCalendarPermission(),
                    calendars = result.calendars,
                    config = result.config,
                    filteredEvents = result.filteredEvents,
                    connectedWatches = watches,
                    lastSyncEpochMillis = if (result.syncedAtMillis > 0L) result.syncedAtMillis else state.lastSyncEpochMillis,
                    isSyncing = false,
                    statusMessage = message,
                )
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun updateConfig(transform: (CalendarFilterConfig) -> CalendarFilterConfig) {
        viewModelScope.launch {
            val current = preferences.getConfig()
            val updated = transform(current).copy(
                updatedAtEpochMillis = System.currentTimeMillis(),
                updatedBySource = CalendarFilterConfig.SOURCE_PHONE,
            )
            preferences.saveConfig(updated, markDefaultsInitialized = true)
            _uiState.update { it.copy(config = updated) }
            triggerDebouncedSync()
        }
    }

    private fun triggerDebouncedSync() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            delay(250)
            syncNow(showConfirmation = false)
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
            getApplication<Application>().contentResolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI,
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
        super.onCleared()
    }
}
