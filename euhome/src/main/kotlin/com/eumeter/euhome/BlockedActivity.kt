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
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import kotlinx.coroutines.delay

/**
 * THE BLOCK SCREEN (docs/ROUTINES.md §8): what comes up instead of a
 * blocked app — calm, in the family's look, saying who blocked it and until
 * when. Home is the main way on; the phone is always one tap away.
 *
 * Firm: nothing opens the app before the end. "Emergency: end this block"
 * asks once, ends it, and the row in eumeter's record says it ended in an
 * emergency. Gentle: after a short pause "Open anyway" opens the app for a
 * few minutes, and the block can be ended.
 */
class BlockedActivity : ComponentActivity() {
    private var blockId by mutableStateOf("")
    private var pkg by mutableStateOf("")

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
        blockId = i?.getStringExtra(EXTRA_ID).orEmpty()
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
        var askEnd by remember { mutableStateOf(false) }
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
                TextButton(onClick = { askEnd = true }) {
                    EuLabel("Emergency: end this block", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (askEnd && block != null) EuConfirm(
            title = "End “${block.routineName}” now?",
            text = "Every app opens again. eumeter's record will say this block was ended early in an emergency.",
            confirm = "End it",
            destructive = true,
            onConfirm = { askEnd = false; Blocks.stop(this, block.id, emergency = true); finish() },
            onDismiss = { askEnd = false },
        )
    }

    companion object {
        const val EXTRA_ID = "com.eumeter.euhome.block.ID"
        const val EXTRA_PKG = "com.eumeter.euhome.block.PKG"
    }
}
