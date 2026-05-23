# eumeter — Iterative Build Plan

> Goal: get the app from "assume nothing works" → fully working UI, **one small slice at a time**.
> Each slice is small enough to build, test on device, and tick off in a few minutes.
> Do **one slice per agent session.** Don't skip ahead. Don't bundle slices.
>
> Scope reference: [UI_DESIGN.md](UI_DESIGN.md), [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md).
> Workflow rules (read once): [agent rules](#agent-rules-tldr) at the bottom.

Status per slice: `[ ]` not yet · `[~]` ready-for-user-test · `[x]` user-verified on device · `[!]` broken (highest priority).

---

## Stage 0 — App boots

- [x] **0.1 Build** — `./gradlew assembleDebug` succeeds and produces an APK.
- [x] **0.2 Launch** — install, open, see *something* (even empty home). No crash.
- [x] **0.3 Reopen** — close, reopen. No DB/migration crash.
- [x] **0.4 Corner nav** — gear/corner icon → Manage → back → Home, no crash.
- [x] **0.5 All screens reachable** — Home, Manage, Log, Settings each open and back-button returns home cleanly.

---

## Stage 1 — Pulse, the always-present primary

Every slice here is on top of an empty home (no panels needed yet).

- [x] **1.1 Button visible** — glowing Pulse button sits bottom-center on every screen (Home, Manage, Log, Settings).
- [x] **1.2 Tap does nothing** — single tap navigates to Home (intentional change from original spec); double-tap navigates to Log; neither logs a pulse.
- [x] **1.3 Hold shows arc** — press-and-hold makes the arc expand outward. Releasing immediately = nothing happens. Background fades to black as thumb leaves center.
- [x] **1.4 Drag updates value** — holding and dragging around the arc shows a 1–100 number that changes with thumb position.
- [x] **1.5 Arc color shifts** — color along the arc changes as the value changes (warm palette, no blue).
- [x] **1.6 Release commits** — hold, drag to ~50, release outside center → pulse entry exists in Log with value 50.
- [x] **1.7 Return-to-center cancels** — hold, drag out, drag back to center, release → **no** entry created.
- [x] **1.8 Post-pulse chip appears** — after a successful pulse, a chip is visible near the button.
- [x] **1.9 Chip → note** — tapping the chip opens a note input; submitting saves the note onto that pulse (visible in Log); chip dismisses; "Saved" confirmation flashes.
- [x] **1.10 Chip fades** — chip disappears after the grace window passes if untapped.
- [x] **1.11 Locked pulse warning** — once grace window has elapsed, attempting to edit that pulse from Log requires explicit confirmation dialog.
- [ ] **1.12 Side icons (later polish)** — permanent note + color icons flank the Pulse button; tapping within grace edits last pulse. Detailed slices in Stage 14.

---

## Stage 2 — Create one metric, see one panel

Add the *minimum* to get panels on the screen. One type at a time.

- [ ] **2.1 Add BOOLEAN metric** — Manage → Add → BOOLEAN → name → save. No crash.
- [ ] **2.2 Panel appears on Home** — return to Home; a panel for that metric is visible.
- [ ] **2.3 Metric appears in Manage list** — Manage shows it with the type label.
- [ ] **2.4 Add NUMERIC metric** — same flow; panel appears.
- [ ] **2.5 Add INTEGER metric** — same.
- [ ] **2.6 Add STRING metric** — same.
- [ ] **2.7 Add MULTIPLE_CHOICE metric** (≥2 options) — same.
- [ ] **2.8 Archive removes panel** — archiving from Manage removes panel from Home; metric still shown archived in Manage.
- [ ] **2.9 Empty home state** — with 0 active panels, Home shows a welcome/prompt screen, not a blank grid.

---

## Stage 3 — BOOLEAN panel works

- [ ] **3.1 Tap toggles** — tap flips between grey (false) and accent color (true).
- [ ] **3.2 Each tap = new entry** — tap 3×; Log shows 3 entries for that metric.
- [ ] **3.3 Long-press → edit sheet** — long-press opens `PanelEditSheet`.
- [ ] **3.4 Custom true/false colors** — change colors in sheet; panel reflects them.
- [ ] **3.5 Goal value reflected** — set `goalValue=true`; after logging true, panel shows a satisfied state.
- [ ] **3.6 Split-tap mode** — switch to `tapMode: split`; left half logs false, right half logs true; faint vertical divider visible.
- [ ] **3.7 State mode `daily-reset`** — log "true" "yesterday" (use clock skew or fixture); today the panel shows unset until logged again.
- [ ] **3.8 State mode `persist-until-changed`** — value persists across days regardless of period.

---

## Stage 4 — NUMERIC panel works (basic → advanced)

- [ ] **4.1 Tap = +1** — tap increments by `tapIncrement` (default 1); Log gets entry.
- [ ] **4.2 Value mode toggle** — switch between "latest entry" and "today's total"; panel display updates.
- [ ] **4.3 Hold activates slider (in-panel)** — press-and-hold shows the current in-panel chip slider (existing behavior).
- [ ] **4.4 Drag updates slider value** — value display updates while dragging.
- [ ] **4.5 Slider release commits** — releasing away from any icon logs that value.
- [ ] **4.6 Slider expands to full overlay** — replace in-panel chip with full-width overlay above the grid (no reflow). 4.3–4.5 still work through it.
- [ ] **4.7 Gear icon as release target** — after hold threshold, gear icon fades in on the panel; releasing on it opens `PanelEditSheet` instead of logging.
- [ ] **4.8 Manual-entry icon as release target** — same idea; releasing on it opens a **numeric keypad** dialog; keypad submit = log.
- [ ] **4.9 Goal fill indicator** — panel fills toward goal as entries accumulate.
- [ ] **4.10 Goal check mode `latest`** — satisfaction = most recent entry only.
- [ ] **4.11 Goal check mode `total`** — satisfaction = running period total.
- [ ] **4.12 Stopwatch widget** — `enableStopwatch=true`: tap timer to start/pause, long-tap reset, stop logs elapsed seconds.
- [ ] **4.13 Countdown widget** — `enableCountdown=true` + `targetSeconds`: counts down, at zero vibrates and auto-logs.

---

## Stage 5 — INTEGER panel (mostly mirrors NUMERIC)

Per [IMPLEMENTATION_PLAN Track 2C](IMPLEMENTATION_PLAN.md) NUMERIC and INTEGER share one composable. After Stage 4 most of this should just-work; verify and patch where storage type differs.

- [ ] **5.1 Tap = +1 integer** — increment is integer; storage in `valueInt`.
- [ ] **5.2 Slider snaps to integers** — only whole-number positions are landable.
- [ ] **5.3 Keypad rejects decimals** — manual entry rejects `.` for INTEGER.
- [ ] **5.4 Goal indicator on integer** — fill reflects integer total / latest correctly.

---

## Stage 6 — STRING panel works

- [ ] **6.1 Tap → text dialog** — tapping opens text input.
- [ ] **6.2 Submit logs entry** — Log shows the text.
- [ ] **6.3 Frequency goal** — `satisfactionCount=3` in period: after 3 entries, panel marks satisfied.

---

## Stage 7 — MULTIPLE_CHOICE panel works

- [ ] **7.1 Hold reveals options** — press-and-hold reveals a vertical list of options rising from the panel.
- [ ] **7.2 Slide highlights option** — sliding finger up/down the list highlights different options.
- [ ] **7.3 Release on option logs** — releasing on a highlighted option logs that option.
- [ ] **7.4 Manual entry available** — a "manual entry" affordance is reachable from the same overlay.
- [ ] **7.5 Frequency goal** — same as 6.3.

---

## Stage 8 — Panel layout (global edit mode)

Only start once Stages 3–7 each have their first 2–3 slices verified.

- [ ] **8.1 Long-press enters edit mode** — long-pressing any panel makes **all** panels show handles (move, corner-resize, remove ✕).
- [ ] **8.2 Drag-to-move** — drag by move handle; neighbours reflow live.
- [ ] **8.3 Corner-drag-to-resize** — drag corner; `colSpan`/`rowSpan` update; neighbours push.
- [ ] **8.4 Remove (✕) deletes panel only** — metric remains in Manage.
- [ ] **8.5 Done persists** — "Done" exits edit mode; layout survives app restart.
- [ ] **8.6 Cancel discards** — back-button exit without Done discards pending moves.

---

## Stage 9 — Compound panels

Compound panels are managed using the homescreen-folder interaction model (see UI_DESIGN.md — Compound Panel Edit Mode). No popup or slide-to-remove.

- [ ] **9.1 Drag-merge creates compound panel** — in edit mode, drag one panel on top of another; they merge into a compound panel containing both Metrics; dragged panel is removed from the grid.
- [ ] **9.2 Undo button appears on the panel, not globally** — immediately after merge, a small "Undo" button is overlaid on the compound panel itself (not a bottom snackbar or global toast).
- [ ] **9.3 Undo button is transient** — disappears automatically after ~3 seconds; also disappears immediately on any further grid interaction.
- [ ] **9.4 Undo reverses merge** — tapping the undo button restores both panels to their previous positions and sizes.
- [ ] **9.5 Tap to open in edit mode** — tapping a compound panel in edit mode opens it in-place; contained Metrics appear as draggable sub-cards; surrounding grid dims.
- [ ] **9.6 Drag sub-card out to extract** — dragging a sub-card beyond the compound panel boundary extracts it as a new standalone panel; compound panel closes.
- [ ] **9.7 Drag standalone panel in to add** — dragging a standalone panel from the grid into an open compound panel merges its Metric in.
- [ ] **9.8 Last extraction rejected** — cannot drag out the last sub-card (snaps back); extracting to one Metric converts it to a regular panel.
- [ ] **9.9 Tap outside to close** — tapping outside (or pressing Back) collapses the open compound panel.
- [ ] **9.10 Swipe between metrics** — horizontal swipe inside the compound panel switches metric; each metric's interaction still works.
- [ ] **9.11 Vertical scroll still works** — vertical drag scrolls the grid; horizontal stays inside the panel.
- [ ] **9.12 Satisfaction `any`** — satisfied if any contained metric is satisfied.
- [ ] **9.13 Satisfaction `all`** — only when all satisfied.
- [ ] **9.14 Satisfaction `proportion`** — fill reflects fraction satisfied.

---

## Stage 10 — Value visibility flash

- [ ] **10.1 Hidden stays hidden** — `showValue=false` panel shows no number normally.
- [ ] **10.2 Log triggers flash** — on log, the value briefly illuminates then fades back to hidden.

---

## Stage 11 — Period reset semantics

- [ ] **11.1 Rolling 24h default** — entries older than 24h drop out of "today's total" and goal calc.
- [ ] **11.2 Custom rolling period** — e.g. 12h respected.
- [ ] **11.3 Fixed daily anchor** — e.g. 06:00 reset, not midnight.
- [ ] **11.4 Weekly fixed reset** — Monday 00:00 anchor works.

---

## Stage 12 — Log / History

- [ ] **12.1 List grouped by date** — pulses + metric entries + notes + hues + audio, newest first.
- [ ] **12.2 Entry-type filter chips** — All / Pulse / Word / Hue / Audio filter the list; each shows only matching entry types.
- [ ] **12.3 Per-metric filter chips** — a second chip row shows metric names; selecting one filters to that metric's entries.
- [ ] **12.4 Active/Archived/All metric scope** — when archived metrics exist, scope selector chips (Active / Archived / All metrics) appear in the per-metric row to control which metrics are shown as filter chips.
- [ ] **12.5 Audio entries visible** — audio recordings appear in the list and under the Audio filter chip.
- [ ] **12.6 Note preview in row** — metric entries with a note attached show the note text (truncated) in the collapsed row without needing to expand.
- [ ] **12.7 Entry detail** — tapping an entry expands or navigates to a detail view.
- [ ] **12.8 Edit in grace** — recent entries show Edit; editing updates the value.
- [ ] **12.9 Locked entry warning** — old entries require explicit confirm dialog to edit.
- [ ] **12.10 Delete with confirm** — delete works, confirmation required.
- [ ] **12.11 Lazy lock on launch** — opening the app marks past-grace entries as locked (single DB write on launch).

---

## Stage 13 — Settings

- [ ] **13.1 Pulse grace window** — change persists across restart and is honored by 1.11 / 12.5.
- [ ] **13.2 Default metric edit-lock mode** — persists; applied to newly created metrics.
- [ ] **13.3 Theme** — dark / light / system toggle applies live.
- [ ] **13.4 Notifications/reminders** — placeholder UI saves preference (full system deferred).
- [ ] **13.5 Export** — CSV/JSON export (Phase 2, likely deferred).

---

## Stage 14 — Pulse polish (side icons)

- [ ] **14.1 Side icons visible** — note + color icons flank the Pulse button on all screens.
- [ ] **14.2 Side note edits last pulse** — within grace, tapping the note icon opens note input for the last pulse.
- [ ] **14.3 Side color edits last pulse** — same, for color/tag.
- [ ] **14.4 Outside grace** — define and implement behavior (no-op vs standalone note) — confirm with user before building.

---

## How to use this plan

1. **Pick the lowest unchecked slice.** That's the next task.
2. Hand it to an agent: *"Work only on slice X.Y. Touch only what that slice needs. When build is green and you've reasoned through the verify step, mark it `[~]` and stop."*
3. Install on device. Run the verify action in the slice. Works → `[x]`. Doesn't → `[!]` (now top priority; no new work on top).
4. If an agent wants to fix something off-plan, redirect: add it as a numbered slice in the right stage, then schedule it normally.

---

## Agent rules (TL;DR)

- **One slice per session.** No bundling.
- **Touch only the files that slice needs.** No "while I'm here" refactors.
- **Build stays green** after every edit (`./gradlew :app:compileDebugKotlin`).
- **Only the user marks `[x]`.** Agents mark `[~]` after the build is green and the slice's spec match is reasoned.
- If a previously `[x]` slice becomes `[!]`, **revert the commit**. Don't patch forward.
- Disk-sync gotcha: after editing a `.kt` file, grep the disk for the new string. If absent, fall back to a Python write — see [/memories/repo/measure-tool-disk-issue.md].
- Found an unrelated bug? Add a numbered slice for it in the right stage and stop. Don't sidetrack.
