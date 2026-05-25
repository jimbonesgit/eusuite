# Colour — conceptual goal

The metric edit screen already has the right *shape* of UI: a primary
`ColourPickerRow` (preset swatches + custom hue arc + favourites star
row) that's always visible, plus a second `ColourPickerRow` hidden
behind a `+` text button. The presets list (`COLOUR_PRESETS` in
[app/src/main/kotlin/com/eumeter/app/ui/util/ColorUtils.kt](app/src/main/kotlin/com/eumeter/app/ui/util/ColorUtils.kt))
leads with amber (`#D4860A` = `AmberGlow`), which is the right default.

What's wrong is the **conceptual labelling and wiring**, not the picker UI.

## The two slots — what they should be

Every metric has exactly two colour slots:

- **Complete colour** — used when the metric's goal is met.
  - Always visible in the edit screen.
  - Defaults to amber (`AmberGlow`).
  - Always a user selection (amber is the starting default).

- **Incomplete colour** — used when the goal is not met.
  - Hidden behind a `+ add colour` button.
  - Until the user taps it, the slot stays as the standard grey
    (`BoolFalseDefault` in [Color.kt](app/src/main/kotlin/com/eumeter/app/ui/theme/Color.kt)).
  - Once added, uses the same picker controls as the complete slot.

That's the whole model. Same two slots for every metric type.

## What's wrong in code today

Mapping the current code onto the right model:

- The always-visible **"Completed colour"** picker in
  [ManageScreen.kt](app/src/main/kotlin/com/eumeter/app/ui/screens/manage/ManageScreen.kt)
  writes `state.goalColorHex` → `metric.config.goalColor`. This is the
  *conceptually correct* slot (complete colour) but it is **dead**: no
  renderer reads `goalColor`.

- The collapsed **"+ True-state colour"** picker writes
  `state.colorHex` → `Metric.colorHex` column. This is the slot that
  actually drives rendering — but only for `BooleanPanelContent`
  (`accentColor = metric.colorHex ?: BoolTrueDefault`), and it's
  labelled as a boolean-specific "true-state" colour.

- The boolean panel's "false-state" colour lives separately on
  `Panel.displayConfig.falseColorHex` (panel-scoped, not metric-scoped),
  and is again labelled in true/false terms rather than as the
  incomplete slot.

- Numeric, string, multiple-choice, hue, etc. panels ignore all of the
  above and hard-code `MaterialTheme.colorScheme.primary` for any
  goal/progress accent.

## What needs to change conceptually

- Rename the always-visible picker from "Completed colour" framing
  (kept) but make it the **canonical complete-colour** that *every*
  panel renderer reads — not a dead field.
- Replace the "+ True-state colour" button with "+ add incomplete
  colour". The slot it writes to is the **incomplete colour**, not a
  boolean true-state override.
- Drop boolean-specific framing entirely. Boolean is just one of many
  panel types that picks one of the two slots based on "goal met?".
- Default for the incomplete slot, when not added, is the standard
  grey — no per-panel `falseColorHex` override needed.

The picker UI components themselves (preset row, hue arc swatch,
favourites row) stay as-is.
