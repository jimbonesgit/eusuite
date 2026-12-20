package com.eumeter.eustudio.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import java.io.File

/** The phone's Back in the tests: the last one drawn that is on takes it, as Android's does. */
internal object Backs {
    val on = ArrayList<() -> Unit>()
    fun press() { (on.lastOrNull() ?: error("nothing takes Back here"))() }
}

@Composable
internal fun OnBack(enabled: Boolean = true, onBack: () -> Unit) {
    val now by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val one = { now() }
        if (enabled) Backs.on.add(one)
        onDispose { Backs.on.remove(one) }
    }
}

/** What the activity does, noted instead of done. */
internal class FakeDoor(override val home: File, private val close: () -> Unit) : PhoneDoor {
    val asked = ArrayList<String>()
    override var micAllowed = false
    override var micRefusedForGood = false
    override fun importProject(then: (File?, String) -> Unit) { asked += "import"; then(null, "That is not a zip") }
    override fun exportProject(folder: File, say: (String) -> Unit) { asked += "zip"; say("Saved as ${folder.name}.zip") }
    override fun exportWav() { asked += "save" }
    override fun shareWav() { asked += "share" }
    override fun closeProject() { asked += "close"; close() }
    override fun askMic(then: (Boolean) -> Unit) { asked += "mic"; micAllowed = true; then(true) }
    override fun openAppSettings() { asked += "settings" }
}
