package net.thunderbird.feature.navigation.drawer.dropdown.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fsck.k9.mail.EumailAccountColours
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/**
 * eumail (layer file; docs/EUMAIL.md §24.8): an account's colour as the drawer draws it. A colour the person chose
 * that is too dark to see on the dark drawer (or too light on the light one) is drawn nearer the light (or the dark),
 * only as far as it takes; the account keeps what was chosen.
 */
@Composable
internal fun eumailDrawnAccountColour(colour: Int): Color =
    Color(EumailAccountColours.drawn(colour, BoltTheme.colors.surface.toArgb()))
