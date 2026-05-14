# eumeter — Wireframes (Low-Fidelity ASCII)

Device frame: ~390px wide phone (standard portrait)
These are layout guides only — not final visual design.

---

## Home Screen

```
┌─────────────────────────────────────┐
│ ≡  eumeter              [⚙]         │  ← top bar (no back)
├─────────────────────────────────────┤
│                                     │
│  Good morning                       │
│  Wednesday, May 14                  │
│                                     │
│ ┌───────────────────────────────┐   │
│ │  How are you feeling?         │   │
│ │                               │   │
│ │          ╔═══╗                │   │
│ │          ║ 72║                │   │  ← large score
│ │          ╚═══╝                │   │
│ │                               │   │
│ │  [━━━━━━━●────────────]       │   │  ← slider
│ │   rough  okay  good  great    │   │  ← zone labels (subtle)
│ │                               │   │
│ │  + Add a note...              │   │  ← collapsed field
│ │                               │   │
│ │       [ Log it ]              │   │
│ └───────────────────────────────┘   │
│                                     │
│  Today's Trackers                   │
│ ┌──────┐ ┌──────┐ ┌──────┐ ┌────┐  │
│ │🏃Run │ │📚Read│ │🧘Med │ │ +  │  │  ← horizontal scroll
│ │ [ ] │ │  32  │ │  [ ] │ │    │  │
│ │      │ │  pg  │ │      │ │    │  │
│ └──────┘ └──────┘ └──────┘ └────┘  │
│                                     │
│  Fill a survey                      │
│  ▸ Weekly Wellbeing   due today     │
│  ▸ Sleep Quality      due today     │
│                                     │
├─────────────────────────────────────┤
│  [🏠Home] [📋Log] [📝Surveys] [📊] │  ← bottom nav
│                      [+]            │  ← FAB (check-in shortcut)
└─────────────────────────────────────┘
```

---

## Log Screen

```
┌─────────────────────────────────────┐
│  Log                       [search] │
├─────────────────────────────────────┤
│  [All] [Check-ins] [Trackers] [Surveys] │  ← filter chips
├─────────────────────────────────────┤
│  TODAY                              │  ← sticky date header
│  ┌─────────────────────────────┐    │
│  │ 🟢 72   "Feeling decent"    │    │
│  │         9:14 AM             │    │
│  └─────────────────────────────┘    │
│  ┌─────────────────────────────┐    │
│  │ 🏃 Running   45 min         │    │
│  │             8:00 AM         │    │
│  └─────────────────────────────┘    │
│                                     │
│  YESTERDAY                          │
│  ┌─────────────────────────────┐    │
│  │ 🟡 58                       │    │
│  │    10:32 PM                 │    │
│  └─────────────────────────────┘    │
│  ┌─────────────────────────────┐    │
│  │ 📝 Weekly Wellbeing  5 ans  │    │
│  │                  8:00 PM    │    │
│  └─────────────────────────────┘    │
│  ...                                │
├─────────────────────────────────────┤
│  [🏠Home] [📋Log] [📝Surveys] [📊] │
│                      [+]            │
└─────────────────────────────────────┘
```

---

## Surveys Screen

```
┌─────────────────────────────────────┐
│  Surveys                            │
├─────────────────────────────────────┤
│  ┌─────────────────────────────┐    │
│  │ Weekly Wellbeing            │    │
│  │ 6 questions · last: today   │    │
│  │                [Fill now →] │    │
│  └─────────────────────────────┘    │
│  ┌─────────────────────────────┐    │
│  │ Sleep Quality               │    │
│  │ 3 questions · last: 3d ago  │    │
│  │                [Fill now →] │    │
│  └─────────────────────────────┘    │
│  ┌─────────────────────────────┐    │
│  │ Mood Factors                │    │
│  │ 8 questions · last: 1wk ago │    │
│  │                [Fill now →] │    │
│  └─────────────────────────────┘    │
│                                     │
│  ─── Archived ──────────────────    │
│  [Monthly Review]                   │
│                                     │
│                          [+ New]    │  ← FAB
├─────────────────────────────────────┤
│  [🏠Home] [📋Log] [📝Surveys] [📊] │
└─────────────────────────────────────┘
```

