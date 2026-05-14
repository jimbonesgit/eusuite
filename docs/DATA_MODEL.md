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
| unit            | String?   | display label, e.g. "min", "km", "pages"                       |
| icon            | String?   | Material Symbols name                                          |
| colorHex        | String?   | user-chosen accent                                             |
| description     | String?   |                                                                |
| groupTag        | String?   | used for filtering in log/analysis                             |
| editLockMode    | String    | enum: GRACE_WINDOW / ALWAYS_EDITABLE — configurable per Metric |
| editGraceMinutes| Int?      | only used when editLockMode = GRACE_WINDOW                     |
| isArchived      | Boolean   | default false                                                  |

#### Input Types

| Type      | Widget | Data stored |
|-----------|--------|-------------|
| `YES_NO`  | Tap toggle on panel; configurable daily-reset or timestamped | `valueBool` |
| `COUNT`   | Tap = +1 entry; tap and hold = direct number entry | `valueNumeric` (Int) |
| `DURATION`| Tap and hold → slider or direct entry (minutes) | `valueNumeric` (minutes, Double) |
| `SCALE`   | Tap and hold → slider; configurable min/max/step | `valueNumeric` (Double) |
| `PAGES`   | Same widget as COUNT — tap = +1, hold = direct entry | `valueNumeric` (Int) |
| `TEXT`    | Tap → text input overlay | `valueText` |
| `SURVEY`  | Tap → survey fill flow (references Survey entity) | recorded as SurveyResponse |

`COUNT`, `DURATION`, `SCALE`, and `PAGES` share a unified data row (`valueNumeric`). They have distinct panel widgets.

---

### `MetricEntry`
One timestamped log of a Metric. Multiple entries per day are always allowed (every log is a new row).

| Field        | Type      | Notes                                           |
|--------------|-----------|-------------------------------------------------|
| id           | Long (PK) |                                                 |
| metricId     | Long (FK) | → Metric.id                                     |
| timestamp    | Long      | epoch millis                                    |
| valueNumeric | Double?   | COUNT, DURATION, SCALE, PAGES                   |
| valueBool    | Boolean?  | YES_NO                                          |
| valueText    | String?   | TEXT                                            |
| note         | String?   |                                                 |
| editLockedAt | Long?     | null = in grace window (if applicable); set = locked |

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
  "goal": 60,
  "trueColorHex": "#D4A017",
  "falseColorHex": "#3A3A3A"
}
```

- `showCurrentValue` — whether the current value is visible on the panel face
- `valueMode` — for numeric types: show latest single entry, or today's running total
- `goal` — optional numeric target; panel fill/color animates toward it
- `trueColorHex` / `falseColorHex` — YES_NO type only; defaults to Metric color / grey if not set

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
