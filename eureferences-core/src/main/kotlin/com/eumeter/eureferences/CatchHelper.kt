package com.eumeter.eureferences

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintStream
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The catch over a pipe: one JSON line in, one JSON line out ([CatchDesk]). Started by eubrowser (`eureferences
 * --catch`, docs/EUREFERENCES_CONNECTOR.md §4.6) and by nothing else; it opens no socket, no window and no connection
 * to anywhere. It leaves when its input closes (eubrowser has gone) or after [idleMinutes] with no question, so nothing
 * of it outlives the browser or sits in memory unused.
 */
object CatchHelper {
    const val idleMinutes = 10L

    fun run(desk: CatchDesk, input: java.io.InputStream = System.`in`, output: PrintStream = System.out, exit: Boolean = true) {
        val last = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        if (exit) thread(isDaemon = true, name = "idle") {
            while (true) {
                Thread.sleep(30_000)
                if (System.currentTimeMillis() - last.get() > idleMinutes * 60_000) exitProcess(0)
            }
        }
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        val out = PrintStream(output, true, "UTF-8")
        while (true) {
            val line = reader.readLine() ?: break
            last.set(System.currentTimeMillis())
            if (line.isBlank()) continue
            val req = try { Json.obj(Json.parse(line))?.entries?.associate { it.key.toString() to it.value } } catch (e: Json.Bad) { null }
            val reply = if (req == null) mapOf("ok" to false, "error" to "bad request") else desk.answer(req).let { a -> req["n"]?.let { a + ("n" to it) } ?: a }
            out.println(Json.line(reply))
            last.set(System.currentTimeMillis())
        }
        if (exit) exitProcess(0)
    }

    /** A file written whole or not at all, for where no host hands in the family's own safe write (the core stands on nothing). */
    fun wholeWrite(f: File, text: String) {
        val tmp = File(f.parentFile, "." + f.name + ".catch-tmp")
        tmp.writeText(text)
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
}

/**
 * `java -cp … com.eumeter.eureferences.CatchHelperKt`: the same as `eureferences --catch`, from the core's jar alone
 * (tests). `-Deureferences.catch.crossref=http://127.0.0.1:…/works` names a stand-in for the record; eubrowser asks only
 * the hosts in its own list whatever is said here.
 */
fun main() = CatchHelper.run(CatchDesk(EditorHelper.home(), CatchHelper::wholeWrite, CatchSources.all(System.getProperty("eureferences.catch.crossref"), System.getProperty("eureferences.catch.pubmed"), System.getProperty("eureferences.catch.openlibrary"))))
