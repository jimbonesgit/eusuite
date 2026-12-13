package com.eumeter.app.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.data.local.dao.DrawerDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.ui.label
import com.eumeter.app.ui.toPanelBox
import com.eumeter.ui.model.doorDrawerUid
import com.eumeter.ui.model.doorRoomId
import com.eumeter.ui.model.isSpacer
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.first

/**
 * THE CHOOSER IS THE HOME. Both widget set-up screens list what can be
 * shown the way the home holds it — Home first, then each room, then each
 * cabinet, each in grid order, page by page — with a find field over the
 * lot (Jim, 2026-09-30: never alphabetical by default). The order itself
 * is [chooserSections]; this is the screen around it.
 */

/** Everything the chooser lists, read once. */
internal class ChooserData(
    val panels: List<ChooserPanel>,
    val rooms: List<ChooserRoom>,
    val drawers: List<ChooserDrawer>,
    val metrics: List<ChooserMetric>,
)

internal suspend fun loadChooserData(
    panelRepository: PanelRepository,
    roomDao: RoomDao,
    drawerDao: DrawerDao,
    metricRepository: MetricRepository,
    entryDao: MetricEntryDao,
    mode: ChooserMode,
): ChooserData {
    val metrics = metricRepository.observeActive().first()
    // When each was last used (never the clock's reset or summary rows) — what orders the ones on no panel.
    val lastUsed: Map<Long, Long> = if (mode != ChooserMode.METRIC) emptyMap() else
        runCatching { metrics.map { it.id }.chunked(400).flatMap { entryDao.getLastUsedForMetrics(it) } }.getOrDefault(emptyList())
            .associate { it.metricId to it.at }
    fun Metric.chooser() = ChooserMetric(
        id = id, name = label(), type = inputType,
        lastUsedAt = lastUsed[id], createdAt = createdAt,
        filedIn = Filing.drawerUidOf(config),
    )
    val panels = panelRepository.observePanelsWithMetrics().first().map { pwm ->
        val box = pwm.panel.toPanelBox()
        ChooserPanel(
            id = pwm.panel.id,
            name = panelDisplayName(pwm),
            page = pwm.panel.gridPage, row = pwm.panel.gridRow, col = pwm.panel.gridCol,
            roomId = pwm.panel.roomId, drawerUid = pwm.panel.drawerUid,
            metrics = flattenWidgetMetrics(pwm).map { (_, m) -> m.chooser() },
            isSpacer = box.isSpacer, doorRoomId = box.doorRoomId, doorDrawerUid = box.doorDrawerUid,
        )
    }
    val rooms = roomDao.observeRooms().first().map { ChooserRoom(it.id, it.uid, it.name, it.parentRoomUid) }
    val drawers = drawerDao.observeLive().first().map { ChooserDrawer(it.uid, it.name, it.parentUid, it.roomUid) }
    return ChooserData(panels, rooms, drawers, metrics.map { it.chooser() })
}

@Composable
internal fun WidgetChooserScreen(
    title: String,
    blurb: String,
    mode: ChooserMode,
    load: suspend () -> ChooserData,
    onPick: (Long) -> Unit,
) {
    var sections by remember { mutableStateOf<List<ChooserSection>?>(null) }
    LaunchedEffect(Unit) {
        val d = runCatching { load() }.getOrNull()
        sections = if (d == null) emptyList() else chooserSections(mode, d.panels, d.rooms, d.drawers, d.metrics)
    }
    var query by rememberSaveable { mutableStateOf("") }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            FoldSearchField(query, { query = it }, placeholder = "Find")
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            val all = sections
            when {
                all == null -> Unit
                all.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (mode == ChooserMode.PANEL) "No tiles yet — create one in eumeter first."
                        else "No metrics yet — create one in eumeter first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // THE FAMILY'S FOLDED CHOOSER (FoldedGroups): one group per
                // place, Home open to start, the rest as the order says; a
                // search opens whatever it matches.
                else -> {
                    val groups = remember(all, query) { chooserFoldGroups(filterChooserSections(all, query)) }
                    FoldedGroups(
                        groups = groups, query = query.trim(),
                        itemKey = { it.key },
                        maxHeight = Dp.Infinity,
                        noMatchText = "Nothing matches \u201C${query.trim()}\u201D.",
                    ) { entry ->
                        when (entry) {
                            is ChooserEntry.PageLabel -> Text(
                                entry.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                            )
                            is ChooserEntry.Pick -> Card(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onPick(entry.row.pickId) },
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(
                                        entry.row.title, style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        entry.row.detail, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One line in a chooser group: a page's label, or something to pick. */
internal sealed class ChooserEntry(val key: String) {
    class PageLabel(key: String, val label: String) : ChooserEntry(key)
    class Pick(val row: ChooserRow) : ChooserEntry(row.key)
}

/** The chooser's sections as the shared fold groups, pages flattened under
 *  a "Page n" line each; Home (and whatever the order says) starts open. */
internal fun chooserFoldGroups(sections: List<ChooserSection>): List<FoldGroup<ChooserEntry>> =
    sections.map { s ->
        FoldGroup(
            key = s.key, title = s.title,
            items = s.pages.flatMap { pg ->
                (if (pg.number != null) listOf(ChooserEntry.PageLabel("pg:${s.key}:${pg.number}", "Page ${pg.number}")) else emptyList()) +
                    pg.rows.map { ChooserEntry.Pick(it) }
            },
            startsOpen = !s.startsFolded,
        )
    }
