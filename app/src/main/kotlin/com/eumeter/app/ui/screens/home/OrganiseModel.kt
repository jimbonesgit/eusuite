package com.eumeter.app.ui.screens.home

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.ui.toPanelMetric
import org.json.JSONObject

/**
 * ORGANISE (Jim, 2026-10-31): one layer — the surface you are on and the
 * drawers on it — seen whole, so a new arrival bringing an old home
 * screen's order can try arrangements without losing track: every thing
 * on the layer, where it is (loose on the surface, in which drawer), what
 * is there twice, and what is nowhere — apps not on the layer yet and, on
 * the main home, archived things. Rooms and cabinets beyond this layer
 * are left out on purpose ("very complicated so not worth").
 *
 * Every kind of panel takes part, not only apps ("apps are one type of
 * panel with some particularities"): notes, trackers, widgets, doors and
 * the drawers themselves. An app is ONE item however many panels show it
 * (each app panel has its own widget row, so they group by package).
 */
enum class OrgKind { APP, METRIC, NOTE, WIDGET, DRAWER, CABINET_DOOR, ROOM_DOOR }

/** One place an item stands on this layer. [metricId] null = the item IS
 *  the panel (a drawer or a door); [holderId] is then its parent drawer,
 *  or -1 on the surface itself. */
data class OrgPlace(val holderId: Long, val metricId: Long?, val loose: Boolean, val holderName: String)

data class OrgItem(
    val key: String,
    val name: String,
    val kind: OrgKind,
    val places: List<OrgPlace>,
    /** An app: its package (to make a panel for it when it is nowhere). */
    val pkg: String? = null,
    /** Not on this layer but on a panel elsewhere in this record: its row,
     *  so putting it here shows the same thing (never a copy). */
    val rowId: Long? = null,
    /** The other surfaces it lives on — home, a cabinet, a room (named only). */
    val elsewhere: List<String> = emptyList(),
    /** A drawer or door item: its own panel. */
    val panelId: Long? = null,
)

sealed interface OrgTarget {
    data object Loose : OrgTarget
    data class Drawer(val id: Long) : OrgTarget
    data class NewDrawer(val name: String) : OrgTarget
}

/** Where a thing lives outside this layer, and one of its rows there. */
data class OrgAway(val where: List<String>, val sample: Metric)

/** Nowhere in the whole record — not here, not elsewhere. */
val OrgItem.nowhere: Boolean get() = places.isEmpty() && elsewhere.isEmpty()

fun orgKeyOf(m: Metric): String = appPackageOf(m)?.let { "a:$it" } ?: "m:${m.id}"

/** A drawer on the layer; [page] is the home page its top-level drawer sits on. */
data class OrgDrawer(val id: Long, val name: String, val depth: Int, val page: Int = 0)

fun drawerNameOf(pwm: PanelWithMetrics): String =
    runCatching { JSONObject(pwm.panel.displayConfig.ifBlank { "{}" }).optString("panelName", "") }.getOrDefault("")
        .ifBlank { com.eumeter.ui.util.groupLabel(pwm.metrics.map { it.toPanelMetric() }) ?: "Drawer" }

fun isDrawerLike(pwm: PanelWithMetrics): Boolean =
    pwm.metrics.size > 1 || pwm.childPanels.isNotEmpty() ||
        com.eumeter.ui.model.DrawerPanel.isDrawer(pwm.panel.displayConfig)

/** A door's kind — cabinet or room; the two are distinct everywhere. Null for anything else. */
private fun doorKindOf(pwm: PanelWithMetrics): OrgKind? = if (pwm.metrics.isNotEmpty()) null else runCatching {
    JSONObject(pwm.panel.displayConfig.ifBlank { "{}" }).let { o ->
        when {
            o.optLong("roomDoorFor", -1L) > 0 -> OrgKind.ROOM_DOOR
            o.optString("drawerDoorFor", "").isNotBlank() -> OrgKind.CABINET_DOOR
            else -> null
        }
    }
}.getOrNull()

private fun spacerOf(pwm: PanelWithMetrics): Boolean = pwm.metrics.isEmpty() && runCatching {
    JSONObject(pwm.panel.displayConfig.ifBlank { "{}" }).optBoolean("spacer", false)
}.getOrDefault(false)

