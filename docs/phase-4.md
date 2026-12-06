# Phase 4: group rides and onboarding

Goal: riders in a group see where everyone is from the left panel, get told (in the helmet) when someone stops or
falls behind, can drop a regroup point, and can send an SOS that opens every other rider's panel. Built ahead of the
Phase 1 road test (decided 6 Dec 2026). Mockups: [`design/group/`](design/group/) (canvas: "Ride Companion Group Rides").

## Onboarding (first run)

1. **Who's riding?** Rider name (required), mobile number (+91), "Share my number in group rides" (on by default).
2. **Hand over the keys:** the three Android permissions, each with ALLOW / DONE.
3. **Where to, usually?** Home, Office, up to three crew from contacts. Optional: SKIP, SET UP LATER or LET'S RIDE.

All of it is in the Garage afterwards; **Garage > Rider** is the new first tab. The number isn't verified (no SMS
code: that needs Firebase's paid plan).

## Joining a group

Home > **GROUP** (shows the code while in a group). Start a group, or join with the 6-character code (no look-alikes:
0/O, 1/I/L), the QR code (Google's code scanner, so no camera permission), or a shared link
`https://sukritin.github.io/RideCompanion/join/?c=CODE` (page in [`join/`](join/index.html), GitHub Pages from
`docs/`; it opens the app through `ridecompanion://join/CODE`). A group ends when its lead ends it, or after 24 h.

## On the panel

| Where | What |
| --- | --- |
| Riding screen | The crew row becomes the riders strip: arrow to each rider (relative to my heading), name, distance. Tap: Riders screen. Hold: call (if they shared a number) |
| Riders screen | Everyone, nearest first: ahead / behind, speed or "stopped N min", last update. REGROUP HERE. SOS: hold 3 s (counts down); once sent it turns solid red, hold again to cancel |
| Alert (stopped, fell behind) | Opens the panel by itself, spoken in the helmet. RIDE BACK TO (Google Maps to their last position), HOLD TO CALL, OK |
| Regroup | Sign board with the distance and an ETA. RIDE THERE (replaces the route; the earlier destination stays first in Where to) |
| SOS | Whole panel red, stays open, said every 20 s (up to 8 times) until a button is used. RIDE TO, CALL (tap), CALL 112 (hold, so a glove can't dial it by accident). Swipe down: heard it, fold |
| Folded tab | An unanswered alert takes the music's place on the tab (2 min; SOS until answered) |
| END (status row) | Tap twice to end the ride (also: hold the speed). Ending a ride doesn't leave the group |

Alerts: **fell behind** = more than 2 km from the lead (clears under 1.5 km); **stopped** = no movement for 2 min
and more than 500 m from me. Each fires once per episode (`GroupWatch` in `core`).

## Location beacon

Sent from the ride service's GPS fixes (`BeaconSchedule` in `core`): every 100 m moved, no faster than every 5 s and
at least every 30 s; every 60 s when stopped; every 30 s when the phone reports moderate heat or the battery is under
20 %, 60 s at severe heat. SOS and regroup go at once. Only the latest position is stored, never a trail.
Until GPS has a fix (indoors at the meetup, tunnels) the beacon uses the phone's Wi-Fi / cell position, so riders show
up before they ride off; the speed readout stays GPS-only.

## Backend

Firebase project `ridecompanion-c53f1`, free Spark plan, no server of our own. Realtime Database (asia-southeast1)
plus anonymous sign-in (each phone gets a hidden ID; no sign-in screen). Layout and access rules:
[`../database.rules.json`](../database.rules.json); deploy with `npx firebase-tools deploy --only database`.

```
groups/<code>/meta           { lead, createdAt, expiresAt }       readable by any signed-in phone (to check a code)
groups/<code>/members/<id>   { name, phone?, joinedAt }          members only; each writes their own
groups/<code>/loc/<id>       { lat, lng, speed, heading, time, movingAt }
groups/<code>/events/<auto>  { type: sos | regroup, from, lat, lng, time }
```

The lead ending the group deletes all of it. Free plan limit: 100 phones connected at once across every group
(everyone using the public APK shares it).

## Known limits

- An SOS reaches riders whose ride is on (the ride service keeps the connection). A rider with the app closed gets
  nothing; no push notifications (they need a paid server function). Agreed: riders keep the app running.
- The Google Maps app can't show our pins. Google Maps' own location sharing (the Group screen explains how) shows the
  riders while browsing the map or previewing a route, but Maps hides them once navigation starts (checked 6 Dec 2026
  with two phones). During the ride, the panel's riders strip is the way to see the group.
- Regroup points carry no reason ("fuel stop"): the mockup showed one, but there is no screen to pick it yet.
- Tested 6 Dec 2026 on one phone (Motorola Edge 40 Neo) with three simulated riders written through the database's
  REST API: the rules (19 checks), start a group, members appearing live, riders strip and Riders screen, stopped and
  fell-behind alerts, regroup, SOS received and cancelled, own SOS sent and cancelled, rejoin after an app restart.
  Not tested yet: two real phones on the road, the share link (needs GitHub Pages) and QR scanning.

## Done when

- [ ] Two riders 5 km apart see each other's distance and direction, and the fell-behind alert arrives
- [ ] Stopped alert after 2 min, spoken in the Cardo
- [ ] SOS opens the other rider's panel within 10 s; cancel closes it
- [ ] Join by code, link and QR all work
- [ ] 1-hour group ride: battery and temperature no worse than without a group (beacon schedule)
