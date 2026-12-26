package com.onefishtwo.calendarfilter.wear.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
import com.onefishtwo.calendarfilter.wear.data.WearDataListenerService
import com.onefishtwo.calendarfilter.wear.data.WearLocalStore
import com.onefishtwo.calendarfilter.wear.data.WearSyncClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WearUiState(
    val calendars: List<PhoneCalendar> = emptyList(),
    val events: List<SyncedCalendarEvent> = emptyList(),
    val config: CalendarFilterConfig = CalendarFilterConfig(),
    val syncedAtEpochMillis: Long = 0L,
    val isPhoneConnected: Boolean = false,
    val isSyncRequested: Boolean = false,
    val alertMessage: String? = null,
) {
    val selectedCalendarCount: Int
        get() = calendars.count { it.id in config.selectedCalendarIds }
}

class WearViewModel(application: Application) : AndroidViewModel(application) {

    private val localStore = WearLocalStore(application)
    private val syncClient = WearSyncClient(application, localStore)

    private val _uiState = MutableStateFlow(WearUiState())
    val uiState: StateFlow<WearUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            localStore.snapshotFlow.collect { snapshot ->
                _uiState.update { state ->
                    state.copy(
                        calendars = snapshot.calendars,
                        events = snapshot.events,
                        config = snapshot.config,
                        syncedAtEpochMillis = snapshot.syncedAtEpochMillis,
                        isSyncRequested = false,
                    )
                }
            }
        }

        viewModelScope.launch {
            localStore.pendingAlertFlow.collect { alert ->
                _uiState.update { it.copy(alertMessage = alert) }
            }
        }

        refreshFromDataLayer()
    }

    fun refreshFromDataLayer() {
        viewModelScope.launch {
            syncClient.pullCachedDataItems()
            WearDataListenerService.requestComplicationRefresh(getApplication())
            val connected = syncClient.isPhoneConnected()
            _uiState.update { it.copy(isPhoneConnected = connected) }
        }
    }

    fun requestSyncFromPhone() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncRequested = true) }
            val connected = syncClient.isPhoneConnected()
            val sent = syncClient.requestPhoneSync()
            _uiState.update { state ->
                state.copy(
                    isPhoneConnected = connected,
                    isSyncRequested = sent,
                )
            }
        }
    }

    fun toggleCalendar(calendarId: Long, enabled: Boolean) {
        updateConfigFromWatch { current ->
            val updatedIds = if (enabled) {
                current.selectedCalendarIds + calendarId
            } else {
                current.selectedCalendarIds - calendarId
            }
            current.copy(selectedCalendarIds = updatedIds)
        }
    }

    fun cycleSyncWindowDays() {
        val supported = CalendarFilterConfig.SUPPORTED_SYNC_WINDOWS
        updateConfigFromWatch { current ->
            val currentIdx = supported.indexOf(current.syncWindowDays)
            val nextDays = supported[(currentIdx + 1) % supported.size]
            current.copy(syncWindowDays = nextDays)
        }
    }

    fun toggleIncludeAllDay(include: Boolean) {
        updateConfigFromWatch { current ->
            current.copy(includeAllDayEvents = include)
        }
    }

    fun dismissAlert() {
        viewModelScope.launch {
            localStore.clearPendingAlert()
            _uiState.update { it.copy(alertMessage = null) }
        }
    }

    private fun updateConfigFromWatch(transform: (CalendarFilterConfig) -> CalendarFilterConfig) {
        viewModelScope.launch {
            val snapshot = localStore.getSnapshot()
            val updated = transform(snapshot.config).copy(
                updatedAtEpochMillis = System.currentTimeMillis(),
                updatedBySource = CalendarFilterConfig.SOURCE_WATCH,
            )
            // Optimistically update local watch store and immediately filter cached events while phone re-syncs.
            localStore.saveLocalConfigOverride(updated)
            val optimisticEvents = snapshot.events.filter { event ->
                event.calendarId in updated.selectedCalendarIds &&
                    (updated.includeAllDayEvents || !event.allDay)
            }
            localStore.saveEvents(optimisticEvents, updated.updatedAtEpochMillis)
            _uiState.update { state ->
                state.copy(
                    config = updated,
                    events = optimisticEvents,
                )
            }
            WearDataListenerService.requestComplicationRefresh(getApplication())
            syncClient.pushConfigToPhone(updated)
        }
    }
}
