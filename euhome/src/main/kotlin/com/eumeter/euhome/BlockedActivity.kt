package com.eumeter.euhome

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.eumeter.common.AppBlocks
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import kotlinx.coroutines.delay

/**
 * THE BLOCK SCREEN (docs/ROUTINES.md §8): what comes up instead of a
 * blocked app — calm, in the family's look, saying who blocked it, until
 * when, and what still opens. Home is the main way on; the phone is always
 * one tap away. When the block ends while it is on screen it says so and
 * offers to open the app (U108).
 *
 * Firm: nothing opens the app before the end. "Emergency: end this block"
 * starts a visible countdown (the step's choice of 1, 5 or 15 minutes,
 * carried as the block's emergencyWaitS; Jim, 2026-11-21: "emergency end
 * with a wait"); "Keep the block" or leaving
 * this screen cancels it; at zero the block ends and the row in eumeter's
 * record says it ended in an emergency. Gentle: after a short pause "Open anyway" opens the app for a
 * few minutes, and "End this block…" asks first and takes the same pause (U48).
 *
 * ALSO OPENED FROM EUHOME'S PAGE (no app named), for a firm block's
 * emergency end: the same screen, so the same rules (U107).
 */
class BlockedActivity : ComponentActivity() {
    private var blockId by mutableStateOf("")
    /** The app that was kept closed; blank when opened from euhome's page for the block itself. */
    private var pkg by mutableStateOf("")
    /**
     * The emergency end's countdown, while one runs (null = none). Leaving the
     * screen for something else drops it; the screen going dark does not
     * (Jim, 2026-11-22: "let the wait survive screen off" — a 5 or 15 minute
     * wait could never finish on an ordinary screen timeout, which made the
     * emergency end no end at all). Turning the phone does not either: the
     * screen is rebuilt, the wait is carried over (onSaveInstanceState).
     */
    private var emergency by mutableStateOf<AppBlocks.EmergencyWait?>(null)
    /** When this screen came up for this attempt: the gentle pause counts from here on the wall clock, so turning the phone doesn't start it over. */
    private var shownAt by mutableStateOf(System.currentTimeMillis())
    /** The ask before a gentle block is ended (EndGentleAsk). */
    private var endAsk by mutableStateOf(false)
    /** Something asked for here didn't happen: said on the screen until the next press (F1). */
    private var said by mutableStateOf<String?>(null)

