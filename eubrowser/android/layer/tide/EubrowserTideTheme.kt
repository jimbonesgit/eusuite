package org.mozilla.fenix.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import mozilla.components.compose.base.theme.AcornTheme
import mozilla.components.compose.base.theme.Theme
import mozilla.components.compose.base.theme.sheetOutline
import mozilla.components.compose.base.theme.surfaceContainerSelected
import mozilla.components.compose.base.theme.surfaceDimVariant

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py beside FirefoxTheme.kt): the family's tide over every
 * Compose screen of the app (toolbar, home, tabs tray, menus, the sheets), by one line in FirefoxTheme, which hands
 * its content here inside its own AcornTheme.
 *
 * Here Firefox's scheme as just laid is read back (Material's ColorScheme and Acorn's three grounds of its own, which
 * only their public getters can read), moved by [EubrowserTide] and laid again by AcornTheme itself, so everything
 * under it (text selection colours included) is as Firefox would lay it with those grounds. The light and dark themes
 * only: a private tab keeps its violet and the OLED theme its black. Switched off, nothing is laid twice.
 *
 * The clock is read every [EubrowserTide.RECHECK_MS]; a new scheme comes only when one of the tide's 32 steps is
 * crossed (EubrowserTide.now rounds to them), so the screens are not redrawn for a change no eye could see.
 */
@Composable
internal fun EubrowserTideOver(theme: Theme, content: @Composable () -> Unit) {
    val dark = when (theme) {
        Theme.Dark -> true
        Theme.Light -> false
        else -> null
    }
    if (dark == null || !EubrowserTide.enabled) {
        content()
        return
    }
    val t by produceState(EubrowserTide.now()) {
        while (true) {
            kotlinx.coroutines.delay(EubrowserTide.RECHECK_MS)
            value = EubrowserTide.now()
        }
    }
    val base = MaterialTheme.colorScheme
    val colors = AcornTheme.colors
    val dimVariant = base.surfaceDimVariant
    val selected = base.surfaceContainerSelected
    val sheet = base.sheetOutline
    val gradients = AcornTheme.gradients
    val moved = remember(base, t, dark, dimVariant, selected, sheet) {
        val texts = listOf(base.onBackground, base.onSurface, base.onSurfaceVariant)
        EubrowserTide.scheme(base, t, dark) to colors.copy(
            surfaceDimVariant = EubrowserTide.shadeReadable(dimVariant, texts, t, dark),
            surfaceContainerSelected = EubrowserTide.shadeReadable(selected, texts, t, dark),
            sheetOutline = EubrowserTide.shadeReadable(sheet, texts, t, dark),
        )
    }
    AcornTheme(colors = moved.second, colorScheme = moved.first, gradients = gradients, content = content)
}
