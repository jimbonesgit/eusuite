package com.eumeter.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.app.ui.util.label
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Widget configuration: shown by the launcher when a Panel widget is placed
 * (and on reconfigure). Lists the top-level panels; picking one stores its id
 * in the widget's Glance state and finishes with RESULT_OK.
 */
@AndroidEntryPoint
class PanelWidgetConfigActivity : ComponentActivity() {

    @Inject lateinit var panelRepository: PanelRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        // Cancelled unless the user picks a panel (launcher then discards the widget).
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            EumeterTheme {
                androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
                    val panels by panelRepository.observePanelsWithMetrics()
                        .collectAsStateWithLifecycle(initialValue = emptyList())
                    val selectable = panels.filter { it.metrics.isNotEmpty() || it.childPanels.isNotEmpty() }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        Text("Choose a panel", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text  = "The widget shows this panel and stays in sync with the app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(12.dp))

                        if (selectable.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text  = "No panels yet — create one in eumeter first.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(selectable, key = { it.panel.id }) { pwm ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { pick(appWidgetId, pwm.panel.id) },
                                    ) {
                                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                            Text(
                                                text     = pwm.displayLabel(),
                                                style    = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text  = "${pwm.metrics.size} metric" +
                                                        (if (pwm.metrics.size == 1) "" else "s") +
                                                        " · page ${pwm.panel.gridPage}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                item { Spacer(Modifier.height(24.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pick(appWidgetId: Int, panelId: Long) {
        lifecycleScope.launch {
            val glanceId = GlanceAppWidgetManager(this@PanelWidgetConfigActivity)
                .getGlanceIdBy(appWidgetId)
            updateAppWidgetState(this@PanelWidgetConfigActivity, glanceId) { prefs ->
                prefs[PanelWidget.PANEL_ID_KEY] = panelId
            }
            PanelWidget().update(this@PanelWidgetConfigActivity, glanceId)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }
}

/** Human label for a panel: its own name when set, metric labels otherwise. */
private fun PanelWithMetrics.displayLabel(): String {
    val panelName = panelDisplayName(this)
    if (panelName.isNotBlank()) return panelName
    val names = metrics.map { it.label() }
    return when {
        names.isEmpty()   -> "Folder (${childPanels.size} panels)"
        names.size <= 3   -> names.joinToString(", ")
        else              -> names.take(3).joinToString(", ") + " +${names.size - 3}"
    }
}
