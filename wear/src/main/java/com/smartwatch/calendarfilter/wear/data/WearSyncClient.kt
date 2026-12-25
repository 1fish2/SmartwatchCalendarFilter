package com.smartwatch.calendarfilter.wear.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.smartwatch.calendarfilter.shared.CalendarFilterConfig
import com.smartwatch.calendarfilter.shared.PhoneCalendar
import com.smartwatch.calendarfilter.shared.SyncedCalendarEvent
import com.smartwatch.calendarfilter.shared.WearSyncContract
import com.smartwatch.calendarfilter.shared.WearSyncJson
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString

/**
 * Handles Wearable Data Layer reads and outbound messages from Pixel Watch 4 to the Android phone.
 */
class WearSyncClient(
    private val context: Context,
    private val localStore: WearLocalStore = WearLocalStore(context),
) {

    private val dataClient by lazy { Wearable.getDataClient(context) }
    private val messageClient by lazy { Wearable.getMessageClient(context) }
    private val nodeClient by lazy { Wearable.getNodeClient(context) }
    private val capabilityClient by lazy { Wearable.getCapabilityClient(context) }

    /**
     * Pulls any already-replicated DataItems from the local Play Services cache into [WearLocalStore].
     */
    suspend fun pullCachedDataItems() {
        runCatching {
            val uri = Uri.parse("wear://*${WearSyncContract.PATH_PREFIX}")
            val buffer = dataClient.getDataItems(uri, com.google.android.gms.wearable.DataClient.FILTER_PREFIX).await()
            try {
                for (item in buffer) {
                    val path = item.uri.path ?: continue
                    val dataMap = DataMapItem.fromDataItem(item).dataMap
                    val payload = dataMap.getString(WearSyncContract.KEY_PAYLOAD_JSON) ?: continue
                    val updatedAt = dataMap.getLong(WearSyncContract.KEY_UPDATED_AT)
                    ingestPayload(path, payload, updatedAt)
                }
            } finally {
                buffer.release()
            }
        }.onFailure { error ->
            Log.w(TAG, "Unable to read cached DataItems", error)
        }
    }

    suspend fun ingestPayload(path: String, payloadJson: String, updatedAtMillis: Long) {
        when (path) {
            WearSyncContract.PATH_CALENDARS -> {
                runCatching {
                    WearSyncJson.json.decodeFromString<List<PhoneCalendar>>(payloadJson)
                }.onSuccess { calendars ->
                    localStore.saveCalendars(calendars, updatedAtMillis)
                }
            }

            WearSyncContract.PATH_EVENTS -> {
                runCatching {
                    WearSyncJson.json.decodeFromString<List<SyncedCalendarEvent>>(payloadJson)
                }.onSuccess { events ->
                    localStore.saveEvents(events, updatedAtMillis)
                }
            }

            WearSyncContract.PATH_CONFIG -> {
                runCatching {
                    WearSyncJson.json.decodeFromString<CalendarFilterConfig>(payloadJson)
                }.onSuccess { config ->
                    localStore.saveConfigIfNewer(config)
                }
            }
        }
    }

    /**
     * Asks the paired Android phone to query [CalendarContract] and push a fresh filtered snapshot.
     */
    suspend fun requestPhoneSync(): Boolean {
        val nodeIds = findPhoneNodeIds()
        if (nodeIds.isEmpty()) return false

        var sent = false
        for (nodeId in nodeIds) {
            runCatching {
                messageClient.sendMessage(nodeId, WearSyncContract.MSG_REQUEST_SYNC, ByteArray(0)).await()
                sent = true
            }.onFailure { error ->
                Log.w(TAG, "Failed sending sync request to node $nodeId", error)
            }
        }
        return sent
    }

    /**
     * Pushes calendar-filter changes made on the Pixel Watch 4 Settings screen back to the phone.
     * Writes both a DataItem (queued when offline) and an immediate Message (low-latency when connected).
     */
    suspend fun pushConfigToPhone(config: CalendarFilterConfig): Boolean {
        val payloadJson = WearSyncJson.json.encodeToString(config)

        // Persist in Wearable Data Layer so updates survive temporary phone disconnects.
        runCatching {
            val request = PutDataMapRequest.create(WearSyncContract.PATH_CONFIG).apply {
                dataMap.putString(WearSyncContract.KEY_PAYLOAD_JSON, payloadJson)
                dataMap.putLong(WearSyncContract.KEY_UPDATED_AT, config.updatedAtEpochMillis)
            }.asPutDataRequest().setUrgent()
            dataClient.putDataItem(request).await()
        }.onFailure { error ->
            Log.w(TAG, "Failed to write config DataItem from watch", error)
        }

        // Also send a direct message for immediate re-filtering on the phone when connected.
        val nodeIds = findPhoneNodeIds()
        var sentMessage = false
        for (nodeId in nodeIds) {
            runCatching {
                messageClient.sendMessage(
                    nodeId,
                    WearSyncContract.MSG_UPDATE_CONFIG,
                    payloadJson.toByteArray(Charsets.UTF_8),
                ).await()
                sentMessage = true
            }.onFailure { error ->
                Log.w(TAG, "Failed sending config update message to node $nodeId", error)
            }
        }
        return sentMessage
    }

    suspend fun isPhoneConnected(): Boolean = findPhoneNodeIds().isNotEmpty()

    private suspend fun findPhoneNodeIds(): List<String> {
        val capable = runCatching {
            capabilityClient
                .getCapability(
                    WearSyncContract.CAPABILITY_PHONE_APP,
                    CapabilityClient.FILTER_REACHABLE,
                )
                .await()
                .nodes
                .map { it.id }
        }.getOrDefault(emptyList())

        if (capable.isNotEmpty()) return capable

        return runCatching {
            nodeClient.connectedNodes.await().map { it.id }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val TAG = "WearSyncClient"
    }
}
