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
    /** A link shared here, and the words that came with it. */
    private var shared by mutableStateOf<Pair<String, String?>?>(null)
    private fun take(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { shared = it.take(4_000) to i.getStringExtra(Intent.EXTRA_SUBJECT) }
        else wanted = i?.getStringExtra(PLAYER)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) take(intent)
        // dark unless asked otherwise; the tones follow the family's switch (eumeter may set it for all)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { MusicApp(wanted, shared, onKept = { shared = null }) { wanted = null } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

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
