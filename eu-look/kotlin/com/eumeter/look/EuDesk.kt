package com.eumeter.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemColors
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * THE DESKTOP'S PROPORTIONS (Jim, 2026-11-28: things "ballooned to cartoonish proportions").
 *
 * Measured at his real scale (2880x1800, GNOME scale 2, JVM apps on XWayland) beside Files, Settings and
 * Text Editor: the toolkit scale is RIGHT (the JVM reads 2, as Xft.dpi 192 says; one dp is one GNOME
 * logical pixel, text at 14-16 sp reads as GNOME's 11 pt, the pointer is the theme's 24 at 48 device
 * pixels). What was out of proportion is Material's PHONE metrics reused 1:1 under a mouse: every
 * IconButton, Checkbox, Switch, RadioButton and chip padded to a 48 dp finger target, menu rows 48 dp
 * with 24 dp icons, a switch 52 x 32. GNOME draws the same things at 34, 30-34 with 16 px icons, 46 x 26.
 *
 * The family's desktop windows therefore draw inside [EuDeskProportions] ([EuFamily] and the apps' own
 * themes do it): no finger padding where a pointer clicks, menu rows at [EuDesk.MenuRow]. Type sizes,
 * colours and the layouts are untouched. On a phone every function here is exactly Material's own.
 */
object EuDesk {
    /** True in the desktop JVM, false on Android (whose VM calls itself Dalvik, ART included). */
    val active: Boolean = System.getProperty("java.vm.name")?.contains("Dalvik", ignoreCase = true) != true

    /** A menu row under a pointer: GNOME's popover rows are 30-34 logical px. */
    val MenuRow: Dp = 34.dp

    /** A menu row's icon: 18 dp (the family's small inline icon, §4), where GNOME's is 16 px. */
    val MenuIcon: Dp = 18.dp

    /** Material's switch is 52 x 32; this brings it to 44 x 27, GNOME's 46 x 26. */
    const val SwitchScale: Float = 0.84f
}

/** [content] with the desktop's proportions ([EuDesk]); on a phone, [content] as it is. */
@Composable
fun EuDeskProportions(content: @Composable () -> Unit) {
    if (!EuDesk.active) { content(); return }
    // a pointer needs no 48 dp finger target around a 40 dp button or a 20 dp box
    // (and what has the keyboard is seen while the keyboard moves through the window: EuFocus.kt)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) { EuFocusMark(content) }
}

/**
 * THE FAMILY'S MENU ROW: Material's `DropdownMenuItem` (same parameters), which on the desktop is
 * [EuDesk.MenuRow] high with [EuDesk.MenuIcon] icons instead of the phone's 48 dp with 24 dp icons. A
 * row with more in it (two lines) still grows to hold it. On a phone it IS `DropdownMenuItem`.
 */
@Composable
fun EuMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    if (!EuDesk.active) {
        DropdownMenuItem(text, onClick, modifier, leadingIcon, trailingIcon, enabled, colors, contentPadding, interactionSource)
        return
    }
    // Material's own row (DropdownMenuItemContent), at the desktop's height and icon size
    Row(
        modifier
            .clickable(enabled = enabled, onClick = onClick, interactionSource = interactionSource, indication = ripple(true))
            .fillMaxWidth()
            .sizeIn(minWidth = 112.dp, maxWidth = 280.dp, minHeight = EuDesk.MenuRow)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // (regular weight: a menu's rows are read like the list they drop over, not like buttons)
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)) {
            if (leadingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides if (enabled) colors.leadingIconColor else colors.disabledLeadingIconColor) {
                    Box(Modifier.size(EuDesk.MenuIcon), contentAlignment = Alignment.Center) { leadingIcon() }
                }
            }
            CompositionLocalProvider(LocalContentColor provides if (enabled) colors.textColor else colors.disabledTextColor) {
                Box(Modifier.weight(1f).padding(start = if (leadingIcon != null) 12.dp else 0.dp, end = if (trailingIcon != null) 12.dp else 0.dp)) { text() }
            }
            if (trailingIcon != null) {
                CompositionLocalProvider(LocalContentColor provides if (enabled) colors.trailingIconColor else colors.disabledTrailingIconColor) {
                    Box(Modifier.defaultMinSize(minWidth = EuDesk.MenuIcon), contentAlignment = Alignment.Center) { trailingIcon() }
                }
            }
        }
    }
}

/** A Material switch's modifier: on the desktop at [EuDesk.SwitchScale] (GNOME's 46 x 26), on a phone as given. */
fun euDeskSwitch(modifier: Modifier): Modifier = if (EuDesk.active) modifier.euScaled(EuDesk.SwitchScale) else modifier

/**
 * Drawn and laid out at [scale] of its own size (hit area included), so a fixed-size Material part (the
 * switch) can take the desktop's proportions without a copy of it. [scale] 1: as it is.
 */
fun Modifier.euScaled(scale: Float): Modifier = if (scale == 1f) this else layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val w = (p.width * scale).roundToInt()
    val h = (p.height * scale).roundToInt()
    layout(w, h) {
        p.placeWithLayer((w - p.width) / 2, (h - p.height) / 2) { scaleX = scale; scaleY = scale }
    }
}

