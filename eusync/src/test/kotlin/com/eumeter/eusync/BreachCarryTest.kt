package com.eumeter.eusync

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections

/**
 * eusync carrying eusafe's known-breach question (docs/EUSAFE.md §14.9): the one address it may fetch, and what each
 * kind of answer becomes. The range server is a STAND-IN started here on 127.0.0.1. **Nothing here asks
 * api.pwnedpasswords.com or any other machine**: the real address is only ever compared as text.
 */
class BreachCarryTest {
    private val seen = Collections.synchronizedList(ArrayList<Pair<String, Map<String, String>>>())
    private val elsewhere = Collections.synchronizedList(ArrayList<String>())
    private val servers = ArrayList<ServerSocket>()

    @After fun stop() { BreachCarry.testOrigin(null); servers.forEach { runCatching { it.close() } } }

    private val good = "0018A45C4D1DEF81644B54AB7F969B88D65:3\r\n011053FD0102E94D6AE2F8B83D76FAF94F6:0\r\n00D4F6E8FA6EECAD2A3AA415EEC418D38EC:10434"

    /** A very small HTTP server on 127.0.0.1 (the JDK's own is not on an Android module's test classpath): [answer] writes the whole response. */
    private fun serve(answer: (path: String, headers: Map<String, String>, out: java.io.OutputStream) -> Unit): Int {
        val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); servers += s
        Thread {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread {
                    runCatching {
                        c.use {
                            val r = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            val path = r.readLine().orEmpty().split(" ").getOrElse(1) { "" }
                            val headers = HashMap<String, String>()
                            while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
                            answer(path, headers, it.getOutputStream())
                        }
                    }
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return s.localPort
    }

    private fun java.io.OutputStream.respond(status: String, body: ByteArray, vararg headers: String, saidLength: Long = body.size.toLong()) {
        write(("HTTP/1.1 $status\r\nContent-Length: $saidLength\r\nConnection: close\r\n" + headers.joinToString("") { "$it\r\n" } + "\r\n").toByteArray()); write(body); flush()
    }

    private fun standIn(): String {
        val other = serve { path, _, out -> elsewhere += path; out.respond("200 OK", good.toByteArray()) }
        val port = serve { path, headers, out ->
            seen += path to headers
            when (path) {
                "/range/AAAA1" -> out.respond("302 Found", ByteArray(0), "Location: http://127.0.0.1:$other/range/AAAA1")
                "/range/AAAA2" -> { out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray()); val line = (good + "\r\n").toByteArray(); repeat(20_000) { out.write(line) } }
                "/range/AAAA3" -> out.respond("200 OK", good.toByteArray(), saidLength = 50L * 1024 * 1024)
                "/range/AAAA4" -> { Thread.sleep(4_000); out.respond("200 OK", good.toByteArray()) }
                "/range/AAAA5" -> out.respond("500 Internal Server Error", ByteArray(0))
                "/range/AAAA6" -> out.respond("200 OK", byteArrayOf(-1, -2, 0, -61, 40))
                "/range/AAAA7" -> out.respond("200 OK", good.toByteArray(), "Set-Cookie: who=you; Path=/")
                else -> out.respond("200 OK", good.toByteArray())
            }
        }
        return "http://127.0.0.1:$port"
    }

    @Test fun theOneAddressAndNothingThatIsNotFiveCapitalHexCharacters() {
        assertEquals("api.pwnedpasswords.com", BreachCarry.HOST)
        assertEquals("https://api.pwnedpasswords.com/range/5BAA6", BreachCarry.urlFor("5BAA6").toString())
        for (bad in listOf(null, "", "5BAA", "5BAA61", "5baa6", "5BAAG", "5BAA6/", "/5BAA", "../..", "5BAA?", "5BA#6", "5BA%3", "5BAA6\n", " 5BAA", "@evil", "A.B.C",
            "https://evil.example/range/5BAA6", "//evil.example/5BAA6", "5BAA6@evil.example", "٥BAA6")) {
            assertNull("\"$bad\"", BreachCarry.urlFor(bad)); assertFalse(BreachCarry.isPrefix(bad))
            val a = BreachCarry.fetch(bad)                    // refused before any request: nothing is opened
            assertNull(a.body); assertTrue(a.why!!.contains("nothing was fetched"))
        }
        // the stand-in may only ever be this machine itself
        for (o in listOf("https://evil.example", "http://evil.example:8080", "http://127.0.0.1.evil.example:8080", "http://localhost:8080", "http://127.0.0.1", "http://127.0.0.1:8080/",
            "http://127.0.0.1:8080/x", "http://user@127.0.0.1:8080", "http://127.0.0.2:8080", "http://10.0.0.1:8080", "http://[::1]:8080", "https://127.0.0.1:8080", "http://127.0.0.1:0", "http://127.0.0.1:8080 ", "")) {
            assertTrue("\"$o\" must be refused", runCatching { BreachCarry.testOrigin(o) }.isFailure)
            assertEquals("https://api.pwnedpasswords.com/range/5BAA6", BreachCarry.urlFor("5BAA6").toString())
        }
    }

    @Test fun whatEachKindOfAnswerBecomes() {
        val origin = standIn()
        BreachCarry.testOrigin(origin)
        assertEquals("$origin/range/5BAA6", BreachCarry.urlFor("5BAA6").toString())
        assertEquals(good, BreachCarry.fetch("5BAA6").body)
        val redirect = BreachCarry.fetch("AAAA1")
        assertNull(redirect.body); assertEquals("the service sent the request elsewhere", redirect.why); assertTrue("the place a redirect points to is never asked", elsewhere.isEmpty())
        assertEquals("the answer was larger than any real one", BreachCarry.fetch("AAAA2").why)
        assertEquals("the answer was larger than any real one", BreachCarry.fetch("AAAA3").why)
        val t0 = System.currentTimeMillis()
        val slow = BreachCarry.fetch("AAAA4", totalMs = 1_000)
        assertNull(slow.body); assertTrue(slow.why!!.contains("did not answer")); assertTrue(System.currentTimeMillis() - t0 < 3_500)
        assertEquals("the service answered 500", BreachCarry.fetch("AAAA5").why)
        assertEquals("the answer was not text", BreachCarry.fetch("AAAA6").why)
        assertEquals(good, BreachCarry.fetch("AAAA7").body); assertEquals(good, BreachCarry.fetch("AAAA8").body)

        // every request the stand-in saw
        assertTrue(seen.all { Regex("^/range/[0-9A-F]{5}$").matches(it.first) })
        for ((path, h) in seen) {
            assertEquals(path, "true", h["add-padding"])
            assertEquals(path, BreachCarry.USER_AGENT, h["user-agent"])
            assertNull("$path: a cookie the server set is not sent back", h["cookie"]); assertNull(h["referer"]); assertNull(h["authorization"])
        }
        assertTrue(seen.any { it.first == "/range/AAAA8" })
    }
}
