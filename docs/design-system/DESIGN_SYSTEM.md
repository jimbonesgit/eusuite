# eumeter — Design System

---

## ✅ GREENLIT — Confirmed

| Topic | Decision |
|---|---|
| Theme priority | Dark-first |
| Visual direction | Warm bioluminescent glow — "alternate planet deep sea" |
| Tone | Not blue. Warm (amber, gold, deep teal, violet undertones). Organic, not tech. |
| Spacing grid | 8dp base unit |
| Typography base | Material3 / Roboto — scale TBD |
| Accessibility target | WCAG AA minimum on all text |
| Touch targets | 48×48dp minimum |

---

## ⚠ PROPOSAL — Not Yet Confirmed

Everything below this line was drafted before the theme direction was confirmed. Specific hex values, gradients, and shape tokens are **proposals only** and will need to be revised to match the confirmed warm bioluminescent direction.

---

## Principles
- Warm, alive, organic — not clinical or tech-dashboard
- Dark surfaces with glowing accent elements
- High-contrast text on low-contrast surfaces
- No pure black — deep warm near-black
- Consistent 8dp grid

---

## ⚠ Color Palette — PROPOSAL (values not confirmed)

### Theme Direction
Dark-first. Warm bioluminescent — think deep ocean creatures that glow amber, gold, warm teal, and soft violet. Not blue. Not cool. The background should feel like depth, not void.

Surfaces: very dark warm-tinted near-black (not gray, not blue-black).
Accents: warm glow colors — amber, bioluminescent gold/green, deep warm magenta.
Text: warm off-white, not harsh white.

### Pulse Arc Gradient ⚠ (direction only, values TBD)
The arc shifts color as value increases. Warm throughout — no cool blues.
```
Low value  : deep amber glow
Mid value  : warm gold / chartreuse
High value : bright warm teal or soft bioluminescent green
```

### Surface Tokens ⚠ (values TBD)
| Token | Direction |
|---|---|
| Background | Very dark warm near-black |
| Surface | Slightly lighter warm dark |
| SurfaceVariant | Panel background, slightly elevated |
| OnSurface | Warm off-white |
| OnSurfaceVariant | Muted warm tone for secondary text |
| Primary | Warm bioluminescent accent — amber or warm teal |
| Outline | Very subtle warm dividers |

---

## ⚠ Typography — PROPOSAL

Using Material3 defaults (Roboto). Scale needs revisiting once visual direction is more concrete.

| Style          | Size  | Weight  | Usage                            |
|----------------|-------|---------|----------------------------------|
| DisplayMedium  | 45sp  | 400     | Pulse value number during drag   |
| HeadlineMedium | 28sp  | 400     | Screen titles                    |
| TitleLarge     | 22sp  | 500     | Panel labels, section headers    |
| TitleMedium    | 16sp  | 500     | List item primaries              |
| BodyLarge      | 16sp  | 400     | Body copy, question prompts      |
| BodyMedium     | 14sp  | 400     | Secondary text, log entries      |
| LabelLarge     | 14sp  | 500     | Button labels                    |
| LabelSmall     | 11sp  | 500     | Timestamps, small labels         |

---

## ⚠ Shape — PROPOSAL

| Token           | Corner Radius | Usage                          |
|-----------------|---------------|--------------------------------|
| Small           | 4dp           | Chips, badges                  |
| Medium          | 12dp          | Cards / panels                 |
| Large           | 20dp          | Bottom sheets, overlays        |
| ExtraLarge      | 28dp          | Full-screen sheets             |

---

## ✅ Spacing Grid

Base unit: **8dp**

| Name   | Value | Notes                                   |
|--------|-------|-----------------------------------------|
| xs     | 4dp   | Icon padding, tight gaps                |
| sm     | 8dp   | Default padding                         |
| md     | 16dp  | Card/panel padding, standard gap        |
| lg     | 24dp  | Section spacing                         |
| xl     | 32dp  | Screen-level top/bottom padding         |
| xxl    | 48dp  | Hero elements (Pulse button area)       |

---

## ⚠ Iconography — PROPOSAL

- Material Symbols (Rounded variant) as baseline.
- Metric icons are user-selectable.
- Icon sizes: 20dp (inline), 24dp (standard), 32dp (panel), 48dp (empty states).

---

## ⚠ Motion — PROPOSAL

Direction to revisit: motion should feel organic and fluid, not snappy/mechanical.

- Pulse arc expand: spring out on press, spring collapse on release
- Panel overlay expand: scale up from panel origin, soft ease
- Transitions between secondary screens: fade (no horizontal slide — no tab paradigm)
- Duration: ~300ms standard, ~150ms micro interactions

---

## ✅ Accessibility Targets

- WCAG AA contrast on all text/surface combinations.
- Touch targets minimum 48×48dp.
- All interactive elements have `contentDescription` or semantic role.
- Support font scale up to 1.5× without layout breakage.

---

## Noted for later: the outlined tile (2026-09-23)

Not implemented; document now, handle later; app-wide for the time being the
solid room colours stand.

A desktop width mockup drew a room door as a **transparent tile with a
one-pixel outline in the room's colour** (dim amber in the mockup), the label
and value in the ordinary ink, bottom-left like every other panel. Jim's
read: as a door it is about as preferable as the solid colour we have, but
the aesthetic "really fits and is dynamic", and we should look for a place to
use it. Candidates raised: **cabinets** (a drawer door as an outlined tile
would separate "a place to enter" from "a metric to read" without a second
colour system). Other natural fits, unconfirmed: spacers in edit mode, the
empty drop target for a new page, a panel that is a window onto a room.

Recipe, so it is reproducible: panel radius (12dp), no fill, 1px stroke in the
subject's colour, label 11sp muted above a 17sp medium value, both pinned to
the bottom-left with 6dp × 8dp padding. Hover/press may fill at low alpha of
the same colour.
