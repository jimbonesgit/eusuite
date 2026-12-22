// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import android.content.Context
import android.os.Build
import android.os.UserManager
import com.google.android.apps.inputmethod.libs.mozc.session.MozcJni
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * MOZC INSIDE THE APP: the library, its dictionary and the folder where it keeps what it learns.
 *
 *  - The library (libmozc.so) and the dictionary (assets/mozc/mozc.data) are in the APK only when the layer was
 *    laid with Mozc built beside the repo (eukeyboard/android/apply.py); [inApk] says so, and without them a
 *    Japanese keyboard types its letters or kana as they are.
 *  - Mozc reads its dictionary from a file, so the dictionary is copied once out of the APK, and again after each
 *    update of the app, into the app's own storage: no_backup/mozc/mozc.data.
 *  - What Mozc learns from the person's choices is in no_backup/mozc/profile, in Mozc's own files. No other app can
 *    read that folder, no backup takes it (the app allows none), and the app has no internet permission.
 *  - It is made on a thread of its own the first time a Japanese keyboard is wanted; every exchange after that is
 *    one call that takes bytes and gives bytes, one at a time.
 *
 * Whatever fails here, the keyboard goes on without Japanese conversion: nothing in this file throws to its caller.
 */
object MozcEngine {
    enum class State { IDLE, LOADING, READY, FAILED, ABSENT }

    private const val TAG = "MozcEngine"
    private const val ASSETS = "mozc"
    private const val DATA = "mozc.data"

    @Volatile var state = State.IDLE; private set
    /** The dictionary's own version, once the engine stands. */
    @Volatile var version: String = ""; private set

    private val lock = Any()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "eu-mozc").apply { isDaemon = true } }
    @Volatile private var standing = CountDownLatch(1)
    @Volatile private var inApk: Boolean? = null

    /** True when this build carries Mozc's dictionary (and so its library). */
    @JvmStatic
    fun inApk(context: Context): Boolean = inApk ?: runCatching {
        context.assets.list(ASSETS)?.contains(DATA) == true
    }.getOrDefault(false).also { inApk = it }

    /** Begins making the engine, if it is not made or being made. Returns at once. */
    @JvmStatic
    fun start(context: Context) {
        val app = context.applicationContext ?: context
        synchronized(lock) {
            if (state != State.IDLE) return
            if (!inApk(app)) { state = State.ABSENT; return }
            // before the phone's first unlock its storage is closed: try again at the next keyboard
            val unlocked = Build.VERSION.SDK_INT < Build.VERSION_CODES.N
                || runCatching { (app.getSystemService(Context.USER_SERVICE) as UserManager).isUserUnlocked }.getOrDefault(true)
            if (!unlocked) return
            state = State.LOADING
            standing = CountDownLatch(1)
        }
        worker.execute {
            val made = try { make(app) } catch (t: Throwable) { Log.w(TAG, "Mozc could not be made: ${t.javaClass.simpleName}: ${t.message}"); false }
            state = if (made) State.READY else State.FAILED
            standing.countDown()
            // what other devices chose and this Mozc has not been given yet (after the latch: nobody waits for it)
            if (made) JapaneseCarry.reconcile(app)
        }
    }

    /** Waits, at most [millis], for an engine that is being made. True when it stands. */
    @JvmStatic
    fun await(millis: Long): Boolean {
        if (state == State.LOADING) runCatching { standing.await(millis, TimeUnit.MILLISECONDS) }
        return state == State.READY
    }

    private fun folder(app: Context) = File(app.noBackupFilesDir, "mozc")

    private fun make(app: Context): Boolean {
        val dir = folder(app); val profile = File(dir, "profile")
        if (!profile.isDirectory && !profile.mkdirs()) return false
        val data = File(dir, DATA); val stamp = File(dir, "$DATA.of")
        // which install the copy was made from: a new version of the app brings its own dictionary
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        val now = "${info.lastUpdateTime}"
        if (!data.isFile || runCatching { stamp.readText() }.getOrNull() != now) {
            val tmp = File(dir, "$DATA.tmp")
            app.assets.open("$ASSETS/$DATA").use { from -> tmp.outputStream().use { to -> from.copyTo(to, 1 shl 16); to.fd.sync() } }
            if (!tmp.renameTo(data)) { tmp.delete(); return false }
            stamp.writeText(now)
        }
        System.loadLibrary("mozc")
        if (!MozcJni.initialize()) return false
        if (!MozcJni.onPostLoad(profile.absolutePath, data.absolutePath)) return false
        version = MozcJni.getDataVersion() ?: ""
        if (version.isEmpty()) {
            // Mozc stands, but without its dictionary (it could not read the copy): useless for typing. The copy is
            // made again the next time the app starts.
            stamp.delete()
            return false
        }
        // a phone's keys, once: Mozc keeps its settings in its profile
        val held = MozcMessages.answer(MozcJni.evalCommand(MozcMessages.getConfig())).config ?: ByteArray(0)
        MozcJni.evalCommand(MozcMessages.setConfig(held))
        return true
    }

    /** One exchange with Mozc, or null when there is no engine or the exchange failed. */
    @JvmStatic
    fun eval(command: ByteArray): MozcMessages.Answer? {
        if (state != State.READY) return null
        return try {
            synchronized(lock) { MozcMessages.answer(MozcJni.evalCommand(command)) }
        } catch (t: Throwable) {
            Log.w(TAG, "an exchange with Mozc failed: ${t.javaClass.simpleName}")
            null
        }
    }

    /** An exchange nobody waits for (writing what was learnt to its files), off the thread that draws. */
    @JvmStatic
    fun later(command: ByteArray) {
        if (state == State.READY) runCatching { worker.execute { eval(command) } }
    }

    /** Work on Mozc's own thread, one piece after another, that nobody waits for. */
    @JvmStatic
    fun work(block: () -> Unit) {
        runCatching { worker.execute { runCatching(block) } }
    }

    /**
     * Forgets everything Mozc has learnt from what was typed and chosen: its history of choices and what it
     * predicts from them. The dictionary is untouched. [done] is called on the worker with whether it was done.
     */
    @JvmStatic
    fun forget(context: Context, done: (Boolean) -> Unit) {
        start(context)
        worker.execute {
            val ok = state == State.READY
                && eval(MozcMessages.clearHistory()) != null && eval(MozcMessages.clearPrediction()) != null
                && eval(MozcMessages.sync()) != null
            // and on the devices the choices travel to: each standing choice is marked forgotten
            if (ok) JapaneseCarry.forgotten(context)
            done(ok)
        }
    }
}
