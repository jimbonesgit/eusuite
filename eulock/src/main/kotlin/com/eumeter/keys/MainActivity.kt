package com.eumeter.keys

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

/**
 * eulock's one screen. FLAG_SECURE: no screenshots, no recent-apps
 * thumbnail, nothing on a screen share. Config changes don't recreate the
 * activity (manifest), so turning the phone doesn't lock the vault; going
 * away for more than LockModel.HIDDEN_GRACE_MS does.
 */
class MainActivity : ComponentActivity() {
    private val scope = MainScope()
    private lateinit var model: LockModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        model = LockModel(AndroidPlatform(this), scope).also { it.start() }
        setContent { Box(Modifier.safeDrawingPadding()) { EulockApp(model) } }
    }

    override fun onStart() { super.onStart(); model.shown() }

    override fun onStop() { model.hidden(); super.onStop() }

    override fun onDestroy() { model.closeNow(); scope.cancel(); super.onDestroy() }
}
