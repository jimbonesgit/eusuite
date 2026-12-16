package com.eumeter.eumusic

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark

class MainActivity : ComponentActivity() {
    private var wanted by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) wanted = intent?.getStringExtra(PLAYER)
        // dark unless asked otherwise; the tones follow the family's switch (eumeter may set it for all)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { MusicApp(wanted) { wanted = null } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); wanted = intent.getStringExtra(PLAYER) }

    /** Access may have been given or taken in Android's settings meanwhile. */
    override fun onResume() { super.onResume(); Players.get(this).start() }

    /** One Back = one step (the family's fix, found in eufiles 2026-11-18). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object { const val PLAYER = "player" }
}
