package com.onefishtwo.calendarfilter.wear.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.CalendarFilterEngine
import com.onefishtwo.calendarfilter.shared.PhoneCalendar
import com.onefishtwo.calendarfilter.shared.SyncedCalendarEvent
import com.onefishtwo.calendarfilter.shared.WatchSyncSnapshot
import com.onefishtwo.calendarfilter.shared.WearSyncJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.wearCalendarDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wear_calendar_filter_store",
)

/**
 * Local persistent DataStore on the Pixel Watch 4. Wearable Data Layer items are replicated here
 * immediately upon receipt so the watch displays filtered events offline without relying on
 * DataClient as a database.
 */
class WearLocalStore(private val context: Context) {

    val snapshotFlow: Flow<WatchSyncSnapshot> = context.wearCalendarDataStore.data.map { prefs ->
        val calendars = prefs[KEY_CALENDARS_JSON]?.let { raw ->
            runCatching { WearSyncJson.json.decodeFromString<List<PhoneCalendar>>(raw) }.getOrNull()
        }.orEmpty()

        val events = prefs[KEY_EVENTS_JSON]?.let { raw ->
            runCatching { WearSyncJson.json.decodeFromString<List<SyncedCalendarEvent>>(raw) }.getOrNull()
        }.orEmpty()

        val config = prefs[KEY_CONFIG_JSON]?.let { raw ->
            runCatching { WearSyncJson.json.decodeFromString<CalendarFilterConfig>(raw) }.getOrNull()
        } ?: CalendarFilterConfig()

        WatchSyncSnapshot(
            calendars = calendars,
            events = events,
            config = config,
            syncedAtEpochMillis = prefs[KEY_SYNCED_AT] ?: 0L,
        )
    }

    suspend fun getSnapshot(): WatchSyncSnapshot = snapshotFlow.first()

    suspend fun saveCalendars(calendars: List<PhoneCalendar>, updatedAtMillis: Long) {
        context.wearCalendarDataStore.edit { prefs ->
            prefs[KEY_CALENDARS_JSON] = WearSyncJson.json.encodeToString(calendars)
            prefs[KEY_SYNCED_AT] = maxOf(prefs[KEY_SYNCED_AT] ?: 0L, updatedAtMillis)
        }
    }

    suspend fun saveEvents(events: List<SyncedCalendarEvent>, updatedAtMillis: Long) {
        context.wearCalendarDataStore.edit { prefs ->
            prefs[KEY_EVENTS_JSON] = WearSyncJson.json.encodeToString(events)
            prefs[KEY_SYNCED_AT] = maxOf(prefs[KEY_SYNCED_AT] ?: 0L, updatedAtMillis)
        }
    }

    suspend fun saveConfigIfNewer(incoming: CalendarFilterConfig) {
        context.wearCalendarDataStore.edit { prefs ->
            val current = prefs[KEY_CONFIG_JSON]?.let { raw ->
                runCatching { WearSyncJson.json.decodeFromString<CalendarFilterConfig>(raw) }.getOrNull()
            } ?: CalendarFilterConfig()

            if (CalendarFilterEngine.shouldApplyIncomingConfig(current, incoming)) {
                prefs[KEY_CONFIG_JSON] = WearSyncJson.json.encodeToString(incoming)
            }
        }
    }

    suspend fun saveLocalConfigOverride(config: CalendarFilterConfig) {
        context.wearCalendarDataStore.edit { prefs ->
            prefs[KEY_CONFIG_JSON] = WearSyncJson.json.encodeToString(config)
        }
    }

    val pendingAlertFlow: Flow<String?> = context.wearCalendarDataStore.data.map { prefs ->
        prefs[KEY_PENDING_ALERT]?.takeIf { it.isNotBlank() }
    }

    suspend fun savePendingAlert(message: String) {
        context.wearCalendarDataStore.edit { prefs ->
            prefs[KEY_PENDING_ALERT] = message
        }
    }

    suspend fun clearPendingAlert() {
        context.wearCalendarDataStore.edit { prefs ->
            prefs.remove(KEY_PENDING_ALERT)
        }
    }

    companion object {
        private val KEY_CALENDARS_JSON = stringPreferencesKey("calendars_json")
        private val KEY_EVENTS_JSON = stringPreferencesKey("events_json")
        private val KEY_CONFIG_JSON = stringPreferencesKey("config_json")
        private val KEY_SYNCED_AT = longPreferencesKey("synced_at_epoch_millis")
        private val KEY_PENDING_ALERT = stringPreferencesKey("pending_alert_message")
    }
}
