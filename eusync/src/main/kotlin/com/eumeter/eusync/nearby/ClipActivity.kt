package com.eumeter.eusync.nearby

import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.eumeter.common.LinkFrames
import com.eumeter.eusync.EusyncStore

/**
 * "SEND CLIPBOARD TO COMPUTER" (the quick-settings tile). Android lets an app
 * read the clipboard only while one of its windows has focus, so the tile
 * opens this invisible window, which reads the clipboard the moment it gets
 * focus, sends the text, says so and closes. Nothing is read at any other
 * time: only what the person chose to send.
 */
class ClipActivity : ComponentActivity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NearbyLink.init(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        val text = runCatching {
            getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull().orEmpty()
        val app = applicationContext
        val said = when {
            text.isBlank() -> "The clipboard holds no text."
            text.length > LinkFrames.CLIP_CAP -> "That text is too long to send (over ${LinkFrames.CLIP_CAP} characters)."
            else -> NearbyLink.send(app, LinkFrames.CLIP, LinkFrames.clip(text, EusyncStore.get(app).deviceName ?: Build.MODEL ?: ""))
                ?: "Sent to ${NearbyLink.peer(app)}: ${LinkFrames.firstLine(text, 40)}"
        }
        Toast.makeText(app, said, Toast.LENGTH_LONG).show()
        finish()
    }
}
