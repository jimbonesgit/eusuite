//// JsonWriter
package android.util
class JsonWriter(private val out: java.io.Writer) {
    private var name = ""
    fun beginObject() = apply { out.write("{") }
    fun name(n: String) = apply { name = n }
    fun value(v: String?) = apply { out.write(org.json.JSONObject.quote(name) + ":" + org.json.JSONObject.quote(v)) }
    fun endObject() = apply { out.write("}") }
}
//// Log
package android.util
object Log {
    @JvmStatic fun println(p: Int, t: String?, m: String?): Int = 0
    @JvmStatic fun getStackTraceString(t: Throwable?): String = ""
}
//// Uri
package android.net
class Uri(private val u: java.net.URI) {
    fun getHost(): String? = u.host
    fun getScheme(): String? = u.scheme
    fun getPort(): Int = u.port
    fun getPath(): String? = u.path
    companion object { @JvmStatic fun parse(s: String) = Uri(java.net.URI(s)) }
}
//// Test
// Firefox's own store, reducer and undo with the layer's EubrowserEmptyTabs between them, as Core.kt puts them.
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import mozilla.components.browser.state.action.*
import mozilla.components.browser.state.selector.*
import mozilla.components.browser.state.state.*
import mozilla.components.browser.state.state.recover.*
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSessionState
import mozilla.components.feature.session.middleware.undo.UndoMiddleware
import org.mozilla.fenix.home.eubrowser.EubrowserEmptyTabs

var checks = 0
fun check(what: String, got: Any?, wanted: Any?) { checks++; if (got != wanted) { println("FAILED $what: $got, wanted $wanted"); System.exit(1) } }
const val HOME = "about:home"
fun tab(id: String, url: String = "http://$id/", private: Boolean = false) = createTab(url = url, private = private, id = id)
fun store(vararg t: TabSessionState, front: String? = null) =
    BrowserStore(BrowserState(tabs = t.toList(), selectedTabId = front), listOf(UndoMiddleware(60000, CoroutineScope(Dispatchers.Unconfined), CoroutineScope(Dispatchers.Default)), EubrowserEmptyTabs(), { _, next, a -> reached += a; if (a !is EngineAction) next(a) }))
val reached = mutableListOf<BrowserAction>() // what gets as far as Firefox's engine
fun BrowserStore.ids() = state.tabs.joinToString(" ") { it.id }
fun BrowserStore.add(t: TabSessionState, select: Boolean = true) = dispatch(TabListAction.AddTabAction(t, select))
class Kept(private val json: String) : EngineSessionState {
    override fun writeTo(writer: android.util.JsonWriter) { writer.beginObject().name("GECKO_STATE").value(json).endObject() }
}
fun kept(id: String, url: String, index: Int?) = RecoverableTab(index?.let { Kept("""{"history":{"index":$it,"entries":[]}}""") }, TabState(id, url))

