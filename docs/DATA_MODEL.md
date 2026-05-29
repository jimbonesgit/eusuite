# eumeter — Data Model

> **Terminology:**
> - **Pulse** — the central 1–100 gesture entry
> - **Metric** — a user-defined trackable data entity
> - **Panel** — a view widget on the home grid that points at one or more Metrics
> - **Survey** — a standalone question set; a Survey-type Metric references one

---

## ✅ Core Entities

---

### `Pulse`
A 1–100 timestamped reading captured via the Pulse gesture. Standalone — not linked to any Metric.

| Field        | Type      | Notes                                   |
|--------------|-----------|-----------------------------------------|
| id           | Long (PK) | auto-generated                          |
| score        | Int       | 1–100                                   |
| note         | String?   | optional free-text annotation           |
| timestamp    | Long      | epoch millis                            |
| editLockedAt | Long?     | null = still in grace window; set = locked |
| tags         | String?   | Phase 2+                                |

The edit grace window duration is stored in user preferences (configurable per Pulse entry type — same setting applies to all Pulses).

---

### `Metric`
A user-defined trackable entity. Every Metric has a name and an `inputType`. All other fields are optional.

Metric + its first Panel are always created together in one flow, but they remain separate data records.

| Field           | Type      | Notes                                                          |
|-----------------|-----------|----------------------------------------------------------------|
| id              | Long (PK) |                                                               |
| name            | String    | required                                                       |
| inputType       | String    | enum — see Input Types below                                   |
| surveyId        | Long?     | FK → Survey.id — only set when inputType = SURVEY              |
| config          | String?   | JSON — type-specific settings (see Input Types below)          |
| unit            | String?   | display label, e.g. "min", "km", "pages"                       |
| icon            | String?   | Material Symbols name                                          |
| colorHex        | String?   | user-chosen accent                                             |
| description     | String?   |                                                                |
| groupTag        | String?   | used for filtering in log/analysis                             |
| editLockMode    | String    | enum: GRACE_WINDOW / ALWAYS_EDITABLE — configurable per Metric |
| editGraceMinutes| Int?      | only used when editLockMode = GRACE_WINDOW                     |
| isArchived      | Boolean   | default false                                                  |

#### Base Storage Types

These are the four classic data types that MetricEntry can store:

| Base type | MetricEntry field | Kotlin type |
|-----------|-------------------|-------------|
| boolean   | `valueBool`       | Boolean?    |
| numeric   | `valueNumeric`    | Double?     |
| integer   | `valueInt`        | Long?       |
| string    | `valueText`       | String?     |

#### Metric Input Types

The `inputType` enum — the user-facing type of a Metric. Built on the base types above.

| Type              | Base type | Widget / Panel behaviour | `config` JSON keys |
|-------------------|-----------|--------------------------|--------------------|
| `BOOLEAN`         | boolean   | Tap = toggle (default) or split-tap (left zone = false, right = true). State modes: timestamped, daily-reset, persist-until-changed. | `tapMode?: toggle\|split`, `stateMode?: timestamped\|daily-reset\|persist`, `goalValue?: true\|false` |
| `NUMERIC`         | numeric   | Tap = +1 (configurable increment). Hold initiates slider; slide to value; release = logs. Release on manual entry icon = numeric keypad. Stopwatch and/or countdown optionally add in-app widget alongside manual. | `min?`, `max?`, `step?`, `tapIncrement?`, `sliderDefault?`, `enableStopwatch?: bool`, `enableCountdown?: bool`, `targetSeconds?`, `goalValue?`, `goalDirection?: over\|under`, `goalCheckMode?: latest\|total`, `satisfactionCount?`, `periodMode?: rolling\|fixed`, `periodHours?`, `periodResetAnchor?` |
| `INTEGER`         | integer   | Tap = +1 (configurable increment). Hold initiates slider; release = logs; release on manual entry icon = numeric keypad. | `min?`, `max?`, `tapIncrement?`, `sliderDefault?`, `goalValue?`, `goalDirection?: over\|under`, `goalCheckMode?: latest\|total`, `satisfactionCount?`, `periodMode?`, `periodHours?`, `periodResetAnchor?` |
| `STRING`          | string    | Tap → text input overlay | `satisfactionCount?`, `periodMode?: rolling\|fixed`, `periodHours?`, `periodResetAnchor?` |
| `MULTIPLE_CHOICE` | string    | Hold-and-slide-release to select; stores selected label. Manual entry always an option. | `options: [string]`, `satisfactionCount?`, `periodMode?`, `periodHours?`, `periodResetAnchor?` |
| `SURVEY`          | —         | **Deferred — placeholder only.** Full survey system is a dedicated future phase. Data model entries (Survey, Question, SurveyResponse, Answer) exist as forward scaffolding. | `satisfactionCount?`, `periodMode?`, `periodHours?`, `periodResetAnchor?` (uses `surveyId` FK) |

