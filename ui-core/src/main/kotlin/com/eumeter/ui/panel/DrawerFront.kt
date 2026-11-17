package com.eumeter.ui.panel

/**
 * BACK TO THE FRONT of a closed drawer tile (Jim, 2026-11-17: "for a
 * drawer with tons of options and a small icon, once you accidentally
 * scroll to something in the middle it's hard to even find the drawer's
 * summary page/front").
 *
 * The front is the summary page where the drawer has one, else its first
 * entry. Two ways back, by the tile's SPAN on the home grid — the unit a
 * person sees when resizing a tile (one of the grid's eight columns, one of
 * its rows: `gridColSpan` × `gridRowSpan`, the "1×1" a new tile starts at).
 * Jim, 2026-11-17: "if any dimension is 1 do it; if each dimension is at
 * least 2 it's fine."
 *
 *  - a SMALL tile (one column wide or one row high: 1×1, 4×1, 1×3) has no
 *    room for a control, so a double tap on it — on whatever page it shows
 *    — returns it to the front. It opens nothing else there: history stays
 *    a double tap inside the OPEN drawer.
 *  - a LARGER tile (2×2 and up) keeps the double tap of the page it shows
 *    (a metric's history, an app's page, a room's data) and wears a small
 *    "back to the front" icon while it is away from the front.
 *
 * A safety floor under the span rule: on a screen so narrow that even a
 * 2×2 face cannot hold the icon's touch target and leave some face beside
 * it ([MIN_SIDE_DP]), the tile counts as small whatever its span.
 *
 * Pure decisions only; the pager and the icon are in PanelCard.kt.
 */
object DrawerFront {
    /** The icon's touch target, whatever size it is drawn at. */
    const val ICON_TARGET_DP = 48f
    /** A tile this many columns wide AND this many rows high is large. */
    const val MIN_SPAN = 2
    /** The floor: a face narrower or shorter than the target and 8 dp beside it is small whatever its span. */
    const val MIN_SIDE_DP = ICON_TARGET_DP + 8f

    /** What a page of the closed drawer is. */
    enum class Page { FRONT, METRIC, APP, ROOM_DOOR, DRAWER_DOOR, CHILD_DRAWER }

    /** What a double tap on the closed drawer does. */
    enum class DoubleTap {
        /** Slide back to the front. */
        TO_FRONT,
        /** What the page showing does with a double tap by itself (history, an app's page, a room's data). */
        PAGE_OWN,
        /** Nothing. */
        NOTHING,
    }

    /**
     * Is the tile small? [colSpan] × [rowSpan] is its span in home-grid
     * cells; [widthDp] × [heightDp] its face as drawn (the stack's lean
     * already taken off), for the floor only.
     */
    fun isSmall(colSpan: Int, rowSpan: Int, widthDp: Float, heightDp: Float): Boolean =
        colSpan < MIN_SPAN || rowSpan < MIN_SPAN || widthDp < MIN_SIDE_DP || heightDp < MIN_SIDE_DP

    /**
     * The double tap on a closed drawer tile of [colSpan] × [rowSpan] cells
     * whose face is [widthDp] × [heightDp], showing [page]; [atFront] = it is
     * on its front (the summary page, or the first entry when it has none).
     */
    fun doubleTap(colSpan: Int, rowSpan: Int, widthDp: Float, heightDp: Float, page: Page, atFront: Boolean): DoubleTap = when {
        isSmall(colSpan, rowSpan, widthDp, heightDp) -> if (atFront) DoubleTap.NOTHING else DoubleTap.TO_FRONT
        page == Page.METRIC || page == Page.APP || page == Page.ROOM_DOOR -> DoubleTap.PAGE_OWN
        else -> DoubleTap.NOTHING
    }

    /** Does the tile wear the "back to the front" icon? Never while it is only looked at ([inert]: edit mode). */
    fun showsIcon(colSpan: Int, rowSpan: Int, widthDp: Float, heightDp: Float, atFront: Boolean, inert: Boolean, pageCount: Int): Boolean =
        !inert && !atFront && pageCount > 1 && !isSmall(colSpan, rowSpan, widthDp, heightDp)

    /**
     * The pager is a carousel that wraps: page p shows item p mod [pageCount],
     * and item 0 is the front. The nearest front to [currentPage] — back
     * when both ways are as far.
     */
    fun frontPage(currentPage: Int, pageCount: Int): Int {
        if (pageCount <= 0) return currentPage
        val off = Math.floorMod(currentPage, pageCount)
        return if (off * 2 <= pageCount) currentPage - off else currentPage + (pageCount - off)
    }
}

/**
 * Set inside a closed drawer tile whose double tap goes back to the front:
 * the pages that would do something else with a double tap (or nothing) do
 * this instead. Null everywhere else — in the open drawer too.
 */
val LocalDrawerToFront = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }
