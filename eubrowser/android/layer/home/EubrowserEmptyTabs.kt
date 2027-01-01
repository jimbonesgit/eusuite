package org.mozilla.fenix.home.eubrowser

import android.util.JsonWriter
import java.io.StringWriter
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.engine.utils.ABOUT_HOME_URL
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import org.json.JSONObject

/** The name of the picture of the new tab page, for a swipe to an empty tab that is not made yet. */
const val EUBROWSER_NEW_TAB = "eubrowser-new-tab"

/**
 * eubrowser: keeps [EubrowserOneEmptyTab]'s rule on Firefox's list of tabs, after anything that changes the list. It
 * stands behind Firefox's undo and "recently closed" (Core.kt), so an empty tab it takes away is in neither.
 */
class EubrowserEmptyTabs : Middleware<BrowserState, BrowserAction> {
    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        val counts = action is TabListAction || action is ContentAction.UpdateUrlAction || action is ContentAction.UpdateBackNavigationStateAction
        if (!counts) return next(action)
        val before = store.state.tabs.mapTo(HashSet()) { it.id }
        next(action)
        val tabs = store.state.tabs.map { EubrowserOneEmptyTab.T(it.id, it.content.private, it.isEmptyTab()) }
        val plan = EubrowserOneEmptyTab.plan(tabs, before, store.state.selectedTabId)
        plan.select?.let { store.dispatch(TabListAction.SelectTabAction(it)) }
        if (plan.drop.isNotEmpty()) next(TabListAction.RemoveTabsAction(plan.drop))
        plan.move.forEach { (tab, last) -> next(TabListAction.MoveTabsAction(listOf(tab), last, placeAfter = true)) }
    }

    private fun TabSessionState.isEmptyTab() = content.url == ABOUT_HOME_URL && !content.canGoBack && !hasPageBehindOnDisk()

    /** A tab brought back from disk says nothing of its history until it is shown; what was written down does. */
    private fun TabSessionState.hasPageBehindOnDisk(): Boolean {
        val state = engineState.engineSessionState?.takeIf { engineState.engineSession == null } ?: return false
        return try {
            val text = StringWriter().also { state.writeTo(JsonWriter(it)) }.toString()
            val kept = JSONObject(text).getString("GECKO_STATE")
            kept != "null" && (JSONObject(kept).optJSONObject("history")?.optInt("index", 1) ?: 1) > 1
        } catch (e: org.json.JSONException) {
            true // not understood: kept as it is
        }
    }
}
