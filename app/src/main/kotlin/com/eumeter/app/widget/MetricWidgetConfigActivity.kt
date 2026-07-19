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
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.theme.EumeterTheme
import com.eumeter.app.ui.util.label
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Metric-widget configuration: shown by the launcher when a Metric widget is
 * placed (and on reconfigure). Lists active metrics; picking one stores its id
 * in the widget's Glance state and finishes with RESULT_OK.
 */
@AndroidEntryPoint
class MetricWidgetConfigActivity : ComponentActivity() {

    @Inject lateinit var metricRepository: MetricRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            EumeterTheme {
                androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
                    val metrics by metricRepository.observeActive()
                        .collectAsStateWithLifecycle(initialValue = emptyList())
                    val selectable = metrics.filter { it.inputType != Metric.InputType.SPACER }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        Text("Choose a metric", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text  = "The widget shows this one metric — tap booleans to toggle, counters to increment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(12.dp))

                        if (selectable.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text  = "No metrics yet — create one in eumeter first.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(selectable, key = { it.id }) { metric ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { pick(appWidgetId, metric.id) },
                                    ) {
                                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                            Text(
                                                text     = metric.label(),
                                                style    = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text  = metric.inputType.displayName,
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

    private fun pick(appWidgetId: Int, metricId: Long) {
        lifecycleScope.launch {
            val glanceId = GlanceAppWidgetManager(this@MetricWidgetConfigActivity)
                .getGlanceIdBy(appWidgetId)
            updateAppWidgetState(this@MetricWidgetConfigActivity, glanceId) { prefs ->
                prefs[MetricWidget.METRIC_ID_KEY] = metricId
            }
            MetricWidget().update(this@MetricWidgetConfigActivity, glanceId)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }
}
