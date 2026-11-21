package com.eumeter.ui.capture

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/**
 * Confirmation chip shown briefly after an entry is logged: THE FAMILY'S
 * CHIP (eu-look `EuChip`, docs/FAMILY_UI.md §14). Tapping opens the
 * annotation sheet. Auto-dismisses after [autoDismissMs]. Swipe
 * horizontally to dismiss early.
 */
@Composable
fun PostPulseChip(
    label: String,
    onTap: () -> Unit,
    onExpire: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long = 8_000L,
) {
    val expire by rememberUpdatedState(onExpire)
    LaunchedEffect(autoDismissMs) {
        delay(autoDismissMs)
        expire()
    }
    com.eumeter.look.EuChip(text = label, onDismiss = onExpire, onText = onTap, modifier = modifier)
}
