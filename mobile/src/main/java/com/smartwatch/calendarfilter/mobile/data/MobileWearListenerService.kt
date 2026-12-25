package com.smartwatch.calendarfilter.mobile.data

import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.smartwatch.calendarfilter.shared.CalendarFilterConfig
import com.smartwatch.calendarfilter.shared.WearSyncContract
import com.smartwatch.calendarfilter.shared.WearSyncJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Background Wearable Data Layer listener on the Android phone.
 * Responds to sync requests and calendar-selection updates initiated from the Pixel Watch 4.
 */
class MobileWearListenerService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        super.onMessageReceived(messageEvent)
        when (messageEvent.path) {
            WearSyncContract.MSG_REQUEST_SYNC -> {
                serviceScope.launch {
                    CalendarSyncCoordinator(applicationContext).syncNow()
                }
            }

            WearSyncContract.MSG_UPDATE_CONFIG -> {
                val payload = messageEvent.data.toString(Charsets.UTF_8)
                val incoming = runCatching {
                    WearSyncJson.json.decodeFromString<CalendarFilterConfig>(payload)
                }.getOrNull() ?: return

                if (incoming.updatedBySource == CalendarFilterConfig.SOURCE_WATCH) {
                    serviceScope.launch {
                        CalendarSyncCoordinator(applicationContext).applyRemoteConfigFromWatch(incoming)
                    }
                }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        super.onDataChanged(dataEvents)
        val configUpdates = mutableListOf<CalendarFilterConfig>()

        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == WearSyncContract.PATH_CONFIG
            ) {
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val json = dataMap.getString(WearSyncContract.KEY_PAYLOAD_JSON) ?: continue
                runCatching {
                    WearSyncJson.json.decodeFromString<CalendarFilterConfig>(json)
                }.onSuccess { config ->
                    if (config.updatedBySource == CalendarFilterConfig.SOURCE_WATCH) {
                        configUpdates += config
                    }
                }.onFailure { error ->
                    Log.w(TAG, "Failed to decode watch config update", error)
                }
            }
        }

        if (configUpdates.isNotEmpty()) {
            val latest = configUpdates.maxBy { it.updatedAtEpochMillis }
            serviceScope.launch {
                CalendarSyncCoordinator(applicationContext).applyRemoteConfigFromWatch(latest)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MobileWearListener"
    }
}
