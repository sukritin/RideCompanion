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

## Archive

[`archive/material3-c1/`](archive/material3-c1/) holds the first Material 3 "C1" screens (a panel docked beside the
map). They are superseded by everything above and kept only for history.

## Making changes

The live design canvases are on claude.ai (private to the owner): home, Garage and panel at
https://claude.ai/artifact/M5y3cQ7gmKezVpFXwcSPTR, the looks at https://claude.ai/artifact/9AmCs1xuc7ZZ6K86o39MuH.
After changing a board there, copy its `.dc.html` here and render the PNG again at 2x (any browser at 844 × 390,
device pixel ratio 2), so the images never drift from their sources.
