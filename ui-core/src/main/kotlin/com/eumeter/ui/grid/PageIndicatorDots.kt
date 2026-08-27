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
 */
@Composable
fun PageIndicatorDots(
    pages: List<Int>,
    currentPage: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        pages.forEach { page ->
            val active = page == currentPage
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
        }
    }
}
