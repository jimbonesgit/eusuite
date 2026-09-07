# Gesture & Interaction Spec

Status: **DRAFT — focused on distinguishing gestures, not cataloguing them.**

This doc exists for one reason: a single pointer-down can only ever become
**one** gesture, and most of our bugs live in the moments where two
gestures look identical. Everything below is about *how we choose* — not
about which metric does what (that's a footnote at the end).

---

## 1. The single-pointer state machine

Every touch starts in `DOWN` and ends in exactly one terminal state.
Transitions are time × drift only; nothing else. No metric type, no panel
type, no parent container changes this graph.

```
                              drift > DRAG_ACTIVATE_DP
                              before HOLD_OVERLAY_MS
                       ┌────────────────────────────────┐
                       │                                ▼
[DOWN] ── still, t < HOLD_OVERLAY_MS ──► [PRESSING] ──► [DRAG_OUT]
   │                                         │
   │ up, t < TAP_MAX_MS,                     │ still, t reaches HOLD_OVERLAY_MS
   │ drift < TAP_MAX_DRIFT_DP                ▼
   ▼                                     [OVERLAY_OPEN] ──drift──► [OVERLAY_DRAG]
[TAP]                                        │                          │
                                             │ still,                   │ up
                                             │ t reaches                ▼
                                             │ HOLD_EDIT_MS         [COMMIT_DRAG]
                                             ▼
                                         [EDIT_MODE]
                                             │ (up at any point during
                                             │  EDIT_MODE → opens edit sheet)
```

There are **only six terminal states** a pointer can finish in:

| State          | How it happens                                                                 |
|----------------|--------------------------------------------------------------------------------|
| `TAP`          | Up before `TAP_MAX_MS`, drift never exceeded `TAP_MAX_DRIFT_DP`.               |
| `DRAG_OUT`     | Drift crossed `DRAG_ACTIVATE_DP` **before** `HOLD_OVERLAY_MS`.                 |
| `OVERLAY_DRAG` | Was in `OVERLAY_OPEN`, drift then crossed `DRAG_ACTIVATE_DP`.                  |
| `COMMIT_DRAG`  | Up from `OVERLAY_DRAG` after total drift ≥ `DRAG_COMMIT_DP`.                   |
| `EDIT_MODE`    | Stayed still through `HOLD_EDIT_MS`.                                           |
| `CANCEL`       | Pointer cancelled, parent stole, or up didn't meet any rule.                   |

The chooser never looks ahead or "races" timers. At every event we ask one
question: *given the time-since-down and the max drift seen so far, which
state are we in right now?* The state may only advance, never go back.

One informational event sits outside the graph: **`Down`** fires the moment
the primary pointer lands, before the machine can know what the gesture
will become. It exists solely for immediate press feedback (the mouse
dialect's press tint) — it carries no semantics, is always followed by
exactly one terminal event, and ignoring it loses nothing.

---

## 2. The hard cases (the whole reason this spec exists)

Every bug we've actually shipped lives in one of these. Listed roughly by
how often they bite us.

### 2.1 Drag-out vs. page-swipe (parent steal)

A finger goes down on a panel inside a compound and drifts horizontally.
**Who owns it?**

- Inside a compound: the pager is greedy. The moment horizontal drift
  exceeds `PAGE_SWIPE_SLOP_DP` (smaller than `DRAG_ACTIVATE_DP`), the
  pager consumes the gesture and the panel receives `CANCEL`. The panel
  **must not** open an overlay or commit a value on that pointer-down.
- On a free-standing panel: the panel owns its own drift past
  `DRAG_ACTIVATE_DP`. There is no parent to steal from.

Implication: panels inside a compound **never define a horizontal
drag-out gesture**. If a metric wants drag-out, it must be vertical
inside a compound, or the metric must be promoted out of the compound.

### 2.2 Hold vs. press-then-drag (the `HOLD_OVERLAY_MS` race)

The user puts a finger down intending to drag. Two paths:

- Finger starts moving immediately → `DRAG_OUT` fires the instant drift
  crosses `DRAG_ACTIVATE_DP`. No overlay appears.
- Finger stays still long enough (≥ `HOLD_OVERLAY_MS`), *then* moves →
  `OVERLAY_OPEN` first, then `OVERLAY_DRAG`. Different interaction,
  different visual.

We do **not** retroactively decide. Once `HOLD_OVERLAY_MS` has been
crossed with the finger still, the overlay is open and the only way to
finish is `OVERLAY_DRAG → COMMIT_DRAG`, `EDIT_MODE`, or `CANCEL`. There
is no "oh you actually meant drag-out" rescue path.

### 2.3 Overlay vs. edit-mode (the `HOLD_EDIT_MS` race after overlay opens)

Finger is still on the panel after `OVERLAY_OPEN`. Two outcomes:

- Drifts past `DRAG_ACTIVATE_DP` → `OVERLAY_DRAG`. Edit-mode is
  cancelled for this pointer. Up commits a value if total drift ≥
  `DRAG_COMMIT_DP`, otherwise discards.
- Stays still through `HOLD_EDIT_MS` → `EDIT_MODE`. Overlay closes. Up
  opens the panel edit sheet.

This is why `HOLD_EDIT_MS > HOLD_OVERLAY_MS` is **mandatory**: the user
needs time to see the overlay and decide to drag. The current 250 / 550
gives ~300 ms of "still, overlay visible, decide".

### 2.4 Tap vs. scroll (parent steal, vertical)

Same shape as 2.1. The home grid is a vertical scroll container. Any
vertical drift past the scroll container's slop hands the gesture to the
scroll. The panel sees `CANCEL` and **must not** fire a tap on the
subsequent `UP`. The classic bug is firing tap-on-up before the scroll
has finished claiming the pointer.

### 2.5 Pointer leaves the panel, then returns

For metric-entry gestures: leaving the panel bounds **does not** cancel
the gesture. Only `CANCEL`, finger-up, or a parent claim ends it. This
is so an overlay that extends past the panel keeps tracking. Hit-test
is "still on the overlay surface", not "still on the panel".

For navigation gestures: scroll and pager keep their platform behaviour.
The panel respects whatever they decide.

### 2.6 Finger lifts mid-overlay with no drag

Up from `OVERLAY_OPEN` (no drag committed): emits **nothing**. No
value, no edit-mode, no tap. The overlay just closes. This is
deliberate — the user's "actually, never mind" out.

### 2.7 Second pointer touches the panel

A second `DOWN` while the first pointer is in any non-terminal state:
the panel **cancels the first pointer** and starts fresh with the
second. No multi-touch gestures on panels.

### 2.8 Timer-state interactions

The hardest non-pointer race: a timer's current state (idle / running /
paused) determines what `TAP` and `EDIT_MODE` mean. The pointer state
machine is unchanged; only the action mapped to its terminal state
differs. Implementations must read the timer state at the moment of
*emission*, not at `DOWN`, so a tap that began while running and ended
while paused does the "tap while paused" thing.

---

## 3. Thresholds

These are the only knobs. Per-metric overrides are forbidden.

| Token                | Value           | Role                                        |
|----------------------|-----------------|---------------------------------------------|
| `TAP_MAX_MS`         | 300 ms          | Down→up window for a tap.                   |
| `TAP_MAX_DRIFT_DP`   | 16 dp           | Max drift inside a tap.                     |
| `HOLD_OVERLAY_MS`    | 250 ms          | Overlay may appear under a still finger.    |
| `HOLD_EDIT_MS`       | 550 ms          | Edit-mode commits (must be > overlay).      |
| `DRAG_ACTIVATE_DP`   | 12 dp           | Drift threshold to leave a press state.     |
| `DRAG_COMMIT_DP`     | 24 dp           | Drift required for `OVERLAY_DRAG` to commit.|
| `PAGE_SWIPE_SLOP_DP` | platform        | Pager owns horizontal drift past this.      |

Invariants the code must assert at startup:

- `TAP_MAX_DRIFT_DP < DRAG_ACTIVATE_DP` — taps can never become drags.
- `HOLD_OVERLAY_MS < HOLD_EDIT_MS` — overlay always opens before edit-mode.
- `DRAG_ACTIVATE_DP ≤ DRAG_COMMIT_DP` — drag must activate before it commits.
- `PAGE_SWIPE_SLOP_DP < DRAG_ACTIVATE_DP` (in a compound) — pager steals
  before the panel locally activates.

---

## 4. Action mapping (the easy table)

Each terminal state maps to an action per metric type. This is the
*output* of the state machine, not its logic.

| Terminal       | Boolean        | Numeric                 | String        | Multiple choice           | Timer-as-numeric                       |
|----------------|----------------|-------------------------|---------------|---------------------------|----------------------------------------|
| `TAP`          | Toggle / split | Quick log (1 / default) | Open dialog   | Open chooser              | State-dependent (start/pause/resume)   |
| `DRAG_OUT`     | —              | —                       | —             | —                         | —                                      |
| `OVERLAY_DRAG` | —              | Slider overlay          | —             | Option highlight overlay  | —                                      |
| `COMMIT_DRAG`  | —              | Commit slider value     | —             | Commit highlighted option | —                                      |
| `EDIT_MODE`    | Edit sheet     | Edit sheet              | Edit sheet    | Edit sheet                | Stop & log (running) / Cancel (paused) |
| `CANCEL`       | nothing        | nothing                 | nothing       | nothing                   | nothing                                |

Anything not in this table is **not** a permitted interaction. New
gestures get added by extending §1, not by sneaking a new column in here.

---

## 5. Open questions (confirm or refute on next test pass)

- Does the pager actually steal before `DRAG_ACTIVATE_DP` on every
  device, or do some need a larger slop? (§2.1)
- Is `HOLD_OVERLAY_MS = 250` long enough that a "fast tap that was a
  little slow" doesn't accidentally pop the overlay? (§2.2)
- Does timer-state-at-emission (§2.8) fire correctly when release lands
  within a few ms of a state change?
- On panels at the screen edge, does §2.5 (leaving panel bounds) trigger
  a platform-level cancel we're not catching?
