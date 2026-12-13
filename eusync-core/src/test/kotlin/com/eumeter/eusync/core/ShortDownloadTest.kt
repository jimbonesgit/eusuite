package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread

/**
 * A DOWNLOAD CUT SHORT IS NEVER TAKEN FOR THE FILE (2026-12-13).
 *
 * A pull writes what the download gave and records it as agreeing with the
 * far side. A connection that dies part-way must therefore be an error, never
 * a shorter file: the shorter file would be written over the local one,
 * recorded as in agreement, and never fetched again until the far side
 * changed; a note edited after that would send the shortened text back.
 *
 * Stand-in servers on 127.0.0.1 only: the first answer promises 1000 bytes
 * and sends 300, the next sends them all.
 */
class ShortDownloadTest {

    private val whole = ByteArray(1000) { (it % 251).toByte() }

    /** Serves [answers] connections: for each, how many of the 1000 promised bytes are sent before the line drops. */
    private fun server(vararg answers: Int): ServerSocket {
        val s = ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            for (n in answers) runCatching {
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break }
                    val o = c.getOutputStream()
                    o.write("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n".toByteArray())
                    o.write(whole, 0, n); o.flush()
                }
            }
        }
        return s
    }

    @Test fun `drive - an answer cut short is asked for again, never returned short`() {
        server(300, 1000).use { s ->
            val rest = DriveRest(
                tokenProvider = { "t" },
                openConnection = { u -> URL("http://127.0.0.1:${s.localPort}${u.file}").openConnection() as HttpURLConnection },
            )
            assertEquals(whole.toList(), rest.download("f1").toList())
        }
    }

    @Test fun `webdav - an answer cut short is an error, never a shorter file`() {
        server(300).use { s ->
            val dav = WebDavClient("http://127.0.0.1:${s.localPort}/dav", null, null)
            val got = runCatching { dav.download("http://127.0.0.1:${s.localPort}/dav/a.md") }
            assertTrue("a short answer came back as the file: ${got.getOrNull()?.size} bytes", got.exceptionOrNull() is IOException)
        }
    }
}
