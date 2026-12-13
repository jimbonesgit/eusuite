package com.eumeter.eusync.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * AN UPLOAD IS NEVER SEEN HALF DONE (2026-12-13). A PUT straight onto the
 * file's own name lets a server that writes as the bytes arrive hand another
 * device a short file part-way through, which that device then takes for the
 * whole one. The bytes now go to a name nobody carries (ending `.part`,
 * MirrorSync.isInFlight) and take the file's name in one MOVE; a server that
 * will not MOVE gets the direct PUT it always got.
 *
 * A stand-in server on 127.0.0.1 only, which writes every chunk into its
 * store as it arrives (the worst case) and can be told to stop an upload
 * half-way so the test can look.
 */
class WebDavWholeUploadTest {

    private class Dav(private val moveAnswer: Int? = null, private val refuseTemp: Boolean = false) : AutoCloseable {
        val store = ConcurrentHashMap<String, ByteArray>()
        val puts = java.util.Collections.synchronizedList(ArrayList<String>())
        val moves = java.util.Collections.synchronizedList(ArrayList<String>())
        /** When set: the next PUT stops after half its bytes, counts [half] down, and waits for [go]. */
        @Volatile var half: CountDownLatch? = null
        @Volatile var go: CountDownLatch? = null
        private val http = HttpServer.create(InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 8)
        val base: String get() = "http://127.0.0.1:${http.address.port}/dav"

        init {
            http.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
            http.createContext("/") { x -> runCatching { serve(x) }.onFailure { runCatching { x.sendResponseHeaders(500, -1) } }; x.close() }
            http.start()
        }

        private fun serve(x: HttpExchange) {
            val path = x.requestURI.path
            when (x.requestMethod) {
                "PUT" -> {
                    puts += path
                    if (refuseTemp && path.endsWith(".part")) { x.requestBody.readBytes(); x.sendResponseHeaders(403, -1); return }
                    val total = x.requestHeaders.getFirst("Content-Length")?.toInt() ?: -1
                    val buf = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(1024)
                    var stopped = false
                    while (true) {
                        val n = x.requestBody.read(chunk)
                        if (n < 0) break
                        buf.write(chunk, 0, n)
                        store[path] = buf.toByteArray()           // in place, as the bytes arrive
                        val h = half
                        if (!stopped && h != null && total > 0 && buf.size() >= total / 2) {
                            stopped = true; h.countDown(); go?.await(10, TimeUnit.SECONDS)
                        }
                    }
                    x.responseHeaders.add("ETag", "\"e${buf.size()}\"")
                    x.sendResponseHeaders(201, -1)
                }
                "MOVE" -> {
                    moves += path
                    moveAnswer?.let { x.sendResponseHeaders(it, -1); return }
                    val to = java.net.URI(x.requestHeaders.getFirst("Destination")).path
                    val bytes = store.remove(path) ?: run { x.sendResponseHeaders(404, -1); return }
                    if (x.requestHeaders.getFirst("Overwrite") == "F" && store.containsKey(to)) { store[path] = bytes; x.sendResponseHeaders(412, -1); return }
                    store[to] = bytes
                    x.responseHeaders.add("ETag", "\"m${bytes.size}\"")
                    x.sendResponseHeaders(204, -1)
                }
                "GET" -> {
                    val b = store[path] ?: run { x.sendResponseHeaders(404, -1); return }
                    x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b)
                }
                "DELETE" -> { store.remove(path); x.sendResponseHeaders(204, -1) }
                else -> x.sendResponseHeaders(405, -1)
            }
        }

        override fun close() = http.stop(0)
    }

    private val old = ByteArray(40_000) { 'o'.code.toByte() }
    private val new = ByteArray(200_000) { (it % 97).toByte() }

    @Test fun `a reader part-way through an upload gets the old file whole, then the new one whole`() {
        Dav().use { s ->
            s.store["/dav/data.json"] = old
            val dav = WebDavClient(s.base, null, null)
            s.half = CountDownLatch(1); s.go = CountDownLatch(1)
            var sig: String? = null
            val up = thread { sig = dav.uploadUpdate("${s.base}/data.json", new) }
            assertTrue("the upload reached its middle", s.half!!.await(10, TimeUnit.SECONDS))
            val seen = dav.download("${s.base}/data.json")
            assertArrayEquals("another device reading now gets the old file, whole", old, seen)
            s.go!!.countDown(); up.join(15_000)
            assertArrayEquals(new, dav.download("${s.base}/data.json"))
            assertEquals("the file's own name was never written to", emptyList<String>(), s.puts.filter { it == "/dav/data.json" })
            assertTrue("nothing of the upload is left beside it", s.store.keys.none { it.endsWith(".part") })
            assertTrue("the name the bytes went to is one nobody carries", s.puts.all { MirrorSync.isInFlight(it) })
            assertEquals("m${new.size}", sig)
        }
    }

    @Test fun `a new file is not there at all until it is whole`() {
        Dav().use { s ->
            val dav = WebDavClient(s.base, null, null)
            s.half = CountDownLatch(1); s.go = CountDownLatch(1)
            val up = thread { dav.uploadNew(s.base, "note one.md", new) }
            assertTrue(s.half!!.await(10, TimeUnit.SECONDS))
            assertFalse(s.store.containsKey("/dav/note one.md"))
            s.go!!.countDown(); up.join(15_000)
            assertArrayEquals(new, s.store["/dav/note one.md"])
        }
    }

    @Test fun `a server that will not MOVE gets the direct upload, and is not asked to MOVE again`() {
        for (code in listOf(405, 501, 403)) Dav(moveAnswer = code).use { s ->
            s.store["/dav/a.md"] = old
            val dav = WebDavClient(s.base, null, null)
            assertEquals("e${new.size}", dav.uploadUpdate("${s.base}/a.md", new))
            assertArrayEquals(new, s.store["/dav/a.md"])
            assertTrue("the try is cleared away ($code)", s.store.keys.none { it.endsWith(".part") })
            dav.uploadUpdate("${s.base}/a.md", old)
            assertArrayEquals(old, s.store["/dav/a.md"])
            assertEquals("one MOVE asked, not two ($code)", 1, s.moves.size)
        }
    }

    @Test fun `a server that refuses the other name gets the direct upload`() {
        Dav(refuseTemp = true).use { s ->
            val dav = WebDavClient(s.base, null, null)
            dav.uploadNew(s.base, "a.md", new)
            assertArrayEquals(new, s.store["/dav/a.md"])
        }
    }

    @Test fun `a file whose own name ends in part is uploaded as before`() {
        Dav().use { s ->
            val dav = WebDavClient(s.base, null, null)
            dav.uploadNew(s.base, "x.part", old)
            assertArrayEquals(old, s.store["/dav/x.part"])
            assertTrue(s.moves.isEmpty())
        }
    }
}
