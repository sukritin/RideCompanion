# Ride Companion — build plan

Current as of 6 Dec 2026. Live version with comments: https://claude.ai/artifact/66Sc3XXxVpnBNihWpMShTq
(the live doc's early "Screens and UI" table and amber colour rules predate the final design; **this file and `docs/design/` win**).

## Problem

A phone on the handlebar is a bad dashboard: vibration, heat, rain, small targets with gloves, and navigation, music, calls, Cardo and group location spread across separate apps. Commercial screens (AOOCCI, Carpuride, Chigee) cost about ₹8k–25k+, are mostly imports, and none shows your riding group on the navigation screen. Ride Companion is one affordable, glove-friendly unit for Indian riding: Google Maps, music, calls and intercom, plus the group on screen, even off-network later.

## Settled decisions

| Area | Decision |
| --- | --- |
| Navigation | **Google Maps app only.** Start with `google.navigation:q=<dest>&mode=l` (two-wheeler), `avoid=t`/`h`. Never draw our own map or route. The Google Maps app cannot show third-party pins, and does not share route/ETA. |
| Input | **Touch-first, built for gloves.** No physical buttons planned. Voice (Google Assistant) is the backup. |
| Layout | **Design C1: controls on the LEFT** (left hand is free, right is on the throttle). Left panel beside the live Google Maps app. |
| Look | Brand "instrument cluster meets the open road" in three looks: **Daylight** (default by day), **Night cluster** (dark mode) and **Classic**. See `docs/design/`. |
| Safety lock | Off / **Gentle (default)** / Strict. Gentle never blocks; it enlarges targets and asks "Continue?" once before typing at speed (> 10 km/h). |
| Footprint | One foreground service, event-driven (no polling), plain Views for the overlay, minimal libraries. The phone is low-RAM; Google Maps needs the memory. |
| Device | Phase 1 runs on the user's spare Android phone, debloated over ADB (`docs/debloat.md`). Standalone: own SIM or the main phone's hotspot. |

## Architecture

```mermaid
flowchart TD
    IN["Inputs: touch, swipes, long press, voice"] --> UI
    subgraph APP["app/"]
        UI["MainActivity · RideService · OverlayPanel"]
    end
    UI -- RideAction --> CORE
    subgraph CORE_M["core/  (plain Kotlin, device-independent)"]
        CORE["RideController · GestureMap · SafetyPolicy"]
    end
    CORE -- interfaces --> AD
    subgraph AD_M["adapters-android/"]
        AD["GoogleMapsNavigation · MediaSessionControl · TelecomCallControl · TtsSpeaker"]
    end
    AD --> MAPS["Google Maps app"]
    AD --> MUSIC["Any music player"]
    AD --> CALLS["Phone calls"]
    AD --> CARDO["Cardo (Bluetooth audio)"]
    AD -.Phase 4.-> GROUP["GroupLink: Firebase RTDB, later LoRa"]
```

A dedicated device later gets its own adapters module; `core` stays unchanged.

## Roadmap

```mermaid
flowchart TD
    P1["Phase 1 · Maps, music, calls<br/>debloat, ride app, overlay panel, Google Maps intent,<br/>media control, call screen, Where to"] --> G1{{"30-min ride, no lag,<br/>phone < 45 °C"}}
    G1 --> P2["Phase 2 · Ride controls<br/>device-owner kiosk, Cardo status, safety levels,<br/>auto start on bike power"] --> G2{{"Glove + noon<br/>sunlight tests pass"}}
    G2 --> P3["Phase 3 · Voice and alerts<br/>own voice commands, spoken alerts via Cardo,<br/>glove-touch tuning"] --> G3{{"Full ride with no<br/>missed glove taps"}}
    G3 --> P4["Phase 4 · Group riding<br/>rider locations, Riders card, regroup map,<br/>stop and fall-behind alerts"] --> G4{{"2 riders 5 km apart,<br/>alerts arrive"}}
    G4 --> P5["Phase 5 · Beyond the phone<br/>receiver unit, LoRa offline tracking, helmet HUD"] --> G5{{"Core runs unchanged<br/>on the receiver unit"}}
```

A phase starts only after the previous gate passes on a real ride. **We are in Phase 1.** Scope and done criteria: `docs/phase-1.md`.

## Interaction and accessibility

Ride Companion's gestures work **only on its own left panel**. The map side is the real Google Maps app and keeps its own gestures (pan, pinch, tap); an overlay cannot add gestures there without blocking Maps.

| Gesture | Where | Action |
| --- | --- | --- |
| Tap big play button | Media card | Play / pause |
| Swipe right / left | Anywhere on the panel (Media card in Phase 1 code) | Next / previous track |
| Swipe up / down | Panel | Music screen / back to riding screen |
| Long press (~1 s) | Panel | Voice assistant |
| Tap Where to? / its mic | Where to card | Destination screen / speak a destination |
| Long press | Favourite | Call (single tap shows "Hold to call") |
| Tap Answer / Decline | Call screen | Pick up / reject (Decline sits lower, apart) |
| Swipe down | Caller card while ringing | Decline / silence |

Reliability with gloves and bumps (starting values, tune in road tests): actions fire on release; ignore touches under ~80 ms (rain, vibration); while moving, ignore single taps within ~10 mm of the screen edge; turn on the phone's glove mode where offered; spoken confirmation through the Cardo ("Paused", "Calling Rahul"); targets 56–96 dp, ≥ 8 dp apart; dark high-contrast theme at max brightness.

## Screens (Phase 1)

The panel slides out over Google Maps from a handle on the left edge (one width, 400 dp) and folds away by itself.

| # | Screen | Panel | Image |
| --- | --- | --- | --- |
| 1 | Riding | Speed and status, route sign (or Where to), music, crew | `design/panel/riding.png` |
| 2 | Music | Big track, progress, controls, which app is playing | `design/panel/music.png` |
| 3 | Incoming call | Caller in a gauge ring, ANSWER, DECLINE apart below; navigation keeps running | `design/panel/incoming-call.png` |
| 4 | Where to | "Search in Google Maps" bar + mic, saved and recent places | `design/panel/where-to.png` |
| 5 | Ready to ride | Destination and RIDE THERE (route options are Google Maps' own) | `design/panel/ready-to-ride.png` |

Exact sizes, colours and spacing are in the `.dc.html` next to each image (HTML mockups; read them as specs). Colours come
from the look (`design/looks/`). The map in the mockups is a placeholder for the live Google Maps app.

## Later phases — decisions so far

**Group riding (Phase 4, to discuss further)**
- Channel: mobile network first; LoRa 865–867 MHz (licence-free in India) as the offline fallback; 2.4 GHz mesh rejected (short range through bodies/bikes, needs relays, Android background limits).
- Backend: no own server. Firebase **Realtime Database** on the free Spark plan (100 simultaneous connections; billed by data, not writes — Firestore's 20K writes/day could run out on long rides). FCM for alerts when the app is closed.
- Display: the Google Maps app can't show our pins. Options: riders also use Google Maps' own location sharing (avatars on the main map); a **Riders card** in the left panel (distance + direction); an optional regroup map using Maps SDK for Android (mobile map loads are free, billing account required).

**Dedicated hardware (Phase 5)**
- Cheapest full-Google-Maps route = an Android Auto receiver, like AOOCCI units: the phone runs Maps and projects H.264 over 5 GHz Wi-Fi; the unit decodes, sends touches back, and plays audio to the helmet over a second Bluetooth link.
- Prototype: Raspberry Pi 4 (2 GB) + Crankshaft/OpenAuto (aasdk), wired first; wireless via aa-proxy-rs. Production candidate: Radxa Zero 3W (RK3566, H.264 decode, Wi-Fi 6, BT 5.4). Extra USB Bluetooth dongle for the Cardo link.
- Catch: open-source receivers rely on extracted head-unit certificates Google can block; fine for personal use, risky to sell.
- Skip Jetson Nano (overkill, hot, heavy OS). ESP32 tier only for helmet HUD / LoRa, not for Maps.
- Rider-pin overlay on top of the projected Android Auto screen is possible on our own firmware — a differentiator.

**Helmet HUD (Phase 5)**
- Glance info only (turn, speed, group alerts), not full Maps. Clip-on module (don't modify BIS-certified helmets). Image focused ~3 m ahead with a combiner. Prototype: ESP32-C3/S3 + 0.5–1" micro-OLED + beam splitter + LiPo. Market reference: Shoei GT-Air 3 Smart (€1,199), EyeLights Eye-Ride (€499).

## Open questions

- Group backend detail and rider identity (join by code?) — Phase 4.
- Device owner from day one (needs a factory reset) or in Phase 2.
- Music: support any player (current code) or tune for YT Music / Spotify.
- Panel width vs Google Maps' own top-left turn card under the overlay — check on the ride phone.
