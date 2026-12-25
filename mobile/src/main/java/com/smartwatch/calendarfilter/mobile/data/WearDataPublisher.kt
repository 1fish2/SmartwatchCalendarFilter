package com.smartwatch.calendarfilter.mobile.data

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.smartwatch.calendarfilter.shared.CalendarFilterConfig
import com.smartwatch.calendarfilter.shared.PhoneCalendar
import com.smartwatch.calendarfilter.shared.SyncedCalendarEvent
import com.smartwatch.calendarfilter.shared.WearSyncContract
import com.smartwatch.calendarfilter.shared.WearSyncJson
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString

data class ConnectedWatchNode(
    val id: String,
    val displayName: String,
    val isNearby: Boolean,
    val hasCalendarFilterApp: Boolean,
)

/**
 * Publishes phone calendars, filter configuration, and filtered upcoming events to connected
 * Wear OS devices (Pixel Watch 4) over the Google Play Services Wearable Data Layer API.
 */
class WearDataPublisher(private val context: Context) {

    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }
    private val capabilityClient by lazy { Wearable.getCapabilityClient(context) }

    suspend fun getConnectedWatchNodes(): List<ConnectedWatchNode> {
        return try {
            val capableIds = runCatching {
                capabilityClient
                    .getCapability(
                        WearSyncContract.CAPABILITY_WEAR_APP,
                        CapabilityClient.FILTER_REACHABLE,
                    )
                    .await()
                    .nodes
                    .map { it.id }
                    .toSet()
            }.getOrDefault(emptySet())

            nodeClient.connectedNodes.await().map { node ->
                ConnectedWatchNode(
                    id = node.id,
                    displayName = node.displayName,
                    isNearby = node.isNearby,
                    hasCalendarFilterApp = node.id in capableIds,
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query connected Wear OS nodes", e)
            emptyList()
        }
    }

    suspend fun publishSnapshot(
        calendars: List<PhoneCalendar>,
        config: CalendarFilterConfig,
        filteredEvents: List<SyncedCalendarEvent>,
        syncedAtMillis: Long,
    ): Result<Unit> = runCatching {
        putJsonItem(
            path = WearSyncContract.PATH_CALENDARS,
            payloadJson = WearSyncJson.json.encodeToString(calendars),
            updatedAtMillis = syncedAtMillis,
        )
        putJsonItem(
            path = WearSyncContract.PATH_CONFIG,
            payloadJson = WearSyncJson.json.encodeToString(config),
            updatedAtMillis = syncedAtMillis,
        )
        putJsonItem(
            path = WearSyncContract.PATH_EVENTS,
            payloadJson = WearSyncJson.json.encodeToString(filteredEvents),
            updatedAtMillis = syncedAtMillis,
        )
    }

    private suspend fun putJsonItem(
        path: String,
        payloadJson: String,
        updatedAtMillis: Long,
    ) {
        val request = PutDataMapRequest.create(path).apply {
            dataMap.putString(WearSyncContract.KEY_PAYLOAD_JSON, payloadJson)
            dataMap.putLong(WearSyncContract.KEY_UPDATED_AT, updatedAtMillis)
        }.asPutDataRequest().setUrgent()

        dataClient.putDataItem(request).await()
    }

    companion object {
        private const val TAG = "WearDataPublisher"
    }
}
