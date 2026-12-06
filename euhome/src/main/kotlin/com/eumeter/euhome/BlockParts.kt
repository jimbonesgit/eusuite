package com.eumeter.euhome

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.eumeter.common.AppBlocks
import com.eumeter.look.EuLabel
import kotlinx.coroutines.delay

/**
 * ENDING A GENTLE BLOCK ASKS FIRST, AND TAKES THE SAME PAUSE AS "OPEN
 * ANYWAY" (docs/USABILITY_2026-11-21.md U48). "End this block" sat beside
 * "Open anyway in 10 s" and ended everything at once, with no ask: the
 * instant way round the pause. The one ask for every door that ends a gentle
 * block — the block screen, euhome's page, the notification's End — so none
 * of them is quicker than the pause it sits beside.
 *
 * [pauseFrom] is when the pause began on the wall clock: the block screen
 * passes the moment it came up (the wait already sat through counts), the
 * page the moment End was pressed. The family's ask (eu-look EuConfirm) with
 * one difference: its action stays ghosted, counting down, until the pause is over.
 */
@Composable
internal fun EndGentleAsk(block: AppBlocks.Block, pauseFrom: Long, onEnd: () -> Unit, onDismiss: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(250L) } }
    val wait = BlockWords.pauseLeft(pauseFrom, now)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("End “${block.routineName}” now?") },
        text = {
            Text(
                if (BlockTrial.isTrial(block)) "The test stops here. Left alone, it ends by itself in a few seconds."
                else "Everything it keeps closed opens again, and eumeter's record will say this block was ended early. " +
                    "Left alone, it ends by itself at ${Blocks.hhmm(block.endAt)}.",
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(enabled = wait == 0, onClick = onEnd) { EuLabel(if (wait > 0) "End in $wait s" else "End this block") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Keep the block") } },
    )
}
