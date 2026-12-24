package com.eumeter.eureferences.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

// A phone drags nothing in or out (the computer's half: eureferences-desktop/…/shared/Drags.kt): works are filed from
// their page and from a selection, and a file is linked from the work's page.

@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun Modifier.worksOut(store: Store, rows: () -> List<Row>): Modifier = this
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun Modifier.fileOut(store: Store, file: () -> File?): Modifier = this
@Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER") @Composable internal fun Modifier.drops(spot: DropSpot): Modifier = this
@Suppress("UnusedReceiverParameter") internal fun Modifier.edgeCursor(): Modifier = this
