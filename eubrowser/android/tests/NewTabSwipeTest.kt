// eubrowser: the swipes on the bar, on a page and on a new tab: sideways to the next tab, up or down to all tabs.
// Firefox's own ToolbarHorizontalGesturesHandler and ToolbarVerticalGesturesHandler with the layer's edits. Run by
// new_tab_swipe_test.sh, which compiles the REAL handlers against the stand-ins below
// (split at each "//// "), and the rule of the one empty tab (layer/home/EubrowserOneEmptyTab.kt). That the new tab page hands its touches to it, only a phone can show.
//// graphics
package android.graphics
class Point(val x: Int, val y: Int)
class PointF(val x: Float, val y: Float)
class Rect(val left: Int, var top: Int, val right: Int, val bottom: Int) {
    fun height() = bottom - top
    fun has(p: Point) = p.x in left until right && p.y in top until bottom
}
//// view
package android.view
open class Context {
    val resources = Resources(); val components = Components()
    class Components { val settings = Settings() }
    class Settings { val shouldUseBottomToolbar get() = low }
    class Resources { val displayMetrics = Metrics(); val configuration = Config(); fun getInteger(i: Int) = 1 }
    class Metrics { val widthPixels = 1080 }
    class Config { val layoutDirection get() = if (rtl) 1 else 0 }
    companion object { var low = false; var rtl = false; var keyboard = false }
}
class Fade {
    fun alpha(f: Float) = this
    fun setDuration(l: Long) = this
    fun setListener(l: android.animation.AnimatorListenerAdapter) = this.also { l.onAnimationEnd(android.animation.Animator()) }
}
open class View(val at: android.graphics.Rect) {
    var translationX = 0f; var alpha = 1f; var shown = false; val width get() = at.right - at.left
    fun animate() = Fade()
    val context = Context(); val height get() = at.height(); val rootView get() = SCREEN
    fun getLocationOnScreen(a: IntArray) { a[0] = at.left; a[1] = at.top }
    companion object { const val LAYOUT_DIRECTION_LTR = 0; val SCREEN = View(android.graphics.Rect(0, 0, 1080, 2400)) }
}
class ViewConfiguration { val scaledTouchSlop = 21; val scaledMinimumFlingVelocity = 130; companion object { fun get(c: Context) = ViewConfiguration() } }
//// activity
package android.app
class Window { val decorView = android.view.View.SCREEN }
class Activity : android.view.Context() { val window = Window() }
//// androidr
package android
object R { object integer { const val config_shortAnimTime = 1 } }
//// animation
package android.animation
open class Animator
open class AnimatorListenerAdapter { open fun onAnimationEnd(animation: Animator) {} }
class ValueAnimator(val end: Float) : Animator() {
    var duration = 0L; var interpolator: Any? = null; var animatedValue: Any = end
    val updates = mutableListOf<(ValueAnimator) -> Unit>(); val ends = mutableListOf<(Animator) -> Unit>()
    fun addUpdateListener(l: (ValueAnimator) -> Unit) { updates += l }
    fun start() { updates.forEach { it(this) }; ends.forEach { it(this) } }
    companion object { fun ofFloat(a: Float, b: Float) = ValueAnimator(b) }
}
//// coreanimation
package androidx.core.animation
fun android.animation.ValueAnimator.doOnEnd(f: (android.animation.Animator) -> Unit) { ends += f }
//// visible
package androidx.core.view
var android.view.View.isVisible: Boolean get() = shown; set(v) { shown = v }
//// interpolator
package androidx.interpolator.view.animation
class LinearOutSlowInInterpolator
//// state
package mozilla.components.browser.state.state
class Content(val private: Boolean, val url: String)
class TabSessionState(val id: String, private: Boolean, val lastAccess: Long = 0, url: String = "https://$id/") { val content = Content(private, url) }
fun createTab(url: String, private: Boolean, id: String) = TabSessionState(id, private, 0, url)
class BrowserState(val tabs: List<TabSessionState>, var selectedTabId: String?)
fun TabSessionState.isActive(maxActiveTime: Long) = true
//// selector
package mozilla.components.browser.state.selector
import mozilla.components.browser.state.state.*
val BrowserState.selectedTab get() = tabs.find { it.id == selectedTabId }
fun BrowserState.getNormalOrPrivateTabs(private: Boolean) = tabs.filter { it.content.private == private }
//// store
package mozilla.components.browser.state.store
class BrowserStore(val state: mozilla.components.browser.state.state.BrowserState)
//// usecases
package mozilla.components.feature.tabs
class TabsUseCases { fun interface SelectTabUseCase { operator fun invoke(tabId: String) } }
//// pixels
package mozilla.components.support.ktx.android.content
fun android.view.Context.pixelSizeFor(id: Int) = 24
//// where
package mozilla.components.support.ktx.android.view
fun android.view.View.getRectWithViewLocation() = android.graphics.Rect(translationX.toInt(), 0, translationX.toInt() + 1080, 2400)
//// insets
package mozilla.components.support.utils.ext
fun android.view.View.getWindowInsets(): androidx.core.view.WindowInsetsCompat? = null
fun android.view.View.isKeyboardVisible() = android.view.Context.keyboard
fun androidx.core.view.WindowInsetsCompat.mandatorySystemGestureInsets() = androidx.core.view.Insets(60)
fun androidx.core.view.WindowInsetsCompat.bottom() = 60
fun androidx.core.view.Insets.bottom() = bottom
//// coregraphics
package androidx.core.graphics
import android.graphics.*
operator fun Rect.contains(p: Point) = has(p)
fun PointF.toPoint() = Point(x.toInt(), y.toInt())
//// coreview
package androidx.core.view
class Insets(val bottom: Int)
class WindowInsetsCompat { fun getInsets(t: Int) = Insets(60); object Type { fun systemGestures() = 1 } }
object ViewCompat { fun getRootWindowInsets(v: android.view.View): WindowInsetsCompat? = WindowInsetsCompat() }
//// navigation
package androidx.navigation
class NavDestination(val id: Int)
class NavController(id: Int) { var currentDestination: NavDestination? = NavDestination(id); val went = mutableListOf<Any>() }
//// glean
package mozilla.telemetry.glean.private
class NoExtras
//// metrics
package org.mozilla.fenix.GleanMetrics
object Events { object toolbarTabSwipe { fun record(e: Any) {} }; object toolbarTabstraySwipe { fun record(e: Any) {} } }
//// fenix
package org.mozilla.fenix
object R { object id { const val browserFragment = 1; const val homeFragment = 2; const val tabs = 3 }; object dimen { const val browser_fragment_gesture_preview_offset = 1 } }
object NavGraphDirections { fun actionGlobalTabManagementFragment(page: Any): Any = page }
//// browser
package org.mozilla.fenix.browser
import android.graphics.PointF
class TabPreview : android.view.View(android.graphics.Rect(0, 0, 1080, 2400)) {
    var shows: String? = null
    fun loadDestinationPreview(t: mozilla.components.browser.state.state.TabSessionState) { shows = t.content.url }
}
interface SwipeGestureListener {
    fun onSwipeStarted(start: PointF, next: PointF): Boolean
    fun onSwipeUpdate(distanceX: Float, distanceY: Float)
    fun onSwipeFinished(velocityX: Float, velocityY: Float)
}
//// mode
package org.mozilla.fenix.browser.browsingmode
enum class BrowsingMode { Normal, Private }
//// components
package org.mozilla.fenix.components
import org.mozilla.fenix.browser.browsingmode.BrowsingMode
class Search(val isSearchActive: Boolean)
class State(val mode: BrowsingMode, val searchState: Search)
class AppStore(mode: BrowsingMode, searching: Boolean) { val state = State(mode, Search(searching)) }
//// toolbar
package org.mozilla.fenix.components.toolbar
enum class ToolbarPosition { TOP, BOTTOM }
//// ext
package org.mozilla.fenix.ext
import org.mozilla.fenix.R
val maxActiveTime = 1L
val android.view.Context.components get() = this.components
fun android.view.View.getRectWithScreenLocation() = at
fun androidx.navigation.NavController.nav(from: Int?, to: Any) {
    if (currentDestination?.id == from) { went += to; currentDestination = androidx.navigation.NavDestination(R.id.tabs) }
}
//// name
package org.mozilla.fenix.home.eubrowser
const val EUBROWSER_NEW_TAB = "eubrowser-new-tab"
//// page
package org.mozilla.fenix.tabstray.redux.state
enum class Page { NormalTabs, PrivateTabs }
//// test
import android.graphics.PointF
import android.graphics.Rect
import android.view.Context
import android.app.Activity
import android.view.View
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import org.mozilla.fenix.browser.TabPreview
import org.mozilla.fenix.components.toolbar.gestures.ToolbarHorizontalGesturesHandler
import androidx.navigation.NavController
import org.mozilla.fenix.R
import org.mozilla.fenix.browser.browsingmode.BrowsingMode
import org.mozilla.fenix.components.AppStore
import org.mozilla.fenix.components.toolbar.ToolbarPosition
import org.mozilla.fenix.components.toolbar.gestures.ToolbarVerticalGesturesHandler
import org.mozilla.fenix.home.eubrowser.EubrowserOneEmptyTab
import org.mozilla.fenix.home.eubrowser.EubrowserOneEmptyTab.T
import org.mozilla.fenix.tabstray.redux.state.Page

