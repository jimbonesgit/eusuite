package com.eumeter.eureferences

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintStream
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The rules for an editor that asks over a pipe: one JSON line in, one JSON line out ([EditorDesk]). Started by
 * euoffice's door (`eureferences --editor`, docs/EUREFERENCES.md "In euoffice") and by nothing else; it opens no socket
 * and no window. It leaves when its input closes (the door, and so the editor, has gone) or after [idleMinutes] with
 * no question, so nothing of it outlives the editor or sits in memory unused.
 */
object EditorHelper {
    const val idleMinutes = 15L

    fun run(dir: File, input: java.io.InputStream = System.`in`, output: PrintStream = System.out, zotero: ZoteroFetch = ZoteroLocal, exit: Boolean = true) {
        val desk = EditorDesk(dir, zotero)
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

    /** The window's own library folder: `$XDG_DATA_HOME/eureferences`, or `-Deureferences.data` (tests). */
    fun home(): File = System.getProperty("eureferences.data")?.let(::File)
        ?: File(System.getenv("XDG_DATA_HOME")?.ifBlank { null } ?: (System.getProperty("user.home") + "/.local/share"), "eureferences")
}

/** `java -cp … com.eumeter.eureferences.EditorHelperKt`: the same as `eureferences --editor`, from the core's jar alone (tests). */
fun main() = EditorHelper.run(EditorHelper.home())
