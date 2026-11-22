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
import com.eumeter.common.AppBlocks
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import kotlinx.coroutines.delay

/**
 * THE BLOCK SCREEN (docs/ROUTINES.md §8): what comes up instead of a
 * blocked app — calm, in the family's look, saying who blocked it and until
 * when. Home is the main way on; the phone is always one tap away.
 *
 * Firm: nothing opens the app before the end. "Emergency: end this block"
 * starts a visible countdown (the step's choice of 1, 5 or 15 minutes,
 * carried as the block's emergencyWaitS; Jim, 2026-11-21: "emergency end
 * with a wait"); "Keep the block" or leaving
 * this screen cancels it; at zero the block ends and the row in eumeter's
 * record says it ended in an emergency. Gentle: after a short pause "Open anyway" opens the app for a
 * few minutes, and the block can be ended.
 */
class BlockedActivity : ComponentActivity() {
    private var blockId by mutableStateOf("")
    private var pkg by mutableStateOf("")
    /**
     * The emergency end's countdown, while one runs (null = none). Leaving the
     * screen for something else drops it; the screen going dark does not
     * (Jim, 2026-11-22: "let the wait survive screen off" — a 5 or 15 minute
     * wait could never finish on an ordinary screen timeout, which made the
     * emergency end no end at all).
     */
    private var emergency by mutableStateOf<AppBlocks.EmergencyWait?>(null)

    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
        if (screenOn) emergency = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        setContent {
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            LaunchedEffect(dark) {
                val style = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            EuFamily(dark = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Screen() }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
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
    }

    private fun appName(p: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
    }.getOrDefault("This app")

    private fun goHome() {
        runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
    }

    private fun phone() {
        runCatching { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
    }

    @Composable
    private fun Screen() {
        val block = remember(blockId) { Blocks.get(this, blockId) }
        val name = remember(pkg) { appName(pkg) }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (block == null || !block.live(System.currentTimeMillis())) {
                Text("$name is open again.", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                FilledTonalButton(onClick = ::goHome) { EuLabel("Home") }
                return@Column
            }
            val until = Blocks.hhmm(block.endAt)
            Text(name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Blocked by “${block.routineName}” until $until",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (block.firm) "It opens again at $until. Calls, texts and alarms work as always."
                else "Take a breath. If you still need it, it can open in a moment.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            FilledTonalButton(onClick = ::goHome, modifier = Modifier.fillMaxWidth()) { EuLabel("Home") }
            TextButton(onClick = ::phone) { EuLabel("Phone") }
            Spacer(Modifier.height(16.dp))
            if (!block.firm) {
                // THE PAUSE: "Open anyway" only after a few seconds.
                var wait by remember(block.id) { mutableStateOf(AppBlocks.GENTLE_WAIT_S) }
                LaunchedEffect(block.id) { while (wait > 0) { delay(1_000L); wait-- } }
                TextButton(enabled = wait == 0, onClick = {
                    if (Blocks.openAnyway(this@BlockedActivity, block.id, pkg)) {
                        runCatching { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    }
                    finish()
                }) { EuLabel(if (wait > 0) "Open anyway in $wait s" else "Open anyway for ${AppBlocks.GENTLE_PASS_MIN} minutes") }
                TextButton(onClick = { Blocks.stop(this@BlockedActivity, block.id); finish() }) { EuLabel("End this block") }
            } else {
                val wait = emergency
                if (wait == null) {
                    TextButton(onClick = { emergency = AppBlocks.EmergencyWait(System.currentTimeMillis(), block.emergencyWaitS) }) {
                        EuLabel("Emergency: end this block", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    // THE WAIT: counted down where it can be seen; at zero the block ends.
                    var left by remember(wait) { mutableStateOf(wait.remaining(System.currentTimeMillis())) }
                    LaunchedEffect(wait) {
                        while (!wait.done(System.currentTimeMillis())) { left = wait.remaining(System.currentTimeMillis()); delay(250L) }
                        left = 0
                        val a = Blocks.stop(this@BlockedActivity, block.id, emergencyAskedAt = wait.startedAt)
                        emergency = null
                        if (a.ok) finish()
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
        }
    }

    companion object {
        const val EXTRA_ID = "com.eumeter.euhome.block.ID"
        const val EXTRA_PKG = "com.eumeter.euhome.block.PKG"
    }
}
