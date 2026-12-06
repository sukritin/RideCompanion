# Ride Companion — notes for Claude Code

**Start here:** `docs/build-plan.md` (problem, decisions, architecture, roadmap, gestures, later phases) and `docs/design/` (screen images + HTML specs). `docs/phase-1.md` is the current scope.

Android launcher that turns a spare phone into a motorcycle dashboard. Owner rides in India with a Cardo intercom.

## Product decisions (already settled)

- **Google Maps only, strictly.** Never draw our own map or route. Start navigation with the `google.navigation:` intent, `mode=l` (two-wheeler). Route, ETA and traffic come from Google Maps itself.
- **Touch-first, built for gloves.** No physical handlebar buttons are planned. Targets ≥ 56 dp, main actions 72–96 dp, actions fire on release.
- **Controls on the LEFT.** The right hand is on the throttle; the left hand is free. Design "C1": a left panel docked beside the live Google Maps app.
- **Material 3 look**, dark tonal theme from one green seed (`#8DD88C` primary). Modular cards: Status, Where to, Media, Favourites.
- **Safety lock is lenient.** Levels Off / Gentle (default) / Strict. Gentle never blocks; it asks "Continue?" once when typing at speed.
- **Lean.** One foreground service, no polling, plain Views for the overlay, minimal libraries; the phone is low-RAM and Google Maps needs the memory.

## Phases

1. **Maps, music, calls** ← current. See `docs/phase-1.md` for scope and done criteria.
2. Ride controls polish: device-owner kiosk, overlay tuning, Cardo status.
3. Voice and spoken alerts (Ride Companion's own commands).
4. Group riding: rider locations via Firebase Realtime Database (free plan), Riders card in the left panel, optional Maps SDK riders view. Google Maps app can't show our pins.
5. Beyond the phone: dedicated receiver unit (Android Auto projection, Raspberry Pi 4 → Radxa Zero 3W), LoRa 865–867 MHz offline tracking, helmet HUD.

## Code layout

- `core/` plain Kotlin, no Android imports. Actions, `GestureMap`, `SafetyPolicy`, adapter interfaces, `RideController`. Unit tests here.
- `adapters-android/` implementations: `GoogleMapsNavigation`, `MediaSessionControl` (+ `RideNotificationListener`), `TelecomCallControl`, `TtsSpeaker`.
- `app/` `LauncherActivity` (home screen + setup), `RideService` (foreground), `OverlayPanel` (left panel screens), `RideStatus`, `RideSettings`.

New devices get a new adapters module; keep `core` device-independent.

## Build and test

```sh
./gradlew :core:test          # pure-Kotlin unit tests
./gradlew assembleDebug
./gradlew :app:installDebug   # phone connected over ADB
```

The first commit was written without compiling (no network in that session). Expect small fixes on the first build, and check `gradle/libs.versions.toml` for newer stable versions.

## Design references

- In repo: `docs/design/*.png` (final Material 3 C1 screens), `docs/design/source/*.dc.html` (exact specs), tokens in `docs/design/README.md`
- UI canvas (all directions, Material 3 C1 page): https://claude.ai/code/artifact/f518f449-4ed1-41a2-baf6-7e595fbddc37
- Build plan doc: https://claude.ai/artifact/66Sc3XXxVpnBNihWpMShTq
