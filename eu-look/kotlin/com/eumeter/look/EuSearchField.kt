package com.eumeter.look

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow

/**
 * THE FAMILY'S SEARCH FIELD (Jim, 2026-12-22: "one shared search field"; docs/FAMILY_UI.md §21).
 *
 * The search field had six looks in the family: 12 dp outlined, 4 dp outlined, bare, an underline, and two pills.
 * It is one now: a pill ([EuShapes.Pill]) on one line, the search glyph before the words, what to look for as a
 * quiet placeholder, and a × that empties it once something is typed. Underneath it is [EuOutlinedTextField], so
 * on a computer it has the desktop's height and on a phone Material's.
 *
 * A screen never passes a shape, a border or an icon of its own to a search field: it says what is looked for
 * ([placeholder]) and, where it has them, what stands after the words ([trailing]: a count, Previous and Next).
 * A field that is not a search (a name, a number, a filter with a label that must stay in view) is not this.
 */
@Composable
fun EuSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    enabled: Boolean = true,
    /** Enter on a computer, the keyboard's Search key on a phone. */
    onSearch: (() -> Unit)? = null,
    /** What the × does; by default it empties the field. */
    onClear: (() -> Unit)? = null,
    /** The × closes the search (the field goes away), so it stands there on an empty field too. */
    closes: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    interactionSource: MutableInteractionSource? = null,
    /** After the words and before the ×: a count, Previous and Next. */
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    EuOutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, textStyle = textStyle,
        singleLine = true,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(EuIcons.Search, contentDescription = null) },
        trailingIcon = searchTrailing(value.isEmpty(), closes, trailing) { if (onClear != null) onClear() else onValueChange("") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        interactionSource = interactionSource,
        shape = EuShapes.Pill,
    )
}

/** [EuSearchField] for a [TextFieldValue], where the screen keeps the caret and the selection itself. */
@Composable
fun EuSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    enabled: Boolean = true,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    closes: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    interactionSource: MutableInteractionSource? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    EuOutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, textStyle = textStyle,
        singleLine = true,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(EuIcons.Search, contentDescription = null) },
        trailingIcon = searchTrailing(value.text.isEmpty(), closes, trailing) { if (onClear != null) onClear() else onValueChange(TextFieldValue("")) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        interactionSource = interactionSource,
        shape = EuShapes.Pill,
    )
}

/** What stands at the field's end: the screen's own parts, then the × while there is something to empty. */
private fun searchTrailing(empty: Boolean, closes: Boolean, trailing: (@Composable RowScope.() -> Unit)?, clear: () -> Unit): (@Composable () -> Unit)? =
    if (empty && !closes && trailing == null) null
    else ({
        Row(verticalAlignment = Alignment.CenterVertically) {
            trailing?.invoke(this)
            if (!empty || closes) IconButton(onClick = clear) { Icon(EuIcons.Close, contentDescription = if (closes) "Close search" else "Clear search") }
        }
    })
