# eumeter — Wireframes (Low-Fidelity ASCII)

> **Status:** Home screen and check-in gesture confirmed with user.
> Sections marked ⚠ UNCONFIRMED were drafted without user input and must be revisited before implementation.

Device frame: ~390px wide phone (standard portrait)

---

## Home Screen ✓ CONFIRMED

```
┌─────────────────────────────────────┐
│  Good morning, Wednesday        [⚙] │  ← time-aware greeting + corner nav icon
├─────────────────────────────────────┤
│                                     │
│  ┌──────┐  ┌───────────────────┐    │
│  │      │  │                   │    │  ← panels, variable grid size
│  │      │  │                   │    │    fully customizable order
│  └──────┘  └───────────────────┘    │
│                                     │
│  ┌───────────────────┐  ┌──────┐    │
│  │                   │  │      │    │
│  └───────────────────┘  └──────┘    │
│                                     │
│  ┌──────┐  ┌──────┐  ┌──────┐       │
│  │      │  │      │  │      │       │
│  └──────┘  └──────┘  └──────┘       │
│                                     │
│  ...scrolls...                      │
│                                     │
├─────────────────────────────────────┤
│              ( ● )                  │  ← check-in button, always visible
└─────────────────────────────────────┘
```

---

## Check-In Gesture ✓ CONFIRMED

Press and hold the (●) button → arc expands outward → drag around arc → release to register.

```
         ╭─────╮           ← arc expands outward on press
      ╭──╯     ╰──╮
    ╭─╯           ╰─╮      drag position around arc = value
    │                │
    │     value      │      ← current value displayed mid-drag (placement TBD)
    │      displayed │
    ╰─╮           ╭─╯
      ╰──╮     ╭──╯
         ╰──●──╯            ← button origin (bottom center of screen)
```

After release: optional note/tag fields fade in briefly. Fade out if untouched.
Edit window: a few minutes. After that: locked (warning required to edit).

---

## ⚠ UNCONFIRMED — Sections below were drafted without user input

The following wireframes (Log, Surveys, Survey Fill, Survey Editor, Insights) assumed a tab-based nav model and specific layouts that have **not been discussed with the user.** They are kept here only as a starting reference and must be replaced after dedicated design conversations.

- Log screen
- Survey list screen
- Survey fill (slider, likert)
- Survey editor
- Insights / analysis placeholder
