# Ride Companion

A rider-first Android launcher that turns a phone (and later a dedicated handlebar unit) into a motorcycle dashboard: full **Google Maps**, **music** and **calls**, touch-friendly with gloves, controls on the **left** for the free hand.

## Phase 1 scope

| Feature | How |
| --- | --- |
| Launcher | Replaces the home screen (`CATEGORY_HOME`), landscape only |
| Google Maps | The real Google Maps app, started by `google.navigation:` intent in two-wheeler mode (`mode=l`) |
| Left control panel | Overlay window (`SYSTEM_ALERT_WINDOW`) docked on the left of Google Maps — design C1 |
| Music | Any player, via `NotificationListenerService` + `MediaController` |
| Calls | Incoming call card with Answer / Decline (`TelecomManager`), favourites to call out |

Not in Phase 1: rider tracking, voice commands, LoRa, HUD, device-owner kiosk.

## Modules

```
core/              Pure Kotlin. Actions, ride state, safety levels, adapter interfaces. No Android code.
adapters-android/  Android implementations of the core interfaces (Maps intent, media sessions, telecom).
app/               Launcher activity, foreground RideService, left-panel overlay, UI.
```

Moving to dedicated hardware later means adding a new adapters module, not rewriting the app.

## Build

1. Open the folder in Android Studio (Ladybug or newer) and let it sync, or run `./gradlew assembleDebug` (Gradle 8.14 wrapper included).
2. Install on the ride phone: `./gradlew :app:installDebug`. Run the core tests with `./gradlew :core:test`.
3. On the phone, grant: **Display over other apps**, **Notification access** (for music), **Phone** and **Contacts**.
4. Press Home and pick **Ride Companion** as the default launcher.

Dependency versions in `gradle/libs.versions.toml` were chosen without a network check; bump them to the latest stable if Android Studio suggests it.

## Docs

- [`docs/phase-1.md`](docs/phase-1.md) — screens, gestures and done criteria for Phase 1
- [`docs/architecture.md`](docs/architecture.md) — layers and adapters
- [`docs/debloat.md`](docs/debloat.md) — preparing the ride phone over ADB