var n = 0
val TOP_BAR = Rect(0, 80, 1080, 250); val LOW_BAR = Rect(0, 2100, 1080, 2400)

/** One finger from (x, y), moved in ten steps by (dx, dy); what was opened. */
fun swipe(home: Boolean, at: ToolbarPosition, x: Int, y: Int, dx: Int, dy: Int,
          mode: BrowsingMode = BrowsingMode.Normal, searching: Boolean = false, laidOut: Boolean = true): List<Any> {
    val nav = NavController(if (home) R.id.homeFragment else R.id.browserFragment); val store = AppStore(mode, searching)
    val top = at == ToolbarPosition.TOP; val bar = if (top) TOP_BAR else LOW_BAR; val low = if (top) LOW_BAR else null
    val h = if (home) ToolbarVerticalGesturesHandler(store, View.SCREEN, null, at, nav,
                toolbarLayoutRect = { bar.takeIf { laidOut } }, navBarLayoutRect = { low.takeIf { laidOut } })
            else ToolbarVerticalGesturesHandler(store, View(bar), low?.let { View(it) }, at, nav)
    if (h.onSwipeStarted(PointF(x.toFloat(), y.toFloat()), PointF(x + dx / 10f, y + dy / 10f)))
        repeat(9) { h.onSwipeUpdate(-dx / 10f, -dy / 10f) }
    return nav.went
}
const val HOME = "about:home"
/** One finger sideways by dx from (x, y): the tab gone to, "made" or "made private" for an empty tab made, null for nothing. */
fun sideways(tabs: List<TabSessionState>, selected: String?, dx: Int, low: Boolean = false, x: Int = 890, y: Int = if (low) 2200 else 160,
             letGo: Boolean = true): String? {
    Context.low = low
    val state = BrowserState(tabs, selected); var to: String? = null; val before = tabs.map { it.id }; val preview = TabPreview()
    val content = View(Rect(0, 0, 1080, 2400)); val bar = if (low) LOW_BAR else TOP_BAR
    val h = ToolbarHorizontalGesturesHandler(Activity(), content, preview, { Rect(bar.left, bar.top, bar.right, bar.bottom) }, { null },
        BrowserStore(state), { to = it }, {}, {}, { to = if (it) "made private" else "made" })
    if (h.onSwipeStarted(PointF(x.toFloat(), y.toFloat()), PointF(x + dx / 10f, y + 2f))) {
        repeat(9) { h.onSwipeUpdate(-dx / 10f, 0f) }
        check("nothing is made or opened while the finger is down", to == null)
        if (letGo) h.onSwipeFinished(0f, 0f) else return preview.shows
    }
    check("the page stands straight again and every tab is where it was", content.translationX == 0f && state.tabs.map { it.id } == before)
    return to
}

