package com.eumeter.euclock

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.eumeter.common.EuApps
import com.eumeter.look.EuFamily
import com.eumeter.seam.EuSeam

/** A family link to an ended run: eu://euclock/run/<id>. */
const val LINK_RUN = "run"

/**
 * euclock's one activity: the stopwatches, their history, a run's laps and
 * the settings (Screens.kt). The notifications are put right each time it
 * comes to the front (after a restart they come back here).
 */
class MainActivity : ComponentActivity() {
    private var theme by mutableStateOf(ThemeMode.DARK)
    /** A run a family link asked for. */
    private var wanted by mutableStateOf<String?>(null)

    private fun takeLink(intent: Intent?) {
        val link = EuSeam.linkOf(intent, EuApps.EUCLOCK) ?: return
        if (link.kind == LINK_RUN && ClockStore.get(this).book.value.run(link.id) != null) wanted = link.id
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeLink(intent) }

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out", so while anything held keyboard focus (a text field
     * after its keyboard closed) the first Back only dropped that focus. Back
     * goes straight to the back handlers here. A showing soft keyboard still
     * takes Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = ClockStore.get(this)
        val prefs = Prefs(this)
        theme = prefs.theme
        if (savedInstanceState == null) takeLink(intent)
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = when (theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ClockApp(
                        store = store,
                        prefs = prefs,
                        theme = theme,
                        setTheme = { prefs.theme = it; theme = it },
                        wantedRun = wanted,
                        onWantedTaken = { wanted = null },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val store = ClockStore.get(this)
        Notifier.sync(this, store.book.value)
    }
}
