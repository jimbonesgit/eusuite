package com.eumeter.ui.model

import org.json.JSONObject

/**
 * The home surface's display rules — ONE definition, both platforms.
 *
 * Every rule here was previously re-derived independently in :app and
 * :desktop, and the copies had drifted: desktop filtered resets out before
 * taking the latest entry (so a cleared period redisplayed its stale
 * pre-reset value as if live), dropped spacers entirely (so deliberate
 * layout gaps collapsed), never checked isArchived when building the grid
 * (so archived panels reappeared), and derived pages from raw distinct
 * gridPage values across every surface (so pages appeared that exist on no
 * device). Those are not desktop quirks to fix locally — they are what
 * happens when the rules live in two places. They live here now.
 */

// ── Resets ──────────────────────────────────────────────────────────────────

/**
 * The entry to DISPLAY for a metric, or null when there is nothing to show.
 *
 * [latest] must be the genuine most-recent entry, resets included. A reset
 * entry means the period boundary cleared this metric: it IS the current
 * state, so it cannot be skipped over, but it is not a value to display —
 * so the panel shows empty. Filtering resets out before choosing the latest
 * (rather than after) resurrects the last pre-reset value and is the single
 * most visible way a cleared metric lies about itself.
 */
fun liveEntry(latest: PanelEntry?): PanelEntry? = latest?.takeIf { !it.isReset }

/** The genuine latest entry for [metricId] — resets included, for callers
 *  that need current STATE rather than a displayable value. */
fun PanelWithContent.latestEntryOf(metricId: Long): PanelEntry? = latestEntries[metricId]

/** The displayable entry for [metricId] — null when reset or never logged. */
fun PanelWithContent.liveEntryOf(metricId: Long): PanelEntry? = liveEntry(latestEntries[metricId])

/**
 * System entries are machine-written bookkeeping, not things the user did.
 * History views hide them by default (with an explicit "show system entries"
 * toggle); value resolution still honours them.
 */
val PanelEntry.isSystemEntry: Boolean get() = isReset || isSummary

/** User-authored entries, newest last — the real edit history of a metric. */
fun List<PanelEntry>.userVersions(): List<PanelEntry> =
    filter { !it.isSystemEntry }.sortedBy { it.timestamp }

// ── Panel classification ────────────────────────────────────────────────────

// Read-only, shared and cached: these properties are read per panel per
// frame by the grid, and each parse was a fresh JSONObject.
private fun PanelBox.cfg(): JSONObject = ConfigCache.parse(displayConfig)

/** Decorative spacer — holds no data and is deliberately metric-less.
 *  Spacers are RENDERED (as coloured blocks), never dropped: they are the
 *  user's layout, and removing them silently reflows the whole grid. */
val PanelBox.isSpacer: Boolean get() = cfg().optBoolean("spacer", false)

/** Spacer fill colour (CSS hex), when the user picked one. */
val PanelBox.spacerColorHex: String? get() = cfg().optString("spacerColor", "").takeIf { it.isNotBlank() }

/** Room id this panel is a door to, or null. Doors are deliberately
 *  metric-less and MUST stay clickable — they are how rooms are entered. */
val PanelBox.doorRoomId: Long? get() = cfg().optLong("roomDoorFor", -1L).takeIf { it > 0 }

/** Drawer uid this panel is a door to, or null. A cabinet's door is the
 *  vault door on its record's home; a drawer's door sits on its parent's
 *  surface. Like room doors: metric-less, and how drawers are entered. */
val PanelBox.doorDrawerUid: String? get() = cfg().optString("drawerDoorFor", "").takeIf { it.isNotBlank() }

/** Panels that hold no data by design and so must never be culled as empty. */
val PanelBox.isStructural: Boolean get() = isSpacer || doorRoomId != null || doorDrawerUid != null

// ── Grid composition ────────────────────────────────────────────────────────

/**
 * Top-level panels belonging to one surface: the main home grid
 * ([roomId] null) or one room's interior. A room's panels never bleed onto
 * the home surface, and vice versa.
 *
 * Archived metrics take their panel with them: a panel whose every metric is
 * archived is not on the home screen. This is the archive ⇔ no-home-panel
 * invariant, and it holds identically on both platforms.
 */
fun List<PanelWithContent>.onSurface(roomId: Long?, drawerUid: String? = null): List<PanelWithContent> =
    filter {
        it.panel.parentPanelId == null && it.panel.roomId == roomId &&
            it.panel.drawerUid == drawerUid && it.isVisible()
    }

/** Whether this panel should appear at all. */
fun PanelWithContent.isVisible(): Boolean = when {
    panel.isStructural -> true
    metrics.isNotEmpty() -> metrics.any { !it.isArchived }
    // A container earns its place through its children.
    childPanels.isNotEmpty() -> childPanels.any { it.isVisible() }
    else -> false
}

/** Live (non-archived) metrics of this panel, in order. */
fun PanelWithContent.liveMetrics(): List<PanelMetric> = metrics.filter { !it.isArchived }

/**
 * Distinct sorted pages of the given top-level panel list — ALWAYS including
 * page 0, so the home is never page-less, and never inventing a page from a
 * panel that belongs to another surface.
 */
fun pagesOf(panels: List<PanelWithContent>): List<Int> =
    (panels.map { it.panel.gridPage } + 0).distinct().sorted()

/**
 * The page beside [current], [direction] -1 or +1: the next one THAT EXISTS, and a new one only past the last (or
 * before the first). Page numbers have gaps (an emptied page leaves one), so current + 1 is not the next page: on
 * the computer it made a new page between two (Jim, 2027-01-01).
 */
fun neighbourPage(pages: List<Int>, current: Int, direction: Int): Int =
    if (direction > 0) pages.filter { it > current }.minOrNull() ?: (maxOf(pages.maxOrNull() ?: current, current) + 1)
    else pages.filter { it < current }.maxOrNull() ?: (minOf(pages.minOrNull() ?: current, current) - 1)

/** The panels on one page of a surface. */
fun List<PanelWithContent>.onPage(page: Int): List<PanelWithContent> =
    filter { it.panel.gridPage == page }

/**
 * The page to actually show, given a remembered [preferred] page.
 *
 * Keeps the user where they were whenever that page still exists — returning
 * to the home screen is not a reason to jump to page one — and otherwise
 * falls back to the nearest surviving page rather than the lowest-numbered
 * one, so emptying a page doesn't fling the view across the grid.
 */
fun resolvePage(pages: List<Int>, preferred: Int): Int = when {
    pages.isEmpty() -> 0
    preferred in pages -> preferred
    else -> pages.minByOrNull { kotlin.math.abs(it - preferred) } ?: 0
}
