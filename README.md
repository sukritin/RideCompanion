# Ride Companion

A rider-first Android app that turns a phone (and later a dedicated handlebar unit) into a motorcycle dashboard: full **Google Maps**, **music** and **calls**, touch-friendly with gloves, controls on the **left** for the free hand.

## Phase 1 scope

| Feature | How |
| --- | --- |
| App | A normal app with an icon; the phone keeps its own home screen. Start riding / End ride; a ride resumes by itself after a restart |
| Google Maps | The real Google Maps app, started by `google.navigation:` intent in two-wheeler mode (`mode=l`) |
| Left control panel | Overlay window (`SYSTEM_ALERT_WINDOW`) docked on the left of Google Maps — design C1 |
| Music | Any player, via `NotificationListenerService` + `MediaController` |
| Calls | Incoming call card with Answer / Decline (`TelecomManager`), favourites to call out |

Not in Phase 1: rider tracking, voice commands, LoRa, HUD, device-owner kiosk.

## Modules

```
core/              Pure Kotlin. Actions, ride state, safety levels, adapter interfaces. No Android code.
adapters-android/  Android implementations of the core interfaces (Maps intent, media sessions, telecom).
app/               Main screen (start/end ride, setup), foreground RideService, left-panel overlay, UI.
```

Moving to dedicated hardware later means adding a new adapters module, not rewriting the app.

## Build

1. Open the folder in Android Studio (Ladybug or newer) and let it sync, or run `./gradlew assembleDebug` (Gradle 8.14 wrapper included).
2. Install on the ride phone: `./gradlew :app:installDebug`. Run the core tests with `./gradlew :core:test`.
3. On the phone, grant: **Display over other apps**, **Notification access** (for music, and to read Google Maps' next turn and ETA), **Phone** and **Contacts**.
4. Open **Ride Companion** from its app icon and tap **Start riding**.

Or let `phone-setup/ride-setup.sh` do all of this (see [`phone-setup/README.md`](phone-setup/README.md)).

You need JDK 17 and an Android SDK; point `local.properties` at it (`sdk.dir=/path/to/sdk`). Places, favourites and the safety level are on Ride Companion's screen, next to Start riding (or Back to map and End ride during a ride).

Dependency versions in `gradle/libs.versions.toml` build as they are; bump them to the latest stable if Android Studio suggests it.

## Docs

- [`docs/phase-1.md`](docs/phase-1.md) — screens, gestures and done criteria for Phase 1
- [`docs/architecture.md`](docs/architecture.md) — layers and adapters
- [`docs/debloat.md`](docs/debloat.md) — preparing the ride phone over ADB
