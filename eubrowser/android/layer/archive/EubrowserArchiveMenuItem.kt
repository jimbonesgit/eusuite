package org.mozilla.fenix.components.menu.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.ext.components

/**
 * "Find an archived version", under "Translate page" in the page's menu (Jim, 2026-12-27). A press opens the Wayback
 * Machine's newest copy of the page in front as a new tab (private if the page is) and closes the menu. Greyed where
 * the page is not a web page. WHAT MUST HOLD: nothing is asked of that service before the press; the item is greyed
 * by the page's address alone ([EubrowserArchive.address]).
 */
@Composable
internal fun EubrowserArchiveMenuItem() {
    val context = LocalContext.current
    val view = LocalView.current
    val tab = context.components.core.store.state.selectedTab
    val to = EubrowserArchive.address(tab?.content?.url)
    MenuItem(
        label = EubrowserArchive.LABEL,
        beforeIconPainter = painterResource(id = iconsR.drawable.mozac_ic_history_24),
        state = if (to == null) MenuItemState.DISABLED else MenuItemState.ENABLED,
        onClick = {
            if (to != null) {
                context.components.useCases.tabsUseCases.addTab(
                    url = to,
                    selectTab = true,
                    parentId = tab?.id,
                    private = tab?.content?.private ?: false,
                )
                runCatching { FragmentManager.findFragment<DialogFragment>(view).dismiss() }
            }
        },
    )
}
