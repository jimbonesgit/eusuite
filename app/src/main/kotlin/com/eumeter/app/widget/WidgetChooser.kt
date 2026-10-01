package com.eumeter.app.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
    // Latest entry per metric, one query — what orders the ones on no panel.
    val lastUsed: Map<Long, Long> = if (mode != ChooserMode.METRIC) emptyMap() else
        runCatching { entryDao.getLatestForMetrics(metrics.map { it.id }) }.getOrDefault(emptyList())
            .associate { it.metricId to it.timestamp }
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
    // Which sections the person opened or closed; the rest as they start.
    var opened by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Find") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            val all = sections
            val shown = all?.let { filterChooserSections(it, query) }
            when {
                all == null -> Unit
                all.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (mode == ChooserMode.PANEL) "No panels yet — create one in eumeter first."
                        else "No metrics yet — create one in eumeter first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.orEmpty().forEach { section ->
                        // A search opens everything it matches: a hit folded
                        // away would be a hit not found.
                        val open = query.isNotBlank() || !section.foldable ||
                            (opened[section.key] ?: !section.startsFolded)
                        item(key = "s:" + section.key) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (section.foldable && query.isBlank())
                                            Modifier.clickable { opened = opened + (section.key to !open) }
                                        else Modifier,
                                    )
                                    .padding(vertical = 6.dp),
                            ) {
                                Text(
                                    section.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (section.foldable && query.isBlank()) Icon(
                                    if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!open) return@forEach
                        section.pages.forEach { page ->
                            if (page.number != null) item(key = "pg:${section.key}:${page.number}") {
                                Text(
                                    "Page ${page.number}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                )
                            }
                            page.rows.forEach { row ->
                                item(key = row.key) {
                                    Card(Modifier.fillMaxWidth().clickable { onPick(row.pickId) }) {
                                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                            Text(
                                                row.title, style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                row.detail, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
