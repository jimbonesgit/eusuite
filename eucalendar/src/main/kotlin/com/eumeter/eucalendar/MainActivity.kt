package com.eumeter.eucalendar

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyCalendar
import com.eumeter.eucalendar.shared.CalendarApp
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import com.eumeter.seam.EuSeam

/**
 * eucalendar's one activity: the shared screens (shared/App.kt) on the
 * phone's host. It owns the questions only an activity can ask: a document
 * to read or write, a permission, eumeter's capture ask.
 */
class MainActivity : ComponentActivity() {
    private var store: Store? = null

    // ── the questions Android asks for us (registered before the activity starts, as Android requires) ──

    private var onPicked: ((List<Pair<String, String>>) -> Unit)? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val then = onPicked; onPicked = null
        if (then == null || uris.isEmpty()) return@registerForActivityResult
        Thread({
            val read = uris.map { it to readDocument(this, it) }
            runOnUiThread {
                val bad = read.count { it.second == null }
                if (bad > 0) store?.chips?.say(if (bad == 1) "One file could not be read. Nothing was added from it." else "$bad files could not be read. Nothing was added from them.")
                then(read.mapNotNull { it.second })
            }
        }, "eucalendar-read").start()
    }

    /** Android's own chooser. Any file may be picked (calendar files arrive under many types); what is not a calendar is said so. */
    fun pickFiles(then: (List<Pair<String, String>>) -> Unit) {
        onPicked = then
        runCatching { picker.launch(arrayOf("text/calendar", "application/ics", "text/x-vcalendar", "application/octet-stream", "text/plain", "*/*")) }
            .onFailure { onPicked = null; store?.chips?.say("This phone has no file chooser to pick with. Nothing was imported.") }
    }

    private var saving: Pair<String, (String?) -> Unit>? = null
    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        val (text, done) = saving ?: return@registerForActivityResult
        saving = null
        if (uri == null) { done(null); return@registerForActivityResult }
        Thread({
            val ok = runCatching { contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
            val name = runCatching { readName(uri) }.getOrNull() ?: "the file you chose"
            runOnUiThread { done(if (ok) name else null) }
        }, "eucalendar-write").start()
    }

    private fun readName(uri: Uri): String? = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

    fun saveFile(name: String, text: String, done: (String?) -> Unit) {
        saving = text to done
        runCatching { saver.launch(name) }.onFailure { saving = null; done(null) }
    }

    private var onPermission: ((Boolean) -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val then = onPermission; onPermission = null
        then?.invoke(ok)
    }

    fun askPermission(name: String, done: (Boolean) -> Unit) {
        onPermission = done
        runCatching { permission.launch(name) }.onFailure { onPermission = null; done(false) }
    }

    private var onCapture: ((Boolean) -> Unit)? = null
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // eumeter asked in its own words; "Not now", or an eumeter too old to know a set, is a no
        val then = onCapture; onCapture = null
        then?.invoke(it.resultCode == RESULT_OK)
    }

    fun startCapture(intent: Intent, done: (Boolean) -> Unit) {
        onCapture = done
        runCatching { capture.launch(intent) }.onFailure { onCapture = null; done(false) }
    }

    // ── what another app handed over ─────────────────────────────────────

    private fun take(intent: Intent?) {
        val s = store ?: return
        EuSeam.linkOf(intent, EuApps.EUCALENDAR)?.let { link ->
            FamilyCalendar.dayOf(link)?.let { s.wantedDay = it; return }
            if (FamilyCalendar.eventOf(link) != null) { s.wantedEvent = link; return }
            return
        }
        // a calendar file opened or shared here: read and put before the person, never added unasked
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" }
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        }
        if (uri != null) Thread({
            val doc = readDocument(this, uri)
            runOnUiThread {
                if (doc == null) s.chips.say("That file could not be read. Nothing was added.")
                else s.handed = doc
            }
        }, "eucalendar-read").start()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

    /** One Back = one step (the family's fix, found in eufiles 2026-11-18): Back goes to the back handlers, not to "move focus out". */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        val host = PhoneHost(this)
        val s = Store(host)
        store = s
        if (savedInstanceState == null) take(intent)
        // What the notification eucalendar showed until 2026-12-14 left on a phone: its channel (still listed in the
        // system's settings for the app) and the note of when it last looked. Both go; nothing here notifies any more.
        runCatching {
            getSystemService(android.app.NotificationManager::class.java)?.deleteNotificationChannel("events")
            deleteSharedPreferences("reminders")
        }
        // dark unless asked otherwise; the tones follow the family's switch (eumeter may set it for all)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            val h = remember { host }
            CompositionLocalProvider(LocalCalHost provides h, com.eumeter.look.LocalEuOpen provides { l -> if (!EuSeam.open(this, l)) s.chips.say("${l.app} is not on this phone, or did not open it.") }) {
                EuFamily(dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                        com.eumeter.look.EuClockBar(window) {
                            // clear of the clock, the navigation buttons, a camera's cut-out and the keyboard
                            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().safeDrawingPadding()) { CalendarApp(s) }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // eumeter may have come or gone, the phone's calendars may have changed
        store?.refreshOthers()
    }
}
