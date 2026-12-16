package com.eumeter.desktop

import androidx.compose.material3.darkColorScheme
import com.eumeter.desktop.ui.EumeterColors
import com.eumeter.ui.theme.accentRoles
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** No quiet button, dialog or menu in Material's own cold violet: every role it draws on has one of ours. */
class TonesTest {
    @Test fun nothingIsLeftAtMaterialsOwn() {
        val ours = accentRoles(EumeterColors, dark = true); val stock = darkColorScheme()
        listOf(ours.secondaryContainer to stock.secondaryContainer, ours.onSecondaryContainer to stock.onSecondaryContainer, ours.primaryContainer to stock.primaryContainer,
            ours.surfaceTint to stock.surfaceTint, ours.surfaceContainerLow to stock.surfaceContainerLow, ours.surfaceContainerLowest to stock.surfaceContainerLowest,
            ours.surfaceBright to stock.surfaceBright, ours.surfaceDim to stock.surfaceDim, ours.inverseSurface to stock.inverseSurface, ours.errorContainer to stock.errorContainer,
        ).forEachIndexed { i, (a, b) -> assertNotEquals("role $i", b, a) }
    }
}
