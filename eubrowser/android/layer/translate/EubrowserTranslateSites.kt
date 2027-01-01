package org.mozilla.fenix.translations

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.action.TranslationsAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.privatePages
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.concept.engine.translate.LanguageSetting
import mozilla.components.concept.engine.translate.TranslationOptions
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.support.base.log.logger.Logger
import org.json.JSONObject
import org.mozilla.fenix.ext.components

/**
 * eubrowser: a site translated once stays translated ([EuTranslateSites] has the rules). It listens to what Firefox
 * says of each tab and asks for a translation as Firefox's own sheet does; nothing of Firefox's is changed. One line
 * in Core.kt puts it in (android/apply.py).
 */
class EubrowserTranslateSites(context: Context, private val scope: CoroutineScope = MainScope()) : Middleware<BrowserState, BrowserAction> {
    private val app = context.applicationContext
    private val kept by lazy { app.getSharedPreferences("eubrowser_translate_sites", Context.MODE_PRIVATE) }
    private val rules by lazy { EuTranslateSites(load()) { all -> kept.edit().putString(KEY, write(all)).apply() } }
    private val domains = HashMap<String, String>() // host -> its site
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED) // one after the other, in the order they happened

    init {
        scope.launch { for (step in work) runCatching { step() }.onFailure { log.error("a page could not be looked at", it) } }
    }

    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        if (action is TranslationsAction.TranslateOfferAction && action.isOfferTranslate && rules.settled(action.tabId)) return
        val before = store.state
        runCatching { note(store, before, action) }.onFailure { log.error("could not follow the tab", it) }
        next(action)
    }

    private fun note(store: Store<BrowserState, BrowserAction>, state: BrowserState, action: BrowserAction) {
        fun content(id: String) = state.findTab(id)?.content
        when (action) {
            is TabListAction.AddTabAction -> action.tab.parentId?.let { p -> step { rules.opened(action.tab.id, p) } }
            is TabListAction.RemoveTabAction -> gone(store, listOf(action.tabId))
            is TabListAction.RemoveTabsAction -> gone(store, action.tabIds)
            is TabListAction.RemoveAllTabsAction, is TabListAction.RemoveAllPrivateTabsAction, is TabListAction.RemoveAllNormalTabsAction -> gone(store, emptyList())
            is EngineAction.LoadUrlAction -> if (content(action.tabId)?.url != action.url) step { rules.addressed(action.tabId) }
            is EngineAction.OptimizedLoadUrlTriggeredAction -> if (content(action.tabId)?.url != action.url) step { rules.addressed(action.tabId) }
            is EngineAction.GoBackAction -> step { rules.wentBack(action.tabId) }
            is EngineAction.GoForwardAction -> step { rules.wentBack(action.tabId) }
            is EngineAction.GoToHistoryIndexAction -> step { rules.wentBack(action.tabId) }
            is ContentAction.UpdateLoadRequestAction -> if (action.loadRequest.triggeredByUser) step { rules.linked(action.sessionId) }
            is EngineAction.PurgeHistoryAction -> step { rules.forgetAll() }
            is TranslationsAction.TranslateAction -> {
                if (action.options === OURS) return
                val c = content(action.tabId) ?: return
                step { rules.asked(action.tabId, siteOf(c.url), c.url, c.private, EuPair(action.fromLanguage, action.toLanguage)) }
            }
            is TranslationsAction.TranslateRestoreAction -> {
                val c = content(action.tabId) ?: return
                step { rules.restored(action.tabId, siteOf(c.url), c.url, c.private) }
            }
            is TranslationsAction.TranslateStateChangeAction -> {
                val c = content(action.tabId) ?: return
                val told = action.translationEngineState.detectedLanguages
                val pair = action.translationEngineState.requestedTranslationPair
                val from = pair?.fromLanguage
                val to = pair?.toLanguage
                when {
                    told?.supportedDocumentLang == null -> step { rules.fresh(action.tabId) }
                    from != null && to != null -> step { rules.shown(action.tabId, c.url, EuPair(from, to)) }
                    else -> step { look(store, action.tabId, EuPage(told.documentLangTag, told.supportedDocumentLang == true)) }
                }
            }
            else -> Unit
        }
    }

    private suspend fun look(store: Store<BrowserState, BrowserAction>, id: String, page: EuPage) {
        val c = store.state.findTab(id)?.content ?: return
        val site = siteOf(c.url)
        val own = store.state.translationEngine
        val never = own.neverTranslateSites.orEmpty().any { runCatching { Uri.parse(it).host == Uri.parse(c.url).host }.getOrDefault(false) }
        val go = rules.told(id, site, c.url, c.private, page) { from ->
            // "never" is the person's word, and "always" Firefox carries out by itself
            never || own.languageSettings.orEmpty().any { (lang, how) -> how != LanguageSetting.OFFER && sameLanguage(lang, from) }
        } ?: return
        store.dispatch(TranslationsAction.TranslateAction(id, go.from, go.to, OURS))
    }

    private fun gone(store: Store<BrowserState, BrowserAction>, ids: List<String>) = step {
        rules.closed(ids)
        if (store.state.privatePages.isEmpty()) rules.forgetPrivate()
    }

    private fun step(what: suspend () -> Unit) { work.trySend(what) }

    /** The registrable domain, so that www. and shop. are one site; a name without one is itself. */
    private suspend fun siteOf(url: String): String? {
        val at = Uri.parse(url)
        if (at.scheme != "http" && at.scheme != "https") return null
        val host = at.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return domains.getOrPut(host) { app.components.publicSuffixList.getPublicSuffixPlusOne(host).await() ?: host }
    }

    private fun load(): Map<String, EuKept> = runCatching {
        val all = JSONObject(kept.getString(KEY, null) ?: return emptyMap())
        all.keys().asSequence().associateWith { k -> all.getJSONObject(k).run { EuKept(getString("from"), getString("to"), optBoolean("misnamed")) } }
    }.getOrDefault(emptyMap())

    private fun write(all: Map<String, EuKept>) =
        JSONObject().apply { all.forEach { (k, v) -> put(k, JSONObject().put("from", v.from).put("to", v.to).put("misnamed", v.misnamed)) } }.toString()

    private companion object {
        const val KEY = "sites"
        val OURS = TranslationOptions() // told apart from the person's own asking by being this very one
        val log = Logger("eubrowser translate")
    }
}
