# Smartwatch Calendar Filter (Pixel Watch 4 + Android Companion)

A multi-module Wear OS (Pixel Watch 4) and Android companion app that filters which of your Android phone's calendars sync to your watch, with a two-way synced **Settings** screen on **both the phone and the Pixel Watch 4**.

## Why a Companion Sync App?

Android and Wear OS do not expose a public API for third-party apps to modify Google Calendar's built-in system sync filter. Instead, this app reads your phone's calendars via `CalendarContract`, filters occurrences to your selected calendars, and replicates only the selected calendars and upcoming events to your Pixel Watch 4 via the Google Play Services **Wearable Data Layer API** (`DataClient` + `MessageClient`).

## Modules

- `:shared` — Shared Kotlin serialization models (`PhoneCalendar`, `SyncedCalendarEvent`, `CalendarFilterConfig`), Data Layer contract paths (`WearSyncContract`), and pure filtering / 100 KB payload-budgeting engine (`CalendarFilterEngine`).
- `:mobile` — Android phone companion app (`com.smartwatch.calendarfilter`):
  - Queries phone calendars (`CalendarContract.Calendars`) and expanded occurrences (`CalendarContract.Instances`).
  - **Calendars (Settings) tab**: Group phone calendars by account with per-calendar toggle switches, Select All / Clear All, Sync Window selector (7 / 14 / 30 days), and All-day event toggle.
  - **Preview tab**: Inspect the exact filtered agenda syncing to the watch.
  - Automatic updates via `ContentObserver`, 15-minute `WorkManager` periodic sync (`CalendarSyncWorker`), and background `WearableListenerService` (`MobileWearListenerService`).
- `:wear` — Pixel Watch 4 Wear OS app (`com.smartwatch.calendarfilter`), built with Wear Compose Material 3 (`1.7.2`) and Navigation 3 (`SwipeDismissableSceneStrategy`):
  - **Filtered Agenda** screen: Upcoming events from selected phone calendars grouped by date, with manual **Sync Now** and tap-for-details.
  - **Sync Calendars (Settings)** screen on the watch: Toggle any phone calendar, cycle sync window (7 / 14 / 30 days), or toggle all-day events directly from the watch; changes sync back to the phone and trigger immediate re-filtering.
  - **Watch Face Complication** (`NextFilteredEventComplicationService`): `SHORT_TEXT` and `LONG_TEXT` complication showing the next upcoming event from your selected calendars.
  - Local offline persistence via Jetpack DataStore (`WearLocalStore`).

## Build & Install

Both `:mobile` and `:wear` use the identical `applicationId` (`com.onefishtwo.calendarfilter`) and must be signed with the same debug or release keystore so Play Services Wearable Data Layer allows communication between phone and watch.

```bash
# Build debug APKs and run unit tests
./gradlew assembleDebug testDebugUnitTest

# Install phone companion APK on connected Android phone
adb -s <PHONE_SERIAL> install -r mobile/build/outputs/apk/debug/mobile-debug.apk

# Install Wear OS APK on Pixel Watch 4 (via wireless ADB debugging)
adb -s <WATCH_IP_PORT> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

## First-Time Setup

1. Open **Watch Calendar Filter** on your Android phone and grant `READ_CALENDAR` permission.
2. Toggle which calendars to sync on the **Calendars** tab (or open **Calendars** on your Pixel Watch 4 to toggle them from your wrist).
3. Optionally add the **Next Filtered Event** complication to your Pixel Watch 4 watch face.
