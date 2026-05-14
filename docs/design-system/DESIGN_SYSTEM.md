# eumeter — Design System

## Principles
- Calm, not clinical
- High-contrast text on low-contrast surfaces
- No full black/white — softened extremes
- Consistent 8dp grid

---

## Color Palette

### Light Theme
| Token              | Hex       | Usage                                     |
|--------------------|-----------|-------------------------------------------|
| Primary            | `#3A7CA5` | Buttons, active nav, FAB                  |
| PrimaryContainer   | `#D0E8F5` | Selected chips, backgrounds               |
| Secondary          | `#5B8C6E` | Tracker accents, secondary actions        |
| Tertiary           | `#8B6BA8` | Survey accents                            |
| Surface            | `#F6F8FA` | Card / sheet backgrounds                  |
| Background         | `#EEF1F5` | Screen background                         |
| Error              | `#C0392B` |                                           |
| OnPrimary          | `#FFFFFF` |                                           |
| OnSurface          | `#1A1F24` | Body text                                 |
| OnSurfaceVariant   | `#5A636D` | Secondary text, labels                    |
| Outline            | `#C2C8CE` | Dividers, input borders                   |

### Dark Theme
| Token              | Hex       | Notes                                     |
|--------------------|-----------|-------------------------------------------|
| Primary            | `#7EC8E3` |                                           |
| PrimaryContainer   | `#1E3A4A` |                                           |
| Surface            | `#1C1F23` |                                           |
| Background         | `#14171A` |                                           |
| OnSurface          | `#E4E8ED` |                                           |
| OnSurfaceVariant   | `#9BA3AB` |                                           |

### Score Gradient (1–100 slider and badges)
```
1   ──── 20   : #6A9FD4  (soft blue)
21  ──── 40   : #81B49A  (blue-green)
41  ──── 60   : #A8C68F  (green)
61  ──── 80   : #D4B86A  (amber-gold)
81  ──── 100  : #6AAD8E  (calm green — "great" doesn't need to be fiery red)
```
Score zones are visual only — no labels unless the user explicitly opts in.

---

## Typography

Using Material3 defaults (Roboto). Custom scale:

| Style          | Size  | Weight  | Usage                            |
|----------------|-------|---------|----------------------------------|
| DisplayMedium  | 45sp  | 400     | Score number on check-in card    |
| HeadlineMedium | 28sp  | 400     | Screen titles                    |
| TitleLarge     | 22sp  | 500     | Card titles, section headers     |
| TitleMedium    | 16sp  | 500     | List item primaries              |
| BodyLarge      | 16sp  | 400     | Body copy, question prompts      |
| BodyMedium     | 14sp  | 400     | Secondary text, log entries      |
| LabelLarge     | 14sp  | 500     | Button labels                    |
| LabelSmall     | 11sp  | 500     | Badges, timestamps               |

---

## Shape

| Token           | Corner Radius | Usage                          |
|-----------------|---------------|--------------------------------|
| Small           | 4dp           | Chips, badges                  |
| Medium          | 12dp          | Cards, dialogs                 |
| Large           | 20dp          | Bottom sheets, FAB             |
| ExtraLarge      | 28dp          | Full-screen sheets             |

---

## Spacing Grid

Base unit: **8dp**

| Name   | Value | Notes                                   |
|--------|-------|-----------------------------------------|
| xs     | 4dp   | Icon padding, tight gaps                |
| sm     | 8dp   | Default padding                         |
| md     | 16dp  | Card padding, standard gap              |
| lg     | 24dp  | Section spacing                         |
| xl     | 32dp  | Screen-level top/bottom padding         |
| xxl    | 48dp  | Hero elements (check-in card)           |

---

## Iconography

- Use **Material Symbols** (Rounded variant) throughout.
- Tracker icons are user-selectable from the Material Symbols set.
- Icon sizes: 20dp (inline/list), 24dp (nav bar), 32dp (tracker cards), 48dp (empty states).

---

## Motion

- Screen transitions: `slideInHorizontally` / `slideOutHorizontally` for forward navigation; `fadeIn` / `fadeOut` for tab switches.
- Sheet entry: `slideInVertically` from bottom.
- Slider thumb: spring animation (dampingRatio = 0.6, stiffness = 300).
- Duration: 250ms standard, 150ms micro (chip select, toggle).

---

## Accessibility Targets

- WCAG AA contrast on all text/surface combinations.
- Touch targets minimum 48×48dp.
- All interactive elements have `contentDescription` or semantic role.
- Support font scale up to 1.5× without layout breakage.
