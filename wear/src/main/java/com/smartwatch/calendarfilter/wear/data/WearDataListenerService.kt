package com.smartwatch.calendarfilter.wear.data

import android.content.ComponentName
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.smartwatch.calendarfilter.shared.WearSyncContract
import com.smartwatch.calendarfilter.wear.complication.NextFilteredEventComplicationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives synced phone calendars, filter settings, and filtered events in the background on
 * Pixel Watch 4, writes them to [WearLocalStore], and refreshes the watch face complication.
 */
class WearDataListenerService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        super.onDataChanged(dataEvents)
        val pendingPayloads = mutableListOf<Triple<String, String, Long>>()

        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED) {
                val path = event.dataItem.uri.path ?: continue
                if (!path.startsWith(WearSyncContract.PATH_PREFIX)) continue
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val payload = dataMap.getString(WearSyncContract.KEY_PAYLOAD_JSON) ?: continue
                val updatedAt = dataMap.getLong(WearSyncContract.KEY_UPDATED_AT)
                pendingPayloads += Triple(path, payload, updatedAt)
            }
        }

        if (pendingPayloads.isEmpty()) return

        serviceScope.launch {
            val syncClient = WearSyncClient(applicationContext)
            var eventsUpdated = false
            for ((path, payload, updatedAt) in pendingPayloads) {
                syncClient.ingestPayload(path, payload, updatedAt)
                if (path == WearSyncContract.PATH_EVENTS) {
                    eventsUpdated = true
                }
            }
            if (eventsUpdated) {
                requestComplicationRefresh()
            }
        }
    }

    private fun requestComplicationRefresh() {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(
                context = applicationContext,
                complicationDataSourceComponent = ComponentName(
                    applicationContext,
                    NextFilteredEventComplicationService::class.java,
                ),
            ).requestUpdateAll()
        }.onFailure { error ->
            Log.w(TAG, "Unable to request complication update", error)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WearDataListener"
    }
}
