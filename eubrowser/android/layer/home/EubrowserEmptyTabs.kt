package org.mozilla.fenix.home.eubrowser

import android.util.JsonWriter
import java.io.StringWriter
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.privatePages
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
 *
 * An empty PRIVATE tab gets no engine session until something is opened in it: Firefox's engine forgets the cookies
 * and logins of private browsing when its last private session closes, and one held by an empty tab would keep them.
 */
class EubrowserEmptyTabs : Middleware<BrowserState, BrowserAction> {
    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        if (action is EngineAction.CreateEngineSessionAction && action.followupAction == null && store.state.isEmptyPrivateTab(action.tabId)) return
        when (action) {
            is EngineAction.LoadUrlAction -> if (action.url != ABOUT_HOME_URL) opening += action.tabId
            is EngineAction.OptimizedLoadUrlTriggeredAction -> if (action.url != ABOUT_HOME_URL) opening += action.tabId
            is ContentAction.UpdateLoadingStateAction -> if (action.loading) opening += action.sessionId else opening -= action.sessionId
            is EngineAction.UnlinkEngineSessionAction -> opening -= action.tabId
            else -> {}
        }
        val counts = action is TabListAction || action is ContentAction.UpdateUrlAction ||
            action is ContentAction.UpdateBackNavigationStateAction || action is ContentAction.UpdateLoadingStateAction && !action.loading
        if (!counts) return next(action)
        val before = store.state.tabs.mapTo(HashSet()) { it.id }
        next(action)
        val tabs = store.state.tabs.map { EubrowserOneEmptyTab.T(it.id, it.content.private, it.isEmptyTab()) }
        val plan = EubrowserOneEmptyTab.plan(tabs, before, store.state.selectedTabId)
        plan.select?.let { store.dispatch(TabListAction.SelectTabAction(it)) }
        if (plan.drop.isNotEmpty()) next(TabListAction.RemoveTabsAction(plan.drop))
        plan.move.forEach { (tab, last) -> next(TabListAction.MoveTabsAction(listOf(tab), last, placeAfter = true)) }
    }

    /** Tabs something is loading in: one with a page on its way still says about:home, and is empty no more. */
    private val opening: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun BrowserState.isEmptyPrivateTab(id: String) = findTab(id)?.content?.private == true && privatePages.none { it.id == id }

    private fun TabSessionState.isEmptyTab() = content.url == ABOUT_HOME_URL && id !in opening && !content.canGoBack && !hasPageBehindOnDisk()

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
