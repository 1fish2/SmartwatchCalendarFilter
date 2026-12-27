package com.onefishtwo.calendarfilter.wear.data

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.onefishtwo.calendarfilter.shared.WearSyncContract
import com.onefishtwo.calendarfilter.wear.complication.NextFilteredEventComplicationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Receives synced phone calendars, filter settings, and filtered events in the background on
 * Pixel Watch 4, writes them to [WearLocalStore], and refreshes the watch face complication.
 *
 * Work completes before [onDataChanged] returns (on Play Services' background handler thread) so
 * Play Services cannot unbind and cancel DataStore persistence or complication refresh early.
 */
class WearDataListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        super.onMessageReceived(messageEvent)
        if (messageEvent.path == WearSyncContract.MSG_SYNC_ERROR) {
            val message = messageEvent.data.toString(Charsets.UTF_8).trim()
            if (message.isNotEmpty()) {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(INGEST_TIMEOUT_MILLIS.milliseconds) {
                        WearLocalStore(applicationContext).savePendingAlert(message)
                    }
                }
            }
        }
    }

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

        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(INGEST_TIMEOUT_MILLIS.milliseconds) {
                val syncClient = WearSyncClient(applicationContext)
                var shouldRefreshComplication = false
                for ([path, payload, updatedAt] in pendingPayloads) {
                    syncClient.ingestPayload(path, payload, updatedAt)
                    if (path == WearSyncContract.PATH_EVENTS || path == WearSyncContract.PATH_CONFIG) {
                        shouldRefreshComplication = true
                    }
                }
                if (shouldRefreshComplication) {
                    requestComplicationRefresh(applicationContext)
                }
            }
        }
    }

    companion object {
        private const val TAG = "WearDataListener"
        private const val INGEST_TIMEOUT_MILLIS = 15_000L

        fun requestComplicationRefresh(context: Context) {
            runCatching {
                ComplicationDataSourceUpdateRequester.create(
                    context = context.applicationContext,
                    complicationDataSourceComponent = ComponentName(
                        context.applicationContext,
                        NextFilteredEventComplicationService::class.java,
                    ),
                ).requestUpdateAll()
            }.onFailure { error ->
                Log.w(TAG, "Unable to request complication update", error)
            }
        }
    }
}
