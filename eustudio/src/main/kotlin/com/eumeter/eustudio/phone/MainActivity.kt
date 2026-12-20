package com.eumeter.eustudio.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import com.eumeter.eustudio.Engine
import com.eumeter.eustudio.Library
import com.eumeter.eustudio.studio.MicIn
import com.eumeter.eustudio.studio.MidiDoor
import com.eumeter.eustudio.studio.SoundOut
import com.eumeter.eustudio.studio.Studio
import com.eumeter.eustudio.studio.StudioHost
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * eustudio's one activity on the phone: the studio shared with the computer
 * (studio/Studio.kt) on the phone's host, under the phone's own screens
 * (App.kt). It owns the questions only an activity can ask: a file to
 * read or write through the system's chooser, and the microphone.
 */
class MainActivity : ComponentActivity(), StudioHost, PhoneDoor {
    lateinit var studio: Studio
        private set

    // ── the phone's side of the studio (StudioHost) ──────────────────────

    override fun out(engine: Engine): SoundOut = PhoneOut(this, engine)
    override fun mic(sampleRate: Int): MicIn = PhoneMic(sampleRate)
    override fun midi(onNote: (pitch: Int, velocity: Float, down: Boolean) -> Unit): MidiDoor = PhoneMidi(this, onNote)

    private val prefs by lazy { getSharedPreferences("eustudio", Context.MODE_PRIVATE) }
    override fun lastFolder(): File? = prefs.getString("last", null)?.let(::File)
    override fun keepLast(dir: File) { prefs.edit().putString("last", dir.absolutePath).apply() }

    /** Projects are kept in the app's own files: no permission, gone only when the app's data is. They leave as a zip (exportProject). */
    override val home: File get() = File(filesDir, "projects").also { it.mkdirs() }

    /** What a file written for the person is called to them: the name they chose in the system's chooser. */
    @Volatile private var saidName: String? = null
    override fun said(file: File): String = saidName ?: file.name

    override fun chooseSound(onChosen: (File) -> Unit) {
        onSound = onChosen
        runCatching { soundPicker.launch(arrayOf("audio/x-wav", "audio/wav", "audio/vnd.wave", "audio/*")) }
            .onFailure { onSound = null; studio.line = "This phone has no file chooser to pick with" }
    }

    /** The studio's own export asks through [exportWav] on the phone (the chosen place is a document, written after the render). */
    override fun chooseSave(suggested: File, onChosen: (File) -> Unit) = exportWav()

    // ── the system's chooser (registered before the activity starts, as Android requires) ──

