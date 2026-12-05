package com.eumeter.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.lifecycleScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.ui.theme.EumeterTheme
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
    @Inject lateinit var panelRepository: com.eumeter.app.domain.repository.PanelRepository
    @Inject lateinit var roomDao: com.eumeter.app.data.local.dao.RoomDao
    @Inject lateinit var drawerDao: com.eumeter.app.data.local.dao.DrawerDao
    @Inject lateinit var entryDao: com.eumeter.app.data.local.dao.MetricEntryDao
    @Inject lateinit var settings: com.eumeter.app.data.local.SettingsDataStore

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

        // the stored look, read before the first frame: never the default look first (SettingsDataStore.lookNow)
        val startLook = settings.lookNow()
        // edge to edge, the bars' icons from that look before anything is drawn (eu-look EuBars)
        com.eumeter.look.euBarsAtStart(this, startLook.first)
        setContent {
            val isDark by settings.isDarkTheme.collectAsState(initial = startLook.first)
            val accentHex by settings.themeColorHex.collectAsState(initial = startLook.second)
            com.eumeter.look.EuBars(this@MetricWidgetConfigActivity, isDark)
            EumeterTheme(darkTheme = isDark, accentHex = accentHex) {
                WidgetChooserScreen(
                    title = "Choose a metric",
                    blurb = "The widget shows this one metric — tap booleans to toggle, counters to increment.",
                    mode  = ChooserMode.METRIC,
                    load  = {
                        loadChooserData(panelRepository, roomDao, drawerDao, metricRepository, entryDao, ChooserMode.METRIC)
                    },
                    onPick = { pick(appWidgetId, it) },
                )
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
