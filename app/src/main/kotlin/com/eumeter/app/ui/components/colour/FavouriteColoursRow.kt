package com.eumeter.app.ui.components.colour

import com.eumeter.ui.files.EuLabel
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/**
 * Row of saved (favourite) colours rendered beneath a screen's preset swatches.
 *
 * Behaviour:
 *  - Tap a saved swatch → selects it (calls [onSelectHex]).
 *  - A leading star button saves the current selection when it is a custom hex
 *    that is not already a preset and not already saved. Once saved, the star
 *    fills in; tapping a filled star is a no-op.
 *  - A trailing "Edit" text button toggles edit mode. In edit mode each saved
 *    swatch shows a small × overlay; tapping a swatch removes it instead of
 *    selecting it. Tapping "Done" exits edit mode.
 *
 * The row is hidden entirely when there are no favourites and the current
 * selection is not saveable (i.e. it would render nothing useful).
 *
 * @param selectedHex Current selection (may be null = no override / default).
 * @param presets     The screen's fixed preset list (nulls allowed). A selection
 *                    matching any preset is not considered saveable.
 * @param onSelectHex Called when the user taps a favourite swatch.
 * @param alwaysShow  When true, the row renders even with zero favourites and
 *                    nothing saveable — useful when the row sits inside a
 *                    dedicated "custom" section that should be visible from
 *                    the outset.
 * @param leadingContent Optional slot rendered as the first item in the swatch
 *                    flow row (e.g. the custom-colour HueArcSwatch). When
 *                    non-null, the internal "Favourites" subheading is
 *                    suppressed because the caller is composing a parent
 *                    section heading instead.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun FavouriteColoursRow(
    selectedHex: String?,
    presets: List<String?>,
    onSelectHex: (String) -> Unit,
    modifier: Modifier = Modifier,
    alwaysShow: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null,
    paneLayout: Boolean = false,
    leadingPaneSizeDp: Dp = 64.dp,
    viewModel: FavouriteColoursViewModel = hiltViewModel(),
) {
    val favourites by viewModel.favourites.collectAsState()
    var isEditing by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context   = LocalContext.current
    var hexDialogOpen by remember { mutableStateOf(false) }

    val normalisedSelection = selectedHex?.trim()?.uppercase()
    val presetSet           = presets.filterNotNull().map { it.uppercase() }.toSet()
    val favouriteSet        = favourites.map { it.uppercase() }.toSet()
    val isCustomSelection   = normalisedSelection != null &&
        normalisedSelection.startsWith("#") &&
        normalisedSelection !in presetSet
    val isAlreadySaved      = normalisedSelection != null && normalisedSelection in favouriteSet
    val canSave             = isCustomSelection && !isAlreadySaved

    // Auto-exit edit mode when the list empties out.
    LaunchedEffect(favourites.isEmpty()) {
        if (favourites.isEmpty()) isEditing = false
    }

    if (!alwaysShow && favourites.isEmpty() && !canSave && !isAlreadySaved) return

    val starSize = if (paneLayout) leadingPaneSizeDp else 32.dp

    // Save-current star button — hidden while editing to keep the interaction
    // focused on removal. Rendered as a callable so both layout branches can
    // place it without duplicating the body.
    val starButton: @Composable () -> Unit = {
        if (!isEditing) {
            val starEnabled = canSave
            val starFilled  = isAlreadySaved
            val starTint    = when {
                starFilled  -> MaterialTheme.colorScheme.primary
                starEnabled -> MaterialTheme.colorScheme.onSurface
                else        -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            }
            Box(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .size(starSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = if (starEnabled) 1.dp else 0.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = CircleShape,
                    )
                    .then(
                        if (starEnabled)
                            Modifier.clickable { viewModel.save(selectedHex!!) }
                        else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector       = if (starFilled) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                    contentDescription = if (canSave) "Save colour to favourites" else "Favourites",
                    modifier          = Modifier.size(starSize * 0.5f),
                    tint              = starTint,
                )
            }
        }
    }

    // One favourite-swatch tile (small 32dp) — reused by both layouts.
    // Tap selects (or removes while editing); long-press copies the hex to
    // clipboard with a Toast confirmation.
    val favouriteSwatch: @Composable (String) -> Unit = { hex ->
        val isSelected = !isEditing && hex.uppercase() == normalisedSelection
        val bg = com.eumeter.ui.util.parseColorOrDefault(hex, MaterialTheme.colorScheme.surfaceVariant)
        Box(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .size(32.dp)
                .clip(CircleShape)
                .background(bg)
                .border(
                    width = when {
                        isEditing  -> 2.dp
                        isSelected -> 2.dp
                        else       -> 0.dp
                    },
                    color = if (isEditing) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface,
                    shape = CircleShape,
                )
                .combinedClickable(
                    onClick     = {
                        if (isEditing) viewModel.remove(hex)
                        else           onSelectHex(hex)
                    },
                    onLongClick = {
                        clipboard.setText(AnnotatedString(hex))
                        android.widget.Toast
                            .makeText(context, "Copied $hex", android.widget.Toast.LENGTH_SHORT)
                            .show()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isEditing  -> Icon(
                    Icons.Outlined.Close,
                    contentDescription = "Remove from favourites",
                    modifier = Modifier.size(18.dp),
                    tint     = Color.White,
                )
                isSelected -> Icon(
                    Icons.Outlined.Check, contentDescription = null,
                    modifier = Modifier.size(16.dp), tint = Color.White,
                )
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (leadingContent == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text  = "Favourites",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (paneLayout && leadingContent != null) {
            // Pane layout: large [leading + star] pair on the left, a vertical
            // divider, then favourites flowing on the right. The pair is
            // roughly two-rows tall so the favourites naturally read as two
            // rows worth of saved colours (overflow wraps to more rows).
            Row(
                modifier              = Modifier.fillMaxWidth(),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment     = Alignment.CenterVertically,
                ) {
                    leadingContent()
                    starButton()
                }
                VerticalDivider(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .height(leadingPaneSizeDp + 8.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier              = Modifier.fillMaxWidth(),
                ) {
                    favourites.forEach { hex -> favouriteSwatch(hex) }
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier              = Modifier.fillMaxWidth(),
            ) {
                leadingContent?.invoke()
                starButton()
                favourites.forEach { hex -> favouriteSwatch(hex) }
            }
        }
        Row(
            modifier              = Modifier.fillMaxWidth(),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            TextButton(
                onClick = { hexDialogOpen = true },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 8.dp, vertical = 0.dp,
                ),
            ) {
                EuLabel("Enter hex")
            }
            if (favourites.isNotEmpty()) {
                TextButton(
                    onClick = { isEditing = !isEditing },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 8.dp, vertical = 0.dp,
                    ),
                ) {
                    EuLabel(if (isEditing) "Done" else "Edit favourites")
                }
            }
        }
    }

    if (hexDialogOpen) {
        HexEntryDialog(
            initial      = normalisedSelection?.takeIf { it.startsWith("#") } ?: "",
            onDismiss    = { hexDialogOpen = false },
            onConfirm    = { hex ->
                onSelectHex(hex)
                hexDialogOpen = false
            },
        )
    }
}

/** Modal dialog that accepts a hex colour (with or without leading `#`) and
 *  normalises it to `#RRGGBB`. Invalid input keeps the dialog open with an
 *  inline error message. */