Manual entry is always available for all types regardless of additional input widgets enabled.

**Goal / satisfaction:**
- BOOLEAN: user sets `goalValue` to `true` or `false`.
- NUMERIC / INTEGER: user sets `goalValue` (numeric), `goalDirection` (`over` = reach/exceed, `under` = keep below), and `goalCheckMode` (`latest` = last single entry checked against goal; `total` = running period total checked against goal).
- STRING / MULTIPLE_CHOICE / SURVEY: satisfied by frequency — `satisfactionCount` entries within the measurement period.
- All types support `periodMode` (`rolling` = last N hours always; `fixed` = resets at `periodResetAnchor` e.g. `"06:00"` daily or `"MON 00:00"` weekly). Defaults to rolling 24h.

---

### `MetricEntry`
One timestamped log of a Metric. Multiple entries per day are always allowed (every log is a new row).

| Field        | Type      | Notes                                           |
|--------------|-----------|-------------------------------------------------|
| id           | Long (PK) |                                                 |
| metricId     | Long (FK) | → Metric.id                                     |
| timestamp    | Long      | epoch millis                                    |
| valueNumeric | Double?   | NUMERIC                                         |
| valueInt     | Long?     | INTEGER                                         |
| valueBool    | Boolean?  | BOOLEAN                                         |
| valueText    | String?   | STRING, MULTIPLE_CHOICE                         |
| note         | String?   |                                                 |
| editLockedAt | Long?     | null = in grace window (if applicable); set = locked |
| isSummary    | Boolean   | default false — marks a summary/aggregate row; excluded from period sums and goal checks |
| isReset      | Boolean   | default false — auto-written by `ResetMetricsUseCase` at a fixed-period boundary; marks the start of a new period; never a real user entry |

SURVEY-type Metrics do not produce MetricEntry rows — they produce SurveyResponse rows.

---

### `Survey`
A standalone reusable question set. Multiple Metrics can reference the same Survey.

| Field        | Type      | Notes                             |
|--------------|-----------|-----------------------------------|
| id           | Long (PK) |                                   |
| title        | String    |                                   |
| description  | String?   |                                   |
| createdAt    | Long      |                                   |
| isArchived   | Boolean   |                                   |

---

### `Question`
A single question belonging to a Survey.

| Field        | Type      | Notes                                              |
|--------------|-----------|----------------------------------------------------|
| id           | Long (PK) |                                                    |
| surveyId     | Long (FK) | → Survey.id                                        |
| prompt       | String    |                                                    |
| type         | String    | enum: LIKERT / SLIDER / MULTIPLE_CHOICE / TEXT     |
| config       | String    | JSON blob — see configs below                      |
| sortOrder    | Int       |                                                    |
| isRequired   | Boolean   |                                                    |

#### Question Config JSON shapes

**LIKERT**
```json
{ "min": 1, "max": 5, "minLabel": "Not at all", "maxLabel": "Completely" }
```
**SLIDER**
```json
{ "min": 0, "max": 100, "step": 1, "unit": "min" }
```
**MULTIPLE_CHOICE**
```json
{ "options": ["A", "B", "C"], "multiSelect": false }
```
**TEXT**
```json
{ "multiline": true, "maxChars": 500 }
```