---

## Survey Fill — Paginated (SLIDER question)

```
┌─────────────────────────────────────┐
│  ←  Weekly Wellbeing                │
│  ████████████░░░░░░  Q 4 of 6       │  ← progress bar
├─────────────────────────────────────┤
│                                     │
│                                     │
│  How many hours did you sleep       │
│  last night?                        │
│                                     │
│                                     │
│         ╔═════╗                     │
│         ║  7.5║                     │
│         ╚═════╝                     │
│                                     │
│  0h [━━━━━━━━●──────────────] 12h   │
│                                     │
│                                     │
│                                     │
│                                     │
│                    [ Next → ]       │
└─────────────────────────────────────┘
```

---

## Survey Fill — LIKERT question

```
┌─────────────────────────────────────┐
│  ←  Weekly Wellbeing                │
│  ██████░░░░░░░░░░░░  Q 2 of 6       │
├─────────────────────────────────────┤
│                                     │
│  I felt able to handle what         │
│  came my way today.                 │
│                                     │
│                                     │
│  ┌──────┐ ┌──────┐ ┌──────┐        │
│  │  1   │ │  2   │ │  3   │        │
│  │      │ │      │ │  ■   │  ← sel │
│  └──────┘ └──────┘ └──────┘        │
│  ┌──────┐ ┌──────┐                 │
│  │  4   │ │  5   │                 │
│  │      │ │      │                 │
│  └──────┘ └──────┘                 │
│                                     │
│  Not at all            Completely   │
│                                     │
│                    [ Next → ]       │
└─────────────────────────────────────┘
```

---

## Survey Editor

```
┌─────────────────────────────────────┐
│  ←  Edit Survey                [Save│
├─────────────────────────────────────┤
│  Title                              │
│  ┌───────────────────────────────┐  │
│  │ Weekly Wellbeing              │  │
│  └───────────────────────────────┘  │
│  Description (optional)             │
│  ┌───────────────────────────────┐  │
│  │                               │  │
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│  Questions                          │
│  ┌───────────────────────────────┐  │
│  │ ⠿ 1. How are you feeling?    │  │  ← drag handle
│  │    SLIDER  [edit] [delete]    │  │
│  └───────────────────────────────┘  │
│  ┌───────────────────────────────┐  │
│  │ ⠿ 2. I felt able to handle.. │  │
│  │    LIKERT  [edit] [delete]    │  │
│  └───────────────────────────────┘  │
│                                     │
│          [ + Add Question ]         │
└─────────────────────────────────────┘
```

---

## Quick Check-In Bottom Sheet (from FAB)

```
┌─────────────────────────────────────┐
│  ▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔  (drag handle)   │
│                                     │
│  Quick check-in                     │
│                                     │
│          ╔═══╗                      │
│          ║ 65║                      │
│          ╚═══╝                      │
│                                     │
│  [━━━━━━━━●────────────────]        │
│                                     │
│  Add note (optional)                │
│  ┌───────────────────────────────┐  │
│  │                               │  │
│  └───────────────────────────────┘  │
│                                     │
│              [ Save ]               │
│                                     │
└─────────────────────────────────────┘
```

---

## Insights Screen (Phase 2 placeholder)

```
┌─────────────────────────────────────┐
│  Insights                           │
├─────────────────────────────────────┤
│                                     │
│         [illustration]              │
│                                     │
│    Analysis coming in Phase 2.      │
│                                     │
│    You'll be able to see trends     │
│    in your check-ins, tracker       │
│    data, and survey responses —     │
│    and find connections between     │
│    them.                            │
│                                     │
│                                     │
│         [ Keep logging ]            │
│                                     │
├─────────────────────────────────────┤
│  [🏠Home] [📋Log] [📝Surveys] [📊] │
└─────────────────────────────────────┘
```
