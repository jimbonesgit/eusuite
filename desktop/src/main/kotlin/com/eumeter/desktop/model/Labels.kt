package com.eumeter.desktop.model

import org.json.JSONObject

/**
 * The name to SHOW for a metric row.
 *
 * The same rule the shared PanelMetric.label() applies, for the places that
 * still work in raw export rows: a user-set `displayName` in the metric's
 * config wins, otherwise the stored name with the migration's de-duplication
 * suffix stripped.
 *
 * Showing `name` directly — which the desktop did everywhere — exposes both
 * of those: a metric the user renamed keeps showing its old name, and one
 * that was auto-suffixed shows a bare row id the user never typed.
 */
fun JSONObject.metricLabel(): String {
    val custom = runCatching {
        JSONObject(strOrNull("config") ?: "{}")
            .optString("displayName", "").takeIf { it.isNotBlank() }
    }.getOrNull()
    return custom ?: optString("name").stripDedupeSuffix(optLong("id"))
}

/**
 * The 14→15 migration appended " (<rowId>)" to duplicate metric names so a
 * unique index could be added. That suffix is an internal artefact the user
 * never typed, so it is hidden — but only when the number IS this row's id,
 * so a user-typed "Round (3)" survives untouched.
 */
private fun String.stripDedupeSuffix(id: Long): String {
    if (id <= 0) return this
    val match = Regex("""^(.*?)\s+\((\d+)\)$""").find(this) ?: return this
    return if (match.groupValues[2].toLongOrNull() == id) match.groupValues[1] else this
}
