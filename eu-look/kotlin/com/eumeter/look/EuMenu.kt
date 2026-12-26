package com.eumeter.look

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * THE MENUS THAT ARE OPEN, newest last. On a computer the window takes Escape before any popup sees it (the
 * family's Back, `DeskBack`), so a menu that only listened for its own dismissal stayed open while the page behind it
 * went back: Escape closed the work, not the menu over it (eureferences, 2026-12-24). Every [EuMenu] stands here
 * while it is open, and the family's Back closes the newest of them before it asks anything else.
 */
object EuOpenMenus {
    private val open = ArrayList<() -> Unit>()
    internal fun add(close: () -> Unit) = synchronized(open) { open.add(close) }
    internal fun remove(close: () -> Unit) = synchronized(open) { open.remove(close) }
    /** Closes the newest open menu; false when none is open. */
    fun closeNewest(): Boolean { val c = synchronized(open) { open.lastOrNull() } ?: return false; c(); return true }
    /** Whether any menu is open. */
    val any: Boolean get() = synchronized(open) { open.isNotEmpty() }
}

/**
 * THE FAMILY'S DROP-DOWN MENU: Material's `DropdownMenu` (same parameters), which also answers the device's Back
 * first while it is open ([EuOpenMenus]). Use it wherever a menu drops down; its rows are [EuMenuItem].
 */
@Composable
fun EuMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss = rememberUpdatedState(onDismissRequest)
    if (expanded) DisposableEffect(Unit) {
        val close: () -> Unit = { dismiss.value() }
        EuOpenMenus.add(close)
        onDispose { EuOpenMenus.remove(close) }
    }
    // (a menu's rows are pressed, never selected: inside a page whose words can be selected, a row took the press for the
    // beginning of a selection and chose nothing; eureferences, 2026-12-25)
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier, offset = offset) {
        val rows = this
        androidx.compose.foundation.text.selection.DisableSelection { rows.content() }
    }
}

/**
 * A dialog or any other thing over the page that the device's Back closes first, as it does a menu: called from inside
 * it while it is shown. (On a computer the window hears Escape before a dialog does.)
 */
@Composable
fun EuClosesOnBack(close: () -> Unit) {
    val now = rememberUpdatedState(close)
    DisposableEffect(Unit) {
        val c: () -> Unit = { now.value() }
        EuOpenMenus.add(c)
        onDispose { EuOpenMenus.remove(c) }
    }
}
