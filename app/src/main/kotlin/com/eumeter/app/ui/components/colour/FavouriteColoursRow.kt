package com.eumeter.app.ui.components.colour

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/**
 * Row of saved (favourite) colours rendered beneath a screen's preset swatches.
 *
 * Behaviour:
 *  - Tap a saved swatch → selects it (calls [onSelectHex]).
 *  - Long-press a saved swatch → removes it from favourites.
 *  - A leading star button saves the current selection when it is a custom hex
 *    that is not already a preset and not already saved. Once saved, the star
 *    fills in; tapping a filled star is a no-op (use long-press on the swatch
 *    in the row to remove).
 *
 * The row is hidden entirely when there are no favourites and the current
 * selection is not saveable (i.e. it would render nothing useful).
 *
 * @param selectedHex Current selection (may be null = no override / default).
 * @param presets     The screen's fixed preset list (nulls allowed). A selection
 *                    matching any preset is not considered saveable.
 * @param onSelectHex Called when the user taps a favourite swatch.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun FavouriteColoursRow(
    selectedHex: String?,
    presets: List<String?>,
    onSelectHex: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FavouriteColoursViewModel = hiltViewModel(),
) {
    val favourites by viewModel.favourites.collectAsState()

    val normalisedSelection = selectedHex?.trim()?.uppercase()
    val presetSet           = presets.filterNotNull().map { it.uppercase() }.toSet()
    val favouriteSet        = favourites.map { it.uppercase() }.toSet()
    val isCustomSelection   = normalisedSelection != null &&
        normalisedSelection.startsWith("#") &&
        normalisedSelection !in presetSet
    val isAlreadySaved      = normalisedSelection != null && normalisedSelection in favouriteSet
    val canSave             = isCustomSelection && !isAlreadySaved

    if (favourites.isEmpty() && !canSave && !isAlreadySaved) return

    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(Modifier.height(4.dp))
        Text(
            text  = "Favourites",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.fillMaxWidth(),
        ) {
            // Save-current star button — first slot, mirrors swatch size.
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
                    .size(32.dp)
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
                    modifier          = Modifier.size(18.dp),
                    tint              = starTint,
                )
            }

            favourites.forEach { hex ->
                val isSelected = hex.uppercase() == normalisedSelection
                val bg = try { Color(android.graphics.Color.parseColor(hex)) }
                catch (_: Exception) { MaterialTheme.colorScheme.surfaceVariant }
                Box(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(
                            width = if (isSelected) 2.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .combinedClickable(
                            onClick     = { onSelectHex(hex) },
                            onLongClick = { viewModel.remove(hex) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) Icon(
                        Icons.Outlined.Check, contentDescription = null,
                        modifier = Modifier.size(16.dp), tint = Color.White,
                    )
                }
            }
        }
        if (favourites.isNotEmpty()) {
            Text(
                text  = "Hold a swatch to remove",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}
