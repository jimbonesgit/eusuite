package com.eumeter.look

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** What the keyboard and the phone's bars cover of the window, for a drawn test (a computer's window has neither); null: what the device says. */
val LocalEuCovered = staticCompositionLocalOf<Dp?> { null }

/**
 * A BOX WITH A FIELD IN IT, the family's one (FAMILY_UI §7): drawn as the material box is, where there is room for one.
 *
 * A PHONE ON ITS SIDE WITH ITS KEYBOARD UP LEAVES some 122 dp, and an `AlertDialog` with a field takes 190: Android lets it
 * run on under the keyboard, and its buttons with it (eubooks' note, seen on the emulator, 2026-12-27). There this box is
 * what is typed in, with its buttons beside it: no name over it, less room around it, wider, never higher than what is left, and
 * what does not fit scrolls. The field stays the same field when the one becomes the other, so the keyboard stays up.
 *
 * Used as an `AlertDialog` is: [content] is its text, and is told whether there is `little` height (a field may then begin
 * with one line). It scrolls by itself; no scrolling column goes around it. [fromEnd]: where not all of it fits, its end
 * is what is seen, for a box whose field comes last.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EuFieldBox(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
    fromEnd: Boolean = false,
    content: @Composable ColumnScope.(little: Boolean) -> Unit,
) {
    val room = euRoom()
    val little = room < LITTLE
    // (the ordinary width of a box leaves the field some 110 dp beside its buttons: there the box takes what a wide one may)
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = if (little) Modifier.heightIn(max = room).padding(horizontal = 24.dp).widthIn(max = 560.dp).fillMaxWidth() else Modifier,
        properties = DialogProperties(usePlatformDefaultWidth = !little),
    ) {
        Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor, tonalElevation = AlertDialogDefaults.TonalElevation) {
            Column(if (little) Modifier.padding(horizontal = 16.dp, vertical = 6.dp) else Modifier.padding(24.dp)) {
                if (!little) Text(title, Modifier.padding(bottom = 16.dp), color = AlertDialogDefaults.titleContentColor, style = MaterialTheme.typography.headlineSmall)
                Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), reverseScrolling = fromEnd && little)) { content(little) }
                        }
                    }
                    if (little) Row(Modifier.padding(start = 12.dp), Arrangement.spacedBy(8.dp)) { dismissButton(); confirmButton() }
                }
                if (!little) Row(Modifier.fillMaxWidth().padding(top = 24.dp), Arrangement.spacedBy(8.dp, Alignment.End)) { dismissButton(); confirmButton() }
            }
        }
    }
}

/** Under this height a box with a field is no longer drawn as a material box: one with a line under its field takes some 270. */
private val LITTLE = 320.dp

/** How high the window is, without what the keyboard and the phone's bars cover. Read on the page a box stands over: a box is a window of its own, and Android does not tell it. */
@Composable
private fun euRoom(): Dp {
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val covered = with(density) { (safe.getTop(this) + safe.getBottom(this)).toDp() }
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var height by remember { mutableStateOf<Int?>(null) }
    fun read() { at?.takeIf { it.isAttached }?.let { height = it.findRootCoordinates().size.height } }
    Spacer(Modifier.onGloballyPositioned { at = it; read() })
    // a phone that was turned has other bars too: the window is read again then, and once more when it is laid out anew
    LaunchedEffect(covered) { read(); withFrameNanos { }; read() }
    return height?.let { with(density) { it.toDp() } - (LocalEuCovered.current ?: covered) } ?: Dp.Infinity
}