@Composable
private fun HexEntryDialog(
    initial   : String,
    onDismiss : () -> Unit,
    onConfirm : (String) -> Unit,
) {
    var text  by remember { mutableStateOf(initial.removePrefix("#")) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter hex colour") },
        text  = {
            Column {
                OutlinedTextField(
                    value           = text,
                    onValueChange   = { text = it.trim().take(8); error = null },
                    singleLine      = true,
                    label           = { Text("e.g. 3FA9F5 or #3FA9F5") },
                    isError         = error != null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
                if (error != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = parseHexInput(text)
                if (parsed != null) onConfirm(parsed)
                else error = "Use 3 or 6 hex digits (0-9, A-F)"
            }) { EuLabel("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel("Cancel") }
        },
    )
}

/** Accepts `RGB`, `RRGGBB`, `#RGB`, `#RRGGBB` (case-insensitive) and returns
 *  the canonical `#RRGGBB` form, or `null` if the input is invalid. */
private fun parseHexInput(raw: String): String? {
    val s = raw.trim().removePrefix("#").uppercase()
    if (!s.all { it in '0'..'9' || it in 'A'..'F' }) return null
    return when (s.length) {
        3    -> "#${s[0]}${s[0]}${s[1]}${s[1]}${s[2]}${s[2]}"
        6    -> "#$s"
        else -> null
    }
}
