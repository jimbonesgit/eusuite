package com.eumeter.euweather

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
import com.eumeter.ui.files.EuFamily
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = Store(this)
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
                        App(store, resumed)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed++
    }
}

enum class ThemeMode(val key: String, val label: String) { DARK("dark", "Dark"), LIGHT("light", "Light"), SYSTEM("system", "As the phone") }

/** Whether euweather is drawn dark — the one answer every screen asks, so a chart and the screen round it never disagree. */
val LocalDark = staticCompositionLocalOf { true }

// THE LOOK is the family's own (docs/FAMILY_UI.md): palette, type scale and
// shapes come from ui-core's EuFamilyTheme, copied in at build time
// (sharedFamilyLook in build.gradle.kts) — amber #D4860A the one interactive
// colour, red for what destroys. The warm DATA colours (temperature, the
// sun) are named in Views.kt (graphColors), apart from the accent.
