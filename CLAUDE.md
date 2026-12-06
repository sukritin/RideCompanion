# Ride Companion — notes for Claude Code

**Start here:** `docs/build-plan.md` (problem, decisions, architecture, roadmap, gestures, later phases) and `docs/design/` (design standard: mockup images + HTML specs). `docs/phase-1.md` is the current scope.

Android app that turns a spare phone into a motorcycle dashboard. Owner rides in India with a Cardo intercom.

## Product decisions (already settled)

- **Google Maps only, strictly.** Never draw our own map or route. Start navigation with the `google.navigation:` intent, `mode=l` (two-wheeler). Route, ETA and traffic come from Google Maps itself.
- **Touch-first, built for gloves.** No physical handlebar buttons are planned. Targets ≥ 56 dp, main actions 72–96 dp, actions fire on release.
- **Controls on the LEFT.** The right hand is on the throttle; the left hand is free. Design "C1" screens, now **map first**: Google Maps fills the screen, Ride Companion waits as a slim handle on the left edge and its panel slides out over the map only when used (auto-hides; calls open it by themselves). Decided 6 Dec 2026 after the first phone run: a docked panel left the map too small. Split-screen was tested and works, but only at 50/50 on this phone.
- **Brand: "instrument cluster meets the open road"** (`docs/design/brand.md`): Barlow / Barlow Condensed, round ignition button, highway-sign boards, lane dashes, rider-to-rider voice. Three looks, picked in Garage > Look: **Daylight** (warm white, ink, safety orange), **Night cluster** (black and amber) and **Classic** (the original green and black); **Auto** (default) follows the phone's light / dark mode. Layouts only use colour roles (`?attr/rc…`, `res/values/attrs.xml`), never colours; `Looks.kt` picks the theme. The panel over Maps uses the brand too (decided 6 Dec 2026, "panel" page of the design canvas): Where to is a search bar plus one list of places, Ready to ride is just the destination and RIDE THERE (avoid tolls / highways are left to Google Maps' own route options), the call screen puts the caller in a gauge ring with DECLINE kept apart below ANSWER.
- **Safety lock is lenient.** Levels Off / Gentle (default) / Strict. Gentle never blocks; it asks "Continue?" once when typing at speed.
- **Lean.** One foreground service, no polling, plain Views for the overlay, minimal libraries; the phone is low-RAM and Google Maps needs the memory.

- **Not the home screen.** Ride Companion is a normal app the rider opens; the phone keeps its own launcher (decided 6 Dec 2026). A ride lasts from Start riding to End ride and survives restarts. A locked-down kiosk stays a Phase 2 option.

## Phases

1. **Maps, music, calls** ← current. See `docs/phase-1.md` for scope and done criteria.
2. Ride controls polish: device-owner kiosk, overlay tuning, Cardo status.
3. Voice and spoken alerts (Ride Companion's own commands).
4. Group riding ← built ahead of the Phase 1 road test (6 Dec 2026), see `docs/phase-4.md`: onboarding (rider name, mobile, share it), groups by code / link / QR, riders strip and Riders screen in the panel, fell-behind / stopped alerts, regroup, SOS. Firebase Realtime Database + anonymous sign-in (free Spark plan, project `ridecompanion-c53f1`, rules in `database.rules.json`). Google Maps app can't show our pins; riders may add Maps' own location sharing.
5. Beyond the phone: dedicated receiver unit (Android Auto projection, Raspberry Pi 4 → Radxa Zero 3W), LoRa 865–867 MHz offline tracking, helmet HUD.

## Code layout

- `core/` plain Kotlin, no Android imports. Actions, `GestureMap`, `SafetyPolicy`, adapter interfaces, `RideController`; group rides in `Group.kt` (`GroupLink`, `GroupCode`, `Geo`, `BeaconSchedule`, `GroupWatch`). Unit tests here.
- `adapters-android/` implementations: `GoogleMapsNavigation`, `MediaSessionControl` (+ `RideNotificationListener`), `TelecomCallControl`, `TtsSpeaker`, `FirebaseGroupLink`.
- `app/` `MainActivity` (home, design A "Ignition": readiness, RIDE/MAP, sign boards, End ride), `GarageActivity` (rail of Places / Crew / Safety / Access: places as sign boards, favourites from contacts, safety lock, permissions), `RideScreens` (hides the panel while any Ride Companion screen is visible), `Readiness`, `IgnitionButton`, `BootReceiver` (resumes a ride after a restart), `RideService` (foreground), `OverlayPanel` (left panel screens: riding, music, where to, ready to ride, call, riders, group alert, regroup, SOS), `PanelRoot` (swipes, short-press filter, taps on the map side), `RideStatus`, `RideSettings`, `OnboardingActivity` (first run + `RiderForm`), `GroupActivity` (start / join / share, join links), `GroupSession` (the one group link), `GroupRide` (beacon, alerts, prompts during a ride), `RotationLock` (optional landscape lock during a ride via the phone's rotation setting, restored after).

New devices get a new adapters module; keep `core` device-independent.

## Phone setup

`phone-setup/ride-setup.sh` (with `phone-setup/README.md`) sets up a rider's phone end to end: optional debloat (rider picks the apps), build, install with permissions and home role, places and favourites, riding settings (hidden navigation bar and status icons), start. Agents: follow the README's "For agents" section (also the `setup-ride-phone` skill).

## Build and test

```sh
./gradlew :core:test          # pure-Kotlin unit tests
./gradlew assembleDebug
./gradlew :app:installDebug   # phone connected over ADB
./gradlew :app:assembleRelease # signed, shrunk APK: needs keystore.properties (git-ignored; README 'Release build')
```

The release key lives outside the repo (`keystore.properties` points to it). A release and a debug build can't be installed over each other (different signatures).

The project builds, lints clean and passes `:core:test`. First run on a phone (Motorola Edge 40 Neo, Android 15, 6 Dec 2026): all five screens render to the design and panel gestures work. Not yet tried on a device: music with a real player, calls, and navigation with a network. Needs JDK 17 and an Android SDK (`local.properties` with `sdk.dir=...`, not checked in).

Testing over ADB: the panel drops presses under 20 ms, so `adb shell input tap` is ignored on it; use `input swipe x y x y 150`. A debug build's settings can be written with `run-as app.ridecompanion` (`shared_prefs/ride_settings.xml`).

The panel is inflated in `RideService` with the framework inflater, not AppCompat: use `android:tint` / `android:drawableStart` in panel layouts (the matching lint checks are disabled in `app/build.gradle.kts`).

## Design references

- In repo: `docs/design/` is the standard: `looks/`, `home/`, `panel/`, each `name.png` rendered from its `name.dc.html` spec (index in `docs/design/README.md`; old Material 3 screens in `archive/`). App screenshots for the README: `docs/screenshots/` (map, streets and contacts blurred; the repo is public).
- Current design canvases: home, Garage and panel https://claude.ai/artifact/M5y3cQ7gmKezVpFXwcSPTR; looks https://claude.ai/artifact/9AmCs1xuc7ZZ6K86o39MuH; group rides and onboarding https://claude.ai/artifact/SUXNptXrhYyAgfitF4RZ3s
- First UI canvas (all early directions, Material 3 C1 page): https://claude.ai/code/artifact/f518f449-4ed1-41a2-baf6-7e595fbddc37
- Build plan doc: https://claude.ai/artifact/66Sc3XXxVpnBNihWpMShTq
