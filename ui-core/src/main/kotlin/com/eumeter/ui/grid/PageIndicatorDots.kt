package com.eumeter.ui.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * How many home pages there are, and which one you are on.
 *
 * Dots, not numbers. Pages exist implicitly as the distinct gridPage values
 * of the panels on a surface (see [pagesOf]), so those integers are internal
 * bookkeeping — they can be negative, and they skip. Printing them as
 * "Page 1", "Page 2" chips invents labels the user never made and that
 * match nothing they see on their phone. A launcher shows dots; so does
 * this.
 *
 * [compact] is the phone's spacing (eumeter's phone home, and every phone
 * grid of the family): each dot its own target, 5 dp either side. Off, the
 * pointer's: 20 dp round each dot (see below).
 */
@Composable
fun PageIndicatorDots(
    pages: List<Int>,
    currentPage: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        pages.forEach { page ->
            val active = page == currentPage
            if (compact) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 5.dp)
                        .size(if (active) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        )
                        .clickable { onSelect(page) },
                )
                return@forEach
            }
            // The DOT is 5-7dp, but the target around it is 20dp: a thumb
            // finds a small dot by feel, a cursor has to hit it exactly, and
            // a 5dp target is not something anyone can reliably click.
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(page) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (active) 7.dp else 5.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        ),
                )
            }
        }
    }
}
