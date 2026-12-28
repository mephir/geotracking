# GeoTracking

## Purpose

GeoTracking records real-world geographic data for testing location-based services. It captures Android GPS fixes and raw GNSS satellite measurements during trips so you can replay a route and study stops, positioning errors and gaps in reception.

## Privacy

**Recordings stay on the device running GeoTracking.** The app stores them in private app storage and never sends them to a server, another device or a third party. It works offline and does not request internet access.

Exporting creates copies in a local folder you choose on the same device. GeoTracking does not upload or sync those copies. Exported files can reveal where you were and when. If you share them or use another app to sync the folder, copies can leave the device.

Clearing app data or uninstalling GeoTracking removes the private recordings. Delete exported copies separately.

## Build and record

Java Android app for Pixel 10 on GrapheneOS, minimum and target API 36. Build with JDK 21, Android SDK 36 and build tools 35.0.0 using `./gradlew :app:assembleDebug`. The first build needs Gradle and Android tooling downloads. The app uses only platform APIs.

Enable device location, choose a sampling interval and press Start while visible. Grant precise location while in use and notifications. The interval applies to both GPS fixes and raw GNSS for the entire session. The default is 1,000 ms. Fastest available requests 0 ms. Actual rates depend on Android, hardware and reception, and may differ between streams. A partial wake lock keeps the CPU available for callbacks and file writes while recording, increasing battery use. No battery exemption is requested.

Recording has no app-imposed time limit. The timer shows elapsed time. Tap **Stop recording** in the notification or the app to finish. The 30-minute lock-screen check below is a minimum test duration.

## Recording format and export

Each session uses two JSON Lines (`.jsonl`) files. Each line contains one JSON object. To export both files, select a saved session by its UTC start time, tap **Export both JSONL files** and choose a writable local folder.

New filenames include the requested sampling interval after the UTC timestamp, for example `2026-12-28_12-30-00Z_500_a1b2c3d4_gnss.jsonl`. The interval is `1000`, `500`, `200`, `100` (milliseconds) or `fastest`. Actual sampling rates may differ.

* `*_gnss.jsonl` contains one receiver clock and array of satellite signals per event. ADR means accumulated delta range.
* `*_location.jsonl` contains one GPS fix per line. Optional fields are omitted when absent.
* Match nearest `elapsedRealtimeNanos` values within the same session using 64-bit integers. Both streams use time since boot including sleep. `callbackElapsedRealtimeNanos` measures delivery on the writer thread. If the receiver lacks an elapsed timestamp, `timeSource` is `callback` and alignment is less precise. Receiver `timeNanos` and UTC are separate clocks.
* Both files include `sessionOffsetNanos = callbackElapsedRealtimeNanos - sessionStartElapsedRealtimeNanos`. The service captures one start time per recording. This offset includes callback delivery delay.

Before exporting, you can enter a filename comment of up to 256 characters. For example, `Łódź / Morning drive!` produces `2026-12-28_12-30-00Z_500_lodz_morning_drive_a1b2c3d4_location.jsonl`. Both files use the same lowercase comment, shortened if needed to fit a 255-byte filename. Leave it blank to keep the original names. Comments only appear in exported filenames.

## Local emulator

On Linux x86_64 with KVM, use Android command-line tools under `.sdk/cmdline-tools/latest` or set `ANDROID_HOME` to your SDK. Put ADB on PATH. The first launch downloads any missing emulator and selected API 36 image, then creates a Pixel 10 virtual device.

| Step | AOSP (no Play services) | Google Play |
|---|---|---|
| Boot if needed, install and launch | `make run PROFILE=aosp` | `make run PROFILE=play` |
| Boot only (optional) | `make emulator` | `make emulator PROFILE=play` |
| After pressing Start | `make mock-gps` | `make mock-gps PROFILE=play` |

Plain `make run` uses the sole connected device or starts AOSP if none is connected. With multiple devices, specify a profile. Each emulator has its own data and port (5554 for AOSP, 5556 for Play). Startup logs are in `.sdk/aosp.log` and `.sdk/play.log`. The mock route sends three location fixes two seconds apart. It does not simulate raw satellite measurements or GrapheneOS power management.

## Physical checks

With networking off and no Play Services, start outdoors and check that both counters grow. Switch apps, lock for at least 30 minutes, then remove the activity from recents. Reopen after each step and check the same session, elapsed time and increasing counts. Stop from the notification and repeat with in-app Stop. Export both files. Check each line parses, event times are nondecreasing, nearest timestamps agree within observed sampling intervals and neither stream has gaps during the locked interval. Inspect callback delays and fallback flags.

Android or GrapheneOS may limit execution under power restrictions, revoke permissions, allow notification dismissal or terminate the process. Removing the task does not request service shutdown. Force-stop, reboot and process death end recording without automatic restart. Reopen to export previous complete lines. Export skips an unfinished last line. Sudden power loss can lose unsynced data. GPS reception, raw signal availability and cadence depend on hardware and sky visibility. Offline acquisition can take longer. A running timer alone does not confirm signal reception.