    private var onSound: ((File) -> Unit)? = null
    private val soundPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val then = onSound; onSound = null
        if (uri == null || then == null) return@registerForActivityResult
        Thread({
            // copied beside the app first: the studio reads files, and copies the sound into the project itself
            val name = (nameOf(uri) ?: "sound.wav").let { if (it.lowercase().endsWith(".wav")) it else "$it.wav" }
            val temp = File(File(cacheDir, "incoming").also { it.mkdirs() }, name)
            val ok = runCatching { contentResolver.openInputStream(uri)?.use { i -> temp.outputStream().use { i.copyTo(it) } } != null }.getOrDefault(false)
            runOnUiThread {
                if (ok) then(temp) else studio.line = "That file could not be read"
                temp.delete()
            }
        }, "eustudio-read").start()
    }

    private fun nameOf(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun exportsDir(): File = File(cacheDir, "exports").also { it.mkdirs() }

    private val wavSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-wav")) { uri ->
        if (uri == null) return@registerForActivityResult
        saidName = nameOf(uri) ?: "the file you chose"
        val temp = File(exportsDir(), "render-${System.nanoTime()}.wav")
        studio.export(temp) { done ->
            if (done == null) { temp.delete(); return@export }
            Thread({
                val ok = runCatching { contentResolver.openOutputStream(uri, "wt")?.use { o -> done.inputStream().use { it.copyTo(o) } } != null }.getOrDefault(false)
                done.delete()
                if (!ok) runOnUiThread { studio.line = "Could not write ${saidName}: nothing was saved there" }
            }, "eustudio-write").start()
        }
    }

    /** The whole piece as a WAV file, where the person says (the system's chooser; no storage permission). */
    override fun exportWav() {
        val name = (studio.project?.name?.ifBlank { null } ?: studio.folder?.name ?: "song") + ".wav"
        runCatching { wavSaver.launch(name) }.onFailure { studio.line = "This phone has no file chooser to save with" }
    }

    /** The whole piece as a WAV file handed to another app the person picks (a one-time grant to that one file). */
    override fun shareWav() {
        val name = (studio.folder?.name ?: "song") + ".wav"
        val temp = File(exportsDir().also { dir -> dir.listFiles().orEmpty().forEach { it.delete() } }, name)
        saidName = name
        studio.export(temp) { done ->
            if (done == null) return@export
            runCatching {
                val uri = FileProvider.getUriForFile(this, "com.eumeter.eustudio.shared", done)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/x-wav").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            }.onFailure { studio.line = "Nothing on this phone takes a sound file to share" }
        }
    }

    private var zipFrom: File? = null
    private var zipSaid: ((String) -> Unit)? = null
    private val zipSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val folder = zipFrom; val say = zipSaid; zipFrom = null; zipSaid = null
        if (uri == null || folder == null) return@registerForActivityResult
        Thread({
            val n = runCatching { contentResolver.openOutputStream(uri, "wt")?.use { Library.zip(folder, it) } }.getOrNull()
            val name = nameOf(uri) ?: "the file you chose"
            runOnUiThread { say?.invoke(if (n != null) "Saved as $name ($n files): unzipped on a computer it is the project's folder" else "Could not write $name: nothing was saved there") }
        }, "eustudio-zip").start()
    }

    /** The project in [folder] as one zip, where the person says. */
    override fun exportProject(folder: File, say: (String) -> Unit) {
        zipFrom = folder; zipSaid = say
        runCatching { zipSaver.launch(folder.name + ".zip") }.onFailure { zipFrom = null; zipSaid = null; say("This phone has no file chooser to save with") }
    }

    private var zipIn: ((File?, String) -> Unit)? = null
    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val then = zipIn; zipIn = null
        if (uri == null || then == null) return@registerForActivityResult
        Thread({
            val r = runCatching { contentResolver.openInputStream(uri)!!.use { Library.unzip(it, home, (nameOf(uri) ?: "project").substringBeforeLast('.')) } }
            runOnUiThread { then(r.getOrNull(), r.exceptionOrNull()?.let { it.message ?: "That file could not be read" } ?: "") }
        }, "eustudio-unzip").start()
    }

    /** A zipped project brought in beside the others (none is replaced); [then] gets its folder, or null and why. */
    override fun importProject(then: (File?, String) -> Unit) {
        zipIn = then
        runCatching { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
            .onFailure { zipIn = null; then(null, "This phone has no file chooser to pick with") }
    }

    // ── the microphone ───────────────────────────────────────────────────

    override val micAllowed: Boolean get() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    /** Android will not ask again (refused for good): the way on is the app's page in the phone's settings. */
    override val micRefusedForGood: Boolean get() = !micAllowed && prefs.getBoolean("micAsked", false) && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)

    private var onMic: ((Boolean) -> Unit)? = null
    private val micAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val then = onMic; onMic = null
        then?.invoke(ok)
    }

    /** Android's own question for the microphone; asked only from the Record button, after our one sentence of why. */
    override fun askMic(then: (Boolean) -> Unit) {
        if (micAllowed) { then(true); return }
        onMic = then
        prefs.edit().putBoolean("micAsked", true).apply()
        runCatching { micAsk.launch(Manifest.permission.RECORD_AUDIO) }.onFailure { onMic = null; then(false) }
    }

    override fun openAppSettings() {
        runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    /** Back to the shelf: the piece is closed (its files are already as it stands) and is not reopened by itself next time. */
    override fun closeProject() {
        if (studio.recording) studio.stopRecording()
        studio.close()
        studio.audio.stop()
        prefs.edit().remove("last").apply()
    }

    // ── the activity ─────────────────────────────────────────────────────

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
        studio = Studio(CoroutineScope(SupervisorJob() + Dispatchers.Main), this)
        // the volume keys move the music's volume here, playing or not
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        // dark unless asked otherwise; the tones follow the family's switch (eumeter may set it for all)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { StudioApp(studio, this@MainActivity) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (studio.project != null) studio.audio.start()
    }

    /** Out of sight, nothing sounds and nothing listens: the piece stops, a take in progress ends (and is kept in hand), the sound line is given back. */
    override fun onStop() {
        super.onStop()
        if (studio.recording) studio.stopRecording()
        studio.stop(); studio.stopHearing()
        studio.engine.allNotesOff()
        studio.engine.stopListening()
        studio.audio.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        studio.audio.stop(); studio.midi.close()
    }
}
