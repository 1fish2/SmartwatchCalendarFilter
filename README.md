# Smartwatch Calendar Filter (Pixel Watch 4 + Android Companion)

**Calendar: Watch Filter** companion apps for Wear OS and Android apps let you view select events on your smartwatch without scrolling through shared family calendars. (You can still see all your calendars in Wear OS Calendar app.)

The smartwatch app shows your selected upcoming events, while the phone provides access to the CalendarProvider database and an easier UI to select calendars and adjust settings.

## First-Time Setup

1. Open **Watch Calendar Filter** on your Android phone and grant `READ_CALENDAR` permission. 
2. Toggle which calendars to sync on the **Calendars** tab (or open **Calendars** on your Pixel Watch 4 to toggle them from your wrist).
3. The first time you enable viewing a shared (not owned) calendar, it might ask you to grant `WRITE_CALENDAR` permission.
4. (Optionally) add the **Next Filtered Event** complication to your Pixel Watch 4 watch face. (This is the fast way to view your next event. Tap to see your upcoming events on select calendars.)

* View the filtered event list by tapping the **Next Filtered Event** complication or opening the **Calendar Filter** app.

## Modules

- `:shared` — Shared Kotlin serialization models (`PhoneCalendar`, `SyncedCalendarEvent`, `CalendarFilterConfig`), Data Layer contract paths (`WearSyncContract`), and pure filtering / 100 KB payload-budgeting engine (`CalendarFilterEngine`).
- `:mobile` — Android phone companion app (`com.onefishtwo.calendarfilter`):
  - Queries phone calendars (`CalendarContract.Calendars`) and expanded occurrences (`CalendarContract.Instances`).
  - **Calendars (Settings) tab**: Group phone calendars by account with per-calendar toggle switches, Select All / Clear All, Sync Window selector (7 / 14 / 30 days), and All-day event toggle.
  - **Preview tab**: Inspect the exact filtered agenda syncing to the watch.
  - Automatic updates via `ContentObserver`, 15-minute `WorkManager` periodic sync (`CalendarSyncWorker`), and background `WearableListenerService` (`MobileWearListenerService`).
- `:wear` — Pixel Watch 4 Wear OS app (`com.onefishtwo.calendarfilter`), built with Wear Compose Material 3 (`1.7.2`) and Navigation 3 (`SwipeDismissableSceneStrategy`):
  - **Filtered Agenda** screen: Upcoming events from selected phone calendars grouped by date, with manual **Sync Now** and tap-for-details.
  - **Sync Calendars (Settings)** screen on the watch: Toggle any phone calendar, cycle sync window (7 / 14 / 30 days), or toggle all-day events directly from the watch; changes sync back to the phone and trigger immediate re-filtering.
  - **Watch Face Complication** (`NextFilteredEventComplicationService`): `SHORT_TEXT` and `LONG_TEXT` complication showing the next upcoming event from your selected calendars.
  - Local offline persistence via Jetpack DataStore (`WearLocalStore`).

## Build & Install

Both `:mobile` and `:wear` use the identical `applicationId` (`com.onefishtwo.calendarfilter`) and must be signed with the same debug or release keystore so Play Services Wearable Data Layer allows communication between phone and watch.

```bash
# Build debug APKs then run unit tests
./gradlew assembleDebug testDebugUnitTest

# Install phone companion APK on connected Android phone
adb -s <PHONE_SERIAL> install -r mobile/build/outputs/apk/debug/mobile-debug.apk

# Install Wear OS APK on Pixel Watch 4 (via wireless ADB debugging)
adb -s <WATCH_IP_PORT> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

## Development tips

```bash
# Pair adb to a watch:
adb pair <IP_ADDRESS>:<PORT>

# Reconnect with the watch:
adb connect <IP_ADDRESS>:<PORT>

# On mobile, list available calendars and their sync status in this format:
#    Row: 4 _id=5, calendar_displayName=Holidays in United States, sync_events=1
adb -s <SERIAL> shell content query --uri content://com.android.calendar/calendars --projection _id:calendar_displayName:account_type:sync_events

# Update a calendar to turn on sync_events
adb -s <SERIAL> shell content update --uri content://com.android.calendar/calendars --where "_id=5" --bind sync_events
```