/** The list of tabs as the rule keeps it: what Firefox does to the list, then the plan. */
class Tabs(vararg start: T) {
    var all = start.toList(); var front: String? = null; var n = 0
    fun did(change: (List<T>) -> List<T>) {
        val before = all.map { it.id }.toSet(); val pages = all.filter { !it.empty }
        all = change(all); val now = all.filter { !it.empty }.map { it.id }
        val p = EubrowserOneEmptyTab.plan(all, before, front)
        check("only empty tabs are ever taken away", p.drop.all { d -> all.first { it.id == d }.empty })
        p.select?.let { front = it }; all = all.filter { it.id !in p.drop }
        p.move.forEach { (t, last) -> val m = all.first { it.id == t }; all = (all - m).toMutableList().apply { add(indexOfFirst { it.id == last } + 1, m) } }
        check("every page stays, in its order", all.filter { !it.empty }.map { it.id } == now && pages.size >= 0)
        for (private in listOf(false, true)) {
            val list = all.filter { it.private == private }
            check("one empty tab at most, and the last", list.count { it.empty } <= 1 && (list.none { it.empty } || list.last().empty))
        }
        check("the tab in front is there", front == null || all.any { it.id == front })
    }
    fun plus(private: Boolean = false) { val t = T("e${n++}", private, true); front = t.id; did { it + t } }
    fun ids(private: Boolean = false) = all.filter { it.private == private }.joinToString("") { if (it.empty) "_" else it.id }
}
fun check(what: String, ok: Boolean) { n++; if (!ok) { System.err.println("FAILED: $what"); kotlin.system.exitProcess(1) } }

