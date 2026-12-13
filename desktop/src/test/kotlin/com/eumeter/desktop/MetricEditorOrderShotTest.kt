package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MetricEditorScreen
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Pictures of the metric editor per type, to read the ORDER of its settings
 * off the screen — upstream first ("Entry" and the accumulate mode above the
 * period and goal they shape). A no-op unless SHOT_DIR is set.
 */
class MetricEditorOrderShotTest {
    @Test
    fun `metric editor order screenshots`() {
        val d = System.getenv("SHOT_DIR") ?: return
        val dir = Files.createTempDirectory("editor-order").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        val shots = listOf(
            "boolean-until-changed" to MetricForm(name = "Coffee", inputType = PanelInputType.BOOLEAN, entryBehavior = "until-changed", resetMode = "fixed"),
            "boolean-timestamped"   to MetricForm(name = "Coffee", inputType = PanelInputType.BOOLEAN, entryBehavior = "timestamped", resetMode = "fixed"),
            "numeric-new-entry"     to MetricForm(name = "Weight", inputType = PanelInputType.NUMERIC, accumulate = false, entryMethod = "slider"),
            "numeric-accumulate"    to MetricForm(name = "Water", inputType = PanelInputType.NUMERIC, accumulate = true, entryMethod = "tap"),
            "string"                to MetricForm(name = "Word of the day", inputType = PanelInputType.STRING),
            "multiple-choice"       to MetricForm(name = "Mood", inputType = PanelInputType.MULTIPLE_CHOICE, multipleChoiceOptions = listOf("Good", "Flat", "Low")),
            // One field, no Name (Jim, 2026-10-01); the panel option is behind More.
            "reminder-single"       to MetricForm(inputType = PanelInputType.REMINDER, reminderMode = "single",
                reminderItems = listOf(com.eumeter.ui.util.ReminderEditItem(text = "call mom",
                    schedule = com.eumeter.ui.util.AlarmEditItem(type = "once", time = "17:00")))),
            "alarm"                 to MetricForm(inputType = PanelInputType.ALARM,
                alarmItems = listOf(com.eumeter.ui.util.AlarmEditItem(type = "once", time = "07:30"))),
            "alarm-weekly"          to MetricForm(inputType = PanelInputType.ALARM,
                alarmItems = listOf(com.eumeter.ui.util.AlarmEditItem(type = "weekly", time = "07:30", weekdays = listOf("MON","WED")))),
        )
        try {
            for ((name, form) in shots) {
                val scene = ImageComposeScene(width = 640, height = 1500, density = Density(1f)) {
                    EumeterTheme {
                        MetricEditorScreen(
                            store = s, form = form, onFormChange = {}, onSave = {}, onCancel = {},
                            isNew = false,
                        )
                    }
                }
                try {
                    var now = 0L
                    repeat(20) { now += 16; Thread.sleep(8); scene.render(now * 1_000_000L).close() }
                    File(d, "$name.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                } finally { scene.close() }
            }
        } finally { dir.deleteRecursively() }
    }
}
