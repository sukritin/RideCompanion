# Design

The standard for how Ride Companion looks. Every screen in the app is built from these mockups; when the app and a
mockup disagree, fix one of them so they match again. Brand rules (colour roles, type, voice) are in [`brand.md`](brand.md).

Each image sits next to its source: `name.png` is a 2x render of `name.dc.html`, the HTML mockup to read for exact
sizes, radii, spacing and colours. Frames are 844 × 390 (a landscape phone). The map in panel mockups is a placeholder
for the live Google Maps app. The sources use a canvas-editor format (`<x-dc>`), so open them as text.

## Looks (colour standard)

Layout is the same in every look; only the colour roles change (`res/values/attrs.xml`, `colors.xml`, `themes.xml`).
Daylight is the main look; Night cluster is its dark mode; Classic keeps the original green and black (the colours in
`home/` and `panel/` below).

| Daylight | Night cluster |
| --- | --- |
| ![Daylight home](looks/daylight-home.png) | ![Night cluster home](looks/night-home.png) |
| ![Daylight panel](looks/daylight-panel.png) | ![Night cluster panel](looks/night-panel.png) |

## Home and Garage (layout standard)

| File | Screen |
| --- | --- |
| [`home/ignition-ready.png`](home/ignition-ready.png) | Home before a ride, design A "Ignition": readiness, round RIDE button, places as sign boards, search |
| [`home/ignition-riding.png`](home/ignition-riding.png) | Home during a ride: next turn, time left, MAP button, End ride |
| [`home/garage.png`](home/garage.png) | Garage: rail of sections, the chosen one in a card (the app adds a Look tab) |
| [`home/brand.png`](home/brand.png) | Brand sheet: motifs, type, voice (colours here are Classic) |

![Home before a ride](home/ignition-ready.png)

## The panel over Google Maps (layout standard)

| File | Screen |
| --- | --- |
| [`panel/folded.png`](panel/folded.png) | Folded: one tab on the left edge; while a song is loaded it adds a music button, and the song's title while riding (compact while the rider uses Maps). Chevron opens the panel, music opens Music. Kept clear of Google Maps' trip sheet in the bottom-left |
| [`panel/riding.png`](panel/riding.png) | Riding: speed and status, route sign (or Where to), music, crew |
| [`panel/music.png`](panel/music.png) | Music: big track, progress, controls, which app is playing |
| [`panel/where-to.png`](panel/where-to.png) | Where to: search Google Maps (or speak), then saved and recent places |
| [`panel/ready-to-ride.png`](panel/ready-to-ride.png) | Ready to ride: the destination and RIDE THERE (route options are Google Maps' own) |
| [`panel/incoming-call.png`](panel/incoming-call.png) | Incoming call: caller in a gauge ring, ANSWER, DECLINE kept apart below |

| | |
| --- | --- |
| ![Riding](panel/riding.png) | ![Music](panel/music.png) |
| ![Where to](panel/where-to.png) | ![Ready to ride](panel/ready-to-ride.png) |
| ![Folded](panel/folded.png) | ![Incoming call](panel/incoming-call.png) |

## Group rides and onboarding (Phase 4)

Daylight look; the other looks use the same layout. Spec: [`../phase-4.md`](../phase-4.md).

| File | Screen |
| --- | --- |
| [`group/riding-strip.png`](group/riding-strip.png) | Riding panel in a group: the crew row becomes the riders strip (arrow, name, distance; hold to call) |
| [`group/riders.png`](group/riders.png) | Riders: everyone nearest first, REGROUP HERE, SOS (hold 3 s) |
| [`group/folded-alert.png`](group/folded-alert.png) | Folded tab with a group alert in place of the music |
| [`group/alert-behind.png`](group/alert-behind.png) | Rider stopped / fell behind: opens by itself, RIDE BACK, HOLD TO CALL, OK |
| [`group/regroup.png`](group/regroup.png) | Regroup point: sign board, RIDE THERE |
| [`group/sos.png`](group/sos.png) | SOS received: red panel, RIDE TO, CALL, CALL 112 |
| [`group/group-start.png`](group/group-start.png) | Group screen: code, SHARE LINK, QR, who's in, Google Maps sharing guide |
| [`group/group-join.png`](group/group-join.png) | Join with a code, QR or link; start a new group |
| [`group/onboard-rider.png`](group/onboard-rider.png) | First run 1/3: name, mobile, share my number |
| [`group/onboard-access.png`](group/onboard-access.png) | First run 2/3: permissions |
| [`group/onboard-places.png`](group/onboard-places.png) | First run 3/3: places and crew (optional) |
| [`group/garage-rider.png`](group/garage-rider.png) | Garage > Rider |

| | |
| --- | --- |
| ![Riders strip](group/riding-strip.png) | ![Riders](group/riders.png) |
| ![Rider stopped](group/alert-behind.png) | ![SOS](group/sos.png) |
| ![Group screen](group/group-start.png) | ![Onboarding](group/onboard-rider.png) |

## Archive

[`archive/material3-c1/`](archive/material3-c1/) holds the first Material 3 "C1" screens (a panel docked beside the
map). They are superseded by everything above and kept only for history.

## Making changes

The live design canvases are on claude.ai (private to the owner): home, Garage and panel at
https://claude.ai/artifact/M5y3cQ7gmKezVpFXwcSPTR, the looks at https://claude.ai/artifact/9AmCs1xuc7ZZ6K86o39MuH, group rides and onboarding at
https://claude.ai/artifact/SUXNptXrhYyAgfitF4RZ3s.
After changing a board there, copy its `.dc.html` here and render the PNG again at 2x (any browser at 844 × 390,
device pixel ratio 2), so the images never drift from their sources.