private fun appPackageOf(m: Metric): String? =
    if (m.inputType != Metric.InputType.WIDGET) null
    else com.eumeter.ui.widget.WidgetSpec.parse(m.config)
        ?.takeIf { it.kind == com.eumeter.ui.widget.WidgetKind.APP && it.packageName.isNotBlank() }?.packageName

private fun kindOf(m: Metric): OrgKind = when {
    appPackageOf(m) != null -> OrgKind.APP
    m.inputType == Metric.InputType.WIDGET -> OrgKind.WIDGET
    m.inputType.isNoteLike -> OrgKind.NOTE
    else -> OrgKind.METRIC
}

/** The drawers on this layer, in reading order, nested ones after their parent. */
fun orgDrawers(panels: List<PanelWithMetrics>): List<OrgDrawer> = buildList {
    fun walk(p: PanelWithMetrics, depth: Int, page: Int) {
        if (!isDrawerLike(p)) return
        add(OrgDrawer(p.panel.id, drawerNameOf(p), depth, page))
        p.childPanels.sortedBy { it.panel.positionInParent }.forEach { walk(it, depth + 1, page) }
    }
    panels.filter { it.panel.parentPanelId == null }
        .sortedWith(compareBy({ it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
        .forEach { walk(it, 0, it.panel.gridPage) }
}

fun buildOrgItems(
    panels: List<PanelWithMetrics>,
    apps: List<com.eumeter.app.ui.widgets.LaunchableApp>,
    elsewhere: Map<String, OrgAway>,
    doorName: (PanelWithMetrics) -> String,
): List<OrgItem> {
    data class Acc(val name: String, val kind: OrgKind, val pkg: String?, val places: MutableList<OrgPlace>)
    val acc = LinkedHashMap<String, Acc>()
    val panelItems = mutableListOf<OrgItem>()
    fun place(key: String, name: String, kind: OrgKind, pkg: String?, p: OrgPlace) {
        acc.getOrPut(key) { Acc(name, kind, pkg, mutableListOf()) }.places += p
    }
    fun walk(p: PanelWithMetrics, parent: PanelWithMetrics?) {
        if (spacerOf(p)) return
        val parentPlace = OrgPlace(parent?.panel?.id ?: -1L, null, parent == null, parent?.let { drawerNameOf(it) } ?: "")
        when {
            doorKindOf(p) != null -> panelItems += OrgItem("p:${p.panel.id}", doorName(p), doorKindOf(p)!!, listOf(parentPlace), panelId = p.panel.id)
            isDrawerLike(p) -> {
                val name = drawerNameOf(p)
                panelItems += OrgItem("p:${p.panel.id}", name, OrgKind.DRAWER, listOf(parentPlace), panelId = p.panel.id)
                p.metrics.forEach { m ->
                    if (m.isArchived) return@forEach
                    place(orgKeyOf(m), m.name, kindOf(m), appPackageOf(m), OrgPlace(p.panel.id, m.id, false, name))
                }
                p.childPanels.forEach { walk(it, p) }
            }
            p.metrics.size == 1 -> {
                val m = p.metrics[0]
                if (!m.isArchived) place(orgKeyOf(m), m.name, kindOf(m), appPackageOf(m), OrgPlace(p.panel.id, m.id, true, ""))
            }
        }
    }
    // READING ORDER (never alphabetical navigation): page, row, column.
    panels.filter { it.panel.parentPanelId == null }
        .sortedWith(compareBy({ it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
        .forEach { walk(it, null) }
    val out = acc.map { (k, a) -> OrgItem(k, a.name, a.kind, a.places, pkg = a.pkg, elsewhere = elsewhere[k]?.where.orEmpty()) }.toMutableList()
    out += panelItems
    // NOT HERE, after: things living elsewhere in the record (in the order
    // found there), then installed apps on no panel at all, A–Z — the app
    // drawer's own order. ARCHIVED things are never offered (Jim,
    // 2026-10-31): the archive is its own place.
    val here = acc.keys
    elsewhere.forEach { (k, away) ->
        if (k in here) return@forEach
        val m = away.sample
        val pkg = appPackageOf(m)
        out += OrgItem(k, m.name, kindOf(m), emptyList(), pkg = pkg, rowId = if (pkg == null) m.id else null, elsewhere = away.where)
    }
    apps.sortedBy { it.label.lowercase() }.forEach { app ->
        val k = "a:${app.packageName}"
        if (k !in here && k !in elsewhere) out += OrgItem(k, app.label, OrgKind.APP, emptyList(), pkg = app.packageName)
    }
    return out
}
