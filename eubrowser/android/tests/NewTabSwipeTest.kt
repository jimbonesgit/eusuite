// eubrowser: the swipe that opens the tabs, on a page and on a new tab: Firefox's own ToolbarVerticalGesturesHandler
// with the layer's edits. Run by new_tab_swipe_test.sh, which compiles the REAL handler against the stand-ins below
// (split at each "//// "). That the new tab page hands its touches to it, only a phone can show.
//// graphics
package android.graphics
class Point(val x: Int, val y: Int)
class PointF(val x: Float, val y: Float)
class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun height() = bottom - top
    fun has(p: Point) = p.x in left until right && p.y in top until bottom
}
//// view
package android.view
class Context
class View(val at: android.graphics.Rect) {
    val context = Context(); val height get() = at.height(); val rootView get() = SCREEN
    fun getLocationOnScreen(a: IntArray) { a[0] = at.left; a[1] = at.top }
    companion object { val SCREEN = View(android.graphics.Rect(0, 0, 1080, 2400)) }
}
class ViewConfiguration { val scaledTouchSlop = 21; companion object { fun get(c: Context) = ViewConfiguration() } }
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
object Events { object toolbarTabstraySwipe { fun record(e: Any) {} } }
//// fenix
package org.mozilla.fenix
object R { object id { const val browserFragment = 1; const val homeFragment = 2; const val tabs = 3 } }
object NavGraphDirections { fun actionGlobalTabManagementFragment(page: Any): Any = page }
//// browser
package org.mozilla.fenix.browser
import android.graphics.PointF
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
fun android.view.View.getRectWithScreenLocation() = at
fun androidx.navigation.NavController.nav(from: Int?, to: Any) {
    if (currentDestination?.id == from) { went += to; currentDestination = androidx.navigation.NavDestination(R.id.tabs) }
}
//// page
package org.mozilla.fenix.tabstray.redux.state
enum class Page { NormalTabs, PrivateTabs }
//// test
import android.graphics.PointF
import android.graphics.Rect
import android.view.View
import androidx.navigation.NavController
import org.mozilla.fenix.R
import org.mozilla.fenix.browser.browsingmode.BrowsingMode
import org.mozilla.fenix.components.AppStore
import org.mozilla.fenix.components.toolbar.ToolbarPosition
import org.mozilla.fenix.components.toolbar.gestures.ToolbarVerticalGesturesHandler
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
    println("new tab swipe: $n checks passed")
}
