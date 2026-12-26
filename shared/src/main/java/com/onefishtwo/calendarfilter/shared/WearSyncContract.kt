package com.onefishtwo.calendarfilter.shared

import kotlinx.serialization.json.Json

/**
 * Shared Wearable Data Layer paths, keys, capabilities, and serialization config used by both
 * the Android phone companion (`:mobile`) and Pixel Watch 4 app (`:wear`).
 */
object WearSyncContract {
    const val PATH_PREFIX = "/calendar-filter"
    const val PATH_CALENDARS = "/calendar-filter/calendars"
    const val PATH_CONFIG = "/calendar-filter/config"
    const val PATH_EVENTS = "/calendar-filter/events"

    const val MSG_REQUEST_SYNC = "/calendar-filter/request-sync"
    const val MSG_UPDATE_CONFIG = "/calendar-filter/update-config"
    const val MSG_SYNC_ERROR = "/calendar-filter/sync-error"

    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_UPDATED_AT = "updated_at_epoch_millis"

    const val CAPABILITY_PHONE_APP = "calendar_filter_phone_app"
    const val CAPABILITY_WEAR_APP = "calendar_filter_wear_app"

    /**
     * Wearable DataItem has a hard 100 KB limit. Keep serialized payloads comfortably below that
     * limit to leave room for DataMap framing overhead.
     */
    const val MAX_EVENTS_PAYLOAD_BYTES = 85_000
}

object WearSyncJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }
}
