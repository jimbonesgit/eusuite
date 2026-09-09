package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.reminder.ReminderManagerContent
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import org.json.JSONObject

/**
 * THE REMINDER MANAGER on desktop — the phone's ReminderManagerScreen,
 * ported. A tap on a reminder panel opens it; the drawing is the shared
 * [ReminderManagerContent]; what is desktop here is only the store: every
 * valid change rewrites the metric's `reminders` config (the same path the
 * editor's Save takes), and arming patches one flag in place. The ticker
 * reads the config on its next pass, so a reminder added here is live at
 * once.
 */
@Composable
internal fun ReminderManagerPane(
    store: DesktopStore,
    metric: JSONObject,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val uid = metric.optString("uid")
    val config = metric.optString("config").ifBlank { null }
    val items = remember(config) { parseReminderEditItems(config) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        ReminderManagerContent(
            title = metric.optString("name").ifBlank { "Reminders" },
            items = items,
            onItemsChange = { next ->
                val cfg = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
                cfg.put("reminders", remindersToJson(next))
                val out = cfg.toString()
                if (out != config) store.editRow(T.METRICS, uid) { put("config", out) }
            },
            onToggleArmed = { index, armed ->
                configWithReminderArmed(config, index, armed)?.let { next ->
                    store.editRow(T.METRICS, uid) { put("config", next) }
                }
            },
            onBack = onBack,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private val MaterialTheme get() = androidx.compose.material3.MaterialTheme
