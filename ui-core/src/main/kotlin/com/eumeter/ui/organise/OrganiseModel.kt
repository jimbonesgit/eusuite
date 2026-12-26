package com.eumeter.ui.organise

import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.util.label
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
 * (each app panel has its own widget row, so they group by app).
 *
 * SHARED BY THE PHONE AND THE DESKTOP (FAMILY_UI §13, 2026-11-20): the
 * model and the sheet (OrganiseSheet) live here, over ui-core's panel
 * models; each app writes the moves through its own store (the phone's
 * HomeViewModel.organise*, the desktop's OrganiseOps). What an "app" is
 * differs by device and is passed in: the phone's is an APP widget's
 * package ([orgPackageOf]), the desktop's its program ([orgProgramOf]).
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
    /** An app: its package on the phone, its program on the desktop (to make a panel for it when it is nowhere). */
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
data class OrgAway(val where: List<String>, val sample: PanelMetric)

/** An app the device can launch: its key ([OrgItem.pkg]) and its name. */
data class OrgApp(val key: String, val label: String)

/** Nowhere in the whole record — not here, not elsewhere. */
val OrgItem.nowhere: Boolean get() = places.isEmpty() && elsewhere.isEmpty()

/** The phone's app: an APP widget's package; a family app's own, when the tile was made on a computer. */
fun orgPackageOf(m: PanelMetric): String? = appSpecOf(m)?.let { s -> s.packageName.ifBlank { s.familyOn(true)?.androidPackage.orEmpty() } }?.takeIf { it.isNotBlank() }

/** The desktop's app: an APP widget's program (its Exec line); a family app's own, when the tile was made on a phone. */
fun orgProgramOf(m: PanelMetric): String? = appSpecOf(m)?.let { s -> s.desktopTarget.ifBlank { s.familyOn(false)?.program.orEmpty() } }?.takeIf { it.isNotBlank() }

/**
 * One app, one row: a family app is the same app however a tile names it (its program wherever it is laid, with or
 * without the menu's %u). A command that says more than the program (a page to open) stays a thing of its own.
 */
private fun appKey(target: String): String {
    val family = com.eumeter.common.EuApps.forTarget(target) ?: return "a:$target"
    val more = target.trim().substringAfter(' ', "").split(' ').any { it.isNotBlank() && !Regex("%[a-zA-Z]").matches(it) }
    return if (more) "a:$target" else "a:eu/${family.name}"
}

/** An app as its tile calls it (a family app nobody named: its own name); anything else by its row's name. */
private fun nameOf(m: PanelMetric, appOf: (PanelMetric) -> String?): String = if (appOf(m) != null) m.label() else m.name

private fun appSpecOf(m: PanelMetric): com.eumeter.ui.widget.WidgetSpec? =
    if (m.inputType != PanelInputType.WIDGET) null
    else com.eumeter.ui.widget.WidgetSpec.parse(m.config)?.takeIf { it.kind == com.eumeter.ui.widget.WidgetKind.APP }

fun orgKeyOf(m: PanelMetric, appOf: (PanelMetric) -> String? = ::orgPackageOf): String =
    appOf(m)?.let(::appKey) ?: "m:${m.id}"

/** A drawer on the layer; [page] is the home page its top-level drawer sits on. */
data class OrgDrawer(val id: Long, val name: String, val depth: Int, val page: Int = 0)

fun drawerNameOf(displayConfig: String, metrics: List<PanelMetric>): String =
    runCatching { JSONObject(displayConfig.ifBlank { "{}" }).optString("panelName", "") }.getOrDefault("")
        .ifBlank { com.eumeter.ui.util.groupLabel(metrics) ?: "Drawer" }

fun drawerNameOf(pwm: PanelWithContent): String = drawerNameOf(pwm.panel.displayConfig, pwm.metrics)

fun isDrawerLike(metricCount: Int, hasChildren: Boolean, displayConfig: String): Boolean =
    metricCount > 1 || hasChildren || com.eumeter.ui.model.DrawerPanel.isDrawer(displayConfig)

fun isDrawerLike(pwm: PanelWithContent): Boolean =
    isDrawerLike(pwm.metrics.size, pwm.childPanels.isNotEmpty(), pwm.panel.displayConfig)

/** A door's kind — cabinet or room; the two are distinct everywhere. Null for anything else. */
private fun doorKindOf(pwm: PanelWithContent): OrgKind? = if (pwm.metrics.isNotEmpty()) null else runCatching {
    JSONObject(pwm.panel.displayConfig.ifBlank { "{}" }).let { o ->
        when {
            o.optLong("roomDoorFor", -1L) > 0 -> OrgKind.ROOM_DOOR
            o.optString("drawerDoorFor", "").isNotBlank() -> OrgKind.CABINET_DOOR
            else -> null
        }
    }
}.getOrNull()

private fun spacerOf(pwm: PanelWithContent): Boolean = pwm.metrics.isEmpty() && runCatching {
    JSONObject(pwm.panel.displayConfig.ifBlank { "{}" }).optBoolean("spacer", false)
}.getOrDefault(false)

private fun kindOf(m: PanelMetric, appOf: (PanelMetric) -> String?): OrgKind = when {
    appOf(m) != null -> OrgKind.APP
    m.inputType == PanelInputType.WIDGET -> OrgKind.WIDGET
    m.inputType.isNoteLike -> OrgKind.NOTE
    else -> OrgKind.METRIC
}

/** The drawers on this layer, in reading order, nested ones after their parent. */
fun orgDrawers(panels: List<PanelWithContent>): List<OrgDrawer> = buildList {
    fun walk(p: PanelWithContent, depth: Int, page: Int) {
        if (!isDrawerLike(p)) return
        add(OrgDrawer(p.panel.id, drawerNameOf(p), depth, page))
        p.childPanels.sortedBy { it.panel.positionInParent }.forEach { walk(it, depth + 1, page) }
    }
    panels.filter { it.panel.parentPanelId == null }
        .sortedWith(compareBy({ it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
        .forEach { walk(it, 0, it.panel.gridPage) }
}

/**
 * One top-level panel on ANOTHER surface of the record, for [orgElsewhere]:
 * the surface's name, and whether it is this same record (another room's
 * things are only named, and only its apps count).
 */
class OrgOtherPanel(val surfaceName: String, val top: PanelWithContent, val sameRecord: Boolean)

/**
 * WHERE ELSE each thing lives, outside this layer (Jim, 2026-10-31:
 * "still telling me things live nowhere else that do have homes
 * elsewhere"): item key → the names of the other surfaces holding it,
 * in the order [others] come (each app's own reading order).
 */
fun orgElsewhere(others: List<OrgOtherPanel>, appOf: (PanelMetric) -> String? = ::orgPackageOf): Map<String, OrgAway> {
    val out = LinkedHashMap<String, Pair<LinkedHashSet<String>, PanelMetric>>()
    fun metricsOf(p: PanelWithContent): List<PanelMetric> = p.metrics + p.childPanels.flatMap { metricsOf(it) }
    others.forEach { o ->
        metricsOf(o.top).forEach { m ->
            if (m.isArchived) return@forEach
            val key = orgKeyOf(m, appOf)
            // ROOM SEPARATION: another record's things are only named (an app
            // there is still the same app); never offered onto this layer.
            if (!o.sameRecord && !key.startsWith("a:")) return@forEach
            out.getOrPut(key) { LinkedHashSet<String>() to m }.first += o.surfaceName
        }
    }
    return out.mapValues { (_, v) -> OrgAway(v.first.toList(), v.second) }
}

fun buildOrgItems(
    panels: List<PanelWithContent>,
    apps: List<OrgApp>,
    elsewhere: Map<String, OrgAway>,
    appOf: (PanelMetric) -> String? = ::orgPackageOf,
    doorName: (PanelWithContent) -> String,
): List<OrgItem> {
    data class Acc(val name: String, val kind: OrgKind, val pkg: String?, val places: MutableList<OrgPlace>)
    val acc = LinkedHashMap<String, Acc>()
    val panelItems = mutableListOf<OrgItem>()
    fun place(key: String, name: String, kind: OrgKind, pkg: String?, p: OrgPlace) {
        acc.getOrPut(key) { Acc(name, kind, pkg, mutableListOf()) }.places += p
    }
    fun walk(p: PanelWithContent, parent: PanelWithContent?) {
        if (spacerOf(p)) return
        val parentPlace = OrgPlace(parent?.panel?.id ?: -1L, null, parent == null, parent?.let { drawerNameOf(it) } ?: "")
        when {
            doorKindOf(p) != null -> panelItems += OrgItem("p:${p.panel.id}", doorName(p), doorKindOf(p)!!, listOf(parentPlace), panelId = p.panel.id)
            isDrawerLike(p) -> {
                val name = drawerNameOf(p)
                panelItems += OrgItem("p:${p.panel.id}", name, OrgKind.DRAWER, listOf(parentPlace), panelId = p.panel.id)
                p.metrics.forEach { m ->
                    if (m.isArchived) return@forEach
                    place(orgKeyOf(m, appOf), nameOf(m, appOf), kindOf(m, appOf), appOf(m), OrgPlace(p.panel.id, m.id, false, name))
                }
                p.childPanels.forEach { walk(it, p) }
            }
            p.metrics.size == 1 -> {
                val m = p.metrics[0]
                if (!m.isArchived) place(orgKeyOf(m, appOf), nameOf(m, appOf), kindOf(m, appOf), appOf(m), OrgPlace(p.panel.id, m.id, true, ""))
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
        val pkg = appOf(m)
        out += OrgItem(k, nameOf(m, appOf), kindOf(m, appOf), emptyList(), pkg = pkg, rowId = if (pkg == null) m.id else null, elsewhere = away.where)
    }
    apps.sortedBy { it.label.lowercase() }.forEach { app ->
        val k = appKey(app.key)
        if (k !in here && k !in elsewhere) out += OrgItem(k, app.label, OrgKind.APP, emptyList(), pkg = app.key)
    }
    return out
}
