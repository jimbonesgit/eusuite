package com.eumeter.euinstaller.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection

/**
 * A FILE FETCHED TO ITS END (Jim, 2026-12-30: "seems to stop when the screen locks"). A connection that is cut on the
 * way, as when a phone's screen locks or it changes from Wi-Fi to its own network, is taken up again from the byte it
 * reached, not given up: [TRIES] times without a single new byte (twice, where nothing ever came), and only then is it a failure. What the server says
 * for good (no such file, a file larger than the list says) is a failure at once. The whole file is checked against
 * the list's sum afterwards, as ever, so a piece from another file could never pass.
 */
object Download {
    const val TRIES = 4

    /** Said for good: asking again would not help. */
    class Refused(words: String) : IOException(words)

    /** [connect]: a new connection to the file. [progress] may throw to end it (anything but an IOException, or [ends] says so). */
    fun whole(to: File, size: Long, connect: () -> HttpURLConnection, ends: (IOException) -> Boolean = { false },
              pause: (Int) -> Unit = { Thread.sleep(2_000L * it) }, progress: (Float) -> Unit) {
        var got = 0L; var fruitless = 0; var shown = -1
        to.delete()
        while (true) {
            val before = got
            try {
                val c = connect()
                try {
                    if (got > 0) c.setRequestProperty("Range", "bytes=$got-")
                    val code = c.responseCode
                    if (code in 500..599) throw IOException("the server answered $code")
                    if (code != 200 && !(code == 206 && got > 0)) throw Refused("the server answered $code")
                    if (code == 200) got = 0   // (it sends the whole file, whatever was asked)
                    c.inputStream.use { s -> FileOutputStream(to, got > 0).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = s.read(buf); if (n < 0) break
                            got += n; if (got > size) throw Refused("the download is larger than the list says")
                            out.write(buf, 0, n)
                            val pc = (got * 100 / size.coerceAtLeast(1)).toInt(); if (pc != shown) { shown = pc; progress(pc / 100f) }
                        }
                    } }
                } finally { c.disconnect() }
                if (got >= size) return
                throw IOException("the connection was cut")
            } catch (e: IOException) {
                if (e is Refused || ends(e)) throw e
                fruitless = if (got > before) 1 else fruitless + 1
                if (fruitless >= (if (got > 0) TRIES else 2)) throw e   // (nothing at all yet: most likely no internet, said soon)
                pause(fruitless)
            }
        }
    }
}
