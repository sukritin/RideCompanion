# Ride Companion brand: instrument cluster meets the open road

Decided 6 Dec 2026. Canvas with all options and the brand sheet: https://claude.ai/artifact/M5y3cQ7gmKezVpFXwcSPTR
(chosen home design: **A · Ignition**).

## Signature pieces

- **Ignition button:** the round RIDE button, a gauge ring of ticks around a dark disc (`IgnitionButton`). Before a ride, the lit share of the ring is readiness (green when all is well, amber when something needs attention). During a ride it becomes MAP.
- **Highway signs:** places to ride to are green sign boards with an inset white border and an arrow, like Indian highway signs (`bg_sign_board`). Search for anywhere else is the same size with a dashed outline (`bg_search_board`).
- **Lane dashes:** dashed lane markings divide lists (`lane_dash`).
- **Logo mark:** the navigation arrow with a dashed lane line through it (`ic_logo_mark`). Wordmark: RIDE COMPANION in Barlow Condensed Bold, wide letter spacing.

## Colour: three looks (`res/values/colors.xml`, `attrs.xml`, `themes.xml`)

Layouts never name a colour; they use roles (`?attr/rc…`) and each look fills them in. The rider picks the look in
Garage > Look; **Auto** (default) follows the phone's light / dark mode: Daylight in light mode, Night cluster in dark
mode. Mockups: https://claude.ai/artifact/9AmCs1xuc7ZZ6K86o39MuH (decided 6 Dec 2026: Daylight, with Night cluster for
dark mode and Classic kept).

| Role | Daylight | Night cluster | Classic | Use |
| --- | --- | --- | --- | --- |
| rcBg | `#F4F1EA` | `#0B0B0C` | `#0E100F` | Background |
| rcSurface | `#FFFFFF` | `#161513` | `#151A16` | Cards |
| rcOutline | `#BDB5A5` | `#3A372F` | `#343B35` | Outlines, lane dashes |
| rcAccent / rcOnAccent | `#F0561A` / white | `#FFB020` / `#1A1206` | `#8DD88C` / `#0A2A10` | Main actions, lit lamps |
| rcBoard / rcBoardBorder / rcOnBoard | white / ink / ink | `#161513` / amber / amber | `#0F5B33` / `#DDEBE1` / white | Place boards, route sign |
| rcWarn | `#B86E00` | `#FF8A3D` | `#F2B33D` | Something to fix before the ride |
| rcDanger | `#C8321F` | `#FF5A4E` | `#FF8A80` | End ride, decline |
| rcText / rcTextMuted | `#16181B` / `#585C63` | `#F3EEE4` / `#9C968A` | `#F1F4EE` / `#A7AFA4` | Text |
| rcIgnition… | orange disc, ink ticks, white RIDE | dark disc, amber ticks and RIDE | dark disc, green ring | RIDE button |

Why Daylight by day: dark screens wash out in Indian midday sun, and Google Maps is light by day, so a light panel sits
with the map instead of cutting a black slab into it. Night cluster pairs with Maps' night mode and is easy on the eyes.

## Type

Barlow and Barlow Condensed (bundled in `res/font/`, SIL OFL, see `third_party/fonts/`), a family drawn from highway signage. Barlow Condensed (Bold/ExtraBold, often in capitals) for anything read at a glance: titles, labels, RIDE/MAP, sign boards. Barlow for sentences and values.

## Voice

Short, one rider to another. "Kit up." · "All green. Let's ride." · "Helmet's not talking yet." · "On the road." · "1 h 12 min in the saddle." Warnings say what to do, not what failed.

## Not yet applied

The left panel over Google Maps still uses the earlier Material 3 look; bring it to this brand next.
