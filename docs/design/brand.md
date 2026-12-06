# Ride Companion brand: instrument cluster meets the open road

Decided 6 Dec 2026. Canvas with all options and the brand sheet: https://claude.ai/artifact/M5y3cQ7gmKezVpFXwcSPTR
(chosen home design: **A · Ignition**).

## Signature pieces

- **Ignition button:** the round RIDE button, a gauge ring of ticks around a dark disc (`IgnitionButton`). Before a ride, the lit share of the ring is readiness (green when all is well, amber when something needs attention). During a ride it becomes MAP.
- **Highway signs:** places to ride to are green sign boards with an inset white border and an arrow, like Indian highway signs (`bg_sign_board`). Search for anywhere else is the same size with a dashed outline (`bg_search_board`).
- **Lane dashes:** dashed lane markings divide lists (`lane_dash`).
- **Logo mark:** the navigation arrow with a dashed lane line through it (`ic_logo_mark`). Wordmark: RIDE COMPANION in Barlow Condensed Bold, wide letter spacing.

## Colour (`res/values/colors.xml`)

| Name | Hex | Use |
| --- | --- | --- |
| asphalt | `#0E100F` | Background |
| tank | `#151A16` | Surfaces, the ignition disc |
| lane | `#343B35` | Dividers, gauge track |
| signal | `#8DD88C` | Go: RIDE ring, all-green status |
| highway | `#0F5B33` | Sign boards (with `sign_border` `#DDEBE1`) |
| indicator | `#F2B33D` | Heads-up: something to fix before the ride |
| brake / brake_text | `#FF8A80` / `#FFB4AB` | End ride |
| ink / ink_muted | `#F1F4EE` / `#A7AFA4` | Text |

## Type

Barlow and Barlow Condensed (bundled in `res/font/`, SIL OFL, see `third_party/fonts/`), a family drawn from highway signage. Barlow Condensed (Bold/ExtraBold, often in capitals) for anything read at a glance: titles, labels, RIDE/MAP, sign boards. Barlow for sentences and values.

## Voice

Short, one rider to another. "Kit up." · "All green. Let's ride." · "Helmet's not talking yet." · "On the road." · "1 h 12 min in the saddle." Warnings say what to do, not what failed.

## Not yet applied

The left panel over Google Maps still uses the earlier Material 3 look; bring it to this brand next.
