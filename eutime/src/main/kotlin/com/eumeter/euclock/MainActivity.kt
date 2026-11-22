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

/** A family link to an ended run: eu://eutime/run/<id>. */
const val LINK_RUN = "run"
/** A family link to one of eumeter's alarms, timers or reminders: eu://eutime/item/<eumeter uid> (eumeter's double-tap). */
const val LINK_ITEM = "item"

/**
 * eutime's one activity: the stopwatches, their history, a run's laps and
 * the settings (Screens.kt). The notifications are put right each time it
 * comes to the front (after a restart they come back here).
 */
class MainActivity : ComponentActivity() {
    private var theme by mutableStateOf(ThemeMode.DARK)
    /** A run a family link asked for. */
    private var wanted by mutableStateOf<String?>(null)
    private var wantedItem by mutableStateOf<String?>(null)
    /** A stopwatch a family link asked for (eu://eutime/watch/<id>: its tile on a home, "Put on home"). */
    private var wantedWatch by mutableStateOf<String?>(null)
    private var wantedTab by mutableStateOf<String?>(null)
    /** What the system, another app or the icon's long-press asked for (core/SystemAsk): taken by the screen once. */
    private var wantedAsk by mutableStateOf<com.eumeter.euclock.core.SystemAsk?>(null)

    private fun takeLink(intent: Intent?) {
        intent?.getStringExtra(EXTRA_TAB)?.let { wantedTab = it }
        // THE SYSTEM'S DOORS (usability F6): "show my alarms / timers", an alarm or timer asked for by an
        // assistant or another app (handed on by SystemAskActivity — through a screen here, always: this
        // activity never makes anything unseen), and the launcher's long-press shortcuts.
        when (intent?.action) {
            ACTION_NEW_ALARM -> wantedAsk = com.eumeter.euclock.core.SystemAsk.Alarm(null)
            ACTION_START_TIMER -> wantedAsk = com.eumeter.euclock.core.SystemAsk.Timer(null)
            ACTION_STOPWATCH -> wantedTab = "stopwatch"
            else -> systemAskOf(intent, skipUi = false)?.let { wantedAsk = it }
        }
        val link = EuSeam.linkOf(intent, EuApps.EUTIME) ?: return
        if (link.kind == LINK_RUN && ClockStore.get(this).keeper.history.value.run(link.id) != null) wanted = link.id
        if (link.kind == LINK_ITEM && link.id.isNotBlank()) wantedItem = link.id
        // a stopwatch deleted since its tile was put on a home: the Stopwatch page, where the others are
        if (link.kind == com.eumeter.common.FamilyClock.LINK_WATCH) {
            if (ClockStore.get(this).keeper.book.value.watch(link.id) != null) wantedWatch = link.id else wantedTab = "stopwatch"
        }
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
                  // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                  com.eumeter.look.EuClockBar(window) {
                  // the phone's ring-sound picker for eumeter's alarm and timer fields (ui-core/src/phone, eumeter's own)
                  androidx.compose.runtime.CompositionLocalProvider(
                      com.eumeter.ui.time.LocalRingSoundRow provides { sound, onPick, onClear -> com.eumeter.ui.phone.RingSoundRow(sound, onPick, onClear) },
                      // custom files: eutime's own copy, handed to eumeter when it rings them; one library with eumeter's (ClockSounds)
                      com.eumeter.ui.phone.LocalRingSoundLibrary provides ClockSounds,
                  ) {
                    ClockApp(
                        store = store,
                        prefs = prefs,
                        theme = theme,
                        setTheme = { prefs.theme = it; theme = it },
                        wantedRun = wanted,
                        wantedItem = wantedItem,
                        wantedWatch = wantedWatch,
                        wantedTab = wantedTab,
                        wantedAsk = wantedAsk,
                        onWantedTaken = { wanted = null; wantedItem = null; wantedWatch = null; wantedTab = null; wantedAsk = null },
                    )
                  }
                  }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val store = ClockStore.get(this)
        Notifier.sync(this, store.keeper.book.value)
        // runs reset while eumeter couldn't be reached go now (ClockStore.flushSoon: off the main thread)
        store.flushSoon()
        // the own engine: signals put right, or handed over to eumeter when it has arrived
        OwnEngine.get(this).reschedule()
        OwnEngine.get(this).showTimers()
        // ONE LIST WITH EUMETER: back from eumeter (or anywhere), what it changed shows at once, not at the next 30 s look
        val ringing = Ringing.get(this)
        Thread { runCatching { kotlinx.coroutines.runBlocking { ringing.refresh(true) } } }.start()
    }

    companion object {
        /** Opens eutime on a tab ("clock", "alarms", "timers", "stopwatch"): the own engine's notifications. */
        const val EXTRA_TAB = "tab"
        /** The launcher's long-press shortcuts (res/xml/shortcuts.xml). */
        const val ACTION_NEW_ALARM = "com.eumeter.euclock.NEW_ALARM"
        const val ACTION_START_TIMER = "com.eumeter.euclock.START_TIMER"
        const val ACTION_STOPWATCH = "com.eumeter.euclock.STOPWATCH"
    }
}
