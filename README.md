# Ride Companion

A rider-first Android app that turns a phone (and later a dedicated handlebar unit) into a motorcycle dashboard: full **Google Maps**, **music** and **calls**, touch-friendly with gloves, controls on the **left** for the free hand.

[![Download APK for Android 9 and newer](docs/badges/download-apk.svg)](https://github.com/sukritin/RideCompanion/releases/latest/download/RideCompanion.apk)

Latest version, free, no Play Store needed: [how to install](#install-the-app-no-computer-needed) · [all releases](https://github.com/sukritin/RideCompanion/releases)

![Ride Companion home in the Daylight look](docs/screenshots/daylight-home.png)

## How it works

Google Maps keeps the whole screen. Ride Companion waits as a slim handle on the left edge; tap or swipe it and a panel slides out over the map for music, a new destination or calls, then slides away by itself. Calls open it on their own.

| Riding panel over Google Maps | Music |
| --- | --- |
| ![Riding panel](docs/screenshots/daylight-panel.png) | ![Music panel](docs/screenshots/daylight-music.png) |
| **Where to** (search Google Maps or pick a place) | **Ready to ride** (one tap to start the route) |
| ![Where to](docs/screenshots/daylight-where-to.png) | ![Ready to ride](docs/screenshots/daylight-ready-to-ride.png) |

Gestures on the panel: swipe **right** for the next track, **left** for the previous one, **up** for the Music screen, **down** to decline a ringing call. Hold the speed to end the ride.

### Group rides

Tap **GROUP** on the home screen to start a group and share its code, link or QR code, or to join one. During the
ride the panel's crew row becomes the riders strip: an arrow to each rider and how far away they are. Hold a rider to
call them (if they shared their number). Ride Companion says in the helmet when someone stops or falls behind, any
rider can drop a regroup point, and an SOS (hold 3 s) opens every other rider's panel. Details: [`docs/phase-4.md`](docs/phase-4.md).

| Riders strip | Riders | SOS |
| --- | --- | --- |
| ![Riders strip](docs/design/group/riding-strip.png) | ![Riders](docs/design/group/riders.png) | ![SOS](docs/design/group/sos.png) |

These are the design mockups; the group screens haven't been photographed on a phone yet.

### Three looks

**Daylight** (warm white and safety orange, readable in full sun), **Night cluster** (black and amber) and **Classic** (the original green and black). **Auto**, the default, follows the phone's light / dark mode. Pick one in **Garage > Look**.

| Night cluster home | Night cluster panel |
| --- | --- |
| ![Night cluster home](docs/screenshots/night-home.png) | ![Night cluster panel](docs/screenshots/night-panel.png) |

![Garage, Look tab](docs/screenshots/garage-look.png)

Screenshots are from a Motorola Edge 40 Neo; the live map, street names and contacts are blurred. The design mockups behind every screen are in [`docs/design/`](docs/design/README.md).

## Phase 1 scope

| Feature | How |
| --- | --- |
| App | A normal app with an icon; the phone keeps its own home screen. Start riding / End ride; a ride resumes by itself after a restart |
| Google Maps | The real Google Maps app, started by `google.navigation:` intent in two-wheeler mode (`mode=l`) |
| Left panel | Overlay window (`SYSTEM_ALERT_WINDOW`) that slides out over Google Maps from a handle on the left edge |
| Music | Any player, via `NotificationListenerService` + `MediaController` |
| Calls | Incoming call card with Answer / Decline (`TelecomManager`), three favourites from contacts to call out |
| Garage | Places, crew (favourites), safety lock, look, and the permissions the app needs |

Not in Phase 1: voice commands, LoRa, HUD, device-owner kiosk. Rider tracking arrived early as Phase 4 (group rides, above).

## Modules

```
core/              Pure Kotlin. Actions, gestures, ride state, safety levels, adapter interfaces. No Android code.
adapters-android/  Android implementations of the core interfaces (Maps intent, media sessions, telecom).
app/               Home (Ignition), Garage, foreground RideService, the left panel over Maps, looks.
```

Moving to dedicated hardware later means adding a new adapters module, not rewriting the app.

## Install the app (no computer needed)

1. On the phone, download the APK: **[Download Ride Companion (latest)](https://github.com/sukritin/RideCompanion/releases/latest/download/RideCompanion.apk)**.
   All versions and their checksums are on the [Releases page](https://github.com/sukritin/RideCompanion/releases).
2. Open it. Android asks to allow installing from this source (your browser or Files app): allow it, go back, tap
   **Install**. If Play Protect asks to scan, let it, then **Install anyway**.
3. Open **Ride Companion** and tap the gear (**Garage**). Under **Access**, allow each item:
   **Panel over Maps** (display over other apps), **Music and navigation** (notification access), and **Calls,
   contacts, location**. Android 13+ may show "Restricted setting" for notification access on sideloaded apps:
   open Settings > Apps > Ride Companion > ⋮ > **Allow restricted settings**, then try again.
4. The first run asks your rider name and number, walks through the permissions, and offers Home, Office and three
   **Crew** from your contacts. Then tap **RIDE**, or **GROUP** to ride with friends.

Needs Android 9 or newer and the Google Maps app. To hide the navigation bar and status icons as well, use the
[phone setup tool](phone-setup/README.md) from a computer.

## Build

1. Open the folder in Android Studio (Ladybug or newer) and let it sync, or run `./gradlew assembleDebug` (Gradle 8.14 wrapper included).
2. Install on the ride phone: `./gradlew :app:installDebug`. Run the core tests with `./gradlew :core:test`.
3. On the phone, grant: **Display over other apps**, **Notification access** (for music, and to read Google Maps' next turn and ETA), **Phone** and **Contacts** (Garage > Access lists them).
4. Open **Ride Companion** from its app icon and tap **RIDE**.

Or let `phone-setup/ride-setup.sh` do all of this (see [`phone-setup/README.md`](phone-setup/README.md)).

You need JDK 17 and an Android SDK; point `local.properties` at it (`sdk.dir=/path/to/sdk`). Places, crew, safety level and look are in the Garage (the gear on the home screen).

### Release build

Release APKs are shrunk (R8) and signed with the project's release key, which never goes in git:

1. Create `keystore.properties` at the repo root (it's in `.gitignore`):

   ```properties
   storeFile=/absolute/path/to/release.jks
   storePassword=...
   keyAlias=ridecompanion
   keyPassword=...
   ```

   New key: `keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias ridecompanion -keyalg RSA -keysize 4096 -validity 10000`.
   CI can set `RC_STORE_FILE`, `RC_STORE_PASSWORD`, `RC_KEY_ALIAS` and `RC_KEY_PASSWORD` instead.
2. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
3. `./gradlew :core:test :app:assembleRelease` writes `app/build/outputs/apk/release/RideCompanion-<version>.apk`.
4. Publish a GitHub release tagged `v<version>` with two copies of the APK: `RideCompanion-<version>.apk`, and
   `RideCompanion.apk`, which the README's download link points to (`releases/latest/download/RideCompanion.apk`).
   Put the SHA-256 in the release notes.

**Back up the key and its passwords.** Every update must be signed with the same key, or phones refuse to install
it over the old version. A phone with a debug build (from `installDebug` or the setup tool) needs that removed first,
since the two are signed differently. `./phone-setup/ride-setup.sh install --apk <file>` installs a release APK and
grants its permissions over USB.

Dependency versions in `gradle/libs.versions.toml` build as they are; bump them to the latest stable if Android Studio suggests it.

## Docs

- [`docs/phase-1.md`](docs/phase-1.md): screens, gestures and done criteria for Phase 1
- [`docs/phase-4.md`](docs/phase-4.md): group rides, onboarding, the Firebase backend
- [`docs/design/`](docs/design/README.md): design mockups (images and HTML specs) and the brand
- [`docs/architecture.md`](docs/architecture.md): layers and adapters
- [`docs/debloat.md`](docs/debloat.md): preparing the ride phone over ADB
