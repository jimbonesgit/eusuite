package com.eumeter.euweather

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EuDark else EuLight) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App(store, resumed)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed++
    }
}

// The family's schemes, as euview carries them.
private val EuDark = darkColorScheme(
    primary = Color(0xFFFD5F3A), secondary = Color(0xFFFBB82E),
    background = Color(0xFF0D0A08), surface = Color(0xFF14110E),
    surfaceVariant = Color(0xFF2A241F), onSurfaceVariant = Color(0xFFB8AC9F),
)
private val EuLight = lightColorScheme(
    primary = Color(0xFFC8431F), secondary = Color(0xFFB57F0A),
    background = Color(0xFFFBF7F2), surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFE7DD), onSurfaceVariant = Color(0xFF5E544A),
)