    override fun onResume() { super.onResume(); inFront = true }
    override fun onPause() { inFront = false; super.onPause() }

    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
        // turning the phone stops this screen too, but nothing was left: the wait goes on in the rebuilt one
        if (screenOn && !isChangingConfigurations) emergency = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("blockId", blockId)
        outState.putLong("shownAt", shownAt)
        outState.putBoolean("endAsk", endAsk)
        // after onStop: a wait dropped by leaving is already gone here
        emergency?.let { outState.putLong("emergencyAt", it.startedAt); outState.putInt("emergencyWaitS", it.waitS) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // edge to edge with the family's bars before anything is drawn (eu-look EuBars)
        com.eumeter.look.euBarsAtStart(this)
        read(intent)
        savedInstanceState?.takeIf { it.getString("blockId") == blockId }?.let { st ->
            shownAt = st.getLong("shownAt", shownAt)
            endAsk = st.getBoolean("endAsk")
            val at = st.getLong("emergencyAt", 0L)
            if (at > 0L) emergency = AppBlocks.EmergencyWait(at, st.getInt("emergencyWaitS", AppBlocks.EMERGENCY_WAIT_S))
        }
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            val dark = com.eumeter.look.euDark()
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@BlockedActivity, dark)
            EuFamily(dark = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { com.eumeter.look.EuClockBar(window) { Screen() } }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    private fun read(i: Intent?) {
        val id = i?.getStringExtra(EXTRA_ID).orEmpty()
        if (id != blockId) emergency = null
        blockId = id
        pkg = i?.getStringExtra(EXTRA_PKG).orEmpty()
        shownAt = System.currentTimeMillis(); endAsk = false; said = null
    }

    private fun appName(p: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
    }.getOrDefault("This app")

    private fun goHome() {
        runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
    }

    /** The way on: the home screen from a blocked app; back to euhome's page when it opened this screen for the block itself. */
    private fun leave() { if (pkg.isBlank()) finish() else goHome() }

    /** From a TEST of blocking (BlockTrial): back to euhome's page, on App blocking, where the result is said. */
    private fun backToEuhome() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_ASK, "block"))
        }
        finish()
    }

    private fun phone() {
        // no phone app answers (a tablet): say so and stay, rather than close onto nothing
        if (runCatching { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) finish()
        else said = "No phone app on this device answered."
    }

    /** Opens the app this screen came up for. False (and said) when it has no screen of its own to open. */
    private fun openApp(name: String): Boolean {
        val launch = runCatching { packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        val ok = launch != null && runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (ok) finish() else said = "$name didn't open from here. It isn't blocked now: open it from your home screen."
        return ok
    }

    @Composable
    private fun Screen() {
        // LOOKED AT AGAIN EVERY SECOND: the block ending (its time, an End elsewhere) turns this
        // screen into "open again" by itself — it was read once and went on saying "Blocked".
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(1_000L); now = System.currentTimeMillis() } }
        val block = remember(blockId, now) { Blocks.get(this, blockId) }
        val forApp = pkg.isNotBlank()
        val name = remember(pkg) { if (forApp) appName(pkg) else "" }
        // not "live": a block a moment from starting (asked up to 5 min ahead) is not over
        val over = block == null || block.finished || now >= block.endAt
        // over, but another block still keeps this app closed: this screen is now that block's
        LaunchedEffect(over, pkg) {
            if (over && forApp) runCatching { Blocks.blockerOf(this@BlockedActivity, pkg) }.getOrNull()?.let { other ->
                if (other.id != blockId) { emergency = null; endAsk = false; blockId = other.id; shownAt = System.currentTimeMillis() }
            }
        }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (block == null || over) {
                Text(
                    when {
                        forApp -> "$name is open again."
                        block != null -> "“${block.routineName}” has ended."
                        else -> "This block has ended."
                    },
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                // the app the person came for, one tap away (it used to offer Home only)
                val canOpen = remember(pkg) { forApp && runCatching { packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() != null }
                if (block != null && BlockTrial.isTrial(block) && forApp) {
                    // the test is over: its result is on euhome's page
                    FilledTonalButton(onClick = ::backToEuhome, modifier = Modifier.fillMaxWidth()) { EuLabel("Back to euhome") }
                    if (canOpen) TextButton(onClick = { openApp(name) }) { EuLabel("Open $name") }
                } else if (canOpen) {
                    FilledTonalButton(onClick = { openApp(name) }, modifier = Modifier.fillMaxWidth()) { EuLabel("Open $name") }
                    TextButton(onClick = ::goHome) { EuLabel("Home") }
                } else FilledTonalButton(onClick = ::leave) { EuLabel(if (forApp) "Home" else "Back to euhome") }
                Said()
                return@Column
            }
            // "18:30", or "its time is up" while eumeter hides the clock (Blocks.endWord)
            val until = Blocks.endWord(this@BlockedActivity, block.endAt)
            Text(if (forApp) name else "“${block.routineName}”", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                (if (forApp) "Blocked by “${block.routineName}” until $until" else AppBlocks.line(block, until)) +
                    " · " + BlockWords.left(block.endAt - now),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    BlockTrial.isTrial(block) -> "This is the test, and this screen is the answer: blocking works. The test ends by itself."
                    block.firm && forApp -> "It opens again ${Blocks.atEnd(until)}. Calls, texts and alarms work as always."
                    block.firm -> "A firm block: it ends ${Blocks.atEnd(until)}. Calls, texts and alarms work as always."
                    forApp -> "Take a breath. If you still need it, it can open in a moment."
                    else -> "A gentle block: it ends ${Blocks.atEnd(until)}, or when you end it here."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            // WHAT STILL OPENS (U108): so "what can I use, then?" is answered here, not by trying apps one by one
            var open by remember(block.id) { mutableStateOf<Blocks.StillOpen?>(null) }
            LaunchedEffect(block.id) {
                open = withContext(Dispatchers.Default) { runCatching { Blocks.stillOpen(applicationContext, block) }.getOrNull() }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stillOpenWords(open, block),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            if (BlockTrial.isTrial(block) && forApp) {
                FilledTonalButton(onClick = ::backToEuhome, modifier = Modifier.fillMaxWidth()) { EuLabel("Back to euhome") }
                TextButton(onClick = ::goHome) { EuLabel("Home") }
            } else FilledTonalButton(onClick = ::leave, modifier = Modifier.fillMaxWidth()) { EuLabel(if (forApp) "Home" else "Back to euhome") }
            if (forApp) TextButton(onClick = ::phone) { EuLabel("Phone") }
            Spacer(Modifier.height(16.dp))
            if (!block.firm) {
                // THE PAUSE: "Open anyway" only after a few seconds, counted from when this screen came up.
                val wait = BlockWords.pauseLeft(shownAt, now)
                if (forApp) TextButton(enabled = wait == 0, onClick = {
                    if (Blocks.openAnyway(this@BlockedActivity, block.id, pkg)) openApp(name)
                    // refused: the block changed under the button (ended, or made firm); the screen says which on its next look
                    else said = "That didn't open it: the block has changed."
                }) { EuLabel(if (wait > 0) "Open anyway in $wait s" else "Open anyway for ${AppBlocks.GENTLE_PASS_MIN} minutes") }
                // asks first, and its action waits out the same pause (EndGentleAsk): no quicker than "Open anyway"
                TextButton(onClick = { said = null; endAsk = true }) { EuLabel("End this block…") }
                if (endAsk) EndGentleAsk(
                    block, pauseFrom = shownAt,
                    onEnd = {
                        endAsk = false
                        val a = runCatching { Blocks.stop(this@BlockedActivity, block.id) }.getOrNull()
                        // ended: the screen turns to "open again" with "Open <app>" on its next look
                        if (a?.ok == true) now = System.currentTimeMillis()
                        else said = "That didn't end the block. It still runs until $until."
                    },
                    onDismiss = { endAsk = false },
                )
            } else {
                val wait = emergency
                if (wait == null) {
                    TextButton(onClick = { said = null; emergency = AppBlocks.EmergencyWait(System.currentTimeMillis(), block.emergencyWaitS) }) {
                        EuLabel("Emergency: end this block", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    // THE WAIT: counted down where it can be seen; at zero the block ends.
                    var left by remember(wait) { mutableStateOf(wait.remaining(System.currentTimeMillis())) }
                    LaunchedEffect(wait) {
                        while (!wait.done(System.currentTimeMillis())) { left = wait.remaining(System.currentTimeMillis()); delay(250L) }
                        left = 0
                        val a = runCatching { Blocks.stop(this@BlockedActivity, block.id, emergencyAskedAt = wait.startedAt) }.getOrNull()
                        emergency = null
                        // ended: the screen turns to "open again" with "Open <app>" (it used to close onto the home screen).
                        // Refused (the phone's clock was changed during the wait): said, never a silent return to "Blocked".
                        if (a?.ok == true) now = System.currentTimeMillis()
                        else said = "The wait finished but the block didn't end (the phone's clock may have changed meanwhile). Start the emergency end again."
                    }
                    Text(
                        "Ending “${block.routineName}” in " + if (left >= 60) "%d:%02d".format(left / 60, left % 60) else "$left s",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Every app opens again, and eumeter's record will say this block was ended early in an emergency. " +
                            "Opening anything else keeps the block. The screen may go dark while it counts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { emergency = null }) { EuLabel("Keep the block") }
                }
            }
            Said()
        }
    }

    /** What didn't happen, where the person is looking. */
    @Composable
    private fun Said() {
        val words = said ?: return
        Spacer(Modifier.height(12.dp))
        Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    }

    /** "Still open: Phone, Messages, Clock…" — a few names, then how many more; plain words while the names are looked up. */
    private fun stillOpenWords(open: Blocks.StillOpen?, block: AppBlocks.Block): String {
        fun some(l: List<String>, max: Int) = l.take(max).joinToString(", ") + if (l.size > max) " and ${l.size - max} more" else ""
        return when {
            open == null || (open.essentials.isEmpty() && open.allowed.isEmpty()) ->
                if (block.what == AppBlocks.What.BLOCK) "Everything else still opens." else "Essentials still open: calls, texts, alarms, Settings."
            open.everythingElse -> "Everything else still opens."
            open.allowed.isNotEmpty() -> "Still open: " + some(open.allowed, 8) +
                (if (open.essentials.isNotEmpty()) ", and the essentials (" + some(open.essentials, 5) + ")." else ", and the essentials.")
            block.what == AppBlocks.What.ALLOW -> "Still open: only the essentials (" + some(open.essentials, 8) + "). The apps this block allows aren't on this phone."
            else -> "Essentials still open: " + some(open.essentials, 10) + "."
        }
    }

    companion object {
        /** Is this screen what the person sees right now? (BlockService looks: the launcher can land on top of it.) */
        @Volatile var inFront = false
            private set
        const val EXTRA_ID = "com.eumeter.euhome.block.ID"
        /** The app kept closed. Absent when euhome's page opens this screen for the block itself. */
        const val EXTRA_PKG = "com.eumeter.euhome.block.PKG"
    }
}
