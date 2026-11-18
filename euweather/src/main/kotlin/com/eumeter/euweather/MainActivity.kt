package com.eumeter.euweather

import androidx.compose.runtime.mutableStateOf

import android.content.Intent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.eumeter.look.EuFamily
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * euweather's one activity: the pages of Screen.kt — Explore, here, the
 * saved places — with Places and More lying over them. Coming back to the app counts as
 * asking again ([resumed]) — a forecast older than half an hour is renewed.
 */
class MainActivity : ComponentActivity() {
    private var resumed by mutableIntStateOf(0)
    /** A page a family link asked for (a place's key, or "here"). */
    private var wanted by mutableStateOf<String?>(null)
    /** The store the screen draws from (null until onCreate). */
    private var shown: Store? = null

    private fun takeLink(intent: Intent?) {
        val link = com.eumeter.seam.EuSeam.linkOf(intent, com.eumeter.common.EuApps.EUWEATHER) ?: return
        if (link.kind != LINK_PLACE) return
        val store = Store(this)
        if (link.id == "here" || store.places.any { it.page == link.id }) wanted = link.id
        else android.widget.Toast.makeText(this, "${link.title()} isn't among euweather's places on this phone", android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeLink(intent) }

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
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
        val store = Store(this)
        shown = store
        if (savedInstanceState == null) takeLink(intent)
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            // The family is warm and DARK; euweather is too unless asked otherwise (More › Appearance).
            val dark = when (store.theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
            // The status and navigation bars' icons follow euweather's theme, not only the system's.
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            CompositionLocalProvider(LocalDark provides dark) {
                EuFamily(dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        App(store, resumed, wanted) { wanted = null }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // places another device carried here (eusync), taken in on coming back
        shown?.let { runCatching { it.carryIn() } }
        resumed++
    }
}

/** The family link's kind for a place's page. */
const val LINK_PLACE = "place"

/** A place's page as a family link: its rounded spot (or "here"), which every device names the same. */
fun placeLink(p: com.eumeter.euweather.core.Place) =
    com.eumeter.common.EuLink(com.eumeter.common.EuApps.EUWEATHER.name, LINK_PLACE, p.page, label = p.name)

enum class ThemeMode(val key: String, val label: String) { DARK("dark", "Dark"), LIGHT("light", "Light"), SYSTEM("system", "As the phone") }

/** Whether euweather is drawn dark — the one answer every screen asks, so a chart and the screen round it never disagree. */
val LocalDark = staticCompositionLocalOf { true }

// THE LOOK is the family's own (docs/FAMILY_UI.md): palette, type scale and
// shapes come from ui-core's EuFamilyTheme, copied in at build time
// (sharedFamilyLook in build.gradle.kts) — amber #D4860A the one interactive
// colour, red for what destroys. The warm DATA colours (temperature, the
// sun) are named in Views.kt (graphColors), apart from the accent.
