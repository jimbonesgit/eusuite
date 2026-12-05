package com.eumeter.ui.filesmanager

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue

/**
 * WHERE YOU ARE, AND THE WAY UP (docs/EUFILES_RECORD_OPS.md §7.2): ⌂ (eufiles'
 * top, one tap from anywhere), "…" when a jump's landing hides the path above
 * it, then each place down to [here] — the last one is where you are, not a
 * button. Scrolled to its end, so on a phone the current place is the one in
 * view. The same row in folders and in eumeter's record.
 */
@Composable
internal fun <T> CrumbRow(crumbs: List<Crumb<T>>, here: T, onTop: () -> Unit, onMore: () -> Unit, onCrumb: (T) -> Unit, modifier: Modifier = Modifier,
                         /** A crumb as somewhere to drop things (eufiles' folders: DropRules); plain by default. */
                         crumbModifier: @Composable (T) -> Modifier = { Modifier },
                         /** A right-click on a crumb (the place it stands for): its menu. */
                         onCrumbMenu: ((T) -> Unit)? = null) {
    val scroll = rememberScrollState()
    LaunchedEffect(crumbs.size, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.horizontalScroll(scroll).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        crumbs.forEachIndexed { i, c ->
            if (i > 0) Text("›", color = muted)
            when (c) {
                Crumb.Top -> IconButton(onClick = onTop) { Icon(Icons.Outlined.Home, "eufiles' top", tint = muted, modifier = Modifier.size(20.dp)) }
                Crumb.More -> TextButton(onClick = onMore) { EuLabel("…") }
                is Crumb.At -> {
                    val menu = if (onCrumbMenu == null) Modifier else Modifier.secondaryPress { onCrumbMenu(c.place) }
                    if (c.place == here && i == crumbs.lastIndex)
                        Text(c.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = menu.padding(horizontal = 12.dp))
                    else TextButton(onClick = { onCrumb(c.place) }, modifier = menu.then(crumbModifier(c.place))) { EuLabel(c.name) }
                }
            }
        }
    }
}

/** A right-click (the secondary button pressed) on this, taken here: it goes no further. */
internal fun Modifier.secondaryPress(onPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Main)
            if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && e.changes.none { it.isConsumed }) {
                e.changes.forEach { it.consume() }; onPress()
            }
        }
    }
}

/** The path bar's one height, crumbs or typed path: neither moves anything when the other takes its place. */
internal val PATH_BAR_HEIGHT = 56.dp

/**
 * THE PATH BAR (Jim, 2026-11-30: "copying current location should be light easy fast minimal … low variation in
 * visual"): the crumbs, or — Ctrl+L, a click on the bar's empty end, "/" or "~" typed in the folder — the same place
 * as text, in the SAME row at the SAME height and size, the whole path picked so Ctrl+C copies it at once. It goes
 * back to the crumbs by itself the moment the focus is elsewhere (a click on the folder, Escape, a tab switch): never
 * a field left standing that has to be closed. Enter goes to what was typed; Tab completes a folder's name.
 * [seed]: what typing started it with ("/" or "~"), the caret after it; null = the whole path, picked.
 */
@Composable
internal fun PathBar(path: String, editing: Boolean, seed: String?, onEditing: (Boolean) -> Unit, onGo: (String) -> Unit,
                     /** Tab: the typed text completed (a folder's name, or as far as the names agree), or null to leave it. */
                     complete: suspend (String) -> String?,
                     /** The bar's own right-click (anywhere but a crumb). */
                     onMenu: () -> Unit,
                     modifier: Modifier = Modifier, crumbs: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().height(PATH_BAR_HEIGHT).secondaryPress(onMenu), contentAlignment = Alignment.CenterStart) {
        if (!editing) { crumbs(); return@Box }
        var text by remember(path, seed) { mutableStateOf(
            if (seed != null) TextFieldValue(seed, TextRange(seed.length)) else TextFieldValue(path, TextRange(0, path.length))) }
        val focus = remember { FocusRequester() }
        var had by remember { mutableStateOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val ink = MaterialTheme.colorScheme.onSurface
        BasicTextField(value = text, onValueChange = { text = it }, singleLine = true,
            textStyle = MaterialTheme.typography.labelLarge.copy(color = ink),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGo(text.text.trim()) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(36.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
                .focusRequester(focus)
                // back to the crumbs as soon as the focus has gone elsewhere — quietly, nothing to close
                .onFocusChanged { if (it.isFocused) had = true else if (had) onEditing(false) }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false
                    else when (e.key) {
                        Key.Escape -> { onEditing(false); true }
                        Key.Enter, Key.NumPadEnter -> { onGo(text.text.trim()); true }
                        Key.Tab -> { val now = text.text
                            scope.launch { complete(now)?.let { c -> if (text.text == now) text = TextFieldValue(c, TextRange(c.length)) } }; true }
                        else -> false
                    }
                },
            decorationBox = { inner -> Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { inner() } })
    }
}

/** What Tab makes of a typed path: [names] are the folders in the typed path's folder; the last part completed as far as they agree. */
internal fun completedPath(typed: String, names: List<String>): String? {
    val cut = typed.lastIndexOf('/')
    val dir = typed.substring(0, cut + 1); val part = typed.substring(cut + 1)
    val seen = if (part.startsWith(".")) names else names.filter { !it.startsWith(".") }
    val hits = seen.filter { it.startsWith(part) }.ifEmpty { seen.filter { it.startsWith(part, ignoreCase = true) } }
    if (hits.isEmpty()) return null
    if (hits.size == 1) return dir + hits[0] + "/"
    var common = hits[0]
    for (h in hits) { var k = 0; while (k < common.length && k < h.length && common[k].equals(h[k], ignoreCase = true)) k++; common = common.substring(0, k) }
    return if (common.length > part.length) dir + common else null
}

/**
 * Where a name's own part ends and its extension begins — what F2 picks, so typing replaces the name and keeps the
 * kind (GNOME's Files): "report.pdf" → "report"; a double extension stays whole ("backup.tar.gz" → "backup"); a
 * folder, a name with no extension and a dot-name (".bashrc") are picked whole.
 */
internal fun stemEnd(name: String, isDir: Boolean): Int {
    if (isDir) return name.length
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return name.length
    val tar = name.lastIndexOf(".tar.", ignoreCase = true)
    return if (tar > 0 && name.length - tar <= 10) tar else dot
}
