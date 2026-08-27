package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.ui.util.label

/**
 * Every metric, as its own panel.
 *
 * A panel already knows the right way to capture a metric — the user chose
 * it when they made the panel — and already shows the value that stands,
 * with the colours and goal state that go with it. So this screen is those
 * same panels in a list, not a second set of controls invented beside them.
 *
 * The last version had its own boolean/number/text widgets and its own idea
 * of a "latest value", which is how it managed to say "never logged" about
 * a metric with years of history: it was reporting on the current period
 * and calling that the whole record.
 */
@Composable
fun MetricsScreen(store: DesktopStore) {
    val revision by store.revision.collectAsState()
    val adapter = remember(store) { HomeAdapter(store) }
    val panels = remember(revision) { adapter.metricPanels() }
    val doorInfo = remember(revision) { adapter.roomDoorInfo() }
    val metricUidById = remember(revision) { adapter.metricUidById() }

    if (panels.isEmpty()) {
        EmptyHint("No metrics yet — create them on the phone; they arrive here through the folder.")
        return
    }
    ScrollableList(Modifier.fillMaxSize().padding(16.dp)) {
        items(panels, key = { it.panel.id }) { pwm ->
            val metric = pwm.metrics.firstOrNull()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    metric?.let { it.label() } ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                    maxLines = 2,
                )
                // The panel itself — same renderer, same controls, same
                // current value as on the home grid.
                Box(Modifier.size(width = 132.dp, height = 68.dp)) {
                    HomePanel(store = store, pwm = pwm, doorInfo = doorInfo)
                }
            }
        }
    }
}
