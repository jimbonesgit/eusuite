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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * euweather's one activity: the forecast for the chosen place (Screen.kt),
 * with Places and More lying over it. Coming back to the app counts as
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
                MaterialTheme(colorScheme = if (dark) EuDark else EuLight) {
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

// The family's palette (ui-core Color.kt), as COMPLETE schemes: every role
// Material's own controls reach for is named, so no chip, switch or button
// falls back to a stock lavender.
private val EuDark = darkColorScheme(
    primary = Color(0xFFFD5F3A), onPrimary = Color(0xFF14110E),
    primaryContainer = Color(0xFF4A2418), onPrimaryContainer = Color(0xFFF6D9CE),
    secondary = Color(0xFFFBB82E), onSecondary = Color(0xFF14110E),
    secondaryContainer = Color(0xFF3D3020), onSecondaryContainer = Color(0xFFF0DDB8),
    tertiary = Color(0xFFE8B84B), onTertiary = Color(0xFF14110E),
    tertiaryContainer = Color(0xFF3D3020), onTertiaryContainer = Color(0xFFF0DDB8),
    background = Color(0xFF14110E), onBackground = Color(0xFFE4DACD),
    surface = Color(0xFF14110E), onSurface = Color(0xFFE4DACD),
    surfaceVariant = Color(0xFF2E2820), onSurfaceVariant = Color(0xFFB0A090),
    surfaceTint = Color(0xFFFD5F3A),
    inverseSurface = Color(0xFFE4DACD), inverseOnSurface = Color(0xFF1C1815), inversePrimary = Color(0xFFC8431F),
    error = Color(0xFFCF4A35), onError = Color(0xFF14110E), errorContainer = Color(0xFF4A1D15), onErrorContainer = Color(0xFFF6D9CE),
    outline = Color(0xFF5A4E42), outlineVariant = Color(0xFF332C26), scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2E2820), surfaceDim = Color(0xFF14110E),
    surfaceContainerLowest = Color(0xFF0D0A08), surfaceContainerLow = Color(0xFF1C1815), surfaceContainer = Color(0xFF1C1815),
    surfaceContainerHigh = Color(0xFF262119), surfaceContainerHighest = Color(0xFF2E2820),
)
private val EuLight = lightColorScheme(
    primary = Color(0xFFC8431F), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF8DCD2), onPrimaryContainer = Color(0xFF3B1206),
    secondary = Color(0xFFA06F06), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E3C2), onSecondaryContainer = Color(0xFF3A2A05),
    tertiary = Color(0xFF8A5500), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF3E3C2), onTertiaryContainer = Color(0xFF3A2A05),
    background = Color(0xFFFBF7F2), onBackground = Color(0xFF221C16),
    surface = Color(0xFFFBF7F2), onSurface = Color(0xFF221C16),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
    surfaceTint = Color(0xFFC8431F),
    inverseSurface = Color(0xFF2E2820), inverseOnSurface = Color(0xFFF5EEE6), inversePrimary = Color(0xFFFD5F3A),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF), errorContainer = Color(0xFFF8DCD2), onErrorContainer = Color(0xFF3B1206),
    outline = Color(0xFF8A7D70), outlineVariant = Color(0xFFD8CEC2), scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE6DED4),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF7F1EA), surfaceContainer = Color(0xFFF3ECE4),
    surfaceContainerHigh = Color(0xFFEFE7DD), surfaceContainerHighest = Color(0xFFE9E0D5),
)
