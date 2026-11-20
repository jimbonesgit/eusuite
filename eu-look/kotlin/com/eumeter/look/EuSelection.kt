package com.eumeter.look

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipScope
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * PICKING SEVERAL ROWS OF A LIST (docs/FAMILY_UI.md §5, "a selection bar"):
 * the state, the bar that replaces a list's top bar while anything is picked,
 * and the icon action with its name on demand. eufiles' folders and record
 * pages and eumessages' inbox (phone and desktop) draw their selection with
 * these; a list that lets several rows be picked takes them, not a copy.
 *
 * The family's way in: a long press on a row picks it (on the desktop a
 * Ctrl+click too); while anything is picked a tap picks or unpicks; the bar's
 * Close, or Back, ends it.
 */
@Stable
class EuSelection<K> {
    var keys: Set<K> by mutableStateOf(emptySet())
    val active: Boolean get() = keys.isNotEmpty()
    val size: Int get() = keys.size
    operator fun contains(k: K): Boolean = k in keys
    /** Picks [k] if it is not picked, unpicks it if it is. */
    fun toggle(k: K) { keys = EuSelections.toggle(keys, k) }
    fun selectAll(all: Collection<K>) { keys = all.toSet() }
    fun clear() { keys = emptySet() }
    /** Drops what the list no longer shows (archived, deleted, filtered away). */
    fun keepOnly(shown: Collection<K>) { val k = EuSelections.keepOnly(keys, shown); if (k != keys) keys = k }
}

/** The selection's rules, plain so they can be tested without Compose. */
object EuSelections {
    fun <K> toggle(keys: Set<K>, k: K): Set<K> = if (k in keys) keys - k else keys + k
    fun <K> keepOnly(keys: Set<K>, shown: Collection<K>): Set<K> = if (keys.isEmpty()) keys else keys.intersect(shown.toSet())
    /** True when every one of [shown] is picked (Select all then has nothing left to add). */
    fun <K> allPicked(keys: Set<K>, shown: Collection<K>): Boolean = shown.isNotEmpty() && keys.containsAll(shown)
}

@Composable
fun <K> rememberEuSelection(): EuSelection<K> = remember { EuSelection() }

/**
 * THE SELECTION BAR: the same row as the top bar ([EuTopBar]), on
 * `secondaryContainer`, `Close` at the start, "3 selected" (and a quiet
 * second line where the host has one), the actions for what is picked at the
 * end as icon buttons ([EuIconAction]); rarely used ones behind one `MoreVert`.
 */
@Composable
fun EuSelectionBar(
    count: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tooltip: EuTooltip? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(c.secondaryContainer).heightIn(min = 48.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides c.onSecondaryContainer) {
            EuIconAction(EuIcons.Close, "Done selecting", onClose, tooltip = tooltip)
            Column(Modifier.weight(1f)) {
                Text("$count selected", style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
            actions()
        }
    }
}

/**
 * An icon-only action: a 48 dp [IconButton] with its [label] as the content
 * description and, where the host passes [tooltip], the same words on demand
 * (a long press on the phone, a rest of the pointer on the desktop).
 */
@Composable
fun EuIconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    tooltip: EuTooltip? = null,
) {
    val button: @Composable () -> Unit = {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled) {
            // an inert control is ghosted, never hidden (a tint of its own fades as the button's would)
            if (tint == Color.Unspecified) Icon(icon, contentDescription = label)
            else Icon(icon, contentDescription = label, tint = if (enabled) tint else tint.copy(alpha = tint.alpha * 0.38f))
        }
    }
    if (tooltip != null) tooltip(label, button) else button()
}

/** How long a pointer must rest before a tooltip appears (mouse only). */
const val EU_TOOLTIP_HOVER_MS = 700L

/**
 * THE ICON'S NAME, ON DEMAND (eumeter's LabelTooltip, which now draws with
 * this): a long press on a touch screen, Material's own way; with a [mouse],
 * a rest of [EU_TOOLTIP_HOVER_MS] on the control, in a popup that never takes
 * focus, so the next click lands (Jim: "too forced and instant").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EuTooltipBox(label: String, mouse: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider()
    val tooltip: @Composable TooltipScope.() -> Unit = { PlainTooltip { Text(label) } }
    if (mouse) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        val state = rememberTooltipState(isPersistent = false)
        LaunchedEffect(hovered) {
            if (hovered) { kotlinx.coroutines.delay(EU_TOOLTIP_HOVER_MS); state.show() } else state.dismiss()
        }
        TooltipBox(
            positionProvider = positionProvider, tooltip = tooltip, state = state,
            modifier = modifier.hoverable(interaction), focusable = false, enableUserInput = false, content = content,
        )
    } else {
        TooltipBox(positionProvider = positionProvider, tooltip = tooltip, state = rememberTooltipState(), modifier = modifier, content = content)
    }
}

/** The family's tooltips for a touch screen and for a mouse, as [EuTooltip]s to hand to the parts that take one. */
val EuTouchTooltip: EuTooltip = { label, content -> EuTooltipBox(label, mouse = false, content = content) }
val EuMouseTooltip: EuTooltip = { label, content -> EuTooltipBox(label, mouse = true, content = content) }