---

### `SurveyResponse`
One completion of a Survey (triggered by logging a SURVEY-type Metric).

| Field        | Type      | Notes                           |
|--------------|-----------|---------------------------------|
| id           | Long (PK) |                                 |
| surveyId     | Long (FK) | → Survey.id                     |
| metricId     | Long?     | → Metric.id (the trigger, if any) |
| completedAt  | Long      | epoch millis                    |

---

### `Answer`
One answer to one Question within a SurveyResponse.

| Field        | Type      | Notes                                             |
|--------------|-----------|---------------------------------------------------|
| id           | Long (PK) |                                                   |
| responseId   | Long (FK) | → SurveyResponse.id                               |
| questionId   | Long (FK) | → Question.id                                     |
| valueNumeric | Double?   | LIKERT, SLIDER                                    |
| valueText    | String?   | TEXT, or JSON array for MULTIPLE_CHOICE           |

---

### `Panel`
A view widget on the home grid. Persisted as user configuration — owns no entries.

A Panel can point at **one or more Metrics** (compound panel). When multiple Metrics are assigned, the panel is horizontally scrollable/swipeable between them.

| Field           | Type      | Notes                                                     |
|-----------------|-----------|-----------------------------------------------------------|
| id              | Long (PK) |                                                           |
| gridCol         | Int       | column position in home grid                              |
| gridRow         | Int       | row position                                              |
| gridColSpan     | Int       | width in grid units (e.g. 1 or 2)                         |
| gridRowSpan     | Int       | height in grid units                                      |
| displayConfig   | String    | JSON blob — see Panel Display Config below                |
| sortOrder       | Int       | for user-controlled ordering                              |

#### `PanelMetric` (join table)
Maps Metrics to their Panel(s). Ordered for compound panels.

| Field        | Type      | Notes                            |
|--------------|-----------|----------------------------------|
| panelId      | Long (FK) | → Panel.id                       |
| metricId     | Long (FK) | → Metric.id                      |
| position     | Int       | order within a compound panel    |

#### Panel Display Config (JSON)

```json
{
  "showCurrentValue": true,
  "valueMode": "latest | total",
  "trueColorHex": "#D4A017",
  "falseColorHex": "#3A3A3A",
  "satisfactionMode": "any | all | custom",
  "satisfactionRule": { "op": "and", "children": [ {"metric": 1}, {"op": "or", "children": [{"metric": 2}, {"metric": 3}]} ] }
}
```

- `showCurrentValue` — whether the current value is visible on the panel face. Applies to all types; when hidden, the panel briefly illuminates then fades on any log to confirm.
- `valueMode` — for numeric types: show latest single entry, or today's running total
- `trueColorHex` / `falseColorHex` — BOOLEAN type only; defaults to Metric color / grey if not set
- `satisfactionMode` — compound panels only: `"any"` (any metric satisfied), `"all"` (all satisfied), or `"custom"` (arbitrary AND/OR rule tree stored in `satisfactionRule`). Goal thresholds come from each Metric's own config.
- `satisfactionRule` — present when `satisfactionMode` is `"custom"`. A JSON rule tree: a leaf is `{"metric": <id>}`; a group is `{"op": "and"|"or", "children": [...]}`. Nodes can be nested arbitrarily to express any boolean combination.

---

## Relationships

```
Pulse (standalone)

Metric ──< MetricEntry
Metric >── Survey (optional, only SURVEY type)

Survey ──< Question
Survey ──< SurveyResponse ──< Answer >── Question
SurveyResponse >── Metric (the trigger)

Panel ──< PanelMetric >── Metric  (one Panel → many Metrics for compound)
```

---

## ⚠ Phase 2 Additions (not yet designed)
- `Tag` entity + many-to-many joins (Pulse, MetricEntry)
- Aggregation/summary queries (daily totals, streaks, rolling averages)
- Export (CSV / JSON) — no schema changes, computed at query time
- Correlation queries across Metrics and Pulse
