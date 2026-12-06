# Phase 1 — Maps, music, calls

Goal: a ride phone that boots into Ride Companion, shows the live Google Maps app with a glove-friendly control panel on the left, and handles music and calls without the rider looking for small buttons.

## Screens (design C1, Material 3)

| Screen | Panel width | Contents |
| --- | --- | --- |
| Riding | 336 dp | Status (speed, Cardo, battery) · Where to · Media card · Favourites |
| Where to | 460 dp | Search in Google Maps · mic · saved and recent places |
| Ready to ride | 460 dp | Destination · Avoid tolls / Avoid highways · Start in Google Maps |
| Call | 336 dp | Caller · Answer (large) · Decline (apart, below) |

The right side is always the real Google Maps app. Ride Companion never draws its own map, and Google Maps does not share route or ETA with other apps, so those appear only on the map side.

## Gestures (left panel only)

| Gesture | Where | Action |
| --- | --- | --- |
| Tap play | Media card | Play / pause |
| Swipe left / right | Media card | Next / previous track |
| Long press | Media card | Google Assistant |
| Tap mic | Where to | Google Assistant |
| Long press | Favourite | Call (a single tap only shows "Hold to call") |
| Swipe down | During a ringing call | Decline |

Google Maps keeps its own gestures on the right. An overlay cannot add gestures there without blocking the map.

## Known limits

- The panel is an overlay, so it covers the left 336–460 dp of Google Maps. Maps' own top-left turn card may sit under it; check on the ride phone and adjust the panel width in `res/values/dimens.xml` if needed.
- Declining uses `TelecomManager.endCall()`, deprecated since Android 10 but still working for apps holding `ANSWER_PHONE_CALLS`. Revisit if a phone refuses it.
- Phase 1 uses Google Assistant for voice. Ride Companion's own commands come in Phase 3.

## Done when

- [ ] 30-minute ride with navigation + music: no lag, panel never disappears, phone stays under 45 °C
- [ ] Every action works with riding gloves on
- [ ] Panel readable at noon at arm's length
- [ ] Incoming call answered and declined from the panel, audio in the Cardo
- [ ] Destination picked, started in Google Maps two-wheeler mode, avoid options respected
- [ ] 10 power-on cycles: back on the riding screen within 10 s each time
