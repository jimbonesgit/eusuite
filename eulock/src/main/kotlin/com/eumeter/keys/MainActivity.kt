package com.eumeter.keys

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LocalBackKey
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.MainScope

/**
 * eulock's one screen. FLAG_SECURE: no screenshots, no recent-apps
 * thumbnail, nothing on a screen share. Config changes don't recreate the
 * activity (manifest), so turning the phone doesn't lock the vault; going
 * away for more than LockModel.HIDDEN_GRACE_MS does — whichever way: Home,
 * Recents, or Back (which ends this screen; the vault is [Held]'s).
 */
class MainActivity : ComponentActivity() {
    private lateinit var model: LockModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        model = Held.attach(this)
        setContent {
            // Back on a page with a "‹ Back" goes back a page; on the list it leaves eulock.
            CompositionLocalProvider(LocalBackKey provides { onBack -> BackHandler(onBack = onBack) }) {
                Box(Modifier.safeDrawingPadding()) { EulockApp(model) }
            }
        }
    }

    override fun onStart() { super.onStart(); model.shown() }

    override fun onStop() { if (Held.isShowing(this)) model.hidden(); super.onStop() }

    override fun onDestroy() { Held.detach(this); super.onDestroy() }
}

/**
 * The vault of this process, behind eulock's own screen. It used to live in
 * the activity, which Back ends: an accidental Back locked the vault at once
 * (24 words to retype without quick unlock) although the stated rule is
 * "leaving for more than 30 s". Held here, leaving is one thing however it
 * is done, and the rule is the model's alone: [LockModel.hidden] starts the
 * grace when the screen stops, its timer runs in this process whether or not
 * a screen exists, and [LockModel.shown] checks again on the way back. The
 * clock is the phone's time since boot — it counts sleep and no setting moves
 * it. Nothing here keeps the process alive: if Android ends it, the keys go
 * with it. (Filling in other apps has its own short-lived model: FillActivity.)
 */
object Held {
    private var platform: AndroidPlatform? = null
    private var model: LockModel? = null

    fun attach(activity: MainActivity): LockModel {
        val p = platform ?: AndroidPlatform(activity.applicationContext).also { platform = it }
        p.activity = activity
        return model ?: LockModel(p, MainScope(), clock = SystemClock::elapsedRealtime).also { model = it; it.start() }
    }

    fun isShowing(activity: MainActivity): Boolean = platform?.activity === activity

    fun detach(activity: MainActivity) {
        if (!isShowing(activity)) return   // a newer screen has taken over
        platform?.activity = null
        model?.windowGone()
    }
}
