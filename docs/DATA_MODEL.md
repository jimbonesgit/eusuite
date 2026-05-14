# eumeter — Data Model

> **Terminology confirmed:** The central 1–100 gesture entry is a **Pulse**. A user-defined trackable data entity is a **Metric**. Panels are views — they are not persisted as data entities.

This document describes the logical data model. Room entity field names will mirror these closely.

---

## Core Entities

### `Pulse`
A 1–100 timestamped reading, captured anywhere in the app via the Pulse gesture.

| Field        | Type      | Notes                                  |
|--------------|-----------|----------------------------------------|
| id           | Long (PK) | auto-generated                         |
| score        | Int       | 1–100                                  |
| note         | String?   | optional free-text annotation          |
| timestamp    | Long      | epoch millis                           |
| tags         | String?   | comma-separated tag strings (phase 2+) |

---

### `Survey`
A user-defined collection of questions.

| Field        | Type      | Notes                                  |
|--------------|-----------|----------------------------------------|
| id           | Long (PK) |                                        |
| title        | String    |                                        |
| description  | String?   |                                        |
| createdAt    | Long      |                                        |
| isArchived   | Boolean   | archived surveys hidden from home      |
| sortOrder    | Int       | user-controlled display order          |

---

### `Question`
A single question belonging to a Survey.

| Field        | Type      | Notes                                          |
|--------------|-----------|------------------------------------------------|
| id           | Long (PK) |                                                |
| surveyId     | Long (FK) | → Survey.id                                    |
| prompt       | String    | question text                                  |
| type         | String    | enum: LIKERT / SLIDER / MULTIPLE_CHOICE / TEXT |
| config       | String    | JSON blob — see question type configs below    |
| sortOrder    | Int       |                                                |
| isRequired   | Boolean   |                                                |

#### Question Type Configs (JSON shape)

**LIKERT** (e.g. 1–5 or 1–7 labeled scale)
```json
{ "min": 1, "max": 5, "minLabel": "Not at all", "maxLabel": "Completely" }
```

**SLIDER** (numeric, continuous)
```json
{ "min": 0, "max": 100, "step": 1, "unit": "min" }
```

**MULTIPLE_CHOICE**
```json
{ "options": ["Option A", "Option B", "Option C"], "multiSelect": false }
```

**TEXT** (free response)
```json
{ "multiline": true, "maxChars": 500 }
```

---

### `SurveyResponse`
One submission (one "fill") of a Survey.

| Field        | Type      | Notes                   |
|--------------|-----------|-------------------------|
| id           | Long (PK) |                         |
| surveyId     | Long (FK) | → Survey.id             |
| completedAt  | Long      | epoch millis            |

---

### `Answer`
One answer to one Question within a SurveyResponse.

| Field        | Type      | Notes                                               |
|--------------|-----------|-----------------------------------------------------|
| id           | Long (PK) |                                                     |
| responseId   | Long (FK) | → SurveyResponse.id                                 |
| questionId   | Long (FK) | → Question.id                                       |
| valueNumeric | Double?   | used for LIKERT, SLIDER                             |
| valueText    | String?   | used for TEXT, or JSON array for MULTIPLE_CHOICE    |

---

### `Metric`
A user-defined trackable thing. Panels on the home screen point at a Metric — they are separate. Creating a panel does not create a Metric; the user creates Metrics independently and assigns panels to them.

| Field        | Type      | Notes                                              |
|--------------|-----------|----------------------------------------------------|
| id           | Long (PK) |                                                    |
| name         | String    | e.g. "Running", "Reading"                          |
| inputType    | String    | enum: YES_NO / DURATION_MIN / COUNT / PAGES / TEXT |
| unit         | String?   | display label, e.g. "min", "pages", "km"           |
| icon         | String?   | Material icon name                                 |
| colorHex     | String?   | user-chosen accent                                 |
| isArchived   | Boolean   |                                                    |
| sortOrder    | Int       |                                                    |

---

### `MetricEntry`
One logged instance of a Metric.

| Field        | Type      | Notes                                   |
|--------------|-----------|-----------------------------------------|
| id           | Long (PK) |                                         |
| metricId     | Long (FK) | → Metric.id                             |
| timestamp    | Long      | epoch millis                            |
| valueNumeric | Double?   | for DURATION_MIN, COUNT, PAGES          |
| valueBool    | Boolean?  | for YES_NO                              |
| valueText    | String?   | for TEXT                                |
| note         | String?   |                                         |

---

## Relationships

```
Survey ──< Question
Survey ──< SurveyResponse ──< Answer >── Question
Pulse (standalone)
Metric ──< MetricEntry
```

### Panel (not persisted as data)
Panels are UI configuration only. A Panel record stores which Metric (or Survey) it points at, its grid size, and its position. It does not own any entries.

---

## Phase 2 Additions (analysis)
- `Tag` entity and many-to-many join with Pulse / MetricEntry
- Aggregation views (weekly averages, streaks)
- Export formats (CSV, JSON) — no schema changes needed, computed at query time
