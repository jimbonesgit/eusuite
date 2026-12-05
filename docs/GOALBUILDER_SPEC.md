# eumeter — GoalBuilder Implementation Spec

> **Status**: BUILT 2026-12-04, differently placed than this brief says: one shared implementation in `ui-core/src/main/kotlin/com/eumeter/ui/goal/` for phone and desktop (no `app/`-only screen, no Hilt view model: the builder edits the engine's `GoalExpr` directly and the hosts hand it the goal). What was built, where it is reached from and how it differs is listed in the status note of `GOAL_LOGIC_SPEC.md` Part 10. The file structure and view-model design below are kept as the original brief only.
>
> **Prerequisite reading**: `GOAL_LOGIC_SPEC.md` Parts 1–9 are fully implemented. The GoalBuilder is the UI layer that lets power users construct `goalExpr` / `panelGoalExpr` trees graphically without editing JSON. The UX design for the builder is already fully specified in `GOAL_LOGIC_SPEC.md` Part 10 — this document adds file structure, data flow, ViewModel design, and integration points not covered there.
>
> Read `GOAL_LOGIC_SPEC.md §10` before this document. This doc is additive; it doesn't repeat the UX spec.

---

## 1. Scope

The GoalBuilder covers two surfaces:

1. **Metric-level**: editing `goalExpr` on a single metric. Opened from the metric create/edit screen.
2. **Compound panel-level**: editing `panelGoalExpr` on a compound panel. Opened from the compound config sheet.

Both surfaces use the same `GoalBuilderScreen` composable. A parameter distinguishes which context is being edited.

GoalBuilder does **not** replace the standard goal fields (goal value, direction, period). Those continue to write legacy keys. GoalBuilder only writes `goalExpr` / `panelGoalExpr`. When `goalExpr` is present, the standard fields are replaced with a read-only summary + "Edit advanced goal →" link. See `GOAL_LOGIC_SPEC.md §10.9` for the mutual-exclusion rule.

---

## 2. Files to create

```
app/src/main/kotlin/com/eumeter/app/
  ui/screens/goalbuilder/
    GoalBuilderScreen.kt        ← full-screen modal, entry point
    GoalBuilderViewModel.kt     ← state + JSON serialization round-trip
    components/
      RuleCard.kt               ← AtomCard / GroupCard switch
      AtomCard.kt               ← single-condition row with type picker
      GroupCard.kt              ← AND/OR group containing child RuleCards
      ConditionTypePicker.kt    ← categorised atom type dropdown
      PeriodPicker.kt           ← reusable period selector
      ExcludeFilterRow.kt       ← day-of-week chips for SubPeriodFrequency
      ValueFilterRow.kt         ← numeric / string value filter inline expander
      AtomForms.kt              ← per-atom inline parameter forms
      PreviewLine.kt            ← live plain-English summary
```

---

## 3. GoalBuilderViewModel

```kotlin
@HiltViewModel
class GoalBuilderViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository : PanelRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    // Context: editing a metric goalExpr or a compound panelGoalExpr
    val mode   : GoalBuilderMode  // sealed: MetricGoal(metricId) | CompoundGoal(panelId)
    val metrics: StateFlow<List<Metric>>  // needed for compound rawCheck metric picker

    // The tree being edited. Root is always a single GoalExpr node.
    // Null = no expression set (user hasn't configured one yet).
    private val _root = MutableStateFlow<GoalExprNode?>(null)
    val root: StateFlow<GoalExprNode?> = _root.asStateFlow()

    // Plain-English preview of the current tree (see §10.1)
    val previewText: StateFlow<String>

    // Called when the user taps Done — serialises tree → JSON, saves to metric/panel config
    fun save()

    // Tree mutation operations (called from UI):
    fun setRoot(node: GoalExprNode)
    fun updateNode(id: NodeId, update: GoalExprNode.() -> GoalExprNode)
    fun deleteNode(id: NodeId)   // removes node from its parent group
    fun duplicateNode(id: NodeId)
    fun wrapInGroup(id: NodeId, op: GroupOp)  // AND / OR
    fun addChildToGroup(groupId: NodeId)
    fun flipGroupOp(groupId: NodeId)  // AND ↔ OR
    fun clearGoalExpr()  // removes goalExpr entirely, restoring legacy key path
}
```

### GoalExprNode — in-memory tree

A UI-layer tree separate from the `GoalExpr` sealed class (which is the domain model). Each node carries a stable `NodeId` (UUID) so Compose can key recompositions correctly.

```kotlin
sealed class GoalExprNode {
    abstract val id: NodeId

    data class Atom(
        override val id: NodeId = NodeId.new(),
        val atomType  : AtomType,       // enum: BoolInPeriod, BoolCount, ... all ops
        val params    : AtomParams,     // sealed: one data class per AtomType
    ) : GoalExprNode()

    data class Group(
        override val id      : NodeId = NodeId.new(),
        val op               : GroupOp,  // AND | OR
        val children         : List<GoalExprNode>,  // non-empty
    ) : GoalExprNode()
}

// AtomParams sealed hierarchy — one per atom type, holding all editable fields
// with sensible defaults so a newly-created atom is immediately valid.
sealed class AtomParams {
    data class BoolInPeriodParams(
        val target: Boolean = true,
        val period: PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class BoolCountParams(
        val target: Boolean = true,
        val count : Int = 1,
        val period: PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class BoolSubPeriodFrequencyParams(
        val target        : Boolean = true,
        val count         : Int = 5,
        val subPeriod     : SubPeriodSpec = SubPeriodSpec.Day,
        val subPeriodAnchor: String = "",
        val period        : PeriodSpec = PeriodSpec.Rolling(168.0),
        val excludeFilter : ExcludeFilterParams = ExcludeFilterParams(),
    ) : AtomParams()

    data class NumLatestParams(
        val threshold: Double = 0.0,
        val direction: Direction = Direction.Over,
        val period   : PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class NumSumParams(
        val target: Double = 0.0,
        val period: PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class NumCountParams(
        val count      : Int = 1,
        val period     : PeriodSpec = PeriodSpec.Reset,
        val valueFilter: NumericValueFilterParams? = null,
    ) : AtomParams()

    data class NumAverageParams(
        val threshold: Double = 0.0,
        val direction: Direction = Direction.Over,
        val period   : PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class NumSubPeriodFrequencyParams(
        val count         : Int = 3,
        val subPeriod     : SubPeriodSpec = SubPeriodSpec.Day,
        val subPeriodAnchor: String = "",
        val period        : PeriodSpec = PeriodSpec.Rolling(168.0),
        val excludeFilter : ExcludeFilterParams = ExcludeFilterParams(),
        val subGoal       : GoalExprNode = defaultSubGoalFor(/* type */),
    ) : AtomParams()

    data class StrCountParams(
        val count      : Int = 1,
        val period     : PeriodSpec = PeriodSpec.Reset,
        val valueFilter: StringValueFilterParams? = null,
    ) : AtomParams()

    data class StrLatestIsParams(
        val values: List<String> = emptyList(),
        val period: PeriodSpec = PeriodSpec.Reset,
    ) : AtomParams()

    data class StrSubPeriodFrequencyParams(
        val count         : Int = 3,
        val subPeriod     : SubPeriodSpec = SubPeriodSpec.Day,
        val subPeriodAnchor: String = "",
        val period        : PeriodSpec = PeriodSpec.Rolling(168.0),
        val excludeFilter : ExcludeFilterParams = ExcludeFilterParams(),
        val subGoal       : GoalExprNode,
    ) : AtomParams()

    // Compound-only leaves
    data class ConstituentSatParams(val metricId: Long) : AtomParams()
    data class RawCheckParams(val metricId: Long, val check: GoalExprNode) : AtomParams()
}

// PeriodSpec — UI-layer representation of the four period forms
sealed class PeriodSpec {
    object Reset : PeriodSpec()
    object SubPeriod : PeriodSpec()  // only valid inside subGoal
    data class Rolling(val hours: Double) : PeriodSpec()
    data class Fixed(val anchor: String) : PeriodSpec()
}
```

### Serialization

`GoalBuilderViewModel` provides:
- `fun loadFromJson(json: String): GoalExprNode` — parse `GoalExpr` JSON → `GoalExprNode` tree (for editing an existing expression)
- `fun toJson(node: GoalExprNode): String` — serialize `GoalExprNode` → `GoalExpr` JSON (for saving)

These are thin adapters over `GoalExprSerializer` (the existing domain-layer serializer). The ViewModel round-trips through that serializer on load and on save, keeping the domain model as the canonical schema.

---

## 4. Screen structure and navigation

```
CreateMetricScreen / MetricDetailScreen
  └─ "Advanced goal →" TextButton  (appears in place of standard goal fields when goalExpr is set;
                                     or as a secondary action when no goalExpr is set yet)
       └─ navigate to GoalBuilderScreen(mode = MetricGoal(metricId))

CompoundConfigSheet  (existing compound panel edit flow)
  └─ "Advanced front-face goal →" TextButton
       └─ navigate to GoalBuilderScreen(mode = CompoundGoal(panelId))
```

`GoalBuilderScreen` is a full-screen modal (same `ModalBottomSheet` or `Scaffold` pattern as CreateMetricScreen). On **Done**, it calls `GoalBuilderViewModel.save()` which writes the serialized JSON to the metric/panel config and navigates back.

---

## 5. Integration with CreateMetricViewModel / MetricDetailViewModel

When `goalExpr` is stored in the metric config:
- `CreateMetricUiState` / `MetricDetailViewModel.toUiState()` should detect its presence and populate a `goalExprJson: String?` field (nullable — null = no GoalExpr).
- When `goalExprJson != null`, the standard goal fields (goalValue, boolGoalType, etc.) in the config sheet are replaced with a summary line rendered by `PreviewLine` (read-only mode).
- `buildConfig()` must preserve `goalExpr` in the output JSON when it is set (currently it does not write it because there is no UI field for it).

### Changes needed in `CreateMetricUiState`:

```kotlin
val goalExprJson: String? = null,  // null = using legacy keys; non-null = using GoalExpr
```

### Changes needed in `buildConfig()` (both ViewModels):

```kotlin
// At the end, before return:
state.goalExprJson?.let { obj.put("goalExpr", JSONObject(it)) }
```

### Changes needed in `MetricDetailViewModel.toUiState()`:

```kotlin
goalExprJson = cfg.optJSONObject("goalExpr")?.toString(),
```

---

## 6. PlainEnglish preview generation

`PreviewLine` renders a live summary sentence. Implementation lives in a pure function:

```kotlin
fun goalExprToEnglish(node: GoalExprNode, metricType: Metric.InputType, depth: Int = 0): String
```

Rules:
- Depth ≤ 3: generate a single sentence.
- Depth > 3: fall back to a structured outline (indented bullet list).
- Depth > 5: show a warning chip "This goal is very complex — consider splitting".

Example outputs:
- `BoolInPeriod(target=true, period=Reset)` → *"Was logged as Yes in the current period"*
- `BoolSubPeriodFrequency(count=5, subPeriod=Day, period=Rolling(168h))` → *"Done on at least 5 days in the last 7 days"*
- `AND[NumAverage(≥7, rolling:168h), NumCount(5, rolling:168h)]` → *"Average ≥ 7 AND logged at least 5 times — both in the last 7 days"*

This function does not need to be exhaustive on day one; a fallback of `"[Complex goal — tap to view]"` is acceptable for trees it can't summarise.

---

## 7. Validation

Validated on Done (before saving):

| Rule | Error |
|---|---|
| Composite children must be non-empty | Cannot save an empty AND/OR group |
| `SubPeriodFrequency` subGoal must be a valid atom for the metric type | "Sub-condition is not valid for this metric type" |
| `ExcludeFilter.daysOfWeek` only valid when sub-period unit is `day` | "Day-of-week exclusion only applies to daily sub-periods" |
| `constituentSat` / `rawCheck` only valid in compound GoalBuilder | (hidden from type picker in metric mode — can't occur) |
| `rawCheck.check` atoms must match the referenced metric's type | "This condition doesn't apply to metric X (type Y)" |
| `strLatestIs.values` non-empty | "Must specify at least one value to match" |

Validation is non-blocking during editing (errors shown inline on the relevant card). Only blocks the Done button.

---

## 8. History table writes

When `GoalBuilderViewModel.save()` succeeds, it must write to the history tables per `GOAL_LOGIC_SPEC.md §11.1`:

- Metric goal: insert into `metric_goal_expr_history(metricId, exprJson, effectiveFrom=now)`.
- Panel goal: insert into `panel_goal_expr_history(panelId, exprJson, effectiveFrom=now)`.
- Clearing a goal: insert a row with `exprJson = null` to mark the end of the expression's applicability.

The `GoalExprHistoryDao` (already exists) should be injected into `GoalBuilderViewModel` for this.

---

## 9. Deferred / out of scope for V1

- **"Convert to simple goal"** action (§10.9 — reducibility back to legacy keys): deferred. Not blocking.
- **`nthOccurrence` exclude filter** (§1.4): the ExcludeFilter component only surfaces `daysOfWeek` in V1. `nthOccurrence` is JSON-writable by hand and evaluated correctly by `GoalExprEvaluator` — it just has no UI yet.
- **`subPeriod: "week"` and `"month"`** in the sub-period unit picker: include `"day"` and `"hours:N"` in V1. Week and month sub-periods are evaluated correctly by the evaluator; they just need to be wired into the UI dropdown.
- **Deep tree validation warnings (depth > 5)**: implement as a cosmetic advisory chip; it does not block save.

---

## See also (2026-09-23)

`SATURATION_SPEC.md` › "Noted for later: fill and saturation as two separable
channels" — if a goal panel ever shows a proportional fill as well as colour
saturation, the choice of what each channel encodes belongs here.
