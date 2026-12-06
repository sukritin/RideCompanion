# Architecture

```
Inputs (touch, gestures, voice)
        │
        ▼
app/                 LauncherActivity · RideService · OverlayPanel (UI)
        │  RideAction
        ▼
core/                RideController · GestureMap · SafetyPolicy      ← plain Kotlin, device-independent
        │  interfaces
        ▼
adapters-android/    GoogleMapsNavigation · MediaSessionControl · TelecomCallControl · TtsSpeaker
        │
        ▼
Google Maps app · any music player · phone calls · Cardo (Bluetooth audio)
```

## Rules

- `core` has no Android imports. Everything it needs from the device goes through an interface in `core/Adapters.kt`.
- One foreground service (`RideService`) owns the ride. No polling: flows and system callbacks only.
- Plain Android Views for the overlay, to keep RAM low next to Google Maps.

## Adapters

| Interface | Phone implementation | Later |
| --- | --- | --- |
| `NavigationProvider` | Google Maps by intent (`google.navigation:`, `mode=l`) | Receiver unit: projected Android Auto |
| `MediaControl` | `MediaSessionManager` via notification access | Same |
| `CallControl` | `TelecomManager` + `PhoneStateListener` | `TelephonyCallback` when minSdk ≥ 31 |
| `Speaker` | `TextToSpeech`, navigation-guidance audio | Same |
| `GroupLink` (Phase 4) | Firebase Realtime Database | LoRa module over Bluetooth LE |

A dedicated device gets its own adapters module; `core` and most of `app` stay as they are.
