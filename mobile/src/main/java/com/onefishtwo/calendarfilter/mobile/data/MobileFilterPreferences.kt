package com.onefishtwo.calendarfilter.mobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.mobileFilterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mobile_calendar_filter_prefs",
)

data class MobileSyncMetadata(
    val lastSyncEpochMillis: Long = 0L,
    val lastSyncedEventCount: Int = 0,
    val hasInitializedDefaults: Boolean = false,
)

class MobileFilterPreferences(private val context: Context) {

    val configFlow: Flow<CalendarFilterConfig> = context.mobileFilterDataStore.data.map(::readConfig)

    val syncMetadataFlow: Flow<MobileSyncMetadata> = context.mobileFilterDataStore.data.map { prefs ->
        MobileSyncMetadata(
            lastSyncEpochMillis = prefs[KEY_LAST_SYNC_AT] ?: 0L,
            lastSyncedEventCount = prefs[KEY_LAST_SYNC_EVENT_COUNT] ?: 0,
            hasInitializedDefaults = prefs[KEY_INITIALIZED_DEFAULTS] ?: false,
        )
    }

    suspend fun getConfig(): CalendarFilterConfig = configFlow.first()

    suspend fun getSyncMetadata(): MobileSyncMetadata = syncMetadataFlow.first()

    /**
     * Atomically reads and updates [CalendarFilterConfig] inside a single DataStore transaction
     * so rapid calendar toggles cannot overwrite each other.
     */
    suspend fun updateConfig(
        markDefaultsInitialized: Boolean = true,
        transform: (CalendarFilterConfig) -> CalendarFilterConfig,
    ): CalendarFilterConfig {
        var result = CalendarFilterConfig()
        context.mobileFilterDataStore.edit { prefs ->
            val current = readConfig(prefs)
            result = transform(current)
            prefs[KEY_SELECTED_IDS] = result.selectedCalendarIds.map { it.toString() }.toSet()
            prefs[KEY_SYNC_WINDOW_DAYS] = result.syncWindowDays
            prefs[KEY_INCLUDE_ALL_DAY] = result.includeAllDayEvents
            prefs[KEY_UPDATED_AT] = result.updatedAtEpochMillis
            prefs[KEY_UPDATED_BY] = result.updatedBySource
            if (markDefaultsInitialized) {
                prefs[KEY_INITIALIZED_DEFAULTS] = true
            }
        }
        return result
    }

    suspend fun saveConfig(
        config: CalendarFilterConfig,
        markDefaultsInitialized: Boolean = true,
    ) {
        updateConfig(markDefaultsInitialized = markDefaultsInitialized) { config }
    }

    suspend fun recordSyncResult(syncedAtMillis: Long, eventCount: Int) {
        context.mobileFilterDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_AT] = syncedAtMillis
            prefs[KEY_LAST_SYNC_EVENT_COUNT] = eventCount
        }
    }

    private fun readConfig(prefs: Preferences): CalendarFilterConfig = CalendarFilterConfig(
        selectedCalendarIds = prefs[KEY_SELECTED_IDS]
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet(),
        syncWindowDays = prefs[KEY_SYNC_WINDOW_DAYS]
            ?: CalendarFilterConfig.DEFAULT_SYNC_WINDOW_DAYS,
        includeAllDayEvents = prefs[KEY_INCLUDE_ALL_DAY] ?: true,
        updatedAtEpochMillis = prefs[KEY_UPDATED_AT] ?: 0L,
        updatedBySource = prefs[KEY_UPDATED_BY] ?: CalendarFilterConfig.SOURCE_UNKNOWN,
    )

    companion object {
        private val KEY_SELECTED_IDS = stringSetPreferencesKey("selected_calendar_ids")
        private val KEY_SYNC_WINDOW_DAYS = intPreferencesKey("sync_window_days")
        private val KEY_INCLUDE_ALL_DAY = booleanPreferencesKey("include_all_day_events")
        private val KEY_UPDATED_AT = longPreferencesKey("config_updated_at")
        private val KEY_UPDATED_BY = stringPreferencesKey("config_updated_by")
        private val KEY_INITIALIZED_DEFAULTS = booleanPreferencesKey("initialized_defaults")
        private val KEY_LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        private val KEY_LAST_SYNC_EVENT_COUNT = intPreferencesKey("last_sync_event_count")
    }
}
