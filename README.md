# RunFitVoice

[English](README.md) | [日本語](README.ja.md)

An Android app that reads aloud your Fitbit workout notifications (**distance, elapsed time, and heart rate**) and the **current time** simply by pressing the "Previous Track" button on your Bluetooth earbuds while running.

Designed to work without interrupting music playback (such as YouTube Music), it uses a **power-saving architecture that stays active only during outdoor workouts** (while Fitbit's `Connected GPS` notification is present). It requires no `INTERNET` permission—all processing is completed 100% locally on your device.

---

## Key Features

- **On-Demand Audio Cues:** Press the "Previous Track" button (`KEYCODE_MEDIA_PREVIOUS`) on your Bluetooth earbuds to hear the latest data announced in order: **Distance → Elapsed Time → Heart Rate (optional) → Current Time (optional)**, with a 0.5-second pause between each segment.
- **Customizable Readout Items:** Toggle the following options anytime via checkboxes in the app:
  - **Announce Heart Rate** (Default: ON)
  - **Announce Current Time (24-hour format)** (Default: OFF / e.g., "19:15")
- **English & Japanese Support:** Automatically switches both the app UI and TTS language (`Locale.US` / `Locale.JAPAN`) based on your device locale, and parses both English and Japanese Fitbit workout notifications (supporting `km` and `mi` / `miles`).
- **Guided Setup UI & Test Mode:**
  - Includes a checklist that automatically detects the status of the 4 required permissions/settings and links directly to each Android settings screen.
  - Displays the current service state (Idle / Active) and lets you run a **Test Announcement** before heading out for a run.
- **Seamless Coexistence with YouTube Music:**
  - Automatically pauses music during the announcement and resumes playback right after speech finishes.
  - Passes "Play/Pause" and "Next Track" button presses straight through to your music app.
- **Screen-Off Support:** Only when the button is pressed while the screen is off, the app temporarily wakes the screen so Fitbit's custom notification view can re-render, extracts and reads the updated data, and immediately releases the WakeLock so your normal lock-screen timeout turns the screen back off.
- **Active Only During Workouts (No False Triggers & Zero Idle Drain):** Starts the foreground service and media-button monitoring only when Fitbit's `Connected GPS` notification appears, and goes completely dormant once it disappears. Step-goal or post-workout auto-detected notifications will not trigger it.

---

## Prerequisites & Limitations

- **Requires Connected GPS:** Active/idle state detection relies on Fitbit's `Connected GPS` notification (a notification containing `connected gps`). It will not auto-start for indoor workouts (such as treadmills) or modes using tracker-only built-in GPS without the Connected GPS notification.
- **Supported Environment:** Supports both English (default) and Japanese locales—automatically switching the UI and TTS language (`Locale.US` / `Locale.JAPAN`) according to your device locale, and parsing both English and Japanese Fitbit (`com.fitbit.FitbitMobile`) workout notifications (`km` and `mi` / `miles`). Verified on Android 14+ devices (Samsung Galaxy).

---

## Architecture

The app consists of two classes: `MainActivity` (settings & status UI) and `FitbitReaderService` (`NotificationListenerService` for background monitoring).

1. **Active State Management & Freeze Prevention via `Connected GPS` Notification**
   - Monitors the presence of Fitbit's `Connected GPS` notification via `onNotificationPosted` / `onNotificationRemoved`. Because its `Extras` text remains intact even when the screen is off, workout start and end states can be tracked reliably.
   - Runs as a foreground service (`FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`) only while active to prevent the OS (Doze mode) from freezing the process when the screen is off.
2. **Media Button Priority Reclaim & Passthrough via 80ms Silent Pulse**
   - While active, loops a 16KB silent buffer using `AudioTrack` (`MODE_STATIC`) to keep `MediaSessionCompat` active.
   - When YouTube Music starts playback or skips a track (`MediaController.Callback`), the silent track calls `pause()` and resumes `play()` **80ms later** to reclaim top priority for OS media button routing.
   - Assigns only `PREVIOUS` to voice readout and forwards `NEXT` / `PLAY_PAUSE` to the external music app via `MediaSessionManager`.
3. **Screen Wake & On-Demand Custom View (`RemoteViews`) Parsing**
   - Because Fitbit stops updating its workout notification's `RemoteViews` while the screen is off, pressing the button acquires `SCREEN_BRIGHT_WAKE_LOCK or ACQUIRE_CAUSES_WAKEUP` and waits up to 1.5 seconds for the notification to refresh.
   - Inflates the Fitbit notification's `RemoteViews` into a virtual `FrameLayout` (`rv.apply()`), excludes `DateTimeView` (to avoid misreading notification timestamps), and extracts/formats text via regex in priority order: `contentDescription` → `TextView` → `Extras`.
4. **Music Pause, TTS Announcement & Auto-Resume**
   - Builds the announcement according to `SharedPreferences`, calls `pause()` if external music is playing, and calls `play()` on completion (`UtteranceProgressListener.onDone`). A safety timer extended at each utterance prevents premature resume on longer readouts, with an 8-second fallback after the last utterance starts if a callback is missed.

---

## Required Permissions (`AndroidManifest.xml`)

This app does **not** request the `INTERNET` permission or `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.

| Permission | Purpose |
| :--- | :--- |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Monitor/read Fitbit notifications and control external music apps via `MediaSessionManager` |
| `POST_NOTIFICATIONS` | Display the foreground notification on Android 13+ and stabilize WakeLock screen-wake behavior |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Run as a foreground service only during active workouts to prevent OS process freezing |
| `WAKE_LOCK` | Temporarily wake the display when the button is pressed with the screen off |
| `TURN_SCREEN_ON` | Special permission required on Android 14+ to turn on the screen from the background |

---

## Setup Instructions

Download the latest pre-built APK from the [Releases](https://github.com/wapster1114/RunFitVoice/releases) page and install it on your device.

After installing the APK, open **RunFitVoice** and complete the **4 initial setup items** from top to bottom (returning to the app automatically re-checks each status):

1. **Allow App Notifications**
   - Grant permission using the in-app button.
2. **Allow Notification Access**
   - After confirming the explanation dialog, toggle **RunFitVoice** ON in Android's "Notification Access" list (a startup voice cue will play immediately).
   - *Note (sideloading):* If the toggle is greyed out after direct APK installation, open **App info** from the bottom of the app screen, tap the **︙** menu in the top-right corner, and select **Allow restricted settings** first.
3. **Allow "Turn Screen On"**
   - Open **Special access → Turn screen on** via the button and toggle **RunFitVoice** ON.
4. **Set Battery to "Unrestricted"**
   - Open **Battery → Unrestricted** via the button to prevent the OS from putting the app to sleep during long idle periods.

Once the top status card shows **Ready**, tap **Test Announcement** at the bottom to verify audio playback and your selected items.

### Recommended Device Settings (Samsung Galaxy / Optional)
- **Show Lock Screen Notification Details:** Ensure **Settings → Lock screen and AOD → Lock screen notifications** is set to show details (or enabled for Fitbit).
- **Prevent Accidental Touches:** Enable **Settings → Display → Accidental touch protection** to avoid unintended touches in your pocket or pouch during brief screen wake-ups.

---

## Customization

### In-App Settings
Open the app and toggle the checkboxes for immediate effect:
- Announce Heart Rate (ON / OFF)
- Announce Current Time in 24-hour format (ON / OFF)

### Tuning Code Constants
To fine-tune timing behavior, edit the `companion object` in `FitbitReaderService.kt`:

```kotlin
const val PAUSE_BETWEEN_SEGMENTS_MS = 500L                // Pause between segments (ms)
private const val CONNECTED_GPS_KEYWORD = "connected gps" // Notification keyword to trigger active mode
private const val WAKE_CHECK_FIRST_MS = 600L              // First check wait time after screen wake
private const val WAKE_CHECK_FINAL_MS = 1500L             // Final timeout after screen wake
```

To adjust speech rate, add the following right after `tts.language = resolveTtsLocale()` inside `onInit()` (`resolveTtsLocale()` automatically selects `Locale.JAPAN` when the device language is Japanese and `Locale.US` otherwise):

```kotlin
tts.setSpeechRate(1.1f) // 1.0f is default
```

---

## Build

Build a debug APK via GitHub Actions or local Gradle:

```bash
./gradlew :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

---

## Disclaimer & License

- This is an unofficial tool created for a personal setup (Samsung Galaxy / Fitbit app). Updates to the Fitbit app or Android OS may break functionality.
- [MIT License](LICENSE)