fun main() {
    val open = listOf<Any>(Page.NormalTabs)
    for (home in listOf(false, true)) {
        val on = if (home) "new tab" else "page"
        for (at in ToolbarPosition.values()) {
            check("$on, bar $at: up from the tab icon opens the tabs", swipe(home, at, 800, 2200, 10, -300) == open)
            check("$on, bar $at: private opens the private tabs", swipe(home, at, 800, 2200, 10, -300, BrowsingMode.Private) == listOf<Any>(Page.PrivateTabs))
            check("$on, bar $at: sideways does not", swipe(home, at, 800, 2200, -300, 10).isEmpty())
            check("$on, bar $at: down from the low bar does not", swipe(home, at, 800, 2120, 0, 200).isEmpty())
            check("$on, bar $at: from the middle does not", swipe(home, at, 800, 1200, 0, -300).isEmpty())
            check("$on, bar $at: Android's own swipe at the edge does not", swipe(home, at, 800, 2390, 0, -300).isEmpty())
            check("$on, bar $at: not while searching", swipe(home, at, 800, 2200, 0, -300, searching = true).isEmpty())
        }
        check("$on: down from an address bar at the top opens the tabs", swipe(home, ToolbarPosition.TOP, 900, 160, 0, 300) == open)
    }
    check("new tab: bars not laid out yet, nothing happens", swipe(true, ToolbarPosition.TOP, 800, 2200, 0, -300, laidOut = false).isEmpty())
    val t = listOf(TabSessionState("a", false), TabSessionState("p", true), TabSessionState("b", false), TabSessionState("q", true), TabSessionState("c", false))
    val e = t + TabSessionState("e", false, 0, HOME) + TabSessionState("x", true, 0, HOME)
    for (low in listOf(false, true)) for (x in listOf(890, 300)) {
        val at = "bar ${if (low) "low" else "top"}, from $x"
        check("$at: to the next page", sideways(t, "b", -500, low, x) == "c")
        check("$at: to the page before", sideways(t, "b", 500, low, x) == "a")
        check("$at: before the first, nothing", sideways(t, "a", 500, low, x) == null)
        check("$at: past the last page, an empty tab is made", sideways(t, "c", -500, low, x) == "made")
        check("$at: private past the last page, a private one", sideways(t, "q", -500, low, x) == "made private")
        check("$at: past the last page, the one there is", sideways(e, "c", -500, low, x) == "e" && sideways(e, "q", -500, low, x) == "x")
        check("$at: from the empty tab to the last page", sideways(e, "e", 500, low, x) == "c" && sideways(e, "x", 500, low, x) == "q")
        check("$at: from the empty tab on, nothing", sideways(e, "e", -500, low, x) == null && sideways(e, "x", -500, low, x) == null)
        check("$at: one empty tab alone, nothing", sideways(e.filter { it.id == "e" }, "e", 500, low, x) == null)
    }
    check("let go too early, nothing is made", sideways(t, "c", -200) == null)
    check("the new tab page is what comes in", sideways(t, "c", -500, letGo = false) == HOME)
    check("not from the middle of the page", sideways(t, "c", -500, y = 1200) == null)
    Context.keyboard = true; check("not while typing", sideways(t, "c", -500) == null); Context.keyboard = false
    Context.rtl = true; check("right to left: the other way round", sideways(t, "c", 500) == "made" && sideways(t, "c", -500) == "b"); Context.rtl = false

    // one empty tab, and the last
    fun page(id: String, private: Boolean = false) = T(id, private, false)
    val l = Tabs(page("a"), page("p", true), page("b"), page("c"))
    l.did { it }; check("pages only: nothing is made or moved", l.ids() == "abc" && l.ids(true) == "p")
    l.plus(); l.plus(); check("+ twice: one", l.ids() == "abc_" && l.ids(true) == "p")
    l.did { it + page("d") }; check("a link opened meanwhile goes before it", l.ids() == "abcd_")
    l.plus(true); l.plus(true); check("private has its own", l.ids(true) == "p_" && l.ids() == "abcd_")
    l.did { x -> val m = x.first { it.empty && !it.private }; listOf(m) + (x - m) }; check("dragged to the front, it goes back", l.ids() == "abcd_")
    l.did { x -> x.map { if (it.empty && !it.private) page("n") else it } }; check("a page opened in it stays where it stands", l.ids() == "abcdn")
    l.plus(); check("+ then makes a new one, last", l.ids() == "abcdn_")
    val kept = Tabs(T("e9", false, true)); kept.front = "e9"
    kept.did { listOf(page("a"), T("r", false, true), page("b")) + it }
    check("brought back at the start beside a fresh one: one, last, in front", kept.ids() == "ab_" && kept.front == "r")
    val many = Tabs(); many.did { listOf(T("1", false, true), page("a"), T("2", false, true), page("b"), T("3", true, true), T("4", true, true)) }
    check("several brought back: one each", many.ids() == "ab_" && many.ids(true) == "_")
    val luck = java.util.Random(60)
    repeat(3000) { k ->
        val r = Tabs()
        repeat(12) { i ->
            val private = luck.nextInt(3) == 0
            when (luck.nextInt(6)) {
                0 -> r.plus(private)
                1, 2 -> r.did { it + page("k${i}", private) }
                3 -> r.did { it.shuffled(luck) }
                4 -> r.did { x -> x.map { if (it.empty && it.private == private) T(it.id, it.private, false) else it } }
                5 -> r.did { x -> x + listOf(T("s$i", private, true), page("t$i", private), T("u$i", private, true)) }
            }
        }
    }
    // the new tab page belongs to the empty tab
    fun shown(fits: Boolean, home: Boolean, edits: Boolean = false, closed: Boolean = false) = EubrowserOneEmptyTab.shown(fits, home, edits, closed).name
    check("its own tab in front: as it is", shown(true, true) == "RIGHT")
    check("a page's tab in front: the empty tab, nothing typed over the page", shown(true, false) == "EMPTY_TAB" && shown(false, false) == "EMPTY_TAB" && shown(false, true) == "EMPTY_TAB")
    check("the address of a page is edited there: as it is", shown(true, false, edits = true) == "RIGHT")
    check("the empty tab was closed: the page", shown(true, false, closed = true) == "PAGE" && shown(false, false, closed = true) == "EMPTY_TAB")
    println("new tab swipe: $n checks passed")
}
