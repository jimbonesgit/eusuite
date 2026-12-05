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
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.ui.theme.EumeterTheme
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
    @Inject lateinit var metricRepository: com.eumeter.app.domain.repository.MetricRepository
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

        // Cancelled unless the user picks a panel (launcher then discards the widget).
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
            // The person's own theme, not a bare default: this is a screen
            // of the app, opened by the launcher.
            val isDark by settings.isDarkTheme.collectAsState(initial = startLook.first)
            val accentHex by settings.themeColorHex.collectAsState(initial = startLook.second)
            com.eumeter.look.EuBars(this@PanelWidgetConfigActivity, isDark)
            EumeterTheme(darkTheme = isDark, accentHex = accentHex) {
                WidgetChooserScreen(
                    title = "Choose a tile",
                    blurb = "The widget shows this tile and stays in sync with the app.",
                    mode  = ChooserMode.PANEL,
                    load  = {
                        loadChooserData(panelRepository, roomDao, drawerDao, metricRepository, entryDao, ChooserMode.PANEL)
                    },
                    onPick = { pick(appWidgetId, it) },
                )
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
