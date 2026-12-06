# Phase 1 — Maps, music, calls

Goal: a ride phone that boots into Ride Companion, shows the live Google Maps app full screen with a glove-friendly control panel that slides out from the left when needed, and handles music and calls without the rider looking for small buttons.

## Screens (design C1, Material 3)

Map first: Google Maps has the whole screen. Ride Companion shows only a slim handle on the left edge (visible tab 24 × 112 dp, touch area 56 × 200 dp). Tapping it, or swiping right from it, slides the panel out over the map at one width for every screen (400 dp). The panel slides away after 6 s without a touch (15 s on Where to and Ready to ride) or on a tap on the map. An incoming call opens the panel by itself and it stays until the call ends. A track change while the panel is folded away grows a short "now playing" note out of the handle for 2.5 s; tap it for the Music screen.

| Screen | Contents |
| --- | --- |
| Riding | Status (speed, Cardo, battery) · Where to · Media card · Favourites |
| Music | Now playing · progress · large controls · source switch (players with a live session, up to 3) |
| Where to | Search in Google Maps · mic · saved and recent places |
| Ready to ride | Destination · Avoid tolls / Avoid highways · Start in Google Maps |
| Call | Caller · Answer (large) · Decline (apart, below) |

The map is always the real Google Maps app. Ride Companion never draws its own map. While Maps navigates, the Riding screen's Where to card shows the next step and ETA ("170 m · 2nd Main Rd", "16 hr 55 min · 928 km · 3:17 am ETA"), read from Maps' own navigation notification through the notification access already granted for music. Tapping it still opens Where to, to change the destination.

## Gestures (left panel only)

| Gesture | Where | Action |
| --- | --- | --- |
| Tap play | Media card, Music screen | Play / pause |
| Tap, or swipe right from | Handle on the left edge | Open the panel |
| Tap the map | Panel open | Fold the panel away |
| Swipe left / right | Anywhere on the Riding or Music screen | Next / previous track (off during a call) |
| Swipe up / tap the track title | Riding screen | Music screen |
| Swipe down / tap the track title | Music screen | Back to the Riding screen |
| Long press | Track title | Google Assistant |
| Tap mic | Where to | Google Assistant |
| Long press | Favourite | Call (a single tap only shows "Hold to call") |
| Swipe down | During a ringing call | Decline |
| Long press | Speed readout | Stop the ride and reopen setup |

Swipes are read by the panel root, so they work even when they start on a button. Presses shorter than 20 ms are dropped (`TouchFilter` in `core`).

Safety lock (set in setup): searching in Google Maps means typing, so above 10 km/h Gentle asks for a second tap and Strict refuses and points to the mic. Saved places, music and calls are never blocked.

Google Maps keeps its own gestures on the right. An overlay cannot add gestures there without blocking the map.

## Known limits

- While open, the panel covers the left 400 dp of Google Maps, including Maps' own left-side controls; it folds away by itself. The handle sits at mid-height on the left edge, clear of Maps' controls in the first phone test (6 Dec 2026, with navigation running); recheck during real rides.
- Split-screen (panel and Maps side by side) was tested on the Motorola Edge 40 Neo: it works when Maps is opened first and the panel asks to sit beside it, but this phone only allows a 50/50 split, which left the map too small.
- Declining uses `TelecomManager.endCall()`, deprecated since Android 10 but still working for apps holding `ANSWER_PHONE_CALLS`. Revisit if a phone refuses it.
- Not built yet from the plan: ignoring taps near the screen edge while moving (10 mm would swallow much of the handle and panel; needs a road-tested value), and Gentle enlarging targets 1.5x (the riding screen has no spare height on a 390 dp display).
- The short-press filter is 20 ms. The plan's 80 ms dropped ordinary finger taps on the first phone test ("Where to" and Play did nothing). Raise `TouchFilter.MIN_PRESS_MS` only after road tests with gloves.
- The source switch lists players that already have a media session. A player that has not been opened since boot does not appear.
- The panel shows only in landscape. With the phone upright it hides (it would cover most of the screen) and returns when the phone is turned back.
- Anything Google Maps draws on its left edge (search bar, side sheet, dialogs) sits under the panel. Seen on the first phone run; decide in road tests whether the panel should fold away while Maps needs the full width.
- The panel fits inside the system bars (status and navigation bar stay visible). Check this against the phone's cutout and Google Maps' layout.
- Calls: the phone's own call screen takes over when a call starts. Ride Companion puts Google Maps back in front about 1.2 s after placing a call (or after an incoming call connects) and handles the call from the panel's call card. If an outgoing call hasn't connected after 6 s, it says "Call failed" through the headset, since the rider no longer sees the dialer's error. Tested 6 Dec 2026 with a failing call (airplane mode, no SIM): Maps returned within 1 s and "Call failed" was spoken. A call that really connects is not tested yet.
- Play with nothing queued (player closed, phone restarted): a media key alone does nothing, so after 2.5 s Ride Companion asks the last player used (YouTube Music first if none seen yet) to "play something". The player opens on screen for about 2 s, then Maps comes back to the front and the music plays. Tested with YouTube Music, 6 Dec 2026.
- Phase 1 uses Google Assistant for voice. Ride Companion's own commands come in Phase 3.

## Done when

- [ ] 30-minute ride with navigation + music: no lag, panel never disappears, phone stays under 45 °C
- [ ] Every action works with riding gloves on
- [ ] Panel readable at noon at arm's length
- [ ] Incoming call answered and declined from the panel, audio in the Cardo
- [ ] Destination picked, started in Google Maps two-wheeler mode, avoid options respected
- [ ] 10 power-on cycles: back on the riding screen within 10 s each time
