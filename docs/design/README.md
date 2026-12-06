# Design — Material 3, layout C1 (controls on the left)

Final direction chosen from the exploration canvas: https://claude.ai/code/artifact/f518f449-4ed1-41a2-baf6-7e595fbddc37
(page "Material 3 — C1"; earlier directions A, B, C, C1–C3 are on the "Explorations" page).

| Image | Screen |
| --- | --- |
| `01-riding-maps.png` | Riding: Status, Where to, Media, Favourites modules + live Google Maps |
| `02-music.png` | Music: big now-playing card, source switch, map strip to go back |
| `03-incoming-call.png` | Incoming call: large Answer, Decline below, navigation keeps running |
| `04-where-to.png` | Where to: search in Google Maps, saved and recent places |
| `05-ready-to-ride.png` | Ready to ride: avoid options, Start in Google Maps |
| `module-*.png` | The four reusable modules on their own |

**Since 6 Dec 2026 the app is map first:** these screens slide out over a full-screen Google Maps from a handle on the left edge, at one width (400 dp), instead of being docked beside the map. The images still show the docked layout.

Frames are 844 × 390 (landscape phone); images are rendered at 2x. The map is a placeholder for the real Google Maps app.

`source/*.dc.html` are the HTML mockups behind the images — use them as the spec for sizes, radii, spacing and colours.
They use a canvas-editor template format (`<x-dc>`, `<dc-import>`), so open them as text, not in a browser.

## Tokens

| Token | Value | Use |
| --- | --- | --- |
| surface | `#111411` | Background |
| surface_container | `#1D211C` | Cards |
| surface_container_high / highest | `#282B26` / `#323630` | Search bar, tonal buttons |
| primary / on_primary | `#8DD88C` / `#00390E` | Play, Answer, Start |
| primary_container | `#10521D` | Icon circles |
| secondary_container | `#3A4B38` | Where to card |
| tertiary_container | `#1F4D52` | Contact avatars |
| error_container / on_error_container | `#93000A` / `#FFDAD6` | Decline |
| Corner radius | 28 dp cards, pill buttons | |
| Type | Roboto; 34 sp speed, 28 sp names, 17–24 sp labels, ≥ 13 sp captions | |
