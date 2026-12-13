package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineChoice
import com.eumeter.ui.routine.RoutineEditorScreen
import com.eumeter.ui.routine.RoutineHost
import com.eumeter.ui.routine.RoutineTrigger
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * THE ROUTINE EDITOR DRAWS THE THREE NEW TRIGGERS (docs/ROUTINES.md §11.1a):
 * the real shared editor, off screen, opened on a routine started by a
 * timer's end, by a reminder marked done, and by a metric recorded. Each
 * must compose and draw its own fields (a picture different from the plain
 * "At a time" routine's, and from each other's). No pointer is driven here:
 * the chips' places can't be told without a screen. Set SHOT_DIR to keep the
 * pictures.
 */
class RoutineTriggerFieldsShotTest {
    private val host = object : RoutineHost {
        override val device = "this computer"
        override val alarmNote = "alarm note"
        override val askNote = "ask note"
        override fun save(r: Routine) {}
        override fun delete(uid: String) {}
        override suspend fun entryLive(uid: String) = false
        override fun undo(entryUid: String, done: () -> Unit) {}
        override fun runNow(r: Routine) {}
    }
    private val choices = listOf(
        RoutineChoice("tea", "Tea", PanelInputType.TIMER, "Home · page 1"),
        RoutineChoice("chores", "Chores", PanelInputType.REMINDER, "Home · page 1"),
        RoutineChoice("water", "Water", PanelInputType.INTEGER, "Home · page 2"),
    )

    private fun shot(name: String, trigger: RoutineTrigger): IntArray {
        val r = Routine(uid = "r-$name", name = "Routine", trigger = trigger, createdAt = 1L)
        val scene = ImageComposeScene(width = 700, height = 900, density = Density(1f)) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    RoutineEditorScreen(
                        uid = r.uid, load = { r }, choices = choices, surveys = emptyList(), familyOffers = emptyList(),
                        recentAll = emptyList(), host = host, onBack = {},
                    )
                }
            }
        }
        try {
            var t = 0L
            repeat(40) { t += 16; scene.render(t * 1_000_000L).close() }
            val img = scene.render((t + 16) * 1_000_000L)
            System.getenv("SHOT_DIR")?.let { File(it, "routine-trigger-$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            val bmp = Bitmap.makeFromImage(img)
            return IntArray(bmp.width * bmp.height) { i -> bmp.getColor(i % bmp.width, i / bmp.width) }
        } finally { scene.close() }
    }

    @Test
    fun `each new trigger draws its own fields`() {
        val time = shot("time", RoutineTrigger.Time(17, 0))
        val timer = shot("timer", RoutineTrigger.Timer("tea"))
        val anyTimer = shot("timer-any", RoutineTrigger.Timer(null))
        val reminder = shot("reminder", RoutineTrigger.Reminder("chores"))
        val recorded = shot("recorded", RoutineTrigger.Recorded("water"))
        val all = listOf(time, timer, anyTimer, reminder, recorded)
        for (i in all.indices) for (j in i + 1 until all.size) assertFalse("pictures $i and $j are the same", all[i].contentEquals(all[j]))
    }
}
