package com.eumeter.ui.panel

/**
 * BACK TO THE FRONT of a closed drawer tile (Jim, 2026-11-17: "for a
 * drawer with tons of options and a small icon, once you accidentally
 * scroll to something in the middle it's hard to even find the drawer's
 * summary page/front").
 *
 * The front is the summary page where the drawer has one, else its first
 * entry. Two ways back, by the size of the tile's face:
 *
 *  - a SMALL face has no room for a control, so a double tap on it — on
 *    whatever page it shows — returns it to the front. It opens nothing
 *    else there: history stays a double tap inside the OPEN drawer.
 *  - a LARGER face keeps the double tap of the page it shows (a metric's
 *    history, an app's page, a room's data) and wears a small "back to the
 *    front" icon while it is away from the front.
 *
 * Pure decisions only; the pager and the icon are in PanelCard.kt.
 */
object DrawerFront {
    /** The icon's touch target, whatever size it is drawn at. */
    const val ICON_TARGET_DP = 48f
    /** A face narrower or shorter than this is small: two rows of the home grid just clear it. */
    const val MIN_SIDE_DP = 72f
    /** …and so is one where the 48 dp target would take more than a fifth of the face. */
    const val MIN_AREA_DP2 = 5f * ICON_TARGET_DP * ICON_TARGET_DP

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

    /** Is the face ([widthDp] × [heightDp], the stack's lean already taken off) too small for the icon? */
    fun isSmall(widthDp: Float, heightDp: Float): Boolean =
        widthDp < MIN_SIDE_DP || heightDp < MIN_SIDE_DP || widthDp * heightDp < MIN_AREA_DP2

    /**
     * The double tap on a closed drawer whose face is [widthDp] × [heightDp],
     * showing [page]; [atFront] = it is on its front (the summary page, or
     * the first entry when it has none).
     */
    fun doubleTap(widthDp: Float, heightDp: Float, page: Page, atFront: Boolean): DoubleTap = when {
        isSmall(widthDp, heightDp) -> if (atFront) DoubleTap.NOTHING else DoubleTap.TO_FRONT
        page == Page.METRIC || page == Page.APP || page == Page.ROOM_DOOR -> DoubleTap.PAGE_OWN
        else -> DoubleTap.NOTHING
    }

    /** Does the tile wear the "back to the front" icon? Never while it is only looked at ([inert]: edit mode). */
    fun showsIcon(widthDp: Float, heightDp: Float, atFront: Boolean, inert: Boolean, pageCount: Int): Boolean =
        !inert && !atFront && pageCount > 1 && !isSmall(widthDp, heightDp)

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