fun main() {
    var s = store(tab("a"), tab("b"), front = "a")
    s.add(tab("e1", HOME)); check("+ adds it last", s.ids(), "a b e1"); check("and in front", s.state.selectedTabId, "e1")
    s.add(tab("e2", HOME)); check("+ again: no second", s.ids(), "a b e2"); check("in front", s.state.selectedTabId, "e2")
    check("the one that went is not in Undo", s.state.undoHistory.tabs.size, 0)
    s.add(tab("c")); check("a link goes before it", s.ids(), "a b c e2"); check("the link is in front", s.state.selectedTabId, "c")
    s.add(tab("p", HOME, true)); check("a private empty tab is its own", s.ids().split(" ").toSet(), setOf("a", "b", "c", "e2", "p"))
    s.add(tab("q", private = true)); check("private: last of its own", s.state.privateTabs.map { it.id }, listOf("q", "p"))
    check("ordinary ones untouched", s.state.normalTabs.map { it.id }, listOf("a", "b", "c", "e2"))
    s.dispatch(ContentAction.UpdateUrlAction("e2", "http://x/")); check("a page opened in it", s.state.normalTabs.map { it.id }, listOf("a", "b", "c", "e2"))
    s.dispatch(TabListAction.SelectTabAction("a")); s.add(tab("e3", HOME)); check("+ then: a new one, last", s.state.normalTabs.map { it.id }, listOf("a", "b", "c", "e2", "e3"))
    s.dispatch(TabListAction.MoveTabsAction(listOf("a"), "e3", true)); check("dragged behind it", s.state.normalTabs.last().id, "e3")
    s.dispatch(TabListAction.MoveTabsAction(listOf("e3"), "b", false)); check("dragged to the front", s.state.normalTabs.last().id, "e3")

    s = store(tab("a"), tab("b"), tab("e", HOME), front = "a")
    s.dispatch(TabListAction.RemoveTabAction("a")); check("a closed", s.ids(), "b e"); s.dispatch(UndoAction.RestoreRecoverableTabs)
    check("Undo: a back", s.ids(), "a b e"); check("and in front", s.state.selectedTabId, "a")
    s.dispatch(TabListAction.RemoveTabAction("e")); check("the empty one closed", s.ids(), "a b"); s.dispatch(UndoAction.RestoreRecoverableTabs); check("Undo", s.ids(), "a b e")
    s.dispatch(TabListAction.RemoveAllNormalTabsAction); s.add(tab("n", HOME)); check("all closed", s.ids(), "n")
    s.dispatch(UndoAction.RestoreRecoverableTabs); check("Undo of all", s.ids(), "a b e"); s.dispatch(TabListAction.RemoveTabAction("n")); check("and the late removal finds nothing", s.ids(), "a b e")

    val end = TabListAction.RestoreAction.RestoreLocation.END; val start = TabListAction.RestoreAction.RestoreLocation.BEGINNING
    s = store(); s.dispatch(TabListAction.RestoreAction(listOf(kept("a", "http://a/", 3), kept("e", HOME, 1), kept("b", "http://b/", 1), kept("f", HOME, 1), kept("h", HOME, 2)), "b", start))
    check("a start with several: one, last; the one with a page behind it stays where it was", s.ids(), "a b h f"); check("the front stays", s.state.selectedTabId, "b")
    s = store(); s.dispatch(TabListAction.RestoreAction(listOf(kept("a", "http://a/", 1), kept("b", "http://b/", 1)), "b", start)); check("a start with none: none", s.ids(), "a b")
    s = store(); s.add(tab("n", HOME)); s.dispatch(TabListAction.RestoreAction(listOf(kept("a", "http://a/", 1), kept("e", HOME, null)), "a", start))
    check("T25, a start on the new tab page", s.state.tabs.size, 2); check("it is in front", s.state.tabs.last().id, s.state.selectedTabId); check("and is the empty one", s.state.tabs.last().content.url, HOME)
    val many = (1..300).map { kept("t$it", "http://t$it/", 1) }
    s = store(); s.dispatch(TabListAction.RestoreAction(many, "t7", end)); check("300 tabs: every one, in order", s.ids(), many.joinToString(" ") { it.state.id })

    s = store(tab("e", HOME), front = "e"); s.dispatch(ContentAction.UpdateUrlAction("e", "http://x/")); s.dispatch(ContentAction.UpdateBackNavigationStateAction("e", true)); s.add(tab("n", HOME)); s.dispatch(TabListAction.SelectTabAction("e"))
    s.dispatch(ContentAction.UpdateUrlAction("e", HOME)); check("on the way back to the new tab page nothing is closed", s.ids(), "e n")
    s.dispatch(ContentAction.UpdateBackNavigationStateAction("e", false)); check("back on it: one, the one in front", s.ids(), "e"); check("front", s.state.selectedTabId, "e")
    // typed in the empty tab, and + before the page has come: the page on its way is kept
    s = store(tab("e", HOME), front = "e"); s.dispatch(EngineAction.LoadUrlAction("e", "http://slow/")); s.add(tab("n", HOME)); check("+ while a page is on its way", s.ids(), "e n")
    s.dispatch(ContentAction.UpdateUrlAction("e", "http://slow/")); s.dispatch(ContentAction.UpdateLoadingStateAction("e", false)); check("it came", s.ids(), "e n")
    s = store(tab("e", HOME), front = "e"); s.dispatch(EngineAction.LoadUrlAction("e", "http://dead/")); s.add(tab("n", HOME)); s.dispatch(ContentAction.UpdateLoadingStateAction("e", false)); check("nothing came: one empty tab again", s.state.tabs.size, 1)

    s = store(tab("e", HOME, true), front = "e"); s.dispatch(EngineAction.LoadUrlAction("e", "http://slow/"))
    for (l in listOf(true, false, true)) s.dispatch(ContentAction.UpdateLoadingStateAction("e", l)) // its first session loads about:home, then the page
    s.add(tab("n", HOME, true)); check("private: + while a page is on its way", s.ids(), "e n"); s.dispatch(EngineAction.UnlinkEngineSessionAction("e")); s.add(tab("m", HOME, true)); check("its session gone before anything came", s.ids(), "m")

    // private: the notification, the downloads and the engine's own forgetting hang on privatePages and on the session
    fun asks(id: String, then: BrowserAction? = null): Boolean { reached.clear(); s.dispatch(EngineAction.CreateEngineSessionAction(id, followupAction = then)); return reached.any { it is EngineAction.CreateEngineSessionAction } }
    fun pages() = s.state.privatePages.map { it.id }
    s = store(tab("o", HOME)); s.add(tab("p", HOME, true)); check("an empty private tab is no private page", pages(), listOf<String>())
    check("and gets no engine session", asks("p"), false); check("an ordinary one does", asks("o"), true)
    check("with an address to open it does", asks("p", EngineAction.LoadUrlAction("p", "http://x/")), true)
    s.dispatch(ContentAction.UpdateUrlAction("p", "http://x/")); check("a page opened in it is one", pages(), listOf("p")); check("and gets its session", asks("p"), true)
    s.add(tab("q", HOME, true)); check("the new empty one beside it is none", pages(), listOf("p")); check("nor gets a session", asks("q"), false)
    s.dispatch(TabListAction.RemoveTabAction("p")); check("the last private page closed, the empty tab stays", s.state.privateTabs.map { it.id }, listOf("q")); check("no private page", pages(), listOf<String>())
    s.dispatch(UndoAction.RestoreRecoverableTabs); check("Undo: a private page again", pages(), listOf("p"))
    s.dispatch(TabListAction.RemoveAllPrivateTabsAction); s.add(tab("r", HOME, true)); check("Erase, and the empty tab after it: no private page", pages(), listOf<String>())
    s.dispatch(ContentAction.UpdateUrlAction("r", "http://y/")); s.dispatch(ContentAction.UpdateUrlAction("r", HOME)); s.dispatch(ContentAction.UpdateForwardNavigationStateAction("r", true)); check("gone back from a page, which is one step forward: still a private page", pages(), listOf("r"))
    println("one empty tab, on Firefox's own store: $checks checks passed"); System.exit(0)
}
