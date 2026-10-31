package com.eumeter.eulock

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** One screen: is the switch on, and the way to Android's switch. */
class MainActivity : ComponentActivity() {
    private var on by mutableStateOf(false)
    private var notifsOn by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFF6B73C), background = Color(0xFF0D0A08), surface = Color(0xFF0D0A08),
                ),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Screen() }
            }
        }
    }

    override fun onResume() { super.onResume(); on = LockService.enabled(this); notifsOn = NotifService.enabled(this) }

    @Composable
    private fun Screen() {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("eulock", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Lets eumeter lock the screen, open the power menu and pull down notifications from its home screen. " +
                    "It reads nothing on screen and does nothing else.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                if (on) "Switched on." else "Switched off — turn on “eulock” under Accessibility.",
                style = MaterialTheme.typography.titleMedium,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }) { Text(if (on) "Accessibility settings" else "Turn on…") }
            if (on) {
                Spacer(Modifier.height(24.dp))
                Row {
                    OutlinedButton(onClick = { LockService.lock() }) { Text("Lock now") }
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = { LockService.power() }) { Text("Power menu") }
                }
            }
            // NOTIFICATION DOTS: presence only, never content.
            Spacer(Modifier.height(32.dp))
            Text("Notification dots", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Lets eumeter show a quiet dot on an app's panel while that app has a notification. " +
                    "eulock keeps only which apps have one — never what they say.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                if (notifsOn) "Switched on." else "Switched off — allow “eulock” under Notification access.",
                style = MaterialTheme.typography.titleMedium,
                color = if (notifsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = {
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }) { Text(if (notifsOn) "Notification access settings" else "Allow…") }
        }
    }
}
