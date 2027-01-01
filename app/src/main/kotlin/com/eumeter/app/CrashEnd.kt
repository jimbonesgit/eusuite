package com.eumeter.app

import android.content.Context
import android.os.Process
import com.eumeter.app.data.launcher.Euhome
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A CRASH MUST NOT COST EUMETER ITS PLACE AS THE HOME SCREEN (T64, 2027-01-01: "eumeter wasn't home, had to open
 * it … then asked me to choose a home. Happened repeatedly").
 *
 * Android forgets the chosen home app on ONE crash of it, unless it came with the phone: AppErrors.handleAppCrash
 * ends in clearPackagePreferredForHomeActivities for the home process ("to prevent a repeatedly crashing app from
 * blocking the user"), but it does so on the first crash already. It learns of a crash only from the handler it put
 * under ours. So as the home app, eumeter writes its crash down and ends its own process: to Android that is a
 * process that went, and the home app is started again with the choice kept. A second crash within [REPEAT_MS] is
 * handed to Android as ever, so a home that cannot stand up never holds the phone.
 */
object CrashEnd {
    const val REPEAT_MS = 60_000L
    const val LOG = "crash.log"
    private const val UNSAID = "crash.unsaid"
    private const val MAX_LOG_BYTES = 200_000L

    /** End without Android's crash handling? [lastCrashAt] = the crash before this one (0 = none known). */
    fun quietly(isHome: Boolean, lastCrashAt: Long, now: Long): Boolean = isHome && now - lastCrashAt !in 0..REPEAT_MS

    /** The crash with its whole trace, on disk before anything else happens. False when it could not be written. */
    fun write(log: File, thread: String, crash: Throwable): Boolean = runCatching {
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
        val trace = StringWriter().also { crash.printStackTrace(PrintWriter(it)) }
        log.appendText("=== crash $at thread=$thread\n$trace\n")
        if (log.length() > MAX_LOG_BYTES) log.readText().let { log.writeText(it.substring(it.length / 2)) }
    }.isSuccess

    /** The last thing of a crash, already written down. Returns only when Android is to handle it. */
    fun end(context: Context, lastCrashAt: Long) {
        if (!quietly(Euhome.isDefaultHome(context), lastCrashAt, System.currentTimeMillis())) return
        // Android shows nothing of this one, so eumeter says it itself when it is back (MainActivity).
        File(context.filesDir, UNSAID).writeText("")
        Process.killProcess(Process.myPid())
        kotlin.system.exitProcess(10)
    }

    /** True once after a crash that Android was not told of. */
    fun takeUnsaid(filesDir: File): Boolean = File(filesDir, UNSAID).delete()
}
