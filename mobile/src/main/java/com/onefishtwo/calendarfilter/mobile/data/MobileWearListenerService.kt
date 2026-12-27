package com.onefishtwo.calendarfilter.mobile.data

import android.util.Log
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.onefishtwo.calendarfilter.shared.CalendarFilterConfig
import com.onefishtwo.calendarfilter.shared.WearSyncContract
import com.onefishtwo.calendarfilter.shared.WearSyncJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Background Wearable Data Layer listener on the Android phone.
 * Responds to sync requests and calendar-selection updates initiated from the Pixel Watch 4.
 *
 * Callbacks run on Play Services' background handler thread, so work is completed before returning
 * to prevent Play Services from unbinding and canceling DataStore / DataClient operations early.
 */
class MobileWearListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        super.onMessageReceived(messageEvent)
        when (messageEvent.path) {
            WearSyncContract.MSG_REQUEST_SYNC -> {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(SYNC_TIMEOUT_MILLIS.milliseconds) {
                        CalendarSyncCoordinator(applicationContext).syncNow()
                    }
                }
            }

            WearSyncContract.MSG_UPDATE_CONFIG -> {
                val payload = messageEvent.data.toString(Charsets.UTF_8)
                val incoming = runCatching {
                    WearSyncJson.json.decodeFromString<CalendarFilterConfig>(payload)
                }.getOrNull() ?: return

                if (incoming.updatedBySource == CalendarFilterConfig.SOURCE_WATCH) {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(SYNC_TIMEOUT_MILLIS.milliseconds) {
                            CalendarSyncCoordinator(applicationContext).applyRemoteConfigFromWatch(incoming)
                        }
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
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(SYNC_TIMEOUT_MILLIS.milliseconds) {
                    CalendarSyncCoordinator(applicationContext).applyRemoteConfigFromWatch(latest)
                }
            }
        }
    }

    companion object {
        private const val TAG = "MobileWearListener"
        private const val SYNC_TIMEOUT_MILLIS = 15_000L
    }
}