/** A text field under a pointer: 40 dp (GNOME's entries are 34), where Material's is the phone's 56. */
private val DeskFieldHeight = 40.dp
private val DeskFieldPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)

/**
 * THE FAMILY'S OUTLINED TEXT FIELD: Material's `OutlinedTextField` (same parameters, both overloads),
 * which on the desktop is [DeskFieldHeight] high with 8 dp above and below the text instead of the phone's
 * 56 dp with 16. The label, placeholder, icons, supporting text, colours and shape are Material's own; a
 * field of several lines still grows. On a phone it IS `OutlinedTextField`.
 */
@Composable
fun EuOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) {
    if (!EuDesk.active) {
        OutlinedTextField(value, onValueChange, modifier, enabled, readOnly, textStyle, label, placeholder, leadingIcon, trailingIcon, prefix,
            suffix, supportingText, isError, visualTransformation, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
            interactionSource, shape, colors)
        return
    }
    val source = interactionSource ?: remember { MutableInteractionSource() }
    DeskField(enabled, readOnly, textStyle, label, isError, colors, source, modifier) { m, style, cursor ->
        BasicTextField(value, onValueChange, m, enabled, readOnly, style, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
            visualTransformation, interactionSource = source, cursorBrush = cursor, decorationBox = { inner ->
                DeskDecoration(value, inner, enabled, singleLine, visualTransformation, source, isError, label, placeholder, leadingIcon,
                    trailingIcon, prefix, suffix, supportingText, colors, shape)
            })
    }
}

/** [EuOutlinedTextField] for a [TextFieldValue] (selection and composition kept), as Material's second overload. */
@Composable
fun EuOutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) {
    if (!EuDesk.active) {
        OutlinedTextField(value, onValueChange, modifier, enabled, readOnly, textStyle, label, placeholder, leadingIcon, trailingIcon, prefix,
            suffix, supportingText, isError, visualTransformation, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
            interactionSource, shape, colors)
        return
    }
    val source = interactionSource ?: remember { MutableInteractionSource() }
    DeskField(enabled, readOnly, textStyle, label, isError, colors, source, modifier) { m, style, cursor ->
        BasicTextField(value, onValueChange, m, enabled, readOnly, style, keyboardOptions, keyboardActions, singleLine, maxLines, minLines,
            visualTransformation, interactionSource = source, cursorBrush = cursor, decorationBox = { inner ->
                DeskDecoration(value.text, inner, enabled, singleLine, visualTransformation, source, isError, label, placeholder, leadingIcon,
                    trailingIcon, prefix, suffix, supportingText, colors, shape)
            })
    }
}

/** What Material's OutlinedTextField does around its BasicTextField: the text colour, the cursor, the selection colours, the room the floating label needs, the minimum size. */
@Composable
private fun DeskField(
    enabled: Boolean, readOnly: Boolean, textStyle: TextStyle, label: @Composable (() -> Unit)?, isError: Boolean, colors: TextFieldColors,
    source: MutableInteractionSource, modifier: Modifier, field: @Composable (Modifier, TextStyle, SolidColor) -> Unit,
) {
    val focused by source.collectIsFocusedAsState()
    val textColor = textStyle.color.takeOrElse {
        when { !enabled -> colors.disabledTextColor; isError -> colors.errorTextColor; focused -> colors.focusedTextColor; else -> colors.unfocusedTextColor }
    }
    val style = textStyle.merge(TextStyle(color = textColor))
    // the floating label sits on the border: half of its line above the box, as Material leaves
    val labelRoom = with(LocalDensity.current) { (MaterialTheme.typography.bodySmall.lineHeight.takeIf { it.isSp }?.toDp() ?: 16.dp) / 2 }
    val m = (if (label != null) modifier.semantics(mergeDescendants = true) {}.padding(top = labelRoom) else modifier)
        .defaultMinSize(minWidth = OutlinedTextFieldDefaults.MinWidth, minHeight = DeskFieldHeight)
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        field(m, style, SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor))
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DeskDecoration(
    value: String, inner: @Composable () -> Unit, enabled: Boolean, singleLine: Boolean, visualTransformation: VisualTransformation,
    source: MutableInteractionSource, isError: Boolean, label: @Composable (() -> Unit)?, placeholder: @Composable (() -> Unit)?,
    leadingIcon: @Composable (() -> Unit)?, trailingIcon: @Composable (() -> Unit)?, prefix: @Composable (() -> Unit)?,
    suffix: @Composable (() -> Unit)?, supportingText: @Composable (() -> Unit)?, colors: TextFieldColors, shape: Shape,
) = OutlinedTextFieldDefaults.DecorationBox(
    value = value, innerTextField = inner, enabled = enabled, singleLine = singleLine, visualTransformation = visualTransformation,
    interactionSource = source, isError = isError, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix, supportingText = supportingText, colors = colors,
    contentPadding = DeskFieldPadding,
    container = { OutlinedTextFieldDefaults.Container(enabled = enabled, isError = isError, interactionSource = source, colors = colors, shape = shape) },
)
